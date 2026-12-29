package app.dazzit.player.hardware

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import app.dazzit.player.data.StorageVisibilityMode
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.LibraryTrack
import java.io.IOException
import java.util.Locale

/** Where a file sits in shared storage: the drive and the path on it. */
data class StoredPath(val volume: String, val path: String)

/** The folder an album or playlist is saved into. [tree] is set when the person picked their own download folder. */
class DownloadFolder internal constructor(val name: String, internal val tree: Uri?, val place: StoredPath, internal val source: String = name)

/** One folder per album or playlist, with a playlist file that other players can open. */
object DownloadFolders {
    const val MEDIA_ROOT = "Music/Dazzit"
    private val RESERVED = Regex("con|prn|aux|nul|com[0-9]|lpt[0-9]", RegexOption.IGNORE_CASE)
    private const val STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    /** A folder name that works on phones, SD cards and computers. */
    fun folderName(raw: String): String {
        val clean = raw.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), "_")
            .replace(Regex("""\s+"""), " ").trim(' ', '.')
        val end = if (clean.length > 80 && Character.isHighSurrogate(clean[79])) 79 else 80
        val name = clean.take(end).trim(' ', '.').ifEmpty { "Collection" }
        // Windows keeps these names for itself, also with an extension.
        return if (RESERVED.matches(name.substringBefore('.').trim())) "_$name" else name
    }

    /** The way from a folder to a file, or null when they are on different drives. */
    fun relativePath(folder: StoredPath, file: StoredPath): String? {
        if (!folder.volume.equals(file.volume, ignoreCase = true)) return null
        val from = folder.path.split('/').filter { it.isNotEmpty() }
        val to = file.path.split('/').filter { it.isNotEmpty() }
        if (to.isEmpty()) return null
        var shared = 0
        while (shared < from.size && shared < to.size - 1 && from[shared].equals(to[shared], ignoreCase = true)) shared++
        return (List(from.size - shared) { ".." } + to.drop(shared)).joinToString("/")
    }

    fun playlistText(name: String, songs: List<Pair<LibraryTrack, String>>): String = buildString {
        fun line(text: String) = text.replace(Regex("""[\r\n]+"""), " ").trim()
        append("#EXTM3U\n#PLAYLIST:").append(line(name)).append('\n')
        for ((song, path) in songs) {
            append("#EXTINF:").append(if (song.durationMs > 0L) song.durationMs / 1000L else -1L).append(',')
            append(line("${song.artist} - ${song.title}")).append('\n')
            // A line that starts with # is a comment.
            append(if (path.startsWith("#")) "./$path" else path).append('\n')
        }
    }

    /** Null means songs go where they always did. Hidden downloads have no folders to browse. */
    internal fun open(context: Context, settings: UserSettings, name: String, source: String): DownloadFolder? {
        if (!settings.downloadFolders || settings.storageVisibilityMode != StorageVisibilityMode.PUBLIC_STORAGE) return null
        val folder = folderName(name)
        val root = settings.customDownloadFolderUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
        if (root != null) {
            val made = runCatching {
                val parent = DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root))
                child(context, parent, folder, wantFolder = true)
                    ?: DocumentsContract.createDocument(
                        context.contentResolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, folder,
                    )
            }.getOrNull()
            if (made != null) {
                val id = DocumentsContract.getDocumentId(made)
                return DownloadFolder(folder, made, documentPath(made) ?: StoredPath("${made.authority}/$id", ""), source)
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return DownloadFolder(folder, null, StoredPath("primary", "$MEDIA_ROOT/$folder"), source)
    }

    internal fun locate(context: Context, uri: Uri, folder: DownloadFolder): StoredPath? = runCatching {
        when {
            uri.scheme == "file" -> filePath(uri.path.orEmpty())
            uri.authority == STORAGE_AUTHORITY -> documentPath(uri)
            uri.authority == MediaStore.AUTHORITY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                val columns = arrayOf(
                    MediaStore.MediaColumns.VOLUME_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                )
                context.contentResolver.query(uri, columns, null, null, null)?.use { row ->
                    if (!row.moveToFirst()) return@use null
                    val volume = row.getString(0).let { if (it == MediaStore.VOLUME_EXTERNAL_PRIMARY) "primary" else it }
                    StoredPath(volume, "${row.getString(1).trimEnd('/')}/${row.getString(2)}")
                }
            }
            // Other storage apps don't share real paths. A song just saved into this folder is right next to the playlist.
            folder.tree != null && uri.authority == folder.tree.authority ->
                children(context, folder.tree).firstOrNull { it.first == uri }?.let { StoredPath(folder.place.volume, it.second) }
            else -> null
        }
    }.getOrNull()

    /** The first of "Name", "Name (2)", ... that is free or was made for the same collection. */
    internal fun <T> playlistSlot(name: String, find: (String) -> T?, isOurs: (T) -> Boolean): Pair<String, T?> {
        for (number in 1..99) {
            val candidate = if (number == 1) "$name.m3u8" else "$name ($number).m3u8"
            val existing = find(candidate) ?: return candidate to null
            if (isOurs(existing)) return candidate to existing
        }
        throw IOException("Too many playlist files with this name")
    }

    /** Writes or refreshes the playlist file inside [folder]. Files made by anyone else are never touched. */
    @Suppress("DEPRECATION")
    internal fun writePlaylist(context: Context, folder: DownloadFolder, text: String): Boolean = runCatching {
        val made = context.getSharedPreferences("dazzit_playlist_files", Context.MODE_PRIVATE)
        fun isOurs(uri: Uri) = made.getString(uri.toString(), null) == folder.source
        fun claim(uri: Uri) = made.edit().putString(uri.toString(), folder.source).apply()
        val resolver = context.contentResolver
        fun write(uri: Uri) = resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
            ?: throw IOException("Can't write the playlist file")
        if (folder.tree != null) {
            // A plain type keeps Android from adding a second extension.
            val (name, existing) = playlistSlot(folder.name, { child(context, folder.tree, it, wantFolder = false) }, ::isOurs)
            val file = existing
                ?: DocumentsContract.createDocument(resolver, folder.tree, "application/octet-stream", name)
                ?: throw IOException("Can't create the playlist file")
            claim(file)
            try {
                write(file)
            } catch (failure: Exception) {
                if (existing == null) runCatching { DocumentsContract.deleteDocument(resolver, file) }
                throw failure
            }
            return@runCatching
        }
        val collection = MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI
        fun find(name: String): Uri? = resolver.query(
            collection, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
            arrayOf("${folder.place.path}/", name), null,
        )?.use { if (it.moveToFirst()) Uri.withAppendedPath(collection, it.getLong(0).toString()) else null }
        val (name, existing) = playlistSlot(folder.name, ::find, ::isOurs)
        if (existing != null) {
            write(existing)
            return@runCatching
        }
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension("m3u8") ?: "audio/x-mpegurl"
        val created = resolver.insert(
            collection,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder.place.path)
            },
        ) ?: throw IOException("Can't create the playlist file")
        try {
            write(created)
            claim(created)
        } catch (failure: Exception) {
            runCatching { resolver.delete(created, null, null) }
            throw failure
        }
    }.isSuccess

    private fun filePath(path: String): StoredPath? {
        val primary = "/storage/emulated/0/"
        if (path.startsWith(primary)) return StoredPath("primary", path.removePrefix(primary))
        val parts = path.removePrefix("/storage/").split('/', limit = 2)
        return if (path.startsWith("/storage/") && parts.size == 2 && parts[0] != "emulated") StoredPath(parts[0], parts[1]) else null
    }

    private fun documentPath(uri: Uri): StoredPath? {
        if (uri.authority != STORAGE_AUTHORITY) return null
        val id = DocumentsContract.getDocumentId(uri)
        return if (':' in id) StoredPath(id.substringBefore(':').lowercase(Locale.US), id.substringAfter(':')) else null
    }

    private fun child(context: Context, parent: Uri, name: String, wantFolder: Boolean): Uri? =
        children(context, parent).firstOrNull { (_, title, isFolder) -> isFolder == wantFolder && title.equals(name, ignoreCase = true) }?.first

    private fun children(context: Context, parent: Uri): List<Triple<Uri, String, Boolean>> {
        val list = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        return context.contentResolver.query(list, columns, null, null, null)?.use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(
                        Triple(
                            DocumentsContract.buildDocumentUriUsingTree(parent, rows.getString(0)),
                            rows.getString(1).orEmpty(),
                            rows.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                        ),
                    )
                }
            }
        }.orEmpty()
    }
}
