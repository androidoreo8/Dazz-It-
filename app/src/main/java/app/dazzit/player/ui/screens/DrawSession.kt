package app.dazzit.player.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.UnavailableTracksStore
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.sameQueueSource
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalDazzDraw = staticCompositionLocalOf<DazzDraw?> { null }

internal enum class DrawPage { Banner, Ready, Loading, Opening, Cards, Spotlight, Summary, Detail, Error }
internal enum class DrawSource { Tab, Row, Strip }
internal enum class DrawAction { Play, Next, Add }

/** Activity scoped. Neither a configuration change nor a skip starts a new native request. */
internal class DazzDraw : ViewModel() {
    var open by mutableStateOf(false)
        private set
    var closing by mutableStateOf(false)
        private set
    var source = DrawSource.Tab
        private set
    var origin by mutableStateOf(Offset.Zero)
    var entry by mutableFloatStateOf(0f)
    var elapsed by mutableFloatStateOf(0f)
    var page by mutableStateOf(DrawPage.Banner)
        private set
    var filters by mutableStateOf(false)
    var savedOnly by mutableStateOf(false)
    var likedOnly by mutableStateOf(false)
    var error by mutableStateOf("")
        private set
    var count by mutableIntStateOf(1)
        private set
    var picks by mutableStateOf(emptyList<DrawPick>())
        private set
    var index by mutableIntStateOf(0)
        private set
    var best = 0
        private set
    var bestSeen = false
    var upgrade = false
        private set
    /** The grid is dealt out once per pull, not every time a cover is closed. */
    var dealt = false
    private var skipped = false
    private var seen = emptySet<String>()
    private var job: Job? = null

    fun show(center: Offset, trigger: DrawSource) {
        if (open) return
        source = trigger
        origin = center
        entry = 0f
        closing = false
        open = true
    }

    fun dismiss() {
        closing = true
        job?.cancel()
        picks.forEach { it.handle.finish(false) }
    }

    fun closed() {
        open = false
        savedOnly = false
        likedOnly = false
        reset()
    }

    override fun onCleared() = dismiss()

    fun back() {
        when {
            filters -> filters = false
            page == DrawPage.Ready -> page = DrawPage.Banner
            page == DrawPage.Detail && picks.size > 1 -> page = DrawPage.Summary
            else -> dismiss()
        }
    }

    fun reset() {
        picks.forEach { it.handle.finish(false) }
        picks = emptyList()
        seen = emptySet()
        filters = false
        page = DrawPage.Banner
    }

    fun arm(amount: Int) {
        if (closing || page == DrawPage.Loading) return
        picks.forEach { it.handle.finish(false) }
        picks = emptyList()
        count = amount
        filters = false
        page = DrawPage.Ready
    }

    fun release(vm: DazzitViewModel, saved: Set<String>?) {
        if (closing || page != DrawPage.Ready || (savedOnly && saved == null)) return
        page = DrawPage.Loading
        skipped = false
        bestSeen = false
        val live = vm.uiState.value
        val liked = live.settings.likedTrackIds
        val bookmarks = saved.takeIf { savedOnly }
        val filter = liked.takeIf { likedOnly }
        val previous = seen
        val amount = count
        job = viewModelScope.launch {
            var pending = emptyList<DrawPick>()
            var empty = false
            try {
                // Keep ownership here even if the main-thread handoff is cancelled.
                withContext(Dispatchers.Default) {
                    val catalog = localDrawCatalog(live.queue, live.queue.asSequence(),
                        UnavailableTracksStore.ids.value, live.activeTrack?.id, seen = previous)
                    val pool = drawChoices(catalog, bookmarks, filter)
                    empty = pool.isEmpty()
                    pending = drawBatch(pool, live.upNextQueue.mapTo(HashSet()) { it.id },
                        amount, live.playCountsById, liked)
                }
                if (pending.isEmpty()) {
                    fail(if (empty) "No more matching songs" else "Draw unavailable")
                    return@launch
                }
                picks = pending
                pending = emptyList()
                if (!picks.all { valid(vm, it) }) {
                    fail("Song or queue changed")
                    return@launch
                }
                seen = previous + picks.map { it.track.id }
                best = picks.indices.minBy { picks[it].tier.tint.ordinal }
                upgrade = Random.nextInt(4) == 0
                dealt = false
                scene(DrawPage.Opening, 0)
                if (skipped) skip()
            } catch (_: LinkageError) {
                coroutineContext.ensureActive()
                fail("Draw unavailable")
            } finally {
                pending.forEach { it.handle.finish(false) }
            }
        }
    }

    private fun scene(next: DrawPage, card: Int) {
        elapsed = 0f
        index = card
        page = next
    }

    fun skip() {
        when (page) {
            DrawPage.Loading -> skipped = true
            DrawPage.Opening, DrawPage.Cards -> if (!bestSeen) scene(DrawPage.Spotlight, best) else result()
            DrawPage.Spotlight -> result()
            else -> Unit
        }
    }

    fun advance() {
        if (page == DrawPage.Opening && picks.size > 1) scene(DrawPage.Cards, 0)
        else if (page == DrawPage.Cards && index < picks.lastIndex) scene(DrawPage.Cards, index + 1)
        else result()
    }

    fun result() {
        page = if (picks.size > 1) DrawPage.Summary else DrawPage.Detail
    }

    fun details(card: Int) = scene(DrawPage.Detail, card)

    private fun fail(message: String) {
        picks.forEach { it.handle.finish(false) }
        picks = emptyList()
        error = message
        page = DrawPage.Error
    }

    fun recheck(vm: DazzitViewModel) {
        if (!closing && picks.any { !valid(vm, it) }) fail("Song or queue changed")
    }

    fun valid(vm: DazzitViewModel, pick: DrawPick): Boolean {
        val live = vm.uiState.value
        val waiting = live.upNextQueue
        return !closing && pick in picks &&
            (!likedOnly || pick.track.id in live.settings.likedTrackIds) &&
            (!pick.queued || waiting.none { it.id == pick.track.id && it != pick.track }) &&
            canAcceptDraw(pick.track, live.queue, live.activeTrack?.id,
                if (pick.queued) emptyList() else waiting, UnavailableTracksStore.ids.value)
    }

    fun accept(vm: DazzitViewModel, selection: List<DrawPick>, action: DrawAction) {
        if (closing || selection.isEmpty() || (page != DrawPage.Detail && page != DrawPage.Summary)) return
        val live = vm.uiState.value
        val anchor = live.activeTrack ?: live.upNextQueue.firstOrNull()
        if (action != DrawAction.Play && anchor != null && !live.sameQueueSource(anchor, selection.first().track)) {
            fail("Enable Mixed Queue")
            return
        }
        if (!selection.all { valid(vm, it) } || !selection.all { it.handle.finish(true) }) {
            fail("Song or queue changed")
            return
        }
        when (action) {
            DrawAction.Play -> if (selection.size > 1) vm.playTrackList(selection.map { it.track })
                else {
                    val track = selection.single().track
                    val at = live.upNextQueue.indexOfFirst { it.id == track.id }
                    if (at >= 0) {
                        vm.moveUpNext(at, 0)
                        vm.playFromUpNext(0)
                    } else vm.selectTrackAndPlay(track)
                }
            DrawAction.Next -> vm.playNext(selection.single().track)
            DrawAction.Add -> {
                selection.filterNot { it.queued }.forEach { vm.enqueueTrack(it.track) }
                selection.asReversed().filter { it.queued }.forEach { vm.playNext(it.track) }
            }
        }
        dismiss()
    }
}
