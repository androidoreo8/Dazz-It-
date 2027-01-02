package app.dazzit.player.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.net.Inet4Address
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import uniffi.dazzit_core.ProfileLink
import uniffi.dazzit_core.syncConnect
import uniffi.dazzit_core.syncListen

private const val SERVICE = "_dazzit-sync._tcp."

/** Like DACIt's WifiProof, discovery supplies a route only. No name or address grants trust. */
private class Discovery(private val context: Context, private val allowEthernet: Boolean) {
    private val cm = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
    private fun onLocalNetwork(network: android.net.Network): Boolean {
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            (allowEthernet && caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) &&
            cm.getLinkProperties(network)?.linkAddresses.orEmpty().any {
                it.address is Inet4Address && it.address.isSiteLocalAddress
            }
    }

    fun problem(): SyncProblem = if (cm.activeNetwork?.let(cm::getNetworkCapabilities)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) {
        SyncProblem("Turn off your VPN to sync.")
    } else SyncProblem(if (allowEthernet) "Use the same network on both devices." else "Put both devices on the same Wi-Fi.")

    // Recheck this short-lived snapshot before opening and using the socket.
    @Suppress("DEPRECATION")
    private val wifi = cm.activeNetwork?.takeIf(::onLocalNetwork)
        ?: cm.allNetworks.firstOrNull(::onLocalNetwork) ?: throw problem()
    private val nsd = checkNotNull(context.getSystemService(NsdManager::class.java))
    private val lock = if (cm.getNetworkCapabilities(wifi)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
        checkNotNull(context.applicationContext.getSystemService(WifiManager::class.java))
            .createMulticastLock("dazzit_profile_mdns").apply { setReferenceCounted(false) }
    } else null

    fun address(): String {
        if (!onLocalNetwork(wifi)) throw problem()
        val links = checkNotNull(cm.getLinkProperties(wifi)).linkAddresses
        return checkNotNull(links.map { it.address }.first { it is Inet4Address && it.isSiteLocalAddress }.hostAddress)
    }

    suspend fun advertise(port: Int, use: suspend () -> Unit) {
        val ready = CompletableDeferred<Boolean>()
        val listener = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { ready.complete(false) }
            override fun onServiceRegistered(info: NsdServiceInfo) { ready.complete(true) }
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        val info = NsdServiceInfo().apply {
            serviceName = "Profile"
            serviceType = SERVICE
            this.port = port
            if (Build.VERSION.SDK_INT >= 33) network = wifi
        }
        lock?.acquire()
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            try {
                check(withTimeout(5000) { ready.await() })
                use()
            } finally {
                runCatching { nsd.unregisterService(listener) }
            }
        } finally {
            lock?.release()
        }
    }

    @Suppress("DEPRECATION")
    suspend fun discover(): Pair<String, UShort> {
        val found = CompletableDeferred<NsdServiceInfo?>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) { found.complete(null) }
            override fun onServiceFound(info: NsdServiceInfo) {
                if (Build.VERSION.SDK_INT >= 33 && info.network != wifi) return
                if (info.serviceType.trim('.') == SERVICE.trim('.')) found.complete(info)
            }
        }
        lock?.acquire()
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, wifi, context.mainExecutor, listener)
            } else {
                nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, listener)
            }
            val target = try {
                checkNotNull(withTimeout(30000) { found.await() })
            } finally {
                runCatching { nsd.stopServiceDiscovery(listener) }
            }
            val resolved = CompletableDeferred<NsdServiceInfo?>()
            nsd.resolveService(target, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) { resolved.complete(null) }
                override fun onServiceResolved(info: NsdServiceInfo) { resolved.complete(info) }
            })
            val info = checkNotNull(withTimeout(5000) { resolved.await() })
            if (Build.VERSION.SDK_INT >= 33) check(info.network == wifi)
            check(info.port in 1..65535)
            val host = if (Build.VERSION.SDK_INT >= 34) {
                info.hostAddresses.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            } else info.host
            check(host is Inet4Address && host.isSiteLocalAddress)
            return checkNotNull(host.hostAddress) to info.port.toUShort()
        } finally {
            lock?.release()
        }
    }
}

/** Native calls are blocking. Cancellation must reach Rust before waiting for the IO job. */
private suspend fun <T> ProfileLink.io(action: () -> T): T = coroutineScope {
    suspendCancellableCoroutine { result ->
        result.invokeOnCancellation { this@io.cancel() }
        launch(Dispatchers.IO) { result.resumeWith(runCatching(action)) }
    }
}

internal class ProfileWifi(context: Context, private val lifecycle: Lifecycle, private val allowEthernet: Boolean = false) {
    private val app = context.applicationContext

    suspend fun pair(
        host: Boolean,
        scanned: String?,
        showQr: (String?) -> Unit,
        approve: suspend (String) -> Boolean,
    ): ByteArray? {
        require(host == (scanned == null))
        return session(host, null, scanned, showQr) { link, comparison ->
            if (!approve(comparison)) return@session null
            val pin = checkNotNull(link.io { link.confirm() })
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                ProfileKeys.remember(app, pin)
            }
            pin
        }
    }

    /** Returns the validated remote journal for review. The connection is closed by then. */
    suspend fun exchange(peer: ByteArray, profile: String): String {
        val pin = peer.copyOf()
        val host = withContext(Dispatchers.IO) { ProfileKeys.hosts(app, pin) }
        return session(host, pin, null, {}) { link, _ -> checkNotNull(link.io { link.exchange(profile) }) }
    }

    private suspend fun <T> session(
        host: Boolean,
        pin: ByteArray?,
        scanned: String?,
        showQr: (String?) -> Unit,
        use: suspend (ProfileLink, String) -> T,
    ): T = withContext(Dispatchers.Main.immediate) {
        check(lifecycle.currentState == Lifecycle.State.RESUMED)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_DESTROY) {
                this@withContext.cancel()
            }
        }
        val discovery = Discovery(app, allowEthernet)
        lifecycle.addObserver(observer)
        var active: ProfileLink? = null
        try {
            withTimeout(120000) {
                val local = discovery.address()
                val target = if (host) null else try {
                    discovery.discover()
                } catch (_: IllegalStateException) {
                    throw discovery.problem()
                }
                check(local == discovery.address())
                val link = withContext(Dispatchers.IO) {
                    ProfileKeys.open(app, pin) { identity ->
                        checkNotNull(
                            if (target == null) syncListen(identity, local, pin)
                            else syncConnect(identity, local, target.first, target.second, pin, scanned)
                        ).also { active = it }
                    }
                }
                suspend fun authenticate(): String {
                    check(local == discovery.address())
                    return link.io { link.authenticate() } ?: throw discovery.problem()
                }
                val comparison = if (host) {
                    var code: String? = null
                    discovery.advertise(link.port().toInt()) {
                        if (pin == null) showQr(checkNotNull(link.invitation()))
                        code = authenticate()
                    }
                    showQr(null)
                    checkNotNull(code)
                } else authenticate()
                check(local == discovery.address())
                use(link, comparison)
            }
        } catch (_: TimeoutCancellationException) {
            throw discovery.problem()
        } finally {
            lifecycle.removeObserver(observer)
            active?.let { it.cancel(); it.close() }
            showQr(null)
        }
    }
}
