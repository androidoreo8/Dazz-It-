package app.dazzit.player

import app.dazzit.player.dap.*
import org.junit.Assert.*
import org.junit.Test

class WheelLogicTest {
    @Test fun fastTurnsTakeLongerStepsAndReset() {
        val accel = WheelAccel(maxGapMs = 100L)
        val steps = (0..11).map { accel.record(1000L + it * 50L, 1) }
        assertEquals(listOf(1, 1, 1, 1, 2, 2, 2, 2, 2, 4, 4, 4), steps)
        assertTrue(accel.lettering)
        assertEquals(1, accel.record(1600L, -1))
        assertFalse(accel.lettering)
        accel.record(1650L, -1)
        assertEquals(1, accel.record(2000L, -1))
        assertEquals(1, accel.streak)
    }

    @Test fun highlightFollowsItsItemThroughAReload() {
        val keys = listOf("a", "b", "c")
        assertEquals(1, restoreIndex(keys, "b", 1))
        assertEquals(2, restoreIndex(listOf("x", "a", "b"), "b", 1))
        assertEquals(1, restoreIndex(keys, "gone", 1))
        assertEquals(2, restoreIndex(keys, "gone", 9))
        assertEquals(0, restoreIndex(keys, null, 0))
        assertEquals(0, restoreIndex(emptyList(), "a", 5))
    }

    @Test fun scrollOnlyMovesWhenTheRowLeavesTheScreen() {
        assertNull(scrollTarget(3, 0, 0, 8))
        assertEquals(1, scrollTarget(8, 0, 0, 8))
        assertEquals(4, scrollTarget(4, 6, 0, 8))
        assertEquals(6, scrollTarget(6, 6, 12, 8))
        assertEquals(5, scrollTarget(5, 0, 0, 0))
    }

    @Test fun lettersTypeDeleteAndFinish() {
        var picker = LetterPicker()
        assertEquals("a", picker.key)
        picker = picker.press()!!.turn(1).press()!!
        assertEquals("ab", picker.text)
        picker = picker.space().delete().delete()
        assertEquals("a", picker.text)
        val shift = LetterPicker.KEYS.indexOf(LetterPicker.SHIFT)
        picker = picker.copy(cursor = shift).press()!!.copy(cursor = LetterPicker.FIRST_LETTER).press()!!
        assertEquals("aA", picker.text)
        assertNull(picker.copy(cursor = 0).press())
        assertEquals(LetterPicker.KEYS.last(), LetterPicker(cursor = 0).turn(-1).key)
    }

    @Test fun autoLayoutNeedsWheelKeysAndASmallPortraitScreen() {
        assertTrue(wheelLayoutOn(null, true, 384, 512))
        assertFalse(wheelLayoutOn(null, false, 384, 512))
        assertFalse(wheelLayoutOn("AUTO", true, 360, 800))
        assertFalse(wheelLayoutOn("AUTO", true, 512, 384))
        assertTrue(wheelLayoutOn("ON", false, 1200, 800))
        assertFalse(wheelLayoutOn("OFF", true, 384, 512))
    }

    @Test fun wheelLayoutMappingKeepsSongKeysAndOverrides() {
        fun short(key: Button, mapping: Action = Action.MODE, nav: Boolean = true) =
            resolveAction(key, mapping, true, nav, false, true)
        fun long(key: Button, mapping: Action = Action.MODE, nav: Boolean = true) =
            holdAction(key, mapping, true, nav, true)
        assertEquals(Action.PLAY_SELECT, short(Button.PLAY))
        assertEquals(Action.PREVIOUS, short(Button.PREVIOUS))
        assertEquals(Action.NEXT, short(Button.NEXT))
        assertEquals(Action.EARLIER, short(Button.UP))
        assertEquals(Action.SELECT, short(Button.CENTER))
        assertEquals(Action.ITEM_MENU, long(Button.PLAY))
        assertEquals(Action.REWIND, long(Button.PREVIOUS))
        assertEquals(Action.FORWARD, long(Button.NEXT))
        // Media mode is unchanged.
        assertEquals(Action.PLAY, short(Button.PLAY, nav = false))
        assertEquals(Action.SWITCH_MODE, long(Button.PLAY, nav = false))
        // The person's own choice wins.
        assertEquals(Action.LIKE, short(Button.PLAY, Action.LIKE))
        assertEquals(Action.BACK, short(Button.PREVIOUS, Action.BACK))
        assertNull(long(Button.PREVIOUS, Action.BACK))
        assertNull(long(Button.PLAY, Action.SYSTEM))
        assertEquals(Action.SYSTEM, resolveAction(Button.PLAY, Action.MODE, false, true, false, true))
    }

    @Test fun initialPlayerFocusStartsOnPlayOnlyForKeys() {
        var playCalls = 0
        var fallbackCalls = 0
        assertEquals(
            PlayerStartFocus.NONE,
            requestInitialPlayerFocus(false, { playCalls++; true }, { fallbackCalls++; true }),
        )
        assertEquals(0, playCalls)
        assertEquals(0, fallbackCalls)
        assertEquals(
            PlayerStartFocus.PLAY,
            requestInitialPlayerFocus(true, { playCalls++; true }, { fallbackCalls++; true }),
        )
        assertEquals(1, playCalls)
        assertEquals(0, fallbackCalls)
        assertEquals(
            PlayerStartFocus.FALLBACK,
            requestInitialPlayerFocus(true, { false }, { fallbackCalls++; true }),
        )
        assertEquals(1, fallbackCalls)
    }

    @Test fun grabbedSliderTakesBigStepsFromSongKeys() {
        val slider = SliderAdjustment()
        var value = 0
        fun send(action: Action) = slider.handle(action, { value += it }, {})
        assertFalse(send(Action.NEXT))
        assertTrue(send(Action.SELECT) && send(Action.NEXT) && send(Action.PREVIOUS) && send(Action.NEXT))
        assertEquals(10, value)
    }
}
