package app.dazzit.player.core.dsp

import app.dazzit.player.core.FilterKind
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * A=432 Hz concert-pitch tuning configuration.
 *
 * - [speedChangeEnabled] = `true` (default): Pure analog varispeed (`432 / 440 ≈ 0.981818×`),
 *   lowering both pitch and playback tempo together with zero granular artifacts.
 * - [speedChangeEnabled] = `false`: Real-time dual-window pitch shifter (`-31.77 cents`)
 *   preserving original playback tempo.
 */
@Serializable
data class Tuning432Settings(
    val enabled: Boolean = false,
    val speedChangeEnabled: Boolean = true,
) {
    companion object {
        const val RATIO_432_OVER_440: Double = 432.0 / 440.0
        const val RATIO_432_OVER_440_F: Float = (432.0 / 440.0).toFloat()
        const val CENTS_SHIFT: Double = -31.76665363342977
    }
}

/**
 * Real-time A=432 Hz processor supporting:
 * 1) Hardware/playback-rate varispeed calculation (`speedChangeEnabled = true`)
 * 2) Allocation-free Hann-windowed dual-read-head pitch shifting (`speedChangeEnabled = false`)
 */
class Tuning432Processor(
    private val sampleRate: Int,
    channels: Int,
) {
    private val channelCount: Int = channels.coerceAtLeast(1)
    // 48 ms window gives smooth pitch-down tracking for musical program material
    private val windowSamples: Int = ((sampleRate * 0.048).roundToInt()).coerceIn(512, 8192)
    private val delayBufSize: Int = nextPowerOfTwo(windowSamples * 2)
    private val delayMask: Int = delayBufSize - 1

    private val ringBuffers: Array<FloatArray> = Array(channelCount) { FloatArray(delayBufSize) }
    private var writePos: Int = 0
    // Delay phase in [0, 1) advancing at (1 - 432/440) / windowSamples per frame
    private var phase: Double = 0.0
    private val phaseIncrement: Double = (1.0 - Tuning432Settings.RATIO_432_OVER_440) / windowSamples.toDouble()

    /**
     * Shifts interleaved float PCM pitch down by 432/440 (-31.77 cents) in-place while
     * preserving original tempo and sample count. Zero heap allocations.
     */
    fun processPitchShiftInPlace(samples: FloatArray, sampleCount: Int = samples.size) {
        val frames = sampleCount / channelCount
        if (frames <= 0) return

        var sampleIdx = 0
        for (f in 0 until frames) {
            val p1 = phase
            val p2 = if (p1 + 0.5 >= 1.0) p1 - 0.5 else p1 + 0.5

            // Smooth raised-cosine (Hann) crossfade weights: w1 + w2 == 1.0 everywhere
            val w1 = (0.5 * (1.0 - cos(2.0 * PI * p1))).toFloat()
            val w2 = (0.5 * (1.0 - cos(2.0 * PI * p2))).toFloat()

            val d1 = p1 * windowSamples
            val d2 = p2 * windowSamples

            val wp = writePos
            for (ch in 0 until channelCount) {
                val buf = ringBuffers[ch]
                buf[wp] = samples[sampleIdx + ch]
                val s1 = readLinear(buf, wp, d1)
                val s2 = readLinear(buf, wp, d2)
                samples[sampleIdx + ch] = PeqProcessor.softLimitSample(s1 * w1 + s2 * w2)
            }

            writePos = (wp + 1) and delayMask
            phase += phaseIncrement
            if (phase >= 1.0) phase -= 1.0
            sampleIdx += channelCount
        }
    }

    private fun readLinear(buf: FloatArray, wp: Int, delaySamples: Double): Float {
        val intDelay = delaySamples.toInt()
        val frac = (delaySamples - intDelay).toFloat()
        val idx0 = (wp - intDelay) and delayMask
        val idx1 = (idx0 - 1) and delayMask
        return buf[idx0] * (1f - frac) + buf[idx1] * frac
    }

    fun reset() {
        ringBuffers.forEach { it.fill(0f) }
        writePos = 0
        phase = 0.0
    }

    companion object {
        fun varispeedSampleRateHz(nominalSampleRateHz: Int): Int {
            val safeRate = nominalSampleRateHz.coerceAtLeast(8_000)
            return (safeRate * Tuning432Settings.RATIO_432_OVER_440).roundToInt().coerceAtLeast(4_000)
        }

        private fun nextPowerOfTwo(v: Int): Int {
            var n = 1
            while (n < v) n = n shl 1
            return n
        }
    }
}

