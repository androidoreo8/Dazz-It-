package app.dazzit.player.ui.hig

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Solid enough to read text over busy artwork, while the glass still shows. */
const val DEFAULT_CARD_TRANSPARENCY = 0.2f
const val MAX_CARD_TRANSPARENCY = 0.8f

/** How see-through every glass, frosted or translucent card is: 0 is solid. */
val LocalCardTransparency = staticCompositionLocalOf { DEFAULT_CARD_TRANSPARENCY }

/** [designed] is the opacity a surface was drawn for. It keeps that look at 50% transparency. */
fun cardOpacity(designed: Float, transparency: Float): Float {
    val seeThrough = (1f - designed.coerceIn(0f, 1f)) * transparency.coerceIn(0f, MAX_CARD_TRANSPARENCY) / 0.5f
    return (1f - seeThrough).coerceIn(0.12f, 1f)
}

/** The background of a translucent card. Use this in place of a fixed alpha. */
@Composable
@ReadOnlyComposable
fun Color.cardVeil(designed: Float): Color = copy(alpha = cardOpacity(designed, LocalCardTransparency.current))
