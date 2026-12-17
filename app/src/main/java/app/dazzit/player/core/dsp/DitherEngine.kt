package app.dazzit.player.core.dsp

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * Legacy-compatible top-level Dither mode enum.
 * Default is [OFF] so Bit-Perfect playback stays untouched unless explicitly enabled.
 */
enum class DitherMode(
    val title: String,
    val subtitle: String,
) {
    OFF(
        title = "Off",
        subtitle = "No dither (Bit-Perfect safe)",
    ),
    AUTO(
        title = "Auto",
        subtitle = "Dither to source depth when active",
    ),
    TPDF_16BIT(
        title = "16-bit",
        subtitle = "Dither & quantize to 16-bit PCM",
    ),
    TPDF_24BIT(
        title = "24-bit",
        subtitle = "Dither & quantize to 24-bit PCM",
    );

    companion object {
        fun fromStoredName(raw: String?): DitherMode =
            entries.firstOrNull { it.name == raw } ?: OFF
    }
}

enum class DitherShape(
    val title: String,
    val subtitle: String,
) {
    TPDF(
        title = "TPDF",
        subtitle = "Triangular PDF — classic flat noise floor",
    ),
    RPDF(
        title = "RPDF",
        subtitle = "Rectangular PDF — 3 dB lower noise floor",
    ),
    HIGH_PASS_TPDF(
        title = "High-Pass TPDF",
        subtitle = "High-pass triangular dither shifted above midband",
    ),
    NOISE_SHAPED(
        title = "Noise-Shaped",
        subtitle = "2nd-order error feedback shaping out of 2–5 kHz",
    );

    companion object {
        fun fromStoredName(raw: String?): DitherShape =
            entries.firstOrNull { it.name == raw } ?: TPDF
    }
}

