package app.dazzit.player

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.centeredNavPillTrack
import app.dazzit.player.ui.components.subpageSlots
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.bounceRejectOffset
import app.dazzit.player.ui.components.subpageRailHeight
import app.dazzit.player.ui.components.subpageSnapIndex
import app.dazzit.player.ui.components.subpageDragSign
import app.dazzit.player.ui.components.subpageDragOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubpageSwipeBarAndBounceTest {
    @Test
    fun settingsKeepsPeekGapsAndTouchWidthWhenThePillIsInset() {
        for (scale in listOf(1f, 2.625f)) with(Density(scale)) {
            val slots = subpageSlots(360.dp, vertical = false, stacked = false)
            assertEquals(3.25f, 352f / (slots.extent.value + 4f), 0.001f)
            assertEquals(if (scale == 1f) 352 else 923, slots.viewport)
            assertEquals(if (scale == 1f) 108f else 285f, slots.stride, 0f)
            val item = slots.extent.roundToPx().toFloat()
            val pill = centeredNavPillTrack(slots.stride, item, 52.dp)
            assertEquals(slots.stride, pill.stride, 0f)
            assertEquals(item / 2f, pill.inset + pill.width / 2f, 0.001f)
            assertEquals(4.dp.roundToPx().toFloat(), slots.stride - item, 0f)
        }
        with(Density(1f)) {
            val narrow = subpageSlots(144.dp, vertical = false, stacked = false)
            assertEquals(44.dp, narrow.extent)
            assertEquals(48f, narrow.stride, 0f)
            assertEquals(136, narrow.viewport)
            val library = subpageSlots(360.dp, vertical = false, stacked = true)
            assertEquals(120.dp, library.extent)
            assertEquals(120f, library.stride, 0f)
            assertEquals(360, library.viewport)
        }
    }

    @Test
    fun verticalRailKeepsThreeRowsAndTwoGapsInsideTheViewport() {
        for (scale in listOf(1f, 2.625f)) with(Density(scale)) {
            for (stacked in listOf(false, true)) {
                val rail = subpageSlots(subpageRailHeight, vertical = true, stacked = stacked)
                assertEquals(48.dp, rail.extent)
                assertEquals(if (scale == 1f) 52f else 137f, rail.stride, 0f)
                assertEquals(if (scale == 1f) 152 else 398, rail.viewport)
            }
        }
    }

    @Test
    fun horizontalContentFollowsFingerAndReleaseMirrorsOnce() {
        for (rtl in listOf(false, true)) {
            val sign = subpageDragSign(vertical = false, rtl = rtl)
            fun snap(dx: Float, vx: Float) = subpageSnapIndex(3, dx * sign, vx * sign, 100f, 7)
            assertEquals(if (rtl) 4 else 2, snap(65f, 0f))
            assertEquals(if (rtl) 2 else 4, snap(-65f, 0f))
            assertEquals(if (rtl) 4 else 2, snap(8f, 600f))
            assertEquals(if (rtl) 2 else 4, snap(-8f, -600f))
            assertEquals(3, snap(12f, 0f))
            val scroll = subpageDragOffset(150, 35f * sign, 300)
            assertEquals(35, (scroll - 150) * if (rtl) 1 else -1)
            assertEquals(1f, subpageDragSign(vertical = true, rtl = rtl), 0f)
        }
        assertEquals(0, subpageDragOffset(10, -90f, 300))
        assertEquals(300, subpageDragOffset(290, 90f, 300))
    }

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
