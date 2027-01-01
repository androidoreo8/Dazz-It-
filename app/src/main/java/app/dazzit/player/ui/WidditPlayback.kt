package app.dazzit.player.ui

import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.integrations.widdit.WidditRoomRole
import app.dazzit.player.integrations.widdit.WidditSessionUiState
import kotlinx.coroutines.flow.update

/** Room policy is temporary. Never overwrite a saved playback preference on join. */
enum class WidditPlayback {
    SOLO, HOST, HOST_SHARED, GUEST, GUEST_CONTROL, OFFLINE_HOST, OFFLINE_GUEST;

    val onlineGuest get() = this == GUEST || this == GUEST_CONTROL
    val followsHost get() = onlineGuest || this == OFFLINE_GUEST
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

internal class WidditPersonalQueue(state: DazzitUiState) {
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
        return state.copy(
            upNextQueue = tail, smartDjUpcoming = if (dj === next) tail else state.playableTracks(dj),
            playOrder = state.playableTracks(order), libraryRun = library, playbackMode = mode,
            smartDjActive = active, smartDjChapterTitle = chapter, smartDjNote = note, stopAfterTrackId = stop,
            widditPlayback = WidditPlayback.SOLO,
        )
    }
}

internal fun DazzitViewModel.setWidditPlayback(policy: WidditPlayback) {
    val before = _uiState.value
    if (before.widditPlayback == policy) return
    if (!before.widditPlayback.joined) widditPersonalQueue = WidditPersonalQueue(before)
    val restore = widditPersonalQueue.takeIf { !policy.joined }
    _uiState.update { restore?.restore(it) ?: it.copy(widditPlayback = policy) }
    if (!policy.joined) widditPersonalQueue = null
    if (before.widditPlayback.joined != policy.joined) syncDspChain()
}
