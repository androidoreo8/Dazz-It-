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
 * Retain the original two fields and defaults so saved 432 Hz profiles migrate unchanged.
 * referenceHz is the A4 equivalent, including for the C5 preset.
 */
@Serializable
data class Tuning432Settings(
    val enabled: Boolean = false,
    val speedChangeEnabled: Boolean = false,
    val referenceHz: Double = 432.0,
    val tempo: Float = 1f,
) {
    fun clamped() = copy(
        referenceHz = referenceHz.takeIf { it.isFinite() }?.coerceIn(400.0, 480.0) ?: 440.0,
        tempo = tempo.takeIf { it.isFinite() }?.coerceIn(0.75f, 1.25f) ?: 1f,
    )

    val pitchRatio: Double get() = if (enabled) referenceHz / 440.0 else 1.0
    val playbackRatio: Double get() = when {
        !enabled -> 1.0
        speedChangeEnabled -> pitchRatio
        else -> tempo.toDouble()
    }
    // The track rate changes both speed and pitch. Compensate only for the residual pitch.
    val shiftRatio: Double get() = pitchRatio / playbackRatio
    fun playbackRateHz(rate: Int): Int = (rate * playbackRatio).roundToInt()

    val referenceLabel: String get() = when {
        !enabled -> "A4 440 Hz"
        referenceHz == C5_528_AS_A4 -> "C5 528 Hz"
        else -> "A4 ${referenceHz.toString().removeSuffix(".0")} Hz"
    }
    val summaryLabel: String get() = when {
        !enabled -> "Off \u00b7 A4 440 Hz"
        speedChangeEnabled -> "$referenceLabel \u00b7 Varispeed"
        tempo == 1f -> "$referenceLabel \u00b7 Tempo lock"
        else -> "$referenceLabel \u00b7 ${(tempo * 100).roundToInt()}%"
    }

    companion object {
        // C5 is three equal-tempered semitones above A4, not exactly A4 = 444 Hz.
        val C5_528_AS_A4 = 528.0 / 2.0.pow(3.0 / 12.0)
        const val RATIO_432_OVER_440: Double = 432.0 / 440.0
        const val RATIO_432_OVER_440_F: Float = (432.0 / 440.0).toFloat()
        const val CENTS_SHIFT: Double = -31.76665363342977
    }
}

