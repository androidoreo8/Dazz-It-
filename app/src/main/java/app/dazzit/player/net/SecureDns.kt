package app.dazzit.player.net

import android.content.Context
import android.os.Looper
import app.dazzit.player.core.DnsOverHttpsConfig
import app.dazzit.player.core.DnsOverHttpsPreset
import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * The one resolver every OkHttp client in the app uses. With Secure DNS off (the default)
 * it is exactly the system resolver.
 */
object SecureDns : Dns {
    private const val PREFS = "secure_dns"
    private const val TEST_HOST = "example.com"

    @Volatile
    var config: DnsOverHttpsConfig = DnsOverHttpsConfig()
        private set

    /** Told about resolver failures, at most twice a minute. */
    @Volatile
    var failureListener: ((String) -> Unit)? = null

    @Volatile
    private var lastReportMs = -60_000L

    private val resolver = SecureDnsResolver(
        config = { config },
        system = { Dns.SYSTEM.lookup(it) },
        transportFactory = { endpoint, bootstrap -> okHttpDohTransport(endpoint, bootstrap) },
        onFailure = ::report,
    )

    override fun lookup(hostname: String): List<InetAddress> {
        if (appliesTo(hostname) && onMainThread()) {
            throw UnknownHostException("DNS is not allowed on the main thread")
        }
        return resolver.lookup(hostname)
    }

    /** True when this name must go through the encrypted resolver. */
    fun appliesTo(host: String): Boolean = config.enabled && !LanHosts.usesSystemDns(host)

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        apply(
            DnsOverHttpsConfig(
                enabled = prefs.getBoolean("enabled", false),
                preset = DnsOverHttpsPreset.entries.firstOrNull { it.name == prefs.getString("preset", null) }
                    ?: DnsOverHttpsPreset.CLOUDFLARE,
                customUrl = prefs.getString("custom_url", "").orEmpty(),
                customBootstrap = prefs.getString("custom_bootstrap", "").orEmpty(),
            ),
        )
    }

    fun save(context: Context, next: DnsOverHttpsConfig) {
        apply(next)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", next.enabled)
            .putString("preset", next.preset.name)
            .putString("custom_url", next.customUrl)
            .putString("custom_bootstrap", next.customBootstrap)
            .apply()
    }

    fun apply(next: DnsOverHttpsConfig) {
        config = next
        resolver.clear()
    }

    /** Looks one name up through the chosen server, whether or not the switch is on. Blocking. */
    fun test(candidate: DnsOverHttpsConfig): Result<String> = runCatching {
        val probe = SecureDnsResolver(
            config = { candidate.copy(enabled = true) },
            system = { Dns.SYSTEM.lookup(it) },
            transportFactory = { endpoint, bootstrap -> okHttpDohTransport(endpoint, bootstrap) },
        )
        val started = System.nanoTime()
        probe.lookup(TEST_HOST)
        "Working · ${(System.nanoTime() - started) / 1_000_000} ms"
    }

    private fun report(message: String) {
        val now = System.nanoTime() / 1_000_000L
        if (now - lastReportMs < 30_000L) return
        lastReportMs = now
        failureListener?.invoke(message)
    }

    private fun onMainThread(): Boolean =
        runCatching { Looper.myLooper() != null && Looper.myLooper() == Looper.getMainLooper() }.getOrDefault(false)
}
