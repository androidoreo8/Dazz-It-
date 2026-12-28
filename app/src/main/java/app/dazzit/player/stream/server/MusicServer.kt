package app.dazzit.player.stream.server

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.net.openHttp
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class ServerKind(val prefix: String, val label: String) {
    SUBSONIC("subsonic", "Subsonic / Navidrome"),
    JELLYFIN("jellyfin", "Jellyfin"),
}

enum class AlbumSort(val label: String) {
    NEWEST("Newest"),
    A_TO_Z("A to Z"),
    RECENT("Recently played"),
    RANDOM("Random"),
}

data class ServerArtist(
    val id: String,
    val name: String,
    /** The letter heading the server files this artist under. */
    val letter: String,
    val albumCount: Int = 0,
    val coverId: String? = null,
)

data class ServerAlbum(
    val id: String,
    val title: String,
    val artist: String,
    val songCount: Int = 0,
    val year: Int? = null,
    val coverId: String? = null,
)

data class ServerPlaylist(
    val id: String,
    val name: String,
    val songCount: Int = 0,
    val coverId: String? = null,
)

data class ServerSong(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long = 0L,
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 44_100,
    val bitDepth: Int = 16,
    val channels: Int = 2,
    /** File type such as "flac" or "mp3". */
    val suffix: String = "flac",
    val contentType: String = "",
    val coverId: String? = null,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
)

/** Artists, albums and songs together: search results and starred items. */
data class ServerShelf(
    val artists: List<ServerArtist> = emptyList(),
    val albums: List<ServerAlbum> = emptyList(),
    val songs: List<ServerSong> = emptyList(),
) {
    val isEmpty: Boolean get() = artists.isEmpty() && albums.isEmpty() && songs.isEmpty()
}

/** One page of a list. A null [nextOffset] means there is nothing more to load. */
data class ServerPage<T>(val items: List<T>, val nextOffset: Int?)

/** An error whose message is safe to show: it never holds an address or a sign-in value. */
class ServerError(message: String) : IOException(message)

/** A saved server, browsed the same way whatever kind it is. */
interface MusicServer {
    val kind: ServerKind
    val serverId: String
    val name: String

    suspend fun artists(offset: Int, limit: Int): ServerPage<ServerArtist>
    suspend fun artistAlbums(artist: ServerArtist): List<ServerAlbum>
    suspend fun albums(sort: AlbumSort, offset: Int, limit: Int): ServerPage<ServerAlbum>
    suspend fun albumSongs(albumId: String): List<ServerSong>
    suspend fun playlists(): List<ServerPlaylist>
    suspend fun playlistSongs(playlistId: String): List<ServerSong>
    suspend fun starred(): ServerShelf
    suspend fun search(query: String): ServerShelf

    fun streamUrl(songId: String): String
    fun coverUrl(coverId: String, sizePx: Int = 512): String

    fun toTrack(song: ServerSong): LibraryTrack = LibraryTrack(
        id = ServerLinks.trackId(kind, serverId, song.id),
        title = song.title,
        artist = song.artist,
        album = song.album,
        codec = codecOf(song.contentType, song.suffix),
        format = AudioFormat(
            sampleRate = song.sampleRateHz.coerceAtLeast(44_100),
            bitDepth = song.bitDepth.coerceIn(16, 32),
            channels = song.channels.coerceIn(1, 2),
        ),
        durationMs = song.durationMs,
        bitrateKbps = song.bitrateKbps,
        uri = Uri.parse(streamUrl(song.id)),
        coverUrl = song.coverId?.let { coverUrl(it) }.orEmpty(),
        replayGainTrackDb = song.replayGainTrackDb,
        replayGainAlbumDb = song.replayGainAlbumDb,
    )
}

internal fun codecOf(contentType: String, suffix: String): LocalCodec =
    LocalCodec.fromMimeOrExtension(contentType.ifBlank { null }, "track.${suffix.ifBlank { "flac" }}")

// Servers disagree about shapes: a list of one may arrive as a single object, fields may be missing
// and numbers may arrive as text.

internal fun JsonElement?.objects(): List<JsonObject> = when (this) {
    is JsonArray -> mapNotNull { it as? JsonObject }
    is JsonObject -> listOf(this)
    else -> emptyList()
}

internal fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
internal fun JsonObject.long(key: String): Long? =
    text(key)?.let { it.toLongOrNull() ?: it.toDoubleOrNull()?.toLong() }
internal fun JsonObject.int(key: String): Int? = long(key)?.toInt()
internal fun JsonObject.float(key: String): Float? = (this[key] as? JsonPrimitive)?.doubleOrNull?.toFloat()
internal fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

/**
 * Reads a JSON reply. Cancelling the caller drops the connection, and no failure message ever
 * carries the address, which holds sign-in values.
 */
internal suspend fun fetchServerText(
    url: String,
    headers: Map<String, String> = emptyMap(),
    body: String? = null,
): String = suspendCancellableCoroutine { continuation ->
    var connection: HttpURLConnection? = null
    continuation.invokeOnCancellation { runCatching { connection?.disconnect() } }
    Dispatchers.IO.asExecutor().execute {
        val result = runCatching {
            val conn = openHttp(URL(url))
            connection = conn
            try {
                conn.connectTimeout = 10_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("Accept", "application/json")
                headers.forEach { (key, value) -> conn.setRequestProperty(key, value) }
                if (body != null) {
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                if (!continuation.isActive) throw ServerError("Cancelled")
                val code = conn.responseCode
                if (code == 401 || code == 403) throw ServerError("Sign-in refused. Check the server settings.")
                if (code !in 200..299) throw ServerError("Server error (HTTP $code)")
                conn.inputStream.bufferedReader().use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }
        continuation.resumeWith(result.recoverCatching { throw safeServerError(it) })
    }
}

/** Turns any failure into a short message that is safe to show and to log. */
internal fun safeServerError(error: Throwable): ServerError = when (error) {
    is ServerError -> error
    is UnknownHostException -> ServerError("Can't find that server")
    is SocketTimeoutException -> ServerError("The server took too long")
    is ConnectException -> ServerError("Can't reach the server")
    is SSLException -> ServerError("Secure connection failed")
    else -> ServerError("Couldn't connect")
}
