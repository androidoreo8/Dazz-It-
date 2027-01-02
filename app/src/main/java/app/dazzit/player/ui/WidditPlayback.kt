package app.dazzit.player.ui

import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.integrations.widdit.WidditQueueItem
import app.dazzit.player.integrations.widdit.WidditRoom
import app.dazzit.player.integrations.widdit.WidditRoomRole
import app.dazzit.player.integrations.widdit.WidditSessionUiState
import kotlinx.coroutines.flow.update

/** Room policy is temporary. Never overwrite a saved playback preference on join. */
enum class WidditPlayback {
    SOLO, HOST, HOST_SHARED, GUEST, GUEST_CONTROL, OFFLINE_HOST, OFFLINE_GUEST;

    val onlineGuest get() = this == GUEST || this == GUEST_CONTROL
    val followsHost get() = onlineGuest || this == OFFLINE_GUEST
    val canPreload get() = this == SOLO || onlineHost
    val privateDecks get() = this == SOLO || this == HOST
    val onlineHost get() = this == HOST || this == HOST_SHARED
    val joined get() = this != SOLO

    fun tuning(saved: Tuning432Settings) = if (joined && saved.enabled) Tuning432Settings() else saved

    // A short copy, a failed decoder or a loading song is never a guest pause command.
    fun canPublish(state: PlaybackState) = !onlineGuest ||
        this == GUEST_CONTROL && (state is PlaybackState.Playing || state is PlaybackState.Paused)
}

internal fun WidditSessionUiState.playbackPolicy(): WidditPlayback = when {
    !active -> WidditPlayback.SOLO
    role == WidditRoomRole.HOST -> if (room?.sharedQueue.isNullOrEmpty()) WidditPlayback.HOST else WidditPlayback.HOST_SHARED
    room?.allowGuestControl == true -> WidditPlayback.GUEST_CONTROL
    else -> WidditPlayback.GUEST
}

internal val DazzitUiState.transportLocked: Boolean
    get() = widditPlayback == WidditPlayback.GUEST ||
        widditPlayback == WidditPlayback.OFFLINE_GUEST && !guestControl

internal val DazzitUiState.selectionLocked: Boolean
    get() = widditPlayback == WidditPlayback.GUEST || widditPlayback == WidditPlayback.OFFLINE_GUEST

internal fun DazzitViewModel.publishGuestCommand() {
    if (_uiState.value.widditPlayback == WidditPlayback.GUEST_CONTROL && pendingDeckLoad == null &&
        !guestStartPending && streamJob?.isActive != true && renegotiationJob?.isActive != true) {
        widditController.publishCommand()
    }
}

/** Tracks are found or built here. Never open an address supplied by another member. */
data class WidditNext(val track: LibraryTrack, val count: Int)

internal fun DazzitUiState.resolveRequest(item: WidditQueueItem): LibraryTrack? =
    widditTrack(WidditRoom(trackId = item.id, trackTitle = item.title, trackArtist = item.artist,
        trackAlbum = item.album, trackDurationMs = item.durationMs))
        ?.takeIf { !it.streamUnavailable && (it.uri != null || it.videoId != null ||
            app.dazzit.player.stream.isCatalogOnlyTrackId(it.id) || it.id.startsWith("byos:") ||
            app.dazzit.player.stream.server.ServerLinks.isServerTrack(it.id)) }

internal fun DazzitUiState.sharedPick(items: List<WidditQueueItem>): WidditNext? {
    for ((index, item) in items.withIndex()) {
        val track = resolveRequest(item) ?: continue
        return WidditNext(track, index + 1)
    }
    return null
}

internal fun DazzitViewModel.playWidditRequest(item: WidditQueueItem) {
    val state = _uiState.value
    val track = state.resolveRequest(item) ?: return setTransientStatus("This song is unavailable here.")
    val host = state.widditPlayback.onlineHost
    if (host) {
        val index = widditController.state.value.room?.typedSharedQueue()?.indexOf(item) ?: return
        if (index < 0) return
        widditController.removeFromSharedQueue(index)
    }
    choose(track, history = true, switching = false, bypassMechanicalGate = true,
        deckLoad = DeckLoad(track, true, shared = true, guestRequest = item.takeUnless { host }))
}

