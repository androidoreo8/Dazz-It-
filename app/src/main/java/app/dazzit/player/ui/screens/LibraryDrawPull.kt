package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.runVisualizerFrames
import app.dazzit.player.ui.components.systemMotionOff
import app.dazzit.player.ui.components.visualizerVisible
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.projectMomentumPx
import app.dazzit.player.ui.theme.rubberBandPx
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun LibraryDrawPull(
    pulling: Boolean,
    skip: Boolean,
    track: LibraryTrack?,
    tint: Color,
    onClick: () -> Unit,
    onShown: () -> Unit,
    modifier: Modifier,
) {
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current && !systemMotionOff()
    val visible = visualizerVisible()
    val haptic = LocalHapticFeedback.current
    val sound = LocalInterfaceSound.current
    val shown = !pulling && track != null
    val spin = remember(pulling) { Animatable(0f) }
    var interrupted by remember(pulling) { mutableStateOf(false) }
    val ready by rememberUpdatedState(track != null)
    if (pulling) LaunchedEffect(skip, animate, visible) {
        if (!visible) {
            interrupted = true // Resume at the result, without replaying ticks.
            return@LaunchedEffect
        }
        suspend fun step(target: Float, millis: Int) {
            spin.animateTo(target, tween(millis, easing = LinearEasing))
            if (target < 1f) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        val playSpin = animate && !skip && !interrupted
        if (playSpin) {
            step(0.30f, 450)
            step(0.55f, 375)
        }
        // Skipping only bypasses the animation. Never draw a second song or guess its colour.
        snapshotFlow { ready }.first { it }
        if (playSpin) {
            step(0.75f, 300)
            step(0.90f, 225)
            step(1f, 150)
        }
        onShown()
        sound(InterfaceSound.CONFIRM)
    }

    BoxWithConstraints(modifier.zIndex(1f), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight, 440.dp) * 0.82f
        val flip = remember(shown) { Animatable(0f) }
        val burst = remember(shown) { Animatable(if (animate) 0f else 1f) }
        val spring = higSmoothSpring<Float>()
        if (shown) LaunchedEffect(animate) {
            if (animate) launch { burst.animateTo(1f, tween(520, easing = LinearEasing)) }
            flip.animateTo(1f, if (animate) spring else tween(120))
        }
        if (animate && visible && (pulling || shown)) {
            DrawLights(tint, shown) { if (shown) burst.value else spin.value }
        }
        if (!shown) {
            PullRecord(side, pulling, animate, visible, spin = { spin.value }, onClick = onClick)
        }
        // Warm the real artwork during the spin without exposing the result early.
        if (track != null) {
            CompositionLocalProvider(LocalDazzitMotion provides LocalDazzitMotion.current.copy(enabled = false)) {
                StitchTrackArtwork(
                    uri = track.uri, coverUrl = track.coverUrl, contentDescription = null,
                    modifier = Modifier.size(side).graphicsLayer {
                        val p = flip.value
                        alpha = if (shown) p.coerceIn(0f, 1f) else 0f
                        if (animate) {
                            cameraDistance = 16f * density
                            rotationY = -88f * (1f - p)
                            scaleX = 0.72f + 0.28f * p
                            scaleY = scaleX
                        }
                    }.clip(ContinuousRoundedShape(HigRadius.group)),
                )
            }
        }
    }
}

