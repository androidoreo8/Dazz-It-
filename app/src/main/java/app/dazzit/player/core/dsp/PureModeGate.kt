package app.dazzit.player.core.dsp

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single shared gate for Pure Mode.
 * Every sample-altering path checks this gate so new effects cannot forget it.
 * Saved user settings are never mutated when this gate is closed.
 */
object PureModeGate {
    private val _active = MutableStateFlow(false)
    val activeFlow: StateFlow<Boolean> = _active.asStateFlow()

    @Volatile
    var active: Boolean = false
        private set

    fun setActive(enabled: Boolean) {
        active = enabled
        _active.value = enabled
    }

    /** True when sample-altering processing is allowed right now. */
    val allowsProcessing: Boolean
        get() = !active

    /** Returns [value] when processing is allowed, or [off] when Pure Mode blocks it. */
    inline fun <T> gate(value: T, off: T): T = if (active) off else value

    /** Lets an already-running blend finish cleanly when Pure Mode turns on mid-blend. */
    fun shouldKeepMixRunning(automixEnabled: Boolean, blendInProgress: Boolean): Boolean =
        automixEnabled || blendInProgress

    /** Allows handoff for gapless playback, active automix, or finishing a started blend. */
    fun mixHandoffAllowed(gaplessEnabled: Boolean, automixEnabled: Boolean, mixDeck2Started: Boolean): Boolean =
        gaplessEnabled || automixEnabled || mixDeck2Started
}
