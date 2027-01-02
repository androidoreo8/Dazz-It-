package app.dazzit.player.ui

import app.dazzit.player.stream.ReadAhead
import app.dazzit.player.stream.StreamDeck
import app.dazzit.player.stream.StreamPreloads
import app.dazzit.player.stream.playbackFailureMessage
import app.dazzit.player.stream.PlaybackAuthOutcome
import app.dazzit.player.stream.streamCueDue
import app.dazzit.player.stream.isTerminalProviderRefusal
import app.dazzit.player.stream.StreamAttempt
import app.dazzit.player.stream.playbackRefusalMessage
import app.dazzit.player.stream.dacit.CMD_NEXT
import app.dazzit.player.stream.dacit.CMD_PAUSE
import app.dazzit.player.stream.dacit.CMD_PLAY
import app.dazzit.player.stream.dacit.CMD_PREV
import app.dazzit.player.core.AppPowerPolicy
import android.app.Application
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.smart.SmartAudioEngine
import android.content.Intent
import app.dazzit.player.integrations.ScrobbleConfig
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.MAX_WAVE_STRENGTH
import app.dazzit.player.data.MIN_WAVE_STRENGTH
import app.dazzit.player.data.UserSettings
import app.dazzit.player.stream.server.ServerKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun roomResumeDeckLoad(
    track: LibraryTrack,
    room: app.dazzit.player.integrations.widdit.WidditRoom?,
    fallbackPositionMs: Long,
    nowEpochMs: Long = System.currentTimeMillis(),
): DeckLoad {
    val livePositionMs = room?.let {
        app.dazzit.player.integrations.widdit.WidditProtocol.computeExpectedPositionMs(
            it.positionMs, it.playbackEpochMs, it.playing, it.trackDurationMs, nowEpochMs,
        )
    } ?: fallbackPositionMs
    return DeckLoad(track, true, startPositionMs = livePositionMs, roomSync = true)
}

internal fun DazzitViewModel.pauseLocallyForFocus() {
    val state = _uiState.value
    if (state.widditPlayback.onlineGuest) state.activeTrack?.let { pauseMain(it, state) }
    else if (state.widditPlayback == WidditPlayback.OFFLINE_GUEST) stopDacIt()
    else togglePlayPause()
}

internal fun DazzitViewModel.pauseMain(track: LibraryTrack, state: DazzitUiState) {
    transportRevision++
    val positionMs = state.positionMs
    cancelMechanicalGate()
    if (track.id.startsWith("peer:")) {
        pcmReceiverOutput.pause()
        val pausedState = PlaybackState.Paused(positionMs)
        corePlayer.updatePlaybackState(pausedState)
        _uiState.update {
            it.copy(
                isPlaying = false,
                playbackState = pausedState,
            )
        }
        discordClient.onPlaybackChanged(track, playing = false, posMs = positionMs, durMs = state.durationMs)
        syncMediaSession(force = true)
        return
    }
    listening.flush()
    localEngine.pause()
    smartDjVoice.stopSpeaking()
    localEngine.setDuckGain(1.0f)
    val pausedState = PlaybackState.Paused(positionMs)
    corePlayer.updatePlaybackState(pausedState)
    _uiState.update {
        it.copy(
            isPlaying = false,
            playbackState = PlaybackState.Paused(it.positionMs),
        )
    }
    discordClient.onPlaybackChanged(track, playing = false, posMs = positionMs, durMs = state.durationMs)
    syncMediaSession(force = true)
    persistPlaybackCheckpoint(force = true)
}

