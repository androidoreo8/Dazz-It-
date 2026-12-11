package app.dazzit.player

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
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

/**
 * P1c-a: reads the USB audio device's descriptors. It only LOOKS at the
 * DAC (needs the usual "Allow Dazzit to access USB device" tap). It does
 * not take over the DAC, so normal Android audio keeps working.
 *
 * The raw descriptor bytes are printed so they can become test data for
 * the Rust UAC parser.
 */
class UsbProbe(private val ctx: Context, private val onReport: (String) -> Unit) {

    private val usb = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private val action = "app.dazzit.player.USB_PERMISSION"
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action != action) return
            val dev = deviceFrom(i)
            val granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            if (dev != null && granted) onReport(dump(dev)) else onReport("USB permission was denied.")
        }
    }

    @Suppress("DEPRECATION")
    private fun deviceFrom(i: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else i.getParcelableExtra(UsbManager.EXTRA_DEVICE)

    private fun isAudio(d: UsbDevice): Boolean =
        (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_AUDIO }

    fun start() {
        if (!registered) {
            val filter = IntentFilter(action)
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else ctx.registerReceiver(receiver, filter)
            registered = true
        }
        val dev = usb.deviceList.values.firstOrNull { isAudio(it) }
        if (dev == null) {
            onReport("No USB audio device found. Plug in the DAC and try again.\nUSB devices seen: ${usb.deviceList.keys}")
            return
        }
        if (usb.hasPermission(dev)) {
            onReport(dump(dev))
        } else {
            val pi = PendingIntent.getBroadcast(
                ctx, 0, Intent(action).setPackage(ctx.packageName), PendingIntent.FLAG_MUTABLE,
            )
            usb.requestPermission(dev, pi)
            onReport("Asking Android for permission to read ${dev.deviceName}. Tap Allow.")
        }
    }

    fun stop() {
        if (registered) {
            ctx.unregisterReceiver(receiver)
            registered = false
        }
    }

    private fun dump(d: UsbDevice): String {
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
                sb.append(summary(raw, conn))
            } finally {
                conn.close()
            }
        }
        return sb.toString()
    }

    /** Dazzit's own (Rust) reading of the descriptors. */
    private fun summary(raw: ByteArray, conn: UsbDeviceConnection): String {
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
            sb.append(askRates(conn, info))
        } catch (e: Exception) {
            sb.appendLine("  could not parse: ${e.message}")
        }
        return sb.toString()
    }

    /** Run one control request; returns the bytes read, or null on failure. */
    private fun transfer(conn: UsbDeviceConnection, r: UsbControlRequest): ByteArray? {
        val buf = ByteArray(r.length.toInt())
        val n = conn.controlTransfer(
            r.requestType.toInt(), r.request.toInt(), r.value.toInt(), r.index.toInt(),
            buf, buf.size, 1000,
        )
        return if (n < 0) null else buf.copyOf(n)
    }

    /** READ-ONLY questions to the DAC's clock: which rates, and which one now. */
    private fun askRates(conn: UsbDeviceConnection, info: UsbDacInfo): String {
        val sb = StringBuilder("\nSample rates (asked the DAC's clock, read-only):\n")
        try {
            val cur = transfer(conn, uac2GetCurrentRateRequest(info))
            if (cur == null) sb.appendLine("  current rate: request failed")
            else sb.appendLine("  current rate: ${uac2ParseCurrentRate(cur)} Hz")

            val head = transfer(conn, uac2GetRateRangeRequest(info, 2u))
            if (head == null) {
                sb.appendLine("  supported rates: request failed")
            } else {
                val total = uac2RangeResponseLength(head)
                val full = transfer(conn, uac2GetRateRangeRequest(info, total))
                if (full == null) {
                    sb.appendLine("  supported rates: full request failed")
                } else {
                    val ranges = uac2ParseRateRanges(full)
                    for (r in ranges) sb.appendLine("  range: ${r.minHz} to ${r.maxHz} Hz, step ${r.stepHz}")
                    sb.appendLine("  common rates allowed: ${standardRatesIn(ranges).joinToString()}")
                }
            }
        } catch (e: Exception) {
            sb.appendLine("  could not read rates: ${e.message}")
        }
        return sb.toString()
    }
}
