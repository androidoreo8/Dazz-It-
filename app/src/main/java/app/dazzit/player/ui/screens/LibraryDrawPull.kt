package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.runVisualizerFrames
import app.dazzit.player.ui.components.visualizerVisible
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.theme.projectMomentumPx
import app.dazzit.player.ui.theme.rubberBandPx
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun LibraryDrawPull(
    covers: List<LibraryTrack>,
    ready: Boolean,
    busy: Boolean,
    animate: Boolean,
    onRelease: () -> Unit,
) {
    val deep = LocalDeepPerformanceMode.current
    val visible = visualizerVisible()
    val accent = MaterialTheme.colorScheme.primary
    val spring = higSmoothSpring<Float>()
    val armed by animateFloatAsState(if (ready || busy) 1f else 0f, spring, label = "Sleeve")
    var drift by remember { mutableFloatStateOf(0f) }
    if (animate && visible && !deep) LaunchedEffect(Unit) {
        runVisualizerFrames { drift = sin((it % 8_000_000_000L) * 7.854e-10f) }
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth * .57f, maxHeight * .61f, 340.dp)
        val travel = with(LocalDensity.current) { (side * .46f).toPx().coerceAtLeast(1f) }
        val y = remember(travel) { Animatable(0f) }
        LaunchedEffect(busy) { if (busy) y.animateTo(travel, spring) }
        var finger by remember(ready, travel) { mutableFloatStateOf(Float.NaN) }
        val haptic = LocalHapticFeedback.current
        val sound by rememberUpdatedState(LocalInterfaceSound.current)
        val scope = rememberCoroutineScope()
        val release by rememberUpdatedState(onRelease)
        val gesture = if (!ready) Modifier else Modifier.pointerInput(travel, y, animate) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val start = y.value
                finger = start
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var dragging = false
                var velocity = 0f
                var detent = 0
                var committed = false
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        val delta = change.position - down.position
                        if (!dragging && delta.getDistance() > viewConfiguration.touchSlop) {
                            if (abs(delta.x) > abs(delta.y)) break
                            dragging = true
                        }
                        if (dragging) change.consume()
                        val raw = start + delta.y
                        finger = when {
                            raw > travel -> travel + rubberBandPx(raw - travel, travel)
                            raw < 0 -> rubberBandPx(raw, travel)
                            else -> raw
                        }
                        val step = when {
                            raw >= travel -> 3
                            raw >= travel * .72f -> 2
                            raw >= travel * .32f -> 1
                            else -> 0
                        }
                        if (step > detent && dragging) {
                            detent = step
                            sound(InterfaceSound.DETENT)
                            haptic.performHapticFeedback(if (step == 3) HapticFeedbackType.LongPress
                                else HapticFeedbackType.TextHandleMove)
                        }
                        if (!change.pressed) {
                            velocity = tracker.calculateVelocity().y
                            if (dragging && (raw >= travel || (delta.y > 0 && velocity > 0 &&
                                    raw + projectMomentumPx(velocity) >= travel))) {
                                committed = true
                                release()
                            }
                            break
                        }
                    }
                } finally {
                    val last = finger
                    finger = Float.NaN
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        y.snapTo(last)
                        if (!committed) y.animateTo(0f, spring, initialVelocity = velocity)
                    }
                }
            }
        }.semantics { contentDescription = "Pull down or tap to release" }
            .testTag("dazz_draw_reveal")
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { release() }
        Box(Modifier.fillMaxSize().then(gesture), contentAlignment = Alignment.Center) {
            val artwork = Modifier.size(side)
            val back = if (deep) 2 else 4
            for (i in minOf(covers.lastIndex, back) downTo 1) {
                val sign = if (i % 2 == 0) 1f else -1f
                val depth = if (i > 2) 1f else .56f
                DrawCover(covers[i], artwork.graphicsLayer {
                    val spread = depth * (1f - .54f * armed)
                    rotationZ = sign * (19f + 2f * drift) * spread
                    translationX = sign * size.width * .34f * spread
                    translationY = -size.height * (.06f + .13f * depth + .018f * drift)
                    alpha = .94f - .28f * armed
                    scaleX = .9f
                    scaleY = .9f
                }, 224)
            }
            if (!deep) DrawCharge(accent, artwork) {
                ((if (finger.isNaN()) y.value else finger) / travel).coerceIn(0f, 1.2f)
            }
            DrawVinyl(artwork.graphicsLayer {
                val pull = if (finger.isNaN()) y.value else finger
                translationY = size.height * (.17f - .08f * armed + .02f * drift) + pull
                rotationZ = 11f * drift + 32f * pull / travel
            })
            covers.firstOrNull()?.let { track ->
                DrawCover(track, artwork.graphicsLayer {
                    val pull = if (finger.isNaN()) y.value else finger
                    translationY = -size.height * (.045f + .13f * armed) - .12f * pull
                    rotationZ = (1f - armed) * (drift - 3f)
                    shadowElevation = if (deep) 0f else 9.dp.toPx()
                    shape = sleeveShape
                })
            }
        }
    }
}

internal val sleeveShape = ContinuousRoundedShape(HigRadius.control)

@Composable
internal fun DrawCover(track: LibraryTrack, modifier: Modifier, pixels: Int = 512) {
    StitchTrackArtwork(uri = track.uri, coverUrl = track.coverUrl, contentDescription = null,
        modifier = modifier.clip(sleeveShape), maxDimPx = pixels, fillFrame = true)
}

@Composable
internal fun DrawVinyl(modifier: Modifier, accent: Color = MaterialTheme.colorScheme.primary) {
    val sheen = remember {
        Brush.sweepGradient(
            0f to Color.Transparent, 0.14f to Color(0x36DEE6FF), 0.20f to Color.Transparent,
            0.50f to Color.Transparent, 0.64f to Color(0x36DEE6FF), 0.70f to Color.Transparent,
            1f to Color.Transparent,
        )
    }
    val groove = remember { Stroke(1f) }
    Canvas(modifier) {
        val radius = size.minDimension * 0.5f
        drawCircle(Color(0xFF0C0C10))
        drawCircle(Color(0xFF58585F), radius - 1f, style = groove)
        repeat(32) { i ->
            drawCircle(Color.White, radius * (0.38f + i * 0.018f),
                alpha = if (i % 8 == 0) 0.20f else 0.07f, style = groove)
        }
        drawCircle(sheen, radius * 0.98f)
        drawCircle(accent, radius * 0.34f)
        drawCircle(Color.Black, radius * 0.30f, alpha = 0.24f, style = groove)
        drawLine(Color.Black, center + Offset(-0.12f, -0.17f) * radius,
            center + Offset(0.12f, -0.17f) * radius, radius * 0.035f, alpha = 0.55f)
        drawCircle(Color.Black, radius * 0.04f)
    }
}
