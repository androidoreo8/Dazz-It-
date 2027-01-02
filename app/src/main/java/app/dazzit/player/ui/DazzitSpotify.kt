package app.dazzit.player.ui

import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.AnimatedArtworkResolver
import app.dazzit.player.hardware.ArtworkClip
import app.dazzit.player.hardware.ArtworkPlayback
import app.dazzit.player.hardware.ArtworkVideo
import app.dazzit.player.hardware.ClipFailure
import app.dazzit.player.hardware.ClipSource
import app.dazzit.player.hardware.ClipStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DazzitViewModel.resolveSpotifyCanvasForTrack(
    track: LibraryTrack?,
    explicitSpotifyTrackId: String? = null,
) {
    resolveCanvas(track, explicitSpotifyTrackId)
    resolveArtworkVideo(track, explicitSpotifyTrackId)
}

// Suspend inside the current fallback step. A paused player has neither failed
// that step nor lost network consent, and existing clips keep their identity.
internal suspend fun StateFlow<DazzitUiState>.awaitArtworkPlayback(trackId: String): Boolean {
    while (true) {
        kotlin.coroutines.coroutineContext.ensureActive()
        val live = value
        if (live.activeTrack?.id != trackId || live.localOnly) return false
        if (live.isPlaying) return true
        first { it.isPlaying || it.activeTrack?.id != trackId || it.localOnly }
    }
}

private fun DazzitViewModel.mayDownloadArtworkVideo(): Boolean =
    artworkHosts.value.isNotEmpty() && !_uiState.value.settings.deepPerformanceMode &&
        app.dazzit.player.core.AppPowerPolicy.isUiActivelyVisible() && videoNetworkAllowed()

private fun DazzitViewModel.videoNetworkAllowed(): Boolean {
    val state = _uiState.value
    val settings = state.settings
    return !state.localOnly && settings.trackArtworkVideoEnabled && app.dazzit.player.hardware.videoAllowed(
        ArtworkVideo.network(getApplication()),
        onMobile = settings.artworkVideoOnMobileData,
        onMeteredWifi = settings.artworkVideoOnMeteredWifi,
    )
}

/** Puts a silent clip in place of the cover, when the switch and the connection both allow it. */
internal fun DazzitViewModel.resolveArtworkVideo(track: LibraryTrack?, explicitSpotifyTrackId: String? = null) {
    artworkVideoJob?.cancel()
    _uiState.update { it.copy(artworkVideo = null) }
    if (musicVideoSession?.trackId != track?.id) musicVideoSession = null
    if (track == null || track.isReferenceTone || !_uiState.value.settings.trackArtworkVideoEnabled) return
    val session = musicVideoSession ?: app.dazzit.player.stream.MusicVideoSession(track.id, allowed = {
        _uiState.value.activeTrack?.id == track.id && mayDownloadArtworkVideo()
    }).also { musicVideoSession = it }
    val canvas = spotifyCanvasJob
    val awaitProbe: suspend () -> Boolean = {
        _uiState.awaitArtworkPlayback(track.id) && mayDownloadArtworkVideo()
    }
    val context = getApplication<android.app.Application>()
    val playback = ArtworkPlayback(track.id, _uiState.value.settings.preferMusicVideo)
    val scope = if (_uiState.value.localOnly) viewModelScope else onlineScope
    var previous: String? = null
    var reported = false
    artworkVideoJob = scope.launchVisible {
        // A normal selection starts resolution just before it publishes activeTrack.
        kotlinx.coroutines.yield()
        artworkHosts.map { it.isNotEmpty() }.distinctUntilChanged().collectLatest { visible ->
            if (!visible) return@collectLatest
            while (_uiState.value.activeTrack?.id == track.id && _uiState.value.settings.trackArtworkVideoEnabled) {
                val attempt = withContext(Dispatchers.IO) {
                    app.dazzit.player.net.withCancellableHttp {
                        playback.next { step ->
                            try {
                                when {
                                    step == ClipStep.LOCAL -> {
                                        AnimatedArtworkResolver.getLocalCanvasUri(context, track.id)
                                            ?.takeIf { it.scheme == "content" || it.scheme == "file" }
                                            ?.let { ArtworkClip(ClipSource.LOCAL, it.toString()) }
                                    }
                                    track.needsTagFix && track.videoId == null -> null
                                    step == ClipStep.FULL -> {
                                        val duration = _uiState.value.durationMs.takeIf { it > 0 } ?: track.durationMs
                                        session.resolve(track.copy(durationMs = duration), awaitProbe)
                                            ?.let { ArtworkClip(ClipSource.STREAM, "", picture = it) }
                                    }
                                    step == ClipStep.PREVIEW -> ArtworkVideo.alternatePreview(
                                        context, track, awaitProbe, ::mayDownloadArtworkVideo,
                                    ) { _uiState.value.isPlaying }
                                    else -> ArtworkVideo.find(context, track, awaitProbe, ::mayDownloadArtworkVideo,
                                        isPlaying = { _uiState.value.isPlaying }) {
                                        canvas?.join()
                                        _uiState.value.activeSpotifyCanvasUrl ?: artworkCanvas(track, explicitSpotifyTrackId, awaitProbe)
                                    }
                                }
                            } catch (_: Exception) {
                                kotlin.coroutines.coroutineContext.ensureActive()
                                null
                            }
                        }
                    }
                }
                kotlin.coroutines.coroutineContext.ensureActive()
                if (_uiState.value.activeTrack?.id != track.id) return@collectLatest
                val source = attempt?.clip?.source?.name ?: "COVER"
                if (previous != null) appendProbeLog("Artwork, $previous → $source")
                else if (!reported) appendProbeLog("Artwork, $source")
                reported = true
                previous = null
                if (attempt == null) return@collectLatest
                val remote = attempt.clip.picture != null
                val reason = coroutineScope {
                    val watcher = if (remote) launch(Dispatchers.IO) {
                        ArtworkVideo.untilBlocked(context, ::videoNetworkAllowed)
                        attempt.fail(ClipFailure.BLOCKED)
                    } else null
                    try {
                        if (remote && !withContext(Dispatchers.IO) { videoNetworkAllowed() }) attempt.fail(ClipFailure.BLOCKED)
                        if (!attempt.failure.isCompleted) {
                            _uiState.update {
                                if (it.activeTrack?.id == track.id && it.settings.trackArtworkVideoEnabled)
                                    it.copy(artworkVideo = attempt) else it
                            }
                        }
                        attempt.failure.await()
                    } finally {
                        watcher?.cancel()
                        _uiState.update { if (it.artworkVideo === attempt) it.copy(artworkVideo = null) else it }
                    }
                }
                kotlin.coroutines.coroutineContext.ensureActive()
                if (!playback.retire(attempt, reason)) return@collectLatest
                if (reason != ClipFailure.BLOCKED) attempt.clip.picture?.finish()
                previous = "$source, ${reason.name}"
                if (reason == ClipFailure.MALFORMED && attempt.clip.cachedAt != null) {
                    runCatching { ArtworkVideo.discardMalformed(context, track, attempt.clip) }
                    kotlin.coroutines.coroutineContext.ensureActive()
                }
            }
        }
    }
}

