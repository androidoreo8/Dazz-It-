package app.dazzit.player.core.usb

import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.RateRange
import app.dazzit.player.core.Uac2VolumeRange
import app.dazzit.player.core.UsbControlRequest
import app.dazzit.player.core.UsbDacInfo
import kotlin.math.roundToInt

/**
 * UAC2 clock-source and Feature Unit hardware volume/mute control requests
 * (public USB Audio Class 2.0 specification).
 */
object Uac2Control {
    private const val REQ_TYPE_GET_CLASS_INTERFACE = 0xA1
    private const val REQ_TYPE_SET_CLASS_INTERFACE = 0x21
    private const val REQ_CUR = 0x01
    private const val REQ_RANGE = 0x02
    private const val CS_SAM_FREQ_CONTROL = 0x01
    private const val FU_MUTE_CONTROL = 0x01
    private const val FU_VOLUME_CONTROL = 0x02
    private const val MAX_SUBRANGES = 128

    val STANDARD_RATES: List<Int> = listOf(
        44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 352_800, 384_000, 705_600, 768_000,
    )

    /** Real sample-rate GET_RANGE response captured from an EPZ TP65. */
    const val TP65_RATES_HEX: String =
        "0a0044ac000044ac00000000000080bb000080bb000000000000885801008858010000000000" +
            "00770100007701000000000010b1020010b102000000000000ee020000ee020000000000" +
            "20620500206205000000000000dc050000dc05000000000040c40a0040c40a0000000000" +
            "00b80b0000b80b0000000000"

    private fun err(msg: String): Nothing = throw DazzitException.UsbHardware(msg)

    private fun request(info: UsbDacInfo, request: Int, length: Int): UsbControlRequest {
        val clock = info.clockSourceId ?: err("this DAC has no clock source descriptor")
        return UsbControlRequest(
            requestType = REQ_TYPE_GET_CLASS_INTERFACE,
            request = request,
            value = CS_SAM_FREQ_CONTROL shl 8,
            index = (clock shl 8) or info.audioControlInterface,
            length = length,
        )
    }

    private fun featureRequest(
        info: UsbDacInfo,
        controlSelector: Int,
        channel: Int,
        request: Int,
        length: Int,
        isSet: Boolean,
    ): UsbControlRequest {
        val fu = info.featureUnitId ?: err("this DAC has no feature unit descriptor")
        return UsbControlRequest(
            requestType = if (isSet) REQ_TYPE_SET_CLASS_INTERFACE else REQ_TYPE_GET_CLASS_INTERFACE,
            request = request,
            value = (controlSelector shl 8) or (channel and 0xFF),
            index = (fu shl 8) or info.audioControlInterface,
            length = length,
        )
    }

    fun getRateRangeRequest(info: UsbDacInfo, length: Int): UsbControlRequest =
        request(info, REQ_RANGE, length)

    fun setRateRequest(info: UsbDacInfo, rate: Int): Pair<UsbControlRequest, ByteArray> {
        val r = request(info, REQ_CUR, 4).copy(requestType = REQ_TYPE_SET_CLASS_INTERFACE)
        val payload = byteArrayOf(
            (rate and 0xFF).toByte(),
            ((rate ushr 8) and 0xFF).toByte(),
            ((rate ushr 16) and 0xFF).toByte(),
            ((rate ushr 24) and 0xFF).toByte(),
        )
        return r to payload
    }

    fun getCurrentRateRequest(info: UsbDacInfo): UsbControlRequest =
        request(info, REQ_CUR, 4)

    fun effectiveVolumeChannels(info: UsbDacInfo): List<Int> = when {
        info.volumeChannels.isNotEmpty() -> info.volumeChannels
        info.hasHardwareVolume -> listOf(0)
        else -> emptyList()
    }

    fun getVolumeRangeRequest(info: UsbDacInfo, channel: Int, length: Int): UsbControlRequest =
        featureRequest(info, FU_VOLUME_CONTROL, channel, REQ_RANGE, length, isSet = false)

    fun getCurrentVolumeRequest(info: UsbDacInfo, channel: Int): UsbControlRequest =
        featureRequest(info, FU_VOLUME_CONTROL, channel, REQ_CUR, 2, isSet = false)

    fun setVolumeRequest(
        info: UsbDacInfo,
        channel: Int,
        rawQ8: Int,
    ): Pair<UsbControlRequest, ByteArray> {
        val req = featureRequest(info, FU_VOLUME_CONTROL, channel, REQ_CUR, 2, isSet = true)
        val payload = byteArrayOf(
            (rawQ8 and 0xFF).toByte(),
            ((rawQ8 ushr 8) and 0xFF).toByte(),
        )
        return req to payload
    }

    fun setVolumeDbRequests(
        info: UsbDacInfo,
        gainDb: Float,
        range: Uac2VolumeRange? = null,
    ): List<Pair<UsbControlRequest, ByteArray>> {
        if (!info.hasHardwareVolume) err("this DAC does not expose hardware volume")
        val raw = dbToRawQ8(gainDb).let { r ->
            if (range != null) clampVolumeRaw(r, range) else r
        }
        return effectiveVolumeChannels(info).map { ch -> setVolumeRequest(info, ch, raw) }
    }

