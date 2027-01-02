package app.dazzit.player.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.R
import app.dazzit.player.hardware.PlayerUiSfx

// --- Stitch XMB Audio Design Tokens (PSP Go Inspired) ---
val DarkPrimary = Color(0xFF69D6DF)
val DarkOnPrimary = Color(0xFF00363A)
val DarkPrimaryContainer = Color(0xFF239FA8)
val DarkOnPrimaryContainer = Color(0xFF002123)
val DarkSecondary = Color(0xFFBFC4F0)
val DarkOnSecondary = Color(0xFF292E51)
val DarkSecondaryContainer = Color(0xFF3F4469)
val DarkOnSecondaryContainer = Color(0xFFAEB2DE)
val DarkTertiary = Color(0xFFFFBA36)
val DarkOnTertiary = Color(0xFF432C00)
val DarkTertiaryContainer = Color(0xFFBF8600)
val DarkOnTertiaryContainer = Color(0xFF2A1A00)
val DarkError = Color(0xFFFFB4AB)
val DarkOnError = Color(0xFF690005)
val DarkErrorContainer = Color(0xFF93000A)
val DarkOnErrorContainer = Color(0xFFFFDAD6)
val DarkSurface = Color(0xFF101215)
val DarkSurfaceContainerLowest = Color(0xFF0C0E11)
val DarkSurfaceContainerLow = Color(0xFF16191D)
val DarkSurfaceContainer = Color(0xFF1C2026)
val DarkSurfaceContainerHigh = Color(0xFF232830)
val DarkSurfaceContainerHighest = Color(0xFF2B313B)
val DarkOnSurface = Color(0xFFECEAE4)
val DarkOnSurfaceVariant = Color(0xFFB3B7BE)
val DarkOutline = Color(0xFF7B828D)
val DarkOutlineVariant = Color(0xFF343B46)

val LightPrimary = Color(0xFF007B88)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFF0099A8)
val LightOnPrimaryContainer = Color(0xFFF6FEFF)
val LightSecondary = Color(0xFF3D6898)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFCDE5FA)
val LightOnSecondaryContainer = Color(0xFF1D436A)
val LightTertiary = Color(0xFF8C5D00)
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFE8A628)
val LightOnTertiaryContainer = Color(0xFF261700)
val LightError = Color(0xFFBA1A1A)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF93000A)
val LightSurface = Color(0xFFF7F5F0)
val LightSurfaceContainerLowest = Color(0xFFFCFBF8)
val LightSurfaceContainerLow = Color(0xFFEFECE5)
val LightSurfaceContainer = Color(0xFFE8E4DB)
val LightSurfaceContainerHigh = Color(0xFFDFDAD0)
val LightSurfaceContainerHighest = Color(0xFFD6D0C5)
val LightOnSurface = Color(0xFF17181B)
val LightOnSurfaceVariant = Color(0xFF4B4F56)
val LightOutline = Color(0xFF767A82)
val LightOutlineVariant = Color(0xFFC5C0B6)

private val DazzitDarkColors: ColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    background = DarkSurface,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceContainerHigh,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
)

private val DazzitLightColors: ColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    background = LightSurface,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceContainerHigh,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
)

// Official SIL Open Font License (OFL) Inter (static v21 weights) as Dazz It!'s main UI font.
// Distinct TTF files per weight ensure crisp heading hierarchy across all Compose & Android API levels.
val InterFontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
    Font(R.font.inter_extrabold, FontWeight.ExtraBold),
)

// Compatibility aliases so existing screens inherit Inter seamlessly without missing imports.
val SuseFontFamily = InterFontFamily
val UbuntuSansFontFamily = InterFontFamily

val SourceCodeProFontFamily = FontFamily(
    Font(R.font.geist_mono, FontWeight.Normal),
    Font(R.font.geist_mono, FontWeight.Medium),
    Font(R.font.geist_mono, FontWeight.SemiBold),
)

val EditorialDisplayFontFamily = FontFamily(
    Font(R.font.playfair_display, FontWeight.Normal),
    Font(R.font.playfair_display, FontWeight.Bold),
)

// Strict "Curated Crate-Digging" shape language tokens
val ArtistAvatarShape = androidx.compose.foundation.shape.CircleShape
val AlbumCoverShape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp)
val MixCardShape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
val MetaPillShape = androidx.compose.foundation.shape.RoundedCornerShape(999.dp)

