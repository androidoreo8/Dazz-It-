package app.dazzit.player.core.usb

import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.UsbAudioAltSetting
import app.dazzit.player.core.UsbDacInfo
import app.dazzit.player.core.UsbSyncType

/**
 * Parser for the raw USB descriptors of a UAC2 (USB Audio Class 2.0) DAC.
 * Input is the byte blob from `UsbDeviceConnection.rawDescriptors`.
 * Bounds-checked: garbage input produces [DazzitException.UsbHardware] instead of panics.
 */
object UsbDescriptors {
    private const val DT_DEVICE = 0x01
    private const val DT_INTERFACE = 0x04
    private const val DT_ENDPOINT = 0x05
    private const val DT_CS_INTERFACE = 0x24

    private const val CLASS_AUDIO = 0x01
    private const val SUBCLASS_CONTROL = 0x01
    private const val SUBCLASS_STREAMING = 0x02
    private const val PROTOCOL_UAC2 = 0x20

    private const val AC_FEATURE_UNIT = 0x06
    private const val AC_CLOCK_SOURCE = 0x0A
    private const val AS_GENERAL = 0x01
    private const val AS_FORMAT_TYPE = 0x02

    /** Real descriptors captured from an EPZ TP65 (dual CS43198). */
    const val TP65_DESCRIPTOR_HEX: String =
        "12010002ef020140023325430100010203010902570103010080320904000002" +
            "03000000092100010001224a000705860340000807050503400008080b010201" +
            "00200009040100000101200009240100020a40000008240a0107070000112402" +
            "03010100010203000000000000000c2403040203000a010000001224060a0300" +
            "0000000c0000000c000000000904020000010220000904020102010220001024" +
            "0103000101000000020300000000062402010210070507050803010825010000" +
            "0202000705831104000409040202020102200010240103000101000000020300" +
            "0000000624020103180705070508030108250100000202000705831104000409" +
            "0402030201022000102401030001010000000203000000000624020104200705" +
            "0705080301082501000002020007058311040004090402040201022000102401" +
            "0300010000008002000000000006240201042007050705080301082501000002" +
            "020007058311040004"

    private fun err(msg: String): Nothing = throw DazzitException.UsbHardware(msg)

    private fun u8(b: ByteArray, at: Int): Int = b[at].toInt() and 0xFF

    private fun u16le(b: ByteArray, at: Int): Int? {
        if (at + 1 >= b.size) return null
        return (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)
    }

    private fun u32le(b: ByteArray, at: Int): Long? {
        if (at + 3 >= b.size) return null
        return ((b[at].toInt() and 0xFF).toLong()) or
            (((b[at + 1].toInt() and 0xFF).toLong()) shl 8) or
            (((b[at + 2].toInt() and 0xFF).toLong()) shl 16) or
            (((b[at + 3].toInt() and 0xFF).toLong()) shl 24)
    }

    private data class Iface(
        val number: Int = 0,
        val alt: Int = 0,
        val cls: Int = 0,
        val subclass: Int = 0,
        val protocol: Int = 0,
    )

    private class Pending(val iface: Int, val alt: Int) {
        var channels: Int = 0
        var subslotBytes: Int = 0
        var bitResolution: Int = 0
        var isPcm: Boolean = false
        var isRawDsd: Boolean = false
        var dataEp: DataEndpoint? = null
        var feedbackEp: Pair<Int, Int>? = null

        fun finish(out: MutableList<UsbAudioAltSetting>) {
            val ep = dataEp ?: return
            out.add(
                UsbAudioAltSetting(
                    interfaceNumber = iface,
                    altSetting = alt,
                    channels = channels,
                    subslotBytes = subslotBytes,
                    bitResolution = bitResolution,
                    isPcm = isPcm,
                    isRawDsd = isRawDsd,
                    endpointAddress = ep.address,
                    maxPacketSize = ep.maxPacket,
                    interval = ep.interval,
                    sync = ep.sync,
                    feedbackEndpoint = feedbackEp?.first,
                    feedbackMaxPacket = feedbackEp?.second ?: 0,
                )
            )
        }
    }

    private data class DataEndpoint(
        val address: Int,
        val maxPacket: Int,
        val interval: Int,
        val sync: UsbSyncType,
    )

