package app.dazzit.player.ui

import android.app.Application
import android.content.ContentValues
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.dazzit.player.core.FileNaming
import app.dazzit.player.core.SharedTag
import app.dazzit.player.core.TagField
import app.dazzit.player.core.changedTags
import app.dazzit.player.core.cleanTagInput
import app.dazzit.player.core.fileNameFor
import app.dazzit.player.core.sharedTags
import app.dazzit.player.core.tagEditOf
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.OnlineMetadataCandidate
import app.dazzit.player.hardware.TagReader
import app.dazzit.player.hardware.splitGenres
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException

data class TagEditorState(
    val tracks: List<LibraryTrack>,
    val loading: Boolean = true,
    val original: Map<TagField, SharedTag> = emptyMap(),
    val typed: Map<TagField, String> = emptyMap(),
    val cover: ByteArray? = null,
    val coverUrl: String? = null,
    val naming: FileNaming = FileNaming.KEEP,
    val canRename: Boolean = false,
    val searching: Boolean = false,
    val matches: List<OnlineMetadataCandidate>? = null,
    val saving: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val message: String? = null,
    val recoveryPath: String? = null,
    /** Android's own "allow changes" window, waiting to be shown. */
    val permission: IntentSender? = null,
    val needsStoragePermission: Boolean = false,
    /** Saving carries on after the sheet is closed. It comes back only if something needs an answer. */
    val hidden: Boolean = false,
) {
    val single: Boolean get() = tracks.size == 1
    val changes: Map<TagField, String>
        get() = changedTags(original, typed).filterKeys { it in original && (single || !it.perSong) }
    val hasChanges: Boolean
        get() = cover != null || coverUrl != null || naming != FileNaming.KEEP || changes.isNotEmpty()
}

/** Unknown is different from mixed. Never offer to replace a comment we couldn't read. */
internal fun editorTags(songs: List<Map<TagField, String>>): Map<TagField, SharedTag> {
    val shared = sharedTags(songs)
    return if (songs.any { TagField.COMMENT !in it }) shared - TagField.COMMENT else shared
}

