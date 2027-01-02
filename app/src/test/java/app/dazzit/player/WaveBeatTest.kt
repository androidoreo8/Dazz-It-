package app.dazzit.player

import app.dazzit.player.ui.components.WaveBeat
import app.dazzit.player.ui.components.swellAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveBeatTest {
    private fun WaveBeat.play(seconds: Int, beatMs: Int, following: Boolean = true): Int {
        var hits = 0
        for (ms in 0 until seconds * 1000 step 32) {
            val before = glow
            val bass = if (!following) 0f else if (ms % beatMs < 64) 0.5f else 0.12f
            step(0.032f, if (following) 0.2f else 0f, bass, following)
            if (glow > before + 0.3f) hits++
        }
        return hits
    }

    @Test fun everyBassHitSendsASwellAndPauseSettles() {
        val beat = WaveBeat()
        val hits = beat.play(12, 480)
        assertTrue("$hits", hits in 22..26)
        assertTrue(beat.fullness > 0.5f)
        assertTrue(beat.storm in 0.6f..1f)
        beat.play(40, 480, following = false)
        assertEquals(0f, beat.glow, 0.01f)
        assertEquals(0f, beat.swell(0.5f), 0f)
        assertEquals(0f, beat.fullness, 0.01f)
        assertEquals(0f, beat.storm, 0.01f)
        assertEquals(1f, beat.flow, 0.05f)
    }

    @Test fun pausingCalmsTheWindFirstAndNothingJumps() {
        val beat = WaveBeat()
        fun frame(on: Boolean): Triple<Float, Float, Float> {
            beat.step(0.032f, if (on) 0.25f else 0f, if (on) 0.3f else 0f, on)
            return Triple(beat.storm, beat.wind, beat.pace(0.032f, on, 0.42f, 0.9f))
        }
        var last = frame(false)
        for (i in 1..1500) {
            val now = frame(i in 300..900)
            assertEquals(last.first, now.first, 0.03f)
            assertEquals(last.second, now.second, 0.03f)
            assertEquals(last.third, now.third, 0.03f)
            last = now
            if (i == 900 + 60) assertTrue(now.second < 0.6f * now.first)
        }
        assertEquals(0.42f, last.third, 0.03f)
    }

    @Test fun aSteadyToneOnlySwellsWhenItStarts() {
        val beat = WaveBeat()
        repeat(100) { beat.step(0.032f, 0.2f, 0.3f, true) }
        repeat(600) {
            beat.step(0.032f, 0.2f, 0.3f, true)
            assertEquals(0f, beat.glow, 0.01f)
        }
        assertEquals(0f, beat.swell(0.5f), 0f)
    }

    @Test fun swellsStartAndEndAtRest() {
        assertEquals(0f, swellAt(0.1f, 0f), 0f)
        assertEquals(0f, swellAt(0.5f, 1f), 0f)
        assertTrue(swellAt(0.24f, 0.25f) > 0.7f)
    }
}
