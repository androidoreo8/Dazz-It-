package app.dazzit.player.ui

import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.TrackSource
import kotlinx.coroutines.flow.update

internal fun DazzitViewModel.syncRecapStoryAudioImpl(topStatId: String?, muted: Boolean, paused: Boolean) {
    val st = _uiState.value
    val existing = recapPreviewSession
    val remoteRouteActive = _uiState.value.widditPlayback.joined || dacItRx.get() != null || outgoing.get() != null || castActive ||
        st.receiverSnapshot.listening
    val activeStream = streamJob?.isActive == true || songReader != null
    val nativeDsdActive = st.settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW &&
        st.activeTrack?.codec?.isDsd() == true
    val usbDirectPlaying = st.settings.tierBUsbExclusiveEnabled &&
        st.usbLockedRateHz != null &&
        st.isPlaying

    val blocker = checkRecapPreviewBlocker(
        remoteRouteActive = remoteRouteActive,
        activeStream = activeStream,
        activeTrack = st.activeTrack,
        nativeDsdActive = nativeDsdActive,
        usbDirectPlaying = usbDirectPlaying,
    )
    if (blocker != null) {
        if (existing != null) {
            if (remoteRouteActive || activeStream) {
                abandonRecapPreview()
            } else {
                exitRecapStoryAudio(allowResume = false)
            }
        }
        _recapStoryAudioState.value = RecapStoryAudioState.Unavailable(blocker)
        return
    }

    val candidate = when (val resolved = resolveExactLocalTopTrack(topStatId, st.queue, { it.uri?.scheme })) {
        is RecapTrackResolution.Ready -> resolved.track
        RecapTrackResolution.Missing -> {
            if (existing != null) exitRecapStoryAudio(allowResume = !paused && !muted)
            _recapStoryAudioState.value = RecapStoryAudioState.Unavailable("Local file unavailable")
            return
        }
        RecapTrackResolution.NotLocal -> {
            if (existing != null) exitRecapStoryAudio(allowResume = !paused && !muted)
            _recapStoryAudioState.value = RecapStoryAudioState.Unavailable("Local preview unavailable")
            return
        }
    }

    if (existing == null && st.activeTrack?.id == candidate.id && st.isPlaying) {
        _recapStoryAudioState.value = RecapStoryAudioState.Unavailable("Already playing")
        return
    }

    if (existing == null && (muted || paused)) {
        _recapStoryAudioState.value = if (muted) {
            RecapStoryAudioState.Muted(candidate.id, candidate.title)
        } else {
            RecapStoryAudioState.Paused(candidate.id, candidate.title)
        }
        return
    }

    if (existing != null && existing.previewTrack.id == candidate.id) {
        when {
            muted -> {
                localEngine.pause()
                _recapStoryAudioState.value = RecapStoryAudioState.Muted(candidate.id, candidate.title)
            }
            paused -> {
                localEngine.pause()
                _recapStoryAudioState.value = RecapStoryAudioState.Paused(candidate.id, candidate.title)
            }
            existing.finished -> {
                val token = ++recapPreviewToken
                recapPreviewSession = existing.copy(token = token, finished = false)
                startRecapPreviewEngine(token, candidate)
                _recapStoryAudioState.value = RecapStoryAudioState.Playing(candidate.id, candidate.title)
            }
            else -> {
                localEngine.resume()
                _recapStoryAudioState.value = RecapStoryAudioState.Playing(candidate.id, candidate.title)
            }
        }
        return
    }

    val snapshot = existing?.snapshot ?: RecapPlaybackSnapshot(
        track = st.activeTrack,
        positionMs = st.positionMs,
        durationMs = st.durationMs,
        wasPlaying = st.isPlaying,
        pendingRestorePosMs = restoredCheckpointPendingStartMs,
    )
    if (existing == null && st.isPlaying) {
        cancelMechanicalGate()
        listening.flush()
        localEngine.pause()
        smartDjVoice.stopSpeaking()
        localEngine.setDuckGain(1.0f)
        val pausedState = PlaybackState.Paused(st.positionMs)
        corePlayer.updatePlaybackState(pausedState)
        _uiState.update { it.copy(isPlaying = false, playbackState = pausedState) }
        st.activeTrack?.let { prev ->
            discordClient.onPlaybackChanged(prev, playing = false, posMs = st.positionMs, durMs = st.durationMs)
        }
        syncMediaSession(force = true)
        persistPlaybackCheckpoint(force = true)
    }
    val token = ++recapPreviewToken
    recapPreviewSession = DazzitViewModel.RecapPreviewSession(
        token = token,
        previewTrack = candidate,
        snapshot = snapshot,
    )
    startRecapPreviewEngine(token, candidate)
    _recapStoryAudioState.value = RecapStoryAudioState.Playing(candidate.id, candidate.title)
}

