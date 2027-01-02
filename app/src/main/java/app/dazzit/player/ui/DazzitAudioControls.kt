package app.dazzit.player.ui

import app.dazzit.player.stream.dacit.absoluteSeek
import app.dazzit.player.stream.dacit.encodeSeekStepCmd
import app.dazzit.player.core.AppPowerPolicy
import android.app.Application
import android.media.AudioManager
import android.net.Uri
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.data.DeviceEqBinding
import app.dazzit.player.data.PerDacUsbPrefs
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.MediaSessionSnapshot
import app.dazzit.player.hardware.PlaybackSessionBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun clampSeekPositionMs(positionMs: Long, durationMs: Long): Long =
    if (durationMs > 0L) positionMs.coerceIn(0L, durationMs) else positionMs.coerceAtLeast(0L)

internal fun DazzitViewModel.seekToImpl(positionMs: Long, fromRoom: Boolean = false) {
    if (!fromRoom && _uiState.value.transportLocked) return
    waitingAdvance?.cancel()
    if (dacItRx.get() != null) {
        val rx = dacItRx.get() ?: return
        if (rx.enhanced) {
            transmit(rx, absoluteSeek(positionMs))
            return
        }
        val delta = positionMs - _uiState.value.positionMs
        if (delta == 0L) return
        return controlDacIt(encodeSeekStepCmd(delta > 0, (kotlin.math.abs(delta) / 1000).coerceIn(1, 60).toInt()))
    }
    if (outgoing.get() != null) {
        _uiState.value.activeTrack?.let {
            val position = positionMs.coerceIn(0L, it.durationMs.coerceAtLeast(0L))
            if (outgoing.get()?.playerRoute == true) choose(it, false, false, remotePosition = position)
            else routeToDac(it, position)
        }
        return
    }
    if (castActive) {
        listening.seek(positionMs)
        cast.seekTo(positionMs)
        syncMediaSession(force = true)
        persistPlaybackCheckpoint(force = true)
        return
    }
    listening.flush()
    val clamped = clampSeekPositionMs(positionMs, _uiState.value.durationMs)
    if (recapPreviewSession != null) {
        val snapshot = recapPreviewSession?.snapshot
        abandonRecapPreview()
        localEngine.stop()
        if (snapshot?.track != null) {
            restoreTrackFromRecap(snapshot.copy(positionMs = clamped, explicitlyPaused = true), autoPlay = false)
            persistPlaybackCheckpoint(force = true)
            return
        }
    }
    listening.seek(clamped)
    if (restoredCheckpointPendingStartMs != null) {
        restoredCheckpointPendingStartMs = clamped
    } else {
        localEngine.seekTo(clamped)
    }
    if (_uiState.value.widditPlayback.onlineGuest) widditPersonalQueue?.markTouched()
    _uiState.update { it.copy(positionMs = clamped) }
    if (!fromRoom) publishGuestCommand()
    syncMediaSession(force = true)
    persistPlaybackCheckpoint(force = true)
}

internal fun DazzitViewModel.stopAndResetImpl() {
    transportRevision++
    sharedSelection = null
    hostStartPending = false
    guestStartPending = false
    deckLoad = null
    serverBytes?.close()
    serverBytes = null
    if (castDelegate.isInitialized()) cast.release()
    stopDacIt()
    stopStreamSender()
    cancelWidditMatchSearch()
    streamJob?.cancel()
    cancelMechanicalGate()
    resumeSource = null
    restoredCheckpointPendingStartMs = null
    permissionGeneration++
    awaitingPermission = false
    pendingNative = null
    _uiState.update { it.copy(nativePrompt = false) }
    renegotiationJob?.cancel()
    if (corePlayer.currentPlaybackState() is PlaybackState.RenegotiatingHardware) {
        corePlayer.abortRenegotiation()
    } else {
        corePlayer.updatePlaybackState(PlaybackState.Stopped)
    }
    listening.flush()
    smartDjVoice.stopSpeaking()
    pcmReceiverOutput.stop()
    if (_uiState.value.activeTrack?.id?.startsWith("peer:") == true) {
        receiverServer.disconnectPeer("Stopped by user")
    }
    localEngine.setDuckGain(1.0f)
    abandonRecapPreview()
    songReader?.close()
    songReader = null
    localEngine.stop()
    directMain = null
    clearDirectFacts()
    _uiState.update {
        it.copy(
            isPlaying = false,
            positionMs = 0L,
            playbackState = PlaybackState.Stopped,
            statusEvent = statusMessage("Stopped"),
        )
    }
    discordClient.onPlaybackChanged(
        track = _uiState.value.activeTrack,
        playing = false,
        posMs = 0L,
        durMs = _uiState.value.durationMs,
    )
    persistPlaybackCheckpoint(force = true)
    PlaybackSessionBridge.stopService(getApplication())
}

