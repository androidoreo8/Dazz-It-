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

/**
 * Causal waveform-similarity (WSOLA-style) pitch shifter with phase-coherent multi-channel
 * alignment, 4-point Hermite cubic interpolation, transient-aware splice deferral, and
 * coherence-adaptive crossfading. Zero allocations per frame/buffer.
 */
class Tuning432Processor(
    private val sampleRate: Int,
    channels: Int,
) {
    private val safeRate: Int = sampleRate.coerceAtLeast(8_000)
    private val channelCount: Int = channels.coerceAtLeast(1)

    // Delay-line geometry scaled in milliseconds for consistent behavior across sample rates.
    private val xfadeLen: Int = msToSamples(12.0).coerceIn(128, 4_096)
    private val transientXfadeLen: Int = msToSamples(4.0).coerceIn(64, 1_024).coerceAtMost(xfadeLen)
    private val searchHalf: Int = msToSamples(15.0).coerceIn(160, 4_096)
    private val coarseCorrLen: Int = msToSamples(6.0).coerceIn(96, 1_536).coerceAtMost(xfadeLen)
    private val fineCorrLen: Int = xfadeLen
    private val jumpSpan: Int = msToSamples(28.0).coerceIn(256, 8_192).coerceAtLeast(searchHalf + msToSamples(8.0))
    private val deferMargin: Int = msToSamples(16.0).coerceIn(64, 3_072)
    // Scale coarse stride proportionally above 48 kHz so Hz coverage and CPU stay steady.
    private val coarseStride: Int = (safeRate / 48_000).coerceAtLeast(1)
    private val refineRadius: Int = (coarseStride * 2).coerceAtLeast(2)

    // Floor guarantees fineCorrLen future samples + pitch-up fade headroom (up to ratio 2.0).
    private val minSafeDelay: Int = fineCorrLen + 8
    private val dLow: Int = minSafeDelay + searchHalf
    private val dHigh: Int = dLow + jumpSpan
    private val dMid: Double = (dLow + dHigh) * 0.5
    private val dMaxCandidate: Int = dHigh + searchHalf
    private val delayBufSize: Int = nextPowerOfTwo(dMaxCandidate + deferMargin + 64)
    private val delayMask: Int = delayBufSize - 1
    private val maxSafeDelay: Double = (delayBufSize - 4).toDouble()
    private val pitchUpDeferSlack: Int = deferMargin.coerceAtMost(dLow - minSafeDelay)

    // Exponential smoothing for live ratio changes (~4 ms time constant).
    private val ratioSmoothAlpha: Double = 1.0 - exp(-1.0 / (safeRate * 0.004).coerceAtLeast(1.0))

    // Pre-allocated state buffers (never allocated during processing).
    private val ringBuffers: Array<FloatArray> = Array(channelCount) { FloatArray(delayBufSize) }
    private val outTemplate: FloatArray = FloatArray(fineCorrLen * channelCount)

    private var writePos: Int = 0
    private var activeDelay: Double = dMid
    private var outgoingDelay: Double = dMid
    private var crossfadePos: Int = 0
    private var crossfadeRemaining: Int = 0
    private var crossfadeTotal: Int = xfadeLen
    private var crossfadeCorr: Float = 1f
    private var outgoingIsDry: Boolean = false

    private var targetRatio: Double = Tuning432Settings.RATIO_432_OVER_440
    private var currentRatio: Double = Tuning432Settings.RATIO_432_OVER_440
    private var engaged: Boolean = false
    private var hasProcessedFrames: Boolean = false

    fun setShiftRatio(ratio: Double) {
        val clean = if (ratio.isFinite() && ratio > 0.0) ratio.coerceIn(MIN_RATIO, MAX_RATIO) else 1.0
        targetRatio = clean
        if (!hasProcessedFrames) {
            currentRatio = clean
        }
    }

    /** Preserve duration and sample count, including when shifting above concert pitch. */
    fun processPitchShiftInPlace(samples: FloatArray, sampleCount: Int = samples.size) {
        val frames = sampleCount.coerceAtMost(samples.size) / channelCount
        if (frames <= 0) return

        val mask = delayMask
        val chCount = channelCount
        val rTarget = targetRatio
        var rCur = currentRatio
        var wp = writePos
        var dActive = activeDelay
        var dOut = outgoingDelay
        var xfPos = crossfadePos
        var xfRem = crossfadeRemaining
        var xfTotal = crossfadeTotal
        var xfCorr = crossfadeCorr
        var outDry = outgoingIsDry
        var isEngaged = engaged
        var processedAny = hasProcessedFrames

        var sampleIdx = 0
        for (f in 0 until frames) {
            // Write current input frame into every channel's ring buffer.
            var ch = 0
            while (ch < chCount) {
                ringBuffers[ch][wp] = samples[sampleIdx + ch]
                ch++
            }

            if (!isEngaged) {
                if (isNeutralRatio(rTarget)) {
                    // Exact neutral bypass: keep input untouched while keeping history warm.
                    wp = (wp + 1) and mask
                    processedAny = true
                    sampleIdx += chCount
                    continue
                }
                isEngaged = true
                rCur = rTarget
                dActive = dMid
                if (processedAny) {
                    // Engaging live from neutral bypass: equal-power fade from dry tap.
                    outDry = true
                    xfTotal = xfadeLen
                    xfPos = 0
                    xfRem = xfTotal
                    xfCorr = 0f
                } else {
                    outDry = false
                    xfRem = 0
                }
            } else {
                val diff = rTarget - rCur
                if (abs(diff) <= 1e-7) {
                    rCur = rTarget
                } else {
                    rCur += diff * ratioSmoothAlpha
                }
            }

            // Trigger waveform-aligned splice only when idle (single-tap between splices).
            if (xfRem == 0) {
                if (rCur < 1.0 && dActive >= dHigh) {
                    val transient = isTransientUpcoming(wp, dActive)
                    val atDeadline = dActive >= dHigh + deferMargin || dActive >= maxSafeDelay - 2.0
                    if (!transient || atDeadline) {
                        val fade = if (transient) transientXfadeLen else xfadeLen
                        val res = findBestSpliceDelay(wp, dActive, dLow.toDouble())
                        dOut = dActive
                        dActive = res
                        outDry = false
                        xfTotal = fade
                        xfPos = 0
                        xfRem = fade
                        xfCorr = lastSpliceCorr
                    }
                } else if (rCur > 1.0 && dActive <= dLow) {
                    val transient = isTransientUpcoming(wp, dActive)
                    val atDeadline = dActive <= dLow - pitchUpDeferSlack || dActive <= minSafeDelay + 2.0
                    if (!transient || atDeadline) {
                        val fade = if (transient) transientXfadeLen else xfadeLen
                        val res = findBestSpliceDelay(wp, dActive, dHigh.toDouble())
                        dOut = dActive
                        dActive = res
                        outDry = false
                        xfTotal = fade
                        xfPos = 0
                        xfRem = fade
                        xfCorr = lastSpliceCorr
                    }
                } else if (dActive > maxSafeDelay - 2.0) {
                    val res = findBestSpliceDelay(wp, dActive, dLow.toDouble())
                    dOut = dActive
                    dActive = res
                    outDry = false
                    xfTotal = transientXfadeLen
                    xfPos = 0
                    xfRem = transientXfadeLen
                    xfCorr = lastSpliceCorr
                } else if (dActive < minSafeDelay.toDouble()) {
                    val res = findBestSpliceDelay(wp, dActive, dHigh.toDouble())
                    dOut = dActive
                    dActive = res
                    outDry = false
                    xfTotal = transientXfadeLen
                    xfPos = 0
                    xfRem = transientXfadeLen
                    xfCorr = lastSpliceCorr
                }
            }

            // Read interpolated output sample(s); all channels share exact delay & fade gains.
            if (xfRem == 0) {
                val readDelay = dActive.coerceIn(2.0, maxSafeDelay)
                ch = 0
                while (ch < chCount) {
                    val s = readHermite(ringBuffers[ch], wp, readDelay, mask)
                    samples[sampleIdx + ch] = PeqProcessor.softLimitSample(s)
                    ch++
                }
            } else {
                val t = (xfPos + 1).toDouble() / (xfTotal + 1).toDouble()
                val w2 = (0.5 * (1.0 - cos(PI * t))).toFloat()
                val w1 = 1f - w2
                val denom = kotlin.math.sqrt(w1 * w1 + w2 * w2 + 2f * xfCorr * w1 * w2).coerceAtLeast(1e-6f)
                val g1 = w1 / denom
                val g2 = w2 / denom
                val readInDelay = dActive.coerceIn(2.0, maxSafeDelay)
                val readOutDelay = dOut.coerceIn(2.0, maxSafeDelay)

                ch = 0
                while (ch < chCount) {
                    val buf = ringBuffers[ch]
                    val s1 = if (outDry) samples[sampleIdx + ch] else readHermite(buf, wp, readOutDelay, mask)
                    val s2 = readHermite(buf, wp, readInDelay, mask)
                    samples[sampleIdx + ch] = PeqProcessor.softLimitSample(s1 * g1 + s2 * g2)
                    ch++
                }

                xfPos++
                xfRem--
                if (xfRem == 0) outDry = false
            }

            val dd = 1.0 - rCur
            dActive += dd
            if (xfRem > 0) dOut += dd
            wp = (wp + 1) and mask
            processedAny = true
            sampleIdx += chCount
        }

        writePos = wp
        activeDelay = dActive
        outgoingDelay = dOut
        crossfadePos = xfPos
        crossfadeRemaining = xfRem
        crossfadeTotal = xfTotal
        crossfadeCorr = xfCorr
        outgoingIsDry = outDry
        currentRatio = rCur
        engaged = isEngaged
        hasProcessedFrames = processedAny
    }

    private var lastSpliceCorr: Float = 1f

    /**
     * Joint multi-channel normalized waveform similarity search (Dice-style energy-normalized
     * cross-correlation: 2*dot / (eOut + eCand)). Handles in-phase, anti-phase (L=-R), and
     * uncorrelated stereo without cancellation, followed by parabolic sub-sample refinement.
     */
    private fun findBestSpliceDelay(wp: Int, outDelay: Double, baseTargetDelay: Double): Double {
        val chCount = channelCount
        val mask = delayMask
        val outInt = outDelay.toInt().coerceIn(minSafeDelay, delayBufSize - 4)
        val outFrac = outDelay - outDelay.toInt()
        val baseInt = baseTargetDelay.toInt().coerceIn(dLow, dHigh)
        val fineLen = fineCorrLen
        val coarseLen = coarseCorrLen
        val cStride = coarseStride
        val half = searchHalf
        val tmpl = outTemplate

        // Fill outgoing continuation template once (sequential layout for cache locality).
        var tIdx = 0
        var coarseEOut = 0.0
        var fineEOut = 0.0
        var k = 0
        while (k < fineLen) {
            val idx = (wp - outInt + k) and mask
            val inCoarse = k < coarseLen && (k % cStride == 0)
            var ch = 0
            while (ch < chCount) {
                val v = ringBuffers[ch][idx]
                tmpl[tIdx++] = v
                val sq = (v * v).toDouble()
                fineEOut += sq
                if (inCoarse) coarseEOut += sq
                ch++
            }
            k++
        }

        if (fineEOut < 1e-10) {
            // Silence: jump cleanly back to nominal target without wasting work.
            lastSpliceCorr = 1f
            return (baseInt + outFrac).coerceIn(minSafeDelay.toDouble(), maxSafeDelay)
        }

        // Coarse scan over [-searchHalf, +searchHalf] with centering tie-break.
        val invHalfSq = 1.0 / (half.toDouble() * half.toDouble())
        var bestCoarseDelta = 0
        var bestCoarseScore = Double.NEGATIVE_INFINITY

        var delta = -half
        while (delta <= half) {
            val candInt = baseInt + delta
            if (candInt >= minSafeDelay && candInt <= delayBufSize - 4) {
                var dot = 0.0
                var eCand = 0.0
                var kk = 0
                while (kk < coarseLen) {
                    val cIdx = (wp - candInt + kk) and mask
                    val baseT = kk * chCount
                    var ch = 0
                    while (ch < chCount) {
                        val o = tmpl[baseT + ch]
                        val c = ringBuffers[ch][cIdx]
                        dot += (o * c).toDouble()
                        eCand += (c * c).toDouble()
                        ch++
                    }
                    kk += cStride
                }
                val denom = coarseEOut + eCand
                val raw = if (denom > 1e-12) (2.0 * dot) / denom else 0.0
                val score = raw - 0.002 * (delta * delta * invHalfSq)
                if (score > bestCoarseScore) {
                    bestCoarseScore = score
                    bestCoarseDelta = delta
                }
            }
            delta += cStride
        }

        // Fine full-resolution refinement around the best coarse offset.
        val fineStart = (bestCoarseDelta - refineRadius).coerceAtLeast(-half)
        val fineEnd = (bestCoarseDelta + refineRadius).coerceAtMost(half)
        var bestDelta = bestCoarseDelta
        var bestScore = Double.NEGATIVE_INFINITY
        var bestRaw = 0.0

        delta = fineStart
        while (delta <= fineEnd) {
            val candInt = baseInt + delta
            val raw = evalFineScore(wp, candInt, fineLen, fineEOut)
            val score = raw - 0.002 * (delta * delta * invHalfSq)
            if (score > bestScore) {
                bestScore = score
                bestRaw = raw
                bestDelta = delta
            }
            delta++
        }

        // Parabolic sub-sample peak refinement for accurate HF alignment.
        var subOffset = 0.0
        if (bestDelta > fineStart && bestDelta < fineEnd) {
            val sL = evalFineScore(wp, baseInt + bestDelta - 1, fineLen, fineEOut)
            val sC = bestRaw
            val sR = evalFineScore(wp, baseInt + bestDelta + 1, fineLen, fineEOut)
            val pDenom = sL - 2.0 * sC + sR
            if (abs(pDenom) > 1e-12 && sC >= sL && sC >= sR) {
                subOffset = (0.5 * (sL - sR) / pDenom).coerceIn(-0.5, 0.5)
            }
        }

        lastSpliceCorr = bestRaw.toFloat().coerceIn(0f, 1f)
        return (baseInt + bestDelta + subOffset + outFrac)
            .coerceIn(minSafeDelay.toDouble(), maxSafeDelay)
    }

    private fun evalFineScore(wp: Int, candInt: Int, fineLen: Int, fineEOut: Double): Double {
        if (candInt < minSafeDelay || candInt > delayBufSize - 4) return -2.0
        val chCount = channelCount
        val mask = delayMask
        val tmpl = outTemplate
        var dot = 0.0
        var eCand = 0.0
        var tIdx = 0
        var k = 0
        while (k < fineLen) {
            val cIdx = (wp - candInt + k) and mask
            var ch = 0
            while (ch < chCount) {
                val o = tmpl[tIdx++]
                val c = ringBuffers[ch][cIdx]
                dot += (o * c).toDouble()
                eCand += (c * c).toDouble()
                ch++
            }
            k++
        }
        val denom = fineEOut + eCand
        return if (denom > 1e-12) (2.0 * dot) / denom else 0.0
    }

    /**
     * Lightweight energy-jump transient detector on the outgoing window right ahead of [outDelay].
     * Defers splices across sharp percussive attacks so transients remain crisp without doubling.
     */
    private fun isTransientUpcoming(wp: Int, outDelay: Double): Boolean {
        val chCount = channelCount
        val mask = delayMask
        val outInt = outDelay.toInt().coerceIn(minSafeDelay, delayBufSize - 4)
        val win = xfadeLen.coerceAtLeast(32)
        val stride = coarseStride

        var prevEnergy = 0.0
        var nextEnergy = 0.0
        var nextPeak = 0f
        var count = 0

        var k = 0
        while (k < win) {
            val prevIdx = (wp - outInt - win + k) and mask
            val nextIdx = (wp - outInt + k) and mask
            var ch = 0
            while (ch < chCount) {
                val buf = ringBuffers[ch]
                val p = buf[prevIdx]
                val n = buf[nextIdx]
                prevEnergy += (p * p).toDouble()
                nextEnergy += (n * n).toDouble()
                val an = abs(n)
                if (an > nextPeak) nextPeak = an
                ch++
            }
            count += chCount
            k += stride
        }
        if (count == 0 || nextPeak < 0.05f) return false
        val prevMean = prevEnergy / count
        val nextMean = nextEnergy / count
        val nextPeakSq = (nextPeak * nextPeak).toDouble()
        return nextMean > prevMean * 4.0 + 1e-5 || nextPeakSq > prevMean * 12.0 + 0.0025
    }

    /**
     * 4-point Catmull-Rom / Hermite cubic interpolation along increasing delay (backward in time).
     * C1 continuous across sample boundaries with low aliasing and flat passband response.
     */
    private fun readHermite(buf: FloatArray, wp: Int, delaySamples: Double, mask: Int): Float {
        val intDelay = delaySamples.toInt()
        val t = (delaySamples - intDelay).toFloat()
        val i0 = (wp - intDelay) and mask
        val ym1 = buf[(i0 + 1) and mask]
        val y0 = buf[i0]
        val y1 = buf[(i0 - 1) and mask]
        val y2 = buf[(i0 - 2) and mask]
        val c1 = 0.5f * (y1 - ym1)
        val c2 = ym1 - 2.5f * y0 + 2.0f * y1 - 0.5f * y2
        val c3 = 0.5f * (y2 - ym1) + 1.5f * (y0 - y1)
        return ((c3 * t + c2) * t + c1) * t + y0
    }

    fun reset() {
        for (buf in ringBuffers) buf.fill(0f)
        outTemplate.fill(0f)
        writePos = 0
        activeDelay = dMid
        outgoingDelay = dMid
        crossfadePos = 0
        crossfadeRemaining = 0
        crossfadeTotal = xfadeLen
        crossfadeCorr = 1f
        outgoingIsDry = false
        currentRatio = targetRatio
        engaged = false
        hasProcessedFrames = false
        lastSpliceCorr = 1f
    }

    companion object {
        private const val MIN_RATIO: Double = 0.5
        private const val MAX_RATIO: Double = 2.0
        private const val NEUTRAL_EPSILON: Double = 1e-9

        private fun isNeutralRatio(ratio: Double): Boolean = abs(ratio - 1.0) <= NEUTRAL_EPSILON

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

    private fun msToSamples(ms: Double): Int = (safeRate * ms * 0.001).roundToInt()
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
