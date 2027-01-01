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

    @Test
    fun applyNetSkipsInvokesMatchingCallbackCount() {
        var nextCount = 0
        var prevCount = 0
        applyNetSkips(3, { nextCount++ }, { prevCount++ })
        applyNetSkips(-2, { nextCount++ }, { prevCount++ })
        applyNetSkips(0, { nextCount++ }, { prevCount++ })
        assertEquals(3, nextCount)
        assertEquals(2, prevCount)
    }
}
