package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal enum class Pose(val offset: Float, val action: String) {
    WRAPPED(1f, "Open sleeve"), FRONT(0f, "Pull out record"),
    OUT(.35f, "Put record away"), BACK(-.65f, "Turn to front"),
}

/** Before opening, travel is the remaining film. Afterwards it is disc travel or a left turn. */
internal class PressingTouch(
    opened: Boolean,
    private val scope: CoroutineScope,
    val motion: DazzitMotionConfig,
    private val setOpened: (Boolean) -> Unit,
    private val feedback: (PlayerUiSfx) -> Unit,
) {
    var wrapped by mutableStateOf(!opened)
        private set
    var target by mutableStateOf(if (opened) Pose.FRONT else Pose.WRAPPED)
        private set
    var position by mutableFloatStateOf(target.offset)
        private set
    var fromLeft by mutableStateOf(false)
    private var job: Job? = null

    fun tap() = settle(when {
        wrapped -> Pose.FRONT
        target == Pose.FRONT -> Pose.OUT
        else -> Pose.FRONT
    })

    fun flip() = settle(if (target == Pose.BACK) Pose.FRONT else Pose.BACK)

    fun seal() {
        if (wrapped || target != Pose.FRONT) return
        wrapped = true
        position = 0f
        setOpened(false)
        settle(Pose.WRAPPED)
    }

    fun grab() { job?.cancel() }

    fun move(value: Float) {
        val edge = if (wrapped) value.coerceIn(0f, 1f) else value.coerceIn(Pose.BACK.offset, Pose.OUT.offset)
        val over = value - edge
        position = edge + over * .55f / (1f + .55f * abs(over))
    }

    fun release(velocity: Float, dragged: Boolean) {
        if (!dragged) return settle(target)
        val projected = position + velocity * .499f
        val next = when {
            wrapped -> if (projected < .5f) Pose.FRONT else Pose.WRAPPED
            projected > Pose.OUT.offset / 2f && position >= 0f -> Pose.OUT
            projected < Pose.BACK.offset / 2f && position <= 0f -> Pose.BACK
            else -> Pose.FRONT
        }
        settle(next, velocity)
    }

    private fun settle(next: Pose, velocity: Float = 0f) {
        job?.cancel()
        val previous = target
        target = next
        if (!wrapped && previous != next) {
            feedback(when {
                next == Pose.OUT -> PlayerUiSfx.VINYL_DISC_SLIDE
                previous == Pose.OUT -> PlayerUiSfx.VINYL_DISC_SEAT
                else -> PlayerUiSfx.VINYL_DISC_LIFT
            })
        }
        job = scope.launch {
            if (position != next.offset) {
                val spec = if (wrapped && !motion.enabled) tween<Float>(130)
                    else motion.smoothSpringSpec<Float>(.001f)
                Animatable(position).animateTo(next.offset, spec, initialVelocity = velocity.coerceIn(-6f, 6f)) {
                    position = value
                }
            }
            if (wrapped && next == Pose.FRONT) {
                wrapped = false
                setOpened(true)
                feedback(PlayerUiSfx.VINYL_DISC_LIFT)
            }
        }
    }
}

@Composable
internal fun rememberPressingTouch(opened: Boolean, setOpened: (Boolean) -> Unit): PressingTouch {
    val haptic = LocalHapticFeedback.current
    val sound by rememberUpdatedState(LocalPlayerUiSfx.current)
    val motion = LocalDazzitMotion.current
    val scope = rememberCoroutineScope()
    return remember(motion, scope) {
        PressingTouch(opened, scope, motion, setOpened) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            sound(it)
        }
    }
}

internal fun Modifier.handlePressing(touch: PressingTouch): Modifier = pointerInput(touch) {
    if (!touch.motion.enabled) return@pointerInput
    val tracker = VelocityTracker()
    val slop = 10.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        touch.grab()
        val start = touch.position
        tracker.resetTracking()
        tracker.addPosition(down.uptimeMillis, down.position)
        var dragging = false
        var direction = if (touch.wrapped && touch.fromLeft) -1f else 1f
        while (true) {
            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (change.isConsumed) break
            tracker.addPosition(change.uptimeMillis, change.position)
            val delta = change.position - down.position
            if (!dragging && abs(delta.y) > slop && abs(delta.y) > abs(delta.x)) break
            if (!dragging && abs(delta.x) >= slop) {
                dragging = true
                // A fresh seal can be split from either edge.
                if (touch.wrapped && start >= .99f) {
                    touch.fromLeft = delta.x > 0
                    direction = if (touch.fromLeft) -1f else 1f
                }
            }
            if (dragging) {
                change.consume()
                touch.move(start + direction * delta.x / size.width)
            }
            if (!change.pressed) break
        }
        touch.release(direction * tracker.calculateVelocity().x / size.width, dragging)
    }
}
