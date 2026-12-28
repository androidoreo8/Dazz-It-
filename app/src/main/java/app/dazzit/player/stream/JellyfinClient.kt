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

@Serializable
data class JellyfinServerConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val username: String,
    val accessToken: String = "",
    val userId: String = "",
) {
    override fun toString(): String = "JellyfinServerConfig(id=$id, name=$name, username=$username)"
}

data class JellyfinAuthResult(
    val accessToken: String,
    val userId: String,
    val serverName: String,
)

data class JellyfinTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val channels: Int,
    val container: String,
    val bitrateKbps: Int,
    val hasPrimaryImage: Boolean,
)

data class JellyfinPage(
    val items: List<JellyfinTrack>,
    val totalRecordCount: Int,
)

/**
 * Clean-room Jellyfin REST client using the public Jellyfin OpenAPI specification.
 * Streams original audio via `/Audio/{id}/stream?static=true` to avoid server transcoding.
 */
object JellyfinClient {
    internal const val CLIENT_HEADER =
        """MediaBrowser Client="Dazzit", Device="Android", DeviceId="dazzit-android", Version="1.0.1""""

    fun buildStreamUrl(config: JellyfinServerConfig, itemId: String): String {
        val root = config.baseUrl.trim().trimEnd('/')
        val token = URLEncoder.encode(config.accessToken, "UTF-8")
        val id = URLEncoder.encode(itemId, "UTF-8")
        return "$root/Audio/$id/stream?static=true&api_key=$token"
    }

    fun buildCoverArtUrl(config: JellyfinServerConfig, itemId: String, maxSizePx: Int = 512): String {
        val root = config.baseUrl.trim().trimEnd('/')
        val id = URLEncoder.encode(itemId, "UTF-8")
        return "$root/Items/$id/Images/Primary?maxWidth=$maxSizePx&maxHeight=$maxSizePx&quality=90"
    }

    suspend fun authenticateByName(
        baseUrl: String,
        username: String,
        password: String,
    ): Result<JellyfinAuthResult> = withContext(Dispatchers.IO) {
        runCatching {
            val root = baseUrl.trim().trimEnd('/')
            val conn = app.dazzit.player.net.openHttp(URL("$root/Users/AuthenticateByName")).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-Emby-Authorization", CLIENT_HEADER)
            }
            val payload = JSONObject().apply {
                put("Username", username.trim())
                put("Pw", password)
            }.toString()
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) {
                error("Jellyfin auth failed ($code)")
            }
            val json = JSONObject(body)
            val userObj = json.optJSONObject("User")
            val token = json.optString("AccessToken")
            val userId = userObj?.optString("Id").orEmpty()
            if (token.isBlank() || userId.isBlank()) {
                error("Jellyfin auth response missing token or user ID")
            }
            JellyfinAuthResult(
                accessToken = token,
                userId = userId,
                serverName = userObj?.optString("Name").orEmpty().ifBlank { "Jellyfin" },
            )
        }
    }

    suspend fun fetchAudioPage(
        config: JellyfinServerConfig,
        startIndex: Int = 0,
        limit: Int = 200,
    ): Result<JellyfinPage> = withContext(Dispatchers.IO) {
        runCatching {
            val root = config.baseUrl.trim().trimEnd('/')
            val userId = URLEncoder.encode(config.userId, "UTF-8")
            val url = "$root/Users/$userId/Items" +
                "?IncludeItemTypes=Audio&Recursive=true" +
                "&Fields=MediaSources,MediaStreams,PrimaryImageAspectRatio" +
                "&SortBy=SortName&SortOrder=Ascending" +
                "&StartIndex=${startIndex.coerceAtLeast(0)}&Limit=${limit.coerceIn(1, 500)}"
            val conn = app.dazzit.player.net.openHttp(URL(url)).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 20_000
                setRequestProperty("X-Emby-Token", config.accessToken)
                setRequestProperty("X-Emby-Authorization", CLIENT_HEADER)
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) {
                error("Jellyfin items request failed ($code)")
            }
            val rootJson = JSONObject(body)
            val total = rootJson.optInt("TotalRecordCount", 0)
            val arr = rootJson.optJSONArray("Items") ?: return@runCatching JellyfinPage(emptyList(), total)
            val items = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("Id").takeIf { it.isNotBlank() } ?: continue
                    val title = obj.optString("Name").ifBlank { "Untitled" }
                    val artists = obj.optJSONArray("Artists")
                    val artist = if (artists != null && artists.length() > 0) {
                        artists.optString(0)
                    } else {
                        obj.optString("AlbumArtist")
                    }.ifBlank { "Unknown Artist" }
                    val album = obj.optString("Album").ifBlank { "Unknown Album" }
                    val runTimeTicks = obj.optLong("RunTimeTicks", 0L)
                    val durationMs = (runTimeTicks / 10_000L).coerceAtLeast(0L)
                    val streams = obj.optJSONArray("MediaStreams")
                    var sr = 44_100
                    var bd = 16
                    var ch = 2
                    var brKbps = 0
                    if (streams != null) {
                        for (s in 0 until streams.length()) {
                            val st = streams.optJSONObject(s) ?: continue
                            if (st.optString("Type").equals("Audio", ignoreCase = true)) {
                                sr = st.optInt("SampleRate", sr).takeIf { it > 0 } ?: sr
                                bd = st.optInt("BitDepth", bd).takeIf { it > 0 } ?: bd
                                ch = st.optInt("Channels", ch).takeIf { it > 0 } ?: ch
                                brKbps = st.optInt("BitRate", 0) / 1000
                                break
                            }
                        }
                    }
                    val container = obj.optString("Container").lowercase()
                    val imageTags = obj.optJSONObject("ImageTags")
                    val hasPrimary = imageTags != null && imageTags.has("Primary")
                    add(
                        JellyfinTrack(
                            id = id,
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = durationMs,
                            sampleRateHz = sr,
                            bitDepth = bd,
                            channels = ch,
                            container = container,
                            bitrateKbps = brKbps,
                            hasPrimaryImage = hasPrimary,
                        ),
                    )
                }
            }
            JellyfinPage(items = items, totalRecordCount = total)
        }
    }

    fun toLibraryTrack(config: JellyfinServerConfig, track: JellyfinTrack): LibraryTrack {
        val codec = LocalCodec.fromMimeOrExtension(
            mimeType = null,
            fileName = "track.${track.container.ifBlank { "flac" }}",
        )
        return LibraryTrack(
            id = "jellyfin:${config.id}:${track.id}",
            title = track.title,
            artist = track.artist,
            album = track.album,
            codec = codec,
            format = AudioFormat(
                sampleRate = track.sampleRateHz.coerceAtLeast(44_100),
                bitDepth = track.bitDepth.coerceIn(16, 32),
                channels = track.channels.coerceIn(1, 2),
            ),
            durationMs = track.durationMs,
            bitrateKbps = track.bitrateKbps,
            uri = Uri.parse(buildStreamUrl(config, track.id)),
            coverUrl = if (track.hasPrimaryImage) buildCoverArtUrl(config, track.id) else "",
        )
    }
}
