package app.dazzit.player.sandbox

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import uniffi.dazzit_core.ModuleBlockCode
import uniffi.dazzit_core.ModuleRedirectRequest
import uniffi.dazzit_core.ModuleSandboxPolicy
import uniffi.dazzit_core.evaluateModuleRedirectGuard
import uniffi.dazzit_core.evaluateModuleUrlGuard
import uniffi.dazzit_core.parseWebModuleManifest
import uniffi.dazzit_core.validateModuleDeclaredDomain
import java.net.InetAddress
import java.util.Locale

typealias HostDnsResolver = (String) -> List<String>

/**
 * Deterministic host allowlist validator, HTTPS-only guard, private/loopback SSRF blocker,
 * redirect validator, and HLS/DASH media manifest sub-URL verifier for Web Modules.
 *
 * Delegates to Rust UniFFI exports (`module_sandbox.rs`) when native `libdazzit_core.so` is
 * present, with exact-parity pure-Kotlin enforcement for host JVM tests and fallback builds.
 */
object ModuleUrlGuard {

    const val MAX_MANIFEST_BYTES: Int = 256 * 1024
    const val MAX_MODULE_PAYLOAD_BYTES: Long = 8L * 1024L * 1024L
    const val MAX_MODULE_TIMEOUT_SECONDS: Long = 12L

    private val safeCrossOriginHeaders = setOf("accept", "user-agent", "range")
    private val sensitiveTokenHeaders = setOf(
        "authorization",
        "cookie",
        "set-cookie",
        "proxy-authorization",
        "x-auth-token",
        "client-token",
        "x-api-key",
    )
    private val manifestJson = Json { ignoreUnknownKeys = true }

    fun isSensitiveTokenHeader(name: String): Boolean =
        name.trim().lowercase(Locale.US) in sensitiveTokenHeaders

    fun stripSensitiveHeaders(headerNames: List<String>): List<String> =
        headerNames.filterNot(::isSensitiveTokenHeader)

    @Volatile
    private var nativeSandboxAvailable = true

    val systemDnsResolver: HostDnsResolver = { host ->
        runCatching {
            app.dazzit.player.net.SecureDns.lookup(host).mapNotNull { it.hostAddress }
        }.getOrElse { emptyList() }
    }

    fun normalizeHost(raw: String): String {
        val trimmed = raw.trim()
        val unbracketed = if (trimmed.startsWith('[') && trimmed.endsWith(']') && trimmed.length >= 2) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
        return unbracketed.lowercase(Locale.US)
    }

    fun extractHostFromUrl(rawUrl: String): String? = parseUrlParts(rawUrl)?.host?.let(::normalizeHost)

    /**
     * Validates an entry in `manifest.json`'s `"domains"` array.
     * Only exact lowercase HTTPS hostnames are valid; rejects wildcards, schemes, paths,
     * ports, uppercase letters, userinfo, and IPv4/IPv6 literals.
     */
    fun validateDeclaredDomain(raw: String): Result<String> {
        if (nativeSandboxAvailable) {
            try {
                return Result.success(validateModuleDeclaredDomain(raw))
            } catch (_: LinkageError) {
                nativeSandboxAvailable = false
            } catch (t: Throwable) {
                if (t is VirtualMachineError) throw t
                return Result.failure(IllegalArgumentException(t.message ?: "Invalid domain"))
            }
        }
        return validateDeclaredDomainKotlin(raw)
    }

