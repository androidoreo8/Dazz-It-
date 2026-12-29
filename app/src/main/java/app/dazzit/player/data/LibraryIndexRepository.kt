package app.dazzit.player.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

@Serializable
data class LibraryFolderEntry(
    val uriString: String,
    val displayName: String,
)

@Serializable
data class PersistedLibraryTrack(
    val id: String,
    val uriString: String? = null,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String = "",
    val codecName: String,
    val sampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
    val durationMs: Long,
    val bitrateKbps: Int,
    val isReferenceTone: Boolean = false,
    val sourceTag: String = "manual",
    val lastModifiedMs: Long = 0L,
    val addedAtMs: Long = 0L,
    val cueStartMs: Long = 0L,
    val cueEndMs: Long = 0L,
    val replayGainTrackDb: Float? = null,
    val replayGainTrackPeak: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val replayGainAlbumPeak: Float? = null,
    val needsTagFix: Boolean = false,
    val genres: List<String> = emptyList(),
    val releaseDate: String = "",
    /** False while rate and depth are only a guess from the file type. */
    val formatRead: Boolean = false,
) {
    /** The rate, depth and channels the file itself states. A file that can't say keeps the guess. */
    fun withFormat(real: AudioFormat?): PersistedLibraryTrack =
        if (real == null || real.sampleRate <= 0) copy(formatRead = true)
        else copy(sampleRate = real.sampleRate, bitDepth = real.bitDepth, channels = real.channels, formatRead = true)

    fun toLibraryTrack(): LibraryTrack {
        val codec = LocalCodec.entries.firstOrNull { it.name == codecName } ?: LocalCodec.FLAC
        return LibraryTrack(
            id = id,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            codec = codec,
            format = AudioFormat(sampleRate = sampleRate, bitDepth = bitDepth, channels = channels),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            uri = uriString?.let { Uri.parse(it) },
            isReferenceTone = isReferenceTone,
            addedAtMs = if (addedAtMs > 0L) addedAtMs else lastModifiedMs,
            cueStartMs = cueStartMs,
            cueEndMs = cueEndMs,
            replayGainTrackDb = replayGainTrackDb,
            replayGainTrackPeak = replayGainTrackPeak,
            replayGainAlbumDb = replayGainAlbumDb,
            replayGainAlbumPeak = replayGainAlbumPeak,
            needsTagFix = needsTagFix,
            genres = genres,
            releaseDate = releaseDate,
        )
    }

    companion object {
        /** [track] as it is now, with what earlier scans learned about its file. */
        fun keeping(old: PersistedLibraryTrack?, track: LibraryTrack): PersistedLibraryTrack = fromLibraryTrack(
            track = track,
            sourceTag = old?.sourceTag ?: "manual",
            lastModifiedMs = old?.lastModifiedMs ?: 0L,
        ).copy(formatRead = old?.formatRead == true)

        fun fromLibraryTrack(
            track: LibraryTrack,
            sourceTag: String = "manual",
            lastModifiedMs: Long = 0L,
        ): PersistedLibraryTrack {
            return PersistedLibraryTrack(
                id = track.id,
                uriString = track.uri?.takeUnless {
                    app.dazzit.player.stream.server.ServerLinks.isServerTrack(track.id)
                }?.toString(),
                title = track.title,
                artist = track.artist,
                album = track.album,
                albumArtist = track.albumArtist,
                codecName = track.codec.name,
                sampleRate = track.format.sampleRate,
                bitDepth = track.format.bitDepth,
                channels = track.format.channels,
                durationMs = track.durationMs,
                bitrateKbps = track.bitrateKbps,
                isReferenceTone = track.isReferenceTone,
                sourceTag = sourceTag,
                lastModifiedMs = lastModifiedMs,
                addedAtMs = if (track.addedAtMs > 0L) track.addedAtMs else lastModifiedMs,
                cueStartMs = track.cueStartMs,
                cueEndMs = track.cueEndMs,
                replayGainTrackDb = track.replayGainTrackDb,
                replayGainTrackPeak = track.replayGainTrackPeak,
                replayGainAlbumDb = track.replayGainAlbumDb,
                replayGainAlbumPeak = track.replayGainAlbumPeak,
                needsTagFix = track.needsTagFix,
                genres = track.genres,
                releaseDate = track.releaseDate,
            )
        }
    }
}

