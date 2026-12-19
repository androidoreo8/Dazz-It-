package app.dazzit.player.sandbox

import kotlinx.serialization.Serializable

/**
 * Declarative endpoint slots declared inside a Web Module `manifest.json`.
 */
@Serializable
data class WebModuleResources(
    val search: String? = null,
    val stream: String? = null,
    val lyrics: String? = null,
    val metadata: String? = null,
)

/**
 * Validated Web Module `manifest.json` descriptor.
 *
 * When [domains] is `null`, the module did not explicitly declare an allowlist; the sandbox
 * blocks unlisted third-party hosts by default and surfaces them in "Allowed Websites" for
 * per-host user consent. When [domains] is non-null, ONLY the origin host plus those exact
 * hostnames are permitted, with no runtime user override toggle.
 */
@Serializable
data class WebModuleManifest(
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val resources: WebModuleResources = WebModuleResources(),
    val domains: List<String>? = null,
) {
    val hasDeclaredDomains: Boolean
        get() = domains != null
}

enum class SandboxBlockCode {
    NONE,
    INVALID_URL,
    UNSUPPORTED_SCHEME,
    HTTPS_REQUIRED,
    HTTPS_DOWNGRADE,
    SSRF_BLOCKED,
    HOST_NOT_ALLOWLISTED,
    CROSS_ORIGIN_BODY_REFUSED,
    REDIRECT_LIMIT_EXCEEDED,
    MODULE_DISABLED,
    PAYLOAD_TOO_LARGE,
}

@Serializable
enum class AuditVerdict {
    ALLOWED,
    BLOCKED,
}

/**
 * Bounded per-module network activity entry (never stores secrets, tokens, or Auth headers).
 */
@Serializable
data class ModuleAuditLogEntry(
    val id: Long,
    val timestampMs: Long,
    val moduleId: String,
    val hostname: String,
    val path: String,
    val httpStatus: Int? = null,
    val verdict: AuditVerdict,
    val reason: String,
)

data class SandboxPolicy(
    val moduleId: String,
    val originHost: String,
    val declaredDomains: List<String>? = null,
    val userApprovedHosts: Set<String> = emptySet(),
    val allowLocalHttp: Boolean = false,
) {
    val hasDeclaredDomains: Boolean
        get() = declaredDomains != null
}

data class UrlGuardResult(
    val allowed: Boolean,
    val scheme: String,
    val host: String,
    val path: String,
    val effectivePort: Int,
    val blockCode: SandboxBlockCode,
    val reason: String,
)

data class RedirectGuardResult(
    val allowed: Boolean,
    val resolvedUrl: String,
    val host: String,
    val path: String,
    val crossOrigin: Boolean,
    val nextMethod: String,
    val dropRequestBody: Boolean,
    val retainedHeaderNames: Set<String>,
    val blockCode: SandboxBlockCode,
    val reason: String,
)

@Serializable
data class WebModuleSecurityState(
    val moduleId: String,
    val originHost: String,
    val manifest: WebModuleManifest? = null,
    val userApprovedHosts: Set<String> = emptySet(),
    val observedBlockedHosts: Set<String> = emptySet(),
) {
    val hasDeclaredDomains: Boolean
        get() = manifest?.domains != null
}
