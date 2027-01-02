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
    val manualDownloadUrl: String = "",
    /** False when releasePageUrl points to a release page instead of the device's APK. */
    val hasCompatibleApk: Boolean = false,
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

    /** The channel the listener picked, or null while it still follows the installed build. */
    fun chosenChannel(context: Context): UpdateChannel? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_CHANNEL, null)
            ?.let { id -> UpdateChannel.entries.firstOrNull { it.id == id } }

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

    private val releaseTag = Regex("""v?\d+\.\d+\.\d+(?:-(nightly|beta)\.[1-9])?""", RegexOption.IGNORE_CASE)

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

    internal fun compatibleApk(release: GitHubReleasePayload, abis: List<String>): GitHubReleaseAsset? {
        for (abi in abis) {
            val variant = when (abi) {
                "arm64-v8a" -> "armv8"
                "armeabi-v7a" -> "armv7"
                else -> continue
            }
            val name = "DazzIt.-${release.tag_name}-$variant-Android8+.apk"
            release.assets.singleOrNull { it.name == name }?.let { return it }
        }
        return null
    }

    class AddOnDownload(val version: String, val url: String, val sha256: String)

    private val addOnFile = Regex("DazzIt\\.-YouTube-AddOn-v(\\d+\\.\\d+\\.\\d+)\\.apk")

    /** The newest YouTube add-on in this channel's releases. Not every release carries one. */
    internal fun newestAddOn(releases: List<GitHubReleasePayload>, channel: UpdateChannel): AddOnDownload? =
        releases.filter { newest(listOf(it), channel) != null }.flatMap { it.assets }.mapNotNull { asset ->
            val version = addOnFile.matchEntire(asset.name)?.groupValues?.get(1) ?: return@mapNotNull null
            AddOnDownload(version, asset.browser_download_url, sha256(asset))
        }.maxWithOrNull(compareBy<AddOnDownload, String>(::compareSemver) { it.version })

    suspend fun newestAddOn(repoSlug: String, channel: UpdateChannel): Result<AddOnDownload?> =
        withContext(Dispatchers.IO) { runCatching { newestAddOn(releases(normalizeSlug(repoSlug).ifEmpty { DEFAULT_REPO_SLUG }), channel) } }

    private fun sha256(asset: GitHubReleaseAsset?) =
        asset?.digest.orEmpty().takeIf { it.startsWith("sha256:", true) }?.substringAfter(':').orEmpty()

    private class Listing(val slug: String, val at: Long, val releases: List<GitHubReleasePayload>)
    @Volatile private var listing: Listing? = null

    /** The app and its add-on ask together at startup, so an answer serves both for a minute. */
    @Synchronized private fun releases(slug: String): List<GitHubReleasePayload> {
        val now = android.os.SystemClock.elapsedRealtime()
        listing?.takeIf { it.slug == slug && now - it.at < 60_000 }?.let { return it.releases }
        return fetchReleases(slug).also { listing = Listing(slug, now, it) }
    }

    private fun fetchReleases(slug: String): List<GitHubReleasePayload> {
        val url = "https://api.github.com/repos/$slug/releases?per_page=100"
        val conn = app.dazzit.player.net.openHttp(URL(url)).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Dazzit-Android-Updater")
        }
        val body = try {
            val code = conn.responseCode
            if (code !in 200..299) error("GitHub Releases returned HTTP $code for $slug")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        return json.decodeFromString(body)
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
            val payload = newest(releases(slug), channel) ?: return@runCatching CheckedUpdateResult(
                updateAvailable = false,
                latestVersion = currentVersion,
                releaseTitle = "No ${channel.label} release yet",
                changelogMarkdown = "No releases are available for this channel.",
                releasePageUrl = "https://github.com/$slug/releases",
                publishedAt = "",
                suppressedByPreference = false,
            )
            val version = payload.tag_name.ifBlank { payload.name }.trim()
            val isNewer = compareSemver(version, currentVersion) > 0
            val suppressed = isNewer && !shouldPromptUser(version, currentVersion, neverRemindVersion, snoozedUntilMs)
            val apk = compatibleApk(payload, Build.SUPPORTED_ABIS.toList())
            val apkUrl = apk?.browser_download_url.orEmpty()
            CheckedUpdateResult(
                updateAvailable = isNewer,
                latestVersion = version,
                releaseTitle = payload.name.ifBlank { version },
                changelogMarkdown = payload.body.ifBlank { "No changelog notes provided." },
                releasePageUrl = apkUrl.ifBlank { payload.html_url },
                manualDownloadUrl = "https://github.com/$slug/releases/tag/$version",
                publishedAt = payload.published_at.take(10),
                suppressedByPreference = suppressed,
                apkSha256 = sha256(apk),
                hasCompatibleApk = apkUrl.isNotBlank(),
            )
        }
    }
}