/**
 * Vacuum tube amplifier topologies with distinct even/odd harmonic profiles and transformer voicing.
 */
enum class TubeTopology(
    val title: String,
    val subtitle: String,
    val evenHarmonic: Float,
    val oddHarmonic: Float,
    val warmthDb: Float,
    val hfRolloffHz: Float,
) {
    TRIODE_300B(
        title = "300B Triode",
        subtitle = "Lush 2nd-order even harmonics & warm midrange bloom",
        evenHarmonic = 0.26f,
        oddHarmonic = 0.08f,
        warmthDb = 1.8f,
        hfRolloffHz = 14_500f,
    ),
    PENTODE_EL34(
        title = "EL34 Pentode",
        subtitle = "Expressive midrange saturation & balanced harmonic bite",
        evenHarmonic = 0.16f,
        oddHarmonic = 0.20f,
        warmthDb = 1.3f,
        hfRolloffHz = 12_800f,
    ),
    PUSH_PULL_KT88(
        title = "KT88 Push-Pull",
        subtitle = "Authoritative low end with tight odd-order headroom",
        evenHarmonic = 0.09f,
        oddHarmonic = 0.24f,
        warmthDb = 0.9f,
        hfRolloffHz = 16_500f,
    ),
    PREAMP_12AX7(
        title = "12AX7 Preamp",
        subtitle = "Asymmetric cathode-bias warmth & silky treble roll-off",
        evenHarmonic = 0.30f,
        oddHarmonic = 0.15f,
        warmthDb = 1.5f,
        hfRolloffHz = 11_200f,
    );

    companion object {
        fun fromStoredName(raw: String?): TubeTopology =
            entries.firstOrNull { it.name == raw } ?: TRIODE_300B
    }
}

@Serializable
data class TubeAmpSettings(
    val enabled: Boolean = false,
    val topology: TubeTopology = TubeTopology.TRIODE_300B,
    val drive: Float = 0.35f,
    val biasAsymmetry: Float = 0.40f,
    val transformerWarmth: Float = 0.45f,
    val wetMix: Float = 0.70f,
) {
    fun clamped(): TubeAmpSettings = copy(
        drive = drive.coerceIn(0f, 1f),
        biasAsymmetry = biasAsymmetry.coerceIn(0f, 1f),
        transformerWarmth = transformerWarmth.coerceIn(0f, 1f),
        wetMix = wetMix.coerceIn(0f, 1f),
    )

    fun isAudiblyChanging(): Boolean = enabled && wetMix > 0.005f
}

/**
 * Real-time vacuum tube amplifier & output-transformer simulator.
 *
 * Signal flow (zero allocations per buffer):
 * 1. Cathode-bias asymmetric triode/pentode waveshaper generating authentic 2nd (even) and 3rd (odd) harmonics
 * 2. 12 Hz 1st-order DC blocker removing rectification DC offset
 * 3. Output-transformer low-end warmth shelf (~110 Hz) + silk HF roll-off shelf
 * 4. Loudness-compensated Dry/Wet mix + transparent soft peak guard
 */
