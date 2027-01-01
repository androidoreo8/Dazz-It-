package app.dazzit.player.ui

import app.dazzit.player.stream.dacit.*
import app.dazzit.player.stream.*
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.TrackSource
import app.dazzit.player.hardware.PcmReceiverOutput
import kotlinx.coroutines.flow.update

internal fun DazzitViewModel.createReceiverListener(): Bpa1ReceiverServer.Listener = object : Bpa1ReceiverServer.Listener {
    private var lastStutter = -10000L
    override fun onTrackStart(
        track: Bpa1IncomingTrack,
        peerName: String,
        transport: Bpa1TransportMode,
    ) {
        renegotiationJob?.cancel()
        streamJob?.cancel()
        listening.flush()
        songReader?.close()
        songReader = null
        localEngine.stop()

        val rx = dacItRx.get()
        val room = rx?.options?.room != null
        val peerTrack = LibraryTrack(
            uri = rx?.coverUri,
            id = if (room) widditPeerSongId(track.title, track.artist, track.album, track.durationMs)
                else "peer:${peerName}:${track.startingSequence}:${android.os.SystemClock.elapsedRealtimeNanos()}",
            title = dacMetadata(track.title, "Incoming audio"),
            artist = if (track.artist == peerName) dacLabel(peerName, "Sender") else dacMetadata(track.artist, "Remote artist"),
            album = "${dacMetadata(track.album, "Remote album")}, ${transport.label}",
            codec = LocalCodec.FLAC,
            format = track.format,
            durationMs = track.durationMs,
            bitrateKbps = ((track.format.sampleRate * track.format.bitDepth * track.format.channels) / 1000),
        )
        val offset = rx?.offsetMs ?: 0L
        if (room) {
            widditPlays.prepare(peerTrack.id, continuation = true)
            listening.begin(peerTrack, offset)
        }
        val sourceId = when {
            rx?.lossy == true || rx?.sourceKind == 2 -> "adpcm:$peerName"
            rx?.sourceKind == 1 -> "unverified:$peerName"
            rx != null && (!rx.enhanced || transport == Bpa1TransportMode.DACIT_BT) -> "unverified:$peerName"
            else -> peerName
        }
        corePlayer.loadSource(TrackSource.PeerStream(sourceId), track.format)
        corePlayer.setDsdDecimating(false)
        corePlayer.updatePlaybackState(PlaybackState.Buffering)

        val stSnapshot = _uiState.value
        // Wait for the receiver's actual output before reattaching a microphone session.
        playbackDsp.apply(stSnapshot.copy(noiseSession = null), stSnapshot.settings, peerTrack)

        _uiState.update {
            it.copy(
                activeTrack = peerTrack,
                durationMs = track.durationMs,
                positionMs = offset,
                isPlaying = false,
                playbackState = PlaybackState.Buffering,
                outputStatus = corePlayer.currentStatus(),
                streamBufferMs = 0,
                streamTargetBufferMs = 480,
                outputUnderruns = 0,
                longestPacketGapMs = 0L,
                streamUnderruns = 0,
                streamSequenceGaps = 0,
                isMiniplayerVisible = true,
                statusEvent = playbackNote("Receiving ${if (dacItRx.get() != null) "DACIt" else "BPA1"}, ${track.format.formatted()}"),
            )
        }

        pcmReceiverOutput.startTrack(
            track = track,
            requireDirectUsb = rx?.exclusive == true,
            preferences = rx?.options?.preferences ?: LinkPreferences(),
            callbacks = object : PcmReceiverOutput.Callbacks {
                override fun onOutputFactsObserved(
                    facts: OutputFacts,
                    usbLockedRateHz: Int?,
                    usbAltSummary: String?,
                ) {
                    corePlayer.reportOutputFacts(facts)
                    _uiState.update { cur ->
                        cur.copy(
                            outputFacts = facts,
                            outputStatus = corePlayer.currentStatus(),
                            usbLockedRateHz = usbLockedRateHz,
                            usbSelectedAltSummary = usbAltSummary,
                        )
                    }
                    mainHandler.post { syncMediaSession(force = true) }
                }

                override fun onStreamTelemetry(
                    bufferedMs: Int,
                    targetMs: Int,
                    underruns: Int,
                    sequenceGaps: Int,
                    outputUnderruns: Int,
                    longestPacketGapMs: Long,
                ) {
                    corePlayer.reportStreamStats(bufferedMs, underruns)
                    val before = _uiState.value
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (before.offlineRoom != null && rx != null && dacItRx.get() === rx &&
                        now - lastStutter >= 5000 && !before.dacItSending) {
                        val reason = when {
                            underruns > before.streamUnderruns && outputUnderruns > before.outputUnderruns ->
                                "Widdit: input and output buffers ran dry"
                            underruns > before.streamUnderruns ->
                                if (before.dacItStatus == "Widdit, Local") "Widdit: local audio ran dry"
                                else "Widdit: audio arrived late"
                            outputUnderruns > before.outputUnderruns -> "Widdit: audio output underrun"
                            sequenceGaps > before.streamSequenceGaps -> "Widdit: missing audio packets"
                            else -> null
                        }
                        if (reason != null) {
                            lastStutter = now
                            setTransientStatus(reason)
                        }
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            streamBufferMs = bufferedMs,
                            streamTargetBufferMs = targetMs,
                            streamUnderruns = underruns,
                            streamSequenceGaps = sequenceGaps,
                            outputUnderruns = outputUnderruns,
                            longestPacketGapMs = longestPacketGapMs,
                        )
                    }
                }

                override fun onPlaybackPosition(positionMs: Long, durationMs: Long) {
                    val absolute = positionMs + offset
                    val duration = if (rx != null) _uiState.value.durationMs else durationMs
                    val active = _uiState.value.activeTrack
                    if (room && (dacItRx.get() !== rx || active?.id != peerTrack.id)) return
                    if (room && positionMs > 0L) {
                        if (widditPlays.heard(peerTrack.id)) countPlay(peerTrack)
                        listening.advance(peerTrack.id, absolute)
                    }
                    if (active != null && active.id.startsWith("peer:")) {
                        scrobbleManager.onPositionProgress(active, absolute, duration)
                    }
                    if (skipHiddenPosition(_uiState.value, absolute, duration)) return
                    val playingState = PlaybackState.Playing(absolute, duration)
                    corePlayer.updatePlaybackState(playingState)
                    _uiState.update { cur ->
                        if (cur.activeTrack?.id?.startsWith("peer:") == true) {
                            cur.copy(
                                positionMs = absolute,
                                durationMs = duration,
                                isPlaying = true,
                                playbackState = playingState,
                            )
                        } else {
                            cur
                        }
                    }
                    mainHandler.post { syncMediaSession(force = false) }
                }

                override fun onPrimedStateChanged(primed: Boolean) {
                    val nextState = if (primed) {
                        PlaybackState.Playing(_uiState.value.positionMs, track.durationMs)
                    } else {
                        PlaybackState.Buffering
                    }
                    corePlayer.updatePlaybackState(nextState)
                    _uiState.update { cur ->
                        if (cur.activeTrack?.id?.startsWith("peer:") == true) {
                            cur.copy(
                                isPlaying = primed,
                                playbackState = nextState,
                            )
                        } else {
                            cur
                        }
                    }
                    mainHandler.post { syncMediaSession(force = true) }
                    val activePeer = _uiState.value.activeTrack
                    if (activePeer != null && activePeer.id.startsWith("peer:")) {
                        if (primed) {
                            scrobbleManager.onTrackSelected(activePeer, track.durationMs)
                        }
                        discordClient.onPlaybackChanged(
                            track = activePeer,
                            playing = primed,
                            posMs = _uiState.value.positionMs,
                            durMs = track.durationMs,
                        )
                    }
                }

                override fun onError(message: String) {
                    if (rx != null) mainHandler.post {
                        if (dacItRx.get() === rx) {
                            if (rx.options?.room != null) stopDacIt() else receiverLost(rx, "Receiver playback failed")
                        }
                    }
                    appendProbeLog("Receiver playback failed")
                    _uiState.update { state ->
                        if (state.activeTrack?.id != peerTrack.id) state
                        else state.copy(isPlaying = false, playbackState = PlaybackState.Stopped, statusEvent = statusMessage("Receiver playback failed"))
                    }
                }
            },
        )
    }

    override fun onPacket(bytes: ByteArray, header: Bpa1Protocol.Bpa1Header) {
        check(pcmReceiverOutput.pushFrame(bytes) == header.payloadBytes / header.slotBytes) { "Receiver rejected PCM" }
    }

    override fun awaitDrain(): Boolean = pcmReceiverOutput.awaitDrain()

    override fun onTrackEnd() {
        val state = _uiState.value
        if (state.widditPlayback == WidditPlayback.OFFLINE_GUEST) {
            widditPlays.reset()
            if (state.stopAfterTrackId != null && state.stopAfterTrackId == state.activeTrack?.id) {
                val receiver = dacItRx.get()
                mainHandler.post { if (receiver === dacItRx.get()) stopDacIt() }
            }
        }
        pcmReceiverOutput.markTrackEnd()
    }

    override fun onPause() {
        pcmReceiverOutput.pause()
        val paused = PlaybackState.Paused(_uiState.value.positionMs)
        corePlayer.updatePlaybackState(paused)
        _uiState.update { it.copy(isPlaying = false, playbackState = paused) }
        mainHandler.post { syncMediaSession(force = true) }
        discordClient.onPlaybackChanged(
            track = _uiState.value.activeTrack,
            playing = false,
            posMs = _uiState.value.positionMs,
            durMs = _uiState.value.durationMs,
        )
    }

    override fun onResume() {
        if (_uiState.value.activeTrack?.id?.startsWith("peer:") != true || !pcmReceiverOutput.resume()) return
        val resumed = PlaybackState.Playing(_uiState.value.positionMs, _uiState.value.durationMs)
        corePlayer.updatePlaybackState(resumed)
        _uiState.update { it.copy(isPlaying = true, playbackState = resumed) }
        mainHandler.post { syncMediaSession(force = true) }
        discordClient.onPlaybackChanged(
            track = _uiState.value.activeTrack,
            playing = true,
            posMs = _uiState.value.positionMs,
            durMs = _uiState.value.durationMs,
        )
    }

    override fun onFlush() {
        pcmReceiverOutput.flush()
        corePlayer.updatePlaybackState(PlaybackState.Buffering)
        _uiState.update {
            it.copy(
                isPlaying = false,
                playbackState = PlaybackState.Buffering,
                streamBufferMs = 0,
            )
        }
    }

    override fun onStop() {
        if (_uiState.value.activeTrack?.id?.startsWith("peer:widdit:") == true) listening.flush()
        pcmReceiverOutput.stop()
        corePlayer.clearSource()
        _uiState.update { cur ->
            if (cur.activeTrack?.id?.startsWith("peer:") == true) {
                cur.copy(
                    isPlaying = false,
                    playbackState = PlaybackState.Stopped,
                    outputFacts = null,
                    usbLockedRateHz = null,
                    usbSelectedAltSummary = null,
                    streamBufferMs = 0,
                    streamUnderruns = 0,
                    outputStatus = corePlayer.currentStatus(),
                    positionMs = 0L,
                )
            } else {
                cur
            }
        }
        if (dacItRx.get() != null) mainHandler.post { syncMediaSession(force = true) }
        discordClient.onPlaybackChanged(
            track = _uiState.value.activeTrack,
            playing = false,
            posMs = 0L,
            durMs = _uiState.value.durationMs,
        )
    }

    override fun onPeerDisconnected(reason: String?) {
        if (dacItRx.get() == null && _uiState.value.activeTrack?.id?.startsWith("peer:") == true) receiverExits.trySend("Sender disconnected")
        pcmReceiverOutput.stop()
        val wasPeerTrack = _uiState.value.activeTrack?.id?.startsWith("peer:") == true
        if (wasPeerTrack) {
            corePlayer.clearSource()
        }
        _uiState.update { cur ->
            if (wasPeerTrack && cur.activeTrack?.id?.startsWith("peer:") == true) {
                cur.copy(
                    isPlaying = false,
                    playbackState = PlaybackState.Stopped,
                    outputFacts = null,
                    usbLockedRateHz = null,
                    usbSelectedAltSummary = null,
                    streamBufferMs = 0,
                    streamUnderruns = 0,
                    outputStatus = corePlayer.currentStatus(),
                    statusEvent = if (reason != null) StatusEvent("Sender disconnected") else cur.statusEvent,
                )
            } else {
                cur.copy(statusEvent = if (reason != null) StatusEvent("Sender disconnected") else cur.statusEvent)
            }
        }
        if (wasPeerTrack) {
            discordClient.onPlaybackChanged(
                track = _uiState.value.activeTrack,
                playing = false,
                posMs = _uiState.value.positionMs,
                durMs = _uiState.value.durationMs,
            )
        }
    }

    override fun queryBufferReport(): Bpa1Protocol.ControlMessage.BufferReport? =
        pcmReceiverOutput.queryBufferReport()
}
