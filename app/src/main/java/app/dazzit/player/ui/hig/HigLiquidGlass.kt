package app.dazzit.player.ui.hig

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.WoodFinishConfig
import app.dazzit.player.data.WoodGrain
import app.dazzit.player.data.resolveWoodPalette
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.components.litByVideo
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.theme.LocalDazzitMotion
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Optical presets for Dazz It!'s cross-shell Liquid Glass surface system.
 *
 * Used by both `Daxx` ([app.dazzit.player.ui.components.StitchChrome]) and
 * `Obby` ([app.dazzit.player.ui.components.ObbyShellChrome]) shells so chrome stays in parity.
 */
enum class LiquidGlassStyle(
    val blurRadius: Dp,
    val darkTintAlpha: Float,
    val lightTintAlpha: Float,
    val specularTopAlpha: Float,
    val specularBottomAlpha: Float,
    val innerSheenAlpha: Float,
) {
    /** Floating primary navigation pills & docks. */
    NavPill(
        blurRadius = 8.dp,
        darkTintAlpha = 0.56f,
        lightTintAlpha = 0.68f,
        specularTopAlpha = 0.36f,
        specularBottomAlpha = 0.14f,
        innerSheenAlpha = 0.16f,
    ),

    /** Floating miniplayer bars sitting above scrolled artwork. */
    MiniPlayer(
        blurRadius = 10.dp,
        darkTintAlpha = 0.62f,
        lightTintAlpha = 0.74f,
        specularTopAlpha = 0.30f,
        specularBottomAlpha = 0.11f,
        innerSheenAlpha = 0.12f,
    ),

    /** Elevated dialogs, pickers, and transient overlays. */
    Overlay(
        blurRadius = 12.dp,
        darkTintAlpha = 0.74f,
        lightTintAlpha = 0.84f,
        specularTopAlpha = 0.32f,
        specularBottomAlpha = 0.10f,
        innerSheenAlpha = 0.08f,
    ),
}

internal const val LIQUID_RIM_WIDTH_DP = 14f
internal const val LIQUID_DISPERSION_WIDTH_DP = 4f
internal const val LIQUID_DISPERSION_PX = 1.5f
internal const val LIQUID_INNER_SHADOW_DP = 0.5f
internal const val LIQUID_MAX_STRETCH = 1.06f
internal const val LIQUID_MIN_COMPRESS = 0.97f
internal const val LIQUID_SPRING_DAMPING = 0.62f
internal const val LIQUID_SPRING_STIFFNESS = Spring.StiffnessMediumLow

private fun glSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal fun liquidTintScale(transparency: Float): Float =
    (transparency.coerceIn(0.2f, 1.0f) / 0.7f).coerceIn(0.3f, 1.5f)

/** Adaptive 12%–18% tint alpha at default transparency for WCAG contrast over bright/dark art. */
internal fun adaptiveLiquidTintAlpha(
    luminance: Float,
    isDark: Boolean,
    transparency: Float = 0.7f,
): Float {
    val lum = luminance.coerceIn(0f, 1f)
    val contrastNeed = if (isDark) {
        glSmoothstep(0.32f, 0.82f, lum)
    } else {
        1f - glSmoothstep(0.18f, 0.68f, lum)
    }
    val baseTint = 0.12f + (0.18f - 0.12f) * contrastNeed
    return (baseTint * liquidTintScale(transparency)).coerceIn(0.04f, 0.42f)
}

internal fun velocityToLightTilt(
    vx: Float,
    vy: Float,
    maxSpeedPxPerSec: Float = 2400f,
): Offset {
    val scale = maxSpeedPxPerSec.coerceAtLeast(1f)
    val tx = vx / scale
    val ty = vy / scale
    val len = hypot(tx, ty)
    return if (len > 1f) Offset(tx / len, ty / len) else Offset(tx, ty)
}

internal data class LiquidDeformation(val scaleX: Float = 1f, val scaleY: Float = 1f)

/** Stretches up to 1.06f along the drag axis and compresses perpendicular axis to 0.97f. */
internal fun liquidDeformation(
    dx: Float,
    dy: Float,
    referenceSpanPx: Float,
): LiquidDeformation {
    val dist = hypot(dx, dy)
    if (dist <= 0.01f || referenceSpanPx <= 1f) return LiquidDeformation()
    val norm = dist / referenceSpanPx
    // Smooth rubber-band saturation approaching 1.0 under sustained drag/overscroll.
    val m = ((norm * 0.55f) / (1f + norm * 0.55f) / 0.55f).coerceIn(0f, 1f)
    val d2 = dx * dx + dy * dy
    val wx = (dx * dx) / d2
    val wy = 1f - wx
    val sx = 1f + (LIQUID_MAX_STRETCH - 1f) * m * wx - (1f - LIQUID_MIN_COMPRESS) * m * wy
    val sy = 1f + (LIQUID_MAX_STRETCH - 1f) * m * wy - (1f - LIQUID_MIN_COMPRESS) * m * wx
    return LiquidDeformation(
        scaleX = sx.coerceIn(LIQUID_MIN_COMPRESS, LIQUID_MAX_STRETCH),
        scaleY = sy.coerceIn(LIQUID_MIN_COMPRESS, LIQUID_MAX_STRETCH),
    )
}

/** Underdamped expressive Liquid Glass spring; snaps when reduced motion or Deep Perf Mode is active. */
@Composable
fun <T> liquidGlassSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) return snap()
    return spring(
        dampingRatio = LIQUID_SPRING_DAMPING,
        stiffness = LIQUID_SPRING_STIFFNESS,
        visibilityThreshold = visibilityThreshold,
    )
}

/**
 * Shared physics state for drag/overscroll squash-and-stretch and coupled AGSL specular tilt.
 * Animation reads occur in graphicsLayer draw scope so 120 Hz drags trigger zero recompositions.
 */
@Stable
internal class LiquidGlassMotionState {
    val scaleX = Animatable(1f)
    val scaleY = Animatable(1f)
    val translationX = Animatable(0f)
    val translationY = Animatable(0f)
    private val lightVx = Animatable(0f)
    private val lightVy = Animatable(0f)
    var originX by mutableFloatStateOf(0.5f)
    var originY by mutableFloatStateOf(0.5f)
    private var settleJob: Job? = null

    val lightVelocity: () -> Offset = { Offset(lightVx.value, lightVy.value) }

    fun cancelSettle() {
        settleJob?.cancel()
        settleJob = null
    }

