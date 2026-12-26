package app.dazzit.player

import app.dazzit.player.ui.hig.outgoingDistance
import app.dazzit.player.ui.hig.focusCurve
import app.dazzit.player.ui.hig.sheetExposure
import app.dazzit.player.ui.screens.clusterEdge
import app.dazzit.player.ui.screens.clusterResistance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerMotionTest {
    @Test fun blurFollowsGestureInEitherDirection() {
        assertEquals(0f, focusCurve(-1f), 0f)
        assertEquals(1f, focusCurve(2f), 0f)
        for (i in 0..99) {
            val p = i / 100f
            assertTrue(focusCurve(p) < focusCurve(p + 0.01f))
            assertEquals(1f, focusCurve(p) + focusCurve(1f - p), 0.00001f)
        }
    }

    @Test fun incomingPageRemainsClearPastHalfway() {
        assertEquals(0f, outgoingDistance(1, 2, 1.85f), 0f)
        assertEquals(0.85f, outgoingDistance(1, 1, 1.85f), 0.001f)
        assertEquals(-0.6f, outgoingDistance(1, 1, 0.4f), 0.001f)
        assertEquals(0f, outgoingDistance(2, 2, 2f), 0f)
    }

    @Test fun sheetTravelUsesItsOwnHeight() {
        assertEquals(0.9f, sheetExposure(1000f, 1000f, 100f), 0.001f)
        assertEquals(0.5f, sheetExposure(1000f, 200f, 900f), 0f)
        assertEquals(0f, sheetExposure(1000f, 0f, 1000f), 0f)
        assertEquals(1f, sheetExposure(1000f, 200f, 790f), 0f)
    }

    @Test fun clusterTracksScreenEdgesAcrossZoomAndAspectRatios() {
        assertEquals(0f, clusterEdge(0f, 0f, 100f, 200f, 2f), 0f)
        assertEquals(1f, clusterEdge(-50f, 0f, 100f, 200f, 2f), 0f)
        assertEquals(1f, clusterEdge(0f, 200f, 100f, 200f, 1f), 0f)
        assertTrue(clusterResistance(100f, 80f) > clusterResistance(50f, 80f))
        assertTrue(clusterResistance(10000f, 80f) < 80f)
    }
}
