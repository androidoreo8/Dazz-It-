package app.dazzit.player

import app.dazzit.player.data.DazuDifficultyTier
import app.dazzit.player.data.DazuProficiencyPreset
import app.dazzit.player.ui.screens.OsuBeatmapEngine
import app.dazzit.player.ui.screens.OsuCompiledObject
import app.dazzit.player.ui.screens.OsuObjectKind
import app.dazzit.player.ui.screens.OsuPatternKind
import app.dazzit.player.ui.screens.OsuSliderKind
import app.dazzit.player.ui.screens.SongVibeEngine
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DazuV3Test {
    @Test
    fun measuredAnalysisReplacesFallbackAndKeepsBreaksEmpty() {
        fun profile(start: Long) = OsuBeatmapEngine.buildAnalysisFromScan(
            (0..23).map { i ->
                val t = start + i * 250L + if (i >= 12) 4000L else 0L
                uniffi.dazzit_core.VisualNote(t, t, 500L, 1u, .93f, 0u, 0u, 1u, 0u,
                    listOf(220f, 140f), listOf(.3f, .15f, .9f))
            }, 14_000L)
        fun compile(start: Long) = OsuBeatmapEngine.generateBeatmapForTier(
            "same-track", profile(start), 99L, DazuDifficultyTier.EXPERT_PLUS)
        val fallback = compile(500L)
        val measured = compile(1000L)
        assertTrue(fallback !== measured)
        assertSame(measured, compile(1000L))
        assertEquals(1f, profile(1000L).onsets.first().highStrength, .001f)
        assertTrue(measured.objects.isNotEmpty())
        assertTrue(measured.objects.none { it.timeMs in 3800L..7999L })
    }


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
        assertEquals(DazuProficiencyPreset.PERFECT_SS_DACKER, danser.next())
        assertEquals(DazuProficiencyPreset.BEGINNER, DazuProficiencyPreset.PERFECT_SS_DACKER.next())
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

    @Test
    fun perfectCircleSliderHasUniformArcLength() {
        val (pts, _) = OsuBeatmapEngine.buildSliderPolyline(
            sx = 140f,
            sy = 180f,
            angle = 0f,
            spinSign = 1f,
            length = 150f,
            kind = OsuSliderKind.PERFECT_CIRCLE,
            radius = 32f,
        )
        assertEquals(65, pts.size)
        val segs = (1 until pts.size).map { i -> hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y) }
        val mean = segs.average().toFloat()
        for (d in segs) {
            assertTrue("Expected uniform arc length ($d vs $mean)", abs(d - mean) < 0.25f)
        }
    }

    @Test
    fun stackLeniencyOffsetsColocatedCircles() {
        fun mk(id: Int, t: Long) = OsuCompiledObject(
            id = id,
            kind = OsuObjectKind.CIRCLE,
            sliderKind = OsuSliderKind.LINEAR,
            patternKind = OsuPatternKind.FLOW,
            timeMs = t,
            endTimeMs = t + 30L,
            x = 200f,
            y = 180f,
            endX = 200f,
            endY = 180f,
            repeats = 1,
            stackDepth = 0,
            comboNumber = 1,
            comboColorIndex = 0,
            newCombo = false,
            sliderPoints = emptyList(),
            pixelLength = 0f,
        )
        val objs = mutableListOf(mk(0, 1000L), mk(1, 1250L), mk(2, 1500L))
        OsuBeatmapEngine.applyStackLeniency(objs, 600L)
        assertTrue(objs[0].stackDepth > objs[1].stackDepth)
        assertTrue(objs[0].x < objs[2].x)
        assertTrue(objs[0].y < objs[2].y)
    }

    @Test
    fun danserCursorDiffersFromBeginnerAndStaysInBounds() {
        val vibe = SongVibeEngine.analyzeTrack("Dance Test", "Artist", "Album", 60_000L)
        val profile = OsuBeatmapEngine.buildAnalysisFromVibe(vibe, 60_000L)
        val map = OsuBeatmapEngine.generateBeatmapForTier("dance-test", profile, 77L, DazuDifficultyTier.INSANE)
        val midTime = if (map.objects.size >= 4) {
            (map.objects[2].timeMs + map.objects[3].timeMs) / 2L
        } else {
            4_000L
        }
        val danser = OsuBeatmapEngine.evaluateFrameState(map, midTime, 0, DazuProficiencyPreset.PERFECT_SS_DANSER)
        val beginner = OsuBeatmapEngine.evaluateFrameState(map, midTime, 0, DazuProficiencyPreset.BEGINNER)
        assertTrue(danser.cursorX in 0f..512f && danser.cursorY in 0f..384f)
        assertTrue(hypot(danser.cursorX - beginner.cursorX, danser.cursorY - beginner.cursorY) > 0.1f)
    }

    @Test
    fun buildAnalysisFromScanSupportsTierDensityScaling() {
        val notes = (0 until 64).map { i ->
            uniffi.dazzit_core.VisualNote(
                timeMs = 1_000L + i * 125L,
                endMs = 1_000L + i * 125L + 30L,
                periodMs = 500L,
                phrase = (i / 16).toUInt(),
                energy = 0.7f,
                kind = 0u,
                repeats = 0u,
                combo = (i % 8 + 1).toUInt(),
                color = 0u,
                points = listOf(256f, 192f), accents = emptyList(),
            )
        }
        val profile = OsuBeatmapEngine.buildAnalysisFromScan(notes, 30_000L)
        val easy = OsuBeatmapEngine.generateBeatmapForTier("scan-test", profile, 12L, DazuDifficultyTier.EASY)
        val expert = OsuBeatmapEngine.generateBeatmapForTier("scan-test", profile, 12L, DazuDifficultyTier.EXPERT_PLUS)
        assertTrue("Expected Expert+ (${expert.objects.size}) > Easy (${easy.objects.size})", expert.objects.size > easy.objects.size)
    }

    @Test
    fun expertPlusBreaksOld143BpmCeilingAndUnlocksAr11() {
        assertEquals(300L, OsuBeatmapEngine.preemptMsForAr(11.0f))
        val onsets = (0 until 40).map { i ->
            app.dazzit.player.ui.screens.OsuOnset(
                timeMs = 1_000L + i * 250L,
                subdivision = 1,
                subBassStrength = 0.85f,
                midStrength = 0.55f,
                highStrength = 0.80f,
                sustainMs = 50,
                energyNorm = 0.92f,
            )
        }
        val fastProfile = app.dazzit.player.ui.screens.OsuAnalysisProfile(
            bpm = 240f,
            beatOffsetMs = 0L,
            durationMs = 20_000L,
            energyWindows = listOf(0.92f),
            onsets = onsets,
        )
        val expertPlus = OsuBeatmapEngine.generateBeatmapForTier("speedcore-v4", fastProfile, 1337L, DazuDifficultyTier.EXPERT_PLUS)
        val minGapMs = expertPlus.objects.zipWithNext { a, b -> b.timeMs - a.timeMs }.minOrNull() ?: 999L
        assertTrue("Expected Expert+ to allow 240+ BPM streams (<70ms gap), got ${minGapMs}ms", minGapMs < 70L)
        assertTrue("Expected HP to rise monotonically", DazuDifficultyTier.EASY.hp < DazuDifficultyTier.EXPERT_PLUS.hp)
    }
}