internal fun DazzitViewModel.togglePlayPauseImpl(bypassMechanicalGate: Boolean, fromRoom: Boolean = false) {
    if (!fromRoom && _uiState.value.transportLocked) return
    transportRevision++
    if (bufferingAdvance) return stopAndReset()
    pendingDeckLoad?.let { it.resume = !it.resume; return }
    if (dacItRx.get() != null) return controlDacIt(if (_uiState.value.isPlaying) CMD_PAUSE else CMD_PLAY)
    if (outgoing.get() != null) return toggleSenderPause()
    if (castActive && _uiState.value.activeTrack != null) return cast.togglePlayPause()
    if (!_uiState.value.isPlaying && restoreFromRecapForExplicitPlay()) return
    // Playing needs the settings (output, accounts). Keep the press until they are read.
    if (!settingsReady && !_uiState.value.isPlaying &&
        (restoredCheckpointPendingStartMs != null ||
            _uiState.value.activeTrack == null && settingsStore.readPlaybackCheckpointSync() != null)
    ) {
        startupPlayWish.keep(transportRevision, bypassMechanicalGate)
        return
    }
    streamJob?.cancel()
    val state = _uiState.value
    val track = state.activeTrack
    if (track == null) {
        state.queue.firstOrNull { state.allowsPlayback(it) }?.let {
            selectTrackAndPlay(it, bypassMechanicalGate = bypassMechanicalGate)
        }
        return
    }
    if (state.isPlaying) {
        if (state.widditPlayback.onlineGuest) widditPersonalQueue?.markTouched()
        pauseMain(track, state)
        if (!fromRoom) publishGuestCommand()
        return
    }

    if (state.isMechanicalGatePending && !bypassMechanicalGate) {
        cancelMechanicalGate()
        return
    }

    if (deckCanAnimate(state.settings.playerUiStyle, bypassMechanicalGate, track.isReferenceTone)) {
        val gateToken = nextMechanicalGateToken++
        _uiState.update {
            it.copy(
                mechanicalGateToken = gateToken,
                mechanicalGateKind = MechanicalGateKind.RESUME,
                isMechanicalGatePending = true,
            )
        }
        if (!isPlayerScreenExpanded) {
            scheduleMiniplayerMechanicalGate(
                token = gateToken,
                style = state.settings.playerUiStyle,
                animationsEnabled = state.settings.animationsEnabled,
            )
        }
        return
    }

    cancelMechanicalGate()
    if (track.id.startsWith("peer:")) {
        if (!pcmReceiverOutput.resume()) return
        val resumedState = PlaybackState.Playing(state.positionMs, state.durationMs)
        corePlayer.updatePlaybackState(resumedState)
        _uiState.update {
            it.copy(
                isPlaying = true,
                playbackState = resumedState,
            )
        }
        discordClient.onPlaybackChanged(track, playing = true, posMs = state.positionMs, durMs = state.durationMs)
        syncMediaSession(force = true)
        return
    }

    if (state.playbackState is PlaybackState.Paused && !track.isReferenceTone &&
        restoredCheckpointPendingStartMs == null && localEngine.tryResume(track.id)
    ) {
        if (state.widditPlayback.onlineGuest) widditPersonalQueue?.markTouched()
        val resumedState = PlaybackState.Playing(state.positionMs, state.durationMs)
        corePlayer.updatePlaybackState(resumedState)
        _uiState.update {
            it.copy(
                isPlaying = true,
                playbackState = PlaybackState.Playing(it.positionMs, it.durationMs),
            )
        }
        discordClient.onPlaybackChanged(track, playing = true, posMs = state.positionMs, durMs = state.durationMs)
        syncMediaSession(force = true)
        if (!fromRoom) publishGuestCommand()
    } else {
        if (state.playbackState is PlaybackState.Paused && !track.isReferenceTone) {
            restoredCheckpointPendingStartMs = restoredCheckpointPendingStartMs ?: state.positionMs
        }
        if (fromRoom) {
            if (state.widditPlayback.onlineGuest) widditPersonalQueue?.markTouched()
            choose(track, history = false, switching = false, bypassMechanicalGate = true,
                deckLoad = roomResumeDeckLoad(track, widditController.state.value.room, state.positionMs))
        }
        else selectTrackAndPlay(track, recordInHistory = false, bypassMechanicalGate = bypassMechanicalGate)
    }
}

internal fun DazzitViewModel.skipNextImpl(
    bypassMechanicalGate: Boolean,
    steps: Int = 1,
    deckResume: Boolean? = null,
) {
    if (_uiState.value.transportLocked) return
    transportRevision++
    // A deck already shows the loading song, so a skip counts from it. Cancelling first would hide it.
    if (pendingDeckLoad == null) waitingAdvance?.cancel()
    unreadable.reset()
    if (dacItRx.get() != null) return repeat(steps) { controlDacIt(CMD_NEXT) }
    val state = _uiState.value
    // Live skip learning: if skipped early in a non-reference track, penalize similar acoustic profiles
    val active = state.activeTrack
    if (active != null && state.durationMs > 25_000L && state.positionMs in 1_000L..18_000L) {
        smartMemory = smartMemory.recordEarlySkip(active, SmartAudioEngine.profileOf(active))
    }

    if (active != null && state.isPlaying && !state.isMechanicalGatePending && !castActive &&
        !state.settings.playerUiStyle.isMechanicalGateStyle && state.automixStatus.enabled &&
        canSkip(1) && !bypassMechanicalGate
    ) {
        val next = gaplessBridge.peekNextCandidate(active.id)
        // The peek is the automatic choice, on Repeat One a preload of this same song.
        // A manual skip must use the manual decision in advancePlayback, never that preload.
        if (next != null && next.trackId != active.id && localEngine.requestManualMix(active.id, next.trackId)) return
    }
    advancePlayback(manual = true, bypassMechanicalGate = bypassMechanicalGate, steps = steps, deckResume = deckResume)
}