internal fun DazzitViewModel.registerSystemVolumeObserver() {
    if (systemVolumeReceiverRegistered) return
    val filter = android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION")
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        getApplication<Application>().registerReceiver(
            systemVolumeReceiver,
            filter,
            android.content.Context.RECEIVER_EXPORTED,
        )
    } else {
        @Suppress("UnspecifiedRegisterReceiverFlag")
        getApplication<Application>().registerReceiver(systemVolumeReceiver, filter)
    }
    runCatching {
        getApplication<Application>().contentResolver.registerContentObserver(
            android.provider.Settings.System.CONTENT_URI,
            true,
            systemVolumeObserver,
        )
    }
    systemVolumeReceiverRegistered = true
}

internal fun DazzitViewModel.setVolumeImpl(volume01: Float) {
    val state = _uiState.value
    if (state.activeTrack?.codec?.isDsd() == true && state.settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW &&
        (state.isPlaying || state.playbackState is PlaybackState.Paused)) {
        approvedDac = null
        stopAndReset()
        _uiState.update { it.copy(statusEvent = statusMessage("Native DSD stopped. Use DAC volume.")) }
    }
    val prevVol = state.volume
    if (!volume01.isFinite()) return
    val requested = volume01.coerceIn(0f, 1f)
    val pcm = directMain?.get()?.takeIf { it.isNativeTransportActive }
    val direct = pcm != null || localEngine.directDsdDeviceId != null
    val clamped = if (direct || audioManager.isVolumeFixed) requested else {
        val stream = AudioManager.STREAM_MUSIC
        val max = audioManager.getStreamMaxVolume(stream).coerceAtLeast(1)
        val step = app.dazzit.player.hardware.mediaVolumeStep(requested, max)
        // Read back Android's actual step: safe-volume limits can reject a change.
        try {
            if (audioManager.getStreamVolume(stream) != step) audioManager.setStreamVolume(stream, step, 0)
        } catch (_: SecurityException) {
            _uiState.update { it.copy(statusEvent = statusMessage("Use the device volume keys.")) }
        }
        val actual = audioManager.getStreamVolume(stream).coerceIn(0, max)
        if (actual != step) setTransientStatus("Android kept a different media volume. Check device volume controls.")
        actual.toFloat() / max
    }
    pcm?.requestVolume(clamped, clamped > prevVol)
    localEngine.setVolume(clamped)
    _uiState.update { it.copy(volume = clamped) }
    if (kotlin.math.abs(prevVol - clamped) > 0.001f && app.dazzit.player.data.Iso226LoudnessPrefs.state.value.enabled) {
        syncDspChain()
    }
    app.dazzit.player.widget.WidgetUpdater.volumeChanged(getApplication(), clamped.takeIf { direct })
    val autoRules = app.dazzit.player.core.PlaybackAutoRulesPrefs.load(getApplication())
    if (state.widditPlayback.joined) return
    if (autoRules.pauseOnVolumeZero && clamped <= 0.001f && state.isPlaying) {
        togglePlayPause()
    } else if (autoRules.resumeOnVolumeUpFromZero && prevVol <= 0.001f && clamped > 0.001f && !state.isPlaying && state.activeTrack != null) {
        togglePlayPause()
    }
}

internal fun DazzitViewModel.toggleEqEnabledImpl(enabled: Boolean) {
    if (!enabled) clearActiveEarmagination()
    equalizer.toggleEqEnabled(enabled)
}

internal fun DazzitViewModel.selectEqPresetImpl(preset: PeqPreset) {
    clearActiveEarmagination()
    equalizer.selectEqPreset(preset)
}

internal fun DazzitViewModel.importPeqTextImpl(name: String, text: String) : Boolean = runCatching {
    saveAndActivate(_uiState.value.prepareProfile(name, text))
}.getOrElse { error ->
    _uiState.update { it.copy(eqError = error.message ?: "Invalid profile") }
    false
}

internal fun DazzitViewModel.setGraphicEqEnabledImpl(enabled: Boolean) {
    if (enabled) clearActiveEarmagination()
    equalizer.setGraphicEqEnabled(enabled)
}

