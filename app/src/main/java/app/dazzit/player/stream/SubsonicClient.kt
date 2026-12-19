package app.dazzit.player.stream

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

@Serializable
data class SubsonicServerConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String,
    val password: String,
    val useLegacyAuth: Boolean = false,
)

data class SubsonicAlbum(
    val id: String,
    val title: String,
    val artist: String,
    val songCount: Int,
    val coverArtId: String? = null,
    val year: Int? = null,
)

data class SubsonicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val bitRateKbps: Int,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val channels: Int,
    val suffix: String,
    val contentType: String,
    val coverArtId: String? = null,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
)

/**
 * Clean-room Subsonic / OpenSubsonic / Navidrome REST client (API v1.16.1).
 * Uses salted MD5 token auth (`t = md5(password + salt)`) and requests `format=raw`
 * on `stream.view` to preserve lossless FLAC/WAV/ALAC bitstreams without transcoding.
 */
object SubsonicClient {
    private const val API_VERSION = "1.16.1"
    private const val CLIENT_NAME = "Dazzit"
    private val rng = SecureRandom()

    fun generateSalt(length: Int = 12): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(length) {
            repeat(length) { append(chars[rng.nextInt(chars.length)]) }
        }
    }

    fun computeAuthToken(password: String, salt: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest((password + salt).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun buildEndpointUrl(
        config: SubsonicServerConfig,
        endpoint: String,
        extraParams: Map<String, String> = emptyMap(),
        saltOverride: String? = null,
    ): String {
        val root = config.baseUrl.trim().trimEnd('/')
        val params = LinkedHashMap<String, String>()
        params["u"] = config.username
        if (config.useLegacyAuth) {
            params["p"] = config.password
        } else {
            val salt = saltOverride ?: generateSalt()
            params["t"] = computeAuthToken(config.password, salt)
            params["s"] = salt
        }
        params["v"] = API_VERSION
        params["c"] = CLIENT_NAME
        params["f"] = "json"
        params.putAll(extraParams)
        val query = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$root/rest/$endpoint?$query"
    }

    fun buildStreamUrl(config: SubsonicServerConfig, songId: String): String {
        return buildEndpointUrl(
            config = config,
            endpoint = "stream.view",
            extraParams = mapOf(
                "id" to songId,
                "format" to "raw",
            ),
        )
    }

    fun buildCoverArtUrl(config: SubsonicServerConfig, coverArtId: String, sizePx: Int = 512): String {
        return buildEndpointUrl(
            config = config,
            endpoint = "getCoverArt.view",
            extraParams = mapOf(
                "id" to coverArtId,
                "size" to sizePx.toString(),
            ),
        )
    }

    suspend fun ping(config: SubsonicServerConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = getJson(buildEndpointUrl(config, "ping.view"))
            val root = resp.optJSONObject("subsonic-response")
                ?: error("Invalid Subsonic response")
            if (root.optString("status") != "ok") {
                val err = root.optJSONObject("error")?.optString("message") ?: "Auth failed"
                error(err)
            }
            val serverType = root.optString("type").ifBlank { "Subsonic" }
            val serverVer = root.optString("serverVersion").ifBlank { root.optString("version") }
            "$serverType $serverVer".trim()
        }
    }

    suspend fun getRecentAlbums(
        config: SubsonicServerConfig,
        type: String = "newest",
        size: Int = 30,
    ): Result<List<SubsonicAlbum>> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = getJson(
                buildEndpointUrl(
                    config,
                    "getAlbumList2.view",
                    mapOf("type" to type, "size" to size.toString()),
                )
            )
            val albums = resp.optJSONObject("subsonic-response")
                ?.optJSONObject("albumList2")
                ?.optJSONArray("album")
                ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until albums.length()) {
                    val obj = albums.optJSONObject(i) ?: continue
                    add(
                        SubsonicAlbum(
                            id = obj.optString("id"),
                            title = obj.optString("name").ifBlank { obj.optString("title") },
                            artist = obj.optString("artist", "Unknown Artist"),
                            songCount = obj.optInt("songCount", 0),
                            coverArtId = obj.optString("coverArt").takeIf { it.isNotBlank() },
                            year = obj.optInt("year", 0).takeIf { it > 0 },
                        )
                    )
                }
            }
        }
    }

    suspend fun getAlbumTracks(
        config: SubsonicServerConfig,
        albumId: String,
    ): Result<List<SubsonicTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = getJson(
                buildEndpointUrl(config, "getAlbum.view", mapOf("id" to albumId))
            )
            val songs = resp.optJSONObject("subsonic-response")
                ?.optJSONObject("album")
                ?.optJSONArray("song")
                ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until songs.length()) {
                    val obj = songs.optJSONObject(i) ?: continue
                    add(parseSongObject(obj))
                }
            }
        }
    }

    suspend fun searchTracks(
        config: SubsonicServerConfig,
        query: String,
        songCount: Int = 30,
    ): Result<List<SubsonicTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = getJson(
                buildEndpointUrl(
                    config,
                    "search3.view",
                    mapOf(
                        "query" to query,
                        "songCount" to songCount.toString(),
                        "albumCount" to "0",
                        "artistCount" to "0",
                    ),
                )
            )
            val songs = resp.optJSONObject("subsonic-response")
                ?.optJSONObject("searchResult3")
                ?.optJSONArray("song")
                ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until songs.length()) {
                    val obj = songs.optJSONObject(i) ?: continue
                    add(parseSongObject(obj))
                }
            }
        }
    }

    fun toLibraryTrack(config: SubsonicServerConfig, track: SubsonicTrack): LibraryTrack {
        val streamUrl = buildStreamUrl(config, track.id)
        val coverUrl = track.coverArtId?.let { buildCoverArtUrl(config, it) }.orEmpty()
        val codec = LocalCodec.fromMimeOrExtension(track.contentType, "track.${track.suffix}")
        return LibraryTrack(
            id = "subsonic:${config.id}:${track.id}",
            title = track.title,
            artist = track.artist,
            album = track.album,
            codec = codec,
            format = AudioFormat(
                sampleRate = track.sampleRateHz.coerceAtLeast(44_100),
                bitDepth = track.bitDepth.coerceIn(16, 32),
                channels = track.channels.coerceIn(1, 2),
            ),
            durationMs = track.durationSec.toLong() * 1000L,
            bitrateKbps = track.bitRateKbps,
            uri = Uri.parse(streamUrl),
            coverUrl = coverUrl,
            replayGainTrackDb = track.replayGainTrackDb,
            replayGainAlbumDb = track.replayGainAlbumDb,
        )
    }

    internal fun parseSongObject(obj: JSONObject): SubsonicTrack {
        val rg = obj.optJSONObject("replayGain")
        return SubsonicTrack(
            id = obj.optString("id"),
            title = obj.optString("title", "Untitled"),
            artist = obj.optString("artist", "Unknown Artist"),
            album = obj.optString("album", "Subsonic"),
            durationSec = obj.optInt("duration", 0),
            bitRateKbps = obj.optInt("bitRate", 0),
            sampleRateHz = obj.optInt("samplingRate", 44_100).takeIf { it > 0 } ?: 44_100,
            bitDepth = obj.optInt("bitDepth", 16).takeIf { it > 0 } ?: 16,
            channels = obj.optInt("channelCount", 2).takeIf { it > 0 } ?: 2,
            suffix = obj.optString("suffix", "flac"),
            contentType = obj.optString("contentType", "audio/flac"),
            coverArtId = obj.optString("coverArt").takeIf { it.isNotBlank() },
            replayGainTrackDb = rg?.takeIf { it.has("trackGain") }?.optDouble("trackGain")?.toFloat(),
            replayGainAlbumDb = rg?.takeIf { it.has("albumGain") }?.optDouble("albumGain")?.toFloat(),
        )
    }

    private fun getJson(urlStr: String): JSONObject {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("HTTP $code")
            return JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }
}
