package app.dazzit.player

import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.FloatTweenSpec
import app.dazzit.player.ui.components.ArtworkPlaceholderEffect
import app.dazzit.player.ui.components.ArtworkSweepEase
import app.dazzit.player.ui.components.CornerDockMargins
import app.dazzit.player.ui.components.artworkPlaceholderEffect
import app.dazzit.player.ui.components.artworkSweepBandVisible
import app.dazzit.player.ui.components.computePortraitPlaySwipeCornerMargins
import app.dazzit.player.ui.components.shouldAnimateArtworkShimmer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChromeLayoutAndShimmerTest {
    @Test
    fun cornerMatchesPortraitPlayButton() {
        assertEquals(CornerDockMargins(24.dp, 24.dp), computePortraitPlaySwipeCornerMargins(false, false))
        assertEquals(CornerDockMargins(14.dp, 12.dp), computePortraitPlaySwipeCornerMargins(true, true))
        assertEquals(CornerDockMargins(14.dp, 12.dp), computePortraitPlaySwipeCornerMargins(true, false))
        assertEquals(CornerDockMargins(24.dp, 12.dp), computePortraitPlaySwipeCornerMargins(false, true))
    }

    @Test
    fun swipeOffsetsApplyToTheirOwnEdges() {
        assertEquals(
            CornerDockMargins(31.dp, 37.dp),
            computePortraitPlaySwipeCornerMargins(false, false, swipeEdgeDp = 7f, swipeBottomDp = 13f),
        )
        assertEquals(
            CornerDockMargins(19.dp, 14.dp),
            computePortraitPlaySwipeCornerMargins(true, true, swipeEdgeDp = 5f, swipeBottomDp = 2f),
        )
    }

    @Test
    fun shimmerOnlyRunsForPendingArtworkWithMotionAllowed() {
        val flags = listOf(false, true)
        for (loading in flags) for (missing in flags) for (motion in flags) for (deepPerf in flags) {
            val state = listOf(loading, missing, motion, deepPerf)
            assertEquals(
                "loading, missing, motion, deepPerf = $state",
                state == listOf(true, false, true, false),
                shouldAnimateArtworkShimmer(loading, missing, motion, deepPerf),
            )
        }
    }

    @Test
    fun placeholderEffectDistinguishesReadyLoadingMissingAndStaticModes() {
        val flags = listOf(false, true)
        for (loading in flags) for (missing in flags) for (motion in flags) for (deepPerf in flags) for (weak in flags) {
            val state = "loading=$loading missing=$missing motion=$motion deepPerf=$deepPerf weak=$weak"
            val expected = when {
                !loading && !missing -> ArtworkPlaceholderEffect.NONE
                !motion || deepPerf || weak -> ArtworkPlaceholderEffect.STATIC
                missing -> ArtworkPlaceholderEffect.MISSING_SWEEP_ONCE
                else -> ArtworkPlaceholderEffect.LOADING_SWEEP
            }
            assertEquals(state, expected, artworkPlaceholderEffect(loading, missing, motion, deepPerf, weak))
        }
    }

    @Test
    fun confirmedMissSweepsOnceWhileLoadingKeepsSweeping() {
        // Motion allowed, strong device: the two live states stay visually distinct.
        assertEquals(
            ArtworkPlaceholderEffect.LOADING_SWEEP,
            artworkPlaceholderEffect(loading = true, artMissing = false, motionEnabled = true, deepPerf = false),
        )
        assertEquals(
            ArtworkPlaceholderEffect.MISSING_SWEEP_ONCE,
            artworkPlaceholderEffect(loading = false, artMissing = true, motionEnabled = true, deepPerf = false),
        )
        // If both flags were ever set together, the confirmed miss wins and settles.
        assertEquals(
            ArtworkPlaceholderEffect.MISSING_SWEEP_ONCE,
            artworkPlaceholderEffect(loading = true, artMissing = true, motionEnabled = true, deepPerf = false),
        )
    }

    @Test
    fun settledMissingSweepLeavesNoVisibleBand() {
        assertEquals(true, artworkSweepBandVisible(0f))
        assertEquals(true, artworkSweepBandVisible(0.5f))
        assertEquals(false, artworkSweepBandVisible(1f))
        assertEquals(false, artworkSweepBandVisible(1.2f))
    }

    @Test
    fun artworkSweepFinishesOnEveryScreenRefreshRate() {
        // 60 Hz lands 36 ns before the end of 900 ms. The old curve threw there and closed the app.
        for (duration in listOf(900, 1300, 450, 600, 650, 1800)) {
            val spec = FloatTweenSpec(duration, 0, ArtworkSweepEase)
            val end = duration * 1_000_000L
            for (frame in listOf(16_666_666L, 16_666_667L, 11_111_111L, 8_333_333L)) {
                var last = 0f
                for (time in ((0L until end step frame) + (end - 200L..end)).sorted()) {
                    val value = spec.getValueFromNanos(time, 0f, 1f, 0f)
                    assertTrue("$duration ms at $time ns: $value", value >= last && value <= 1f)
                    last = value
                }
                assertEquals(1f, last, 0f)
            }
        }
    }
}
