package app.dazzit.player.ui.hig

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.litByVideo
import app.dazzit.player.ui.theme.InterFontFamily
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

/**
 * 8pt Apple HIG spacing grid with 4dp half-step and 44dp minimum touch target.
 */
object HigSpacing {
    val half: Dp = 4.dp
    val x1: Dp = 8.dp
    val x2: Dp = 16.dp
    val x3: Dp = 24.dp
    val x4: Dp = 32.dp
    val x5: Dp = 40.dp
    val x6: Dp = 48.dp
    val minTouch: Dp = 44.dp
}

/**
 * Continuous squircle corner radius tokens following modern iOS/macOS conventions.
 */
object HigRadius {
    val control: Dp = 10.dp
    val group: Dp = 12.dp
    val menu: Dp = 14.dp
    val sheet: Dp = 16.dp
}

/**
 * Adaptive 1-physical-pixel hairline border/separator thickness.
 */
@Composable
fun higHairline(): Dp = (1f / LocalDensity.current.density).dp

/**
 * Adaptive iOS/macOS semantic color palette. Control accents follow the active
 * [MaterialTheme.colorScheme.primary] so XMB color themes stay honored.
 */
@Immutable
data class HigColors(
    val isDark: Boolean,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    val groupedBackground: Color,
    val secondaryGroupedBackground: Color,
    val tertiaryGroupedBackground: Color,
    val fill: Color,
    val systemGreen: Color,
    val systemRed: Color,
    val accent: Color,
)

@Composable
fun rememberHigColors(): HigColors {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val accent = scheme.primary
    return remember(isDark, accent) {
        if (isDark) {
            HigColors(
                isDark = true,
                label = Color(0xFFFFFFFF),
                secondaryLabel = Color(0x99EBEBF5),
                tertiaryLabel = Color(0x4DEBEBF5),
                separator = Color(0x99545458),
                groupedBackground = Color(0xFF000000),
                secondaryGroupedBackground = Color(0xFF1C1C1E),
                tertiaryGroupedBackground = Color(0xFF2C2C2E),
                fill = Color(0x52787880),
                systemGreen = Color(0xFF30D158),
                systemRed = Color(0xFFFF453A),
                accent = accent,
            )
        } else {
            HigColors(
                isDark = false,
                label = Color(0xFF000000),
                secondaryLabel = Color(0xCC3C3C43),
                tertiaryLabel = Color(0x4D3C3C43),
                separator = Color(0x4A3C3C43),
                groupedBackground = Color(0xFFF2F2F7),
                secondaryGroupedBackground = Color(0xFFFFFFFF),
                tertiaryGroupedBackground = Color(0xFFF2F2F7),
                fill = Color(0x29787880),
                systemGreen = Color(0xFF34C759),
                systemRed = Color(0xFFFF3B30),
                accent = accent,
            )
        }
    }
}

/**
 * Apple Dynamic Type hierarchy mapped onto the bundled [InterFontFamily]
 * (clean-room stand-in for SF Pro, which cannot be bundled on non-Apple platforms).
 */
object HigType {
    val largeTitle = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 41.sp,
        letterSpacing = 0.37.sp,
    )
    val title1 = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = 0.36.sp,
    )
    val title2 = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.35.sp,
    )
    val title3 = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = 0.38.sp,
    )
    val headline = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.43).sp,
    )
    val body = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.43).sp,
    )
    val callout = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.32).sp,
    )
    val subheadline = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.24).sp,
    )
    val footnote = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.08).sp,
    )
    val caption1 = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.sp,
    )
    val caption2 = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.07.sp,
    )
}

/**
 * Translucent surface material densities matching iOS/macOS vibrancy tiers.
 */
enum class HigMaterial(
    val lightAlpha: Float,
    val darkAlpha: Float,
    val blurRadius: Dp,
) {
    UltraThin(lightAlpha = 0.65f, darkAlpha = 0.62f, blurRadius = 10.dp),
    Thin(lightAlpha = 0.78f, darkAlpha = 0.74f, blurRadius = 14.dp),
    Regular(lightAlpha = 0.92f, darkAlpha = 0.90f, blurRadius = 18.dp),
    Thick(lightAlpha = 0.96f, darkAlpha = 0.94f, blurRadius = 20.dp),
}

val LocalHigHazeState = staticCompositionLocalOf<HazeState?> { null }

fun Modifier.higBlurSource(hazeState: HazeState): Modifier =
    this.hazeSource(state = hazeState)

fun HigMaterial.tintColor(isDark: Boolean, transparency: Float = 1f): Color {
    val base = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val baseAlpha = if (isDark) darkAlpha else lightAlpha
    val alpha = if (transparency >= 0.999f) baseAlpha else scaleGlassAlpha(baseAlpha, transparency)
    return base.copy(alpha = alpha)
}

