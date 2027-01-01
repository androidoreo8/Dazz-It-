package app.dazzit.player.ui

import app.dazzit.player.data.importPlaylistRows
import app.dazzit.player.hardware.AudioTagWriter

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartDjSet
import app.dazzit.player.core.smart.SmartPlaylist
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.PlaylistCodec
import app.dazzit.player.data.PlaylistFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun DazzitViewModel.playPlaylistImpl(playlist: SmartPlaylist) {
    val tracks = _uiState.value.playableTracks(playlist.tracks)
    val first = tracks.firstOrNull() ?: return
    val remaining = tracks.drop(1)
    upNextEdited = true
    _uiState.update {
        it.copy(
            smartDjActive = false,
            playOrder = tracks,
            libraryRun = false,
            smartDjChapterTitle = playlist.title,
            smartDjNote = playlist.subtitle,
            smartDjUpcoming = remaining,
            upNextQueue = remaining,
            statusEvent = statusMessage(playlist.title),
        )
    }
    unreadable.reset()
    startFresh()
    choose(first, history = false, switching = false)
}

internal fun DazzitViewModel.playTrackListImpl(tracks: List<LibraryTrack>, startIndex: Int, shuffle: Boolean) {
    if (tracks.isEmpty()) return
    val state = _uiState.value
    val playable = state.playableTracks(tracks)
    val ordered = if (shuffle) onePerRecording(playable).shuffled() else playable
    val start = if (shuffle) 0 else tracks.take(startIndex.coerceIn(0, tracks.lastIndex)).count { state.allowsPlayback(it) }
    val first = ordered.getOrNull(start) ?: return
    val remaining = ordered.drop(start + 1)
    upNextEdited = true
    _uiState.update {
        it.copy(
            smartDjActive = false,
            playOrder = ordered,
            libraryRun = false,
            upNextQueue = remaining,
            smartDjUpcoming = remaining,
        )
    }
    unreadable.reset()
    startFresh()
    choose(first, history = false, switching = false)
}

internal fun DazzitViewModel.enqueue(track: LibraryTrack, first: Boolean) {
    playbackQueue.enqueue(track, first)
    if (_uiState.value.upNextQueue.isNotEmpty()) upNextEdited = true
}

internal fun DazzitViewModel.playFromUpNextImpl(index: Int) {
    var consumed: QueueConsumption? = null
    val track = playbackQueue.take(index) { consumed = it } ?: return
    upNextEdited = true
    unreadable.reset()
    choose(track, history = true, switching = false, consumed = consumed)
}

internal fun DazzitViewModel.removeFromUpNextImpl(index: Int) {
    if (index in _uiState.value.upNextQueue.indices) upNextEdited = true
    playbackQueue.removeFromUpNext(index)
}

internal fun DazzitViewModel.clearUpNextImpl() {
    upNextEdited = true
    stationRequests.dismiss(_uiState.value.activeTrack?.id)
    playbackQueue.clearUpNext()
}

internal fun DazzitViewModel.removeTrackFromLibraryImpl(track: LibraryTrack) {
    if (track.isReferenceTone) return
    playlists.change { state ->
        val updatedQueue = state.queue.filterNot { it.id == track.id }
        val updatedUpNext = state.upNextQueue.filterNot { it.id == track.id }
        val updatedPlaylists = state.customPlaylists.map { pl ->
            pl.copy(trackIds = pl.trackIds.filterNot { it == track.id })
        }
        state.copy(
            queue = updatedQueue,
            playOrder = state.playOrder.filterNot { it.id == track.id },
            upNextQueue = updatedUpNext,
            smartDjUpcoming = updatedUpNext,
            customPlaylists = updatedPlaylists,
            statusEvent = statusMessage("Removed from library"),
        )
    }
    persistCurrentQueueSnapshot()
}

internal fun DazzitViewModel.createPlaylistImpl(name: String, initialTracks: List<LibraryTrack>) {
    rememberOnlineTracks(initialTracks)
    playlists.createPlaylist(name, initialTracks)
}