internal fun DazzitViewModel.setImpulseImpl(enabled: Boolean, name: String) =
    equalizer.setImpulse(enabled, name)

internal fun DazzitViewModel.refreshImpulsesImpl() {
    viewModelScope.launch(Dispatchers.IO) { _impulseNames.value = impulses.names() }
}

internal fun DazzitViewModel.importImpulseImpl(uri: Uri, onResult: (String?) -> Unit) {
    viewModelScope.launch {
        val added = withContext(Dispatchers.IO) {
            runCatching {
                val resolver = getApplication<Application>().contentResolver
                val label = resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
                val limit = app.dazzit.player.core.dsp.ImpulseWave.MAX_FILE_BYTES
                val bytes = checkNotNull(resolver.openInputStream(uri)) { "Can't open this file" }.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(65_536)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        check(out.size() + read <= limit) { "This file is too large" }
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
                impulses.add(label, bytes).also { _impulseNames.value = impulses.names() }
            }
        }
        added.onSuccess { setImpulse(true, it) }
        onResult(added.exceptionOrNull()?.let { it.message ?: "Can't use this file" })
    }
}

internal fun DazzitViewModel.deleteImpulseImpl(name: String) {
    if (_uiState.value.settings.impulseName == name) setImpulse(false, "")
    viewModelScope.launch(Dispatchers.IO) {
        impulses.remove(name)
        _impulseNames.value = impulses.names()
    }
}

internal fun DazzitViewModel.syncDspChain(settings: UserSettings = _uiState.value.settings) {
    val st = _uiState.value
    playbackDsp.apply(st, settings, st.activeTrack)
    val eff = st.copy(settings = settings).audible()
    val dspChanges = app.dazzit.player.core.dsp.DspChainComposer.changesAudio(
        peqEnabled = eff.eqEnabled,
        peqPreset = eff.eqPreset,
        extras = eff.dspExtras(eff.settings),
    )
    val easyActive = !eff.settings.pureMode &&
        (app.dazzit.player.core.EasyEqPrefs.state.value.activeProfile.enabled ||
            app.dazzit.player.core.SpeakerAutoEqEngine.state.value.speakerProfileEnabled)
    if (!settings.tierABitPerfectEnabled || dspChanges || easyActive) {
        audioProbe.clearPreferredMixerIfBitPerfect()
    }
    _uiState.update { it.copy(outputStatus = corePlayer.currentStatus()) }
}

internal fun DazzitViewModel.setTierBUsbExclusiveEnabledImpl(enabled: Boolean) {
    configureUsbLaunch(_uiState.value.settings.usbPolicy.launchOnAttach(enabled))
    if (!enabled) {
        usbSession++
        permissionGeneration++
        awaitingPermission = false
        val st = _uiState.value
        val activeUsbPcm = ownsPcmRequest()
        if (activeUsbPcm) {
            if (st.activeTrack != null) restoredCheckpointPendingStartMs = st.positionMs
            localEngine.stop()
            directMain = null
            clearDirectFacts()
            if (st.isPlaying && st.activeTrack != null) pauseMain(st.activeTrack, st)
        }
        localEngine.releaseIdleUsb()
        approvedDac = null
        pendingNative = null
        _uiState.update { it.copy(nativePrompt = false, usbLockedRateHz = null, usbSelectedAltSummary = null) }
        if (st.activeTrack?.codec?.isDsd() == true) stopAndReset()
    }
    dacPreferenceKey()?.let { key ->
        val saved = PerDacUsbPrefs.get(getApplication<Application>(), key)
        PerDacUsbPrefs.save(getApplication<Application>(), key, saved.copy(directModeEnabled = enabled))
    }
    _uiState.update { it.copy(settings = it.settings.copy(tierBUsbExclusiveEnabled = enabled)) }
    syncDspChain()
    viewModelScope.launch { settingsStore.setTierBUsbExclusiveEnabled(enabled) }
    if (enabled) {
        val st = _uiState.value
        val track = st.activeTrack
        val id = usbProbe.playbackDeviceId()
        if (id != null && usbProbe.hasPlaybackPermission(id) && st.isPlaying && track?.uri != null &&
            track.videoId == null && !track.codec.isDsd() && !track.isReferenceTone &&
            !castActive && outgoing.get() == null && dacItRx.get() == null && !track.id.startsWith("peer:")
        ) {
            restoredCheckpointPendingStartMs = st.positionMs
            selectTrackAndPlay(track, recordInHistory = false, bypassMechanicalGate = true)
        } else if (id != null && !usbProbe.hasPlaybackPermission(id)) {
            setTransientStatus("Direct USB needs access: ${st.settings.usbPolicy.prompt.label}")
        }
    }
}

