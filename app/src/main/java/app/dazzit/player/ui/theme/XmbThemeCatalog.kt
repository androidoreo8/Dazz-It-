package app.dazzit.player.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import java.util.Calendar

/**
 * Canonical Sony PS3 / PSP XrossMediaBar color palette (14 options: Default + eye-safe Soft Pearl
 * White + all 12 classic Sony XMB hues).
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
        subtitle = "Classic PS3 aqua ribbon",
        swatchColor = Color(0xFF2BA8BD),
        deepTone = Color(0xFF071920),
        midTone = Color(0xFF165B6C),
        brightTone = Color(0xFF34B3C7),
        accentTone = Color(0xFF6CE3F2),
    ),
    DARK_BLUE(
        title = "Dark Blue",
        subtitle = "Sony midnight sapphire",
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
 * Canonical Sony XMB background gradient variants.
 */
enum class XmbGradientVariant(
    val title: String,
    val subtitle: String,
) {
    PS3_SILK_HORIZON(
        title = "PS3 Silk Horizon",
        subtitle = "Dark upper-left sweep into radiant silk glow",
    ),
    PS3_ORIGINAL_DYNAMIC(
        title = "PS3 Original Calendar",
        subtitle = "12-month Sony seasonal palette & time-of-day tone",
    ),
    CLASSIC_VIGNETTE(
        title = "Classic Vignette",
        subtitle = "Velvet dark border with glowing center core",
    ),
    PS3_PRE3_MIDNIGHT(
        title = "PS3 Pre-3.00 Deep",
        subtitle = "High-contrast obsidian to jewel horizon",
    ),
    PSP_DUAL_TONE(
        title = "PSP Dual-Tone",
        subtitle = "Signature PSP Go luminous cross-wash",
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

    /** Canonical 12-month Sony PS3 XMB calendar tones (Jan..Dec). */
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
    ): XmbResolvedBackdropPalette {
        val activeTheme = if (variant == XmbGradientVariant.PS3_ORIGINAL_DYNAMIC) {
            ps3MonthlyThemes[monthIndex0To11.coerceIn(0, 11)]
        } else {
            colorTheme
        }

        // Special calibrated low-glare Soft Pearl White so waves stay crisp and eyes never strain
        if (activeTheme.isSoftLight) {
            val topLeft = when (variant) {
                XmbGradientVariant.PS3_PRE3_MIDNIGHT -> Color(0xFF7D8897)
                XmbGradientVariant.CLASSIC_VIGNETTE -> Color(0xFF939EAB)
                else -> Color(0xFF9EA8B5)
            }
            val mid = Color(0xFFC2CBD6)
            val bottomRight = Color(0xFFD6DCE4)
            return XmbResolvedBackdropPalette(
                cornerTopLeft = topLeft,
                midSweep = mid,
                cornerBottomRight = bottomRight,
                ribbonCore = Color(0xFF425060),
                ribbonBody = Color(0xFF5D6C7D),
                ribbonCrest = Color(0xFFF3F6FA),
                bokehColor = Color(0xFF3E4E60),
                isSoftWhiteMode = true,
            )
        }

        // Time-of-day brightness scalar for PS3 Original Dynamic (brightest midday, deepest at night)
        val dayFactor = if (variant == XmbGradientVariant.PS3_ORIGINAL_DYNAMIC) {
            val distFromNoon = kotlin.math.abs(hourOfDay0To23 - 13).coerceAtMost(12) / 12f
            (1f - distFromNoon * 0.55f).coerceIn(0.45f, 1.0f)
        } else {
            1.0f
        }

        val deep = if (darkTheme) {
            activeTheme.deepTone
        } else {
            lerp(activeTheme.midTone, Color(0xFFE7ECF2), 0.56f)
        }
        val mid = if (darkTheme) {
            lerp(activeTheme.deepTone, activeTheme.midTone, 0.72f * dayFactor + 0.22f)
        } else {
            lerp(activeTheme.brightTone, Color(0xFFF0F4F8), 0.45f)
        }
        val bright = if (darkTheme) {
            lerp(activeTheme.midTone, activeTheme.brightTone, 0.75f * dayFactor + 0.20f)
        } else {
            lerp(activeTheme.brightTone, Color(0xFFF6F8FA), 0.25f)
        }

        return when (variant) {
            XmbGradientVariant.PS3_SILK_HORIZON,
            XmbGradientVariant.PS3_ORIGINAL_DYNAMIC,
            -> XmbResolvedBackdropPalette(
                cornerTopLeft = if (darkTheme) Color(0xFF070A0F) else deep,
                midSweep = mid,
                cornerBottomRight = bright,
                ribbonCore = activeTheme.brightTone,
                ribbonBody = activeTheme.accentTone,
                ribbonCrest = Color(0xFFF4F9FF),
                bokehColor = Color(0xFFF0F7FF),
                isSoftWhiteMode = false,
            )

            XmbGradientVariant.CLASSIC_VIGNETTE -> XmbResolvedBackdropPalette(
                cornerTopLeft = if (darkTheme) Color(0xFF05070A) else deep,
                midSweep = bright,
                cornerBottomRight = if (darkTheme) Color(0xFF090D12) else deep,
                ribbonCore = activeTheme.brightTone,
                ribbonBody = activeTheme.accentTone,
                ribbonCrest = Color(0xFFEFF6FF),
                bokehColor = activeTheme.accentTone,
                isSoftWhiteMode = false,
            )

            XmbGradientVariant.PS3_PRE3_MIDNIGHT -> XmbResolvedBackdropPalette(
                cornerTopLeft = if (darkTheme) Color(0xFF030508) else deep,
                midSweep = lerp(Color(0xFF05080D), activeTheme.midTone, 0.55f),
                cornerBottomRight = lerp(activeTheme.midTone, activeTheme.brightTone, 0.65f),
                ribbonCore = activeTheme.brightTone,
                ribbonBody = activeTheme.accentTone,
                ribbonCrest = Color(0xFFFFFFFF),
                bokehColor = activeTheme.accentTone,
                isSoftWhiteMode = false,
            )

            XmbGradientVariant.PSP_DUAL_TONE -> XmbResolvedBackdropPalette(
                cornerTopLeft = mid,
                midSweep = lerp(mid, bright, 0.55f),
                cornerBottomRight = lerp(activeTheme.brightTone, activeTheme.accentTone, 0.35f),
                ribbonCore = activeTheme.accentTone,
                ribbonBody = Color(0xFFE8F4FF),
                ribbonCrest = Color(0xFFFFFFFF),
                bokehColor = Color(0xFFFFFFFF),
                isSoftWhiteMode = false,
            )
        }
    }
}
