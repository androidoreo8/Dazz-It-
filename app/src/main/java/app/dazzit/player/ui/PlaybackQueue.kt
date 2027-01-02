package app.dazzit.player.ui

import app.dazzit.player.core.SongVersions
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.stream.StreamFailureAction
import app.dazzit.player.stream.streamFailureDropsTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.random.Random

internal enum class Origin { REPEAT, QUEUED, ORDER, DJ, LIBRARY }
internal data class NextTrack(val track: LibraryTrack, val origin: Origin)

/** Failed songs stay excluded until a song finishes or the listener makes another choice. */
internal class UnreadableTracks {
    private val failed = mutableSetOf<String>()

    fun reset() = failed.clear()
    fun canAdvanceFrom(id: String) = failed.size < 3 && failed.add(id)
    fun canPlay(id: String) = id !in failed
}

internal fun DazzitUiState.restoreUpNext(saved: List<LibraryTrack>, edited: Boolean): DazzitUiState =
    if (edited || upNextQueue.isNotEmpty() || isPlaying || saved.isEmpty()) this
    else copy(upNextQueue = saved.filter { allowsPlayback(it) })

/** The visible queue and the order consumed by Smart DJ must change together. */
internal fun DazzitUiState.applyHarmonyOrder(
    before: DazzitUiState,
    ordered: List<LibraryTrack>,
    automatic: Boolean = false,
): DazzitUiState {
    if (upNextQueue !== before.upNextQueue || activeTrack?.id != before.activeTrack?.id) return this
    if (automatic && (automixStatus.inMix || upNextQueue == ordered)) return this
    if (ordered === before.upNextQueue) return copy(statusEvent = statusMessage("No analyzed songs in the queue yet"))
    return copy(upNextQueue = ordered, smartDjUpcoming = ordered,
        statusEvent = if (automatic) statusEvent else statusMessage("Queue ordered by BPM & Camelot key"))
}

internal fun DazzitUiState.canStartNextDjSet(manual: Boolean) =
    !widditPlayback.followsHost && playbackMode == PlaybackMode.SMART_DJ && (manual || smartDjActive && settings.queueAutoContinueEnabled) &&
        (localOnly || activeTrack?.videoId == null || streaming.mixed) && playableLibrary().isNotEmpty()

/** Changing the order decides what comes next. The song being heard and the listener's own queue stay. */
internal fun DazzitUiState.switchMode(next: PlaybackMode, djAdded: Set<String> = emptySet()): DazzitUiState {
    // Passing Smart DJ on the way to another order must not leave its picks behind.
    val rest = if (djAdded.isEmpty()) upNextQueue else upNextQueue.filterNot { it.id in djAdded }
    return copy(
        playbackMode = next,
        smartDjActive = next == PlaybackMode.SMART_DJ,
        smartDjChapterTitle = null,
        smartDjNote = null,
        upNextQueue = rest,
        smartDjUpcoming = rest,
    )
}

/** Keep the complete chosen list, including songs before the starting index, across queue consumption. */
internal fun DazzitUiState.repeatOrder(): List<LibraryTrack> {
    if (playbackMode != PlaybackMode.REPEAT_ALL) return emptyList()
    val order = playableTracks(playOrder)
    if (localOnly || streaming.mixed || activeTrack == null) return order
    return order.filter { sameQueueSource(activeTrack, it) }
}

/** Previous can return to an earlier song after the tail has already been consumed. */
internal fun DazzitUiState.repeatFrom(currentId: String?): List<LibraryTrack> {
    val order = repeatOrder()
    val current = order.indexOfLast { it.id == currentId }
    return if (current < 0 || current == order.lastIndex) order else order.drop(current + 1)
}

