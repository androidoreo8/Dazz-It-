package app.dazzit.player.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where the coming mix sits on the bar, or null once the song has reached it. */
internal fun cuePosition(cue: Long?, duration: Long, progress: Float, centered: Boolean): Float? {
    if (cue == null || cue <= 0 || cue >= duration) return null
    val fraction = cue.toFloat() / duration
    if (fraction < progress) return null
    val x = if (centered) 0.5f + (fraction - progress) * 1.1f else fraction
    return x.takeIf { it in 0f..1f }
}

/** A soft glow on the unplayed part of the seek bar, where the next song starts to blend in. */
@Composable
internal fun Modifier.mixCueGlow(
    cue: Long?, duration: Long, progress: () -> Float, centered: Boolean = false, insetDp: Int = 0,
    glowHeight: Dp = 18.dp, color: Color = MaterialTheme.colorScheme.primary,
): Modifier {
    if (cue == null) return this
    return drawWithContent {
        drawContent()
        val fraction = cuePosition(cue, duration, progress(), centered) ?: return@drawWithContent
        val inset = insetDp.dp.toPx()
        val at = Offset(inset + (size.width - 2 * inset) * fraction, center.y)
        val halfWidth = 9.dp.toPx()
        val halfHeight = minOf(glowHeight.toPx(), size.height) / 2f
        withTransform({ scale(1f, halfHeight / halfWidth, at) }) {
            drawCircle(
                Brush.radialGradient(
                    0f to color.copy(alpha = 0.95f),
                    0.35f to color.copy(alpha = 0.62f),
                    0.7f to color.copy(alpha = 0.18f),
                    1f to color.copy(alpha = 0f),
                    center = at, radius = halfWidth,
                ),
                radius = halfWidth, center = at,
            )
        }
    }
}
