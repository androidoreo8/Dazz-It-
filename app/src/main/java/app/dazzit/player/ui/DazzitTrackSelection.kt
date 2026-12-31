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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun DazzitViewModel.choose(
    requested: LibraryTrack,
    history: Boolean,
    switching: Boolean,
    bypassMechanicalGate: Boolean = false,
    remotePosition: Long = 0L,
    queueAdvance: Boolean = false,
) {
    // A new selection invalidates any official-player offer left by a previous
    // track's refusal, on every path (including early/local returns below).
    beginTrackSelection()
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
    streamJob?.cancel()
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
                if (generation == permissionGeneration) {
                    awaitingPermission = false
                    askedOnOpen = true
                    choose(track, history, switching, bypassMechanicalGate, remotePosition, queueAdvance)
                }
            }
            return
        }
    }
    // USB permission can re-enter choose(). Consume the saved position
    // only once the request can proceed to playback.
    resumeSource = restoredCheckpointPendingStartMs
        ?.takeIf { !switching && _uiState.value.activeTrack?.id == track.id }
        ?.let { track.id to it }
    restoredCheckpointPendingStartMs = null
    val options = _uiState.value.streaming
    fun play(chosen: LibraryTrack, reader: ReadAhead? = null) {
        if (route != null) {
            if (route !== outgoing.get()) { reader?.close(); return }
            routeToDac(chosen, if (switching) _uiState.value.positionMs else remotePosition, reader)
            return
        }
        if (switching) resumeSource = chosen.id to _uiState.value.positionMs
        if (!_uiState.value.localOnly && !options.mixed && !switching) {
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
        playPrepared(chosen, history, reader, bypassMechanicalGate)
    }
    // Bypass saved online replacements and stream resolution for local copies.
    if (state.localOnly) return play(track)
    if (ServerLinks.isServerTrack(track.id)) {
        val ref = ServerLinks.parse(track.id)
        if (ref == null || state.settings.resolveServer(ref) == null) {
            return setTransientStatus("Reconnect your music server in Settings")
        }
        if (track.codec.isDsd()) return setTransientStatus("Open DSD files from local storage")
        // The player sees a stable identifier. Only ServerBytes opens authenticated requests.
        return play(track.copy(uri = Uri.parse(track.id), coverUrl = "", videoId = null))
    }
    val replacement = replacements.getString(track.id, null)
    if (replacement != null || (app.dazzit.player.stream.isCatalogOnlyTrackId(track.id) &&
            track.uri == null && track.videoId == null)) {
        val spotifyTrackId = track.id.removePrefix("spotify:")
        _uiState.update {
            it.copy(transientStatus = "Finding a match…", smartDjActive = false, streamOpenExternalVideoId = null)
        }
        streamJob = viewModelScope.launch {
            var reader: ReadAhead? = null
            val failures = MatchFailures()
            val matched = try {
                withContext(Dispatchers.IO) {
                    val local = if (replacement == null) localMatch(track) else null
                    if (local != null) {
                        local
                    } else {
                        val candidates = if (replacement != null) listOf(track.copy(
                            id = "yt:$replacement", videoId = replacement, uri = null, streamUnavailable = false,
                        )) else app.dazzit.player.stream.rankedMatches(track, findMatches(track, failures))
                        candidates.take(3).firstNotNullOfOrNull { ytTrack ->
                            try {
                                songs.prepare(
                                    ytTrack.copy(coverUrl = ytTrack.coverUrl.ifBlank { track.coverUrl }),
                                    options, coroutineContext, musicLogin.session,
                                ) { reader = it }
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Exception) {
                                failures.record(e)
                                reader?.close()
                                reader = null
                                null
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                reader?.close()
                throw e
            } catch (e: Exception) {
                failures.record(e)
                reader?.close()
                null
            }
            if (matched == null && (failures.connectionFailed || app.dazzit.player.stream.isOffline(getApplication()))) {
                reader?.close()
                setTransientStatus("No connection. Try again when you're online.")
                return@launch
            }
            if (matched == null) {
                reader?.close()
                app.dazzit.player.core.UnavailableTracksStore.markUnavailable(getApplication(), track.id, track.videoId)
                _uiState.update { it.copy(transientStatus = "No local or stream match for ${track.title}") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    transientStatus = if (matched.videoId == null) "Playing local match" else "Streaming match",
                    streamOpenExternalVideoId = null,
                )
            }
            app.dazzit.player.core.UnavailableTracksStore.clearAvailable(getApplication(), track.id, track.videoId)
            if (matched.videoId == null) reader?.close()
            if (matched.videoId != null) refreshSavedSongCount()
            play(matched.copy(id = track.id), reader.takeIf { matched.videoId != null })
            if (track.id.startsWith("spotify:")) resolveSpotifyCanvasForTrack(matched, explicitSpotifyTrackId = spotifyTrackId)
        }
        return
    }
    if (track.id.startsWith("byos:")) {
        streamJob = viewModelScope.launch {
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
                setTransientStatus(e.message ?: "Catalog track unavailable")
            } finally {
                pending?.close()
            }
        }
        return
    }
    if (track.videoId == null) return play(track)
    _uiState.update {
        it.copy(transientStatus = "Loading song…", smartDjActive = false, streamOpenExternalVideoId = null)
    }
    streamJob = viewModelScope.launch {
        var reader: ReadAhead? = null
        val prepared = try {
            withContext(Dispatchers.IO) {
                val local = if (options.preferLocal && !switching) localMatch(track) else null
                local ?: songs.prepare(track, options, coroutineContext, musicLogin.session) { reader = it }.let { ready ->
                    if (options.preferLocal && !switching && track.durationMs <= 0)
                        localMatch(ready) ?: ready else ready
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            reader?.close()
            throw e
        } catch (failure: Exception) {
            reader?.close()
            // Fallback: verify local library & enabled addon sources before declaring missing.
            val localFallback = withContext(Dispatchers.IO) { runCatching { localMatch(track) }.getOrNull() }
            if (localFallback != null) {
                app.dazzit.player.core.UnavailableTracksStore.clearAvailable(getApplication(), track.id, track.videoId)
                _uiState.update { it.copy(transientStatus = "Playing local", streamOpenExternalVideoId = null) }
                play(localFallback, null)
                return@launch
            }
            if (app.dazzit.player.stream.isOffline(getApplication()) ||
                app.dazzit.player.stream.isConnectionTrouble(failure)) {
                setTransientStatus("Couldn't reach the song. Check your connection and try again.")
                return@launch
            }
            // Report the resolver's actual failure. Only a positively confirmed
            // unavailable track is marked/dropped; sign-in refusals and unknown
            // or no-stream failures may be transient, so keep the track queued
            // and unmarked for a later retry. (The old addon probe never queried
            // this track, so its "metadata found in addon" claim was false.)
            val action = app.dazzit.player.stream.streamFailureAction(failure)
            val drop = app.dazzit.player.stream.streamFailureDropsTrack(action)
            if (drop) {
                app.dazzit.player.core.UnavailableTracksStore.markUnavailable(getApplication(), track.id, track.videoId)
            }
            val msg = app.dazzit.player.stream.streamFailureMessage(action)
            // Offer (never auto-launch) the official player for this exact track.
            // The queue entry is retained above unless positively confirmed.
            val externalId = app.dazzit.player.stream.officialYouTubeVideoId(track.videoId)
            _uiState.update { st ->
                st.copy(
                    queue = if (drop) st.queue.filterNot { it.id == track.id || (track.videoId != null && it.videoId == track.videoId) } else st.queue,
                    upNextQueue = if (drop) st.upNextQueue.filterNot { it.id == track.id || (track.videoId != null && it.videoId == track.videoId) } else st.upNextQueue,
                    transientStatus = msg,
                    streamOpenExternalVideoId = externalId,
                )
            }
            return@launch
        }
        _uiState.update {
            it.copy(
                transientStatus = if (prepared.videoId == null) "Playing local" else null,
                streamOpenExternalVideoId = null,
            )
        }
        if (prepared.videoId == null) reader?.close()
        if (prepared.videoId != null) refreshSavedSongCount()
        play(prepared, reader.takeIf { prepared.videoId != null })
    }
}

/**
 * Production entry transition for a new track selection: any official-player
 * offer from a previous track's refusal is stale and must be dropped before
 * status updates or early returns can show it against the new track.
 */
internal fun DazzitViewModel.beginTrackSelection() {
    _uiState.update { it.copy(streamOpenExternalVideoId = null) }
}

/**
 * Records that a refused stream may be opened in the official YouTube app.
 * Offer only: nothing launches until the user taps the status-pill action.
 */
internal fun DazzitViewModel.offerOfficialYouTubeFallback(videoId: String?) {
    val id = app.dazzit.player.stream.officialYouTubeVideoId(videoId) ?: return
    _uiState.update { it.copy(streamOpenExternalVideoId = id) }
}

/**
 * User-initiated official-player fallback. Opens the official YouTube Music
 * watch page for the offered track; Dazz It! queue, active track and playing
 * state are untouched and no native playback is claimed — the status says so.
 */
internal fun DazzitViewModel.openStreamInYouTube() {
    val url = app.dazzit.player.stream.officialYouTubeWatchUrl(_uiState.value.streamOpenExternalVideoId)
        ?: return
    _uiState.update { st ->
        st.copy(
            streamOpenExternalVideoId = null,
            transientStatus = "Opening in YouTube Music — this track plays there, not in Dazz It!",
        )
    }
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
) {
    permissionGeneration++
    awaitingPermission = false
    pendingNative = null
    _uiState.update { it.copy(nativePrompt = false) }
    val settings = _uiState.value.settings
    if (track.codec.isDsd() && settings.dsdOutputMode == DsdOutputMode.NATIVE_RAW) {
        val device = usbProbe.playbackDeviceId()
        if (!settings.tierBUsbExclusiveEnabled || device == null || device != approvedDac || !usbProbe.hasPlaybackPermission(device)) {
            val retryPosition = resumeSource?.takeIf { it.first == track.id }?.second
            stopAndReset()
            restoredCheckpointPendingStartMs = retryPosition
            val reason = when {
                !settings.tierBUsbExclusiveEnabled -> "Enable Direct USB in Settings."
                device == null -> "Connect one USB DAC or select Automatic."
                else -> null
            }
            if (reason == null && device != null) pendingNative = track to device
            _uiState.update { it.copy(activeTrack = track, nativePrompt = reason == null,
                directDsdPath = "Native DSD pending", dsdReport = reason,
                transientStatus = reason ?: "Confirm exclusive USB") }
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
        extras = stateSnapshot.dspExtras(),
    )
    val strictNative = isDsdSource && dsdMode == DsdOutputMode.NATIVE_RAW
    val allowTierA = !strictNative && stateSnapshot.settings.tierABitPerfectEnabled &&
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
                transientStatus = "Locking ${track.format.formatted()}...",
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
                        usbSupportedRatesHz = tierBPrep.supportedRatesHz.ifEmpty { st.usbSupportedRatesHz },
                        usbLockedRateHz = tierBPrep.lockedRateHz,
                        usbSelectedAltSummary = tierBPrep.selectedAlt?.let { alt ->
                            "alt ${alt.altSetting} · ${alt.bitResolution}b/${alt.subslotBytes}B"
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
                    usbSupportedRatesHz = tierBPrep.supportedRatesHz.ifEmpty { st.usbSupportedRatesHz },
                    usbLockedRateHz = tierBPrep.lockedRateHz,
                    usbSelectedAltSummary = tierBPrep.selectedAlt?.let { alt ->
                        "alt ${alt.altSetting} · ${alt.bitResolution}b/${alt.subslotBytes}B"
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

    resolveSpotifyCanvasForTrack(track)
    startPreparedTrack(
        track = track,
        tierA = tierA,
        observedFacts = observedFacts,
        bypassMechanicalGate = bypassMechanicalGate,
    )
}