internal fun DazzitViewModel.skipPreviousImpl(
    bypassMechanicalGate: Boolean,
    steps: Int = 1,
    deckResume: Boolean? = null,
) {
    if (_uiState.value.transportLocked) return
    transportRevision++
    if (pendingDeckLoad == null) waitingAdvance?.cancel()
    if (dacItRx.get() != null) return repeat(steps) { controlDacIt(CMD_PREV) }
    val state = _uiState.value
    val loading = pendingDeckLoad
    val undoNext = loading?.forward == true && streamJob?.isActive == true && state.activeTrack != null
    val restart = loading == null && state.positionMs > 3000L
    val remaining = if (restart) steps - 1 else steps
    val target = previousDestination(state, loading?.track ?: state.activeTrack, remaining, playHistory, smartMemory,
        undoNext = undoNext)
    if (undoNext && remaining == 1) {
        streamJob?.cancel()
        deckLoad = null
        setTransientStatus(null)
        if (deckResume == null && !state.isPlaying) togglePlayPause(bypassMechanicalGate)
        return
    }
    if (target != null) {
        emitTrackTransition(direction = -1, reason = TrackTransitionReason.MANUAL_SKIP)
        unreadable.reset()
        choose(target, history = false, switching = false, bypassMechanicalGate = bypassMechanicalGate,
            deckLoad = deckResume?.let { DeckLoad(target, it, forward = false) })
    } else if (restart || state.localOnly || state.activeTrack?.videoId == null || state.streaming.mixed) {
        seekTo(0L)
    }
}

internal fun DazzitViewModel.handleDiscordOAuthRedirectImpl(uri: android.net.Uri?) {
    if (_uiState.value.localOnly) return
    if (uri == null) return
    val scheme = uri.scheme ?: return
    if (!scheme.startsWith("discord-")) return
    val code = uri.getQueryParameter("code")
    val err = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
    val stateOk = app.dazzit.player.integrations.DiscordPresenceConfig.consumeOAuthState(
        uri.getQueryParameter("state"),
    )
    app.dazzit.player.hardware.PlaybackDiagnosticsLog.record(
        "DISCORD_OAUTH",
        "callback hasCode=${!code.isNullOrBlank()} hasError=${!err.isNullOrBlank()} stateOk=$stateOk",
    )
    if (!stateOk) {
        app.dazzit.player.integrations.DiscordPresenceConfig.clearPkceVerifier()
        android.widget.Toast.makeText(
            getApplication(),
            "Discord sign-in: Session check failed. Please try again.",
            android.widget.Toast.LENGTH_LONG,
        ).show()
        return
    }
    if (code.isNullOrBlank()) {
        val message = err ?: "No code returned"
        android.widget.Toast.makeText(getApplication(), "Discord sign-in: $message", android.widget.Toast.LENGTH_LONG).show()
        return
    }
    android.widget.Toast.makeText(getApplication(), "Completing Discord sign-in…", android.widget.Toast.LENGTH_SHORT).show()
    discordClient.exchangeOAuthCode(code)
}

internal fun DazzitViewModel.updateDiscordConfig(settings: UserSettings) {
    if (!discordDelegate.isInitialized()) return
    val saved = settings.discordPresenceConfig
    val config = if (settings.homeFeedMode == HomeFeedMode.LOCAL) saved.copy(enabled = false) else saved
    if (config == appliedDiscordConfig) return
    runCatching {
        discordClient.updateConfig(config)
        appliedDiscordConfig = config
    }
}