internal fun DazzitViewModel.setDacAppVolumeImpl(enabled: Boolean) {
    val key = dacPreferenceKey() ?: return setTransientStatus("Connect the DAC first")
    val saved = PerDacUsbPrefs.get(getApplication<Application>(), key)
    PerDacUsbPrefs.save(
        getApplication<Application>(),
        key,
        saved.copy(directModeEnabled = _uiState.value.settings.tierBUsbExclusiveEnabled, forceSoftwareVolume = enabled),
    )
    _uiState.update { it.copy(dacAppVolume = enabled) }
}

internal fun DazzitViewModel.setDsdOutputModeImpl(mode: DsdOutputMode) {
    localEngine.releaseIdleUsb()
    approvedDac = null
    permissionGeneration++
    awaitingPermission = false
    pendingNative = null
    _uiState.update { it.copy(nativePrompt = false, settings = it.settings.copy(dsdOutputMode = mode)) }
    viewModelScope.launch { settingsStore.setDsdOutputMode(mode) }
    val active = _uiState.value.activeTrack
    if (active?.codec?.isDsd() == true && _uiState.value.playbackState is PlaybackState.Paused) stopAndReset()
    if (active != null && active.codec.isDsd() && _uiState.value.isPlaying) {
        selectTrackAndPlay(active, recordInHistory = false)
    }
}

internal fun DazzitViewModel.pinCurrentEqToActiveDeviceImpl() {
    val st = _uiState.value
    val deviceKey = st.activeOutputDeviceType.name
    val binding = DeviceEqBinding(
        presetName = st.eqPreset.name,
        apoText = PeqEngine.toText(st.eqPreset),
        enabled = st.eqEnabled,
    )
    viewModelScope.launch {
        settingsStore.saveDeviceEqBinding(deviceKey, binding)
        _uiState.update {
            it.copy(statusEvent = statusMessage("Pinned ${st.eqPreset.name} to ${st.activeOutputDeviceName}"))
        }
    }
}

internal fun DazzitViewModel.unpinEqForActiveDeviceImpl() {
    val st = _uiState.value
    val deviceKey = st.activeOutputDeviceType.name
    viewModelScope.launch {
        settingsStore.removeDeviceEqBinding(deviceKey)
        _uiState.update {
            it.copy(statusEvent = statusMessage("Cleared EQ pin for ${st.activeOutputDeviceName}"))
        }
    }
}

internal fun DazzitViewModel.refreshActiveOutputDevice(autoApplyEq: Boolean) {
    if (directUsbId() != null) return
    val info = audioProbe.activeOutputDeviceInfo()
    val routeChanged = peqLibrary.refresh() || _uiState.value.headphoneKey != peqLibrary.outputKey
    val prevType = lastAppliedDeviceType
    lastAppliedDeviceType = info.deviceType
    if (prevType != info.deviceType) {
        app.dazzit.player.core.EasyEqPrefs.followOutput(getApplication<Application>(), info.deviceType)
    }
    val activeFmt = _uiState.value.activeTrack?.let { hardwareTargetFormatFor(it, _uiState.value.settings) }
    val freshFacts = audioProbe.observeActiveOutputFacts(activeFmt, routedPorts = androidMainPorts())
    if (_uiState.value.activeTrack != null) {
        corePlayer.reportOutputFacts(freshFacts)
    }
    _uiState.update { st ->
        st.copy(
            activeOutputDeviceType = info.deviceType,
            activeOutputDeviceName = info.displayName,
            headphoneKey = peqLibrary.outputKey,
            roomPreview = st.roomPreview.takeUnless { routeChanged || prevType != info.deviceType },
            outputFacts = if (st.activeTrack != null) freshFacts else st.outputFacts,
            outputStatus = if (st.activeTrack != null) corePlayer.currentStatus() else st.outputStatus,
        )
    }
    val settings = _uiState.value.settings
    if ((prevType != info.deviceType || routeChanged) &&
        (settings.crossfeed != app.dazzit.player.core.dsp.CrossfeedLevel.OFF ||
            settings.headphoneRooms.outputs.isNotEmpty() || _uiState.value.noiseSession != null ||
            app.dazzit.player.core.dsp.PcmEffects.globalDazzmosphere.enabled)
    ) {
        syncDspChain()
    }
    if (autoApplyEq && settings.autoSwitchEqByDevice && (routeChanged || prevType != info.deviceType)) {
        applyDeviceEqBindingIfPresent(info.deviceType, settings)
    }
}

