package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.stream.*
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.data.UserSettings
import app.dazzit.player.stream.server.ServerBytes
import app.dazzit.player.stream.server.ServerLinks
import app.dazzit.player.stream.server.resolveServer
import app.dazzit.player.hardware.AudioProbe
import app.dazzit.player.hardware.UsbDirectPcmSink
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

// Android can reroute an already open track without a device being unplugged.
private fun DazzitViewModel.followRoomRoute(facts: OutputFacts) {
    val state = _uiState.value
    if (facts.deviceId > 0 && facts.deviceId != state.outputFacts?.deviceId &&
        (state.settings.headphoneRooms.outputs.isNotEmpty() || state.roomPreview != null)
    ) {
        mainHandler.post { refreshActiveOutputDevice(autoApplyEq = false) }
    }
}

internal fun DazzitViewModel.hardwareTargetFormatFor(track: LibraryTrack, settings: UserSettings): AudioFormat {
    if (!track.codec.isDsd() || track.format.bitDepth != 1) return track.format
    if (settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) {
        return AudioFormat(track.format.sampleRate / 32, 32, track.format.channels)
    }
    return if (settings.dsdOutputMode == DsdOutputMode.PCM_DECIMATE) {
        AudioFormat(
            sampleRate = if (track.format.sampleRate % 44_100 == 0) 88_200 else 96_000,
            bitDepth = 24,
            channels = track.format.channels,
        )
    } else {
        AudioFormat(
            sampleRate = (track.format.sampleRate / 16).coerceAtLeast(176_400),
            bitDepth = 24,
            channels = track.format.channels,
        )
    }
}

internal fun DazzitViewModel.countPlay(track: LibraryTrack) {
    if (track.videoId != null && !_uiState.value.settings.mergeListeningStats) return
    val hour = LocalTime.now().hour
    val date = LocalDate.now().toString()
    statsPersistScope.launch { statsRepo.recordPlayStart(track, hour, date) }
}

internal fun DazzitViewModel.recordPlaybackStart(track: LibraryTrack, positionMs: Long) {
    smartMemory = smartMemory.recordPlay(track)
    listening.begin(track, positionMs)
    countPlay(track)
}

