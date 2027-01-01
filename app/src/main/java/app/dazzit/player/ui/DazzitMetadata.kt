package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import android.app.Application
import android.net.Uri
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.withCopiesBack
import app.dazzit.player.core.withoutCopies
import app.dazzit.player.data.LyricsSaveDestination
import app.dazzit.player.hardware.ArtworkLoader
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.TagWriteResult
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.MetadataCoverConflict
import app.dazzit.player.ui.components.EmbeddedArtCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DazzitViewModel.setOnlineMetadataAndArtEnabledImpl(enabled: Boolean) {
    viewModelScope.launch {
        settingsStore.setOnlineMetadataAndArtEnabled(enabled)
        if (enabled) {
            triggerAutoMetadataEnrichmentIfEnabled(_uiState.value.queue)
        }
    }
}

internal fun DazzitViewModel.setLyricsSaveDestinationImpl(destination: LyricsSaveDestination) {
    viewModelScope.launch {
        settingsStore.setLyricsSaveDestination(destination)
    }
}

internal fun DazzitViewModel.triggerAutoMetadataEnrichmentIfEnabled(tracks: List<LibraryTrack>) {
    if (_uiState.value.localOnly || !_uiState.value.settings.onlineMetadataAndArtEnabled) return
    val localTracks = tracks.filter { !it.isReferenceTone && it.videoId == null && it.uri != null }
    if (localTracks.isEmpty()) return

    autoEnrichJob?.cancel()
    autoEnrichJob = onlineScope.launch(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val newConflicts = mutableListOf<MetadataCoverConflict>()
        var updatedAnyTrack = false

        for (track in localTracks.take(250)) {
            ensureActive()
            AppPowerPolicy.state.first { it.appVisible && it.shouldRunBackgroundEnrichment() }
            val uri = track.uri ?: continue
            val facts = MetadataAndArtResolver.inspectTrackFacts(ctx, track)
            val needsMeta = facts.existingTitleTag == null &&
                MetadataAndArtResolver.isPlaceholderTitle(track.title, facts.fileName) ||
                MetadataAndArtResolver.isPlaceholderArtist(track.artist) ||
                MetadataAndArtResolver.isPlaceholderAlbum(track.album)
            val hasArt = facts.hasEmbeddedArtwork || facts.hasSiblingFolderArt || facts.hasOverrideArtwork ||
                MetadataAndArtResolver.artworkAutoCacheFile(ctx, uri).let { it.exists() && it.length() > 0L }
            if (!needsMeta && hasArt) continue

            val candidate = MetadataAndArtResolver.findBestOnlineMatchForTrack(track, automatic = true) ?: continue
            ensureActive()
            val eval = MetadataAndArtResolver.evaluateDiff(track, facts, candidate)

            if (eval.fillCoverUrl != null) {
                val bytes = MetadataAndArtResolver.downloadArtworkBytes(eval.fillCoverUrl)
                if (bytes != null) {
                    MetadataAndArtResolver.writeArtworkAutoCache(ctx, uri, bytes)
                    ArtworkLoader.invalidateUri(ctx, uri)
                    EmbeddedArtCache.invalidateUri(uri)
                }
            }
            if (eval.fillTitle != null || eval.fillArtist != null || eval.fillAlbum != null) {
                val nextTitle = eval.fillTitle ?: track.title
                val nextArtist = eval.fillArtist ?: track.artist
                val nextAlbum = eval.fillAlbum ?: track.album
                applyTrackMetadataInMemory(track.id, nextTitle, nextArtist, nextAlbum)
                updatedAnyTrack = true
            }
            val conflict = eval.conflict
            if (conflict != null && conflict.signature !in dismissedDiagnosticsState.conflictSignatures) {
                newConflicts.add(conflict)
            }
        }

        if (updatedAnyTrack) {
            persistCurrentQueueSnapshot()
        }
        if (newConflicts.isNotEmpty()) {
            _uiState.update { state ->
                val merged = (state.metadataConflicts + newConflicts)
                    .distinctBy { it.trackId }
                    .filterNot { it.signature in dismissedDiagnosticsState.conflictSignatures }
                state.copy(metadataConflicts = merged)
            }
        }
    }
}

