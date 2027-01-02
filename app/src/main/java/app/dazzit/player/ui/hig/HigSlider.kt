package app.dazzit.player.ui.hig

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import app.dazzit.player.dap.Action
import app.dazzit.player.dap.SliderAdjustment
import app.dazzit.player.dap.dapTarget
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.abs
import kotlin.math.roundToInt

private const val THUMB_WIDTH = 34f
private const val THUMB_HEIGHT = 22f
private const val TRACK_HEIGHT = 6f

/** Snaps [raw] into [range], onto one of [steps] evenly spaced inner stops when there are any. */
internal fun higSliderValue(raw: Float, range: ClosedFloatingPointRange<Float>, steps: Int): Float {
    val span = range.endInclusive - range.start
    if (raw.isNaN() || span <= 0f) return range.start
    val clamped = raw.coerceIn(range.start, range.endInclusive)
    if (steps <= 0) return clamped
    val gaps = steps + 1
    val stop = ((clamped - range.start) / span * gaps).roundToInt()
    return (range.start + span * stop / gaps).coerceIn(range.start, range.endInclusive)
}

/** A slider that can be dragged to the screen edge keeps Android's Back gesture off its own bounds. */
internal fun sliderBlocksBackGesture(enabled: Boolean, rotary: Boolean): Boolean = enabled && !rotary

/**
 * iOS-style slider: thin capsule track with a white pill thumb that swells and turns to glass while held.
 * Takes the same arguments as the Material slider. Grabbing the thumb never makes it jump.
 */
