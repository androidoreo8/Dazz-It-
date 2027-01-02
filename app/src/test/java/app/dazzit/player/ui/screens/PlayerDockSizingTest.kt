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
            val slots = dockVisibleSlotCount(width.dp)
            assertTrue(step >= 44.dp)
            assertEquals(width.toFloat(), step.value * slots, 0.001f)
            assertEquals(1f, step.value * 1.25f / dockStepPx((width * 1.25f).toInt(), 1.25f), 0.001f)
        }
    }

    @Test fun narrowSurfansDockShowsThreeWideSlotsButPhonesKeepFive() {
        // Surfans 480x640 Large leaves 204 dp for sliding actions; Larger leaves ~168 dp.
        assertEquals(3, dockVisibleSlotCount(204.dp))
        assertEquals(68f, dockSlotWidth(204.dp).value, 0.001f)
        assertEquals(3, dockVisibleSlotCount((168.44f).dp))
        assertEquals(56.1467f, dockSlotWidth((168.44f).dp).value, 0.01f)
        // Phone rows (224 dp) and Surfans Normal (248 dp) keep five slots.
        assertEquals(5, dockVisibleSlotCount(224.dp))
        assertEquals(5, dockVisibleSlotCount(248.dp))
        assertEquals(44.8f, dockSlotWidth(224.dp).value, 0.001f)
        // Extremely narrow docks still keep the 44 dp touch target.
        assertEquals(3, dockVisibleSlotCount(128.dp))
        assertEquals(44.dp, dockSlotWidth(128.dp))
    }
}
