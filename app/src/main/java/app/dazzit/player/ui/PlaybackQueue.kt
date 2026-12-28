package app.dazzit.player.ui

import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartSessionMemory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal enum class Origin { REPEAT, QUEUED, DJ, LIBRARY }
internal data class NextTrack(val track: LibraryTrack, val origin: Origin)

/** Shared decision for skip, automatic completion, external senders and decoder preload. */
internal fun nextTrack(
    state: DazzitUiState,
    currentId: String? = state.activeTrack?.id,
    manual: Boolean = false,
    shuffle: ((Float?) -> LibraryTrack?)? = null,
): NextTrack? {
    val active = state.activeTrack?.takeIf { it.id == currentId }
    if (!manual && state.playbackMode == PlaybackMode.REPEAT_ONE) {
        return (active ?: state.queue.firstOrNull { it.id == currentId && state.allowsPlayback(it) })
            ?.takeIf { state.allowsPlayback(it) }?.let { NextTrack(it, Origin.REPEAT) }
    }
    if (state.upNextQueue.isNotEmpty() && !state.smartDjActive) {
        state.upNextQueue.firstOrNull { state.allowsPlayback(it) }?.let { return NextTrack(it, Origin.QUEUED) }
    }
    if (!state.localOnly && active?.videoId != null && !state.streaming.mixed) return null
    if (state.playbackMode == PlaybackMode.SMART_DJ) {
        return state.smartDjUpcoming.firstOrNull { state.allowsPlayback(it) }?.let { NextTrack(it, Origin.DJ) }
    }
    val library = state.playableLibrary()
    if (library.isEmpty() || (!manual && library.size == 1)) return null
    val track = when (state.playbackMode) {
        PlaybackMode.SHUFFLE -> shuffle?.invoke(0.65f)
        PlaybackMode.SMART_SHUFFLE -> shuffle?.invoke(null)
        else -> {
            val index = library.indexOfFirst { it.id == currentId }
            if (!manual && state.playbackMode == PlaybackMode.SEQUENTIAL &&
                (index < 0 || index == library.lastIndex)) return null
            library[(index + 1) % library.size]
        }
    }
    return track?.takeIf { state.allowsPlayback(it) }?.let { NextTrack(it, Origin.LIBRARY) }
}

/** Keep a random choice stable between analysis, preload and handoff without consuming the queue. */
internal class TransitionPreview {
    private var from: String? = null
    private var mode: PlaybackMode? = null
    private var reserved: String? = null

    @Synchronized
    fun peek(state: DazzitUiState, current: String, memory: SmartSessionMemory): LibraryTrack? {
        return nextTrack(state, current) { temperature ->
            if (from == current && mode == state.playbackMode) {
                state.queue.firstOrNull { it.id == reserved && (state.allowsPlayback(it)) }?.let { return@nextTrack it }
            }
            val pick = if (temperature == null) {
                SmartAudioEngine.pickNextSmartShuffle(queue = state.playableLibrary(), currentTrack = state.activeTrack, memory = memory)
            } else {
                SmartAudioEngine.pickNextSmartShuffle(queue = state.playableLibrary(), currentTrack = state.activeTrack, memory = memory, temperature = temperature)
            }
            from = current
            mode = state.playbackMode
            reserved = pick?.id
            pick
        }?.track
    }
}

internal class PlaybackQueue(private val state: MutableStateFlow<DazzitUiState>) {
    fun enqueue(track: LibraryTrack, first: Boolean) {
        state.update { st ->
            if (!st.allowsPlayback(track)) return@update st.copy(transientStatus = "Switch to Mixed to queue online tracks")
            val anchor = st.activeTrack ?: st.upNextQueue.firstOrNull()
            if (!st.localOnly && !st.streaming.mixed && anchor != null && (anchor.videoId == null) != (track.videoId == null))
                return@update st.copy(transientStatus = "Enable Mixed Queue")
            val queue = buildList {
                if (first) add(track)
                st.upNextQueue.filterTo(this) { it.id != track.id && st.allowsPlayback(it) }
                if (!first) add(track)
            }
            st.copy(upNextQueue = queue, smartDjUpcoming = queue,
                transientStatus = if (first) "Playing next" else "Added to queue")
        }
    }

    fun take(index: Int): LibraryTrack? {
        while (true) {
            val before = state.value
            val item = before.upNextQueue.getOrNull(index) ?: return null
            if (!before.allowsPlayback(item)) return null
            val tail = before.playableTracks(before.upNextQueue.drop(index + 1))
            if (state.compareAndSet(before, before.copy(upNextQueue = tail, smartDjUpcoming = tail))) return item
        }
    }

    fun advance(manual: Boolean, memory: SmartSessionMemory): NextTrack? {
        while (true) {
            val st = state.value
            val next = nextTrack(st, manual = manual) { temperature ->
                if (temperature == null) SmartAudioEngine.pickNextSmartShuffle(queue = st.playableLibrary(), currentTrack = st.activeTrack, memory = memory)
                else SmartAudioEngine.pickNextSmartShuffle(queue = st.playableLibrary(), currentTrack = st.activeTrack, memory = memory, temperature = temperature)
            } ?: return null
            val pending = when (next.origin) {
                Origin.QUEUED -> st.upNextQueue
                Origin.DJ -> st.smartDjUpcoming
                else -> return next
            }
            val tail = st.playableTracks(pending).drop(1)
            val note = if (next.origin == Origin.DJ)
                "${st.smartDjChapterTitle ?: "Smart DJ"} · Playing ${next.track.title}" else st.smartDjNote
            if (state.compareAndSet(st, st.copy(upNextQueue = tail, smartDjUpcoming = tail, smartDjNote = note))) return next
        }
    }

    fun removeFromUpNext(index: Int) {
        state.update { state ->
            if (index !in state.upNextQueue.indices) return@update state
            val updated = state.upNextQueue.toMutableList().apply { removeAt(index) }
            state.copy(upNextQueue = updated, smartDjUpcoming = updated)
        }
    }

    fun moveUpNext(fromIndex: Int, toIndex: Int) {
        state.update { state ->
            val list = state.upNextQueue.toMutableList()
            if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) {
                return@update state
            }
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            state.copy(upNextQueue = list, smartDjUpcoming = list)
        }
    }

    fun clearUpNext() {
        state.update {
            it.copy(
                upNextQueue = emptyList(),
                smartDjUpcoming = emptyList(),
                smartDjActive = false,
            )
        }
    }
}
