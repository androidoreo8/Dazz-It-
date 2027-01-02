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
        var terminal = 0
        var channels: Int = 0
        var subslotBytes: Int = 0
        var bitResolution: Int = 0
        var isPcm: Boolean = false
        var isRawDsd: Boolean = false
        var dataEp: DataEndpoint? = null
        var feedbackEp: Pair<Int, Int>? = null

        fun finish(out: MutableList<UsbAudioAltSetting>, links: MutableList<Int>) {
            val ep = dataEp ?: return
            links.add(terminal)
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
        val links = mutableListOf<Int>()
        val terminals = IntArray(256)
        val clocks = mutableMapOf<Int, Boolean>()
        val units = mutableListOf<Int>()
        val outputs = mutableSetOf<Pair<Int, Int>>()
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
                    pending?.finish(altSettings, links)
                    pending = null
                    cur = Iface(
                        number = u8(raw, pos + 2),
                        alt = u8(raw, pos + 3),
                        cls = u8(raw, pos + 5),
                        subclass = u8(raw, pos + 6),
                        protocol = u8(raw, pos + 7),
                    )
                    if (cur.cls == CLASS_AUDIO && cur.subclass == SUBCLASS_CONTROL) {
                        if (sawAudioControl) err("ambiguous USB audio control interfaces")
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
                            subtype == 2 && len >= 17 && u16le(raw, pos + 4) == 0x0101 -> {
                                terminals[u8(raw, pos + 3)] = u8(raw, pos + 7)
                            }
                            subtype == AC_CLOCK_SOURCE && len >= 8 && (u8(raw, pos + 5) and 1) != 0 -> {
                                val id = u8(raw, pos + 3)
                                if (id in clocks) err("duplicate USB clock source")
                                clocks[id] = (u8(raw, pos + 5) and 3) == 3
                            }
                            subtype == 3 && len >= 12 && u8(raw, pos + 5) != 1 -> {
                                outputs.add(u8(raw, pos + 7) to u8(raw, pos + 8))
                            }
                            subtype == AC_FEATURE_UNIT && len >= 10 -> units.add(pos)
                        }
                    } else if (cur.subclass == SUBCLASS_STREAMING && cur.protocol == PROTOCOL_UAC2) {
                        val p = pending
                        if (p != null) {
                            when {
                                subtype == AS_GENERAL && len >= 16 -> {
                                    p.terminal = u8(raw, pos + 3)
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
        pending?.finish(altSettings, links)

        if (!sawAudioControl) {
            err("not a USB audio device (no audio control interface)")
        }
        if (uacVersion != 2) {
            err("only USB Audio Class 2.0 is supported so far")
        }
        if (altSettings.isEmpty()) {
            err("no playback alternate settings found")
        }

        // Match the Rust stream: resolve only OUT terminals, never the first microphone clock.
        val clockSourceId = terminals[links.first()].takeIf { clock ->
            clock != 0 && clock in clocks && links.all { it != 0 && terminals[it] == clock }
        }
        val unit = units.singleOrNull { at ->
            val id = u8(raw, at + 3)
            id != 0 && clockSourceId != null && links.all { it == u8(raw, at + 4) } &&
                (id to clockSourceId) in outputs
        }?.takeIf { at -> units.count { u8(raw, it + 3) == u8(raw, at + 3) } == 1 }
        if (unit != null) {
            for (n in 0 until (u8(raw, unit) - 6) / 4) {
                val c = u8(raw, unit + 5 + n * 4)
                if ((c and 12) == 12) volumeChannels.add(n)
                if (n == 0 && (c and 3) == 3) hasHardwareMute = true
            }
        }
        return UsbDacInfo(
            vendorId = vendorId,
            productId = productId,
            uacVersion = uacVersion,
            audioControlInterface = audioControlInterface,
            clockSourceId = clockSourceId,
            clockRateWritable = clockSourceId?.let { clocks[it] } == true,
            featureUnitId = unit?.let { u8(raw, it + 3) },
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
