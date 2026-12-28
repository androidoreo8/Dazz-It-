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
        assertEquals(480, coverPixels(400f, 0))
        assertEquals(720, coverPixels(650f, 0))
        assertEquals(0, coverPixels(900f, 0))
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

    @Test fun graphViewportKeepsFocalPointAndClamps() {
        val v = SquigViewport()
        val at = v.frequency(.36f, false)
        v.zoom(4f, 3f, .36f, .5f)
        assertEquals(at, v.frequency(.36f, false), .01f)
        v.zoom(90f, 0f, dx = -80f)
        assertTrue(v.frequency(1f, false) <= 20001f)
        assertEquals(.25f, v.y)
        val c = localCurve("A", "20 6\n1000 0", true)
        assertEquals(0f, c.aligned(20f).points.first().db)
        assertEquals(6f, c.points.first().db)
    }

    @Test fun gridTracksPulsesWithoutMovingBackwards() {
        for (interval in listOf(400, 600)) {
            val grid = RhythmGrid()
            var last = 0L
            for (ms in 0..15000 step 10) {
                val now = grid.advance(ms.toLong(), if (ms % interval == 100) .7f else .01f)
                assertTrue(now >= last)
                last = now
                if (ms > 10000 && ms % interval == 100)
                    assertTrue(minOf(now % 500, 500 - now % 500) < 20)
            }
            assertEquals(interval.toDouble(), grid.period, 1.0)
            assertEquals(0L, grid.seek(0))
        }
        val idle = RhythmGrid()
        for (ms in 0L..5000L step 20) assertEquals(ms, idle.advance(ms, 0f))
    }

    @Test fun phrasesAreOrderedWithRecoveryWindows() {
        for (density in listOf(.5f, 1f, 1.5f)) {
            val notes = DazuBeatmapGenerator.generate(123, 180000, density)
            assertTrue(notes.zipWithNext().all { (a,b) -> a.endTimeMs < b.hitTimeMs })
            assertTrue(notes.all { it.hitTimeMs % 125 == 0L })
            assertTrue(notes.count { it.kind == DazuObjectKind.SPINNER } in 1..4)
            assertTrue(notes.filter { it.kind == DazuObjectKind.SLIDER }.all { it.endTimeMs - it.hitTimeMs <= 375 })
            val path = DazhuLevelGenerator.generate(12, 180000, density)
            assertTrue(path.zipWithNext().all { (a,b) -> a.timeMs <= b.timeMs })
            assertTrue(path.filter { it.kind.name.startsWith("PORTAL") }.all { it.timeMs % 8000L == 0L })
            assertTrue(path.all { it.elevationNorm in 0f..1f })
        }
    }
}
