package app.dazzit.player.core.dsp

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Settings for the linked lookahead sample-peak limiter.
 */
data class LookaheadLimiterSettings(
    val enabled: Boolean = false,
    val ceilingDb: Float = -0.5f,
    val lookaheadMs: Float = 3.0f,
    val releaseMs: Float = 80.0f,
)

/**
 * Linked sample-peak lookahead limiter.
 * Feed [latencyFrames] silent frames to drain at end of stream.
 * Mirrors `rust-core/src/dsp/limiter.rs`.
 */
class LookaheadLimiter(
    sampleRate: Int,
    private val channels: Int,
    settings: LookaheadLimiterSettings = LookaheadLimiterSettings(),
) {
    private val ceiling: Double
    private val release: Double
    private val delay: FloatArray
    private val gains: DoubleArray
    private var cursor: Int = 0
    private var previousPeak: Double = 0.0
    private var currentPeak: Double = 0.0
    private var envelope: Double = 1.0
    private var sum: Double

    init {
        require(sampleRate > 0) { "sampleRate must be > 0, got $sampleRate" }
        require(channels == 1 || channels == 2) { "channels must be 1 or 2, got $channels" }
        val rate = sampleRate.toDouble()
        val db = settings.ceilingDb.finiteOr(-0.5f).coerceIn(-6.0f, -0.1f)
        val ms = settings.lookaheadMs.finiteOr(3.0f).coerceIn(1.0f, 6.0f)
        val releaseMs = settings.releaseMs.finiteOr(80.0f).coerceIn(20.0f, 300.0f)
        val frames = if (settings.enabled) {
            (rate * ms.toDouble() / 1000.0).roundToInt().coerceAtLeast(1)
        } else {
            0
        }
        ceiling = 10.0.pow(db.toDouble() / 20.0)
        release = 1.0 - exp(-1000.0 / (rate * releaseMs.toDouble()))
        delay = FloatArray(frames * channels)
        gains = DoubleArray(frames) { 1.0 }
        sum = frames.toDouble()
    }

    fun isActive(): Boolean = gains.isNotEmpty()

    fun latencyFrames(): Int = gains.size

    /** Positive dB of attenuation on the most recent output frame. */
    fun gainReductionDb(): Float {
        if (!isActive()) return 0.0f
        val gain = (sum / gains.size.toDouble()).coerceIn(1e-40, 1.0)
        return (-20.0 * log10(gain)).toFloat()
    }

    fun reset() {
        delay.fill(0.0f)
        gains.fill(1.0)
        cursor = 0
        previousPeak = 0.0
        currentPeak = 0.0
        envelope = 1.0
        sum = gains.size.toDouble()
    }

    fun process(samples: FloatArray, sampleCount: Int = samples.size) {
        val n = gains.size
        if (n == 0) return
        val usable = sampleCount.coerceIn(0, samples.size)
        val frames = usable / channels
        var idx = 0
        for (frame in 0 until frames) {
            val start = cursor * channels
            var peak = 0.0f
            for (ch in 0 until channels) {
                val raw = samples[idx + ch]
                val incoming = if (raw.isFinite()) raw else 0.0f
                val absSample = abs(incoming)
                if (absSample > peak) peak = absSample
                samples[idx + ch] = delay[start + ch]
                delay[start + ch] = incoming
            }

            // Two adjacent N-frame blocks cover every peak for at least N frames.
            if (cursor == 0) {
                previousPeak = currentPeak
                currentPeak = 0.0
            }
            val peakD = peak.toDouble()
            if (peakD > currentPeak) currentPeak = peakD
            val held = maxOf(currentPeak, previousPeak, ceiling)
            envelope += (1.0 - envelope) * release
            val required = ceiling / held
            if (required < envelope) envelope = required
            sum += envelope - gains[cursor]
            gains[cursor] = envelope
            cursor += 1
            if (cursor == n) cursor = 0
            val gain = (sum / n.toDouble()).coerceIn(0.0, 1.0)
            for (ch in 0 until channels) {
                samples[idx + ch] = (samples[idx + ch].toDouble() * gain).coerceIn(-ceiling, ceiling).toFloat()
            }
            idx += channels
        }
    }

    private companion object {
        fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback
    }
}