internal fun DazzitViewModel.startPreparedTrack(
    track: LibraryTrack,
    tierA: AudioProbe.TierANegotiation?,
    observedFacts: OutputFacts,
    bypassMechanicalGate: Boolean = false,
) {
    if (outgoing.get() != null) return
    fun unavailable(message: String) {
        if (!recoverSharedTrack(selectionId)) {
            if (bufferingAdvance) markQueueStopped()
            setTransientStatus(message)
        }
    }
    val serverSource = ServerLinks.parse(track.id)?.let { ref ->
        val server = _uiState.value.settings.resolveServer(ref)
            ?: return unavailable("Reconnect your music server in Settings")
        val request = runCatching { server.streamRequest(ref.songId) }.getOrNull()
            ?: return unavailable("Check your music server settings")
        val session = onlineScope.coroutineContext[Job]
        ServerBytes(request) { session?.isActive == true && !_uiState.value.localOnly }
            .also { serverBytes = it }
    }
    val advancing = bufferingAdvance
    if (advancing && track.uri == null) return markQueueStopped()
    val continuation = deckLoad?.startPositionMs != null || resumeSource != null
    fun recordStart() {
        smartMemory = smartMemory.recordPlay(track)
        listening.begin(track)
        if (_uiState.value.widditPlayback.joined) {
            widditPlays.prepare(track.id, continuation)
        } else countPlay(track)
    }
    if (!advancing) recordStart()

    guestStartPending = guestSelection == selectionId
    hostStartPending = _uiState.value.widditPlayback.onlineHost && deckLoad?.startPositionMs == null &&
        deckLoad?.resume != false && resumeSource == null
    val currentSettings = _uiState.value.settings
    // A paused skip must load silently even if preparation outlives the deck or the screen.
    val keepPaused = deckLoad?.resume == false
    val room = if (deckLoad?.roomSync == true && _uiState.value.widditPlayback.joined)
        widditController.state.value.room else null
    // Stream resolution and output negotiation can take several seconds.
    val start = room?.let {
        app.dazzit.player.integrations.widdit.WidditProtocol.computeExpectedPositionMs(
            it.positionMs, it.playbackEpochMs, it.playing, it.trackDurationMs,
        )
    } ?: deckLoad?.startPositionMs
    start?.let { resumeSource = if (it > 0L) track.id to it else null }
    deckLoad = null
    val requestPlay = !keepPaused && deckCanAnimate(currentSettings.playerUiStyle, bypassMechanicalGate, track.isReferenceTone)
    val shouldGatePlayback = keepPaused || requestPlay
    val allocatedGateToken = if (requestPlay) nextMechanicalGateToken++ else 0L

    val trackDurationMs = if (track.durationMs > 0L) track.durationMs else room?.trackDurationMs?.coerceAtLeast(0L) ?: 0L

    _uiState.update {
        it.copy(
            activeTrack = track,
            durationMs = trackDurationMs,
            positionMs = 0L,
            outputFacts = observedFacts,
            outputStatus = corePlayer.currentStatus(),
            isMiniplayerVisible = true,
            mechanicalGateToken = if (requestPlay) allocatedGateToken else it.mechanicalGateToken,
            mechanicalGateKind = if (requestPlay) MechanicalGateKind.TRACK_LOAD else MechanicalGateKind.NONE,
            isMechanicalGatePending = requestPlay,
        )
    }

    if (track.uri != null) {
        val initialPlaybackState = when {
            shouldGatePlayback -> PlaybackState.Paused(0L)
            advancing -> PlaybackState.Buffering
            else -> PlaybackState.Playing(0L, trackDurationMs)
        }
        val playing = initialPlaybackState is PlaybackState.Playing
        corePlayer.updatePlaybackState(initialPlaybackState)
        _uiState.update {
            it.copy(
                isPlaying = playing,
                playbackState = initialPlaybackState,
            )
        }
        if (playing) {
            scrobbleManager.onTrackSelected(track, trackDurationMs)
        }
        discordClient.onPlaybackChanged(
            track = track,
            playing = playing,
            posMs = 0L,
            durMs = trackDurationMs,
        )
        syncMediaSession(force = true)
        val current = _uiState.value
        val isDsd = track.codec.isDsd() && track.format.bitDepth == 1
        // Eligibility is independent of Android media volume and mixer support.
        val usbDevice = if (current.settings.tierBUsbExclusiveEnabled && !isDsd && !track.isReferenceTone)
            usbProbe.playbackDeviceId() else null
        val usbEpoch = usbSession
        val wantsTierBDirectPcm = usbDevice != null
        val dacAppVolume = current.dacAppVolume
        val nativeId = if (current.settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) approvedDac else null
        val directDsd = track.codec.isDsd() && current.settings.tierBUsbExclusiveEnabled &&
            (nativeId != null || current.usbTakeoverEnabled) && current.settings.dsdOutputMode != DsdOutputMode.PCM_DECIMATE
        _uiState.update { it.copy(
            directDsdPath = null,
            dsdReport = null,
            usbLockedRateHz = null,
            usbSelectedAltSummary = null,
            streamBufferMs = 0,
            streamUnderruns = 0,
            usbHardwareVolumeRange = null,
            usbHardwareMuted = false,
            outputFacts = observedFacts,
            outputStatus = corePlayer.currentStatus(),
        ) }
        val fadeIn = if (current.settings.smartTransitions && tierA == null && !directDsd) 650L else 0L
        // DoP selects its format before building the track. Wait for playback and
        // recheck during progress, including delayed routing and later reroutes.
        var mixerEncoding: Int? = null
        var lastMixerCheck = -400L
        var awaitingAudio = advancing
        val selection = selectionId
        localEngine.playUri(
            uri = track.uri,
            trackId = track.id,
            sourceCodec = track.codec,
            sourceFormat = track.format,
            dsdOutputMode = current.settings.dsdOutputMode,
            directDsd = directDsd,
            approvedDac = nativeId,
            allowDop = current.allowDopFallback,
            startPaused = shouldGatePlayback,
            onDsdReport = { report ->
                appendProbeLog("DSD, ${track.title}, $report")
                _uiState.update { if (it.activeTrack?.id == track.id) it.copy(dsdReport = report) else it }
            },
            onUsbDsd = { path, rate, bits ->
                appendProbeLog("$path, ${track.format.sampleRate} Hz source, $rate Hz USB clock, $bits bit")
                val facts = observedFacts.copy(
                    deviceType = app.dazzit.player.core.OutputDeviceType.USB_DAC,
                    mixerBehaviorGranted = app.dazzit.player.core.MixerBehavior.EXCLUSIVE_DIRECT,
                    actualFormat = AudioFormat(rate, bits, 2),
                    verification = app.dazzit.player.core.Verification.ASSUMED,
                    volumeMode = app.dazzit.player.core.VolumeMode.HARDWARE,
                    effectsActive = false,
                )
                corePlayer.setDsdDecimating(false)
                corePlayer.reportOutputFacts(facts)
                _uiState.update { it.copy(directDsdPath = "$path, $rate Hz USB", dsdReport = "Checking USB packets…", usbLockedRateHz = rate,
                    usbSelectedAltSummary = path, outputFacts = facts, outputStatus = corePlayer.currentStatus(),
                    statusEvent = playbackNote("$path, $rate Hz")) }
            },
            fadeInMs = fadeIn,
            tierABitPerfectEncoding = tierA?.androidEncoding,
            tierASampleRate = tierA?.negotiatedFormat?.sampleRate ?: 0,
            tierAChannels = tierA?.negotiatedFormat?.channels ?: 0,
            usbDirectOpener = if (wantsTierBDirectPcm) {
                openUsb@{ usbFormat ->
                    val generation = Thread.currentThread()
                    val routes = localEngine.mainRoutes ?: return@openUsb null
                    if (generation !== localEngine.playbackThread || usbEpoch != usbSession ||
                        !_uiState.value.settings.tierBUsbExclusiveEnabled) return@openUsb null
                    when (
                        val opened = UsbDirectPcmSink.open(
                            context = getApplication(),
                            sampleRateHz = usbFormat.sampleRate,
                            bitDepth = usbFormat.bitDepth,
                            channels = usbFormat.channels,
                            useFeedback = true,
                            expectedDevice = usbDevice,
                            initialVolume = { _uiState.value.volume },
                            forceSoftware = dacAppVolume,
                            duck = localEngine::usbDuckGain,
                            onLevel = ::postUsbLevel,
                            onClosed = ::postUsbClosed,
                        )
                    ) {
                        is UsbDirectPcmSink.OpenResult.Ready -> {
                            val sink = opened.sink
                            if (routes !== localEngine.mainRoutes || usbEpoch != usbSession) {
                                sink.closeQuietly()
                                return@openUsb null
                            }
                            pcmRequest = generation
                            directMain = java.lang.ref.WeakReference(sink)
                            routes.onDirectUsb(sink.deviceId)
                            // Opening and queueing PCM are not proof of delivery.
                            appendProbeLog("USB PCM, ${usbFormat.formatted()}, alt ${sink.activeAltSetting?.altSetting}")
                            sink
                        }
                        is UsbDirectPcmSink.OpenResult.Unavailable -> {
                            appendProbeLog("USB open, ${opened.reason}")
                            if (usbEpoch != usbSession || pcmRequest === generation) {
                                error("USB unavailable. Check the output and press Play.")
                            }
                            if (tierA == null) {
                                mainHandler.post {
                                    if (routes !== localEngine.mainRoutes) return@post
                                    appendProbeLog("Tier B PCM fallback, ${opened.reason}")
                                    _uiState.update {
                                        if (it.activeTrack?.format == usbFormat) {
                                            it.copy(statusEvent = statusMessage("Direct USB unavailable at ${usbFormat.sampleRate} Hz. Using Android output."))
                                        } else it
                                    }
                                }
                            }
                            null
                        }
                    }
                }
            } else null,
            onUsbOutput = { id, facts ->
                val generation = Thread.currentThread()
                val sink = directMain?.get()
                mainHandler.post {
                    if (generation !== localEngine.playbackThread || localEngine.mainRoutes == null) return@post
                    if (sink == null || !sink.isNativeTransportActive || sink !== directMain?.get()) return@post
                    if (_uiState.value.activeTrack?.id != id || outgoing.get() != null || castActive) return@post
                    appendProbeLog("USB PCM, ${sink.completedFrames()} frames completed, ${facts.volumeMode}, ${facts.verification}")
                    corePlayer.reportOutputFacts(facts)
                    _uiState.update {
                        it.copy(
                            usbLockedRateHz = facts.actualFormat?.sampleRate,
                            usbSelectedAltSummary = sink.activeAltSetting?.let { "alt ${it.altSetting}, ${it.bitResolution} bit" },
                            outputFacts = facts,
                            outputStatus = corePlayer.currentStatus(),
                        )
                    }
                    syncMediaSession(force = true)
                }
            },
            onUsbFallback = { reason ->
                val generation = Thread.currentThread()
                mainHandler.post {
                    if (generation !== localEngine.playbackThread || localEngine.mainRoutes == null) return@post
                    appendProbeLog("Tier B PCM fallback, $reason")
                    // A mix may have moved on from the song that opened the DAC.
                    val playing = _uiState.value.activeTrack ?: return@post
                    val audioFacts = audioProbe.observeActiveOutputFacts(playing.format)
                    corePlayer.reportOutputFacts(audioFacts)
                    _uiState.update {
                        it.copy(
                            usbLockedRateHz = null,
                            outputFacts = audioFacts,
                            outputStatus = corePlayer.currentStatus(),
                            statusEvent = statusMessage(reason),
                        )
                    }
                }
            },
            // The playback loop checks live gapless and Mixxit settings at preload time.
            gaplessBridge = if (!currentSettings.playerUiStyle.isMechanicalGateStyle &&
                track.uri != null && !track.id.startsWith("byos:")
            ) gaplessBridge else null,
            automixBridge = if (!currentSettings.playerUiStyle.isMechanicalGateStyle &&
                track.uri != null && !track.id.startsWith("byos:")
            ) automixBridge else null,
            streamSource = serverSource ?: songReader?.let { RangeSource(it, true) },
            startPositionMs = track.cueStartMs,
            endPositionMs = track.cueEndMs,
            onOpusDecoded = { rate ->
                _uiState.update { it.copy(opusReport = "Decoded, $rate Hz") }
            },
            onDsdPathSelected = { decimating, transportFmt ->
                val route = if (decimating) "Filtered PCM" else "Android DoP"
                val details = "$route, ${transportFmt.sampleRate} Hz"
                appendProbeLog("DSD, ${track.title}, $details, Android output")
                _uiState.update { it.copy(directDsdPath = details, dsdReport = "Android, USB CRC unavailable",
                    usbLockedRateHz = null, usbSelectedAltSummary = null) }
                corePlayer.setDsdDecimating(decimating)
                val freshFacts = audioProbe.observeActiveOutputFacts(transportFmt)
                corePlayer.reportOutputFacts(freshFacts)
                _uiState.update { st ->
                    st.copy(
                        outputFacts = freshFacts,
                        outputStatus = corePlayer.currentStatus(),
                    )
                }
                mainHandler.post { syncMediaSession(force = true) }
            },
            onTierChanged = tierChanged@{ isBitPerfect, encoding, sampleRate, channels ->
                if (Thread.currentThread() !== localEngine.playbackThread || localEngine.mainRoutes == null) return@tierChanged
                val currentActive = _uiState.value.activeTrack ?: track
                val reportedFmt = if (currentActive.codec.isDsd() && sampleRate > 0 && channels > 0) {
                    val bits = when (encoding) {
                        android.media.AudioFormat.ENCODING_PCM_16BIT -> 16
                        android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                        else -> 32
                    }
                    AudioFormat(sampleRate = sampleRate, bitDepth = bits, channels = channels)
                } else {
                    currentActive.format
                }
                mixerEncoding = encoding.takeIf {
                    isBitPerfect && tierA != null && it == tierA.androidEncoding &&
                        sampleRate == tierA.negotiatedFormat.sampleRate && channels == tierA.negotiatedFormat.channels
                }
                lastMixerCheck = -400L
                val freshFacts = audioProbe.observeActiveOutputFacts(reportedFmt, routedPorts = androidMainPorts())
                corePlayer.reportOutputFacts(freshFacts)
                followRoomRoute(freshFacts)
                _uiState.update { st ->
                    st.copy(
                        outputFacts = freshFacts,
                        outputStatus = corePlayer.currentStatus(),
                    )
                }
                syncMediaSession(force = true)
            },
            onStreamStats = ::postStreamStats,
            onPosition = position@{ pos, dur ->
                if (awaitingAudio) {
                    if (pos <= 0L) return@position
                    awaitingAudio = false
                    val generation = Thread.currentThread()
                    mainHandler.post {
                        if (generation !== localEngine.playbackThread || selection != selectionId ||
                            _uiState.value.activeTrack?.id != track.id || (!bufferingAdvance && !_uiState.value.isPlaying)
                        ) return@post
                        recordStart()
                        if (bufferingAdvance) {
                            val started = PlaybackState.Playing(pos, dur)
                            corePlayer.updatePlaybackState(started)
                            _uiState.update { it.copy(isPlaying = true, playbackState = started, positionMs = pos) }
                            scrobbleManager.onTrackSelected(track, dur)
                            discordClient.onPlaybackChanged(track, playing = true, posMs = pos, durMs = dur)
                            // Background position throttling can skip this first tick.
                            syncMediaSession(force = true)
                        }
                        onLocalPosition(track, pos, dur)
                    }
                    return@position
                }
                val encoding = mixerEncoding
                if (Thread.currentThread() === localEngine.playbackThread && localEngine.mainRoutes != null &&
                    directUsbId() == null && _uiState.value.isPlaying && outgoing.get() == null && !castActive
                ) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastMixerCheck >= 400L) {
                        lastMixerCheck = now
                        val ports = androidMainPorts()
                        val currentFacts = _uiState.value.outputFacts
                        val negotiated = tierA?.takeIf { encoding != null }
                        // Ordinary Android playback may acquire or change its route after start.
                        // Skip device enumeration when the same managed port is still active.
                        val facts = if (negotiated != null) {
                            audioProbe.observeActiveOutputFacts(
                                activeFormat = negotiated.negotiatedFormat,
                                hardwareVolumeBypassed = true,
                                tierAActiveEncoding = encoding,
                                negotiatedTierAPort = negotiated.facts.deviceId,
                                routedPorts = ports,
                            )
                        } else if (currentFacts?.deviceId != (ports.singleOrNull() ?: -1) ||
                            currentFacts?.mixerBehaviorGranted == app.dazzit.player.core.MixerBehavior.BIT_PERFECT
                        ) {
                            audioProbe.observeActiveOutputFacts(currentFacts?.actualFormat, routedPorts = ports)
                        } else null
                        if (facts != null && facts != currentFacts && Thread.currentThread() === localEngine.playbackThread &&
                            localEngine.mainRoutes != null && directUsbId() == null
                        ) {
                            corePlayer.reportOutputFacts(facts)
                            followRoomRoute(facts)
                            _uiState.update { it.copy(outputFacts = facts, outputStatus = corePlayer.currentStatus()) }
                            syncMediaSession(force = true)
                        }
                    }
                }
                onLocalPosition(track, pos, dur)
            },
            onCompleted = ::postPlaybackCompletion,
            onError = ::postPlaybackFailure,
        )
        resumeSource?.takeIf { it.first == track.id }?.let { seekToImpl(it.second, fromRoom = true) }
        resumeSource = null
        persistPlaybackCheckpoint(force = true)
        scheduleAutomixBpmAnalysis(track)
        prefetchUpcomingStreamTrack()
    } else if (shouldGatePlayback) {
        val pausedState = PlaybackState.Paused(0L)
        corePlayer.updatePlaybackState(pausedState)
        _uiState.update {
            it.copy(
                isPlaying = false,
                playbackState = pausedState,
            )
        }
        syncMediaSession(force = true)
        persistPlaybackCheckpoint(force = true)
    }
    if (requestPlay && !isPlayerScreenExpanded) {
        scheduleMiniplayerMechanicalGate(
            token = allocatedGateToken,
            style = currentSettings.playerUiStyle,
            animationsEnabled = currentSettings.animationsEnabled,
        )
    }
}