class TubeAmpProcessor(
    settings: TubeAmpSettings,
    sampleRate: Int,
    channels: Int,
) {
    private val cfg: TubeAmpSettings = settings.clamped()
    private val channelCount: Int = channels.coerceAtLeast(1)

    // Pre-gain drive and asymmetric grid bias
    private val preGain: Float = 1.0f + cfg.drive * 2.8f
    private val biasShift: Float = cfg.biasAsymmetry * cfg.topology.evenHarmonic * (0.45f + cfg.drive * 0.95f)
    private val oddScale: Float = 1.0f + cfg.topology.oddHarmonic * (0.6f + cfg.drive * 1.4f)
    private val trimGain: Float = 1.0f / (1.0f + cfg.drive * 0.72f)

    // 1st-order DC blocker (~12 Hz)
    private val dcCoeff: Float = exp(-2.0 * PI * 12.0 / sampleRate.coerceAtLeast(8_000)).toFloat()
    private val dcPrevIn = FloatArray(channelCount)
    private val dcPrevOut = FloatArray(channelCount)

    // Output transformer voicing biquads (low warmth + silk HF roll-off)
    private val warmthBiquad: Biquad? = Biquad.design(
        kind = FilterKind.LOW_SHELF,
        fs = sampleRate.toDouble(),
        f0 = 115.0,
        gainDb = (cfg.topology.warmthDb * (0.35f + cfg.transformerWarmth * 1.35f)).toDouble(),
        q = 0.68,
    )
    private val hfSilkBiquad: Biquad? = Biquad.design(
        kind = FilterKind.HIGH_SHELF,
        fs = sampleRate.toDouble(),
        f0 = cfg.topology.hfRolloffHz.toDouble().coerceAtMost(sampleRate * 0.44),
        gainDb = (-0.6 - cfg.transformerWarmth * 2.8).toDouble(),
        q = 0.65,
    )
    private val warmthStates = Array(channelCount) { BiquadState() }
    private val hfStates = Array(channelCount) { BiquadState() }

    private val wet: Float = cfg.wetMix
    private val dry: Float = 1.0f - cfg.wetMix

    fun processInterleaved(samples: FloatArray, sampleCount: Int = samples.size) {
        if (!cfg.isAudiblyChanging()) return
        val usable = sampleCount - (sampleCount % channelCount)
        var i = 0
        while (i < usable) {
            for (ch in 0 until channelCount) {
                val input = samples[i + ch]
                val shaped = shapeTubeSample(input)

                // DC blocking filter removes asymmetric rectification DC
                val dcOut = shaped - dcPrevIn[ch] + dcCoeff * dcPrevOut[ch]
                dcPrevIn[ch] = shaped
                dcPrevOut[ch] = dcOut

                var voiced = dcOut * trimGain
                warmthBiquad?.let { voiced = warmthStates[ch].process(it, voiced) }
                hfSilkBiquad?.let { voiced = hfStates[ch].process(it, voiced) }

                val blended = input * dry + voiced * wet
                samples[i + ch] = PeqProcessor.softLimitSample(blended)
            }
            i += channelCount
        }
    }

    /**
     * Asymmetric vacuum-tube transfer curve combining grid-current positive compression
     * (`tanh`) with gentler negative plate-cutoff rounding, producing musical 2nd & 3rd harmonics.
     */
    internal fun shapeTubeSample(x: Float): Float {
        val driven = x * preGain + biasShift
        val core = if (driven >= 0f) {
            tanh((driven * oddScale).toDouble()).toFloat()
        } else {
            val neg = driven * (0.86f + 0.14f * oddScale)
            neg / (1.0f + 0.58f * abs(neg))
        }
        // Subtle 2nd-order even-harmonic plate curvature
        val harmonic = core + cfg.topology.evenHarmonic * 0.22f * cfg.drive * (core * core)
        return harmonic
    }

    /**
     * Computes approximate transformer voicing magnitude in dB at [freqHz] for EQ/DSP visualization.
     */
    fun voicingResponseDb(freqHz: Float, sampleRateHz: Int): Float {
        if (!cfg.isAudiblyChanging()) return 0f
        var db = 0.0
        warmthBiquad?.let { db += it.responseDb(sampleRateHz.toDouble(), freqHz.toDouble()) }
        hfSilkBiquad?.let { db += it.responseDb(sampleRateHz.toDouble(), freqHz.toDouble()) }
        return (db * wet).toFloat()
    }
}
