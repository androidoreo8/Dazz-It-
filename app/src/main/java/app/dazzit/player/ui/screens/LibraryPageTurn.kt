package app.dazzit.player.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.systemMotionOff
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.rubberBandPx
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.flow.drop

// A jump across the library only riffles through the last few.
private const val FAR = 4f

/** The gesture stages have no list scroll actions for a screen reader to invoke. */
internal fun Modifier.pageActions(index: Int, count: Int, select: (Int) -> Unit): Modifier = semantics {
    customActions = listOfNotNull(
        if (index > 0) CustomAccessibilityAction("Previous item") { select(index - 1); true } else null,
        if (index + 1 < count) CustomAccessibilityAction("Next item") { select(index + 1); true } else null,
    )
}

/** One finite position that follows the finger and then springs on. Shared by Card Deck and Book. */
@Stable
internal class PageTurn(index: Int) {
    var position by mutableFloatStateOf(index.toFloat())
    var dragging by mutableStateOf(false)
    var release by mutableIntStateOf(0)
    var velocity = 0f
    var start = index
    var travel = 0f
    var raw = index.toFloat()
}

/** A clear pull always turns one, even when it stops short of halfway. */
internal fun pageRelease(
    start: Int, position: Float, velocity: Float, travel: Float, step: Float, mode: LibraryScrollMode, count: Int,
): Int {
    val slot = computeReleaseSlot(start, position, velocity, travel, step, mode)
    val pulled = slot == start && abs(travel) > step * .2f && velocity * travel >= 0f
    return (if (pulled) start - sign(travel).toInt() else slot).coerceIn(0, (count - 1).coerceAtLeast(0))
}

/** [bounce] lets the landing overshoot a little. Without it the position never passes its target. */
@Composable
internal fun rememberPageTurn(count: Int, activeIndex: Int, bounce: Boolean, onPosition: ((Float) -> Unit)?): PageTurn {
    val motion = LocalDazzitMotion.current
    val animated = motion.enabled && !LocalDeepPerformanceMode.current && !systemMotionOff()
    val turn = remember(count) { PageTurn(activeIndex) }
    val report by rememberUpdatedState(onPosition)
    val tick by rememberUpdatedState(LocalUiSoundTick.current)
    LaunchedEffect(turn) {
        val last = (count - 1).coerceAtLeast(0).toFloat()
        snapshotFlow { turn.position.coerceIn(0f, last) }.collect { report?.invoke(it) }
    }
    LaunchedEffect(turn) {
        snapshotFlow { turn.position.roundToInt() }.drop(1).collect { if (it in 0 until count) tick() }
    }
    LaunchedEffect(turn, activeIndex, turn.dragging, turn.release, animated) {
        if (turn.dragging) return@LaunchedEffect
        val target = activeIndex.toFloat()
        val speed = turn.velocity
        turn.velocity = 0f
        if (animated && turn.position != target) {
            val way = sign(target - turn.position)
            if (abs(target - turn.position) > FAR) turn.position = target - way * FAR
            animate(
                initialValue = turn.position,
                targetValue = target,
                initialVelocity = speed,
                animationSpec = motion.momentumSpringSpec(if (bounce) .8f else 1f, if (bounce) .42f else .5f),
            ) { value, _ -> turn.position = if (!bounce && (value - target) * way > 0f) target else value }
        }
        turn.position = target
    }
    return turn
}

/** [step] is how far the finger travels for one turn, in pixels. [gain] only scales how far a throw carries. */
@Composable
internal fun Modifier.pageTurn(
    turn: PageTurn, step: Float, count: Int, mode: LibraryScrollMode, gain: Float, onSelect: (Int) -> Unit,
): Modifier {
    val last = (count - 1).coerceAtLeast(0).toFloat()
    val drag = rememberDraggableState { delta ->
        turn.travel += delta
        turn.raw -= delta / step
        if (mode == LibraryScrollMode.ONE_STEP) turn.raw = turn.raw.coerceIn(turn.start - 1f, turn.start + 1f)
        val raw = turn.raw
        turn.position = when {
            raw < 0f -> -rubberBandPx(-raw * step, step) / step
            raw > last -> last + rubberBandPx((raw - last) * step, step) / step
            else -> raw
        }
    }
    return draggable(
        state = drag,
        orientation = Orientation.Horizontal,
        enabled = count > 0,
        onDragStarted = {
            turn.dragging = true
            turn.start = turn.position.roundToInt()
            turn.travel = 0f
            turn.raw = turn.position
        },
        onDragStopped = { speed ->
            val thrown = speed * gain
            turn.velocity = (-thrown / step).coerceIn(-14f, 14f)
            val target = pageRelease(turn.start, turn.position, thrown, turn.travel, step, mode, count)
            turn.dragging = false
            turn.release++
            onSelect(target)
        },
    )
}
