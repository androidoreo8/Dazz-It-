package app.dazzit.player.hardware

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.data.AddonSourceKind
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.data.StorageVisibilityMode
import app.dazzit.player.data.UserSettings
import app.dazzit.player.net.useCancellableResponse
import app.dazzit.player.sandbox.ModuleNetworkInterceptor
import app.dazzit.player.stream.Resolver
import app.dazzit.player.stream.StreamAttempt
import app.dazzit.player.stream.isYouTubeDenial
import app.dazzit.player.stream.SongCache
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.stream.YouTubeAccessDenied
import app.dazzit.player.stream.throwIfCancelledOrRefused
import app.dazzit.player.stream.searchCatalogueRanked
import app.dazzit.player.stream.connect
import app.dazzit.player.stream.resolveStream
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URLEncoder
import java.util.Locale

data class StreamDownloadCandidate(
    val sourceLabel: String,
    val url: String,
    val codec: LocalCodec,
    val sampleRate: Int,
    val bitDepth: Int,
    val bitrateKbps: Int,
    val mimeType: String,
    val fileExtension: String,
    val moduleId: String? = null,
    val headers: Map<String, String> = emptyMap(),
) {
    override fun toString() = "StreamDownloadCandidate(codec=$codec, bitrateKbps=$bitrateKbps)"
}

internal class DownloadDenied : IOException("A download module declined the request. Try again later.")

data class StorageLocationsSummary(
    val visibilityMode: StorageVisibilityMode,
    val cacheDisplayPath: String,
    val cacheBytes: Long,
    val cacheItemCount: Int,
    val downloadDisplayPath: String,
    val downloadBytes: Long,
    val downloadItemCount: Int,
    val coverCacheBytes: Long = 0L,
    val onlineCoverCacheBytes: Long = 0L,
    val lyricsCacheBytes: Long = 0L,
    val artworkVideoCacheBytes: Long = 0L,
)

data class DownloadTrackResult(
    val succeeded: Boolean,
    val savedTrack: LibraryTrack? = null,
    val qualityLabel: String = "",
    val destinationDisplay: String = "",
    val bundledArt: Boolean = false,
    val bundledMetadata: Boolean = false,
    val bundledLyrics: Boolean = false,
    val message: String = "",
)

/**
 * High-quality streamed track downloader & storage inspector.
 *
 * - Negotiates the highest available audio quality across enabled Web Modules (strictly
 *   enforcing [ModuleNetworkInterceptor] / [app.dazzit.player.sandbox.ModuleUrlGuard]) plus
 *   Monochrome Hi-Fi and YouTube Music.
 * - Supports **Hidden (App Data)** storage (`filesDir/downloads`) and **Shown in Storage**
 *   (`MediaStore.Audio.Media` -> `Music/Dazzit` or user-selected SAF tree URI) in full
 *   compliance with Google Play scoped-storage guidelines.
 * - Optionally bundles Album Art, Metadata Tags, and Lyrics according to [UserSettings].
 */
object StreamDownloadManager {

    private const val HIDDEN_DOWNLOADS_DIR = "downloads"
    private const val MAX_AUDIO_DOWNLOAD_BYTES = 512L * 1024L * 1024L
    private const val MAX_COVER_BYTES = 12L * 1024L * 1024L

    fun hiddenDownloadsDir(context: Context): File =
        File(context.filesDir, HIDDEN_DOWNLOADS_DIR).apply { if (!exists()) mkdirs() }

    fun hiddenCacheDir(context: Context): File =
        File(context.cacheDir, "songs").apply { if (!exists()) mkdirs() }

    /**
     * Deterministic quality ranking favoring DSD > Hi-Res Lossless > CD Lossless > High-bitrate Lossy.
     */
    fun qualityRankScore(candidate: StreamDownloadCandidate, preferCd: Boolean = false): Int {
        if (preferCd) {
            val dsd = candidate.codec.isDsd() || (candidate.bitDepth == 1 && candidate.sampleRate >= 2_822_400)
            // CD first, then the smallest Hi-Res file, then DSD. Lossy files still come last.
            if (dsd) return 2_300
            if (candidate.codec.isLossless()) {
                val size = candidate.bitDepth * (candidate.sampleRate / 1000)
                return if (candidate.bitDepth <= 16 && candidate.sampleRate <= 48_000) 20_000 + size
                else 15_000 - size.coerceAtMost(12_600)
            }
        }
        if (candidate.codec.isDsd() || (candidate.bitDepth == 1 && candidate.sampleRate >= 2_822_400)) {
            return 10_000 + (candidate.sampleRate / 10_000)
        }
        if (candidate.codec.isLossless()) {
            val isHiRes = candidate.bitDepth >= 24 || candidate.sampleRate > 48_000
            val base = if (isHiRes) 8_000 else 6_000
            return base + candidate.bitDepth * 40 + (candidate.sampleRate / 1000)
        }
        val codecBonus = when (candidate.codec) {
            LocalCodec.OPUS -> 160
            LocalCodec.AAC -> 120
            LocalCodec.OGG -> 100
            else -> 60
        }
        return 1_000 + candidate.bitrateKbps.coerceAtLeast(0) * 3 + codecBonus
    }

