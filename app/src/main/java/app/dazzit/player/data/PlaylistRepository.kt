package app.dazzit.player.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

@Serializable
data class CustomPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val entries: List<PlaylistReference> = emptyList(),
)

class PlaylistRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val playlistsFile: File
        get() = File(context.filesDir, "custom_playlists.json")

    private val backupFile: File
        get() = File(context.filesDir, "custom_playlists.json.bak")

    private fun readFromFile(file: File): List<CustomPlaylist>? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            json.decodeFromString<List<CustomPlaylist>>(file.readText()).map { playlist ->
                playlist.copy(trackIds = playlist.trackIds.filterNot { it == LEGACY_TONE_ID })
            }
        }.getOrNull()
    }

    suspend fun load(): List<CustomPlaylist> = withContext(Dispatchers.IO) {
        sharedPlaylistMutex.withLock {
            val primary = readFromFile(playlistsFile)
            if (primary != null) return@withLock primary
            val backup = readFromFile(backupFile)
            if (backup != null) {
                runCatching { backupFile.copyTo(playlistsFile, overwrite = true) }
                return@withLock backup
            }
            emptyList()
        }
    }

    suspend fun save(playlists: List<CustomPlaylist>) = withContext(Dispatchers.IO) {
        sharedPlaylistMutex.withLock {
            val tmp = File(context.filesDir, "custom_playlists.json.tmp")
            try {
                val encoded = json.encodeToString(playlists).toByteArray(Charsets.UTF_8)
                FileOutputStream(tmp).use { out ->
                    out.write(encoded)
                    out.flush()
                    out.fd.sync()
                }
                // Preserve only a valid previous file as .bak, and never overwrite a non-empty
                // backup with an empty playlist index.
                val previous = readFromFile(playlistsFile)
                val backup = readFromFile(backupFile)
                val previousHasPlaylists = previous != null && previous.isNotEmpty()
                val backupHasPlaylists = backup != null && backup.isNotEmpty()
                if (previousHasPlaylists && (playlists.isNotEmpty() || !backupHasPlaylists)) {
                    runCatching { playlistsFile.copyTo(backupFile, overwrite = true) }
                }
                if (!tmp.renameTo(playlistsFile)) {
                    FileOutputStream(playlistsFile).use { out ->
                        out.write(encoded)
                        out.flush()
                        out.fd.sync()
                    }
                    tmp.delete()
                }
                app.dazzit.player.sync.profileEdited()
            } catch (e: Exception) {
                runCatching { tmp.delete() }
                throw e
            }
        }
    }

    companion object {
        private val sharedPlaylistMutex = Mutex()
    }
}
