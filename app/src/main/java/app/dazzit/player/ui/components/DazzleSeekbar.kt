package app.dazzit.player.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale

/**
 * Clean, thumb-less "Dazzle" seekbar capsule:
 * - Translucent pill track that smoothly expands in height while dragging.
 * - Optional buffered segment rendered cleanly behind the played fill.
 * - Zero blur / zero shadow pass so it stays crisp and fast on weak DAP chipsets.
 */
@Composable
fun DazzleSeekbar(
    positionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    bufferedMs: Long = 0L,
    showTimes: Boolean = true,
    showRemaining: Boolean = true,
) {
    val safeDur = durationMs.coerceAtLeast(1L)
    val liveProgress = (positionMs.toFloat() / safeDur.toFloat()).coerceIn(0f, 1f)
    val bufferedFrac = (bufferedMs.toFloat() / safeDur.toFloat()).coerceIn(liveProgress, 1f)

    var dragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(liveProgress) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val displayProgress = if (dragging) dragProgress else liveProgress
    val animateTrack = app.dazzit.player.ui.theme.LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val trackHeight by animateDpAsState(
        targetValue = if (dragging) 13.dp else 7.dp,
        animationSpec = if (animateTrack) spring(dampingRatio = 0.84f, stiffness = 420f) else androidx.compose.animation.core.snap(),
        label = "dazzle_seekbar_height",
    )
    val shape = RoundedCornerShape(999.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("dazzle_seekbar"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(24.dp)
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(safeDur) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                        onSeekTo((frac * safeDur).toLong())
                    }
                }
                .pointerInput(safeDur) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            dragProgress = (offset.x / widthPx).coerceIn(0f, 1f)
                        },
                        onDragEnd = {
                            onSeekTo((dragProgress * safeDur).toLong())
                            dragging = false
                        },
                        onDragCancel = { dragging = false },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            dragProgress = (change.position.x / widthPx).coerceIn(0f, 1f)
                        },
                    )
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(shape)
                    .background(Color.White.copy(alpha = 0.18f)),
            ) {
                if (bufferedMs > 0L && bufferedFrac > displayProgress + 0.002f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(bufferedFrac)
                            .fillMaxHeight()
                            .clip(shape)
                            .background(Color.White.copy(alpha = 0.24f)),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayProgress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(shape)
                        .background(
                            if (dragging) Color.White else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                        ),
                )
            }
        }
        if (showTimes) {
            val shownPosMs = (displayProgress * safeDur).toLong()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDazzleTime(shownPosMs),
                    style = MonoSmStyle,
                    color = Color.White.copy(alpha = if (dragging) 0.96f else 0.60f),
                )
                Text(
                    text = if (showRemaining) "-${formatDazzleTime((safeDur - shownPosMs).coerceAtLeast(0L))}" else formatDazzleTime(safeDur),
                    style = MonoSmStyle,
                    color = Color.White.copy(alpha = if (dragging) 0.96f else 0.60f),
                )
            }
        }
    }
}

private fun formatDazzleTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}