internal fun DazzitViewModel.applyFeedSettings(settings: UserSettings) {
    val before = _uiState.value.settings
    val wasLocal = _uiState.value.localOnly
    val local = settings.homeFeedMode == HomeFeedMode.LOCAL
    _uiState.update {
        if (local && it.activeDownloadLabel != null) {
            it.copy(settings = settings, activeDownloadLabel = null, statusEvent = statusMessage("Stopped downloads in Local mode"))
        } else it.copy(settings = settings)
    }
    onlineScope.setEnabled(!local)
    youtubeLikeSync.setOnline(!local)
    // Restoring settings can change the source or withdraw permission during a song.
    if ((!local || wasLocal) && (wasLocal != local || before.trackArtworkVideoEnabled != settings.trackArtworkVideoEnabled ||
            before.preferMusicVideo != settings.preferMusicVideo ||
            before.artworkVideoOnMobileData != settings.artworkVideoOnMobileData ||
            before.artworkVideoOnMeteredWifi != settings.artworkVideoOnMeteredWifi)
    ) resolveArtworkVideo(_uiState.value.activeTrack)
    app.dazzit.player.hardware.JapaneseDictionary.setOnline(!local)
    app.dazzit.player.data.VocalStemPackStore.setOnline(!local)
    app.dazzit.player.core.stems.StemPacks.setOnline(!local)
    if (scrobbleDelegate.isInitialized()) {
        runCatching { scrobbleManager.updateConfig(if (local) ScrobbleConfig() else settings.scrobbleConfig) }
    }
    updateDiscordConfig(settings)
    if (!local) {
        if (wasLocal && settingsReady && settings.spotifyUnofficialEnabled) {
            spotify.hydrateIfEnabled()
            _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
        }
        return
    }
    if (wasLocal) return
    resetWidditMatch()
    linkImport.reset()
    if (castDelegate.isInitialized()) cast.enterLocalMode()
    matchTarget.value = null
    spotifyTarget.value = null
    spotify.onDisabled()
    clearExploreSearch()
    tagEditor.stopSearch()
    if (_uiState.value.batchEnrichProgress?.isRunning == true) cancelBatchEnrich()
    lyricsJob?.cancel()
    mixClaims.revoke()
    cancelStreamDeck()
    streamJob?.cancel()
    playHistory.removeAll { !it.canPlayOffline() }
    val active = _uiState.value.activeTrack
    if (songReader != null || (active != null && !active.canPlayOffline())) {
        stopAndReset()
        restoredCheckpointPendingStartMs = null
        _uiState.update { it.copy(activeTrack = null, durationMs = 0L, isMiniplayerVisible = false) }
    }
    _uiState.update { state ->
        state.copy(
            activeSpotifyCanvasUrl = null,
            artworkVideo = null,
            isSyncingYoutubePlaylists = false,
            isScanningConflicts = false,
            isLoadingLyrics = false,
            upNextQueue = state.playableTracks(state.upNextQueue),
            smartDjUpcoming = state.playableTracks(state.smartDjUpcoming),
        )
    }
    _uiState.value.activeTrack?.takeUnless { it.isReferenceTone }?.let { resolveLyricsForTrack(it) }
    resolveArtworkVideo(_uiState.value.activeTrack)
}

internal fun DazzitViewModel.setSpotifyUnofficialEnabledImpl(enabled: Boolean) {
    if (!enabled) {
        spotifyCanvasJob?.cancel()
        spotify.onDisabled()
    }
    _uiState.update {
        it.copy(
            settings = it.settings.copy(spotifyUnofficialEnabled = enabled),
            spotifyPlaylists = if (enabled) it.spotifyPlaylists else emptyList(),
            activeSpotifyCanvasUrl = if (enabled) it.activeSpotifyCanvasUrl else null,
            statusEvent = statusMessage(if (enabled) {
                "Spotify enabled (Unofficial, may break)"
            } else {
                "Spotify disabled"
            }),
        )
    }
    if (enabled) {
        spotify.hydrateIfEnabled()
        _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
    }
    viewModelScope.launch { settingsStore.setSpotifyUnofficialEnabled(enabled) }
}

internal fun DazzitViewModel.setWebModulesEnabledImpl(enabled: Boolean) {
    _uiState.update {
        it.copy(
            settings = it.settings.copy(webModulesEnabled = enabled),
            statusEvent = statusMessage(if (enabled) "Sandboxed Web Modules enabled" else "Web Modules disabled"),
        )
    }
    if (!enabled) _uiState.value.settings.addonSources.sources
        .filter { it.id.startsWith("catalog_") }.forEach { dropCatalog(it.id) }
    viewModelScope.launch { settingsStore.setWebModulesEnabled(enabled) }
}

internal fun DazzitViewModel.saveMusicServerImpl(kind: ServerKind, json: String) {
    if (_uiState.value.localOnly) return
    if (_uiState.value.activeTrack?.id?.startsWith("${kind.prefix}:") == true) stopAndReset()
    saveSignIn {
        when (kind) {
            ServerKind.SUBSONIC -> settingsStore.setSubsonicServersJson(json)
            ServerKind.JELLYFIN -> settingsStore.setJellyfinServersJson(json)
        }
    }
}

internal fun DazzitViewModel.saveNetworkSharesJsonImpl(json: String) {
    saveSignIn { settingsStore.setNetworkSharesJson(json) }
}

internal fun DazzitViewModel.saveSignIn(save: suspend () -> Unit) {
    viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { save() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            setTransientStatus("Couldn't save the sign-in. Try again.")
        }
    }
}

internal fun DazzitViewModel.playNetworkStreamTrackImpl(track: LibraryTrack) {
    if (_uiState.value.localOnly || _uiState.value.selectionLocked) return
    val current = _uiState.value.queue
    val updated = if (current.any { it.id == track.id }) current else (current + track)
    _uiState.update { it.copy(queue = updated, activeTrack = track) }
    selectTrackAndPlay(track)
}

internal fun DazzitViewModel.setSurfaceFinishImpl(finish: app.dazzit.player.data.SurfaceFinish) {
    _uiState.update { it.copy(settings = it.settings.copy(surfaceFinish = finish)) }
    viewModelScope.launch { settingsStore.setSurfaceFinish(finish) }
}

