package app.dazzit.player

import app.dazzit.player.data.DazuDifficultyTier
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.screens.*
import org.junit.Assert.*
import org.junit.Test

class DazuSectionsTest {
    private fun song(first: Float, second: Float): OsuAnalysisProfile {
        val notes = (0 until 384).map { i ->
            val energy = when (i / 16) {
                in 4..7 -> first
                in 16..19 -> second
                else -> .39f
            }
            OsuOnset(i * 125L, if (i % 4 == 0) 1 else 4, .72f, .5f, .8f, 40, energy)
        }
        return OsuAnalysisProfile(120f, 0L, 48000L, emptyList(), notes, listOf(10000L, 34000L))
    }

    @Test fun ranksTheActualPeakInEitherOrder() {
        for (later in listOf(true, false)) {
            val profile = if (later) song(.71f, .95f) else song(.95f, .71f)
            val sections = DazuSections(profile)
            assertEquals(later, sections.flick(34000L, true))
            assertEquals(!later, sections.flick(10000L, true))
            val weak = if (later) 10000L else 34000L
            assertEquals(DazuSection.CHORUS, sections.at(weak))
        }
    }

    @Test fun onlyExpertTiersGetPeakFlicksAndStreamsSurvive() {
        val profile = song(.72f, .97f)
        for (tier in DazuDifficultyTier.entries) {
            val notes = OsuBeatmapEngine.generateBeatmapForTier("contrast", profile, 12L, tier).objects
            assertTrue(notes.none { it.kind == OsuObjectKind.SPINNER })
            assertTrue(notes.zipWithNext().all { (a,b) -> a.endTimeMs < b.timeMs })
            if (tier == DazuDifficultyTier.EXPERT_PLUS || tier == DazuDifficultyTier.EXPERT) {
                val flicks = notes.filter { it.timeMs in 34000L..34499L }
                assertTrue(flicks.isNotEmpty())
                assertTrue(flicks.all { it.kind == OsuObjectKind.CIRCLE && it.patternKind == OsuPatternKind.JUMP })
                assertTrue(notes.any { it.timeMs in 9000L..14999L && it.patternKind == OsuPatternKind.STREAM })
            }
        }
    }

    @Test fun repeatedLinesNeedSeparatedTimestamps() {
        val words = listOf(LyricLine(1000L, "Repeat me!"), LyricLine(2000L, "Echo"),
            LyricLine(3000L, "Echo"), LyricLine(23000L, "repeat me"))
        val synced = TrackLyrics(words, true, "test")
        assertEquals(listOf(900L, 22900L), lyricHooks(synced, 100))
        assertTrue(lyricHooks(synced.copy(isSynced = false), 0).isEmpty())
    }
}
