package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import app.dazzit.player.ui.DazzitUiState

internal data class DeckPlaybackState(
    val playing: Boolean,
    val gate: Long? = null,
    val loadingResume: Boolean? = null,
)

internal class DeckPlayback(
    val read: () -> DeckPlaybackState,
    val skip: (Int, Boolean) -> Unit,
    val setLoadingResume: (Boolean) -> Unit,
    val cancelGate: () -> Unit,
    val play: (Long?) -> Unit,
)

@Composable
internal fun rememberDeckSwapCoordinator(
    state: DazzitUiState,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onToggle: () -> Unit,
    onCommit: (Long?) -> Unit,
    onCancel: () -> Unit,
    playOnDetach: () -> Boolean = { false },
): DeckSwapCoordinator {
    // Both app shells and the lock player provide the same live transport. Standalone
    // deck previews can still supply simple callbacks without a ViewModel.
    val vm = LocalAudioTools.current
    val latest by rememberUpdatedState(state)
    val next by rememberUpdatedState(onSkipNext)
    val previous by rememberUpdatedState(onSkipPrevious)
    val toggle by rememberUpdatedState(onToggle)
    val commit by rememberUpdatedState(onCommit)
    val cancel by rememberUpdatedState(onCancel)
    val pendingPlay by rememberUpdatedState(playOnDetach)
    val coordinator = remember(vm) {
        DeckSwapCoordinator(DeckPlayback(
            read = {
                val live = vm?.uiState?.value ?: latest
                DeckPlaybackState(live.isPlaying, live.mechanicalGateToken.takeIf { live.isMechanicalGatePending },
                    vm?.pendingDeckLoad?.resume)
            },
            skip = { delta, resume ->
                if (vm != null) vm.skipFromDeck(delta, resume)
                else if (delta > 0) next() else previous()
            },
            setLoadingResume = { vm?.pendingDeckLoad?.resume = it },
            cancelGate = { cancel() },
            play = { token -> if (token != null) commit(token) else toggle() },
        ))
    }
    DisposableEffect(coordinator) {
        onDispose { coordinator.detach(pendingPlay()) }
    }
    return coordinator
}

/**
 * State coordinator for interruptible mechanical deck swaps (Vinyl, CD, Discman, Cassette,
 * Open Reel). Fast next/previous taps coalesce into one net skip delta and redirect the running
 * swap animation from its live pose instead of dropping or queuing animations.
 */
internal class DeckSwapCoordinator(private val playback: DeckPlayback? = null) {
    var generation: Long = 0L
        private set
    var isSwapping by mutableStateOf(false)
        private set
    var pendingSkips: Int = 0
        private set
    var resumeAfterSwap by mutableStateOf(false)
        private set
    var activeDir: Int = 1
        private set
    var fromSwipe: Boolean = false
        private set

    var cancelReelMotion: (() -> Unit)? = null
    var reelSwap by mutableStateOf<StartResult?>(null)
        private set
    private var gate: Long? = null
    private var waitingForLoad = false

    fun intendedPlaying(actual: Boolean): Boolean = if (isSwapping) resumeAfterSwap else actual

    data class StartResult(
        val generation: Long,
        val dir: Int,
        val wasAlreadySwapping: Boolean,
        val resumeAfterSwap: Boolean,
        val shouldPauseAudioNow: Boolean,
        val cancelOnly: Boolean,
    )

    fun requestSwap(
        dir: Int,
        currentlyPlaying: Boolean,
        callSkipCallback: Boolean,
        fromSwipe: Boolean,
        playRequested: Boolean = false,
        unmountedSwipe: Boolean = false,
    ): StartResult {
        val normalizedDir = if (dir < 0) -1 else 1
        val already = isSwapping
        generation += 1L
        isSwapping = true
        activeDir = normalizedDir
        this.fromSwipe = fromSwipe
        val live = playback?.read?.invoke() ?: DeckPlaybackState(currentlyPlaying)
        val resume = when {
            unmountedSwipe -> false
            already -> resumeAfterSwap
            else -> playRequested || live.playing || live.gate != null || live.loadingResume == true
        }
        resumeAfterSwap = resume
        gate = live.gate
        // An automatic transition can be delivered before preparation, or just after Stop.
        // Only its own playback request may start it.
        waitingForLoad = live.loadingResume != null || (!callSkipCallback && live.gate == null && !live.playing)
        if (unmountedSwipe) setResumeAfterSwap(false)
        if (callSkipCallback) {
            pendingSkips += normalizedDir
        }
        val cancelOnly = already && callSkipCallback && pendingSkips == 0
        return StartResult(
            generation = generation,
            dir = normalizedDir,
            wasAlreadySwapping = already,
            resumeAfterSwap = resume,
            shouldPauseAudioNow = live.playing && (unmountedSwipe || (!already && !waitingForLoad)),
            cancelOnly = cancelOnly,
        )
    }

