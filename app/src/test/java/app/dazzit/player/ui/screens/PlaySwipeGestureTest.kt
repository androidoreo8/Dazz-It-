package app.dazzit.player.ui.screens

import androidx.compose.animation.core.FloatSpringSpec
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import app.dazzit.player.ui.theme.DazzitMotionConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlaySwipeGestureTest {
    private var ticks = 0
    private var stayed = 0
    private var available = true
    private fun gesture(motion: Boolean = true) =
        PlaySwipeGesture(motion, { available }, { ticks++ }, { stayed = it })

    @Test fun movementBeforeSlopTracksTheFingerAndNeverSkips() {
        val g = gesture()
        g.grab(0f, 0f)
        g.move(10f, 0f)
        assertEquals(10f, g.offset, 0f)
        assertEquals(PlaySwipe.NONE, g.release(800f, 0f))
        g.grab(0f, 0f)
        g.move(18f, 0f)
        assertEquals(18f, g.offset, 0f)
        assertEquals(0.5f, g.icon, 0f)
        g.move(26f, 0f)
        assertEquals(PlaySwipe.NONE, g.release(420f, 0f))
        assertEquals(0, ticks)
    }

    @Test fun directionAndTickFollowTheDragButOnlyReleaseSkips() {
        val g = gesture()
        g.grab(0f, 0f)
        g.move(27f, 2f)
        assertEquals(1, ticks)
        g.move(24f, 1f)
        g.move(-100f, 5f)
        assertEquals(-1f, g.icon, 0f)
        assertTrue(g.offset > -32f && g.offset < -18f)
        assertEquals(PlaySwipe.PREVIOUS, g.release(0f, 0f))
        assertEquals(PlaySwipe.NONE, g.release(0f, 0f))
        assertEquals(1, ticks)
    }

    @Test fun aNewFlickCanInterruptEveryReturnAndDoesNotInheritSkipDistance() {
        val g = gesture()
        repeat(4) {
            g.grab(-4f, -0.2f)
            assertEquals(-4f, g.offset, 0f)
            assertEquals(-0.2f, g.icon, 0f)
            g.move(12f, 2f)
            assertEquals(8f, g.offset, 0f)
            assertEquals(510f, g.returnVelocity(510f), 0f)
            assertEquals(PlaySwipe.NEXT, g.release(510f, 0f))
            assertEquals(PlaySwipe.NONE, g.release(510f, 0f))
        }
        assertEquals(4, ticks)
        g.grab(28f, 1f)
        g.move(1f, 0f)
        assertTrue(g.offset in 28f..29f)
        assertEquals(PlaySwipe.NONE, g.release(0f, 0f))
    }

    @Test fun verticalShortcutsKeepTheirAxisAndDoNotTick() {
        val g = gesture()
        g.grab(0f, 0f)
        g.move(3f, -11f)
        g.move(45f, -30f)
        assertEquals(PlaySwipe.UP, g.release(0f, 0f))
        g.grab(0f, 0f)
        g.move(0f, 12f)
        assertEquals(PlaySwipe.DOWN, g.release(0f, 500f))
        assertEquals(0, ticks)
    }

    @Test fun noDestinationResistsWithoutAnnouncingASkipAndRechecksOnRelease() {
        val g = gesture()
        available = false
        g.grab(0f, 0f)
        g.move(-100f, 0f)
        assertTrue(abs(g.offset) < 15f)
        assertEquals(0f, g.icon, 0f)
        assertEquals(PlaySwipe.NONE, g.release(-800f, 0f))
        assertEquals(-1, stayed)
        available = true
        g.grab(0f, 0f)
        g.move(15f, 0f)
        available = false
        assertEquals(PlaySwipe.NONE, g.release(800f, 0f))
        assertEquals(0, ticks)
    }

    @Test fun reducedMotionKeepsTheIconAndActionWithoutTranslationOrSpring() {
        val g = gesture(motion = false)
        g.grab(0f, 0f)
        g.move(40f, 0f)
        assertEquals(0f, g.offset, 0f)
        assertEquals(0f, g.returnVelocity(900f), 0f)
        assertEquals(1f, g.icon, 0f)
        assertEquals(PlaySwipe.NEXT, g.release(900f, 0f))
        assertTrue(DazzitMotionConfig(enabled = false).swipeReturnSpec(true, false) is SnapSpec<*>)
    }

    @Test fun flickCarriesSpeedBouncesAndSettles() {
        val spec = DazzitMotionConfig().swipeReturnSpec(true, false) as SpringSpec<Float>
        val spring = FloatSpringSpec(spec.dampingRatio, spec.stiffness)
        fun at(ms: Long) = spring.getValueFromNanos(ms * 1_000_000L, 18f, 0f, 510f)
        assertTrue(at(16) > 18f)
        assertTrue(at(220) < -1f)
        assertTrue(abs(at(500)) < 0.1f)
    }
}
