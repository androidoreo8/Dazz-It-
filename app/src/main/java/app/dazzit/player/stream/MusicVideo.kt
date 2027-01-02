package app.dazzit.player.stream

import app.dazzit.player.hardware.followsSong
import app.dazzit.player.hardware.plainVideoTitle
import app.dazzit.player.hardware.sameVersion
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.net.openTrackHttp
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URL
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs

private const val ART_TRACK = "MUSIC_VIDEO_TYPE_ATV"
private const val OFFICIAL = "MUSIC_VIDEO_TYPE_OMV"
private val nonSong = Regex("""\b(covers?|reactions?|reacts?|karaoke|teaser|trailer|tutorial|shorts?)\b""", RegexOption.IGNORE_CASE)
private val officialLabel = Regex("""\bofficial\s+(?:music\s+)?video\b""", RegexOption.IGNORE_CASE)
private val audioLabel = Regex("""(?:\bofficial\s+audio\b|[\[(]\s*audio\s*[\])])""", RegexOption.IGNORE_CASE)
private val audioSuffix = Regex("""\s*(?:[\[(]\s*)?(?:official\s+)?audio\s*[\])]?\s*$""", RegexOption.IGNORE_CASE)
private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
private val suffix = Regex("""\s*(?:official\s+)?(?:music\s+)?video(?:\s+(?:hd|4k))?$""", RegexOption.IGNORE_CASE)
private val punctuation = Regex("""[^\p{L}\p{N}]+""")
private val feature = Regex(
    """(?:[\[(]\s*(?:feat(?:uring)?|ft|with)|\s+(?:feat(?:uring)?|ft))(?:\.\s*|\s+)([^\[\]()]+?)(?=\s+-\s+|[\[\]()]|$)[\])]?""",
    RegexOption.IGNORE_CASE,
)
private fun String.key() = lowercase().replace(punctuation, " ").trim()
private fun String.artistKey() = key().removeSuffix("vevo").removeSuffix(" topic").trim()
private fun String.featuredArtists() = feature.findAll(this).flatMap {
    app.dazzit.player.core.ArtistSplitter.split(it.groupValues[1])
}.map { it.key() }.toSet()
private fun String.songKey(artist: String) =
    plainVideoTitle(replace(feature, " ")).replace(suffix, "").key().removePrefix("$artist ")

// A provider classification takes precedence over title text on a user upload.
private fun LibraryTrack.officialUpload(): Boolean = when (musicVideoType) {
    OFFICIAL -> true
    "" -> officialLabel.containsMatchIn(title) || artist.endsWith("VEVO", true)
    else -> false
}

/** The search result has to name the same recording. Do not fuzzy-match short titles. */
internal fun chooseMusicVideo(track: LibraryTrack, results: List<LibraryTrack>): LibraryTrack? {
    val artist = track.artist.artistKey()
    val recording = if (audioLabel.containsMatchIn(track.title)) track.title.replace(audioSuffix, "") else track.title
    val title = recording.songKey(artist)
    if (artist.isBlank() || title.isBlank()) return null
    val guests = recording.featuredArtists()
    val duration = track.durationMs
    return results.filter { item ->
        videoIdPattern.matches(item.videoId.orEmpty()) && item.videoId != track.videoId && item.officialUpload() &&
            item.artist.artistKey() == artist && !nonSong.containsMatchIn(item.title) &&
            sameVersion(recording, item.title) && item.title.songKey(artist) == title &&
            (guests.isEmpty() || item.title.featuredArtists().let { it.isEmpty() || it == guests }) &&
            item.durationMs > 0 && (if (duration > 0) item.durationMs >= duration - 3_000L else item.durationMs > 45_000L)
    }.minWithOrNull(compareBy<LibraryTrack>(
        { !followsSong(it.durationMs, duration, fullVideo = true) },
        { it.musicVideoType != OFFICIAL },
        { abs(it.durationMs - duration) },
    ))
}

