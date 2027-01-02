package app.dazzit.player.ui

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.integrations.widdit.WidditProtocol
import app.dazzit.player.integrations.widdit.WidditRoom
import app.dazzit.player.integrations.widdit.isDeviceUri
import app.dazzit.player.stream.cast.CastPreview
import app.dazzit.player.stream.artistKeys
import app.dazzit.player.stream.foldMatchText
import app.dazzit.player.stream.isCatalogOnlyTrackId
import app.dazzit.player.stream.matchTitleKey
import app.dazzit.player.stream.rankedMatches
import app.dazzit.player.stream.songSearch
import app.dazzit.player.stream.server.ServerLinks
import app.dazzit.player.stream.server.resolveServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private fun DazzitUiState.widditCandidates(): Sequence<LibraryTrack> =
    (sequenceOf(activeTrack).filterNotNull() + queue.asSequence() +
        upNextQueue.asSequence() + linkedTracks.asSequence() + savedTracks.asSequence() + youtubeLikedTracks.asSequence())
        .filter { allowsPlayback(it) && !it.id.startsWith("peer:") && !it.isReferenceTone }

internal fun DazzitUiState.widditTrack(room: WidditRoom): LibraryTrack? {
    if (room.trackId.isBlank()) return null
    val candidates = widditCandidates()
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

private val WIDDIT_VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
private val SHARED_YOUTUBE = Regex("yt:([A-Za-z0-9_-]{11})")
private val SHARED_CATALOG = Regex("(?:spotify|deezer):[A-Za-z0-9:_-]{1,100}")
private val WIDDIT_EDITIONS = Regex(
    "\\b(live|karaoke|covers?|tribute|instrumental|remix(?:ed)?|acoustic|demo|sped up|speed up|slowed|reverb|nightcore)\\b",
)
private val WIDDIT_UNKNOWN_ARTISTS = setOf("", "unknown", "unknown artist")
private const val WIDDIT_MAX_DURATION_DELTA_MS = 3_000L

internal data class WidditRoomSongKey(
    val trackId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
)

internal fun widditRoomSongKey(room: WidditRoom): WidditRoomSongKey = WidditRoomSongKey(
    trackId = room.trackId.trim(),
    title = room.trackTitle.trim(),
    artist = room.trackArtist.trim(),
    durationMs = room.trackDurationMs.coerceIn(0L, 86_400_000L),
)

internal class WidditRoomMatchState {
    var generation: Long = 0L
        private set
    var key: WidditRoomSongKey? = null
        private set
    var searching: Boolean = false
        private set
    private var matched: LibraryTrack? = null

    fun cachedMatch(target: WidditRoomSongKey): LibraryTrack? =
        if (key == target) matched else null

    fun hasSearched(target: WidditRoomSongKey): Boolean =
        key == target

    fun isCurrent(target: WidditRoomSongKey, expectedGeneration: Long): Boolean =
        generation == expectedGeneration && key == target

    fun begin(target: WidditRoomSongKey): Long {
        generation++
        key = target
        searching = true
        matched = null
        return generation
    }

    fun finish(target: WidditRoomSongKey, expectedGeneration: Long, track: LibraryTrack?): Boolean {
        if (!isCurrent(target, expectedGeneration)) return false
        searching = false
        matched = track
        return true
    }

    fun cancelSearch(): Boolean {
        if (!searching) return false
        generation++
        searching = false
        return true
    }

    fun reset() {
        generation++
        key = null
        searching = false
        matched = null
    }
}

private fun widditArtistKey(artist: String): String =
    foldMatchText(artist).removeSuffix(" topic").trim()

private fun widditEditionSet(raw: String): Set<String> =
    WIDDIT_EDITIONS.findAll(foldMatchText(raw)).map { match ->
        when (val word = match.value) {
            "covers" -> "cover"
            "remixed" -> "remix"
            "speed up" -> "sped up"
            else -> word
        }
    }.toSet()

internal fun canSearchWidditRoom(room: WidditRoom): Boolean {
    val id = room.trackId.trim()
    if (room.trackSource != "local" || id.isEmpty()) return false
    if (room.trackTitle.isBlank() || widditArtistKey(room.trackArtist) in WIDDIT_UNKNOWN_ARTISTS) return false
    if (id.startsWith("peer:") || id.startsWith("byos:") || id.startsWith("yt:") || isCatalogOnlyTrackId(id)) return false
    return id.isDeviceUri() || ("://" !in id && '?' !in id && '@' !in id && '/' !in id)
}

internal fun widditSourceTrack(room: WidditRoom): LibraryTrack? {
    if (room.trackTitle.isBlank() || widditArtistKey(room.trackArtist) in WIDDIT_UNKNOWN_ARTISTS) return null
    return LibraryTrack(
        id = room.trackId.trim().take(160),
        title = room.trackTitle.take(200),
        artist = room.trackArtist.take(200),
        album = room.trackAlbum.take(200),
        codec = LocalCodec.OPUS,
        format = AudioFormat(48_000, 16, 2),
        durationMs = room.trackDurationMs.coerceIn(0L, 86_400_000L),
        bitrateKbps = 0,
    )
}

/** YouTube writes some titles twice or in two languages, as "one - other". */
private fun widditTitleSides(title: String): List<String> =
    title.split(" - ").takeIf { it.size == 2 }.orEmpty().map { matchTitleKey(it).base }.filter { it.isNotEmpty() }

internal fun isConfidentWidditMatch(
    source: LibraryTrack,
    candidate: LibraryTrack,
    requireVideoId: Boolean,
): Boolean {
    if (requireVideoId && candidate.videoId?.let(WIDDIT_VIDEO_ID::matches) != true) return false
    // Spelling differences are only trusted when both lengths are known and agree below.
    val timed = source.durationMs > 0L && candidate.durationMs > 0L
    val sourceTitle = matchTitleKey(source.title).base
    val candidateTitle = matchTitleKey(candidate.title).base
    if (sourceTitle.isEmpty() || candidateTitle.isEmpty()) return false
    if (sourceTitle != candidateTitle &&
        !(timed && (sourceTitle in widditTitleSides(candidate.title) || candidateTitle in widditTitleSides(source.title)))
    ) return false
    val sourceArtist = widditArtistKey(source.artist)
    val candidateArtist = widditArtistKey(candidate.artist)
    if (sourceArtist in WIDDIT_UNKNOWN_ARTISTS || candidateArtist in WIDDIT_UNKNOWN_ARTISTS) return false
    if (sourceArtist != candidateArtist &&
        !(timed && artistKeys(source.artist).any { it in artistKeys(candidate.artist) })
    ) return false
    val sourceEditions = widditEditionSet(source.title)
    if (widditEditionSet(candidate.title) != sourceEditions) return false
    val sourceAllEditions = sourceEditions + widditEditionSet(source.album)
    if ((widditEditionSet(candidate.album) - sourceAllEditions).isNotEmpty()) return false
    return source.durationMs <= 0L || candidate.durationMs <= 0L ||
        abs(source.durationMs - candidate.durationMs) <= WIDDIT_MAX_DURATION_DELTA_MS
}

private fun widditRankedCopy(track: LibraryTrack): LibraryTrack {
    val base = matchTitleKey(track.title).base
    val baseTokens = base.split(' ').toSet()
    val extra = widditEditionSet(track.title).sorted().filter { e -> e.split(' ').any { it !in baseTokens } }
    return track.copy(
        title = (listOfNotNull(base.takeIf { it.isNotEmpty() }) + extra).joinToString(" "),
        artist = widditArtistKey(track.artist),
    )
}

internal fun widditOnlineMatchTrack(candidate: LibraryTrack): LibraryTrack? {
    val video = candidate.videoId?.takeIf(WIDDIT_VIDEO_ID::matches) ?: return null
    return LibraryTrack(
        id = "yt:$video",
        title = candidate.title.take(200),
        artist = candidate.artist.take(200),
        album = candidate.album.take(200),
        codec = LocalCodec.OPUS,
        format = AudioFormat(48_000, 16, 2),
        durationMs = candidate.durationMs.coerceIn(0L, 86_400_000L),
        bitrateKbps = 0,
        videoId = video,
        coverUrl = "https://i.ytimg.com/vi/$video/hqdefault.jpg",
    )
}

internal fun pickWidditOnlineMatch(source: LibraryTrack, candidates: List<LibraryTrack>): LibraryTrack? {
    if (candidates.isEmpty()) return null
    val strict = candidates.filter { isConfidentWidditMatch(source, it, requireVideoId = true) }
    if (strict.isEmpty()) return null
    val byVideoId = strict.associateBy { requireNotNull(it.videoId) }
    val ranked = rankedMatches(widditRankedCopy(source), byVideoId.values.map {
        // The artists already matched above, even when only one of several is listed.
        widditRankedCopy(it).copy(artist = widditArtistKey(source.artist))
    })
    return ranked.firstNotNullOfOrNull { byVideoId[it.videoId]?.let(::widditOnlineMatchTrack) }
}

internal fun DazzitUiState.localWidditMatch(room: WidditRoom): LibraryTrack? {
    val source = widditSourceTrack(room) ?: return null
    return widditCandidates()
        .filter { isConfidentWidditMatch(source, it, requireVideoId = false) }
        .sortedByDescending { if (it.canPlayOffline()) 1 else 0 }
        .firstOrNull()
}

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

internal fun DazzitViewModel.cancelWidditMatchSearch() {
    widditMatchJob?.cancel()
    widditMatchJob = null
    widditMatch.cancelSearch()
}

internal fun DazzitViewModel.resetWidditMatch() {
    widditMatchJob?.cancel()
    widditMatchJob = null
    widditMatch.reset()
}

internal fun DazzitViewModel.startWidditLocalMatch(room: WidditRoom, key: WidditRoomSongKey) {
    val source = widditSourceTrack(room) ?: return setTransientStatus("This song is unavailable here.")
    val gen = widditMatch.begin(key)
    setTransientStatus("Finding a match…")
    val attempt = musicLogin.capture(songs)
    val job = onlineScope.launch {
        val picked = try {
            withContext(Dispatchers.IO) {
                if (_uiState.value.localOnly) null
                else {
                    val songsOnly = try {
                        songSearch(source.title, source.artist, attempt)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    val found = pickWidditOnlineMatch(source, songsOnly)
                        ?: pickWidditOnlineMatch(source, findMatches(source, attempt = attempt))
                    found?.let { localMatch(it) ?: it }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (!widditMatch.isCurrent(key, gen)) return@launch
        val cur = _uiState.value
        if (!cur.widditPlayback.onlineGuest || cur.localOnly) {
            widditMatch.reset()
            if (cur.widditPlayback.onlineGuest) setTransientStatus("This song is unavailable here.")
            return@launch
        }
        val latest = widditController.state.value.room ?: return@launch
        if (widditRoomSongKey(latest) != key) return@launch
        if (picked == null) {
            widditMatch.finish(key, gen, null)
            setTransientStatus("This song is unavailable here.")
            return@launch
        }
        widditMatch.finish(key, gen, picked)
        if (cur.stopAfterTrackId != null && cur.stopAfterTrackId == cur.activeTrack?.id && picked.id != cur.activeTrack?.id) {
            pauseForSleepTimer()
            return@launch
        }
        val freshPos = WidditProtocol.computeExpectedPositionMs(
            basePositionMs = latest.positionMs,
            playbackEpochMs = latest.playbackEpochMs,
            playing = latest.playing,
            durationMs = latest.trackDurationMs,
        )
        unreadable.reset()
        choose(picked, history = true, switching = false, bypassMechanicalGate = true,
            deckLoad = DeckLoad(picked, latest.playing, startPositionMs = freshPos, roomSync = true))
    }
    widditMatchJob = job
    if (job.isCancelled && widditMatch.isCurrent(key, gen)) {
        widditMatch.reset()
        setTransientStatus("This song is unavailable here.")
    }
}

internal fun DazzitViewModel.applyWidditRoomSync(room: WidditRoom) {
    val targetPos = WidditProtocol.computeExpectedPositionMs(
        basePositionMs = room.positionMs,
        playbackEpochMs = room.playbackEpochMs,
        playing = room.playing,
        durationMs = room.trackDurationMs,
    )
    guestSelection = null
    guestRequest = null
    guestStartPending = false
    val cur = _uiState.value
    val key = widditRoomSongKey(room)
    val direct = cur.widditTrack(room)
    val local = if (direct == null && cur.widditPlayback.onlineGuest) cur.localWidditMatch(room) else null
    val cached = if (direct == null && local == null && cur.widditPlayback.onlineGuest && !cur.localOnly) {
        widditMatch.cachedMatch(key)
    } else null
    val match = direct ?: local ?: cached
    if (cur.widditPlayback.onlineGuest && cur.stopAfterTrackId != null &&
        cur.stopAfterTrackId == cur.activeTrack?.id && match?.id != cur.activeTrack?.id) {
        pauseForSleepTimer()
        return
    }
    if (match == null) {
        if (cur.widditPlayback.onlineGuest) {
            widditPersonalQueue?.markTouched()
            if (!cur.localOnly && canSearchWidditRoom(room)) {
                if (!widditMatch.hasSearched(key)) {
                    stopAndReset()
                    startWidditLocalMatch(room, key)
                }
                return
            }
            resetWidditMatch()
            stopAndReset()
            setTransientStatus(if (room.trackId.isBlank()) null else "This song is unavailable here.")
        }
        return
    }
    if (match !== cached && cur.widditPlayback.onlineGuest) {
        cancelWidditMatchSearch()
        if (match.id != widditMatch.cachedMatch(key)?.id) widditMatch.reset()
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
    if (WidditProtocol.shouldResyncPosition(cur.positionMs, targetPos)) {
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
    override val castChanges get() = _uiState
    override fun castStarted(track: LibraryTrack, positionMs: Long) {
        recordPlaybackStart(track, positionMs)
        if (cast.googleActive) scrobbleManager.onTrackSelected(track, track.durationMs)
    }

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
        if (playing && !buffering) {
            listening.advance(track.id, positionMs)
            if (cast.googleActive && cast.heardCurrent) scrobbleManager.onPositionProgress(track, positionMs, durationMs)
        }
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