internal fun DazzitViewModel.applyDeviceEqBindingIfPresent(deviceType: OutputDeviceType, settings: UserSettings) {
    if (peqLibrary.activateAssigned()) return
    val binding = settings.deviceEqBindings[deviceType.name] ?: return
    val parsed = runCatching {
        PeqEngine.parseText(binding.presetName, binding.apoText)
    }.getOrNull() ?: return
    val nextSettings = if (binding.enabled) settings.copy(graphicEqEnabled = false) else settings
    if (binding.enabled) {
        viewModelScope.launch { settingsStore.setGraphicEqEnabled(false) }
    }
    _uiState.update {
        it.copy(
            eqEnabled = binding.enabled,
            eqPreset = parsed,
            eqError = null,
            settings = nextSettings,
            statusEvent = playbackNote("Auto-EQ: ${binding.presetName}"),
        )
    }
    syncDspChain(settings = nextSettings)
    syncMediaSession(force = true)
}

internal fun DazzitViewModel.syncMediaSessionImpl(force: Boolean) {
    val now = android.os.SystemClock.elapsedRealtime()
    val st = _uiState.value
    val maskedTrack = if (app.dazzit.player.ui.screens.IzDazzItNotificationGuard.active) {
        null
    } else {
        st.activeTrack
    }
    val route = when {
        outgoing.get()?.let { it.playerRoute && !it.closed } == true -> "Sending"
        dacItRx.get() != null -> "Receiving"
        castActive -> "Casting"
        else -> null
    }
    if (!force && now - lastSessionSyncMs < AppPowerPolicy.sessionPositionSyncIntervalMs()) {
        val last = PlaybackSessionBridge.currentSnapshot()
        if (last.transportLocked == st.transportLocked && last.track?.id == maskedTrack?.id && last.route == route && last.outputStatus == st.outputStatus &&
            last.isPlaying == st.isPlaying && last.isPaused == (st.playbackState is PlaybackState.Paused) &&
            last.buffering == (st.playbackState is PlaybackState.Buffering) && last.durationMs == st.durationMs
        ) return
    }
    lastSessionSyncMs = now
    PlaybackSessionBridge.updateSnapshot(
        context = getApplication(),
        snapshot = MediaSessionSnapshot(
            track = maskedTrack,
            route = route,
            isPlaying = st.isPlaying,
            buffering = st.playbackState is PlaybackState.Buffering,
            isPaused = st.playbackState is PlaybackState.Paused,
            positionMs = st.positionMs,
            durationMs = st.durationMs,
            outputStatus = st.outputStatus,
            liked = maskedTrack != null && maskedTrack.id in st.settings.likedTrackIds,
            playbackMode = st.playbackMode.name,
            upNext = if (maskedTrack == null || st.widditPlayback.followsHost) null
                else st.widditNext?.track ?: st.upNextQueue.firstOrNull(),
            transportLocked = st.transportLocked,
            inRoom = st.widditPlayback.joined,
        ),
    )
}

internal fun DazzitViewModel.setGaplessPlaybackEnabledImpl(enabled: Boolean) {
    _uiState.update {
        it.copy(
            settings = it.settings.copy(gaplessPlaybackEnabled = enabled),
            statusEvent = statusMessage(if (enabled) "True gapless pre-buffering enabled" else "Gapless pre-buffering off"),
        )
    }
    viewModelScope.launch { settingsStore.setGaplessPlaybackEnabled(enabled) }
}

internal fun DazzitViewModel.setReplayGainSettingsImpl(mode: String, preampDb: Float, fallbackDb: Float, preventClipping: Boolean) {
    val clampedPreamp = preampDb.coerceIn(-12f, 12f)
    val clampedFallback = fallbackDb.coerceIn(-12f, 12f)
    _uiState.update {
        it.copy(
            settings = it.settings.copy(
                replayGainMode = mode,
                replayGainPreampDb = clampedPreamp,
                replayGainFallbackDb = clampedFallback,
                replayGainPreventClipping = preventClipping,
            ),
            statusEvent = statusMessage(if (mode == "OFF") "ReplayGain off (Bit-Perfect allowed)" else "ReplayGain $mode active"),
        )
    }
    viewModelScope.launch {
        settingsStore.setReplayGain(mode, clampedPreamp, clampedFallback, preventClipping)
    }
    syncReplayGainAndReevaluateFidelity()
}
