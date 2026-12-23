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

enum class UpdateChannel(val id: String, val label: String) {
    STABLE("stable", "Stable"),
    BETA("beta", "Beta"),
    NIGHTLY("nightly", "Nightly"),
    ;

    companion object {
        fun fromId(raw: String?): UpdateChannel =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: STABLE
    }
}

/**
 * Fetches release tags and changelogs from the GitHub Releases REST API using a
 * configurable `owner/repo` slug. Strictly Play-compliant: opens the release page or
 * APK URL via system intent — never downloads/executes dynamic code inside the app.
 */
object GitHubReleaseUpdater {
    const val DEFAULT_REPO_SLUG = "androidoreo8/Dazz-It-"
    private const val PREFS_NAME = "dazzit_updater_prefs"
    private const val KEY_CHANNEL = "update_channel"
    private val json = Json { ignoreUnknownKeys = true }

    fun loadChannel(context: android.content.Context): UpdateChannel {
        val prefs = context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val defaultChannel = when {
            app.dazzit.player.BuildConfig.VERSION_NAME.contains("nightly", ignoreCase = true) -> UpdateChannel.NIGHTLY
            app.dazzit.player.BuildConfig.VERSION_NAME.contains("beta", ignoreCase = true) -> UpdateChannel.BETA
            else -> UpdateChannel.STABLE
        }
        return UpdateChannel.fromId(prefs.getString(KEY_CHANNEL, defaultChannel.id))
    }

    fun saveChannel(context: android.content.Context, channel: UpdateChannel) {
        context.getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CHANNEL, channel.id)
            .apply()
    }

    fun normalizeSlug(raw: String): String {
        val cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .trim('/')
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else ""
    }

    /**
     * Compare two semantic version strings including pre-release suffixes
     * (e.g. "v1.0.1-beta.2" > "1.0.1-beta.1", "1.0.1" > "1.0.1-beta.2").
     * Returns positive if [candidate] > [current], 0 if equal, negative otherwise.
     */
    fun compareSemver(candidate: String, current: String): Int {
        val (aCore, aPre) = parseVersionAndPrerelease(candidate)
        val (bCore, bPre) = parseVersionAndPrerelease(current)
        val maxLen = maxOf(aCore.size, bCore.size)
        for (i in 0 until maxLen) {
            val av = aCore.getOrElse(i) { 0 }
            val bv = bCore.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        // Core versions equal: stable (no prerelease) > prerelease
        if (aPre.isEmpty() && bPre.isEmpty()) return 0
        if (aPre.isEmpty()) return 1
        if (bPre.isEmpty()) return -1
        val maxPre = maxOf(aPre.size, bPre.size)
        for (i in 0 until maxPre) {
            val ap = aPre.getOrNull(i) ?: return -1
            val bp = bPre.getOrNull(i) ?: return 1
            val aNum = ap.toIntOrNull()
            val bNum = bp.toIntOrNull()
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1
                bNum != null -> 1
                else -> ap.compareTo(bp, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    private fun parseVersionAndPrerelease(raw: String): Pair<List<Int>, List<String>> {
        val stripped = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('+')
        val coreStr = stripped.substringBefore('-')
        val preStr = if (stripped.contains('-')) stripped.substringAfter('-') else ""
        val core = coreStr.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pre = if (preStr.isBlank()) emptyList() else preStr.split('.').filter { it.isNotBlank() }
        return core to pre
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
        channel: UpdateChannel = UpdateChannel.STABLE,
    ): Result<CheckedUpdateResult> = withContext(Dispatchers.IO) {
        val slug = normalizeSlug(repoSlug).ifEmpty { DEFAULT_REPO_SLUG }
        runCatching {
            val endpointUrl = if (channel == UpdateChannel.STABLE) {
                "https://api.github.com/repos/$slug/releases/latest"
            } else {
                "https://api.github.com/repos/$slug/releases?per_page=50"
            }
            val endpoint = URL(endpointUrl)
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Dazzit-Android-Updater")
            }
            val code = conn.responseCode
            if (code == 404 && channel == UpdateChannel.STABLE) {
                conn.disconnect()
                return@runCatching CheckedUpdateResult(
                    updateAvailable = false,
                    latestVersion = currentVersion,
                    releaseTitle = "No Stable release yet",
                    changelogMarkdown = "Only pre-releases are currently published. Switch to Beta to check for pre-releases.",
                    releasePageUrl = "https://github.com/$slug/releases",
                    publishedAt = "",
                    suppressedByPreference = false,
                )
            }
            if (code !in 200..299) {
                conn.disconnect()
                error("GitHub Releases returned HTTP $code for $slug")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val payload = if (channel == UpdateChannel.STABLE) {
                json.decodeFromString<GitHubReleasePayload>(body)
            } else {
                val list = json.decodeFromString<List<GitHubReleasePayload>>(body).filterNot { it.draft }
                when (channel) {
                    UpdateChannel.NIGHTLY -> list.filter { rel ->
                        val t = rel.tag_name.lowercase()
                        t.contains("nightly") || t.contains("canary") || t.contains("dev")
                    }.maxWithOrNull { a, b -> compareSemver(a.tag_name, b.tag_name) }
                        ?: list.maxWithOrNull { a, b -> compareSemver(a.tag_name, b.tag_name) }
                    else -> list.maxWithOrNull { a, b -> compareSemver(a.tag_name, b.tag_name) }
                } ?: error("No ${channel.label} releases found for $slug")
            }
            val version = payload.tag_name.ifBlank { payload.name }.trim()
            val isNewer = compareSemver(version, currentVersion) > 0
            val suppressed = isNewer && !shouldPromptUser(
                latestVersion = version,
                currentVersion = currentVersion,
                neverRemindVersion = neverRemindVersion,
                snoozedUntilMs = snoozedUntilMs,
            )
            val isArm64 = android.os.Build.SUPPORTED_ABIS.any { it.contains("arm64", ignoreCase = true) }
            val apkAssets = payload.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
            val apkUrl = (
                if (isArm64) apkAssets.firstOrNull { it.name.contains("armv8", true) || it.name.contains("arm64", true) }
                else apkAssets.firstOrNull { it.name.contains("armv7", true) || it.name.contains("armeabi", true) }
                ?: apkAssets.firstOrNull()
                )?.browser_download_url.orEmpty()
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
