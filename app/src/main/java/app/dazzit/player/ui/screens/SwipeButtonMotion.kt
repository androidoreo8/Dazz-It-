package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import kotlin.math.max

/**
 * The one swipe presentation shared by every button with swipe actions.
 *
 * [plate] is graphicsLayer-only, so a moving button never recomposes its row.
 * [input] observes raw pointer positions without taking gestures away from tap,
 * hold menus or a parent sheet before the direction threshold, and springs the
 * button back on release with the finger's velocity handed over. Grabbing the
 * button mid-spring retargets from its live offset.
 */
internal class SwipeButtonMotion(
    private val motion: DazzitMotionConfig,
    private val deepPerformance: Boolean,
) {
    private val expressive = motion.enabled && !deepPerformance
    private var offsetX by mutableFloatStateOf(0f)
    private var offsetY by mutableFloatStateOf(0f)
    private var pivotX by mutableFloatStateOf(0.5f)
    private var pivotY by mutableFloatStateOf(0.5f)

    fun plate(): Modifier = Modifier.graphicsLayer {
        translationX = offsetX * density
        translationY = offsetY * density
        if (expressive) {
            val ax = abs(offsetX)
            val ay = abs(offsetY)
            if (ax >= ay && ax > 0f) {
                transformOrigin = TransformOrigin(pivotX, 0.5f)
                val stretch = (ax / 24f).coerceAtMost(1f)
                scaleX = 1f + 0.06f * stretch
                scaleY = 1f - 0.03f * stretch
            } else if (ay > 0f) {
                transformOrigin = TransformOrigin(0.5f, pivotY)
                val stretch = (ay / 24f).coerceAtMost(1f)
                scaleY = 1f + 0.06f * stretch
                scaleX = 1f - 0.03f * stretch
            }
        }
    }

    private fun settle(scope: CoroutineScope, vx: Float, vy: Float) = scope.launch {
        val flick = max(abs(vx), abs(vy)) > SwipeButtonGesture.FLICK
        if (offsetX != 0f || vx != 0f) launch {
            Animatable(offsetX).animateTo(
                0f, motion.swipeReturnSpec(flick, deepPerformance), initialVelocity = vx,
            ) { offsetX = value }
        }
        if (offsetY != 0f || vy != 0f) launch {
            Animatable(offsetY).animateTo(
                0f, motion.swipeReturnSpec(flick, deepPerformance), initialVelocity = vy,
            ) { offsetY = value }
        }
    }

    @Composable
    fun input(
        mapped: (SwipeDirection) -> Boolean,
        onGrab: () -> Unit = {},
        onMove: (Float, Float) -> Unit = { _, _ -> },
        onRelease: (Float, Float, Float, Float) -> Unit = { _, _, _, _ -> },
        onFinish: () -> Unit = {},
    ): Modifier {
        val latestMapped by rememberUpdatedState(mapped)
        val latestGrab by rememberUpdatedState(onGrab)
        val latestMove by rememberUpdatedState(onMove)
        val latestRelease by rememberUpdatedState(onRelease)
        val latestFinish by rememberUpdatedState(onFinish)
        val owner = this
        return Modifier.pointerInput(owner) {
            val gesture = SwipeButtonGesture(motion.enabled) { latestMapped(it) }
            val tracker = VelocityTracker()
            coroutineScope {
                var returning: Job? = null
                awaitEachGesture {
                    val down = awaitFirstDown()
                    returning?.cancel()
                    gesture.grab(offsetX, offsetY)
                    latestGrab()
                    if (size.width > 0) {
                        pivotX = ((down.position.x - offsetX * density) / size.width).coerceIn(0f, 1f)
                    }
                    if (size.height > 0) {
                        pivotY = ((down.position.y - offsetY * density) / size.height).coerceIn(0f, 1f)
                    }
                    tracker.resetTracking()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var velocityX = 0f
                    var velocityY = 0f
                    while (true) {
                        val change = awaitPointerEvent().changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        val delta = change.position - down.position
                        val dx = delta.x / density
                        val dy = delta.y / density
                        tracker.addPosition(change.uptimeMillis, change.position)
                        gesture.move(dx, dy)
                        offsetX = gesture.offsetX
                        offsetY = gesture.offsetY
                        latestMove(dx, dy)
                        if (gesture.locked) change.consume()
                        if (!change.pressed) {
                            if (gesture.claimRelease()) {
                                val speed = tracker.calculateVelocity()
                                val rawVx = speed.x / density
                                val rawVy = speed.y / density
                                val spring = gesture.returnVelocity(rawVx, rawVy)
                                velocityX = spring.first
                                velocityY = spring.second
                                latestRelease(dx, dy, rawVx, rawVy)
                            }
                            break
                        }
                        // A parent or a hold menu can win before the threshold. It did not here.
                        if (!gesture.locked &&
                            awaitPointerEvent(PointerEventPass.Final).changes.any { it.isConsumed }
                        ) break
                    }
                    latestFinish()
                    returning = settle(this@coroutineScope, velocityX, velocityY)
                }
            }
        }
    }

    companion object {
        @Composable
        fun rememberSwipeButtonMotion(
            motion: DazzitMotionConfig = app.dazzit.player.ui.theme.LocalDazzitMotion.current,
            deepPerformance: Boolean = app.dazzit.player.ui.components.LocalDeepPerformanceMode.current,
        ): SwipeButtonMotion = remember(motion, deepPerformance) { SwipeButtonMotion(motion, deepPerformance) }
    }
}