// Audio cache entries are reconstructed without catalog-only fields. Keep only the
// classification in memory so a just-selected art track does not cost a player request.
internal object VideoKinds {
    private val recent = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 256
    }

    @Synchronized fun remember(id: String, kind: String) {
        if (kind == ART_TRACK || kind == OFFICIAL) recent[id] = kind
    }

    @Synchronized fun isArtTrack(id: String) = recent[id] == ART_TRACK
}

// Neither the link nor the provider response is printable, saved or given to MediaPlayer.
internal class PictureFormat(val itag: Int, val height: Int, val url: String, val expires: Long)
internal class PictureFormats(val choices: List<PictureFormat>)

internal fun pictureFormats(id: String, raw: String): PictureFormats? {
    val reply = JSONObject(raw)
    if (reply.optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
    val details = reply.optJSONObject("videoDetails")
    if (details != null) {
        if (details.optString("videoId", id) != id || details.optBoolean("isLiveContent")) return null
        if (details.optString("musicVideoType") == ART_TRACK ||
            details.optString("author").endsWith(" - Topic", true) ||
            details.optString("shortDescription").startsWith("Provided to YouTube by ", true) ||
            audioLabel.containsMatchIn(details.optString("title"))
        ) return PictureFormats(emptyList())
    }
    val streams = reply.optJSONObject("streamingData")
    if (streams?.has("licenseInfos") == true) return null
    val formats = streams?.optJSONArray("adaptiveFormats")
    val choices = mutableListOf<PictureFormat>()
    for (i in 0 until (formats?.length() ?: 0)) {
        val f = formats?.optJSONObject(i) ?: continue
        val tag = f.optInt("itag")
        val height = when (tag) { 133 -> 240; 134 -> 360; 135 -> 480; else -> continue }
        val mime = f.optString("mimeType")
        if (mime.substringBefore(';').trim() != "video/mp4" || !mime.contains("avc1") ||
            mime.contains("mp4a") || f.has("audioQuality") || f.has("audioChannels") ||
            f.has("drmFamilies") || f.has("drmTrackType") || f.has("licenseInfos") || f.optInt("fps") > 30 ||
            f.optInt("width") > 960 || f.optInt("height") > 960
        ) continue
        val url = f.optString("url")
        val link = url.toHttpUrlOrNull() ?: continue
        if (!link.isHttps || link.port != 443 || !link.host.endsWith(".googlevideo.com") ||
            link.username.isNotEmpty() || link.password.isNotEmpty()
        ) continue
        choices += PictureFormat(tag, height, url, link.linkExpiryMs())
    }
    return PictureFormats(choices)
}

internal fun pictureHeight(shortSide: Int, constrained: Boolean, metered: Boolean): Int = when {
    metered || shortSide < 360 -> 240
    constrained || shortSide < 600 -> 360
    else -> 480
}

/** At most two player answers for the current song, including a possible link renewal.
 * Surface and lifecycle changes reuse an answer. No account credentials or audio cache. */
internal class MusicVideoSession(
    track: LibraryTrack,
    private val allowed: () -> Boolean,
    private val openConnection: StreamConnection? = null,
    private val answer: (String, Boolean, StreamConnection) -> String = { id, fresh, open ->
        InnerTubeMedia.pictureAnswer(id, open, fresh)
    },
) {
    private val trackId = track.id
    private val sourceVideoId = track.videoId
    fun matches(track: LibraryTrack?) = track != null && track.id == trackId && track.videoId == sourceVideoId

    private val resolution = Mutex()
    @Volatile private var attempts = 0
    @Volatile private var selected: String? = null
    internal val videoId: String? get() = selected ?: sourceVideoId
    @Volatile private var current: PictureFormats? = null
    @Volatile private var done = false

    private fun connection(signal: Job? = null): StreamConnection = { url ->
        signal?.ensureActive()
        if (done || !allowed()) throw IOException("Video unavailable")
        val http = openConnection?.invoke(url) ?: if (signal == null) connect(url) else openTrackHttp(URL(url), signal)
        http.apply {
            connectTimeout = 4_500
            readTimeout = 7_000
            useCaches = false
            instanceFollowRedirects = false
        }
    }
    private val guarded = connection()

    @Synchronized private fun claim(): Boolean {
        if (done || attempts >= 2) return false
        attempts++
        return true
    }

    suspend fun resolve(track: LibraryTrack, awaitProbe: suspend () -> Boolean): MusicVideoSession? =
        resolution.withLock { resolveOnce(track, awaitProbe) }

    private suspend fun resolveOnce(track: LibraryTrack, awaitProbe: suspend () -> Boolean): MusicVideoSession? {
        if (done || !matches(track) || !awaitProbe()) return null
        if (current != null) return this
        if (attempts >= 2) return finish()
        val own = track.videoId?.takeIf {
            videoIdPattern.matches(it) && track.musicVideoType != ART_TRACK &&
                (track.musicVideoType.isNotBlank() || !VideoKinds.isArtTrack(it)) &&
                !audioLabel.containsMatchIn(track.title)
        }
        if (own != null) {
            val formats = lookup(own, awaitProbe) ?: return null
            if (formats.choices.isNotEmpty()) return select(own, formats)
        }
        if (track.artist.isBlank() || track.title.isBlank() || !awaitProbe()) return null
        val results = try {
            musicVideoSearch(track.title, track.artist, guarded)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            kotlin.coroutines.coroutineContext.ensureActive()
            return if (allowed()) finish() else null
        }
        val id = chooseMusicVideo(track, results)?.videoId
            ?: return finish()
        val formats = lookup(id, awaitProbe) ?: return null
        return if (formats.choices.isEmpty()) finish() else select(id, formats)
    }

    private suspend fun lookup(id: String, awaitProbe: suspend () -> Boolean): PictureFormats? {
        if (!awaitProbe() || !claim()) return null
        val formats = InnerTubeMedia.pictureUrl(id, awaitProbe) { video, _ -> answer(video, false, guarded) }
        kotlin.coroutines.coroutineContext.ensureActive()
        if (formats == null && allowed()) done = true
        return formats
    }

    private fun select(id: String, formats: PictureFormats): MusicVideoSession {
        selected = id
        current = formats
        return this
    }

    fun finish(): MusicVideoSession? {
        done = true
        current = null
        return null
    }

    fun format(maxHeight: Int): PictureFormat? =
        current?.choices?.filter { it.height <= maxHeight }?.maxByOrNull { it.height }

    private fun renew(tag: Int, open: StreamConnection): PictureFormat {
        val id = selected ?: throw ExpiredStreamLink()
        if (!claim()) throw ExpiredStreamLink()
        val formats = pictureFormats(id, answer(id, true, open)) ?: throw ExpiredStreamLink()
        current = formats
        return formats.choices.firstOrNull { it.itag == tag } ?: throw ExpiredStreamLink()
    }

    fun read(
        tag: Int, start: Long, count: Int, signal: Job? = null, active: () -> Boolean,
    ): Pair<Long, ByteArray> {
        if (start !in 0L until 256_000_000L || count !in 1..256 * 1024) throw IOException("Invalid video range")
        val open = connection(signal)
        fun fetch(format: PictureFormat): Pair<Long, ByteArray> {
            if (!active() || !allowed() || done) throw IOException()
            if (format.expires <= System.currentTimeMillis()) throw ExpiredStreamLink()
            val result = mediaRange(format.url, start, count, open, "video/mp4") ?: throw IOException()
            if (!active() || !allowed() || done) throw IOException()
            return result
        }
        try {
            val format = current?.choices?.firstOrNull { it.itag == tag } ?: throw IOException()
            try {
                return fetch(format)
            } catch (e: IOException) {
                if (e !is ExpiredStreamLink && (e !is YouTubeAccessDenied || e.statusCode != 403)) throw e
            }
            if (!active() || !allowed()) throw IOException()
            return fetch(renew(tag, open))
        } catch (_: LinkageError) {
            finish()
            throw IOException("Video unavailable")
        } catch (_: Exception) {
            if (active() && signal?.isActive != false && allowed()) finish()
            // Platform error reports may print the message and its cause.
            throw IOException("Video unavailable")
        }
    }
}
