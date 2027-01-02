package app.dazzit.player.stream

import app.dazzit.player.hardware.followsSong
import app.dazzit.player.hardware.plainVideoTitle
import app.dazzit.player.hardware.sameVersion
import app.dazzit.player.ui.LibraryTrack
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
private fun String.key() = lowercase().replace(punctuation, " ").trim()
private fun String.artistKey() = key().removeSuffix("vevo").removeSuffix(" topic").trim()
private fun String.songKey(artist: String) =
    plainVideoTitle(this).replace(suffix, "").key().removePrefix("$artist ")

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
    val duration = track.durationMs
    return results.filter { item ->
        videoIdPattern.matches(item.videoId.orEmpty()) && item.videoId != track.videoId && item.officialUpload() &&
            item.artist.artistKey() == artist && !nonSong.containsMatchIn(item.title) &&
            sameVersion(recording, item.title) && item.title.songKey(artist) == title &&
            item.durationMs > 45_000L && (duration <= 0 || item.durationMs >= duration - 3_000L)
    }.minWithOrNull(compareBy<LibraryTrack>(
        { !followsSong(it.durationMs, duration) },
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
        if (!mime.startsWith("video/mp4") || !mime.contains("avc1") || f.has("audioQuality") ||
            f.has("drmFamilies") || f.has("licenseInfos") || f.optInt("fps") > 30 ||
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
    val trackId: String,
    private val allowed: () -> Boolean,
    private val openConnection: StreamConnection = ::connect,
    private val answer: (String, Boolean, StreamConnection) -> String = { id, fresh, open ->
        InnerTubeMedia.pictureAnswer(id, open, fresh)
    },
) {
    private var attempts = 0
    private var selected: String? = null
    @Volatile private var current: PictureFormats? = null
    @Volatile private var done = false

    private val guarded: StreamConnection = { url ->
        if (!allowed()) throw IOException("Video unavailable")
        openConnection(url).apply { useCaches = false; instanceFollowRedirects = false }
    }

    @Synchronized private fun claim(): Boolean {
        if (done || attempts >= 2) return false
        attempts++
        return true
    }

    suspend fun resolve(track: LibraryTrack, awaitProbe: suspend () -> Boolean): MusicVideoSession? {
        if (done || !awaitProbe()) return null
        if (current != null) return this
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
            return finish()
        }
        val id = chooseMusicVideo(track, results)?.videoId
            ?: return finish()
        val formats = lookup(id, awaitProbe) ?: return null
        return if (formats.choices.isEmpty()) finish() else select(id, formats)
    }

    private suspend fun lookup(id: String, awaitProbe: suspend () -> Boolean): PictureFormats? {
        if (!awaitProbe() || !claim()) return null
        val formats = InnerTubeMedia.pictureUrl(id, awaitProbe) { video, _ -> answer(video, false, guarded) }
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

    private fun renew(tag: Int): PictureFormat {
        val id = selected ?: throw ExpiredStreamLink()
        if (!claim()) throw ExpiredStreamLink()
        val formats = pictureFormats(id, answer(id, true, guarded)) ?: throw ExpiredStreamLink()
        current = formats
        return formats.choices.firstOrNull { it.itag == tag } ?: throw ExpiredStreamLink()
    }

    fun read(tag: Int, start: Long, count: Int, active: () -> Boolean): Pair<Long, ByteArray> {
        fun fetch(format: PictureFormat): Pair<Long, ByteArray> {
            if (!active() || !allowed() || done) throw IOException()
            if (format.expires <= System.currentTimeMillis()) throw ExpiredStreamLink()
            return mediaRange(format.url, start, count, guarded, "video/mp4") ?: throw IOException()
        }
        try {
            val format = current?.choices?.firstOrNull { it.itag == tag } ?: throw IOException()
            try {
                return fetch(format)
            } catch (e: IOException) {
                if (e !is ExpiredStreamLink && (e !is YouTubeAccessDenied || e.statusCode != 403)) throw e
            }
            if (!active() || !allowed()) throw IOException()
            return fetch(renew(tag))
        } catch (_: LinkageError) {
            throw IOException("Video unavailable")
        } catch (_: Exception) {
            // Platform error reports may print the message and its cause.
            throw IOException("Video unavailable")
        }
    }
}
