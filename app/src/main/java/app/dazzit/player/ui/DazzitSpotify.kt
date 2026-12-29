package app.dazzit.player.ui

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DazzitViewModel.resolveSpotifyCanvasForTrack(
    track: LibraryTrack?,
    explicitSpotifyTrackId: String? = null,
) {
    resolveCanvas(track, explicitSpotifyTrackId)
    resolveArtworkVideo(track)
}

private fun DazzitViewModel.mayDownloadArtworkVideo(): Boolean {
    val settings = _uiState.value.settings
    return !_uiState.value.localOnly && settings.trackArtworkVideoEnabled && app.dazzit.player.hardware.videoAllowed(
        app.dazzit.player.hardware.ArtworkVideo.network(getApplication()),
        onMobile = settings.artworkVideoOnMobileData,
        onMeteredWifi = settings.artworkVideoOnMeteredWifi,
    )
}

/** Puts a silent clip in place of the cover, when the switch and the connection both allow it. */
internal fun DazzitViewModel.resolveArtworkVideo(track: LibraryTrack?) {
    artworkVideoJob?.cancel()
    _uiState.update { if (it.artworkVideoUrl == null) it else it.copy(artworkVideoUrl = null) }
    if (track == null || track.isReferenceTone || track.needsTagFix || _uiState.value.localOnly ||
        !_uiState.value.settings.trackArtworkVideoEnabled) return
    val canvas = spotifyCanvasJob
    artworkVideoJob = onlineScope.launchVisible {
        canvas?.join()
        val url = app.dazzit.player.hardware.ArtworkVideo.find(
            context = getApplication(),
            track = track,
            canvasUrl = _uiState.value.activeSpotifyCanvasUrl,
            mayDownload = ::mayDownloadArtworkVideo,
        )
        ensureActive()
        _uiState.update {
            if (it.localOnly || it.activeTrack?.id != track.id || !it.settings.trackArtworkVideoEnabled) it
            else it.copy(artworkVideoUrl = url)
        }
        if (url?.startsWith("http") != true) return@launchVisible
        // This one streams while it loops, so it ends when the connection changes to one you switched off.
        app.dazzit.player.hardware.ArtworkVideo.untilBlocked(getApplication(), ::mayDownloadArtworkVideo)
        _uiState.update { if (it.artworkVideoUrl == url) it.copy(artworkVideoUrl = null) else it }
    }
}

private fun DazzitViewModel.resolveCanvas(track: LibraryTrack?, explicitSpotifyTrackId: String?) {
    spotifyCanvasJob?.cancel()
    val settings = _uiState.value.settings
    if (_uiState.value.localOnly || !settings.spotifyUnofficialEnabled) {
        if (_uiState.value.activeSpotifyCanvasUrl != null) {
            _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
        }
        return
    }
    val anyCanvasEnabled = settings.spotifyCanvasEnabled ||
        settings.canvasOnNowPlayingPoster ||
        settings.canvasOnHomeHero ||
        mayDownloadArtworkVideo()
    if (track == null || track.isReferenceTone || !spotify.isSignedIn || !anyCanvasEnabled) {
        if (_uiState.value.activeSpotifyCanvasUrl != null) {
            _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
        }
        return
    }
    val derivedSpotifyId = explicitSpotifyTrackId
        ?: track.id.takeIf { it.startsWith("spotify:") }?.removePrefix("spotify:")
    if (derivedSpotifyId == null && !settings.spotifyCanvasMatchAllTracks && !settings.trackArtworkVideoEnabled) {
        if (_uiState.value.activeSpotifyCanvasUrl != null) {
            _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
        }
        return
    }
    _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
    val trackIdSnapshot = track.id
    spotifyCanvasJob = onlineScope.launchVisible {
        val url = spotify.resolveCanvasUrlForTrack(
            title = track.title,
            artist = track.artist,
            spotifyTrackId = derivedSpotifyId,
        )
        ensureActive()
        if (!_uiState.value.localOnly && _uiState.value.activeTrack?.id == trackIdSnapshot) {
            _uiState.update { it.copy(activeSpotifyCanvasUrl = url) }
        }
    }
}

