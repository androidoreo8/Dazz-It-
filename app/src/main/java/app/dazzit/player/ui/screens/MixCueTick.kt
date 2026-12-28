package app.dazzit.player.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp

internal fun cuePosition(cue: Long?, duration: Long, progress: Float, centered: Boolean): Float? {
    if (cue == null || cue <= 0 || cue >= duration) return null
    val fraction = cue.toFloat() / duration
    val x = if (centered) 0.5f + (fraction - progress) * 1.1f else fraction
    return x.takeIf { it in 0f..1f }
}

@Composable
internal fun Modifier.mixCueTick(
    cue: Long?, duration: Long, progress: Float, centered: Boolean = false, insetDp: Int = 0,
): Modifier {
    val fraction = cuePosition(cue, duration, progress, centered) ?: return this
    val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f)
    return drawWithContent {
        drawContent()
        val inset = insetDp.dp.toPx()
        val x = inset + (size.width - 2 * inset) * fraction
        val half = minOf(7.dp.toPx(), center.y)
        drawLine(ink, Offset(x, center.y - half), Offset(x, center.y + half), 1.5.dp.toPx())
    }
}
