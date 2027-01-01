package app.dazzit.player.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.AppPowerPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.smart.SmartAudioEngine
import android.content.Intent
import app.dazzit.player.data.LibraryFolderEntry
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.PersistedLibraryTrack
import app.dazzit.player.data.folderLabelFromTreeUri
import app.dazzit.player.data.rescanIntervalMillis
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.ui.components.EmbeddedArtCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

internal fun DazzitViewModel.addAndPlayUriImpl(uri: Uri) {
    takePersistablePermission(uri)
    val info = localEngine.inspectUri(uri)
    val nowMs = System.currentTimeMillis()
    val track = LibraryTrack(
        id = uri.toString(),
        title = info.title,
        artist = info.artist,
        album = info.album,
        albumArtist = info.albumArtist,
        codec = info.codec,
        format = info.format,
        durationMs = info.durationMs,
        bitrateKbps = info.bitrateKbps,
        uri = uri,
        addedAtMs = nowMs,
    )
    _uiState.update { state ->
        val updated = (listOf(track) + state.queue.filterNot { it.id == track.id })
        state.copy(
            queue = updated,
            homePlaylists = SmartAudioEngine.generateHomePlaylists(updated),
        )
    }
    persistCurrentQueueSnapshot()
    selectTrackAndPlay(track)
}

internal fun DazzitViewModel.addUrisToLibraryImpl(uris: List<Uri>) {
    if (uris.isEmpty()) return
    uris.forEach(::takePersistablePermission)
    val nowMs = System.currentTimeMillis()
    val added = uris.mapNotNull { uri ->
        val info = localEngine.inspectUri(uri)
        if (!info.audioDetected) return@mapNotNull null
        LibraryTrack(
            id = uri.toString(),
            title = info.title,
            artist = info.artist,
            album = info.album,
            albumArtist = info.albumArtist,
            codec = info.codec,
            format = info.format,
            durationMs = info.durationMs,
            bitrateKbps = info.bitrateKbps,
            uri = uri,
            addedAtMs = nowMs,
        )
    }
    _uiState.update { state ->
        val existingIds = added.map { it.id }.toSet()
        val updated = added + state.queue.filterNot { it.id in existingIds }
        state.copy(
            queue = updated,
            homePlaylists = SmartAudioEngine.generateHomePlaylists(updated),
            statusEvent = statusMessage("Added ${added.size} file${if (added.size == 1) "" else "s"}"),
        )
    }
    persistCurrentQueueSnapshot()
    if (_uiState.value.activeTrack == null && added.isNotEmpty()) {
        selectTrackAndPlay(added.first())
    }
    triggerAutoMetadataEnrichmentIfEnabled(added)
}

internal fun DazzitViewModel.addFolderToLibraryImpl(treeUri: Uri, depth: LibraryScanDepth) {
    app.dazzit.player.ui.components.EmbeddedArtCache.clearMisses()
    takePersistablePermission(treeUri)
    val folderUriStr = treeUri.toString()
    val label = LibraryScanner.selectedDocument(treeUri)?.substringAfter(':')?.trim('/')
        ?.takeIf { it.isNotBlank() } ?: folderLabelFromTreeUri(treeUri)
    val existingFolders = indexState.folderEntries
    val updatedFolders = if (existingFolders.any { it.uriString == folderUriStr }) {
        existingFolders
    } else {
        existingFolders + LibraryFolderEntry(uriString = folderUriStr, displayName = label)
    }
    indexState = indexState.copy(folderEntries = updatedFolders)
    _uiState.update { it.copy(libraryFolders = updatedFolders) }
    runLibraryScan(
        foldersOverride = updatedFolders,
        includeStorageOverride = false,
        depth = depth,
        selectedFolder = updatedFolders.first { it.uriString == folderUriStr },
        reasonLabel = label,
    )
}

