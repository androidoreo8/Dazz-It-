package app.dazzit.player.ui

import android.app.Application
import app.dazzit.player.stream.*
import kotlinx.coroutines.channels.Channel
import android.net.Uri
import app.dazzit.player.data.ModuleSecurityRepository
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.hardware.StreamDownloadManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class StorageCommands(
    private val _uiState: MutableStateFlow<DazzitUiState>,
    private val viewModelScope: CoroutineScope,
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

    fun downloadStreamTrack(track: LibraryTrack) {
        batchDownloadTracks(listOf(track))
    }

    fun batchDownloadTracks(tracks: List<LibraryTrack>) {
        val targets = tracks.asSequence().filterNot { it.isReferenceTone }.distinctBy { it.videoId ?: it.id }.toList()
        if (targets.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val alreadyDownloaded = runCatching {
                StreamDownloadManager.loadHiddenDownloadedTracks(application)
            }.getOrDefault(emptyList())
            val stateSnapshot = _uiState.value
            val downloadedPool = uniqueTracks(alreadyDownloaded, stateSnapshot.savedTracks)
            val libraryPool = stateSnapshot.queue.filter { it.uri != null }

            var okCount = 0
            var duplicateCount = 0
            var lastMessage = ""
            targets.forEachIndexed { idx, track ->
                val dup = app.dazzit.player.hardware.DuplicateDownloadGuard.findDuplicate(
                    candidate = track,
                    downloadedTracks = downloadedPool,
                    libraryTracks = libraryPool,
                )
                if (dup != null) {
                    duplicateCount++
                    lastMessage = "Already Downloaded: ${track.title}"
                    return@forEachIndexed
                }

                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            activeDownloadLabel = if (targets.size == 1) {
                                "Downloading ${track.title}…"
                            } else {
                                "Downloading ${idx + 1}/${targets.size} · ${track.title}"
                            },
                            transientStatus = if (idx == 0) "Downloading ${track.title} (Max Quality)…" else it.transientStatus,
                        )
                    }
                }
                val result = StreamDownloadManager.downloadTrack(
                    context = application,
                    track = track,
                    settings = _uiState.value.settings,
                    streamSettings = songs.settings,
                    innerTubeSession = musicLogin.session,
                    securityRepository = moduleSecurityRepo,
                )
                lastMessage = result.message
                if (result.succeeded && result.savedTrack != null) {
                    okCount++
                    val saved = result.savedTrack
                    _uiState.update { state ->
                        val updatedQueue = uniqueTracks(listOf(saved), state.queue, byVideo = false)
                        val updatedSaved = uniqueTracks(listOf(saved), state.savedTracks)
                        state.copy(
                            queue = updatedQueue,
                            savedTracks = updatedSaved,
                            savedSongCount = updatedSaved.size,
                        )
                    }
                }
            }
            refreshStorageSummary()
            val summaryMessage = when {
                targets.size == 1 -> lastMessage
                duplicateCount > 0 && okCount == 0 -> "Already Downloaded ($duplicateCount skipped)"
                duplicateCount > 0 -> "Downloaded $okCount/${targets.size} · $duplicateCount already downloaded"
                else -> "Downloaded $okCount/${targets.size} track(s) in max quality"
            }
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        activeDownloadLabel = null,
                        transientStatus = summaryMessage,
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
                transientStatus = "Saved ${valid.size} track(s) to Library",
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
                transientStatus = "Liked ${valid.size} track(s)",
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