internal fun DazzitViewModel.setWoodSpeciesImpl(species: app.dazzit.player.data.WoodSpecies) {
    _uiState.update { it.copy(settings = it.settings.copy(woodSpecies = species)) }
    viewModelScope.launch { settingsStore.setWoodSpecies(species) }
}

internal fun DazzitViewModel.setWoodGrainImpl(grain: app.dazzit.player.data.WoodGrain) {
    _uiState.update { it.copy(settings = it.settings.copy(woodGrain = grain)) }
    viewModelScope.launch { settingsStore.setWoodGrain(grain) }
}

internal fun DazzitViewModel.setWoodTintImpl(tint: app.dazzit.player.data.WoodTint) {
    _uiState.update { it.copy(settings = it.settings.copy(woodTint = tint)) }
    viewModelScope.launch { settingsStore.setWoodTint(tint) }
}

internal fun DazzitViewModel.setCoverColoursEnabledImpl(enabled: Boolean) {
    viewModelScope.launch { settingsStore.setCoverColoursEnabled(enabled) }
}

internal fun DazzitViewModel.setLiquidGlassEnabledImpl(enabled: Boolean) {
    viewModelScope.launch {
        settingsStore.setLiquidGlassEnabled(enabled)
        _uiState.update {
            it.copy(statusEvent = statusMessage(if (enabled) "Surface effects on" else "Surface effects off"))
        }
    }
}

internal fun DazzitViewModel.setWaveStrengthImpl(value: Float) {
    val clamped = value.coerceIn(MIN_WAVE_STRENGTH, MAX_WAVE_STRENGTH)
    _uiState.update { it.copy(settings = it.settings.copy(waveStrength = clamped)) }
    viewModelScope.launch { settingsStore.setWaveStrength(clamped) }
}

internal fun DazzitViewModel.setWavesFollowMusicImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(wavesFollowMusic = enabled)) }
    viewModelScope.launch { settingsStore.setWavesFollowMusic(enabled) }
}

internal fun DazzitViewModel.setCardTransparencyImpl(value: Float) {
    val clamped = value.coerceIn(0f, app.dazzit.player.ui.hig.MAX_CARD_TRANSPARENCY)
    _uiState.update { it.copy(settings = it.settings.copy(cardTransparency = clamped)) }
    viewModelScope.launch { settingsStore.setCardTransparency(clamped) }
}

internal fun DazzitViewModel.setGlassTransparencyImpl(value: Float) {
    val clamped = value.coerceIn(0.2f, 1.0f)
    _uiState.update { it.copy(settings = it.settings.copy(glassTransparency = clamped)) }
    viewModelScope.launch { settingsStore.setGlassTransparency(clamped) }
}

internal fun DazzitViewModel.setDeepPerformanceModeImpl(enabled: Boolean) {
    viewModelScope.launch {
        settingsStore.setDeepPerformanceMode(enabled)
        _uiState.update {
            it.copy(
                statusEvent = statusMessage(if (enabled) {
                    "Performance Mode on, motion paused"
                } else {
                    "Performance Mode off"
                }),
            )
        }
    }
}

internal fun DazzitViewModel.setSeamlessQualityUpgradeEnabledImpl(enabled: Boolean) {
    val revision = transportRevision
    val track = _uiState.value.activeTrack
    viewModelScope.launch {
        settingsStore.setSeamlessQualityUpgradeEnabled(enabled)
        if (enabled && revision == transportRevision && sameSong(track, _uiState.value.activeTrack)) {
            triggerPidazzIt()
        }
    }
}

internal fun DazzitViewModel.setDirectSourceStreamEnabledImpl(enabled: Boolean) {
    viewModelScope.launch {
        settingsStore.setDirectSourceStreamEnabled(enabled)
    }
}

