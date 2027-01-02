package app.dazzit.player.stream.dacit

// Adapted from the owner’s DACIt v6 (androidoreo8/DACIt, fc05b16).

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.dazzit.player.stream.Bpa1Sender
import app.dazzit.player.stream.Bpa1UsbHost
import java.io.*
import java.util.UUID
import java.net.*

data class DacItOptions(
    val link: DacLink,
    val address: String,
    val device: UsbDevice? = null,
    val queue: Boolean = true,
    val enhanced: Boolean = true,
    val exclusive: Boolean = false,
    val pc: Boolean = false,
    val room: String? = null,
    val password: String = "",
    val approve: Boolean = false,
    val lightGuest: Boolean = false,
    val muteHost: Boolean = false,
    val guestControl: Boolean = false,
    val preferences: LinkPreferences = LinkPreferences(),
) {
    val session get() = !pc && enhanced && link != DacLink.UDP
    val network get() = link == DacLink.TCP || link == DacLink.UDP
}

@SuppressLint("MissingPermission")
internal object DacItPlatform {
    private fun bluetooth(context: Context) =
        requireNotNull(context.getSystemService(BluetoothManager::class.java)?.adapter) { "Bluetooth unavailable" }

    fun paired(context: Context) = bluetooth(context).bondedDevices.associate { it.address to (it.name ?: it.address) }

    fun send(context: Context, options: DacItOptions, sender: Bpa1Sender, tx: DacItSender, item: Bpa1Sender.Item?): Long =
        when (options.link) {
            DacLink.USB -> Bpa1UsbHost.withAccessory(
                requireNotNull(context.getSystemService(UsbManager::class.java)), requireNotNull(options.device), true,
            ) { input, output -> if (options.session) tx.session(listOf(input to output), item, false) else tx.framed(input, output, requireNotNull(item)) }
            DacLink.BLUETOOTH -> {
                require(options.address in paired(context))
                val device = bluetooth(context).getRemoteDevice(options.address)
                val socket = sender.trackLink(device.createRfcommSocketToServiceRecord(UUID.fromString(SPP_ID)))
                socket.connect()
                if (options.session) tx.session(listOf(socket.inputStream to socket.outputStream), item, true)
                else tx.framed(socket.inputStream, socket.outputStream, requireNotNull(item))
            }
            else -> if (options.room != null) tx.session(emptyList(), item, false, paced = true) else if (options.session) tx.sessionLan(options.address, item) else tx.lan(options.address, options.link == DacLink.UDP, item)
        }

    fun receive(context: Context, options: DacItOptions, rx: DacItReceiver) {
        when (options.link) {
            DacLink.USB -> {
                val usb = requireNotNull(context.getSystemService(UsbManager::class.java))
                val accessory = requireNotNull(usb.accessoryList?.singleOrNull()) { "Attach one sender" }
                require(usb.hasPermission(accessory)) { "Allow USB access" }
                val fd = rx.own(requireNotNull(usb.openAccessory(accessory)))
                rx.framed(AccessoryInput(FileInputStream(fd.fileDescriptor)), FileOutputStream(fd.fileDescriptor), "USB")
            }
            DacLink.BLUETOOTH -> {
                require(options.address in paired(context))
                val server = rx.own(bluetooth(context).listenUsingRfcommWithServiceRecord("DACIt", UUID.fromString(SPP_ID)))
                while (true) {
                    val socket = server.accept()
                    if (socket.remoteDevice.address != options.address) {
                        socket.close()
                        continue
                    }
                    rx.own(socket)
                    rx.framed(socket.inputStream, socket.outputStream, "Bluetooth")
                    return
                }
            }
            else -> if (options.room != null) rx.joinRoom(options) else if (options.session) rx.quick(android.os.Build.MODEL) else rx.lan(options.address, options.link == DacLink.UDP, options.pc)
        }
    }

    fun localAddresses() = NetworkInterface.getNetworkInterfaces().toList()
        .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
        .filter { it.isSiteLocalAddress }.mapNotNull { it.hostAddress }

    fun discover(): Map<String, String> = DatagramSocket().use { socket ->
        socket.broadcast = true
        socket.soTimeout = 200
        val query = "DAPDAC?".toByteArray()
        socket.send(DatagramPacket(query, query.size, InetAddress.getByName("255.255.255.255"), DISCO_PORT))
        val result = mutableMapOf<String, String>()
        val until = System.nanoTime() + 1_200_000_000L
        while (System.nanoTime() < until && result.size < 32) {
            val packet = DatagramPacket(ByteArray(2048), 2048)
            try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
            val reply = String(packet.data, 0, packet.length)
            if (reply.startsWith("DAPDAC!") && packet.address.isSiteLocalAddress) {
                result[packet.address.hostAddress ?: continue] = reply.drop(7).substringBefore('|').take(48)
            }
        }
        result
    }
}

private val LAN_INTERFACE_PREFIXES = listOf(
    "wlan", "ap", "swlan", "softap", "p2p", "eth", "en", "rndis", "usb", "ncm", "bt-pan",
)

internal fun isLocalLanInterface(name: String): Boolean =
    LAN_INTERFACE_PREFIXES.any { name.startsWith(it, ignoreCase = true) }

internal fun selectListenAddress(
    primary: Inet4Address?,
    lanAddresses: Iterable<Pair<String, Inet4Address>>,
): Inet4Address? {
    if (primary == null || !primary.isSiteLocalAddress) return null
    val hasOtherLan = lanAddresses.any { (name, addr) ->
        isLocalLanInterface(name) && addr.isSiteLocalAddress && addr != primary
    }
    return if (hasOtherLan) null else primary
}

internal fun listenBindAddress(context: Context?): Inet4Address? {
    val ctx = context ?: return null
    return runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return@runCatching null
        @Suppress("DEPRECATION")
        val networks = listOfNotNull(cm.activeNetwork) + cm.allNetworks
        val primary = networks.distinct().firstNotNullOfOrNull { network ->
            val caps = cm.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
            val local = !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
            if (!local) return@firstNotNullOfOrNull null
            cm.getLinkProperties(network)?.linkAddresses
                ?.map { it.address }
                ?.filterIsInstance<Inet4Address>()
                ?.firstOrNull { it.isSiteLocalAddress }
        } ?: return@runCatching null
        val lanAddresses = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni ->
                val name = ni.name ?: return@flatMap emptyList()
                ni.inetAddresses.toList().filterIsInstance<Inet4Address>().map { name to it }
            }
        selectListenAddress(primary, lanAddresses)
    }.getOrNull()
}

// DACIt v6 AccStream (owner-provided). AOA can discard the unread part of
// a transfer. Never pass the parser's single-byte or 64 KiB reads to the fd.
internal class AccessoryInput(private val source: InputStream) : InputStream() {
    private val packet = ByteArray(16384)
    private var cursor = 0
    private var end = 0
    private fun ready(): Boolean {
        if (cursor < end) return true
        cursor = 0
        end = source.read(packet, 0, packet.size)
        return end > 0
    }
    override fun read() = if (ready()) packet[cursor++].toInt() and 255 else -1
    override fun read(bytes: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!ready()) return -1
        val n = minOf(len, end - cursor)
        packet.copyInto(bytes, off, cursor, cursor + n)
        cursor += n
        return n
    }
    override fun available() = (end - cursor).coerceAtLeast(0)
    override fun close() = source.close()
}
