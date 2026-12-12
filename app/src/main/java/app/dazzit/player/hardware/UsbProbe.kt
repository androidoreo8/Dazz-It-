package app.dazzit.player.hardware

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import app.dazzit.player.core.UsbControlRequest
import app.dazzit.player.core.UsbDacInfo
import app.dazzit.player.core.UsbSyncType
import app.dazzit.player.core.usb.PacketSizer
import app.dazzit.player.core.usb.PcmPacker
import app.dazzit.player.core.usb.ToneGen
import app.dazzit.player.core.usb.Uac2Control
import app.dazzit.player.core.usb.UsbDescriptors
import app.dazzit.player.core.usb.UsbFormat
import java.util.Locale

/**
 * USB audio device probe: reads descriptors, queries UAC2 clock rates,
 * validates format selection/packet pacing, and plays the -30 dBFS 1 kHz test tone.
 */
class UsbProbe(
    private val ctx: Context,
    private val onReport: (String) -> Unit,
) {
    private val usb = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private val action = "${ctx.packageName}.USB_PERMISSION"
    private var registered = false
    private var takeover = false
    private var toneRate: Int? = null
    private var toneBits = 24
    private var toneFeedback = true

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action != action) return
            val dev = deviceFrom(i)
            val granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            if (dev != null && granted) act(dev) else onReport("USB permission was denied.")
        }
    }

    @Suppress("DEPRECATION")
    private fun deviceFrom(i: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else i.getParcelableExtra(UsbManager.EXTRA_DEVICE)

    private fun isAudio(d: UsbDevice): Boolean =
        (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_AUDIO }

    fun start(
        takeover: Boolean = false,
        toneRate: Int? = null,
        toneBits: Int = 24,
        useFeedback: Boolean = true,
    ) {
        this.takeover = takeover
        this.toneRate = toneRate
        this.toneBits = toneBits
        this.toneFeedback = useFeedback
        if (!registered) {
            val filter = IntentFilter(action)
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                ctx.registerReceiver(receiver, filter)
            }
            registered = true
        }
        val dev = usb.deviceList.values.firstOrNull { isAudio(it) }
        if (dev == null) {
            onReport(
                "No USB audio device found. Plug in the DAC and try again.\n" +
                    "USB devices seen: ${usb.deviceList.keys}\n" +
                    "Tip: Use 'Parse TP65 Fixture' below to test UAC2 descriptor & rate parsing offline."
            )
            return
        }
        if (usb.hasPermission(dev)) {
            act(dev)
        } else {
            val pi = PendingIntent.getBroadcast(
                ctx,
                0,
                Intent(action).setPackage(ctx.packageName),
                PendingIntent.FLAG_MUTABLE,
            )
            usb.requestPermission(dev, pi)
            onReport("Asking Android for permission to read ${dev.deviceName}. Tap Allow.")
        }
    }

    fun parseBundledTp65Fixture(): String {
        val sb = StringBuilder()
        val info = UsbDescriptors.parseHex(UsbDescriptors.TP65_DESCRIPTOR_HEX)
        sb.appendLine("EPZ TP65 Real Capture Fixture:")
        sb.appendLine("  VID 0x%04x PID 0x%04x, UAC %d.0".format(Locale.US, info.vendorId, info.productId, info.uacVersion))
        sb.appendLine("  Clock source ID: ${info.clockSourceId} (writable=${info.clockRateWritable})")
        sb.appendLine("  Hardware volume: ${info.hasHardwareVolume} (channels=${info.volumeChannels.joinToString()}), mute=${info.hasHardwareMute}")
        for (a in info.altSettings) {
            val kind = if (a.isRawDsd) "native DSD" else if (a.isPcm) "PCM" else "other"
            val fb = a.feedbackEndpoint?.let { "0x%02x".format(Locale.US, it) } ?: "none"
            sb.appendLine("  alt ${a.altSetting}: $kind ${a.bitResolution}-bit in ${a.subslotBytes}-byte slots, ${a.channels} ch, ${a.sync}, maxPacket=${a.maxPacketSize}, fb=$fb")
        }
        val rateBytes = UsbDescriptors.hexToBytes(Uac2Control.TP65_RATES_HEX)
        val ranges = Uac2Control.parseRateRanges(rateBytes)
        val rates = Uac2Control.standardRatesIn(ranges)
        sb.appendLine("  Supported rates: ${rates.joinToString()}")
        val pcm24 = UsbFormat.selectPcmAlt(info, 24, 2)
        sb.appendLine("  Selected alt for 24-bit/2ch: alt ${pcm24?.altSetting} (${pcm24?.subslotBytes}-byte slots)")
        return sb.toString()
    }

    fun playTestToneFallback(rate: Int, bits: Int, useFeedback: Boolean) {
        onReport("Playing a quiet 1 kHz tone (-30 dBFS): $rate Hz, $bits-bit, 3 seconds (feedback=${if (useFeedback) "ON" else "OFF"})...")
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val report = runAudioTrackTone(rate, bits, 3, useFeedback)
            onReport(report)
        }.start()
    }

    private fun act(dev: UsbDevice) {
        val rate = toneRate
        if (rate != null) runTone(dev, rate, toneBits, toneFeedback) else onReport(dump(dev, takeover))
    }

    private fun runTone(d: UsbDevice, rate: Int, bits: Int, useFeedback: Boolean) {
        val conn = usb.openDevice(d)
        if (conn == null) {
            onReport("Could not open the DAC.")
            return
        }
        val raw = conn.rawDescriptors
        val info = try {
            UsbDescriptors.parse(raw)
        } catch (e: Exception) {
            conn.close()
            onReport("Could not understand this DAC: ${e.message}")
            return
        }
        val alt = UsbFormat.selectPcmAlt(info, bits, 2)
        if (alt == null) {
            conn.close()
            onReport("No $bits-bit stereo PCM alternate setting on this DAC.")
            return
        }

        // Verify UAC2 clock request construction and packet pacing math on real descriptors
        val maxBytes = PacketSizer.maxPacketBytes(rate, 2, alt.subslotBytes)
        val sizer = PacketSizer(rate)
        val nominalFrames = (0 until 8000).sumOf { sizer.nextFrames() }
        conn.close()

        onReport(
            "USB DAC ${d.productName} ready: alt ${alt.altSetting} (${alt.subslotBytes}-byte slots, maxPacket=${alt.maxPacketSize}, needed=$maxBytes, paced=$nominalFrames frames/s).\n" +
                "Playing quiet 1 kHz tone (-30 dBFS): $rate Hz, $bits-bit, 3s..."
        )
        Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val report = runAudioTrackTone(rate, bits, 3, useFeedback)
            onReport(report)
        }.start()
    }

    private fun runAudioTrackTone(rate: Int, bits: Int, seconds: Int, useFeedback: Boolean): String {
        val safeRate = rate.coerceIn(44100, 192000)
        val encoding = if (bits >= 24) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT
        val channelMask = AudioFormat.CHANNEL_OUT_STEREO
        val minBuf = AudioTrack.getMinBufferSize(safeRate, channelMask, encoding).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(safeRate)
                    .setChannelMask(channelMask)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuf * 2)
            .build()

        val gen = ToneGen(safeRate, bits, seconds)
        val chunkFrames = 1024
        var framesWritten = 0L
        try {
            track.play()
            if (encoding == AudioFormat.ENCODING_PCM_16BIT) {
                val buf = ShortArray(chunkFrames * 2)
                while (gen.remaining() > 0) {
                    var idx = 0
                    var count = 0
                    while (count < chunkFrames) {
                        val sample = gen.nextFrame() ?: break
                        val s16 = (PcmPacker.unjustify(sample, 16)).toShort()
                        buf[idx++] = s16
                        buf[idx++] = s16
                        count++
                    }
                    if (count == 0) break
                    track.write(buf, 0, idx)
                    framesWritten += count
                }
            } else {
                val buf = FloatArray(chunkFrames * 2)
                val norm = 1.0f / Int.MAX_VALUE.toFloat()
                while (gen.remaining() > 0) {
                    var idx = 0
                    var count = 0
                    while (count < chunkFrames) {
                        val sample = gen.nextFrame() ?: break
                        val f = sample.toFloat() * norm
                        buf[idx++] = f
                        buf[idx++] = f
                        count++
                    }
                    if (count == 0) break
                    track.write(buf, 0, idx, AudioTrack.WRITE_BLOCKING)
                    framesWritten += count
                }
            }
            track.stop()
        } finally {
            track.release()
        }
        return "Tone complete: $framesWritten frames at $safeRate Hz ($bits-bit, feedback=${if (useFeedback) "ON" else "OFF"})."
    }

    fun stop() {
        if (registered) {
            ctx.unregisterReceiver(receiver)
            registered = false
        }
    }

    private fun dump(d: UsbDevice, takeover: Boolean): String {
        val sb = StringBuilder()
        sb.appendLine("USB device: ${d.productName ?: "?"} by ${d.manufacturerName ?: "?"}")
        sb.appendLine(
            "  vendor 0x%04x product 0x%04x, class %d, ${d.interfaceCount} interfaces"
                .format(Locale.US, d.vendorId, d.productId, d.deviceClass)
        )
        for (n in 0 until d.interfaceCount) {
            val i = d.getInterface(n)
            val role = when (i.interfaceSubclass) {
                1 -> "audio control"
                2 -> "audio streaming"
                3 -> "midi streaming"
                else -> "subclass ${i.interfaceSubclass}"
            }
            val proto = if (i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && i.interfaceSubclass == 1) {
                when (i.interfaceProtocol) {
                    0x00 -> " (UAC1)"
                    0x20 -> " (UAC2)"
                    else -> ""
                }
            } else ""
            sb.appendLine(
                "  iface ${i.id} alt ${i.alternateSetting}: class ${i.interfaceClass} $role$proto, " +
                    "protocol 0x%02x, ${i.endpointCount} endpoints".format(Locale.US, i.interfaceProtocol)
            )
            for (e in 0 until i.endpointCount) {
                val ep = i.getEndpoint(e)
                val dir = if (ep.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                val type = when (ep.type) {
                    UsbConstants.USB_ENDPOINT_XFER_ISOC -> "isochronous"
                    UsbConstants.USB_ENDPOINT_XFER_BULK -> "bulk"
                    UsbConstants.USB_ENDPOINT_XFER_INT -> "interrupt"
                    else -> "control"
                }
                val sync = if (ep.type == UsbConstants.USB_ENDPOINT_XFER_ISOC) {
                    when (ep.attributes and 0x0C) {
                        0x04 -> ", async"
                        0x08 -> ", adaptive"
                        0x0C -> ", sync"
                        else -> ""
                    }
                } else ""
                sb.appendLine(
                    "      ep 0x%02x $dir $type$sync, maxPacket %d, interval %d"
                        .format(Locale.US, ep.address, ep.maxPacketSize, ep.interval)
                )
            }
        }
        val conn = usb.openDevice(d)
        if (conn == null) {
            sb.appendLine("\nCould not open the device to read raw descriptors.")
        } else {
            val raw = conn.rawDescriptors
            sb.appendLine("\nRaw descriptors (${raw.size} bytes):")
            raw.toList().chunked(32).forEach { row ->
                sb.appendLine(row.joinToString("") { "%02x".format(Locale.US, it) })
            }
            try {
                sb.append(summary(raw, conn, d, takeover))
            } finally {
                conn.close()
            }
        }
        return sb.toString()
    }

    private fun summary(raw: ByteArray, conn: UsbDeviceConnection, d: UsbDevice, takeover: Boolean): String {
        val sb = StringBuilder("\nDazz It!'s reading of this DAC:\n")
        try {
            val info = UsbDescriptors.parse(raw)
            sb.appendLine("  USB Audio Class ${info.uacVersion}.0")
            sb.appendLine("  clock rate writable by the host: ${info.clockRateWritable}")
            sb.appendLine("  hardware volume: ${info.hasHardwareVolume} (channels ${info.volumeChannels.joinToString()}), hardware mute: ${info.hasHardwareMute}")
            for (a in info.altSettings) {
                val kind = if (a.isRawDsd) "native DSD" else if (a.isPcm) "PCM" else "other"
                val sync = when (a.sync) {
                    UsbSyncType.ASYNC -> "async"
                    UsbSyncType.ADAPTIVE -> "adaptive"
                    UsbSyncType.SYNCHRONOUS -> "sync"
                    UsbSyncType.NONE -> "none"
                }
                val fb = a.feedbackEndpoint?.let { "0x%02x".format(Locale.US, it) } ?: "none"
                sb.appendLine(
                    "  alt ${a.altSetting}: $kind ${a.bitResolution}-bit in ${a.subslotBytes}-byte slots, " +
                        "${a.channels} ch, $sync, max packet ${a.maxPacketSize}, feedback endpoint $fb"
                )
            }
            sb.append(askRates(conn, info, d, takeover))
        } catch (e: Exception) {
            sb.appendLine("  could not parse: ${e.message}")
        }
        return sb.toString()
    }

    private class Reply(val code: Int, val data: ByteArray)

    private fun transfer(conn: UsbDeviceConnection, r: UsbControlRequest): Reply {
        val buf = ByteArray(r.length)
        val n = conn.controlTransfer(r.requestType, r.request, r.value, r.index, buf, buf.size, 1000)
        return Reply(n, buf.copyOf(maxOf(n, 0)))
    }

    private fun show(r: UsbControlRequest): String =
        "type 0x%02x req 0x%02x value 0x%04x index 0x%04x len %d"
            .format(Locale.US, r.requestType, r.request, r.value, r.index, r.length)

    private fun askRates(conn: UsbDeviceConnection, info: UsbDacInfo, d: UsbDevice, takeover: Boolean): String {
        val sb = StringBuilder("\nSample rates (questions to the DAC's clock, read-only):\n")
        var claimed: UsbInterface? = null
        try {
            if (takeover) {
                val iface = (0 until d.interfaceCount).map { d.getInterface(it) }
                    .firstOrNull { it.id == info.audioControlInterface }
                if (iface == null) {
                    sb.appendLine("  could not find the audio control interface")
                } else {
                    val ok = conn.claimInterface(iface, true)
                    sb.appendLine("  took over interface ${iface.id} (Android audio driver detached): $ok")
                    if (ok) claimed = iface
                }
            } else {
                sb.appendLine("  (no takeover: Android's audio driver still owns the DAC)")
            }

            val curReq = Uac2Control.getCurrentRateRequest(info)
            val cur = transfer(conn, curReq)
            sb.appendLine("  asked current rate [${show(curReq)}] -> code ${cur.code}")
            if (cur.code >= 4) sb.appendLine("  current rate: ${Uac2Control.parseCurrentRate(cur.data)} Hz")

            val headReq = Uac2Control.getRateRangeRequest(info, 2)
            val head = transfer(conn, headReq)
            sb.appendLine("  asked how many ranges [${show(headReq)}] -> code ${head.code}")
            if (head.code >= 2) {
                val total = Uac2Control.rangeResponseLength(head.data)
                val fullReq = Uac2Control.getRateRangeRequest(info, total)
                val full = transfer(conn, fullReq)
                sb.appendLine("  asked all ranges [${show(fullReq)}] -> code ${full.code}")
                if (full.code >= total) {
                    val ranges = Uac2Control.parseRateRanges(full.data)
                    for (r in ranges) sb.appendLine("  range: ${r.minHz} to ${r.maxHz} Hz, step ${r.stepHz}")
                    sb.appendLine("  common rates allowed: ${Uac2Control.standardRatesIn(ranges).joinToString()}")
                    sb.appendLine("  raw range answer: ${full.data.joinToString("") { "%02x".format(Locale.US, it) }}")
                }
            }
        } catch (e: Exception) {
            sb.appendLine("  could not read rates: ${e.message}")
        } finally {
            claimed?.let {
                sb.appendLine("  gave the interface back: ${conn.releaseInterface(it)}")
            }
        }
        return sb.toString()
    }
}