/** Shared decision for skip, automatic completion, external senders and decoder preload. */
internal fun nextTrack(
    state: DazzitUiState,
    currentId: String? = state.activeTrack?.id,
    manual: Boolean = false,
    recovery: Boolean = false,
    shuffle: ((Float?) -> LibraryTrack?)? = null,
): NextTrack? {
    if (state.widditPlayback.followsHost && (!manual || recovery || state.widditPlayback != WidditPlayback.GUEST_CONTROL)) return null
    val active = state.activeTrack?.takeIf { it.id == currentId }
    // A skip only goes to a song the listener lined up. Escaping a broken file may look further.
    val skip = manual && !recovery
    // A manual skip escapes Repeat One and picks what repeat-off would pick below.
    // Automatic completion still repeats (next branch). Repeat All around one song has nowhere to go.
    if (skip && state.repeatAllOfOneSong(currentId)) return null
    if (!manual && state.playbackMode == PlaybackMode.REPEAT_ONE) {
        return (active ?: state.queue.firstOrNull { it.id == currentId && state.allowsPlayback(it) })
            ?.takeIf { state.allowsPlayback(it) }?.let { NextTrack(it, Origin.REPEAT) }
    }
    // Smart DJ keeps its own list for the library; an online song follows its station.
    if (state.upNextQueue.isNotEmpty() && (!state.smartDjActive || active?.videoId != null)) {
        state.upNextQueue.firstOrNull { state.allowsPlayback(it) }?.let { return NextTrack(it, Origin.QUEUED) }
    }
    if (state.playbackMode == PlaybackMode.REPEAT_ALL && state.playOrder.isNotEmpty()) {
        return state.repeatFrom(currentId).firstOrNull()?.let { NextTrack(it, Origin.ORDER) }
    }
    if (!state.localOnly && active?.videoId != null && !state.streaming.mixed) {
        return if (state.playbackMode == PlaybackMode.REPEAT_ALL && !skip) NextTrack(active, Origin.REPEAT) else null
    }
    if (state.playbackMode == PlaybackMode.SMART_DJ) {
        return state.smartDjUpcoming.firstOrNull { state.allowsPlayback(it) }?.let { NextTrack(it, Origin.DJ) }
    }
    if (skip && !state.libraryRun) return null
    // All consumers, including gapless preloads and manual skips, share this boundary.
    // A library run was asked for, so it carries on by itself with Auto-Continue off.
    if (!state.settings.queueAutoContinueEnabled && !state.libraryRun && state.playbackMode != PlaybackMode.REPEAT_ALL) return null
    val library = state.playableLibrary()
    if (library.isEmpty() || (!manual && library.size == 1 && state.playbackMode != PlaybackMode.REPEAT_ALL)) return null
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
    val picked = track?.takeIf { state.allowsPlayback(it) } ?: return null
    // Repeat One with only this song in the library: nowhere to go, so the caller restarts it.
    if (skip && state.playbackMode == PlaybackMode.REPEAT_ONE && picked.id == currentId) return null
    return NextTrack(picked, Origin.LIBRARY)
}

/** Repeat All around a single song: a manual skip has nowhere to go. */
internal fun DazzitUiState.repeatAllOfOneSong(currentId: String?): Boolean =
    playbackMode == PlaybackMode.REPEAT_ALL && upNextQueue.none { allowsPlayback(it) } &&
    repeatOrder().let { order -> order.isNotEmpty() && order.all { it.id == currentId } }

/** Repeat One, or [repeatAllOfOneSong]: automatic advance repeats and previous stays put. */
internal fun DazzitUiState.repeatsOneSong(currentId: String?): Boolean =
    playbackMode == PlaybackMode.REPEAT_ONE || repeatAllOfOneSong(currentId)

/** What is left once [id] starts. Songs ahead of it that can't play now are passed over, so it never waits twice. */
internal fun List<LibraryTrack>.after(id: String): List<LibraryTrack> =
    indexOfFirst { it.id == id }.let { if (it < 0) this else drop(it + 1) }

/** Song id to the id of its best copy. Other versions of a song stand for themselves. */
internal fun bestCopies(tracks: List<LibraryTrack>): Map<String, String> {
    val kept = HashMap<Any, MutableList<LibraryTrack>>()
    return tracks.distinctBy { it.id }
        .sortedWith(compareBy<LibraryTrack> { it.videoId != null }.thenByDescending { it.format.sampleRate.toLong() * it.format.bitDepth })
        .associate { track ->
            val key = SongVersions.songKey(track.title, track.artist)
            if (key.startsWith("|") || key.endsWith("|")) return@associate track.id to track.id
            val same = kept.getOrPut(key to SongVersions.describe(track).kinds) { mutableListOf() }
            val best = same.firstOrNull { abs(it.durationMs - track.durationMs) <= 3_000L } ?: track.also { same += it }
            track.id to best.id
        }
}

