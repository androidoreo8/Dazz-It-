package app.dazzit.player

import app.dazzit.player.hardware.isQuietTail
import app.dazzit.player.hardware.leadingQuietSamples
import org.junit.Assert.*
import org.junit.Test

class MixSilenceTest {
    @Test fun trimPreservesStereoAndHonorsBudget() {
        val pcm = floatArrayOf(0f, 0f, 0f, 0.2f, 0.1f, 0f)
        assertEquals(2, leadingQuietSamples(pcm, 2, 6L))
        assertEquals(3, leadingQuietSamples(pcm, 1, 6L))
        assertEquals(2, leadingQuietSamples(FloatArray(8), 2, 3L))
        assertEquals(0, leadingQuietSamples(FloatArray(8), 2, 0L))
    }

    @Test fun silenceIsContinuousAndChecksBothChannels() {
        val quiet = FloatArray(4096) { 0.0005f }
        assertTrue(isQuietTail(quiet))
        quiet[33] = -0.08f
        assertFalse(isQuietTail(quiet))
        assertFalse(isQuietTail(FloatArray(0)))
        assertFalse(isQuietTail(FloatArray(100) { 0.005f }))
    }
}
