package app.dazzit.player.hardware

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.PowerManager
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.net.openHttp
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/** The connection a clip would download over. */
enum class VideoNetwork { NONE, WIFI, METERED_WIFI, MOBILE }

internal fun videoAllowed(network: VideoNetwork, onMobile: Boolean, onMeteredWifi: Boolean): Boolean = when (network) {
    VideoNetwork.NONE -> false
    VideoNetwork.WIFI -> true
    VideoNetwork.METERED_WIFI -> onMeteredWifi
    VideoNetwork.MOBILE -> onMobile
}

/** Shared gate for moving artwork on screen, in the foreground, and on weak chipsets. */
internal fun animatedArtworkAllowed(
    enabled: Boolean,
    screenInteractive: Boolean,
    weakChipset: Boolean,
    explicitOptIn: Boolean,
): Boolean = enabled && screenInteractive && (!weakChipset || explicitOptIn)

internal fun artworkVideoPlaybackAllowed(
    enabled: Boolean,
    isPlaying: Boolean,
    screenInteractive: Boolean,
    lifecycleStarted: Boolean,
    weakChipset: Boolean,
    explicitOptIn: Boolean,
): Boolean = enabled && isPlaying && lifecycleStarted &&
    animatedArtworkAllowed(true, screenInteractive, weakChipset, explicitOptIn)

internal fun artworkVideoFetchAllowed(
    enabled: Boolean,
    mayDownload: Boolean,
    screenInteractive: Boolean,
    weakChipset: Boolean,
    explicitOptIn: Boolean,
): Boolean = mayDownload &&
    animatedArtworkAllowed(enabled, screenInteractive, weakChipset, explicitOptIn)

/**
 * Finds a Spotify Canvas already resolved by the caller, then Apple's public video preview.
 * Full videos are handled separately and never enter this cache.
 * Short clips are kept on disk, so looping one does not download it again.
 */
object ArtworkVideo {
    private const val MAX_CLIP_BYTES = 24L * 1024 * 1024
    private const val MAX_STORE_BYTES = 160L * 1024 * 1024
    private val downloads = Mutex()

    fun network(context: Context): VideoNetwork {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return VideoNetwork.NONE
        val caps = manager.getNetworkCapabilities(manager.activeNetwork) ?: return VideoNetwork.NONE
        return network(caps)
    }