/** For shuffling: a song that is listed twice, or saved as two copies, plays once. */
internal fun onePerRecording(tracks: List<LibraryTrack>): List<LibraryTrack> {
    val best = bestCopies(tracks)
    return tracks.distinctBy { it.id }.filter { best[it.id] == it.id }
}

/** Shuffles the library, treating every copy of a recording as one song. */
internal object LibraryShuffle {
    private var library: List<LibraryTrack>? = null
    private var copies: Map<String, String> = emptyMap()

    @Synchronized
    private fun copiesIn(tracks: List<LibraryTrack>): Map<String, String> {
        if (library !== tracks) {
            copies = bestCopies(tracks)
            library = tracks
        }
        return copies
    }

    fun pick(
        state: DazzitUiState,
        memory: SmartSessionMemory,
        temperature: Float? = null,
        random: Random = Random.Default,
        passed: Set<String> = emptySet(),
    ): LibraryTrack? {
        val playable = state.playableLibrary()
        val copies = copiesIn(state.queue)
        fun song(id: String) = copies[id] ?: id
        val songs = LinkedHashMap<String, LibraryTrack>()
        for (track in playable) {
            val song = song(track.id)
            if (song !in songs || track.id == song) songs[song] = track
        }
        val distinct = songs.size > 1
        val active = state.activeTrack
        val candidates = if (distinct) songs.values.toList() else playable
        val excluded = passed.mapTo(mutableSetOf(), ::song)
        if (active != null) excluded.add(song(active.id))
        return SmartAudioEngine.pickNextSmartShuffle(
            queue = if (passed.isEmpty()) candidates else candidates.filterNot { song(it.id) in excluded }.ifEmpty { candidates },
            currentTrack = if (distinct && active != null) songs[song(active.id)] ?: active else active,
            memory = if (!distinct) memory else memory.copy(
                recentTrackIds = memory.recentTrackIds.map { songs[song(it)]?.id ?: it }.distinct(),
            ),
            random = random,
            temperature = temperature ?: 0.28f,
        )
    }
}

/** Keep a random choice stable between analysis, preload and handoff without consuming the queue. */
internal class TransitionPreview {
    private var from: String? = null
    private var mode: PlaybackMode? = null
    private var reserved: String? = null

    /** Match the editor to the same song pair as the preload, including a reserved shuffle pick. */
    fun mixTarget(state: DazzitUiState, memory: SmartSessionMemory): LibraryTrack? {
        val current = state.activeTrack ?: return null
        if (state.stopAfterTrackId == current.id) return null
        return peek(state, current.id, memory)
    }

    @Synchronized
    fun peek(state: DazzitUiState, current: String, memory: SmartSessionMemory): LibraryTrack? {
        if (state.widditPlayback == WidditPlayback.HOST_SHARED) return state.widditNext?.track
        return nextTrack(state, current) { temperature ->
            if (from == current && mode == state.playbackMode) {
                state.queue.firstOrNull { it.id == reserved && (state.allowsPlayback(it)) }?.let { return@nextTrack it }
            }
            val pick = LibraryShuffle.pick(state, memory, temperature)
            from = current
            mode = state.playbackMode
            reserved = pick?.id
            pick
        }?.track
    }

    /** The song already promised after [current], once. */
    @Synchronized
    fun take(state: DazzitUiState, current: String?): LibraryTrack? {
        val promised = reserved?.takeIf { from == current && mode == state.playbackMode }
        from = null
        reserved = null
        return state.queue.firstOrNull { it.id == promised && state.allowsPlayback(it) }
    }
}

/** The two queue views before an eager take and the exact tail installed by it. */
internal class QueueConsumption(
    val upNext: List<LibraryTrack>,
    val upcoming: List<LibraryTrack>,
    val note: String?,
    val tail: List<LibraryTrack>,
    val revision: Long,
)