    suspend fun snapDrag(
        dx: Float,
        dy: Float,
        vx: Float,
        vy: Float,
        spanPx: Float,
        applyTranslation: Boolean,
    ) {
        val deform = liquidDeformation(dx, dy, spanPx)
        scaleX.snapTo(deform.scaleX)
        scaleY.snapTo(deform.scaleY)
        lightVx.snapTo(vx)
        lightVy.snapTo(vy)
        if (applyTranslation) {
            val tx = (dx * 0.55f * spanPx) / (spanPx + 0.55f * abs(dx))
            val ty = (dy * 0.55f * spanPx) / (spanPx + 0.55f * abs(dy))
            translationX.snapTo(tx)
            translationY.snapTo(ty)
        }
    }

    fun settle(
        scope: CoroutineScope,
        vx: Float,
        vy: Float,
        spanPx: Float,
        spec: FiniteAnimationSpec<Float>,
        animate: Boolean,
        applyTranslation: Boolean,
    ) {
        cancelSettle()
        settleJob = scope.launch {
            if (!animate) {
                scaleX.snapTo(1f)
                scaleY.snapTo(1f)
                lightVx.snapTo(0f)
                lightVy.snapTo(0f)
                if (applyTranslation) {
                    translationX.snapTo(0f)
                    translationY.snapTo(0f)
                }
                return@launch
            }
            val safeSpan = spanPx.coerceAtLeast(1f)
            val scaleVelX = ((vx / safeSpan) * 0.25f).coerceIn(-1.5f, 1.5f)
            val scaleVelY = ((vy / safeSpan) * 0.25f).coerceIn(-1.5f, 1.5f)
            launch { scaleX.animateTo(1f, spec, initialVelocity = scaleVelX) }
            launch { scaleY.animateTo(1f, spec, initialVelocity = scaleVelY) }
            launch { lightVx.animateTo(0f, spec) }
            launch { lightVy.animateTo(0f, spec) }
            if (applyTranslation) {
                launch { translationX.animateTo(0f, spec, initialVelocity = vx) }
                launch { translationY.animateTo(0f, spec, initialVelocity = vy) }
            }
        }
    }
}

/**
 * Passively observes drag delta & velocity on [PointerEventPass.Initial] without consuming events,
 * keeping taps, clicks, scrolls, and sheet swipe-to-dismiss gestures 100% preserved.
 */
internal fun Modifier.observeLiquidGlassMotion(
    state: LiquidGlassMotionState,
    applyTranslation: Boolean = false,
    enabled: Boolean = true,
): Modifier = if (!enabled) this else composed {
    val policy = rememberHigSurfacePolicy()
    if (!liquidSurfaceActive() || !policy.animateMotion || policy.skipBlur) return@composed this
    val spec = liquidGlassSpring<Float>(visibilityThreshold = 0.002f)
    val scope = rememberCoroutineScope()
    this
        .pointerInput(state, scope, spec, applyTranslation) {
            val touchSlopPx = 6f * density
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val w = size.width.coerceAtLeast(1).toFloat()
                val h = size.height.coerceAtLeast(1).toFloat()
                val spanPx = maxOf(w, h) * 0.55f
                state.originX = (down.position.x / w).coerceIn(0f, 1f)
                state.originY = (down.position.y / h).coerceIn(0f, 1f)

                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var moved = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!change.pressed) break
                        val dx = change.position.x - down.position.x
                        val dy = change.position.y - down.position.y
                        if (!moved && hypot(dx, dy) > touchSlopPx) {
                            moved = true
                        }
                        if (moved) {
                            val vel = tracker.calculateVelocity()
                            state.cancelSettle()
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                state.snapDrag(dx, dy, vel.x, vel.y, spanPx, applyTranslation)
                            }
                        }
                    }
                } finally {
                    if (moved) {
                        val vel = tracker.calculateVelocity()
                        state.settle(scope, vel.x, vel.y, spanPx, spec, animate = true, applyTranslation = applyTranslation)
                    }
                }
            }
        }
        .graphicsLayer {
            transformOrigin = TransformOrigin(state.originX, state.originY)
            scaleX = state.scaleX.value
            scaleY = state.scaleY.value
            if (applyTranslation) {
                translationX = state.translationX.value
                translationY = state.translationY.value
            }
        }
}

/** Process the captured backdrop only. The border, text and controls are drawn separately. */
@RequiresApi(33)
object LiquidGlassAgsl {
    const val SHADER_SRC = """
        uniform shader inputShader;
        uniform float2 resolution;
        uniform float cornerRadius;
        uniform float rimWidth;
        uniform float dispWidth;
        uniform float dispPx;
        uniform float innerShadowWidth;
        uniform float saturation;
        uniform float topOnly;
        uniform float2 lightTilt;
        uniform float isDark;
        uniform float tintScale;

        float sdRoundBox(float2 p, float2 halfSize, float r) {
            float2 q = abs(p) - halfSize + r;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }

        half4 main(float2 xy) {
            float2 halfSize = resolution * 0.5;
            float2 p = xy - halfSize;
            float r = (topOnly > 0.5 && p.y > 0.0) ? 0.0 : cornerRadius;
            float sdf = sdRoundBox(p, halfSize, r);
            float depth = -sdf;

            float2 sampleXY = xy;
            float2 outward = float2(0.0, -1.0);
            float spec = 0.0;
            float innerShadow = 0.0;
            bool inRim = depth > 0.0 && depth < rimWidth && rimWidth > 0.001;

            if (inRim) {
                float2 q = abs(p) - halfSize + r;
                float2 arc = max(q, 0.0);
                float len = length(arc);
                float2 axis = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
                float2 s = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
                outward = s * (len > 0.001 ? arc / len : axis);

                float t = clamp(1.0 - depth / rimWidth, 0.0, 1.0);
                float bend = smoothstep(0.0, 1.0, t);
                sampleXY = xy - outward * (0.42 * rimWidth * bend);

                float2 lightVec = float2(-0.7071, -0.7071) + lightTilt * 0.65;
                float lightLen = length(lightVec);
                float2 lightDir = lightLen > 0.001 ? lightVec / lightLen : float2(-0.7071, -0.7071);

                float ndl = max(dot(outward, lightDir), 0.0);
                float opp = max(dot(outward, -lightDir), 0.0);
                float edgeMask = smoothstep(0.0, 1.0, clamp(1.0 - depth / max(rimWidth * 0.6, 1.0), 0.0, 1.0));
                spec = (ndl * ndl * 0.30 + opp * opp * opp * 0.12) * (edgeMask * edgeMask);

                if (depth < innerShadowWidth && innerShadowWidth > 0.001) {
                    float sEdge = 1.0 - depth / innerShadowWidth;
                    float shadowSide = max(dot(outward, -lightDir), 0.25);
                    innerShadow = sEdge * sEdge * 0.18 * shadowSide;
                }
            }

            half4 cG = inputShader.eval(sampleXY);
            float a = float(cG.a);
            if (a < 0.001) {
                return half4(0.0);
            }
            float3 rgb = float3(cG.rgb);

            if (inRim && depth < dispWidth && dispWidth > 0.001) {
                float dispFade = smoothstep(0.0, 1.0, clamp(1.0 - depth / dispWidth, 0.0, 1.0));
                float2 dOff = outward * (dispPx * dispFade);
                half4 cR = inputShader.eval(sampleXY + dOff);
                half4 cB = inputShader.eval(sampleXY - dOff);
                rgb = float3(float(cR.r), float(cG.g), float(cB.b));
            }

            float3 straight = clamp(rgb / a, 0.0, 1.0);
            float luma = dot(straight, float3(0.2126, 0.7152, 0.0722));
            straight = clamp(mix(float3(luma), straight, saturation), 0.0, 1.0);

            float contrastNeed = isDark > 0.5
                ? smoothstep(0.32, 0.82, luma)
                : (1.0 - smoothstep(0.18, 0.68, luma));
            float baseTint = mix(0.12, 0.18, contrastNeed);
            float tintA = clamp(baseTint * tintScale, 0.04, 0.42);
            float3 baseTintColor = isDark > 0.5 ? float3(0.04, 0.04, 0.06) : float3(0.97, 0.97, 0.99);
            straight = mix(straight, baseTintColor, tintA);

            straight = clamp(straight * (1.0 - innerShadow) + float3(spec), 0.0, 1.0);
            return half4(half3(straight * a), half(a));
        }
    """
}

