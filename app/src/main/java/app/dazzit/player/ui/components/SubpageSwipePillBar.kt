package app.dazzit.player.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.applePressScale
import app.dazzit.player.ui.theme.higSpringStiffness
import app.dazzit.player.ui.theme.projectMomentumPx
import app.dazzit.player.ui.theme.rubberBandPx
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal val subpageRailHeight: Dp
    get() {
        val count = PrimaryNavTab.entries.size
        return HigSpacing.x6 * count + HigSpacing.half * (count - 1) + HigSpacing.half * 2
    }

private val railWidth = HigSpacing.x6 + HigSpacing.x1
internal val subpageRailInset = railWidth + HigSpacing.x1 * 2

// Item and gap round separately in Row/Column. Use those same pixels for dragging and centering.
internal data class SubpageSlots(val extent: Dp, val stride: Float, val viewport: Int)

internal fun Density.subpageSlots(length: Dp, vertical: Boolean, stacked: Boolean): SubpageSlots {
    val gap = subpageGap(vertical, stacked)
    val extent = when {
        vertical -> HigSpacing.x6
        stacked -> (length / PrimaryNavTab.entries.size).coerceAtLeast(HigSpacing.minTouch)
        else -> ((length - gap * 2) / 3.25f - gap).coerceAtLeast(HigSpacing.minTouch)
    }
    return SubpageSlots(
        extent,
        (extent.roundToPx() + gap.roundToPx()).toFloat(),
        length.roundToPx() - gap.roundToPx() * 2,
    )
}

private fun subpageGap(vertical: Boolean, stacked: Boolean) =
    if (stacked && !vertical) 0.dp else HigSpacing.half

// Horizontal content follows the finger. ScrollState and selection both
// accept logical distances, so mirror once here and leave the vertical rail alone.
internal fun subpageDragSign(vertical: Boolean, rtl: Boolean): Float =
    if (vertical || rtl) 1f else -1f

internal fun subpageDragOffset(start: Int, distance: Float, maximum: Int): Int =
    (start + distance).roundToInt().coerceIn(0, maximum)

/** Project the release in logical tab order. A single throw advances at most one page. */
internal fun subpageSnapIndex(
    origin: Int,
    displacementPx: Float,
    velocityPx: Float,
    stridePx: Float,
    count: Int,
): Int {
    if (count <= 0) return 0
    if (stridePx <= 0f) return origin.coerceIn(0, count - 1)
    val projected = (displacementPx + projectMomentumPx(velocityPx)) / stridePx
    return (origin + projected.roundToInt().coerceIn(-1, 1)).coerceIn(0, count - 1)
}

