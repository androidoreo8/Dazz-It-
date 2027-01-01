package app.dazzit.player.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.delay

/** The player reports its position a few times a second. Anything further apart than this is a seek or a new song. */
private const val SEEK_JUMP_MS = 1_500f

/** True when the bar should glide from [from] to [to], and false when it should be there at once. */
internal fun progressGlides(from: Float, to: Float, durationMs: Long): Boolean =
    to > from && (to - from) * durationMs < SEEK_JUMP_MS

/** How long one glide lasts: a little longer than the last wait, so the bar is still moving when the next report comes. */
internal fun glideNanos(sinceLastNanos: Long): Long =
    (sinceLastNanos * 23 / 20).coerceIn(60_000_000L, 1_200_000_000L)

/**
 * How much of the song has played, moved a little every frame between the player's reports so a seek bar flows
 * instead of stepping. Read it while drawing. It rests whenever the music does.
 */
@Composable
internal fun rememberSmoothProgress(positionMs: Long, durationMs: Long, playing: Boolean): State<Float> {
    val target = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shown = remember(durationMs) { mutableFloatStateOf(target) }
    val reported = remember { mutableLongStateOf(0L) }
    val smooth = playing && LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current &&
        !systemMotionOff() && visualizerVisible()
    LaunchedEffect(shown, target, smooth) {
        val now = System.nanoTime()
        val wait = now - reported.longValue
        reported.longValue = now
        val from = shown.floatValue
        if (!smooth || !progressGlides(from, target, durationMs)) {
            shown.floatValue = target
            return@LaunchedEffect
        }
        val length = glideNanos(wait).toFloat()
        // A seek bar moves slowly. Past 60 frames a second nobody can see the difference.
        val pause = AppPowerPolicy.visualizerMinIntervalMs(false).coerceIn(16L, 100L)
        var start = 0L
        var part = 0f
        while (part < 1f) {
            withFrameNanos { frame ->
                if (start == 0L) start = frame
                part = ((frame - start) / length).coerceIn(0f, 1f)
                shown.floatValue = from + (target - from) * part
            }
            if (part < 1f) delay(pause - 9L)
        }
    }
    return shown
}
