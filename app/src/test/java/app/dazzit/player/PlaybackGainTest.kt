package app.dazzit.player

import app.dazzit.player.hardware.mediaVolumeStep
import app.dazzit.player.hardware.playbackGain
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackGainTest {
    @Test fun androidAppliesTheMediaLevelOnceAndDuckingStillWorks() {
        for (level in listOf(0f, 0.1f, 0.5f, 1f)) {
            assertEquals(1f, playbackGain(level, 1f, true), 0f)
            assertEquals(0.25f, playbackGain(level, 0.25f, true), 0f)
            assertEquals(level * 0.25f, playbackGain(level, 0.25f, false), 0f)
        }
    }

    @Test fun playerSlidersUseTheNearestAndroidStep() {
        assertEquals(0, mediaVolumeStep(-0.1f, 15))
        assertEquals(8, mediaVolumeStep(0.5f, 15))
        assertEquals(10, mediaVolumeStep(1.1f, 10))
        for (step in 0..150) assertEquals(step, mediaVolumeStep(step / 150f, 150))
    }
}