// Calibrated Inter metrics inspired by Apple's SF Pro Optical sizing:
// slightly tighter tracking on display/headings, generous lineHeight for CJK + descenders.
val DazzitTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 38.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.9).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.7).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 27.sp,
        lineHeight = 35.sp,
        letterSpacing = (-0.55).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.35).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.25).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.5.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.1).sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.1).sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.05.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.05.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.1.sp,
    ),
)

val MonoMdStyle = TextStyle(
    fontFamily = SourceCodeProFontFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.3.sp,
    fontFeatureSettings = "tnum",
)

val MonoSmStyle = TextStyle(
    fontFamily = SourceCodeProFontFamily,
    fontWeight = FontWeight.Medium,
    fontSize = 10.sp,
    lineHeight = 14.sp,
    letterSpacing = 0.5.sp,
    fontFeatureSettings = "tnum",
)

val DazzitShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
)

/** The user's own accent as ARGB, or 0 while a preset is chosen. */
val LocalCustomAccent = androidx.compose.runtime.compositionLocalOf { 0L }

val LocalUiSoundTick = androidx.compose.runtime.compositionLocalOf<() -> Unit> { {} }
val LocalPlayerUiSfx = androidx.compose.runtime.compositionLocalOf<(PlayerUiSfx) -> Unit> { {} }

internal fun contrastingInk(background: Color): Color =
    if (background.luminance() > 0.179f) Color.Black else Color.White

/** Keep each choice recognizable while preserving text contrast on grouped controls. */
internal fun appColorScheme(darkTheme: Boolean, theme: XmbColorTheme, customAccent: Long = 0L): ColorScheme {
    val base = if (darkTheme) DazzitDarkColors else DazzitLightColors
    val seed = when {
        customAccent != 0L -> Color(customAccent).copy(alpha = 1f)
        theme == XmbColorTheme.DEFAULT -> base.primary
        theme.isSoftLight && darkTheme -> theme.brightTone
        theme.isSoftLight -> theme.accentTone
        darkTheme -> theme.accentTone
        else -> theme.midTone
    }
    val surface = base.surfaceContainerHigh.luminance()
    val target = if (darkTheme) Color.White else Color.Black
    val accent = (0..20).firstNotNullOf { step ->
        val candidate = lerp(seed, target, step / 20f)
        val tone = candidate.luminance()
        candidate.takeIf { (maxOf(surface, tone) + 0.05f) / (minOf(surface, tone) + 0.05f) >= 4.5f }
    }
    val container = lerp(base.surfaceContainer, accent, if (darkTheme) 0.24f else 0.16f)
    val secondary = lerp(accent, base.onSurface, 0.42f)
    val secondaryContainer = lerp(base.surfaceContainer, accent, 0.09f)
    return base.copy(
        primary = accent,
        onPrimary = contrastingInk(accent),
        primaryContainer = container,
        onPrimaryContainer = contrastingInk(container),
        secondary = secondary,
        onSecondary = contrastingInk(secondary),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = contrastingInk(secondaryContainer),
        surfaceTint = accent,
        inversePrimary = when {
            customAccent != 0L -> seed
            darkTheme -> theme.midTone
            else -> theme.accentTone
        },
    )
}

@Composable
fun DazzitTheme(
    darkTheme: Boolean = true,
    xmbColorTheme: XmbColorTheme = XmbColorTheme.DEFAULT,
    customAccent: Long = 0L,
    motionConfig: DazzitMotionConfig = DazzitMotionConfig(),
    onUiSoundTick: () -> Unit = {},
    onPlayerUiSfx: (PlayerUiSfx) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val themedScheme = androidx.compose.runtime.remember(darkTheme, xmbColorTheme, customAccent) {
        appColorScheme(darkTheme, xmbColorTheme, customAccent)
    }
    CompositionLocalProvider(
        LocalDazzitMotion provides motionConfig,
        LocalCustomAccent provides customAccent,
        LocalUiSoundTick provides onUiSoundTick,
        LocalPlayerUiSfx provides onPlayerUiSfx,
    ) {
        MaterialTheme(
            colorScheme = themedScheme,
            typography = DazzitTypography,
            shapes = DazzitShapes,
            content = {
                CompositionLocalProvider(
                    androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                    content = content,
                )
            },
        )
    }
}
