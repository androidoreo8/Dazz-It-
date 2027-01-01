package app.dazzit.player.ui.screens

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenReelLayoutTest {
    private val stages = listOf(
        Triple(384f, 200f, false), Triple(320f, 300f, false), Triple(360f, 300f, false), Triple(411f, 420f, false),
        Triple(330f, 300f, true), Triple(420f, 220f, true), Triple(700f, 500f, true),
    )

    @Test fun reelsAndHeadShareTheStageCentre() {
        for ((w, h, wide) in stages) for (dp in listOf(1f, 3f)) {
            val layout = OpenReelLayout(w * dp, h * dp, wide, dp)
            val bounds = outlineBounds(openReelOutline(layout, dp))
            assertEquals(w * dp / 2f, bounds.center.x, 0.01f)
            assertEquals(h * dp / 2f, bounds.center.y, 0.01f)
        }
    }

    @Test fun heldReelsNeverTouchOrLeaveTheDeck() {
        for ((w, h, wide) in stages) for (dp in listOf(1f, 3f)) {
            val layout = OpenReelLayout(w * dp, h * dp, wide, dp)
            for (left in listOf(0f, 0.5f, 1f, 1.05f)) for (right in listOf(0f, 0.5f, 1f, 1.05f)) for (step in 0..60) {
                val seconds = step * 0.37f
                val a = heldReelPose(-1, left, seconds)
                val b = heldReelPose(1, right, seconds)
                val r = layout.radius
                val supply = layout.supply + Offset(a.dx, a.dy) * r
                val takeup = layout.takeup + Offset(b.dx, b.dy) * r
                val where = "$w x $h lifted $left, $right"
                assertTrue(where, (takeup - supply).getDistance() > (a.scale + b.scale) * r)
                assertTrue(where, supply.x >= a.scale * r && supply.y >= a.scale * r)
                assertTrue(where, takeup.x + b.scale * r <= w * dp && takeup.y + b.scale * r <= h * dp)
            }
        }
    }

    @Test fun reelsLeaveTheHeadAndRollersVisible() {
        for ((w, h, wide) in stages) {
            val layout = OpenReelLayout(w, h, wide, 1f)
            for (spot in listOf(layout.guideLeft, layout.guideRight)) {
                assertTrue("$w x $h", (spot - layout.supply).getDistance() > layout.radius + 10f)
                assertTrue("$w x $h", (spot - layout.takeup).getDistance() > layout.radius + 10f)
                assertTrue("$w x $h", spot.y + 10f <= h)
            }
            assertTrue("$w x $h", layout.head.x + 32f < layout.guideRight.x)
            assertTrue("$w x $h", layout.head.y + 17f <= h)
        }
    }

    @Test fun tapeMeetsThePackAtItsEdge() {
        val pack = Offset(100f, 100f)
        val from = Offset(40f, 300f)
        for (leaving in listOf(true, false)) {
            val touch = tapeTangent(pack, 50f, from, leaving)
            val out = touch - pack
            val tape = from - touch
            assertEquals(50f, out.getDistance(), 0.01f)
            assertEquals(0f, out.x * tape.x + out.y * tape.y, 0.5f)
        }
    }

    @Test fun reflectionsMeetTheirStartWhenTheSpinWraps() {
        for (share in listOf(0.12, 0.35, 0.45)) {
            val turns = SPIN_WRAP_DEGREES * share / 360.0
            assertEquals(Math.round(turns).toDouble(), turns, 1e-6)
        }
    }
}
