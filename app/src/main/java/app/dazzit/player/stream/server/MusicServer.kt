package app.dazzit.player.stream.server

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.io.IOException

internal enum class ServerKind(val prefix: String, val label: String) {
    SUBSONIC("subsonic", "Subsonic or Navidrome"),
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
)

data class ServerAlbum(
    val id: String,
    val title: String,
    val artist: String,
    val songCount: Int = 0,
    val year: Int? = null,
)

data class ServerPlaylist(
    val id: String,
    val name: String,
    val songCount: Int = 0,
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
    val suffix: String = "",
    val contentType: String = "",
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val genres: List<String> = emptyList(),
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
internal interface MusicServer {
    val kind: ServerKind
    val serverId: String
    val name: String
    val baseUrl: String
    val username: String

    suspend fun artists(offset: Int, limit: Int): ServerPage<ServerArtist>
    suspend fun artistAlbums(artist: ServerArtist): List<ServerAlbum>
    suspend fun albums(sort: AlbumSort, offset: Int, limit: Int): ServerPage<ServerAlbum>
    suspend fun albumSongs(albumId: String): List<ServerSong>
    suspend fun playlists(): List<ServerPlaylist>
    suspend fun playlistSongs(playlistId: String): List<ServerSong>
    suspend fun starred(): ServerShelf
    suspend fun search(query: String): ServerShelf

    fun streamRequest(songId: String): okhttp3.Request
    /** Only the app's LAN relay may consume this short-lived upstream address. */
    fun relayUrl(songId: String): String = streamRequest(songId).url.toString()

    fun toTrack(song: ServerSong): LibraryTrack = LibraryTrack(
        id = ServerLinks.trackId(kind, serverId, song.id),
        title = song.title,
        artist = song.artist,
        album = song.album,
        codec = codecOf(song.contentType, song.suffix),
        format = AudioFormat(
            sampleRate = song.sampleRateHz.takeIf { it > 0 } ?: 44_100,
            bitDepth = song.bitDepth.coerceIn(16, 32),
            channels = song.channels.coerceIn(1, 2),
        ),
        durationMs = song.durationMs,
        bitrateKbps = song.bitrateKbps,
        replayGainTrackDb = song.replayGainTrackDb,
        replayGainAlbumDb = song.replayGainAlbumDb,
        genres = song.genres,
    )
}

internal fun codecOf(contentType: String, suffix: String): LocalCodec =
    LocalCodec.fromMimeOrExtension(contentType.ifBlank { null }, "track.${suffix}")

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
internal fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