internal fun DazzitViewModel.completeSpotifySignInImpl(
    rawCookieOrSpDc: String,
    accessToken: String?,
    clientId: String?,
    expiresAtMs: Long,
): Boolean {
    if (_uiState.value.localOnly) return false
    if (!_uiState.value.settings.spotifyUnofficialEnabled) {
        setTransientStatus("Enable Spotify (Unofficial, may break) in Settings first")
        return false
    }
    val ok = spotify.completeCookieSignIn(
        rawCookieOrSpDc = rawCookieOrSpDc,
        capturedAccessToken = accessToken,
        capturedClientId = clientId,
        capturedExpiresAtMs = expiresAtMs,
    )
    if (ok) {
        setTransientStatus("Spotify connected · syncing playlists…")
        syncSpotifyAccount(silent = false)
        resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
    }
    return ok
}

internal fun DazzitViewModel.refreshSpotifyAccount(silent: Boolean, exportAfterImport: Boolean) {
    if (_uiState.value.localOnly) return
    if (!_uiState.value.settings.spotifyUnofficialEnabled) {
        if (!silent) setTransientStatus("Spotify integration is off")
        return
    }
    if (!spotify.isSignedIn) {
        if (!silent) setTransientStatus("Connect Spotify first")
        return
    }
    spotify.syncAccountAndPlaylists { synced ->
        mergeImportedPlaylistsIntoLocal(
            imported = synced.map { pl ->
                Triple(
                    "spotify_${pl.id}",
                    pl.name,
                    pl.tracks.map { it.toLibraryTrack() },
                )
            },
        )
        val trackCount = synced.sumOf { it.tracks.size }
        val summary = "Imported ${synced.size} Spotify playlist(s) ($trackCount tracks)"
        _uiState.update {
            it.copy(
                spotifyPlaylists = synced,
                lastSpotifySyncSummary = summary,
            )
        }
        if (!silent) {
            setTransientStatus(summary)
        }
        if (_uiState.value.activeSpotifyCanvasUrl == null) {
            resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
        }
        if (exportAfterImport && _uiState.value.settings.spotifyAutoSyncPlaylists) {
            exportPlaylistsToSpotify(silent = true)
        }
    }
}

internal fun DazzitViewModel.signOutSpotifyImpl() {
    spotifyCanvasJob?.cancel()
    spotify.signOut(clearWebViewCookies = true)
    _uiState.update {
        it.copy(
            spotifyPlaylists = emptyList(),
            activeSpotifyCanvasUrl = null,
            transientStatus = "Spotify disconnected",
        )
    }
}

internal fun DazzitViewModel.clearSpotifyCanvasCacheImpl() {
    spotify.clearCanvasCache()
    _uiState.update {
        it.copy(
            activeSpotifyCanvasUrl = null,
            transientStatus = "Spotify Canvas cache cleared",
        )
    }
}

internal fun DazzitViewModel.setSpotifyCanvasEnabledImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(spotifyCanvasEnabled = enabled)) }
    viewModelScope.launch { settingsStore.setSpotifyCanvasEnabled(enabled) }
    if (enabled) {
        resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
    } else {
        spotifyCanvasJob?.cancel()
        _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
    }
}

internal fun DazzitViewModel.setSpotifyCanvasMatchAllTracksImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(spotifyCanvasMatchAllTracks = enabled)) }
    viewModelScope.launch { settingsStore.setSpotifyCanvasMatchAllTracks(enabled) }
    resolveSpotifyCanvasForTrack(_uiState.value.activeTrack)
}

internal fun DazzitViewModel.setSpotifyCanvasOpacityImpl(opacity: Float) {
    val clamped = opacity.coerceIn(0.10f, 0.90f)
    _uiState.update { it.copy(settings = it.settings.copy(spotifyCanvasOpacity = clamped)) }
    viewModelScope.launch { settingsStore.setSpotifyCanvasOpacity(clamped) }
}

internal fun DazzitViewModel.setSpotifyAutoSyncPlaylistsImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(spotifyAutoSyncPlaylists = enabled)) }
    viewModelScope.launch { settingsStore.setSpotifyAutoSyncPlaylists(enabled) }
}
