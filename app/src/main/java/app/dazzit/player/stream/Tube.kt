package app.dazzit.player.stream

import android.media.MediaCodecList
import android.media.MediaFormat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import org.json.JSONObject
import org.json.JSONArray
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.net.HttpURLConnection
import java.net.URL
import java.io.IOException

internal fun connect(url: String): HttpURLConnection {
    require(URL(url).protocol == "https")
    return (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 15000
        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
    }
}

private fun fetch(url: String, body: JSONObject? = null, token: String? = null): JSONObject {
    val c = connect(url)
    try {
        if (token != null) {
            c.instanceFollowRedirects = false
            c.setRequestProperty("Authorization", "Bearer $token")
        }
        if (body != null) {
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Origin", "https://music.youtube.com")
            c.doOutput = true
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
    } finally { c.disconnect() }
}

private fun request(endpoint: String, args: JSONObject): JSONObject {
    val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20250915.01.00").put("hl", "en")
    return fetch("https://music.youtube.com/youtubei/v1/$endpoint?prettyPrint=false",
        args.put("context", JSONObject().put("client", client)))
}

private fun objects(value: Any?): Sequence<JSONObject> = sequence {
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
    return LibraryTrack("yt:$id", title, artist, album, LocalCodec.OPUS, AudioFormat(48000,16,2),
        ms, 0, videoId = id, coverUrl = art)
}

fun catalogue(query: String): List<LibraryTrack> {
    val data = if (query.isBlank()) request("browse", JSONObject().put("browseId", "FEmusic_home"))
        else request("search", JSONObject().put("query", query).put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"))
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
        song(id, column(0).ifBlank { row.optJSONObject("title")?.runs().orEmpty() }, artist, column(2),
            objects(row).map { duration(it.optString("text")) }.firstOrNull { it > 0 } ?: 0, art)
    }.distinctBy { it.id }.take(50).toList()
}

fun likedMusic(token: String): List<LibraryTrack> {
    val items = fetch("https://www.googleapis.com/youtube/v3/videos?part=snippet,contentDetails&myRating=like&maxResults=50",
        token = token).getJSONArray("items")
    return (0 until items.length()).mapNotNull {
        val item = items.getJSONObject(it)
        val s = item.getJSONObject("snippet")
        if (s.optString("categoryId") != "10") return@mapNotNull null
        song(item.getString("id"), s.getString("title"), s.getString("channelTitle"), "",
            java.time.Duration.parse(item.getJSONObject("contentDetails").getString("duration")).toMillis(),
            s.getJSONObject("thumbnails").getJSONObject("default").getString("url"))
    }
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
            return Response(c.responseCode, c.responseMessage.orEmpty(), c.headerFields.filterKeys { it != null },
                input?.bufferedReader()?.use { it.readText() }.orEmpty(), c.url.toString())
        } finally { c.disconnect() }
    }

    @Synchronized fun formats(id: String): List<Stream> {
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

fun resolveStream(id: String, resolver: Resolver): Stream {
    require(id.matches(Regex("[A-Za-z0-9_-]{11}")))
    val formats = if (resolver == Resolver.NewPipeExtractor) Pipe.formats(id) else {
        val response = request("player", JSONObject().put("videoId", id))
        val list = response.getJSONObject("streamingData").getJSONArray("adaptiveFormats")
        (0 until list.length()).mapNotNull {
            val f = list.getJSONObject(it)
            val mime = f.optString("mimeType")
            val codec = when {
                mime.startsWith("audio/webm") && mime.contains("opus") -> LocalCodec.OPUS
                mime.startsWith("audio/mp4") -> LocalCodec.AAC
                else -> return@mapNotNull null
            }
            Stream(f.optString("url"), codec, f.optInt("bitrate") / 1000,
                f.optInt("audioSampleRate", if (codec == LocalCodec.OPUS) 48000 else 44100))
        }
    }
    val opus = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        .findDecoderForFormat(MediaFormat.createAudioFormat("audio/opus", 48000, 2)) != null
    return formats.filter { it.url.startsWith("https://") && URL(it.url).host.endsWith(".googlevideo.com") &&
        (opus || it.codec != LocalCodec.OPUS) }.maxByOrNull { it.kbps } ?: throw IOException("No playable stream")
}