/** This runs once for a real advance. Looking ahead never removes anything. */
internal fun DazzitViewModel.takeSharedTrack(): LibraryTrack? {
    if (_uiState.value.widditPlayback != WidditPlayback.HOST_SHARED) return null
    val items = widditController.state.value.room?.typedSharedQueue() ?: return null
    val pick = _uiState.value.sharedPick(items)
    consumeWidditRequests(pick?.count ?: items.size)
    return pick?.track
}

internal fun DazzitViewModel.consumeWidditRequests(count: Int) {
    takingWidditRequest = true
    try {
        widditController.consumeSharedPrefix(count)
    } finally {
        takingWidditRequest = false
    }
}

internal fun DazzitViewModel.recoverSharedTrack(selection: Long): Boolean {
    if (sharedSelection != selection || selectionId != selection || !_uiState.value.widditPlayback.onlineHost) return false
    sharedSelection = null
    hostStartPending = false
    val failed = _uiState.value.activeTrack
    // Leave the failing preparation job before taking the next request.
    mainHandler.post {
        if (selectionId == selection && _uiState.value.widditPlayback.onlineHost) {
            deckLoad = null
            // Recovery must escape Repeat One even if the decoder installed the broken song.
            if (failed != null && _uiState.value.playbackMode == PlaybackMode.REPEAT_ONE) {
                advancePlayback(manual = true, bypassMechanicalGate = true, failedTrack = failed)
            } else advancePlayback(manual = false, bypassMechanicalGate = true)
        }
    }
    return true
}

/** Start counting only when the listener receives audio. A new reader may be a seek
 * or the offline receiver switching between the host feed and its local copy. */
internal class WidditPlays {
    private var counted: String? = null
    private var pending: String? = null

    @Synchronized fun reset(alreadyPlaying: String? = null) {
        counted = alreadyPlaying
        pending = null
    }

    @Synchronized fun prepare(id: String, continuation: Boolean) {
        pending = id.takeUnless { continuation && counted == id }
    }

    @Synchronized fun heard(id: String): Boolean {
        if (id != pending) return false
        pending = null
        counted = id
        return true
    }
}

internal fun DazzitUiState.roomRestart(id: String, position: Long): Boolean =
    widditPlayback.onlineGuest && activeTrack?.id == id && durationMs > 5_000L &&
        positionMs >= durationMs - 2_000L && position in 0L..2_000L

internal fun widditPeerSongId(title: String, artist: String, album: String, durationMs: Long): String {
    val tags = listOf(title, artist, album, durationMs.toString()).joinToString("\u0000")
    return "peer:widdit:" + java.util.UUID.nameUUIDFromBytes(tags.toByteArray())
}

internal class WidditPersonalQueue(state: DazzitUiState, vm: DazzitViewModel? = null) {
    private val history = vm?.playHistory?.toList().orEmpty()
    private val picks = vm?.cycledDjPicks.orEmpty()
    private val mood = vm?.smartDjMoodPivot ?: 0
    private val edited = vm?.upNextEdited == true
    private val previous = state.activeTrack?.takeUnless { it.id.startsWith("peer:") }
    private val position = state.positionMs
    private val duration = state.durationMs
    private var touched = false

    fun markTouched() { touched = true }

    internal fun shouldRestorePlayback(state: DazzitUiState): Boolean =
        state.widditPlayback == WidditPlayback.OFFLINE_GUEST ||
            (state.widditPlayback.onlineGuest && (touched || state.activeTrack?.id != previous?.id))

    fun restoreHistory(vm: DazzitViewModel) {
        vm.playHistory.clear()
        vm.playHistory.addAll(history)
        vm.cycledDjPicks = picks
        vm.smartDjMoodPivot = mood
        vm.upNextEdited = edited
    }

    private val next = state.upNextQueue
    private val dj = state.smartDjUpcoming
    private val order = state.playOrder
    private val library = state.libraryRun
    private val mode = state.playbackMode
    private val active = state.smartDjActive
    private val chapter = state.smartDjChapterTitle
    private val note = state.smartDjNote
    private val stop = state.stopAfterTrackId