internal fun DazzitViewModel.removeFolderFromLibraryImpl(uriString: String) {
    val updatedFolders = indexState.folderEntries.filterNot { it.uriString == uriString }
    indexState = indexState.copy(folderEntries = updatedFolders)
    _uiState.update { it.copy(libraryFolders = updatedFolders) }
    runLibraryScan(
        foldersOverride = updatedFolders,
        includeStorageOverride = false,
        depth = LibraryScanDepth.QUICK,
        reasonLabel = "Removed folder",
    )
}

internal fun DazzitViewModel.scanLibraryImpl(depth: LibraryScanDepth) {
    app.dazzit.player.ui.components.EmbeddedArtCache.clearMisses()
    val folders = indexState.folderEntries
    if (folders.isEmpty()) {
        val existingTracks = buildPersistedFromCurrentQueue()
        if (existingTracks.none { !it.isReferenceTone }) {
            _uiState.update {
                it.copy(statusEvent = statusMessage("Add files, a folder, or scan storage first"))
            }
            return
        }
        if (depth == LibraryScanDepth.FULL || depth == LibraryScanDepth.FORCE_REBUILD) {
            runManualTracksRefresh(existingTracks)
        } else {
            val now = System.currentTimeMillis()
            indexState = indexState.copy(lastScanEpochMs = now, tracks = existingTracks)
            statsPersistScope.launch { saveLibraryIndex() }
            _uiState.update {
                it.copy(
                    lastScanEpochMs = now,
                    statusEvent = statusMessage("Library checked · ${existingTracks.count { t -> !t.isReferenceTone }} tracks"),
                )
            }
        }
        return
    }
    runLibraryScan(
        foldersOverride = folders,
        includeStorageOverride = false,
        depth = depth,
        reasonLabel = depth.title,
    )
}

internal fun DazzitViewModel.scanAllStorageImpl(depth: LibraryScanDepth) {
    val app = getApplication<Application>()
    if (!LibraryScanner.hasAllStorageAudioPermission(app)) {
        _uiState.update {
            it.copy(statusEvent = statusMessage("Audio storage permission required"))
        }
        return
    }
    runLibraryScan(
        foldersOverride = indexState.folderEntries,
        includeStorageOverride = true,
        depth = depth,
        reasonLabel = "All Storage",
    )
}

private fun DazzitViewModel.runManualTracksRefresh(existingTracks: List<PersistedLibraryTrack>) {
    scanJob?.cancel()
    scanJob = viewModelScope.launch {
        scanMutex.withLock {
            _uiState.update {
                it.copy(isScanningLibrary = true, scanProgressLabel = "Inspecting library files...")
            }
            try {
                val refreshed = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    val inspectSemaphore = Semaphore(permits = 6)
                    coroutineScope {
                        existingTracks.mapNotNull { rec ->
                            if (rec.isReferenceTone) return@mapNotNull null
                            val uri = rec.uriString?.let { Uri.parse(it) } ?: return@mapNotNull null
                            rec to uri
                        }.map { (rec, uri) ->
                            async {
                                val info = inspectSemaphore.withPermit {
                                    localEngine.inspectUri(uri)
                                }
                                PersistedLibraryTrack.fromLibraryTrack(
                                    track = LibraryTrack(
                                        id = rec.id,
                                        title = info.title,
                                        artist = info.artist,
                                        album = info.album,
                                        albumArtist = info.albumArtist,
                                        codec = info.codec,
                                        format = info.format,
                                        durationMs = info.durationMs,
                                        bitrateKbps = info.bitrateKbps,
                                        uri = uri,
                                        addedAtMs = rec.addedAtMs,
                                        cueStartMs = rec.cueStartMs,
                                        cueEndMs = rec.cueEndMs,
                                    ),
                                    sourceTag = rec.sourceTag,
                                    lastModifiedMs = rec.lastModifiedMs,
                                ).copy(formatRead = info.audioDetected)
                            }
                        }.awaitAll()
                    }
                }
                val finalRecords = refreshed
                val now = System.currentTimeMillis()
                indexState = indexState.copy(lastScanEpochMs = now, tracks = finalRecords)
                saveLibraryIndex()
                val uiTracks = finalRecords.map { it.toLibraryTrack() }
                _uiState.update {
                    it.copy(
                        queue = uiTracks,
                        homePlaylists = SmartAudioEngine.generateHomePlaylists(uiTracks),
                        isScanningLibrary = false,
                        scanProgressLabel = null,
                        lastScanEpochMs = now,
                        statusEvent = statusMessage("Full Rescan complete · ${uiTracks.count { t -> !t.isReferenceTone }} tracks"),
                    )
                }
                triggerAutoMetadataEnrichmentIfEnabled(uiTracks)
            } finally {
                _uiState.update {
                    it.copy(isScanningLibrary = false, scanProgressLabel = null)
                }
            }
        }
    }
}

