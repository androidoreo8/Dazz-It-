package app.dazzit.player.core.dsp

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * AutoEQ solver parameters initialized strictly to https://squig.link/ defaults, while allowing
 * full expansion up to 32 bands, 1 Hz – 28,000 Hz, Q 0.05 – 40.0, and ±30 dB gain.
 */
data class SquigAutoEqParams(
    val bandCount: Int = DEFAULT_BAND_COUNT,
    val minFreqHz: Float = DEFAULT_MIN_FREQ_HZ,
    val maxFreqHz: Float = DEFAULT_MAX_FREQ_HZ,
    val minGainDb: Float = DEFAULT_MIN_GAIN_DB,
    val maxGainDb: Float = DEFAULT_MAX_GAIN_DB,
    val minQ: Float = DEFAULT_MIN_Q,
    val maxQ: Float = DEFAULT_MAX_Q,
    val useBassShelf: Boolean = false,
    val useTrebleShelf: Boolean = false,
    val autoNegativePreamp: Boolean = true,
) {
    fun clamped(): SquigAutoEqParams {
        val safeMinFreq = minFreqHz.coerceIn(PeqEngine.MIN_FREQ_HZ, PeqEngine.MAX_FREQ_HZ - 10f)
        val safeMaxFreq = maxFreqHz.coerceIn(safeMinFreq + 10f, PeqEngine.MAX_FREQ_HZ)
        val safeMinGain = minGainDb.coerceIn(-PeqEngine.MAX_UI_GAIN_DB, 0f)
        val safeMaxGain = maxGainDb.coerceIn(0f, PeqEngine.MAX_UI_GAIN_DB)
        val safeMinQ = minQ.coerceIn(PeqEngine.MIN_Q, PeqEngine.MAX_Q - 0.1f)
        val safeMaxQ = maxQ.coerceIn(safeMinQ + 0.05f, PeqEngine.MAX_Q)
        return copy(
            bandCount = bandCount.coerceIn(1, PeqEngine.MAX_BANDS),
            minFreqHz = safeMinFreq,
            maxFreqHz = safeMaxFreq,
            minGainDb = safeMinGain,
            maxGainDb = safeMaxGain,
            minQ = safeMinQ,
            maxQ = safeMaxQ,
        )
    }

    companion object {
        // Canonical squig.link Equalizer / AutoEQ default values
        const val DEFAULT_BAND_COUNT: Int = 10
        const val DEFAULT_MIN_FREQ_HZ: Float = 20f
        const val DEFAULT_MAX_FREQ_HZ: Float = 10_000f
        const val DEFAULT_MIN_GAIN_DB: Float = -12f
        const val DEFAULT_MAX_GAIN_DB: Float = 12f
        const val DEFAULT_MIN_Q: Float = 0.5f
        const val DEFAULT_MAX_Q: Float = 5.0f

        fun squigDefaults(): SquigAutoEqParams = SquigAutoEqParams()
    }
}

/**
 * Clean-room logarithmic FR interpolation & multi-band Parametric AutoEQ solver matching
 * squig.link's measurement-to-target workflow.
 */
object SquigAutoEq {

