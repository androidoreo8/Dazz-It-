package app.dazzit.player.core.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

/** How much bass and low midrange each ear hears from the other channel. */
enum class CrossfeedLevel(val title: String, internal val blend: Float) {
    OFF("Off", 0f),
    LIGHT("Light", 0.24f),
    MEDIUM("Medium", 0.31f),
    STRONG("Strong", 0.37f),
    ;

    companion object {
        fun fromStoredName(name: String?): CrossfeedLevel = entries.firstOrNull { it.name == name } ?: OFF
    }
}

/**
 * Headphone crossfeed. Speakers let each ear hear both channels, and your head softens the highs of the far one.
 *
 * Only the difference between the channels is changed, below about 700 Hz. Anything recorded in the centre keeps its
 * exact tone. The filter's own delay (about 0.2 ms) stands in for the longer path to the far ear.
 */
internal class CrossfeedProcessor(level: CrossfeedLevel, sampleRate: Int) {
    private val blend = level.blend
    private val smoothing = (1.0 - exp(-2.0 * PI * CORNER_HZ / sampleRate.coerceAtLeast(8_000))).toFloat()

    // A full-scale sound on one side can overshoot by this much when it flips, so make room for it.
    private val headroom = 1f / (1f + blend)
    private var low = 0f

    fun processInterleaved(samples: FloatArray) {
        var i = 0
        while (i + 1 < samples.size) {
            val left = samples[i]
            val right = samples[i + 1]
            low += smoothing * (left - right - low)
            if (abs(low) < 1e-15f) low = 0f
            val shared = blend * low
            samples[i] = (left - shared) * headroom
            samples[i + 1] = (right + shared) * headroom
            i += 2
        }
    }

    private companion object {
        const val CORNER_HZ = 700.0
    }
}
