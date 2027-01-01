package app.dazzit.player

import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricWord
import app.dazzit.player.ui.poster.AudioRange
import app.dazzit.player.ui.poster.ClipSegment
import app.dazzit.player.ui.poster.ClipWord
import app.dazzit.player.ui.poster.LyricPosterLogic
import app.dazzit.player.ui.poster.PosterAlign
import app.dazzit.player.ui.poster.PosterParagraphAlign
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricPosterLogicTest {
    private val song = listOf(
        LyricLine(1_000, "one", endMs = 2_500),
        LyricLine(3_000, "two"),
        LyricLine(5_000, "\u266a"),
        LyricLine(6_000, "three"),
        LyricLine(40_000, "four"),
    )

    private fun clip(vararg chosen: Int, cue: Long = 0, length: Long = 60_000) =
        LyricPosterLogic.clip(song, chosen.toList(), { song[it].text }, cue, length)

    @Test fun neighbouringLinesPlayStraightThroughAsOnePieceOfSound() {
        val clip = clip(1, 0, cue = 100)
        assertEquals(listOf(1_100L, 3_100L), clip.map { it.startMs })
        // The pause after the first line is kept, and the last line rings out.
        assertEquals(listOf(2_000L, 2_700L), clip.map { it.durationMs })
        assertEquals(1_500L, clip[0].singMs)
        assertEquals(listOf(AudioRange(1_100, 4_700, 700)), LyricPosterLogic.audioRanges(clip))
        // An instrumental mark between two chosen lines does not cut the music.
        assertEquals(1, LyricPosterLogic.audioRanges(clip(1, 3)).size)
    }

    @Test fun skippedPassagesAndLongSilencesAreCutOut() {
        val skipped = LyricPosterLogic.audioRanges(clip(0, 3))
        assertEquals(listOf(AudioRange(1_000, 1_500, 30), AudioRange(6_000, 10_700, 700)), skipped)
        assertEquals(10_000L, clip(3, 4).first().durationMs)
        // Never past the end of the song.
        assertEquals(1_000L, clip(4, length = 41_000).single().durationMs)
        val untimed = LyricPosterLogic.clip(listOf(LyricLine(null, "a")), listOf(0), { "a" }, 0, 0).single()
        assertEquals(null, untimed.startMs)
        assertEquals(3_000L, untimed.durationMs)
    }

    @Test fun theLineOnScreenFollowsTheClock() {
        val clip = clip(0, 1)
        assertEquals(0 to 1_999L, LyricPosterLogic.activeAt(clip, 1_999))
        assertEquals(1 to 0L, LyricPosterLogic.activeAt(clip, 2_000))
        assertEquals(1 to 7_000L, LyricPosterLogic.activeAt(clip, 9_000))
    }

    @Test fun wordsLightUpAtTheirOwnTime() {
        val words = listOf(LyricWord(1_000, 1_200, "Hey "), LyricWord(1_500, null, "you"))
        val spans = LyricPosterLogic.wordSpans("Hey, you!", words, 1_000)
        assertEquals(listOf(ClipWord(0, 3, 0, 200), ClipWord(5, 8, 500, 900)), spans)
        val segment = ClipSegment(1_000, 2_000, 2_000, spans)
        assertEquals(1.5f, LyricPosterLogic.sung(segment, 9, 100), 0.01f)
        assertEquals(3f, LyricPosterLogic.sung(segment, 9, 400), 0.01f)
        assertEquals(9f, LyricPosterLogic.sung(segment, 9, 900), 0.01f)
        // Romanised text has other words, so the line is lit evenly.
        assertEquals(emptyList<ClipWord>(), LyricPosterLogic.wordSpans("annyeong", words, 1_000))
        assertEquals(4f, LyricPosterLogic.sung(ClipSegment(0, 2_000, 1_000), 8, 500), 0.01f)
    }

    @Test fun onlyTheSameRecordingLendsItsSound() {
        assertTrue(LyricPosterLogic.sameRecording("It's Me", "Ann", 200_000, "its me", "ANN", 201_500))
        assertFalse(LyricPosterLogic.sameRecording("Me", "Ann", 200_000, "Me", "Ann", 205_000))
        assertFalse(LyricPosterLogic.sameRecording("Me (Live)", "Ann", 200_000, "Me", "Ann", 200_000))
        assertFalse(LyricPosterLogic.sameRecording("", "", 200_000, "", "", 200_000))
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
