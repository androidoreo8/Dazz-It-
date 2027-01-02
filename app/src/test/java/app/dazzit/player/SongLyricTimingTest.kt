package app.dazzit.player

import app.dazzit.player.core.applySongTiming
import app.dazzit.player.core.lyricTimingKey
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricWord
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.TrackLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.dazzit_core.EstimatedWord
import uniffi.dazzit_core.LineEstimate
import uniffi.dazzit_core.SongTiming

class SongLyricTimingTest {
    private val line = LyricLine(1000, "One two", 3200)
    private val local = TrackLyrics(listOf(line), true, "Custom LRC")
    private val estimate = LineEstimate(
        0, 1400, 3600, 0.9f, listOf(EstimatedWord("One", 1400, 1800), EstimatedWord("two", 1800, 3400)), 0.8f,
    )
    private val shift = SongTiming(0, listOf(estimate), 400, 0, false, false)

    @Test fun actionsUseTheSelectedMatchAndKeepTheReplacementOffer() {
        val selected = local.copy(online = true, sourceLabel = "Provider")
        val input = local.copy(online = true, insteadOf = local, alternatives = listOf(selected))
        val shown = applySongTiming(input, selected, shift)
        assertEquals(input, shown.originalTiming)
        assertEquals(selected.copy(insteadOf = local), shown.displayedSource)
        assertTrue(LyricsResolver.savedLrc(shown, 300).contains("[by:Provider]"))
    }

    @Test fun keyIncludesRecordingSourceTextAndTiming() {
        fun key(id: String, l: TrackLyrics) = lyricTimingKey(id, listOf(l))
        val base = key("one", local)
        assertEquals(base, key("one", local.copy()))
        assertNotEquals(base, key("another", local))
        assertNotEquals(base, key("one", local.copy(online = true)))
        assertNotEquals(base, key("one", local.copy(lines = listOf(line.copy(timeMs = 1010)))))
        assertNotEquals(base, key("one", local.copy(lines = listOf(line.copy(text = "One too")))))
        assertNotEquals(base, key("one", local.copy(lines = listOf(line.copy(words = listOf(LyricWord(1000, 1800, "One")))))))
    }

    @Test fun suppliedTimesAreNeverReplacedEvenIfNativeRequestsIt() {
        for (name in listOf("Custom LRC", "Embedded", "SYLT", "TTML")) {
            val original = local.copy(sourceLabel = name)
            val shown = applySongTiming(original, original, shift)
            assertEquals(original.lines, shown.lines)
            assertTrue(shown.sourceLabel.contains("suggested offset -0.4 s"))
        }
        val real = local.copy(
            online = true, isWordSynced = true,
            lines = listOf(line.copy(words = listOf(LyricWord(1050, 2200, "One"), LyricWord(2200, 3200, "two")))),
        )
        assertEquals(real.lines, applySongTiming(real, real, shift).lines)
    }

    @Test fun localWordEstimatesKeepTheFileClockAndDoNotExport() {
        val display = applySongTiming(local, local, SongTiming(0, listOf(estimate), 0, 0, true, false))
        assertEquals(line.timeMs, display.lines.single().timeMs)
        assertEquals(line.endMs, display.lines.single().endMs)
        assertTrue(display.lines.single().wordsEstimated)
        assertFalse(display.isWordSynced)
        assertEquals(LyricsResolver.formatTrackLyricsAsLrc(local), LyricsResolver.formatTrackLyricsAsLrc(display))
    }

    @Test fun onlineCorrectionAndEstimatedWordsAreDisplayOnly() {
        val online = local.copy(online = true)
        val shown = applySongTiming(online, online, shift)
        assertEquals(1400L, shown.lines.single().timeMs)
        assertTrue(shown.lines.single().wordsEstimated)
        assertFalse(shown.isWordSynced)
        assertTrue(shown.sourceLabel.contains("timing corrected +0.4 s"))
        assertTrue(shown.sourceLabel.contains("words estimated"))
        assertEquals(LyricsResolver.formatTrackLyricsAsLrc(online), LyricsResolver.formatTrackLyricsAsLrc(shown))
    }

    @Test fun matchingIdentityDoesNotMakeDifferentEditTimingsCompatible() {
        assertFalse(LyricsResolver.timingDurationFits(90_000, 215_000))
        assertTrue(LyricsResolver.timingDurationFits(215_000, 216_000))
        for (version in listOf("Live", "Remix", "Sped-Up", "Slowed")) {
            val title = "The longest title in the record collection"
            assertFalse(LyricsResolver.evaluateMetadataMatch(title, "Band", 120, "$title ($version)", "Band", 120).matched)
        }
    }
}
