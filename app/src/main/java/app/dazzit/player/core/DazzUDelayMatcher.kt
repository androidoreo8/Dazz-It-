package app.dazzit.player.core

import kotlin.math.abs
import kotlin.math.sqrt

/** Measures a constant time offset between two mono excerpts at the same sample rate. */
object DazzUDelayMatcher {
    private const val MIN_OVERLAP = 64
    internal const val MIN_CORRELATION = 0.65
    private const val MIN_VARIANCE = 1e-12
    const val DEFAULT_EXCERPT_MS = 8_000L
    const val MIN_EXCERPT_MS = 2_000L

    /** Positive means B is late. Skip that many samples of B, or -shiftSamples of A. */
    data class Match(val shiftSamples: Int, val confidence: Double) {
        val startA: Int get() = maxOf(0, -shiftSamples)
        val startB: Int get() = maxOf(0, shiftSamples)
        val isReliable: Boolean get() = confidence.isFinite() && confidence >= MIN_CORRELATION
        fun delayMs(sampleRate: Int): Double = if (sampleRate > 0) shiftSamples * 1000.0 / sampleRate else 0.0
    }

    data class Aligned(val a: FloatArray, val b: FloatArray, val match: Match)

    /** Fixed musical excerpt window so A/B sides are always auditioned over the exact same phrase. */
    data class ExcerptWindow(val startMs: Long, val endMs: Long) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
        val isValid: Boolean get() = endMs > startMs

        fun formatRange(): String = "${formatClock(startMs)}–${formatClock(endMs)}"
    }

    fun computeExcerptWindow(
        anchorMs: Long,
        durationMs: Long,
        lengthMs: Long = DEFAULT_EXCERPT_MS,
    ): ExcerptWindow {
        if (durationMs <= 0L) return ExcerptWindow(0L, 0L)
        val targetLength = lengthMs.coerceAtLeast(MIN_EXCERPT_MS).coerceAtMost(durationMs)
        val maxStart = (durationMs - targetLength).coerceAtLeast(0L)
        val start = anchorMs.coerceIn(0L, maxStart)
        val end = (start + targetLength).coerceAtMost(durationMs)
        return ExcerptWindow(start, end)
    }

    fun formatOffsetMs(shiftSamples: Int, sampleRate: Int): String {
        if (sampleRate <= 0) return "0.0 ms"
        val ms = shiftSamples * 1000.0 / sampleRate
        return when {
            abs(ms) < 0.05 -> "0.0 ms"
            ms > 0 -> String.format(java.util.Locale.US, "+%.1f ms", ms)
            else -> String.format(java.util.Locale.US, "%.1f ms", ms)
        }
    }

    private fun formatClock(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L)
        return "${totalSec / 60}:${(totalSec % 60).toString().padStart(2, '0')}"
    }

    /** Trim only the non-overlapping ends. Keep the original samples and loudness intact. */
    fun align(a: FloatArray, b: FloatArray, sampleRate: Int): Aligned {
        val match = estimate(a, b, sampleRate)
        val length = minOf(a.size - match.startA, b.size - match.startB)
        return Aligned(
            a.copyOfRange(match.startA, match.startA + length),
            b.copyOfRange(match.startB, match.startB + length),
            match,
        )
    }

    /**
     * Search both directions out to 50 ms. The zero-padded FFT gives linear dot products
     * for every lag. Normalize using only the overlapping samples, removing DC locally.
     * Keep at least half the shorter excerpt so a tiny matching tail cannot win.
     */
    fun estimate(a: FloatArray, b: FloatArray, sampleRate: Int): Match {
        val shorter = minOf(a.size, b.size)
        val unknown = Match(0, 0.0)
        if (sampleRate <= 0 || shorter < MIN_OVERLAP) return unknown
        val limit = minOf(sampleRate / 20, shorter - maxOf(MIN_OVERLAP, shorter / 2))
        // Keep scratch space bounded even if a caller passes a whole song.
        val n = minOf(shorter, 65_536)
        val lag = minOf(limit, n / 2)
        val size = Integer.highestOneBit(n + lag - 1) shl 1
        val ar = FloatArray(size)
        val ai = FloatArray(size)
        val br = FloatArray(size)
        val bi = FloatArray(size)
        a.copyInto(ar, endIndex = n)
        b.copyInto(br, endIndex = n)
        LiveAudioTelemetryBus.fftRadix2(ar, ai)
        LiveAudioTelemetryBus.fftRadix2(br, bi)
        for (i in ar.indices) {
            // Conjugate of conj(A) * B, so the same forward FFT performs the inverse.
            val re = ar[i] * br[i] + ai[i] * bi[i]
            ai[i] = ai[i] * br[i] - ar[i] * bi[i]
            ar[i] = re
        }
        LiveAudioTelemetryBus.fftRadix2(ar, ai)

        var best = 0.0
        var shift = 0
        for (sign in intArrayOf(1, -1)) {
            val x = if (sign > 0) a else b
            val y = if (sign > 0) b else a
            var sx = 0.0
            var sy = 0.0
            var xx = 0.0
            var yy = 0.0
            for (i in 0 until n) {
                val u = x[i].toDouble()
                val v = y[i].toDouble()
                sx += u
                sy += v
                xx += u * u
                yy += v * v
            }
            for (offset in 0..lag) {
                val count = n - offset
                val vx = xx - sx * sx / count
                val vy = yy - sy * sy / count
                if (vx > MIN_VARIANCE * count && vy > MIN_VARIANCE * count) {
                    val dot = ar[(sign * offset) and (size - 1)].toDouble() / size
                    val score = ((dot - sx * sy / count) / sqrt(vx * vy)).coerceIn(-1.0, 1.0)
                    if (score.isFinite() && (score > best + 1e-6 || (abs(score - best) <= 1e-6 && offset < abs(shift)))) {
                        best = score
                        shift = sign * offset
                    }
                }
                val u = x[count - 1].toDouble()
                val v = y[offset].toDouble()
                sx -= u
                sy -= v
                xx -= u * u
                yy -= v * v
            }
        }
        return Match(if (best >= MIN_CORRELATION) shift else 0, best)
    }
}
