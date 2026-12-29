package app.dazzit.player.core.dsp

import app.dazzit.player.core.EasyEqCompressorMode
import app.dazzit.player.core.PeqPreset
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Per-output PCM filter state shared by local PCM, decimated DSD and receivers.
 * Never share instances between audio threads. Encoded DSD and direct PCM bypass this chain.
 */
internal class PcmEffects {
    companion object {
        @Volatile
        var globalChannelBalance: Float = 0f

        @Volatile
        var globalCompressorMode: EasyEqCompressorMode = EasyEqCompressorMode.OFF

        @Volatile
        var globalOutputLimiter: Boolean = false

        @Volatile
        var globalCrossfeed: CrossfeedLevel = CrossfeedLevel.OFF

        @Volatile
        var globalImpulse: ImpulseResponse? = null

        @Volatile
        var globalIso226Loudness: Iso226LoudnessSettings = Iso226LoudnessSettings()

        @Volatile
        var globalLookaheadLimiter: LookaheadLimiterSettings = LookaheadLimiterSettings()

        fun isIso226Active(settings: Iso226LoudnessSettings): Boolean =
            settings.enabled &&
                settings.referenceDb.isFinite() &&
                settings.attenuationDb.isFinite() &&
                settings.attenuationDb < -0.5f &&
                settings.strength.isFinite() &&
                settings.strength > 0f

        /** True when one of the shared effects is on, so untouched PCM must not be sent straight to the output. */
        fun anyGlobalActive(): Boolean = abs(globalChannelBalance) > 0.005f ||
            globalCompressorMode != EasyEqCompressorMode.OFF || globalOutputLimiter ||
            globalCrossfeed != CrossfeedLevel.OFF || globalImpulse != null ||
            isIso226Active(globalIso226Loudness) || globalLookaheadLimiter.enabled
    }

    private var rate = 0
    private var channels = 0
    private var preset: PeqPreset? = null
    private var tubeSettings: TubeAmpSettings? = null
    private var dacSettings: R2rDacSettings? = null
    private var eq: PeqProcessor? = null
    private var tube: TubeAmpProcessor? = null
    private var dac: R2rDacProcessor? = null
    private var pitch: Tuning432Processor? = null
    private var crossfeedLevel = CrossfeedLevel.OFF
    private var crossfeed: CrossfeedProcessor? = null
    private var impulse: ImpulseResponse? = null
    private var convolver: Convolver? = null
    private var preparing: java.util.concurrent.CompletableFuture<Convolver?>? = null
    private var isoSettings = Iso226LoudnessSettings()
    private var isoLoudness: Iso226Loudness? = null
    private var limiterSettings = LookaheadLimiterSettings()
    private var limiter: LookaheadLimiter? = null
    private var env = 0f

    fun update(
        sampleRate: Int,
        channelCount: Int,
        peq: PeqPreset?,
        amp: TubeAmpSettings,
        ladder: R2rDacSettings,
        tuning: Tuning432Settings,
    ): Boolean {
        val changed = sampleRate != rate || channelCount != channels
        if (changed) env = 0f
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
        val shift = tuning.shiftRatio
        if (shift == 1.0) {
            pitch = null
        } else {
            if (changed || pitch == null) pitch = Tuning432Processor(rate, channels)
            pitch?.setShiftRatio(shift)
        }
        val level = globalCrossfeed
        if (changed || level != crossfeedLevel) {
            crossfeedLevel = level
            crossfeed = if (level == CrossfeedLevel.OFF || channels != 2) null else CrossfeedProcessor(level, rate)
        }
        val correction = globalImpulse
        if (changed || correction !== impulse) {
            impulse = correction
            convolver = null
            preparing = if (correction != null && channels == 2) correction.convolver(rate) else null
        }
        // Several megabytes of history are made on the worker, never here.
        if (preparing?.isDone == true) {
            convolver = preparing?.getNow(null)
            preparing = null
        }
        val iso = globalIso226Loudness
        if (changed || iso != isoSettings) {
            isoSettings = iso
            if (rate < 8_000 || channels !in 1..2 || !isIso226Active(iso)) {
                isoLoudness?.setSettings(Iso226LoudnessSettings())
            } else {
                val live = isoLoudness
                if (live == null || changed) isoLoudness = Iso226Loudness(rate, channels, iso)
                else live.setSettings(iso)
            }
        }
        val lim = globalLookaheadLimiter
        if (changed || lim != limiterSettings) {
            limiterSettings = lim
            limiter = if (rate > 0 && channels in 1..2 && lim.enabled) {
                LookaheadLimiter(rate, channels, lim)
            } else {
                null
            }
        }
        // Varispeed uses AudioTrack's playback rate, so it still disqualifies direct PCM.
        return eq != null || tube != null || dac != null || tuning.enabled || anyGlobalActive()
    }