internal fun DazzitViewModel.postStreamStats(bufferMs: Int, underruns: Int) {
    // Keep underrun diagnostics, but don't wake the UI to move an unseen buffer gauge.
    if (AppPowerPolicy.shouldThrottleBackgroundPosition() && underruns == _uiState.value.streamUnderruns) return
    val generation = Thread.currentThread()
    val sink = directMain?.get()
    mainHandler.post {
        if (generation !== localEngine.playbackThread || localEngine.mainRoutes == null) return@post
        if (sink !== directMain?.get() || sink?.isNativeTransportActive == false) return@post
        corePlayer.reportStreamStats(bufferMs, underruns)
    }
}

internal fun DazzitViewModel.skipHiddenPosition(st: DazzitUiState, position: Long, duration: Long): Boolean =
    AppPowerPolicy.shouldThrottleBackgroundPosition() && st.playbackState is PlaybackState.Playing &&
        duration == st.durationMs && (duration <= 0L || position < duration) &&
        position - st.positionMs in 0L..999L

internal fun DazzitViewModel.onLocalPosition(fallback: LibraryTrack, position: Long, reportedDuration: Long) {
    val st = _uiState.value
    val track = st.activeTrack ?: fallback
    val duration = if (reportedDuration > 0) reportedDuration else track.durationMs
    listening.advance(track.id, position)
    if (!st.isPlaying || st.isMechanicalGatePending) {
        if (duration > 0L && st.durationMs != duration) _uiState.update { it.copy(durationMs = duration) }
        return
    }
    if (Thread.currentThread() === localEngine.playbackThread && directUsbId() == null) {
        localEngine.mainRoutes?.onAndroid(
            androidMainPorts(),
            available = { audioProbe.outputDevices().mapTo(mutableSetOf()) { it.id } },
            usbConnected = usbProbe::isConnected,
        )
    }
    // Account for every delta, even between background position updates.
    scrobbleManager.onPositionProgress(track, position, duration)
    if (!hostStartPending && !guestStartPending && skipHiddenPosition(st, position, duration)) return
    if (position > 0) {
        if (st.widditPlayback.joined && widditPlays.heard(track.id)) countPlay(track)
        continueWithStation()
        prefetchUpcomingStreamTrack(position, duration)
    }
    val playback = PlaybackState.Playing(position, duration)
    corePlayer.updatePlaybackState(playback)
    _uiState.update {
        if (it.activeTrack?.id != track.id || !it.isPlaying || it.isMechanicalGatePending) it
        else it.copy(positionMs = position, durationMs = duration, playbackState = playback)
    }
    if ((guestStartPending || hostStartPending) && position > 0L) {
        val generation = Thread.currentThread()
        mainHandler.post {
            val live = _uiState.value
            if (generation !== localEngine.playbackThread || !live.isPlaying || live.activeTrack?.id != track.id) return@post
            if (hostStartPending && live.widditPlayback.onlineHost) {
                hostStartPending = false
                widditController.publishCommand()
            } else if (guestStartPending && guestSelection == selectionId && live.widditPlayback == WidditPlayback.GUEST_CONTROL) {
                guestStartPending = false
                guestRequest?.let { item ->
                    val index = widditController.state.value.room?.typedSharedQueue()?.indexOf(item) ?: -1
                    if (index >= 0) widditController.removeFromSharedQueue(index)
                }
                guestRequest = null
                publishGuestCommand()
            }
        }
    }
    syncMediaSession(force = false)
    persistPlaybackCheckpoint(force = false)
}

