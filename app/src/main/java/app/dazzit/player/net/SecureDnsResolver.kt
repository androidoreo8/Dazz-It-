package app.dazzit.player.net

import app.dazzit.player.core.DnsOverHttpsConfig
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Secure DNS could not answer. There is deliberately no fallback to normal DNS. */
class SecureDnsException(message: String) : UnknownHostException(message)

internal fun interface DohTransport {
    @Throws(IOException::class)
    fun exchange(query: ByteArray): ByteArray
}

/** Chooses normal or encrypted DNS per name and caches encrypted answers by their TTL. */
internal class SecureDnsResolver(
    private val config: () -> DnsOverHttpsConfig,
    private val system: (String) -> List<InetAddress>,
    private val transportFactory: (endpoint: String, bootstrap: List<String>) -> DohTransport,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val onFailure: (String) -> Unit = {},
) : Dns {
    private class Cached(val addresses: List<InetAddress>, val expiresAtMs: Long)
    private class Route(val endpoint: String, val bootstrap: List<String>, val transport: DohTransport)

    private val cache = ConcurrentHashMap<String, Cached>()
    private var route: Route? = null

    private val pool by lazy {
        Executors.newCachedThreadPool { task -> Thread(task, "Secure DNS").apply { isDaemon = true } }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val current = config()
        if (!current.enabled || LanHosts.usesSystemDns(hostname)) return system(hostname)
        val endpoint = current.resolvedEndpointOrNull()
            ?: fail("Secure DNS server address is not valid. Check Settings › Streaming.")
        val transport = transportFor(endpoint, current.bootstrapIps())
        val name = hostname.trimEnd('.').lowercase(Locale.US)
        cache[name]?.let { if (it.expiresAtMs > clockMs()) return it.addresses }

        val v6Pending = pool.submit(Callable { ask(transport, name, DnsWire.TYPE_AAAA) })
        val v4 = runCatching { ask(transport, name, DnsWire.TYPE_A) }
        val v6 = runCatching { v6Pending.get(10, TimeUnit.SECONDS) }
        val answers = listOfNotNull(v4.getOrNull(), v6.getOrNull())
        val addresses = answers.flatMap { it.addresses }
        val partial = answers.size < 2
        if (addresses.isEmpty()) {
            if (partial) {
                val reason = (v4.exceptionOrNull() ?: v6.exceptionOrNull())?.message.orEmpty()
                fail(
                    "Secure DNS failed${if (reason.isBlank()) "" else " ($reason)"}. " +
                        "Turn it off in Settings › Streaming to use normal DNS.",
                )
            }
            throw UnknownHostException("Secure DNS: no address for $name")
        }
        val ttlSeconds = answers.filter { it.addresses.isNotEmpty() }
            .mapNotNull { it.minTtlSeconds }
            .minOrNull() ?: MIN_TTL_SECONDS
        val lifetime = if (partial) MIN_TTL_SECONDS else ttlSeconds.coerceIn(MIN_TTL_SECONDS, MAX_TTL_SECONDS)
        if (cache.size >= MAX_ENTRIES) cache.clear()
        cache[name] = Cached(addresses, clockMs() + lifetime * 1000L)
        return addresses
    }

    @Synchronized
    fun clear() {
        route = null
        cache.clear()
    }

    @Synchronized
    private fun transportFor(endpoint: String, bootstrap: List<String>): DohTransport {
        route?.let { if (it.endpoint == endpoint && it.bootstrap == bootstrap) return it.transport }
        cache.clear()
        val created = transportFactory(endpoint, bootstrap)
        route = Route(endpoint, bootstrap, created)
        return created
    }

    private fun ask(transport: DohTransport, name: String, type: Int): DnsWire.Answer {
        val answer = DnsWire.parse(transport.exchange(DnsWire.query(name, type)), type)
        if (answer.rcode != DnsWire.RCODE_OK && answer.rcode != DnsWire.RCODE_NXDOMAIN) {
            throw IOException("server error ${answer.rcode}")
        }
        return answer
    }

    private fun fail(message: String): Nothing {
        onFailure(message)
        throw SecureDnsException(message)
    }

    companion object {
        const val MIN_TTL_SECONDS = 30L
        const val MAX_TTL_SECONDS = 3600L
        private const val MAX_ENTRIES = 256
    }
}

/**
 * DNS messages over HTTPS. The server's own name is answered from [bootstrap] addresses,
 * so this client never resolves through itself. A custom server without bootstrap
 * addresses has only its own name looked up with normal DNS.
 */
internal fun okHttpDohTransport(
    endpoint: String,
    bootstrap: List<String>,
    system: (String) -> List<InetAddress> = { Dns.SYSTEM.lookup(it) },
): DohTransport {
    val url = endpoint.toHttpUrl()
    val pinned = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (hostname != url.host) throw UnknownHostException("Unexpected Secure DNS server name")
            return if (bootstrap.isNotEmpty()) bootstrap.map { InetAddress.getByName(it) } else system(hostname)
        }
    }
    val client = OkHttpClient.Builder()
        .dns(pinned)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(4, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .build()
    return DohTransport { query ->
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/dns-message")
            .post(query.toRequestBody("application/dns-message".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code != 200) throw IOException("HTTP ${response.code}")
            val source = response.body?.source() ?: throw IOException("Empty reply")
            if (source.request(65_536L)) throw IOException("Reply too large")
            source.readByteArray()
        }
    }
}