/**
 * Shared surface tint resolver keeping sheets, dialogs, popovers, and material modifiers
 * consistent across opaque (deep perf / Tonal / Matte / glass-off) and translucent modes.
 */
internal fun resolveHigSurfaceColor(
    material: HigMaterial,
    isDark: Boolean,
    policy: HigSurfacePolicy,
    minTranslucentAlpha: Float = 0.55f,
    enforceMinAlpha: Boolean = false,
    solidBaseColor: Color? = null,
): Color {
    val fallback = solidBaseColor ?: material.tintColor(isDark, 1f)
    if (policy.solidSurface) return fallback.copy(alpha = 1f)
    val base = if (solidBaseColor != null) {
        solidBaseColor.copy(alpha = if (isDark) material.darkAlpha else material.lightAlpha)
    } else {
        material.tintColor(isDark, 0.7f)
    }
    val alpha = cardOpacity(base.alpha.coerceAtLeast(minTranslucentAlpha), policy.cardTransparency)
    return base.copy(alpha = if (enforceMinAlpha) alpha.coerceAtLeast(minTranslucentAlpha) else alpha)
}

/**
 * Applies a frosted-glass HIG material surface using Haze backdrop blur when a
 * [HazeState] is provided (or available via [LocalHigHazeState]) and blur is permitted by
 * [rememberHigSurfacePolicy]; otherwise falls back cleanly to a consistent tint + hairline border.
 * Optional [blurProgress] (`0f..1f`) scales blur radius and tint smoothly during popup enter/exit.
 */
@OptIn(ExperimentalHazeApi::class)
fun Modifier.higMaterial(
    material: HigMaterial,
    shape: Shape,
    hazeState: HazeState? = null,
    blurProgress: Float = 1f,
    minTranslucentAlpha: Float = 0.55f,
    enforceMinAlpha: Boolean = false,
): Modifier = composed {
    val colors = rememberHigColors()
    val hairline = higHairline()
    val activeHaze = hazeState ?: LocalHigHazeState.current
    val policy = rememberHigSurfacePolicy()
    val finish = LocalSurfaceFinish.current
    val glassEnabled = LocalLiquidGlassEnabled.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    if (!finish.usesBlur || finish == app.dazzit.player.data.SurfaceFinish.LIQUID) {
        return@composed this.higLiquidGlass(
            style = LiquidGlassStyle.Overlay,
            shape = shape,
            hazeState = activeHaze,
            blurProgress = blurProgress,
            minTranslucentAlpha = minTranslucentAlpha,
            enforceMinAlpha = enforceMinAlpha,
        )
    }
    val progress = blurProgress.coerceIn(0f, 1f)
    val borderColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.Black.copy(alpha = 0.06f)
    }
    val nestedInBlur = LocalInsideHazeSurface.current || LocalInPopupGlass.current
    val canBlur = activeHaze != null && glassEnabled && finish.usesBlur && !policy.skipBlur && !nestedInBlur
    if (canBlur && activeHaze != null) {
        val step = quantizeBlurStep(progress, 8)
        val stepFraction = step / 8f
        val targetTint = resolveHigSurfaceColor(
            material, colors.isDark, policy, minTranslucentAlpha, enforceMinAlpha, solidBaseColor = surfaceColor,
        )
        val animatedTint = if (progress >= 0.999f) targetTint else targetTint.copy(alpha = targetTint.alpha * focusCurve(progress))
        val targetRadius = material.blurRadius * stepFraction
        val scale = dockBlurScale()
        val hazeTints = remember(animatedTint) { listOf(HazeTint(animatedTint)) }
        this
            .clip(shape)
            .hazeEffect(state = activeHaze) {
                inputScale = scale
                backgroundColor = if (progress >= 0.999f) surfaceColor else Color.Transparent
                tints = hazeTints
                blurRadius = targetRadius
            }
            .border(width = hairline, color = borderColor, shape = shape)
            .litByVideo(shape)
    } else {
        val fallbackColor = resolveHigSurfaceColor(
            material, colors.isDark, policy, minTranslucentAlpha, enforceMinAlpha, solidBaseColor = surfaceColor,
        )
        val resolvedColor = if (policy.solidSurface || progress >= 0.999f) {
            fallbackColor
        } else {
            fallbackColor.copy(alpha = fallbackColor.alpha * focusCurve(progress))
        }
        this
            .clip(shape)
            .background(color = resolvedColor, shape = shape)
            .border(width = hairline, color = borderColor, shape = shape)
    }
}
