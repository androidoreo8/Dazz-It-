package app.dazzit.player.core.dsp

import app.dazzit.player.core.FilterKind
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Settings for the two-shelf ISO 226:2023 equal-loudness compensation filter.
 * The reference is an estimate of SPL at 1 kHz, not a calibrated device measurement.
 */
data class Iso226LoudnessSettings(
    val enabled: Boolean = false,
    val referenceDb: Float = 80.0f,
    val attenuationDb: Float = 0.0f,
    val strength: Float = 1.0f,
)

/**
 * Two-shelf approximation to the change in ISO 226:2023 equal-loudness contours.
 * Mirrors `rust-core/src/dsp/loudness.rs`.
 */
class Iso226Loudness(
    sampleRate: Int,
    private val channels: Int,
    settings: Iso226LoudnessSettings = Iso226LoudnessSettings(),
) {
    private val low: Shelf
    private val high: Shelf?
    private val rampFrames: Int
    private var remaining: Int = 0
    private var active: Boolean = false

    init {
        require(sampleRate >= 8_000) { "sampleRate must be >= 8000, got $sampleRate" }
        require(channels == 1 || channels == 2) { "channels must be 1 or 2, got $channels" }
        val rate = sampleRate.toDouble()
        low = Shelf(FilterKind.LOW_SHELF, rate, 100.0, 10.0)
        high = if (sampleRate >= 22_050) Shelf(FilterKind.HIGH_SHELF, rate, 10_000.0, 4.0) else null
        rampFrames = (rate * 0.015).roundToInt()
        setSettings(settings)
    }

    fun isActive(): Boolean = active

    fun reset() {
        low.reset()
        high?.reset()
        remaining = rampFrames
    }

    /** Retarget from the live mix. Bypass takes effect immediately. */
    fun setSettings(settings: Iso226LoudnessSettings) {
        active = settings.enabled &&
            settings.referenceDb.isFinite() &&
            settings.attenuationDb.isFinite() &&
            settings.attenuationDb < -0.5f &&
            settings.strength.isFinite() &&
            settings.strength > 0.0f
        if (!active) {
            reset()
            return
        }
        val reference = settings.referenceDb.coerceIn(65.0f, 90.0f).toDouble()
        val attenuation = settings.attenuationDb.coerceAtLeast(-48.0f).toDouble()
        val strength = settings.strength.coerceAtMost(1.0f).toDouble()
        // Table 1 at 100 Hz and 10 kHz. Anchor the high band at 80 phon or below.
        // Stop at the 10 kHz relative peak (~26 phon).
        val lowDelta = contour((reference + attenuation).coerceAtLeast(20.0), 0.433, -8.2, 26.5) -
            contour(reference, 0.433, -8.2, 26.5)
        val highRef = reference.coerceAtMost(80.0)
        val highDelta = contour((highRef + attenuation).coerceAtLeast(26.0), 0.323, -10.9, 13.9) -
            contour(highRef, 0.323, -10.9, 13.9)
        val lowMix = shelfMix(lowDelta, 10.0, strength)
        val highMix = shelfMix(highDelta, 4.0, strength)
        var bound = 1.0 + lowMix * (low.peakBound - 1.0)
        high?.let { shelf ->
            bound += highMix * (shelf.peakBound - 1.0)
            shelf.target = highMix / bound
        }
        low.target = lowMix / bound
        remaining = rampFrames
    }

    fun process(samples: FloatArray, sampleCount: Int = samples.size) {
        if (!active) return
        val usable = sampleCount.coerceIn(0, samples.size)
        val frames = usable / channels
        var idx = 0
        for (frame in 0 until frames) {
            if (remaining > 0) {
                val step = 1.0 / remaining.toDouble()
                low.weight += (low.target - low.weight) * step
                high?.let { it.weight += (it.target - it.weight) * step }
                remaining -= 1
            }
            for (ch in 0 until channels) {
                val raw = samples[idx]
                val x = if (raw.isFinite()) raw else 0.0f
                var y = x.toDouble() + low.contribution(ch, x)
                high?.let { y += it.contribution(ch, x) }
                samples[idx] = y.toFloat()
                idx += 1
            }
        }
    }

    private class Shelf(kind: FilterKind, rate: Double, hz: Double, db: Double) {
        private val filter: Biquad = requireNotNull(Biquad.design(kind, rate, hz, db, FRAC_1_SQRT_2))
        private val state: Array<BiquadState> = Array(2) { BiquadState() }
        val peakBound: Double
        var weight: Double = 0.0
        var target: Double = 0.0

        init {
            // Sum the absolute impulse response at setup to reserve headroom for transients.
            val probe = BiquadState()
            var bound = abs(probe.process(filter, 1.0f).toDouble())
            val taps = ceil(12.0 * rate / minOf(hz, rate * 0.5 - hz)).toInt()
            repeat(taps) {
                bound += abs(probe.process(filter, 0.0f).toDouble())
            }
            peakBound = bound + 1e-6
        }

        fun reset() {
            state[0].reset()
            state[1].reset()
            weight = 0.0
        }

        fun contribution(channel: Int, x: Float): Double {
            val y = state[channel].process(filter, x)
            return weight * (y.toDouble() - peakBound * x.toDouble())
        }
    }

    internal companion object {
        private val FRAC_1_SQRT_2: Double = sqrt(0.5)

        // ISO 226:2023, equation (1). Subtract the 1 kHz level to get relative SPL.
        internal fun contour(phon: Double, alpha: Double, lu: Double, threshold: Double): Double {
            val excitation = (4e-10).pow(0.3 - alpha) * (10.0.pow(0.03 * phon) - 10.0.pow(0.072))
            val floor = 10.0.pow(alpha * (threshold + lu) / 10.0)
            return 10.0 / alpha * kotlin.math.log10(excitation + floor) - lu - phon
        }

        private fun shelfMix(boost: Double, cap: Double, strength: Double): Double {
            val db = boost.coerceIn(0.0, cap) * strength
            return (10.0.pow(db / 20.0) - 1.0) / (10.0.pow(cap / 20.0) - 1.0)
        }
    }
}