@Volatile
private var lensCompilationFailed = false

@Volatile
private var cachedIconShadowEffect: androidx.compose.ui.graphics.RenderEffect? = null

// Pages are transparent over the shell. Fill gaps in the captured scene with the same
// color as the host so blurring text never exposes an unrelated gray surface behind it.
@Composable
internal fun glassSceneColor(): Color = if (LocalAppUiShell.current == AppUiShell.OBBY) {
    rememberHigColors().groupedBackground
} else {
    MaterialTheme.colorScheme.background
}

internal val GlassTextShadow = Shadow(Color.Black.copy(alpha = 0.45f), blurRadius = 6f)
internal val GlassRim = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.45f),
    0.5f to Color.White.copy(alpha = 0.04f),
    1f to Color.White.copy(alpha = 0.20f),
)
private const val GlassSaturation = 1.25f

@Composable
internal fun liquidSurfaceActive(): Boolean = LocalSurfaceFinish.current == SurfaceFinish.LIQUID &&
    LocalLiquidGlassEnabled.current && !LocalDeepPerformanceMode.current

/** Active surface finish across both app shells. */
val LocalSurfaceFinish = staticCompositionLocalOf { SurfaceFinish.LIQUID }

/** Global surface effects toggle across both app shells. */
val LocalLiquidGlassEnabled = staticCompositionLocalOf { false }

/** Global opacity multiplier (`0.2f..1.0f`, default `0.7f`) shared across translucent/glass modes. */
val LocalGlassTransparency = staticCompositionLocalOf { 0.7f }

/** Active customizable wood finish settings across both app shells. */
val LocalWoodFinish = staticCompositionLocalOf { WoodFinishConfig() }

fun scaleGlassAlpha(baseAlpha: Float, transparency: Float): Float =
    (baseAlpha * transparency.coerceIn(0.2f, 1.0f)).coerceIn(0.08f, 1.0f)

fun resolveMaterialTintAlpha(
    finish: SurfaceFinish,
    baseTintAlpha: Float,
    transparency: Float,
    hasBackdrop: Boolean,
    isSolidFallback: Boolean,
): Float {
    if (isSolidFallback || finish.isSolid || finish.isOpaquePhysical) return 1f
    val t = transparency.coerceIn(0.2f, 1.0f)
    return when (finish) {
        // Translucent directly tracks the slider with no blur, gloss, or artificial high floor.
        SurfaceFinish.TRANSLUCENT -> scaleGlassAlpha(0.92f, t)
        SurfaceFinish.LIQUID -> (if (hasBackdrop) 0.06f else 0.10f) * (t / 0.7f)
        SurfaceFinish.ACRYLIC, SurfaceFinish.FROST, SurfaceFinish.PRISM -> if (hasBackdrop) {
            val density = when (finish) {
                SurfaceFinish.FROST -> 1.05f
                SurfaceFinish.ACRYLIC -> 0.86f
                else -> 0.64f
            }
            scaleGlassAlpha(baseTintAlpha * density, t)
        } else {
            scaleGlassAlpha(0.94f, t).coerceAtLeast(0.52f)
        }
        SurfaceFinish.BRUSHED, SurfaceFinish.Y2K -> scaleGlassAlpha(baseTintAlpha, t).coerceAtLeast(0.48f)
        else -> 1f
    }
}

fun blurRadiusForFinish(finish: SurfaceFinish, style: LiquidGlassStyle, isOverlay: Boolean): Dp {
    if (!finish.usesBlur) return 0.dp
    val raw = when (finish) {
        SurfaceFinish.LIQUID -> style.blurRadius
        SurfaceFinish.FROST -> 22.dp
        SurfaceFinish.ACRYLIC -> 14.dp
        SurfaceFinish.PRISM -> 10.dp
        else -> 0.dp
    }
    return if (isOverlay) raw.coerceAtMost(18.dp) else raw
}

fun noiseFactorForFinish(finish: SurfaceFinish): Float = when (finish) {
    SurfaceFinish.ACRYLIC -> 0.12f
    SurfaceFinish.FROST -> 0.06f
    SurfaceFinish.LIQUID -> 0f
    else -> 0f
}

/** Pure deterministic 2x2 twill carbon weave pixel generator (opaque ARGB Int). */
fun carbonWeavePixel(x: Int, y: Int, isDark: Boolean): Int {
    val mx = ((x % 16) + 16) % 16
    val my = ((y % 16) + 16) % 16
    val cellX = mx / 4
    val cellY = my / 4
    val u = mx % 4
    val v = my % 4
    val diag = (cellX + cellY) and 3
    val warpOver = diag < 2
    val strand = if (warpOver) u else v
    val along = if (warpOver) v else u
    val profile = when (strand) {
        0 -> 0.70f
        1 -> 1.00f
        2 -> 0.90f
        else -> 0.62f
    }
    val edgeShade = if (along == 0 || along == 3) 0.84f else 1.0f
    val baseLum = if (isDark) (if (warpOver) 38f else 22f) else (if (warpOver) 74f else 48f)
    val tone = (baseLum * profile * edgeShade).toInt().coerceIn(8, 120)
    val blueBias = (tone + if (isDark) 4 else 6).coerceAtMost(132)
    return (0xFF shl 24) or (tone shl 16) or ((tone + 1).coerceAtMost(128) shl 8) or blueBias
}

