package app.dazzit.player.ui.components

import app.dazzit.player.core.AppPowerPolicy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.core.LowEndChipsetProfile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Long enough to skip one frame on a 60 Hz screen and still make the next one. */
private const val RELAXED_REST_MS = 24L

@Composable
internal fun rememberWeakChip(): Boolean {
    val context = LocalContext.current
    return remember(context) { LowEndChipsetProfile.detect(context).isWeakChipset }
}

@Composable
internal fun rememberLowRamDevice(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        (context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)
            ?.isLowRamDevice == true
    }
}

/** Tracks active list scrolls so background waves pause only on low-RAM devices (deep perf already stops them). */
internal object LowRamScrollGate {
    private val activeCount = androidx.compose.runtime.mutableIntStateOf(0)

    val isScrolling: Boolean
        get() = activeCount.intValue > 0

    fun enter() {
        activeCount.intValue++
    }

    fun leave() {
        if (activeCount.intValue > 0) activeCount.intValue--
    }
}

@Composable
internal fun TrackLowRamScroll(listState: androidx.compose.foundation.lazy.LazyListState) {
    if (!rememberLowRamDevice()) return
    androidx.compose.runtime.LaunchedEffect(listState) {
        var held = false
        try {
            snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                if (scrolling && !held) {
                    held = true
                    LowRamScrollGate.enter()
                } else if (!scrolling && held) {
                    held = false
                    LowRamScrollGate.leave()
                }
            }
        } finally {
            if (held) LowRamScrollGate.leave()
        }
    }
}

@Composable
internal fun visualizerVisible(): Boolean {
    val power by AppPowerPolicy.state.collectAsState()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    return power.isUiActivelyVisible() && lifecycle.isAtLeast(Lifecycle.State.STARTED)
}

@Composable
internal fun systemMotionOff() = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f

/** Sleep between useful frames instead of waking at the panel refresh rate to discard frames. */
internal suspend fun runVisualizerFrames(onFrame: (Long) -> Unit) {
    val interval = AppPowerPolicy.visualizerMinIntervalMs(false)
    if (interval == Long.MAX_VALUE) return
    var last = 0L
    while (AppPowerPolicy.isUiActivelyVisible()) {
        withFrameNanos { now ->
            if (now - last >= interval * 1_000_000L && AppPowerPolicy.isUiActivelyVisible()) {
                last = now
                onFrame(now)
            }
        }
        if (interval > 16L) delay(interval - 9L)
    }
}

/**
 * Drives slow background motion until cancelled. [onFrame] gets the seconds since the last frame.
 *
 * It never stops on its own while it can be seen. It rests completely while [hidden], and draws about 30 frames a second while [relaxed].
 * It ends at once when Android's own animations are turned off.
 */
internal suspend fun runAmbientFrames(
    relaxed: () -> Boolean,
    hidden: () -> Boolean,
    onFrame: (Float) -> Unit,
) {
    if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return
    fun awake() = AppPowerPolicy.isUiActivelyVisible()
    var last = 0L
    while (true) {
        if (hidden() || !awake()) {
            combine(AppPowerPolicy.state, snapshotFlow { hidden() }) { _, covered -> !covered && awake() }.first { it }
            last = 0L
        }
        if (relaxed()) delay(RELAXED_REST_MS)
        withFrameNanos { now ->
            if (hidden() || !awake()) return@withFrameNanos
            val seconds = if (last == 0L) 0f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            onFrame(seconds)
        }
    }
}
