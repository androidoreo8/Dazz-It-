package app.dazzit.player.ui

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.integrations.widdit.WidditRoom
import app.dazzit.player.integrations.widdit.isDeviceUri
import app.dazzit.player.stream.cast.CastPreview
import app.dazzit.player.stream.server.ServerLinks
import app.dazzit.player.stream.server.resolveServer
import kotlinx.coroutines.flow.update

internal fun DazzitUiState.widditTrack(room: WidditRoom): LibraryTrack? {
    if (room.trackId.isBlank()) return null
    val candidates = (sequenceOf(activeTrack).filterNotNull() + queue.asSequence() +
        upNextQueue.asSequence() + linkedTracks.asSequence() + savedTracks.asSequence() + youtubeLikedTracks.asSequence())
        .filter { allowsPlayback(it) && !it.id.startsWith("peer:") && !it.isReferenceTone }
    fun matchesTags(track: LibraryTrack) = room.trackTitle.isNotBlank() &&
        track.title.equals(room.trackTitle, ignoreCase = true) && track.artist.equals(room.trackArtist, ignoreCase = true)
    val video = SHARED_YOUTUBE.matchEntire(room.trackId)?.groupValues?.get(1)
    // The song already playing wins over another copy of the same video in the queue.
    if (video != null && activeTrack?.videoId == video && activeTrack in candidates) return activeTrack
    return candidates.firstOrNull { it.id == room.trackId && (!it.id.isDeviceUri() || matchesTags(it)) }
        ?: candidates.firstOrNull { video != null && it.videoId == video }
        ?: candidates.firstOrNull(::matchesTags)
        ?: sharedStream(room)?.takeIf { allowsPlayback(it) }
}

private val SHARED_YOUTUBE = Regex("yt:([A-Za-z0-9_-]{11})")
private val SHARED_CATALOG = Regex("(?:spotify|deezer):[A-Za-z0-9:_-]{1,100}")

/** An online song this device doesn't have yet. Only its checked id is used, never an address from the room. */
private fun sharedStream(room: WidditRoom): LibraryTrack? {
    if (room.trackTitle.isBlank()) return null
    val video = SHARED_YOUTUBE.matchEntire(room.trackId)?.groupValues?.get(1)
    if (video == null && (room.trackArtist.isBlank() || !SHARED_CATALOG.matches(room.trackId))) return null
    return LibraryTrack(
        id = room.trackId,
        title = room.trackTitle.take(200),
        artist = room.trackArtist.take(200),
        album = room.trackAlbum.take(200),
        codec = LocalCodec.OPUS,
        format = AudioFormat(48_000, 16, 2),
        durationMs = room.trackDurationMs.coerceIn(0L, 86_400_000L),
        bitrateKbps = 0,
        videoId = video,
        coverUrl = video?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }.orEmpty(),
    )
}

internal fun DazzitViewModel.applyWidditRoomSync(room: WidditRoom) {
    val targetPos = app.dazzit.player.integrations.widdit.WidditProtocol.computeExpectedPositionMs(
        basePositionMs = room.positionMs,
        playbackEpochMs = room.playbackEpochMs,
        playing = room.playing,
        durationMs = room.trackDurationMs,
    )
    guestSelection = null
    guestRequest = null
    guestStartPending = false
    val cur = _uiState.value
    val match = cur.widditTrack(room)
    if (cur.widditPlayback.onlineGuest && cur.stopAfterTrackId != null &&
        cur.stopAfterTrackId == cur.activeTrack?.id && match?.id != cur.activeTrack?.id) {
        pauseForSleepTimer()
        return
    }
    if (match == null) {
        if (cur.widditPlayback.onlineGuest) {
            widditPersonalQueue?.markTouched()
            stopAndReset()
            setTransientStatus(if (room.trackId.isBlank()) null else "This song is unavailable here.")
        }
        return
    }
    pendingDeckLoad?.takeIf { it.track.id == match.id && it.startPositionMs != null }?.let {
        it.resume = room.playing
        it.startPositionMs = targetPos
        return
    }
    // A repeat can have exactly the same tags and ID. A normal drift correction
    // or a receiver recovering halfway through the song must not count again.
    if (room.playing && cur.roomRestart(match.id, targetPos)) {
        widditPlays.reset()
        widditPlays.prepare(match.id, continuation = false)
    }
    if (match.id != cur.activeTrack?.id || cur.playbackState == PlaybackState.Stopped && room.playing ||
        pendingDeckLoad != null || streamJob?.isActive == true) {
        if (cur.widditPlayback.onlineGuest) widditPersonalQueue?.markTouched()
        // A failed remote stream must never leave the previous song audible.
        if (cur.widditPlayback.onlineGuest && cur.isPlaying && match.id != cur.activeTrack?.id) {
            cur.activeTrack?.let { pauseMain(it, cur) }
        }
        // A selection may load asynchronously. Seeking or toggling here could affect the previous song.
        unreadable.reset()
        choose(match, history = true, switching = false, bypassMechanicalGate = true,
            deckLoad = DeckLoad(match, room.playing, startPositionMs = targetPos, roomSync = true))
        return
    }
    if (app.dazzit.player.integrations.widdit.WidditProtocol.shouldResyncPosition(cur.positionMs, targetPos)) {
        if (cur.widditPlayback.onlineGuest) widditPersonalQueue?.markTouched()
        seekToImpl(targetPos, fromRoom = true)
    }
    if (room.playing != cur.isPlaying) {
        if (cur.widditPlayback.onlineGuest) widditPersonalQueue?.markTouched()
        togglePlayPauseImpl(bypassMechanicalGate = true, fromRoom = true)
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
        if (history && cast.heardCurrent) recordPlayHistoryTrack(previous)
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
        if (before.widditPlayback.joined) {
            setTransientStatus("Leave Widdit before casting")
            return null
        }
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

    override fun castPreview(): CastPreview<LibraryTrack>? {
        val before = _uiState.value
        val current = before.activeTrack ?: return null
        if (before.localOnly || before.stopAfterTrackId == current.id || before.sleepTimerRemainingMinutes != null) return null
        val revision = playbackQueue.editRevision
        val transport = transportRevision
        val next = transitionPreview.peek(before, current.id, smartMemory) ?: return null
        return CastPreview(next) {
            val state = _uiState.value
            !state.localOnly && state.activeTrack?.id == current.id && state.sleepTimerRemainingMinutes == null &&
                transportRevision == transport &&
                state.stopAfterTrackId == before.stopAfterTrackId && state.playbackMode == before.playbackMode &&
                playbackQueue.editRevision == revision && state.queue === before.queue &&
                state.upNextQueue === before.upNextQueue && state.playOrder === before.playOrder &&
                state.smartDjUpcoming === before.smartDjUpcoming && state.smartDjActive == before.smartDjActive &&
                state.streaming.mixed == before.streaming.mixed &&
                state.settings.queueAutoContinueEnabled == before.settings.queueAutoContinueEnabled &&
                state.settings.streamQualityWifi == before.settings.streamQualityWifi &&
                state.settings.subsonicServersJson == before.settings.subsonicServersJson &&
                state.settings.jellyfinServersJson == before.settings.jellyfinServersJson
        }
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