@Volatile
private var cachedDarkCarbonBrush: ShaderBrush? = null

@Volatile
private var cachedLightCarbonBrush: ShaderBrush? = null

private fun rememberCarbonBrush(isDark: Boolean): ShaderBrush {
    val existing = if (isDark) cachedDarkCarbonBrush else cachedLightCarbonBrush
    if (existing != null) return existing
    val size = 32
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        val rowOffset = y * size
        for (x in 0 until size) {
            pixels[rowOffset + x] = carbonWeavePixel(x, y, isDark)
        }
    }
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, size, 0, 0, size, size)
    val brush = ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    if (isDark) cachedDarkCarbonBrush = brush else cachedLightCarbonBrush = brush
    return brush
}

internal val GlassRimLight = Brush.linearGradient(
    0f to Color.White.copy(alpha = 0.65f),
    0.5f to Color.Black.copy(alpha = 0.08f),
    1f to Color.White.copy(alpha = 0.34f),
)

internal fun liquidRimBrush(isDark: Boolean): Brush = if (isDark) GlassRim else GlassRimLight

/**
 * Alias matching DESIGN.md §12 naming. Delegates directly to [higLiquidGlass] so
 * both call styles share one optical refraction/fallback path.
 */
fun Modifier.liquidGlass(
    style: LiquidGlassStyle = LiquidGlassStyle.NavPill,
    shape: Shape,
    hazeState: HazeState? = null,
    corner: Dp? = null,
    tintOverride: Color? = null,
    glintBoost: Float = 0f,
    lightVelocity: () -> Offset = { Offset.Zero },
): Modifier = higLiquidGlass(
    style = style,
    shape = shape,
    hazeState = hazeState,
    tintOverride = tintOverride,
    glintBoost = glintBoost,
    corner = corner,
    lightVelocity = lightVelocity,
)

/**
 * Applies a layered, cached surface material compatible with both `Daxx` and `Obby` shells:
 * - Optical modes (`Liquid Glass`, `Acrylic`, `Frosted`, `Prism`): real Haze backdrop blur + tailored depth/glints/rim.
 * - `Translucent`: clean alpha-scaled tint driven by the transparency slider, zero blur and zero gloss.
 * - Physical audiophile materials (`Wood`, `Anodized`, `Carbon Fiber`): opaque zero-blur cached procedural finishes.
 * - Solid fallbacks (`UMat3`, `Matte`): flat opaque surface + hairline border.
 *
 * Automatically drops blur, glints, and textures under [LocalDeepPerformanceMode] or when disabled.
 */
