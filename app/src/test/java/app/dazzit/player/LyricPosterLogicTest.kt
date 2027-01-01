package app.dazzit.player

import app.dazzit.player.ui.poster.LyricPosterLogic
import app.dazzit.player.ui.poster.PosterAlign
import app.dazzit.player.ui.poster.PosterParagraphAlign
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricPosterLogicTest {
    @Test fun clipUsesLineBoundariesAndLimitsGaps() {
        assertEquals(3000L, LyricPosterLogic.duration(null, null, null))
        assertEquals(1200L, LyricPosterLogic.duration(800, 2300, 2000))
        assertEquals(10000L, LyricPosterLogic.duration(0, null, 40000))
        val durations = listOf(1200L, 3500L)
        assertEquals(0, LyricPosterLogic.activeLine(durations, 1199))
        assertEquals(1, LyricPosterLogic.activeLine(durations, 1200))
        assertEquals(1, LyricPosterLogic.activeLine(durations, 4700))
    }
    private val lines = listOf("", "first", "\u266a", "\u4e16\u754c", "last", "  ")

    @Test fun blankAndInstrumentalLinesCannotBeChosen() {
        assertEquals(listOf(1, 3, 4), lines.indices.filter { LyricPosterLogic.isSelectable(lines[it]) })
        // A supplementary-plane ideograph is still a letter.
        assertTrue(LyricPosterLogic.isSelectable("\ud840\udc00"))
    }

    @Test fun selectionStartsAtTheFocusedLine() {
        assertEquals(setOf(1), LyricPosterLogic.initialSelection(lines, -1))
        assertEquals(setOf(3), LyricPosterLogic.initialSelection(lines, 2))
        assertEquals(setOf(4), LyricPosterLogic.initialSelection(lines, 99))
        assertEquals(emptySet<Int>(), LyricPosterLogic.initialSelection(listOf("", "\u266a"), 0))
    }

    @Test fun selectionStaysBetweenOneAndSix() {
        var chosen = setOf(0)
        assertEquals(chosen, LyricPosterLogic.toggle(chosen, 0))
        for (index in 1..9) chosen = LyricPosterLogic.toggle(chosen, index)
        assertEquals((0..5).toSet(), chosen)
        assertEquals((1..5).toSet(), LyricPosterLogic.toggle(chosen, 0))
    }

    @Test fun textTakesTheLargestSizeThatFits() {
        val heightAt = { size: Float -> size * 10f }
        assertEquals(80f, LyricPosterLogic.largestFittingSize(20f, 80f, 900f, heightAt), 0f)
        assertEquals(50f, LyricPosterLogic.largestFittingSize(20f, 80f, 500f, heightAt), 0.2f)
        assertTrue(heightAt(LyricPosterLogic.largestFittingSize(20f, 80f, 500f, heightAt)) <= 500f)
        assertEquals(20f, LyricPosterLogic.largestFittingSize(20f, 80f, 100f, heightAt), 0f)
    }

    @Test fun overflowingTextLosesRowsFromTheTallestParagraphFirst() {
        val rows = LyricPosterLogic.trimRows(listOf(20, 2, 1), listOf(10f, 10f, 10f), spacing = 20f, available = 100f)
        assertTrue(rows.indices.sumOf { rows[it] * 10 } + 20 <= 100)
        assertEquals(listOf(5, 2, 1), rows)
        assertEquals(listOf(1, 1), LyricPosterLogic.trimRows(listOf(4, 4), listOf(10f, 10f), 0f, 5f))
    }

    @Test fun directionFollowsTheFirstStrongCharacter() {
        assertFalse(LyricPosterLogic.isRtl("hello \u05e9\u05dc\u05d5\u05dd"))
        assertTrue(LyricPosterLogic.isRtl("123 \u05e9\u05dc\u05d5\u05dd hello"))
        assertTrue(LyricPosterLogic.isRtl("\u0645\u0631\u062d\u0628\u0627"))
        assertFalse(LyricPosterLogic.isRtl("\u4e16\u754c"))
        assertFalse(LyricPosterLogic.isRtl("!!!"))
    }

    @Test fun leftAndRightMeanTheScreenEdge() {
        assertEquals(PosterParagraphAlign.NORMAL, LyricPosterLogic.paragraphAlign(PosterAlign.LEFT, rtl = false))
        assertEquals(PosterParagraphAlign.OPPOSITE, LyricPosterLogic.paragraphAlign(PosterAlign.LEFT, rtl = true))
        assertEquals(PosterParagraphAlign.NORMAL, LyricPosterLogic.paragraphAlign(PosterAlign.RIGHT, rtl = true))
        assertEquals(PosterParagraphAlign.CENTER, LyricPosterLogic.paragraphAlign(PosterAlign.CENTER, rtl = true))
    }

    @Test fun blurKeepsFlatColourAndSoftensEdges() {
        val flat = IntArray(16) { 0xFF336699.toInt() }
        assertArrayEquals(flat, LyricPosterLogic.boxBlur(flat, 4, 4, radius = 2))
        val split = IntArray(16) { if (it % 4 < 2) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val soft = LyricPosterLogic.boxBlur(split, 4, 4, radius = 1, passes = 1)
        assertEquals(0xFF, soft[1] ushr 24)
        assertTrue((soft[1] and 0xFF) in 1..254)
    }
}
