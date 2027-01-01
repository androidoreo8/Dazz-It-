package app.dazzit.player.stream

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import kotlin.coroutines.CoroutineContext

/** Store complete entries together. Never persist access tokens or expiring stream URLs. */
class SongCache internal constructor(
    context: Context,
    internal val openConnection: StreamConnection,
    private val onCacheUpdated: () -> Unit,
) {
    constructor(context: Context, onCacheUpdated: () -> Unit = {}) : this(context, ::connect, onCacheUpdated)

    private val root = File(context.cacheDir, "songs")
    private val prefs = context.getSharedPreferences("stream", Context.MODE_PRIVATE)
    private var intro: Pair<Any?, StreamIntro>? = null
    private val sessionLock = Any()
    @Volatile internal var epoch = 0L
        private set
    @Volatile var settings = StreamSettings(
        // Retired resolvers use the session-capable default. Keep explicit current choices.
        preferred = Resolver.CHOICES.firstOrNull { it.name == prefs.getString("resolver", null) }
            ?: Resolver.InnerTube,
        fallback = prefs.getBoolean("fallback", true),
        preferLocal = prefs.getBoolean("local", true),
        mixed = prefs.getBoolean("mixed", false),
        mode = CacheMode.entries.find { it.name == prefs.getString("mode", "") } ?: CacheMode.AUTO,
        limitGb = prefs.getInt("limit", 5),
        limitMb = prefs.getInt("limit_mb", prefs.getInt("limit", 5) * 1000),
        bufferSeconds = prefs.getInt("buffer_seconds", DEFAULT_STREAM_BUFFER_SECONDS)
            .coerceIn(MIN_STREAM_BUFFER_SECONDS, MAX_STREAM_BUFFER_SECONDS),
    )
        set(value) {
            val normalizedLimitMb = if (value.limitMb < 0) UNLIMITED_STREAM_CACHE_MB else value.limitMb.coerceAtLeast(1)
            val normalized = value.copy(
                limitMb = normalizedLimitMb,
                limitGb = if (normalizedLimitMb < 0) value.limitGb else (normalizedLimitMb / 1000).coerceAtLeast(1),
                bufferSeconds = value.clampedBufferSeconds(),
            )
            field = normalized
            prefs.edit().putString("resolver", normalized.preferred.name).putBoolean("fallback", normalized.fallback)
                .putBoolean("local", normalized.preferLocal).putBoolean("mixed", normalized.mixed)
                .putString("mode", normalized.mode.name).putInt("limit", normalized.limitGb)
                .putInt("limit_mb", normalized.limitMb)
                .putInt("buffer_seconds", normalized.bufferSeconds).apply()
        }

    // Never acquire the disk lock (this) from the main-thread account callback.
    internal fun resetSession() = synchronized(sessionLock) {
        epoch++
        intro = null
        resetResolvedStreams()
    }

    private fun entries() = root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }
        .sortedByDescending { it.lastModified() }

    @Synchronized fun trim(limit: Int = settings.limitGb) {
        if (limit == 0) {
            synchronized(sessionLock) {
                epoch++
                intro = null
            }
            for (dir in entries()) dir.deleteRecursively()
            return
        }
        val mb = settings.limitMb
        if (mb < 0) return // Unlimited cache
        var remaining = mb.toLong() * 1_000_000L
        for (dir in entries()) {
            val size = dir.listFiles().orEmpty().sumOf { it.length() }
            if (size > remaining) dir.deleteRecursively() else remaining -= size
        }
    }

    fun saved() = entries().mapNotNull { runCatching { read(it) }.getOrNull() }

    /** Complete published entries only. Never resolve, fetch or start a range reader. */
    internal fun cachedAudioUri(videoId: String): Uri? {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) return null
        return runCatching { read(File(root, videoId)).uri }.getOrNull()
    }

    private fun checkMatch(videoId: String, options: StreamSettings, attempt: StreamAttempt) {
        attempt.checkCache()
        require(videoId.matches(Regex("[A-Za-z0-9_-]{11}")))
        if (runCatching { read(File(root, videoId)) }.isSuccess) return
        options.resolve(Resolver.first) { resolver -> resolveStream(videoId, resolver, attempt.session, attempt) }
    }

    internal fun verifiedMatch(
        track: LibraryTrack,
        candidates: List<LibraryTrack>,
        options: StreamSettings,
        attempt: StreamAttempt,
        checkActive: () -> Unit,
    ): LibraryTrack? = rankedMatches(track, candidates).take(3).firstOrNull { candidate ->
        checkActive()
        try {
            checkMatch(requireNotNull(candidate.videoId), options, attempt)
            true
        } catch (e: Exception) {
            e.throwIfCancelledOrRefused()
            false
        }
    }

    private fun read(dir: File): LibraryTrack {
        val info = JSONObject(File(dir, "track.json").readText())
        val audio = File(dir, "audio")
        require(audio.length() > 0)
        return LibraryTrack("yt:" + dir.name, info.getString("title"), info.getString("artist"),
            info.getString("album"), LocalCodec.valueOf(info.getString("codec")),
            AudioFormat(info.getInt("rate"), 16, info.optInt("channels", 2)), info.getLong("duration"), info.getInt("kbps"),
            Uri.fromFile(audio), videoId = dir.name, coverUrl = upgradeYouTubeArtworkUrl(info.optString("art")))
    }

    /**
     * Warms the resolved stream URL in memory for an upcoming YouTube track so switching is near-instant.
     */
    internal fun prefetchStream(videoId: String, options: StreamSettings, attempt: StreamAttempt = StreamAttempt(null, this), bufferIntro: Boolean = false) {
        attempt.checkCache()
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) return
        if (runCatching { read(File(root, videoId)) }.getOrNull() != null) return
        val generation = attempt.cacheGeneration
        try {
            val stream = options.resolve(Resolver.first) { resolver -> resolveStream(videoId, resolver, attempt.session, attempt) }
            if (bufferIntro && options.mode != CacheMode.FULL) {
                val bytes = warmIntro(stream, attempt)
                synchronized(sessionLock) {
                    attempt.checkCache()
                    intro = bytes?.let { attempt.session?.playbackScope to it }
                }
            }
        } catch (e: Exception) {
            if (generation == epoch && e.isTerminalProviderRefusal()) invalidateResolvedStreamCache(videoId)
            throw e
        }
    }

    private fun transfer(url: String, file: File, max: Long, job: CoroutineContext, attempt: StreamAttempt) {
        val c = attempt(url)
        try {
            // YouTube sends a whole file at about playing speed unless a range is asked for.
            c.setRequestProperty("Range", "bytes=0-")
            val code = c.responseCode
            if (code.isYouTubeDenial()) throw YouTubeAccessDenied(code, usedSavedSession = false)
            if (code != 200 && code != 206) throw IOException("Stream HTTP $code")
            if (c.contentLengthLong > max ||
                (file.name == "audio" && c.contentType.orEmpty().startsWith("text/"))) throw IOException()
            c.inputStream.use { src ->
                file.outputStream().use { dst ->
                    val buf = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        job.ensureActive()
                        attempt.checkCache()
                        val n = src.read(buf)
                        if (n == -1) break
                        total += n
                        if (total > max) throw IOException()
                        dst.write(buf, 0, n)
                    }
                    if (total == 0L || (c.contentLengthLong >= 0 && total != c.contentLengthLong)) throw IOException()
                }
            }
        } finally { c.disconnect() }
    }

    internal fun openReader(
        id: String, stream: Stream, options: StreamSettings, temp: File, warm: StreamIntro?,
        renew: (() -> Stream)? = null,
        onRefusal: (Exception) -> Unit,
    ): ReadAhead? {
        val reader = openRanges(stream, options.mode, temp, options.clampedBufferSeconds(), warm, openConnection, renew)
        reader?.onRefusal { failure ->
            invalidateResolvedStreamCache(id, stream)
            onRefusal(failure)
        }
        return reader
    }

    internal fun prepare(track: LibraryTrack, options: StreamSettings, job: CoroutineContext,
                         attempt: StreamAttempt,
                         preCue: Boolean = false,
                         onRefusal: (Exception) -> Unit = {},
                         attach: (ReadAhead) -> Unit): LibraryTrack {
        attempt.checkCache()
        val generation = attempt.cacheGeneration
        val session = attempt.session
        val id = requireNotNull(track.videoId)
        require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
        val dir = File(root, id)
        runCatching { read(dir) }.getOrNull()?.let {
            dir.setLastModified(System.currentTimeMillis())
            return it
        }
        if (preCue && options.mode == CacheMode.FULL) throw IOException("No cached audio")
        root.mkdirs()
        try {
            return options.resolve(Resolver.first) { resolver ->
            job.ensureActive()
            val stream = resolveStream(id, resolver, session, attempt)
            val temp = java.nio.file.Files.createTempDirectory(root.toPath(), ".part-$id.").toFile()
            var reader: ReadAhead? = null
            var handedOff = false
            try {
                val warm = synchronized(sessionLock) {
                    attempt.checkCache()
                    intro?.takeIf { it.first === session?.playbackScope && it.second.url == stream.url }
                        ?.second?.also { intro = null }
                }
                reader = openReader(id, stream, options, temp, warm, renew = {
                    attempt.checkCache()
                    invalidateResolvedStreamCache(id)
                    InnerTubeMedia.forgetGuest()
                    resolveStream(id, resolver, session, attempt)
                }, onRefusal = onRefusal)
                attempt.checkCache()
                if (preCue && reader == null) throw IOException("Progressive buffering unavailable")
                if (reader == null) transfer(stream.url, File(temp, "audio"), 256_000_000, job, attempt)
                val extractor = MediaExtractor()
                val format = try {
                    if (reader == null) extractor.setDataSource(File(temp, "audio").path)
                    else extractor.setDataSource(RangeSource(reader, false))
                    (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                        .firstOrNull { it.getString(MediaFormat.KEY_MIME) in setOf("audio/opus", "audio/mp4a-latm") }
                        ?: throw IOException("Unsupported audio")
                } finally { extractor.release() }
                val highResCoverUrl = upgradeYouTubeArtworkUrl(track.coverUrl)
                val duration = if (format.containsKey(MediaFormat.KEY_DURATION))
                    format.getLong(MediaFormat.KEY_DURATION) / 1000L else track.durationMs
                File(temp, "track.json").writeText(JSONObject().put("title", track.title)
                    .put("artist", track.artist).put("album", track.album).put("art", highResCoverUrl)
                    .put("duration", duration).put("rate", format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                    .put("channels", format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                    .put("kbps", stream.kbps).put("codec", stream.codec.name).toString())
                job.ensureActive()
                attempt.checkCache()
                if (reader == null) {
                    if (highResCoverUrl.isNotBlank()) {
                        downloadCoverBestEffort(highResCoverUrl, File(temp, "cover"))
                    }
                    synchronized(this) {
                        attempt.checkCache()
                        if (!publish(temp, dir, generation)) throw IOException()
                        read(dir)
                    }
                } else {
                    val ready = read(temp).copy(id = track.id, videoId = id, coverUrl = highResCoverUrl)
                    if (highResCoverUrl.isNotBlank()) {
                        // Fetch high-res cover asynchronously off the playback-start critical path!
                        kotlin.concurrent.thread(name = "Song cover fetch", isDaemon = true) {
                            val targetDir = if (dir.exists()) dir else temp
                            if (targetDir.exists()) {
                                val coverTmp = File(targetDir, ".cover.tmp")
                                if (downloadCoverBestEffort(highResCoverUrl, coverTmp)) {
                                    val finalTarget = File(if (dir.exists()) dir else targetDir, "cover")
                                    if (generation == epoch) runCatching { coverTmp.renameTo(finalTarget) }
                                    else coverTmp.delete()
                                } else {
                                    runCatching { coverTmp.delete() }
                                }
                            }
                        }
                    }
                    reader.commitWhenComplete {
                        synchronized(this) {
                            if (generation == epoch) publish(temp, dir, generation)
                        }
                    }
                    attempt.checkCache()
                    attach(reader)
                    handedOff = true
                    ready
                }
            } catch (e: Exception) {
                // MediaExtractor may convert the underlying range error to a generic exception.
                if (e is kotlinx.coroutines.CancellationException) throw e
                throw (reader?.refusal() ?: e)
            } finally {
                if (reader == null) temp.deleteRecursively()
                else if (!handedOff) reader.close()
            }
            }
        } catch (e: Exception) {
            // A resolved URL can go stale before its cache TTL. Drop it so the
            // next attempt re-resolves instead of replaying the dead URL.
            if (generation == epoch && e !is kotlinx.coroutines.CancellationException) invalidateResolvedStreamCache(id)
            throw e
        }
    }

    private fun downloadCoverBestEffort(coverUrl: String, target: File): Boolean {
        return try {
            val host = URL(coverUrl).host.lowercase()
            if (!host.endsWith(".ytimg.com") && !host.endsWith(".googleusercontent.com") && !host.endsWith(".ggpht.com")) {
                return false
            }
            val c = connect(coverUrl)
            try {
                if (c.responseCode != 200 || c.contentLengthLong > 8_000_000L) return false
                c.inputStream.use { src ->
                    target.outputStream().use { dst ->
                        val buf = ByteArray(32768)
                        var total = 0L
                        while (true) {
                            val n = src.read(buf)
                            if (n == -1) break
                            total += n
                            if (total > 8_000_000L) return false
                            dst.write(buf, 0, n)
                        }
                        total > 0L
                    }
                }
            } finally {
                c.disconnect()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            runCatching { target.delete() }
            false
        }
    }

    private fun publish(temp: File, dir: File, generation: Long): Boolean {
        val old = File(root, ".part-old-${temp.name}")
        // Renames only, so an account change on the main thread never waits for a delete.
        val moved = synchronized(sessionLock) {
            if (generation != epoch) return false
            if (dir.exists()) dir.renameTo(old)
            temp.renameTo(dir)
        }
        old.deleteRecursively()
        if (!moved) return false
        dir.setLastModified(System.currentTimeMillis())
        trim()
        if (generation == epoch) onCacheUpdated()
        return true
    }
}
