package app.dazzit.player.data

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.stream.isCatalogOnlyTrackId
import app.dazzit.player.stream.server.ServerLinks
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * An online song that a playlist or speed-dial pin refers to. The library index only keeps files,
 * so without this these entries would vanish on restart.
 */
@Serializable
data class LinkedTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val videoId: String? = null,
    val coverUrl: String = "",
    val codecName: String = "OPUS",
    val sampleRate: Int? = null,
    val bitDepth: Int? = null,
    val channels: Int? = null,
    val bitrateKbps: Int = 0,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val genres: List<String> = emptyList(),
) {
    fun toLibraryTrack(): LibraryTrack {
        val codec = LocalCodec.entries.firstOrNull { it.name == codecName } ?: LocalCodec.OPUS
        return LibraryTrack(
            id = id,
            title = title,
            artist = artist,
            album = album,
            codec = codec,
            format = AudioFormat(sampleRate ?: if (codec == LocalCodec.OPUS) 48_000 else 44_100,
                bitDepth ?: 16, channels ?: 2),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            videoId = videoId.takeUnless { ServerLinks.isServerTrack(id) },
            coverUrl = if (ServerLinks.isServerTrack(id)) "" else coverUrl,
            replayGainTrackDb = replayGainTrackDb,
            replayGainAlbumDb = replayGainAlbumDb,
            genres = genres,
        )
    }
}

internal object LinkedTracks {
    private const val LIMIT = 5_000
    private val json = Json { ignoreUnknownKeys = true }

    /** Only songs that can be found again without a file. */
    fun isRememberable(track: LibraryTrack): Boolean =
        !track.isReferenceTone && (!track.videoId.isNullOrBlank() || isCatalogOnlyTrackId(track.id) ||
            ServerLinks.parse(track.id) != null)

    fun from(track: LibraryTrack): LinkedTrack {
        if (ServerLinks.isServerTrack(track.id)) {
            return LinkedTrack(
                id = track.id, title = track.title, artist = track.artist, album = track.album,
                genres = track.genres,
                durationMs = track.durationMs, codecName = track.codec.name,
                sampleRate = track.format.sampleRate, bitDepth = track.format.bitDepth,
                channels = track.format.channels, bitrateKbps = track.bitrateKbps,
                replayGainTrackDb = track.replayGainTrackDb, replayGainAlbumDb = track.replayGainAlbumDb,
            )
        }
        return LinkedTrack(
        id = track.id,
        title = track.title,
        artist = track.artist,
        album = track.album,
        genres = track.genres,
        durationMs = track.durationMs,
        videoId = track.videoId,
        coverUrl = track.coverUrl,
        codecName = track.codec.name,
        )
    }

    /** Newest wins; the oldest entries fall off past the limit. */
    fun merge(existing: List<LinkedTrack>, incoming: List<LinkedTrack>, allowEviction: Boolean = true): List<LinkedTrack> {
        if (incoming.isEmpty()) return existing
        val byId = LinkedHashMap<String, LinkedTrack>()
        existing.forEach { byId[it.id] = it }
        incoming.forEach {
            byId.remove(it.id)
            byId[it.id] = it
        }
        require(allowEviction || byId.size <= LIMIT) { "Backup exceeds the 5,000 online track limit." }
        return byId.values.toList().takeLast(LIMIT)
    }

    fun encode(tracks: List<LinkedTrack>): String = json.encodeToString(tracks)

    fun decode(text: String): List<LinkedTrack>? =
        runCatching { json.decodeFromString<List<LinkedTrack>>(text) }.getOrNull()
}

internal class LinkedTrackStore(private val file: File) {
    private val mutex = Mutex()

    suspend fun load(strict: Boolean = false): List<LinkedTrack> =
        withContext(Dispatchers.IO) { mutex.withLock { read(strict) } }

    /** Read, merge and write under one lock so an early call can't drop what is already saved. */
    suspend fun remember(incoming: List<LinkedTrack>, allowEviction: Boolean = true): List<LinkedTrack> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val merged = LinkedTracks.merge(read(strict = !allowEviction), incoming, allowEviction)
            val tmp = File(file.path + ".tmp")
            FileOutputStream(tmp).use { out ->
                out.write(LinkedTracks.encode(merged).toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            // Both paths are siblings. Never truncate the original on a failed rename.
            check(tmp.renameTo(file)) { "Could not save linked tracks." }
            merged
        }
    }

    private fun read(strict: Boolean): List<LinkedTrack> {
        if (!file.exists() || file.length() == 0L) return emptyList()
        val tracks = LinkedTracks.decode(file.readText())
        require(!strict || tracks != null) { "Saved online tracks could not be read." }
        return tracks.orEmpty()
    }
}