private fun DazzitViewModel.runLibraryScan(
    foldersOverride: List<LibraryFolderEntry>,
    includeStorageOverride: Boolean,
    depth: LibraryScanDepth,
    reasonLabel: String,
    silent: Boolean = false,
    selectedFolder: LibraryFolderEntry? = null,
) {
    scanJob?.cancel()
    scanJob = viewModelScope.launch {
        scanMutex.withLock {
            _uiState.update {
                it.copy(
                    isScanningLibrary = true,
                    scanProgressLabel = if (silent) null else "Scanning $reasonLabel...",
                )
            }
            try {
                val scanStartNs = System.nanoTime()
                val currentPersisted = buildPersistedFromCurrentQueue()
                val outcome = LibraryScanner.scanSources(
                    context = getApplication(),
                    localEngine = localEngine,
                    folders = selectedFolder?.let { listOf(it) } ?: foldersOverride,
                    additive = selectedFolder != null,
                    includeAllStorage = includeStorageOverride,
                    existingTracks = currentPersisted,
                    depth = depth,
                    onProgress = { prog ->
                        if (!silent) {
                            _uiState.update { st -> st.copy(scanProgressLabel = prog.stageLabel) }
                        }
                    },
                )
                PerformanceTelemetry.recordOperation(
                    feature = "Library Scan (${depth.title})",
                    durationMs = (System.nanoTime() - scanStartNs) / 1_000_000f,
                )
                val shown = currentPersisted.mapTo(HashSet()) { it.id }
                val finalRecords = outcome.tracks.filterNot { it.id in indexState.hiddenCopies && it.id !in shown }
                val added = (outcome.addedCount - (outcome.tracks.size - finalRecords.size)).coerceAtLeast(0)
                val now = System.currentTimeMillis()
                indexState = indexState.copy(
                    folderEntries = foldersOverride,
                    includeAllStorage = false,
                    lastScanEpochMs = now,
                    tracks = finalRecords,
                )
                saveLibraryIndex()

                val uiTracks = finalRecords.map { it.toLibraryTrack() }
                val byId = uiTracks.associateBy { it.id }
                val realCount = uiTracks.count { !it.isReferenceTone }
                val summaryMsg = when {
                    silent -> null
                    added > 0 -> "$reasonLabel · +$added ($realCount tracks)"
                    else -> "$reasonLabel · $realCount tracks"
                }
                _uiState.update { state ->
                    val active = state.activeTrack
                    val refreshSelection = active != null && !state.isPlaying &&
                        state.playbackState is PlaybackState.Stopped && currentPersisted.any { it.id == active.id }
                    val selected = if (refreshSelection) byId[active?.id] else active
                    state.copy(
                        activeTrack = selected,
                        durationMs = if (refreshSelection) selected?.durationMs ?: 0L else state.durationMs,
                        queue = uiTracks,
                        homePlaylists = SmartAudioEngine.generateHomePlaylists(uiTracks),
                        libraryFolders = foldersOverride,
                        includeAllStorageInIndex = false,
                        isScanningLibrary = false,
                        scanProgressLabel = null,
                        lastScanEpochMs = now,
                        statusEvent = summaryMsg?.let { StatusEvent(it) } ?: state.statusEvent,
                    )
                }
                if (_uiState.value.activeTrack == null && uiTracks.firstOrNull { !it.isReferenceTone } != null) {
                    val firstReal = uiTracks.first { !it.isReferenceTone }
                    _uiState.update { it.copy(activeTrack = firstReal, durationMs = firstReal.durationMs) }
                }
                if (selectedFolder == null) triggerAutoMetadataEnrichmentIfEnabled(uiTracks)
            } finally {
                _uiState.update {
                    it.copy(isScanningLibrary = false, scanProgressLabel = null)
                }
            }
        }
    }
}

