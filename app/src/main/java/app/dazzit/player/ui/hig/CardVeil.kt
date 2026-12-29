package app.dazzit.player.ui.hig

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.dazzit.player.ui.components.LocalDeepPerformanceMode

/** Solid enough to read text over busy artwork, while the glass still shows. */
const val DEFAULT_CARD_TRANSPARENCY = 0.2f
const val MAX_CARD_TRANSPARENCY = 0.8f

/** How see-through every glass, frosted or translucent card is: 0 is solid. */
val LocalCardTransparency = staticCompositionLocalOf { DEFAULT_CARD_TRANSPARENCY }

/** True inside a glass or translucent popup so inner cards stay luminous instead of going opaque. */
val LocalInPopupGlass = staticCompositionLocalOf { false }

/** [designed] is the opacity a surface was drawn for. It keeps that look at 50% transparency. */
fun cardOpacity(designed: Float, transparency: Float): Float {
    val seeThrough = (1f - designed.coerceIn(0f, 1f)) * transparency.coerceIn(0f, MAX_CARD_TRANSPARENCY) / 0.5f
    return (1f - seeThrough).coerceIn(0.12f, 1f)
}

/** The background of a translucent card. Use this in place of a fixed alpha. */
@Composable
@ReadOnlyComposable
fun Color.cardVeil(designed: Float): Color = copy(alpha = cardOpacity(designed, LocalCardTransparency.current))

fun popupInnerCardColor(isDark: Boolean, selected: Boolean = false): Color =
    if (isDark) Color.White.copy(alpha = if (selected) 0.14f else 0.08f)
    else Color.Black.copy(alpha = if (selected) 0.09f else 0.045f)

fun popupInnerCardBorderColor(isDark: Boolean, selected: Boolean = false): Color =
    if (isDark) Color.White.copy(alpha = if (selected) 0.22f else 0.10f)
    else Color.Black.copy(alpha = if (selected) 0.14f else 0.07f)

@Composable
fun rememberPopupCardSurface(selected: Boolean = false, fallback: Color): Pair<Color, Color?> {
    val isDark = rememberHigColors().isDark
    val inGlass = LocalInPopupGlass.current && !LocalDeepPerformanceMode.current
    if (!inGlass) return fallback to null
    return popupInnerCardColor(isDark, selected) to popupInnerCardBorderColor(isDark, selected)
}
