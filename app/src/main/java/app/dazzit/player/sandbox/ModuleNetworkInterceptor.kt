package app.dazzit.player.sandbox

import okhttp3.Dns
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

class ModuleSecurityException(
    val statusCode: Int = 403,
    val blockCode: SandboxBlockCode,
    override val message: String,
) : IOException(message)

fun interface ModuleAuditRecorder {
    fun record(
        moduleId: String,
        hostname: String,
        path: String,
        httpStatus: Int?,
        verdict: AuditVerdict,
        reason: String,
    )
}

/**
 * Sandboxed OkHttp interceptor for third-party Web Modules.
 *
 * Must be paired with `followRedirects(false)` and `followSslRedirects(false)` so every
 * redirect hop (`301`/`302`/`303`/`307`/`308`) is manually inspected by [ModuleUrlGuard]:
 * - Blocks unallowlisted hosts, `https://` -> `http://` downgrades, and local/private SSRF targets.
 * - Sanitizes cross-origin redirects by stripping `Authorization`, `Cookie`, and custom headers,
 *   retaining only `Accept`, `User-Agent`, and `Range`.
 * - Refuses to forward request bodies across origins (except standard `303` -> `GET` conversions).
 * - Logs every ALLOWED and BLOCKED network event to [auditRecorder] without storing secrets.
 */
