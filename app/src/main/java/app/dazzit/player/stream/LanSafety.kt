package app.dazzit.player.stream

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

internal fun constantTimeEquals(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

internal fun containsForbiddenXmlDecl(xml: String): Boolean =
    xml.contains("<!DOCTYPE", ignoreCase = true)

internal fun isLocalInetAddress(address: InetAddress): Boolean {
    if (address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress) return true
    val bytes = address.address
    // IPv6 unique local, fc00::/7.
    return bytes.size == 16 && (bytes[0].toInt() and 0xFE) == 0xFC
}

internal fun isAllowedSsdpLocation(
    location: String,
    packetAddress: InetAddress,
    resolveHost: (String) -> InetAddress? = { host ->
        runCatching { InetAddress.getByName(host) }.getOrNull()
    },
): Boolean {
    if (!isLocalInetAddress(packetAddress)) return false
    val url = runCatching { URL(location) }.getOrNull() ?: return false
    if (!url.protocol.equals("http", ignoreCase = true)) return false
    val host = url.host.removePrefix("[").removeSuffix("]").trim()
    if (host.isEmpty()) return false
    val resolved = resolveHost(host) ?: return false
    return resolved == packetAddress && isLocalInetAddress(resolved)
}

internal fun effectivePort(url: URL): Int =
    if (url.port != -1) url.port else url.defaultPort

internal fun isSameOriginUrl(origin: URL, target: URL): Boolean {
    if (!origin.protocol.equals(target.protocol, ignoreCase = true)) return false
    val originHost = origin.host.removePrefix("[").removeSuffix("]")
    val targetHost = target.host.removePrefix("[").removeSuffix("]")
    if (originHost.isEmpty() || !originHost.equals(targetHost, ignoreCase = true)) return false
    if (target.userInfo != null) return false
    return effectivePort(origin) == effectivePort(target)
}

internal fun resolveSameOriginUrl(
    originUrl: String,
    requestedPath: String,
    rawHref: String,
): String? {
    if (rawHref.isBlank()) return null
    if (rawHref.any { it == '\r' || it == '\n' || it == '\u0000' }) return null
    val origin = runCatching { URL(originUrl) }.getOrNull() ?: return null
    if (!origin.protocol.equals("http", ignoreCase = true) &&
        !origin.protocol.equals("https", ignoreCase = true)
    ) {
        return null
    }
    val base = runCatching {
        val cleanPath = requestedPath.ifBlank { "/" }.let { if (it.startsWith("/")) it else "/$it" }
        URL(origin, cleanPath)
    }.getOrNull() ?: return null
    val resolved = runCatching { URL(base, rawHref) }.getOrNull() ?: return null
    if (!isSameOriginUrl(origin, resolved)) return null
    return resolved.toString()
}

internal fun readUtf8Capped(input: InputStream, maxBytes: Int): String {
    require(maxBytes >= 0) { "maxBytes must be non-negative" }
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8 * 1024)
    while (true) {
        val count = input.read(buf)
        if (count < 0) break
        if (out.size() + count > maxBytes) {
            throw IOException("Response exceeds $maxBytes bytes")
        }
        out.write(buf, 0, count)
    }
    return out.toString(Charsets.UTF_8.name())
}

/**
 * Tracks one-time OAuth2 `state` tokens in memory with constant-time validation.
 */
internal class OAuthStateGuard(
    private val random: SecureRandom = SecureRandom(),
) {
    @Volatile
    private var pendingState: String? = null

    @Synchronized
    fun issue(): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        pendingState = token
        return token
    }

    @Synchronized
    fun record(state: String) {
        pendingState = state.takeIf { it.isNotBlank() }
    }

    @Synchronized
    fun consume(received: String?): Boolean {
        val expected = pendingState
        pendingState = null
        if (expected.isNullOrBlank() || received.isNullOrBlank()) return false
        return constantTimeEquals(expected, received)
    }

    @Synchronized
    fun clear() {
        pendingState = null
    }
}

/**
 * Per-address authentication failure tracker with a bounded map and short cooldown.
 */
internal class AuthLockoutTracker(
    private val maxFailures: Int = 5,
    private val cooldownNanos: Long = 30_000_000_000L,
    private val maxTrackedKeys: Int = 128,
) {
    private data class Entry(var failures: Int, var lastFailureNanos: Long)

    private val entries = LinkedHashMap<String, Entry>()

    @Synchronized
    fun isLockedOut(key: String, nowNanos: Long): Boolean {
        val entry = entries[key] ?: return false
        val elapsed = nowNanos - entry.lastFailureNanos
        if (elapsed !in 0L until cooldownNanos) {
            entries.remove(key)
            return false
        }
        return entry.failures >= maxFailures
    }

    @Synchronized
    fun recordFailure(key: String, nowNanos: Long): Boolean {
        val existing = entries[key]
        val entry = if (existing == null || (nowNanos - existing.lastFailureNanos) !in 0L until cooldownNanos) {
            if (existing == null && entries.size >= maxTrackedKeys) {
                evictOldestExpiredOrFirst(nowNanos)
            }
            Entry(failures = 1, lastFailureNanos = nowNanos).also { entries[key] = it }
        } else {
            existing.failures += 1
            existing.lastFailureNanos = nowNanos
            // Move to end for rough LRU ordering
            entries.remove(key)
            entries[key] = existing
            existing
        }
        return entry.failures >= maxFailures
    }

    @Synchronized
    fun recordSuccess(key: String) {
        entries.remove(key)
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun evictOldestExpiredOrFirst(nowNanos: Long) {
        val expiredKey = entries.entries.firstOrNull { (_, entry) ->
            (nowNanos - entry.lastFailureNanos) !in 0L until cooldownNanos
        }?.key
        val victim = expiredKey ?: entries.keys.firstOrNull()
        if (victim != null) entries.remove(victim)
    }
}