    fun interpolateDb(points: List<FrPoint>, freqHz: Float): Float {
        if (points.isEmpty()) return 0f
        if (freqHz <= points.first().freqHz) return points.first().db
        if (freqHz >= points.last().freqHz) return points.last().db

        var lo = 0
        var hi = points.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (points[mid].freqHz <= freqHz) lo = mid else hi = mid
        }
        val a = points[lo]
        val b = points[hi]
        if (a.freqHz <= 0f || b.freqHz <= 0f || a.freqHz == b.freqHz) return a.db
        val t = (ln(freqHz.toDouble()) - ln(a.freqHz.toDouble())) /
            (ln(b.freqHz.toDouble()) - ln(a.freqHz.toDouble()))
        return (a.db + (b.db - a.db) * t.toFloat())
    }

    /**
     * Computes a [PeqPreset] that compensates [measurement] toward [target] using iterative
     * greedy peak/dip placement followed by coordinate refinement of frequency, gain, and Q.
     */
    fun solveAutoEq(
        measurement: SquigFrCurve,
        target: SquigFrCurve,
        params: SquigAutoEqParams = SquigAutoEqParams.squigDefaults(),
        sampleRate: Int = 48_000,
    ): PeqPreset {
        val cfg = params.clamped()
        val fs = sampleRate.toDouble().coerceAtLeast(44_100.0)
        val gridCount = 96
        val logMin = ln(cfg.minFreqHz.toDouble())
        val logMax = ln(cfg.maxFreqHz.toDouble().coerceAtMost(fs * 0.48))
        val freqs = DoubleArray(gridCount) { i ->
            kotlin.math.exp(logMin + (logMax - logMin) * (i.toDouble() / (gridCount - 1)))
        }
        // Raw error = target - measurement, centered by median/mean so we don't waste filters on DC offset
        val rawError = DoubleArray(gridCount) { i ->
            val f = freqs[i].toFloat()
            (interpolateDb(target.points, f) - interpolateDb(measurement.points, f)).toDouble()
        }
        val meanErr = rawError.average()
        val residual = DoubleArray(gridCount) { i -> rawError[i] - meanErr }

        val bands = mutableListOf<PeqBand>()
        val qCandidates = listOf(0.71, 1.0, 1.41, 2.0, 3.0, 4.5, 6.0, 8.0)
            .map { it.toFloat().coerceIn(cfg.minQ, cfg.maxQ) }
            .distinct()

        for (bandIdx in 0 until cfg.bandCount) {
            val kind = when {
                bandIdx == 0 && cfg.useBassShelf -> FilterKind.LOW_SHELF
                bandIdx == cfg.bandCount - 1 && cfg.useTrebleShelf && cfg.bandCount >= 2 -> FilterKind.HIGH_SHELF
                else -> FilterKind.PEAKING
            }

            // Pick index with largest absolute residual error
            var bestIdx = 0
            var maxAbs = -1.0
            for (i in 0 until gridCount) {
                val weight = if (kind == FilterKind.LOW_SHELF && freqs[i] > 260.0) 0.15
                else if (kind == FilterKind.HIGH_SHELF && freqs[i] < 4_500.0) 0.15
                else 1.0
                val score = abs(residual[i]) * weight
                if (score > maxAbs) {
                    maxAbs = score
                    bestIdx = i
                }
            }
            if (maxAbs < 0.15) break

            val fc = freqs[bestIdx].toFloat().coerceIn(cfg.minFreqHz, cfg.maxFreqHz)
            val initGain = residual[bestIdx].toFloat().coerceIn(cfg.minGainDb, cfg.maxGainDb)

            var bestBand = PeqBand(
                enabled = true,
                kind = kind,
                freqHz = roundFreq(fc),
                gainDb = roundTenth(initGain),
                q = PeqEngine.DEFAULT_Q.coerceIn(cfg.minQ, cfg.maxQ),
            )
            var bestLoss = Double.POSITIVE_INFINITY

            for (qCandidate in qCandidates) {
                // Try 3 gain scales around the peak residual for tighter fit
                for (scale in doubleArrayOf(0.75, 1.0, 1.15)) {
                    val g = (initGain * scale).toFloat().coerceIn(cfg.minGainDb, cfg.maxGainDb)
                    val biquad = Biquad.design(
                        kind = kind,
                        fs = fs,
                        f0 = fc.toDouble(),
                        gainDb = g.toDouble(),
                        q = qCandidate.toDouble(),
                    ) ?: continue
                    var loss = 0.0
                    for (i in 0 until gridCount) {
                        val diff = residual[i] - biquad.responseDb(fs, freqs[i])
                        loss += diff * diff
                    }
                    if (loss < bestLoss) {
                        bestLoss = loss
                        bestBand = PeqBand(
                            enabled = true,
                            kind = kind,
                            freqHz = roundFreq(fc),
                            gainDb = roundTenth(g),
                            q = roundHundredth(qCandidate),
                        )
                    }
                }
            }

            val chosenBiquad = Biquad.design(
                kind = bestBand.kind,
                fs = fs,
                f0 = bestBand.freqHz.toDouble(),
                gainDb = bestBand.gainDb.toDouble(),
                q = bestBand.q.toDouble(),
            ) ?: continue
            for (i in 0 until gridCount) {
                residual[i] -= chosenBiquad.responseDb(fs, freqs[i])
            }
            bands.add(bestBand)
        }

        val sortedBands = bands.sortedBy { it.freqHz }
        val draft = PeqPreset(
            name = "${measurement.name} → ${target.name}",
            preampDb = 0f,
            bands = if (sortedBands.isEmpty()) PeqEngine.flatDefault().bands else sortedBands,
        )
        val preamp = if (cfg.autoNegativePreamp) {
            roundTenth(PeqEngine.recommendedPreampDb(draft, sampleRate).coerceIn(-24f, 0f))
        } else {
            0f
        }
        return draft.copy(preampDb = preamp)
    }

    /**
     * Generates a preview curve showing `measurement + peqResponse` (excluding negative preamp
     * headroom shift so it overlays cleanly against the 1 kHz aligned target).
     */
    fun compensatedCurvePoints(
        measurement: SquigFrCurve,
        preset: PeqPreset,
        sampleRate: Int,
        minFreqHz: Float = 20f,
        maxFreqHz: Float = 20_000f,
        steps: Int = 128,
    ): List<FrPoint> {
        val noPreamp = preset.copy(preampDb = 0f)
        val lo = ln(minFreqHz.coerceAtLeast(1f).toDouble())
        val hi = ln(maxFreqHz.coerceAtMost(28_000f).toDouble())
        return (0..steps).map { i ->
            val t = i.toDouble() / steps.toDouble()
            val f = kotlin.math.exp(lo + (hi - lo) * t).toFloat()
            val baseDb = interpolateDb(measurement.points, f)
            val eqDb = PeqEngine.responseDb(noPreamp, sampleRate, f)
            FrPoint(f, baseDb + eqDb)
        }
    }

    private fun roundFreq(hz: Float): Float = when {
        hz < 10f -> (hz * 10f).roundToInt() / 10f
        else -> hz.roundToInt().toFloat()
    }

    private fun roundTenth(v: Float): Float = (v * 10f).roundToInt() / 10f
    private fun roundHundredth(v: Float): Float = (v * 100f).roundToInt() / 100f
}
