package app.dazzit.player.core.usb

import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.RateRange
import app.dazzit.player.core.UsbControlRequest
import app.dazzit.player.core.UsbDacInfo

/**
 * UAC2 clock-source control requests (public USB Audio Class 2.0 spec).
 */
object Uac2Control {
    private const val REQ_TYPE_GET_CLASS_INTERFACE = 0xA1
    private const val REQ_TYPE_SET_CLASS_INTERFACE = 0x21
    private const val REQ_CUR = 0x01
    private const val REQ_RANGE = 0x02
    private const val CS_SAM_FREQ_CONTROL = 0x01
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