    fun parse(raw: ByteArray): UsbDacInfo {
        if (raw.size < 18 || u8(raw, 0) != 18 || u8(raw, 1) != DT_DEVICE) {
            err("missing USB device descriptor")
        }
        val vendorId = u16le(raw, 8) ?: err("truncated device descriptor")
        val productId = u16le(raw, 10) ?: err("truncated device descriptor")

        var uacVersion = 0
        var audioControlInterface = 0
        var clockSourceId: Int? = null
        var clockRateWritable = false
        var featureUnitId: Int? = null
        val volumeChannels = mutableListOf<Int>()
        var hasHardwareMute = false
        val altSettings = mutableListOf<UsbAudioAltSetting>()

        var cur = Iface()
        var pending: Pending? = null
        var sawAudioControl = false
        var pos = 18

        while (pos < raw.size) {
            val len = u8(raw, pos)
            if (len < 2) {
                err("bad descriptor length $len at offset $pos")
            }
            val end = pos + len
            if (end > raw.size) {
                err("descriptor at offset $pos runs past the end")
            }
            val dtype = u8(raw, pos + 1)

            when {
                dtype == DT_INTERFACE && len >= 9 -> {
                    pending?.finish(altSettings)
                    pending = null
                    cur = Iface(
                        number = u8(raw, pos + 2),
                        alt = u8(raw, pos + 3),
                        cls = u8(raw, pos + 5),
                        subclass = u8(raw, pos + 6),
                        protocol = u8(raw, pos + 7),
                    )
                    if (cur.cls == CLASS_AUDIO && cur.subclass == SUBCLASS_CONTROL) {
                        sawAudioControl = true
                        audioControlInterface = cur.number
                        uacVersion = if (cur.protocol == PROTOCOL_UAC2) 2 else 1
                    }
                    if (cur.cls == CLASS_AUDIO &&
                        cur.subclass == SUBCLASS_STREAMING &&
                        cur.protocol == PROTOCOL_UAC2 &&
                        cur.alt > 0
                    ) {
                        pending = Pending(cur.number, cur.alt)
                    }
                }

                dtype == DT_CS_INTERFACE && len >= 4 && cur.cls == CLASS_AUDIO -> {
                    val subtype = u8(raw, pos + 2)
                    if (cur.subclass == SUBCLASS_CONTROL && cur.protocol == PROTOCOL_UAC2) {
                        when {
                            subtype == AC_CLOCK_SOURCE && len >= 6 && clockSourceId == null -> {
                                clockSourceId = u8(raw, pos + 3)
                                clockRateWritable = (u8(raw, pos + 5) and 0b11) == 0b11
                            }
                            subtype == AC_FEATURE_UNIT && len >= 10 && featureUnitId == null -> {
                                featureUnitId = u8(raw, pos + 3)
                                val entries = (len - 6) / 4
                                for (n in 0 until entries) {
                                    val c = u32le(raw, pos + 5 + n * 4) ?: continue
                                    if (((c shr 2) and 0b11L) == 0b11L) {
                                        volumeChannels.add(n)
                                    }
                                    if (n == 0 && (c and 0b11L) == 0b11L) {
                                        hasHardwareMute = true
                                    }
                                }
                            }
                        }
                    } else if (cur.subclass == SUBCLASS_STREAMING && cur.protocol == PROTOCOL_UAC2) {
                        val p = pending
                        if (p != null) {
                            when {
                                subtype == AS_GENERAL && len >= 16 -> {
                                    val formats = u32le(raw, pos + 6) ?: 0L
                                    p.isPcm = (formats and 1L) != 0L
                                    p.isRawDsd = (formats and (1L shl 31)) != 0L
                                    p.channels = u8(raw, pos + 10)
                                }
                                subtype == AS_FORMAT_TYPE && len >= 6 -> {
                                    p.subslotBytes = u8(raw, pos + 4)
                                    p.bitResolution = u8(raw, pos + 5)
                                }
                            }
                        }
                    }
                }

                dtype == DT_ENDPOINT && len >= 7 -> {
                    val p = pending
                    if (p != null) {
                        val addr = u8(raw, pos + 2)
                        val attrs = u8(raw, pos + 3)
                        val maxPacket = (u16le(raw, pos + 4) ?: 0) and 0x07FF
                        val interval = u8(raw, pos + 6)
                        val isIso = (attrs and 0b11) == 0b01
                        val usage = (attrs shr 4) and 0b11
                        val sync = when ((attrs shr 2) and 0b11) {
                            1 -> UsbSyncType.ASYNC
                            2 -> UsbSyncType.ADAPTIVE
                            3 -> UsbSyncType.SYNCHRONOUS
                            else -> UsbSyncType.NONE
                        }
                        val isIn = (addr and 0x80) != 0
                        if (isIso && usage == 1 && isIn) {
                            p.feedbackEp = addr to maxPacket
                        } else if (isIso && !isIn) {
                            p.dataEp = DataEndpoint(addr, maxPacket, interval, sync)
                        }
                    }
                }
            }
            pos = end
        }
        pending?.finish(altSettings)

        if (!sawAudioControl) {
            err("not a USB audio device (no audio control interface)")
        }
        if (uacVersion != 2) {
            err("only USB Audio Class 2.0 is supported so far")
        }
        if (altSettings.isEmpty()) {
            err("no playback alternate settings found")
        }

        return UsbDacInfo(
            vendorId = vendorId,
            productId = productId,
            uacVersion = uacVersion,
            audioControlInterface = audioControlInterface,
            clockSourceId = clockSourceId,
            clockRateWritable = clockRateWritable,
            featureUnitId = featureUnitId,
            hasHardwareVolume = volumeChannels.isNotEmpty(),
            volumeChannels = volumeChannels,
            hasHardwareMute = hasHardwareMute,
            altSettings = altSettings,
        )
    }

    fun hexToBytes(text: String): ByteArray {
        val cleaned = text.filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        if (cleaned.length % 2 == 1) {
            err("hex dump has an odd number of digits")
        }
        return ByteArray(cleaned.length / 2) { idx ->
            val i = idx * 2
            cleaned.substring(i, i + 2).toIntOrNull(16)?.toByte()
                ?: err("invalid hex")
        }
    }

    fun parseHex(text: String): UsbDacInfo = parse(hexToBytes(text))
}
