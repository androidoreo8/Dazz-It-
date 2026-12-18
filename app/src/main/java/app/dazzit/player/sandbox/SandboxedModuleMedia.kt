package app.dazzit.player.sandbox

import app.dazzit.player.core.PlaybackObserver
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Sandboxed media transport & artwork helpers ensuring Web Module audio streams,
 * HTTP Range reads, HLS/DASH playlists & segments/keys, and artwork URLs never bypass
 * [ModuleUrlGuard] or redirect protections.
 */
object SandboxedModuleMedia {

    private val SAFE_STREAM_HEADERS = setOf("accept", "user-agent", "range")
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    /**
     * Opens a sandboxed [HttpURLConnection] with `instanceFollowRedirects = false`, manually
     * following redirects while enforcing [ModuleUrlGuard] on every hop (same rules as
     * [ModuleNetworkInterceptor]).
     */
    @Throws(IOException::class)
    fun openSandboxedStreamConnection(
        initialUrl: String,
        policy: SandboxPolicy,
        requestHeaders: Map<String, String> = emptyMap(),
        method: String = "GET",
        dnsResolver: HostDnsResolver = ModuleUrlGuard.systemDnsResolver,
        auditRecorder: ModuleAuditRecorder? = null,
        maxRedirects: Int = 8,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        var currentMethod = method.uppercase(Locale.US)
        var currentHeaders = requestHeaders
        var hops = 0

        while (true) {
            val parsedHost = ModuleUrlGuard.extractHostFromUrl(currentUrl).orEmpty()
            val resolvedIps = if (parsedHost.isNotEmpty() &&
                ModuleUrlGuard.parseIpv4(parsedHost) == null &&
                ModuleUrlGuard.parseIpv6(parsedHost) == null
            ) {
                dnsResolver(parsedHost)
            } else {
                emptyList()
            }
            val initialCheck = ModuleUrlGuard.evaluateUrl(
                policy = policy,
                targetUrl = currentUrl,
                resolvedIps = resolvedIps,
                isRedirectFromHttps = false,
            )
            if (!initialCheck.allowed) {
                auditRecorder?.record(
                    moduleId = policy.moduleId,
                    hostname = initialCheck.host.ifBlank { parsedHost },
                    path = initialCheck.path.ifBlank { "/" },
                    httpStatus = 403,
                    verdict = AuditVerdict.BLOCKED,
                    reason = initialCheck.reason,
                )
                throw ModuleSecurityException(403, initialCheck.blockCode, initialCheck.reason)
            }

            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = currentMethod
                connectTimeout = 6_000
                readTimeout = 15_000
                currentHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            }

            val code = conn.responseCode
            if (code in REDIRECT_CODES) {
                val location = conn.getHeaderField("Location").orEmpty()
                conn.disconnect()
                if (hops >= maxRedirects) {
                    val msg = "Exceeded max redirects ($maxRedirects)"
                    auditRecorder?.record(policy.moduleId, initialCheck.host, initialCheck.path, 403, AuditVerdict.BLOCKED, msg)
                    throw ModuleSecurityException(403, SandboxBlockCode.REDIRECT_LIMIT_EXCEEDED, msg)
                }
                hops++
                val nextHostPreview = location.takeIf { "://" in it }?.let(ModuleUrlGuard::extractHostFromUrl).orEmpty()
                val nextIps = if (nextHostPreview.isNotEmpty()) dnsResolver(nextHostPreview) else emptyList()
                val redirectDecision = ModuleUrlGuard.evaluateRedirect(
                    policy = policy,
                    originalUrl = currentUrl,
                    statusCode = code,
                    locationHeader = location,
                    originalMethod = currentMethod,
                    hasRequestBody = false,
                    headerNames = currentHeaders.keys.toList(),
                    resolvedTargetIps = nextIps,
                )
                if (!redirectDecision.allowed) {
                    auditRecorder?.record(
                        moduleId = policy.moduleId,
                        hostname = redirectDecision.host.ifBlank { initialCheck.host },
                        path = redirectDecision.path.ifBlank { "/" },
                        httpStatus = 403,
                        verdict = AuditVerdict.BLOCKED,
                        reason = redirectDecision.reason,
                    )
                    throw ModuleSecurityException(403, redirectDecision.blockCode, redirectDecision.reason)
                }
                auditRecorder?.record(
                    moduleId = policy.moduleId,
                    hostname = initialCheck.host,
                    path = initialCheck.path,
                    httpStatus = code,
                    verdict = AuditVerdict.ALLOWED,
                    reason = redirectDecision.reason,
                )
                currentUrl = redirectDecision.resolvedUrl
                currentMethod = redirectDecision.nextMethod
                if (redirectDecision.crossOrigin) {
                    currentHeaders = currentHeaders.filterKeys { k ->
                        k.lowercase(Locale.US) in SAFE_STREAM_HEADERS
                    }
                }
                continue
            }

            auditRecorder?.record(
                moduleId = policy.moduleId,
                hostname = initialCheck.host,
                path = initialCheck.path,
                httpStatus = code,
                verdict = AuditVerdict.ALLOWED,
                reason = "Media stream connection allowed",
            )
            return conn
        }
    }

    /**
     * Downloads and validates an HLS (`.m3u8`) or DASH (`.mpd`) manifest via [client] and
     * verifies that every playlist variant, segment, initialization chunk, and `#EXT-X-KEY` URI
     * satisfies [policy]. Throws [ModuleSecurityException] (403) if any sub-URL is blocked.
     */
    @Throws(IOException::class)
    fun fetchAndVerifyMediaManifest(
        client: OkHttpClient,
        manifestUrl: String,
        policy: SandboxPolicy,
        dnsResolver: HostDnsResolver = ModuleUrlGuard.systemDnsResolver,
        auditRecorder: ModuleAuditRecorder? = null,
    ): String {
        val req = Request.Builder()
            .url(manifestUrl)
            .header("Accept", "application/vnd.apple.mpegurl, application/dash+xml, */*")
            .header("User-Agent", "DazzIt/1.0")
            .build()
        val bodyText = client.newCall(req).execute().use { resp ->
            if (resp.code == 403) {
                throw ModuleSecurityException(
                    403,
                    SandboxBlockCode.HOST_NOT_ALLOWLISTED,
                    resp.header("X-Dazzit-Sandbox-Block") ?: "Manifest fetch blocked",
                )
            }
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} reading media manifest")
            }
            resp.body?.string().orEmpty()
        }

        val violations = ModuleUrlGuard.validateMediaManifestSubUrls(
            manifestContent = bodyText,
            manifestUrl = manifestUrl,
            policy = policy,
            dnsResolver = dnsResolver,
        )
        if (violations.isNotEmpty()) {
            val (badUrl, badDecision) = violations.first()
            violations.forEach { (_, dec) ->
                auditRecorder?.record(
                    moduleId = policy.moduleId,
                    hostname = dec.host,
                    path = dec.path,
                    httpStatus = 403,
                    verdict = AuditVerdict.BLOCKED,
                    reason = "Media manifest sub-URL blocked: ${dec.reason}",
                )
            }
            throw ModuleSecurityException(
                403,
                badDecision.blockCode,
                "Blocked media manifest reference ($badUrl): ${badDecision.reason}",
            )
        }
        return bodyText
    }

    /**
     * Validates a module artwork URL before passing it to image loaders like Coil.
     * Returns [artworkUrl] if allowed, or `null` if blocked (recording the blocked event).
     */
    fun guardModuleArtworkUrl(
        artworkUrl: String?,
        policy: SandboxPolicy?,
        dnsResolver: HostDnsResolver = ModuleUrlGuard.systemDnsResolver,
        auditRecorder: ModuleAuditRecorder? = null,
    ): String? {
        val raw = artworkUrl?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (policy == null) return raw

        val host = ModuleUrlGuard.extractHostFromUrl(raw).orEmpty()
        val ips = if (host.isNotEmpty() &&
            ModuleUrlGuard.parseIpv4(host) == null &&
            ModuleUrlGuard.parseIpv6(host) == null
        ) {
            dnsResolver(host)
        } else {
            emptyList()
        }
        val decision = ModuleUrlGuard.evaluateUrl(policy, raw, ips, isRedirectFromHttps = false)
        auditRecorder?.record(
            moduleId = policy.moduleId,
            hostname = decision.host.ifBlank { host },
            path = decision.path.ifBlank { "/" },
            httpStatus = if (decision.allowed) 200 else 403,
            verdict = if (decision.allowed) AuditVerdict.ALLOWED else AuditVerdict.BLOCKED,
            reason = if (decision.allowed) "Artwork URL permitted" else "Artwork blocked: ${decision.reason}",
        )
        return if (decision.allowed) raw else null
    }
}
