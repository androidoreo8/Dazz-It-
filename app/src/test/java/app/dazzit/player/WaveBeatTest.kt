package app.dazzit.player

import app.dazzit.player.ui.components.WaveBeat
import app.dazzit.player.ui.components.beatGlow
import app.dazzit.player.ui.components.swellAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveBeatTest {
    private fun WaveBeat.play(seconds: Int, beatMs: Int, following: Boolean = true) {
        for (ms in 0 until seconds * 1000 step 32) {
            val since = ms % beatMs
            step(0.032f, if (since < 64) 0.5f else 0.08f, following)
        }
    }

    @Test fun aSteadyBeatIsFollowedAndFadesOnPause() {
        val beat = WaveBeat()
        beat.play(20, 480)
        assertTrue(beat.trust > 0.5f)
        assertTrue(beat.fullness > 0.1f)
        assertTrue(beat.flow > 1f)
        beat.play(12, 480, following = false)
        assertTrue(beat.trust < 0.01f)
        assertEquals(1f, beat.flow, 0.05f)
        assertEquals(0f, beat.swell(0.5f), 0f)
    }

    @Test fun flatSoundKeepsTheCalmDrift() {
        val beat = WaveBeat()
        repeat(600) { beat.step(0.032f, 0.2f, true) }
        assertTrue(beat.trust < 0.05f)
        assertEquals(1f, beat.flow, 0.05f)
    }

    @Test fun pulsesStartAndEndAtRest() {
        assertEquals(0f, beatGlow(0f), 0f)
        assertEquals(0f, beatGlow(1f), 0f)
        assertEquals(0f, swellAt(0.5f, 0f), 0f)
        assertEquals(0f, swellAt(0.5f, 1f), 0f)
        assertTrue(swellAt(0.5f, 0.5f) > 0.99f)
    }
}
