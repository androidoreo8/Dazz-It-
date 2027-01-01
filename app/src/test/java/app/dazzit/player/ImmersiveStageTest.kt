package app.dazzit.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import app.dazzit.player.ui.screens.capsuleOutline
import app.dazzit.player.ui.screens.computeEdgeImmersiveGeometry
import app.dazzit.player.ui.screens.computeEdgeTonearmGeometry
import app.dazzit.player.ui.screens.immersiveMove
import app.dazzit.player.ui.screens.outlineWinding
import app.dazzit.player.ui.screens.resampleOutline
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
    fun recordSitsOnTheGoldenPointAndStaysWhole() {
        val moved = placed(Rect(4f, 100f, 396f, 492f), centred = false)
        assertEquals(200f, moved.center.x, 0.1f)
        assertEquals(850f * 0.382f, moved.center.y, 0.1f)
        assertEquals(388f, moved.width, 0.1f)
        assertTrue(moved.bottom <= 850f * 0.618f + 0.1f)
    }

    @Test
    fun withoutLyricsTheRecordTakesTheMiddle() {
        assertEquals(425f, placed(Rect(4f, 100f, 396f, 492f), centred = true).center.y, 0.1f)
    }

    @Test
    fun aTallMachineRisesToClearTheLyrics() {
        assertEquals(850f * 0.618f, placed(Rect(0f, 0f, 200f, 500f), centred = false).bottom, 0.1f)
    }

    @Test
    fun aSmallMachineGrowsNoMoreThanTheGoldenRatio() {
        assertEquals(161.8f, placed(Rect(0f, 0f, 100f, 100f), centred = false).width, 0.1f)
    }

    @Test
    fun edgeDeckGrowsAndStaysCutOffOnTheLeft() {
        assertEquals(computeEdgeTonearmGeometry(400f, 850f), computeEdgeImmersiveGeometry(400f, 850f, 0f))
        val rest = computeEdgeTonearmGeometry(400f, 850f)
        val g = computeEdgeImmersiveGeometry(400f, 850f, 1f)
        assertTrue(g.discRadiusPx > rest.discRadiusPx)
        assertTrue(g.discCenter.y > rest.discCenter.y)
        assertTrue(g.discCenter.x - g.discRadiusPx < 0f)
        assertEquals(850f * 0.691f, g.discCenter.y + g.discRadiusPx, 0.5f)
        assertEquals(400f * 0.83f, g.discCenter.x + g.discRadiusPx, 0.5f)
        assertEquals(400f * 0.89f, g.pivot.x, 0.5f)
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
}
