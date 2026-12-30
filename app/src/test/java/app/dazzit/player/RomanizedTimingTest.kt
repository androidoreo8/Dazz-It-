package app.dazzit.player

import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricWord
import app.dazzit.player.hardware.RomanizedTiming
import app.dazzit.player.ui.components.lyricCues
import org.junit.Test

class RomanizedTimingTest {
    private val line = LyricLine(0L, "青い格子", 3000L,
        listOf(LyricWord(0L, 300L, "青い"), LyricWord(900L, 2200L, "格子")))

    private fun cache() {
        RomanizedTiming.remember(line.text, "aoi kōshi", listOf(
            RomanizedTiming.Token("青い", 0..2), RomanizedTiming.Token("格子", 4..8),
        ))
    }

    @Test fun exactReadingRetainsUnevenStartsAndGaps() {
        cache()
        val cues = lyricCues(line, "aoi kōshi", null)
        check(cues.map { it.startMs } == listOf(0L, 900L))
        check(cues.map { it.endMs } == listOf(300L, 2200L))
        check(cues.last().range == 4..8)
        check(lyricCues(line, line.text, null).last().startMs == 900L)
    }

    @Test fun mismatchedBoundariesAndTranslationsFallBack() {
        cache()
        check(RomanizedTiming.map(line, "grid") == null)
        val split = line.copy(words = listOf(LyricWord(0L, 50L, "青"), LyricWord(50L, 600L, "い格子")))
        check(RomanizedTiming.map(split, "aoi kōshi") == null)
        check(lyricCues(split, "aoi kōshi", null).last().startMs == 1125L)
    }
}
