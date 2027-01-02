package app.dazzit.player.ui.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.dap.Action
import app.dazzit.player.dap.SliderAdjustment
import app.dazzit.player.dap.dapTarget
import app.dazzit.player.dap.usingDapKeys
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** How much wider than the screen the centred wave is. */
internal const val CENTERED_SEEK_SPAN = 1.1f

/** Where the finger is on a seek bar. The bar and its time follow this instead of the audio engine. */
@Stable
internal class SeekScrub {
    var target by mutableStateOf<Float?>(null)
    var held by mutableStateOf(false)
    fun shown(progress: Float): Float = target ?: progress
}

/** After you let go, the chosen spot stays put until playback reaches it, so the bar never jumps back. */
@Composable
internal fun rememberSeekScrub(progress: Float, durationMs: Long): SeekScrub {
    val scrub = remember(durationMs) { SeekScrub() }
    val live by rememberUpdatedState(progress)
    LaunchedEffect(scrub) {
        snapshotFlow { if (scrub.held) null else scrub.target }.collectLatest { chosen ->
            if (chosen == null) return@collectLatest
            withTimeoutOrNull(1_500L) {
                snapshotFlow { live }.first { abs(it - chosen) * durationMs < 1_500f }
            }
            scrub.target = null
        }
    }
    return scrub
}

internal enum class SeekAxis { UNDECIDED, SEEK, VOLUME }

/** A seek bar is for seeking. Only a clearly vertical move counts as volume. */
internal fun seekAxis(dx: Float, dy: Float, slop: Float, volumeSlop: Float, volumeAllowed: Boolean): SeekAxis {
    val x = abs(dx)
    val y = abs(dy)
    return when {
        volumeAllowed && y >= volumeSlop && y > 2f * x -> SeekAxis.VOLUME
        x >= slop && (!volumeAllowed || 2f * x >= y) -> SeekAxis.SEEK
        else -> SeekAxis.UNDECIDED
    }
}

/**
 * Where a drag from [downX] to [x] lands. Grabbing the thumb keeps your grip on it, touching elsewhere brings
 * the thumb to your finger, and the centred wave slides with your finger.
 */
internal fun seekDragTarget(
    start: Float, downX: Float, x: Float, width: Float, inset: Float, centered: Boolean, gripped: Boolean,
): Float {
    val span = (width - 2f * inset).coerceAtLeast(1f)
    return when {
        centered -> start - (x - downX) / (width * CENTERED_SEEK_SPAN).coerceAtLeast(1f)
        gripped -> start + (x - downX) / span
        else -> (x - inset) / span
    }.coerceIn(0f, 1f)
}

internal fun seekTapTarget(start: Float, x: Float, width: Float, inset: Float, centered: Boolean): Float =
    if (centered) (start + (x - width / 2f) / (width * CENTERED_SEEK_SPAN).coerceAtLeast(1f)).coerceIn(0f, 1f)
    else ((x - inset) / (width - 2f * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)

/** Grows only the area that accepts touches. Follow with the same vertical padding to keep the bar in place. */
internal fun Modifier.tallTouch(extra: Dp): Modifier = layout { measurable, constraints ->
    val pad = extra.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = pad * 2))
    layout(placeable.width, (placeable.height - pad * 2).coerceAtLeast(0)) { placeable.place(0, -pad) }
}

/**
 * One seeking gesture for every seek bar. The song moves once, when you let go; until then only the bar and
 * the time follow your finger, so nothing stutters or fights the drag.
 */
