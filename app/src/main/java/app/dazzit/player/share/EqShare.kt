package app.dazzit.player.share

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.PeqEngine
import java.nio.ByteBuffer
import java.util.Base64

/** Public, untrusted settings snapshot. No profile name, output binding or activation state. */
internal object EqShare {
    const val PREFIX = "dazzit-music://share/v1/eq/"
    // Three bytes for channel mode and counts, then three big-endian floats.
    private const val HEADER = 15
    private const val BAND = 13
    private const val MAX_FILTERS = 56 // fits the scanner's 1024-character ceiling
    // Wire identifiers are fixed independently of enum order.
    private val kinds = listOf(
        FilterKind.PEAKING, FilterKind.LOW_SHELF, FilterKind.HIGH_SHELF, FilterKind.LOW_PASS,
        FilterKind.HIGH_PASS, FilterKind.NOTCH, FilterKind.BAND_PASS,
    )

    fun encode(preset: PeqPreset): String? =
        encodeFilters(preset, 1..MAX_FILTERS)?.let { PREFIX + it }

    // Preset files can carry two complete channels. Standalone QR limits stay unchanged.
    private val fileRange = 0..(2 * PeqEngine.MAX_BANDS)
    fun fileFilters(preset: PeqPreset) = encodeFilters(preset, fileRange)

    private fun encodeFilters(preset: PeqPreset, allowed: IntRange): String? = runCatching {
        val right = if (preset.dualChannel) preset.rightBands else emptyList()
        val count = preset.bands.size + right.size
        require(count in allowed && preset.easyEqTail == 0)
        require(preset.bands.size <= PeqEngine.MAX_BANDS && right.size <= PeqEngine.MAX_BANDS)
        val buffer = ByteBuffer.allocate(HEADER + count * BAND)
        buffer.put(if (preset.dualChannel) 1.toByte() else 0.toByte())
        buffer.put(preset.bands.size.toByte()).put(right.size.toByte())
        require(preset.preampDb in -PeqEngine.MAX_ABS_GAIN_DB..PeqEngine.MAX_ABS_GAIN_DB)
        require(preset.leftTrimDb == preset.trimForChannel(0) && preset.rightTrimDb == preset.trimForChannel(1))
        buffer.putFloat(preset.preampDb).putFloat(preset.leftTrimDb).putFloat(preset.rightTrimDb)
        for (band in preset.bands + right) {
            require(band.freqHz in PeqEngine.MIN_FREQ_HZ..PeqEngine.MAX_FREQ_HZ)
            require(band.gainDb in -PeqEngine.MAX_ABS_GAIN_DB..PeqEngine.MAX_ABS_GAIN_DB)
            require(band.q in PeqEngine.MIN_Q..PeqEngine.MAX_Q)
            val type = kinds.indexOf(band.kind)
            require(type >= 0)
            buffer.put((type + if (band.enabled) 128 else 0).toByte())
            buffer.putFloat(band.freqHz).putFloat(band.gainDb).putFloat(band.q)
        }
        Base64.getUrlEncoder().withoutPadding().encodeToString(buffer.array())
    }.getOrNull()

    fun parse(raw: String): PeqPreset? {
        if (raw.length > 1024 || !raw.startsWith(PREFIX)) return null
        return parseFilters(raw.removePrefix(PREFIX), 1..MAX_FILTERS)
    }

    fun parseFileFilters(raw: String) = parseFilters(raw, fileRange)

    private fun parseFilters(raw: String, allowed: IntRange): PeqPreset? {
        if (raw.length > 2300) return null
        return runCatching {
            val buffer = ByteBuffer.wrap(Base64.getUrlDecoder().decode(raw))
            val dual = buffer.get().toInt() == 1
            val leftCount = buffer.get().toInt()
            val rightCount = buffer.get().toInt()
            require(leftCount >= 0 && rightCount >= 0 && leftCount + rightCount in allowed)
            require(buffer.capacity() == HEADER + (leftCount + rightCount) * BAND)
            val preamp = buffer.float
            val left = buffer.float
            val right = buffer.float
            fun bands(count: Int) = List(count) {
                val flags = buffer.get().toInt()
                PeqBand(flags < 0, kinds[flags and 127], buffer.float, buffer.float, buffer.float)
            }
            val preset = PeqPreset("Shared EQ", preamp, bands(leftCount), dual, bands(rightCount), left, right)
            // Require the exact canonical encoding, including channel flags, ranges and no padding.
            preset.takeIf { encodeFilters(it, allowed) == raw }
        }.getOrNull()
    }
}