internal fun DazzitViewModel.postPlaybackCompletion() {
    val generation = Thread.currentThread()
    mainHandler.post {
        if (generation !== localEngine.playbackThread || outgoing.get() != null || castActive) return@post
        if (bufferingAdvance) return@post markQueueStopped()
        if (!_uiState.value.isPlaying) return@post
        unreadable.reset()
        val refusal = songReader?.refusal()
        if (refusal != null) {
            if (recoverSharedTrack(selectionId)) return@post
            markQueueStopped()
            setTransientStatus(playbackFailureMessage(refusal, PlaybackAuthOutcome.GUEST))
        } else if (streamJob?.isActive == true) markQueueStopped() else onTrackFinished()
    }
}

internal fun DazzitViewModel.postPlaybackFailure(failure: app.dazzit.player.hardware.PlaybackFailure) {
    mainHandler.post {
        val state = _uiState.value
        val track = state.activeTrack ?: return@post
        if (!failure.appliesTo(localEngine.playbackThread, track.id, state.isPlaying || bufferingAdvance) ||
            outgoing.get() != null || castActive) return@post
        if (failure.outputLost) {
            if (bufferingAdvance) return@post markQueueStopped()
            pauseForOutputLoss()
            return@post
        }
        listening.flush()
        persistPlaybackCheckpoint(force = true)
        clearDirectFacts()
        val message = songReader?.refusal()?.let { playbackFailureMessage(it, PlaybackAuthOutcome.GUEST) }
            ?: if (track.videoId != null) "Stream stopped. Try again." else failure.message
        appendProbeLog("Playback error: $message")
        corePlayer.updatePlaybackState(PlaybackState.Stopped)
        _uiState.update {
            it.copy(
                isPlaying = false,
                playbackState = PlaybackState.Stopped,
                directDsdPath = if (track.codec.isDsd()) "Stopped" else null,
                usbLockedRateHz = null,
                statusEvent = statusMessage(message),
            )
        }
        if (streamJob?.isActive != true && !recoverSharedTrack(selectionId) && failure.decoder) skipUnreadable(track)
        syncMediaSession(force = true)
    }
}

internal fun DazzitViewModel.skipUnreadable(track: LibraryTrack) {
    val settings = _uiState.value.settings
    if (track.videoId != null || ServerLinks.isServerTrack(track.id) || castActive || outgoing.get() != null ||
        settings.tierBUsbExclusiveEnabled || _uiState.value.stopAfterTrackId == track.id) return
    if (unreadable.canAdvanceFrom(track.id)) advancePlayback(manual = true, failedTrack = track)
}
