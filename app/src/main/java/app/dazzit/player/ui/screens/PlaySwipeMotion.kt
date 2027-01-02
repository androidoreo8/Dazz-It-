package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import app.dazzit.player.ui.theme.DazzitMotionConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Presentation values are read only by layers. Keep hit testing and velocity in the fixed row. */
internal class PlaySwipeMotion(
    private val motion: DazzitMotionConfig,
    private val deepPerformance: Boolean,
) {
    private val expressive = motion.enabled && !deepPerformance
    private var offset by mutableFloatStateOf(0f)
    private var trailing by mutableFloatStateOf(0f)
    private var pivot by mutableFloatStateOf(0.5f)
    var icon by mutableFloatStateOf(0f)
        private set

    fun plate() = Modifier.graphicsLayer {
        translationX = offset * density
        if (expressive) {
            val stretch = (abs(offset) / 24f).coerceAtMost(1f)
            transformOrigin = TransformOrigin(pivot, 0.5f)
            scaleX = 1f + 0.06f * stretch
            scaleY = 1f - 0.03f * stretch
        }
    }

    fun neighbour(factor: Float): Modifier = if (!expressive) Modifier else Modifier.graphicsLayer {
        translationX = trailing * factor * density
    }

    private fun settle(scope: CoroutineScope, velocity: Float) = scope.launch {
        val flick = abs(velocity) > PlaySwipeGesture.FLICK
        if (icon != 0f) launch {
            Animatable(icon).animateTo(0f, tween(110)) { icon = value }
        }
        if (expressive && (trailing != 0f || velocity != 0f)) launch {
            Animatable(trailing).animateTo(0f, motion.swipeReturnSpec(flick, false, trailing = true),
                initialVelocity = velocity) { trailing = value }
        }
        if (motion.enabled && (offset != 0f || velocity != 0f)) {
            Animatable(offset).animateTo(0f, motion.swipeReturnSpec(flick, deepPerformance),
                initialVelocity = velocity) { offset = value }
        }
    }

    fun input(
        canSkip: (Int) -> Boolean,
        tick: () -> Unit,
        stay: (Int) -> Unit,
        onSwipe: (PlaySwipe) -> Unit,
    ) = Modifier.pointerInput(this) {
        val gesture = PlaySwipeGesture(motion.enabled, canSkip, tick, stay)
        val tracker = VelocityTracker()
        coroutineScope {
            var returning: Job? = null
            awaitEachGesture {
                val down = awaitFirstDown()
                returning?.cancel()
                gesture.grab(offset, icon)
                val initialLag = trailing - offset
                pivot = ((down.position.x - offset * density) / size.width).coerceIn(0f, 1f)
                tracker.resetTracking()
                tracker.addPosition(down.uptimeMillis, down.position)
                var velocity = 0f
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val delta = change.position - down.position
                    val dx = delta.x / density
                    tracker.addPosition(change.uptimeMillis, change.position)
                    gesture.move(dx, delta.y / density)
                    offset = gesture.offset
                    icon = gesture.icon
                    if (expressive) trailing = offset + initialLag * (1f - abs(dx) / 10f).coerceAtLeast(0f)
                    if (gesture.committed) change.consume()
                    if (!change.pressed) {
                        if (gesture.committed) {
                            val speed = tracker.calculateVelocity()
                            val vx = speed.x / density
                            velocity = gesture.returnVelocity(vx)
                            val action = gesture.release(vx, speed.y / density)
                            if (action == PlaySwipe.NEXT) icon = 1f
                            if (action == PlaySwipe.PREVIOUS) icon = -1f
                            if (action != PlaySwipe.NONE) onSwipe(action)
                        }
                        break
                    }
                    // The parent sheet can win before axis lock. A rating hold consumes in Initial.
                    if (!gesture.committed && awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }) break
                }
                returning = settle(this@coroutineScope, velocity)
            }
        }
    }
}
