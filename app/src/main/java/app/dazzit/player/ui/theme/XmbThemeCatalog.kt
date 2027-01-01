package app.dazzit.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import java.util.Calendar

/**
 * Theme palette (14 options: Default + eye-safe Soft Pearl
 * White + all 12 seasonal hues).
 */
enum class XmbColorTheme(
    val title: String,
    val subtitle: String,
    val swatchColor: Color,
    val deepTone: Color,
    val midTone: Color,
    val brightTone: Color,
    val accentTone: Color,
    val isSoftLight: Boolean = false,
) {
    DEFAULT(
        title = "Default",
        subtitle = "Dazzit Cyan Horizon",
        swatchColor = Color(0xFF4BBAD0),
        deepTone = Color(0xFF0A141C),
        midTone = Color(0xFF143A4A),
        brightTone = Color(0xFF39A3B8),
        accentTone = Color(0xFF69D6DF),
    ),
    SOFT_WHITE(
        title = "Soft Pearl White",
        subtitle = "Low-glare alabaster mist",
        swatchColor = Color(0xFFD6DCE4),
        deepTone = Color(0xFF8C97A6),
        midTone = Color(0xFFB5BFC9),
        brightTone = Color(0xFFD3DAE2),
        accentTone = Color(0xFF435A70),
        isSoftLight = true,
    ),
    GREY_SILVER(
        title = "Grey / Silver",
        subtitle = "Brushed titanium",
        swatchColor = Color(0xFF9EA6B0),
        deepTone = Color(0xFF121519),
        midTone = Color(0xFF434A53),
        brightTone = Color(0xFF929BA6),
        accentTone = Color(0xFFC5CDD6),
    ),
    YELLOW_DULL(
        title = "Yellow / Ochre",
        subtitle = "Warm muted yellow",
        swatchColor = Color(0xFFC6AE4B),
        deepTone = Color(0xFF1B180B),
        midTone = Color(0xFF6B5D22),
        brightTone = Color(0xFFB9A243),
        accentTone = Color(0xFFE3CC6C),
    ),
    LIME_GREEN(
        title = "Light / Lime Green",
        subtitle = "Fresh luminous lime",
        swatchColor = Color(0xFF8CC944),
        deepTone = Color(0xFF0F1B0B),
        midTone = Color(0xFF3E6F1E),
        brightTone = Color(0xFF84C23F),
        accentTone = Color(0xFFB3E66E),
    ),
    PINK(
        title = "Pink",
        subtitle = "Sakura magenta silk",
        swatchColor = Color(0xFFE06CA0),
        deepTone = Color(0xFF1D0D16),
        midTone = Color(0xFF7A2D54),
        brightTone = Color(0xFFD46499),
        accentTone = Color(0xFFF69BC5),
    ),
    DARK_GREEN(
        title = "Dark Green",
        subtitle = "Deep emerald pine",
        swatchColor = Color(0xFF28734A),
        deepTone = Color(0xFF07160E),
        midTone = Color(0xFF164A2E),
        brightTone = Color(0xFF2E7E52),
        accentTone = Color(0xFF5DC48C),
    ),
    LIGHT_PURPLE(
        title = "Blue-Purple / Lilac",
        subtitle = "Periwinkle violet",
        swatchColor = Color(0xFF7D82E0),
        deepTone = Color(0xFF101225),
        midTone = Color(0xFF3E428B),
        brightTone = Color(0xFF777CD9),
        accentTone = Color(0xFFAAB0FF),
    ),
    CYAN_TEAL(
        title = "Cyan / Teal-Blue",
        subtitle = "Classic aqua ribbon",
        swatchColor = Color(0xFF2BA8BD),
        deepTone = Color(0xFF071920),
        midTone = Color(0xFF165B6C),
        brightTone = Color(0xFF34B3C7),
        accentTone = Color(0xFF6CE3F2),
    ),
    DARK_BLUE(
        title = "Dark Blue",
        subtitle = "Midnight sapphire",
        swatchColor = Color(0xFF204FA8),
        deepTone = Color(0xFF060E1F),
        midTone = Color(0xFF143572),
        brightTone = Color(0xFF2B60C2),
        accentTone = Color(0xFF6A9EFF),
    ),
    PURPLE(
        title = "Purple",
        subtitle = "Royal amethyst silk",
        swatchColor = Color(0xFF8E47C2),
        deepTone = Color(0xFF160B21),
        midTone = Color(0xFF4E2375),
        brightTone = Color(0xFF8E46C4),
        accentTone = Color(0xFFC78BF5),
    ),
    ORANGE_GOLD(
        title = "Orange / Gold",
        subtitle = "Amber sunset glow",
        swatchColor = Color(0xFFDB8A2E),
        deepTone = Color(0xFF1E1106),
        midTone = Color(0xFF7F4712),
        brightTone = Color(0xFFD6852A),
        accentTone = Color(0xFFFFB85C),
    ),
    BROWN(
        title = "Brown",
        subtitle = "Warm walnut bronze",
        swatchColor = Color(0xFF8A5E3E),
        deepTone = Color(0xFF170F0A),
        midTone = Color(0xFF4F331F),
        brightTone = Color(0xFF8A5D3D),
        accentTone = Color(0xFFC79570),
    ),
    RED(
        title = "Red",
        subtitle = "Crimson ruby silk",
        swatchColor = Color(0xFFC93B44),
        deepTone = Color(0xFF1C090B),
        midTone = Color(0xFF751D24),
        brightTone = Color(0xFFC43942),
        accentTone = Color(0xFFFF7A82),
    ),
    ;

    companion object {
        fun fromStoredName(raw: String?): XmbColorTheme =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

/**
 * Daxx background gradients.
 */
enum class XmbGradientVariant(
    val title: String,
    val subtitle: String,
) {
    PS3_SILK_HORIZON(
        title = "Silk Horizon",
        subtitle = "Dark upper-left sweep into radiant silk glow",
    ),
    PS3_ORIGINAL_DYNAMIC(
        title = "Seasonal Calendar",
        subtitle = "Default changes monthly and brightness adapts throughout the day.",
    ),
    CLASSIC_VIGNETTE(
        title = "Classic Vignette",
        subtitle = "Velvet dark border with glowing center core",
    ),
    PS3_PRE3_MIDNIGHT(
        title = "Midnight",
        subtitle = "High-contrast obsidian to jewel horizon",
    ),
    PSP_DUAL_TONE(
        title = "Dual Tone",
        subtitle = "Two intersecting bands of light",
    ),
    ;

    companion object {
        fun fromStoredName(raw: String?): XmbGradientVariant =
            entries.firstOrNull { it.name == raw } ?: PS3_SILK_HORIZON
    }
}

data class XmbResolvedBackdropPalette(
    val cornerTopLeft: Color,
    val midSweep: Color,
    val cornerBottomRight: Color,
    val ribbonCore: Color,
    val ribbonBody: Color,
    val ribbonCrest: Color,
    val bokehColor: Color,
    val isSoftWhiteMode: Boolean,
)

/**
 * Resolves exact gradient and silk-ribbon wave colors for any combination of [XmbColorTheme],
 * [XmbGradientVariant], dark/light UI mode, and calendar month/hour (used by [XmbGradientVariant.PS3_ORIGINAL_DYNAMIC]).
 */
object XmbBackdropResolver {

    /** Seasonal calendar tones (Jan..Dec). */
    private val ps3MonthlyThemes: List<XmbColorTheme> = listOf(
        XmbColorTheme.GREY_SILVER,   // Jan
        XmbColorTheme.YELLOW_DULL,   // Feb
        XmbColorTheme.LIME_GREEN,    // Mar
        XmbColorTheme.PINK,          // Apr
        XmbColorTheme.DARK_GREEN,    // May
        XmbColorTheme.LIGHT_PURPLE,  // Jun
        XmbColorTheme.CYAN_TEAL,     // Jul
        XmbColorTheme.DARK_BLUE,     // Aug
        XmbColorTheme.PURPLE,        // Sep
        XmbColorTheme.ORANGE_GOLD,   // Oct
        XmbColorTheme.BROWN,         // Nov
        XmbColorTheme.RED,           // Dec
    )

    fun resolve(
        colorTheme: XmbColorTheme,
        variant: XmbGradientVariant,
        darkTheme: Boolean,
        monthIndex0To11: Int = Calendar.getInstance().get(Calendar.MONTH),
        hourOfDay0To23: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
        customAccent: Long = 0L,
    ): XmbResolvedBackdropPalette {
        val seasonal = variant == XmbGradientVariant.PS3_ORIGINAL_DYNAMIC
        val activeTheme = if (seasonal && colorTheme == XmbColorTheme.DEFAULT) {
            ps3MonthlyThemes[monthIndex0To11.coerceIn(0, 11)]
        } else {
            colorTheme
        }
        // A custom accent stands in for the preset's four tones.
        val custom = if (customAccent != 0L) Color(customAccent).copy(alpha = 1f) else null
        val deepTone = custom?.let { lerp(Color.Black, it, 0.18f) } ?: activeTheme.deepTone
        val midTone = custom?.let { lerp(Color.Black, it, 0.52f) } ?: activeTheme.midTone
        val brightTone = custom?.let { lerp(Color.Black, it, 0.88f) } ?: activeTheme.brightTone
        val accentTone = custom?.let { lerp(it, Color.White, 0.30f) } ?: activeTheme.accentTone
        val softLight = custom == null && activeTheme.isSoftLight
        val daylight = if (seasonal) {
            val distance = kotlin.math.abs(hourOfDay0To23 - 13).coerceAtMost(12) / 12f
            1f - distance * 0.55f
        } else 1f

        // Anchor all three stops to the selected surface polarity, even in Midnight
        // and Dual Tone. Soft Pearl should stay cool and muted in either mode.
        val paper = if (softLight) Color(0xFFD6DCE4) else LightSurface
        val ink = Color(0xFF080B10)
        val deep = if (darkTheme) lerp(ink, deepTone, 0.32f)
            else lerp(paper, midTone, 0.12f)
        val mid = if (darkTheme) lerp(ink, midTone, 0.40f * daylight)
            else lerp(paper, brightTone, 0.20f * daylight)
        val bright = if (darkTheme) lerp(ink, brightTone, 0.34f * daylight)
            else lerp(paper, brightTone, 0.34f * daylight)
        val ribbon = if (darkTheme) brightTone else midTone

        return when (variant) {
            XmbGradientVariant.PS3_SILK_HORIZON,
            XmbGradientVariant.PS3_ORIGINAL_DYNAMIC,
            -> XmbResolvedBackdropPalette(
                cornerTopLeft = if (darkTheme) Color(0xFF070A0F) else deep,
                midSweep = mid,
                cornerBottomRight = bright,
                ribbonCore = if (softLight) accentTone else ribbon,
                ribbonBody = ribbon,
                ribbonCrest = Color(0xFFF4F9FF),
                bokehColor = Color(0xFFF0F7FF),
                isSoftWhiteMode = softLight,
            )

            XmbGradientVariant.CLASSIC_VIGNETTE -> XmbResolvedBackdropPalette(
                cornerTopLeft = if (darkTheme) Color(0xFF05070A) else deep,
                midSweep = bright,
                cornerBottomRight = if (darkTheme) Color(0xFF090D12) else deep,
                ribbonCore = if (softLight) accentTone else ribbon,
                ribbonBody = ribbon,
                ribbonCrest = Color(0xFFEFF6FF),
                bokehColor = accentTone,
                isSoftWhiteMode = softLight,
            )

            XmbGradientVariant.PS3_PRE3_MIDNIGHT -> XmbResolvedBackdropPalette(
                cornerTopLeft = if (darkTheme) Color(0xFF030508) else deep,
                midSweep = lerp(deep, mid, 0.55f),
                cornerBottomRight = lerp(mid, bright, 0.65f),
                ribbonCore = if (softLight) accentTone else ribbon,
                ribbonBody = ribbon,
                ribbonCrest = Color(0xFFFFFFFF),
                bokehColor = accentTone,
                isSoftWhiteMode = softLight,
            )

            XmbGradientVariant.PSP_DUAL_TONE -> XmbResolvedBackdropPalette(
                cornerTopLeft = mid,
                midSweep = lerp(mid, bright, 0.55f),
                cornerBottomRight = lerp(bright, if (darkTheme) ink else paper, 0.48f),
                ribbonCore = accentTone,
                ribbonBody = ribbon,
                ribbonCrest = Color(0xFFFFFFFF),
                bokehColor = Color(0xFFFFFFFF),
                isSoftWhiteMode = softLight,
            )
        }
    }
}
