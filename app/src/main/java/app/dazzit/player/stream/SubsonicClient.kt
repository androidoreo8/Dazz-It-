package app.dazzit.player.stream

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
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
    val allowInsecureHttp: Boolean = false,
) {
    override fun toString(): String =
        "SubsonicServerConfig(id=$id, name=$name, baseUrl=$baseUrl, username=$username, allowInsecureHttp=$allowInsecureHttp)"
}

data class SubsonicPingStatus(
    val ok: Boolean,
    val serverType: String = "Subsonic",
    val version: String = "",
    val openSubsonic: Boolean = false,
    val errorCode: Int? = null,
    val errorMessage: String? = null,
) {
    fun label(): String = "$serverType $version".trim()
}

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
 * Uses salted MD5 token auth (`t = md5(password + salt)`, `s = salt`) and requests `format=raw`
 * on `stream.view` to preserve lossless FLAC/WAV/ALAC bitstreams without transcoding.
 */
object SubsonicClient {
    const val API_VERSION = "1.16.1"
    private const val CLIENT_NAME = "Dazzit"
    private val RESERVED_PARAMS = setOf("u", "p", "t", "s", "v", "c", "f")
    private val jsonParser = Json { ignoreUnknownKeys = true }
    private val rng = SecureRandom()

    fun normalizeBaseUrl(rawUrl: String, allowInsecureHttp: Boolean = false): String {
        val trimmed = rawUrl.trim()
        require(trimmed.isNotEmpty()) { "Server URL is required" }
        val uri = try {
            URI(trimmed)
        } catch (e: URISyntaxException) {
            throw IllegalArgumentException("Invalid server URL", e)
        }
        val scheme = uri.scheme?.lowercase()
        require(scheme == "https" || scheme == "http") {
            "Server URL must use https:// (or http:// when opted in or localhost)"
        }
        require(uri.rawUserInfo == null) { "Server URL must not contain embedded credentials" }
        require(uri.rawQuery == null && uri.rawFragment == null) {
            "Server URL must not contain a query string or fragment"
        }
        val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("Server URL is missing a host")
        val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]"
        require(scheme == "https" || allowInsecureHttp || isLoopback) {
            "HTTP is only allowed for localhost or when explicitly enabled"
        }
        if (uri.port != -1) {
            require(uri.port in 1..65535) { "Invalid server port" }
        }
        val portPart = when {
            uri.port == -1 -> ""
            scheme == "https" && uri.port == 443 -> ""
            scheme == "http" && uri.port == 80 -> ""
            else -> ":${uri.port}"
        }
        var path = (uri.rawPath ?: "").trimEnd('/')
        path = when {
            path.equals("/rest", ignoreCase = true) -> ""
            path.endsWith("/rest", ignoreCase = true) -> path.dropLast(5).trimEnd('/')
            else -> path
        }
        return "$scheme://$host$portPart$path"
    }

    fun generateSalt(length: Int = 12): String {
        require(length >= 6) { "Auth salt length must be at least 6" }
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(length) {
            repeat(length) { append(chars[rng.nextInt(chars.length)]) }
        }
    }

    fun computeAuthToken(password: String, salt: String): String {
        require(salt.isNotBlank()) { "Auth salt must not be blank" }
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
        require(config.username.isNotBlank()) { "Subsonic username is required" }
        require(!config.useLegacyAuth) {
            "Legacy raw-password auth is disabled; use salted MD5 token auth"
        }
        require(extraParams.keys.none { it in RESERVED_PARAMS }) {
            "Reserved Subsonic auth or protocol parameter cannot be overridden"
        }
        val cleanEndpoint = endpoint.trim()
        require(
            cleanEndpoint.isNotEmpty() &&
                !cleanEndpoint.contains('/') &&
                !cleanEndpoint.contains('?') &&
                !cleanEndpoint.contains('#'),
        ) { "Invalid Subsonic endpoint name" }

        val root = normalizeBaseUrl(config.baseUrl, config.allowInsecureHttp)
        val salt = saltOverride ?: generateSalt()
        require(salt.isNotBlank()) { "Auth salt must not be blank" }

        val params = LinkedHashMap<String, String>()
        params["u"] = config.username
        params["t"] = computeAuthToken(config.password, salt)
        params["s"] = salt
        params["v"] = API_VERSION
        params["c"] = CLIENT_NAME
        params["f"] = "json"
        params.putAll(extraParams)
        val query = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$root/rest/$cleanEndpoint?$query"
    }

    fun buildPingUrl(config: SubsonicServerConfig, saltOverride: String? = null): String {
        return buildEndpointUrl(config = config, endpoint = "ping.view", saltOverride = saltOverride)
    }

    fun buildAlbumList2Url(
        config: SubsonicServerConfig,
        type: String = "newest",
        size: Int = 30,
        offset: Int = 0,
        saltOverride: String? = null,
    ): String {
        require(type.isNotBlank()) { "Album list type is required" }
        return buildEndpointUrl(
            config = config,
            endpoint = "getAlbumList2.view",
            extraParams = mapOf(
                "type" to type.trim(),
                "size" to size.coerceIn(1, 500).toString(),
                "offset" to offset.coerceAtLeast(0).toString(),
            ),
            saltOverride = saltOverride,
        )
    }

    fun buildAlbumUrl(
        config: SubsonicServerConfig,
        albumId: String,
        saltOverride: String? = null,
    ): String {
        require(albumId.isNotBlank()) { "Album ID is required" }
        return buildEndpointUrl(
            config = config,
            endpoint = "getAlbum.view",
            extraParams = mapOf("id" to albumId),
            saltOverride = saltOverride,
        )
    }

    fun buildSongUrl(
        config: SubsonicServerConfig,
        songId: String,
        saltOverride: String? = null,
    ): String {
        require(songId.isNotBlank()) { "Song ID is required" }
        return buildEndpointUrl(
            config = config,
            endpoint = "getSong.view",
            extraParams = mapOf("id" to songId),
            saltOverride = saltOverride,
        )
    }

    fun buildStreamUrl(
        config: SubsonicServerConfig,
        songId: String,
        saltOverride: String? = null,
    ): String {
        require(songId.isNotBlank()) { "Song ID is required" }
        return buildEndpointUrl(
            config = config,
            endpoint = "stream.view",
            extraParams = mapOf(
                "id" to songId,
                "format" to "raw",
            ),
            saltOverride = saltOverride,
        )
    }

    fun buildCoverArtUrl(
        config: SubsonicServerConfig,
        coverArtId: String,
        sizePx: Int = 512,
        saltOverride: String? = null,
    ): String {
        require(coverArtId.isNotBlank()) { "Cover art ID is required" }
        return buildEndpointUrl(
            config = config,
            endpoint = "getCoverArt.view",
            extraParams = mapOf(
                "id" to coverArtId,
                "size" to sizePx.coerceAtLeast(1).toString(),
            ),
            saltOverride = saltOverride,
        )
    }

    fun buildSearch3Url(
        config: SubsonicServerConfig,
        query: String,
        songCount: Int = 30,
        albumCount: Int = 0,
        artistCount: Int = 0,
        saltOverride: String? = null,
    ): String {
        return buildEndpointUrl(
            config = config,
            endpoint = "search3.view",
            extraParams = mapOf(
                "query" to query,
                "songCount" to songCount.coerceAtLeast(0).toString(),
                "albumCount" to albumCount.coerceAtLeast(0).toString(),
                "artistCount" to artistCount.coerceAtLeast(0).toString(),
            ),
            saltOverride = saltOverride,
        )
    }

    fun parsePingResponse(rawJson: String): SubsonicPingStatus {
        val root = parseResponseRoot(rawJson)
        val ok = root.str("status") == "ok"
        val err = root["error"] as? JsonObject
        val serverType = root.str("type").orEmpty().ifBlank { "Subsonic" }
        val version = root.str("serverVersion").orEmpty().ifBlank { root.str("version").orEmpty() }
        return SubsonicPingStatus(
            ok = ok,
            serverType = serverType,
            version = version,
            openSubsonic = root.boolVal("openSubsonic") ?: false,
            errorCode = err?.intVal("code"),
            errorMessage = err?.str("message"),
        )
    }

    fun parseAlbumList2Response(rawJson: String): List<SubsonicAlbum> {
        val root = parseResponseRoot(rawJson)
        requireOk(root)
        val albums = (root["albumList2"] as? JsonObject)
            ?.get("album") as? JsonArray
            ?: return emptyList()
        return albums.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj.str("name").orEmpty().ifBlank { obj.str("title").orEmpty() }
            SubsonicAlbum(
                id = id,
                title = title,
                artist = obj.str("artist").orEmpty().ifBlank { "Unknown Artist" },
                songCount = obj.intVal("songCount") ?: 0,
                coverArtId = obj.str("coverArt")?.takeIf { it.isNotBlank() },
                year = obj.intVal("year")?.takeIf { it > 0 },
            )
        }
    }

    fun parseAlbumSongsResponse(rawJson: String): List<SubsonicTrack> {
        val root = parseResponseRoot(rawJson)
        requireOk(root)
        val songs = (root["album"] as? JsonObject)
            ?.get("song") as? JsonArray
            ?: return emptyList()
        return songs.mapNotNull { (it as? JsonObject)?.let(::parseSongObject) }
    }

    fun parseSongResponse(rawJson: String): SubsonicTrack? {
        val root = parseResponseRoot(rawJson)
        requireOk(root)
        val song = root["song"] as? JsonObject ?: return null
        return parseSongObject(song)
    }

    fun parseSearch3SongsResponse(rawJson: String): List<SubsonicTrack> {
        val root = parseResponseRoot(rawJson)
        requireOk(root)
        val songs = (root["searchResult3"] as? JsonObject)
            ?.get("song") as? JsonArray
            ?: return emptyList()
        return songs.mapNotNull { (it as? JsonObject)?.let(::parseSongObject) }
    }

    suspend fun ping(config: SubsonicServerConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val status = parsePingResponse(getRawJson(buildPingUrl(config)))
            if (!status.ok) error(status.errorMessage ?: "Auth failed")
            status.label()
        }
    }

    suspend fun getRecentAlbums(
        config: SubsonicServerConfig,
        type: String = "newest",
        size: Int = 30,
    ): Result<List<SubsonicAlbum>> = withContext(Dispatchers.IO) {
        runCatching {
            parseAlbumList2Response(getRawJson(buildAlbumList2Url(config, type = type, size = size)))
        }
    }

    suspend fun getAlbumTracks(
        config: SubsonicServerConfig,
        albumId: String,
    ): Result<List<SubsonicTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            parseAlbumSongsResponse(getRawJson(buildAlbumUrl(config, albumId)))
        }
    }

    suspend fun getSong(
        config: SubsonicServerConfig,
        songId: String,
    ): Result<SubsonicTrack?> = withContext(Dispatchers.IO) {
        runCatching {
            parseSongResponse(getRawJson(buildSongUrl(config, songId)))
        }
    }

    suspend fun searchTracks(
        config: SubsonicServerConfig,
        query: String,
        songCount: Int = 30,
    ): Result<List<SubsonicTrack>> = withContext(Dispatchers.IO) {
        runCatching {
            parseSearch3SongsResponse(getRawJson(buildSearch3Url(config, query = query, songCount = songCount)))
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

    private fun parseSongObject(obj: JsonObject): SubsonicTrack? {
        val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val rg = obj["replayGain"] as? JsonObject
        return SubsonicTrack(
            id = id,
            title = obj.str("title").orEmpty().ifBlank { "Untitled" },
            artist = obj.str("artist").orEmpty().ifBlank { "Unknown Artist" },
            album = obj.str("album").orEmpty().ifBlank { "Subsonic" },
            durationSec = obj.intVal("duration") ?: 0,
            bitRateKbps = obj.intVal("bitRate") ?: 0,
            sampleRateHz = obj.intVal("samplingRate")?.takeIf { it > 0 } ?: 44_100,
            bitDepth = obj.intVal("bitDepth")?.takeIf { it > 0 } ?: 16,
            channels = obj.intVal("channelCount")?.takeIf { it > 0 } ?: 2,
            suffix = obj.str("suffix").orEmpty().ifBlank { "flac" },
            contentType = obj.str("contentType").orEmpty().ifBlank { "audio/flac" },
            coverArtId = obj.str("coverArt")?.takeIf { it.isNotBlank() },
            replayGainTrackDb = rg?.floatVal("trackGain"),
            replayGainAlbumDb = rg?.floatVal("albumGain"),
        )
    }

    private fun parseResponseRoot(rawJson: String): JsonObject {
        val element = try {
            jsonParser.parseToJsonElement(rawJson)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Invalid Subsonic JSON response", e)
        }
        return ((element as? JsonObject)?.get("subsonic-response") as? JsonObject)
            ?: throw IllegalArgumentException("Missing subsonic-response object")
    }

    private fun requireOk(root: JsonObject) {
        if (root.str("status") != "ok") {
            val err = root["error"] as? JsonObject
            val code = err?.intVal("code")
            val msg = err?.str("message").orEmpty().ifBlank { "Request failed" }
            throw IllegalArgumentException(if (code != null) "Subsonic error $code: $msg" else msg)
        }
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.intVal(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.boolVal(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.floatVal(key: String): Float? = (this[key] as? JsonPrimitive)?.floatOrNull

    private fun getRawJson(urlStr: String): String {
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
            return body
        } finally {
            conn.disconnect()
        }
    }
}