internal fun DazzitViewModel.scanMetadataConflictsImpl() {
    conflictScanJob?.cancel()
    conflictScanJob = onlineScope.launch(Dispatchers.IO) {
        _uiState.update { it.copy(isScanningConflicts = true) }
        val ctx = getApplication<Application>()
        val localTracks = _uiState.value.queue.filter { !it.isReferenceTone && it.videoId == null && it.uri != null }
        val found = mutableListOf<MetadataCoverConflict>()
        for (track in localTracks) {
            ensureActive()
            val uri = track.uri ?: continue
            val facts = MetadataAndArtResolver.inspectTrackFacts(ctx, track)
            val candidate = MetadataAndArtResolver.findBestOnlineMatchForTrack(track) ?: continue
            ensureActive()
            val eval = MetadataAndArtResolver.evaluateDiff(track, facts, candidate)
            if (eval.fillCoverUrl != null && _uiState.value.settings.onlineMetadataAndArtEnabled) {
                val bytes = MetadataAndArtResolver.downloadArtworkBytes(eval.fillCoverUrl)
                if (bytes != null) {
                    MetadataAndArtResolver.writeArtworkAutoCache(ctx, uri, bytes)
                    ArtworkLoader.invalidateUri(ctx, uri)
                    EmbeddedArtCache.invalidateUri(uri)
                }
            }
            val conflict = eval.conflict
            if (conflict != null && conflict.signature !in dismissedDiagnosticsState.conflictSignatures) {
                found.add(conflict)
            }
        }
        _uiState.update { state ->
            state.copy(
                metadataConflicts = found.distinctBy { it.trackId },
                isScanningConflicts = false,
                statusEvent = statusMessage(if (found.isEmpty()) "No differing metadata or cover conflicts" else "${found.size} metadata conflict(s) found"),
            )
        }
    }
}

internal fun DazzitViewModel.approveMetadataConflictImpl(trackId: String) {
    val conflict = _uiState.value.metadataConflicts.firstOrNull { it.trackId == trackId } ?: return
    val track = _uiState.value.queue.firstOrNull { it.id == trackId } ?: return
    val cand = conflict.onlineCandidate
    applyRepairMetadataAndCover(
        track = track,
        title = cand.title,
        artist = cand.artist,
        album = cand.album,
        newCoverBytes = null,
        newCoverUrl = cand.artworkUrl,
    )
}

internal fun DazzitViewModel.rejectMetadataConflictImpl(trackId: String) {
    val conflict = _uiState.value.metadataConflicts.firstOrNull { it.trackId == trackId } ?: return
    val updatedSigs = dismissedDiagnosticsState.conflictSignatures + conflict.signature
    dismissedDiagnosticsState = dismissedDiagnosticsState.copy(conflictSignatures = updatedSigs)
    viewModelScope.launch(Dispatchers.IO) {
        MetadataAndArtResolver.saveDismissedState(getApplication(), dismissedDiagnosticsState)
    }
    _uiState.update { state ->
        state.copy(
            metadataConflicts = state.metadataConflicts.filterNot { it.trackId == trackId },
            statusEvent = statusMessage("Rejected metadata replacement"),
        )
    }
}

internal fun DazzitViewModel.massApproveMetadataConflictsImpl() {
    val list = _uiState.value.metadataConflicts.toList()
    if (list.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
        for (conflict in list) {
            val track = _uiState.value.queue.firstOrNull { it.id == conflict.trackId } ?: continue
            val cand = conflict.onlineCandidate
            performRepairWrite(
                track = track,
                title = cand.title,
                artist = cand.artist,
                album = cand.album,
                newCoverBytes = null,
                newCoverUrl = cand.artworkUrl,
            )
        }
        _uiState.update {
            it.copy(
                metadataConflicts = emptyList(),
                statusEvent = statusMessage("Corrected ${list.size} track(s)"),
            )
        }
    }
}

internal fun DazzitViewModel.massRejectMetadataConflictsImpl() {
    val list = _uiState.value.metadataConflicts
    if (list.isEmpty()) return
    val updatedSigs = dismissedDiagnosticsState.conflictSignatures + list.map { it.signature }
    dismissedDiagnosticsState = dismissedDiagnosticsState.copy(conflictSignatures = updatedSigs)
    viewModelScope.launch(Dispatchers.IO) {
        MetadataAndArtResolver.saveDismissedState(getApplication(), dismissedDiagnosticsState)
    }
    _uiState.update {
        it.copy(
            metadataConflicts = emptyList(),
            statusEvent = statusMessage("Rejected ${list.size} conflict(s)"),
        )
    }
}

