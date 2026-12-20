package app.dazzit.player.core.dsp

import app.dazzit.player.core.PeqPreset

/**
 * Per-output PCM filter state shared by local PCM, decimated DSD and receivers.
 * Never share instances between audio threads. Encoded DSD and direct PCM bypass this chain.
 */
internal class PcmEffects {
    private var rate = 0
    private var channels = 0
    private var preset: PeqPreset? = null
    private var tubeSettings: TubeAmpSettings? = null
    private var dacSettings: R2rDacSettings? = null
    private var eq: PeqProcessor? = null
    private var tube: TubeAmpProcessor? = null
    private var dac: R2rDacProcessor? = null
    private var pitch: Tuning432Processor? = null

    fun update(
        sampleRate: Int,
        channelCount: Int,
        peq: PeqPreset?,
        amp: TubeAmpSettings,
        ladder: R2rDacSettings,
        tuning: Tuning432Settings,
    ): Boolean {
        val changed = sampleRate != rate || channelCount != channels
        rate = sampleRate
        channels = channelCount
        if (changed || peq !== preset) {
            preset = peq
            eq = peq?.takeIf { PeqEngine.changesAudio(it) }?.let { PeqProcessor(it, rate, channels) }
        }
        if (changed || amp != tubeSettings) {
            tubeSettings = amp
            tube = if (amp.isAudiblyChanging()) TubeAmpProcessor(amp, rate, channels) else null
        }
        if (changed || ladder != dacSettings) {
            dacSettings = ladder
            dac = if (ladder.isAudiblyChanging()) R2rDacProcessor(ladder, rate, channels) else null
        }
        if (!tuning.enabled || tuning.speedChangeEnabled) pitch = null
        else if (changed || pitch == null) pitch = Tuning432Processor(rate, channels)
        // Varispeed uses AudioTrack's playback rate, so it still disqualifies direct PCM.
        return eq != null || tube != null || dac != null || tuning.enabled
    }

    fun process(samples: FloatArray, gain: ReplayGainProcessor? = null) {
        eq?.processInterleaved(samples)
        tube?.processInterleaved(samples)
        dac?.processInterleaved(samples)
        gain?.processInPlace(samples)
        pitch?.processPitchShiftInPlace(samples)
    }
}
