package app.dazzit.player.core

import kotlinx.serialization.Serializable
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/**
 * Built-in DNS-over-HTTPS (RFC 8484) presets plus a user-supplied custom endpoint.
 */
@Serializable
enum class DnsOverHttpsPreset(
    val displayName: String,
    val endpointUrl: String?,
    val bootstrapIps: List<String>,
) {
    CLOUDFLARE(
        displayName = "Cloudflare",
        endpointUrl = "https://cloudflare-dns.com/dns-query",
        bootstrapIps = listOf("1.1.1.1", "1.0.0.1"),
    ),
    QUAD9(
        displayName = "Quad9",
        endpointUrl = "https://dns.quad9.net/dns-query",
        bootstrapIps = listOf("9.9.9.9", "149.112.112.112"),
    ),
    ADGUARD(
        displayName = "AdGuard",
        endpointUrl = "https://dns.adguard-dns.com/dns-query",
        bootstrapIps = listOf("94.140.14.14", "94.140.15.15"),
    ),
    CUSTOM(
        displayName = "Custom",
        endpointUrl = null,
        bootstrapIps = emptyList(),
    ),
}

/**
 * Opt-in configuration for built-in Secure DNS (DoH).
 * Pure Kotlin with strict URL validation and zero network calls.
 */
@Serializable
data class DnsOverHttpsConfig(
    val enabled: Boolean = false,
    val preset: DnsOverHttpsPreset = DnsOverHttpsPreset.CLOUDFLARE,
    val customUrl: String = "",
    /** Optional IP addresses of a custom server, separated by commas or spaces. */
    val customBootstrap: String = "",
) {
    /**
     * Returns the normalized active HTTPS DoH endpoint URL when enabled and valid,
     * or `null` when disabled or when a custom URL fails validation.
     */
    fun resolvedEndpointOrNull(): String? {
        if (!enabled) return null
        return when (preset) {
            DnsOverHttpsPreset.CUSTOM -> normalizedOrNull(customUrl)
            else -> preset.endpointUrl
        }
    }

    /** Returns bootstrap IP literals for the active server, or empty when disabled or not given. */
    fun bootstrapIps(): List<String> = when {
        !enabled -> emptyList()
        preset == DnsOverHttpsPreset.CUSTOM ->
            customBootstrap.split(',', ' ', ';').filter { app.dazzit.player.net.LanHosts.isIpLiteral(it) }
        else -> preset.bootstrapIps
    }

    /** `true` when disabled, using a built-in preset, or using a valid custom HTTPS endpoint. */
    fun isValid(): Boolean = !enabled || resolvedEndpointOrNull() != null

    companion object {
        /**
         * Strictly validates and normalizes a DoH endpoint URL.
         * Allows `https://` only, rejects embedded credentials, queries, fragments,
         * invalid ports/hosts, whitespace/control characters, and path traversal.
         */
        fun validateEndpointUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            require(trimmed.isNotEmpty()) { "DoH endpoint URL is required" }
            require(trimmed.none { it.isISOControl() || it.isWhitespace() }) {
                "DoH endpoint URL must not contain whitespace or control characters"
            }
            require('?' !in trimmed && '#' !in trimmed) {
                "DoH endpoint URL must not contain a query string or fragment"
            }

            val uri = try {
                URI(trimmed)
            } catch (e: URISyntaxException) {
                throw IllegalArgumentException("Invalid DoH endpoint URL", e)
            }

            val scheme = uri.scheme?.lowercase(Locale.US)
            require(scheme == "https") { "DoH endpoint URL must use https://" }
            require(uri.rawQuery == null && uri.rawFragment == null) {
                "DoH endpoint URL must not contain a query string or fragment"
            }

            val authority = uri.rawAuthority?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("DoH endpoint URL is missing a host")
            require(uri.rawUserInfo == null && '@' !in authority) {
                "DoH endpoint URL must not contain embedded credentials"
            }
            require('\\' !in authority && !authority.endsWith(':')) {
                "Invalid DoH endpoint host or port"
            }

            val host = uri.host?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("DoH endpoint URL has an invalid host")
            require(host != "0.0.0.0" && host != "[::]") {
                "DoH endpoint URL must not use an unspecified address"
            }
            if (!host.startsWith('[')) {
                require(!host.startsWith('.') && !host.endsWith('.') && ".." !in host) {
                    "DoH endpoint URL has an invalid hostname"
                }
            }

            val port = uri.port
            if (port != -1) {
                require(port in 1..65535) { "Invalid DoH endpoint port" }
            }
            val portPart = if (port == -1 || port == 443) "" else ":$port"

            val rawPath = uri.rawPath.orEmpty()
            require('\\' !in rawPath) { "DoH endpoint path must not contain backslashes" }
            require(rawPath.split('/').none { it == ".." }) {
                "DoH endpoint path must not contain traversal segments"
            }
            val path = rawPath.trimEnd('/')

            return "https://$host$portPart$path"
        }

        /** Returns the normalized endpoint URL, or `null` if invalid. */
        fun normalizedOrNull(rawUrl: String): String? =
            try {
                validateEndpointUrl(rawUrl)
            } catch (_: IllegalArgumentException) {
                null
            }
    }
}
