package app.dazzit.player.ui.hig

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
        blurRadius = 22.dp,
        darkTintAlpha = 0.56f,
        lightTintAlpha = 0.68f,
        specularTopAlpha = 0.30f,
        specularBottomAlpha = 0.08f,
        innerSheenAlpha = 0.14f,
    ),

    /** Floating miniplayer bars sitting above scrolled artwork. */
    MiniPlayer(
        blurRadius = 26.dp,
        darkTintAlpha = 0.64f,
        lightTintAlpha = 0.76f,
        specularTopAlpha = 0.24f,
        specularBottomAlpha = 0.06f,
        innerSheenAlpha = 0.10f,
    ),

    /** Elevated dialogs, pickers, and transient overlays. */
    Overlay(
        blurRadius = 32.dp,
        darkTintAlpha = 0.76f,
        lightTintAlpha = 0.86f,
        specularTopAlpha = 0.28f,
        specularBottomAlpha = 0.07f,
        innerSheenAlpha = 0.12f,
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
val LocalLiquidGlassEnabled = staticCompositionLocalOf { true }

/**
 * Applies a layered Liquid Glass surface compatible with both `Daxx` and `Obby` shells:
 * 1. Frosted Haze backdrop blur when [LocalHigHazeState] (or [hazeState]) is active.
 * 2. Curved inner luminance sheen simulating light pooling across a glass lens.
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
    val skipBlur = deepPerf || weakChip || !glassEnabled
    val boost = glintBoost.coerceIn(0f, 1f)

    val base = if (colors.isDark) Color(0xFF17181E) else Color(0xFFF6F7FA)
    val tintAlpha = if (colors.isDark) style.darkTintAlpha else style.lightTintAlpha
    val resolvedTint = tintOverride ?: base.copy(alpha = tintAlpha)

    val rimBrush = remember(colors.isDark, style, boost) {
        val topAlpha = (style.specularTopAlpha + boost * 0.16f).coerceIn(0f, 0.65f)
        val bottomAlpha = (style.specularBottomAlpha + boost * 0.06f).coerceIn(0f, 0.35f)
        val rimColor = if (colors.isDark) Color.White else Color.Black
        val topHighlight = if (colors.isDark) Color.White else Color.White
        Brush.linearGradient(
            0f to topHighlight.copy(alpha = topAlpha),
            0.35f to rimColor.copy(alpha = topAlpha * 0.35f),
            0.70f to rimColor.copy(alpha = bottomAlpha * 0.65f),
            1f to rimColor.copy(alpha = bottomAlpha),
        )
    }

    val sheenAlpha = (style.innerSheenAlpha + boost * 0.08f).coerceIn(0f, 0.32f)
    val baseLayer = if (activeHaze != null && !skipBlur) {
        val hazeStyle = remember(base, resolvedTint, style.blurRadius) {
            HazeStyle(
                backgroundColor = base,
                tint = HazeTint(resolvedTint),
                blurRadius = style.blurRadius,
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

    val sheenLayer = if (skipBlur) {
        baseLayer
    } else {
        baseLayer.drawWithCache {
            val topGlow = Brush.verticalGradient(
                0f to Color.White.copy(alpha = sheenAlpha),
                0.48f to Color.White.copy(alpha = sheenAlpha * 0.18f),
                1f to Color.Transparent,
            )
            val cornerGlow = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = sheenAlpha * 0.72f),
                    Color.Transparent,
                ),
                center = Offset(size.width * 0.18f, size.height * 0.08f),
                radius = size.maxDimension * 0.55f,
            )
            onDrawBehind {
                drawRect(topGlow)
                drawRect(cornerGlow)
            }
        }
    }

    if (glassEnabled) {
        sheenLayer.border(width = hairline.coerceAtLeast(0.75.dp), brush = rimBrush, shape = shape)
    } else {
        val flatRim = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
        sheenLayer.border(width = hairline, color = flatRim, shape = shape)
    }
}
