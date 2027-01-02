package app.dazzit.player

import app.dazzit.player.dap.*
import org.junit.Assert.*
import org.junit.Test

class DapNavigationTest {
    @Test fun modeDefaultsAndOverrides() {
        val nav = listOf(Action.EARLIER, Action.LATER, Action.SELECT, Action.PLAY, Action.BACK, Action.NEXT_REGION)
        val media = listOf(Action.SYSTEM, Action.SYSTEM, Action.RADIAL_MENU, Action.PLAY, Action.PREVIOUS, Action.NEXT)
        for ((index, key) in Button.entries.withIndex()) {
            assertEquals(nav[index], resolveAction(key, Action.MODE, true, true))
            assertEquals(media[index], resolveAction(key, Action.MODE, true, false))
            for (mode in listOf(true, false)) {
                assertEquals(Action.SYSTEM, resolveAction(key, Action.MODE, false, mode))
                assertEquals(Action.SYSTEM, resolveAction(key, Action.SYSTEM, true, mode))
                assertEquals(Action.LIKE, resolveAction(key, Action.LIKE, true, mode))
                assertNull(holdAction(key, Action.MODE, false, mode))
            }
        }
        assertEquals(Action.RADIAL_MENU, holdAction(Button.CENTER, Action.MODE, true, true))
        assertEquals(Action.SWITCH_MODE, holdAction(Button.PLAY, Action.MODE, true, false))
        assertNull(holdAction(Button.NEXT, Action.BACK, true, false))
    }

    @Test fun modeHoldsReversalAndPocketEscape() {
        check(holdAction(Button.PREVIOUS, Action.MODE, true, true) == Action.PLAYER_HOME)
        check(holdAction(Button.NEXT, Action.MODE, true, true) == Action.APPS)
        check(holdAction(Button.PREVIOUS, Action.MODE, true, false) == Action.REWIND)
        check(holdAction(Button.NEXT, Action.MODE, true, false) == Action.FORWARD)
        check(resolveAction(Button.UP, Action.MODE, true, true, true) == Action.LATER)
        check(resolveAction(Button.DOWN, Action.MODE, true, true, true) == Action.EARLIER)
        check(resolveAction(Button.UP, Action.MODE, true, false, true) == Action.SYSTEM)
        check(resolveAction(Button.DOWN, Action.LIKE, true, true, true) == Action.LIKE)
        check(!unlockPocket(Button.CENTER, 799))
        check(unlockPocket(Button.CENTER, 800))
        check(!unlockPocket(Button.PLAY, 2000))
    }

    @Test fun reverseCancelsWithoutConfirming() {
        val slider = SliderAdjustment()
        var value = 0
        var commits = 0
        fun send(action: Action) = slider.handle(action, { value += it }, { commits++ }, { value = 0 })
        for (end in listOf(Action.BACK, Action.SELECT)) {
            check(send(Action.SELECT) && send(Action.EARLIER) && send(end))
            check(value == commits)
        }
        check(commits == 1)
    }

    @Test fun legacyPresetMustMatchExactly() {
        val old = mapOf(Button.UP to Action.UP, Button.DOWN to Action.DOWN, Button.CENTER to Action.SELECT,
            Button.PLAY to Action.PLAY, Button.PREVIOUS to Action.BACK, Button.NEXT to Action.APPS)
        assertTrue(legacyPreset(old))
        assertFalse(legacyPreset(old + (Button.NEXT to Action.LIKE)))
        assertFalse(legacyPreset(old - Button.CENTER))
    }

    @Test fun deckEndsResumeTraversalAndScrollOnlyRevealsClippedEdge() {
        assertNull(nextTarget(0, 1, 0))
        assertNull(nextTarget(0, -1, 4))
        assertEquals(1, nextTarget(0, 1, 4))
        assertEquals(2, nextTarget(3, -1, 4))
        assertNull(nextTarget(3, 1, 4))
        assertEquals(0f, revealDelta(40f, 88f, 112f), 0f)
        assertEquals(-8f, revealDelta(-8f, 40f, 112f), 0f)
        assertEquals(12f, revealDelta(76f, 124f, 112f), 0f)
        assertEquals(0f, revealDelta(-10f, 130f, 112f), 0f)
    }

