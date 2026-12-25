package app.dazzit.player.hardware

import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourceKind
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.sandbox.AuditVerdict
import app.dazzit.player.sandbox.ModuleNetworkInterceptor
import app.dazzit.player.sandbox.ModuleUrlGuard
import app.dazzit.player.sandbox.SandboxBlockCode
import app.dazzit.player.sandbox.SandboxPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/**
 * Declarative Web Module & Addon source resolver for Streaming Settings.
 *
 * Strictly Google Play compliant: parses only declarative HTTPS `manifest.json` descriptors
 * and JSON endpoints — never downloads, loads, or executes `.dex`, `.jar`, `.apk`, or `.so`
 * binaries, and enforces strict network sandboxing through [ModuleUrlGuard] and
 * [ModuleNetworkInterceptor].
 */
object AddonSourceManager {

    /**
     * Parses and validates a user-entered URL into a declarative [AddonSourceEntry].
     * Returns null if malformed, non-HTTP(S), pointing at executable binary packages, or
     * targeting blocked local/SSRF addresses when [allowLocalHttp] is false.
     */
    fun isStaticCatalog(url: String): Boolean {
        val path = runCatching { URI(url).path }.getOrNull()?.lowercase(Locale.US) ?: return false
        return path.endsWith("/dazzit-source.json") || path.endsWith(".m3u") || path.endsWith(".m3u8")
    }

    fun parseAndDescribeAddonUrl(
        rawInput: String,
        allowLocalHttp: Boolean = false,
    ): AddonSourceEntry? {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return null

        val lowerRaw = trimmed.lowercase(Locale.US)
        if (lowerRaw.startsWith("file:") ||
            lowerRaw.startsWith("javascript:") ||
            lowerRaw.startsWith("content:") ||
            lowerRaw.endsWith(".dex") ||
            lowerRaw.endsWith(".jar") ||
            lowerRaw.endsWith(".apk") ||
            lowerRaw.endsWith(".so")
        ) {
            return null
        }

        val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
        val parsed = ModuleUrlGuard.parseUrlParts(withScheme) ?: return null
        if (parsed.hasUserinfo) return null
        if (parsed.scheme != "https" && parsed.scheme != "http") return null

        val originHost = ModuleUrlGuard.normalizeHost(parsed.host)
        val ssrfReason = ModuleUrlGuard.classifySsrfHost(originHost)
        if (ssrfReason != null && !allowLocalHttp) {
            return null
        }
        if (parsed.scheme == "http" && (ssrfReason == null || !allowLocalHttp)) {
            return null
        }

        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val portSuffix = if ((parsed.scheme == "https" && parsed.effectivePort != 443) ||
            (parsed.scheme == "http" && parsed.effectivePort != 80)
        ) {
            ":${parsed.effectivePort}"
        } else {
            ""
        }
        val pathPart = uri.rawPath?.takeIf { it != "/" } ?: ""
        val normalizedUrl = "${parsed.scheme}://${originHost}$portSuffix$pathPart".trimEnd('/')

        val cleanHost = originHost.removePrefix("www.")
        if (cleanHost == "monochrome.st") {
            return AddonSourceEntry(
                id = AddonSourcesConfig.ID_MONOCHROME,
                name = "Monochrome",
                url = "https://monochrome.st",
                kind = AddonSourceKind.MONOCHROME_API,
                enabled = true,
                builtIn = true,
                description = "Lossless Hi-Fi music catalog & API (monochrome.st)",
                apiEndpointHint = "https://monochrome.st",
                originHost = "monochrome.st",
            )
        }

        if (cleanHost == "data.kouzu.in") {
            return AddonSourceEntry(
                id = AddonSourcesConfig.ID_MUZO_DATA,
                name = "Muzo Data",
                url = "https://data.kouzu.in",
                kind = AddonSourceKind.MUZO_DATA,
                enabled = true,
                builtIn = true,
                description = "Listening stats sync & OAuth PKCE data source (data.kouzu.in)",
                apiEndpointHint = "https://data.kouzu.in",
                originHost = "data.kouzu.in",
            )
        }

        if (isStaticCatalog(normalizedUrl)) {
            if (parsed.scheme != "https") return null
            val id = java.util.UUID.nameUUIDFromBytes(normalizedUrl.toByteArray())
            return AddonSourceEntry(
                id = "catalog_$id",
                name = "$cleanHost · Catalog",
                url = normalizedUrl,
                kind = AddonSourceKind.WEB_API,
                originHost = originHost,
            )
        }
        if (cleanHost == "github.com") {
            val segments = (uri.path ?: "").split('/').filter { it.isNotBlank() }
            val owner = segments.getOrNull(0)
            val repo = segments.getOrNull(1)?.removeSuffix(".git")
            val idSlug = listOfNotNull(owner, repo).joinToString("_").lowercase(Locale.US)
                .ifBlank { cleanHost }
            val displayName = if (owner != null && repo != null) {
                repo.replaceFirstChar { it.uppercase() }
            } else {
                "GitHub Source"
            }
            val apiUrl = if (owner != null && repo != null) {
                "https://api.github.com/repos/$owner/$repo"
            } else {
                normalizedUrl
            }
            return AddonSourceEntry(
                id = "custom_gh_$idSlug",
                name = displayName,
                url = normalizedUrl,
                kind = AddonSourceKind.GITHUB_MANIFEST,
                enabled = true,
                builtIn = false,
                description = if (owner != null && repo != null) {
                    "GitHub declarative source ($owner/$repo)"
                } else {
                    "GitHub catalog ($normalizedUrl)"
                },
                apiEndpointHint = apiUrl,
                originHost = cleanHost,
                declaredDomains = listOfNotNull(cleanHost, if (owner != null && repo != null) "api.github.com" else null).distinct(),
            )
        }

        val isManifestUrl = lowerRaw.endsWith("manifest.json") || lowerRaw.endsWith(".json")
        val prettyName = if (cleanHost == "flacdownloader.com") {
            "FLAC Downloader"
        } else {
            cleanHost.substringBefore('.').replaceFirstChar { it.uppercase() }
        }
        val slug = normalizedUrl
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(48)
        return AddonSourceEntry(
            id = "module_$slug",
            name = prettyName,
            url = normalizedUrl,
            kind = if (isManifestUrl) AddonSourceKind.WEB_MODULE else AddonSourceKind.WEB_API,
            enabled = true,
            builtIn = false,
            description = if (isManifestUrl) {
                "$cleanHost Web Module manifest"
            } else {
                "$cleanHost declarative catalog endpoint"
            },
            apiEndpointHint = normalizedUrl,
            originHost = originHost,
        )
    }

