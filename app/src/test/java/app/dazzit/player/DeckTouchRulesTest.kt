package app.dazzit.player

import androidx.compose.ui.geometry.Offset
import app.dazzit.player.ui.screens.RECORD_GIVE_DEGREES
import app.dazzit.player.ui.screens.ReadingTouch
import app.dazzit.player.ui.screens.recordGive
import app.dazzit.player.ui.screens.recordPull
import app.dazzit.player.ui.screens.recordTurnDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckTouchRulesTest {
    @Test
    fun aPlayingRecordOnlyEverGivesALittle() {
        assertEquals(0f, recordGive(0f), 0f)
        assertTrue(recordGive(20f) > recordGive(5f))
        assertTrue(recordGive(100_000f) <= RECORD_GIVE_DEGREES)
        assertEquals(-recordGive(30f), recordGive(-30f), 0.0001f)
        for (pull in listOf(-60f, -4f, 0f, 3f, 45f)) assertEquals(pull, recordPull(recordGive(pull)), 0.01f)
    }

    @Test
    fun theRecordGivesTheWayTheFingerPushes() {
        val centre = Offset(100f, 100f)
        // Down on the right and up on the left are both clockwise.
        assertTrue(recordTurnDegrees(centre, Offset(200f, 100f), Offset(200f, 110f), 30f) > 0f)
        assertTrue(recordTurnDegrees(centre, Offset(0f, 100f), Offset(0f, 90f), 30f) > 0f)
        assertTrue(recordTurnDegrees(centre, Offset(200f, 100f), Offset(200f, 90f), 30f) < 0f)
        assertEquals(0f, recordTurnDegrees(centre, Offset(150f, 100f), Offset(180f, 100f), 30f), 0.0001f)
    }

    private class Wakes { var count = 0 }

    private fun ReadingTouch.at(y: Float, pressed: Boolean, cancelled: Boolean = false) =
        keeps(Offset(50f, y), 1, pressed, scroll = false, cancelled = cancelled)

    @Test
    fun scrollingLyricsNeverBringsTheControlsBack() {
        val wakes = Wakes()
        val touch = ReadingTouch(8f, { true }) { wakes.count++ }
        assertTrue(touch.at(100f, true))
        assertTrue(touch.at(60f, true))
        assertTrue(touch.at(99f, true))
        assertTrue(touch.at(99f, false))
        assertEquals(0, wakes.count)
        touch.at(100f, true)
        touch.at(100f, false, cancelled = true)
        assertEquals(0, wakes.count)
    }

    @Test
    fun aTapOnLyricsBringsTheControlsBack() {
        val wakes = Wakes()
        val touch = ReadingTouch(8f, { true }) { wakes.count++ }
        touch.at(100f, true)
        assertEquals(0, wakes.count)
        touch.at(102f, false)
        assertEquals(1, wakes.count)
    }

    @Test
    fun touchesThatBeganWithControlsUpCountAsBefore() {
        var reading = false
        val wakes = Wakes()
        val touch = ReadingTouch(8f, { reading }) { wakes.count++ }
        assertFalse(touch.at(100f, true))
        reading = true
        assertFalse(touch.at(20f, true))
        assertFalse(touch.at(20f, false))
        assertEquals(0, wakes.count)
    }
}