@Composable
fun HigSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = rememberHigColors().fill,
    rotary: Boolean = false,
) {
    val haptic = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val currentValue by rememberUpdatedState(value)
    val onChange by rememberUpdatedState(onValueChange)
    val onFinished by rememberUpdatedState(onValueChangeFinished)
    val range by rememberUpdatedState(valueRange)
    val stops by rememberUpdatedState(steps)

    val dial = remember { SliderAdjustment() }
    var dialStart by remember { mutableStateOf(value) }
    var dialValue by remember { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    var adjusting by remember { mutableStateOf(false) }
    fun finishDial() {
        adjusting = false
        onFinished?.invoke()
    }
    if (adjusting && !app.dazzit.player.dap.usingDapKeys()) {
        androidx.compose.runtime.LaunchedEffect(dial) {
            if (dial.active) dial.handle(Action.BACK, {}, ::finishDial)
        }
    }
    var held by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (held || adjusting) 1f else 0f, higSnappySpring(), label = "higSliderPress")
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f

    fun commit(raw: Float) {
        val next = higSliderValue(raw, range, stops)
        if (next == currentValue) return
        val atEnd = next == range.start || next == range.endInclusive
        if (stops > 0 || atEnd) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onChange(next)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(if (rotary) 120.dp else HigSpacing.minTouch)
            // Android honours at most 200 dp per edge, so only a live bar slider asks; the round dial sits clear of it.
            .then(if (sliderBlocksBackGesture(enabled, rotary)) Modifier.systemGestureExclusion() else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .semantics {
                if (!enabled) disabled()
                setProgress { target ->
                    val next = higSliderValue(target, range, stops)
                    if (!enabled || next == currentValue) return@setProgress false
                    onChange(next)
                    onFinished?.invoke()
                    true
                }
            }
            .progressSemantics(value.coerceIn(valueRange), valueRange, steps)
            .onKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionRight -> if (rtl) -1 else 1
                    Key.DirectionLeft -> if (rtl) 1 else -1
                    else -> 0
                }
                if (!enabled || direction == 0) return@onKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    val step = (range.endInclusive - range.start) / if (stops > 0) stops + 1 else 100
                    val scale = if (stops <= 0 && event.nativeKeyEvent.repeatCount > 0) 5f else 1f
                    commit(currentValue + direction * step * scale)
                } else if (event.type == KeyEventType.KeyUp) {
                    onFinished?.invoke()
                }
                true
            }
            .dapTarget { action ->
                if (!dial.active) {
                    dialStart = currentValue
                    dialValue = currentValue
                }
                val handled = enabled && dial.handle(action, { direction ->
                    val step = (range.endInclusive - range.start) / if (stops > 0) stops + 1 else 100
                    val next = higSliderValue(dialValue + direction * step, range, stops)
                    if (next != dialValue) {
                        dialValue = next
                        onChange(next)
                    }
                }, ::finishDial, cancel = {
                    val original = dialStart.coerceIn(range.start, range.endInclusive)
                    if (dialValue != original) onChange(original)
                    dialValue = original
                    finishDial()
                })
                adjusting = dial.active
                handled
            }
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused && dial.active) dial.handle(Action.BACK, {}, ::finishDial)
            }
            .focusable(enabled)
            .pointerInput(enabled, rtl, rotary) {
                if (!enabled) return@pointerInput
                val thumb = THUMB_WIDTH.dp.toPx()
                fun travel() = (size.width - thumb).coerceAtLeast(1f)
                fun valueAt(x: Float): Float {
                    val along = ((x - thumb / 2f) / travel()).coerceIn(0f, 1f)
                    return range.start + (range.endInclusive - range.start) * if (rtl) 1f - along else along
                }
                fun thumbCenter(): Float {
                    val width = range.endInclusive - range.start
                    val along = if (width > 0f) ((currentValue - range.start) / width).coerceIn(0f, 1f) else 0f
                    return thumb / 2f + travel() * if (rtl) 1f - along else along
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val offset = down.position.x - thumbCenter()
                    // A touch on the thumb keeps its grip point; a touch on the track moves the thumb there.
                    val onThumb = rotary || abs(offset) <= thumb * 0.75f
                    val grip = if (onThumb) offset else 0f
                    held = onThumb
                    var moved = false
                    try {
                        val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                            change.consume()
                            moved = true
                            held = true
                            commit(valueAt(change.position.x - grip))
                        }
                        if (drag != null) {
                            horizontalDrag(drag.id) { change ->
                                change.consume()
                                commit(valueAt(change.position.x - grip))
                            }
                        } else if ((!onThumb || rotary) && currentEvent.changes.any { it.id == down.id && !it.pressed && !it.isConsumed }) {
                            moved = true
                            commit(if (rotary) range.start else valueAt(down.position.x))
                        }
                    } finally {
                        held = false
                        if (moved) onFinished?.invoke()
                    }
                }
            },
    ) {
        if (adjusting) drawRoundRect(tint.copy(alpha = 0.22f), cornerRadius = CornerRadius(10.dp.toPx()))
        else if (!rotary && focused && !app.dazzit.player.dap.usingDapKeys()) {
            drawRoundRect(
                tint,
                cornerRadius = CornerRadius(10.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
            )
        }
        if (rotary) {
            val radius = size.minDimension * .44f
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 7.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
            val origin = center - Offset(radius, radius)
            val bounds = Size(radius * 2, radius * 2)
            if (focused) {
                drawCircle(tint, radius * .84f, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
            drawCircle(trackColor, radius * .84f)
            drawArc(trackColor, 135f, 270f, false, origin, bounds, style = stroke)
            drawArc(tint, 135f, 270f * fraction, false, origin, bounds, style = stroke)
            val angle = Math.toRadians(135.0 + 270.0 * fraction)
            val direction = Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat())
            drawCircle(tint, 6.dp.toPx(), center + direction * radius)
        } else drawSlider(if (rtl) 1f - fraction else fraction, rtl, if (animate) press else 0f, tint, trackColor)
    }
}

private fun DrawScope.drawSlider(position: Float, rtl: Boolean, press: Float, tint: Color, trackColor: Color) {
    val thumbWidth = THUMB_WIDTH.dp.toPx()
    val centerX = thumbWidth / 2f + (size.width - thumbWidth).coerceAtLeast(0f) * position
    val trackHeight = TRACK_HEIGHT.dp.toPx()
    val top = center.y - trackHeight / 2f
    val radius = CornerRadius(trackHeight / 2f)
    drawRoundRect(trackColor, Offset(0f, top), Size(size.width, trackHeight), radius)
    val from = if (rtl) centerX else 0f
    val to = if (rtl) size.width else centerX
    if (to > from) drawRoundRect(tint, Offset(from, top), Size(to - from, trackHeight), radius)

    val grow = 1f + 0.28f * press
    val width = thumbWidth * grow
    val height = THUMB_HEIGHT.dp.toPx() * grow
    fun pill(color: Color, inset: Float = 0f, dy: Float = 0f) {
        val h = height - inset * 2f
        drawRoundRect(
            color, Offset(centerX - width / 2f + inset, center.y - height / 2f + inset + dy),
            Size(width - inset * 2f, h), CornerRadius(h / 2f),
        )
    }
    val pixel = 1.dp.toPx()
    // Soft shadow from two faint pills keeps this cheap on slow players; no blur pass.
    pill(Color.Black.copy(alpha = 0.10f), inset = -pixel, dy = pixel * 1.5f)
    pill(Color.Black.copy(alpha = 0.14f), dy = pixel)
    pill(Color.White.copy(alpha = 1f - 0.34f * press))
    if (press > 0.01f) {
        val glint = if (tint.luminance() > 0.7f) Color.Black else tint
        pill(glint.copy(alpha = 0.16f * press), inset = pixel)
    }
}
