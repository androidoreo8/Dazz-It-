package app.dazzit.player.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class GitHubReleaseAsset(
    val name: String = "",
    val browser_download_url: String = "",
)

@Serializable
data class GitHubReleasePayload(
    val tag_name: String = "",
    val name: String = "",
    val body: String = "",
    val html_url: String = "",
    val published_at: String = "",
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GitHubReleaseAsset> = emptyList(),
)

data class CheckedUpdateResult(
    val updateAvailable: Boolean,
    val latestVersion: String,
    val releaseTitle: String,
    val changelogMarkdown: String,
    val releasePageUrl: String,
    val publishedAt: String,
    val suppressedByPreference: Boolean,
)

/**
 * Fetches release tags and changelogs from the GitHub Releases REST API using a
 * configurable `owner/repo` slug. Strictly Play-compliant: opens the release page or
 * APK URL via system intent — never downloads/executes dynamic code inside the app.
 */
object GitHubReleaseUpdater {
    private val json = Json { ignoreUnknownKeys = true }

    fun normalizeSlug(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .trim('/')
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else ""
    }

    /**
     * Compare two semantic version strings (e.g. "v1.2.0" vs "1.1.9").
     * Returns positive if [candidate] > [current], 0 if equal, negative otherwise.
     */
    fun compareSemver(candidate: String, current: String): Int {
        val a = parseVersionParts(candidate)
        val b = parseVersionParts(current)
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val core = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        return core.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }

    fun shouldPromptUser(
        latestVersion: String,
        currentVersion: String,
        neverRemindVersion: String,
        snoozedUntilMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (compareSemver(latestVersion, currentVersion) <= 0) return false
        if (neverRemindVersion.isNotBlank() && compareSemver(latestVersion, neverRemindVersion) <= 0) {
            return false
        }
        if (snoozedUntilMs > nowMs) return false
        return true
    }

    suspend fun checkLatestRelease(
        repoSlug: String,
        currentVersion: String,
        neverRemindVersion: String,
        snoozedUntilMs: Long,
    ): Result<CheckedUpdateResult> = withContext(Dispatchers.IO) {
        val slug = normalizeSlug(repoSlug)
        if (slug.isEmpty()) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter a GitHub repository slug (owner/repo)."),
            )
        }
        runCatching {
            val endpoint = URL("https://api.github.com/repos/$slug/releases/latest")
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Dazzit-Android-Updater")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                error("GitHub Releases returned HTTP $code for $slug")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val payload = json.decodeFromString<GitHubReleasePayload>(body)
            val version = payload.tag_name.ifBlank { payload.name }.trim()
            val isNewer = compareSemver(version, currentVersion) > 0
            val suppressed = isNewer && !shouldPromptUser(
                latestVersion = version,
                currentVersion = currentVersion,
                neverRemindVersion = neverRemindVersion,
                snoozedUntilMs = snoozedUntilMs,
            )
            val apkUrl = payload.assets
                .firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                ?.browser_download_url
                .orEmpty()
            CheckedUpdateResult(
                updateAvailable = isNewer,
                latestVersion = version,
                releaseTitle = payload.name.ifBlank { version },
                changelogMarkdown = payload.body.ifBlank { "No changelog notes provided." },
                releasePageUrl = apkUrl.ifBlank { payload.html_url },
                publishedAt = payload.published_at.take(10),
                suppressedByPreference = suppressed,
            )
        }
    }
}
