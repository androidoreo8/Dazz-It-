package app.dazzit.player.ui.hig

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.abs
import kotlinx.coroutines.flow.collectLatest

@Immutable
internal data class HigSurfacePolicy(
    val solidSurface: Boolean,
    val skipBlur: Boolean,
    val animateMotion: Boolean,
    val backdropDepthEnabled: Boolean,
    val glassTransparency: Float,
)

/**
 * Single policy source so sheets, dialogs, popovers, materials, and backdrop blur
 * all agree on deep perf, reduced motion, weak chipsets, and opaque surface finishes.
 */
@Composable
internal fun rememberHigSurfacePolicy(): HigSurfacePolicy {
    val deepPerf = LocalDeepPerformanceMode.current
    val motionEnabled = LocalDazzitMotion.current.enabled
    val finish = LocalSurfaceFinish.current
    val glassEnabled = LocalLiquidGlassEnabled.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val context = LocalContext.current
    val weakChip = remember(context) {
        LowEndChipsetProfile.detect(context).disableHeavyBlur
    }
    val solidSurface = deepPerf || !glassEnabled || finish.isSolid || finish.isOpaquePhysical
    val skipBlur = solidSurface || weakChip || !finish.usesBlur
    val animateMotion = motionEnabled && !deepPerf
    return HigSurfacePolicy(
        solidSurface = solidSurface,
        skipBlur = skipBlur,
        animateMotion = animateMotion,
        backdropDepthEnabled = animateMotion && !skipBlur,
        glassTransparency = if (solidSurface) 1f else glassTransparency,
    )
}

internal fun focusCurve(progress: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun quantizeBlurStep(progress: Float, steps: Int): Int =
    if (steps <= 0) 0 else (focusCurve(progress) * steps + 0.5f).toInt().coerceIn(0, steps)

internal fun shouldSnapDepth(
    isRunning: Boolean,
    current: Float,
    target: Float,
    snapThreshold: Float = 0.06f,
): Boolean = !isRunning && abs(target - current) <= snapThreshold

internal fun sheetExposure(windowHeight: Float, sheetHeight: Float, top: Float): Float {
    val extent = minOf(windowHeight, sheetHeight)
    return if (extent <= 0f) 0f else ((windowHeight - top) / extent).coerceIn(0f, 1f)
}

internal class LayerDepth {
    val overlays = mutableStateListOf<() -> Float>()
    fun amount(): Float = overlays.maxOfOrNull { it() } ?: 0f
}

internal val LocalLayerDepth = staticCompositionLocalOf<LayerDepth?> { null }

@Composable
internal fun TrackOverlay(progress: () -> Float) {
    val depth = LocalLayerDepth.current ?: return
    val current = rememberUpdatedState(progress)
    DisposableEffect(depth) {
        val read = { current.value() }
        depth.overlays.add(read)
        onDispose { depth.overlays.remove(read) }
    }
}

// Quantize only the GPU filter. Smooth discrete jumps (mount/unmount) with an interruptible spring
// while letting small continuous gesture deltas track 1:1 with zero added lag.
@Composable
internal fun Modifier.focusBehind(maxDp: Float, recession: Float, progress: () -> Float): Modifier {
    val policy = rememberHigSurfacePolicy()
    if (!policy.backdropDepthEnabled) return this
    val motion = LocalDazzitMotion.current
    val density = LocalDensity.current
    val cappedMaxDp = maxDp.coerceAtMost(7f)
    val steps = 8
    val effects = remember(density, cappedMaxDp) {
        arrayOfNulls<RenderEffect>(steps + 1)
    }
    val depthSpring = remember { Animatable(progress().coerceIn(0f, 1f)) }
    val latestProgress = rememberUpdatedState(progress)
    val latestSpring = rememberUpdatedState(higDepthSpring<Float>())

    LaunchedEffect(motion.clampedSpeed) {
        snapshotFlow { latestProgress.value().coerceIn(0f, 1f) }
            .collectLatest { target ->
                if (abs(target - depthSpring.value) < 0.002f && !depthSpring.isRunning) {
                    return@collectLatest
                }
                if (shouldSnapDepth(depthSpring.isRunning, depthSpring.value, target)) {
                    depthSpring.snapTo(target)
                } else {
                    depthSpring.animateTo(
                        targetValue = target,
                        animationSpec = latestSpring.value,
                        initialVelocity = depthSpring.velocity,
                    )
                }
            }
    }

    return graphicsLayer {
        val amount = focusCurve(depthSpring.value)
        scaleX = 1f - recession * amount
        scaleY = scaleX
        if (Build.VERSION.SDK_INT >= 31) {
            val step = quantizeBlurStep(depthSpring.value, steps)
            renderEffect = if (step == 0) null else effects[step] ?: run {
                val radius = (cappedMaxDp * step / steps).dp.toPx()
                android.graphics.RenderEffect.createBlurEffect(
                    radius,
                    radius,
                    android.graphics.Shader.TileMode.CLAMP,
                ).asComposeRenderEffect().also { effects[step] = it }
            }
        } else {
            alpha = 1f - 0.12f * amount
        }
    }
}

internal fun outgoingDistance(settled: Int, page: Int, position: Float): Float =
    if (page == settled) (position - page).coerceIn(-1f, 1f) else 0f

/** Keep the arriving page crisp. Only the departing edge softens as the swipe progresses. */
@Composable
internal fun Modifier.pageDepth(pager: PagerState, page: Int): Modifier {
    if (!rememberHigSurfacePolicy().backdropDepthEnabled) return this
    val layoutDirection = LocalLayoutDirection.current
    val cache = remember(layoutDirection, LocalDensity.current, LocalConfiguration.current.screenWidthDp) {
        arrayOfNulls<RenderEffect>(26)
    }
    return graphicsLayer {
        val offset = outgoingDistance(pager.settledPage, page, pager.currentPage + pager.currentPageOffsetFraction)
        val amount = focusCurve(abs(offset))
        val left = (offset > 0f) == (layoutDirection == LayoutDirection.Ltr)
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (left) 1f else 0f, 0.5f)
        scaleX = 1f - amount * 0.045f
        scaleY = scaleX
        alpha = 1f - amount * 0.28f
        if (Build.VERSION.SDK_INT >= 31) {
            val step = quantizeBlurStep(abs(offset), 12)
            val slot = step + if (left) 0 else 13
            renderEffect = if (step == 0 || size.width <= 0f) null else cache[slot] ?: run {
                val radius = (step * 0.7f).dp.toPx()
                val blur = android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
                val mask = android.graphics.LinearGradient(
                    if (left) 0f else size.width, 0f, if (left) size.width else 0f, 0f,
                    0xff000000.toInt(), 0x00000000, android.graphics.Shader.TileMode.CLAMP,
                )
                val softened = android.graphics.RenderEffect.createBlendModeEffect(
                    blur, android.graphics.RenderEffect.createShaderEffect(mask), android.graphics.BlendMode.DST_IN,
                )
                val original = android.graphics.RenderEffect.createOffsetEffect(0f, 0f)
                android.graphics.RenderEffect.createBlendModeEffect(original, softened, android.graphics.BlendMode.SRC_OVER)
                    .asComposeRenderEffect().also { cache[slot] = it }
            }
        }
    }
}