internal fun DazzitViewModel.scanPotentialDuplicatesImpl() {
    duplicateScanJob?.cancel()
    duplicateScanJob = viewModelScope.launch(Dispatchers.IO) {
        _uiState.update { it.copy(isScanningDuplicates = true) }
        val ctx = getApplication<Application>()
        val localTracks = _uiState.value.queue.filter { !it.isReferenceTone && it.videoId == null }
        val factsById = localTracks.associate { tr ->
            tr.id to MetadataAndArtResolver.inspectTrackFacts(ctx, tr)
        }
        val groups = MetadataAndArtResolver.detectPotentialDuplicates(
            tracks = localTracks,
            factsByTrackId = factsById,
            dismissedSignatures = dismissedDiagnosticsState.duplicateGroupSignatures,
        )
        _uiState.update {
            it.copy(
                potentialDuplicates = groups,
                isScanningDuplicates = false,
                statusEvent = statusMessage(if (groups.isEmpty()) "No duplicates found" else "${groups.size} duplicate group(s) found"),
            )
        }
    }
}

internal fun DazzitViewModel.approveDuplicateGroupImpl(groupId: String, keepTrackId: String) {
    val group = _uiState.value.potentialDuplicates.firstOrNull { it.groupId == groupId } ?: return
    val dropIds = group.entries.map { it.track.id }.filterNot { it == keepTrackId }.toSet()
    if (dropIds.isNotEmpty()) {
        removeLibraryCopies(dropIds.associateWith { keepTrackId })
        _uiState.update { state ->
            state.copy(
                potentialDuplicates = state.potentialDuplicates.filterNot { it.groupId == groupId },
                statusEvent = statusMessage("Kept best copy · removed ${dropIds.size}"),
            )
        }
    }
}

/** Takes extra copies out of every list and returns the way back. The files themselves stay. */
internal fun DazzitViewModel.removeLibraryCopies(keepInstead: Map<String, String>): () -> Unit {
    fun lists(state: DazzitUiState) =
        app.dazzit.player.core.LibraryLists(state.queue, state.upNextQueue, state.customPlaylists)
    fun show(state: DazzitUiState, lists: app.dazzit.player.core.LibraryLists) = state.copy(
        queue = lists.queue,
        upNextQueue = lists.upNext,
        smartDjUpcoming = lists.upNext,
        customPlaylists = lists.playlists,
    )
    var before = lists(_uiState.value)
    var after = before
    playlists.change { state ->
        before = lists(state)
        after = before.withoutCopies(keepInstead)
        show(state, after)
    }
    indexState = indexState.copy(hiddenCopies = indexState.hiddenCopies + keepInstead.keys)
    persistCurrentQueueSnapshot()
    return {
        playlists.change { state -> show(state, lists(state).withCopiesBack(before, after, keepInstead.keys)) }
        indexState = indexState.copy(hiddenCopies = indexState.hiddenCopies - keepInstead.keys)
        persistCurrentQueueSnapshot()
    }
}

internal fun DazzitViewModel.rejectDuplicateGroupImpl(groupId: String) {
    val group = _uiState.value.potentialDuplicates.firstOrNull { it.groupId == groupId } ?: return
    val updatedSigs = dismissedDiagnosticsState.duplicateGroupSignatures + group.signature
    dismissedDiagnosticsState = dismissedDiagnosticsState.copy(duplicateGroupSignatures = updatedSigs)
    viewModelScope.launch(Dispatchers.IO) {
        MetadataAndArtResolver.saveDismissedState(getApplication(), dismissedDiagnosticsState)
    }
    _uiState.update { state ->
        state.copy(
            potentialDuplicates = state.potentialDuplicates.filterNot { it.groupId == groupId },
            statusEvent = statusMessage("Marked as not duplicate"),
        )
    }
}

internal fun DazzitViewModel.massCleanPotentialDuplicatesImpl() {
    val groups = _uiState.value.potentialDuplicates.toList()
    if (groups.isEmpty()) return
    val swaps = groups.flatMap { grp ->
        grp.entries.map { it.track.id }.filterNot { it == grp.recommendedKeepTrackId }.map { it to grp.recommendedKeepTrackId }
    }.toMap()
    removeLibraryCopies(swaps)
    _uiState.update {
        it.copy(potentialDuplicates = emptyList(), statusEvent = statusMessage("Cleaned ${swaps.size} duplicate track(s)"))
    }
}

