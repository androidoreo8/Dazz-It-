package app.dazzit.player.core.usb

import app.dazzit.player.core.dsp.TpdfDitherState
import kotlin.math.floor

/**
 * Turns decoded samples down before they go to a DAC that has no volume control of its own.
 * Works on MSB-justified i32 samples and dithers to the DAC's own bit depth.
 */
internal class UsbSoftwareVolume(outputBits: Int) {
    private val step = 1L shl (32 - outputBits.coerceIn(16, 32))
    private val dither = TpdfDitherState()
    private var current = Float.NaN

    /** Changes [samples] in place. At full level they are left exactly as they are. */
    fun apply(samples: IntArray, gain: Float) {
        val target = if (gain.isFinite()) gain.coerceIn(0f, 1f) else 0f
        // The first block starts at the wanted level, never above it.
        if (current.isNaN()) current = target
        if (current == 1f && target == 1f) return
        if (target == 0f) {
            current = 0f
            samples.fill(0)
            return
        }
        for (i in samples.indices) {
            current += (target - current) * SMOOTHING
            var scaled = samples[i].toDouble() * current
            if (step > 1L) {
                scaled = floor(scaled / step + dither.nextTriangularLsb() + 0.5) * step
            }
            samples[i] = scaled.coerceIn(Int.MIN_VALUE.toDouble(), (Int.MAX_VALUE.toLong() / step * step).toDouble()).toInt()
        }
        if (kotlin.math.abs(target - current) < 0.0005f) current = target
    }

    private companion object {
        const val SMOOTHING = 0.0025f
    }
}
