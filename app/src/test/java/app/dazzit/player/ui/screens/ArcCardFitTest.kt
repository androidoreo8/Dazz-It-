package app.dazzit.player.ui.screens

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArcCardFitTest {
    @Test
    fun compositionKeepsArcMembershipFocusAndStackingThroughWraps() {
        assertEquals(arcCompositionPosition(0.08f), arcCompositionPosition(0.49f), 0f)
        for (step in -12..12) {
            val boundary = step * 0.5f
            for (delta in listOf(-0.42f, -0.01f, -0.0000001f, 0f, 0.0000001f, 0.01f, 0.42f)) {
                val p = boundary + delta
                val q = arcCompositionPosition(p)
                assertEquals(floor(p), floor(q), 0f)
                assertEquals(ceil(p), ceil(q), 0f)
                assertEquals(p.roundToInt(), q.roundToInt())
                val slots = floor(p).toInt() - 2..ceil(p).toInt() + 2
                for (slot in slots) {
                    assertEquals(abs(slot - p) < 0.5f, abs(slot - q) < 0.5f)
                    assertEquals(abs(slot - p) < 1.5f, abs(slot - q) < 1.5f)
                }
                assertEquals(slots.sortedBy { 10f - abs(it - p) }, slots.sortedBy { 10f - abs(it - q) })
            }
        }
    }

    @Test
    fun focusedCardStaysInsideNarrowScreens() {
        for (available in listOf(160f, 235f, 275f, 299f, 352f)) {
            for (focus in listOf(0.85f, 1f, 1.08f, 1.2f, 1.45f)) {
                for (wanted in listOf(170f, 282f, 380f, 551f)) {
                    val width = arcCardWidthDp(wanted, focus, available)
                    val inset = arcFocusInsetDp(width, focus)
                    val anchored = (available + width) / 2f + inset
                    val far = anchored - width * focus
                    val label = "$available $focus $wanted"
                    assertTrue(label, anchored <= available + 0.01f)
                    assertTrue(label, far >= -0.01f)
                    assertEquals(label, available / 2f, (anchored + far) / 2f, 0.01f)
                }
            }
        }
    }

    @Test
    fun cardWithRoomToGrowIsUnchanged() {
        assertEquals(282f, arcCardWidthDp(282f, 1.08f, 328f), 0f)
    }

    @Test
    fun focusedCardStaysInsideShortScreens() {
        for (available in listOf(104f, 130f, 400f)) {
            for (focus in listOf(1f, 1.08f)) {
                val height = arcCardHeightDp(148f, focus, available)
                assertTrue("$available $focus", height * focus <= available + 0.01f)
            }
        }
        assertEquals(148f, arcCardHeightDp(148f, 1.08f, 400f), 0f)
        assertEquals(96f, arcCardHeightDp(148f, 1.08f, 40f), 0f)
    }
}