internal fun DazzitViewModel.massRejectPotentialDuplicatesImpl() {
    val groups = _uiState.value.potentialDuplicates
    if (groups.isEmpty()) return
    val updatedSigs = dismissedDiagnosticsState.duplicateGroupSignatures + groups.map { it.signature }
    dismissedDiagnosticsState = dismissedDiagnosticsState.copy(duplicateGroupSignatures = updatedSigs)
    viewModelScope.launch(Dispatchers.IO) {
        MetadataAndArtResolver.saveDismissedState(getApplication(), dismissedDiagnosticsState)
    }
    _uiState.update {
        it.copy(
            potentialDuplicates = emptyList(),
            statusEvent = statusMessage("Rejected ${groups.size} duplicate group(s)"),
        )
    }
}

internal fun DazzitViewModel.applyRepairMetadataAndCoverImpl(
    track: LibraryTrack,
    title: String,
    artist: String,
    album: String,
    newCoverBytes: ByteArray?,
    newCoverUrl: String?,
) {
    viewModelScope.launch(Dispatchers.IO) {
        val resultMsg = performRepairWrite(
            track = track,
            title = title,
            artist = artist,
            album = album,
            newCoverBytes = newCoverBytes,
            newCoverUrl = newCoverUrl,
        )
        _uiState.update { state ->
            state.copy(
                metadataConflicts = state.metadataConflicts.filterNot { it.trackId == track.id },
                statusEvent = statusMessage(resultMsg),
            )
        }
    }
}

private suspend fun DazzitViewModel.performRepairWrite(
    track: LibraryTrack,
    title: String,
    artist: String,
    album: String,
    newCoverBytes: ByteArray?,
    newCoverUrl: String?,
): String {
    val ctx = getApplication<Application>()
    val cleanTitle = title.trim().ifBlank { track.title }
    val cleanArtist = artist.trim().ifBlank { track.artist }
    val cleanAlbum = album.trim().ifBlank { track.album }
    var written = true
    val resolvedCoverBytes = newCoverBytes ?: newCoverUrl?.takeUnless { _uiState.value.localOnly }?.let { MetadataAndArtResolver.downloadArtworkBytes(it) }

    val uri = track.uri
    if (uri != null) {
        if (resolvedCoverBytes != null && resolvedCoverBytes.isNotEmpty()) {
            MetadataAndArtResolver.writeArtworkOverride(ctx, uri, resolvedCoverBytes)
        }
        written = AudioTagWriter.writeEmbeddedAttributes(
            context = ctx,
            audioUri = uri,
            title = cleanTitle,
            artist = cleanArtist,
            album = cleanAlbum.takeIf { it.isNotBlank() },
            coverBytes = resolvedCoverBytes,
        ).succeeded
        ArtworkLoader.invalidateUri(ctx, uri)
        EmbeddedArtCache.invalidateUri(uri)
    }
    applyTrackMetadataInMemory(track.id, cleanTitle, cleanArtist, cleanAlbum)
    persistCurrentQueueSnapshot()
    return if (written) "Saved $cleanTitle" else "Changed in Dazz It! only. The file itself is locked."
}

internal fun DazzitViewModel.applyEditedTags(edits: Map<String, (LibraryTrack) -> LibraryTrack>) {
    _uiState.update { state ->
        fun edited(track: LibraryTrack) = edits[track.id]?.invoke(track) ?: track
        val queue = state.queue.map(::edited)
        val upNext = state.upNextQueue.map(::edited)
        state.copy(
            queue = queue,
            activeTrack = state.activeTrack?.let(::edited),
            upNextQueue = upNext,
            smartDjUpcoming = upNext,
            savedTracks = state.savedTracks.map(::edited),
            metadataConflicts = state.metadataConflicts.filterNot { it.trackId in edits },
        )
    }
    persistCurrentQueueSnapshot()
}

