package app.dazzit.player.hardware

import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourceKind
import app.dazzit.player.data.AddonSourcesConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Declarative addon source resolver & URL descriptor for Streaming Settings.
 *
 * Strictly Google Play compliant: parses only declarative HTTPS metadata/catalog descriptors
 * and JSON endpoints — never downloads, loads, or executes `.dex`, `.jar`, `.apk`, or `.so` binaries.
 */
object AddonSourceManager {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /**
     * Parses and validates a user-entered URL into a declarative [AddonSourceEntry].
     * Returns null if malformed, non-HTTP(S), or pointing at executable binary packages.
     */
    fun parseAndDescribeAddonUrl(rawInput: String): AddonSourceEntry? {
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

        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase(Locale.US)?.takeIf { it.contains('.') } ?: return null
        val normalizedUrl = "${scheme}://${host}${uri.rawPath?.takeIf { it != "/" } ?: ""}".trimEnd('/')

        val cleanHost = host.removePrefix("www.")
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
            )
        }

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
            id = "custom_$slug",
            name = prettyName,
            url = normalizedUrl,
            kind = AddonSourceKind.WEB_API,
            enabled = true,
            builtIn = false,
            description = "$cleanHost declarative catalog endpoint",
            apiEndpointHint = normalizedUrl,
        )
    }

    /**
     * Checks reachability & reads public JSON metadata/title for [entry] over HTTPS.
     */
    suspend fun probeAddonMetadata(entry: AddonSourceEntry): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val targetUrl = entry.apiEndpointHint?.takeIf { it.startsWith("http") } ?: entry.url
            val req = Request.Builder()
                .url(targetUrl)
                .header("Accept", "application/json, text/html;q=0.9")
                .header("User-Agent", "DazzIt/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                if (entry.kind == AddonSourceKind.GITHUB_MANIFEST && body.trimStart().startsWith("{")) {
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
}
