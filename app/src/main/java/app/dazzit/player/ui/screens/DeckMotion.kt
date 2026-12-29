package app.dazzit.player.ui.screens

/**
 * Pure state coordinator for interruptible mechanical deck swaps (Vinyl, CD, Discman, Cassette,
 * Open Reel). Fast next/previous taps coalesce into one net skip delta and redirect the running
 * swap animation from its live pose instead of dropping or queuing animations.
 */
internal class DeckSwapCoordinator {
    var generation: Long = 0L
        private set
    var isSwapping: Boolean = false
        private set
    var pendingSkips: Int = 0
        private set
    var resumeAfterSwap: Boolean = false
        private set
    var activeDir: Int = 1
        private set
    var fromSwipe: Boolean = false
        private set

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
    ): StartResult {
        val normalizedDir = if (dir < 0) -1 else 1
        val already = isSwapping
        generation += 1L
        isSwapping = true
        activeDir = normalizedDir
        this.fromSwipe = fromSwipe
        val resume = if (already) {
            resumeAfterSwap || currentlyPlaying
        } else {
            currentlyPlaying
        }
        resumeAfterSwap = resume
        if (callSkipCallback) {
            pendingSkips += normalizedDir
        }
        val cancelOnly = already && callSkipCallback && pendingSkips == 0
        return StartResult(
            generation = generation,
            dir = normalizedDir,
            wasAlreadySwapping = already,
            resumeAfterSwap = resume,
            shouldPauseAudioNow = !already && currentlyPlaying,
            cancelOnly = cancelOnly,
        )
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
        if (isSwapping) {
            resumeAfterSwap = resume
        }
    }

    /** Cancels any active swap immediately. Returns `true` if a swap was in progress. */
    fun cancel(): Boolean {
        val was = isSwapping
        generation += 1L
        isSwapping = false
        pendingSkips = 0
        resumeAfterSwap = false
        fromSwipe = false
        return was
    }

    /** Marks the swap complete only when [gen] is still the latest active swap. */
    fun finish(gen: Long): Boolean {
        if (gen != generation) return false
        isSwapping = false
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

    fun requestOpen(): Long? {
        if (targetOpen && isMoving) return null
        generation += 1L
        targetOpen = true
        isMoving = true
        return generation
    }

    fun requestClose(): Long? {
        if (!targetOpen && isMoving) return null
        generation += 1L
        targetOpen = false
        isMoving = true
        return generation
    }

    fun cancel(settledOpen: Boolean) {
        generation += 1L
        targetOpen = settledOpen
        isMoving = false
    }

    fun finish(gen: Long): Boolean {
        if (gen != generation) return false
        isMoving = false
        return true
    }

    fun isCurrent(gen: Long): Boolean = gen == generation
}

/** Dispatches a coalesced skip count in one direction with no queued animation steps. */
internal fun applyNetSkips(
    skips: Int,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
) {
    if (skips > 0) {
        repeat(skips) { onSkipNext() }
    } else if (skips < 0) {
        repeat(-skips) { onSkipPrevious() }
    }
}