@Composable
internal fun SubpageSwipePillBar(
    count: Int,
    selectedIndex: Int,
    label: (Int) -> String,
    tag: (Int) -> String,
    dockBackdrop: HazeState?,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    usePrimarySlots: Boolean,
    content: @Composable (Int, Color, Boolean) -> Unit,
) {
    val adaptive = LocalDazzitAdaptive.current
    val vertical = adaptive.isLandscape
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val stiffness = higSpringStiffness(0.38f, motion.clampedSpeed)
    val direction = subpageDragSign(vertical, LocalLayoutDirection.current == LayoutDirection.Rtl)
    val haptic = LocalHapticFeedback.current
    val select by rememberUpdatedState(onSelect)
    val current by rememberUpdatedState(selectedIndex)
    // The primary rail's shared pill must never follow a subpage selection.
    val pill = remember(vertical, animate) { NavPillState(selectedIndex) }
    val edge = remember(vertical, animate) { Animatable(0f) }
    var swipeEnd by remember(pill) { mutableStateOf(0) }
    var dragging by remember(pill) { mutableStateOf(false) }
    var dragVelocity by remember(pill) { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val shell = LocalAppUiShell.current
    val aligned = subpageAlignsWithPrimary(vertical, adaptive.useNavigationRail, shell)
    // Only the original Daxx Library strip uses three full tabs. Settings keeps its peek.
    val stacked = usePrimarySlots && aligned && shell == AppUiShell.XROSS_MEDIA_BAR
    val cross = when {
        stacked -> adaptive.navBarMinHeight
        vertical || !adaptive.isCompactVertical -> HigSpacing.x6
        else -> HigSpacing.minTouch
    }
    val gap = subpageGap(vertical, stacked)
    val frame = if (vertical) Modifier.size(railWidth, subpageRailHeight)
        else Modifier.fillMaxWidth().height(cross + gap * 2)

    BoxWithConstraints(modifier.then(frame)) {
        val density = LocalDensity.current
        val (extent, stride, viewport) = with(density) {
            subpageSlots(if (vertical) maxHeight else maxWidth, vertical, stacked)
        }
        val itemPx = with(density) { extent.roundToPx().toFloat() }
        val speed = { if (!animate) 0f else if (dragging) dragVelocity else pill.position.velocity * stride * direction }

        LaunchedEffect(pill, selectedIndex, dragging, swipeEnd, stride, viewport, scroll.maxValue, stiffness) {
            if (dragging || scroll.maxValue == Int.MAX_VALUE) return@LaunchedEffect
            val target = (selectedIndex * stride - (viewport - itemPx) / 2f).roundToInt().coerceIn(0, scroll.maxValue)
            if (!animate) {
                pill.position.snapTo(selectedIndex.toFloat())
                scroll.scrollTo(target)
            } else {
                val initialVelocity = if (dragVelocity != 0f) dragVelocity * direction / stride else pill.position.velocity
                dragVelocity = 0f
                launch { scroll.animateScrollTo(target, spring(0.84f, stiffness)) }
                pill.position.animateTo(
                    selectedIndex.toFloat(), spring(0.62f, stiffness, 0.001f),
                    initialVelocity = initialVelocity,
                )
            }
        }

        val swipe = Modifier.pointerInput(pill, stride, count, direction, stiffness) {
            val limit = HigSpacing.x1.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                val origin = current
                var start = pill.position.value
                var scrollStart = scroll.value
                var distance = 0f
                var released = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed || event.changes.size > 1) break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!change.pressed) {
                            if (dragging) change.consume()
                            released = true
                            break
                        }
                        val delta = change.position - down.position
                        val along = if (vertical) delta.y else delta.x
                        val across = if (vertical) delta.x else delta.y
                        if (!dragging) {
                            if (abs(across) > viewConfiguration.touchSlop && abs(across) > abs(along)) break
                            if (abs(along) <= viewConfiguration.touchSlop) continue
                            start = pill.position.value
                            scrollStart = scroll.value
                            dragging = true
                        }
                        change.consume()
                        distance = along * direction
                        if (!vertical) {
                            val target = subpageDragOffset(scrollStart, distance, scroll.maxValue)
                            scope.launch(start = CoroutineStart.UNDISPATCHED) { scroll.scrollTo(target) }
                        }
                        if (!animate) continue
                        val velocity = tracker.calculateVelocity()
                        dragVelocity = if (vertical) velocity.y else velocity.x
                        val raw = start + distance / stride
                        val bounded = raw.coerceIn(0f, count - 1f)
                        val extra = (raw - bounded) * stride
                        val pull = rubberBandPx(extra, limit)
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            pill.position.snapTo(bounded + pull / stride)
                            edge.snapTo(pull * direction)
                        }
                    }
                } finally {
                    if (dragging) {
                        val v = tracker.calculateVelocity()
                        val release = if (!released) 0f else if (vertical) v.y else v.x
                        val next = if (released) subpageSnapIndex(origin, distance, release * direction, stride, count) else origin
                        dragVelocity = if (animate) release.coerceIn(-stride * 10, stride * 10) else 0f
                        dragging = false
                        if (!vertical) swipeEnd++
                        if (animate && edge.value != 0f) scope.launch {
                            edge.animateTo(0f, spring(0.58f, stiffness), initialVelocity = release.coerceIn(-limit * 8, limit * 8))
                        }
                        if (next != current) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            select(next)
                        }
                    }
                }
            }
        }
        NavigationGlass(
            // Same outer shape as the shell's primary bar: Daxx follows the liquid finish, Obby stays a capsule.
            shape = if (aligned && shell != AppUiShell.OBBY) primaryNavShape() else CircleShape,
            hazeState = dockBackdrop,
            contentAlignment = Alignment.Center,
            coverTinted = true,
            lightVelocity = { if (vertical) Offset(0f, speed()) else Offset(speed(), 0f) },
            modifier = Modifier.then(frame).then(swipe).graphicsLayer {
                val velocity = speed()
                val amount = (abs(velocity) / (stride * 10)).coerceAtMost(1f)
                val anchor = if (velocity < 0f) 1f else 0f
                transformOrigin = if (vertical) TransformOrigin(0.5f, anchor) else TransformOrigin(anchor, 0.5f)
                scaleX = 1f + amount * if (vertical) -0.03f else 0.05f
                scaleY = 1f + amount * if (vertical) 0.05f else -0.03f
                translationX = if (vertical) 0f else edge.value
                translationY = if (vertical) edge.value else 0f
            },
        ) {
            val pillTint = app.dazzit.player.ui.hig.LocalCoverTint.current?.pill
            val mask = remember(vertical) {
                val stops = arrayOf(0f to Color.Transparent, 0.06f to Color.Black, 0.94f to Color.Black, 1f to Color.Transparent)
                if (vertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops)
            }
            // The three full slots need the same uninterrupted outer selection rim as the bar below.
            val fade = if (stacked) Modifier else Modifier
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            val strip = Modifier.padding(gap).then(fade)
                .dapScroll(scroll, horizontal = !vertical)
                .then(if (vertical) Modifier.verticalScroll(scroll, enabled = false) else Modifier.horizontalScroll(scroll, enabled = false))
                .navPill(pill, navSelectionColor(), vertical = vertical, tint = pillTint) { size ->
                    val track = when {
                        stacked -> primaryNavTrack(stride, cross)
                        aligned -> centeredNavPillTrack(stride, itemPx, adaptive.navBarMinHeight)
                        vertical -> NavTrack(stride, size.width, itemPx)
                        else -> NavTrack(stride, itemPx, size.height)
                    }
                    // snapTo has zero velocity. Use the live finger velocity for the same droplet geometry during a grab.
                    if (!dragging || !animate) track else {
                        val rect = navPillBounds(track, size, pill.position.value, dragVelocity / stride, vertical, LayoutDirection.Ltr)
                        NavTrack(0f, rect.width, rect.height, if (vertical) rect.top else rect.left)
                    }
                }
            val items: @Composable () -> Unit = {
                repeat(count) { index ->
                    val active = index == selectedIndex
                    val scale = animateFloatAsState(
                        if (active && animate) 1.08f else 1f,
                        if (animate) spring(0.68f, stiffness) else snap(), label = "subpageScale",
                    )
                    val tint by animateColorAsState(
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        if (animate) spring(0.9f, stiffness) else snap(), label = "subpageTint",
                    )
                    Box(
                        Modifier.size(if (vertical) cross else extent, if (vertical) extent else cross)
                            .then(if (animate) Modifier.applePressScale(0.97f) else Modifier)
                            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                                if (!active) select(index)
                            }
                            .semantics { selected = active; contentDescription = label(index) }
                            .testTag(tag(index)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }) {
                            content(index, tint, active)
                        }
                    }
                }
            }
            if (vertical) Column(strip, verticalArrangement = Arrangement.spacedBy(gap)) { items() }
            else Row(strip, horizontalArrangement = Arrangement.spacedBy(gap)) { items() }
        }
    }
}
