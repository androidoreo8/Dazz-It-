package app.dazzit.player.stream

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** AOA handshake adapted from the owner's DACIt v6 UsbLink. Only an explicitly selected phone. */
object Bpa1UsbHost {
    fun isAccessory(device: UsbDevice): Boolean =
        device.vendorId == 0x18d1 && device.productId in 0x2d00..0x2d01

    // Call only after user selection/permission. Re-enumeration requires a fresh device and grant.
    fun enterAccessoryMode(manager: UsbManager, device: UsbDevice, dacIt: Boolean = false) {
        require(!isAccessory(device) && manager.hasPermission(device))
        val conn = manager.openDevice(device) ?: throw IOException("Cannot open selected phone")
        try {
            val version = ByteArray(2)
            require(conn.controlTransfer(0xc0, 51, 0, 0, version, 2, 1000) == 2 && version[0].toInt() in 1..2)
            val identity = if (dacIt) listOf("DapDac", "DAC", "Audio DAC", "1", "", "1")
                else listOf("Dazz It", "BPA1", "PCM sender", "1.0", "https://github.com/androidoreo8/Dazz-It-", "BPA1")
            identity.forEachIndexed { index, value ->
                    val bytes = (value + "\u0000").toByteArray()
                    check(conn.controlTransfer(0x40, 52, 0, index, bytes, bytes.size, 1000) == bytes.size)
                }
            check(conn.controlTransfer(0x40, 53, 0, 0, null, 0, 1000) == 0)
        } finally {
            conn.close()
        }
    }

    fun send(
        sender: Bpa1Sender,
        manager: UsbManager,
        device: UsbDevice,
        token: String,
        track: Bpa1Protocol.ControlMessage.TrackStart,
        nextPacket: (UInt) -> ByteArray?,
    ): Long = withAccessory(manager, device) { input, output ->
        sender.sendUsb(input, output, token, track, nextPacket)
    }

    fun withAccessory(
        manager: UsbManager,
        device: UsbDevice,
        commandOnly: Boolean = false,
        transfer: (InputStream, OutputStream) -> Long,
    ): Long {
        require(isAccessory(device) && manager.hasPermission(device))
        val iface = (0 until device.interfaceCount).map(device::getInterface).first {
            it.interfaceClass == 255 && it.interfaceSubclass == 255 && it.interfaceProtocol == 0
        }
        val bulk = (0 until iface.endpointCount).map(iface::getEndpoint).filter {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK
        }
        val rx = bulk.single { it.direction == UsbConstants.USB_DIR_IN }
        val tx = bulk.single { it.direction == UsbConstants.USB_DIR_OUT }
        val conn = manager.openDevice(device) ?: throw IOException("Cannot open AOA")
        try {
            check(conn.claimInterface(iface, false))
            val open = java.util.concurrent.atomic.AtomicBoolean(true)
            try {
                val input = object : InputStream() {
                    override fun read(): Int = ByteArray(1).let { read(it, 0, 1); it[0].toInt() and 255 }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (len == 0) return 0
                        // DACIt UsbLink polls through idle timeouts. Read a full endpoint buffer
                        // even when a parser asks for only a byte of the next command.
                        while (open.get()) {
                            val n = conn.bulkTransfer(rx, b, off, minOf(len, 16384), if (commandOnly) 250 else 8000)
                            if (n > 0) return n
                            if (!commandOnly || !manager.deviceList.containsKey(device.deviceName))
                                throw IOException("AOA disconnected")
                            Thread.sleep(4)
                        }
                        return -1
                    }
                }
                val output = object : OutputStream() {
                    override fun write(b: Int) = write(byteArrayOf(b.toByte()))
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        var pos = off
                        while (pos < off + len) {
                            val n = conn.bulkTransfer(tx, b, pos, minOf(off + len - pos, 16384), 5000)
                            if (n <= 0) throw IOException("AOA write failed")
                            pos += n
                        }
                    }
                }
                return transfer(if (commandOnly) input.buffered(16384) else input, output)
            } finally { open.set(false) }
        } finally {
            runCatching { conn.releaseInterface(iface) }
            conn.close()
        }
    }
}
