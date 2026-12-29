package app.dazzit.player.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** One coherent snapshot for audio callbacks, UI clocks and background work. */
internal data class PowerState(
    val appVisible: Boolean = false,
    val screenInteractive: Boolean = false,
    val playerExpanded: Boolean = false,
    val lockscreenVisible: Boolean = false,
    val weakChipset: Boolean = false,
    val maxVisualizerFps: Int = 60,
    val playing: Boolean = false,
) {
    fun isUiActivelyVisible() = screenInteractive && (appVisible || lockscreenVisible)
    fun isHomeBackdropActive() = screenInteractive && appVisible && !playerExpanded
    fun shouldThrottleBackgroundPosition() = !isUiActivelyVisible()
    fun visualizerMinIntervalMs(deepPerf: Boolean) =
        if (deepPerf || !isUiActivelyVisible()) Long.MAX_VALUE else 1000L / maxVisualizerFps.coerceIn(1, 1000)
    fun checkpointIntervalMs() = when {
        !screenInteractive -> 45_000L
        !isUiActivelyVisible() -> 30_000L
        else -> 15_000L
    }
    fun listeningStatsFlushIntervalMs() = if (isUiActivelyVisible()) 90_000L else 120_000L
    fun sessionPositionSyncIntervalMs() = when {
        !screenInteractive -> 8_000L
        !isUiActivelyVisible() -> 4_000L
        else -> 1_000L
    }
    fun shouldRunBackgroundEnrichment() = screenInteractive && (appVisible || !weakChipset || !playing)
    fun wallpaperAwake(idleMs: Long) = isHomeBackdropActive() &&
        idleMs < if (weakChipset && !playing) 250L else 6_000L
}

internal object AppPowerPolicy {
    // Standalone telemetry readers have no Android lifecycle. initialize() binds the real
    // process before a service or activity can start an engine, including headless starts.
    private val mutable = MutableStateFlow(PowerState(appVisible = true, screenInteractive = true))
    val state = mutable.asStateFlow()
    val visible = state.map { it.isUiActivelyVisible() }.distinctUntilChanged()
    fun update(change: (PowerState) -> PowerState) = mutable.update(change)
    fun isUiActivelyVisible() = state.value.isUiActivelyVisible()
    fun isHomeBackdropActive() = state.value.isHomeBackdropActive()
    fun shouldThrottleBackgroundPosition() = state.value.shouldThrottleBackgroundPosition()
    fun visualizerMinIntervalMs(deepPerf: Boolean) = state.value.visualizerMinIntervalMs(deepPerf)
    fun checkpointIntervalMs() = state.value.checkpointIntervalMs()
    fun listeningStatsFlushIntervalMs() = state.value.listeningStatsFlushIntervalMs()
    fun sessionPositionSyncIntervalMs() = state.value.sessionPositionSyncIntervalMs()
    fun shouldRunBackgroundEnrichment() = state.value.shouldRunBackgroundEnrichment()

    fun nowMs() = System.nanoTime() / 1_000_000L
    @Volatile var lastUserInteractionMs = nowMs()
        private set
    private val wakes = MutableStateFlow(lastUserInteractionMs)
    val interactionWake = wakes.asStateFlow()

    // A gesture only signals sleepers on the first event after a rest. MOVE is a timestamp write.
    fun interact(now: Long = nowMs()) {
        val previous = lastUserInteractionMs
        lastUserInteractionMs = now
        if (now - previous >= 250L) wakes.value = now
    }

    fun setPlaying(playing: Boolean) {
        if (playing && !state.value.playing) interact()
        update { it.copy(playing = playing) }
    }

    fun refreshScreen(context: Context) {
        val interactive = context.getSystemService(PowerManager::class.java)?.isInteractive == true
        update { it.copy(screenInteractive = interactive) }
    }

    private var initialized = false

    // Activity receivers disappear on task removal. Keep tracking the display for the service.
    @Synchronized fun initialize(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        val profile = LowEndChipsetProfile.detect(app)
        mutable.value = PowerState(weakChipset = profile.isWeakChipset, maxVisualizerFps = profile.maxVisualizerFps)
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                update { it.copy(screenInteractive = intent.action == Intent.ACTION_SCREEN_ON) }
            }
        }, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) },
            ContextCompat.RECEIVER_NOT_EXPORTED)
        refreshScreen(app)
        initialized = true
    }
}
