package app.dazzit.player.stream.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL

/** Finds renderers with SSDP on the Wi-Fi or Ethernet network. Blocking. */
internal object RendererDiscovery {
    /** The phone's IPv4 address on Wi-Fi or Ethernet, never mobile data or a VPN. */
    fun lanAddress(context: Context): Inet4Address? = runCatching {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching null
        @Suppress("DEPRECATION")
        val networks = listOfNotNull(manager.activeNetwork) + manager.allNetworks
        networks.firstNotNullOfOrNull { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
            val local = !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
            if (!local) return@firstNotNullOfOrNull null
            manager.getLinkProperties(network)?.linkAddresses
                ?.map { it.address }
                ?.filterIsInstance<Inet4Address>()
                ?.firstOrNull { !it.isLoopbackAddress }
        }
    }.getOrNull()

    fun discover(context: Context, timeoutMs: Int = 3_000, active: () -> Boolean = { true }): List<MediaRenderer> {
        val local = lanAddress(context) ?: return emptyList()
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = runCatching {
            wifi?.createMulticastLock("dazzit_cast")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
        val locations = linkedMapOf<String, InetAddress>()
        try {
            runCatching { search(local, timeoutMs, locations, active) }
        } finally {
            runCatching { lock?.release() }
        }
        return locations.entries.take(24)
            .mapNotNull { (location, address) ->
                if (!active()) return emptyList()
                runCatching {
                    val url = URL(location)
                    val reply = LanHttp.get(url, 3_000)
                    if (reply.status != 200) null else UpnpProtocol.parseDescription(reply.body, url)?.copy(address = address)
                }.getOrNull()
            }
            .distinctBy { it.udn }
            .sortedBy { it.name.lowercase() }
    }

    private fun search(local: Inet4Address, timeoutMs: Int, locations: MutableMap<String, InetAddress>, active: () -> Boolean) {
        MulticastSocket(null).use { socket ->
            socket.bind(InetSocketAddress(local, 0))
            runCatching { NetworkInterface.getByInetAddress(local)?.let { socket.networkInterface = it } }
            socket.timeToLive = 2
            socket.soTimeout = 300
            val group = InetAddress.getByName(UpnpProtocol.SSDP_ADDRESS)
            val targets = listOf(UpnpProtocol.RENDERER_DEVICE, "${UpnpProtocol.TRANSPORT_PREFIX}1")
            // UDP may be lost, so ask twice.
            repeat(2) {
                targets.forEach { target ->
                    if (!active()) return
                    val bytes = UpnpProtocol.searchRequest(target).toByteArray(Charsets.US_ASCII)
                    socket.send(DatagramPacket(bytes, bytes.size, group, UpnpProtocol.SSDP_PORT))
                }
            }
            val buffer = ByteArray(4096)
            val deadline = System.nanoTime() + timeoutMs * 1_000_000L
            while (active() && System.nanoTime() < deadline && locations.size < 48) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val location = UpnpProtocol.ssdpLocation(String(buffer, 0, packet.length, Charsets.UTF_8))
                    ?: continue
                // Only follow a description hosted by the device that answered.
                val host = runCatching { InetAddress.getByName(URL(location).host) }.getOrNull()
                if (host == packet.address) locations[location] = packet.address
            }
        }
    }
}
