package app.dazzit.player.ui.screens

import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import app.dazzit.player.ui.theme.DazzitMotionConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SwipeButtonGestureTest {
    private var canLeft = true
    private var canRight = true
    private var canUp = true
    private var canDown = true

    private fun gesture(motion: Boolean = true) = SwipeButtonGesture(motion) { direction ->
        when (direction) {
            SwipeDirection.LEFT -> canLeft
            SwipeDirection.RIGHT -> canRight
            SwipeDirection.UP -> canUp
            SwipeDirection.DOWN -> canDown
        }
    }

    @Test fun unmappedDirectionGivesZeroOffset() {
        canRight = false
        canDown = false
        val g = gesture()
        g.grab(0f, 0f)
        g.move(100f, 0f)
        assertEquals(0f, g.offsetX, 0f)
        g.move(0f, 100f)
        assertEquals(0f, g.offsetY, 0f)
        // The mapped opposite directions still move.
        g.move(-100f, 0f)
        assertTrue(g.offsetX < 0f)
        g.move(0f, -100f)
        assertTrue(g.offsetY < 0f)
        // Reinstating the mapping live brings the movement back.
        canRight = true
        g.move(100f, 0f)
        assertTrue(g.offsetX > 0f)
    }

    @Test fun freeRangeTracksOneToOneThenResistanceGrows() {
        val g = gesture()
        g.grab(0f, 0f)
        g.move(10f, 0f)
        assertEquals(10f, g.offsetX, 0f)
        g.move(18f, 0f)
        assertEquals(18f, g.offsetX, 0f)
        g.move(50f, 0f)
        val halfway = g.offsetX
        g.move(200f, 0f)
        assertTrue(halfway > 18f)
        assertTrue(g.offsetX > halfway)
        assertTrue(g.offsetX < 32f)
    }

    @Test fun thresholdLocksAfterTenDpAndReleaseCommitsOnce() {
        val g = gesture()
        g.grab(0f, 0f)
        g.move(10f, 0f)
        assertFalse(g.locked)
        assertFalse(g.claimRelease())
        g.move(11f, 0f)
        assertTrue(g.locked)
        assertTrue(g.claimRelease())
        assertFalse(g.claimRelease())
    }

    @Test fun retargetContinuesFromTheLiveOffset() {
        val g = gesture()
        g.grab(-4f, -6f)
        assertEquals(-4f, g.offsetX, 0f)
        assertEquals(-6f, g.offsetY, 0f)
        g.move(12f, 3f)
        assertEquals(8f, g.offsetX, 0f)
        assertEquals(-3f, g.offsetY, 0f)
        assertEquals(510f to 0f, g.returnVelocity(510f, 0f))
    }

    @Test fun reducedMotionNeverMovesButStillLocks() {
        val g = gesture(motion = false)
        g.grab(0f, 0f)
        g.move(60f, -60f)
        assertEquals(0f, g.offsetX, 0f)
        assertEquals(0f, g.offsetY, 0f)
        assertTrue(g.locked)
        assertEquals(0f to 0f, g.returnVelocity(900f, -900f))
        assertTrue(DazzitMotionConfig(enabled = false).swipeReturnSpec(true, false) is SnapSpec<*>)
    }

    @Test fun flickCarriesSpeedBouncesAndSettles() {
        val spec = DazzitMotionConfig().swipeReturnSpec(true, false) as SpringSpec<Float>
        assertTrue(spec.dampingRatio in 0.78f..0.82f)
        val spring = FloatSpringSpec(spec.dampingRatio, spec.stiffness)
        fun at(ms: Long) = spring.getValueFromNanos(ms * 1_000_000L, 18f, 0f, 510f)
        assertTrue(at(16) > 18f)
        assertTrue(at(280) < 0f)
        assertTrue(abs(at(500)) < 0.1f)
    }
}