@Composable
internal fun Modifier.seekGesture(
    scrub: SeekScrub,
    progress: Float,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    centered: Boolean = false,
    inset: Dp = 0.dp,
    volume: Float = 0f,
    onVolumeChange: ((Float) -> Unit)? = null,
    onVolumeHud: (Boolean) -> Unit = {},
    onStep: ((targetMs: Long, deltaX: Float) -> Unit)? = null,
    onStepEnd: (() -> Unit)? = null,
): Modifier {
    val haptic = LocalHapticFeedback.current
    val live by rememberUpdatedState(progress)
    val duration by rememberUpdatedState(durationMs)
    val level by rememberUpdatedState(volume)
    val seek by rememberUpdatedState(onSeekTo)
    val changeVolume by rememberUpdatedState(onVolumeChange)
    val volumeHud by rememberUpdatedState(onVolumeHud)
    val step by rememberUpdatedState(onStep)
    val stepEnd by rememberUpdatedState(onStepEnd)

    // Center picks up the bar, the wheel moves it, Center confirms and Reverse cancels.
    val dial = remember(scrub) { SliderAdjustment() }
    val finishDial = {
        scrub.held = false
        scrub.target?.let { seek((it * duration).toLong()) }
        Unit
    }
    val locked = LocalTransportLocked.current
    val wheel = usingDapKeys() && !locked
    val cancelDial = {
        scrub.target = null
        scrub.held = false
    }
    if (!wheel && dial.active) LaunchedEffect(dial) { dial.handle(Action.BACK, {}, finishDial, cancelDial) }
    val keys = if (!wheel) Modifier else Modifier
        .dapTarget { action ->
            val handled = duration > 0L && dial.handle(action, { direction ->
                val stride = maxOf(5_000f / duration, 0.02f)
                scrub.target = (scrub.shown(live) + direction * stride).coerceIn(0f, 1f)
            }, finishDial, cancelDial)
            scrub.held = dial.active
            handled
        }
        .onFocusChanged { if (!it.isFocused && dial.active) dial.handle(Action.BACK, {}, finishDial, cancelDial) }
        .focusable()

    return this
        .then(keys)
        .roomTransport(locked)
        .semantics {
            contentDescription = "Seek bar"
            setProgress { wanted ->
                if (locked || duration <= 0L) return@setProgress false
                scrub.target = wanted.coerceIn(0f, 1f)
                seek((wanted.coerceIn(0f, 1f) * duration).toLong())
                true
            }
        }
        .progressSemantics(scrub.shown(progress).coerceIn(0f, 1f))
        .pointerInput(scrub, centered, locked) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val width = size.width.toFloat()
                if (width <= 0f || duration <= 0L) return@awaitEachGesture
                down.consume()
                val insetPx = inset.toPx()
                val start = scrub.shown(live).coerceIn(0f, 1f)
                val thumb = insetPx + start * (width - 2f * insetPx)
                val gripped = !centered && abs(down.position.x - thumb) <= 28.dp.toPx()
                val slop = 3.dp.toPx()
                val volumeSlop = 10.dp.toPx()
                var axis = SeekAxis.UNDECIDED
                var last = down.position
                var heardVolume = level
                var committed = false
                scrub.held = !locked && (gripped || centered)
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        val position = change.position
                        if (!change.pressed) {
                            change.consume()
                            if (!locked && axis == SeekAxis.UNDECIDED &&
                                change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis
                            ) {
                                val target = seekTapTarget(start, down.position.x, width, insetPx, centered)
                                scrub.target = target
                                step?.invoke((target * duration).toLong(), 0f)
                                stepEnd?.invoke()
                            }
                            scrub.target?.takeIf { !locked && axis != SeekAxis.VOLUME }?.let {
                                committed = true
                                seek((it * duration).toLong())
                            }
                            break
                        }
                        if (axis == SeekAxis.UNDECIDED) {
                            axis = seekAxis(
                                position.x - down.position.x, position.y - down.position.y,
                                slop, volumeSlop, changeVolume != null,
                            )
                            if (locked && axis == SeekAxis.SEEK) break
                            if (axis == SeekAxis.SEEK) scrub.held = true
                            if (axis == SeekAxis.VOLUME) {
                                scrub.held = false
                                CustomVolumeHudBus.suppressedBySeekbar = true
                                volumeHud(true)
                                last = position
                            }
                        }
                        when (axis) {
                            SeekAxis.SEEK -> {
                                val target = seekDragTarget(
                                    start, down.position.x, position.x, width, insetPx, centered, gripped,
                                )
                                if (target != scrub.target) {
                                    if (target == 0f || target == 1f) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scrub.target = target
                                    val delta = position.x - last.x
                                    step?.invoke((target * duration).toLong(), if (centered) -delta else delta)
                                }
                            }
                            SeekAxis.VOLUME -> {
                                val prefs = AudioUiEnhancementPrefs.state.value
                                val span = (prefs.seekbarVolumeDragDistancePx /
                                    prefs.seekbarVolumeSensitivity.coerceAtLeast(0.25f)).coerceAtLeast(180f)
                                heardVolume = (heardVolume - (position.y - last.y) / span).coerceIn(0f, 1f)
                                changeVolume?.invoke(heardVolume)
                            }
                            SeekAxis.UNDECIDED -> Unit
                        }
                        last = position
                        change.consume()
                    }
                } finally {
                    scrub.held = false
                    if (axis == SeekAxis.VOLUME) {
                        CustomVolumeHudBus.suppressedBySeekbar = false
                        volumeHud(false)
                    }
                    if (axis == SeekAxis.SEEK) stepEnd?.invoke()
                    if (!committed) scrub.target = null
                }
            }
        }
}
