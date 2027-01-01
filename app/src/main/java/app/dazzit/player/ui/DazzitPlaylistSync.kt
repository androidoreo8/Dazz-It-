package app.dazzit.player.ui

import app.dazzit.player.stream.*
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun DazzitViewModel.setYoutubeMusicAutoSyncPlaylistsImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(youtubeMusicAutoSyncPlaylists = enabled)) }
    viewModelScope.launch { settingsStore.setYoutubeMusicAutoSyncPlaylists(enabled) }
    if (enabled && musicLogin.isSignedIn) {
        syncYoutubeMusicPlaylists(silent = true)
    }
}

internal fun DazzitViewModel.syncYoutubeMusicPlaylistsImpl(silent: Boolean) {
    if (_uiState.value.localOnly) return
    val session = musicLogin.session
    if (session == null || !session.hasValidAuth) {
        if (!silent) setTransientStatus("Sign into YouTube Music first")
        return
    }
    if (_uiState.value.isSyncingYoutubePlaylists) return
    _uiState.update { it.copy(isSyncingYoutubePlaylists = true) }
    onlineScope.launch(Dispatchers.IO) {
        val result = runCatching {
            val imported = app.dazzit.player.stream.YoutubeMusicPlaylistSync.importPlaylists(session)
            withContext(Dispatchers.Main) {
                _uiState.update { it.copy(youtubeMusicPlaylists = imported) }
            }
            mergeImportedPlaylistsIntoLocal(
                imported = imported.map { pl -> Triple("ytm_${pl.id}", pl.name, pl.tracks) },
            )
            val importedTracks = imported.sumOf { it.tracks.size }
            ensureActive()
            val exportReport = if (_uiState.value.settings.youtubeMusicAutoSyncPlaylists) {
                val stateSnap = _uiState.value
                val lookup = buildAllTracksLookup(stateSnap)
                app.dazzit.player.stream.YoutubeMusicPlaylistSync.exportPlaylists(
                    session = session,
                    playlists = stateSnap.customPlaylists,
                    trackLookup = lookup,
                )
            } else {
                null
            }
            buildString {
                append("Imported ${imported.size} YTM playlist(s) ($importedTracks tracks)")
                if (exportReport != null && exportReport.exportedTracks > 0) {
                    append(" · Exported ${exportReport.exportedTracks}")
                }
            }
        }
        withContext(Dispatchers.Main) {
            result.onSuccess { summary ->
                _uiState.update {
                    it.copy(
                        isSyncingYoutubePlaylists = false,
                        lastYoutubeSyncSummary = summary,
                        statusEvent = if (!silent) StatusEvent(summary) else it.statusEvent,
                    )
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) {
                    _uiState.update { it.copy(isSyncingYoutubePlaylists = false) }
                    throw err
                }
                val msg = if (err.isTerminalProviderRefusal()) "YouTube declined the request."
                    else "YouTube Music sync failed. Check your playlists."
                _uiState.update {
                    it.copy(
                        isSyncingYoutubePlaylists = false,
                        lastYoutubeSyncSummary = msg,
                        statusEvent = if (!silent) StatusEvent(msg) else it.statusEvent,
                    )
                }
            }
        }
    }
}

internal fun DazzitViewModel.exportPlaylistsToYoutubeMusicImpl(silent: Boolean) {
    if (_uiState.value.localOnly) return
    val session = musicLogin.session
    if (session == null || !session.hasValidAuth) {
        if (!silent) setTransientStatus("Sign into YouTube Music first")
        return
    }
    if (_uiState.value.isSyncingYoutubePlaylists) return
    _uiState.update { it.copy(isSyncingYoutubePlaylists = true) }
    onlineScope.launch(Dispatchers.IO) {
        val stateSnap = _uiState.value
        val lookup = buildAllTracksLookup(stateSnap)
        val result = runCatching {
            app.dazzit.player.stream.YoutubeMusicPlaylistSync.exportPlaylists(
                session = session,
                playlists = stateSnap.customPlaylists,
                trackLookup = lookup,
            )
        }
        withContext(Dispatchers.Main) {
            result.onSuccess { report ->
                _uiState.update {
                    it.copy(
                        isSyncingYoutubePlaylists = false,
                        lastYoutubeSyncSummary = report.summary,
                        statusEvent = if (!silent) StatusEvent(report.summary) else it.statusEvent,
                    )
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) {
                    _uiState.update { it.copy(isSyncingYoutubePlaylists = false) }
                    throw err
                }
                val msg = if (err.isTerminalProviderRefusal()) "YouTube declined the request."
                    else "YouTube Music export failed. Check your playlists."
                _uiState.update {
                    it.copy(
                        isSyncingYoutubePlaylists = false,
                        lastYoutubeSyncSummary = msg,
                        statusEvent = if (!silent) StatusEvent(msg) else it.statusEvent,
                    )
                }
            }
        }
    }
}

internal fun DazzitViewModel.exportPlaylistsToSpotifyImpl(silent: Boolean) {
    if (_uiState.value.localOnly) return
    if (!_uiState.value.settings.spotifyUnofficialEnabled) {
        if (!silent) setTransientStatus("Spotify integration is off")
        return
    }
    if (!spotify.isSignedIn) {
        if (!silent) setTransientStatus("Connect Spotify first")
        return
    }
    val stateSnap = _uiState.value
    val lookup = buildAllTracksLookup(stateSnap)
    spotify.exportLocalPlaylists(
        playlistsToExport = stateSnap.customPlaylists,
        trackLookup = lookup,
    ) { report ->
        _uiState.update {
            it.copy(
                lastSpotifySyncSummary = report.summary,
                statusEvent = if (!silent) StatusEvent(report.summary) else it.statusEvent,
            )
        }
    }
}

internal fun DazzitViewModel.mergeImportedPlaylistsIntoLocal(
    imported: List<Triple<String, String, List<LibraryTrack>>>,
) = playlists.mergeImportedPlaylistsIntoLocal(imported)