internal fun previousDestination(
    state: DazzitUiState,
    from: LibraryTrack?,
    steps: Int,
    history: MutableList<LibraryTrack>,
    memory: SmartSessionMemory,
    undoNext: Boolean = false,
): LibraryTrack? {
    if (steps <= 0) return null
    // While Next is resolving online, the audible song hasn't entered history yet.
    var target = state.activeTrack.takeIf { undoNext }
    val order = state.repeatOrder()
    val library = order.ifEmpty { if (state.libraryRun) state.playableLibrary() else emptyList() }
    val passed = mutableSetOf<String>()
    repeat(if (target == null) steps else steps - 1) {
        val current = target ?: from
        if (state.repeatsOneSong(current?.id)) return target
        if (!state.localOnly && current?.videoId != null && !state.streaming.mixed && history.isEmpty() && order.isEmpty()) return target
        target = if (state.libraryRun && history.isEmpty() && passed.isNotEmpty() &&
            (state.playbackMode == PlaybackMode.SHUFFLE || state.playbackMode == PlaybackMode.SMART_SHUFFLE)
        ) LibraryShuffle.pick(state.copy(activeTrack = current), memory, 0.65f, passed = passed) ?: return target
        else DazzitViewModel.resolvePreviousTrack(current, library, state.playbackMode, history, memory)
            ?: state.playedBefore(current?.id) ?: return target
        current?.let { passed.add(it.id) }
    }
    return target
}

/** The song ahead of [id] in the album, playlist or list it was started from. */
private fun DazzitUiState.playedBefore(id: String?): LibraryTrack? {
    if (playbackMode == PlaybackMode.REPEAT_ALL) return null // Its order already wraps.
    val order = playableTracks(playOrder)
    return order.getOrNull(order.indexOfFirst { it.id == id } - 1)
}

/** Resolve a burst against a private cursor. Only the final song is loaded or enters history. */
internal data class QueueDestination(
    val next: NextTrack,
    val tail: List<LibraryTrack>?,
    val note: String?,
)

internal fun queueDestination(
    state: DazzitUiState,
    manual: Boolean,
    steps: Int,
    recovery: Boolean = false,
    shuffle: (DazzitUiState, Float?, Set<String>) -> LibraryTrack?,
): QueueDestination? {
    var cursor = state
    var destination: QueueDestination? = null
    var tail: List<LibraryTrack>? = null
    var note = state.smartDjNote
    val passed = mutableSetOf<String>()
    repeat(steps) { index ->
        val next = nextTrack(cursor, manual = manual, recovery = recovery) { shuffle(cursor, it, passed) } ?: return destination
        val pending = when (next.origin) {
            Origin.QUEUED -> cursor.upNextQueue
            Origin.ORDER -> cursor.repeatFrom(cursor.activeTrack?.id)
            Origin.DJ -> cursor.smartDjUpcoming
            else -> null
        }
        if (pending != null) tail = cursor.playableTracks(pending).drop(1)
        if (next.origin == Origin.DJ) {
            note = "${cursor.smartDjChapterTitle ?: "Smart DJ"}, playing ${next.track.title}"
        }
        destination = QueueDestination(next, tail, note)
        if (index + 1 < steps) {
            cursor.activeTrack?.let { passed.add(it.id) }
            cursor = cursor.copy(
                activeTrack = next.track,
                upNextQueue = tail ?: cursor.upNextQueue,
                smartDjUpcoming = tail ?: cursor.smartDjUpcoming,
            )
        }
    }
    return destination
}

