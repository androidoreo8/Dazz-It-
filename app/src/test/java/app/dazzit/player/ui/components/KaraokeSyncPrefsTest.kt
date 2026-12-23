package app.dazzit.player.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeSyncPrefsTest {

    @Test
    fun paceFactorAdaptsToLyricDuration() {
        val fast = KaraokeSyncPrefs.paceFactorForDurationMs(1_500L)
        val medium = KaraokeSyncPrefs.paceFactorForDurationMs(3_200L)
        val slow = KaraokeSyncPrefs.paceFactorForDurationMs(6_000L)
        assertTrue("Fast lines should have higher pace factor than medium", fast > medium)
        assertTrue("Slow lines should have lower pace factor than medium", slow < medium)
        assertEquals(1.0f, medium, 0.01f)
    }

    @Test
    fun extrapolatePositionAdvancesWhilePlayingAndFreezesWhenPaused() {
        val anchorMs = 10_000L
        val anchorNanos = 1_000_000_000L
        val nowNanos = 1_120_000_000L // +120ms

        val playingEst = KaraokeSyncPrefs.extrapolatePositionMs(
            anchorPosMs = anchorMs,
            anchorNanos = anchorNanos,
            nowNanos = nowNanos,
            isPlaying = true,
        )
        assertEquals(10_120L, playingEst)

        val pausedEst = KaraokeSyncPrefs.extrapolatePositionMs(
            anchorPosMs = anchorMs,
            anchorNanos = anchorNanos,
            nowNanos = nowNanos,
            isPlaying = false,
        )
        assertEquals(10_000L, pausedEst)
    }

    @Test
    fun shouldSnapOnlyOnLargeSeekJumps() {
        assertFalse(KaraokeSyncPrefs.shouldSnapAnchor(10_000L, 10_090L))
        assertTrue(KaraokeSyncPrefs.shouldSnapAnchor(10_000L, 10_500L))
        assertTrue(KaraokeSyncPrefs.shouldSnapAnchor(10_000L, 9_500L))
    }
}
