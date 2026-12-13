package app.dazzit.player.hardware

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Process
import android.util.Log
import uniffi.dazzit_core.parseUsbDescriptors

/** Process-local explicit opt-in. Permission alone never selects a music route. */
internal object DirectUsb {
    private var application: Context? = null
    @Volatile var selected: Request? = null
        private set

    data class Request(val name: String, val id: Int)

    fun attach(context: Context) {
        application = context.applicationContext
    }

    private fun matches(device: UsbDevice) =
        device.vendorId == 0x3302 && device.productId == 0x4325

    fun clear() { selected = null }

    fun request(): String? {
        val app = application ?: return null
        val usb = app.getSystemService(UsbManager::class.java) ?: return null
        val devices = usb.deviceList.values.filter(::matches)
        if (devices.isEmpty()) return null
        val device = devices.singleOrNull() ?: return "Connect only one TP65."
        val allowed = usb.hasPermission(device)
        if (!allowed) {
            // No broadcast can authorize playback. Recheck permission on every open.
            val result = PendingIntent.getBroadcast(app, device.deviceId,
                Intent(app.packageName + ".DIRECT_USB").setPackage(app.packageName),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            usb.requestPermission(device, result)
        }
        selected = Request(device.deviceName, device.deviceId)
        return (if (allowed) "" else "Allow USB access first. ") +
            "Direct TP65 on next play at source rate. Lower DAC volume first. " +
            "App gain and DSP still apply. Clear to return to Android."
    }

    fun play(context: Context, request: Request, stream: (Int, ByteArray) -> String) {
        val usb = checkNotNull(context.getSystemService(UsbManager::class.java))
        val device = usb.deviceList[request.name]
        check(device != null && matches(device) && device.deviceId == request.id) {
            "TP65 disconnected. Reconnect and request again or clear the request."
        }
        check(usb.hasPermission(device)) { "Allow USB access in USB DAC Probe first." }
        val connection = checkNotNull(usb.openDevice(device)) { "Cannot open TP65." }
        val claimed = mutableListOf<UsbInterface>()
        val tid = Process.myTid()
        val priority = Process.getThreadPriority(tid)
        try {
            val raw = connection.rawDescriptors
            val info = parseUsbDescriptors(raw)
            val output = info.altSettings.filter { it.isPcm && it.channels.toInt() == 2 &&
                it.endpointAddress.toInt() == 7 && it.feedbackEndpoint?.toInt() == 0x83 }
                .map { it.interfaceNumber.toInt() }.distinct().singleOrNull()
            check(output != null && info.uacVersion.toInt() == 2) { "Unexpected TP65 endpoints." }
            val interfaces = (0 until device.interfaceCount).map(device::getInterface)
            val wanted = listOf(info.audioControlInterface.toInt(), output).map { id ->
                checkNotNull(interfaces.firstOrNull { it.id == id && it.alternateSetting == 0 }) {
                    "Missing TP65 interface $id."
                }
            }
            for (iface in wanted) {
                check(connection.claimInterface(iface, true)) { "Cannot claim USB interface ${iface.id}." }
                claimed.add(iface)
            }
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            Log.d("DazzRust", "TP65 claimed, starting direct stream")
            Log.d("DazzRust", stream(connection.fileDescriptor, raw))
        } finally {
            runCatching { Process.setThreadPriority(priority) }
            val released = claimed.asReversed().map { iface ->
                runCatching { connection.releaseInterface(iface) }.getOrDefault(false)
            }
            connection.close()
            check(false !in released) { "USB release failed. Reconnect the DAC." }
            Log.d("DazzRust", "USB connection closed")
        }
    }
}