    private fun network(caps: NetworkCapabilities): VideoNetwork = when {
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> VideoNetwork.NONE
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> VideoNetwork.MOBILE
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) -> VideoNetwork.WIFI
        else -> VideoNetwork.METERED_WIFI
    }

    internal suspend fun find(
        context: Context,
        track: LibraryTrack,
        awaitProbe: suspend () -> Boolean,
        mayDownload: () -> Boolean,
        isPlaying: () -> Boolean,
        resolveCanvas: suspend () -> String?,
    ): ArtworkClip? = withContext(Dispatchers.IO) {
        val saved = File(store(context), songKey(track) + ".mp4")
        fun cached(source: ClipSource) = ArtworkClip(
            source, Uri.fromFile(saved).toString(), saved.lastModified(), saved.length(),
        )
        if (saved.length() > 0L) {
            saved.setLastModified(System.currentTimeMillis())
            return@withContext cached(ClipSource.CACHE)
        }
        val allowed = awaitProbe()
        if (!allowed) return@withContext null
        // Reaching find with download allowed means Track Artwork Video was explicitly enabled.
        if (!artworkVideoFetchAllowed(
                enabled = true,
                mayDownload = allowed,
                screenInteractive = screenInteractive(context),
                weakChipset = LowEndChipsetProfile.detect(context).isWeakChipset,
                explicitOptIn = true,
            )
        ) return@withContext null
        ensureActive()
        val stillAllowed = {
            screenInteractive(context) && runCatching { mayDownload() }.getOrDefault(false)
        }
        val canvasUrl = runCatching { resolveCanvas() }.onFailure { ensureActive() }.getOrNull()
        if (!awaitProbe() || !stillAllowed()) return@withContext null
        val clip = canvasUrl ?: applePreview(track)
        if (clip != null && saveClip(context, clip, saved, awaitProbe, isPlaying, stillAllowed)) {
            return@withContext cached(if (canvasUrl == null) ClipSource.PREVIEW else ClipSource.CANVAS)
        }
        if (canvasUrl != null) alternatePreview(context, track, awaitProbe, mayDownload, isPlaying) else null
    }

    // Never hold the shared cache lock while waiting for playback to resume.
    private suspend fun saveClip(
        context: Context, url: String, saved: File, awaitProbe: suspend () -> Boolean,
        isPlaying: () -> Boolean, stillAllowed: () -> Boolean,
    ): Boolean {
        while (awaitProbe()) {
            downloads.withLock {
                if (saved.length() > 0L) return true
                if (isPlaying()) return downloadLocked(context, url, saved, stillAllowed) != null
            }
        }
        return false
    }

    // A decoder failure must never initiate another unofficial lookup or overwrite
    // a clip that might just be unsupported on this device.
    internal suspend fun alternatePreview(
        context: Context, track: LibraryTrack, awaitProbe: suspend () -> Boolean, mayDownload: () -> Boolean,
        isPlaying: () -> Boolean,
    ): ArtworkClip? = withContext(Dispatchers.IO) {
        val saved = File(store(context), songKey(track) + ".preview.mp4")
        fun preview() = ArtworkClip(ClipSource.PREVIEW, Uri.fromFile(saved).toString(), saved.lastModified(), saved.length())
        if (saved.length() > 0L) return@withContext preview()
        if (!artworkVideoFetchAllowed(true, awaitProbe(), screenInteractive(context),
                LowEndChipsetProfile.detect(context).isWeakChipset, explicitOptIn = true)
        ) return@withContext null
        val url = applePreview(track) ?: return@withContext null
        val ready = saveClip(context, url, saved, awaitProbe, isPlaying) { screenInteractive(context) && mayDownload() }
        if (ready) preview() else null
    }

    internal suspend fun discardMalformed(context: Context, track: LibraryTrack, clip: ArtworkClip) =
        withContext(Dispatchers.IO) {
            downloads.withLock {
                for (suffix in listOf(".mp4", ".preview.mp4")) {
                    val saved = File(store(context), songKey(track) + suffix)
                    if (Uri.fromFile(saved).toString() == clip.url &&
                        clip.canDiscard(ClipFailure.MALFORMED, saved.lastModified(), saved.length())
                    ) saved.delete()
                }
            }
        }

    private fun screenInteractive(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isInteractive ?: true

    /** Observe both directions, even while a local clip or the cover is showing. */
    internal fun networkPermission(context: Context, allowed: (VideoNetwork) -> Boolean) = callbackFlow<Boolean> {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val watcher = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(allowed(ArtworkVideo.network(capabilities)))
            }
            override fun onLost(network: Network) { trySend(false) }
        }
        if (manager == null || runCatching { manager.registerDefaultNetworkCallback(watcher) }.isFailure) {
            trySend(false)
            close()
            return@callbackFlow
        }
        trySend(runCatching { allowed(network(context)) }.getOrDefault(false))
        awaitClose { runCatching { manager.unregisterNetworkCallback(watcher) } }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    fun isAppleClip(url: String): Boolean = runCatching {
        val parsed = URL(url)
        parsed.protocol == "https" && (parsed.host == "video-ssl.itunes.apple.com" || parsed.host.endsWith(".mzstatic.com"))
    }.getOrDefault(false)

    private fun applePreview(track: LibraryTrack): String? {
        val term = URLEncoder.encode("${track.artist} ${track.title}", "UTF-8")
        val connection = openHttp(URL("https://itunes.apple.com/search?term=$term&entity=musicVideo&limit=10"))
        return try {
            connection.connectTimeout = 4_000
            connection.readTimeout = 6_000
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            pickPreview(connection.inputStream.bufferedReader().use { it.readText() }, track.title, track.artist)
        } catch (_: IOException) {
            null
        } finally {
            connection.disconnect()
        }
    }

    internal fun pickPreview(body: String, title: String, artist: String): String? {
        val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return null
        return (0 until results.length()).firstNotNullOfOrNull { index ->
            val item = results.optJSONObject(index) ?: return@firstNotNullOfOrNull null
            val name = item.optString("trackName")
            item.optString("previewUrl").takeIf {
                isAppleClip(it) && sameVersion(title, name) && LyricsResolver.evaluateMetadataMatch(
                    expectedTitle = plainVideoTitle(title),
                    expectedArtist = artist,
                    expectedDurationSec = null,
                    candidateTitle = plainVideoTitle(name),
                    candidateArtist = item.optString("artistName"),
                    candidateDurationSec = null,
                ).matched
            }
        }
    }

    private suspend fun downloadLocked(
        context: Context, url: String, target: File, mayDownload: () -> Boolean,
    ): String? {
        if (!mayDownload()) return null
        val part = File(target.path + ".part")
        val connection = try { openHttp(URL(url)) } catch (_: IOException) { return null }
        return try {
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            if (connection.responseCode != HttpURLConnection.HTTP_OK || connection.contentLengthLong > MAX_CLIP_BYTES) return null
            var total = 0L
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        if (!mayDownload()) return null
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_CLIP_BYTES) return null
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (total == 0L || !part.renameTo(target)) return null
            trim(store(context), keep = target)
            Uri.fromFile(target).toString()
        } catch (_: IOException) {
            null
        } finally {
            part.delete()
            connection.disconnect()
        }
    }

    private fun store(context: Context) = File(context.cacheDir, "artwork_video").apply { mkdirs() }

    private fun trim(folder: File, keep: File) {
        val files = folder.listFiles { file -> file.name.endsWith(".mp4") }.orEmpty().sortedByDescending { it.lastModified() }
        var total = 0L
        files.forEach { file ->
            total += file.length()
            if (total > MAX_STORE_BYTES && file != keep) file.delete()
        }
    }

    private fun songKey(track: LibraryTrack): String =
        MessageDigest.getInstance("SHA-256").digest("${track.artist}\n${track.title}".lowercase().toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
}

private val VIDEO_NOISE = Regex(
    """\s*[(\[](?:official|music|video|hd|4k|remaster(?:ed)?|feat\.?|ft\.?|with|explicit|clean)[^)\]]*[)\]]""",
    RegexOption.IGNORE_CASE,
)
private val VERSION_WORDS = Regex(
    """\b(live|lyrics?|audio|cover|karaoke|remix|instrumental|visuali[sz]er|slowed|sped|reverb|acoustic|reaction|teaser|trailer|behind|making)\b""",
    RegexOption.IGNORE_CASE,
)

internal fun plainVideoTitle(title: String): String = VIDEO_NOISE.replace(title, "").trim()

/** A live, lyric or remix video is wrong for the studio song, and the other way round. */
internal fun sameVersion(song: String, video: String): Boolean {
    fun words(text: String) = VERSION_WORDS.findAll(text).map { it.value.lowercase() }.toSet()
    return words(video) == words(song)
}
