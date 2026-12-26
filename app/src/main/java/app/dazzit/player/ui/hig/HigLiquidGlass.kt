package app.dazzit.player.ui.hig

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableFloatStateOf
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.ui.theme.LocalDazzitMotion
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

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
        blurRadius = 16.dp,
        darkTintAlpha = 0.56f,
        lightTintAlpha = 0.68f,
        specularTopAlpha = 0.30f,
        specularBottomAlpha = 0.08f,
        innerSheenAlpha = 0.14f,
    ),

    /** Floating miniplayer bars sitting above scrolled artwork. */
    MiniPlayer(
        blurRadius = 18.dp,
        darkTintAlpha = 0.64f,
        lightTintAlpha = 0.76f,
        specularTopAlpha = 0.24f,
        specularBottomAlpha = 0.06f,
        innerSheenAlpha = 0.10f,
    ),

    /** Elevated dialogs, pickers, and transient overlays. */
    Overlay(
        blurRadius = 18.dp,
        darkTintAlpha = 0.76f,
        lightTintAlpha = 0.86f,
        specularTopAlpha = 0.28f,
        specularBottomAlpha = 0.07f,
        innerSheenAlpha = 0.0f,
    ),
}

/**
 * API 33+ AGSL refraction shader source for future real-time Snell lens bending & RGB dispersion.
 *
 * Intentionally kept standalone and un-chained in the default pill modifier until physical-device
 * GPU frame-pacing benchmarks confirm budget on low-end DAP hardware (e.g. Surfans).
 * See `docs/LIQUID-GLASS-HANDOFF.md` for the upgrade path.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
object LiquidGlassAgsl {
    const val SHADER_SRC: String = """
        uniform shader inputShader;
        uniform vec2 resolution;
        uniform float cornerRadius;
        uniform float refractionAmount;

        float sdRoundedBox(vec2 p, vec2 b, float r) {
            vec2 q = abs(p) - b + r;
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }

        vec4 main(vec2 fragCoord) {
            vec2 center = resolution * 0.5;
            vec2 p = fragCoord - center;
            vec2 halfSize = max(center - 1.0, vec2(1.0));
            float d = sdRoundedBox(p, halfSize, cornerRadius);

            vec2 normal = vec2(0.0);
            if (d < 0.0) {
                float eps = 1.0;
                float dx = sdRoundedBox(p + vec2(eps, 0.0), halfSize, cornerRadius) -
                           sdRoundedBox(p - vec2(eps, 0.0), halfSize, cornerRadius);
                float dy = sdRoundedBox(p + vec2(0.0, eps), halfSize, cornerRadius) -
                           sdRoundedBox(p - vec2(0.0, eps), halfSize, cornerRadius);
                vec2 g = vec2(dx, dy);
                float len = max(length(g), 0.0001);
                normal = g / len;
            }

            float edgeFactor = smoothstep(-28.0, 0.0, d);
            vec2 refractPx = normal * edgeFactor * refractionAmount;
            float r = inputShader.eval(fragCoord + refractPx + normal * 0.85).r;
            float g = inputShader.eval(fragCoord + refractPx).g;
            float b = inputShader.eval(fragCoord + refractPx - normal * 0.85).b;
            vec4 refracted = vec4(r, g, b, 1.0);

            float rim = smoothstep(-2.2, 0.0, d) * (1.0 - smoothstep(0.0, 2.5, d));
            vec2 lightDir = normalize(vec2(-0.6, -0.8));
            float spec = max(0.0, dot(normal, lightDir)) * rim;
            return refracted + vec4(1.0) * (spec * 0.42);
        }
    """

    fun createShader(): RuntimeShader = RuntimeShader(SHADER_SRC)
}

/** Controls whether Liquid Glass blur, sheen, and Fresnel rim are active across both app shells. */
val LocalSurfaceFinish = staticCompositionLocalOf { SurfaceFinish.LIQUID }
val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

/** Global glass opacity multiplier (`0.2f..1.0f`, default `0.7f`) shared across glass modes. */
val LocalGlassTransparency = staticCompositionLocalOf { 0.7f }

fun scaleGlassAlpha(baseAlpha: Float, transparency: Float): Float =
    (baseAlpha * transparency.coerceIn(0.2f, 1.0f)).coerceIn(0.08f, 1.0f)