internal class PlaybackQueue(
    private val state: MutableStateFlow<DazzitUiState>,
    private val preview: TransitionPreview = TransitionPreview(),
) {
    // Clearing an already-empty tail is a user edit too. StateFlow conflates equal empty lists.
    private val revision = java.util.concurrent.atomic.AtomicLong()
    val editRevision get() = revision.get()

    /** A connection failure has no provider action. Only a confirmed unavailable song is removed. */
    fun onStreamFailure(track: LibraryTrack, take: QueueConsumption?, action: StreamFailureAction? = null) {
        if (action != null && streamFailureDropsTrack(action)) {
            fun same(item: LibraryTrack) = item.id == track.id ||
                (track.videoId != null && item.videoId == track.videoId)
            state.update { st ->
                st.copy(
                    queue = st.queue.filterNot(::same),
                    playOrder = st.playOrder.filterNot(::same),
                    upNextQueue = st.upNextQueue.filterNot(::same),
                    smartDjUpcoming = st.smartDjUpcoming.filterNot(::same),
                )
            }
            return
        }
        if (take == null) return
        state.update { st ->
            if (revision.get() != take.revision || st.upNextQueue !== take.tail ||
                st.smartDjUpcoming !== take.tail || st.localOnly
            ) st else st.copy(upNextQueue = take.upNext, smartDjUpcoming = take.upcoming, smartDjNote = take.note)
        }
    }

    fun enqueue(track: LibraryTrack, first: Boolean) {
        revision.incrementAndGet()
        state.update { st ->
            if (!st.allowsPlayback(track)) return@update st.copy(statusEvent = statusMessage("Switch to Mixed to queue online tracks"))
            val anchor = st.activeTrack ?: st.upNextQueue.firstOrNull()
            if (anchor != null && !st.sameQueueSource(anchor, track))
                return@update st.copy(statusEvent = statusMessage("Enable Mixed Queue"))
            val queue = buildList {
                if (first) add(track)
                st.upNextQueue.filterTo(this) { it.id != track.id && st.allowsPlayback(it) }
                if (!first) add(track)
            }
            st.copy(upNextQueue = queue, smartDjUpcoming = queue,
                statusEvent = statusMessage(if (first) "Playing next" else "Added to queue"))
        }
    }

    fun take(index: Int, onConsumed: (QueueConsumption) -> Unit = {}): LibraryTrack? {
        while (true) {
            val before = state.value
            val item = before.upNextQueue.getOrNull(index) ?: return null
            if (!before.allowsPlayback(item)) return null
            val tail = before.playableTracks(before.upNextQueue.drop(index + 1))
            val version = revision.incrementAndGet()
            if (state.compareAndSet(before, before.copy(upNextQueue = tail, smartDjUpcoming = tail))) {
                onConsumed(QueueConsumption(before.upNextQueue, before.smartDjUpcoming, before.smartDjNote, tail, version))
                return item
            }
        }
    }

    fun advance(
        manual: Boolean,
        memory: SmartSessionMemory,
        unreadable: UnreadableTracks? = null,
        steps: Int = 1,
        from: LibraryTrack? = null,
        onConsumed: (QueueConsumption) -> Unit = {},
    ): NextTrack? {
        while (true) {
            val st = state.value
            val cursor = if (from == null) st else st.copy(activeTrack = from)
            val destination = queueDestination(cursor, manual, steps, recovery = unreadable != null) { current, temperature, passed ->
                preview.take(current, current.activeTrack?.id)?.takeIf { passed.isEmpty() }
                    ?: LibraryShuffle.pick(current, memory, temperature, passed = passed)
            } ?: return null
            val next = destination.next
            if (unreadable?.canPlay(next.track.id) == false) return null
            val tail = destination.tail ?: return next
            val version = revision.incrementAndGet()
            if (state.compareAndSet(st, st.copy(upNextQueue = tail, smartDjUpcoming = tail, smartDjNote = destination.note))) {
                onConsumed(QueueConsumption(st.upNextQueue, st.smartDjUpcoming, st.smartDjNote, tail, version))
                return next
            }
        }
    }

    fun removeFromUpNext(index: Int) {
        revision.incrementAndGet()
        state.update { state ->
            if (index !in state.upNextQueue.indices) return@update state
            val updated = state.upNextQueue.toMutableList().apply { removeAt(index) }
            state.copy(upNextQueue = updated, smartDjUpcoming = updated)
        }
    }

    fun moveUpNext(fromIndex: Int, toIndex: Int) {
        revision.incrementAndGet()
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
        revision.incrementAndGet()
        state.update {
            it.copy(
                upNextQueue = emptyList(),
                smartDjUpcoming = emptyList(),
                smartDjActive = false,
            )
        }
    }
}
