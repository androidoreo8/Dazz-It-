package app.dazzit.player.ui.hig

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.projectMomentumPx
import dev.chrisbanes.haze.HazeState
import app.dazzit.player.ui.theme.rubberBandPx
import kotlin.math.roundToInt

/**
 * Pure alpha calculation for large-to-inline title crossfade:
 * returns (largeTitleAlpha, inlineTitleAlpha).
 */
internal fun higTitleAlphas(collapseFraction: Float): Pair<Float, Float> {
    val f = collapseFraction.coerceIn(0f, 1f)
    return (1f - f) to f
}

/**
 * Collapsing iOS-style navigation bar: large left-aligned title fades down into a
 * centered inline headline with a Thin material backdrop and hairline bottom divider.
 */
@Composable
fun HigLargeTitleBar(
    title: String,
    collapseFraction: Float,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    hazeState: HazeState? = null,
) {
    val colors = rememberHigColors()
    val f = if (LocalDazzitAdaptive.current.isShortWindow) 1f else collapseFraction.coerceIn(0f, 1f)
    val (largeAlpha, inlineAlpha) = higTitleAlphas(f)
    val activeHaze = hazeState ?: LocalHigHazeState.current
    val showBackdrop = f > 0.001f
    Box(modifier.fillMaxWidth()) {
        // Keep the material / Haze modifier structure stable across scroll frames
        // and fade purely on the compositor via graphicsLayer alpha (no per-frame blur thrash).
        if (showBackdrop) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = f }
                    .higMaterial(HigMaterial.Thin, RectangleShape, activeHaze, blurProgress = 1f),
            )
        }
        Column(Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(HigSpacing.minTouch)
                    .padding(horizontal = HigSpacing.x1),
            ) {
                if (leading != null) {
                    Box(modifier = Modifier.align(Alignment.CenterStart)) {
                        leading()
                    }
                }
                Text(
                    text = title,
                    style = HigType.headline,
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .graphicsLayer { alpha = inlineAlpha },
                )
                if (trailing != null) {
                    Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                        trailing()
                    }
                }
            }
            if (largeAlpha > 0.01f) {
                Text(
                    text = title,
                    style = HigType.largeTitle,
                    color = colors.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = HigSpacing.x2)
                        .padding(bottom = HigSpacing.x1 * largeAlpha)
                        .graphicsLayer {
                            alpha = largeAlpha
                            val scale = 0.92f + 0.08f * largeAlpha
                            scaleX = scale
                            scaleY = scale
                        },
                )
            }
            HorizontalDivider(
                thickness = higHairline(),
                color = colors.separator,
                modifier = Modifier.graphicsLayer { alpha = f },
            )
        }
    }
}

// Pointer samples update only the graphics layer. One spring owns the release and any retargets.
private class SegmentDrag {
    var position by mutableFloatStateOf(Float.NaN)
    var generation by mutableIntStateOf(0)
    var velocity = 0f
    var active = false

    fun release(speed: Float) {
        velocity = speed
        active = false
        generation++
    }
}

/** A segmented picker with direct thumb tracking and velocity-aware settling. */
@Composable
fun HigSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (options.isEmpty()) return
    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val latestIndex by rememberUpdatedState(safeIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val trackShape = remember { ContinuousRoundedShape(HigRadius.control) }
    val thumbShape = remember { ContinuousRoundedShape(HigRadius.control - 2.dp) }
    val thumbColor = if (colors.isDark) Color(0xFF636366) else Color.White

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(HigSpacing.minTouch)
            .clip(trackShape)
            .background(color = colors.fill, shape = trackShape)
            .padding(2.dp),
    ) {
        val segmentWidth = maxWidth / options.size
        val segmentWidthPx = with(density) { segmentWidth.toPx() }.coerceAtLeast(1f)
        val maxOffsetPx = segmentWidthPx * options.lastIndex
        val drag = remember(options.size, segmentWidthPx, direction, motion, animate) { SegmentDrag() }
        val thumb = remember(drag) { Animatable(safeIndex * segmentWidthPx) }

        LaunchedEffect(safeIndex, drag.generation, drag) {
            if (drag.active) return@LaunchedEffect
            val target = safeIndex * segmentWidthPx
            val fromGesture = drag.position.isFinite()
            if (fromGesture) {
                thumb.snapTo(drag.position)
                drag.position = Float.NaN
            }
            when {
                !animate -> thumb.snapTo(target)
                fromGesture -> thumb.animateTo(target, motion.momentumSpringSpec(), initialVelocity = drag.velocity)
                else -> thumb.animateTo(target, motion.smoothSpringSpec())
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(drag) {
                    val tracker = VelocityTracker()
                    var lastIndex = latestIndex
                    var raw = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            raw = drag.position.takeIf { it.isFinite() } ?: thumb.value
                            drag.position = raw
                            drag.active = true
                            drag.generation++
                            lastIndex = (raw / segmentWidthPx).roundToInt().coerceIn(0, options.lastIndex)
                        },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            raw += delta * direction
                            val bounded = raw.coerceIn(0f, maxOffsetPx)
                            drag.position = if (animate) {
                                bounded + rubberBandPx(raw - bounded, segmentWidthPx * 0.15f)
                            } else bounded
                            val index = (bounded / segmentWidthPx).roundToInt().coerceIn(0, options.lastIndex)
                            if (index != lastIndex) {
                                lastIndex = index
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = {
                            val speed = tracker.calculateVelocity().x * direction
                            val projected = raw.coerceIn(0f, maxOffsetPx) +
                                projectMomentumPx(speed).coerceIn(-segmentWidthPx, segmentWidthPx)
                            val target = (projected / segmentWidthPx).roundToInt().coerceIn(0, options.lastIndex)
                            drag.release(speed.coerceIn(-segmentWidthPx * 12f, segmentWidthPx * 12f))
                            if (target != latestIndex) {
                                if (target != lastIndex) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                latestOnSelect(target)
                            }
                        },
                        onDragCancel = { drag.release(0f) },
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        val x = drag.position.takeIf { it.isFinite() } ?: thumb.value
                        translationX = direction * x
                    }
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .shadow(elevation = 1.dp, shape = thumbShape, clip = false)
                    .background(color = thumbColor, shape = thumbShape),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Start,
            ) {
                options.forEachIndexed { index, label ->
                    val isSelected = index == safeIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(thumbShape)
                            .semantics { selected = isSelected }
                            .higPressable(
                                role = Role.Tab,
                                onClick = {
                                    if (!isSelected) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onSelect(index)
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = HigType.subheadline.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = colors.label,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}
