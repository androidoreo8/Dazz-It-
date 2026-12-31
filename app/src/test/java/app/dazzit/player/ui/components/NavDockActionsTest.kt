package app.dazzit.player.ui.components

import androidx.compose.animation.core.FloatSpringSpec
import app.dazzit.player.ui.theme.higSpringStiffness
import org.junit.Test
import kotlin.math.abs

class NavDockActionsTest {
    @Test fun endpointWidthsIncludeEveryControl() {
        for (short in listOf(false, true)) {
            val button = if (short) 44 else 48
            val pad = if (short) 0 else 8
            check(navDockWidthDp(short, null) == button + pad)
            for (playlist in listOf(false, true)) for (more in listOf(false, true)) {
                val count = 2 + (if (playlist) 2 else 0) + (if (more) 1 else 0)
                check(navDockWidthDp(short, NavDockActions(playlist, more)) ==
                    count * button + (count - 1) * 2 + pad)
            }
        }
    }

    @Test fun playerAndGlassStayApartInBothDirectionsAndAfterReversal() {
        for (short in listOf(false, true)) for (speed in listOf(0.4f, 1f, 2f)) {
            val spec = FloatSpringSpec(1f, higSpringStiffness(0.28f, speed))
            val circle = navDockWidthDp(short, null).toFloat()
            val capsule = navDockWidthDp(short, NavDockActions(false, true)).toFloat()
            val stride = (capsule - circle) / 2
            check(navDockActionAlpha(0f, stride) == 0f)
            check(navDockActionAlpha(capsule - circle, stride) == 1f)
            for ((start, end) in listOf(circle to capsule, capsule to circle)) {
                for (ms in 0L..1200L step 8L) {
                    val time = ms * 1_000_000L
                    val edge = spec.getValueFromNanos(time, start, end, 0f)
                    val player = spec.getValueFromNanos(time, start + 8f, end + 8f, 0f)
                    check(abs(player - edge - 8f) < 0.001f)
                    check(edge in circle..capsule)
                    check(navDockActionAlpha(edge - circle, stride) in 0f..1f)
                    val velocity = spec.getVelocityFromNanos(time, start, end, 0f)
                    check(abs(spec.getValueFromNanos(0, edge, start, velocity) - edge) < 0.001f)
                    val reverse = spec.getValueFromNanos(16_000_000L, edge, start, velocity)
                    val reversePlayer = spec.getValueFromNanos(16_000_000L, player, start + 8f, velocity)
                    check(abs(reversePlayer - reverse - 8f) < 0.001f)
                }
            }
        }
    }
}