    /**
     * Fetches & validates a `manifest.json` Web Module through the sandboxed network stack,
     * registering its policy and initial network event in [securityRepository].
     */
    suspend fun fetchAndInstallWebModule(
        rawUrl: String,
        securityRepository: ModuleSecurityRepository,
        allowLocalHttp: Boolean,
    ): Result<AddonSourceEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val baseEntry = parseAndDescribeAddonUrl(rawUrl, allowLocalHttp)
                ?: throw IllegalArgumentException("Blocked or invalid Web Module URL (HTTPS required for public hosts)")
            val targetUrl = baseEntry.apiEndpointHint ?: baseEntry.url
            val originHost = baseEntry.originHost ?: ModuleUrlGuard.extractHostFromUrl(targetUrl).orEmpty()

            if (baseEntry.kind == AddonSourceKind.WEB_MODULE) {
                val bootstrapPolicy = SandboxPolicy(
                    moduleId = baseEntry.id,
                    originHost = originHost,
                    declaredDomains = null,
                    userApprovedHosts = emptySet(),
                    allowLocalHttp = allowLocalHttp,
                )
                val client = ModuleNetworkInterceptor.buildSandboxedClient(
                    policyProvider = { bootstrapPolicy },
                    auditRecorder = securityRepository,
                )
                val req = Request.Builder()
                    .url(targetUrl)
                    .header("Accept", "application/json")
                    .header("User-Agent", "DazzIt/1.0")
                    .build()
                val body = client.newCall(req).execute().use { resp ->
                    if (resp.code == 403) {
                        val block = resp.header("X-Dazzit-Sandbox-Block") ?: SandboxBlockCode.HOST_NOT_ALLOWLISTED.name
                        error("Blocked by module sandbox ($block)")
                    }
                    if (!resp.isSuccessful) {
                        error("Manifest HTTP ${resp.code}")
                    }
                    resp.body?.string().orEmpty()
                }
                val (manifest, parsedOrigin) = ModuleUrlGuard.parseAndValidateManifest(body, targetUrl)
                    .getOrThrow()
                val moduleId = manifest.id
                securityRepository.registerManifest(
                    moduleId = moduleId,
                    originHost = parsedOrigin,
                    manifest = manifest,
                )
                securityRepository.record(
                    moduleId = moduleId,
                    hostname = parsedOrigin,
                    path = ModuleUrlGuard.parseUrlParts(targetUrl)?.path ?: "/manifest.json",
                    httpStatus = 200,
                    verdict = AuditVerdict.ALLOWED,
                    reason = "Manifest v${manifest.version} installed",
                )
                AddonSourceEntry(
                    id = moduleId,
                    name = manifest.name,
                    url = baseEntry.url,
                    kind = AddonSourceKind.WEB_MODULE,
                    enabled = true,
                    builtIn = false,
                    description = buildString {
                        append("v${manifest.version} · $parsedOrigin")
                        if (manifest.domains != null) {
                            append(" · ${manifest.domains.size} declared hosts")
                        } else {
                            append(" · origin-only default")
                        }
                    },
                    apiEndpointHint = targetUrl,
                    manifestVersion = manifest.version,
                    originHost = parsedOrigin,
                    declaredDomains = manifest.domains,
                    searchEndpoint = manifest.resources.search,
                    streamEndpoint = manifest.resources.stream,
                    lyricsEndpoint = manifest.resources.lyrics,
                    metadataEndpoint = manifest.resources.metadata,
                )
            } else {
                securityRepository.registerManifest(
                    moduleId = baseEntry.id,
                    originHost = originHost,
                    manifest = null,
                )
                baseEntry
            }
        }
    }

    /**
     * Checks reachability & reads public JSON metadata/manifest for [entry] through the
     * Web Module sandbox interceptor so every network hop obeys allowlists and writes to
     * [ModuleSecurityRepository]'s audit log.
     */
    suspend fun probeAddonMetadata(
        entry: AddonSourceEntry,
        securityRepository: ModuleSecurityRepository? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val targetUrl = entry.apiEndpointHint?.takeIf { it.startsWith("http") } ?: entry.url
            securityRepository?.ensureModuleRegistered(entry.id, targetUrl)
            val policyProvider: () -> SandboxPolicy = {
                securityRepository?.policyFor(entry.id, entry.url, entry.declaredDomains)
                    ?: SandboxPolicy(
                        moduleId = entry.id,
                        originHost = entry.originHost
                            ?: ModuleUrlGuard.extractHostFromUrl(entry.url).orEmpty(),
                        declaredDomains = entry.declaredDomains,
                        userApprovedHosts = emptySet(),
                        allowLocalHttp = false,
                    )
            }
            val client = ModuleNetworkInterceptor.buildSandboxedClient(
                policyProvider = policyProvider,
                auditRecorder = securityRepository,
            )
            val req = Request.Builder()
                .url(targetUrl)
                .header("Accept", "application/json, text/html;q=0.9")
                .header("User-Agent", "DazzIt/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 403) {
                    val code = resp.header("X-Dazzit-Sandbox-Block") ?: "SANDBOX_BLOCKED"
                    error("Sandbox blocked request ($code · HTTP 403)")
                }
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                if (entry.kind == AddonSourceKind.WEB_MODULE && body.trimStart().startsWith("{")) {
                    val parsed = ModuleUrlGuard.parseAndValidateManifest(body, targetUrl)
                    parsed.fold(
                        onSuccess = { (manifest, origin) ->
                            securityRepository?.registerManifest(entry.id, origin, manifest)
                            "Manifest v${manifest.version} active (${manifest.domains?.size ?: 0} declared hosts)"
                        },
                        onFailure = { "Reachable (HTTP ${resp.code})" },
                    )
                } else if (entry.kind == AddonSourceKind.GITHUB_MANIFEST && body.trimStart().startsWith("{")) {
                    val json = JSONObject(body)
                    val desc = json.optString("description").take(80)
                    val stars = json.optInt("stargazers_count", 0)
                    if (desc.isNotBlank()) "$desc (★$stars)" else "GitHub repository verified (★$stars)"
                } else {
                    val contentType = resp.header("Content-Type")?.substringBefore(';').orEmpty()
                    if (contentType.contains("json", ignoreCase = true)) {
                        "JSON endpoint active (HTTP ${resp.code})"
                    } else {
                        "Reachable (HTTP ${resp.code})"
                    }
                }
            }
        }
    }

    /**
     * Source Packs: encodes a list of HTTPS add-on URLs into a portable share code
     * (`dazzit-pack://<base64url-json>`).
     */
    fun encodeSourcePack(urls: List<String>): String {
        val arr = org.json.JSONArray()
        urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { arr.put(it) }
        val encoded = android.util.Base64.encodeToString(
            arr.toString().toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
        )
        return "dazzit-pack://$encoded"
    }

    /**
     * Decodes either a `dazzit-pack://...` share code or a bulk list of URLs separated by
     * newlines, commas, or whitespace.
     */
    fun decodeSourcePack(rawInput: String): List<String> {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("dazzit-pack://", ignoreCase = true)) {
            val payload = trimmed.removePrefix("dazzit-pack://").trim()
            return runCatching {
                val bytes = android.util.Base64.decode(
                    payload,
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
                )
                val arr = org.json.JSONArray(String(bytes, Charsets.UTF_8))
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }.distinct()
            }.getOrDefault(emptyList())
        }
        return trimmed.split(Regex("[\\s,;]+"))
            .map { it.trim() }
            .filter { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
            .distinct()
    }
}