fun Modifier.higLiquidGlass(
    style: LiquidGlassStyle,
    shape: Shape,
    hazeState: HazeState? = null,
    tintOverride: Color? = null,
    glintBoost: Float = 0f,
    corner: Dp? = null,
    lightVelocity: () -> Offset = { Offset.Zero },
): Modifier = composed {
    val colors = rememberHigColors()
    val hairline = higHairline()
    val activeHaze = hazeState ?: LocalHigHazeState.current
    val deepPerf = LocalDeepPerformanceMode.current
    val ctx = LocalContext.current
    val weakChip = remember(ctx) {
        LowEndChipsetProfile.detect(ctx).disableHeavyBlur
    }
    val glassEnabled = LocalLiquidGlassEnabled.current
    val isOverlay = style == LiquidGlassStyle.Overlay
    val cardTransparency = LocalCardTransparency.current
    // Bars follow their own setting. Cards and popups follow Card transparency.
    val glassTransparency = if (isOverlay) 0.7f else LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val finish = LocalSurfaceFinish.current
    val woodConfig = LocalWoodFinish.current
    val palette = MaterialTheme.colorScheme
    val accent = palette.primary
    val base = palette.surface

    val solidFallback = !glassEnabled || deepPerf || finish.isSolid
    val skipBlur = solidFallback || weakChip || !finish.usesBlur
    val hasBackdrop = activeHaze != null && !skipBlur
    val boost = glintBoost.coerceIn(0f, 1f)

    val baseTintAlpha = if (colors.isDark) style.darkTintAlpha else style.lightTintAlpha
    val tintAlpha = resolveMaterialTintAlpha(
        finish = finish,
        baseTintAlpha = baseTintAlpha,
        transparency = glassTransparency,
        hasBackdrop = hasBackdrop,
        isSolidFallback = solidFallback,
    ).let { if (isOverlay && !solidFallback) cardOpacity(it, cardTransparency) else it }

    if (finish == SurfaceFinish.LIQUID && !solidFallback) {
        val scene = glassSceneColor()
        val adaptiveAlpha = adaptiveLiquidTintAlpha(
            luminance = if (colors.isDark) 0.55f else 0.45f,
            isDark = colors.isDark,
            transparency = glassTransparency,
        ).let { if (isOverlay) cardOpacity(it, cardTransparency) else it }
        val face = tintOverride ?: (if (colors.isDark) Color(0xFF0A0A0F) else Color(0xFFF7F7FC))
            .copy(alpha = adaptiveAlpha)
        val rim = liquidRimBrush(colors.isDark)
        val clipped = clip(shape)
        val plate = when {
            hasBackdrop && activeHaze != null -> clipped.hazeEffect(state = activeHaze) {
                backgroundColor = scene
                blurRadius = blurRadiusForFinish(finish, style, isOverlay)
                noiseFactor = 0f
                tints = listOf(HazeTint(face))
                fallbackTint = HazeTint(base.copy(alpha = 0.80f))
            }
            // Zero-overhead fallback on weak DAPs or without backdrop: translucent tint + directional hairline.
            weakChip -> clipped.background(lerp(base, face.copy(alpha = 1f), adaptiveAlpha).copy(alpha = 0.82f))
            else -> clipped.background(face)
        }
        val innerEdge = if (!weakChip && hasBackdrop) {
            Modifier.drawWithCache {
                val strokeWidth = (LIQUID_INNER_SHADOW_DP * 2f).dp.toPx().coerceAtLeast(1f)
                val shadowStroke = Stroke(width = strokeWidth)
                val outline = shape.createOutline(size, layoutDirection, this)
                val innerShadowColor = Color.Black.copy(alpha = if (colors.isDark) 0.20f else 0.10f)
                onDrawBehind {
                    when (outline) {
                        is Outline.Rectangle -> drawRect(color = innerShadowColor, style = shadowStroke)
                        is Outline.Rounded -> {
                            val rr = outline.roundRect
                            drawRoundRect(
                                color = innerShadowColor,
                                topLeft = Offset(rr.left, rr.top),
                                size = androidx.compose.ui.geometry.Size(rr.width, rr.height),
                                cornerRadius = rr.topLeftCornerRadius,
                                style = shadowStroke,
                            )
                        }
                        is Outline.Generic -> drawPath(path = outline.path, color = innerShadowColor, style = shadowStroke)
                    }
                }
            }
        } else Modifier
        return@composed plate
            .then(innerEdge)
            .border(hairline.coerceAtLeast(1.dp), rim, shape)
            .litByVideo(shape)
    }

    val woodPalette = remember(woodConfig, accent) {
        resolveWoodPalette(woodConfig, accent.toArgb().toLong() and 0xFFFFFFFFL)
    }

    val tint = when (finish) {
        SurfaceFinish.TONAL -> palette.surfaceContainerHigh
        SurfaceFinish.MATTE -> palette.surfaceContainer
        SurfaceFinish.TRANSLUCENT -> base.copy(alpha = tintAlpha)
        SurfaceFinish.WOOD -> Color(woodPalette.base)
        SurfaceFinish.ANODIZED -> lerp(
            lerp(base, palette.onSurface, if (colors.isDark) 0.11f else 0.08f),
            accent,
            0.04f,
        )
        SurfaceFinish.CARBON -> lerp(
            base,
            if (colors.isDark) Color(0xFF101216) else Color(0xFF2B2F36),
            0.72f,
        )
        SurfaceFinish.BRUSHED -> lerp(base, palette.onSurface, 0.09f).copy(alpha = tintAlpha)
        SurfaceFinish.Y2K -> lerp(base, accent, 0.22f).copy(alpha = tintAlpha)
        SurfaceFinish.ACRYLIC -> lerp(base, accent, 0.08f).copy(alpha = tintAlpha)
        SurfaceFinish.FROST -> base.copy(alpha = tintAlpha)
        SurfaceFinish.PRISM -> lerp(base, accent, 0.09f).copy(alpha = tintAlpha)
        SurfaceFinish.LIQUID -> base.copy(alpha = tintAlpha)
    }

    val resolvedTint = when {
        !glassEnabled || deepPerf -> base.copy(alpha = 1f)
        solidFallback || finish.isOpaquePhysical -> tint.copy(alpha = 1f)
        tintOverride != null && finish != SurfaceFinish.TRANSLUCENT -> tintOverride
        tintOverride != null -> tintOverride.copy(alpha = tintAlpha)
        else -> tint
    }

    val radius = blurRadiusForFinish(finish, style, isOverlay)
    val noise = noiseFactorForFinish(finish)
    val flatRim = palette.onSurface.copy(alpha = if (finish == SurfaceFinish.TRANSLUCENT) 0.16f else 0.12f)

    val baseLayer = if (hasBackdrop && activeHaze != null) {
        this
            .clip(shape)
            .hazeEffect(state = activeHaze) {
                backgroundColor = base
                blurRadius = radius
                noiseFactor = noise
                tints = listOf(HazeTint(resolvedTint))
            }
    } else {
        this
            .clip(shape)
            .background(color = resolvedTint, shape = shape)
    }

    // Translucent, UMat3, Matte, disabled, or Performance Mode: zero blur/gloss, crisp hairline only.
    if (solidFallback || finish == SurfaceFinish.TRANSLUCENT || (weakChip && !finish.isOpaquePhysical)) {
        return@composed baseLayer.border(hairline, flatRim, shape)
    }

    val borderWidth = hairline.coerceAtLeast(0.75.dp)
    val rimBrush = remember(finish, colors.isDark, style, boost, accent, palette.tertiary, woodPalette) {
        val topAlpha = (style.specularTopAlpha + boost * 0.16f).coerceIn(0f, 0.72f)
        val bottomAlpha = (style.specularBottomAlpha + boost * 0.08f).coerceIn(0f, 0.40f)
        when (finish) {
            SurfaceFinish.PRISM -> Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.50f),
                0.30f to accent.copy(alpha = 0.34f),
                0.68f to palette.tertiary.copy(alpha = 0.32f),
                1f to Color.White.copy(alpha = 0.24f),
            )
            SurfaceFinish.FROST -> Brush.linearGradient(
                0f to Color.White.copy(alpha = if (colors.isDark) 0.20f else 0.48f),
                0.5f to Color.White.copy(alpha = 0.06f),
                1f to Color.Black.copy(alpha = if (colors.isDark) 0.18f else 0.08f),
            )
            SurfaceFinish.Y2K -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = 0.62f),
                0.45f to accent.copy(alpha = 0.28f),
                1f to Color.White.copy(alpha = 0.24f),
            )
            SurfaceFinish.BRUSHED -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (colors.isDark) 0.32f else 0.62f),
                0.5f to Color.White.copy(alpha = 0.08f),
                1f to Color.Black.copy(alpha = 0.34f),
            )
            SurfaceFinish.ANODIZED -> Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (colors.isDark) 0.28f else 0.56f),
                0.28f to Color.White.copy(alpha = 0.08f),
                1f to Color.Black.copy(alpha = 0.40f),
            )
            SurfaceFinish.CARBON -> Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.26f),
                0.45f to Color.White.copy(alpha = 0.05f),
                1f to accent.copy(alpha = 0.22f),
            )
            SurfaceFinish.WOOD -> Brush.verticalGradient(
                0f to Color(woodPalette.sheen).copy(alpha = 0.68f),
                0.5f to Color(woodPalette.base).copy(alpha = 0.30f),
                1f to Color(woodPalette.grain).copy(alpha = 0.85f),
            )
            else -> Brush.linearGradient(
                0f to Color.White.copy(alpha = topAlpha),
                0.35f to Color.White.copy(alpha = topAlpha * 0.28f),
                0.75f to Color.Black.copy(alpha = bottomAlpha * 0.45f),
                1f to Color.White.copy(alpha = bottomAlpha),
            )
        }
    }

    val glint = remember { mutableFloatStateOf(-1f) }
    val interactive = !isOverlay && LocalDazzitMotion.current.enabled &&
        finish == SurfaceFinish.PRISM

    // Observe initial pass without consuming taps or scrubs intended for child controls.
    val tracking = if (interactive) Modifier.trackGlassLight(glint) else Modifier

    val sheenAlpha = (style.innerSheenAlpha + boost * 0.08f).coerceIn(0f, 0.34f)
    val carbonBrush = if (finish == SurfaceFinish.CARBON) {
        remember(colors.isDark) { rememberCarbonBrush(colors.isDark) }
    } else null

    // Keep large overlays crisp and light while preserving optical depth and rim.
    if (isOverlay && (finish == SurfaceFinish.ACRYLIC || finish == SurfaceFinish.FROST)) {
        return@composed baseLayer.border(borderWidth, rimBrush, shape).litByVideo(shape)
    }

    baseLayer
        .then(tracking)
        .drawWithCache {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val white = Color.White

            val wash = when (finish) {
                SurfaceFinish.Y2K -> Brush.verticalGradient(
                    0f to white.copy(alpha = 0.34f),
                    0.47f to white.copy(alpha = 0.10f),
                    0.50f to Color.Black.copy(alpha = 0.18f),
                    0.86f to accent.copy(alpha = 0.14f),
                    1f to accent.copy(alpha = 0.26f),
                )
                SurfaceFinish.PRISM -> Brush.linearGradient(
                    0f to accent.copy(alpha = 0.24f),
                    0.35f to Color.Transparent,
                    0.65f to white.copy(alpha = 0.07f),
                    1f to palette.tertiary.copy(alpha = 0.24f),
                )
                SurfaceFinish.FROST -> Brush.linearGradient(
                    0f to white.copy(alpha = if (colors.isDark) 0.09f else 0.24f),
                    0.5f to white.copy(alpha = 0.02f),
                    1f to Color.Black.copy(alpha = if (colors.isDark) 0.08f else 0.03f),
                )
                SurfaceFinish.BRUSHED -> Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.08f),
                    0.22f to white.copy(alpha = 0.14f),
                    0.48f to Color.Transparent,
                    0.76f to white.copy(alpha = 0.10f),
                    1f to Color.Black.copy(alpha = 0.10f),
                )
                SurfaceFinish.ANODIZED -> Brush.linearGradient(
                    0f to white.copy(alpha = if (colors.isDark) 0.08f else 0.22f),
                    0.45f to Color.Transparent,
                    1f to Color.Black.copy(alpha = if (colors.isDark) 0.16f else 0.08f),
                )
                SurfaceFinish.CARBON -> Brush.verticalGradient(
                    0f to white.copy(alpha = 0.14f),
                    0.32f to Color.Transparent,
                    0.72f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.30f),
                )
                SurfaceFinish.WOOD -> {
                    val cSheen = Color(woodPalette.sheen)
                    val cGrain = Color(woodPalette.grain)
                    if (woodConfig.grain.vertical) {
                        Brush.horizontalGradient(
                            0f to cSheen.copy(alpha = 0.22f),
                            0.38f to Color.Transparent,
                            0.78f to cGrain.copy(alpha = 0.16f),
                            1f to cGrain.copy(alpha = 0.28f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to cSheen.copy(alpha = 0.24f),
                            0.36f to Color.Transparent,
                            0.80f to cGrain.copy(alpha = 0.16f),
                            1f to cGrain.copy(alpha = 0.28f),
                        )
                    }
                }
                else -> Brush.verticalGradient(
                    0f to white.copy(alpha = sheenAlpha),
                    0.38f to Color.Transparent,
                    1f to accent.copy(alpha = 0.08f),
                )
            }

            val drawLens = !isOverlay && finish == SurfaceFinish.PRISM
            val lens = if (drawLens) {
                Brush.radialGradient(
                    0f to white.copy(alpha = 0.20f),
                    0.45f to white.copy(alpha = 0.08f),
                    1f to Color.Transparent,
                    center = Offset.Zero,
                    radius = h * 1.15f,
                )
            } else null
            // Cached grain / bead-blast point clouds.
            val grainPoints = when {
                finish == SurfaceFinish.ACRYLIC && !isOverlay -> {
                    val rng = Random(27)
                    List((w * h / 220f).toInt().coerceIn(0, 700)) {
                        Offset(rng.nextFloat() * w, rng.nextFloat() * h)
                    }
                }
                finish == SurfaceFinish.ANODIZED && !isOverlay -> {
                    val rng = Random(41)
                    List((w * h / 190f).toInt().coerceIn(0, 650)) {
                        Offset(rng.nextFloat() * w, rng.nextFloat() * h)
                    }
                }
                else -> emptyList()
            }

            // Single batched path for brushed aluminum hairlines.
            val brushedPath = if (finish == SurfaceFinish.BRUSHED && !isOverlay) {
                Path().apply {
                    val step = (2.5f * density).coerceAtLeast(3f)
                    var y = 0f
                    while (y < h) {
                        moveTo(0f, y)
                        lineTo(w, y)
                        y += step
                    }
                }
            } else null

            // Cached organic wood grain paths (primary cathedral fibers + fine secondary lines).
            var woodPrimary: Path? = null
            var woodFine: Path? = null
            if (finish == SurfaceFinish.WOOD) {
                val cfg = woodConfig.grain
                val primary = Path()
                val fine = Path()
                val span = if (cfg.vertical) w else h
                val length = if (cfg.vertical) h else w
                val baseStep = (if (cfg.vertical) 6f else 5.5f) * density / cfg.density
                val step = baseStep.coerceAtLeast(3f)
                val segCount = (length / 18f).toInt().coerceIn(6, 26)
                val knotX = length * 0.72f
                val knotY = span * 0.48f
                val hasKnot = cfg == WoodGrain.BOLD && span > 24f && length > 48f
                var idx = 0
                var pos = 0f
                while (pos <= span + step) {
                    val target = if (idx % 3 == 0) primary else fine
                    val seed = idx * 0.87f
                    val amp = (1.6f + (idx % 4) * 0.75f) * density
                    val freq1 = (2f * PI / (length * 0.85f).coerceAtLeast(24f)).toFloat()
                    val freq2 = freq1 * 2.15f
                    for (s in 0..segCount) {
                        val along = length * (s.toFloat() / segCount)
                        var wave = sin(along * freq1 + seed) * amp + sin(along * freq2 + seed * 1.6f) * (amp * 0.38f)
                        if (hasKnot) {
                            val da = (along - knotX) / (18f * density)
                            val dp = (pos - knotY) / (8f * density)
                            val d2 = da * da + dp * dp
                            if (d2 < 3.2f) {
                                val sign = if (pos >= knotY) 1f else -1f
                                wave += sign * (3.8f * density) / (1f + d2)
                            }
                        }
                        val px = if (cfg.vertical) pos + wave else along
                        val py = if (cfg.vertical) along else pos + wave
                        if (s == 0) target.moveTo(px, py) else target.lineTo(px, py)
                    }
                    idx++
                    pos += step
                }
                woodPrimary = primary
                woodFine = fine
            }

            // Keep dark type readable on ebony and carbon, and light type on maple.
            val surfaceWash = when {
                finish == SurfaceFinish.CARBON && !colors.isDark -> 0.64f
                finish != SurfaceFinish.WOOD -> 0f
                colors.isDark -> ((tint.luminance() - 0.08f) * 1.25f).coerceIn(0f, 0.56f)
                else -> (0.68f - tint.luminance()).coerceIn(0f, 0.65f)
            }
            val woodGrainColor = Color(woodPalette.grain)
            val woodSheenColor = Color(woodPalette.sheen)
            val primaryStroke = Stroke(width = (1.25f * density).coerceAtLeast(1f))
            val fineStroke = Stroke(width = (0.7f * density).coerceAtLeast(0.75f))
            val brushStroke = Stroke(width = 1f)
            val grainContrast = woodConfig.grain.contrast
            val chamferInset = (1.1f * density).coerceAtLeast(1f)

            onDrawBehind {
                if (carbonBrush != null) {
                    drawRect(brush = carbonBrush)
                }
                drawRect(wash)

                when (finish) {
                    SurfaceFinish.ACRYLIC -> {
                        if (grainPoints.isNotEmpty()) {
                            drawPoints(grainPoints, PointMode.Points, white.copy(alpha = 0.09f), 1f)
                        }
                    }
                    SurfaceFinish.ANODIZED -> {
                        if (grainPoints.isNotEmpty()) {
                            drawPoints(grainPoints, PointMode.Points, white.copy(alpha = if (colors.isDark) 0.06f else 0.14f), 1f)
                        }
                        drawLine(
                            color = white.copy(alpha = if (colors.isDark) 0.18f else 0.38f),
                            start = Offset(0f, chamferInset),
                            end = Offset(w, chamferInset),
                            strokeWidth = 1f,
                        )
                    }
                    SurfaceFinish.BRUSHED -> {
                        if (brushedPath != null) {
                            drawPath(brushedPath, white.copy(alpha = if (colors.isDark) 0.07f else 0.15f), style = brushStroke)
                        }
                    }
                    SurfaceFinish.WOOD -> {
                        if (woodFine != null) {
                            drawPath(woodFine, woodGrainColor.copy(alpha = grainContrast * 0.55f), style = fineStroke)
                        }
                        if (woodPrimary != null) {
                            drawPath(woodPrimary, woodGrainColor.copy(alpha = grainContrast), style = primaryStroke)
                        }
                        drawLine(
                            color = woodSheenColor.copy(alpha = 0.28f),
                            start = Offset(0f, chamferInset),
                            end = Offset(w, chamferInset),
                            strokeWidth = 1f,
                        )
                    }
                    else -> Unit
                }

                if (surfaceWash > 0f) drawRect(base.copy(alpha = surfaceWash))
                if (lens != null) {
                    val x = if (interactive && glint.floatValue >= 0f) glint.floatValue else w * 0.18f
                    translate(left = x) {
                        drawRect(lens, topLeft = Offset(-x, 0f), size = size)
                    }
                }
            }
        }
        .border(borderWidth, rimBrush, shape)
        .then(if (finish.isOpaquePhysical) Modifier else Modifier.litByVideo(shape))
}

