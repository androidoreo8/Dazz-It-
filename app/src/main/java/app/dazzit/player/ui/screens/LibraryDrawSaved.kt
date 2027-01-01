package app.dazzit.player.ui.screens

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.dazzit.player.ui.LibraryTrack
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.flow.map

// Keep Draw bookmarks outside backups, playlists and all share/export paths.
internal class LibraryDrawSaved private constructor(directory: File) {
    private val store = PreferenceDataStoreFactory.create {
        File(directory, "library_draw.preferences_pb")
    }
    private val picks = stringSetPreferencesKey("picks")
    val selections = store.data.map { it[picks].orEmpty() }

    suspend fun setSaved(key: String, saved: Boolean) {
        store.edit { prefs ->
            val current = prefs[picks].orEmpty()
            prefs[picks] = if (saved) current + key else current - key
        }
    }

    companion object {
        private var instance: LibraryDrawSaved? = null

        @Synchronized
        fun get(context: Context): LibraryDrawSaved =
            instance ?: LibraryDrawSaved(context.noBackupFilesDir).also { instance = it }
    }
}

// Reusing an index ID for a different file or cue must not transfer a bookmark.
internal fun LibraryTrack.drawKey(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (field in listOf(id, uri.toString(), cueStartMs.toString(), cueEndMs.toString(), durationMs.toString(), title, artist, album)) {
        digest.update(field.length.toString().toByteArray())
        digest.update(':'.code.toByte())
        digest.update(field.toByteArray())
    }
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest())
}
