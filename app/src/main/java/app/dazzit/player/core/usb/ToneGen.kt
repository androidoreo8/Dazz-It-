package app.dazzit.player.core.usb

import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * A safe, quiet test tone: 1 kHz sine at -30 dBFS with 100 ms fades and 100 ms silence lead-in/tail.
 */
class ToneGen(
    private val rate: Int,
    private val bits: Int,
    toneSeconds: Int,
) {
    private val silence: Long = rate.toLong() / 10L
    private val tone: Long = rate.toLong() * toneSeconds.toLong()
    private val tail: Long = silence
    private val fade: Long = rate.toLong() / 10L
    private var pos: Long = 0L
    private val amp: Double = 10.0.pow(TONE_DBFS / 20.0)

    fun totalFrames(): Long = silence + tone + tail

    fun remaining(): Long = totalFrames() - pos

    /** Next sample (same value for both channels), MSB-justified. Null when finished. */
    fun nextFrame(): Int? {
        if (pos >= totalFrames()) return null
        val p = pos
        pos += 1L
        if (p < silence || p >= silence + tone) return 0
        val t = p - silence
        val fadeIn = min(t.toDouble() / fade.toDouble(), 1.0)
        val fadeOut = min((tone - 1L - t).toDouble() / fade.toDouble(), 1.0)
        val gain = amp * min(fadeIn, fadeOut)
        val phase = 2.0 * PI * TONE_HZ * t.toDouble() / rate.toDouble()
        val maxVal = ((1L shl (bits - 1)) - 1L).toDouble()
        val v = (sin(phase) * gain * maxVal).roundToLong().toInt()
        return PcmPacker.justify(v, bits)
    }

    companion object {
        const val TONE_HZ: Double = 1000.0
        const val TONE_DBFS: Double = -30.0
    }
}
