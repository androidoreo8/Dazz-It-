package app.dazzit.player.ui

import app.dazzit.player.stream.*
import android.net.Uri
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.GaplessPolicy
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.RenegotiationStateMachine
import app.dazzit.player.core.TrackSource
import app.dazzit.player.core.TrackTransitionPlan
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.stream.server.ServerBytes
import app.dazzit.player.stream.server.ServerLinks
import app.dazzit.player.stream.server.resolveServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Carries a deck's play/pause choice across asynchronous preparation. */
internal class DeckLoad(
    val track: LibraryTrack,
    resume: Boolean,
    val forward: Boolean = true,
    var startPositionMs: Long? = null,
    val shared: Boolean = false,
    val roomSync: Boolean = false,
    val guestRequest: app.dazzit.player.integrations.widdit.WidditQueueItem? = null,
) {
    private val requested = androidx.compose.runtime.mutableStateOf(resume)
    var resume: Boolean
        get() = requested.value
        set(value) { requested.value = value }
}

internal data class NativeRequest(val track: LibraryTrack?, val deviceId: Int, val load: DeckLoad? = null) {
    fun approvedLoad(accepted: Boolean): DeckLoad? = if (accepted) load else null
}

internal fun DazzitViewModel.choose(
    requested: LibraryTrack,
    history: Boolean,
    switching: Boolean,
    bypassMechanicalGate: Boolean = false,
    remotePosition: Long = 0L,
    queueAdvance: Boolean = false,
    consumed: QueueConsumption? = null,
    deckLoad: DeckLoad? = null,
    automatic: Boolean = false,
) {
    val policy = _uiState.value.widditPlayback
    if (policy == WidditPlayback.OFFLINE_GUEST) return
    if (policy.onlineGuest && (automatic || policy == WidditPlayback.GUEST && deckLoad?.startPositionMs == null)) return
    // A new selection invalidates any official-player offer left by a previous
    // track's refusal, on every path (including early/local returns below).
    beginTrackSelection()
    if (awaitingPermission) {
        permissionGeneration++
        awaitingPermission = false
    }
    if (pendingNative?.track != null) {
        pendingNative = null
        _uiState.update { it.copy(nativePrompt = false) }
    }
    this.deckLoad = deckLoad
    val selection = selectionId
    sharedSelection = selection.takeIf { policy.onlineHost && deckLoad?.shared == true }
    hostStartPending = false
    guestRequest = deckLoad?.guestRequest
    guestSelection = selection.takeIf {
        policy == WidditPlayback.GUEST_CONTROL && deckLoad?.startPositionMs == null && !switching
    }
    guestStartPending = false
    val attempt = musicLogin.capture(songs)
    val state = _uiState.value
    val track = if (state.allowsPlayback(requested)) requested else {
        state.localCandidates().firstOrNull {
            it.id == requested.id || (requested.videoId != null && it.videoId == requested.videoId)
        } ?: return setTransientStatus("Switch to Mixed to play online tracks")
    }
    if (castActive) return castTrack(track, history, switching)
    val route = outgoing.get()
    if (route?.closed == true) {
        setTransientStatus("Disconnect the offline receiver first.")
        return
    }
    if (route != null && !route.playerRoute && routeToDac(track)) return
    abandonRecapPreview()
    stopDacIt()
    pcmReceiverOutput.stop()
    if (_uiState.value.receiverSnapshot.connectedPeerName != null) {
        receiverServer.disconnectPeer("Switched to local playback")
    }
    renegotiationJob?.cancel()
    cancelMechanicalGate()
    val settings = _uiState.value.settings
    if (route == null && !track.isReferenceTone &&
        settings.usbPolicy.promptAtPlayback(settings.tierBUsbExclusiveEnabled, visible) &&
        !(track.codec.isDsd() && settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) &&
        !awaitingPermission && !askedOnOpen
    ) {
        val id = usbProbe.playbackDeviceId()
        if (id != null && !usbProbe.hasPlaybackPermission(id)) {
            askedOnOpen = true
            awaitingPermission = true
            val generation = permissionGeneration
            usbProbe.requestPlaybackPermission {
                if (generation == permissionGeneration && selection == selectionId) {
                    awaitingPermission = false
                    askedOnOpen = true
                    if (attempt.current || track.canPlayOffline()) {
                        choose(track, history, switching, bypassMechanicalGate, remotePosition, queueAdvance, consumed, deckLoad, automatic)
                    } else {
                        playbackQueue.onStreamFailure(track, consumed)
                        if (bufferingAdvance) markQueueStopped()
                    }
                }
            }
            return
        }
    }
    if (policy.onlineGuest) widditPersonalQueue?.markTouched()
    // USB permission can re-enter choose(). Consume the saved position
    // only once the request can proceed to playback.
    resumeSource = restoredCheckpointPendingStartMs
        ?.takeIf { !switching && _uiState.value.activeTrack?.id == track.id }
        ?.let { track.id to it }
    restoredCheckpointPendingStartMs = null
    val options = _uiState.value.streaming
    var handedToPlayer = false
    fun launchPreparation(block: suspend kotlinx.coroutines.CoroutineScope.() -> Unit) = viewModelScope.launch {
        try {
            block()
        } finally {
            // All attempts (preload, resolver retries and local fallback) share this selection.
            // A cancelled, superseded job must never stop the replacement.
            if (!handedToPlayer && selectionId == selection && bufferingAdvance &&
                !(deckLoad?.shared == true && sharedSelection == null)
            ) markQueueStopped()
        }
    }
    fun play(chosen: LibraryTrack, reader: ReadAhead? = null, checkStart: () -> Boolean = { true }) {
        if (route != null) {
            if (route !== outgoing.get()) { reader?.close(); return }
            routeToDac(chosen, if (switching) _uiState.value.positionMs else remotePosition, reader)
            return
        }
        if (switching) resumeSource = chosen.id to _uiState.value.positionMs
        if (!_uiState.value.localOnly && !options.mixed && !switching && deckLoad?.startPositionMs == null && deckLoad?.shared != true) {
            _uiState.update { state ->
                val tail = state.upNextQueue.filter { (it.videoId == null) == (track.videoId == null) }
                state.copy(upNextQueue = tail, smartDjUpcoming = tail)
            }
        }
        if (queueAdvance && reader != null && chosen.cueStartMs == 0L &&
            automixBridge.isEnabled() && app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(getApplication()) &&
            reader.introCueMs in 1L..(chosen.durationMs - 2_000L) && resumeSource == null
        ) {
            resumeSource = chosen.id to reader.introCueMs
        }
        playPrepared(chosen, history, reader, bypassMechanicalGate, checkStart)
        handedToPlayer = true
    }
    // Bypass saved online replacements and stream resolution for local copies.
    if (state.localOnly || track.isOfflineDownload()) return play(track)
    if (ServerLinks.isServerTrack(track.id)) {
        val ref = ServerLinks.parse(track.id)
        if (ref == null || state.settings.resolveServer(ref) == null) {
            if (!recoverSharedTrack(selection) && bufferingAdvance) markQueueStopped()
            return setTransientStatus("Reconnect your music server in Settings")
        }
        if (track.codec.isDsd()) {
            if (!recoverSharedTrack(selection) && bufferingAdvance) markQueueStopped()
            return setTransientStatus("Open DSD files from local storage")
        }
        // The player sees a stable identifier. Only ServerBytes opens authenticated requests.
        return play(track.copy(uri = Uri.parse(track.id), coverUrl = "", videoId = null))
    }
    val replacement = savedMatchId(track)
    val preloads = streamPreloads
    val videoId = effectiveVideoId(track, replacement)
    val streamKey = videoId ?: track.id
    if (!automatic) preloads.refusals.remove(streamKey)
    val playbackSession = attempt.session
    fun stopGuestPlayback() {
        val live = _uiState.value
        if (!live.widditPlayback.onlineGuest) return
        if (live.isPlaying) live.activeTrack?.let { pauseMain(it, live) } ?: markQueueStopped()
    }
    fun stopOnlineAttempt(message: String, reader: ReadAhead? = null) {
        reader?.close()
        if (recoverSharedTrack(selection)) return
        if (_uiState.value.widditPlayback.onlineGuest) stopGuestPlayback()
        else {
            playbackQueue.onStreamFailure(track, consumed)
            if (automatic && _uiState.value.isPlaying) markQueueStopped()
        }
        _uiState.update { it.withStreamFailure(StreamFailureAction.UNKNOWN, videoId, message) }
    }
    fun stalePreparation(reader: ReadAhead?): Boolean {
        val message = if (!attempt.current || streamPreloads !== preloads) "YouTube account changed. Try again."
            else if (attempt.cacheGeneration != songs.epoch) "Cache cleared. Try again."
            else reader?.refusal()?.let { playbackFailureMessage(it, PlaybackAuthOutcome.GUEST) } ?: return false
        stopOnlineAttempt(message, reader)
        return true
    }
    fun cancelled(reader: ReadAhead?) {
        reader?.close()
        if (selection == selectionId && !stalePreparation(null)) playbackQueue.onStreamFailure(track, consumed)
    }
    suspend fun localOrStop(message: String) {
        val local = withContext(Dispatchers.IO) { localMatch(if (replacement == null) track else track.copy(videoId = replacement)) }
        if (stalePreparation(null)) return
        if (local != null) play(local) else stopOnlineAttempt(message)
    }
    suspend fun usePreload(): Boolean {
        if (!automatic) return false
        val probe = preloads.running[streamKey]
        if (probe != null) {
            waitingAdvance = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
            probe.waiting = true
            try {
                probe.job.join()
            } catch (e: kotlinx.coroutines.CancellationException) {
                probe.job.cancel()
                throw e
            } finally {
                probe.waiting = false
                if (waitingAdvance === kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]) waitingAdvance = null
            }
        }
        if (stalePreparation(null)) return true
        // Trouble that may pass, or a source that can't be buffered early, still gets a normal try.
        val message = preloads.refusals[streamKey]
        if (message != null) {
            localOrStop(message)
            return true
        }
        if (probe?.job?.isCancelled == true) throw kotlinx.coroutines.CancellationException()
        val deck = streamDeck.get()?.takeIf {
            it.scope === preloads.scope && it.track.id == track.id && it.track.videoId == videoId
        } ?: return false // A URL-only preload is reused by prepare().
        if (!streamDeck.compareAndSet(deck, null)) return false
        val reader = deck.claim()
        if (deck.progressive && reader == null) return false
        if (!stalePreparation(reader)) play(deck.track, reader) { !stalePreparation(reader) }
        return true
    }
    if (replacement != null || (app.dazzit.player.stream.isCatalogOnlyTrackId(track.id) &&
            track.uri == null && track.videoId == null)) {
        _uiState.update {
            it.copy(statusEvent = statusMessage("Finding a match…"), smartDjActive = it.smartDjActive && deckLoad?.shared == true)
        }
        streamJob = launchPreparation launch@{
            var reader: ReadAhead? = null
            val failures = MatchFailures()
            val matched = try {
                if (usePreload()) return@launch
                withContext(Dispatchers.IO) {
                    val local = if (replacement == null) localMatch(track) else null
                    if (local != null) {
                        local
                    } else {
                        val candidates = if (replacement != null) listOf(track.copy(
                            id = "yt:$replacement", videoId = replacement, uri = null, streamUnavailable = false,
                        )) else app.dazzit.player.stream.rankedMatches(track, findMatches(track, failures, attempt))
                        candidates.take(3).firstNotNullOfOrNull { ytTrack ->
                            attempt.checkCache()
                            try {
                                songs.prepare(
                                    ytTrack.copy(coverUrl = ytTrack.coverUrl.ifBlank { track.coverUrl }),
                                    options, coroutineContext, attempt,
                                    onRefusal = readerRefusal(preloads, requireNotNull(ytTrack.videoId), streamKey),
                                ) { reader = it }
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Exception) {
                                reader?.close()
                                reader = null
                                failures.record(e)
                                null
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled(reader)
                throw e
            } catch (e: Exception) {
                if (stalePreparation(reader)) return@launch
                reader?.close()
                if (e.isTerminalProviderRefusal()) {
                    // A refused candidate says nothing about the original recording.
                    val message = playbackRefusalMessage(e, playbackSession, musicLogin.session)
                    preloads.refusals[streamKey] = message
                    if (_uiState.value.widditPlayback.onlineGuest) stopGuestPlayback()
                    else playbackQueue.onStreamFailure(track, consumed)
                    if (automatic || deckLoad?.shared == true) localOrStop(message) else setTransientStatus(message)
                    return@launch
                }
                failures.record(e)
                null
            }
            if (stalePreparation(reader)) return@launch
            if (matched == null) {
                reader?.close()
                // A failed search or candidate cannot establish that the original recording is gone.
                if (recoverSharedTrack(selection)) return@launch
                playbackQueue.onStreamFailure(track, consumed)
                setTransientStatus(if (failures.connectionFailed || isOffline(getApplication()))
                    "Couldn't reach the song. Try again later." else "No local or stream match for ${track.title}")
                return@launch
            }
            _uiState.update {
                it.copy(
                    statusEvent = playbackNote(if (matched.videoId == null) "Playing local match" else "Streaming match"),
                )
            }
            app.dazzit.player.core.UnavailableTracksStore.clearAvailable(getApplication(), track.id, track.videoId)
            if (matched.videoId == null) reader?.close()
            if (matched.videoId != null) refreshSavedSongCount()
            play(matched.copy(id = track.id), reader.takeIf { matched.videoId != null }) {
                matched.videoId == null || !stalePreparation(reader)
            }
        }
        return
    }
    if (track.id.startsWith("byos:")) {
        streamJob = launchPreparation launch@{
            var pending: ReadAhead? = null
            try {
                val (prepared, reader) = withContext(Dispatchers.IO) {
                    catalogs.prepare(track).also { pending = it.second }
                }
                play(prepared, reader)
                pending = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!recoverSharedTrack(selection)) setTransientStatus(e.message ?: "Catalog track unavailable")
            } finally {
                pending?.close()
            }
        }
        return
    }
    if (track.videoId == null) return play(track)
    _uiState.update {
        it.copy(statusEvent = statusMessage("Loading song…"), smartDjActive = it.smartDjActive && deckLoad?.shared == true)
    }
    streamJob = launchPreparation launch@{
        var reader: ReadAhead? = null
        val prepared = try {
            if (usePreload()) return@launch
            withContext(Dispatchers.IO) {
                val local = if (options.preferLocal && !switching) localMatch(track) else null
                local ?: songs.prepare(
                    track, options, coroutineContext, attempt,
                    onRefusal = readerRefusal(preloads, streamKey),
                ) { reader = it }.let { ready ->
                    val matched = if (options.preferLocal && !switching && track.durationMs <= 0)
                        localMatch(ready) else null
                    if (matched != null) {
                        // A downloaded file can retain a video ID but must not use the remote reader.
                        reader?.close()
                        reader = null
                    }
                    matched ?: ready
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            cancelled(reader)
            throw e
        } catch (failure: Exception) {
            if (stalePreparation(reader)) return@launch
            reader?.close()
            if (failure.isTerminalProviderRefusal()) {
                preloads.refusals[streamKey] = playbackRefusalMessage(failure, playbackSession, musicLogin.session)
            }
            // An offline copy can still play after the provider declined this request.
            val localFallback = withContext(Dispatchers.IO) {
                runCatching { localMatch(track) }.onFailure { it.throwIfCancelledOrRefused() }.getOrNull()
            }
            if (stalePreparation(null)) return@launch
            if (localFallback != null) {
                app.dazzit.player.core.UnavailableTracksStore.clearAvailable(getApplication(), track.id, track.videoId)
                _uiState.update { it.copy(statusEvent = playbackNote("Playing local")) }
                play(localFallback, null)
                return@launch
            }
            if (!failure.isTerminalProviderRefusal() && (isOffline(getApplication()) || isConnectionTrouble(failure))) {
                if (recoverSharedTrack(selection)) return@launch
                if (_uiState.value.widditPlayback.onlineGuest) stopGuestPlayback()
                else playbackQueue.onStreamFailure(track, consumed)
                setTransientStatus("Couldn't reach the song. Check your connection and try again.")
                return@launch
            }
            // Report the resolver's actual failure. Only a positively confirmed
            // unavailable track is marked/dropped; sign-in refusals and unknown
            // or no-stream failures may be transient, so keep the track queued
            // and unmarked for a later retry. (The old addon probe never queried
            // this track, so its "metadata found in addon" claim was false.)
            val action = app.dazzit.player.stream.streamFailureAction(failure)
            if (streamFailureDropsTrack(action)) {
                app.dazzit.player.core.UnavailableTracksStore.markUnavailable(getApplication(), track.id, track.videoId)
            }
            if (recoverSharedTrack(selection)) return@launch
            if (_uiState.value.widditPlayback.onlineGuest) stopGuestPlayback()
            else playbackQueue.onStreamFailure(track, consumed, action)
            val message = playbackRefusalMessage(failure, playbackSession, musicLogin.session)
            _uiState.update { it.withStreamFailure(action, track.videoId, message) }
            return@launch
        }
        if (stalePreparation(reader)) return@launch
        _uiState.update {
            it.copy(
                statusEvent = playbackNote(if (prepared.videoId == null) "Playing local" else null),
            )
        }
        if (prepared.videoId == null) reader?.close()
        if (prepared.videoId != null) refreshSavedSongCount()
        play(prepared, reader.takeIf { prepared.videoId != null }) {
            prepared.videoId == null || !stalePreparation(reader)
        }
    }
}

/**
 * Production entry transition for a new track selection: any official-player
 * offer from a previous track's refusal is stale and must be dropped before
 * status updates or early returns can show it against the new track.
 */
internal fun DazzitViewModel.beginTrackSelection() {
    radioJob?.cancel()
    transportRevision++
    selectionId++
    streamJob?.cancel()
    _uiState.update { if (it.currentYouTubeOffer == null) it else it.copy(statusEvent = statusMessage(it.transientStatus)) }
}

internal fun DazzitUiState.withStreamFailure(
    action: StreamFailureAction,
    videoId: String?,
    message: String = streamFailureMessage(action),
): DazzitUiState {
    return copy(
        statusEvent = StatusEvent(message, officialYouTubeVideoId(videoId)?.let { YouTubeOffer(it, message) }),
    )
}

/** Consume only the action the user saw. A late or repeated tap must never open another track. */
internal fun DazzitViewModel.openStreamInYouTube(offer: YouTubeOffer) {
    val url = officialYouTubeWatchUrl(offer.videoId) ?: return
    val before = _uiState.getAndUpdate { st ->
        if (st.currentYouTubeOffer !== offer) st else st.copy(
            statusEvent = statusMessage("Opening in YouTube Music — this track plays there, not in Dazz It!"),
        )
    }
    if (before.currentYouTubeOffer !== offer) return
    runCatching {
        getApplication<android.app.Application>().startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }.onFailure {
        setTransientStatus("No YouTube app or browser found")
    }
}

private fun DazzitViewModel.playPrepared(
    track: LibraryTrack,
    recordInHistory: Boolean,
    reader: ReadAhead?,
    bypassMechanicalGate: Boolean = false,
    checkStart: () -> Boolean,
) {
    permissionGeneration++
    awaitingPermission = false
    pendingNative = null
    _uiState.update { it.copy(nativePrompt = false) }
    val settings = _uiState.value.settings
    if (track.codec.isDsd() && settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) {
        val device = usbProbe.playbackDeviceId()
        if (!settings.tierBUsbExclusiveEnabled || device == null || device != approvedDac || !usbProbe.hasPlaybackPermission(device)) {
            if (recoverSharedTrack(selectionId)) return
            val retryPosition = resumeSource?.takeIf { it.first == track.id }?.second
            val request = device?.let { NativeRequest(track, it, deckLoad) }
            stopAndReset()
            restoredCheckpointPendingStartMs = retryPosition
            val reason = when {
                !settings.tierBUsbExclusiveEnabled -> "Enable Direct USB in Settings."
                device == null -> "Connect one USB DAC or select Automatic."
                else -> null
            }
            if (reason == null) pendingNative = request
            _uiState.update { it.copy(activeTrack = track, nativePrompt = reason == null,
                directDsdPath = "Native DSD pending", dsdReport = reason,
                statusEvent = statusMessage(reason ?: "Confirm exclusive USB")) }
            return
        }
    }
    renegotiationJob?.cancel()
    listening.flush()
    val prevState = _uiState.value
    val prevTrack = prevState.activeTrack
    if (prevTrack != null && prevTrack.id != track.id) {
        if (recordInHistory) {
            recordPlayHistoryTrack(prevTrack)
        }
        maybeRememberCassetteSimulationPosition(prevTrack, prevState.positionMs, prevState.durationMs)
    }

    val prevWasPlayingReal = (prevState.isPlaying || prevState.playbackState is PlaybackState.RenegotiatingHardware) &&
        prevTrack != null &&
        !prevTrack.isReferenceTone &&
        !track.isReferenceTone
    val plan = GaplessPolicy.planTransition(prevTrack?.format, track.format)

    serverBytes?.close()
    serverBytes = null
    songReader?.close()
    songReader = null
    localEngine.stop()
    songReader = reader

    val source = track.videoId?.let { TrackSource.YouTubeMusic(it) } ?: TrackSource.LocalFile(path = track.uri?.toString() ?: track.title, codec = track.codec)
    corePlayer.loadSource(source, track.format)

    val stateSnapshot = _uiState.value
    playbackDsp.apply(stateSnapshot, stateSnapshot.settings, track)
    val dsdMode = stateSnapshot.settings.dsdOutputMode
    val isDsdSource = track.codec.isDsd() && track.format.bitDepth == 1
    val decimatingRequested = isDsdSource && dsdMode == DsdOutputMode.PCM_DECIMATE
    corePlayer.setDsdDecimating(decimatingRequested)
    val hardwareTargetFormat = hardwareTargetFormatFor(track, stateSnapshot.settings)
    val dspChangesAudio = stateSnapshot.soundDialActive() || DspChainComposer.changesAudio(
        peqEnabled = stateSnapshot.audible().eqEnabled,
        peqPreset = stateSnapshot.audible().eqPreset,
        extras = stateSnapshot.dspExtras(stateSnapshot.audible().settings, track),
    )
    val strictNative = isDsdSource && dsdMode == DsdOutputMode.NATIVE_RAW
    // A refused Direct USB clock must fall back to the ordinary Android mixer.
    val directPcm = !isDsdSource && !track.isReferenceTone &&
        stateSnapshot.settings.tierBUsbExclusiveEnabled && usbProbe.playbackDeviceId() != null
    val allowTierA = !directPcm && !strictNative && stateSnapshot.settings.tierABitPerfectEnabled &&
        track.codec.isLossless() &&
        !dspChangesAudio &&
        !decimatingRequested &&
        stateSnapshot.volume >= 0.995f

    if (prevWasPlayingReal && plan == TrackTransitionPlan.RENEGOTIATE_FORMAT) {
        corePlayer.beginFormatRenegotiation(hardwareTargetFormat)
        _uiState.update {
            it.copy(
                activeTrack = track,
                durationMs = track.durationMs,
                positionMs = 0L,
                isPlaying = false,
                playbackState = PlaybackState.RenegotiatingHardware(hardwareTargetFormat),
                statusEvent = playbackNote("Locking ${track.format.formatted()}..."),
                isMiniplayerVisible = true,
            )
        }

        resolveSpotifyCanvasForTrack(track)
        syncMediaSession(force = true)

        renegotiationJob = viewModelScope.launch {
            val tierBPrep = if (!strictNative && stateSnapshot.settings.tierBUsbExclusiveEnabled &&
                stateSnapshot.usbDacName != null
            ) {
                withContext(Dispatchers.IO) {
                    // Read-only query during preparation; never detach snd-usb-audio until the direct sink opens.
                    usbProbe.prepareConnectedDacForFormat(
                        wantFormat = track.format,
                        lockClockWithTakeover = false,
                        isDsd = isDsdSource,
                        dsdMode = dsdMode,
                    )
                }
            } else null
            if (tierBPrep != null) {
                _uiState.update { st ->
                    st.copy(
                        usbDacInfo = tierBPrep.dacInfo,
                        usbSupportedRatesHz = tierBPrep.supportedRatesHz,
                        usbLockedRateHz = tierBPrep.lockedRateHz.takeIf { tierBPrep.clockVerified },
                        usbSelectedAltSummary = tierBPrep.selectedAlt?.let { alt ->
                            "alt ${alt.altSetting}, ${alt.bitResolution}b/${alt.subslotBytes}B"
                        },
                    )
                }
            }
            val tierA = if (allowTierA) {
                withTimeoutOrNull(RenegotiationStateMachine.RENEGOTIATION_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        audioProbe.negotiateTierABitPerfect(hardwareTargetFormat, allowBitPerfect = true)
                    }
                }
            } else null
            val fallbackFacts = audioProbe.observeActiveOutputFacts(hardwareTargetFormat)
            val observedFacts = if (tierA != null) {
                // The mixer accepted the request, but the new AudioTrack has not played yet.
                val pending = tierA.facts.copy(verification = app.dazzit.player.core.Verification.ASSUMED)
                corePlayer.completeHardwareLock(pending)
                pending
            } else {
                audioProbe.clearPreferredMixerIfBitPerfect()
                if (allowTierA) {
                    corePlayer.failHardwareRenegotiation(
                        fallbackAvailable = true,
                        fallbackFacts = fallbackFacts,
                    )
                } else {
                    corePlayer.completeHardwareLock(fallbackFacts)
                }
                fallbackFacts
            }
            if (!checkStart()) {
                songReader = null
                markQueueStopped()
                return@launch
            }
            startPreparedTrack(
                track = track,
                tierA = tierA,
                observedFacts = observedFacts,
                bypassMechanicalGate = bypassMechanicalGate,
            )
        }
        return
    }

    if (!strictNative && !track.isReferenceTone &&
        stateSnapshot.settings.tierBUsbExclusiveEnabled &&
        stateSnapshot.usbDacName != null
    ) {
        // Read-only query during preparation; never detach snd-usb-audio until the direct sink opens.
        val tierBPrep = usbProbe.prepareConnectedDacForFormat(
            wantFormat = track.format,
            lockClockWithTakeover = false,
            isDsd = isDsdSource,
            dsdMode = dsdMode,
        )
        if (tierBPrep != null) {
            _uiState.update { st ->
                st.copy(
                    usbDacInfo = tierBPrep.dacInfo,
                usbSupportedRatesHz = tierBPrep.supportedRatesHz,
                usbLockedRateHz = tierBPrep.lockedRateHz.takeIf { tierBPrep.clockVerified },
                    usbSelectedAltSummary = tierBPrep.selectedAlt?.let { alt ->
                        "alt ${alt.altSetting}, ${alt.bitResolution}b/${alt.subslotBytes}B"
                    },
                )
            }
        }
    }
    val tierA = if (!strictNative && !track.isReferenceTone) {
        audioProbe.negotiateTierABitPerfect(hardwareTargetFormat, allowTierA)
    } else null
    if (tierA == null) audioProbe.clearPreferredMixerIfBitPerfect()
    val observedFacts = tierA?.facts?.copy(verification = app.dazzit.player.core.Verification.ASSUMED)
        ?: audioProbe.observeActiveOutputFacts(hardwareTargetFormat)
    corePlayer.reportOutputFacts(observedFacts)

    if (!checkStart()) {
        songReader = null
        markQueueStopped()
        return
    }
    resolveSpotifyCanvasForTrack(track)
    startPreparedTrack(
        track = track,
        tierA = tierA,
        observedFacts = observedFacts,
        bypassMechanicalGate = bypassMechanicalGate,
    )
}