/** Publishes online songs for playlist and pin lookups, then saves them for the next launch. */
internal suspend fun DazzitViewModel.keepOnlineTracks(tracks: List<LibraryTrack>) {
    val keep = tracks.filter(app.dazzit.player.data.LinkedTracks::isRememberable)
    if (keep.isEmpty()) return
    val saved = keep.map(app.dazzit.player.data.LinkedTracks::from)
    val published = saved.map { it.toLibraryTrack() }
    _uiState.update { it.copy(linkedTracks = (published + it.linkedTracks).distinctBy { track -> track.id }) }
    linkedTrackStore.remember(saved)
}

internal fun DazzitViewModel.rememberOnlineTracksImpl(tracks: List<LibraryTrack>) {
    if (tracks.none(app.dazzit.player.data.LinkedTracks::isRememberable)) return
    statsPersistScope.launch {
        try {
            keepOnlineTracks(tracks)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            setTransientStatus("Couldn't save that song for later")
        }
    }
}

internal fun DazzitViewModel.quickAddActiveTrackImpl(): app.dazzit.player.core.QuickAddOutcome {
    val state = _uiState.value
    val track = state.activeTrack
    val outcome = app.dazzit.player.core.quickAddOutcome(
        track = track,
        playlists = state.customPlaylists,
        targetId = app.dazzit.player.data.SpeedDial.load(getApplication()).quickAddId,
        ready = state.isStartupReady,
    )
    if (track != null && outcome is app.dazzit.player.core.QuickAddOutcome.Add) {
        addTrackToPlaylist(outcome.playlistId, track)
    }
    return outcome
}

internal fun DazzitViewModel.toggleLikeTrackImpl(track: LibraryTrack?) {
    val target = track ?: return
    _uiState.update { state ->
        val currentLikes = state.settings.likedTrackIds
        val nowLiked = target.id !in currentLikes
        val updatedLikes = if (nowLiked) currentLikes + target.id else currentLikes - target.id
        state.copy(
            settings = state.settings.copy(likedTrackIds = updatedLikes),
            statusEvent = null,
        )
    }
    viewModelScope.launch { settingsStore.toggleTrackLiked(target.id) }
    syncMediaSession(force = true)
}

internal fun DazzitViewModel.deletePlaylistImpl(playlistId: String) {
    app.dazzit.player.data.SpeedDial.playlistDeleted(getApplication(), playlistId)
    playlists.deletePlaylist(playlistId)
}

internal fun DazzitViewModel.addTrackToPlaylistImpl(playlistId: String, track: LibraryTrack) {
    rememberOnlineTracks(listOf(track))
    playlists.addTrackToPlaylist(playlistId, track)
}

