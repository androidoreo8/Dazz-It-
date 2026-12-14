package app.dazzit.player.hardware

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import uniffi.dazzit_core.DirectDsd
import uniffi.dazzit_core.openDirectDsd

/** The native worker must finish before Android releases its file descriptor. */
internal class DirectDsdOutput private constructor(
    val stream: DirectDsd,
    val lease: Lease,
) {
    class Lease(
        val deviceId: Int,
        val connection: UsbDeviceConnection,
        private val interfaces: List<UsbInterface>,
    ) : AutoCloseable {
        override fun close() = release(connection, interfaces)
    }

    fun finish(drain: Boolean): String {
        try {
            return stream.finish(drain)
        } finally {
            stream.close()
        }
    }

    companion object {
        fun open(context: Context, hz: Int, native: Boolean, dop: Boolean, approvedDac: Int?, held: Lease?): DirectDsdOutput {
            val lease = held ?: claim(context, approvedDac)
            try {
                val conn = lease.connection
                check(approvedDac == null || approvedDac == lease.deviceId) { "DAC changed. Retry playback." }
                val worker = openDirectDsd(conn.fileDescriptor, conn.rawDescriptors, hz.toUInt(), native, dop)
                return DirectDsdOutput(worker, lease)
            } catch (failure: Throwable) {
                lease.close()
                throw failure
            }
        }

        private fun release(conn: UsbDeviceConnection, claimed: List<UsbInterface>) {
            claimed.asReversed().forEach { runCatching { conn.releaseInterface(it) } }
            conn.close()
        }

        private fun claim(context: Context, approvedDac: Int?): Lease {
            val manager = context.getSystemService(UsbManager::class.java) ?: error("USB host unavailable.")
            val device = manager.deviceList.values.singleOrNull { d ->
                (0 until d.interfaceCount).any {
                    val i = d.getInterface(it)
                    i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && i.interfaceSubclass == 2
                }
            } ?: error("Connect one USB DAC.")
            check(approvedDac == null || device.deviceId == approvedDac) { "DAC changed. Retry playback." }
            check(manager.hasPermission(device)) { "Grant USB access." }
            val conn = manager.openDevice(device) ?: error("Cannot open DAC.")
            val claimed = mutableListOf<UsbInterface>()
            var opened = false
            try {
                val raw = conn.rawDescriptors
                val info = app.dazzit.player.core.usb.UsbDescriptors.parse(raw)
                val ids = info.altSettings.map { it.interfaceNumber }.toSet() + info.audioControlInterface
                for (id in ids) {
                    val iface = (0 until device.interfaceCount).map { device.getInterface(it) }
                        .firstOrNull { it.id == id } ?: error("Missing USB interface $id.")
                    check(conn.claimInterface(iface, true)) { "USB interface $id is busy." }
                    claimed.add(iface)
                }
                opened = true
                return Lease(device.deviceId, conn, claimed)
            } finally {
                if (!opened) release(conn, claimed)
            }
        }
    }
}