internal fun DazzitViewModel.exitRecapStoryAudioImpl(allowResume: Boolean) {
    val session = recapPreviewSession ?: run {
        _recapStoryAudioState.value = RecapStoryAudioState.Idle
        return
    }
    recapPreviewSession = null
    recapPreviewToken++
    val st = _uiState.value
    val remoteRouteActive = _uiState.value.widditPlayback.joined || dacItRx.get() != null || outgoing.get() != null || castActive ||
        st.receiverSnapshot.listening
    val activeStream = streamJob?.isActive == true || songReader != null
    if (!remoteRouteActive && !activeStream) {
        localEngine.stop()
    }
    _recapStoryAudioState.value = RecapStoryAudioState.Idle
    if (shouldRestoreRecapSnapshot(
            snapshot = session.snapshot,
            superseded = false,
            remoteRouteActive = remoteRouteActive,
            activeStream = activeStream,
            currentActiveTrackId = st.activeTrack?.id,
        )
    ) {
        val resume = shouldResumeRestoredPlayback(
            snapshot = session.snapshot,
            allowResume = allowResume && visible && !isPlayerScreenExpanded,
        )
        restoreTrackFromRecap(session.snapshot, autoPlay = resume)
    }
}

internal fun DazzitViewModel.abandonRecapPreview() {
    recapPreviewSession = null
    recapPreviewToken++
    if (_recapStoryAudioState.value != RecapStoryAudioState.Idle) {
        _recapStoryAudioState.value = RecapStoryAudioState.Idle
    }
}

internal fun DazzitViewModel.pauseRecapPreview(explicit: Boolean) {
    val session = recapPreviewSession ?: return
    localEngine.pause()
    if (explicit) {
        session.snapshot = session.snapshot.copy(explicitlyPaused = true)
    }
    _recapStoryAudioState.value = RecapStoryAudioState.Paused(
        session.previewTrack.id,
        session.previewTrack.title,
    )
}

internal fun DazzitViewModel.restoreFromRecapForExplicitPlay(): Boolean {
    val session = recapPreviewSession ?: return false
    recapPreviewSession = null
    recapPreviewToken++
    _recapStoryAudioState.value = RecapStoryAudioState.Idle
    val track = session.snapshot.track ?: run {
        localEngine.stop()
        return false
    }
    restoreTrackFromRecap(session.snapshot, autoPlay = true)
    return true
}

private fun DazzitViewModel.startRecapPreviewEngine(token: Long, track: LibraryTrack) {
    val uri = track.uri ?: return
    val settings = _uiState.value.settings
    localEngine.setDuckGain(1.0f)
    localEngine.playUri(
        uri = uri,
        trackId = track.id,
        sourceCodec = track.codec,
        sourceFormat = track.format,
        dsdOutputMode = if (track.codec.isDsd()) DsdOutputMode.PCM_DECIMATE else settings.dsdOutputMode,
        directDsd = false,
        approvedDac = null,
        allowDop = false,
        fadeInMs = 350L,
        startPositionMs = track.cueStartMs,
        endPositionMs = track.cueEndMs,
        onPosition = { _, _ -> },
        onCompleted = {
            mainHandler.post {
                if (recapPreviewToken != token) return@post
                recapPreviewSession?.finished = true
                _recapStoryAudioState.value = RecapStoryAudioState.Finished(track.id, track.title)
            }
        },
        onError = {
            mainHandler.post {
                if (recapPreviewToken != token) return@post
                recapPreviewSession?.finished = true
                _recapStoryAudioState.value = RecapStoryAudioState.Unavailable("Preview unavailable")
            }
        },
    )
}

