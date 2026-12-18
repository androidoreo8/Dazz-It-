package app.dazzit.player.stream

import android.media.MediaCodecList
import android.media.MediaFormat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

internal fun connect(url: String): HttpURLConnection {
    require(URL(url).protocol == "https")
    return (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 4500
        readTimeout = 10000
        setRequestProperty("Connection", "keep-alive")
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
    }
}

private val GOOGLE_USERCONTENT_SIZE_REGEX = Regex("=w\\d+-h\\d+[^/?&]*|=s\\d+[^/?&]*")
private val YTIMG_THUMB_REGEX = Regex("/(default|mqdefault|hqdefault|sddefault)\\.(jpg|webp)(\\?.*)?$", RegexOption.IGNORE_CASE)

/**
 * Rewrites YouTube Music / Google artwork thumbnail URLs to request maximum available resolution.
 */
fun upgradeYouTubeArtworkUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) return trimmed
    val normalized = if (trimmed.startsWith("http://")) "https://${trimmed.removePrefix("http://")}" else trimmed
    val host = runCatching { URL(normalized).host.lowercase() }.getOrDefault("")
    if (host.endsWith("googleusercontent.com") || host.endsWith("ggpht.com")) {
        return if (GOOGLE_USERCONTENT_SIZE_REGEX.containsMatchIn(normalized)) {
            GOOGLE_USERCONTENT_SIZE_REGEX.replace(normalized, "=w1200-h1200-l90-rj")
        } else if ('=' in normalized.substringAfterLast('/')) {
            normalized.substringBeforeLast('=') + "=w1200-h1200-l90-rj"
        } else {
            "$normalized=w1200-h1200-l90-rj"
        }
    }
    if (host.endsWith("ytimg.com")) {
        return YTIMG_THUMB_REGEX.replace(normalized, "/maxresdefault.jpg")
    }
    return normalized
}

