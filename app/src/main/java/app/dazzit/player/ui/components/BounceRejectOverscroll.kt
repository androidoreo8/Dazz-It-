package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.higSpringStiffness
import app.dazzit.player.ui.theme.rubberBandPx
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.tanh

internal fun bounceRejectOffset(rawPx: Float, viewportHeightPx: Float, capPx: Float): Float {
    if (capPx <= 0f || viewportHeightPx <= 0f) return 0f
    val pull = rubberBandPx(rawPx, dimensionPx = viewportHeightPx * 0.45f, constant = 0.55f)
    return capPx * tanh(pull / capPx)
}

/** Observe short lists without consuming a child's tap, switch or horizontal slider gesture. */
internal fun Modifier.bounceRejectOverscroll(listState: LazyListState, enabled: Boolean): Modifier {
    if (!enabled) return this
    return composed {
        val motion = LocalDazzitMotion.current
        if (!motion.enabled || LocalDeepPerformanceMode.current) return@composed this
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current
        val density = LocalDensity.current
        val cap = with(density) { 40.dp.toPx() }
        val tick = with(density) { 10.dp.toPx() }
        val stiffness = higSpringStiffness(0.32f, motion.clampedSpeed)
        val offset = remember(listState) { Animatable(0f) }
        val connection = remember(listState, cap, stiffness, haptic) {
            object : NestedScrollConnection {
                var raw = 0f
                var ticked = false
                var observingShortList = false

                fun pull(delta: Float) {
                    if (delta == 0f) return
                    if (raw == 0f) raw = offset.value / 0.55f
                    raw += delta
                    val next = bounceRejectOffset(raw, listState.layoutInfo.viewportSize.height.toFloat(), cap)
                    if (!ticked && abs(next) >= tick) {
                        ticked = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    scope.launch(start = CoroutineStart.UNDISPATCHED) { offset.snapTo(next) }
                }

                fun release(velocity: Float) {
                    if (raw == 0f && velocity == 0f && offset.value == 0f) return
                    raw = 0f
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        offset.animateTo(
                            0f, spring(0.56f, stiffness),
                            initialVelocity = (velocity * 0.55f).coerceIn(-cap * 14, cap * 14),
                        )
                    }
                }

                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (observingShortList || source != NestedScrollSource.UserInput || raw * available.y >= 0f) return Offset.Zero
                    // Unwind the pull before letting the list move back into its normal range.
                    val used = available.y.coerceIn(-abs(raw), abs(raw))
                    pull(used)
                    return Offset(0f, used)
                }

                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
                    if (!observingShortList) pull(available.y)
                    return Offset(0f, available.y)
                }

                override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                    if (!observingShortList && available.y != 0f) release(available.y)
                    return Velocity(0f, available.y)
                }
            }
        }
        nestedScroll(connection)
            .pointerInput(connection) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    connection.ticked = false
                    connection.observingShortList = !listState.canScrollForward && !listState.canScrollBackward
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var vertical = false
                    var velocity = 0f
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (event.changes.size > 1) break
                            tracker.addPosition(change.uptimeMillis, change.position)
                            if (!change.pressed) {
                                if (vertical) change.consume()
                                velocity = tracker.calculateVelocity().y
                                break
                            }
                            if (!connection.observingShortList) continue
                            val delta = change.position - down.position
                            if (!vertical) {
                                if (abs(delta.x) > viewConfiguration.touchSlop && abs(delta.x) > abs(delta.y)) break
                                if (abs(delta.y) <= viewConfiguration.touchSlop) continue
                                vertical = true
                            }
                            change.consume()
                            connection.pull(change.position.y - change.previousPosition.y)
                        }
                    } finally {
                        if (connection.raw != 0f) connection.release(velocity)
                        connection.observingShortList = false
                    }
                }
            }
            .graphicsLayer { translationY = offset.value.coerceIn(-cap, cap) }
    }
}
