package app.dazzit.player.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueSwapOffsetTest {
    @Test fun aDraggedRowStaysUnderTheFinger() {
        // Down past a taller row: that row moves up, so the dragged one now starts at its height.
        assertEquals(100f - 140f, queueSwapOffset(from = 100, size = 60, to = 160, otherSize = 40), 0f)
        assertEquals(-90f, queueSwapOffset(from = 100, size = 60, to = 160, otherSize = 90), 0f)
        // Up past any row: the dragged one takes its place.
        assertEquals(90f, queueSwapOffset(from = 100, size = 60, to = 10, otherSize = 90), 0f)
        assertEquals(-60f, queueSwapOffset(from = 0, size = 60, to = 60, otherSize = 60), 0f)
    }
}
