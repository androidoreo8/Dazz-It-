package app.dazzit.player.core

/**
 * The single source of truth for the fidelity label.
 *
 * Nothing else in the project may decide "Bit-Perfect". Every rule
 * here errs on the side of a LOWER label: when unsure, degrade.
 */
object FidelityEngine {

    fun compute(
        source: TrackSource?,
        sourceFormat: AudioFormat?,
        facts: OutputFacts?,
        softwareDsp: Boolean,
    ): OutputStatus {
        if (source == null) {
            return OutputStatus.IDLE
        }

        // 1. Lossy sources can never be bit-perfect. This is structural.
        when (source) {
            is TrackSource.YouTubeMusic -> return OutputStatus.LOSSY
            is TrackSource.LocalFile -> if (!source.codec.isLossless()) return OutputStatus.LOSSY
            is TrackSource.PeerStream -> Unit
        }

        // 2. We altered the samples ourselves.
        if (softwareDsp) {
            return OutputStatus.PROCESSING
        }

        // 3. No facts, or facts that are guesses: degrade.
        if (facts == null || facts.verification != Verification.VERIFIED) {
            return OutputStatus.PROCESSING
        }

        // 4. Android path must not touch the audio.
        if (facts.effectsActive || facts.volumeMode != VolumeMode.HARDWARE) {
            return OutputStatus.PROCESSING
        }
        if (facts.deviceType == OutputDeviceType.BLUETOOTH) {
            return OutputStatus.PROCESSING
        }
        when (facts.mixerBehaviorGranted) {
            MixerBehavior.BIT_PERFECT, MixerBehavior.EXCLUSIVE_DIRECT -> Unit
            MixerBehavior.DEFAULT, MixerBehavior.UNSPECIFIED -> return OutputStatus.PROCESSING
        }

        // 5. The format the DAC runs at must equal the source format (or carry exact DoP for 1-bit DSD).
        return if (sourceFormat != null && facts.actualFormat != null &&
            formatsMatchForSource(source, sourceFormat, facts.actualFormat)
        ) {
            OutputStatus.BIT_PERFECT
        } else {
            OutputStatus.PROCESSING
        }
    }

    private fun formatsMatchForSource(
        source: TrackSource,
        src: AudioFormat,
        actual: AudioFormat,
    ): Boolean {
        if (src == actual) return true
        if (source is TrackSource.LocalFile && source.codec.isDsd() && src.bitDepth == 1 && src.sampleRate % 16 == 0) {
            val expectedDopRate = src.sampleRate / 16
            return actual.channels == src.channels &&
                actual.sampleRate == expectedDopRate &&
                (actual.bitDepth == 24 || actual.bitDepth == 32)
        }
        return false
    }
}