private fun fetch(
    url: String,
    body: JSONObject? = null,
    session: InnerTubeSession? = null,
): JSONObject {
    val c = connect(url)
    try {
        InnerTubeAuthInterceptor.apply(c, session)
        if (body != null) {
            c.setRequestProperty("Content-Type", "application/json")
            c.doOutput = true
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = c.responseCode
        if ((code == 401 || code == 403) && session != null) {
            throw InnerTubeSessionExpiredException(code)
        }
        if (code >= 400) {
            throw IOException("InnerTube HTTP $code")
        }
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    } finally {
        c.disconnect()
    }
}

internal fun request(
    endpoint: String,
    args: JSONObject,
    session: InnerTubeSession? = null,
): JSONObject {
    val (hl, gl) = InnerTubeLocaleContext.resolve()
    val client = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", "1.20250915.01.00")
        .put("hl", hl)
        .put("gl", gl)
    return fetch(
        url = "https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false",
        body = args.put("context", JSONObject().put("client", client)),
        session = session,
    )
}

internal fun objects(value: Any?): Sequence<JSONObject> = sequence {
    when (value) {
        is JSONObject -> {
            yield(value)
            for (k in value.keys()) yieldAll(objects(value.opt(k)))
        }
        is JSONArray -> for (i in 0 until value.length()) yieldAll(objects(value.opt(i)))
    }
}

private fun JSONObject.runs() = optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
private fun duration(text: String): Long = if (text.matches(Regex("(?:[0-9]+:){1,2}[0-9]{2}")))
    text.split(':').fold(0L) { a, b -> a * 60 + b.toLong() } * 1000 else 0L

private fun song(id: String, title: String, artist: String, album: String, ms: Long, art: String): LibraryTrack? {
    if (!id.matches(Regex("[A-Za-z0-9_-]{11}")) || title.isBlank()) return null
    val highResArt = upgradeYouTubeArtworkUrl(art)
    return LibraryTrack(
        id = "yt:$id",
        title = title,
        artist = artist,
        album = album,
        codec = LocalCodec.OPUS,
        format = AudioFormat(48000, 16, 2),
        durationMs = ms,
        bitrateKbps = 0,
        videoId = id,
        coverUrl = highResArt,
    )
}

internal fun parseTrackNodes(data: JSONObject): List<LibraryTrack> {
    return objects(data).mapNotNull { node ->
        val row = node.optJSONObject("musicResponsiveListItemRenderer")
            ?: node.optJSONObject("musicTwoRowItemRenderer") ?: return@mapNotNull null
        fun column(i: Int) = row.optJSONArray("flexColumns")?.optJSONObject(i)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.runs().orEmpty()
        val id = row.optJSONObject("playlistItemData")?.optString("videoId").orEmpty().ifBlank {
            objects(row).mapNotNull { it.optJSONObject("watchEndpoint")?.optString("videoId") }.firstOrNull().orEmpty()
        }
        val subtitle = row.optJSONObject("subtitle")?.optJSONArray("runs")
        val artist = column(1).ifBlank {
            val first = subtitle?.optJSONObject(0)?.optString("text").orEmpty()
            if (first in listOf("Song", "Video")) subtitle?.optJSONObject(2)?.optString("text").orEmpty() else first
        }
        val art = objects(row).map { it.optString("url") }.lastOrNull { it.startsWith("https://") }.orEmpty()
        song(
            id = id,
            title = column(0).ifBlank { row.optJSONObject("title")?.runs().orEmpty() },
            artist = artist,
            album = column(2),
            ms = objects(row).map { duration(it.optString("text")) }.firstOrNull { it > 0 } ?: 0,
            art = art,
        )
    }.distinctBy { it.id }.take(50).toList()
}

internal fun catalogue(query: String, session: InnerTubeSession? = null): List<LibraryTrack> {
    val data = if (query.isBlank()) {
        request("browse", JSONObject().put("browseId", "FEmusic_home"), session)
    } else {
        request(
            endpoint = "search",
            args = JSONObject().put("query", query).put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
            session = session,
        )
    }
    return parseTrackNodes(data)
}

internal fun likedMusic(session: InnerTubeSession): List<LibraryTrack> {
    val data = request("browse", JSONObject().put("browseId", "FEmusic_liked_videos"), session)
    return parseTrackNodes(data)
}

internal fun fetchYouTubeHomeShelves(
    session: InnerTubeSession? = null,
    continuation: String? = null,
): YouTubeHomeBrowseResult {
    val args = if (!continuation.isNullOrBlank()) {
        JSONObject().put("continuation", continuation)
    } else {
        JSONObject().put("browseId", "FEmusic_home")
    }
    val data = request("browse", args, session)
    val pages = mutableListOf<HomeRecommendationPage>()
    objects(data).forEachIndexed { idx, node ->
        val shelf = node.optJSONObject("musicCarouselShelfRenderer")
            ?: node.optJSONObject("musicShelfRenderer")
            ?: return@forEachIndexed
        val headerTitle = shelf.optJSONObject("header")
            ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
            ?.optJSONObject("title")
            ?.runs()
            ?.takeIf { it.isNotBlank() }
            ?: shelf.optJSONObject("title")?.runs()?.takeIf { it.isNotBlank() }
            ?: "YouTube Mix"
        val tracks = parseTrackNodes(shelf)
        if (tracks.isNotEmpty()) {
            val cover = tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
            val isRecap = headerTitle.contains("recap", ignoreCase = true) ||
                headerTitle.contains("rewind", ignoreCase = true)
            pages += HomeRecommendationPage(
                id = "yt_shelf_${headerTitle.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_$idx",
                title = headerTitle,
                sourceTag = if (isRecap) "YouTube Rewind" else "YouTube Music",
                tracks = tracks,
                coverUrl = cover,
                isYouTubeRewind = isRecap,
            )
        }
    }
    val nextToken = objects(data)
        .mapNotNull { it.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { c -> c.isNotBlank() } }
        .firstOrNull()
    return YouTubeHomeBrowseResult(
        pages = pages.distinctBy { it.id },
        nextContinuation = nextToken,
    )
}

internal fun fetchYouTubeRewind(session: InnerTubeSession? = null): HomeRecommendationPage? {
    if (session == null || !session.hasValidAuth) return null
    return try {
        val data = request("browse", JSONObject().put("browseId", "FEmusic_listening_overview"), session)
        val tracks = parseTrackNodes(data)
        if (tracks.isNotEmpty()) {
            HomeRecommendationPage(
                id = "yt_rewind",
                title = "Your Recap",
                sourceTag = "YouTube Rewind",
                tracks = tracks,
                coverUrl = tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty(),
                isYouTubeRewind = true,
            )
        } else {
            fetchYouTubeHomeShelves(session = session).pages.firstOrNull { it.isYouTubeRewind }
        }
    } catch (e: InnerTubeSessionExpiredException) {
        throw e
    } catch (_: Exception) {
        runCatching {
            fetchYouTubeHomeShelves(session = session).pages.firstOrNull { it.isYouTubeRewind }
        }.getOrNull()
    }
}

internal fun fetchAccountProfile(session: InnerTubeSession): InnerTubeAccountProfile {
    val menuJson = request("account/account_menu", JSONObject(), session)
    return InnerTubeCookieParser.extractAccountProfile(menuJson)
}

data class Stream(val url: String, val codec: LocalCodec, val kbps: Int, val rate: Int)

private object Pipe : Downloader() {
    init { NewPipe.init(this) }
    override fun execute(request: Request): Response {
        val c = connect(request.url())
        try {
            c.requestMethod = request.httpMethod()
            request.headers().forEach { (k, v) -> c.setRequestProperty(k, v.joinToString(", ")) }
            request.dataToSend()?.let { bytes ->
                c.doOutput = true
                c.outputStream.use { it.write(bytes) }
            }
            val input = if (c.responseCode >= 400) c.errorStream else c.inputStream
            return Response(
                c.responseCode,
                c.responseMessage.orEmpty(),
                c.headerFields.filterKeys { it != null },
                input?.bufferedReader()?.use { it.readText() }.orEmpty(),
                c.url.toString(),
            )
        } finally {
            c.disconnect()
        }
    }

    @Synchronized
    fun formats(id: String): List<Stream> {
        val ex = ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id")
        ex.fetchPage()
        return ex.audioStreams.mapNotNull {
            if (!it.isUrl) return@mapNotNull null
            val codec = when (it.itag) {
                249, 250, 251 -> LocalCodec.OPUS
                139, 140, 141 -> LocalCodec.AAC
                else -> return@mapNotNull null
            }
            Stream(it.content, codec, it.averageBitrate, if (codec == LocalCodec.OPUS) 48000 else 44100)
        }
    }
}

private data class CachedResolvedStream(
    val stream: Stream,
    val expiresAtMs: Long,
)

private const val STREAM_URL_CACHE_TTL_MS = 12 * 60 * 1000L
private val resolvedStreamCache = ConcurrentHashMap<String, CachedResolvedStream>()

private val deviceSupportsOpus: Boolean by lazy {
    runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS)
            .findDecoderForFormat(MediaFormat.createAudioFormat("audio/opus", 48000, 2)) != null
    }.getOrDefault(true)
}