/**
 * Applies a layered Liquid Glass surface compatible with both `Daxx` and `Obby` shells:
 * 1. Frosted Haze backdrop blur when [LocalHigHazeState] (or [hazeState]) is active.
 * 2. Curved inner luminance sheen simulating light pooling across a glass lens (compact pills/bars only).
 * 3. Diagonal Fresnel specular rim hairline (bright top-left → soft bottom-right).
 *
 * Automatically degrades to a flat translucent tint + hairline stroke under
 * [LocalDeepPerformanceMode] or [LowEndChipsetProfile.disableHeavyBlur].
 */
fun Modifier.higLiquidGlass(
    style: LiquidGlassStyle,
    shape: Shape,
    hazeState: HazeState? = null,
    tintOverride: Color? = null,
    glintBoost: Float = 0f,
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
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val finish = LocalSurfaceFinish.current
    val palette = MaterialTheme.colorScheme
    val accent = palette.primary
    val base = palette.surface
    val optical = finish in setOf(SurfaceFinish.LIQUID, SurfaceFinish.ACRYLIC, SurfaceFinish.FROST, SurfaceFinish.PRISM)
    val isOverlay = style == LiquidGlassStyle.Overlay
    val skipBlur = deepPerf || weakChip || !glassEnabled || !optical
    val boost = glintBoost.coerceIn(0f, 1f)
    val baseTintAlpha = if (colors.isDark) style.darkTintAlpha else style.lightTintAlpha
    val tintAlpha = if (glassEnabled) scaleGlassAlpha(baseTintAlpha, glassTransparency) else 1f
    val rawRadius = when (finish) {
        SurfaceFinish.FROST -> 20.dp
        SurfaceFinish.ACRYLIC -> 14.dp
        SurfaceFinish.PRISM -> 8.dp
        else -> style.blurRadius
    }
    val radius = if (isOverlay) rawRadius.coerceAtMost(18.dp) else rawRadius
    val tint = when (finish) {
        SurfaceFinish.TONAL -> palette.surfaceContainerHigh
        SurfaceFinish.MATTE -> palette.surfaceContainer
        SurfaceFinish.BRUSHED -> lerp(base, palette.onSurface, 0.09f).copy(alpha = tintAlpha)
        SurfaceFinish.Y2K -> lerp(base, accent, 0.20f).copy(alpha = tintAlpha)
        SurfaceFinish.ACRYLIC -> lerp(base, accent, 0.12f).copy(
            alpha = if (glassEnabled) scaleGlassAlpha(0.78f, glassTransparency) else 1f,
        )
        SurfaceFinish.FROST -> base.copy(
            alpha = if (glassEnabled) scaleGlassAlpha(0.84f, glassTransparency) else 1f,
        )
        else -> lerp(base, accent, 0.06f).copy(alpha = tintAlpha)
    }
    val solidFinish = finish == SurfaceFinish.TONAL || finish == SurfaceFinish.MATTE
    val resolvedTint = when {
        !glassEnabled || deepPerf || weakChip || solidFinish -> tint.copy(alpha = 1f)
        tintOverride != null -> tintOverride
        skipBlur || activeHaze == null -> tint.copy(
            alpha = scaleGlassAlpha(0.96f, glassTransparency).coerceAtLeast(0.55f),
        )
        else -> tint
    }
    val glint = remember { mutableFloatStateOf(-1f) }
    val interactive = !isOverlay && !skipBlur && LocalDazzitMotion.current.enabled &&
        (finish == SurfaceFinish.LIQUID || finish == SurfaceFinish.PRISM)

    val rimBrush = remember(colors.isDark, style, boost) {
        val topAlpha = (style.specularTopAlpha + boost * 0.16f).coerceIn(0f, 0.65f)
        val bottomAlpha = (style.specularBottomAlpha + boost * 0.06f).coerceIn(0f, 0.35f)
        val rimColor = if (colors.isDark) Color.White else Color.Black
        val topHighlight = Color.White
        Brush.linearGradient(
            0f to topHighlight.copy(alpha = topAlpha),
            0.35f to rimColor.copy(alpha = topAlpha * 0.35f),
            0.70f to rimColor.copy(alpha = bottomAlpha * 0.65f),
            1f to rimColor.copy(alpha = bottomAlpha),
        )
    }

    val sheenAlpha = (style.innerSheenAlpha + boost * 0.08f).coerceIn(0f, 0.32f)
    val baseLayer = if (activeHaze != null && !skipBlur) {
        val hazeStyle = remember(base, resolvedTint, radius) {
            HazeStyle(
                backgroundColor = base,
                tint = HazeTint(resolvedTint),
                blurRadius = radius,
            )
        }
        this
            .clip(shape)
            .hazeEffect(state = activeHaze, style = hazeStyle)
    } else {
        this
            .clip(shape)
            .background(color = resolvedTint, shape = shape)
    }

    val flatRim = palette.onSurface.copy(alpha = 0.12f)
    if (!glassEnabled || deepPerf || weakChip || solidFinish) {
        return@composed baseLayer.border(hairline, flatRim, shape)
    }
    val borderWidth = hairline.coerceAtLeast(0.75.dp)
    // Skip redundant inner sheen, grain, lens radial, and pointer tracking on large overlays.
    if (isOverlay && (finish == SurfaceFinish.LIQUID || finish == SurfaceFinish.ACRYLIC || finish == SurfaceFinish.FROST)) {
        return@composed baseLayer.border(borderWidth, rimBrush, shape)
    }
    // Observe the initial pass without consuming taps or scrubs intended for the controls.
    val tracking = if (!interactive) Modifier else Modifier.pointerInput(finish) {
        awaitEachGesture {
            val down = awaitFirstDown(false, androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            try {
                glint.floatValue = down.position.x
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val finger = event.changes.firstOrNull { it.id == down.id && it.pressed } ?: break
                    glint.floatValue = finger.position.x
                }
            } finally {
                glint.floatValue = -1f
            }
        }
    }
    val drawLens = !isOverlay && (finish == SurfaceFinish.LIQUID || finish == SurfaceFinish.PRISM)
    baseLayer.then(tracking).drawWithCache {
        val white = Color.White
        val wash = when (finish) {
            SurfaceFinish.Y2K -> Brush.verticalGradient(
                0f to white.copy(0.30f), 0.48f to white.copy(0.10f),
                0.50f to Color.Black.copy(0.16f), 1f to accent.copy(0.19f),
            )
            SurfaceFinish.PRISM -> Brush.linearGradient(listOf(
                accent.copy(0.24f), Color.Transparent, palette.tertiary.copy(0.23f),
            ))
            SurfaceFinish.BRUSHED -> Brush.horizontalGradient(listOf(
                Color.Transparent, white.copy(0.14f), Color.Transparent, white.copy(0.07f),
            ))
            else -> Brush.verticalGradient(
                0f to white.copy(sheenAlpha), 0.38f to Color.Transparent,
                0.86f to Color.Transparent, 1f to accent.copy(0.10f),
            )
        }
        val lens = if (drawLens) {
            Brush.radialGradient(
                listOf(white.copy(0.23f), Color.Transparent),
                center = Offset.Zero, radius = size.height.coerceAtLeast(1f) * 1.7f,
            )
        } else null
        val grain = if (finish == SurfaceFinish.ACRYLIC && !isOverlay) {
            val random = kotlin.random.Random(27)
            List((size.width * size.height / 180f).toInt().coerceIn(0, 900)) {
                Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
            }
        } else {
            emptyList()
        }
        onDrawBehind {
            drawRect(wash)
            if (grain.isNotEmpty()) drawPoints(grain, androidx.compose.ui.graphics.PointMode.Points, white.copy(0.11f), 1f)
            if (finish == SurfaceFinish.BRUSHED) {
                for (y in 0 until size.height.toInt() step 3) {
                    drawLine(white.copy(0.07f), Offset(0f, y.toFloat()), Offset(size.width, y.toFloat()))
                }
            }
            if (lens != null) {
                val x = if (interactive && glint.floatValue >= 0f) glint.floatValue else size.width * 0.18f
                translate(left = x) {
                    drawRect(lens, topLeft = Offset(-x, 0f), size = size)
                }
            }
        }
    }.border(borderWidth, rimBrush, shape)
}