enum class DitherBitDepth(
    val title: String,
    val subtitle: String,
) {
    AUTO("Auto", "Match source depth (16/24-bit)"),
    BIT_16("16-bit", "Quantize to 16-bit PCM"),
    BIT_24("24-bit", "Quantize to 24-bit PCM");

    companion object {
        fun fromStoredName(raw: String?): DitherBitDepth =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

@Serializable
data class DitherSettings(
    val enabled: Boolean = false,
    val shape: DitherShape = DitherShape.TPDF,
    val bitDepth: DitherBitDepth = DitherBitDepth.AUTO,
) {
    fun toLegacyMode(): DitherMode = when {
        !enabled -> DitherMode.OFF
        bitDepth == DitherBitDepth.BIT_16 -> DitherMode.TPDF_16BIT
        bitDepth == DitherBitDepth.BIT_24 -> DitherMode.TPDF_24BIT
        else -> DitherMode.AUTO
    }

    companion object {
        fun fromLegacyMode(mode: DitherMode, shape: DitherShape = DitherShape.TPDF): DitherSettings = when (mode) {
            DitherMode.OFF -> DitherSettings(enabled = false, shape = shape, bitDepth = DitherBitDepth.AUTO)
            DitherMode.AUTO -> DitherSettings(enabled = true, shape = shape, bitDepth = DitherBitDepth.AUTO)
            DitherMode.TPDF_16BIT -> DitherSettings(enabled = true, shape = shape, bitDepth = DitherBitDepth.BIT_16)
            DitherMode.TPDF_24BIT -> DitherSettings(enabled = true, shape = shape, bitDepth = DitherBitDepth.BIT_24)
        }
    }
}

class TpdfDitherState(seed: Long = 0x5EED_DA22_1701L) {
    private var state: Long = if (seed != 0L) seed else 0x9E3779B97F4A7C15UL.toLong()
    private var prevUniform: Float = 0f
    private var err1: Float = 0f
    private var err2: Float = 0f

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

    /** Returns rectangular dither in [-0.5f, +0.5f) LSB units. */
    fun nextRectangularLsb(): Float = nextUniform01() - 0.5f

    /** Returns 1st-order high-pass TPDF dither in (-1f, +1f) LSB units. */
    fun nextHighPassTriangularLsb(): Float {
        val cur = nextUniform01()
        val hp = cur - prevUniform
        prevUniform = cur
        return hp
    }

    /**
     * Quantizes a scaled sample (in LSB units) with the chosen [DitherShape],
     * including 2nd-order psychoacoustic error feedback when [DitherShape.NOISE_SHAPED] is selected.
     */
    fun quantizeLsb(scaledSample: Float, shape: DitherShape, minInt: Int, maxInt: Int): Int {
        return when (shape) {
            DitherShape.TPDF -> {
                val q = kotlin.math.round(scaledSample + nextTriangularLsb()).toInt()
                q.coerceIn(minInt, maxInt)
            }
            DitherShape.RPDF -> {
                val q = kotlin.math.round(scaledSample + nextRectangularLsb()).toInt()
                q.coerceIn(minInt, maxInt)
            }
            DitherShape.HIGH_PASS_TPDF -> {
                val q = kotlin.math.round(scaledSample + nextHighPassTriangularLsb()).toInt()
                q.coerceIn(minInt, maxInt)
            }
            DitherShape.NOISE_SHAPED -> {
                // 2nd-order psychoacoustic F-weighted error feedback: e[n] = q - (x + shaped)
                // Shifts quantization noise energy upward toward Nyquist away from 2–5 kHz sensitivity peak.
                val shapedInput = scaledSample + (1.62f * err1) - (0.68f * err2)
                val dithered = shapedInput + nextTriangularLsb() * 0.5f
                val q = kotlin.math.round(dithered).toInt().coerceIn(minInt, maxInt)
                val err = (shapedInput - q.toFloat()).coerceIn(-1.5f, 1.5f)
                err2 = err1
                err1 = err
                q
            }
        }
    }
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
     * using per-channel dither of the requested [shape] (defaults to [DitherShape.TPDF]).
     */
    fun floatToPcm16LeWithTpdf(
        samples: FloatArray,
        sampleCount: Int,
        channels: Int,
        channelStates: Array<TpdfDitherState>,
        outBytes: ByteArray,
        shape: DitherShape = DitherShape.TPDF,
    ): Int {
        val chCount = channels.coerceAtLeast(1)
        var outIdx = 0
        for (i in 0 until sampleCount) {
            val ch = i % chCount
            val scaled = samples[i].coerceIn(-1.0f, 1.0f) * SCALE_16
            val q = channelStates[ch % channelStates.size].quantizeLsb(scaled, shape, MIN_16, MAX_16)
            outBytes[outIdx++] = (q and 0xFF).toByte()
            outBytes[outIdx++] = ((q ushr 8) and 0xFF).toByte()
        }
        return outIdx
    }

    /**
     * Converts interleaved float samples in [-1, 1] into 24-bit packed signed little-endian PCM bytes
     * using per-channel dither of the requested [shape] (defaults to [DitherShape.TPDF]).
     */
    fun floatToPcm24PackedLeWithTpdf(
        samples: FloatArray,
        sampleCount: Int,
        channels: Int,
        channelStates: Array<TpdfDitherState>,
        outBytes: ByteArray,
        shape: DitherShape = DitherShape.TPDF,
    ): Int {
        val chCount = channels.coerceAtLeast(1)
        var outIdx = 0
        for (i in 0 until sampleCount) {
            val ch = i % chCount
            val scaled = samples[i].coerceIn(-1.0f, 1.0f) * SCALE_24
            val q = channelStates[ch % channelStates.size].quantizeLsb(scaled, shape, MIN_24, MAX_24)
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

    fun resolveTargetBitDepth(
        settings: DitherSettings,
        sourceBitDepth: Int,
        dspActive: Boolean,
    ): Int? {
        if (!settings.enabled) return null
        return when (settings.bitDepth) {
            DitherBitDepth.BIT_16 -> 16
            DitherBitDepth.BIT_24 -> 24
            DitherBitDepth.AUTO -> if (sourceBitDepth <= 16) 16 else 24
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

    fun isAudiblyChanging(settings: DitherSettings): Boolean = settings.enabled

    fun maxDitherAmplitudeLsb(values: FloatArray): Float {
        var maxAbs = 0f
        for (v in values) {
            val a = abs(v)
            if (a > maxAbs) maxAbs = a
        }
        return maxAbs
    }
}