    fun selectBestDownloadCandidate(
        candidates: List<StreamDownloadCandidate>,
        preferCd: Boolean = false,
    ): StreamDownloadCandidate? =
        candidates
            .filter { it.url.startsWith("https://") || it.url.startsWith("http://") }
            .maxByOrNull { qualityRankScore(it, preferCd) }

    fun formatByteSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1_000_000_000L -> String.format(Locale.US, "%.2f GB", safe / 1_000_000_000.0)
            safe >= 1_000_000L -> String.format(Locale.US, "%.1f MB", safe / 1_000_000.0)
            safe >= 1_000L -> String.format(Locale.US, "%.1f KB", safe / 1_000.0)
            else -> "$safe B"
        }
    }

    fun inspectStorageLocations(
        context: Context,
        settings: UserSettings,
    ): StorageLocationsSummary {
        val cacheDir = File(context.cacheDir, "songs")
        val cacheEntries = cacheDir.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
        val cacheBytes = cacheEntries.sumOf { dirSize(it) }

        val hiddenDlDir = File(context.filesDir, HIDDEN_DOWNLOADS_DIR)
        val hiddenFiles = hiddenDlDir.listFiles().orEmpty().filter { it.isFile && isAudioExtension(it.extension) }
        val hiddenBytes = hiddenFiles.sumOf { it.length() }

        val cacheDisplay = when {
            !settings.customCacheFolderUri.isNullOrBlank() ->
                "Custom Folder (${friendlyUriLabel(settings.customCacheFolderUri)})"
            settings.storageVisibilityMode == StorageVisibilityMode.PUBLIC_STORAGE ->
                "External App Cache (Android/data/${context.packageName}/cache/songs)"
            else ->
                "App Data (Hidden) · internal/cache/songs"
        }

        val downloadDisplay = when {
            settings.storageVisibilityMode == StorageVisibilityMode.HIDDEN_APP_DATA ->
                "App Data (Hidden) · internal/downloads"
            !settings.customDownloadFolderUri.isNullOrBlank() ->
                "Shown in Storage · ${friendlyUriLabel(settings.customDownloadFolderUri)}"
            else ->
                "Shown in Storage · Music/Dazzit"
        }

        return StorageLocationsSummary(
            visibilityMode = settings.storageVisibilityMode,
            cacheDisplayPath = cacheDisplay,
            cacheBytes = cacheBytes,
            cacheItemCount = cacheEntries.size,
            downloadDisplayPath = downloadDisplay,
            downloadBytes = hiddenBytes,
            downloadItemCount = hiddenFiles.size,
            coverCacheBytes = dirSize(File(context.cacheDir, "artwork_cache")),
            onlineCoverCacheBytes = dirSize(File(context.cacheDir, "artwork_auto_online")),
            lyricsCacheBytes = dirSize(File(context.cacheDir, "lyrics_cache")),
            artworkVideoCacheBytes = dirSize(File(context.cacheDir, "artwork_video")),
        )
    }

    fun loadHiddenDownloadedTracks(context: Context): List<LibraryTrack> {
        val dir = File(context.filesDir, HIDDEN_DOWNLOADS_DIR)
        if (!dir.exists()) return emptyList()
        val files = dir.listFiles().orEmpty()
            .filter { it.isFile && isAudioExtension(it.extension) && it.length() > 0L }
            .sortedByDescending { it.lastModified() }
        return files.mapNotNull { file ->
            runCatching {
                val metaFile = File(dir, "${file.nameWithoutExtension}.dazzit.json")
                val meta = if (metaFile.exists()) runCatching { JSONObject(metaFile.readText()) }.getOrNull() else null
                val codec = meta?.optString("codec")?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { LocalCodec.valueOf(it) }.getOrNull() }
                    ?: LocalCodec.fromMimeOrExtension(null, file.name)
                val sampleRate = meta?.optInt("sampleRate", 48_000)?.takeIf { it > 0 } ?: 48_000
                val bitDepth = meta?.optInt("bitDepth", if (codec.isLossless()) 16 else 16)?.takeIf { it > 0 } ?: 16
                val channels = meta?.optInt("channels", 2)?.takeIf { it > 0 } ?: 2
                val durationMs = meta?.optLong("durationMs", 0L) ?: 0L
                val kbps = meta?.optInt("bitrateKbps", 0) ?: 0
                val title = meta?.optString("title")?.takeIf { it.isNotBlank() }
                    ?: file.nameWithoutExtension.substringAfter(" - ", file.nameWithoutExtension)
                val artist = meta?.optString("artist")?.takeIf { it.isNotBlank() }
                    ?: file.nameWithoutExtension.substringBefore(" - ", "Unknown Artist")
                val album = meta?.optString("album").orEmpty()
                val coverFile = File(dir, "${file.nameWithoutExtension}.jpg")
                val coverUrl = if (coverFile.exists()) Uri.fromFile(coverFile).toString()
                else meta?.optString("coverUrl").orEmpty()
                LibraryTrack(
                    id = "dl:${file.nameWithoutExtension}",
                    title = title,
                    artist = artist,
                    album = album,
                    codec = codec,
                    format = AudioFormat(sampleRate, bitDepth, channels),
                    durationMs = durationMs,
                    bitrateKbps = kbps,
                    uri = Uri.fromFile(file),
                    videoId = meta?.optString("videoId")?.takeIf { it.isNotBlank() },
                    coverUrl = coverUrl,
                    addedAtMs = file.lastModified(),
                )
            }.getOrNull()
        }
    }

    // Optional providers and storage fallbacks may fail independently. A cancelled session
    // must never be treated as a provider miss, even when a closed socket throws IOException.
    private inline fun <T> CoroutineScope.downloadAttempt(block: () -> T): Result<T> {
        ensureActive()
        val result = runCatching(block)
        ensureActive()
        result.exceptionOrNull()?.let {
            if (it is DownloadDenied) throw it
            it.throwIfCancelledOrRefused()
        }
        return result
    }

    /**
     * Downloads [track] in the highest quality available across enabled Web Modules and
     * YouTube Music, optionally embedding/bundling cover art, metadata tags, and lyrics.
     */
    internal suspend fun downloadTrack(
        context: Context,
        track: LibraryTrack,
        settings: UserSettings,
        streamSettings: StreamSettings,
        attempt: StreamAttempt,
        securityRepository: ModuleSecurityRepository,
        folder: DownloadFolder? = null,
    ): DownloadTrackResult = withContext(Dispatchers.IO) {
        downloadAttempt {
            attempt.checkCurrent()
            val candidates = collectDownloadCandidates(
                track = track,
                settings = settings,
                streamSettings = streamSettings,
                attempt = attempt,
                securityRepository = securityRepository,
            )
            val best = selectBestDownloadCandidate(candidates, settings.preferCdQuality)
                ?: return@withContext DownloadTrackResult(
                    succeeded = false,
                    message = "No downloadable stream available for ${track.title}",
                )

            withDownloadFile(context.cacheDir, best.fileExtension) { tempAudio ->
                downloadBytesToFile(
                    candidate = best,
                    destFile = tempAudio,
                    attempt = attempt,
                    securityRepository = securityRepository,
                    allowLocalHttp = settings.allowLocalHttpForModules,
                )

                ensureActive()
                attempt.checkCurrent()
                val probed = probeAudioFile(tempAudio, best)
                val highResArtUrl = upgradeYouTubeArtworkUrl(track.coverUrl)
                val coverBytes = if (settings.downloadIncludeArt && highResArtUrl.isNotBlank()) {
                    fetchCoverBytesBestEffort(highResArtUrl)
                } else {
                    null
                }
                val lyricsRaw = if (settings.downloadIncludeLyrics) {
                    downloadAttempt {
                        LyricsResolver.resolveRawAndParsedForTrack(
                            context = context,
                            track = track,
                            providers = settings.lyricsProviders,
                        )?.rawText?.takeIf { it.isNotBlank() }
                    }.getOrNull()
                } else {
                    null
                }

                // Attempt inline container tag/art/lyrics embedding on staging file before final publish
                if (settings.downloadIncludeMetadata || coverBytes != null || lyricsRaw != null) {
                    downloadAttempt {
                        AudioTagWriter.writeEmbeddedAttributes(
                            context = context,
                            audioUri = Uri.fromFile(tempAudio),
                            title = if (settings.downloadIncludeMetadata) track.title else null,
                            artist = if (settings.downloadIncludeMetadata) track.artist else null,
                            album = if (settings.downloadIncludeMetadata) track.album else null,
                            coverBytes = if (settings.downloadIncludeArt) coverBytes else null,
                            lyricsText = if (settings.downloadIncludeLyrics) lyricsRaw else null,
                        )
                    }
                }

                val safeBaseName = freeBaseName(
                    hiddenDownloadsDir(context),
                    sanitizeFileName("${track.artist.ifBlank { "Unknown Artist" }} - ${track.title.ifBlank { "Track" }}"),
                    track.videoId,
                )
                val fileName = "$safeBaseName.${best.fileExtension}"
                val (publishedUri, destinationDisplay) = publishDownloadedFile(
                    context = context,
                    tempAudio = tempAudio,
                    safeBaseName = safeBaseName,
                    fileName = fileName,
                    mimeType = best.mimeType,
                    track = track,
                    probed = probed,
                    coverBytes = coverBytes,
                    lyricsRaw = lyricsRaw,
                    settings = settings,
                    folder = folder,
                    attempt = attempt,
                )

                attempt.checkCurrent()
                // Always save sidecar .lrc when lyrics bundling is enabled
                if (settings.downloadIncludeLyrics && !lyricsRaw.isNullOrBlank()) {
                    downloadAttempt {
                        AudioTagWriter.writeLrcSidecar(
                            context = context,
                            audioUri = publishedUri,
                            lrcText = lyricsRaw,
                        )
                    }
                }

                val savedTrack = track.copy(
                    id = "dl:$safeBaseName",
                    codec = probed.codec,
                    format = AudioFormat(
                        sampleRate = probed.sampleRate,
                        bitDepth = probed.bitDepth,
                        channels = probed.channels,
                    ),
                    durationMs = if (probed.durationMs > 0L) probed.durationMs else track.durationMs,
                    bitrateKbps = probed.bitrateKbps,
                    uri = publishedUri,
                    coverUrl = highResArtUrl.ifBlank { track.coverUrl },
                    addedAtMs = System.currentTimeMillis(),
                )
                val qualityBadge = buildQualityLabel(probed, best.sourceLabel)
                DownloadTrackResult(
                    succeeded = true,
                    savedTrack = savedTrack,
                    qualityLabel = qualityBadge,
                    destinationDisplay = destinationDisplay,
                    bundledArt = coverBytes != null,
                    bundledMetadata = settings.downloadIncludeMetadata,
                    bundledLyrics = !lyricsRaw.isNullOrBlank(),
                    message = "Downloaded ${track.title} ($qualityBadge) -> $destinationDisplay",
                )
            }
        }.getOrElse {
            DownloadTrackResult(succeeded = false, message = "Download failed. Try again.")
        }
    }

    internal inline fun <T> CoroutineScope.withDownloadFile(dir: File, extension: String, block: (File) -> T): T {
        ensureActive()
        val file = File.createTempFile("dazzit_dl_", ".$extension", dir)
        return try {
            block(file)
        } finally {
            file.delete()
        }
    }

    private fun CoroutineScope.collectDownloadCandidates(
        track: LibraryTrack,
        settings: UserSettings,
        streamSettings: StreamSettings,
        attempt: StreamAttempt,
        securityRepository: ModuleSecurityRepository,
    ): List<StreamDownloadCandidate> {
        val out = mutableListOf<StreamDownloadCandidate>()

        // 1. Probe enabled Web Modules & Hi-Fi addons via sandboxed ModuleNetworkInterceptor (only if Web Modules enabled)
        if (settings.webModulesEnabled) {
            val enabledModules = settings.addonSources.sources.filter { it.enabled }
            for (entry in enabledModules) {
                attempt.checkCurrent()
                if (entry.kind == AddonSourceKind.MUZO_DATA) continue
                val moduleCandidates = downloadAttempt {
                    queryWebModuleDownloadCandidates(
                        entry = entry,
                        track = track,
                        securityRepository = securityRepository,
                        allowLocalHttp = settings.allowLocalHttpForModules,
                    )
                }.getOrDefault(emptyList())
                out += moduleCandidates
            }
        }

        // 2. Resolve highest-bitrate YouTube Music stream (resolving videoId if needed for Spotify/catalog tracks)
        val resolvedVideoId = track.videoId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            ?: downloadAttempt {
                val query = listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
                if (query.isBlank()) null
                else searchCatalogueRanked(query, attempt.session, open = attempt).tracks.firstOrNull()?.videoId
            }.getOrNull()

        if (!resolvedVideoId.isNullOrBlank()) {
            downloadAttempt {
                val stream = streamSettings.resolve(listOf(Resolver.Direct)) { resolver ->
                    ensureActive()
                    resolveStream(resolvedVideoId, resolver, attempt.session, attempt)
                }
                val isOpus = stream.codec == LocalCodec.OPUS
                out += StreamDownloadCandidate(
                    sourceLabel = "YouTube Music",
                    url = stream.url,
                    codec = stream.codec,
                    sampleRate = stream.rate.takeIf { it > 0 } ?: if (isOpus) 48_000 else 44_100,
                    bitDepth = 16,
                    bitrateKbps = stream.kbps,
                    mimeType = if (isOpus) "audio/webm" else "audio/mp4",
                    fileExtension = if (isOpus) "opus" else "m4a",
                )
            }
        }

        return out
    }

    private fun queryWebModuleDownloadCandidates(
        entry: AddonSourceEntry,
        track: LibraryTrack,
        securityRepository: ModuleSecurityRepository,
        allowLocalHttp: Boolean,
    ): List<StreamDownloadCandidate> {
        val rawEndpoint = entry.streamEndpoint
            ?: entry.searchEndpoint
            ?: entry.apiEndpointHint?.takeIf { entry.kind == AddonSourceKind.WEB_API }
            ?: return emptyList()

        val encodedQuery = URLEncoder.encode("${track.artist} ${track.title}".trim(), "UTF-8")
        val encodedTitle = URLEncoder.encode(track.title.trim(), "UTF-8")
        val encodedArtist = URLEncoder.encode(track.artist.trim(), "UTF-8")
        val encodedId = URLEncoder.encode(track.videoId ?: track.id, "UTF-8")

        val expandedUrl = rawEndpoint
            .replace("{query}", encodedQuery)
            .replace("{title}", encodedTitle)
            .replace("{artist}", encodedArtist)
            .replace("{id}", encodedId)
            .let { base ->
                if (base == rawEndpoint && !base.contains('?')) {
                    "$base?q=$encodedQuery&quality=max"
                } else {
                    base
                }
            }

        val client = ModuleNetworkInterceptor.buildSandboxedClient(
            policyProvider = {
                securityRepository.policyFor(
                    moduleId = entry.id,
                    originUrl = entry.url,
                    declaredDomainsOverride = entry.declaredDomains,
                ).copy(allowLocalHttp = allowLocalHttp)
            },
            auditRecorder = securityRepository,
        )
        val req = Request.Builder()
            .url(expandedUrl)
            .header("Accept", "application/json")
            .header("User-Agent", "DazzIt/1.0")
            .build()
        val bodyText = client.newCall(req).useCancellableResponse { resp ->
            if (resp.code == 401 || resp.code == 403 || resp.code == 429) throw DownloadDenied()
            if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
        }
        if (bodyText.isBlank()) return emptyList()
        return parseModuleStreamCandidates(
            jsonText = bodyText,
            sourceLabel = entry.name,
            moduleId = entry.id,
        )
    }

    internal fun parseModuleStreamCandidates(
        jsonText: String,
        sourceLabel: String,
        moduleId: String,
    ): List<StreamDownloadCandidate> {
        val trimmed = jsonText.trim()
        val out = mutableListOf<StreamDownloadCandidate>()
        fun parseObj(obj: JSONObject) {
            val streamUrl = obj.optString("url")
                .ifBlank { obj.optString("streamUrl") }
                .ifBlank { obj.optString("downloadUrl") }
                .trim()
            if (streamUrl.startsWith("https://") || streamUrl.startsWith("http://")) {
                val codecRaw = obj.optString("codec")
                    .ifBlank { obj.optString("format") }
                    .ifBlank { obj.optString("mimeType") }
                val codec = inferCodec(codecRaw, streamUrl)
                val sampleRate = obj.optInt("sampleRate", obj.optInt("sample_rate", if (codec.isLossless()) 44_100 else 48_000))
                val bitDepth = obj.optInt("bitDepth", obj.optInt("bit_depth", if (codec.isLossless()) 16 else 16))
                val bitrate = obj.optInt("bitrateKbps", obj.optInt("bitrate", 0)).let {
                    if (it > 10_000) it / 1000 else it
                }
                val (mime, ext) = mimeAndExtFor(codec)
                out += StreamDownloadCandidate(
                    sourceLabel = sourceLabel,
                    url = streamUrl,
                    codec = codec,
                    sampleRate = sampleRate,
                    bitDepth = bitDepth,
                    bitrateKbps = bitrate,
                    mimeType = mime,
                    fileExtension = ext,
                    moduleId = moduleId,
                )
            }
            listOf("streams", "items", "results", "tracks", "formats").forEach { arrKey ->
                val arr = obj.optJSONArray(arrKey) ?: return@forEach
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let(::parseObj)
                }
            }
            obj.optJSONObject("data")?.let(::parseObj)
        }

        if (trimmed.startsWith("{")) {
            runCatching { parseObj(JSONObject(trimmed)) }
        } else if (trimmed.startsWith("[")) {
            runCatching {
                val arr = JSONArray(trimmed)
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let(::parseObj)
                }
            }
        }
        return out.distinctBy { it.url }
    }

    private fun CoroutineScope.downloadBytesToFile(
        candidate: StreamDownloadCandidate,
        destFile: File,
        attempt: StreamAttempt,
        securityRepository: ModuleSecurityRepository,
        allowLocalHttp: Boolean,
    ) {
        ensureActive()
        attempt.checkCurrent()
        if (candidate.moduleId != null) {
            val client = ModuleNetworkInterceptor.buildSandboxedClient(
                policyProvider = {
                    securityRepository.policyFor(
                        moduleId = candidate.moduleId,
                        originUrl = candidate.url,
                    ).copy(allowLocalHttp = allowLocalHttp)
                },
                auditRecorder = securityRepository,
            )
            val reqBuilder = Request.Builder()
                .url(candidate.url)
                .header("User-Agent", "DazzIt/1.0")
            candidate.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            client.newCall(reqBuilder.build()).useCancellableResponse { resp ->
                if (resp.code == 401 || resp.code == 403 || resp.code == 429) throw DownloadDenied()
                if (!resp.isSuccessful) throw IOException("Module download HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Empty download body")
                body.byteStream().use { src ->
                    destFile.outputStream().use { dst ->
                        val buf = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            attempt.checkCurrent()
                            val n = src.read(buf)
                            if (n == -1) break
                            total += n
                            if (total > MAX_AUDIO_DOWNLOAD_BYTES) throw IOException("Download exceeds 512 MB limit")
                            dst.write(buf, 0, n)
                        }
                        if (total == 0L) throw IOException("Zero-byte download")
                    }
                }
            }
        } else {
            val conn = attempt(candidate.url)
            try {
                val code = conn.responseCode
                if (code.isYouTubeDenial()) throw YouTubeAccessDenied(code, false)
                if (code !in 200..299) throw IOException("Stream HTTP $code")
                conn.inputStream.use { src ->
                    destFile.outputStream().use { dst ->
                        val buf = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            attempt.checkCurrent()
                            val n = src.read(buf)
                            if (n == -1) break
                            total += n
                            if (total > MAX_AUDIO_DOWNLOAD_BYTES) throw IOException("Download exceeds 512 MB limit")
                            dst.write(buf, 0, n)
                        }
                        if (total == 0L) throw IOException("Zero-byte download")
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
    }

    private data class ProbedAudio(
        val codec: LocalCodec,
        val sampleRate: Int,
        val bitDepth: Int,
        val channels: Int,
        val durationMs: Long,
        val bitrateKbps: Int,
    )

    private fun probeAudioFile(file: File, candidate: StreamDownloadCandidate): ProbedAudio {
        var sampleRate = candidate.sampleRate
        var channels = 2
        var durationMs = 0L
        var bitrateKbps = candidate.bitrateKbps
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                    if (fmt.containsKey(MediaFormat.KEY_BIT_RATE) && bitrateKbps <= 0) {
                        bitrateKbps = fmt.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                    }
                    break
                }
            }
        } catch (_: Exception) {
            // Fall back cleanly to candidate metadata
        } finally {
            runCatching { extractor.release() }
        }
        return ProbedAudio(
            codec = candidate.codec,
            sampleRate = sampleRate.coerceAtLeast(8_000),
            bitDepth = candidate.bitDepth.coerceAtLeast(1),
            channels = channels.coerceIn(1, 8),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
        )
    }

    private fun CoroutineScope.copyDownload(file: File, out: OutputStream) {
        FileInputStream(file).use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
        }
        ensureActive()
    }

    private fun CoroutineScope.publishDownloadedFile(
        context: Context,
        tempAudio: File,
        safeBaseName: String,
        fileName: String,
        mimeType: String,
        track: LibraryTrack,
        probed: ProbedAudio,
        coverBytes: ByteArray?,
        lyricsRaw: String?,
        settings: UserSettings,
        folder: DownloadFolder?,
        attempt: StreamAttempt,
    ): Pair<Uri, String> {
        ensureActive()
        attempt.checkCurrent()
        if (settings.storageVisibilityMode == StorageVisibilityMode.PUBLIC_STORAGE) {
            // 1. User-picked SAF folder (if configured)
            val safTreeStr = settings.customDownloadFolderUri?.takeIf { it.isNotBlank() }
            if (safTreeStr != null) {
                val safUri = downloadAttempt {
                    val treeUri = Uri.parse(safTreeStr)
                    val parentDocUri = folder?.tree ?: DocumentsContract.buildDocumentUriUsingTree(
                        treeUri,
                        DocumentsContract.getTreeDocumentId(treeUri),
                    )
                    attempt.checkCurrent()
                    val created = DocumentsContract.createDocument(
                        context.contentResolver,
                        parentDocUri,
                        mimeType,
                        fileName,
                    ) ?: throw IOException("Cannot create SAF file")
                    try {
                        context.contentResolver.openOutputStream(created, "wt")?.use { out ->
                            copyDownload(tempAudio, out)
                        } ?: throw IOException("Cannot open SAF output stream")
                        attempt.checkCurrent()
                    } catch (failure: Exception) {
                        runCatching { DocumentsContract.deleteDocument(context.contentResolver, created) }
                        throw failure
                    }
                    created
                }.getOrNull()
                if (safUri != null) {
                    return safUri to friendlyUriLabel(safTreeStr)
                }
            }

            // 2. Scoped-storage MediaStore -> Music/Dazzit (Android 10+ zero-permission public storage)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val mediaFolder = if (folder == null) DownloadFolders.MEDIA_ROOT else "${DownloadFolders.MEDIA_ROOT}/${folder.name}"
                val mediaUri = downloadAttempt {
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                        put(MediaStore.Audio.Media.TITLE, track.title)
                        put(MediaStore.Audio.Media.ARTIST, track.artist)
                        if (track.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, track.album)
                        put(MediaStore.Audio.Media.RELATIVE_PATH, mediaFolder)
                        put(MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    attempt.checkCurrent()
                    val inserted = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("MediaStore insert returned null")
                    try {
                        resolver.openOutputStream(inserted)?.use { out ->
                            copyDownload(tempAudio, out)
                        } ?: throw IOException("MediaStore openOutputStream failed")
                        ensureActive()
                        val doneValues = ContentValues().apply {
                            put(MediaStore.Audio.Media.IS_PENDING, 0)
                        }
                        attempt.checkCurrent()
                        check(resolver.update(inserted, doneValues, null, null) > 0)
                        attempt.checkCurrent()
                    } catch (failure: Exception) {
                        runCatching { resolver.delete(inserted, null, null) }
                        throw failure
                    }
                    inserted
                }.getOrNull()
                if (mediaUri != null) {
                    return mediaUri to mediaFolder
                }
            }
        }

        // Default: Hidden App Data (`filesDir/downloads`)
        val dir = hiddenDownloadsDir(context)
        val outFile = File(dir, fileName)
        withDownloadFile(dir, "part") { pending ->
            pending.outputStream().use { dst -> copyDownload(tempAudio, dst) }
            ensureActive()
            attempt.checkCurrent()
            if (!pending.renameTo(outFile)) throw IOException("Cannot publish download")
        }
        if (settings.downloadIncludeArt && coverBytes != null) {
            runCatching { File(dir, "$safeBaseName.jpg").writeBytes(coverBytes) }
        }
        if (settings.downloadIncludeMetadata) {
            runCatching {
                val json = JSONObject()
                    .put("title", track.title)
                    .put("artist", track.artist)
                    .put("album", track.album)
                    .put("codec", probed.codec.name)
                    .put("sampleRate", probed.sampleRate)
                    .put("bitDepth", probed.bitDepth)
                    .put("channels", probed.channels)
                    .put("durationMs", if (probed.durationMs > 0L) probed.durationMs else track.durationMs)
                    .put("bitrateKbps", probed.bitrateKbps)
                    .put("videoId", track.videoId.orEmpty())
                    .put("coverUrl", upgradeYouTubeArtworkUrl(track.coverUrl))
                File(dir, "$safeBaseName.dazzit.json").writeText(json.toString())
            }
        }
        if (settings.downloadIncludeLyrics && !lyricsRaw.isNullOrBlank()) {
            runCatching { File(dir, "$safeBaseName.lrc").writeText(lyricsRaw) }
        }
        return Uri.fromFile(outFile) to "App Data (Hidden)"
    }

    private fun CoroutineScope.fetchCoverBytesBestEffort(coverUrl: String): ByteArray? {
        return downloadAttempt {
            val conn = connect(coverUrl)
            try {
                if (conn.responseCode !in 200..299) return null
                if (conn.contentLengthLong > MAX_COVER_BYTES) return null
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.isEmpty() || bytes.size > MAX_COVER_BYTES) null else bytes
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun inferCodec(raw: String, url: String): LocalCodec {
        val combined = "$raw $url".lowercase(Locale.US)
        return when {
            combined.contains("dsf") -> LocalCodec.DSF
            combined.contains("dff") || combined.contains("dsdiff") -> LocalCodec.DFF
            combined.contains("flac") -> LocalCodec.FLAC
            combined.contains("alac") -> LocalCodec.ALAC
            combined.contains("wav") -> LocalCodec.WAV
            combined.contains("opus") || combined.contains("webm") -> LocalCodec.OPUS
            combined.contains("aac") || combined.contains("m4a") || combined.contains("mp4") -> LocalCodec.AAC
            combined.contains("ogg") || combined.contains("vorbis") -> LocalCodec.OGG
            else -> LocalCodec.MP3
        }
    }

    private fun mimeAndExtFor(codec: LocalCodec): Pair<String, String> = when (codec) {
        LocalCodec.FLAC -> "audio/flac" to "flac"
        LocalCodec.ALAC -> "audio/mp4" to "m4a"
        LocalCodec.WAV -> "audio/wav" to "wav"
        LocalCodec.DSF -> "audio/x-dsf" to "dsf"
        LocalCodec.DFF -> "audio/x-dff" to "dff"
        LocalCodec.OPUS -> "audio/opus" to "opus"
        LocalCodec.AAC -> "audio/mp4" to "m4a"
        LocalCodec.OGG -> "audio/ogg" to "ogg"
        LocalCodec.MP3 -> "audio/mpeg" to "mp3"
    }

    private fun buildQualityLabel(probed: ProbedAudio, sourceLabel: String): String {
        val spec = when {
            probed.codec.isLossless() -> "${probed.codec.name} ${probed.bitDepth}-bit/${probed.sampleRate / 1000}kHz"
            probed.bitrateKbps > 0 -> "${probed.codec.name} ${probed.bitrateKbps} kbps"
            else -> probed.codec.name
        }
        return "$spec · $sourceLabel"
    }

    /** A different song with the same artist and title gets a number, so it can't replace the first one. */
    internal fun freeBaseName(dir: File, name: String, videoId: String?): String {
        for (number in 1..99) {
            val candidate = if (number == 1) name else "$name ($number)"
            val about = File(dir, "$candidate.dazzit.json").takeIf { it.isFile } ?: return candidate
            val saved = runCatching { JSONObject(about.readText()).optString("videoId") }.getOrNull()
            if (saved.isNullOrEmpty() || videoId.isNullOrEmpty() || saved == videoId) return candidate
        }
        return name
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("""[\\/:*?"<>|\r\n]+"""), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(96)
            .ifBlank { "Dazzit_Track_${System.currentTimeMillis()}" }

    private fun isAudioExtension(ext: String): Boolean =
        ext.lowercase(Locale.US) in setOf("flac", "wav", "m4a", "mp3", "opus", "ogg", "aac", "dsf", "dff", "webm")

    private fun dirSize(dir: File): Long =
        if (!dir.exists()) 0L else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun friendlyUriLabel(uriString: String): String {
        val decoded = runCatching { Uri.decode(uriString) }.getOrDefault(uriString)
        return decoded.substringAfterLast("primary:", decoded.substringAfterLast(':'))
            .ifBlank { "Selected Folder" }
    }

    fun clearCachedSongs(songCache: SongCache) {
        songCache.trim(limit = 0)
    }
}
