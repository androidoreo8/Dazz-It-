package app.dazzit.player.ui

import android.app.Application
import app.dazzit.player.stream.*
import kotlinx.coroutines.channels.Channel
import android.net.Uri
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.hardware.StreamDownloadManager
import app.dazzit.player.hardware.DownloadFolders
import app.dazzit.player.hardware.DownloadTrackResult
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.net.withCancellableHttp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun OnlineSessionScope.launchDownload(block: suspend CoroutineScope.() -> Unit) =
    launch(Dispatchers.IO) { withCancellableHttp(block) }

internal class StorageCommands(
    private val _uiState: MutableStateFlow<DazzitUiState>,
    private val viewModelScope: CoroutineScope,
    private val onlineScope: OnlineSessionScope,
    private val settingsRepo: SettingsRepository,
    private val application: Application,
    private val songs: SongCache,
    private val musicLogin: MusicLogin,
    private val moduleSecurityRepo: ModuleSecurityRepository,
    private val takePersistablePermission: (Uri) -> Unit,
    private val setTransientStatus: (String) -> Unit,
) {
    fun setStorageVisibilityMode(mode: app.dazzit.player.data.StorageVisibilityMode) {
        _uiState.update { it.copy(settings = it.settings.copy(storageVisibilityMode = mode)) }
        viewModelScope.launch {
            settingsRepo.setStorageVisibilityMode(mode)
            refreshStorageSummary()
        }
    }

    fun setCustomDownloadFolderUri(uri: Uri?) {
        if (uri != null) takePersistablePermission(uri)
        val raw = uri?.toString()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    customDownloadFolderUri = raw,
                    storageVisibilityMode = if (raw != null) {
                        app.dazzit.player.data.StorageVisibilityMode.PUBLIC_STORAGE
                    } else {
                        it.settings.storageVisibilityMode
                    },
                ),
            )
        }
        viewModelScope.launch {
            settingsRepo.setCustomDownloadFolderUri(raw)
            if (raw != null) {
                settingsRepo.setStorageVisibilityMode(app.dazzit.player.data.StorageVisibilityMode.PUBLIC_STORAGE)
            }
            refreshStorageSummary()
        }
    }

    fun setCustomCacheFolderUri(uri: Uri?) {
        if (uri != null) takePersistablePermission(uri)
        val raw = uri?.toString()
        _uiState.update { it.copy(settings = it.settings.copy(customCacheFolderUri = raw)) }
        viewModelScope.launch {
            settingsRepo.setCustomCacheFolderUri(raw)
            refreshStorageSummary()
        }
    }

    fun setDownloadIncludeArt(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(downloadIncludeArt = enabled)) }
        viewModelScope.launch { settingsRepo.setDownloadIncludeArt(enabled) }
    }

    fun setDownloadFolders(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(downloadFolders = enabled)) }
        viewModelScope.launch { settingsRepo.setDownloadFolders(enabled) }
    }

    fun setPreferCdQuality(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(preferCdQuality = enabled)) }
        viewModelScope.launch { settingsRepo.setPreferCdQuality(enabled) }
    }

    fun setDownloadIncludeMetadata(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(downloadIncludeMetadata = enabled)) }
        viewModelScope.launch { settingsRepo.setDownloadIncludeMetadata(enabled) }
    }

    fun setDownloadIncludeLyrics(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(downloadIncludeLyrics = enabled)) }
        viewModelScope.launch { settingsRepo.setDownloadIncludeLyrics(enabled) }
    }

    fun refreshStorageSummary() {
        viewModelScope.launch(Dispatchers.IO) {
            val summary = runCatching {
                StreamDownloadManager.inspectStorageLocations(
                    context = application,
                    settings = _uiState.value.settings,
                )
            }.getOrNull() ?: return@launch
            _uiState.update { it.copy(storageSummary = summary) }
        }
    }

    fun clearStreamCacheStorage() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { StreamDownloadManager.clearCachedSongs(songs) }
            refreshSavedSongCount()
            withContext(Dispatchers.Main) {
                setTransientStatus("Cleared cached streams")
            }
        }
    }

    private val failures = MutableStateFlow<List<LibraryTrack>>(emptyList())
    val failedDownloads = failures.asStateFlow()

    // Bookmarks and stale entries in Saved aren't proof of a playable file.
    private fun readableDownload(track: LibraryTrack): Boolean {
        val uri = track.uri ?: return false
        return runCatching {
            when (uri.scheme) {
                "file" -> File(requireNotNull(uri.path)).let { it.isFile && it.canRead() && it.length() > 0 }
                "content" -> application.contentResolver.openAssetFileDescriptor(uri, "r")
                    ?.use { it.length != 0L } == true
                else -> false
            }
        }.getOrDefault(false)
    }

    private fun CoroutineScope.checkDownloadActive() {
        ensureActive()
        if (_uiState.value.localOnly) throw CancellationException("Stopped downloads in Local mode")
    }

    private fun CoroutineScope.checkDownloadSession(generation: Any) {
        checkDownloadActive()
        if (generation !== musicLogin.playbackGeneration) throw java.io.IOException("Account changed")
    }

    private fun CoroutineScope.matchForDownload(
        track: LibraryTrack, session: InnerTubeSession?, generation: Any,
    ): LibraryTrack? {
        checkDownloadSession(generation)
        if (!app.dazzit.player.stream.isCatalogOnlyTrackId(track.id) || !track.videoId.isNullOrBlank()) return track
        val candidates = searchCatalogueRanked(
            "${track.title} ${track.artist}".trim(), session, open = songs.openConnection,
        ).tracks
        val match = songs.verifiedMatch(track, candidates, songs.settings, session) { checkDownloadSession(generation) }
            ?: return null
        return recoveryDownloadTarget(track, match.videoId)
    }

    fun downloadStreamTrack(track: LibraryTrack) {
        batchDownloadTracks(listOf(track))
    }

    /**
     * [collection] names the album or playlist these songs belong to and [inOrder] is all of it, in order.
     * [source] tells apart two collections with the same name.
     */
    fun batchDownloadTracks(
        tracks: List<LibraryTrack>,
        collection: String? = null,
        inOrder: List<LibraryTrack> = tracks,
        source: String = collection.orEmpty(),
    ) {
        val targets = tracks.asSequence().filterNot { it.isReferenceTone }.distinctBy { it.videoId ?: it.id }.toList()
        if (targets.isEmpty() || _uiState.value.localOnly) return
        val generation = musicLogin.playbackGeneration
        val session = musicLogin.session
        onlineScope.launchDownload {
            checkDownloadActive()
            val alreadyDownloaded = runCatching {
                StreamDownloadManager.loadHiddenDownloadedTracks(application)
            }.getOrDefault(emptyList())
            val stateSnapshot = _uiState.value
            // SongCache also exposes file URIs. Its temporary playback files are not downloads.
            fun isLocalFile(track: LibraryTrack) = track.uri != null && !track.id.startsWith("yt:")
            val downloadedPool = uniqueTracks(alreadyDownloaded, stateSnapshot.savedTracks.filter(::isLocalFile))
            val libraryPool = stateSnapshot.queue.filter(::isLocalFile)

            val folder = collection?.let { DownloadFolders.open(application, stateSnapshot.settings, it, source) }
            val quality = if (stateSnapshot.settings.preferCdQuality) "CD Quality" else "Max Quality"
            val savedFiles = mutableMapOf<String, Uri>()

            var okCount = 0
            var duplicateCount = 0
            var failedCount = 0
            var lastMessage = ""
            for ((idx, track) in targets.withIndex()) {
                checkDownloadActive()
                if (collection != null && isLocalFile(track) && readableDownload(track)) {
                    savedFiles[track.videoId ?: track.id] = track.uri!!
                    duplicateCount++
                    lastMessage = "Already Downloaded: ${track.title}"
                    continue
                }
                val dup = app.dazzit.player.hardware.DuplicateDownloadGuard.findDuplicate(
                    candidate = track,
                    downloadedTracks = downloadedPool,
                    libraryTracks = libraryPool,
                )
                if (dup != null && readableDownload(dup.existingTrack)) {
                    checkDownloadActive()
                    failures.update { updateFailedDownloads(it, track, failed = false) }
                    duplicateCount++
                    dup.existingTrack.uri?.let { savedFiles[track.videoId ?: track.id] = it }
                    lastMessage = "Already Downloaded: ${track.title}"
                    continue
                }

                withContext(Dispatchers.Main) {
                    _uiState.update {
                        checkDownloadActive()
                        it.copy(
                            activeDownloadLabel = if (targets.size == 1) {
                                "Downloading ${track.title}…"
                            } else {
                                "Downloading ${idx + 1}/${targets.size} · ${track.title}"
                            },
                            statusEvent = if (idx == 0) StatusEvent("Downloading ${track.title} ($quality)…") else it.statusEvent,
                        )
                    }
                }
                val result = try {
                    val matched = matchForDownload(track, session, generation)
                    checkDownloadSession(generation)
                    if (matched == null) DownloadTrackResult(false, message = "No verified match for ${track.title}")
                    else StreamDownloadManager.downloadTrack(
                        context = application,
                        track = matched,
                        settings = _uiState.value.settings,
                        streamSettings = songs.settings,
                        innerTubeSession = session,
                        open = songs.openConnection,
                        securityRepository = moduleSecurityRepo,
                        folder = folder,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val message = if (e.isTerminalProviderRefusal()) "YouTube declined the download."
                        else "Download failed. Try again."
                    DownloadTrackResult(false, message = message)
                }
                checkDownloadActive()
                lastMessage = result.message
                if (result.succeeded && result.savedTrack != null) {
                    failures.update { updateFailedDownloads(it, track, failed = false) }
                    UnavailableTracksStore.clearAvailable(application, track.id, track.videoId)
                    okCount++
                    val saved = result.savedTrack.copy(streamUnavailable = false)
                    saved.uri?.let { savedFiles[track.videoId ?: track.id] = it }
                    _uiState.update { state ->
                        checkDownloadActive()
                        val updatedQueue = uniqueTracks(listOf(saved), state.queue, byVideo = false)
                        val updatedSaved = uniqueTracks(listOf(saved), state.savedTracks)
                        state.copy(
                            queue = updatedQueue,
                            savedTracks = updatedSaved,
                            savedSongCount = updatedSaved.size,
                        )
                    }
                } else {
                    failedCount++
                    failures.update { updateFailedDownloads(it, track, failed = true) }
                }
            }
            checkDownloadActive()
            refreshStorageSummary()
            val playlistNote = if (folder == null || savedFiles.isEmpty()) "" else {
                // Songs from this album that were saved earlier belong in the file too.
                val all = inOrder.filterNot { it.isReferenceTone }.distinctBy { it.videoId ?: it.id }
                val files = all.mapNotNull { song ->
                    val uri = savedFiles[song.videoId ?: song.id]
                        ?: app.dazzit.player.hardware.DuplicateDownloadGuard.findDuplicate(song, downloadedPool, libraryPool)
                            ?.existingTrack?.takeIf(::readableDownload)?.uri
                    uri?.let { song to it }
                }
                val listed = files.mapNotNull { (song, uri) ->
                    DownloadFolders.locate(application, uri, folder)
                        ?.let { DownloadFolders.relativePath(folder.place, it) }?.let { song to it }
                }
                val missing = files.size - listed.size
                when {
                    listed.isEmpty() -> ""
                    !DownloadFolders.writePlaylist(application, folder, DownloadFolders.playlistText(folder.name, listed)) ->
                        " · Playlist file couldn't be saved"
                    missing > 0 -> " · Playlist file saved without $missing"
                    else -> " · Playlist file saved"
                }
            }
            val summaryMessage = when {
                failedCount > 0 -> (if (targets.size == 1) lastMessage else "$failedCount downloads failed") +
                    " · Retry in Settings"
                targets.size == 1 -> lastMessage
                duplicateCount > 0 && okCount == 0 -> "Already Downloaded ($duplicateCount skipped)"
                duplicateCount > 0 -> "Downloaded $okCount/${targets.size} · $duplicateCount already downloaded"
                else -> "Downloaded $okCount/${targets.size} tracks"
            } + playlistNote
            withContext(Dispatchers.Main) {
                _uiState.update {
                    checkDownloadActive()
                    it.copy(
                        activeDownloadLabel = null,
                        statusEvent = statusMessage(summaryMessage),
                    )
                }
            }
        }
    }


    // A burst of cache writes needs at most one pending rescan. Never enumerate storage
    // concurrently or build a second full-size merged list on the main thread.
    private val scans = Channel<Unit>(Channel.CONFLATED)
    init {
        viewModelScope.launch(Dispatchers.IO) {
            for (request in scans) {
                val settings = _uiState.value.settings
                val cached = runCatching { songs.saved() }.getOrDefault(emptyList())
                val downloaded = runCatching {
                    StreamDownloadManager.loadHiddenDownloadedTracks(application)
                }.getOrDefault(emptyList())
                val summary = runCatching {
                    StreamDownloadManager.inspectStorageLocations(application, settings)
                }.getOrNull()
                _uiState.update { state ->
                    val saved = uniqueTracks(downloaded, cached, state.savedTracks)
                    state.copy(
                        savedSongCount = saved.size,
                        savedTracks = saved,
                        storageSummary = if (settings === state.settings) summary ?: state.storageSummary
                            else state.storageSummary,
                    )
                }
            }
        }
    }

    fun refreshSavedSongCount() {
        scans.trySend(Unit)
    }

    fun batchSaveTracksToLibrary(tracks: List<LibraryTrack>) {
        val valid = tracks.filter { !it.isReferenceTone }
        if (valid.isEmpty()) return
        _uiState.update { state ->
            val mergedSaved = uniqueTracks(valid, state.savedTracks)
            val mergedQueue = mergeTracks(state.queue, valid.asSequence())
            state.copy(
                queue = mergedQueue,
                savedTracks = mergedSaved,
                savedSongCount = mergedSaved.size,
                statusEvent = statusMessage("Saved ${valid.size} track(s) to Library"),
            )
        }
    }

    fun batchLikeTracks(tracks: List<LibraryTrack>) {
        val valid = tracks.filter { !it.isReferenceTone }
        if (valid.isEmpty()) return
        val ids = valid.map { it.id }
        _uiState.update { state ->
            val mergedLikes = state.settings.likedTrackIds + ids
            val mergedQueue = mergeTracks(state.queue, valid.asSequence())
            state.copy(
                queue = mergedQueue,
                settings = state.settings.copy(likedTrackIds = mergedLikes),
                statusEvent = statusMessage("Liked ${valid.size} track(s)"),
            )
        }
        viewModelScope.launch {
            runCatching { settingsRepo.addLikedTracks(ids) }
        }
    }
}

/** Preserve first source priority. Queue entries use local IDs even for downloaded videos. */
internal fun uniqueTracks(vararg sources: List<LibraryTrack>, byVideo: Boolean = true): List<LibraryTrack> {
    val seen = HashSet<String>()
    return buildList {
        for (source in sources) for (track in source) {
            val key = if (byVideo) track.videoId ?: track.id else track.id
            if (seen.add(key)) add(track)
        }
    }
}
