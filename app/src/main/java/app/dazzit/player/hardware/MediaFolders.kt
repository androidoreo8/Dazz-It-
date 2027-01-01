package app.dazzit.player.hardware

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Android's media list hands out numbered addresses, so the folder of each song is asked for separately. */
object MediaFolders {
    private val state = MutableStateFlow<Map<Long, List<String>>>(emptyMap())
    val paths: StateFlow<Map<Long, List<String>>> = state.asStateFlow()

    fun isMedia(uri: Uri): Boolean = uri.authority.equals(MediaStore.AUTHORITY, ignoreCase = true)

    /** Null until Android has answered for this song. */
    fun of(uri: Uri): List<String>? = uri.lastPathSegment?.toLongOrNull()?.let(state.value::get)

    suspend fun refresh(context: Context, tracks: List<LibraryTrack>) = withContext(Dispatchers.IO) {
        if (tracks.none { it.uri?.let(::isMedia) == true }) return@withContext
        val relative = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        @Suppress("DEPRECATION")
        val column = if (relative) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        // A failed read keeps the folders already known.
        runCatching {
            val found = HashMap<Long, List<String>>()
            val shared = HashMap<String, List<String>>()
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID, column), null, null, null,
            )?.use { rows ->
                while (rows.moveToNext()) {
                    val path = rows.getString(1) ?: continue
                    val folder = if (relative) path else path.substringBeforeLast('/', "")
                    found[rows.getLong(0)] = shared.getOrPut(folder) { segments(folder) }
                }
                state.value = found
            }
        }
    }

    internal fun segments(folder: String): List<String> = folder
        .replace(storageRoot, "")
        .split('/').map { it.trim() }.filter { it.isNotEmpty() }
        .ifEmpty { listOf("Device Storage") }

    private val storageRoot = Regex("^/storage/(emulated/\\d+|[^/]+)(?=/|$)")
}
