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
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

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
) {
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
        )
    }

    companion object {
        fun fromLibraryTrack(
            track: LibraryTrack,
            sourceTag: String = "manual",
            lastModifiedMs: Long = 0L,
        ): PersistedLibraryTrack {
            return PersistedLibraryTrack(
                id = track.id,
                uriString = track.uri?.toString(),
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
)

internal const val LEGACY_TONE_ID = "ref-tone-96"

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
            val saved = json.decodeFromString<LibraryIndexState>(file.readText())
            val tracks = saved.tracks.filterNot { it.isReferenceTone || it.id == LEGACY_TONE_ID || it.uriString.isNullOrBlank() }
            saved.copy(tracks = tracks)
        }.getOrNull()
    }

    suspend fun load(): LibraryIndexState = withContext(Dispatchers.IO) {
        sharedIndexMutex.withLock {
            // Prefer a non-empty tracked index, then automatic fallback to .bak so a mid-exit
            // write or an empty-tracks index never wipes scanned files.
            val primary = readFromFile(indexFile)
            if (primary != null && primary.tracks.isNotEmpty()) {
                return@withLock primary
            }
            val backup = readFromFile(backupFile)
            if (backup != null && backup.tracks.isNotEmpty()) {
                runCatching { backupFile.copyTo(indexFile, overwrite = true) }
                return@withLock backup
            }
            if (primary != null && (primary.tracks.isNotEmpty() || primary.folderEntries.isNotEmpty())) {
                return@withLock primary
            }
            if (backup != null && (backup.tracks.isNotEmpty() || backup.folderEntries.isNotEmpty())) {
                runCatching { backupFile.copyTo(indexFile, overwrite = true) }
                return@withLock backup
            }
            primary ?: backup ?: LibraryIndexState()
        }
    }

    suspend fun save(state: LibraryIndexState) = withContext(Dispatchers.IO) {
        sharedIndexMutex.withLock {
            try {
                val encoded = json.encodeToString(state).toByteArray(Charsets.UTF_8)
                val tmp = File(context.filesDir, "library_index.json.tmp")
                java.io.FileOutputStream(tmp).use { out ->
                    out.write(encoded)
                    out.flush()
                    out.fd.sync()
                }
                // Preserve a valid non-empty previous index as .bak before swapping.
                // Never overwrite a non-empty backup with an empty-tracks index.
                val previous = readFromFile(indexFile)
                if (previous != null && previous.tracks.isNotEmpty()) {
                    runCatching { indexFile.copyTo(backupFile, overwrite = true) }
                }
                if (!tmp.renameTo(indexFile)) {
                    java.io.FileOutputStream(indexFile).use { out ->
                        out.write(encoded)
                        out.flush()
                        out.fd.sync()
                    }
                    tmp.delete()
                }
            } catch (_: Exception) {
                runCatching { File(context.filesDir, "library_index.json.tmp").delete() }
            }
        }
    }

    companion object {
        private val sharedIndexMutex = kotlinx.coroutines.sync.Mutex()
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