    @Test fun focusedRowClearsTheBarsWhenItFitsBetweenThem() {
        assertEquals(0f, revealDelta(100f, 150f, 400f, 50f, 120f), 0f)
        assertEquals(30f, revealDelta(260f, 310f, 400f, 50f, 120f), 0f)
        assertEquals(-20f, revealDelta(30f, 80f, 400f, 50f, 120f), 0f)
        // Too tall to fit between the bars, so only the real edges count.
        assertEquals(0f, revealDelta(40f, 390f, 400f, 50f, 120f), 0f)
        assertEquals(20f, revealDelta(40f, 420f, 400f, 50f, 120f), 0f)
    }

    @Test fun sliderFinishesOnlyOnceOnCenterOrBack() {
        val slider = SliderAdjustment()
        var value = 0
        var finished = 0
        fun turn(action: Action) = slider.handle(action, { value += it }, { finished++ })
        assertFalse(turn(Action.LATER))
        for (exit in listOf(Action.BACK, Action.SELECT)) {
            assertTrue(turn(Action.SELECT))
            assertTrue(slider.active)
            repeat(5) { assertTrue(turn(Action.EARLIER)) }
            assertTrue(turn(Action.LATER))
            assertTrue(turn(exit))
            assertFalse(turn(Action.BACK))
            assertFalse(slider.active)
        }
        assertEquals(8, value)
        assertEquals(2, finished)
    }

    @Test fun autoPlayRestChecksCategoryAndCurrentTrack() {
        assertEquals(450L, AUTO_PLAY_REST_MS)
        assertTrue(shouldTriggerAutoPlay("track-2", "track-1", autoPlayEnabled = true, isSingleTrackCategory = true))
        assertFalse(shouldTriggerAutoPlay("track-1", "track-1", autoPlayEnabled = true, isSingleTrackCategory = true))
        assertFalse(shouldTriggerAutoPlay(null, "track-1", autoPlayEnabled = true, isSingleTrackCategory = true))
        assertFalse(shouldTriggerAutoPlay("track-2", "track-1", autoPlayEnabled = false, isSingleTrackCategory = true))
        assertFalse(shouldTriggerAutoPlay("track-2", "track-1", autoPlayEnabled = true, isSingleTrackCategory = false))
    }

    @Test fun letterJumpFindsDistinctLettersAndBoundaries() {
        val letters = listOf('A', 'A', 'B', 'B', 'B', 'M', 'Z')
        assertEquals(listOf('A', 'B', 'M', 'Z'), distinctLetters(letters))
        assertEquals(0, jumpToLetterIndex(letters, 'A'))
        assertEquals(2, jumpToLetterIndex(letters, 'B'))
        assertNull(jumpToLetterIndex(letters, 'Q'))
        assertEquals(2, nextLetterJumpIndex(letters, 0, 1))
        assertEquals(2, nextLetterJumpIndex(letters, 1, 1))
        assertEquals(5, nextLetterJumpIndex(letters, 3, 1))
        assertNull(nextLetterJumpIndex(letters, 6, 1))
        assertEquals(2, nextLetterJumpIndex(letters, 5, -1))
        assertEquals(0, nextLetterJumpIndex(letters, 4, -1))
        assertNull(nextLetterJumpIndex(letters, 1, -1))
        assertNull(nextLetterJumpIndex(emptyList(), 0, 1))
        assertNull(nextLetterJumpIndex(letters, 2, 0))
    }

    @Test fun fastWheelBurstRequiresConsecutiveSameDirectionTurnsAndLongList() {
        assertFalse(shouldUseLetterJumpBurst(39))
        assertTrue(shouldUseLetterJumpBurst(40))
        val burst = WheelBurstTracker(minTurns = 4, maxGapMs = 140L)
        assertFalse(burst.record(100L, 1))
        assertFalse(burst.record(180L, 1))
        assertFalse(burst.record(260L, 1))
        assertTrue(burst.record(350L, 1))
        // Direction flip or slow gap resets the streak.
        assertFalse(burst.record(400L, -1))
        assertFalse(burst.record(480L, -1))
        assertFalse(burst.record(700L, -1))
        burst.reset()
        assertFalse(burst.record(800L, 1))
    }
}
