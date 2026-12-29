package app.dazzit.player.core

import android.content.Context
import android.os.Build
import app.dazzit.player.BuildConfig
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
    val digest: String? = null,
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
    val apkSha256: String = "",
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
 * Fetches release metadata from GitHub Releases REST API (Play-compliant: links only).
 */
object GitHubReleaseUpdater {
    const val DEFAULT_REPO_SLUG = "androidoreo8/Dazz-It-"
    private const val PREFS_NAME = "dazzit_updater_prefs"
    private const val KEY_CHANNEL = "update_channel"
    private val json = Json { ignoreUnknownKeys = true }

    fun loadChannel(context: Context): UpdateChannel {
        val v = BuildConfig.VERSION_NAME
        val defaultChannel = when {
            v.contains("nightly", true) -> UpdateChannel.NIGHTLY
            v.contains("beta", true) -> UpdateChannel.BETA
            else -> UpdateChannel.STABLE
        }
        return UpdateChannel.fromId(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_CHANNEL, defaultChannel.id),
        )
    }

    fun saveChannel(context: Context, channel: UpdateChannel) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY_CHANNEL, channel.id).apply()
    }

    fun normalizeSlug(raw: String): String {
        val parts = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .trim('/')
            .split('/')
            .filter { it.isNotBlank() }
        return if (parts.size >= 2) "${parts[0]}/${parts[1]}" else ""
    }

    /** Returns >0 if [candidate] > [current], 0 if equal, <0 otherwise. */
    fun compareSemver(candidate: String, current: String): Int {
        val (aCore, aPre) = parseVersion(candidate)
        val (bCore, bPre) = parseVersion(current)
        for (i in 0 until maxOf(aCore.size, bCore.size)) {
            val cmp = aCore.getOrElse(i) { 0 }.compareTo(bCore.getOrElse(i) { 0 })
            if (cmp != 0) return cmp
        }
        if (aPre.isEmpty() || bPre.isEmpty()) return aPre.isEmpty().compareTo(bPre.isEmpty())
        for (i in 0 until maxOf(aPre.size, bPre.size)) {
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

    private fun parseVersion(raw: String): Pair<List<Int>, List<String>> {
        val stripped = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val core = stripped.substringBefore('-').split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pre = stripped.substringAfter('-', "").split('.').filter { it.isNotBlank() }
        return core to pre
    }

    fun shouldPromptUser(
        latestVersion: String,
        currentVersion: String,
        neverRemindVersion: String,
        snoozedUntilMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean =
        compareSemver(latestVersion, currentVersion) > 0 &&
            (neverRemindVersion.isBlank() || compareSemver(latestVersion, neverRemindVersion) > 0) &&
            snoozedUntilMs <= nowMs

    private val releaseTag = Regex("""v?\d+\.\d+\.\d+(?:-(nightly|beta)\.\d+)?""", RegexOption.IGNORE_CASE)

    /** The newest release this channel may offer. Each channel also gets anything steadier that is newer. */
    fun newest(releases: List<GitHubReleasePayload>, channel: UpdateChannel): GitHubReleasePayload? =
        releases.filter { release ->
            val tag = releaseTag.matchEntire(release.tag_name.trim())
            !release.draft && tag != null && when (tag.groupValues[1].lowercase()) {
                "" -> !release.prerelease
                "beta" -> channel != UpdateChannel.STABLE
                else -> channel == UpdateChannel.NIGHTLY
            }
        }.maxWithOrNull(compareBy<GitHubReleasePayload, String>(::compareSemver) { it.tag_name })

    suspend fun checkLatestRelease(
        repoSlug: String,
        currentVersion: String,
        neverRemindVersion: String,
        snoozedUntilMs: Long,
        channel: UpdateChannel = UpdateChannel.STABLE,
    ): Result<CheckedUpdateResult> = withContext(Dispatchers.IO) {
        val slug = normalizeSlug(repoSlug).ifEmpty { DEFAULT_REPO_SLUG }
        runCatching {
            val url = if (channel == UpdateChannel.STABLE) {
                "https://api.github.com/repos/$slug/releases/latest"
            } else {
                "https://api.github.com/repos/$slug/releases?per_page=100"
            }
            val conn = app.dazzit.player.net.openHttp(URL(url)).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Dazzit-Android-Updater")
            }
            val body = try {
                val code = conn.responseCode
                if (code == 404 && channel == UpdateChannel.STABLE) {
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
                if (code !in 200..299) error("GitHub Releases returned HTTP $code for $slug")
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val releases = if (channel == UpdateChannel.STABLE) listOf(json.decodeFromString<GitHubReleasePayload>(body))
                else json.decodeFromString<List<GitHubReleasePayload>>(body)
            val payload = newest(releases, channel) ?: error("No ${channel.label} release yet")
            val version = payload.tag_name.ifBlank { payload.name }.trim()
            val isNewer = compareSemver(version, currentVersion) > 0
            val suppressed = isNewer && !shouldPromptUser(version, currentVersion, neverRemindVersion, snoozedUntilMs)
            val isArm64 = Build.SUPPORTED_ABIS.any { it.contains("arm64", true) }
            val apkAssets = payload.assets.filter { it.name.endsWith(".apk", true) }
            val apk =
                if (isArm64) apkAssets.firstOrNull { it.name.contains("armv8", true) || it.name.contains("arm64", true) }
                else apkAssets.firstOrNull { it.name.contains("armv7", true) || it.name.contains("armeabi", true) }
            val apkUrl = apk?.browser_download_url.orEmpty()
            CheckedUpdateResult(
                updateAvailable = isNewer,
                latestVersion = version,
                releaseTitle = payload.name.ifBlank { version },
                changelogMarkdown = payload.body.ifBlank { "No changelog notes provided." },
                releasePageUrl = apkUrl.ifBlank { payload.html_url },
                publishedAt = payload.published_at.take(10),
                suppressedByPreference = suppressed,
                apkSha256 = apk?.digest.orEmpty().takeIf { it.startsWith("sha256:", true) }?.substringAfter(':').orEmpty(),
            )
        }
    }
}
