package app.dazzit.player

import app.dazzit.player.data.DazuDifficultyTier
import app.dazzit.player.data.DazuProficiencyPreset
import app.dazzit.player.ui.screens.OsuBeatmapEngine
import app.dazzit.player.ui.screens.SongVibeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DazuV3Test {

    @Test
    fun difficultyTiersProgressMonotonically() {
        val tiers = DazuDifficultyTier.entries
        for (i in 0 until tiers.lastIndex) {
            assertTrue("AR should rise: ${tiers[i]} -> ${tiers[i + 1]}", tiers[i].ar < tiers[i + 1].ar)
            assertTrue("Density should rise", tiers[i].densityScale < tiers[i + 1].densityScale)
            assertTrue("OD should rise", tiers[i].od < tiers[i + 1].od)
        }
        assertEquals(DazuDifficultyTier.EASY, DazuDifficultyTier.EXPERT_PLUS.next())
    }

    @Test
    fun proficiencyPresetsAreOrderedAndDanserIsZeroNoise() {
        assertTrue(DazuProficiencyPreset.BEGINNER.sigmaAimR > DazuProficiencyPreset.AVERAGE.sigmaAimR)
        assertTrue(DazuProficiencyPreset.AVERAGE.sigmaAimR > DazuProficiencyPreset.PRO.sigmaAimR)
        assertTrue(DazuProficiencyPreset.PRO.sigmaAimR > DazuProficiencyPreset.PERFECT_SS_HUMAN.sigmaAimR)
        val danser = DazuProficiencyPreset.PERFECT_SS_DANSER
        assertEquals(0f, danser.sigmaAimR, 0f)
        assertEquals(0f, danser.driftAmpPx, 0f)
        assertEquals(0f, danser.tremorAmpPx, 0f)
        assertEquals(477f, danser.spinnerRpm, 0f)
        assertEquals(DazuProficiencyPreset.BEGINNER, danser.next())
    }

    @Test
    fun perSongBeatmapCacheReturnsSameInstanceAndRespectsTier() {
        val vibe = SongVibeEngine.analyzeTrack("Test Song", "Artist", "Album", 120_000L)
        val profile = OsuBeatmapEngine.buildAnalysisFromVibe(vibe, 120_000L)
        val easy1 = OsuBeatmapEngine.generateBeatmapForTier("cache-test-song", profile, 42L, DazuDifficultyTier.EASY)
        val easy2 = OsuBeatmapEngine.generateBeatmapForTier("cache-test-song", profile, 42L, DazuDifficultyTier.EASY)
        val expert = OsuBeatmapEngine.generateBeatmapForTier("cache-test-song", profile, 42L, DazuDifficultyTier.EXPERT_PLUS)

        assertSame("Same song & tier should reuse cached beatmap", easy1, easy2)
        assertTrue(
            "Expert+ should have at least as many objects as Easy",
            expert.objects.size >= easy1.objects.size,
        )
    }

    @Test
    fun fromScanHandlesEmptyInputSafely() {
        val map = OsuBeatmapEngine.fromScan(emptyList(), 60_000L, 9.0f, 4.0f)
        assertTrue(map.objects.isEmpty())
        assertEquals(60_000L, map.durationMs)
    }

    @Test
    fun cursorFrameRespectsProficiencyPresetDeterministically() {
        val vibe = SongVibeEngine.analyzeTrack("Flow Test", "Artist", "Album", 60_000L)
        val profile = OsuBeatmapEngine.buildAnalysisFromVibe(vibe, 60_000L)
        val map = OsuBeatmapEngine.generateBeatmapForTier("cursor-test", profile, 99L, DazuDifficultyTier.HARD)
        val t = map.objects.firstOrNull()?.timeMs ?: 2_000L
        val a = OsuBeatmapEngine.evaluateFrameState(map, t, 0, DazuProficiencyPreset.PERFECT_SS_DANSER)
        val b = OsuBeatmapEngine.evaluateFrameState(map, t, 0, DazuProficiencyPreset.PERFECT_SS_DANSER)
        assertEquals(a.cursorX, b.cursorX, 0.0001f)
        assertEquals(a.cursorY, b.cursorY, 0.0001f)
    }
}
