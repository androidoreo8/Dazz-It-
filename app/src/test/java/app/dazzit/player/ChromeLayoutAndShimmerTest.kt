package app.dazzit.player

import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.CornerDockMargins
import app.dazzit.player.ui.components.computePortraitPlaySwipeCornerMargins
import app.dazzit.player.ui.components.shouldAnimateArtworkShimmer
import org.junit.Assert.assertEquals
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
}