    internal fun validateDeclaredDomainKotlin(raw: String): Result<String> {
        if (raw.isEmpty()) {
            return Result.failure(IllegalArgumentException("declared domain cannot be empty"))
        }
        if (raw != raw.trim() || raw.any { it.isWhitespace() }) {
            return Result.failure(IllegalArgumentException("declared domain '$raw' contains whitespace"))
        }
        if (raw.length > 253) {
            return Result.failure(IllegalArgumentException("declared domain '$raw' exceeds 253 characters"))
        }
        if ('*' in raw) {
            return Result.failure(
                IllegalArgumentException("wildcard domain '$raw' is not allowed; declare exact hostnames"),
            )
        }
        val forbidden = listOf("://", "/", "\\", "?", "#", "@", ":", "[", "]")
        if (forbidden.any { it in raw }) {
            return Result.failure(
                IllegalArgumentException(
                    "declared domain '$raw' must be a bare hostname without scheme, port, path, or brackets",
                ),
            )
        }
        if (raw.any { it in 'A'..'Z' }) {
            return Result.failure(IllegalArgumentException("declared domain '$raw' must be strictly lowercase"))
        }
        if (parseIpv4(raw) != null) {
            return Result.failure(IllegalArgumentException("IP literal '$raw' is not allowed in declared domains"))
        }
        if (raw.startsWith('.') || raw.endsWith('.') || ".." in raw) {
            return Result.failure(IllegalArgumentException("declared domain '$raw' has invalid dot placement"))
        }
        if ('.' !in raw) {
            return Result.failure(IllegalArgumentException("declared domain '$raw' must be a qualified hostname"))
        }
        val labels = raw.split('.')
        for (label in labels) {
            if (label.isEmpty() || label.length > 63) {
                return Result.failure(IllegalArgumentException("declared domain '$raw' has invalid label length"))
            }
            if (label.startsWith('-') || label.endsWith('-')) {
                return Result.failure(IllegalArgumentException("declared domain '$raw' label cannot start or end with '-'"))
            }
            if (!label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }) {
                return Result.failure(IllegalArgumentException("declared domain '$raw' contains invalid characters"))
            }
        }
        val tld = labels.last()
        if (tld.all { it in '0'..'9' }) {
            return Result.failure(IllegalArgumentException("IP literal or numeric TLD '$raw' is not allowed"))
        }
        return Result.success(raw)
    }

    /**
     * Parses and validates a Web Module `manifest.json` string together with its [originUrl].
     */
    fun parseAndValidateManifest(
        rawJson: String,
        originUrl: String,
    ): Result<Pair<WebModuleManifest, String>> {
        if (rawJson.toByteArray(Charsets.UTF_8).size > MAX_MANIFEST_BYTES) {
            return Result.failure(
                IllegalArgumentException("Web Module manifest exceeds size limit ($MAX_MANIFEST_BYTES bytes)"),
            )
        }
        val originParts = parseHttpUrl(originUrl)
            ?: return Result.failure(IllegalArgumentException("origin URL must be a valid HTTP(S) URL"))
        val originHost = normalizeHost(originParts.host)

        if (nativeSandboxAvailable) {
            try {
                val rustParsed = parseWebModuleManifest(rawJson, originUrl)
                val manifest = WebModuleManifest(
                    id = rustParsed.id,
                    name = rustParsed.name,
                    version = rustParsed.version,
                    resources = WebModuleResources(
                        search = rustParsed.resources.search,
                        stream = rustParsed.resources.stream,
                        lyrics = rustParsed.resources.lyrics,
                        metadata = rustParsed.resources.metadata,
                    ),
                    domains = if (rustParsed.hasDeclaredDomains) rustParsed.domains else null,
                )
                return Result.success(manifest to normalizeHost(rustParsed.originHost))
            } catch (_: LinkageError) {
                nativeSandboxAvailable = false
            } catch (t: Throwable) {
                if (t is VirtualMachineError) throw t
                return Result.failure(IllegalArgumentException(t.message ?: "Invalid Web Module manifest"))
            }
        }

        return runCatching {
            val elem = manifestJson.parseToJsonElement(rawJson)
            val obj = elem as? JsonObject
                ?: throw IllegalArgumentException("manifest root must be a JSON object")

            val id = (obj["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: throw IllegalArgumentException("manifest missing non-empty string field 'id'")
            val name = (obj["name"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: throw IllegalArgumentException("manifest missing non-empty string field 'name'")
            val version = when (val v = obj["version"]) {
                null, is JsonNull -> "1.0.0"
                is JsonPrimitive -> {
                    if (!v.isString) throw IllegalArgumentException("manifest field 'version' must be a string")
                    v.content.trim().ifEmpty { "1.0.0" }
                }
                else -> throw IllegalArgumentException("manifest field 'version' must be a string")
            }

            fun optResourceStr(resObj: JsonObject, key: String): String? = when (val v = resObj[key]) {
                null, is JsonNull -> null
                is JsonPrimitive -> {
                    if (!v.isString) throw IllegalArgumentException("resource '$key' must be a string")
                    v.content.trim().takeIf { it.isNotEmpty() }
                }
                else -> throw IllegalArgumentException("resource '$key' must be a string")
            }

            val resources = when (val res = obj["resources"]) {
                null, is JsonNull -> WebModuleResources()
                is JsonObject -> WebModuleResources(
                    search = optResourceStr(res, "search"),
                    stream = optResourceStr(res, "stream"),
                    lyrics = optResourceStr(res, "lyrics"),
                    metadata = optResourceStr(res, "metadata"),
                )
                else -> throw IllegalArgumentException("manifest 'resources' must be a JSON object")
            }

            val domains: List<String>? = when (val dom = obj["domains"]) {
                null, is JsonNull -> null
                is JsonArray -> {
                    val out = ArrayList<String>(dom.size)
                    for (item in dom) {
                        val prim = item as? JsonPrimitive
                            ?: throw IllegalArgumentException("manifest 'domains' array must contain only hostname strings")
                        if (!prim.isString) {
                            throw IllegalArgumentException("manifest 'domains' array must contain only hostname strings")
                        }
                        val valid = validateDeclaredDomainKotlin(prim.content).getOrThrow()
                        if (valid !in out) out += valid
                    }
                    out
                }
                else -> throw IllegalArgumentException("manifest 'domains' field must be an array of hostnames")
            }

            WebModuleManifest(
                id = id,
                name = name,
                version = version,
                resources = resources,
                domains = domains,
            ) to originHost
        }
    }

    fun evaluateUrl(
        policy: SandboxPolicy,
        targetUrl: String,
        resolvedIps: List<String> = emptyList(),
        isRedirectFromHttps: Boolean = false,
    ): UrlGuardResult {
        if (nativeSandboxAvailable) {
            try {
                val rustDecision = evaluateModuleUrlGuard(
                    policy = policy.toRustPolicy(),
                    targetUrl = targetUrl,
                    resolvedIps = resolvedIps,
                    isRedirectFromHttps = isRedirectFromHttps,
                )
                return rustDecision.toKotlin()
            } catch (_: LinkageError) {
                nativeSandboxAvailable = false
            }
        }
        return evaluateUrlKotlin(policy, targetUrl, resolvedIps, isRedirectFromHttps)
    }

    internal fun evaluateUrlKotlin(
        policy: SandboxPolicy,
        targetUrl: String,
        resolvedIps: List<String> = emptyList(),
        isRedirectFromHttps: Boolean = false,
    ): UrlGuardResult {
        val normalizedOrigin = normalizeHost(policy.originHost)
        val parsed = parseUrlParts(targetUrl) ?: run {
            val unsupported = extractUnsupportedScheme(targetUrl)
            if (unsupported != null) {
                return blockedUrl(
                    unsupported,
                    "",
                    "",
                    SandboxBlockCode.UNSUPPORTED_SCHEME,
                    "Unsupported scheme '$unsupported' blocked",
                )
            }
            return blockedUrl("", "", "", SandboxBlockCode.INVALID_URL, "Malformed URL rejected by module sandbox")
        }

        val host = normalizeHost(parsed.host)
        val path = parsed.path.ifEmpty { "/" }

        if (parsed.hasUserinfo) {
            return blockedUrl(parsed.scheme, host, path, SandboxBlockCode.INVALID_URL, "URLs with embedded userinfo are blocked")
        }
        if (parsed.scheme != "https" && parsed.scheme != "http") {
            return blockedUrl(
                parsed.scheme,
                host,
                path,
                SandboxBlockCode.UNSUPPORTED_SCHEME,
                "Unsupported scheme '${parsed.scheme}' blocked",
            )
        }
        if (isRedirectFromHttps && parsed.scheme == "http") {
            return blockedUrl(
                parsed.scheme,
                host,
                path,
                SandboxBlockCode.HTTPS_DOWNGRADE,
                "HTTPS to HTTP redirect downgrade blocked",
            )
        }

        val hostSsrfReason = classifySsrfHost(host)
        val dnsSsrfReason = resolvedIps.firstNotNullOfOrNull(::classifySsrfHost)
        val isLocalLiteral = hostSsrfReason != null
        val isLocalDnsForLocalDomain = dnsSsrfReason != null &&
            (isLocalLiteral || host == "localhost" || host.endsWith(".local"))

        if (dnsSsrfReason != null && !isLocalLiteral && !isLocalDnsForLocalDomain) {
            return blockedUrl(
                parsed.scheme,
                host,
                path,
                SandboxBlockCode.SSRF_BLOCKED,
                "DNS SSRF protection blocked resolution to $dnsSsrfReason",
            )
        }

        val ssrfReason = hostSsrfReason ?: dnsSsrfReason
        if (ssrfReason != null && !policy.allowLocalHttp) {
            return blockedUrl(
                parsed.scheme,
                host,
                path,
                SandboxBlockCode.SSRF_BLOCKED,
                "SSRF protection blocked $ssrfReason",
            )
        }

        if (parsed.scheme == "http") {
            if (ssrfReason == null) {
                return blockedUrl(
                    parsed.scheme,
                    host,
                    path,
                    SandboxBlockCode.HTTPS_REQUIRED,
                    "Plaintext HTTP is blocked for public hosts; HTTPS is required",
                )
            }
            if (!policy.allowLocalHttp) {
                return blockedUrl(
                    parsed.scheme,
                    host,
                    path,
                    SandboxBlockCode.HTTPS_REQUIRED,
                    "Local HTTP is disabled in Security & Privacy settings",
                )
            }
        }

        val hostAllowed = host == normalizedOrigin || if (policy.declaredDomains != null) {
            policy.declaredDomains.any { normalizeHost(it) == host }
        } else {
            policy.userApprovedHosts.any { normalizeHost(it) == host }
        }

        if (!hostAllowed) {
            val reason = if (policy.declaredDomains != null) {
                "Host '$host' is not listed in module manifest domains"
            } else {
                "Host '$host' is not approved in module Allowed Websites"
            }
            return blockedUrl(parsed.scheme, host, path, SandboxBlockCode.HOST_NOT_ALLOWLISTED, reason)
        }

        return UrlGuardResult(
            allowed = true,
            scheme = parsed.scheme,
            host = host,
            path = path,
            effectivePort = parsed.effectivePort,
            blockCode = SandboxBlockCode.NONE,
            reason = "Allowed by module policy",
        )
    }

    fun evaluateRedirect(
        policy: SandboxPolicy,
        originalUrl: String,
        statusCode: Int,
        locationHeader: String,
        originalMethod: String,
        hasRequestBody: Boolean,
        headerNames: List<String>,
        resolvedTargetIps: List<String> = emptyList(),
    ): RedirectGuardResult {
        if (nativeSandboxAvailable) {
            try {
                val rustDecision = evaluateModuleRedirectGuard(
                    ModuleRedirectRequest(
                        policy = policy.toRustPolicy(),
                        originalUrl = originalUrl,
                        statusCode = statusCode.coerceIn(0, UShort.MAX_VALUE.toInt()).toUShort(),
                        locationHeader = locationHeader,
                        originalMethod = originalMethod,
                        hasRequestBody = hasRequestBody,
                        headerNames = headerNames,
                        resolvedTargetIps = resolvedTargetIps,
                    ),
                )
                return RedirectGuardResult(
                    allowed = rustDecision.allowed,
                    resolvedUrl = rustDecision.resolvedUrl,
                    host = rustDecision.host,
                    path = rustDecision.path,
                    crossOrigin = rustDecision.crossOrigin,
                    nextMethod = rustDecision.nextMethod,
                    dropRequestBody = rustDecision.dropRequestBody,
                    retainedHeaderNames = rustDecision.retainedHeaders
                        .map { it.trim().lowercase(Locale.US) }
                        .toSet(),
                    blockCode = rustDecision.blockCode.toKotlin(),
                    reason = rustDecision.reason,
                )
            } catch (_: LinkageError) {
                nativeSandboxAvailable = false
            }
        }
        return evaluateRedirectKotlin(
            policy = policy,
            originalUrl = originalUrl,
            statusCode = statusCode,
            locationHeader = locationHeader,
            originalMethod = originalMethod,
            hasRequestBody = hasRequestBody,
            headerNames = headerNames,
            resolvedTargetIps = resolvedTargetIps,
        )
    }

    internal fun evaluateRedirectKotlin(
        policy: SandboxPolicy,
        originalUrl: String,
        statusCode: Int,
        locationHeader: String,
        originalMethod: String,
        hasRequestBody: Boolean,
        headerNames: List<String>,
        resolvedTargetIps: List<String> = emptyList(),
    ): RedirectGuardResult {
        val methodUpper = originalMethod.trim().uppercase(Locale.US)
        if (statusCode !in setOf(301, 302, 303, 307, 308)) {
            return RedirectGuardResult(
                allowed = false,
                resolvedUrl = "",
                host = "",
                path = "",
                crossOrigin = false,
                nextMethod = methodUpper,
                dropRequestBody = false,
                retainedHeaderNames = headerNames.map { it.lowercase(Locale.US) }.toSet(),
                blockCode = SandboxBlockCode.INVALID_URL,
                reason = "HTTP $statusCode is not a redirect status",
            )
        }
        val orig = parseHttpUrl(originalUrl)
            ?: return RedirectGuardResult(
                allowed = false,
                resolvedUrl = "",
                host = "",
                path = "",
                crossOrigin = false,
                nextMethod = methodUpper,
                dropRequestBody = true,
                retainedHeaderNames = emptySet(),
                blockCode = SandboxBlockCode.INVALID_URL,
                reason = "Invalid original URL",
            )
        val resolvedUrl = resolveRedirectLocation(orig, locationHeader)
            ?: return RedirectGuardResult(
                allowed = false,
                resolvedUrl = "",
                host = "",
                path = "",
                crossOrigin = false,
                nextMethod = methodUpper,
                dropRequestBody = true,
                retainedHeaderNames = emptySet(),
                blockCode = SandboxBlockCode.INVALID_URL,
                reason = "Invalid or missing redirect Location header",
            )

        val urlDecision = evaluateUrlKotlin(
            policy = policy,
            targetUrl = resolvedUrl,
            resolvedIps = resolvedTargetIps,
            isRedirectFromHttps = orig.scheme == "https",
        )
        val origHost = normalizeHost(orig.host)
        val crossOrigin = orig.scheme != urlDecision.scheme ||
            origHost != urlDecision.host ||
            orig.effectivePort != urlDecision.effectivePort

        if (!urlDecision.allowed) {
            return RedirectGuardResult(
                allowed = false,
                resolvedUrl = resolvedUrl,
                host = urlDecision.host,
                path = urlDecision.path,
                crossOrigin = crossOrigin,
                nextMethod = methodUpper,
                dropRequestBody = true,
                retainedHeaderNames = emptySet(),
                blockCode = urlDecision.blockCode,
                reason = urlDecision.reason,
            )
        }

        return if (crossOrigin) {
            val retained = headerNames
                .map { it.trim().lowercase(Locale.US) }
                .filter { it in safeCrossOriginHeaders }
                .toSet()
            if (statusCode == 303) {
                RedirectGuardResult(
                    allowed = true,
                    resolvedUrl = resolvedUrl,
                    host = urlDecision.host,
                    path = urlDecision.path,
                    crossOrigin = true,
                    nextMethod = "GET",
                    dropRequestBody = true,
                    retainedHeaderNames = retained,
                    blockCode = SandboxBlockCode.NONE,
                    reason = "Cross-origin 303 converted to GET with stripped headers",
                )
            } else if (hasRequestBody || (methodUpper != "GET" && methodUpper != "HEAD")) {
                RedirectGuardResult(
                    allowed = false,
                    resolvedUrl = resolvedUrl,
                    host = urlDecision.host,
                    path = urlDecision.path,
                    crossOrigin = true,
                    nextMethod = methodUpper,
                    dropRequestBody = true,
                    retainedHeaderNames = retained,
                    blockCode = SandboxBlockCode.CROSS_ORIGIN_BODY_REFUSED,
                    reason = "Cross-origin redirect refused to forward request body",
                )
            } else {
                RedirectGuardResult(
                    allowed = true,
                    resolvedUrl = resolvedUrl,
                    host = urlDecision.host,
                    path = urlDecision.path,
                    crossOrigin = true,
                    nextMethod = methodUpper,
                    dropRequestBody = true,
                    retainedHeaderNames = retained,
                    blockCode = SandboxBlockCode.NONE,
                    reason = "Cross-origin redirect allowed with sanitized headers",
                )
            }
        } else {
            val nextMethod = if (statusCode == 303 || ((statusCode == 301 || statusCode == 302) && methodUpper == "POST")) {
                "GET"
            } else {
                methodUpper
            }
            RedirectGuardResult(
                allowed = true,
                resolvedUrl = resolvedUrl,
                host = urlDecision.host,
                path = urlDecision.path,
                crossOrigin = false,
                nextMethod = nextMethod,
                dropRequestBody = nextMethod == "GET" || nextMethod == "HEAD",
                retainedHeaderNames = headerNames.map { it.trim().lowercase(Locale.US) }.toSet(),
                blockCode = SandboxBlockCode.NONE,
                reason = "Same-origin redirect allowed",
            )
        }
    }

    /**
     * Extracts referenced playlist, segment, and key URLs from an HLS (`.m3u8`) or DASH (`.mpd`)
     * manifest and resolves relative paths against [baseUrl].
     */
    fun extractHlsOrDashUrls(manifestContent: String, baseUrl: String): List<String> {
        val base = parseHttpUrl(baseUrl) ?: return emptyList()
        val found = LinkedHashSet<String>()
        val trimmed = manifestContent.trimStart()

        if (trimmed.startsWith("#EXTM3U")) {
            val uriAttrRegex = Regex("""URI\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
            manifestContent.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEach
                if (line.startsWith("#")) {
                    uriAttrRegex.findAll(line).forEach { match ->
                        val rel = match.groupValues[1].trim()
                        resolveRedirectLocation(base, rel)?.let(found::add)
                    }
                } else {
                    resolveRedirectLocation(base, line)?.let(found::add)
                }
            }
        } else if ("<MPD" in trimmed || "<BaseURL" in trimmed || "<SegmentTemplate" in trimmed) {
            val baseUrlTagRegex = Regex("""<BaseURL[^>]*>([^<]+)</BaseURL>""", RegexOption.IGNORE_CASE)
            baseUrlTagRegex.findAll(manifestContent).forEach { match ->
                val rel = match.groupValues[1].trim()
                resolveRedirectLocation(base, rel)?.let(found::add)
            }
            val attrRegex = Regex("""\b(?:media|initialization|sourceURL)\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
            attrRegex.findAll(manifestContent).forEach { match ->
                val rel = match.groupValues[1].trim()
                if (!rel.startsWith("$")) {
                    resolveRedirectLocation(base, rel)?.let(found::add)
                }
            }
        }
        return found.toList()
    }

    /**
     * Validates every playlist/segment/key/artwork URL inside an HLS or DASH manifest against
     * [policy], returning a list of `(url, UrlGuardResult)` for any blocked targets.
     */
    fun validateMediaManifestSubUrls(
        manifestContent: String,
        manifestUrl: String,
        policy: SandboxPolicy,
        dnsResolver: HostDnsResolver = systemDnsResolver,
    ): List<Pair<String, UrlGuardResult>> {
        val urls = extractHlsOrDashUrls(manifestContent, manifestUrl)
        val blocked = mutableListOf<Pair<String, UrlGuardResult>>()
        urls.forEach { subUrl ->
            val host = extractHostFromUrl(subUrl).orEmpty()
            val ips = if (host.isNotEmpty() && parseIpv4(host) == null && parseIpv6(host) == null) {
                dnsResolver(host)
            } else {
                emptyList()
            }
            val res = evaluateUrl(policy, subUrl, ips, isRedirectFromHttps = manifestUrl.startsWith("https://", ignoreCase = true))
            if (!res.allowed) {
                blocked += subUrl to res
            }
        }
        return blocked
    }

    fun classifySsrfHost(raw: String): String? {
        val host = normalizeHost(raw).substringBefore('%')
        if (host == "localhost" || host == "localhost.localdomain" || host.endsWith(".localhost")) {
            return "localhost loopback hostname"
        }
        parseIpv4(host)?.let { return classifyIpv4(it) }
        parseIpv6(host)?.let { return classifyIpv6(it) }
        return null
    }

    private fun classifyIpv4(ip: ByteArray): String? {
        val a = ip[0].toInt() and 0xFF
        val b = ip[1].toInt() and 0xFF
        return when {
            a == 0 -> "unspecified IPv4 range (0.0.0.0/8)"
            a == 127 -> "loopback IPv4 range (127.0.0.0/8)"
            a == 10 -> "RFC1918 private IPv4 range (10.0.0.0/8)"
            a == 172 && b in 16..31 -> "RFC1918 private IPv4 range (172.16.0.0/12)"
            a == 192 && b == 168 -> "RFC1918 private IPv4 range (192.168.0.0/16)"
            a == 169 && b == 254 -> "link-local IPv4 range (169.254.0.0/16)"
            a == 100 && b in 64..127 -> "CGNAT shared IPv4 range (100.64.0.0/10)"
            else -> null
        }
    }

    private fun classifyIpv6(bytes: ByteArray): String? {
        if (bytes.all { it == 0.toByte() }) return "unspecified IPv6 address (::)"
        if (bytes.take(15).all { it == 0.toByte() } && bytes[15] == 1.toByte()) {
            return "loopback IPv6 address (::1)"
        }
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        if ((b0 and 0xFE) == 0xFC) return "unique-local IPv6 range (fc00::/7)"
        if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return "link-local IPv6 range (fe80::/10)"
        if (b0 == 0xFF) return "multicast IPv6 range (ff00::/8)"

        val isV4Mapped = (0 until 10).all { bytes[it] == 0.toByte() } &&
            bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
        val isV4Compat = (0 until 12).all { bytes[it] == 0.toByte() }
        if (isV4Mapped || isV4Compat) {
            val embedded = byteArrayOf(bytes[12], bytes[13], bytes[14], bytes[15])
            classifyIpv4(embedded)?.let { return it }
        }
        return null
    }

    internal fun parseIpv4(input: String): ByteArray? {
        val parts = input.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for (i in 0 until 4) {
            val seg = parts[i]
            if (seg.isEmpty() || seg.length > 3 || !seg.all { it in '0'..'9' }) return null
            if (seg.length > 1 && seg.startsWith('0')) return null
            val v = seg.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v.toByte()
        }
        return out
    }

    internal fun parseIpv6(input: String): ByteArray? {
        if (':' !in input) return null
        val halves = input.split("::")
        if (halves.size > 2) return null

        val leftGroups = if (halves[0].isEmpty()) {
            emptyList()
        } else {
            parseIpv6Side(halves[0], halves.size == 1) ?: return null
        }
        val rightGroups = if (halves.size == 2 && halves[1].isNotEmpty()) {
            parseIpv6Side(halves[1], true) ?: return null
        } else {
            emptyList()
        }

        val totalGroups = leftGroups.size + rightGroups.size
        val groups = ArrayList<Int>(8)
        if (halves.size == 2) {
            if (totalGroups > 8) return null
            groups.addAll(leftGroups)
            repeat(8 - totalGroups) { groups.add(0) }
            groups.addAll(rightGroups)
        } else {
            if (totalGroups != 8) return null
            groups.addAll(leftGroups)
        }

        val out = ByteArray(16)
        for (i in 0 until 8) {
            val word = groups[i]
            out[i * 2] = ((word ushr 8) and 0xFF).toByte()
            out[i * 2 + 1] = (word and 0xFF).toByte()
        }
        return out
    }

    private fun parseIpv6Side(side: String, allowTrailingV4: Boolean): List<Int>? {
        val tokens = side.split(':')
        val out = ArrayList<Int>(8)
        for (idx in tokens.indices) {
            val tok = tokens[idx]
            if (tok.isEmpty()) return null
            if (idx == tokens.lastIndex && allowTrailingV4 && '.' in tok) {
                val v4 = parseIpv4(tok) ?: return null
                out.add(((v4[0].toInt() and 0xFF) shl 8) or (v4[1].toInt() and 0xFF))
                out.add(((v4[2].toInt() and 0xFF) shl 8) or (v4[3].toInt() and 0xFF))
            } else {
                if (tok.length > 4 || !tok.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                    return null
                }
                out.add(tok.toIntOrNull(16) ?: return null)
            }
        }
        return out
    }

    internal data class ParsedUrl(
        val scheme: String,
        val host: String,
        val effectivePort: Int,
        val path: String,
        val hasUserinfo: Boolean,
    )

    private fun parseHttpUrl(url: String): ParsedUrl? {
        val parsed = parseUrlParts(url) ?: return null
        if (parsed.hasUserinfo || (parsed.scheme != "https" && parsed.scheme != "http")) return null
        return parsed
    }

    private fun extractUnsupportedScheme(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.code < 0x20 || it.code == 0x7F }) return null
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd).lowercase(Locale.US)
        val valid = scheme.all { it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '-' || it == '.' }
        return if (valid && scheme != "https" && scheme != "http") scheme else null
    }

    internal fun parseUrlParts(raw: String): ParsedUrl? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.code < 0x20 || it.code == 0x7F }) return null
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd).lowercase(Locale.US)
        if (!scheme.all { it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '-' || it == '.' }) {
            return null
        }

        val afterScheme = trimmed.substring(schemeEnd + 3)
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it < 0) afterScheme.length else it
        }
        val authority = afterScheme.substring(0, authorityEnd)
        if (authority.isEmpty()) return null

        val remainder = afterScheme.substring(authorityEnd)
        val pathEnd = remainder.indexOfAny(charArrayOf('?', '#')).let {
            if (it < 0) remainder.length else it
        }
        val rawPath = remainder.substring(0, pathEnd)
        val path = if (rawPath.isEmpty()) "/" else rawPath

        val atIdx = authority.lastIndexOf('@')
        val hasUserinfo = atIdx >= 0
        val hostPort = if (atIdx >= 0) authority.substring(atIdx + 1) else authority
        if (hostPort.isEmpty()) return null

        val defaultPort = if (scheme == "https") 443 else 80
        val (host, effectivePort) = if (hostPort.startsWith('[')) {
            val close = hostPort.indexOf(']')
            if (close < 0) return null
            val hostSlice = hostPort.substring(0, close + 1)
            val afterBracket = hostPort.substring(close + 1)
            val port = when {
                afterBracket.isEmpty() -> defaultPort
                afterBracket.startsWith(':') -> afterBracket.substring(1).toIntOrNull()?.takeIf { it in 1..65535 }
                    ?: return null
                else -> return null
            }
            hostSlice to port
        } else {
            val colon = hostPort.lastIndexOf(':')
            if (colon >= 0) {
                val port = hostPort.substring(colon + 1).toIntOrNull()?.takeIf { it in 1..65535 }
                    ?: return null
                hostPort.substring(0, colon) to port
            } else {
                hostPort to defaultPort
            }
        }
        if (host.isEmpty()) return null

        return ParsedUrl(
            scheme = scheme,
            host = host,
            effectivePort = effectivePort,
            path = path,
            hasUserinfo = hasUserinfo,
        )
    }

    private fun resolveRedirectLocation(orig: ParsedUrl, locationRaw: String): String? {
        val loc = locationRaw.trim()
        if (loc.isEmpty()) return null
        if ("://" in loc) return loc
        val defaultPort = if (orig.scheme == "https") 443 else 80
        val authority = if (orig.effectivePort == defaultPort) {
            orig.host
        } else {
            "${orig.host}:${orig.effectivePort}"
        }
        return when {
            loc.startsWith("//") -> "${orig.scheme}:$loc"
            loc.startsWith("/") -> "${orig.scheme}://$authority$loc"
            loc.startsWith("?") || loc.startsWith("#") -> "${orig.scheme}://$authority${orig.path}$loc"
            else -> {
                val dir = orig.path.lastIndexOf('/').let { idx ->
                    if (idx >= 0) orig.path.substring(0, idx + 1) else "/"
                }
                "${orig.scheme}://$authority$dir$loc"
            }
        }
    }

    private fun blockedUrl(
        scheme: String,
        host: String,
        path: String,
        blockCode: SandboxBlockCode,
        reason: String,
    ) = UrlGuardResult(
        allowed = false,
        scheme = scheme,
        host = host,
        path = path,
        effectivePort = 0,
        blockCode = blockCode,
        reason = reason,
    )

    private fun SandboxPolicy.toRustPolicy(): ModuleSandboxPolicy = ModuleSandboxPolicy(
        originHost = originHost,
        hasDeclaredDomains = declaredDomains != null,
        declaredDomains = declaredDomains.orEmpty(),
        userApprovedHosts = userApprovedHosts.toList(),
        allowLocalHttp = allowLocalHttp,
    )

    private fun ModuleBlockCode.toKotlin(): SandboxBlockCode = when (this) {
        ModuleBlockCode.NONE -> SandboxBlockCode.NONE
        ModuleBlockCode.INVALID_URL -> SandboxBlockCode.INVALID_URL
        ModuleBlockCode.UNSUPPORTED_SCHEME -> SandboxBlockCode.UNSUPPORTED_SCHEME
        ModuleBlockCode.HTTPS_REQUIRED -> SandboxBlockCode.HTTPS_REQUIRED
        ModuleBlockCode.HTTPS_DOWNGRADE -> SandboxBlockCode.HTTPS_DOWNGRADE
        ModuleBlockCode.SSRF_BLOCKED -> SandboxBlockCode.SSRF_BLOCKED
        ModuleBlockCode.HOST_NOT_ALLOWLISTED -> SandboxBlockCode.HOST_NOT_ALLOWLISTED
        ModuleBlockCode.CROSS_ORIGIN_BODY_REFUSED -> SandboxBlockCode.CROSS_ORIGIN_BODY_REFUSED
    }

    private fun uniffi.dazzit_core.ModuleUrlDecision.toKotlin(): UrlGuardResult = UrlGuardResult(
        allowed = allowed,
        scheme = scheme,
        host = host,
        path = path,
        effectivePort = effectivePort.toInt(),
        blockCode = blockCode.toKotlin(),
        reason = reason,
    )
}
