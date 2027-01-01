package app.dazzit.player.ui.screens

import app.dazzit.player.data.LibraryScrollMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryPageTurnTest {
    private fun release(position: Float, velocity: Float, travel: Float, start: Int = 3) =
        pageRelease(start, position, velocity, travel, 300f, LibraryScrollMode.EXPONENTIAL, 10)

    @Test fun aClearPullTurnsOneEvenBeforeHalfway() {
        assertEquals(4, release(3.3f, 0f, -90f))
        assertEquals(2, release(2.7f, 0f, 90f))
    }

    @Test fun aTinyOrReturnedPullStays() {
        assertEquals(3, release(3.1f, 0f, -30f))
        assertEquals(3, release(3.3f, 90f, -90f))
    }

    @Test fun aHardThrowCarriesSeveralButNeverPastTheEnds() {
        assertTrue(release(3.5f, -1600f, -150f) > 4)
        assertEquals(9, release(8.9f, -6000f, -150f, start = 8))
        assertEquals(0, release(-.2f, 6000f, 60f, start = 0))
    }

    @Test fun aLeafLiesFlatAtBothEndsAndItsLooseEdgeLeads() {
        for (s in listOf(0f, .5f, 1f)) {
            assertEquals(0f, leafBend(0f, s), .001f)
            assertEquals(1f, leafBend(1f, s), .001f)
        }
        assertTrue(leafBend(.5f, 1f) > leafBend(.5f, .5f))
        assertTrue(leafBend(.5f, .5f) > leafBend(.5f, 0f))
    }

    @Test fun everyCardKeepsItsOwnLean() {
        val leans = (0..200).map(::cardLean)
        assertEquals(leans, (0..200).map(::cardLean))
        assertTrue(leans.all { it in -1f..1f })
        assertTrue(leans.toSet().size > 150)
    }
}