class ModuleNetworkInterceptor(
    private val policyProvider: () -> SandboxPolicy,
    private val dnsResolver: HostDnsResolver = ModuleUrlGuard.systemDnsResolver,
    private val auditRecorder: ModuleAuditRecorder? = null,
    private val maxRedirects: Int = 8,
    private val modulesEnabledProvider: () -> Boolean = { true },
    private val maxPayloadBytes: Long = ModuleUrlGuard.MAX_MODULE_PAYLOAD_BYTES,
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val policy = policyProvider()
        val incomingRequest = chain.request()
        if (!modulesEnabledProvider()) {
            val reason = "Web Modules are disabled in Settings (off by default)"
            auditRecorder?.record(
                moduleId = policy.moduleId,
                hostname = incomingRequest.url.host,
                path = incomingRequest.url.encodedPath,
                httpStatus = 403,
                verdict = AuditVerdict.BLOCKED,
                reason = reason,
            )
            return forbiddenResponse(incomingRequest, SandboxBlockCode.MODULE_DISABLED, reason)
        }
        // Always strip stored token / cookie / auth headers so Web Modules cannot access or leak app credentials.
        var currentRequest = stripSensitiveRequestHeaders(incomingRequest)
        val initialUrl = currentRequest.url.toString()

        val initialIps = resolveForUrl(initialUrl)
        val initialDecision = ModuleUrlGuard.evaluateUrl(
            policy = policy,
            targetUrl = initialUrl,
            resolvedIps = initialIps,
            isRedirectFromHttps = false,
        )
        if (!initialDecision.allowed) {
            auditRecorder?.record(
                moduleId = policy.moduleId,
                hostname = initialDecision.host.ifBlank { initialUrl.substringAfter("://").substringBefore('/') },
                path = initialDecision.path.ifBlank { "/" },
                httpStatus = 403,
                verdict = AuditVerdict.BLOCKED,
                reason = initialDecision.reason,
            )
            return forbiddenResponse(currentRequest, initialDecision.blockCode, initialDecision.reason)
        }

        var response = chain.proceed(currentRequest)
        var redirectCount = 0

        while (response.code in REDIRECT_CODES) {
            val location = response.header("Location").orEmpty()
            val prevStatus = response.code
            val prevUrl = currentRequest.url.toString()
            val prevParts = ModuleUrlGuard.parseUrlParts(prevUrl)
            val prevHost = prevParts?.host?.let(ModuleUrlGuard::normalizeHost) ?: currentRequest.url.host
            val prevPath = prevParts?.path ?: currentRequest.url.encodedPath

            if (redirectCount >= maxRedirects) {
                response.body?.close()
                val reason = "Exceeded max redirects ($maxRedirects)"
                auditRecorder?.record(policy.moduleId, prevHost, prevPath, 403, AuditVerdict.BLOCKED, reason)
                return forbiddenResponse(currentRequest, SandboxBlockCode.REDIRECT_LIMIT_EXCEEDED, reason)
            }
            redirectCount++

            val targetUrlPreview = resolveTargetHostForDns(prevUrl, location)
            val targetIps = if (targetUrlPreview != null) resolveForUrl(targetUrlPreview) else emptyList()

            val headerNames = currentRequest.headers.names().toList()
            val redirectDecision = ModuleUrlGuard.evaluateRedirect(
                policy = policy,
                originalUrl = prevUrl,
                statusCode = prevStatus,
                locationHeader = location,
                originalMethod = currentRequest.method,
                hasRequestBody = currentRequest.body != null,
                headerNames = headerNames,
                resolvedTargetIps = targetIps,
            )

            response.body?.close()

            if (!redirectDecision.allowed) {
                auditRecorder?.record(
                    moduleId = policy.moduleId,
                    hostname = redirectDecision.host.ifBlank { prevHost },
                    path = redirectDecision.path.ifBlank { "/" },
                    httpStatus = 403,
                    verdict = AuditVerdict.BLOCKED,
                    reason = redirectDecision.reason,
                )
                return forbiddenResponse(currentRequest, redirectDecision.blockCode, redirectDecision.reason)
            }

            auditRecorder?.record(
                moduleId = policy.moduleId,
                hostname = prevHost,
                path = prevPath,
                httpStatus = prevStatus,
                verdict = AuditVerdict.ALLOWED,
                reason = redirectDecision.reason,
            )

            currentRequest = rebuildRedirectRequest(currentRequest, redirectDecision)
            response = chain.proceed(currentRequest)
        }

        val finalUrl = currentRequest.url.toString()
        val finalParts = ModuleUrlGuard.parseUrlParts(finalUrl)
        val finalHost = finalParts?.host?.let(ModuleUrlGuard::normalizeHost) ?: currentRequest.url.host
        val finalPath = finalParts?.path ?: currentRequest.url.encodedPath

        val declaredLength = response.header("Content-Length")?.toLongOrNull()
        val bodyLength = response.body?.contentLength() ?: -1L
        val effectiveLen = maxOf(declaredLength ?: -1L, bodyLength)
        if (effectiveLen > maxPayloadBytes) {
            response.body?.close()
            val reason = "Web Module response exceeded size limit ($maxPayloadBytes bytes)"
            auditRecorder?.record(policy.moduleId, finalHost, finalPath, 413, AuditVerdict.BLOCKED, reason)
            return forbiddenResponse(currentRequest, SandboxBlockCode.PAYLOAD_TOO_LARGE, reason)
        }

        auditRecorder?.record(
            moduleId = policy.moduleId,
            hostname = finalHost,
            path = finalPath,
            httpStatus = response.code,
            verdict = AuditVerdict.ALLOWED,
            reason = if (redirectCount > 0) "Completed ($redirectCount redirect hop(s))" else "Direct request allowed",
        )
        val rawBody = response.body ?: return response
        val limitedBody = CountingLimitResponseBody(rawBody, maxPayloadBytes) { reason ->
            auditRecorder?.record(policy.moduleId, finalHost, finalPath, 413, AuditVerdict.BLOCKED, reason)
        }
        return response.newBuilder().body(limitedBody).build()
    }

    private class CountingLimitResponseBody(
        private val delegate: ResponseBody,
        private val maxBytes: Long,
        private val onLimitExceeded: (reason: String) -> Unit,
    ) : ResponseBody() {
        private val countingSource: BufferedSource = object : ForwardingSource(delegate.source()) {
            private var totalRead = 0L
            private var exceeded = false

            private fun failExceeded(): ModuleSecurityException {
                val reason = "Web Module response exceeded size limit ($maxBytes bytes)"
                if (!exceeded) {
                    exceeded = true
                    onLimitExceeded(reason)
                }
                runCatching { delegate.close() }
                return ModuleSecurityException(
                    statusCode = 413,
                    blockCode = SandboxBlockCode.PAYLOAD_TOO_LARGE,
                    message = reason,
                )
            }

            override fun read(sink: Buffer, byteCount: Long): Long {
                if (exceeded) throw failExceeded()
                if (byteCount <= 0L) return super.read(sink, byteCount)
                val remainingWithProbe = maxBytes - totalRead + 1L
                val toRead = if (remainingWithProbe in 1L until byteCount) remainingWithProbe else byteCount
                val read = super.read(sink, toRead)
                if (read > 0L) {
                    totalRead += read
                    if (totalRead > maxBytes) throw failExceeded()
                }
                return read
            }
        }.buffer()

        override fun contentType(): MediaType? = delegate.contentType()
        override fun contentLength(): Long = delegate.contentLength()
        override fun source(): BufferedSource = countingSource
        override fun close() = delegate.close()
    }

    private fun stripSensitiveRequestHeaders(request: Request): Request {
        val cleanHeaders = Headers.Builder()
        for (i in 0 until request.headers.size) {
            val name = request.headers.name(i)
            if (!ModuleUrlGuard.isSensitiveTokenHeader(name)) {
                cleanHeaders.add(name, request.headers.value(i))
            }
        }
        return request.newBuilder().headers(cleanHeaders.build()).build()
    }

    private fun rebuildRedirectRequest(
        current: Request,
        decision: RedirectGuardResult,
    ): Request {
        val builder = current.newBuilder().url(decision.resolvedUrl)
        if (decision.crossOrigin) {
            val sanitizedHeaders = Headers.Builder()
            for (i in 0 until current.headers.size) {
                val name = current.headers.name(i)
                if (!ModuleUrlGuard.isSensitiveTokenHeader(name) && name.lowercase(Locale.US) in decision.retainedHeaderNames) {
                    sanitizedHeaders.add(name, current.headers.value(i))
                }
            }
            builder.headers(sanitizedHeaders.build())
        }
        val body = if (decision.dropRequestBody || decision.nextMethod == "GET" || decision.nextMethod == "HEAD") {
            null
        } else {
            current.body
        }
        builder.method(decision.nextMethod, body)
        return builder.build()
    }

    private fun resolveForUrl(url: String): List<String> {
        val host = ModuleUrlGuard.extractHostFromUrl(url) ?: return emptyList()
        if (ModuleUrlGuard.parseIpv4(host) != null || ModuleUrlGuard.parseIpv6(host) != null) {
            return emptyList()
        }
        return dnsResolver(host)
    }

    private fun resolveTargetHostForDns(baseUrl: String, location: String): String? {
        val trimmed = location.trim()
        if (trimmed.isEmpty()) return null
        if ("://" in trimmed) return trimmed
        val base = ModuleUrlGuard.parseUrlParts(baseUrl) ?: return null
        val defaultPort = if (base.scheme == "https") 443 else 80
        val authority = if (base.effectivePort == defaultPort) base.host else "${base.host}:${base.effectivePort}"
        return if (trimmed.startsWith("//")) {
            "${base.scheme}:$trimmed"
        } else {
            "${base.scheme}://$authority/"
        }
    }

    private fun forbiddenResponse(request: Request, code: SandboxBlockCode, reason: String): Response {
        val json = """{"error":"${reason.replace("\"", "'")}","code":403,"blockCode":"${code.name}"}"""
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Blocked by Web Module Sandbox")
            .header("X-Dazzit-Sandbox-Block", code.name)
            .body(json.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()
    }

    companion object {
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

        fun buildSandboxedClient(
            policyProvider: () -> SandboxPolicy,
            dnsResolver: HostDnsResolver = ModuleUrlGuard.systemDnsResolver,
            auditRecorder: ModuleAuditRecorder? = null,
            timeoutSeconds: Long = ModuleUrlGuard.MAX_MODULE_TIMEOUT_SECONDS,
            maxRedirects: Int = 8,
            modulesEnabledProvider: () -> Boolean = { true },
            maxPayloadBytes: Long = ModuleUrlGuard.MAX_MODULE_PAYLOAD_BYTES,
        ): OkHttpClient {
            val clampedTimeout = timeoutSeconds.coerceIn(1L, ModuleUrlGuard.MAX_MODULE_TIMEOUT_SECONDS)
            val ssrfDns = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    val addresses = app.dazzit.player.net.SecureDns.lookup(hostname)
                    val policy = policyProvider()
                    val normalized = ModuleUrlGuard.normalizeHost(hostname)
                    val isLocalDomain = normalized == "localhost" || normalized.endsWith(".local")
                    if (!policy.allowLocalHttp || !isLocalDomain) {
                        val blocked = addresses.firstOrNull { addr ->
                            val ip = addr.hostAddress.orEmpty()
                            ModuleUrlGuard.classifySsrfHost(ip) != null && (!policy.allowLocalHttp || !isLocalDomain)
                        }
                        if (blocked != null) {
                            val reason = ModuleUrlGuard.classifySsrfHost(blocked.hostAddress.orEmpty())
                                ?: "private/loopback address"
                            auditRecorder?.record(
                                moduleId = policy.moduleId,
                                hostname = normalized,
                                path = "/",
                                httpStatus = 403,
                                verdict = AuditVerdict.BLOCKED,
                                reason = "DNS SSRF protection blocked $reason",
                            )
                            throw UnknownHostException("Blocked by Web Module SSRF protection: $reason")
                        }
                    }
                    return addresses
                }
            }
            return OkHttpClient.Builder()
                .callTimeout(clampedTimeout, TimeUnit.SECONDS)
                .connectTimeout(minOf(clampedTimeout, 8L), TimeUnit.SECONDS)
                .readTimeout(clampedTimeout, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .dns(ssrfDns)
                .addInterceptor(
                    ModuleNetworkInterceptor(
                        policyProvider = policyProvider,
                        dnsResolver = dnsResolver,
                        auditRecorder = auditRecorder,
                        maxRedirects = maxRedirects,
                        modulesEnabledProvider = modulesEnabledProvider,
                        maxPayloadBytes = maxPayloadBytes,
                    ),
                )
                .build()
        }
    }
}
