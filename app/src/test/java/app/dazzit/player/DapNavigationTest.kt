package app.dazzit.player

import app.dazzit.player.dap.*
import org.junit.Assert.*
import org.junit.Test

class DapNavigationTest {
    @Test fun modeDefaultsAndOverrides() {
        val nav = listOf(Action.EARLIER, Action.LATER, Action.SELECT, Action.PLAY, Action.BACK, Action.APPS)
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
}