internal fun DazzitViewModel.triggerPidazzItImpl() {
    val state = _uiState.value
    val active = state.activeTrack ?: run {
        _uiState.update { it.copy(statusEvent = statusMessage("Play a song first to Pidazz It!")) }
        return
    }
    val revision = transportRevision
    qualityUpgradeJob?.cancel()
    qualityUpgradeJob = viewModelScope.launch {
        _uiState.update {
            it.copy(
                qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus(
                    phase = app.dazzit.player.ui.components.QualityUpgradePhase.PIDAZZING,
                    label = "Pidazzing",
                    detail = "Searching local copies",
                ),
            )
        }
        val bestLocal = withContext(Dispatchers.Default) {
            app.dazzit.player.core.QualityUpgradeCoordinator.findHigherQualityLocalCandidates(
                activeTrack = active,
                libraryTracks = state.queue.filter { it.canPlayOffline() && !it.isReferenceTone },
            ).firstOrNull().also { best ->
                if (best?.track == null) qualityUpgradeCache.putMiss(active.id)
                else qualityUpgradeCache.putMatch(
                    sourceKey = active.id, targetId = best.track.id, sourceLabel = best.sourceLabel,
                    isLocal = true, tier = best.tier, sampleOffset = 0L, loudnessGainDb = 0f,
                )
            }
        }
        if (revision != transportRevision || !sameSong(active, _uiState.value.activeTrack)) {
            _uiState.update { it.copy(qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus()) }
            return@launch
        }
        if (bestLocal?.track != null) {
            _uiState.update {
                it.copy(
                    qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus(
                        phase = app.dazzit.player.ui.components.QualityUpgradePhase.UPGRADED,
                        label = bestLocal.tier.label,
                        detail = "Found ${bestLocal.sourceLabel}",
                    ),
                )
            }
            selectTrackAndPlay(bestLocal.track)
        } else {
            val note = "No better local copy found"
            _uiState.update {
                it.copy(
                    qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus(
                        phase = app.dazzit.player.ui.components.QualityUpgradePhase.UNAVAILABLE,
                        label = "No better copy",
                        detail = note,
                    ),
                    statusEvent = statusMessage(note),
                )
            }
        }
        kotlinx.coroutines.delay(4_500L)
        _uiState.update { curr ->
            if (curr.qualityUpgradeStatus.phase != app.dazzit.player.ui.components.QualityUpgradePhase.PIDAZZING) {
                curr.copy(qualityUpgradeStatus = app.dazzit.player.ui.components.QualityUpgradeUiStatus())
            } else curr
        }
    }
}

internal fun DazzitViewModel.setGithubUpdaterRepoSlugImpl(slug: String) {
    viewModelScope.launch { settingsStore.setGithubUpdaterRepoSlug(slug) }
}

internal fun DazzitViewModel.neverRemindUpdateVersionImpl(version: String) {
    viewModelScope.launch { settingsStore.setUpdaterNeverRemindVersion(version) }
}

internal fun DazzitViewModel.snoozeUpdateLaterImpl(hours: Long) {
    viewModelScope.launch {
        settingsStore.setUpdaterSnoozedUntilMs(System.currentTimeMillis() + hours * 3_600_000L)
    }
}

internal fun DazzitViewModel.persistPlaybackCheckpointImpl(force: Boolean) {
    val state = _uiState.value
    if (state.widditPlayback.joined) return
    checkpoints.persist(state, force, android.os.SystemClock.elapsedRealtime())
}

internal fun DazzitViewModel.restoreLastPlaybackCheckpointIfNeeded(offlineOnly: Boolean = false) {
    if (_uiState.value.activeTrack != null) return
    val saved = settingsStore.readPlaybackCheckpointSync() ?: return
    val (restoredTrack, restoredPos) = checkpoints.restore(saved) ?: return
    if (!_uiState.value.allowsPlayback(restoredTrack)) return
    // Before the settings are read, Local mode is unknown, so nothing that needs the network is shown.
    if (offlineOnly && !restoredTrack.canPlayOffline()) return
    restoredCheckpointPendingStartMs = restoredPos
    listening.begin(restoredTrack, restoredPos)
    val pausedState = PlaybackState.Paused(restoredPos)
    corePlayer.updatePlaybackState(pausedState)
    _uiState.update { st ->
        if (st.activeTrack != null) st
        else st.copy(
            activeTrack = restoredTrack,
            positionMs = restoredPos,
            durationMs = restoredTrack.durationMs,
            isPlaying = false,
            playbackState = pausedState,
            isMiniplayerVisible = true,
        )
    }

}

internal fun DazzitViewModel.readerRefusal(
    preloads: StreamPreloads, id: String, source: String = id,
): (Exception) -> Unit = { failure ->
    // Media range requests do not send an account. Never retain credentials in the reader.
    val message = playbackFailureMessage(failure, PlaybackAuthOutcome.GUEST)
    synchronized(this) {
        preloads.refusals[id] = message
        preloads.refusals[source] = message
        if (streamPreloads !== preloads) return@synchronized
        val deck = streamDeck.get() ?: return@synchronized
        if (deck.track.videoId != id || !streamDeck.compareAndSet(deck, null)) return@synchronized
        deck.close()
        mixClaims.discardPending(deck.token)
    }
}

