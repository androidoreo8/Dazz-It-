package app.dazzit.player.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class CustomPlaylist(
    val id: String,
    val name: String,
    val trackIds: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
)

class PlaylistRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val playlistsFile: File
        get() = File(context.filesDir, "custom_playlists.json")

    suspend fun load(): List<CustomPlaylist> = withContext(Dispatchers.IO) {
        val file = playlistsFile
        if (!file.exists()) return@withContext emptyList()
        return@withContext try {
            json.decodeFromString<List<CustomPlaylist>>(file.readText()).map { playlist ->
                playlist.copy(trackIds = playlist.trackIds.filterNot { it == LEGACY_TONE_ID })
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun save(playlists: List<CustomPlaylist>) = withContext(Dispatchers.IO) {
        try {
            val encoded = json.encodeToString(playlists)
            val tmp = File(context.filesDir, "custom_playlists.json.tmp")
            tmp.writeText(encoded)
            if (!tmp.renameTo(playlistsFile)) {
                playlistsFile.writeText(encoded)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }
}
