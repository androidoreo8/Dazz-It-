package app.dazzit.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion

/** True when a `♪` marker sits at the end of the song with no sung line after it. */
internal fun isTrailingInterlude(lines: List<app.dazzit.player.hardware.LyricLine>, index: Int): Boolean {
    if (index !in lines.indices) return true
    for (i in (index + 1)..lines.lastIndex) {
        val t = lines[i].text.trim()
        if (t.isNotEmpty() && t != "♪") return false
    }
    return true
}

/** True when [line] is an instrumental break that should show the three-dot progress bar. */
internal fun showInterludeDots(lines: List<app.dazzit.player.hardware.LyricLine>, index: Int): Boolean {
    val t = lines.getOrNull(index)?.text?.trim() ?: return false
    return t == "♪" && !isTrailingInterlude(lines, index)
}

/** Returns 0f..1f progress across an instrumental break. */
internal fun interludeProgress(positionMs: Long, startMs: Long?, endMs: Long?): Float {
    val start = startMs ?: return 0f
    val end = endMs ?: return 0f
    if (end <= start) return 1f
    return ((positionMs - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f)
}

/** Smooth left-to-right fill for dot [index] (0..2) so three dots act like a progress bar. */
internal fun interludeDotFill(progress: Float, index: Int): Float =
    (progress.coerceIn(0f, 1f) * 3f - index).coerceIn(0f, 1f)

/**
 * Three-dot instrumental break indicator driven strictly by [position].
 * Pausing playback freezes the exact fill state without background timers.
 */
@Composable
internal fun InterludeProgressDots(
    startMs: Long?,
    endMs: Long?,
    position: State<Long>,
    ink: Color,
    modifier: Modifier = Modifier,
    dotSize: Dp = 10.dp,
    spacing: Dp = 8.dp,
) {
    val motion = LocalDazzitMotion.current
    val pulseAllowed = motion.enabled && !LocalDeepPerformanceMode.current
    Row(
        modifier = modifier.semantics { contentDescription = "Instrumental break" },
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { idx ->
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .graphicsLayer {
                        val overall = interludeProgress(position.value, startMs, endMs)
                        val fill = interludeDotFill(overall, idx)
                        alpha = 0.24f + fill * 0.76f
                        val bump = if (pulseAllowed && fill > 0f && fill < 1f) {
                            1f + 0.14f * kotlin.math.sin(fill * Math.PI).toFloat()
                        } else if (pulseAllowed && fill >= 1f) {
                            1f
                        } else if (pulseAllowed) {
                            0.88f
                        } else {
                            1f
                        }
                        scaleX = bump
                        scaleY = bump
                    }
                    .clip(CircleShape)
                    .background(ink),
            )
        }
    }
}
