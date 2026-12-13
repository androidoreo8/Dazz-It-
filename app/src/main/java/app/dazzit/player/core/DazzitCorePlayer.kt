package app.dazzit.player.core

import app.dazzit.player.core.dsp.PeqEngine

/**
 * Core player state coordinator owning source, output facts, EQ preset,
 * and observer push notifications.
 */
class DazzitCorePlayer {
    private val lock = Any()
    private var observer: PlaybackObserver? = null
    private var source: TrackSource? = null
    private var sourceFormat: AudioFormat? = null
    private var facts: OutputFacts? = null
    private var playbackState: PlaybackState = PlaybackState.Stopped
    private var lastStatus: OutputStatus? = null
    private var eq: PeqPreset? = null
    private var ditherActive: Boolean = false
    private var dsdDecimatingActive: Boolean = false

    fun helloFromCore(): String = "Dazz It! Engine v1.0.0"

    fun setObserver(observer: PlaybackObserver) {
        synchronized(lock) {
            this.observer = observer
        }
    }

    fun reportOutputFacts(facts: OutputFacts) {
        synchronized(lock) {
            this.facts = facts
            recomputeLocked()
        }
    }

    fun loadSource(source: TrackSource, format: AudioFormat) {
        synchronized(lock) {
            this.source = source
            this.sourceFormat = format
            recomputeLocked()
        }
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
            recomputeLocked()
            t
        }
        val obs = synchronized(lock) { observer }
        obs?.onStateChanged(transition.next)
        return transition
    }

    fun failHardwareRenegotiation(
        fallbackAvailable: Boolean,
        fallbackFacts: OutputFacts? = null,
    ): RenegotiationStateMachine.Transition {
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
            }
            recomputeLocked()
            t
        }
        val obs = synchronized(lock) { observer }
        transition.effects.filterIsInstance<RenegotiationStateMachine.Effect.EmitError>()
            .forEach { obs?.onError(it.message) }
        obs?.onStateChanged(transition.next)
        return transition
    }

    fun abortRenegotiation(): RenegotiationStateMachine.Transition {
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
                }
                recomputeLocked()
            }
            t
        }
        val obs = synchronized(lock) { observer }
        obs?.onStateChanged(transition.next)
        return transition
    }

    fun setEq(preset: PeqPreset?) {
        synchronized(lock) {
            this.eq = preset
            recomputeLocked()
        }
    }

    fun setDitherActive(active: Boolean) {
        synchronized(lock) {
            if (this.ditherActive != active) {
                this.ditherActive = active
                recomputeLocked()
            }
        }
    }

    fun setDsdDecimating(active: Boolean) {
        synchronized(lock) {
            if (this.dsdDecimatingActive != active) {
                this.dsdDecimatingActive = active
                recomputeLocked()
            }
        }
    }

    fun clearSource() {
        synchronized(lock) {
            this.source = null
            this.sourceFormat = null
            this.dsdDecimatingActive = false
            this.playbackState = PlaybackState.Stopped
            recomputeLocked()
        }
    }

    fun currentStatus(): OutputStatus = synchronized(lock) {
        FidelityEngine.compute(
            source = source,
            sourceFormat = sourceFormat,
            facts = facts,
            softwareDsp = dspActiveLocked(),
        )
    }

    fun currentFacts(): OutputFacts? = synchronized(lock) { facts }

    fun currentSource(): TrackSource? = synchronized(lock) { source }

    fun currentSourceFormat(): AudioFormat? = synchronized(lock) { sourceFormat }

    fun isDspActive(): Boolean = synchronized(lock) { dspActiveLocked() }

    fun emitTestEvents() {
        val obs = synchronized(lock) { observer }
        obs?.onStateChanged(PlaybackState.Stopped)
        obs?.onOutputStatusChanged(OutputStatus.IDLE)
    }

    private fun dspActiveLocked(): Boolean =
        ditherActive || dsdDecimatingActive || (eq?.let { PeqEngine.changesAudio(it) } == true)

    private fun recomputeLocked() {
        val status = FidelityEngine.compute(
            source = source,
            sourceFormat = sourceFormat,
            facts = facts,
            softwareDsp = dspActiveLocked(),
        )
        if (lastStatus != status) {
            lastStatus = status
            observer?.onOutputStatusChanged(status)
        }
    }
}
