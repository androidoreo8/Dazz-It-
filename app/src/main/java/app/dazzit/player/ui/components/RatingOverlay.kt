package app.dazzit.player.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import app.dazzit.player.dap.Action
import app.dazzit.player.dap.dapFocusBoundary
import app.dazzit.player.dap.dapTarget
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.abs
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class RatingSession(
    val origin: Offset,
    size: IntSize,
    density: Float,
    initial: Float,
    held: Boolean,
    private val tick: (Boolean) -> Unit,
    private val save: (Float) -> Unit,
) {
    val middle = Offset(size.width / 2f, size.height / 2f)
    private val pitch = minOf(size.width / 5.8f, size.height / 3f, 80f * density)
    val strip = StarStrip(middle.x, pitch, pitch * 0.88f)
    val halfHeight = maxOf(32f * density, pitch * 0.66f)
    var touching by mutableStateOf(held)
    var selecting by mutableStateOf(false)
    var closing by mutableStateOf(false)
    var commits by mutableIntStateOf(0)
    var value by mutableFloatStateOf(initial)
    var fill by mutableStateOf(Animatable(initial))

    fun hits(point: Offset) = abs(point.y - middle.y) <= halfHeight &&
        point.x <= strip.center(4) + pitch * 0.6f

    fun move(point: Offset) {
        if (closing || !point.x.isFinite() || !point.y.isFinite() || (!selecting && !hits(point))) return
        selecting = true
        val next = strip.valueAt(point.x)
        val quarter = StarRatingsStore.nearestQuarter(next) ?: return
        if (quarter != StarRatingsStore.nearestQuarter(value)) tick(quarter % 1f == 0f)
        value = next
    }

    fun release() {
        touching = false
        if (!selecting || closing) return
        commit(value)
    }

    fun step(direction: Int) {
        if (!touching) commit((value + direction * 0.25f).coerceIn(0f, 5f))
    }

    fun commit(raw: Float) {
        val target = StarRatingsStore.nearestQuarter(raw) ?: return
        closing = false
        selecting = false
        fill = Animatable(raw)
        value = target
        commits++
        save(target)
    }

    fun dismiss() {
        closing = true
        touching = false
        selecting = false
    }
}

@Composable
internal fun RatingOverlay(window: RatingWindow) {
    val session = window.session ?: return
    key(session) {
        RatingPicker(session) { if (window.session === session) window.session = null }
    }
}

@Composable
private fun RatingPicker(session: RatingSession, finished: () -> Unit) {
    val motion = LocalDazzitMotion.current
    val deep = LocalDeepPerformanceMode.current
    val accessibility = LocalAccessibilityManager.current
    val flights = remember { List(5) { Animatable(0f) } }
    val opacity = remember { Animatable(0f) }
    val flourish = remember { Animatable(1f) }
    val focus = remember { FocusRequester() }
    BackHandler { session.dismiss() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(session.touching, session.commits, session.closing) {
        if (session.touching || session.closing) return@LaunchedEffect
        val idle = if (session.commits == 0) 4_000L else 1_200L
        delay(accessibility?.calculateRecommendedTimeoutMillis(idle, containsIcons = true, containsControls = true) ?: idle)
        if (!session.touching) session.dismiss()
    }
    LaunchedEffect(session.commits, session.selecting, motion) {
        if (session.selecting || session.commits == 0) return@LaunchedEffect
        launch { session.fill.animateTo(session.value, motion.microSpringSpec()) }
        if (session.value == 5f && motion.enabled) {
            flourish.snapTo(0f)
            flourish.animateTo(1f, motion.springSpec(dampingRatio = 1f, baseStiffness = 125f))
        }
    }
    LaunchedEffect(session.closing, motion) {
        val returning = session.closing
        val target = if (returning) 0f else 1f
        coroutineScope {
            launch {
                opacity.animateTo(target, if (motion.enabled) motion.smoothSpringSpec() else tween(100))
            }
            if (motion.enabled) flights.forEachIndexed { i, flight ->
                launch {
                    if (!returning && flight.value == 0f && i > 0) delay(motion.duration(28 * i).toLong())
                    val velocity = if (flight.value == 0f && !returning) 5f * motion.clampedSpeed else flight.velocity
                    flight.animateTo(target, motion.springSpec(dampingRatio = 0.82f, baseStiffness = 250f),
                        initialVelocity = velocity)
                }
            }
        }
        if (returning && session.closing) finished()
    }

    Box(
        Modifier.fillMaxSize().dapFocusBoundary().pointerInput(session) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                if (session.touching) return@awaitEachGesture
                if (!session.hits(down.position)) {
                    session.dismiss()
                    return@awaitEachGesture
                }
                session.closing = false
                session.touching = true
                session.move(down.position)
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        change.consume()
                        session.move(change.position)
                        if (!change.pressed) {
                            session.release()
                            break
                        }
                    }
                } finally {
                    if (session.touching) session.dismiss()
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRating(session, flights, opacity.value, flourish.value, motion.enabled, deep)
        }
        val density = LocalDensity.current
        Box(
            Modifier.width(with(density) { (session.strip.pitch * 5).toDp() })
                .height(with(density) { (session.halfHeight * 2).toDp() })
                .ratingSlider(session.value, session::commit)
                .focusRequester(focus)
                .dapTarget { action ->
                    when (action) {
                        Action.LATER -> session.step(1)
                        Action.EARLIER -> session.step(-1)
                        Action.SELECT, Action.BACK -> session.dismiss()
                        else -> return@dapTarget false
                    }
                    true
                }
                .onKeyEvent {
                    if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (it.key) {
                        Key.DirectionRight, Key.DirectionUp -> session.step(1)
                        Key.DirectionLeft, Key.DirectionDown -> session.step(-1)
                        Key.Enter, Key.DirectionCenter, Key.Escape -> session.dismiss()
                        else -> return@onKeyEvent false
                    }
                    true
                }
                .focusable(),
        )
    }
}
