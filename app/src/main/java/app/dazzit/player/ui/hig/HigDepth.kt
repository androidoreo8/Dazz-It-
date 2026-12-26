package app.dazzit.player.ui.hig

import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.foundation.pager.PagerState
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.core.LowEndChipsetProfile
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion

internal fun focusCurve(progress: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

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

// Quantize only the GPU filter. Position and scale follow the gesture continuously.
@Composable
internal fun Modifier.focusBehind(maxDp: Float, recession: Float, progress: () -> Float): Modifier {
    if (!LocalDazzitMotion.current.enabled || LocalDeepPerformanceMode.current) return this
    val context = LocalContext.current
    if (remember(context) { LowEndChipsetProfile.detect(context).disableHeavyBlur }) return this
    val density = LocalDensity.current
    val effects = remember(density, maxDp) {
        arrayOfNulls<androidx.compose.ui.graphics.RenderEffect>(25)
    }
    return graphicsLayer {
        val amount = focusCurve(progress())
        scaleX = 1f - recession * amount
        scaleY = scaleX
        if (Build.VERSION.SDK_INT >= 31) {
            val step = (amount * 24f + 0.5f).toInt()
            renderEffect = if (step == 0) null else effects[step] ?: run {
                val radius = (maxDp * step / 24f).dp.toPx()
                val matrix = android.graphics.ColorMatrix().apply { setSaturation(1f - step / 100f) }
                android.graphics.RenderEffect.createColorFilterEffect(
                    android.graphics.ColorMatrixColorFilter(matrix),
                    android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP),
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
    val context = LocalContext.current
    if (!LocalDazzitMotion.current.enabled || LocalDeepPerformanceMode.current ||
        remember(context) { LowEndChipsetProfile.detect(context).disableHeavyBlur }) return this
    val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
    val cache = remember(layoutDirection, LocalDensity.current, androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp) {
        arrayOfNulls<androidx.compose.ui.graphics.RenderEffect>(26)
    }
    return graphicsLayer {
        val offset = outgoingDistance(pager.settledPage, page, pager.currentPage + pager.currentPageOffsetFraction)
        val amount = focusCurve(kotlin.math.abs(offset))
        val left = (offset > 0f) == (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Ltr)
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (left) 1f else 0f, 0.5f)
        scaleX = 1f - amount * 0.045f
        scaleY = scaleX
        alpha = 1f - amount * 0.28f
        if (Build.VERSION.SDK_INT >= 31) {
            val step = (amount * 12f + 0.5f).toInt()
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
