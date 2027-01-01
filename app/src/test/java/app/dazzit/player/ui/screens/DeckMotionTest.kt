package app.dazzit.player.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckMotionTest {
    @Test
    fun fastNextTapsCoalesceAndPreserveResumeState() {
        val coord = DeckSwapCoordinator()
        val first = coord.requestSwap(dir = 1, currentlyPlaying = true, callSkipCallback = true, fromSwipe = false)
        assertFalse(first.wasAlreadySwapping)
        assertTrue(first.shouldPauseAudioNow)
        assertTrue(first.resumeAfterSwap)
        assertFalse(first.cancelOnly)

        val second = coord.requestSwap(dir = 1, currentlyPlaying = false, callSkipCallback = true, fromSwipe = false)
        assertTrue(second.wasAlreadySwapping)
        assertFalse(second.shouldPauseAudioNow)
        assertTrue(second.resumeAfterSwap)
        assertFalse(second.cancelOnly)

        val third = coord.requestSwap(dir = 1, currentlyPlaying = false, callSkipCallback = true, fromSwipe = false)
        assertEquals(3, coord.pendingSkips)
        assertNull(coord.consumePendingSkips(first.generation))
        assertFalse(coord.finish(second.generation))
        assertTrue(coord.isSwapping)
        assertEquals(3, coord.consumePendingSkips(third.generation))
        assertEquals(0, coord.pendingSkips)
        assertTrue(coord.finish(third.generation))
        assertFalse(coord.isSwapping)
    }

    @Test
    fun nextThenPreviousMidExitCancelsWithoutSkipping() {
        val coord = DeckSwapCoordinator()
        val next = coord.requestSwap(dir = 1, currentlyPlaying = true, callSkipCallback = true, fromSwipe = false)
        val prev = coord.requestSwap(dir = -1, currentlyPlaying = false, callSkipCallback = true, fromSwipe = false)
        assertTrue(prev.wasAlreadySwapping)
        assertTrue(prev.cancelOnly)
        assertTrue(prev.resumeAfterSwap)
        assertNull(coord.consumePendingSkips(next.generation))
        assertEquals(0, coord.consumePendingSkips(prev.generation))
        assertTrue(coord.finish(prev.generation))
    }

    @Test
    fun reversingDuringEnterPhaseStartsNewSwapOppositeWay() {
        val coord = DeckSwapCoordinator()
        val first = coord.requestSwap(dir = 1, currentlyPlaying = true, callSkipCallback = true, fromSwipe = false)
        assertEquals(1, coord.consumePendingSkips(first.generation))
        val back = coord.requestSwap(dir = -1, currentlyPlaying = false, callSkipCallback = true, fromSwipe = false)
        assertFalse(back.cancelOnly)
        assertEquals(-1, coord.consumePendingSkips(back.generation))
        assertTrue(back.resumeAfterSwap)
    }

    @Test
    fun cancelClearsPendingWorkAndRejectsStaleFinish() {
        val coord = DeckSwapCoordinator()
        val first = coord.requestSwap(dir = 1, currentlyPlaying = true, callSkipCallback = true, fromSwipe = false)
        assertTrue(coord.cancel())
        assertFalse(coord.isSwapping)
        assertEquals(0, coord.pendingSkips)
        assertFalse(coord.resumeAfterSwap)
        assertFalse(coord.finish(first.generation))
    }

    @Test
    fun autoAdvanceDoesNotAddExtraSkipWhenUserInterrupts() {
        val coord = DeckSwapCoordinator()
        coord.requestSwap(dir = 1, currentlyPlaying = true, callSkipCallback = false, fromSwipe = false)
        assertEquals(0, coord.pendingSkips)
        val manual = coord.requestSwap(dir = 1, currentlyPlaying = false, callSkipCallback = true, fromSwipe = false)
        assertFalse(manual.cancelOnly)
        assertEquals(1, coord.consumePendingSkips(manual.generation))
    }

    @Test
    fun doorCoordinatorReversesMidTravelAndIgnoresStaleFinish() {
        val door = DeckDoorCoordinator(initialOpen = false)
        val openGen = door.requestOpen()!!
        assertTrue(door.targetOpen)
        assertTrue(door.isMoving)
        assertNull(door.requestOpen())

        val closeGen = door.requestClose()!!
        assertFalse(door.targetOpen)
        assertTrue(door.isMoving)
        assertFalse(door.finish(openGen))
        assertTrue(door.isMoving)
        assertTrue(door.finish(closeGen))
        assertFalse(door.isMoving)
    }

    @Test
    fun playPressedWhileTheDoorClosesIsRememberedUntilItLands() {
        val door = DeckDoorCoordinator(initialOpen = true)
        val closeGen = door.requestClose()!!
        assertFalse(door.resumeOnClose)
        assertNull(door.requestClose(resume = true))
        assertTrue(door.resumeOnClose)
        assertTrue(door.finish(closeGen))
        assertFalse(door.resumeOnClose)
    }

    @Test
    fun openingAgainForgetsTheWaitingPlay() {
        val door = DeckDoorCoordinator(initialOpen = true)
        door.requestClose(resume = true)
        door.requestOpen()
        assertFalse(door.resumeOnClose)
    }

    private class Transport {
        var live = DeckPlaybackState(playing = false)
        val skips = mutableListOf<Pair<Int, Boolean>>()
        val plays = mutableListOf<Long?>()
        var cancels = 0
        var deferred = false
        val coordinator = DeckSwapCoordinator(DeckPlayback(
            read = { live },
            skip = { delta, resume ->
                skips.add(delta to resume)
                // The UI still has the old snapshot when the transport publishes the new gate.
                live = if (deferred) DeckPlaybackState(false, loadingResume = resume, revision = live.revision + 1)
                    else DeckPlaybackState(false, gate = 42L, revision = live.revision + 1)
            },
            setLoadingResume = { if (live.loadingResume != null) live = live.copy(loadingResume = it) },
            cancelGate = { cancels++; live = live.copy(gate = null, revision = live.revision + 1) },
            play = { token -> plays.add(token); live = DeckPlaybackState(true) },
        ))
    }

    @Test fun systemStopDuringExitDropsTheSkipEvenWhenDisposing() {
        for (dispose in listOf(false, true)) {
            val deck = Transport()
            deck.live = DeckPlaybackState(true)
            val coord = deck.coordinator
            val start = coord.requestSwap(1, true, true, false)
            coord.pauseForSwap { deck.live = DeckPlaybackState(false, revision = 1) }
            deck.live = DeckPlaybackState(false, revision = 2) // Stop, same song and playing flag.
            if (dispose) coord.detach() else {
                coord.applyPendingSkips(start.generation)
                coord.commit(start.generation)
                coord.finish(start.generation)
            }
            assertEquals(0, coord.pendingSkips)
            assertTrue(deck.skips.isEmpty())
            assertTrue(deck.plays.isEmpty())
            assertEquals(0, deck.cancels)
        }
    }

    @Test fun aSkipWithNowhereToGoLeavesTheDeckStill() {
        var open = false
        val stayed = mutableListOf<Int>()
        val coord = DeckSwapCoordinator(DeckPlayback(
            read = { DeckPlaybackState(playing = true) }, skip = { _, _ -> }, setLoadingResume = {},
            cancelGate = {}, play = {}, canSkip = { open }, stay = { stayed.add(it) },
        ))
        assertTrue(coord.staysPut(1))
        coord.skipReel(-1, unmountedSwipe = true) { throw AssertionError("the song must keep playing") }
        assertEquals(listOf(1, -1), stayed)
        assertFalse(coord.isSwapping)
        open = true
        assertFalse(coord.staysPut(1))
        coord.requestSwap(1, true, true, false)
        open = false
        assertFalse(coord.staysPut(-1)) // Takes back the skip that is still moving.
    }

    @Test fun aGateIsAnsweredOnceEvenWhileTheScreenStillShowsIt() {
        val deck = Transport()
        val coord = deck.coordinator
        deck.live = DeckPlaybackState(false, gate = 5L)
        assertTrue(coord.wantsGate(5L))
        coord.dropGate()
        assertEquals(1, deck.cancels)
        assertFalse(coord.wantsGate(5L))
        deck.live = DeckPlaybackState(false, gate = 6L)
        assertFalse(coord.wantsGate(5L))
        assertTrue(coord.wantsGate(6L))
        deck.live = DeckPlaybackState(true)
        assertFalse(coord.wantsGate(6L))
    }

    @Test fun systemPauseAfterSkipPreventsToggleEvenWithoutAGate() {
        val deck = Transport()
        val coord = deck.coordinator
        val start = coord.requestSwap(1, false, true, false)
        coord.applyPendingSkips(start.generation)
        coord.requestResume(true)
        deck.live = deck.live.copy(revision = deck.live.revision + 1)
        coord.detach()
        assertTrue(deck.plays.isEmpty())
    }

    @Test fun queueSelectionDuringEntryKeepsItsGateForNormalHandling() {
        val deck = Transport()
        val coord = deck.coordinator
        val start = coord.requestSwap(1, false, true, false, playRequested = true)
        coord.applyPendingSkips(start.generation)
        deck.live = DeckPlaybackState(false, gate = 43L, revision = deck.live.revision + 1)
        coord.commit(start.generation)
        assertTrue(deck.plays.isEmpty())
        assertEquals(0, deck.cancels)
        assertTrue(coord.finish(start.generation))
        assertEquals(43L, deck.live.gate)
        coord.settleHiddenReel()
        assertEquals(listOf(43L), deck.plays)
    }

    @Test fun hiddenReelCommitsAutomaticAdvanceOnceAndLeavesMountedStageInCharge() {
        val deck = Transport()
        val coord = deck.coordinator
        deck.live = DeckPlaybackState(false, gate = 51L, revision = 1)
        coord.cancelReelMotion = {}
        coord.settleHiddenReel()
        assertTrue(deck.plays.isEmpty())
        coord.cancelReelMotion = null
        coord.settleHiddenReel()
        coord.settleHiddenReel()
        assertEquals(listOf(51L), deck.plays)
    }

    @Test fun pauseDuringAHeadsetSkipStopsTheSongThatAlreadyStarted() {
        var live = DeckPlaybackState(playing = true)
        val coord = DeckSwapCoordinator(DeckPlayback(
            read = { live },
            skip = { _, _ -> },
            setLoadingResume = {},
            cancelGate = {},
            play = { live = live.copy(playing = !live.playing, revision = live.revision + 1) },
        ))
        val start = coord.requestSwap(1, true, callSkipCallback = false, fromSwipe = false)
        assertTrue(coord.handlePlayPress())
        assertFalse(live.playing)
        coord.commit(start.generation)
        assertFalse(live.playing)
        assertTrue(coord.handlePlayPress())
        coord.commit(start.generation)
        assertTrue(live.playing)
    }

    @Test fun playArrowDuringSwapNeverTogglesAPlayRequestOff() {
        val deck = Transport()
        val coord = deck.coordinator
        val start = coord.requestSwap(1, false, true, false)
        repeat(2) { assertTrue(coord.handlePlayPress(playOnly = true)) }
        coord.pauseForSwap { deck.live = deck.live.copy(revision = 1) }
        coord.applyPendingSkips(start.generation)
        coord.commit(start.generation)
        assertEquals(listOf(1 to true), deck.skips)
        assertEquals(listOf(42L), deck.plays)
    }

    @Test fun unmountedSwipeOverridesAnEarlierReelPlayAndCancelsBothRequests() {
        val deck = Transport()
        deck.live = DeckPlaybackState(false, gate = 41L)
        val coord = deck.coordinator
        val first = coord.requestSwap(1, false, false, false, playRequested = true)
        coord.skipReel(-1, unmountedSwipe = true) { error("Already paused") }
        assertFalse(coord.finish(first.generation))
        assertFalse(coord.resumeAfterSwap)
        assertEquals(listOf(-1 to false), deck.skips)
        assertEquals(2, deck.cancels)
        coord.detach()
        assertTrue(deck.plays.isEmpty())
    }

    @Test fun aReelSwipeAlsoPausesAudioThatStartedDuringThePreviousSwap() {
        val deck = Transport()
        val coord = deck.coordinator
        coord.requestSwap(1, false, false, false, playRequested = true)
        deck.live = DeckPlaybackState(true)
        var pauses = 0
        coord.skipReel(1, unmountedSwipe = true) { pauses++ }
        assertEquals(1, pauses)
        assertFalse(coord.resumeAfterSwap)
    }

    @Test fun instantaneousPausedSkipCancelsTheNewGateBeforeRecomposition() {
        val deck = Transport()
        val coord = deck.coordinator
        val start = coord.requestSwap(1, false, true, false)
        coord.applyPendingSkips(start.generation)
        coord.commit(start.generation)
        assertNull(deck.live.gate)
        assertEquals(1, deck.cancels)
        assertTrue(deck.plays.isEmpty())
    }

    @Test fun automaticAdvanceKeepsThePendingTokenWhileTheEngineIsPaused() {
        val deck = Transport()
        deck.live = DeckPlaybackState(false, gate = 93L)
        val coord = deck.coordinator
        val start = coord.requestSwap(1, false, false, false)
        assertTrue(start.resumeAfterSwap)
        assertFalse(start.shouldPauseAudioNow)
        coord.applyPendingSkips(start.generation)
        coord.commit(start.generation)
        assertEquals(listOf(93L), deck.plays)
        assertTrue(deck.skips.isEmpty())
        assertEquals(0, deck.cancels)
    }

    @Test fun stopInvalidatesTheCloseAndSwapBeforeALateCommitOrDisposal() {
        val deck = Transport()
        val door = DeckDoorCoordinator(true)
        val closing = door.requestClose(resume = true)!!
        val coord = deck.coordinator
        val swap = coord.requestSwap(1, false, true, false, playRequested = door.resumeOnClose)
        deck.live = DeckPlaybackState(false, gate = 17L)
        door.cancel(settledOpen = true)
        coord.cancel()
        assertNull(deck.live.gate)
        assertFalse(door.finish(closing))
        assertFalse(door.resumeOnClose)
        coord.commit(swap.generation)
        coord.detach()
        assertTrue(deck.skips.isEmpty())
        assertTrue(deck.plays.isEmpty())
    }

    @Test fun playIsIdempotentAndPauseDuringTheLastDelayWins() {
        val deck = Transport()
        val coord = deck.coordinator
        val start = coord.requestSwap(1, false, true, false)
        coord.requestResume(true)
        coord.requestResume(true)
        assertTrue(coord.intendedPlaying(false))
        coord.applyPendingSkips(start.generation)
        coord.requestResume(false)
        assertFalse(coord.intendedPlaying(true))
        coord.commit(start.generation)
        assertTrue(deck.plays.isEmpty())
        assertNull(deck.live.gate)
    }

    @Test fun leavingBeforeOrAfterTheExitLoadsAndResumesExactlyOnce() {
        for (alreadyLoaded in listOf(false, true)) {
            val deck = Transport()
            val coord = deck.coordinator
            val start = coord.requestSwap(1, false, true, false, playRequested = true)
            if (alreadyLoaded) coord.applyPendingSkips(start.generation)
            coord.detach()
            coord.detach()
            coord.applyPendingSkips(start.generation)
            coord.commit(start.generation)
            assertEquals(listOf(1 to true), deck.skips)
            assertEquals(listOf(42L), deck.plays)
        }
    }

    @Test fun leavingDuringAClosingPlayHonoursThePendingToken() {
        val deck = Transport()
        deck.live = DeckPlaybackState(false, gate = 51L)
        deck.coordinator.detach(playOnClose = true)
        assertEquals(listOf(51L), deck.plays)
    }

    @Test fun aCancelledGateNeverFallsBackToTogglingPlayback() {
        val deck = Transport()
        deck.live = DeckPlaybackState(false, gate = 77L)
        val start = deck.coordinator.requestSwap(1, false, false, false)
        deck.live = DeckPlaybackState(false)
        deck.coordinator.commit(start.generation)
        assertTrue(deck.plays.isEmpty())
    }

    @Test fun twoOnlineNextsDispatchOneDestinationAndNeverToggleTheOldTrack() {
        val deck = Transport()
        deck.deferred = true
        val coord = deck.coordinator
        coord.requestSwap(1, false, true, false, playRequested = true)
        val last = coord.requestSwap(1, false, true, false)
        coord.applyPendingSkips(last.generation)
        coord.commit(last.generation)
        assertEquals(listOf(2 to true), deck.skips)
        assertTrue(deck.plays.isEmpty())
        coord.requestResume(false)
        coord.detach()
        assertEquals(false, deck.live.loadingResume)
    }

    @Test fun ejectReversesBeforeTheClosingLatchChangesTheVisibleDoor() {
        val door = DeckDoorCoordinator(true)
        val close = door.requestClose(resume = true)!!
        assertFalse(door.shouldClose(settledOpen = true))
        val open = door.requestOpen()!!
        assertFalse(door.finish(close))
        assertTrue(door.shouldClose(settledOpen = false))
        assertTrue(door.finish(open))
    }
}
