package app.dazzit.player.core.dsp

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

data class GeqBandInput(
    val freqHz: Float,
    val gainDb: Float,
    val q: Float? = null,
)

data class ConvertedPeqBand(
    val type: String, // "LSC", "PK", or "HSC"
    val freqHz: Float,
    val gainDb: Float,
    val q: Float,
)

data class GeqToPeqResult(
    val bands: List<ConvertedPeqBand>,
    val preampDb: Float,
    val apoText: String,
)

/**
 * Clean-room ISO constant-Q graphic EQ to parametric EQ converter.
 * - Computes standard constant-Q from band spacing when per-band Q is omitted.
 * - Optionally merges adjacent same-direction bands to reduce band count & ringing.
 * - Computes safe negative preamp headroom so output stays below 0 dBFS.
 */
object GeqToPeqConverter {

    /** ISO constant-Q formula: Q = sqrt(2^(1/N)) / (2^(1/N) - 1). */
    fun constantQForBandsPerOctave(bandsPerOctave: Double): Float {
        val n = bandsPerOctave.coerceIn(0.5, 6.0)
        val r = 2.0.pow(1.0 / n)
        return (sqrt(r) / (r - 1.0)).toFloat().coerceIn(0.5f, 12.0f)
    }

    /** Estimates default Q from a list of GEQ center frequencies. */
    fun estimateDefaultQ(freqsHz: List<Float>): Float {
        if (freqsHz.size < 2) return 1.414f
        val sorted = freqsHz.sorted()
        val ratios = (0 until sorted.lastIndex)
            .mapNotNull { i ->
                val a = sorted[i]
                val b = sorted[i + 1]
                if (a > 0f && b > a) log2((b / a).toDouble()) else null
            }
        val avgOctStep = ratios.average().takeIf { !it.isNaN() && it > 0.0 } ?: 1.0
        return constantQForBandsPerOctave(1.0 / avgOctStep)
    }

    fun convert(
        inputBands: List<GeqBandInput>,
        mergeAdjacent: Boolean = true,
        useShelvesAtEnds: Boolean = true,
        minAbsGainDb: Float = 0.15f,
    ): GeqToPeqResult {
        val sorted = inputBands.sortedBy { it.freqHz }.filter { it.freqHz > 10f }
        if (sorted.isEmpty()) {
            return GeqToPeqResult(emptyList(), 0f, "Preamp: 0.0 dB\n")
        }
        val defaultQ = estimateDefaultQ(sorted.map { it.freqHz })
        val rawActive = sorted
            .filter { abs(it.gainDb) >= minAbsGainDb }
            .map { b ->
                ConvertedPeqBand(
                    type = "PK",
                    freqHz = b.freqHz,
                    gainDb = b.gainDb.coerceIn(-15f, 15f),
                    q = (b.q ?: defaultQ).coerceIn(0.35f, 12f),
                )
            }

        val merged = if (mergeAdjacent && rawActive.size >= 2) {
            val out = mutableListOf<ConvertedPeqBand>()
            var cur = rawActive.first()
            for (i in 1 until rawActive.size) {
                val nxt = rawActive[i]
                val octDist = abs(log2((nxt.freqHz / cur.freqHz).toDouble()))
                val sameSign = (cur.gainDb >= 0f) == (nxt.gainDb >= 0f)
                val closeGain = abs(cur.gainDb - nxt.gainDb) <= 2.5f
                if (sameSign && octDist <= 1.15 && closeGain) {
                    val weightA = abs(cur.gainDb)
                    val weightB = abs(nxt.gainDb)
                    val wSum = (weightA + weightB).coerceAtLeast(0.01f)
                    val geoFreq = sqrt(cur.freqHz * nxt.freqHz)
                    val avgGain = (cur.gainDb * weightA + nxt.gainDb * weightB) / wSum
                    val widerQ = (minOf(cur.q, nxt.q) * 0.78f).coerceIn(0.5f, 10f)
                    cur = ConvertedPeqBand("PK", geoFreq, avgGain, widerQ)
                } else {
                    out += cur
                    cur = nxt
                }
            }
            out += cur
            out
        } else {
            rawActive
        }

        val finalBands = merged.mapIndexed { idx, band ->
            when {
                useShelvesAtEnds && idx == 0 && band.freqHz <= 80f ->
                    band.copy(type = "LSC", q = band.q.coerceIn(0.5f, 1.0f))
                useShelvesAtEnds && idx == merged.lastIndex && band.freqHz >= 8000f ->
                    band.copy(type = "HSC", q = band.q.coerceIn(0.5f, 1.0f))
                else -> band
            }
        }

        val maxBoost = finalBands.maxOfOrNull { max(0f, it.gainDb) } ?: 0f
        val preampDb = if (maxBoost > 0.05f) -(maxBoost + 0.5f) else 0f
        val sb = StringBuilder()
        sb.append(String.format(java.util.Locale.US, "Preamp: %.1f dB\n", preampDb))
        finalBands.forEachIndexed { idx, b ->
            sb.append(
                String.format(
                    java.util.Locale.US,
                    "Filter %d: ON %s Fc %.0f Hz Gain %.1f dB Q %.2f\n",
                    idx + 1,
                    b.type,
                    b.freqHz,
                    b.gainDb,
                    b.q,
                ),
            )
        }
        return GeqToPeqResult(finalBands, preampDb, sb.toString())
    }
}
