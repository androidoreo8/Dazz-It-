package app.dazzit.player

import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.bounceRejectOffset
import app.dazzit.player.ui.components.subpageRailHeight
import app.dazzit.player.ui.components.subpageSnapIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubpageSwipeBarAndBounceTest {
    @Test
    fun railMatchesThreePrimaryTabsWithGapsAndInsets() {
        assertEquals(3, PrimaryNavTab.entries.size)
        assertEquals(160.dp, subpageRailHeight)
    }

    @Test
    fun flickSelectsOneNeighborAndSmallDragsReturn() {
        fun snap(distance: Float, speed: Float) = subpageSnapIndex(3, distance, speed, 100f, 7)
        assertEquals(4, snap(8f, 600f))
        assertEquals(2, snap(-8f, -600f))
        assertEquals(3, snap(25f, 0f))
        assertEquals(3, snap(-25f, 0f))
        assertEquals(4, snap(60f, 0f))
        assertEquals(2, snap(-60f, 0f))
        assertEquals(3, snap(65f, -130f))
    }

    @Test
    fun throwsStopAtEitherEnd() {
        assertEquals(0, subpageSnapIndex(0, -80f, -2000f, 52f, 7))
        assertEquals(6, subpageSnapIndex(6, 80f, 2000f, 52f, 7))
        assertEquals(0, subpageSnapIndex(0, 90f, 2000f, 52f, 1))
        assertEquals(0, subpageSnapIndex(0, 90f, 2000f, 0f, 0))
        assertEquals(2, subpageSnapIndex(2, 90f, 2000f, 0f, 7))
    }

    @Test
    fun rejectionIsSymmetricMonotonicAndBoundedEvenOnHugePulls() {
        fun offset(pull: Float) = bounceRejectOffset(pull, viewportHeightPx = 680f, capPx = 40f)
        assertEquals(0f, offset(0f), 0f)
        var previous = 0f
        for (pull in listOf(1f, 5f, 20f, 40f, 80f, 200f, 1000f, 1e9f)) {
            val down = offset(pull)
            val up = offset(-pull)
            assertTrue(down > 0f && down >= previous && down <= 40f)
            assertTrue(up < 0f && up <= -previous && up >= -40f)
            assertEquals(-down, up, 0.0001f)
            previous = down
        }
        assertTrue(offset(40f) < 2 * offset(20f))
    }
}