internal fun DazzitViewModel.prefetchUpcomingStreamTrackImpl(
    position: Long, duration: Long, attempt: StreamAttempt = musicLogin.capture(songs),
): Unit = synchronized(this) {
    if (!attempt.current) return@synchronized
    val st = _uiState.value
    if (st.localOnly || !st.widditPlayback.canPreload) return@synchronized
    val current = st.activeTrack?.id ?: return@synchronized
    if (position != 0L && (!st.automixStatus.enabled || st.settings.playerUiStyle.isMechanicalGateStyle ||
        !streamCueDue(position, duration))) return@synchronized
    if (st.stopAfterTrackId == current) return@synchronized cancelStreamDeck()
    val next = transitionPreview.peek(st, current, smartMemory) ?: return@synchronized cancelStreamDeck()
    val replacement = savedMatchId(next)
    if (replacement == null && next.canPlayOffline()) return@synchronized cancelStreamDeck()
    val id = effectiveVideoId(next, replacement)?.takeIf { it.isNotBlank() } ?: return@synchronized cancelStreamDeck()
    val preloads = streamPreloads
    if (preloads.refusals.containsKey(id)) return@synchronized cancelStreamDeck()
    if (preloads.running.containsKey(id)) return@synchronized
    val session = attempt.session
    val probe = StreamPreloads.Preload()
    val opts = st.streaming
    val request = current to id
    if (introRequest == request && (introJob?.isActive == true || streamDeck.get()?.track?.id == next.id)) return@synchronized
    if (position != 0L && introRequest == request && position - lastIntroAttempt < 5_000L) return@synchronized
    lastIntroAttempt = if (position == 0L) -5_000L else position
    introRequest = request
    introJob?.cancel()
    clearStreamDeck()
    val job = onlineScope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.LAZY) {
        var reader: ReadAhead? = null
        try {
            if (replacement == null && opts.preferLocal && localMatch(next) != null) return@launch
            if (position == 0L) {
                songs.prefetchStream(id, opts, attempt)
                return@launch
            }
            songs.prefetchStream(id, opts, attempt, bufferIntro = true)
            if (opts.mode == app.dazzit.player.stream.CacheMode.FULL && songs.cachedAudioUri(id) == null) return@launch
            if (st.settings.playerUiStyle.isMechanicalGateStyle || next.id == current ||
                coroutineContext[Job]?.isActive != true) return@launch
            val ready = songs.prepare(
                next.copy(videoId = id), opts, coroutineContext, attempt,
                preCue = true, onRefusal = readerRefusal(preloads, id),
            ) { reader = it }
            synchronized(this@prefetchUpcomingStreamTrackImpl) {
                val live = _uiState.value
                if (streamPreloads === preloads && attempt.current && attempt.cacheGeneration == songs.epoch &&
                    !live.localOnly && coroutineContext[Job]?.isActive == true && live.activeTrack?.id == current &&
                    !preloads.refusals.containsKey(id) && effectiveVideoId(next) == id &&
                    live.automixStatus.enabled && (probe.waiting || transitionPreview.peek(live, current, smartMemory)?.id == next.id)) {
                    streamDeck.set(StreamDeck(current, ready.copy(id = next.id, videoId = id), reader, preloads.scope))
                    reader = null
                }
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: Exception) {
            if (e.isTerminalProviderRefusal()) {
                preloads.refusals[id] = playbackRefusalMessage(e, session, musicLogin.session)
            }
        } finally {
            reader?.close()
        }
    }
    introJob = job
    probe.job = job
    preloads.running[id] = probe
    job.invokeOnCompletion { preloads.running.remove(id, probe) }
    job.start()
    Unit
}

internal fun DazzitViewModel.setPlayerDockButtonScaleImpl(scale: Float) {
    val clamped = scale.coerceIn(0.75f, 1.40f)
    _uiState.update { st -> st.copy(settings = st.settings.copy(playerDockButtonScale = clamped)) }
    viewModelScope.launch { settingsStore.setPlayerDockButtonScale(clamped) }
}

internal fun DazzitViewModel.setPlayerDockActionIdsImpl(ids: List<String>) {
    val normalized = app.dazzit.player.data.PlayerDockAction.normalizeDockIds(ids)
    _uiState.update { st ->
        st.copy(
            settings = st.settings.copy(playerDockActionIds = normalized),
            xmbDockIndex = st.xmbDockIndex.coerceIn(0, (normalized.size - 1).coerceAtLeast(0)),
        )
    }
    viewModelScope.launch { settingsStore.setPlayerDockActionIds(normalized) }
}

internal fun DazzitViewModel.setQueueAutoContinueEnabledImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(queueAutoContinueEnabled = enabled), libraryRun = it.libraryRun && enabled) }
    if (!enabled) cancelStreamDeck()
    viewModelScope.launch { settingsStore.setQueueAutoContinueEnabled(enabled) }
}

internal fun DazzitViewModel.addRecentSearchImpl(query: String) {
    val cleaned = query.trim()
    if (cleaned.isBlank()) return
    val next = (listOf(cleaned) + _uiState.value.settings.recentSearches.filterNot { it.equals(cleaned, ignoreCase = true) }).take(12)
    _uiState.update { it.copy(settings = it.settings.copy(recentSearches = next)) }
    viewModelScope.launch { settingsStore.setRecentSearches(next) }
}