    fun getMuteRequest(info: UsbDacInfo, channel: Int): UsbControlRequest =
        featureRequest(info, FU_MUTE_CONTROL, channel, REQ_CUR, 1, isSet = false)

    fun setMuteRequests(
        info: UsbDacInfo,
        muted: Boolean,
    ): List<Pair<UsbControlRequest, ByteArray>> {
        if (!info.hasHardwareMute) err("this DAC does not expose hardware mute")
        val channels = if (info.volumeChannels.isEmpty()) listOf(0) else info.volumeChannels
        val payload = byteArrayOf(if (muted) 1 else 0)
        return channels.map { ch ->
            featureRequest(info, FU_MUTE_CONTROL, ch, REQ_CUR, 1, isSet = true) to payload.copyOf()
        }
    }

    fun volumeRangeResponseLength(firstBytes: ByteArray): Int {
        if (firstBytes.size < 2) err("volume range answer too short")
        val count = (firstBytes[0].toInt() and 0xFF) or ((firstBytes[1].toInt() and 0xFF) shl 8)
        if (count == 0) err("DAC reported zero volume ranges")
        if (count > MAX_SUBRANGES) err("implausible volume range count: $count")
        return 2 + count * 6
    }

    fun parseVolumeRanges(bytes: ByteArray): List<Uac2VolumeRange> {
        val total = volumeRangeResponseLength(bytes)
        if (bytes.size < total) err("volume range answer truncated")
        val count = (total - 2) / 6
        return List(count) { n ->
            val at = 2 + n * 6
            val minRaw = i16le(bytes, at)
            val maxRaw = i16le(bytes, at + 2)
            val stepRaw = u16le(bytes, at + 4)
            if (minRaw > maxRaw) err("volume range has min above max")
            Uac2VolumeRange(
                minRaw = minRaw,
                maxRaw = maxRaw,
                stepRaw = stepRaw,
                minDb = rawQ8ToDb(minRaw),
                maxDb = rawQ8ToDb(maxRaw),
                stepDb = stepRaw / 256.0f,
            )
        }
    }

    fun parseVolumeDb(bytes: ByteArray): Float {
        if (bytes.size < 2) err("current-volume answer too short")
        return rawQ8ToDb(i16le(bytes, 0))
    }

    fun rawQ8ToDb(raw: Int): Float =
        if (raw == -32768) Float.NEGATIVE_INFINITY else raw / 256.0f

    fun dbToRawQ8(gainDb: Float): Int {
        if (!gainDb.isFinite()) return 0
        return (gainDb * 256.0f).roundToInt().coerceIn(-32767, 32767)
    }

    fun clampVolumeRaw(raw: Int, range: Uac2VolumeRange): Int {
        val clamped = raw.coerceIn(range.minRaw, range.maxRaw)
        if (range.stepRaw <= 0) return clamped
        val delta = clamped - range.minRaw
        val snapped = range.minRaw + ((delta + range.stepRaw / 2) / range.stepRaw) * range.stepRaw
        return snapped.coerceIn(range.minRaw, range.maxRaw)
    }

    fun rangeResponseLength(firstBytes: ByteArray): Int {
        if (firstBytes.size < 2) {
            err("range answer too short to read the count")
        }
        val count = (firstBytes[0].toInt() and 0xFF) or ((firstBytes[1].toInt() and 0xFF) shl 8)
        if (count == 0) {
            err("DAC reported zero sample-rate ranges")
        }
        if (count > MAX_SUBRANGES) {
            err("implausible number of rate ranges: $count")
        }
        return 2 + count * 12
    }

    private fun u16le(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)

    private fun i16le(bytes: ByteArray, at: Int): Int =
        u16le(bytes, at).toShort().toInt()

    private fun u32le(bytes: ByteArray, at: Int): Long =
        ((bytes[at].toInt() and 0xFF).toLong()) or
            (((bytes[at + 1].toInt() and 0xFF).toLong()) shl 8) or
            (((bytes[at + 2].toInt() and 0xFF).toLong()) shl 16) or
            (((bytes[at + 3].toInt() and 0xFF).toLong()) shl 24)

    fun parseRateRanges(bytes: ByteArray): List<RateRange> {
        val total = rangeResponseLength(bytes)
        if (bytes.size < total) {
            err("range answer truncated: have ${bytes.size} bytes, need $total")
        }
        val count = (total - 2) / 12
        return List(count) { n ->
            val at = 2 + n * 12
            val min = u32le(bytes, at)
            val max = u32le(bytes, at + 4)
            val res = u32le(bytes, at + 8)
            if (min > max) {
                err("rate range has min above max")
            }
            RateRange(minHz = min, maxHz = max, stepHz = res)
        }
    }

    fun parseCurrentRate(bytes: ByteArray): Int {
        if (bytes.size < 4) {
            err("current-rate answer too short")
        }
        return u32le(bytes, 0).toInt()
    }

    fun standardRatesIn(ranges: List<RateRange>): List<Int> =
        STANDARD_RATES.filter { rate ->
            val rLong = rate.toLong()
            ranges.any { allows(it, rLong) }
        }.sorted()

    private fun allows(r: RateRange, rate: Long): Boolean {
        if (rate < r.minHz || rate > r.maxHz) return false
        return r.stepHz == 0L || ((rate - r.minHz) % r.stepHz) == 0L
    }
}
