package app.dazzit.player.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArcCardFitTest {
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