private fun DazzitViewModel.applyTrackMetadataInMemory(
    trackId: String,
    title: String,
    artist: String,
    album: String,
) {
    _uiState.update { state ->
        fun updateItem(t: LibraryTrack): LibraryTrack =
            if (t.id == trackId) t.copy(title = title, artist = artist, album = album) else t

        val updatedQueue = state.queue.map(::updateItem)
        val updatedActive = state.activeTrack?.let(::updateItem)
        val updatedUpNext = state.upNextQueue.map(::updateItem)
        state.copy(
            queue = updatedQueue,
            activeTrack = updatedActive,
            upNextQueue = updatedUpNext,
            smartDjUpcoming = updatedUpNext,
        )
    }
}

internal class BatchWrites {
    var lyrics = 0
    var covers = 0
    var tags = 0
    private val failures = mutableListOf<String>()

    fun record(file: String, result: TagWriteResult, metadata: Boolean = false,
               cover: Boolean = false, embeddedLyrics: Boolean = false, sidecar: Boolean = false): Boolean {
        if (result.succeeded && (if (sidecar) !result.writtenSidecarUri.isNullOrBlank() else result.writtenEmbedded)) {
            if (metadata) tags++
            if (cover) covers++
            if (embeddedLyrics || sidecar) lyrics++
            return true
        }
        val reason = when {
            result.recoveryPath != null -> "Restore the original from ${result.recoveryPath}"
            result.needsPermission || result.recoverableIntent != null -> "Allow file edits and try again"
            sidecar -> "Couldn’t save separate lyrics"
            else -> "Couldn’t save tags"
        }
        failures += "$file — $reason"
        return false
    }

    fun summary(flagged: Int) = buildString {
        append("Saved · $lyrics lyrics · $covers covers · $tags tags")
        if (flagged > 0) append(" · $flagged flagged")
        if (failures.isNotEmpty()) append("\nFailed (${failures.size})")
        failures.forEach { append("\n$it") }
    }
}