private fun Modifier.trackGlassLight(glint: androidx.compose.runtime.MutableFloatState) = pointerInput(glint) {
    awaitEachGesture {
        val down = awaitFirstDown(false, PointerEventPass.Initial)
        try {
            glint.floatValue = down.position.x
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val finger = event.changes.firstOrNull { it.id == down.id && it.pressed } ?: break
                glint.floatValue = finger.position.x
            }
        } finally {
            glint.floatValue = -1f
        }
    }
}

/** Shade the glyph mask, never the icon button's rectangular bounds. */
internal fun Modifier.glassIconShadow(): Modifier = composed {
    if (Build.VERSION.SDK_INT < 31 || !liquidSurfaceActive() || rememberHigSurfacePolicy().skipBlur) {
        return@composed this
    }
    val shadow = remember {
        cachedIconShadowEffect ?: run {
            val mask = android.graphics.RenderEffect.createColorFilterEffect(
                android.graphics.BlendModeColorFilter(GlassTextShadow.color.toArgb(), android.graphics.BlendMode.SRC_IN),
            )
            val halo = android.graphics.RenderEffect.createBlurEffect(
                GlassTextShadow.blurRadius, GlassTextShadow.blurRadius, mask, android.graphics.Shader.TileMode.DECAL,
            )
            android.graphics.RenderEffect.createBlendModeEffect(
                halo, android.graphics.RenderEffect.createOffsetEffect(0f, 0f), android.graphics.BlendMode.SRC_OVER,
            ).asComposeRenderEffect().also { cachedIconShadowEffect = it }
        }
    }
    graphicsLayer { renderEffect = shadow }
}

