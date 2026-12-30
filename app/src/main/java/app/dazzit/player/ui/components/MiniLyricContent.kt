package app.dazzit.player.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import app.dazzit.player.data.MiniLyricLayout
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.hardware.LyricLine

internal fun miniSecond(layout: MiniLyricLayout, support: String?, next: String?): String? =
    when (layout) {
        MiniLyricLayout.NEXT -> next
        MiniLyricLayout.ROMANIZED_STACK -> support
        else -> null
    }?.takeIf { it.isNotBlank() }

@Composable
internal fun MiniLyricContent(
    layout: MiniLyricLayout,
    line: LyricLine?,
    positionMs: Long,
    nextMs: Long?,
    lead: String,
    support: String?,
    next: String?,
    primaryStyle: TextStyle,
    secondaryStyle: TextStyle,
    ink: Color,
    secondaryInk: Color,
    maxLines: Int,
) {
    val secondary = miniSecond(layout, support, next)
    val rows = if (secondary != null || layout == MiniLyricLayout.FLOATING) 1 else maxLines
    if (layout == MiniLyricLayout.SPOTLIGHT && line?.timeMs != null) {
        LyricWordText(line, lead, nextMs, rememberUpdatedState(positionMs),
            LyricsAnimationStyle.SPOTLIGHT, ink, primaryStyle, maxLines = rows)
    } else {
        Text(lead, style = primaryStyle, color = ink, maxLines = rows, overflow = TextOverflow.Ellipsis)
    }
    if (secondary != null) {
        Text(secondary, style = secondaryStyle, color = secondaryInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
