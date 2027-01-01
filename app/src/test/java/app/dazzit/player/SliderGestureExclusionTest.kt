package app.dazzit.player

import app.dazzit.player.ui.hig.sliderBlocksBackGesture
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SliderGestureExclusionTest {
    @Test fun onlyALiveBarSliderHoldsOffBack() {
        assertTrue(sliderBlocksBackGesture(enabled = true, rotary = false))
        assertFalse(sliderBlocksBackGesture(enabled = false, rotary = false))
        assertFalse(sliderBlocksBackGesture(enabled = true, rotary = true))
    }
}