/** Sleep until the next due scan. Visibility and preference changes cancel the pending delay. */
internal suspend fun DazzitViewModel.observeScheduledRescans() {
    var retryAfter = 0L
    AppPowerPolicy.visible.collectLatest { visible ->
        if (!visible) return@collectLatest
        // Ignore playback position ticks without allocating a new schedule on every tick.
        _uiState.distinctUntilChanged { a, b ->
            a.isStartupReady == b.isStartupReady && a.isScanningLibrary == b.isScanningLibrary &&
                a.includeAllStorageInIndex == b.includeAllStorageInIndex &&
                a.libraryFolders.isEmpty() == b.libraryFolders.isEmpty() &&
                a.lastScanEpochMs == b.lastScanEpochMs &&
                a.settings.rescanIntervalValue == b.settings.rescanIntervalValue &&
                a.settings.rescanIntervalUnit == b.settings.rescanIntervalUnit
        }.collectLatest due@{ state ->
            if (!state.isStartupReady || state.isScanningLibrary ||
                (!state.includeAllStorageInIndex && state.libraryFolders.isEmpty())) return@due
            val interval = rescanIntervalMillis(state.settings.rescanIntervalValue, state.settings.rescanIntervalUnit)
            if (interval <= 0L) return@due
            val deadline = state.lastScanEpochMs + interval
            delay((maxOf(deadline, retryAfter) - System.currentTimeMillis()).coerceAtLeast(0L))
            if (AppPowerPolicy.isUiActivelyVisible() && !_uiState.value.isScanningLibrary) {
                // An interrupted scan may leave the same overdue timestamp.
                retryAfter = System.currentTimeMillis() + 15 * 60_000L
                maybeRunScheduledRescan()
            }
        }
    }
}

private fun DazzitViewModel.maybeRunScheduledRescan() {
    val settings = _uiState.value.settings
    val intervalMs = rescanIntervalMillis(settings.rescanIntervalValue, settings.rescanIntervalUnit)
    if (intervalMs <= 0L) return
    val hasIndexedSources = indexState.folderEntries.isNotEmpty() || indexState.includeAllStorage
    if (!hasIndexedSources) return
    val last = indexState.lastScanEpochMs
    if (last <= 0L || (System.currentTimeMillis() - last) >= intervalMs) {
        runLibraryScan(
            foldersOverride = indexState.folderEntries,
            includeStorageOverride = false,
            depth = LibraryScanDepth.QUICK,
            reasonLabel = "Auto-Rescan",
            silent = true,
        )
    }
}

/** Reports a full disk instead of silently losing the scan. */
private suspend fun DazzitViewModel.saveLibraryIndex() {
    try {
        libraryIndexRepo.save(indexState)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        setTransientStatus("Could not save the library. Check free space.")
    }
}

internal fun DazzitViewModel.persistCurrentQueueSnapshot() {
    val records = buildPersistedFromCurrentQueue()
    indexState = indexState.copy(tracks = records)
    statsPersistScope.launch { saveLibraryIndex() }
}

private fun DazzitViewModel.buildPersistedFromCurrentQueue(): List<PersistedLibraryTrack> {
    val prevById = indexState.tracks.associateBy { it.id }
    return _uiState.value.queue.asSequence().filter { it.uri != null && it.videoId == null && !it.id.startsWith("byos:") }.map { track ->
        PersistedLibraryTrack.keeping(prevById[track.id], track)
    }.toList()
}

internal fun DazzitViewModel.takePersistablePermission(uri: Uri) {
    try {
        // Write access lets tags be saved into songs from a picked folder. Some pickers only allow reading.
        getApplication<Application>().contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    } catch (_: Exception) {
        runCatching {
            getApplication<Application>().contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }
}
