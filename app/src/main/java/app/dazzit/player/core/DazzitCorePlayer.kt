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
    private var lastStatus: OutputStatus? = null
    private var eq: PeqPreset? = null

    fun helloFromCore(): String = "Dazzit Audio Core v1.0.0 (Native Kotlin Engine)"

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

    fun setEq(preset: PeqPreset?) {
        synchronized(lock) {
            this.eq = preset
            recomputeLocked()
        }
    }

    fun clearSource() {
        synchronized(lock) {
            this.source = null
            this.sourceFormat = null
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

    private fun dspActiveLocked(): Boolean = eq?.let { PeqEngine.changesAudio(it) } == true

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