    fun restore(state: DazzitUiState): DazzitUiState {
        val tail = state.playableTracks(next)
        // Restore the guest's song paused once a room has touched playback or disconnected.
        val personal = if (shouldRestorePlayback(state)) {
            val track = previous?.takeIf { state.allowsPlayback(it) }
            state.copy(activeTrack = track, positionMs = if (track == null) 0L else position,
                durationMs = if (track == null) 0L else duration, isPlaying = false,
                playbackState = if (track == null) PlaybackState.Stopped else PlaybackState.Paused(position))
        } else state
        return personal.copy(
            upNextQueue = tail, smartDjUpcoming = if (dj === next) tail else state.playableTracks(dj),
            playOrder = state.playableTracks(order), libraryRun = library, playbackMode = mode,
            smartDjActive = active, smartDjChapterTitle = chapter, smartDjNote = note, stopAfterTrackId = stop,
            widditPlayback = WidditPlayback.SOLO, widditNext = null,
        )
    }
}

internal fun DazzitViewModel.setWidditPlayback(policy: WidditPlayback, room: WidditRoom? = null) {
    val before = _uiState.value
    val next = if (policy == WidditPlayback.HOST_SHARED) before.sharedPick(room?.typedSharedQueue().orEmpty()) else null
    if (before.widditPlayback == policy && before.widditNext == next) return
    if (!before.widditPlayback.joined) {
        persistPlaybackCheckpoint(force = true)
        widditPersonalQueue = WidditPersonalQueue(before, this)
        widditPlays.reset(before.activeTrack?.id?.takeIf { before.isPlaying || before.playbackState is PlaybackState.Paused })
    }
    if (before.widditPlayback.followsHost || policy.followsHost) transportRevision++
    if (policy.onlineGuest && !before.widditPlayback.onlineGuest) {
        if (recapPreviewSession != null || streamJob?.isActive == true || pendingDeckLoad != null ||
            renegotiationJob?.isActive == true || awaitingPermission) {
            stopAndReset()
            widditPersonalQueue?.markTouched()
        }
        radioJob?.cancel()
        cancelMechanicalGate()
        waitingAdvance?.cancel()
        streamJob?.cancel()
        cancelStreamDeck()
        smartDjVoice.stopSpeaking()
        localEngine.setDuckGain(1.0f)
    }
    if (!policy.onlineGuest && before.widditPlayback.onlineGuest) {
        resetWidditMatch()
    }
    val restore = widditPersonalQueue.takeIf { !policy.joined }
    val restorePlayback = restore?.shouldRestorePlayback(before) == true
    if (!policy.joined && before.widditPlayback.onlineGuest && (pendingDeckLoad?.roomSync == true || restorePlayback)) {
        stopAndReset()
    }
    val revoked = before.widditPlayback == WidditPlayback.GUEST_CONTROL && policy == WidditPlayback.GUEST
    if (revoked && guestSelection != null && (pendingDeckLoad != null || guestStartPending || streamJob?.isActive == true)) {
        stopAndReset()
        widditPersonalQueue?.markTouched()
    }
    guestSelection = null
    guestStartPending = false
    _uiState.update { restore?.restore(it) ?: it.copy(widditPlayback = policy, widditNext = next) }
    if (revoked && room != null) applyWidditRoomSync(room)
    if (!policy.onlineHost) {
        sharedSelection = null
        hostStartPending = false
    }
    if (!takingWidditRequest && policy.onlineHost && before.widditNext != next && !before.automixStatus.inMix) {
        scheduleAutomixBpmAnalysis(before.activeTrack)
        prefetchUpcomingStreamTrack()
    }
    if (!policy.joined) {
        restore?.restoreHistory(this)
        if (restorePlayback) {
            val current = _uiState.value
            restoredCheckpointPendingStartMs = current.positionMs.takeIf { current.activeTrack != null }
            corePlayer.updatePlaybackState(current.playbackState)
            persistPlaybackCheckpoint(force = true)
        }
        widditPersonalQueue = null
        widditPlays.reset()
        guestRequest = null
    }
    syncMediaSession(force = true)
    if (before.widditPlayback.joined != policy.joined) syncDspChain()
}
