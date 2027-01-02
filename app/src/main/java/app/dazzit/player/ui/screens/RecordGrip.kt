package app.dazzit.player.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import app.dazzit.player.ui.theme.higSpringStiffness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs

/** The furthest a playing record ever gives under a finger. */
internal const val RECORD_GIVE_DEGREES = 14f

/** How far the record gives when the finger has tried to turn it by [pull] degrees. */
internal fun recordGive(pull: Float): Float =
    pull * RECORD_GIVE_DEGREES * 0.55f / (RECORD_GIVE_DEGREES + 0.55f * abs(pull))

/** The pull that leads to [give], so a record caught on its way back carries on from where it is. */
internal fun recordPull(give: Float): Float {
    val g = give.coerceIn(-RECORD_GIVE_DEGREES * 0.95f, RECORD_GIVE_DEGREES * 0.95f)
    return g * RECORD_GIVE_DEGREES / (0.55f * (RECORD_GIVE_DEGREES - abs(g)))
}

/** Clockwise degrees a finger turns a record by moving [from] one point [to] the next. */
internal fun recordTurnDegrees(center: Offset, from: Offset, to: Offset, minRadius: Float): Float {
    val arm = from - center
    val move = to - from
    val reach = maxOf(arm.getDistanceSquared(), minRadius * minRadius).coerceAtLeast(1f)
    return (arm.x * move.y - arm.y * move.x) / reach * (180f / PI.toFloat())
}

/**
 * A record with the needle on it can't be turned by hand. It gives a little and springs back, on top of its own
 * spin, and the music never notices.
 */
@Stable
internal class RecordGrip(private val scope: CoroutineScope) {
    var degrees by mutableFloatStateOf(0f)
        private set
    var animated = true
    var speed = 1f
    private var back: Job? = null

    fun pull(turn: Float) {
        back?.cancel()
        degrees = recordGive(recordPull(degrees) + turn)
    }

    fun release() {
        back?.cancel()
        if (degrees == 0f) return
        if (!animated) {
            degrees = 0f
            return
        }
        back = scope.launch {
            animate(degrees, 0f, animationSpec = spring(0.8f, higSpringStiffness(0.32f, speed), 0.01f)) { value, _ ->
                degrees = value
            }
        }
    }
}

@Composable
internal fun rememberRecordGrip(animated: Boolean, speed: Float): RecordGrip {
    val scope = rememberCoroutineScope()
    val grip = remember(scope) { RecordGrip(scope) }
    SideEffect {
        grip.animated = animated
        grip.speed = speed
    }
    return grip
}