/** Dual-window pitch shifter, with phase continuity across live ratio changes. */
class Tuning432Processor(
    private val sampleRate: Int,
    channels: Int,
) {
    private val channelCount: Int = channels.coerceAtLeast(1)
    // 48 ms window for musical program material
    private val windowSamples: Int = ((sampleRate * 0.048).roundToInt()).coerceIn(512, 8192)
    private val delayBufSize: Int = nextPowerOfTwo(windowSamples * 2)
    private val delayMask: Int = delayBufSize - 1

    private val ringBuffers: Array<FloatArray> = Array(channelCount) { FloatArray(delayBufSize) }
    private var writePos: Int = 0
    private var phase: Double = 0.0
    private var phaseIncrement = (1.0 - Tuning432Settings.RATIO_432_OVER_440) / windowSamples

    fun setShiftRatio(ratio: Double) {
        phaseIncrement = (1.0 - ratio) / windowSamples
    }

    /** Preserve duration and sample count, including when shifting above concert pitch. */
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
            if (phase >= 1.0) phase -= 1.0 else if (phase < 0.0) phase += 1.0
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

/**
 * Discrete resistor-ladder R-2R DAC topologies modeling classic and modern NOS / OS architectures.
 */
enum class R2rTopology(
    val title: String,
    val subtitle: String,
    val sincCornerHz: Float,
    val sincAttenuationDb: Float,
    val ladderDnlScale: Float,
    val analogBodyDb: Float,
    val harmonicRichness: Float,
) {
    NOS_CLASSIC(
        title = "NOS Classic",
        subtitle = "Vintage multi-bit NOS: organic zero-order-hold treble droop & rich mid-bass weight",
        sincCornerHz = 13_600f,
        sincAttenuationDb = -3.4f,
        ladderDnlScale = 0.24f,
        analogBodyDb = 1.35f,
        harmonicRichness = 0.14f,
    ),
    NOS_DISCRETE(
        title = "NOS Discrete",
        subtitle = "Modern 24-bit discrete R-2R ladder in NOS mode: holographic depth & smooth natural air",
        sincCornerHz = 15_800f,
        sincAttenuationDb = -2.2f,
        ladderDnlScale = 0.14f,
        analogBodyDb = 0.90f,
        harmonicRichness = 0.09f,
    ),
    OS_PRECISION(
        title = "OS Precision",
        subtitle = "Oversampled discrete R-2R ladder: flat extended treble with subtle resistor-network density",
        sincCornerHz = 18_500f,
        sincAttenuationDb = -0.65f,
        ladderDnlScale = 0.08f,
        analogBodyDb = 0.55f,
        harmonicRichness = 0.06f,
    );

    companion object {
        fun fromStoredName(raw: String?): R2rTopology =
            entries.firstOrNull { it.name == raw } ?: NOS_DISCRETE
    }
}

@Serializable
data class R2rDacSettings(
    val enabled: Boolean = false,
    val topology: R2rTopology = R2rTopology.NOS_DISCRETE,
    val ladderTexture: Float = 0.45f,
    val nosRolloff: Float = 0.55f,
    val analogWarmth: Float = 0.45f,
    val wetMix: Float = 0.75f,
) {
    fun clamped(): R2rDacSettings = copy(
        ladderTexture = ladderTexture.coerceIn(0f, 1f),
        nosRolloff = nosRolloff.coerceIn(0f, 1f),
        analogWarmth = analogWarmth.coerceIn(0f, 1f),
        wetMix = wetMix.coerceIn(0f, 1f),
    )

    fun isAudiblyChanging(): Boolean = enabled && wetMix > 0.005f
}

/**
 * Real-time discrete R-2R resistor-ladder DAC sound effect processor.
 *
 * Signal flow (zero per-buffer allocations):
 * 1. Resistor-ladder differential non-linearity (DNL) & zero-crossing micro-texture waveshaping
 *    capturing the subtle MSB transition and current-switching density of discrete resistor arrays
 * 2. 12 Hz 1st-order DC blocker
 * 3. Non-oversampling (NOS) zero-order-hold sinc-curve gentle HF roll-off filter (zero pre-ringing)
 * 4. Discrete Class-A I/V analog output stage mid-bass body shelf (~145 Hz)
 * 5. Loudness-matched Dry/Wet blend + transparent peak guard
 */
class R2rDacProcessor(
    settings: R2rDacSettings,
    sampleRate: Int,
    channels: Int,
) {
    private val cfg: R2rDacSettings = settings.clamped()
    private val channelCount: Int = channels.coerceAtLeast(1)

    private val dnlDepth: Float = cfg.topology.ladderDnlScale * (0.25f + cfg.ladderTexture * 0.95f)
    private val harmonicDepth: Float = cfg.topology.harmonicRichness * (0.30f + cfg.analogWarmth * 0.90f)
    private val slewingCoeff: Float = (0.04f + cfg.nosRolloff * 0.14f).coerceIn(0.02f, 0.24f)

    // Per-channel slew memory for gentle resistor-ladder settling character
    private val prevSettled = FloatArray(channelCount)

    // 1st-order DC blocker (~12 Hz)
    private val dcCoeff: Float = exp(-2.0 * PI * 12.0 / sampleRate.coerceAtLeast(8_000)).toFloat()
    private val dcPrevIn = FloatArray(channelCount)
    private val dcPrevOut = FloatArray(channelCount)

    // NOS sinc-approximation HF shelf (zero-order hold ~-3.9 dB at Nyquist in pure NOS)
    private val nosSincBiquad: Biquad? = Biquad.design(
        kind = FilterKind.HIGH_SHELF,
        fs = sampleRate.toDouble(),
        f0 = cfg.topology.sincCornerHz.toDouble().coerceAtMost(sampleRate * 0.45),
        gainDb = (cfg.topology.sincAttenuationDb * (0.25f + cfg.nosRolloff * 1.15f)).toDouble(),
        q = 0.58,
    )

    // Discrete Class-A I/V analog output stage warmth (~145 Hz)
    private val ivStageWarmthBiquad: Biquad? = Biquad.design(
        kind = FilterKind.LOW_SHELF,
        fs = sampleRate.toDouble(),
        f0 = 145.0,
        gainDb = (cfg.topology.analogBodyDb * (0.30f + cfg.analogWarmth * 1.20f)).toDouble(),
        q = 0.66,
    )

    private val nosStates = Array(channelCount) { BiquadState() }
    private val ivStates = Array(channelCount) { BiquadState() }

    private val wet: Float = cfg.wetMix
    private val dry: Float = 1.0f - cfg.wetMix

    fun processInterleaved(samples: FloatArray, sampleCount: Int = samples.size) {
        if (!cfg.isAudiblyChanging()) return
        val usable = sampleCount - (sampleCount % channelCount)
        var i = 0
        while (i < usable) {
            for (ch in 0 until channelCount) {
                val input = samples[i + ch]
                val ladderShaped = shapeR2rSample(input)

                // Subtle zero-order-hold analog settling integration
                val settled = ladderShaped * (1f - slewingCoeff * 0.35f) + prevSettled[ch] * (slewingCoeff * 0.35f)
                prevSettled[ch] = settled

                val dcOut = settled - dcPrevIn[ch] + dcCoeff * dcPrevOut[ch]
                dcPrevIn[ch] = settled
                dcPrevOut[ch] = dcOut

                var voiced = dcOut
                nosSincBiquad?.let { voiced = nosStates[ch].process(it, voiced) }
                ivStageWarmthBiquad?.let { voiced = ivStates[ch].process(it, voiced) }

                val blended = input * dry + voiced * wet
                samples[i + ch] = PeqProcessor.softLimitSample(blended)
            }
            i += channelCount
        }
    }

    /**
     * Models discrete R-2R MSB zero-crossing differential non-linearity and gentle Class-A
     * I/V stage even-order density without harsh digital clipping.
     */
    internal fun shapeR2rSample(x: Float): Float {
        // Gentle MSB zero-crossing resistor tolerance contour (decays smoothly away from zero)
        val absX = abs(x)
        val msbContour = x * (1.0f + dnlDepth * 0.085f * exp((-absX * 6.5).toDouble()).toFloat())
        // Subtle ladder-bit ripple + Class-A I/V harmonic density
        val ladderMicro = dnlDepth * 0.012f * kotlin.math.sin((x * 16.0 * PI).toDouble()).toFloat() *
            (1.0f / (1.0f + absX * 3.0f))
        val ivDensity = harmonicDepth * 0.14f * (x * x)
        val soft = tanh((msbContour * (1.0f + harmonicDepth * 0.35f)).toDouble()).toFloat() /
            (1.0f + harmonicDepth * 0.35f)
        return soft + ladderMicro + ivDensity
    }

    fun voicingResponseDb(freqHz: Float, sampleRateHz: Int): Float {
        if (!cfg.isAudiblyChanging()) return 0f
        var db = 0.0
        nosSincBiquad?.let { db += it.responseDb(sampleRateHz.toDouble(), freqHz.toDouble()) }
        ivStageWarmthBiquad?.let { db += it.responseDb(sampleRateHz.toDouble(), freqHz.toDouble()) }
        return (db * wet).toFloat()
    }
}