internal fun DazzitViewModel.clearRecentSearchesImpl() {
    _uiState.update { it.copy(settings = it.settings.copy(recentSearches = emptyList())) }
    viewModelScope.launch { settingsStore.setRecentSearches(emptyList()) }
}

internal fun DazzitViewModel.shareTrackImpl(track: LibraryTrack?) {
    if (track == null) return
    val url = buildYouTubeMusicShareUrl(track)
    val shareText = "${track.title} — ${track.artist}\n$url"
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "${track.title} — ${track.artist}")
        putExtra(Intent.EXTRA_TEXT, shareText)
    }
    val chooser = Intent.createChooser(sendIntent, "Share via YouTube Music").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        getApplication<Application>().startActivity(chooser)
    }.onFailure {
        setTransientStatus("Share unavailable")
    }
}

private const val MAX_SHARED_COLLECTION_TRACKS = 50

internal fun buildCollectionShareText(
    title: String,
    subtitle: String,
    tracks: List<LibraryTrack>,
): String {
    val heading = listOf(title.trim(), subtitle.trim())
        .filter { it.isNotEmpty() }
        .joinToString(" — ")
        .ifEmpty { "Collection" }
    if (tracks.isEmpty()) return heading
    val lines = tracks.take(MAX_SHARED_COLLECTION_TRACKS).mapIndexed { idx, track ->
        val name = track.title.ifBlank { "Untitled" }
        val artist = track.artist.trim()
        if (artist.isNotEmpty()) "${idx + 1}. $name — $artist" else "${idx + 1}. $name"
    }
    val extra = tracks.size - lines.size
    val footer = if (extra > 0) "\n…and $extra more" else ""
    return "$heading\n${lines.joinToString("\n")}$footer"
}

internal fun DazzitViewModel.shareCollectionImpl(
    title: String,
    subtitle: String,
    tracks: List<LibraryTrack>,
) {
    if (tracks.isEmpty()) return
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title.ifBlank { "Collection" })
        putExtra(Intent.EXTRA_TEXT, buildCollectionShareText(title, subtitle, tracks))
    }
    val chooser = Intent.createChooser(sendIntent, "Share collection").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        getApplication<Application>().startActivity(chooser)
    }.onFailure {
        setTransientStatus("Share unavailable")
    }
}

internal fun DazzitViewModel.setSleepTimerMinutesImpl(minutes: Int?) {
    sleepTimerJob?.cancel()
    sleepTimerJob = null
    if (minutes == null || minutes <= 0) {
        _uiState.update { it.copy(sleepTimerRemainingMinutes = null, statusEvent = statusMessage("Sleep timer off")) }
        return
    }
    _uiState.update { it.copy(sleepTimerRemainingMinutes = minutes, statusEvent = statusMessage("Sleep timer set for ${minutes} min")) }
    sleepTimerJob = viewModelScope.launch {
        val duration = minutes.toLong() * 60_000L
        val deadline = android.os.SystemClock.uptimeMillis() + duration
        // The deadline always runs. Minute-by-minute labels only matter on screen.
        withTimeoutOrNull(duration) {
            AppPowerPolicy.visible.collectLatest { shown ->
                if (!shown) return@collectLatest
                while (true) {
                    val left = deadline - android.os.SystemClock.uptimeMillis()
                    if (left <= 0L) break
                    val minutesLeft = ((left + 59_999L) / 60_000L).toInt()
                    _uiState.update { it.copy(sleepTimerRemainingMinutes = minutesLeft) }
                    delay((left - 1L) % 60_000L + 1L)
                }
            }
        }
        pauseForSleepTimer()
        _uiState.update { it.copy(sleepTimerRemainingMinutes = null, statusEvent = statusMessage("Sleep timer paused playback")) }
    }
}

internal fun DazzitViewModel.pauseForSleepTimer() {
    // The guest's timer ends only their own listening session.
    if (_uiState.value.widditPlayback.onlineGuest) widditController.leaveOrEndRoom()
    if (_uiState.value.widditPlayback == WidditPlayback.OFFLINE_GUEST) return stopDacIt()
    // At a track boundary the old song may still be audible, or the next one may be loading silently.
    if (bufferingAdvance) return stopAndReset()
    transportRevision++
    cancelMechanicalGate()
    val state = _uiState.value
    if (renegotiationJob?.isActive == true && state.playbackState is PlaybackState.RenegotiatingHardware &&
        pendingDeckLoad == null && state.activeTrack != null
    ) {
        // Let the hardware change finish, but load the new song paused even on a non-mechanical player.
        deckLoad = DeckLoad(state.activeTrack, false)
    }
    if (setPendingDeckPlayback(false)) {
        if (state.isPlaying) state.activeTrack?.let { pauseMain(it, state) }
        return
    }
    streamJob?.cancel()
    if (_uiState.value.isPlaying) togglePlayPause(bypassMechanicalGate = true)
}