    /** Sound from before a jump must not ring on after it. */
    fun afterSeek() {
        convolver?.reset()
        pitch?.reset()
        isoLoudness?.reset()
        limiter?.reset()
        env = 0f
        // Rebuild the small stateful filters on the next update, even at the same rate.
        eq = null
        preset = null
        tube = null
        tubeSettings = null
        dac = null
        dacSettings = null
        crossfeed = null
        crossfeedLevel = CrossfeedLevel.OFF
    }

    /** What the correction still holds when a song ends, already processed. Null when there is nothing. */
    fun takeTail(gain: ReplayGainProcessor? = null): FloatArray? {
        val frames = maxOf(convolver?.delayFrames ?: 0, limiter?.latencyFrames() ?: 0)
        if (frames <= 0) return null
        return FloatArray(frames * channels).also { process(it, gain) }
    }

    fun process(samples: FloatArray, gain: ReplayGainProcessor? = null) {
        eq?.processInterleaved(samples)
        convolver?.processInterleaved(samples)
        tube?.processInterleaved(samples)
        dac?.processInterleaved(samples)
        gain?.processInPlace(samples)
        crossfeed?.processInterleaved(samples)
        pitch?.processPitchShiftInPlace(samples)
        val comp = globalCompressorMode
        if (comp != EasyEqCompressorMode.OFF && rate > 0 && channels > 0) {
            // Stereo-linked single-band soft compressor/limiter (negligible CPU on DAPs).
            val (threshDb, ratio, atkMs, relMs, makeupDb) = when (comp) {
                EasyEqCompressorMode.LIGHT -> CompParams(-14f, 2.5f, 12f, 180f, 1.5f)
                EasyEqCompressorMode.NIGHT -> CompParams(-22f, 4.0f, 6f, 260f, 3.0f)
                EasyEqCompressorMode.OFF -> CompParams(0f, 1f, 10f, 100f, 0f)
            }
            val threshLin = 10.0.pow(threshDb / 20.0).toFloat()
            val makeupLin = 10.0.pow(makeupDb / 20.0).toFloat()
            val atkCoeff = exp(-1.0 / (atkMs * 0.001 * rate)).toFloat()
            val relCoeff = exp(-1.0 / (relMs * 0.001 * rate)).toFloat()
            val invRatioDiff = 1f - (1f / ratio)
            var e = env
            var i = 0
            while (i < samples.size) {
                var peak = 0f
                for (ch in 0 until channels) {
                    val idx = i + ch
                    if (idx < samples.size) peak = max(peak, abs(samples[idx]))
                }
                val coeff = if (peak > e) atkCoeff else relCoeff
                e = coeff * e + (1f - coeff) * peak
                val compGain = if (e > threshLin && e > 1e-6f) {
                    (threshLin / e).pow(invRatioDiff)
                } else {
                    1f
                }
                val totalGain = compGain * makeupLin
                for (ch in 0 until channels) {
                    val idx = i + ch
                    if (idx < samples.size) samples[idx] *= totalGain
                }
                i += channels
            }
            env = e
        }
        if (globalOutputLimiter) {
            for (i in samples.indices) {
                val x = samples[i]
                if (x > 0.92f) samples[i] = 0.92f + 0.08f * tanh((x - 0.92f) / 0.08f)
                else if (x < -0.92f) samples[i] = -0.92f + 0.08f * tanh((x + 0.92f) / 0.08f)
            }
        }
        isoLoudness?.takeIf { it.isActive() }?.process(samples)
        limiter?.takeIf { it.isActive() }?.process(samples)
        val bal = globalChannelBalance.coerceIn(-1f, 1f)
        if (channels >= 2 && abs(bal) > 0.005f) {
            val leftGain = if (bal > 0f) (1f - bal) else 1f
            val rightGain = if (bal < 0f) (1f + bal) else 1f
            var i = 0
            while (i + 1 < samples.size) {
                samples[i] *= leftGain
                samples[i + 1] *= rightGain
                i += channels
            }
        }
    }

    private data class CompParams(
        val threshDb: Float,
        val ratio: Float,
        val atkMs: Float,
        val relMs: Float,
        val makeupDb: Float,
    )
}
