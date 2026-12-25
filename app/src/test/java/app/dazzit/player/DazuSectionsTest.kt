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

    @Test fun densePhrasesFavorJumpsWithShortSlidesOnTheSameGrid() {
        for (bpm in listOf(120, 180, 240)) {
            val notes = (0 until 384).map { i ->
                val energy = listOf(.52f, .75f, .62f, .96f)[i / 96]
                OsuOnset(15000L * i / bpm, if (i % 4 == 0) 1 else 4, .8f, .5f, .9f, 45, energy)
            }
            val profile = OsuAnalysisProfile(bpm.toFloat(), 0L, 5760000L / bpm, emptyList(), notes)
            for (tier in listOf(DazuDifficultyTier.EXPERT, DazuDifficultyTier.EXPERT_PLUS)) {
                val objects = OsuBeatmapEngine.generateBeatmapForTier("dense-$bpm", profile, 1L, tier).objects
                assertTrue(objects.count { it.flick && it.kind == OsuObjectKind.CIRCLE } > objects.size / 2)
                assertTrue(objects.zipWithNext().all { (a, b) -> a.endTimeMs < b.timeMs })
                if (tier != DazuDifficultyTier.EXPERT_PLUS) continue
                val pairs = objects.zipWithNext().filter { (a, b) -> a.flick && b.flick }
                val slides = pairs.filter { it.first.kind == OsuObjectKind.SLIDER }
                assertTrue(slides.size >= 8)
                assertTrue(slides.map { it.first.sliderKind }.distinct().size >= 3)
                assertTrue(slides.map { it.first.pixelLength.toInt() }.distinct().size >= 3)
                assertTrue(slides.all { (a, b) -> a.endTimeMs - a.timeMs in 28L..72L && b.timeMs - a.endTimeMs >= 32L })
                val step = 15000L / bpm
                assertTrue(pairs.count { (a, b) -> b.timeMs - a.timeMs in step..step + 1 } > pairs.size * .9)
            }
        }
    }

    @Test fun steadyBeatsKeepMovingAcrossPatternChangesButLeaveBreaks() {
        val notes = (0 until 96).filterNot { it in 48..53 }.map {
            OsuOnset(it * 400L, 1, .8f, .5f, .9f, 45, if (it < 64) .6f else .96f)
        }
        val profile = OsuAnalysisProfile(150f, 0L, 38400L, emptyList(), notes)
        val objects = OsuBeatmapEngine.generateBeatmapForTier("steady", profile, 123L, DazuDifficultyTier.EXPERT_PLUS).objects
        assertTrue(objects.none { it.timeMs in 18801L until 21600L })
        assertEquals(notes.filter { it.timeMs < 25600 }.map { it.timeMs },
            objects.filter { it.timeMs < 25600 }.map { it.timeMs })
        val chorus = objects.filter { it.timeMs >= 25600 }
        assertTrue(chorus.zipWithNext().all { (a, b) -> b.timeMs - a.timeMs <= 150L })
        assertTrue(objects.any { it.patternKind == OsuPatternKind.STREAM })
    }

    @Test fun preserveOffbeatAttacksAndShortRests() {
        val times = listOf(0L, 250L, 500L, 1000L, 1251L, 1495L)
        val notes = times.map { OsuOnset(it, 2, .4f, .8f, .3f, 145, .54f) }
        val chorus = (0 until 64).map { OsuOnset(2000L + 125L * it, 4, .8f, .5f, .9f, 45, .96f) }
        val profile = OsuAnalysisProfile(120f, 0L, 10000L, emptyList(), notes + chorus)
        val objects = OsuBeatmapEngine.generateBeatmapForTier("rest", profile, 12L, DazuDifficultyTier.EXPERT_PLUS).objects
        assertEquals(times, objects.filter { it.timeMs < 2000 }.map { it.timeMs })
        assertTrue(objects.count { it.timeMs >= 2000 && it.flick } > 32)
    }

    @Test fun crescendoAddsPickupsOnlyBeforeTheFastSection() {
        val notes = (0 until 20).map {
            OsuOnset(400L * it, 1, .7f, .5f, .8f, 40, listOf(.42f, .61f, .95f, .96f, .96f)[it / 4])
        }
        val profile = OsuAnalysisProfile(150f, 0L, 8000L, emptyList(), notes)
        val mapped = OsuBeatmapEngine.generateBeatmapForTier("rise", profile, 11L, DazuDifficultyTier.EXPERT_PLUS).objects
        assertEquals(listOf(0L, 400L, 800L, 1200L, 1600L, 2000L, 2400L, 2600L, 2800L, 3000L),
            mapped.filter { it.timeMs < 3200 }.map { it.timeMs })
        assertTrue(mapped.count { it.timeMs in 3200L until 4800L } >= 14)
    }

    @Test fun loudSustainedPassageInFastSongDoesNotTriggerFlicks() {
        val notes = (0 until 48).map {
            OsuOnset(it * 300L, 1, .8f, .7f, .8f, if (it in 16..27) 260 else 35, .95f)
        }
        val profile = OsuAnalysisProfile(200f, 0L, 14400L, emptyList(), notes)
        val objects = OsuBeatmapEngine.generateBeatmapForTier("held", profile, 22L, DazuDifficultyTier.EXPERT_PLUS).objects
        val held = objects.filter { it.timeMs in 4800L until 8400L }
        assertEquals(12, held.size)
        assertTrue(held.none { it.flick })
        assertTrue(objects.any { it.flick && it.timeMs >= 8400L })
    }

    @Test fun aRisingPhraseLeadsIntoTheChorusWithoutForcingAFlatVerseToBuild() {
        fun form(levels: List<Float>): DazuSections {
            val notes = levels.flatMapIndexed { bar, level ->
                (0..3).map { OsuOnset(bar * 1600L + it * 400L, 1, .7f, .5f, .8f, 40, level) }
            }
            return DazuSections(OsuAnalysisProfile(150f, 0L, levels.size * 1600L, emptyList(), notes))
        }
        val rise = form(listOf(.3f, .38f, .47f, .56f, .65f, .95f, .96f, .96f))
        assertEquals(DazuSection.PRE_CHORUS, rise.at(3200L))
        assertEquals(DazuSection.PRE_CHORUS, rise.at(6400L))
        val cut = form(listOf(.4f, .4f, .4f, .4f, .4f, .95f, .96f, .96f))
        assertEquals(DazuSection.VERSE, cut.at(6400L))
    }

    @Test fun repeatedLinesNeedSeparatedTimestamps() {
        val words = listOf(LyricLine(1000L, "Repeat me!"), LyricLine(2000L, "Echo"),
            LyricLine(3000L, "Echo"), LyricLine(23000L, "repeat me"))
        val synced = TrackLyrics(words, true, "test")
        assertEquals(listOf(900L, 22900L), lyricHooks(synced, 100))
        assertTrue(lyricHooks(synced.copy(isSynced = false), 0).isEmpty())
    }
}