    /** The reel deck changes tracks immediately. A bare-reel swipe explicitly overrides Play. */
    fun skipReel(dir: Int, unmountedSwipe: Boolean, pause: () -> Unit) {
        val start = requestSwap(dir, currentlyPlaying = false, callSkipCallback = true,
            fromSwipe = unmountedSwipe, unmountedSwipe = unmountedSwipe)
        if (start.shouldPauseAudioNow) pause()
        applyPendingSkips(start.generation)
        reelSwap = start
    }

    /** Returns the accumulated net skip delta (`+N` next, `-N` prev) once for the latest swap. */
    fun consumePendingSkips(gen: Long): Int? {
        if (gen != generation) return null
        val skips = pendingSkips
        pendingSkips = 0
        return skips
    }

    /** Overrides whether playback should resume when the active swap finishes. */
    fun setResumeAfterSwap(resume: Boolean) {
        if (!isSwapping) return
        resumeAfterSwap = resume
        val transport = playback ?: return
        transport.setLoadingResume(resume)
        val live = transport.read()
        waitingForLoad = live.loadingResume != null
        if (!resume) {
            if (live.gate != null) transport.cancelGate()
            gate = null
        }
    }

    fun applyPendingSkips(gen: Long) {
        val delta = consumePendingSkips(gen) ?: return
        if (delta == 0 || playback == null) return
        playback.skip(delta, resumeAfterSwap)
        val live = playback.read()
        gate = live.gate
        waitingForLoad = live.loadingResume != null
        if (!resumeAfterSwap) setResumeAfterSwap(false)
    }

    /** Read again after the last mechanical delay. Never toggle the old song during a load. */
    fun commit(gen: Long, onStart: () -> Unit = {}) {
        if (!isSwapping || !isCurrent(gen) || !resumeAfterSwap || playback == null) return
        val live = playback.read()
        if (live.playing || live.loadingResume != null) return
        if (gate != null && gate != live.gate) return
        if (waitingForLoad && live.gate == null) return
        onStart()
        playback.play(live.gate)
    }

    /** Disposal can precede the exit animation's skip point, or follow it. Consume exactly once. */
    fun detach(playOnClose: Boolean = false) {
        if (!isSwapping) {
            if (playOnClose && playback != null) {
                val live = playback.read()
                if (!live.playing && live.loadingResume == null) playback.play(live.gate)
            }
            return
        }
        val gen = generation
        applyPendingSkips(gen)
        commit(gen)
        finish(gen)
    }

    /** Cancels any active swap immediately. Returns `true` if a swap was in progress. */
    fun cancel(): Boolean {
        val was = isSwapping
        if (was) setResumeAfterSwap(false)
        cancelReelMotion?.invoke()
        generation += 1L
        isSwapping = false
        reelSwap = null
        pendingSkips = 0
        resumeAfterSwap = false
        fromSwipe = false
        return was
    }

    /** Marks the swap complete only when [gen] is still the latest active swap. */
    fun finish(gen: Long): Boolean {
        if (!isSwapping || gen != generation) return false
        isSwapping = false
        reelSwap = null
        pendingSkips = 0
        resumeAfterSwap = false
        fromSwipe = false
        return true
    }

    fun isCurrent(gen: Long): Boolean = gen == generation
}

/**
 * Pure generation tracker for interruptible deck doors, lids, and motorized trays so pressing
 * open/close/eject mid-travel cancels the superseded step and reverses immediately.
 */
internal class DeckDoorCoordinator(initialOpen: Boolean = false) {
    var generation: Long = 0L
        private set
    var targetOpen: Boolean = initialOpen
        private set
    var isMoving: Boolean = false
        private set

    /** Whether music should start once the door has closed. A skip that cuts the closing short reads this first. */
    var resumeOnClose by mutableStateOf(false)
        private set

    fun shouldClose(settledOpen: Boolean): Boolean = if (isMoving) targetOpen else settledOpen

    fun cancelPlay() {
        resumeOnClose = false
    }

    fun requestOpen(): Long? {
        if (targetOpen && isMoving) return null
        generation += 1L
        resumeOnClose = false
        targetOpen = true
        isMoving = true
        return generation
    }

    /** Returns null when already closing. Play pressed meanwhile still counts through [resume]. */
    fun requestClose(resume: Boolean = false): Long? {
        if (!targetOpen && isMoving) {
            resumeOnClose = resumeOnClose || resume
            return null
        }
        generation += 1L
        resumeOnClose = resume
        targetOpen = false
        isMoving = true
        return generation
    }

    fun cancel(settledOpen: Boolean) {
        generation += 1L
        targetOpen = settledOpen
        isMoving = false
        resumeOnClose = false
    }

    fun finish(gen: Long): Boolean {
        if (gen != generation) return false
        isMoving = false
        resumeOnClose = false
        return true
    }

    fun isCurrent(gen: Long): Boolean = gen == generation
}

/**
 * A single knock that rings out around zero. Knocking again continues from where it is, so repeats never queue.
 */
internal suspend fun Animatable<Float, AnimationVector1D>.knock(peak: Float) {
    animateTo(0f, spring(dampingRatio = 0.22f, stiffness = 3600f), initialVelocity = peak * 84f)
}
