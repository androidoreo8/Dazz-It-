package app.dazzit.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import app.dazzit.player.ui.screens.OpenReelLayout
import app.dazzit.player.ui.screens.capsuleOutline
import app.dazzit.player.ui.screens.computeEdgeImmersiveGeometry
import app.dazzit.player.ui.screens.computeEdgeLandscapeGeometry
import app.dazzit.player.ui.screens.computeEdgeTonearmGeometry
import app.dazzit.player.ui.screens.edgeArmOutline
import app.dazzit.player.ui.screens.edgeLandscapeArmUnit
import app.dazzit.player.ui.screens.edgeStylusTipOffset
import app.dazzit.player.ui.screens.immersiveMove
import app.dazzit.player.ui.screens.insideOutline
import app.dazzit.player.ui.screens.openReelOutline
import app.dazzit.player.ui.screens.outlineBounds
import app.dazzit.player.ui.screens.outlineWinding
import app.dazzit.player.ui.screens.resampleOutline
import app.dazzit.player.ui.screens.roundedRectOutline
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveStageTest {
    private val origin = Offset(0f, 80f)

    private fun placed(machine: Rect, centred: Boolean): Rect {
        val m = immersiveMove(machine, origin, 400f, 850f, centred)
        return Rect(
            origin.x + m.x + m.scale * machine.left,
            origin.y + m.y + m.scale * machine.top,
            origin.x + m.x + m.scale * machine.right,
            origin.y + m.y + m.scale * machine.bottom,
        )
    }

    @Test
    fun recordStaysWholeAndLeavesTheLowerHalfToTheLyrics() {
        val moved = placed(Rect(4f, 100f, 396f, 492f), centred = false)
        assertEquals(200f, moved.center.x, 0.1f)
        assertEquals(388f, moved.width, 0.1f)
        assertEquals(425f, moved.bottom, 0.1f)
        assertTrue(moved.top >= 0f)
    }

    @Test
    fun withoutLyricsTheRecordTakesTheMiddle() {
        assertEquals(425f, placed(Rect(4f, 100f, 396f, 492f), centred = true).center.y, 0.1f)
    }

    @Test
    fun tallMachineHasEqualMarginsWithoutLyrics() {
        val moved = placed(Rect(15f, 80f, 315f, 800f), centred = true)
        assertEquals(moved.top, 850f - moved.bottom, 0.1f)
    }

    @Test
    fun splitMachineCentresInItsInsetPaneThenInTheWindow() {
        val deck = Rect(10f, 20f, 320f, 260f)
        val start = Offset(40f, 24f)
        for (alone in listOf(false, true)) {
            val move = immersiveMove(deck, start, 800f, 384f, centred = alone, split = true, paneWidth = 360f)
            assertEquals(if (alone) 400f else 220f, start.x + move.x + deck.center.x * move.scale, 0.1f)
            assertEquals(192f, start.y + move.y + deck.center.y * move.scale, 0.1f)
        }
    }

    @Test
    fun aTallMachineRisesToClearTheLyrics() {
        assertEquals(425f, placed(Rect(0f, 0f, 200f, 500f), centred = false).bottom, 0.1f)
    }

    @Test
    fun aSmallMachineGrowsNoMoreThanTheGoldenRatio() {
        assertEquals(161.8f, placed(Rect(0f, 0f, 100f, 100f), centred = false).width, 0.1f)
    }

    @Test
    fun edgeDeckGrowsAndStaysCutOffOnTheLeft() {
        assertEquals(computeEdgeTonearmGeometry(400f, 850f), computeEdgeImmersiveGeometry(400f, 850f, 0f, 1f))
        // A tablet's buttons sit beside the record, so the arm's base moves up. A dock moved to the top is ignored.
        assertEquals(690f, computeEdgeTonearmGeometry(640f, 1024f, 690f).pivot.y, 0.01f)
        assertEquals(computeEdgeTonearmGeometry(640f, 1024f), computeEdgeTonearmGeometry(640f, 1024f, 100f))
        val rest = computeEdgeTonearmGeometry(400f, 850f)
        val alone = computeEdgeImmersiveGeometry(400f, 850f, 1f, solo = 1f)
        assertTrue(alone.discRadiusPx > rest.discRadiusPx * 1.3f)
        assertTrue(alone.discCenter.x - alone.discRadiusPx < 0f)
        assertEquals(425f, alone.discCenter.y, 0.5f)
        assertEquals(400f * 0.87f, alone.discCenter.x + alone.discRadiusPx, 0.5f)
        for ((w, h) in listOf(400f to 850f, 384f to 512f)) {
            val over = computeEdgeImmersiveGeometry(w, h, 1f, solo = 0f)
            assertEquals(h * 0.5f, over.discCenter.y + over.discRadiusPx, 0.5f)
            assertTrue(over.discCenter.x - over.discRadiusPx < 0f)
            assertEquals(w * 0.89f, over.pivot.x, 0.5f)
        }
    }

    @Test
    fun landscapeEdgeGrowsAcrossTheSplitOnlyWithoutLyrics() {
        val screens = listOf(Triple(2340f, 1080f, 3f), Triple(2560f, 1600f, 2f), Triple(640f, 480f, 1f))
        for ((w, h, density) in screens) {
            val rest = computeEdgeTonearmGeometry(w / 2f, h)
            assertEquals(rest, computeEdgeLandscapeGeometry(w, h, 0f, 1f))
            val beside = computeEdgeLandscapeGeometry(w, h, 1f, 0f)
            val alone = computeEdgeLandscapeGeometry(w, h, 1f, 1f)
            assertTrue(beside.discCenter.x + beside.discRadiusPx <= w / 2f)
            assertTrue(alone.discCenter.x + alone.discRadiusPx > w / 2f)
            assertTrue(alone.discRadiusPx > maxOf(rest.discRadiusPx, beside.discRadiusPx))
            assertTrue(alone.discCenter.x < w / 2f)
            assertTrue(alone.pivot.x > w / 2f)
            val halfway = computeEdgeLandscapeGeometry(w, h, 1f, 0.5f)
            assertEquals((beside.pivot.x + alone.pivot.x) / 2f, halfway.pivot.x, 0.1f)

            for ((g, room) in listOf(beside to w / 2f, halfway to w, alone to w)) {
                assertTrue(g.discCenter.x - g.discRadiusPx < 0f)
                assertEquals(h / 2f, g.discCenter.y, 0.1f)
                val unit = edgeLandscapeArmUnit(g.discRadiusPx, h, density)
                assertTrue(g.pivot.x + 23f * unit <= room)
                assertTrue(g.pivot.y + 61f * unit <= h)
                for (angle in listOf(g.innerAngleDeg, g.outerAngleDeg, g.parkedAngleDeg)) {
                    for (curved in listOf(false, true)) {
                        val length = g.effectiveArmLenPx * 1.025f // lifted
                        val outline = edgeArmOutline(g.pivot, length, angle, unit, curved)
                        val bounds = outlineBounds(outline)
                        assertTrue(bounds.left >= 0f && bounds.right <= room)
                        assertTrue(bounds.top >= 0f && bounds.bottom <= h)
                        assertTrue(insideOutline(outline, g.pivot))
                        assertTrue(insideOutline(outline, edgeStylusTipOffset(g.pivot, length, angle)))
                        assertFalse(insideOutline(outline, g.discCenter))
                    }
                }
            }
        }
    }

    @Test
    fun outlineIsSampledEvenly() {
        val square = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)
        val out = FloatArray(16)
        resampleOutline(square, out)
        assertArrayEquals(
            floatArrayOf(0f, 0f, 5f, 0f, 10f, 0f, 10f, 5f, 10f, 10f, 5f, 10f, 0f, 10f, 0f, 5f),
            out,
            0.001f,
        )
        assertEquals(1f, outlineWinding(square), 0f)
    }

    @Test
    fun capsuleSurroundsItsLine() {
        val outline = capsuleOutline(floatArrayOf(0f, 0f, 5f, 0f, 100f, 5f))
        val xs = outline.filterIndexed { i, _ -> i % 2 == 0 }
        val ys = outline.filterIndexed { i, _ -> i % 2 == 1 }
        assertEquals(-5f, xs.min(), 0.001f)
        assertEquals(5f, xs.max(), 0.001f)
        assertEquals(-5f, ys.min(), 0.001f)
        assertEquals(105f, ys.max(), 0.001f)
    }

    @Test
    fun inLandscapeTheMachineLeavesTheRightHalfToTheLyrics() {
        val deck = Rect(20f, 40f, 380f, 280f)
        val beside = immersiveMove(deck, Offset.Zero, 850f, 400f, centred = false, split = true)
        assertTrue(beside.x + beside.scale * deck.right <= 425f)
        val alone = immersiveMove(deck, Offset.Zero, 850f, 400f, centred = true, split = true)
        assertEquals(425f, alone.x + alone.scale * deck.center.x, 0.1f)
        assertTrue(alone.y + alone.scale * deck.top >= 0f)
        assertTrue(alone.y + alone.scale * deck.bottom <= 400f)
    }

    @Test
    fun aMachineStaysOnSmallAndNarrowScreens() {
        for ((w, h) in listOf(384f to 512f, 360f to 800f)) {
            val deck = Rect(6f, 60f, w - 6f, 60f + (w - 12f) * 0.74f)
            for (centred in listOf(false, true)) {
                val m = immersiveMove(deck, Offset.Zero, w, h, centred)
                assertTrue(m.x + m.scale * deck.left >= 0f)
                assertTrue(m.x + m.scale * deck.right <= w)
                assertTrue(m.y + m.scale * deck.top >= 0f)
                assertTrue(m.y + m.scale * deck.bottom <= h)
            }
        }
    }

    @Test
    fun roundedBodyOutlineKeepsItsBoundsAndCutsTheCorners() {
        val body = Rect(10f, 20f, 210f, 220f)
        val round = roundedRectOutline(body, 100f)
        assertEquals(body.left, outlineBounds(round).left, 0.001f)
        assertEquals(body.bottom, outlineBounds(round).bottom, 0.001f)
        assertTrue(insideOutline(round, body.center))
        assertFalse(insideOutline(round, Offset(15f, 25f)))
        assertTrue(insideOutline(roundedRectOutline(body, 8f), Offset(15f, 25f)))
        assertEquals(1f, outlineWinding(round), 0f)
    }

    @Test
    fun openReelOutlineHoldsBothReelsAndTheHead() {
        val layout = OpenReelLayout(400f, 500f, false, 1f)
        val outline = openReelOutline(layout, 1f)
        assertTrue(insideOutline(outline, layout.supply))
        assertTrue(insideOutline(outline, layout.takeup))
        assertTrue(insideOutline(outline, layout.head))
        // One shape: the gap between the reels belongs to it too.
        assertTrue(insideOutline(outline, (layout.supply + layout.takeup) / 2f))
        assertEquals(layout.head.y + 17f, outlineBounds(outline).bottom, 0.5f)
        assertEquals(layout.supply.y - layout.radius, outlineBounds(outline).top, 0.5f)
    }
}