internal fun DazzitViewModel.startBatchEnrichMatchedSongsImpl(
    includeLyrics: Boolean,
    includeCover: Boolean,
    includeMetadata: Boolean,
    skipExisting: Boolean,
) {
    batchEnrichJob?.cancel()
    val localTracks = _uiState.value.queue.filter { !it.isReferenceTone && it.videoId == null && it.uri != null }
    if (localTracks.isEmpty()) return

    batchEnrichJob = onlineScope.launch(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val saveDest = _uiState.value.settings.lyricsSaveDestination
        var processed = 0
        val writes = BatchWrites()
        var conflictsFound = 0
        val discoveredConflicts = mutableListOf<MetadataCoverConflict>()

        _uiState.update {
            it.copy(
                batchEnrichProgress = BatchEnrichProgress(
                    isRunning = true,
                    processed = 0,
                    total = localTracks.size,
                )
            )
        }

        for (track in localTracks) {
            ensureActive()
            val uri = track.uri ?: continue
            fun label(result: TagWriteResult) = if (result.succeeded) track.title else AudioTagWriter.queryDisplayName(ctx, uri)
            var targetTitle: String? = null
            var targetArtist: String? = null
            var targetAlbum: String? = null
            var targetCoverBytes: ByteArray? = null
            var targetLyricsText: String? = null

            if (includeMetadata || includeCover) {
                val cand = MetadataAndArtResolver.findBestOnlineMatchForTrack(track)
                ensureActive()
                if (cand != null) {
                    if (skipExisting) {
                        val facts = MetadataAndArtResolver.inspectTrackFacts(ctx, track)
                        val eval = MetadataAndArtResolver.evaluateDiff(track, facts, cand)
                        if (includeMetadata) {
                            targetTitle = eval.fillTitle
                            targetArtist = eval.fillArtist
                            targetAlbum = eval.fillAlbum
                        }
                        if (includeCover && eval.fillCoverUrl != null) {
                            targetCoverBytes = MetadataAndArtResolver.downloadArtworkBytes(eval.fillCoverUrl)
                        }
                        val conflict = eval.conflict
                        if (conflict != null && conflict.signature !in dismissedDiagnosticsState.conflictSignatures) {
                            discoveredConflicts.add(conflict)
                            conflictsFound++
                        }
                    } else {
                        if (includeMetadata) {
                            targetTitle = cand.title
                            targetArtist = cand.artist
                            targetAlbum = cand.album
                        }
                        if (includeCover && !cand.artworkUrl.isNullOrBlank()) {
                            targetCoverBytes = MetadataAndArtResolver.downloadArtworkBytes(cand.artworkUrl)
                        }
                    }
                }
            }

            if (includeLyrics) {
                val overrideUri = customLrcUris[track.id]
                    ?: _uiState.value.settings.customLrcUris[track.id]?.let { runCatching { Uri.parse(it) }.getOrNull() }
                val payload = LyricsResolver.resolveRawAndParsedForTrack(
                    context = ctx,
                    track = track,
                    lrcUriOverride = overrideUri,
                    onlineEnabled = true,
                    providers = _uiState.value.settings.lyricsProviders,
                )
                if (payload != null && payload.rawText.isNotBlank()) {
                    if (saveDest == LyricsSaveDestination.SEPARATE_LRC) {
                        val lrcRes = AudioTagWriter.writeLrcSidecar(ctx, uri, payload.rawText, track.id)
                        if (writes.record(label(lrcRes), lrcRes, sidecar = true)) {
                            lrcRes.writtenSidecarUri?.let { sidecarUriStr ->
                                runCatching { Uri.parse(sidecarUriStr) }.getOrNull()?.let { parsed ->
                                    customLrcUris[track.id] = parsed
                                }
                                settingsStore.saveCustomLrcUri(track.id, sidecarUriStr)
                            }
                        }
                    } else {
                        targetLyricsText = payload.rawText
                    }
                }
            }

            if (targetTitle != null || targetArtist != null || targetAlbum != null ||
                targetCoverBytes != null || targetLyricsText != null
            ) {
                val res = AudioTagWriter.writeEmbeddedAttributes(
                    context = ctx,
                    audioUri = uri,
                    title = targetTitle,
                    artist = targetArtist,
                    album = targetAlbum,
                    coverBytes = targetCoverBytes,
                    lyricsText = targetLyricsText,
                )
                val metadata = targetTitle != null || targetArtist != null || targetAlbum != null
                val saved = writes.record(label(res), res, metadata, targetCoverBytes != null, targetLyricsText != null)
                if (saved && targetCoverBytes != null) {
                    MetadataAndArtResolver.writeArtworkOverride(ctx, uri, targetCoverBytes)
                    ArtworkLoader.invalidateUri(ctx, uri)
                    EmbeddedArtCache.invalidateUri(uri)
                }
                if (saved && metadata) {
                    applyTrackMetadataInMemory(
                        trackId = track.id,
                        title = targetTitle ?: track.title,
                        artist = targetArtist ?: track.artist,
                        album = targetAlbum ?: track.album,
                    )
                }
            }

            processed++
            _uiState.update { st ->
                st.copy(
                    batchEnrichProgress = BatchEnrichProgress(
                        isRunning = true,
                        processed = processed,
                        total = localTracks.size,
                        lyricsWritten = writes.lyrics,
                        coverWritten = writes.covers,
                        metadataWritten = writes.tags,
                        conflictsFound = conflictsFound,
                    )
                )
            }
        }

        if (writes.tags > 0) {
            persistCurrentQueueSnapshot()
        }
        val doneSummary = writes.summary(conflictsFound)
        _uiState.update { st ->
            val mergedConflicts = if (discoveredConflicts.isNotEmpty()) {
                (st.metadataConflicts + discoveredConflicts)
                    .distinctBy { it.trackId }
                    .filterNot { it.signature in dismissedDiagnosticsState.conflictSignatures }
            } else {
                st.metadataConflicts
            }
            st.copy(
                metadataConflicts = mergedConflicts,
                batchEnrichProgress = BatchEnrichProgress(
                    isRunning = false,
                    processed = processed,
                    total = localTracks.size,
                    lyricsWritten = writes.lyrics,
                    coverWritten = writes.covers,
                    metadataWritten = writes.tags,
                    conflictsFound = conflictsFound,
                    summaryMessage = doneSummary,
                ),
                statusEvent = statusMessage(doneSummary),
            )
        }
    }
}

internal fun DazzitViewModel.cancelBatchEnrichImpl() {
    batchEnrichJob?.cancel()
    _uiState.update { st ->
        val cur = st.batchEnrichProgress
        st.copy(
            batchEnrichProgress = cur?.copy(
                isRunning = false,
                summaryMessage = "Cancelled at ${cur.processed}/${cur.total}",
            ),
        )
    }
}
