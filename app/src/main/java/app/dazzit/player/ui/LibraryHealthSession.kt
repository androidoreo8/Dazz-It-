package app.dazzit.player.ui

import android.app.Application
import android.content.IntentSender
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.TagField
import app.dazzit.player.core.suggestTagFixes
import app.dazzit.player.core.tagEditOf
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.DuplicateGroup
import app.dazzit.player.hardware.DuplicateMatchReason
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.OnlineMetadataCandidate
import app.dazzit.player.hardware.TrackFileFacts
import app.dazzit.player.net.withCancellableHttp
import app.dazzit.player.ui.components.EmbeddedArtCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** A cover that can be added: from another song on the same album, or from the web. */
data class CoverFix(val track: LibraryTrack, val from: LibraryTrack? = null, val url: String? = null) {
    val key: String get() = "cover:${track.id}"
}

data class TagFix(val track: LibraryTrack, val before: Map<TagField, String>, val after: Map<TagField, String>) {
    val key: String get() = "tag:${track.id}"
}

val DuplicateGroup.key: String get() = "dup:$groupId"

data class LibraryHealthState(
    val scanning: Boolean = false,
    val scanned: Boolean = false,
    val searching: Boolean = false,
    val working: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val duplicates: List<DuplicateGroup> = emptyList(),
    val covers: List<CoverFix> = emptyList(),
    val tags: List<TagFix> = emptyList(),
    /** Songs with a problem and no safe answer yet. */
    val coverless: List<LibraryTrack> = emptyList(),
    val unclear: List<LibraryTrack> = emptyList(),
    val picked: Set<String> = emptySet(),
    val message: String? = null,
    val permission: IntentSender? = null,
    val needsStoragePermission: Boolean = false,
    val canUndo: Boolean = false,
) {
    val busy: Boolean get() = scanning || searching || working
    val healthy: Boolean
        get() = scanned && duplicates.isEmpty() && covers.isEmpty() && tags.isEmpty() && coverless.isEmpty() && unclear.isEmpty()
}

/** Enough to put a song file's tags back, kept on disk so Undo still works after a restart. */
@Serializable
internal data class SavedTags(
    val id: String,
    val uri: String,
    val before: Map<TagField, String>,
    val after: Map<TagField, String>,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val needsTagFix: Boolean,
)

@Serializable
internal data class HealthUndo(
    val tags: List<SavedTags> = emptyList(),
    /** Songs that got a cover, with that cover's fingerprint. */
    val covers: Map<String, String> = emptyMap(),
) {
    val isEmpty: Boolean get() = tags.isEmpty() && covers.isEmpty()
}

/** Which values may go back. A tag changed again after the fix is no longer ours to undo. */
internal fun SavedTags.restorable(now: Map<TagField, String>): Map<TagField, String> =
    before.filterKeys { field -> now[field].orEmpty() == after[field].orEmpty() }

/** The fixes that still fit. A tag edited since the check keeps the listener's own words. */
internal fun stillWanted(before: Map<TagField, String>, after: Map<TagField, String>, now: Map<TagField, String>): Map<TagField, String> =
    after.filterKeys { field -> now[field].orEmpty().trim() == before[field].orEmpty().trim() }

/** Puts the library's own values back for the [fields] that were undone in the file. */
internal fun SavedTags.putBack(track: LibraryTrack, fields: Set<TagField>): LibraryTrack = track.copy(
    title = if (TagField.TITLE in fields) title else track.title,
    artist = if (TagField.ARTIST in fields) artist else track.artist,
    album = if (TagField.ALBUM in fields) album else track.album,
    albumArtist = if (TagField.ALBUM_ARTIST in fields) albumArtist else track.albumArtist,
    needsTagFix = if (fields.containsAll(before.keys)) needsTagFix else track.needsTagFix,
)

