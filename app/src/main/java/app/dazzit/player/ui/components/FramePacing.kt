package app.dazzit.player.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.core.LowEndChipsetProfile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Long enough to skip one frame on a 60 Hz screen and still make the next one. */
private const val RELAXED_REST_MS = 24L

@Composable
internal fun rememberWeakChip(): Boolean {
    val context = LocalContext.current
    return remember(context) { LowEndChipsetProfile.detect(context).isWeakChipset }
}

/**
 * Drives slow background motion until cancelled. [onFrame] gets the seconds since the last frame.
 *
 * It rests completely while [hidden], and draws about 30 frames a second while [relaxed].
 * It ends at once when Android's own animations are turned off.
 */
internal suspend fun runAmbientFrames(
    relaxed: () -> Boolean,
    hidden: () -> Boolean,
    onFrame: (Float) -> Unit,
) {
    if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return
    var last = 0L
    while (true) {
        if (hidden()) {
            snapshotFlow { hidden() }.first { !it }
            last = 0L
        }
        if (relaxed()) delay(RELAXED_REST_MS)
        withFrameNanos { now ->
            val seconds = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            onFrame(seconds)
        }
    }
}
