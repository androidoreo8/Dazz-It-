package app.dazzit.player

import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.ui.components.*
import org.junit.Test

class LyricExperienceTest {
    @Test fun timedFramesAndBackwardSeek() {
        val line = lyricSample.lines[1]
        val cues = lyricCues(line, line.text, 3600L)
        val poster = stagePhrases(line.text, cues).single()
        check(poster.words[poster.key].text == "prism")
        val frames = listOf(0, 35, 70, 100, 35, 35)
        check(frames.map { pct -> poster.words.count { it.startMs <= 1000L + pct * 24 } } == listOf(1, 3, 4, 4, 3, 3))
        check(cues.map { it.startMs } == line.words.map { it.timeMs })
    }

    @Test fun fallbackPreservesScriptAndOrder() {
        for (text in listOf("青い格子", "aoi koushi", "شبكة زرقاء", "unit 42 ".repeat(42))) {
            val cues = lyricCues(LyricLine(0L, text), text, 5000L)
            val words = stagePhrases(text, cues).flatMap { it.words }
            check(words.joinToString("") { it.text } == text.replace(" ", ""))
            check(words.zipWithNext().all { (a, b) -> a.endMs <= b.startMs })
        }
        check(lyricCues(LyricLine(null, "unit"), "unit", null).isEmpty())
    }

    @Test fun savedStageNames() {
        check(LyricsAnimationStyle.fromStoredName("BIG_WORDS") == LyricsAnimationStyle.BIG_WORDS)
        check(LyricsAnimationStyle.fromStoredName("SPOTLIGHT") == LyricsAnimationStyle.SPOTLIGHT)
    }
}
