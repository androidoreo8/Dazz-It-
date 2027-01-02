package app.dazzit.player.stream.dacit.pair

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import java.io.Closeable
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val SERVICE = "_dazzproof._tcp."
private const val PORT = 17349

/** Android network-scoped DNS-SD. Advertisements are routing hints only. */
internal class WifiProof(private val profile: PairProfile, peer: String) : Closeable {
    private val attempt = PairAttempt(profile.identity.pin, peer, profile.peer, SystemClock::elapsedRealtime)
    private val resources = mutableListOf<Closeable>()
    @Volatile private var verified = false

    @Synchronized private fun <T : Closeable> own(resource: T): T {
        try {
            attempt.checkLive()
            resources.add(resource)
            return resource
        } catch (e: Exception) {
            resource.close()
            throw e
        }
    }

    @Synchronized override fun close() {
        attempt.cancel()
        resources.asReversed().forEach { runCatching { it.close() } }
        resources.clear()
    }

    fun verifiedProfile(): PairProfile {
        attempt.checkLive()
        check(verified)
        return profile.copy(peer = attempt.verifiedPin())
    }

    @RequiresApi(33)
    suspend fun verify(context: Context, host: Boolean) = withContext(Dispatchers.IO) {
        val cm = requireNotNull(context.getSystemService(ConnectivityManager::class.java))
        val nsd = requireNotNull(context.getSystemService(NsdManager::class.java))
        val wifi = requireNotNull(cm.activeNetwork)
        fun localAddress(): InetAddress {
            check(cm.activeNetwork == wifi)
            val caps = requireNotNull(cm.getNetworkCapabilities(wifi))
            check(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))
            return requireNotNull(cm.getLinkProperties(wifi)).linkAddresses.map { it.address }
                .single { it is Inet4Address && it.isSiteLocalAddress }
        }
        val local = localAddress()
        val socket = if (host) {
            val server = own(ServerSocket())
            server.soTimeout = 45000
            server.bind(InetSocketAddress(local, PORT), 1)
            advertise(nsd, wifi)
            own(server.accept()).also { server.close() }
        } else {
            val address = discover(nsd, wifi, context)
            check(address != local && address is Inet4Address && address.isSiteLocalAddress)
            check(localAddress() == local)
            own(wifi.socketFactory.createSocket()).apply {
                bind(InetSocketAddress(local, 0))
                connect(InetSocketAddress(address, PORT), 5000)
            }
        }
        socket.use {
            check(it.inetAddress is Inet4Address && it.inetAddress.isSiteLocalAddress &&
                it.inetAddress != local && it.localAddress == local && localAddress() == local)
            attempt.verify(profile.identity, it, host)
            check(localAddress() == local)
            verified = true
        }
    }

    @RequiresApi(33)
    private suspend fun advertise(nsd: NsdManager, wifi: Network) {
        val ready = CompletableDeferred<Boolean>()
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { ready.complete(false) }
            override fun onServiceRegistered(info: NsdServiceInfo) { ready.complete(true) }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        val info = NsdServiceInfo().apply {
            serviceName = "Dazz Pair"
            serviceType = SERVICE
            port = PORT
            network = wifi
        }
        synchronized(this) {
            attempt.checkLive()
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            own(Closeable { nsd.unregisterService(listener) })
        }
        check(withTimeout(5000) { ready.await() })
    }

    @RequiresApi(33)
    @Suppress("DEPRECATION")
    private suspend fun discover(nsd: NsdManager, wifi: Network, context: Context): InetAddress {
        val found = CompletableDeferred<NsdServiceInfo?>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { found.complete(null) }
            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.network == wifi && info.serviceType.trim('.') == SERVICE.trim('.')) found.complete(info)
            }
        }
        synchronized(this) {
            attempt.checkLive()
            nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, wifi, context.mainExecutor, listener)
            own(Closeable { nsd.stopServiceDiscovery(listener) })
        }
        val target = requireNotNull(withTimeout(30000) { found.await() })
        val resolved = CompletableDeferred<InetAddress?>()
        attempt.checkLive()
        nsd.resolveService(target, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, error: Int) { resolved.complete(null) }
            override fun onServiceResolved(info: NsdServiceInfo) {
                val address = when {
                    info.network != wifi || info.port != PORT -> null
                    Build.VERSION.SDK_INT >= 34 -> info.hostAddresses.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
                    else -> info.host
                }
                resolved.complete(address)
            }
        })
        return requireNotNull(withTimeout(5000) { resolved.await() })
    }
}
