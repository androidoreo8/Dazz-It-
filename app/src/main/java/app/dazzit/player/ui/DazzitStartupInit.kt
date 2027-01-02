package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import android.app.Application
import android.net.Uri
import androidx.lifecycle.viewModelScope
import app.dazzit.player.data.LibraryIndexState
import app.dazzit.player.integrations.ScrobbleConfig
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.hardware.PlaybackSessionBridge
import app.dazzit.player.hardware.UiSoundEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** `adb shell setprop log.tag.DazzItStart D` shows how long after launch each saved part arrived. */
internal fun startupMark(part: String) {
    if (android.util.Log.isLoggable("DazzItStart", android.util.Log.DEBUG)) android.util.Log.i("DazzItStart",
        "$part ${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms")
}

internal fun DazzitViewModel.initializeViewModel(application: Application) {
    startupMark("model")
    // The first screen waits for these. Read them together, not one after the other.
    viewModelScope.launch(Dispatchers.IO) { runCatching { settingsStore.settingsFlow.first() } }
    viewModelScope.launch(Dispatchers.IO) { runCatching { moduleSecurityRepo } }
    app.dazzit.player.stream.DiscoveryFilter.load(application)
    app.dazzit.player.net.SecureDns.failureListener = ::setTransientStatus
    viewModelScope.launch(Dispatchers.IO) {
        runCatching { app.dazzit.player.hardware.JapaneseDictionary.init(application) }
    }
    viewModelScope.launch {
        _uiState.map { it.queue }.distinctUntilChanged { old, new -> old === new }.collectLatest { songs ->
            delay(250)
            app.dazzit.player.hardware.MediaFolders.refresh(application, songs)
        }
    }
    runCatching { corePlayer.setObserver(observer) }
    runCatching { UiSoundEngine.init(application) }
    viewModelScope.launch(Dispatchers.IO) {
        runCatching { app.dazzit.player.core.UnavailableTracksStore.ensureLoaded(application) }
    }
    viewModelScope.launch {
        withContext(Dispatchers.IO) {
            runCatching { app.dazzit.player.core.EasyEqPrefs.ensureLoaded(application) }
        }
        app.dazzit.player.core.EasyEqPrefs.state.collect { syncDspChain() }
    }
    // Match once on enable and on song changes. A manual queue edit must not trigger another sort.
    viewModelScope.launch {
        combine(
            app.dazzit.player.data.DixxitMixStore.autoEnabledFlow,
            app.dazzit.player.data.DixxitMixStore.autoSmartQueueFlow,
            app.dazzit.player.core.dsp.PureModeGate.activeFlow,
            _uiState.map { if (it.widditPlayback.privateDecks) it.activeTrack?.id else null }.distinctUntilChanged(),
        ) { live, smart, pure, id -> id.takeIf { live && smart && !pure } }
            .distinctUntilChanged().collectLatest { id ->
                if (id != null && _uiState.value.activeTrack?.id == id) matchUpcomingTracks(automatic = true)
            }
    }
    // Keep uiState.automixStatus synced live the instant the user flips Live Mixxit! ON/OFF
    viewModelScope.launch {
        withContext(Dispatchers.IO) {
            runCatching { app.dazzit.player.data.DixxitMixStore.ensureAutoPrefsLoaded(getApplication()) }
        }
        combine(
            app.dazzit.player.data.DixxitMixStore.autoEnabledFlow,
            _uiState.map { it.widditPlayback.canPreload }.distinctUntilChanged(),
            app.dazzit.player.core.dsp.PureModeGate.activeFlow,
        ) { enabled, allowed, pure -> enabled && allowed && !pure }.distinctUntilChanged().collect { enabled ->
            _uiState.update { st ->
                st.copy(
                    automixStatus = when {
                        enabled -> st.automixStatus.copy(enabled = true)
                        st.automixStatus.inMix -> st.automixStatus
                        else -> app.dazzit.player.core.AutomixStatus(enabled = false)
                    }
                )
            }
            if (enabled) {
                scheduleAutomixBpmAnalysis(_uiState.value.activeTrack)
            } else {
                automixBpmJob?.cancel()
                cancelStreamDeck()
            }
        }
    }
    viewModelScope.launch {
        withContext(Dispatchers.IO) {
            runCatching { app.dazzit.player.core.SpeakerAutoEqEngine.ensureLoaded(application) }
        }
        app.dazzit.player.core.SpeakerAutoEqEngine.state.collect { syncDspChain() }
    }
    viewModelScope.launch {
        withContext(Dispatchers.IO) {
            runCatching { app.dazzit.player.data.Iso226LoudnessPrefs.ensureLoaded(application) }
        }
        app.dazzit.player.data.Iso226LoudnessPrefs.state.collect { syncDspChain() }
    }
    viewModelScope.launch {
        withContext(Dispatchers.IO) {
            runCatching { app.dazzit.player.data.LookaheadLimiterPrefs.ensureLoaded(application) }
        }
        app.dazzit.player.data.LookaheadLimiterPrefs.state.collect { syncDspChain() }
    }
    viewModelScope.launch {
        _uiState
            .map { it.activeTrack?.let { t -> t.id to t.uri?.toString() } }
            .distinctUntilChanged()
            .collect { pair ->
                val trackOffset = pair?.let { (id, uri) -> perTrackLyricOffsets.getOffsetMs(id, uri) } ?: 0
                _uiState.update { st ->
                    if (st.activeTrackLyricsOffsetMs == trackOffset) st
                    else st.copy(activeTrackLyricsOffsetMs = trackOffset)
                }
            }
    }
    PlaybackSessionBridge.registerTransport(sessionTransport)
    // Wire live A/B & ABX Compare audio path hooks across all decks.
    var savedEqBeforeAb: Boolean? = null
    var savedGeqBeforeAb: Boolean? = null
    app.dazzit.player.core.AbCompareSessionBus.onApplyBypassAllEq = { bypass ->
        if (bypass) {
            if (savedEqBeforeAb == null) {
                val cur = _uiState.value
                savedEqBeforeAb = cur.eqEnabled
                savedGeqBeforeAb = cur.settings.graphicEqEnabled
            }
            toggleEqEnabled(false)
            setGraphicEqEnabled(false)
        } else {
            savedEqBeforeAb?.let { toggleEqEnabled(it) }
            savedGeqBeforeAb?.let { setGraphicEqEnabled(it) }
            savedEqBeforeAb = null
            savedGeqBeforeAb = null
        }
    }
    app.dazzit.player.core.AbCompareSessionBus.onSwapTrackAtPosition = { target, posMs ->
        selectTrackAndPlay(target)
        if (posMs > 0L) {
            mainHandler.postDelayed({ seekTo(posMs) }, 220L)
        }
    }
    viewModelScope.launch {
        _uiState.map { it.activeTrack }.distinctUntilChanged { a, b -> sameSong(a, b) }.collect { song ->
            lyricsJob?.cancel()
            _uiState.update { it.copy(activeLyrics = null, isLoadingLyrics = false) }
            if (song != null && !song.isReferenceTone) {
                // The restored song is shown before Local mode is known, so wait before any lyric lookup.
                if (restoredCheckpointPendingStartMs != null) settingsLoaded.await()
                resolveLyricsForTrack(song)
            }
        }
    }
    viewModelScope.launch {
        AppPowerPolicy.visible.collectLatest { visible -> if (visible) observeLyricTiming() }
    }
    viewModelScope.launch {
        _uiState.distinctUntilChanged { a, b ->
            a.activeTrack?.id == b.activeTrack?.id && a.isPlaying == b.isPlaying &&
                a.playbackState::class == b.playbackState::class && a.outputStatus == b.outputStatus &&
                a.activeOutputDeviceType == b.activeOutputDeviceType
        }.collect {
            AppPowerPolicy.setPlaying(it.isPlaying)
            syncMediaSession(force = true)
        }
    }
    watchingAudioDevices = runCatching { audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler) }.isSuccess
    runCatching { registerSystemVolumeObserver() }
    runCatching {
        getApplication<Application>().contentResolver.registerContentObserver(
            android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaLibraryObserver,
        )
    }
    runCatching { syncSystemStreamVolume() }
    runCatching { refreshActiveOutputDevice(autoApplyEq = false) }
    runCatching { usbProbe.startHotPlugMonitor() }
    initialUsbScanDone = true
    runCatching { refreshSavedSongCount() }
    viewModelScope.launch(startupExceptionHandler) {
        var lastUpdate = 0L
        receiverServer.snapshot.collect { snap ->
            val now = android.os.SystemClock.elapsedRealtime()
            val old = _uiState.value.receiverSnapshot
            if (now - lastUpdate < 400 && snap.framesReceived > old.framesReceived &&
                snap.copy(framesReceived = old.framesReceived, bytesReceived = old.bytesReceived) == old) {
                return@collect
            }
            lastUpdate = now
            _uiState.update { it.copy(receiverSnapshot = snap) }
        }
    }
    viewModelScope.launch(startupExceptionHandler) {
        withContext(Dispatchers.IO) { runCatching { peqLibrary.current() }.getOrNull() }?.let { (enabled, preset) ->
            _uiState.update { it.copy(eqEnabled = enabled, eqPreset = preset) }
        }
        viewModelScope.launch(Dispatchers.IO + startupExceptionHandler) {
            _uiState.map { it.eqEnabled to it.eqPreset }.distinctUntilChanged().drop(1).conflate()
                .collect { (enabled, preset) -> peqLibrary.updateCurrent(enabled, preset) }
        }
        startupMark("equalizer")
        val modules = withContext(Dispatchers.IO) { moduleSecurityRepo }
        startupMark("modules")
        var previousSettings: UserSettings? = null
        settingsStore.settingsFlow.collect { settings ->
            val enableBindings = !settingsReady || !_uiState.value.settings.autoSwitchEqByDevice
            PerformanceTelemetry.setEnabled(settings.performanceTelemetryEnabled)
            if (previousSettings?.customLrcUris != settings.customLrcUris) {
                settings.customLrcUris.forEach { (id, uriStr) ->
                    runCatching { Uri.parse(uriStr) }.getOrNull()?.let { customLrcUris[id] = it }
                }
            }
            modules.allowLocalHttp = settings.allowLocalHttpForModules
            if (previousSettings?.addonSources != settings.addonSources) {
                settings.addonSources.normalized().sources.forEach { src ->
                    modules.ensureModuleRegistered(src.id, src.url)
                }
            }
            previousSettings = settings
            applyFeedSettings(settings)
            app.dazzit.player.hardware.PlaybackService.playAlongsideOtherApps = settings.playAlongsideOtherApps
            localEngine.usbPolicy = settings.usbPolicy
            if (!settingsReady) {
                settingsReady = true
                startupMark("settings")
                runCatching { restoreLastPlaybackCheckpointIfNeeded() }
                // Taken before the app's own output changes below, which are not the listener doing something else.
                val playWish = startupPlayWish.take(transportRevision)
                applySavedDacPreference()
                configureUsbLaunch(settings.usbPolicy.launchOnAttach(_uiState.value.settings.tierBUsbExclusiveEnabled))
                maybePromptForUsb()
                markStartupComponentReady()
                if (playWish != null && _uiState.value.activeTrack != null && !_uiState.value.isPlaying) {
                    togglePlayPause(bypassMechanicalGate = playWish)
                }
                settingsLoaded.complete(Unit)
                if (settings.spotifyUnofficialEnabled) {
                    try {
                        spotify.hydrateIfEnabledAsync()
                        _uiState.update { it.copy(spotifyPlaylists = spotify.playlists) }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                    }
                }
                spotifyHydrationReady = true
            }
            startAccountSyncIfReady()
            syncDspChain(settings = settings)
            val devType = _uiState.value.activeOutputDeviceType
            if (enableBindings && settings.autoSwitchEqByDevice) {
                applyDeviceEqBindingIfPresent(devType, settings)
            }
        }
    }
    viewModelScope.launch(startupExceptionHandler) {
        val modules = withContext(Dispatchers.IO) { moduleSecurityRepo }
        modules.snapshot.collect { snap ->
            _uiState.update { it.copy(moduleSecurity = snap) }
        }
    }
    viewModelScope.launch(startupExceptionHandler) {
        // Client constructors open encrypted stores. Keep them off the splash path.
        awaitFirstScreen()
        val manager = withContext(Dispatchers.IO) { scrobbleManager }
        val st = _uiState.value
        manager.updateConfig(if (st.localOnly) ScrobbleConfig() else st.settings.scrobbleConfig)
        manager.status.collect { scrobbleSnap ->
            _uiState.update { it.copy(scrobbleStatus = scrobbleSnap) }
        }
    }
    viewModelScope.launch(startupExceptionHandler) {
        awaitFirstScreen()
        val client = withContext(Dispatchers.IO) { discordClient }
        updateDiscordConfig(_uiState.value.settings)
        client.status.collect { discordSnap ->
            _uiState.update { it.copy(discordStatus = discordSnap) }
        }
    }
    viewModelScope.launch(startupExceptionHandler) {
        awaitFirstScreen()
        statsRepo.statsFlow.collect { stats ->
            val (summary, silentCounts) = kotlinx.coroutines.withContext(Dispatchers.Default) {
                computeDazzWazzItSummary(stats) to stats.tracks.mapValues { it.value.plays }
            }
            _uiState.update {
                it.copy(
                    listeningStatsData = stats,
                    dazzWazzItSummary = summary,
                    playCountsById = silentCounts,
                )
            }
        }
    }
    viewModelScope.launch(startupExceptionHandler) {
        val loaded = runCatching { libraryIndexRepo.load() }.getOrDefault(LibraryIndexState())
        // All Storage is a one-time scan, including upgrades from a sticky index.
        indexState = loaded.copy(includeAllStorage = false)
        val restoredTracks = withContext(Dispatchers.Default) { loaded.tracks.map { it.toLibraryTrack() } }
        libraryIndexReady = true
        startupMark("library")
        _uiState.update {
            it.copy(
                queue = restoredTracks,
                libraryFolders = loaded.folderEntries,
                includeAllStorageInIndex = false,
                lastScanEpochMs = loaded.lastScanEpochMs,
                isStartupReady = settingsReady && libraryIndexReady && playlistsReady,
            )
        }
        startAccountSyncIfReady()
        keepUpNext()
        observeScheduledRescans()
    }
    viewModelScope.launch(startupExceptionHandler) {
        val restored = runCatching { playlistRepo.load() }
        val loadedPlaylists = restored.getOrDefault(emptyList())
        playlistsReady = true
        startupMark("playlists")
        _uiState.update {
            it.copy(
                customPlaylists = loadedPlaylists,
                isStartupReady = settingsReady && libraryIndexReady && playlistsReady,
            )
        }
        playlistsRestored = restored.isSuccess
        startAccountSyncIfReady()
    }
    viewModelScope.launch(startupExceptionHandler) {
        val saved = runCatching { linkedTrackStore.load() }.getOrDefault(emptyList())
        _uiState.update { state ->
            state.copy(linkedTracks = (state.linkedTracks + saved.map { it.toLibraryTrack() }).distinctBy { it.id })
        }
    }
    // The saved song is a small synchronous read. Show it now instead of behind the settings and security stores.
    runCatching { restoreLastPlaybackCheckpointIfNeeded(offlineOnly = true) }
}

