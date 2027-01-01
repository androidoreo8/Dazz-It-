package app.dazzit.player

import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricWord
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.components.forLineByLine
import app.dazzit.player.ui.components.lineTimed
import app.dazzit.player.ui.components.lyricsFollowLabel
import app.dazzit.player.ui.components.transportLimitDp
import app.dazzit.player.ui.components.showLyricsReturn
import app.dazzit.player.ui.components.stepLyricsOffset
import org.junit.Test

class LyricsDockTest {
    @Test fun surfansAtObservedDensityKeepsReadingSpaceWithHeaderAndBars() {
        val density = 200f / 160f
        check(480f / density == 384f)
        val content = (640f - 27f - 18f) / density
        check(content == 476f)
        val top = 27f / density
        val beforeStagePadding = (640f - 18f) / density
        val limit = transportLimitDp(beforeStagePadding, top)
        check(kotlin.math.abs(limit - transportLimitDp(content)) < .01f)
        check(beforeStagePadding - limit - top - 48f >= 135.99f)
        for (header in listOf(0f, 64f, 96f)) {
            val remaining = content - header
            check(remaining - transportLimitDp(remaining) - 48f >= 136f)
        }
    }

    @Test fun shortDeckReservesLyricsAndKeepsTransportReachable() {
        for (height in listOf(240f, 320f, 400f, 480f, 640f)) {
            val limit = transportLimitDp(height)
            check(limit >= height * .35f)
            check(height - limit >= minOf(184f, height * .65f))
        }
    }

    @Test fun offsetIsAbsoluteAndClampedWithoutRoundingExistingValues() {
        check(stepLyricsOffset(125, false) == 25)
        check(stepLyricsOffset(-125, true) == -25)
        check(stepLyricsOffset(100, false) == 0)
        check(stepLyricsOffset(-100, true) == 0)
        check(stepLyricsOffset(-4_950, false) == -5_000)
        check(stepLyricsOffset(4_950, true) == 5_000)
        check(stepLyricsOffset(5_000, true) == 5_000)
    }

    @Test fun returnOnlyAppearsForManualReadingOrLockWithLines() {
        val dummy = listOf("Line one", "Line two")
        check(!showLyricsReturn(false, false, true))
        check(!showLyricsReturn(dummy.isNotEmpty(), true, false))
        check(showLyricsReturn(dummy.isNotEmpty(), false, false))
        check(showLyricsReturn(dummy.isNotEmpty(), false, true))
        check(showLyricsReturn(dummy.isNotEmpty(), true, true))
    }

    @Test fun lineByLineUsesTheSuppliedTimesWithoutGuessedWords() {
        fun line(at: Long, words: Boolean) = LyricLine(at, "a b",
            words = if (words) listOf(LyricWord(at, null, "a"), LyricWord(at + 9, null, "b")) else emptyList(), wordsEstimated = words)
        val supplied = TrackLyrics(listOf(line(1_000, false)), true, "LRC")
        val shown = supplied.copy(lines = listOf(line(1_200, true)), originalTiming = supplied).lineTimed()
        check(shown.lines.single().timeMs == 1_000L && shown.lines.single().words.isEmpty())
        // Lyrics that came without times keep the estimated ones, or nothing could scroll.
        val plain = supplied.copy(isSynced = false, lines = listOf(LyricLine(null, "a b")))
        val estimated = supplied.copy(lines = listOf(line(2_000, true)), originalTiming = plain).lineTimed()
        check(estimated.isSynced && estimated.lines.single().timeMs == 2_000L && estimated.lines.single().words.isEmpty())
        check(LyricsWindowStyle.entries.map { it.forLineByLine() }.none { it == LyricsWindowStyle.CINEMA })
    }

    @Test fun menuNamesTheActualFollowingModeAndAction() {
        check(lyricsFollowLabel(false, false) == "Stop Auto-Scroll")
        check(lyricsFollowLabel(false, true) == "Resume Auto-Scroll")
        check(lyricsFollowLabel(true, true) == "Resume Smart Sync")
        check(lyricsFollowLabel(true, false) == "Stop Smart Sync")
    }
}