// Artwork-only Canvas lookup waits until the deck is visible and a clip is
// actually needed. Independent Home and poster requests retain their own switches.
private suspend fun DazzitViewModel.artworkCanvas(
    track: LibraryTrack, explicitId: String?, awaitProbe: suspend () -> Boolean,
): String? {
    if (!_uiState.value.settings.spotifyUnofficialEnabled || !awaitProbe() || !spotify.isSignedIn) return null
    return spotify.resolveCanvasUrlForTrack(
        title = track.title, artist = track.artist,
        spotifyTrackId = explicitId ?: track.id.takeIf { it.startsWith("spotify:") }?.removePrefix("spotify:"),
        awaitProbe = awaitProbe,
    )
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
    val anyCanvasEnabled = settings.canvasOnHomeHero || (!settings.trackArtworkVideoEnabled &&
        (settings.spotifyCanvasEnabled || settings.canvasOnNowPlayingPoster))
    if (track == null || track.isReferenceTone || !spotify.isSignedIn || !anyCanvasEnabled) {
        if (_uiState.value.activeSpotifyCanvasUrl != null) {
            _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
        }
        return
    }
    val derivedSpotifyId = explicitSpotifyTrackId
        ?: track.id.takeIf { it.startsWith("spotify:") }?.removePrefix("spotify:")
    if (derivedSpotifyId == null && !settings.spotifyCanvasMatchAllTracks) {
        if (_uiState.value.activeSpotifyCanvasUrl != null) {
            _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
        }
        return
    }
    _uiState.update { it.copy(activeSpotifyCanvasUrl = null) }
    val trackIdSnapshot = track.id
    spotifyCanvasJob = onlineScope.launchVisible {
        // Selection publishes activeTrack immediately after scheduling resolution.
        kotlinx.coroutines.yield()
        val url = spotify.resolveCanvasUrlForTrack(
            title = track.title,
            artist = track.artist,
            spotifyTrackId = derivedSpotifyId,
            awaitProbe = {
                if (!_uiState.awaitArtworkPlayback(trackIdSnapshot)) false else {
                    val now = _uiState.value.settings
                    now.spotifyUnofficialEnabled &&
                        (now.canvasOnHomeHero || (!now.trackArtworkVideoEnabled &&
                            (now.spotifyCanvasEnabled || now.canvasOnNowPlayingPoster))) &&
                        (derivedSpotifyId != null || now.spotifyCanvasMatchAllTracks)
                }
            },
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
        setTransientStatus("Spotify connected, syncing playlists…")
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
            statusEvent = statusMessage("Spotify disconnected"),
        )
    }
}

internal fun DazzitViewModel.clearSpotifyCanvasCacheImpl() {
    spotify.clearCanvasCache()
    _uiState.update {
        it.copy(
            activeSpotifyCanvasUrl = null,
            statusEvent = statusMessage("Spotify Canvas cache cleared"),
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