/** A sibling backdrop keeps glyphs, album art and press feedback outside the shader. */
@Composable
internal fun NavigationGlass(
    modifier: Modifier,
    shape: Shape,
    corner: Dp? = null,
    style: LiquidGlassStyle = LiquidGlassStyle.NavPill,
    hazeState: HazeState? = LocalHigHazeState.current,
    contentAlignment: androidx.compose.ui.Alignment = androidx.compose.ui.Alignment.TopStart,
    fallback: Modifier? = null,
    lightVelocity: () -> Offset = { Offset.Zero },
    content: @Composable BoxScope.() -> Unit,
) {
    val liquid = liquidSurfaceActive()
    val colors = rememberHigColors()
    val live = liquid && hazeState != null && !rememberHigSurfacePolicy().skipBlur
    val shell = when {
        live -> modifier.clip(shape).border(1.2.dp, liquidRimBrush(colors.isDark), shape)
        !liquid && fallback != null -> modifier.then(fallback)
        else -> modifier.higLiquidGlass(style, shape, hazeState, corner = corner, lightVelocity = lightVelocity)
    }
    Box(shell, contentAlignment = contentAlignment) {
        if (live && hazeState != null) {
            GlassBackdrop(Modifier.matchParentSize(), hazeState, shape, corner, style, lightVelocity)
        }
        if (liquid) {
            CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(shadow = GlassTextShadow)) {
                content()
            }
        } else content()
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun GlassBackdrop(
    modifier: Modifier,
    source: HazeState,
    shape: Shape,
    corner: Dp?,
    style: LiquidGlassStyle,
    lightVelocity: () -> Offset = { Offset.Zero },
) {
    val base = glassSceneColor()
    val colors = rememberHigColors()
    val overlay = style == LiquidGlassStyle.Overlay
    val transparency = LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    // Compile once per plate. The mutable uniforms must never be shared across windows.
    val lens = if (Build.VERSION.SDK_INT >= 33) remember {
        if (lensCompilationFailed) null else runCatching {
            RuntimeShader(LiquidGlassAgsl.SHADER_SRC)
        }.onFailure {
            lensCompilationFailed = true
            android.util.Log.w("DazzGlass", "Lens unavailable, using fallback", it)
        }.getOrNull()
    } else null
    val layer = when {
        Build.VERSION.SDK_INT >= 33 && lens != null ->
            modifier.refract(lens, shape, corner, colors.isDark, transparency, lightVelocity)
        Build.VERSION.SDK_INT >= 31 -> modifier.vibrantBackdrop()
        else -> modifier
    }
    val tintList = if (lens != null) {
        // AGSL applies the 12%–18% adaptive luminance tint per pixel; skip double-tint wash.
        emptyList()
    } else {
        val adaptiveAlpha = adaptiveLiquidTintAlpha(
            luminance = if (colors.isDark) 0.55f else 0.45f,
            isDark = colors.isDark,
            transparency = transparency,
        )
        val tintColor = if (colors.isDark) Color(0xFF0A0A0F) else Color(0xFFF7F7FC)
        listOf(HazeTint(tintColor.copy(alpha = adaptiveAlpha)))
    }
    val input = remember(overlay) { if (overlay) HazeInputScale.Fixed(0.5f) else HazeInputScale.None }
    Box(layer.hazeEffect(state = source) {
        // Only downsample the blurred scene. The lens, rim and content stay at native resolution.
        inputScale = input
        backgroundColor = base
        blurRadius = blurRadiusForFinish(SurfaceFinish.LIQUID, style, overlay)
        noiseFactor = 0f
        tints = tintList
        fallbackTint = HazeTint(base.copy(alpha = 0.80f))
    })
}

@RequiresApi(31)
@Composable
private fun Modifier.vibrantBackdrop(): Modifier {
    val saturation = remember {
        val matrix = android.graphics.ColorMatrix().apply { setSaturation(GlassSaturation) }
        android.graphics.RenderEffect.createColorFilterEffect(
            android.graphics.ColorMatrixColorFilter(matrix),
        ).asComposeRenderEffect()
    }
    return graphicsLayer { renderEffect = saturation }
}

@RequiresApi(33)
@Composable
private fun Modifier.refract(
    shader: RuntimeShader,
    shape: Shape,
    corner: Dp?,
    isDark: Boolean,
    transparency: Float,
    lightVelocity: () -> Offset,
): Modifier {
    val direction = LocalLayoutDirection.current
    val latestIsDark by rememberUpdatedState(isDark)
    val latestTintScale by rememberUpdatedState(liquidTintScale(transparency))
    val latestLightVelocity by rememberUpdatedState(lightVelocity)
    val plateLayer: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = remember(shader, shape, corner, direction) {
        var lastSize = androidx.compose.ui.geometry.Size.Zero
        var lastDensity = 0f
        var lastIsDark = latestIsDark
        var lastTintScaleQ = -1
        var lastTiltXQ = Int.MIN_VALUE
        var lastTiltYQ = Int.MIN_VALUE
        var cachedEffect: androidx.compose.ui.graphics.RenderEffect? = null
        val applyLens: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
            if (size.minDimension > 0f) {
                val currentIsDark = latestIsDark
                val currentTintScale = latestTintScale
                val vel = latestLightVelocity()
                val tilt = velocityToLightTilt(vel.x, vel.y)
                val tiltXQ = (tilt.x * 20f).roundToInt()
                val tiltYQ = (tilt.y * 20f).roundToInt()
                val tintScaleQ = (currentTintScale * 50f).roundToInt()
                val geometryChanged = size != lastSize || density != lastDensity
                val uniformsChanged = currentIsDark != lastIsDark ||
                    tintScaleQ != lastTintScaleQ ||
                    tiltXQ != lastTiltXQ ||
                    tiltYQ != lastTiltYQ
                if (geometryChanged || uniformsChanged || cachedEffect == null) {
                    if (geometryChanged) {
                        lastSize = size
                        lastDensity = density
                        val radius = size.minDimension / 2f
                        val curve = corner?.toPx() ?: when (shape) {
                            is ContinuousRoundedShape -> shape.radius.toPx()
                            else -> when (val outline = shape.createOutline(size, direction, this)) {
                                is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
                                is Outline.Rectangle -> 0f
                                else -> radius
                            }
                        }
                        val rimPx = minOf(LIQUID_RIM_WIDTH_DP.dp.toPx(), radius)
                        val dispPxWidth = minOf(LIQUID_DISPERSION_WIDTH_DP.dp.toPx(), rimPx)
                        val shadowPx = minOf(LIQUID_INNER_SHADOW_DP.dp.toPx().coerceAtLeast(0.5f), rimPx)
                        shader.setFloatUniform("resolution", size.width, size.height)
                        shader.setFloatUniform("cornerRadius", curve.coerceIn(0f, radius))
                        shader.setFloatUniform("rimWidth", rimPx)
                        shader.setFloatUniform("dispWidth", dispPxWidth)
                        shader.setFloatUniform("dispPx", LIQUID_DISPERSION_PX)
                        shader.setFloatUniform("innerShadowWidth", shadowPx)
                        shader.setFloatUniform("saturation", GlassSaturation)
                        shader.setFloatUniform("topOnly", if (shape is ContinuousRoundedShape && shape.topOnly) 1f else 0f)
                    }
                    lastIsDark = currentIsDark
                    lastTintScaleQ = tintScaleQ
                    lastTiltXQ = tiltXQ
                    lastTiltYQ = tiltYQ
                    shader.setFloatUniform("lightTilt", tiltXQ / 20f, tiltYQ / 20f)
                    shader.setFloatUniform("isDark", if (currentIsDark) 1f else 0f)
                    shader.setFloatUniform("tintScale", tintScaleQ / 50f)
                    cachedEffect = android.graphics.RenderEffect
                        .createRuntimeShaderEffect(shader, "inputShader").asComposeRenderEffect()
                }
            }
            renderEffect = cachedEffect
        }
        applyLens
    }
    return graphicsLayer(plateLayer)
}