/** A failed cover request must stop the whole save before the first file changes. */
internal suspend fun TagEditorState.resolveCover(
    localOnly: () -> Boolean,
    fetch: suspend (String) -> ByteArray?,
): ByteArray? {
    cover?.let { return it }
    val url = coverUrl ?: return null
    fun requireOnline() {
        if (localOnly()) throw IOException("Online covers are off in Local mode. Choose a picture on this device.")
    }
    requireOnline()
    val downloaded = try {
        fetch(url)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    requireOnline()
    return downloaded?.takeIf { it.isNotEmpty() } ?: throw IOException("Can't load the cover. Try again or choose another picture.")
}

/** Only a real file on this phone can be edited. Songs cut from a CUE sheet share one file, so they can't. */
internal fun LibraryTrack.hasEditableTags(): Boolean =
    !isReferenceTone && videoId == null && cueStartMs == 0L && cueEndMs == 0L && !id.contains("#cue-") &&
        uri?.scheme?.lowercase().let { it == "file" || it == "content" }

/** Edits the tags inside the song files themselves, for one song or a whole group. */
class TagEditorSession internal constructor(
    private val app: Application,
    private val scope: CoroutineScope,
    private val library: () -> DazzitUiState,
    private val onSaved: (Map<String, (LibraryTrack) -> LibraryTrack>) -> Unit,
    private val onFinished: (String) -> Unit,
) {
    private val _state = MutableStateFlow<TagEditorState?>(null)
    val state: StateFlow<TagEditorState?> = _state.asStateFlow()
    private var job: Job? = null
    private var searchJob: Job? = null
    private var songTags: Map<String, Map<TagField, String>> = emptyMap()
    private var waiting: List<LibraryTrack> = emptyList()
    private var savedSoFar = 0

    fun open(tracks: List<LibraryTrack>) {
        if (_state.value?.saving == true) {
            onFinished("Wait for the current save to finish")
            return
        }
        val editable = tracks.filter { it.hasEditableTags() }.distinctBy { it.uri }
        if (editable.isEmpty()) {
            onFinished("Only songs stored on this phone can be edited")
            return
        }
        job?.cancel()
        searchJob?.cancel()
        savedSoFar = 0
        waiting = emptyList()
        // SAF providers may invalidate the document URI on rename. Only MediaStore keeps the library link.
        val canRename = Build.VERSION.SDK_INT >= 29 && editable.all { it.uri?.authority == MediaStore.AUTHORITY }
        _state.value = TagEditorState(editable, canRename = canRename)
        job = scope.launch {
            val read = kotlinx.coroutines.withContext(Dispatchers.IO) {
                editable.associate { track ->
                    ensureActive()
                    track.id to TagReader.read(app, track)
                }
            }
            songTags = read
            val shared = editorTags(read.values.toList())
            _state.update { it?.copy(loading = false, original = shared, typed = shared.mapValues { (_, tag) -> tag.value }) }
        }
    }

    fun close() {
        if (_state.value?.saving == true) {
            _state.update { it?.copy(hidden = true) }
            return
        }
        job?.cancel()
        searchJob?.cancel()
        _state.value = null
    }

    fun exportOriginal(destination: Uri) {
        val path = _state.value?.recoveryPath ?: return
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val original = java.io.File(path)
                original.inputStream().use { input ->
                    val output = app.contentResolver.openOutputStream(destination, "wt")
                        ?: throw java.io.IOException("Can't open destination")
                    output.use { check(input.copyTo(it) == original.length()) }
                }
            }
            _state.update { state ->
                if (state?.recoveryPath != path) state
                else state.copy(message = if (result.isSuccess) "Original exported. Backup kept at $path"
                    else "Couldn't export. Original kept at $path")
            }
        }
    }

    fun type(field: TagField, text: String) {
        _state.update { it?.copy(typed = it.typed + (field to cleanTagInput(field, text)), message = null) }
    }

    fun setNaming(naming: FileNaming) {
        _state.update { it?.copy(naming = naming) }
    }

    fun pickCover(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            val bytes = runCatching { coverFrom(uri) }.getOrNull()
            _state.update {
                if (bytes == null) it?.copy(message = "Can't read that picture") else it?.copy(cover = bytes, coverUrl = null, message = null)
            }
        }
    }

    fun search() {
        val now = _state.value ?: return
        if (library().localOnly || now.saving) return
        searchJob?.cancel()
        _state.update { it?.copy(searching = true, matches = null) }
        searchJob = scope.launch(Dispatchers.IO) {
            val lead = now.tracks.first()
            val found = runCatching {
                MetadataAndArtResolver.searchOnlineMetadata(
                    title = if (now.single) now.typed[TagField.TITLE].orEmpty() else "",
                    artist = now.typed[TagField.ARTIST].orEmpty().ifEmpty { lead.albumArtist.ifEmpty { lead.artist } },
                    album = now.typed[TagField.ALBUM].orEmpty().ifEmpty { lead.album },
                    limit = 10,
                )
            }.getOrDefault(emptyList())
            ensureActive()
            _state.update { it?.copy(searching = false, matches = found.takeUnless { library().localOnly }) }
        }
    }

    fun stopSearch() {
        searchJob?.cancel()
        _state.update { it?.copy(searching = false) }
    }

    /** One song takes everything from the match. A group takes only the album and its cover. */
    fun use(match: OnlineMetadataCandidate) {
        _state.update { now ->
            now ?: return@update null
            if (now.saving || library().localOnly) return@update now
            val filled = buildMap {
                if (match.album.isNotBlank()) put(TagField.ALBUM, match.album)
                if (now.single) {
                    if (match.title.isNotBlank()) put(TagField.TITLE, match.title)
                    if (match.artist.isNotBlank()) put(TagField.ARTIST, match.artist)
                }
            }
            now.copy(typed = now.typed + filled, cover = null, coverUrl = match.artworkUrl ?: now.coverUrl, message = null)
        }
    }

    fun save() {
        val now = _state.value ?: return
        if (now.saving || now.loading || now.recoveryPath != null) return
        if (!now.hasChanges) {
            close()
            return
        }
        savedSoFar = 0
        write(now.tracks)
    }

    /** Called with the answer to Android's permission window. */
    fun onPermission(granted: Boolean) {
        val pending = waiting
        waiting = emptyList()
        _state.update { it?.copy(permission = null, needsStoragePermission = false) }
        if (granted && pending.isNotEmpty()) write(pending)
        else _state.update { it?.copy(message = "Nothing changed. Android needs your permission to edit these songs.") }
    }

    fun permissionShown() {
        _state.update { it?.copy(permission = null, needsStoragePermission = false) }
    }

    private fun write(targets: List<LibraryTrack>) {
        val now = _state.value ?: return
        val changes = now.changes
        _state.update { it?.copy(saving = true, done = 0, total = targets.size, message = null) }
        job = scope.launch(Dispatchers.IO) {
            val cover = try {
                now.resolveCover({ library().localOnly }) { url ->
                    MetadataAndArtResolver.downloadArtworkBytes(url)?.let(::normalCover)
                }
            } catch (failure: IOException) {
                _state.update { it?.copy(saving = false, hidden = false, message = failure.message) }
                return@launch
            }
            ensureActive()
            val edit = tagEditOf(changes, cover)
            val saved = LinkedHashMap<String, (LibraryTrack) -> LibraryTrack>()
            val blocked = mutableListOf<LibraryTrack>()
            var recoverable: IntentSender? = null
            var problem: String? = null
            for (track in targets) {
                ensureActive()
                val uri = track.uri ?: continue
                if (isLoaded(track)) {
                    problem = "“${track.title}” is loaded in the player. Play something else, then save again."
                } else {
                    // A rename can be requested without any embedded tag changes.
                    val result = if (edit.isEmpty && now.naming != FileNaming.KEEP) null
                        else AudioTagWriter.writeTags(app, uri, edit) { !isLoaded(track) }
                    if (result?.recoveryPath != null) {
                        blocked.clear()
                        _state.update { it?.copy(recoveryPath = result.recoveryPath) }
                        problem = "${track.title}: ${result.message}"
                        break
                    }
                    when {
                        result?.needsPermission == true -> {
                            blocked += track
                            if (recoverable == null) recoverable = result.recoverableIntent
                        }
                        result != null && !result.succeeded -> problem = "${track.title}: ${result.message}"
                        else -> {
                            if (cover != null) {
                                MetadataAndArtResolver.writeArtworkOverride(app, uri, cover)
                                ArtworkLoader.invalidateUri(app, uri)
                                EmbeddedArtCache.invalidateUri(uri)
                            }
                            when (rename(track, songTags[track.id].orEmpty() + changes, now.naming)) {
                                Renamed.NEEDS_PERMISSION -> blocked += track
                                Renamed.FAILED -> problem = (if (result != null) "Tags saved, but " else "") + "“${track.title}” couldn't be renamed"
                                Renamed.OK -> Unit
                            }
                            if (result != null) saved[track.id] = { it.withTags(changes) }
                            else if (track !in blocked && problem == null) savedSoFar++
                        }
                    }
                }
                _state.update { it?.copy(done = it.done + 1) }
            }
            if (saved.isNotEmpty()) onSaved(saved)
            val stillBlocked = blocked.map { it.id }.toSet()
            savedSoFar += saved.keys.count { it !in stillBlocked }
            finish(blocked, recoverable, problem)
        }
    }

    private fun finish(blocked: List<LibraryTrack>, recoverable: IntentSender?, problem: String?) {
        val uris = blocked.mapNotNull { it.uri }
        val ask = if (Build.VERSION.SDK_INT >= 30) AudioTagWriter.writePermissionRequest(app, uris) else recoverable
        val storage = blocked.isNotEmpty() && Build.VERSION.SDK_INT <= 28 && uris.all { it.authority == MediaStore.AUTHORITY }
        when {
            blocked.isNotEmpty() && (ask != null || storage) -> {
                waiting = blocked
                _state.update {
                    it?.copy(saving = false, hidden = false, permission = ask, needsStoragePermission = storage, message = problem)
                }
            }
            blocked.isNotEmpty() -> _state.update {
                it?.copy(
                    saving = false, hidden = false,
                    message = "This folder is read-only for Dazz It!. Add it again in Settings to allow editing.",
                )
            }
            problem != null -> _state.update { it?.copy(saving = false, hidden = false, message = problem) }
            else -> {
                _state.value = null
                onFinished(if (savedSoFar == 1) "Tags saved" else "Tags saved in $savedSoFar songs")
            }
        }
    }

    private fun isLoaded(track: LibraryTrack): Boolean {
        val active = library().activeTrack ?: return false
        return active.id == track.id || active.uri == track.uri
    }

    private enum class Renamed { OK, NEEDS_PERMISSION, FAILED }

    private fun rename(track: LibraryTrack, tags: Map<TagField, String>, naming: FileNaming): Renamed {
        val uri = track.uri ?: return Renamed.OK
        if (naming == FileNaming.KEEP || Build.VERSION.SDK_INT < 29 || uri.authority != MediaStore.AUTHORITY) return Renamed.OK
        val resolver = app.contentResolver
        return try {
            val current = resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return Renamed.FAILED
            val name = fileNameFor(naming, tags, current) ?: return Renamed.OK
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }
            if (!isLoaded(track) && resolver.update(uri, values, null, null) > 0) Renamed.OK else Renamed.FAILED
        } catch (_: SecurityException) {
            Renamed.NEEDS_PERMISSION
        } catch (_: Exception) {
            Renamed.FAILED
        }
    }

    private fun coverFrom(uri: Uri): ByteArray? =
        app.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > MAX_COVER_INPUT_BYTES) return null
                out.write(buf, 0, read)
            }
            out.toByteArray()
        }?.let(::normalCover)

    /** Other players expect a JPEG or PNG of a sensible size inside a song. */
    private fun normalCover(bytes: ByteArray): ByteArray? {
        val jpeg = bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        val png = bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        val longest = maxOf(size.outWidth, size.outHeight)
        if (longest <= 0) return null
        if ((jpeg || png) && longest <= MAX_COVER_PX && bytes.size <= 2 * 1024 * 1024) return bytes
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (longest / (inSampleSize * 2) >= MAX_COVER_PX) inSampleSize *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val scale = MAX_COVER_PX.toFloat() / maxOf(decoded.width, decoded.height)
        val fitted = if (scale >= 1f) decoded else Bitmap.createScaledBitmap(
            decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true,
        )
        return try {
            ByteArrayOutputStream().also { fitted.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        } finally {
            if (fitted !== decoded) decoded.recycle()
            fitted.recycle()
        }
    }

    private companion object {
        const val MAX_COVER_PX = 1_600
        const val MAX_COVER_INPUT_BYTES = 16 * 1024 * 1024
    }
}

internal fun LibraryTrack.withTags(changes: Map<TagField, String>): LibraryTrack = copy(
    title = changes[TagField.TITLE] ?: title,
    artist = changes[TagField.ARTIST] ?: artist,
    album = changes[TagField.ALBUM] ?: album,
    albumArtist = changes[TagField.ALBUM_ARTIST] ?: albumArtist,
    genres = changes[TagField.GENRE]?.let(::splitGenres) ?: genres,
    releaseDate = changes[TagField.YEAR] ?: releaseDate,
    needsTagFix = needsTagFix && TagField.TITLE !in changes && TagField.ARTIST !in changes && TagField.ALBUM !in changes,
)