@Serializable
data class LibraryIndexState(
    val folderEntries: List<LibraryFolderEntry> = emptyList(),
    val includeAllStorage: Boolean = false,
    val lastScanEpochMs: Long = 0L,
    val tracks: List<PersistedLibraryTrack> = emptyList(),
    /** Extra copies taken out of the library. The files are still there, so a scan would bring them back. */
    val hiddenCopies: Set<String> = emptySet(),
)

internal const val LEGACY_TONE_ID = "ref-tone-96"

private fun PersistedLibraryTrack.isKept() = !isReferenceTone && id != LEGACY_TONE_ID && !uriString.isNullOrBlank()

/** Called under the index mutex. Never truncate a live index, even when the final move fails. */
internal fun replaceIndex(target: File, write: (FileOutputStream) -> Unit) {
    val tmp = File(target.path + ".tmp")
    try {
        FileOutputStream(tmp).use { out ->
            write(out)
            out.flush()
            out.fd.sync()
        }
        Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        tmp.delete()
    }
}

/** Reads and writes straight through the file, so a large library is never also held as one long text. */
@OptIn(ExperimentalSerializationApi::class)
class LibraryIndexRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val indexFile: File
        get() = File(context.filesDir, "library_index.json")

    private val backupFile: File
        get() = File(context.filesDir, "library_index.json.bak")

    private fun readFromFile(file: File): LibraryIndexState? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            val saved = file.inputStream().use { json.decodeFromStream<LibraryIndexState>(it) }
            saved.copy(tracks = saved.tracks.filter { it.isKept() })
        }.getOrNull()
    }

    /** Whether the saved index is readable and has songs. A file this app just wrote or read needs no second look. */
    private fun hasSavedTracks(): Boolean {
        val known = knownGood
        return (known != null && known == FileStamp.of(indexFile)) ||
            readFromFile(indexFile)?.tracks?.isNotEmpty() == true
    }

    suspend fun load(): LibraryIndexState = withContext(Dispatchers.IO) {
        sharedIndexMutex.withLock {
            // Only restore .bak when primary is missing/empty/corrupt JSON, so an intentional
            // empty index (user cleared all folders) is respected.
            val primary = readFromFile(indexFile)
            if (primary != null) {
                knownGood = FileStamp.of(indexFile).takeIf { primary.tracks.isNotEmpty() }
                return@withLock primary
            }
            knownGood = null
            val backup = readFromFile(backupFile)
            if (backup != null) {
                runCatching { replaceIndex(indexFile) { out -> backupFile.inputStream().use { it.copyTo(out) } } }
                return@withLock backup
            }
            LibraryIndexState()
        }
    }

    suspend fun save(state: LibraryIndexState) = withContext(Dispatchers.IO) {
        sharedIndexMutex.withLock {
            replaceIndex(indexFile) { out ->
                json.encodeToStream(state, out)
                // Preserve a valid non-empty previous index as .bak before swapping.
                // Never overwrite a non-empty backup with an empty-tracks index.
                if (hasSavedTracks()) {
                    replaceIndex(backupFile) { backup -> indexFile.inputStream().use { it.copyTo(backup) } }
                }
            }
            knownGood = FileStamp.of(indexFile).takeIf { state.tracks.any { track -> track.isKept() } }
        }
    }

    companion object {
        private val sharedIndexMutex = kotlinx.coroutines.sync.Mutex()

        /** Only used while holding [sharedIndexMutex]. */
        private var knownGood: FileStamp? = null
    }
}

private data class FileStamp(val path: String, val length: Long, val modifiedMs: Long) {
    companion object {
        fun of(file: File) = FileStamp(file.path, file.length(), file.lastModified())
    }
}

fun folderLabelFromTreeUri(uri: Uri): String {
    return try {
        val docId = DocumentsContract.getTreeDocumentId(uri)
        val afterColon = docId.substringAfter(':', docId).trim('/')
        if (afterColon.isBlank()) {
            val volume = docId.substringBefore(':', "Storage")
            if (volume.equals("primary", ignoreCase = true)) "Internal Storage" else volume
        } else {
            afterColon
        }
    } catch (_: Exception) {
        uri.lastPathSegment?.substringAfterLast('/') ?: "Selected Folder"
    }
}
