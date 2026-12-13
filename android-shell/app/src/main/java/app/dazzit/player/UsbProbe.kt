package app.dazzit.player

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
import android.os.Build
import uniffi.dazzit_core.ToneMode
import uniffi.dazzit_core.UsbSyncType
import uniffi.dazzit_core.UsbControlRequest
import uniffi.dazzit_core.UsbDacInfo
import uniffi.dazzit_core.parseUsbDescriptors
import uniffi.dazzit_core.standardRatesIn
import uniffi.dazzit_core.uac2GetCurrentRateRequest
import uniffi.dazzit_core.uac2GetRateRangeRequest
import uniffi.dazzit_core.uac2ParseCurrentRate
import uniffi.dazzit_core.uac2ParseRateRanges
import uniffi.dazzit_core.uac2RangeResponseLength
import uniffi.dazzit_core.usbPlayTestTone

/**
 * P1c-a: reads the USB audio device's descriptors. It only LOOKS at the
 * DAC (needs the usual "Allow Dazzit to access USB device" tap). It does
 * not take over the DAC, so normal Android audio keeps working.
 *
 * The raw descriptor bytes are printed so they can become test data for
 * the Rust UAC parser.
 */
class UsbProbe(private val ctx: Context, private val onReport: (String) -> Unit) {