internal fun DazzitViewModel.importPlaylistUriImpl(uri: Uri) {
    takePersistablePermission(uri)
    viewModelScope.launch {
        val app = getApplication<Application>()
        val displayName = withContext(Dispatchers.IO) {
            runCatching {
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment
        }
        val rawText = withContext(Dispatchers.IO) {
            runCatching {
                app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
        }
        if (rawText.isNullOrBlank()) {
            setTransientStatus("Could not read playlist file")
            return@launch
        }
        val parsed = withContext(Dispatchers.Default) { PlaylistCodec.parse(rawText, displayName) }
        val state = _uiState.value
        val result = withContext(Dispatchers.Default) {
            importPlaylistRows(parsed, state.queue + state.linkedTracks)
        }
        if (result.rows.isEmpty()) {
            setTransientStatus("No playlist entries found")
            return@launch
        }
        val playlist = CustomPlaylist(
            id = "pl_${java.util.UUID.randomUUID()}", name = parsed.name,
            trackIds = result.rows.map { it.trackId }, entries = result.rows,
        )
        val summary = result.summary
        playlists.change { current ->
            val queue = if (result.cueSlices.isEmpty()) current.queue else {
                val ids = current.queue.mapTo(HashSet()) { it.id }
                current.queue + result.cueSlices.filter { ids.add(it.id) }
            }
            current.copy(
                queue = queue,
                customPlaylists = listOf(playlist) + current.customPlaylists,
                statusEvent = statusMessage("Imported, $summary"),
            )
        }
        if (result.cueSlices.isNotEmpty()) persistCurrentQueueSnapshot()
    }
}

internal fun DazzitViewModel.exportPlaylistToUriImpl(
    playlistName: String,
    tracks: List<LibraryTrack>,
    format: PlaylistFormat,
    targetUri: Uri,
) {
    viewModelScope.launch {
        val payload = PlaylistCodec.export(playlistName, tracks, format)
        val message = withContext(Dispatchers.IO) {
            try {
                AudioTagWriter.writeDocument(getApplication<Application>(), targetUri, payload.toByteArray())
                "Exported $playlistName.${format.extension}"
            } catch (failure: AudioTagWriter.RecoveryRequired) {
                "Export failed. Restore from ${failure.original.path}"
            } catch (_: Exception) {
                "Playlist export failed"
            }
        }
        setTransientStatus(message)
    }
}

/** Picks a set to follow the current song without touching what is playing. */
internal fun DazzitViewModel.lineUpSmartDj() {
    val before = _uiState.value
    if (before.upNextQueue.isNotEmpty() || !before.canStartNextDjSet(manual = true)) return
    viewModelScope.launch {
        val djSet = withContext(Dispatchers.Default) { smartDjSet(before, null) } ?: return@launch
        _uiState.update {
            if (it.playbackMode != PlaybackMode.SMART_DJ || !it.smartDjActive || it.upNextQueue.isNotEmpty() ||
                it.activeTrack?.id != before.activeTrack?.id
            ) return@update it
            upNextEdited = true
            cycledDjPicks = djSet.queue.mapTo(HashSet()) { song -> song.id }
            it.copy(
                smartDjChapterTitle = djSet.chapterTitle,
                smartDjNote = djSet.curatorNote,
                smartDjUpcoming = djSet.queue,
                upNextQueue = djSet.queue,
            )
        }
    }
}

private fun DazzitViewModel.smartDjSet(state: DazzitUiState, seedTracks: List<LibraryTrack>?): SmartDjSet? {
    val pool = (seedTracks ?: state.queue).ifEmpty { state.queue }.filter {
        app.dazzit.player.stream.DiscoveryFilter.visible(it) &&
            state.allowsPlayback(it)
    }
    if (pool.isEmpty()) return null
    val best = bestCopies(pool)
    val songs = pool.distinctBy { it.id }.filter { best[it.id] == it.id }
    return SmartAudioEngine.buildSmartDjSet(
        pool = songs,
        // A copy of the playing song counts as the playing song.
        currentTrack = state.activeTrack?.let { active -> songs.firstOrNull { it.id == best[active.id] } ?: active },
        memory = smartMemory.copy(recentTrackIds = smartMemory.recentTrackIds.map { best[it] ?: it }.distinct()),
        moodPivot = smartDjMoodPivot,
    )
}

internal fun DazzitViewModel.startSmartDjImpl(seedTracks: List<LibraryTrack>?, moodPivotDelta: Int, deckResume: Boolean? = null) {
    if (_uiState.value.widditPlayback.followsHost) return
    smartDjMoodPivot += moodPivotDelta
    val djSet = smartDjSet(_uiState.value, seedTracks) ?: return
    cycledDjPicks = emptySet()
    val lead = djSet.queue.firstOrNull() ?: return
    val upcoming = djSet.queue.drop(1)
    upNextEdited = true

    _uiState.update {
        it.copy(
            playbackMode = PlaybackMode.SMART_DJ,
            smartDjActive = true,
            playOrder = emptyList(),
            libraryRun = false,
            smartDjChapterTitle = djSet.chapterTitle,
            smartDjNote = djSet.curatorNote,
            smartDjUpcoming = upcoming,
            upNextQueue = upcoming,
            statusEvent = playbackNote("Smart DJ"),
        )
    }

    unreadable.reset()
    choose(lead, history = true, switching = false, deckLoad = deckResume?.let { DeckLoad(lead, it) })
    if (deckResume != false) maybeSpeakDjTransition(djSet.spokenCue)
}

internal fun DazzitViewModel.pivotSmartDjImpl() {
    startSmartDj(seedTracks = _uiState.value.queue, moodPivotDelta = 1)
}

internal fun DazzitViewModel.pauseIfPlayingImpl() {
    waitingAdvance?.cancel()
    if (_uiState.value.isPlaying) {
        togglePlayPause(bypassMechanicalGate = true)
    }
}
