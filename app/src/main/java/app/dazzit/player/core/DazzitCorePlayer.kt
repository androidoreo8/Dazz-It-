package app.dazzit.player.core

import app.dazzit.player.core.dsp.PeqEngine

/**
 * Core player state coordinator owning source metadata, renegotiation state,
 * and delegating ALL fidelity truth decisions (`OutputStatus`) to the
 * authoritative Rust `Player` engine via [FidelityAuthority].
 */
class DazzitCorePlayer(
    private val authority: FidelityAuthority = RustFidelityBridge.createDefault(),
) : AutoCloseable {
    private val lock = Any()
    private var observer: PlaybackObserver? = null
    private var source: TrackSource? = null
    private var sourceFormat: AudioFormat? = null
    private var facts: OutputFacts? = null
    private var playbackState: PlaybackState = PlaybackState.Stopped
    private var eq: PeqPreset? = null
    private var ditherActive: Boolean = false
    private var dsdDecimatingActive: Boolean = false

    val isRustFidelityActive: Boolean
        get() = authority.isRustBacked

    fun fidelityAuthorityLabel(): String =
        if (authority.isRustBacked) "Rust fidelity.rs (authoritative)"
        else "Fallback mode (Bit-Perfect disabled)"

    fun helloFromCore(): String = authority.hello()

    fun setObserver(observer: PlaybackObserver) {
        synchronized(lock) {
            this.observer = observer
        }
        authority.setObserver(observer)
    }

    fun reportOutputFacts(facts: OutputFacts) {
        synchronized(lock) {
            this.facts = facts
        }
        authority.reportOutputFacts(facts)
    }

    fun loadSource(source: TrackSource, format: AudioFormat) {
        synchronized(lock) {
            this.source = source
            this.sourceFormat = format
        }
        authority.loadSource(source, format)
    }

    fun updatePlaybackState(state: PlaybackState) {
        synchronized(lock) {
            this.playbackState = state
        }
    }

    fun reportStreamStats(bufferMs: Int, underruns: Int) {
        val obs = synchronized(lock) { observer }
        obs?.onStreamStats(bufferMs.coerceAtLeast(0), underruns.coerceAtLeast(0))
    }

    fun currentPlaybackState(): PlaybackState = synchronized(lock) { playbackState }

    fun beginFormatRenegotiation(targetFormat: AudioFormat): RenegotiationStateMachine.Transition {
        val activeState = synchronized(lock) {
            if (playbackState is PlaybackState.Playing) playbackState
            else PlaybackState.Playing(0L, 0L)
        }
        val transition = RenegotiationStateMachine.transition(
            state = activeState,
            event = RenegotiationStateMachine.Event.FormatChange(targetFormat),
        )
        val obs = synchronized(lock) {
            playbackState = transition.next
            observer
        }
        obs?.onStateChanged(transition.next)
        return transition
    }

    fun completeHardwareLock(freshFacts: OutputFacts): RenegotiationStateMachine.Transition {
        val transition = synchronized(lock) {
            val t = RenegotiationStateMachine.transition(
                state = playbackState,
                event = RenegotiationStateMachine.Event.HardwareLocked,
            )
            playbackState = t.next
            facts = freshFacts
            t
        }
        authority.reportOutputFacts(freshFacts)
        val obs = synchronized(lock) { observer }
        obs?.onStateChanged(transition.next)
        return transition
    }

    fun failHardwareRenegotiation(
        fallbackAvailable: Boolean,
        fallbackFacts: OutputFacts? = null,
    ): RenegotiationStateMachine.Transition {
        var shouldClear = false
        val transition = synchronized(lock) {
            val t = RenegotiationStateMachine.transition(
                state = playbackState,
                event = RenegotiationStateMachine.Event.HardwareFailed(fallbackAvailable),
            )
            playbackState = t.next
            if (fallbackAvailable && fallbackFacts != null) {
                facts = fallbackFacts
            } else if (!fallbackAvailable) {
                source = null
                sourceFormat = null
                facts = null
                shouldClear = true
            }
            t
        }
        if (shouldClear) {
            authority.clearSource()
        } else if (fallbackAvailable && fallbackFacts != null) {
            authority.reportOutputFacts(fallbackFacts)
        }
        val obs = synchronized(lock) { observer }
        transition.effects.filterIsInstance<RenegotiationStateMachine.Effect.EmitError>()
            .forEach { obs?.onError(it.message) }
        obs?.onStateChanged(transition.next)
        return transition
    }

    fun abortRenegotiation(): RenegotiationStateMachine.Transition {
        var shouldClear = false
        val transition = synchronized(lock) {
            val t = RenegotiationStateMachine.transition(
                state = playbackState,
                event = RenegotiationStateMachine.Event.StopOrDisconnect,
            )
            if (t.next is PlaybackState.Stopped) {
                playbackState = PlaybackState.Stopped
                if (t.effects.any { it is RenegotiationStateMachine.Effect.SetStatusIdle }) {
                    source = null
                    sourceFormat = null
                    shouldClear = true
                }
            }
            t
        }
        if (shouldClear) {
            authority.clearSource()
        }
        val obs = synchronized(lock) { observer }
        obs?.onStateChanged(transition.next)
        return transition
    }

    fun setEq(preset: PeqPreset?) {
        synchronized(lock) {
            this.eq = preset
        }
        authority.setEq(preset)
    }

    fun setDitherActive(active: Boolean) {
        val changed = synchronized(lock) {
            val diff = this.ditherActive != active
            this.ditherActive = active
            diff
        }
        if (changed) {
            authority.setDitherActive(active)
        }
    }

    fun setDsdDecimating(active: Boolean) {
        val changed = synchronized(lock) {
            val diff = this.dsdDecimatingActive != active
            this.dsdDecimatingActive = active
            diff
        }
        if (changed) {
            authority.setDsdDecimating(active)
        }
    }

    fun clearSource() {
        synchronized(lock) {
            this.source = null
            this.sourceFormat = null
            this.dsdDecimatingActive = false
            this.playbackState = PlaybackState.Stopped
        }
        authority.clearSource()
    }

    fun setAutomixActive(active: Boolean) = authority.setAutomixActive(active)

    fun currentStatus(): OutputStatus = authority.currentStatus()

    fun currentFacts(): OutputFacts? = synchronized(lock) { facts }

    fun currentSource(): TrackSource? = synchronized(lock) { source }

    fun currentSourceFormat(): AudioFormat? = synchronized(lock) { sourceFormat }

    fun isDspActive(): Boolean = synchronized(lock) {
        ditherActive || dsdDecimatingActive || (eq?.let { PeqEngine.changesAudio(it) } == true)
    }

    fun emitTestEvents() {
        authority.emitTestEvents()
    }

    override fun close() {
        authority.close()
    }
}