/** Finds extra copies, missing covers and bad tags, and changes only what was ticked. */
class LibraryHealthSession internal constructor(
    private val app: Application,
    private val scope: CoroutineScope,
    private val online: CoroutineScope,
    private val library: () -> DazzitUiState,
    private val dismissedGroups: () -> Set<String>,
    private val onTags: (Map<String, (LibraryTrack) -> LibraryTrack>) -> Unit,
    private val removeCopies: (Map<String, String>) -> (() -> Unit),
) {
    private val _state = MutableStateFlow(LibraryHealthState())
    val state: StateFlow<LibraryHealthState> = _state.asStateFlow()

    private class Write(
        val track: LibraryTrack,
        val before: Map<TagField, String>,
        val changes: Map<TagField, String>,
        val saved: SavedTags? = null,
    )

    private val undoFile = File(app.filesDir, "library_health_undo.json")
    private val json = Json { ignoreUnknownKeys = true }
    private var job: Job? = null
    private var facts: Map<String, TrackFileFacts> = emptyMap()
    private var undo = HealthUndo()
    private var undoCopies: (() -> Unit)? = null
    private var waiting: List<Write> = emptyList()
    private var undoing = false
    private var changed = 0

    init {
        scope.launch(Dispatchers.IO) {
            val stored = runCatching { json.decodeFromString<HealthUndo>(undoFile.readText()) }.getOrNull() ?: return@launch
            if (undo.isEmpty) {
                undo = stored
                _state.update { it.copy(canUndo = !stored.isEmpty) }
            }
        }
    }

    fun scan() {
        if (_state.value.busy) return
        job = scope.launch(Dispatchers.IO) {
            val songs = library().queue.filter { it.hasEditableTags() }.distinctBy { it.uri }
            _state.update {
                LibraryHealthState(scanning = true, total = songs.size, canUndo = it.canUndo)
            }
            try {
                val gate = Semaphore(4)
                val found = coroutineScope {
                    songs.map { song ->
                        async {
                            gate.withPermit {
                                ensureActive()
                                val fact = MetadataAndArtResolver.inspectTrackFacts(app, song)
                                _state.update { it.copy(done = it.done + 1) }
                                fact
                            }
                        }
                    }.awaitAll()
                }.associateBy { it.trackId }
                facts = found
                val duplicates = MetadataAndArtResolver.detectPotentialDuplicates(songs, found, dismissedGroups())
                ensureActive()
                val (covers, coverless) = findCovers(songs, found)
                val (tags, unclear) = findTags(songs, found)
                _state.update {
                    it.copy(
                        scanning = false, scanned = true,
                        duplicates = duplicates, covers = covers, tags = tags, coverless = coverless, unclear = unclear,
                        // Only copies with the same name, artist and length are ticked for you.
                        picked = (duplicates.filter { group -> DuplicateMatchReason.METADATA in group.reasons }.map { group -> group.key } +
                            covers.map { fix -> fix.key } + tags.map { fix -> fix.key }).toSet(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _state.update { it.copy(scanning = false, message = "Couldn't finish the check. Try again.") }
            }
        }
    }

    private fun hasCover(song: LibraryTrack, fact: TrackFileFacts?): Boolean {
        val uri = song.uri ?: return true
        return fact == null || fact.hasEmbeddedArtwork || fact.hasSiblingFolderArt || fact.hasOverrideArtwork ||
            song.coverUrl.isNotBlank() ||
            MetadataAndArtResolver.artworkAutoCacheFile(app, uri).let { it.isFile && it.length() > 0L }
    }

    private fun findCovers(songs: List<LibraryTrack>, found: Map<String, TrackFileFacts>): Pair<List<CoverFix>, List<LibraryTrack>> {
        fun album(song: LibraryTrack): String? {
            val name = MetadataAndArtResolver.normalizeForCompare(song.album)
            if (name.isEmpty() || MetadataAndArtResolver.isPlaceholderAlbum(song.album)) return null
            return name + "|" + MetadataAndArtResolver.normalizeForCompare(song.albumArtist.ifBlank { song.artist })
        }
        val donors = songs.filter { found[it.id]?.hasEmbeddedArtwork == true }.groupBy(::album)
        val missing = songs.filterNot { hasCover(it, found[it.id]) }
        val fixes = missing.mapNotNull { song ->
            album(song)?.let { donors[it]?.firstOrNull() }?.let { CoverFix(song, from = it) }
        }
        val solved = fixes.map { it.track.id }.toSet()
        return fixes to missing.filterNot { it.id in solved }
    }

    private fun findTags(songs: List<LibraryTrack>, found: Map<String, TrackFileFacts>): Pair<List<TagFix>, List<LibraryTrack>> {
        val fixes = mutableListOf<TagFix>()
        val unclear = mutableListOf<LibraryTrack>()
        for (song in songs) {
            val fact = found[song.id] ?: continue
            val before = fact.tags()
            val suggested = suggestTagFixes(before, fact.fileName)
            val known = suggested.filterValues { it.isNotEmpty() }
            if (known.isNotEmpty()) fixes += TagFix(song, before.filterKeys { it in known }, known)
            else if (suggested.isNotEmpty()) unclear += song
        }
        return fixes to unclear
    }

    private fun TrackFileFacts.tags(): Map<TagField, String> = mapOf(
        TagField.TITLE to existingTitleTag.orEmpty(),
        TagField.ARTIST to existingArtistTag.orEmpty(),
        TagField.ALBUM to existingAlbumTag.orEmpty(),
    )

    /** Looks up songs that have no answer yet. Titles and artists are sent to the search services. */
    fun searchOnline() {
        val start = _state.value
        val songs = (start.coverless + start.unclear).distinctBy { it.id }
        if (start.busy || songs.isEmpty() || library().localOnly) return
        _state.update { it.copy(searching = true, done = 0, total = songs.size, message = null) }
        job = online.launch(Dispatchers.IO) {
            try {
                withCancellableHttp {
                    for (song in songs) {
                        ensureActive()
                        val match = try {
                            MetadataAndArtResolver.findBestOnlineMatchForTrack(song, automatic = true)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                        ensureActive()
                        _state.update { it.withMatch(song, match).copy(done = it.done + 1) }
                    }
                }
            } finally {
                _state.update { it.copy(searching = false) }
            }
        }
    }

    private fun LibraryHealthState.withMatch(song: LibraryTrack, match: OnlineMetadataCandidate?): LibraryHealthState {
        match ?: return this
        var next = this
        val url = match.artworkUrl
        if (!url.isNullOrBlank() && coverless.any { it.id == song.id }) {
            val fix = CoverFix(song, url = url)
            next = next.copy(covers = next.covers + fix, coverless = next.coverless - song, picked = next.picked + fix.key)
        }
        val fact = facts[song.id]
        if (fact != null && unclear.any { it.id == song.id }) {
            val eval = MetadataAndArtResolver.evaluateDiff(song, fact, match)
            val after = buildMap {
                eval.fillTitle?.let { put(TagField.TITLE, it) }
                eval.fillArtist?.let { put(TagField.ARTIST, it) }
                eval.fillAlbum?.let { put(TagField.ALBUM, it) }
            }
            if (after.isNotEmpty()) {
                val fix = TagFix(song, fact.tags().filterKeys { it in after }, after)
                next = next.copy(tags = next.tags + fix, unclear = next.unclear - song, picked = next.picked + fix.key)
            }
        }
        return next
    }

    fun stop() {
        if (_state.value.working) return
        job?.cancel()
        _state.update { it.copy(scanning = false, searching = false) }
    }

    fun toggle(key: String) {
        _state.update { it.copy(picked = if (key in it.picked) it.picked - key else it.picked + key) }
    }

    fun toggleAll(keys: List<String>) {
        _state.update { it.copy(picked = if (it.picked.containsAll(keys)) it.picked - keys.toSet() else it.picked + keys) }
    }

    /** Applies the ticked fixes. This replaces the previous Undo. */
    fun apply() {
        val now = _state.value
        if (now.busy || now.picked.isEmpty()) return
        val swaps = now.duplicates.filter { it.key in now.picked }.flatMap { group ->
            group.entries.map { it.track.id }.filterNot { it == group.recommendedKeepTrackId }.map { it to group.recommendedKeepTrackId }
        }.toMap()
        val covers = now.covers.filter { it.key in now.picked && it.track.id !in swaps }
        val tags = now.tags.filter { it.key in now.picked && it.track.id !in swaps }
        // Nothing left to fix must not cost the last Undo.
        if (swaps.isEmpty() && covers.isEmpty() && tags.isEmpty()) {
            _state.update { it.copy(picked = emptySet()) }
            return
        }
        undoing = false
        changed = 0
        undo = HealthUndo()
        undoCopies = null
        _state.update { it.copy(working = true, done = 0, total = covers.size + tags.size, message = null, canUndo = false) }
        job = scope.launch(Dispatchers.IO) {
            saveUndo()
            if (swaps.isNotEmpty()) {
                undoCopies = removeCopies(swaps)
                changed += swaps.size
                _state.update { state ->
                    state.copy(
                        duplicates = state.duplicates.filterNot { it.key in now.picked },
                        covers = state.covers.filterNot { it.track.id in swaps },
                        tags = state.tags.filterNot { it.track.id in swaps },
                        coverless = state.coverless.filterNot { it.id in swaps },
                        unclear = state.unclear.filterNot { it.id in swaps },
                        canUndo = true,
                    )
                }
            }
            var coverProblem = false
            for (fix in covers) {
                val uri = fix.track.uri ?: continue
                val bytes = fix.from?.uri?.let(::embeddedCover)
                    ?: fix.url?.takeUnless { library().localOnly }?.let { MetadataAndArtResolver.downloadArtworkBytes(it) }
                val target = MetadataAndArtResolver.artworkOverrideFile(app, uri)
                if (bytes == null || bytes.isEmpty() || target.exists() || !MetadataAndArtResolver.writeArtworkOverride(app, uri, bytes)) {
                    coverProblem = true
                } else {
                    refreshCover(uri)
                    undo = undo.copy(covers = undo.covers + (uri.toString() to fingerprint(bytes)))
                    saveUndo()
                    changed++
                    _state.update { it.copy(covers = it.covers - fix) }
                }
                _state.update { it.copy(done = it.done + 1) }
            }
            write(tags.map { Write(it.track, it.before, it.after) }, if (coverProblem) "Some covers couldn't be added." else null)
        }
    }

    fun undo() {
        if (_state.value.busy || !_state.value.canUndo) return
        undoing = true
        changed = 0
        _state.update { it.copy(working = true, done = 0, total = undo.tags.size, message = null) }
        job = scope.launch(Dispatchers.IO) {
            undoCopies?.invoke()
            undoCopies = null
            for ((raw, ours) in undo.covers) {
                val uri = Uri.parse(raw)
                val file = MetadataAndArtResolver.artworkOverrideFile(app, uri)
                // A cover chosen after the fix belongs to the listener.
                if (runCatching { fingerprint(file.readBytes()) }.getOrNull() != ours) continue
                file.delete()
                refreshCover(uri)
            }
            undo = undo.copy(covers = emptyMap())
            saveUndo()
            val byId = library().queue.associateBy { it.id }
            write(undo.tags.map { saved ->
                val song = byId[saved.id] ?: LibraryTrack(
                    id = saved.id, title = saved.title, artist = saved.artist, album = saved.album,
                    codec = LocalCodec.MP3,
                    format = AudioFormat(44_100, 16, 2),
                    durationMs = 0L, bitrateKbps = 0, uri = Uri.parse(saved.uri),
                )
                Write(song, emptyMap(), emptyMap(), saved)
            }, null)
        }
    }

    /** Called with the answer to Android's permission window. */
    fun onPermission(granted: Boolean) {
        val pending = waiting
        waiting = emptyList()
        _state.update { it.copy(permission = null, needsStoragePermission = false) }
        if (granted && pending.isNotEmpty()) {
            _state.update { it.copy(working = true, message = null) }
            job = scope.launch(Dispatchers.IO) { write(pending, null) }
        } else {
            finish("Android needs your permission to edit the other songs.")
        }
    }

    fun permissionShown() {
        _state.update { it.copy(permission = null, needsStoragePermission = false) }
    }

    private suspend fun write(jobs: List<Write>, earlier: String?) {
        val blocked = mutableListOf<Write>()
        var recoverable: IntentSender? = null
        var problem = earlier
        for (item in jobs) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val song = item.track
            val uri = song.uri ?: continue
            val inFile = fileTags(uri)
            val changes = when {
                inFile == null -> null
                item.saved != null -> item.saved.restorable(inFile)
                else -> stillWanted(item.before, item.changes, inFile)
            }
            if (changes == null) {
                problem = "“${song.title}” couldn't be read."
            } else if (changes.isEmpty()) {
                item.saved?.let(::forget)
                    ?: _state.update { state -> state.copy(tags = state.tags.filterNot { it.track.id == song.id }) }
            } else if (isLoaded(song)) {
                problem = "“${song.title}” is loaded in the player. Play something else, then try again."
            } else {
                val result = AudioTagWriter.writeTags(app, uri, tagEditOf(changes)) { !isLoaded(song) }
                if (result.recoveryPath != null) {
                    // A half-written file matters more than the rest of the list.
                    blocked.clear()
                    problem = "${song.title}: ${result.message} Original kept at ${result.recoveryPath}"
                    break
                }
                if (result.needsPermission) {
                    blocked += item
                    if (recoverable == null) recoverable = result.recoverableIntent
                } else if (!result.succeeded) {
                    problem = "${song.title}: ${result.message}"
                } else {
                    changed++
                    val saved = item.saved
                    if (saved == null) {
                        remember(song, uri, inFile.orEmpty(), changes)
                        onTags(mapOf(song.id to { track: LibraryTrack -> track.withTags(changes) }))
                        _state.update { state -> state.copy(tags = state.tags.filterNot { it.track.id == song.id }) }
                    } else {
                        onTags(mapOf(song.id to { track: LibraryTrack -> saved.putBack(track, changes.keys) }))
                        forget(saved)
                    }
                }
            }
            _state.update { it.copy(done = (it.done + 1).coerceAtMost(it.total)) }
        }
        val media = blocked.mapNotNull { it.track.uri }.filter { it.authority == MediaStore.AUTHORITY }
        // Android takes a limited number of songs per question.
        val ask = if (Build.VERSION.SDK_INT >= 30) AudioTagWriter.writePermissionRequest(app, media.take(500)) else recoverable
        val storage = Build.VERSION.SDK_INT <= 28 && media.isNotEmpty()
        when {
            media.isNotEmpty() && (ask != null || storage) -> {
                if (blocked.size > media.size) problem = READ_ONLY
                waiting = blocked.filter { it.track.uri?.authority == MediaStore.AUTHORITY }
                _state.update {
                    it.copy(working = false, permission = ask, needsStoragePermission = storage, message = problem, canUndo = hasUndo())
                }
            }
            blocked.isNotEmpty() -> finish(READ_ONLY)
            else -> finish(problem)
        }
    }

    private fun finish(problem: String?) {
        val summary = when {
            changed == 0 && undoing && problem == null -> "Changes undone"
            changed == 0 -> null
            undoing -> "$changed put back"
            changed == 1 -> "1 thing fixed"
            else -> "$changed things fixed"
        }
        _state.update {
            it.copy(
                working = false,
                message = listOfNotNull(summary, problem).joinToString(". ").ifEmpty { null },
                canUndo = hasUndo(),
                // Lists from before an undo are out of date.
                scanned = it.scanned && !undoing,
                duplicates = if (undoing) emptyList() else it.duplicates,
                covers = if (undoing) emptyList() else it.covers,
                tags = if (undoing) emptyList() else it.tags,
                coverless = if (undoing) emptyList() else it.coverless,
                unclear = if (undoing) emptyList() else it.unclear,
            )
        }
    }

    private fun fingerprint(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun hasUndo() = !undo.isEmpty || undoCopies != null

    private fun remember(song: LibraryTrack, uri: Uri, inFile: Map<TagField, String>, changes: Map<TagField, String>) {
        val saved = SavedTags(
            id = song.id, uri = uri.toString(),
            before = changes.mapValues { (field, _) -> inFile[field].orEmpty() }, after = changes,
            title = song.title, artist = song.artist, album = song.album, albumArtist = song.albumArtist,
            needsTagFix = song.needsTagFix,
        )
        undo = undo.copy(tags = undo.tags + saved)
        saveUndo()
    }

    private fun forget(saved: SavedTags) {
        undo = undo.copy(tags = undo.tags - saved)
        saveUndo()
    }

    private fun saveUndo() {
        runCatching {
            if (undo.isEmpty) undoFile.delete()
            else {
                val pending = File(undoFile.parentFile, "${undoFile.name}.tmp")
                pending.writeText(json.encodeToString(undo))
                if (!pending.renameTo(undoFile)) undoFile.writeText(json.encodeToString(undo))
            }
        }
    }

    /** What is really in the file, without falling back to what the library shows. */
    private fun fileTags(uri: Uri): Map<TagField, String>? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(app, uri)
            fun text(key: Int) = reader.extractMetadata(key)?.trim().orEmpty()
            mapOf(
                TagField.TITLE to text(MediaMetadataRetriever.METADATA_KEY_TITLE),
                TagField.ARTIST to text(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                TagField.ALBUM to text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { reader.release() }
        }
    }

    private fun embeddedCover(uri: Uri): ByteArray? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(app, uri)
            reader.embeddedPicture
        } catch (_: Exception) {
            null
        } finally {
            runCatching { reader.release() }
        }
    }

    private fun refreshCover(uri: Uri) {
        ArtworkLoader.invalidateUri(app, uri)
        EmbeddedArtCache.invalidateUri(uri)
    }

    private fun isLoaded(song: LibraryTrack): Boolean {
        val active = library().activeTrack ?: return false
        return active.id == song.id || active.uri == song.uri
    }

    private companion object {
        const val READ_ONLY = "Some folders are read-only for Dazz It!. Add them again in Settings to allow editing."
    }
}
