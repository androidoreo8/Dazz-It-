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
    private val connection: UsbDeviceConnection,
    private val interfaces: List<UsbInterface>,
) {
    fun finish(drain: Boolean): String {
        try {
            return stream.finish(drain)
        } finally {
            try {
                stream.close()
            } finally {
                release(connection, interfaces)
            }
        }
    }

    companion object {
        private fun release(conn: UsbDeviceConnection, claimed: List<UsbInterface>) {
            claimed.asReversed().forEach { runCatching { conn.releaseInterface(it) } }
            conn.close()
        }

        fun open(context: Context, hz: Int, native: Boolean, dop: Boolean): DirectDsdOutput? {
            val manager = context.getSystemService(UsbManager::class.java) ?: return null
            val device = manager.deviceList.values.singleOrNull { d ->
                (0 until d.interfaceCount).any {
                    val i = d.getInterface(it)
                    i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && i.interfaceSubclass == 2
                }
            } ?: return null
            if (!manager.hasPermission(device)) return null
            val conn = manager.openDevice(device) ?: return null
            val claimed = mutableListOf<UsbInterface>()
            var opened = false
            try {
                val raw = conn.rawDescriptors
                val info = app.dazzit.player.core.usb.UsbDescriptors.parse(raw)
                val ids = info.altSettings.map { it.interfaceNumber }.toSet() + info.audioControlInterface
                for (id in ids) {
                    val iface = (0 until device.interfaceCount).map { device.getInterface(it) }
                        .firstOrNull { it.id == id } ?: return null
                    if (!conn.claimInterface(iface, true)) return null
                    claimed.add(iface)
                }
                val worker = openDirectDsd(conn.fileDescriptor, raw, hz.toUInt(), native, dop)
                opened = true
                return DirectDsdOutput(worker, conn, claimed)
            } finally {
                if (!opened) release(conn, claimed)
            }
        }
    }
}
