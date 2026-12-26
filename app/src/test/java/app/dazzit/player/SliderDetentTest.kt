package app.dazzit.player

import app.dazzit.player.ui.components.SliderDetent
import org.junit.Assert.assertEquals
import org.junit.Test

class SliderDetentTest {
    @Test
    fun tickOnlyOnCaptureAndKeepNeutralThroughSmallReversals() {
        var ticks = 0
        val neutral = SliderDetent(0f, 0.4f) { ticks++ }
        assertEquals(-1f, neutral.snap(-1f), 0f)
        assertEquals(0f, neutral.snap(-0.3f), 0f)
        assertEquals(0f, neutral.snap(0.5f), 0f)
        assertEquals(1, ticks)
        assertEquals(0.7f, neutral.snap(0.7f), 0f)
        assertEquals(0f, neutral.snap(0.2f), 0f)
        assertEquals(2, ticks)
        neutral.release()
        assertEquals(0.5f, neutral.snap(0.5f), 0f)
        assertEquals(2, ticks)
    }
}
