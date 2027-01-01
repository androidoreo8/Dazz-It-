package app.dazzit.player.ui

import android.net.Uri
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.integrations.widdit.WidditRoom
import app.dazzit.player.integrations.widdit.isDeviceUri
import app.dazzit.player.stream.server.ServerLinks
import app.dazzit.player.stream.server.resolveServer
import kotlinx.coroutines.flow.update

internal fun DazzitUiState.widditTrack(room: WidditRoom): LibraryTrack? {
    if (room.trackId.isBlank()) return null
    val candidates = (sequenceOf(activeTrack).filterNotNull() + queue.asSequence() +
        upNextQueue.asSequence() + savedTracks.asSequence()).filter { allowsPlayback(it) }
    fun matchesTags(track: LibraryTrack) = room.trackTitle.isNotBlank() &&
        track.title.equals(room.trackTitle, ignoreCase = true) && track.artist.equals(room.trackArtist, ignoreCase = true)
    return candidates.firstOrNull { it.id == room.trackId && (!it.id.isDeviceUri() || matchesTags(it)) }
        ?: candidates.firstOrNull(::matchesTags)
}

internal fun DazzitViewModel.applyWidditRoomSync(room: WidditRoom) {
    val targetPos = app.dazzit.player.integrations.widdit.WidditProtocol.computeExpectedPositionMs(
        basePositionMs = room.positionMs,
        playbackEpochMs = room.playbackEpochMs,
        playing = room.playing,
        durationMs = room.trackDurationMs,
    )
    val cur = _uiState.value
    val match = cur.widditTrack(room) ?: return
    pendingDeckLoad?.takeIf { it.track.id == match.id && it.startPositionMs != null }?.let {
        it.resume = room.playing
        it.startPositionMs = targetPos
        return
    }
    if (match.id != cur.activeTrack?.id) {
        // A selection may load asynchronously. Seeking or toggling here could affect the previous song.
        unreadable.reset()
        _uiState.update { if (it.playOrder.isEmpty() && !it.libraryRun) it else it.copy(playOrder = emptyList(), libraryRun = false) }
        choose(match, history = true, switching = false, bypassMechanicalGate = true,
            deckLoad = DeckLoad(match, room.playing, startPositionMs = targetPos))
        return
    }
    if (app.dazzit.player.integrations.widdit.WidditProtocol.shouldResyncPosition(cur.positionMs, targetPos)) {
        seekTo(targetPos)
    }
    if (room.playing != cur.isPlaying) {
        togglePlayPause(bypassMechanicalGate = true)
    }
}

internal fun DazzitViewModel.castTrack(track: LibraryTrack, history: Boolean, switching: Boolean) {
    streamJob?.cancel()
    cancelMechanicalGate()
    restoredCheckpointPendingStartMs = null
    resumeSource = null
    listening.flush()
    val before = _uiState.value
    val previous = before.activeTrack
    if (previous != null && previous.id != track.id) {
        if (history) recordPlayHistoryTrack(previous)
        maybeRememberCassetteSimulationPosition(previous, before.positionMs, before.durationMs)
    }
    val autoPlay = deckLoad?.resume != false
    val position = deckLoad?.startPositionMs ?: if (switching) before.positionMs else 0L
    deckLoad = null
    cast.load(track, position, autoPlay)
}

internal fun DazzitViewModel.castHost() = object : app.dazzit.player.stream.cast.CastController.Host {
    override val localOnly: Boolean get() = _uiState.value.localOnly
    override val maxKbps: Int get() = _uiState.value.settings.streamQualityWifi.maxBitrateKbps
    override fun castStarted(track: LibraryTrack, positionMs: Long) = recordPlaybackStart(track, positionMs)

    override fun resolveCastTrack(track: LibraryTrack): LibraryTrack {
        if (!ServerLinks.isServerTrack(track.id)) return track
        val ref = ServerLinks.parse(track.id)
        val server = ref?.let { _uiState.value.settings.resolveServer(it) }
        val url = if (ref == null || server == null) null else
            runCatching { server.relayUrl(ref.songId) }.getOrNull()
        if (url == null || localOnly) throw java.io.IOException("Music server unavailable")
        return track.copy(uri = Uri.parse(url), coverUrl = "", videoId = null)
    }

    override fun castBegin(): app.dazzit.player.stream.cast.CastController.Start? {
        val before = _uiState.value
        if (dacItRx.get() != null || outgoing.get() != null || before.receiverSnapshot.listening) {
            setTransientStatus("Disconnect DAC It! first")
            return null
        }
        streamJob?.cancel()
        renegotiationJob?.cancel()
        if (corePlayer.currentPlaybackState() is PlaybackState.RenegotiatingHardware) {
            corePlayer.abortRenegotiation()
        }
        cancelMechanicalGate()
        abandonRecapPreview()
        cancelStreamDeck()
        permissionGeneration++
        awaitingPermission = false
        pendingNative = null
        listening.flush()
        smartDjVoice.stopSpeaking()
        pcmReceiverOutput.stop()
        songReader?.close()
        songReader = null
        localEngine.stop()
        corePlayer.clearSource()
        resumeSource = null
        restoredCheckpointPendingStartMs = null
        _uiState.update { it.copy(nativePrompt = false, casting = true, roomPreview = null) }
        syncDspChain()
        return app.dazzit.player.stream.cast.CastController.Start(
            track = before.activeTrack?.takeUnless { it.id.startsWith("peer:") },
            positionMs = before.positionMs,
            playing = before.isPlaying,
        )
    }

    override fun localCopy(track: LibraryTrack): LibraryTrack? = localMatch(track)

    override fun castShow(
        track: LibraryTrack,
        positionMs: Long,
        durationMs: Long,
        playing: Boolean,
        buffering: Boolean,
    ) {
        if (playing && !buffering) listening.advance(track.id, positionMs)
        if (!playing) listening.flush()
        val playback = when {
            buffering -> PlaybackState.Buffering
            playing -> PlaybackState.Playing(positionMs, durationMs)
            else -> PlaybackState.Paused(positionMs)
        }
        val changed = _uiState.value.let { it.isPlaying != playing || it.activeTrack?.id != track.id }
        corePlayer.updatePlaybackState(playback)
        _uiState.update { it.copy(
            activeTrack = track, durationMs = durationMs, positionMs = positionMs,
            isPlaying = playing, playbackState = playback, isMiniplayerVisible = true,
            outputStatus = OutputStatus.IDLE, outputFacts = null,
        ) }
        persistPlaybackCheckpoint(force = changed)
        if (changed) discordClient.onPlaybackChanged(track, playing = playing, posMs = positionMs, durMs = durationMs)
        syncMediaSession(force = changed)
    }

    override fun castTrackEnded() = onTrackFinished()

    override fun castEnd(track: LibraryTrack?, positionMs: Long, message: String?) {
        _uiState.update { it.copy(casting = false) }
        syncDspChain()
        message?.let { setTransientStatus(it) }
        if (track == null) return syncMediaSession(force = true)
        // Not loaded locally yet: the next Play starts from here.
        restoredCheckpointPendingStartMs = positionMs
        listening.begin(track, positionMs)
        val paused = PlaybackState.Paused(positionMs)
        corePlayer.updatePlaybackState(paused)
        _uiState.update { it.copy(
            activeTrack = track, positionMs = positionMs, isPlaying = false, playbackState = paused,
        ) }
        syncMediaSession(force = true)
        persistPlaybackCheckpoint(force = true)
    }

    override fun castMessage(message: String) = setTransientStatus(message)
}
