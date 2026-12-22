package app.dazzit.player

import app.dazzit.player.data.DazuVisualizerConfig
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.screens.OsuBeatmapConstants
import app.dazzit.player.ui.screens.OsuBeatmapEngine
import app.dazzit.player.ui.screens.OsuObjectKind
import app.dazzit.player.ui.screens.SongVibeEngine
import app.dazzit.player.ui.theme.DazzitTypography
import app.dazzit.player.ui.theme.InterFontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OsuBeatmapAndLyricsUpgradeTest {
    @Test
    fun measuredScoreKeepsRealTimesAndReverseSliderTraversal() {
        val slide = uniffi.dazzit_core.VisualNote(
            730L, 1230L, 500L, 1u, .8f, 1u, 1u, 1u, 0u,
            listOf(120f, 140f, 220f, 140f), emptyList()
        )
        val notes = listOf(slide, slide.copy(timeMs = 1750L, endMs = 2250L))
        val map = OsuBeatmapEngine.fromScan(notes, 3000L, 8f, 4f)
        assertEquals(listOf(730L, 1750L), map.objects.map { it.timeMs })
        assertEquals(2, map.objects.first().repeats)
        assertEquals(120f, map.cursorKeyframes.first { it.timeMs == 1230L }.x, .001f)
        val course = app.dazzit.player.ui.screens.visualCourse(notes, false, 1f)
        assertEquals(listOf(730L, 1750L), course.map { it.timeMs })
    }


    @Test
    fun osuBeatmapIsDeterministicAndRespectsSafePlayfieldMargins() {
        val vibe = SongVibeEngine.analyzeTrack(
            title = "Neon Rush Drive",
            artist = "Synth Pulse",
            durationMs = 120_000L,
            liveBpm = 142f,
            energyLevel = 0.84f,
            onsetConfidence = 0.8f,
        )
        val analysis = OsuBeatmapEngine.buildAnalysisFromVibe(vibe, 120_000L)
        val a = OsuBeatmapEngine.generateBeatmap("track-abc", analysis, audioFingerprint = 99L, approachRate = 9f, circleSize = 4f)
        val b = OsuBeatmapEngine.generateBeatmap("track-abc", analysis, audioFingerprint = 99L, approachRate = 9f, circleSize = 4f)

        assertEquals(a.seedHash, b.seedHash)
        assertEquals(a.objects, b.objects)
        assertEquals(600L, a.preemptMs)
        assertEquals(400L, a.fadeInMs)
        assertTrue(a.objects.size > 20)
        assertTrue(a.objects.all { it.comboColorIndex in 0 until OsuBeatmapConstants.COMBO_COLORS.size })
        assertTrue(a.objects.all { it.x in OsuBeatmapConstants.SAFE_MIN_X..OsuBeatmapConstants.SAFE_MAX_X })
        assertTrue(a.objects.all { it.y in OsuBeatmapConstants.SAFE_MIN_Y..OsuBeatmapConstants.SAFE_MAX_Y })
        assertTrue(
            a.objects
                .filter { it.kind == OsuObjectKind.SLIDER }
                .all { it.sliderPoints.size >= 2 && it.pixelLength > 20f },
        )
    }

    @Test
    fun frameStateAppliesOffsetGeneratesCursorTrailAndRipples() {
        val vibe = SongVibeEngine.analyzeTrack(
            title = "Night Drive",
            artist = "Echo",
            durationMs = 90_000L,
            liveBpm = 128f,
            energyLevel = 0.72f,
            onsetConfidence = 0.7f,
        )
        val map = OsuBeatmapEngine.generateBeatmap(
            trackKey = "offset-check",
            analysis = OsuBeatmapEngine.buildAnalysisFromVibe(vibe, 90_000L),
        )
        val firstObj = map.objects.first { it.kind == OsuObjectKind.CIRCLE }
        val atHit = OsuBeatmapEngine.evaluateFrameState(map, firstObj.timeMs + 40L, visualOffsetMs = 0)
        val shifted = OsuBeatmapEngine.evaluateFrameState(map, firstObj.timeMs + 40L, visualOffsetMs = 120)

        assertEquals(120L, shifted.effectiveTimeMs - atHit.effectiveTimeMs)
        assertEquals(16, atHit.cursorTrail.size)
        assertTrue(atHit.ripples.isNotEmpty())
        assertTrue(atHit.cursorX in 0f..OsuBeatmapConstants.PLAYFIELD_WIDTH)
        assertTrue(atHit.cursorY in 0f..OsuBeatmapConstants.PLAYFIELD_HEIGHT)
    }

    @Test
    fun visualOffsetClampsWithinRange() {
        assertEquals(-150, DazuVisualizerConfig(visualOffsetMs = -400).clamped().visualOffsetMs)
        assertEquals(150, DazuVisualizerConfig(visualOffsetMs = 400).clamped().visualOffsetMs)
        assertEquals(45, DazuVisualizerConfig(visualOffsetMs = 45).clamped().visualOffsetMs)
    }

    @Test
    fun unsyncedLyricsReturnNoLockedIndexAndInterTypographyIsApplied() {
        val unsynced = TrackLyrics(
            lines = listOf(LyricLine(null, "Line 1"), LyricLine(null, "Line 2")),
            isSynced = false,
            sourceLabel = "Test",
        )
        assertEquals(-1, LyricsResolver.activeLineIndex(unsynced, 5_000L))
        assertEquals(InterFontFamily, DazzitTypography.displayLarge.fontFamily)
        assertEquals(InterFontFamily, DazzitTypography.bodyLarge.fontFamily)
        assertEquals(InterFontFamily, DazzitTypography.titleSmall.fontFamily)
        assertEquals(InterFontFamily, DazzitTypography.labelSmall.fontFamily)
    }
}
