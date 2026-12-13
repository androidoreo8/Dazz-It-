package app.dazzit.player.core.dsp

import kotlin.math.abs

/**
 * Triangular Probability Density Function (TPDF) dither and float-to-integer PCM quantizer.
 *
 * Uses a fast allocation-free per-channel XorShift64 PRNG on the real-time audio path
 * to generate two independent uniform random values r1, r2 in [0, 1), producing
 * triangular noise r1 - r2 in (-1, +1) LSB that eliminates harmonic quantization distortion.
 */
enum class DitherMode(
    val title: String,
    val subtitle: String,
) {
    OFF(
        title = "Off (Float)",
        subtitle = "Keep 32-bit float to Android AudioTrack",
    ),
    AUTO(
        title = "Auto TPDF",
        subtitle = "Applies 16/24-bit TPDF dither when DSP is active",
    ),
    TPDF_16BIT(
        title = "TPDF 16-bit",
        subtitle = "Quantize float DSP output to 16-bit PCM with TPDF dither",
    ),
    TPDF_24BIT(
        title = "TPDF 24-bit",
        subtitle = "Quantize float DSP output to 24-bit packed PCM with TPDF dither",
    );

    companion object {
        fun fromStoredName(raw: String?): DitherMode =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

class TpdfDitherState(seed: Long = 0x5EED_DA22_1701L) {
    private var state: Long = if (seed != 0L) seed else 0x9E3779B97F4A7C15UL.toLong()

    /** Returns uniform float in [0f, 1f). */
    private fun nextUniform01(): Float {
        var x = state
        x = x xor (x shl 13)
        x = x xor (x ushr 7)
        x = x xor (x shl 17)
        state = x
        val bits24 = ((x ushr 40) and 0xFFFFFFL).toInt()
        return bits24 / 16777216.0f
    }

    /** Returns triangular dither in (-1f, +1f) LSB units with zero DC mean and variance 1/6. */
    fun nextTriangularLsb(): Float = nextUniform01() - nextUniform01()
}

object PcmDither {
    private const val SCALE_16 = 32768.0f
    private const val MIN_16 = -32768
    private const val MAX_16 = 32767

    private const val SCALE_24 = 8388608.0f
    private const val MIN_24 = -8388608
    private const val MAX_24 = 8388607

    /**
     * Converts interleaved float samples in [-1, 1] into 16-bit signed little-endian PCM bytes
     * using per-channel TPDF dither. Returns the number of bytes written to [outBytes].
     */
    fun floatToPcm16LeWithTpdf(
        samples: FloatArray,
        sampleCount: Int,
        channels: Int,
        channelStates: Array<TpdfDitherState>,
        outBytes: ByteArray,
    ): Int {
        val chCount = channels.coerceAtLeast(1)
        var outIdx = 0
        for (i in 0 until sampleCount) {
            val ch = i % chCount
            val dither = channelStates[ch % channelStates.size].nextTriangularLsb()
            val scaled = samples[i].coerceIn(-1.0f, 1.0f) * SCALE_16 + dither
            val q = kotlin.math.round(scaled).toInt().coerceIn(MIN_16, MAX_16)
            outBytes[outIdx++] = (q and 0xFF).toByte()
            outBytes[outIdx++] = ((q ushr 8) and 0xFF).toByte()
        }
        return outIdx
    }

    /**
     * Converts interleaved float samples in [-1, 1] into 24-bit packed signed little-endian PCM bytes
     * using per-channel TPDF dither. Returns the number of bytes written to [outBytes].
     */
    fun floatToPcm24PackedLeWithTpdf(
        samples: FloatArray,
        sampleCount: Int,
        channels: Int,
        channelStates: Array<TpdfDitherState>,
        outBytes: ByteArray,
    ): Int {
        val chCount = channels.coerceAtLeast(1)
        var outIdx = 0
        for (i in 0 until sampleCount) {
            val ch = i % chCount
            val dither = channelStates[ch % channelStates.size].nextTriangularLsb()
            val scaled = samples[i].coerceIn(-1.0f, 1.0f) * SCALE_24 + dither
            val q = kotlin.math.round(scaled).toInt().coerceIn(MIN_24, MAX_24)
            outBytes[outIdx++] = (q and 0xFF).toByte()
            outBytes[outIdx++] = ((q ushr 8) and 0xFF).toByte()
            outBytes[outIdx++] = ((q ushr 16) and 0xFF).toByte()
        }
        return outIdx
    }

    fun resolveTargetBitDepth(
        mode: DitherMode,
        sourceBitDepth: Int,
        dspActive: Boolean,
    ): Int? = when (mode) {
        DitherMode.OFF -> null
        DitherMode.TPDF_16BIT -> 16
        DitherMode.TPDF_24BIT -> 24
        DitherMode.AUTO -> if (dspActive) {
            if (sourceBitDepth <= 16) 16 else 24
        } else {
            null
        }
    }

    fun buildChannelStates(channels: Int): Array<TpdfDitherState> {
        val count = channels.coerceIn(1, 8)
        return Array(count) { idx ->
            TpdfDitherState(0x5EED_DA22_1701L xor ((idx + 1).toLong() * 0x9E3779B97F4A7C15UL.toLong()))
        }
    }

    fun isAudiblyChanging(mode: DitherMode): Boolean = when (mode) {
        DitherMode.OFF -> false
        DitherMode.AUTO -> false
        DitherMode.TPDF_16BIT, DitherMode.TPDF_24BIT -> true
    }

    fun maxDitherAmplitudeLsb(values: FloatArray): Float {
        var maxAbs = 0f
        for (v in values) {
            val a = abs(v)
            if (a > maxAbs) maxAbs = a
        }
        return maxAbs
    }
}