    companion object {
        internal val busy = java.util.concurrent.atomic.AtomicBoolean()
    }
    private var pending: String? = null
    private var pickDirect: (() -> Unit)? = null
    private var toneMode = ToneMode.HARDWARE
    private val usb = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private val action = "app.dazzit.player.USB_PERMISSION"
    private var registered = false
    private var takeover = false
    private var toneRate: Int? = null
    private var toneSeconds = 3
    private var toneBits = 24
    private var toneFeedback = true

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action != action) return
            val dev = deviceFrom(i)
            val granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            val expected = pending ?: return
            pending = null
            val pick = pickDirect
            pickDirect = null
            if (dev != null && dev.deviceName == expected && granted && usb.hasPermission(dev)) {
                if (pick != null) pick() else act(dev)
            } else onReport("USB permission was denied.")
        }
    }

    @Suppress("DEPRECATION")
    private fun deviceFrom(i: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else i.getParcelableExtra(UsbManager.EXTRA_DEVICE)

    private fun isAudio(d: UsbDevice): Boolean =
        (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_AUDIO }

    /** takeover = false: look only. takeover = true: also detach Android's audio driver and ask the clock. */
    fun start(takeover: Boolean = false, toneRate: Int? = null, toneBits: Int = 24, useFeedback: Boolean = true, mode: ToneMode = ToneMode.HARDWARE, seconds: Int = 3, direct: (() -> Unit)? = null) {
        if (pending != null || busy.get()) return onReport("USB operation already in progress.")
        toneSeconds = seconds
        toneMode = mode
        this.takeover = takeover
        this.toneRate = toneRate
        this.toneBits = toneBits
        this.toneFeedback = useFeedback
        if (!registered) {
            val filter = IntentFilter(action)
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else ctx.registerReceiver(receiver, filter)
            registered = true
        }
        val dev = if (direct != null) tp65() else usb.deviceList.values.firstOrNull { isAudio(it) }
        if (dev == null) {
            if (direct != null) return onReport("Connect exactly one TP65 for direct playback.")
            onReport("No USB audio device found. Plug in the DAC and try again.\nUSB devices seen: ${usb.deviceList.keys}")
            return
        }
        if (usb.hasPermission(dev)) {
            if (direct != null) direct() else act(dev)
        } else {
            val pi = PendingIntent.getBroadcast(
                ctx, 0, Intent(action).setPackage(ctx.packageName), PendingIntent.FLAG_MUTABLE,
            )
            pickDirect = direct
            pending = dev.deviceName
            usb.requestPermission(dev, pi)
            onReport("Asking Android for permission to read ${dev.deviceName}. Tap Allow.")
        }
    }

    private fun act(dev: UsbDevice) {
        if (!busy.compareAndSet(false, true)) return onReport("USB operation already in progress.")
        val rate = toneRate
        val seconds = toneSeconds
        val bits = toneBits
        val feedback = toneFeedback
        val mode = toneMode
        val claim = takeover
        Thread {
            try {
                if (rate == null) onReport(dump(dev, claim))
                else runTone(dev, rate, bits, feedback, mode, seconds)
            } catch (e: Exception) {
                onReport("USB operation failed: ${e.message}")
            } finally {
                busy.set(false)
            }
        }.start()
    }

    private fun runTone(d: UsbDevice, rate: Int, bits: Int, feedback: Boolean, mode: ToneMode, seconds: Int) {
        withDac(d) { fd, raw ->
            onReport("USB tone: $rate Hz, $bits-bit, mode: $mode")
            if (mode == ToneMode.PAIRED) onReport("Two tones. After tone 2, listen for a click at 0, 2, 4, 6 or 8 seconds.")
            onReport(usbPlayTestTone(fd, raw, rate.toUInt(), bits.toUByte(), seconds.toUByte(), feedback, mode))
            if (mode == ToneMode.PAIRED) android.os.SystemClock.sleep(2000L)
        }
    }

    fun requestAtLaunch() {
        val device = tp65() ?: return
        if (!usb.hasPermission(device) && !busy.get()) start(direct = {
            onReport("TP65 permission granted.")
        })
    }

    fun ready() = tp65()?.let { usb.hasPermission(it) } == true

    private fun tp65() = usb.deviceList.values.singleOrNull {
        it.vendorId == 0x3302 && it.productId == 0x4325 && isAudio(it)
    }

    fun directFile(block: (Int, ByteArray) -> Unit) {
        val d = tp65() ?: return onReport("TP65 disconnected.")
        if (!usb.hasPermission(d)) return onReport("USB permission expired. Choose Direct again.")
        withDac(d, block)
    }

    private fun withDac(d: UsbDevice, block: (Int, ByteArray) -> Unit) {
        val conn = usb.openDevice(d) ?: return onReport("Could not open the DAC.")
        val claimed = mutableListOf<UsbInterface>()
        try {
            val raw = conn.rawDescriptors
            val info = parseUsbDescriptors(raw)
            val wanted = setOf(info.audioControlInterface.toInt()) + info.altSettings.map { it.interfaceNumber.toInt() }
            for (id in wanted) {
                val iface = (0 until d.interfaceCount).map { d.getInterface(it) }.firstOrNull { it.id == id }
                if (iface == null || !conn.claimInterface(iface, true)) {
                    return onReport("Could not claim interface $id. Playback cancelled.")
                }
                claimed.add(iface)
            }
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
            block(conn.fileDescriptor, raw)
        } finally {
            for (iface in claimed.asReversed()) {
                if (!runCatching { conn.releaseInterface(iface) }.getOrDefault(false)) {
                    onReport("Release failed for interface ${iface.id}. Reconnect the DAC.")
                }
            }
            conn.close()
            onReport("USB connection closed. Check Android playback.")
        }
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
        sb.appendLine("  vendor 0x%04x product 0x%04x, class %d, ${d.interfaceCount} interfaces"
            .format(d.vendorId, d.productId, d.deviceClass))
        for (n in 0 until d.interfaceCount) {
            val i = d.getInterface(n)
            val role = when (i.interfaceSubclass) {
                1 -> "audio control"
                2 -> "audio streaming"
                3 -> "midi streaming"
                else -> "subclass ${i.interfaceSubclass}"
            }
            val proto = if (i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && i.interfaceSubclass == 1) {
                when (i.interfaceProtocol) { 0x00 -> " (UAC1)"; 0x20 -> " (UAC2)"; else -> "" }
            } else ""
            sb.appendLine("  iface ${i.id} alt ${i.alternateSetting}: class ${i.interfaceClass} $role$proto, " +
                "protocol 0x%02x, ${i.endpointCount} endpoints".format(i.interfaceProtocol))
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
                    when (ep.attributes and 0x0C) { 0x04 -> ", async"; 0x08 -> ", adaptive"; 0x0C -> ", sync"; else -> "" }
                } else ""
                sb.appendLine("      ep 0x%02x $dir $type$sync, maxPacket %d, interval %d"
                    .format(ep.address, ep.maxPacketSize, ep.interval))
            }
        }
        val conn = usb.openDevice(d)
        if (conn == null) {
            sb.appendLine("\nCould not open the device to read raw descriptors.")
        } else {
            val raw = conn.rawDescriptors
            sb.appendLine("\nRaw descriptors (${raw.size} bytes):")
            raw.toList().chunked(32).forEach { row ->
                sb.appendLine(row.joinToString("") { "%02x".format(it) })
            }
            try {
                sb.append(summary(raw, conn, d, takeover))
            } finally {
                conn.close()
            }
        }
        return sb.toString()
    }

    /** Dazzit's own (Rust) reading of the descriptors. */
    private fun summary(raw: ByteArray, conn: UsbDeviceConnection, d: UsbDevice, takeover: Boolean): String {
        val sb = StringBuilder("\nDazzit's reading of this DAC:\n")
        try {
            val info = parseUsbDescriptors(raw)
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
                val fb = a.feedbackEndpoint?.let { "0x%02x".format(it.toInt()) } ?: "none"
                sb.appendLine("  alt ${a.altSetting}: $kind ${a.bitResolution}-bit in ${a.subslotBytes}-byte slots, " +
                    "${a.channels} ch, $sync, max packet ${a.maxPacketSize}, feedback endpoint $fb")
            }
            sb.append(askRates(conn, info, d, takeover))
        } catch (e: Exception) {
            sb.appendLine("  could not parse: ${e.message}")
        }
        return sb.toString()
    }

    private class Reply(val code: Int, val data: ByteArray)

    /** Run one control request. `code` is what Android returned (negative = failed). */
    private fun transfer(conn: UsbDeviceConnection, r: UsbControlRequest): Reply {
        val buf = ByteArray(r.length.toInt())
        val n = conn.controlTransfer(
            r.requestType.toInt(), r.request.toInt(), r.value.toInt(), r.index.toInt(),
            buf, buf.size, 1000,
        )
        return Reply(n, buf.copyOf(maxOf(n, 0)))
    }

    private fun show(r: UsbControlRequest): String =
        "type 0x%02x req 0x%02x value 0x%04x index 0x%04x len %d".format(
            r.requestType.toInt(), r.request.toInt(), r.value.toInt(), r.index.toInt(), r.length.toInt(),
        )

    /**
     * Ask the DAC's clock which rates it supports and which it uses now.
     * Linux only allows these requests on an interface we have claimed, and
     * Android's own audio driver normally holds it. With takeover = true we
     * detach that driver (Android audio to the DAC stops) and give it back after.
     */
    private fun askRates(conn: UsbDeviceConnection, info: UsbDacInfo, d: UsbDevice, takeover: Boolean): String {
        val sb = StringBuilder("\nSample rates (questions to the DAC's clock, read-only):\n")
        var claimed: UsbInterface? = null
        try {
            if (takeover) {
                val iface = (0 until d.interfaceCount).map { d.getInterface(it) }
                    .firstOrNull { it.id == info.audioControlInterface.toInt() }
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

            val curReq = uac2GetCurrentRateRequest(info)
            val cur = transfer(conn, curReq)
            sb.appendLine("  asked current rate [${show(curReq)}] -> code ${cur.code}")
            if (cur.code >= 4) sb.appendLine("  current rate: ${uac2ParseCurrentRate(cur.data)} Hz")

            val headReq = uac2GetRateRangeRequest(info, 2u)
            val head = transfer(conn, headReq)
            sb.appendLine("  asked how many ranges [${show(headReq)}] -> code ${head.code}")
            if (head.code >= 2) {
                val total = uac2RangeResponseLength(head.data)
                val fullReq = uac2GetRateRangeRequest(info, total)
                val full = transfer(conn, fullReq)
                sb.appendLine("  asked all ranges [${show(fullReq)}] -> code ${full.code}")
                if (full.code >= total.toInt()) {
                    val ranges = uac2ParseRateRanges(full.data)
                    for (r in ranges) sb.appendLine("  range: ${r.minHz} to ${r.maxHz} Hz, step ${r.stepHz}")
                    sb.appendLine("  common rates allowed: ${standardRatesIn(ranges).joinToString()}")
                    sb.appendLine("  raw range answer: ${full.data.joinToString("") { "%02x".format(it) }}")
                }
            }
        } catch (e: Exception) {
            sb.appendLine("  could not read rates: ${e.message}")
        } finally {
            claimed?.let {
                sb.appendLine("  gave the interface back: ${conn.releaseInterface(it)}")
                sb.appendLine("  If sound to the DAC does not return, unplug and replug it.")
            }
        }
        return sb.toString()
    }
}
