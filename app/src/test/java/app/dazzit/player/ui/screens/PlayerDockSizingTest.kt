package app.dazzit.player.ui.screens

import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class PlayerDockSizingTest {
    @Test fun savedRangePreservesDefaultAndLabelSpace() {
        assertEquals(26.dp, PlayerDockSizing(1f).swipe)
        assertEquals(24.dp, PlayerDockSizing(Float.NaN).action)
        assertEquals(18.dp, PlayerDockSizing(0f).action)
        assertEquals(33.6f, PlayerDockSizing(2f).action.value, 0.001f)
        for (percent in 75..140) {
            val sizing = PlayerDockSizing(percent / 100f)
            assertTrue(sizing.swipe + sizing.inset * 2 + 17.dp <= 58.001.dp)
            assertTrue(sizing.swipe * 1.06f < 44.dp)
        }
    }

    @Test fun swipeStepAndTargetsAreIndependentOfGlyphSize() {
        for (width in listOf(180, 220, 296, 336, 640)) {
            val step = dockSlotWidth(width.dp)
            assertTrue(step >= 44.dp)
            if (width >= 220) assertEquals(width.toFloat(), step.value * 5, 0.001f)
            assertEquals(1f, step.value * 1.25f / dockStepPx((width * 1.25f).toInt(), 1.25f), 0.001f)
        }
    }
}
