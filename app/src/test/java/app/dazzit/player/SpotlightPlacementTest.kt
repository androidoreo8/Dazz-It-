package app.dazzit.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import app.dazzit.player.ui.components.spotlightHit
import app.dazzit.player.ui.components.spotlightPlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotlightPlacementTest {
    @Test
    fun bothHandsStayInsideInsetsWithTallMenusAndOversizedCovers() {
        for ((w, h) in listOf(360 to 780, 384 to 512, 360 to 800, 780 to 360, 1024 to 1366)) {
            val safe = Rect(12f, 40f, w - 12f, h - 124f)
            for (y in listOf(0f, h * 0.45f, h - 62f)) {
                for (height in listOf(62f, 320f)) {
                    val source = Rect(0f, y, w.toFloat(), y + height)
                    for (finger in listOf(8f, w - 8f)) {
                        val result = spotlightPlacement(safe, source, finger, 252f, 960f, 6f, 44f)
                        val (item, menu) = result
                        for (rect in listOf(item, menu)) {
                            assertTrue(rect.left >= safe.left - 0.01f && rect.right <= safe.right + 0.01f)
                            assertTrue(rect.top >= safe.top - 0.01f && rect.bottom <= safe.bottom + 0.01f)
                        }
                        assertTrue(menu.height >= 44f)
                        assertTrue(menu.bottom + 5.99f <= item.top || item.bottom + 5.99f <= menu.top)
                        assertEquals(252f, menu.width, 0.01f)
                        if (finger < w / 2) assertEquals(item.left, menu.left, 0.01f)
                        else assertEquals(item.right, menu.right, 0.01f)
                    }
                }
            }
        }
    }

    @Test
    fun moreOnlyShiftsTheItemByTheMissingSpace() {
        val safe = Rect(12f, 40f, 348f, 640f)
        val source = Rect(24f, 180f, 336f, 240f)
        val first = spotlightPlacement(safe, source, 300f, 252f, 300f, 6f, 44f)
        val more = spotlightPlacement(safe, source, 300f, 252f, 460f, 6f, 44f)
        assertEquals(source.center.y, first.item.center.y, 0.01f)
        assertEquals(safe.bottom, more.menu.bottom, 0.01f)
        assertEquals(more.menu.top - 6f, more.item.bottom, 0.01f)
    }

    @Test
    fun slideFollowsLiveIconAndRowBoundsAndRejectsClippedContent() {
        val clip = Rect(20f, 100f, 272f, 188f)
        val targets = mapOf(
            "next" to Rect(20f, 100f, 104f, 144f),
            "queue" to Rect(104f, 100f, 188f, 144f),
            "playlist" to Rect(188f, 100f, 272f, 144f),
            "artist" to Rect(20f, 144f, 272f, 210f),
        )
        for ((id, rect) in targets) assertEquals(id, spotlightHit(rect.center, clip, targets))
        val delta = Offset(0f, 44f)
        val moved = targets.mapValues { it.value.translate(delta) }
        assertEquals("queue", spotlightHit(Offset(140f, 160f), clip.translate(delta), moved))
        assertNull(spotlightHit(Offset(140f, 195f), clip, targets))
        assertNull(spotlightHit(Offset(10f, 150f), clip, targets))
    }
}
