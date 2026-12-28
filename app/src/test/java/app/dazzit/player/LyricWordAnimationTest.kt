package app.dazzit.player

import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricWord
import app.dazzit.player.ui.components.LyricCue
import app.dazzit.player.ui.components.lyricCues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricWordAnimationTest {
    @Test
    fun allWordEffectsRoundTripWithoutChangingDazzle() {
        val styles = LyricsAnimationStyle.entries.filter { it.isWordEffect }
        assertEquals(
            setOf("Dazzle Flow", "Rise and glow", "Shimmer sweep", "Word lift", "Plain sweep"),
            styles.map { it.title }.toSet(),
        )
        styles.forEach { assertEquals(it, LyricsAnimationStyle.fromStoredName(it.name)) }
        assertEquals(LyricsAnimationStyle.APPLE_WORD_GLOW, LyricsAnimationStyle.fromStoredName("PER_WORD_LIFT"))
    }

    @Test
    fun timedRepeatedWordsKeepGapsAndPunctuation() {
        val line = LyricLine(
            100L, "Wait  Wait!",
            words = listOf(LyricWord(200L, 600L, "Wait "), LyricWord(900L, null, "Wait")),
        )
        val cues = lyricCues(line, line.text, 1_500L)
        assertEquals(listOf(LyricCue(0..3, 200L, 600L), LyricCue(6..10, 900L, 1_500L)), cues)
        assertEquals(0f, cues.first().progress(150L), 0f)
        assertEquals(0.5f, cues.first().progress(400L), 0f)
        assertEquals(1f, cues.first().progress(800L), 0f)
        assertTrue(cues.all { it.emphasis(800L) == 0f })
    }

    @Test
    fun liftStartsAndEndsAtRestAndSoftensFastSyllables() {
        val cue = LyricCue(0..4, 100L, 600L)
        assertEquals(0f, cue.emphasis(100L), 0f)
        assertEquals(0.5f, cue.emphasis(185L), 0.001f)
        assertEquals(1f, cue.emphasis(300L), 0.001f)
        assertEquals(0.5f, cue.emphasis(470L), 0.001f)
        assertEquals(0f, cue.emphasis(600L), 0f)
        assertTrue(cue.copy(endMs = 160L).emphasis(124L) in 0.3f..0.35f)
    }

    @Test
    fun romanizationAndUnmatchedTagsUseDisplayedTextAndLineTiming() {
        val line = LyricLine(100L, "夜空", 1_300L, listOf(LyricWord(900L, null, "unmatched")))
        val romanized = lyricCues(line, "yo  zora", 1_800L)
        assertEquals(listOf(LyricCue(0..1, 100L, 500L), LyricCue(4..7, 500L, 1_300L)), romanized)
        assertEquals(listOf(0..0, 1..1), lyricCues(line, line.text, null).map { it.range })
    }

    @Test
    fun fallbackKeepsSurrogatesTogetherAndSettlesOnTheLastLine() {
        val line = LyricLine(400L, "🌙 sky")
        val cues = lyricCues(line, line.text, null)
        assertEquals(LyricCue(0..1, 400L, 1_200L), cues.first())
        assertEquals(3_600L, cues.last().endMs)
        assertEquals(0f, cues.last().emphasis(4_000L), 0f)
        assertTrue(lyricCues(line.copy(timeMs = null), line.text, null).isEmpty())
    }
}
