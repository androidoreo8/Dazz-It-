package app.dazzit.player.ui.hig

import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.dazzit.player.ui.theme.rgbToHsl

/** The cover colour laid over a bar ([wash]) and over its selected pill ([pill]). */
internal data class CoverTint(val wash: Color, val pill: Color) {
    companion object {
        val None = CoverTint(Color.Transparent, Color.Transparent)
    }
}

/** One animated tint for every bar. Read the states while drawing only, so a blend recomposes nothing. */
internal class CoverTintStates(val wash: State<Color>, val pill: State<Color>)

internal val LocalCoverTint = staticCompositionLocalOf<CoverTintStates?> { null }

/** The white droplet that already sits between the bar and the pill tint. */
private val PillDroplet = Color.White.copy(alpha = 0.14f)

internal fun textContrast(a: Color, b: Color): Float {
    val high = maxOf(a.luminance(), b.luminance())
    val low = minOf(a.luminance(), b.luminance())
    return (high + 0.05f) / (low + 0.05f)
}

/**
 * Turns any cover colour into a translucent tint that keeps [text] readable on [surface].
 * Saturation and lightness are clamped, then the tint is weakened until both the bar and
 * its pill reach 4.5:1. If that is impossible, there is no tint.
 */
internal fun coverTint(cover: Color, surface: Color, text: Color): CoverTint {
    val dark = surface.luminance() < 0.5f
    val hsl = rgbToHsl(cover.red, cover.green, cover.blue)
    val hue = hsl[0].coerceIn(0f, 359.9f)
    val saturation = hsl[1].coerceIn(0f, 0.72f)
    val wash = Color.hsl(hue, saturation, if (dark) hsl[2].coerceIn(0.20f, 0.34f) else hsl[2].coerceIn(0.62f, 0.80f))
    val pill = Color.hsl(hue, saturation, if (dark) hsl[2].coerceIn(0.45f, 0.55f) else hsl[2].coerceIn(0.45f, 0.60f))
    for (step in 10 downTo 1) {
        val strength = step / 10f
        val tint = CoverTint(wash.copy(alpha = 0.45f * strength), pill.copy(alpha = 0.28f * strength))
        val bar = tint.wash.compositeOver(surface)
        val selected = tint.pill.compositeOver(PillDroplet.compositeOver(bar))
        if (textContrast(text, bar) >= 4.5f && textContrast(text, selected) >= 4.5f) return tint
    }
    return CoverTint.None
}