/** Work nobody is waiting for starts after the saved library can be used. */
private suspend fun DazzitViewModel.awaitFirstScreen() {
    _uiState.first { it.isStartupReady }
}

/** Restore Up Next before persisting subsequent queue changes. */
internal suspend fun DazzitViewModel.keepUpNext() {
    val saved = upNextStore.load()
    var persisted: List<LibraryTrack>? = null
    _uiState.update { before ->
        val restored = before.restoreUpNext(saved, upNextEdited)
        // Filtering a restored queue for Local mode is not a user edit.
        persisted = if (upNextEdited || before.upNextQueue.isNotEmpty()) null else restored.upNextQueue
        restored
    }
    statsPersistScope.launch {
        _uiState.filter { !it.widditPlayback.joined }.map { it.upNextQueue }.distinctUntilChanged().conflate().collect { tracks ->
            if (tracks == persisted) return@collect
            runCatching { upNextStore.save(tracks) }
                .onSuccess { persisted = tracks }
            delay(1_000L)
        }
    }
}

internal fun DazzitViewModel.startAccountSyncIfReady() {
    if (!settingsReady || !libraryIndexReady || !playlistsRestored || !spotifyHydrationReady || accountSyncStarted) return
    val state = _uiState.value
    if (state.localOnly) return
    accountSyncStarted = true
    val settings = state.settings
    if (settings.spotifyUnofficialEnabled && settings.spotifyAutoSyncPlaylists &&
        runCatching { spotify.isSignedIn }.getOrDefault(false)) syncSpotifyAccount(silent = true)
    if (runCatching { musicLogin.isSignedIn }.getOrDefault(false)) {
        runCatching { refreshYoutubeLikedTracks() }
        if (settings.youtubeMusicAutoSyncPlaylists) syncYoutubeMusicPlaylists(silent = true)
    }
}

internal fun DazzitViewModel.markStartupComponentReady() {
    if (settingsReady && libraryIndexReady && playlistsReady && !_uiState.value.isStartupReady) {
        _uiState.update { it.copy(isStartupReady = true) }
    }
}
