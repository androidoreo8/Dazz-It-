package app.dazzit.player

import app.dazzit.player.ui.screens.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class SpatialRhythmTest {
    @Test fun wallCullingIncludesPartialLastColumn() {
        for (count in listOf(0, 1, 19, 10003)) for (stride in listOf(1, 5, 12)) {
            val center = ((count + stride - 1) / stride - 1) / 2f
            for (pan in listOf(-10000f, -300f, 0f, 500f, 1700f)) {
                val range = wallRange(count, stride, center, pan, 380f, 72f)
                assertTrue(range.all { it in 0 until count })
                for (id in 0 until count) {
                    if (abs((id / stride - center) * 72f + pan) <= 380f) assertTrue(id in range)
                }
            }
        }
    }

    @Test fun clusterCullingKeepsEveryVisibleCell() {
        val cells = buildHexSpiralCoords(10000)
        val index = HexIndex(cells)
        for (x in listOf(-60f, 0f, 9.3f, 36f)) {
            val visible = index.window(x, 4f, 9f, 12f).toSet()
            assertTrue(visible.size < 400)
            cells.forEachIndexed { i, (q, r) ->
                if (abs(sqrt(3f) * (q + r / 2f) - x) <= 9f && abs(1.5f * r - 4f) <= 12f)
                    assertTrue(i in visible)
            }
        }
        assertEquals(96, coverPixels(70f, 0))
        assertEquals(128, coverPixels(185f, 128))
        assertEquals(0, coverPixels(650f, 0))
    }
    @Test fun importedGraphsUseTheSameReference() {
        val graph = localCurve("Graph.TXT", "\uFEFF1000,82,0\n20 86\n20 75\nNaN 20", false)
        val target = localCurve("Target.txt", "GraphicEQ: 20 4; 1000 0;", true)
        assertEquals("Graph", graph.name)
        assertEquals(target.points, graph.points)
        assertEquals(2, graph.points.size)
        assertTrue(target.isTarget)
        assertTrue(runCatching { localCurve("bad", "Filter: ON PK Fc 100 Hz Gain 2 dB Q 1", true) }.isFailure)
    }
}