internal fun invalidateResolvedStreamCache(id: String) {
    resolvedStreamCache.keys.filter { it.startsWith("$id:") }.forEach { resolvedStreamCache.remove(it) }
}

internal fun resolveStream(id: String, resolver: Resolver, session: InnerTubeSession? = null): Stream {
    require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
    val cacheKey = "$id:${resolver.name}:${session?.hasValidAuth == true}"
    val now = System.currentTimeMillis()
    resolvedStreamCache[cacheKey]?.let { cached ->
        if (cached.expiresAtMs > now) return cached.stream
        resolvedStreamCache.remove(cacheKey)
    }
    val formats = if (resolver == Resolver.NewPipeExtractor) {
        Pipe.formats(id)
    } else {
        val response = request("player", JSONObject().put("videoId", id), session)
        val list = response.getJSONObject("streamingData").getJSONArray("adaptiveFormats")
        (0 until list.length()).mapNotNull {
            val f = list.getJSONObject(it)
            val mime = f.optString("mimeType")
            val codec = when {
                mime.startsWith("audio/webm") && mime.contains("opus") -> LocalCodec.OPUS
                mime.startsWith("audio/mp4") -> LocalCodec.AAC
                else -> return@mapNotNull null
            }
            Stream(
                url = f.optString("url"),
                codec = codec,
                kbps = f.optInt("bitrate") / 1000,
                rate = f.optInt("audioSampleRate", if (codec == LocalCodec.OPUS) 48000 else 44100),
            )
        }
    }
    val opus = deviceSupportsOpus
    val selected = formats.filter {
        it.url.startsWith("https://") &&
            URL(it.url).host.endsWith(".googlevideo.com") &&
            (opus || it.codec != LocalCodec.OPUS)
    }.maxByOrNull { it.kbps } ?: throw IOException("No playable stream")
    if (resolvedStreamCache.size > 48) {
        resolvedStreamCache.entries.removeIf { it.value.expiresAtMs <= now }
    }
    resolvedStreamCache[cacheKey] = CachedResolvedStream(selected, now + STREAM_URL_CACHE_TTL_MS)
    return selected
}