internal fun DazzitViewModel.restoreTrackFromRecap(snapshot: RecapPlaybackSnapshot, autoPlay: Boolean) {
    val track = snapshot.track ?: return
    if (!_uiState.value.allowsPlayback(track)) return
    val dur = snapshot.durationMs.coerceAtLeast(track.durationMs)
    val safePos = snapshot.positionMs.coerceIn(0L, dur.coerceAtLeast(snapshot.positionMs).coerceAtLeast(0L))
    if (dacItRx.get() != null || outgoing.get() != null || castActive ||
        _uiState.value.receiverSnapshot.listening) return
    if (!autoPlay || track.uri == null) {
        restoredCheckpointPendingStartMs = snapshot.pendingRestorePosMs ?: safePos
        listening.begin(track, safePos)
        val pausedState = PlaybackState.Paused(safePos)
        corePlayer.updatePlaybackState(pausedState)
        _uiState.update {
            it.copy(
                activeTrack = track,
                positionMs = safePos,
                durationMs = dur,
                isPlaying = false,
                playbackState = pausedState,
            )
        }
        discordClient.onPlaybackChanged(track, playing = false, posMs = safePos, durMs = dur)
        syncMediaSession(force = true)
        return
    }

    restoredCheckpointPendingStartMs = null
    val source = track.videoId?.let { TrackSource.YouTubeMusic(it) }
        ?: TrackSource.LocalFile(path = track.uri.toString(), codec = track.codec)
    corePlayer.loadSource(source, track.format)
    val current = _uiState.value
    playbackDsp.apply(current, current.settings, track)
    val targetFmt = hardwareTargetFormatFor(track, current.settings)
    val decimating = track.codec.isDsd() && current.settings.dsdOutputMode == DsdOutputMode.PCM_DECIMATE
    corePlayer.setDsdDecimating(decimating)
    val observedFacts = audioProbe.observeActiveOutputFacts(targetFmt)
    corePlayer.reportOutputFacts(observedFacts)
    listening.begin(track, safePos)
    val playingState = PlaybackState.Playing(safePos, dur)
    corePlayer.updatePlaybackState(playingState)
    _uiState.update {
        it.copy(
            activeTrack = track,
            positionMs = safePos,
            durationMs = dur,
            isPlaying = true,
            playbackState = playingState,
            outputFacts = observedFacts,
            outputStatus = corePlayer.currentStatus(),
        )
    }
    discordClient.onPlaybackChanged(track, playing = true, posMs = safePos, durMs = dur)
    syncMediaSession(force = true)
    localEngine.setDuckGain(1.0f)
    localEngine.playUri(
        uri = track.uri,
        trackId = track.id,
        sourceCodec = track.codec,
        sourceFormat = track.format,
        dsdOutputMode = current.settings.dsdOutputMode,
        directDsd = false,
        approvedDac = null,
        allowDop = current.allowDopFallback,
        fadeInMs = 250L,
        gaplessBridge = if (!current.settings.playerUiStyle.isMechanicalGateStyle &&
            !track.id.startsWith("byos:")
        ) gaplessBridge else null,
        automixBridge = if (!current.settings.playerUiStyle.isMechanicalGateStyle &&
            !track.id.startsWith("byos:")
        ) automixBridge else null,
        startPositionMs = track.cueStartMs,
        endPositionMs = track.cueEndMs,
        onStreamStats = ::postStreamStats,
        onPosition = { pos, dur -> onLocalPosition(track, pos, dur) },
        onCompleted = ::postPlaybackCompletion,
        onError = ::postPlaybackFailure,
    )
    if (safePos > 0L) localEngine.seekTo(safePos)
}
