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
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.projectMomentumPx
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.launch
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
    val f = collapseFraction.coerceIn(0f, 1f)
    val (largeAlpha, inlineAlpha) = higTitleAlphas(f)
    val activeHaze = hazeState ?: LocalHigHazeState.current
    val deepPerf = LocalDeepPerformanceMode.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val weakChip = androidx.compose.runtime.remember(ctx) {
        app.dazzit.player.core.LowEndChipsetProfile.detect(ctx).disableHeavyBlur
    }

    val containerModifier = if (f > 0.05f) {
        if (activeHaze != null && !deepPerf && !weakChip) {
            Modifier.hazeEffect(
                state = activeHaze,
                style = HigMaterial.Thin.toHazeStyle(colors.isDark),
            )
        } else {
            val baseTint = HigMaterial.Thin.tintColor(colors.isDark)
            Modifier.background(
                color = baseTint.copy(alpha = baseTint.alpha * f),
                shape = RectangleShape,
            )
        }
    } else {
        Modifier
    }

    Column(modifier = modifier.fillMaxWidth().then(containerModifier)) {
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
            color = colors.separator.copy(alpha = colors.separator.alpha * f),
        )
    }
}

/**
 * Authentic iOS 32dp segmented control with sliding spring thumb.
 */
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
    val scope = rememberCoroutineScope()
    val safeIndex = selectedIndex.coerceIn(0, options.lastIndex)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val latestIndex by rememberUpdatedState(safeIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val trackShape = remember { ContinuousRoundedShape(9.dp) }
    val thumbShape = remember { ContinuousRoundedShape(7.dp) }
    val thumbColor = if (colors.isDark) Color(0xFF636366) else Color.White

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(trackShape)
            .background(color = colors.fill, shape = trackShape)
            .padding(2.dp),
    ) {
        val segmentWidth = maxWidth / options.size
        val segmentWidthPx = with(density) { segmentWidth.toPx() }.coerceAtLeast(1f)
        val maxOffsetPx = segmentWidthPx * options.lastIndex
        val thumbOffsetX = remember { Animatable(safeIndex * segmentWidthPx) }
        var lastScrubIndex by remember { mutableIntStateOf(safeIndex) }

        LaunchedEffect(safeIndex, segmentWidthPx, motion) {
            lastScrubIndex = safeIndex
            val targetPx = safeIndex * segmentWidthPx
            if (motion.enabled) {
                thumbOffsetX.animateTo(targetPx, motion.smoothSpringSpec())
            } else {
                thumbOffsetX.snapTo(targetPx)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(options.size, segmentWidthPx, motion, direction) {
                    val tracker = VelocityTracker()
                    var dragPx = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            tracker.resetTracking()
                            dragPx = thumbOffsetX.value
                            lastScrubIndex = (thumbOffsetX.value / segmentWidthPx).roundToInt().coerceIn(0, options.lastIndex)
                            scope.launch { thumbOffsetX.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            dragPx += dragAmount * direction
                            val nextPx = dragPx.coerceIn(0f, maxOffsetPx)
                            scope.launch { thumbOffsetX.snapTo(nextPx) }
                            val hoverIdx = (nextPx / segmentWidthPx).roundToInt().coerceIn(0, options.lastIndex)
                            if (hoverIdx != lastScrubIndex) {
                                lastScrubIndex = hoverIdx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = {
                            val vx = tracker.calculateVelocity().x * direction
                            val projected = dragPx.coerceIn(0f, maxOffsetPx) + projectMomentumPx(vx, decelerationRate = 0.992f)
                            val targetIdx = (projected / segmentWidthPx).roundToInt().coerceIn(0, options.lastIndex)
                            if (targetIdx != latestIndex) {
                                latestOnSelect(targetIdx)
                            }
                            scope.launch {
                                if (motion.enabled) {
                                    thumbOffsetX.animateTo(
                                        targetValue = targetIdx * segmentWidthPx,
                                        animationSpec = motion.momentumSpringSpec(),
                                        initialVelocity = vx,
                                    )
                                } else {
                                    thumbOffsetX.snapTo(targetIdx * segmentWidthPx)
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                thumbOffsetX.animateTo(latestIndex * segmentWidthPx, motion.smoothSpringSpec())
                            }
                        },
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer { translationX = direction * thumbOffsetX.value }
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