@Composable
private fun PullRecord(
    side: Dp,
    pulling: Boolean,
    animate: Boolean,
    visible: Boolean,
    spin: () -> Float,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val spring = higSmoothSpring<Float>()
    var angle by remember { mutableFloatStateOf(0f) }
    if (animate && visible && !pulling) LaunchedEffect(Unit) {
        var last = 0L
        runVisualizerFrames { now ->
            if (last != 0L) angle = (angle + (now - last) * 18e-9f) % 360f
            last = now
        }
    }
    val drop = with(LocalDensity.current) { 56.dp.toPx() }
    val y = remember(animate) { Animatable(if (animate && !pulling) -drop else 0f) }
    var finger by remember { mutableFloatStateOf(Float.NaN) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(y) { y.animateTo(0f, spring) }
    val drag = if (pulling) Modifier else Modifier.pointerInput(y, spring, haptic) {
        val limit = minOf(140.dp.toPx(), size.height * 0.75f)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val start = y.value
            val top = minOf(start, 0f)
            val bottom = maxOf(start, limit)
            finger = start
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var crossed = false
            var dragging = false
            var velocity = 0f
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    val delta = change.position - down.position
                    if (!dragging && delta.getDistance() > viewConfiguration.touchSlop) dragging = true
                    if (dragging) change.consume() // Leave taps and OK to clickable.
                    val raw = start + delta.y
                    finger = when {
                        raw > bottom -> bottom + rubberBandPx(raw - bottom, limit)
                        raw < top -> top + rubberBandPx(raw - top, limit)
                        else -> raw
                    }
                    if (!crossed && raw >= limit) {
                        crossed = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    if (!change.pressed) {
                        velocity = tracker.calculateVelocity().y
                        if (dragging && (raw >= limit ||
                                (delta.y > kotlin.math.abs(delta.x) && raw + projectMomentumPx(velocity) >= limit))) {
                            onClick()
                        }
                        break
                    }
                }
            } finally {
                val release = finger
                finger = Float.NaN
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    y.snapTo(release)
                    y.animateTo(0f, spring, initialVelocity = velocity)
                }
            }
        }
    }
    val label = if (pulling) "Skip reveal animation" else "Pull a song"
    Box(
        Modifier.fillMaxSize().then(drag).testTag("dazz_draw_reveal")
            .semantics { contentDescription = label }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        DrawVinyl(Modifier.size(side).graphicsLayer {
            translationY = if (finger.isNaN()) y.value else finger
            val p = if (animate) spin() else 0f
            rotationZ = angle + 1440f * p * p
            scaleX = 1f - 0.18f * p * p
            scaleY = scaleX
        })
    }
}

@Composable
private fun DrawVinyl(modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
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

@Composable
private fun DrawLights(tint: Color, shown: Boolean, progress: () -> Float) {
    val ring = remember { Stroke(3f) }
    val flash = remember { Brush.radialGradient(listOf(Color.White, Color.Transparent)) }
    val glow = remember(tint) { Brush.radialGradient(listOf(tint, Color.Transparent)) }
    // Fixed angular distribution and stagger, no random generation or paths in the frame loop.
    val dx = remember { FloatArray(48) { cos(it * 2.4f) } }
    val dy = remember { FloatArray(48) { sin(it * 2.4f) } }
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val p = progress()
        if (shown && p >= 1f) return@Canvas
        val r = minOf(size.minDimension, 440.dp.toPx()) * 0.41f
        val light = if (shown) tint else lerp(Color.White, tint, ((p - 0.55f) * 5f).coerceIn(0f, 1f))
        if (shown) {
            drawCircle(glow, r * 2f, alpha = 1f - p)
            drawCircle(light, r * (0.7f + 1.3f * p), alpha = 1f - p, style = ring)
            drawRect(flash, alpha = 0.42f * (1f - 4f * p).coerceAtLeast(0f))
        }
        for (i in dx.indices) {
            val direction = Offset(dx[i], dy[i])
            if (!shown && i % 3 == 0) {
                val end = center + direction * r * (1f + p * (0.5f + i % 5 * 0.14f))
                drawLine(light, center, end, r * 0.10f, alpha = 0.06f * p)
                drawLine(light, center, end, r * 0.04f, alpha = 0.10f * p)
            }
            val phase = (p * 1.7f + i * 0.617f) % 1f
            val distance = if (shown) 0.8f + p * (0.8f + i % 7 * 0.13f) else 2f - phase * 1.2f
            val opacity = if (shown) 1f - p else p * 4f * phase * (1f - phase)
            drawCircle(light, r * (0.009f + i % 4 * 0.004f), center + direction * r * distance, alpha = opacity)
        }
    }
}
