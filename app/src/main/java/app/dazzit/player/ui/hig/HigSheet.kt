package app.dazzit.player.ui.hig

import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import app.dazzit.player.dap.dapControlsEnabled
import app.dazzit.player.dap.dapFocusBoundary
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.dap.usingDapKeys
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.higSpringStiffness
import app.dazzit.player.ui.theme.projectMomentumPx
import app.dazzit.player.ui.theme.rubberBandPx
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Resting positions for [HigSheet]. */
enum class HigSheetDetent { Hidden, Peek, Expanded }

/** State holder for [HigSheet]. Defaults to opening tall sheets at 30% of screen height. */
@Stable
class HigSheetState(
    val initialDetent: HigSheetDetent = HigSheetDetent.Peek,
    val peekFraction: Float = 0.30f,
    val allowPeek: Boolean = true,
) {
    var currentDetent: HigSheetDetent by mutableStateOf(initialDetent)
        internal set
    var targetDetent: HigSheetDetent by mutableStateOf(initialDetent)
        internal set
}

@Composable
fun rememberHigSheetState(
    initialDetent: HigSheetDetent = HigSheetDetent.Peek,
    peekFraction: Float = 0.30f,
    allowPeek: Boolean = true,
): HigSheetState = remember(initialDetent, peekFraction, allowPeek) {
    HigSheetState(
        initialDetent = initialDetent,
        peekFraction = peekFraction.coerceIn(0.15f, 0.85f),
        allowPeek = allowPeek,
    )
}

internal data class HigSheetDetents(
    val maxSafeHeightPx: Float,
    val expandedPx: Float,
    val peekPx: Float,
    val hasDistinctPeek: Boolean,
)

internal fun computeHigSheetDetents(
    windowHeightPx: Float,
    statusTopPx: Float,
    topMarginPx: Float,
    grabberHeightPx: Float,
    bottomInsetPx: Float,
    measuredContentHeightPx: Float,
    peekFraction: Float,
    minPeekContentPx: Float,
    distinctPeekThresholdPx: Float,
    allowPeek: Boolean,
): HigSheetDetents {
    val maxSafeHeightPx = (windowHeightPx - statusTopPx - topMarginPx).coerceAtLeast(1f)
    val clampedContentPx = measuredContentHeightPx.coerceAtLeast(0f)
    val expandedPx = (clampedContentPx + grabberHeightPx + bottomInsetPx).coerceAtMost(maxSafeHeightPx)
    val safeFraction = peekFraction.coerceIn(0.15f, 0.85f)
    val targetPeek = maxOf(windowHeightPx * safeFraction, minOf(expandedPx, minPeekContentPx))
    val peekPx = minOf(expandedPx, targetPeek)
    val hasDistinctPeek = allowPeek && (expandedPx - peekPx) > distinctPeekThresholdPx
    return HigSheetDetents(
        maxSafeHeightPx = maxSafeHeightPx,
        expandedPx = expandedPx,
        peekPx = peekPx,
        hasDistinctPeek = hasDistinctPeek,
    )
}

internal fun resolveHigSheetTargetDetent(
    currentHeightPx: Float,
    velocityYDownPxPerSec: Float,
    detents: HigSheetDetents,
    decelerationRate: Float = 0.998f,
): HigSheetDetent {
    val projectedHeight = currentHeightPx + projectMomentumPx(-velocityYDownPxPerSec, decelerationRate)
    val dismissThreshold = detents.peekPx * 0.5f
    if (projectedHeight <= dismissThreshold) return HigSheetDetent.Hidden
    if (!detents.hasDistinctPeek) return HigSheetDetent.Expanded
    val midPeekExpanded = (detents.peekPx + detents.expandedPx) * 0.5f
    return if (projectedHeight >= midPeekExpanded) HigSheetDetent.Expanded else HigSheetDetent.Peek
}

private class SheetGestureState {
    var settleJob: Job? = null
    var rawOvershootUp: Float = 0f
    var dismissing: Boolean = false
}

/**
 * Apple HIG bottom sheet using an edge-to-edge Dialog, interruptible spring physics,
 * continuous top corners, and 30% peek detent for tall content while fitting short content tightly.
 */
@Composable
fun HigSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    state: HigSheetState = rememberHigSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    if (blockedByLock(onDismissRequest)) return
    val colors = rememberHigColors()
    val policy = rememberHigSurfacePolicy()
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val density = LocalDensity.current
    val wheel = usingDapKeys()
    val glassBackdrop = popupGlassActive()
    val scrimColor = when {
        glassBackdrop -> Color.Black.copy(alpha = if (colors.isDark) 0.26f else 0.22f)
        policy.solidSurface -> Color.Black.copy(alpha = 0.42f)
        else -> Color.Black.copy(alpha = 0.34f)
    }
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet, topOnly = true) }
    val latestOnDismiss by rememberUpdatedState(onDismissRequest)

    val openSpring: FiniteAnimationSpec<Float> = remember(motion.enabled, motion.clampedSpeed, deepPerf) {
        if (!motion.enabled || deepPerf) {
            snap()
        } else {
            spring(
                dampingRatio = 0.88f,
                stiffness = higSpringStiffness(responseSeconds = 0.34f, speed = motion.clampedSpeed),
                visibilityThreshold = 0.5f,
            )
        }
    }
    val closeSpring: FiniteAnimationSpec<Float> = remember(motion.enabled, motion.clampedSpeed, deepPerf) {
        if (!motion.enabled || deepPerf) {
            snap()
        } else {
            spring(
                dampingRatio = 1f,
                stiffness = higSpringStiffness(responseSeconds = 0.28f, speed = motion.clampedSpeed),
                visibilityThreshold = 0.5f,
            )
        }
    }
    val throwSpring: FiniteAnimationSpec<Float> = remember(motion.enabled, motion.clampedSpeed, deepPerf) {
        if (!motion.enabled || deepPerf) {
            snap()
        } else {
            spring(
                dampingRatio = if (deepPerf) 1f else 0.82f,
                stiffness = higSpringStiffness(responseSeconds = 0.34f, speed = motion.clampedSpeed),
                visibilityThreshold = 0.5f,
            )
        }
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            val window = view.hostWindow() ?: return@SideEffect
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.setDimAmount(0f)
            @Suppress("DEPRECATION")
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            WindowCompat.setDecorFitsSystemWindows(window, false)
        }
        SheetSystemBars(colors.isDark)
        app.dazzit.player.dap.BindDapWindow(onDismissRequest)

        val scope = rememberCoroutineScope()
        val heightPx = remember { Animatable(0f) }
        val gesture = remember { SheetGestureState() }
        val defaultGrabberPx = with(density) { 48.dp.toPx() }
        val topMarginPx = with(density) { 16.dp.toPx() }
        val minPeekContentPx = with(density) { 120.dp.toPx() }
        val distinctPeekThresholdPx = with(density) { 48.dp.toPx() }
        val hysteresisPx = with(density) { 10.dp.toPx() }

        var grabberHeightPx by remember { mutableFloatStateOf(defaultGrabberPx) }
        var naturalContentHeightPx by remember { mutableFloatStateOf(0f) }
        var hasMeasuredNatural by remember { mutableStateOf(false) }
        var ready by remember { mutableStateOf(false) }

        val motionState = if (liquidSurfaceActive() && policy.animateMotion && !policy.skipBlur) {
            remember { LiquidGlassMotionState() }
        } else null

        val bottomInsets = WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)
        val statusTopPx = WindowInsets.statusBars.getTop(density).toFloat()
        val navBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        val imeBottomPx = WindowInsets.ime.getBottom(density).toFloat()
        val bottomInsetPx = maxOf(imeBottomPx, navBottomPx)
        val imeOpen = imeBottomPx > navBottomPx + 1f

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val windowHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val detents = remember(
                windowHeightPx,
                statusTopPx,
                topMarginPx,
                grabberHeightPx,
                bottomInsetPx,
                naturalContentHeightPx,
                state.peekFraction,
                minPeekContentPx,
                distinctPeekThresholdPx,
                state.allowPeek,
            ) {
                computeHigSheetDetents(
                    windowHeightPx = windowHeightPx,
                    statusTopPx = statusTopPx,
                    topMarginPx = topMarginPx,
                    grabberHeightPx = grabberHeightPx,
                    bottomInsetPx = bottomInsetPx,
                    measuredContentHeightPx = naturalContentHeightPx,
                    peekFraction = state.peekFraction,
                    minPeekContentPx = minPeekContentPx,
                    distinctPeekThresholdPx = distinctPeekThresholdPx,
                    allowPeek = state.allowPeek,
                )
            }
            val latestDetents by rememberUpdatedState(detents)
            val maxSafeContentHeightPx = (detents.maxSafeHeightPx - grabberHeightPx - bottomInsetPx)
                .coerceAtLeast(0f)

            fun targetHeightFor(detent: HigSheetDetent, d: HigSheetDetents = latestDetents): Float = when (detent) {
                HigSheetDetent.Hidden -> 0f
                HigSheetDetent.Peek -> if (d.hasDistinctPeek) d.peekPx else d.expandedPx
                HigSheetDetent.Expanded -> d.expandedPx
            }

            fun settleToTarget(
                target: HigSheetDetent,
                velocityYDown: Float,
                isThrow: Boolean,
            ) {
                val resolvedTarget = if (target == HigSheetDetent.Peek && !latestDetents.hasDistinctPeek) {
                    HigSheetDetent.Expanded
                } else {
                    target
                }
                if (resolvedTarget == HigSheetDetent.Hidden) {
                    if (gesture.dismissing) return
                    gesture.dismissing = true
                } else {
                    gesture.dismissing = false
                }
                gesture.rawOvershootUp = 0f
                state.targetDetent = resolvedTarget
                val destPx = targetHeightFor(resolvedTarget)
                val spec = when {
                    isThrow -> throwSpring
                    resolvedTarget == HigSheetDetent.Hidden -> closeSpring
                    else -> openSpring
                }
                val initialVelocity = if (isThrow) -velocityYDown else 0f
                gesture.settleJob?.cancel()
                gesture.settleJob = scope.launch {
                    heightPx.animateTo(destPx, spec, initialVelocity = initialVelocity)
                    state.currentDetent = resolvedTarget
                    if (resolvedTarget == HigSheetDetent.Hidden) {
                        latestOnDismiss()
                    }
                }
            }

            // Initial entrance once content natural height is measured.
            LaunchedEffect(hasMeasuredNatural) {
                if (!hasMeasuredNatural || ready) return@LaunchedEffect
                val initialTarget = if (
                    wheel ||
                    state.initialDetent == HigSheetDetent.Expanded ||
                    !latestDetents.hasDistinctPeek
                ) {
                    HigSheetDetent.Expanded
                } else {
                    HigSheetDetent.Peek
                }
                state.currentDetent = HigSheetDetent.Hidden
                state.targetDetent = initialTarget
                heightPx.snapTo(0f)
                ready = true
                settleToTarget(initialTarget, velocityYDown = 0f, isThrow = false)
            }

            // Auto-expand when DAP wheel keys become active.
            LaunchedEffect(wheel, ready, detents.expandedPx) {
                if (wheel && ready && state.targetDetent == HigSheetDetent.Peek) {
                    settleToTarget(HigSheetDetent.Expanded, velocityYDown = 0f, isThrow = false)
                }
            }

            // Auto-lift on IME open and retarget cleanly when detents shift (e.g. dynamic content or keyboard close).
            LaunchedEffect(imeOpen, detents.expandedPx, detents.peekPx, ready) {
                if (!ready || gesture.dismissing) return@LaunchedEffect
                if (imeOpen && state.targetDetent == HigSheetDetent.Peek && detents.hasDistinctPeek) {
                    settleToTarget(HigSheetDetent.Expanded, velocityYDown = 0f, isThrow = false)
                } else if (!gesture.dismissing) {
                    val dest = targetHeightFor(state.targetDetent, detents)
                    if (abs(heightPx.targetValue - dest) > 1f) {
                        settleToTarget(state.targetDetent, velocityYDown = 0f, isThrow = false)
                    }
                }
            }

            BackHandler(enabled = true) {
                if (!wheel && detents.hasDistinctPeek && state.targetDetent == HigSheetDetent.Expanded) {
                    settleToTarget(HigSheetDetent.Peek, velocityYDown = 0f, isThrow = false)
                } else {
                    settleToTarget(HigSheetDetent.Hidden, velocityYDown = 0f, isThrow = false)
                }
            }

            val nestedScrollConnection = remember(scope, heightPx) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (source != NestedScrollSource.UserInput || !ready) return Offset.Zero
                        val d = latestDetents
                        val current = heightPx.value
                        return when {
                            available.y < 0f && current < d.expandedPx -> {
                                gesture.settleJob?.cancel()
                                gesture.dismissing = false
                                gesture.rawOvershootUp = 0f
                                val deltaHeight = minOf(-available.y, d.expandedPx - current)
                                val next = current + deltaHeight
                                scope.launch(start = CoroutineStart.UNDISPATCHED) { heightPx.snapTo(next) }
                                Offset(0f, -deltaHeight)
                            }
                            available.y > 0f && gesture.rawOvershootUp > 0f -> {
                                gesture.settleJob?.cancel()
                                gesture.rawOvershootUp = (gesture.rawOvershootUp - available.y).coerceAtLeast(0f)
                                val next = d.expandedPx + rubberBandPx(
                                    gesture.rawOvershootUp,
                                    d.maxSafeHeightPx * 0.35f,
                                )
                                scope.launch(start = CoroutineStart.UNDISPATCHED) { heightPx.snapTo(next) }
                                Offset(0f, available.y)
                            }
                            available.y > 0f && current < d.expandedPx - 0.5f -> {
                                gesture.settleJob?.cancel()
                                gesture.dismissing = false
                                val next = (current - available.y).coerceAtLeast(0f)
                                val consumed = current - next
                                scope.launch(start = CoroutineStart.UNDISPATCHED) { heightPx.snapTo(next) }
                                Offset(0f, consumed)
                            }
                            else -> Offset.Zero
                        }
                    }

                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource,
                    ): Offset {
                        if (source != NestedScrollSource.UserInput || !ready) return Offset.Zero
                        val d = latestDetents
                        val current = heightPx.value
                        return when {
                            available.y > 0f -> {
                                gesture.settleJob?.cancel()
                                gesture.dismissing = false
                                gesture.rawOvershootUp = 0f
                                val next = (current - available.y).coerceAtLeast(0f)
                                val used = current - next
                                scope.launch(start = CoroutineStart.UNDISPATCHED) { heightPx.snapTo(next) }
                                Offset(0f, used)
                            }
                            available.y < 0f && current >= d.expandedPx - 0.5f -> {
                                gesture.settleJob?.cancel()
                                gesture.rawOvershootUp += -available.y
                                val next = d.expandedPx + rubberBandPx(
                                    gesture.rawOvershootUp,
                                    d.maxSafeHeightPx * 0.35f,
                                )
                                scope.launch(start = CoroutineStart.UNDISPATCHED) { heightPx.snapTo(next) }
                                Offset(0f, available.y)
                            }
                            else -> Offset.Zero
                        }
                    }

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (!ready) return Velocity.Zero
                        val d = latestDetents
                        if (heightPx.value < d.expandedPx - 1f || gesture.rawOvershootUp > 0.5f) {
                            val target = resolveHigSheetTargetDetent(heightPx.value, available.y, d)
                            settleToTarget(target, velocityYDown = available.y, isThrow = abs(available.y) > 400f)
                            return available
                        }
                        return Velocity.Zero
                    }

                    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                        if (!ready) return Velocity.Zero
                        val d = latestDetents
                        if (heightPx.value < d.expandedPx - 1f || gesture.rawOvershootUp > 0.5f) {
                            val target = resolveHigSheetTargetDetent(heightPx.value, available.y, d)
                            settleToTarget(target, velocityYDown = available.y, isThrow = abs(available.y) > 400f)
                            return available
                        }
                        return Velocity.Zero
                    }
                }
            }

            // Scrim alpha coupled directly to live sheet drag progress.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .focusProperties { canFocus = false }
                    .graphicsLayer {
                        val safePeek = detents.peekPx.coerceAtLeast(1f)
                        alpha = if (ready) (heightPx.value / safePeek).coerceIn(0f, 1f) else 0f
                    }
                    .background(scrimColor)
                    .pointerInput(Unit) {
                        detectTapGestures {
                            settleToTarget(HigSheetDetent.Hidden, velocityYDown = 0f, isThrow = false)
                        }
                    },
            )

            val slideDownOffset: () -> Float = {
                if (!ready) 0f else (latestDetents.peekPx - heightPx.value).coerceAtLeast(0f)
            }
            val motionModifier = if (motionState != null) {
                Modifier.observeLiquidGlassMotion(motionState, applyTranslation = false)
            } else Modifier

            PopupGlass(
                modifier = modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .then(motionModifier)
                    .dapFocusBoundary()
                    .graphicsLayer {
                        alpha = if (ready) 1f else 0f
                        translationY = slideDownOffset()
                    },
                shape = shape,
                lightVelocity = motionState?.lightVelocity ?: { Offset.Zero },
                extraOffsetY = slideDownOffset,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(bottomInsets)
                        .nestedScroll(nestedScrollConnection),
                ) {
                    val isExpanded = state.targetDetent == HigSheetDetent.Expanded
                    val a11yActions = remember(detents.hasDistinctPeek, isExpanded) {
                        buildList {
                            if (detents.hasDistinctPeek && !isExpanded) {
                                add(
                                    CustomAccessibilityAction("Expand sheet") {
                                        settleToTarget(HigSheetDetent.Expanded, 0f, isThrow = false)
                                        true
                                    },
                                )
                            }
                            if (detents.hasDistinctPeek && isExpanded) {
                                add(
                                    CustomAccessibilityAction("Collapse sheet") {
                                        settleToTarget(HigSheetDetent.Peek, 0f, isThrow = false)
                                        true
                                    },
                                )
                            }
                            add(
                                CustomAccessibilityAction("Dismiss sheet") {
                                    settleToTarget(HigSheetDetent.Hidden, 0f, isThrow = false)
                                    true
                                },
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .onSizeChanged {
                                if (it.height > 0) grabberHeightPx = it.height.toFloat()
                            }
                            .focusProperties { if (wheel) canFocus = false }
                            .semantics { customActions = a11yActions }
                            .pointerInput(hysteresisPx) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (down.isConsumed) return@awaitEachGesture
                                    val tracker = VelocityTracker()
                                    tracker.addPosition(down.uptimeMillis, down.position)
                                    val startHeight = heightPx.value
                                    var totalDx = 0f
                                    var totalDy = 0f
                                    var dragging = false
                                    var cancelled = false
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                            if (change == null) {
                                                cancelled = true
                                                break
                                            }
                                            tracker.addPosition(change.uptimeMillis, change.position)
                                            if (!change.pressed) break
                                            val delta = change.positionChange()
                                            totalDx += delta.x
                                            totalDy += delta.y
                                            if (!dragging) {
                                                if (abs(totalDx) >= hysteresisPx && abs(totalDx) > abs(totalDy)) {
                                                    cancelled = true
                                                    break
                                                }
                                                if (abs(totalDy) >= hysteresisPx && abs(totalDy) > abs(totalDx)) {
                                                    dragging = true
                                                    gesture.settleJob?.cancel()
                                                    gesture.dismissing = false
                                                }
                                            }
                                            if (dragging) {
                                                change.consume()
                                                val d = latestDetents
                                                val unclamped = startHeight - totalDy
                                                val visual = if (unclamped > d.expandedPx) {
                                                    d.expandedPx + rubberBandPx(
                                                        unclamped - d.expandedPx,
                                                        d.maxSafeHeightPx * 0.35f,
                                                    )
                                                } else {
                                                    unclamped.coerceAtLeast(0f)
                                                }
                                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                                    heightPx.snapTo(visual)
                                                }
                                            }
                                        }
                                    } finally {
                                        if (dragging) {
                                            if (cancelled) {
                                                val rest = state.currentDetent.takeIf { it != HigSheetDetent.Hidden }
                                                    ?: if (latestDetents.hasDistinctPeek) HigSheetDetent.Peek else HigSheetDetent.Expanded
                                                settleToTarget(rest, velocityYDown = 0f, isThrow = false)
                                            } else {
                                                val vy = tracker.calculateVelocity().y
                                                val target = resolveHigSheetTargetDetent(heightPx.value, vy, latestDetents)
                                                settleToTarget(target, velocityYDown = vy, isThrow = abs(vy) > 400f)
                                            }
                                        } else if (!cancelled) {
                                            if (latestDetents.hasDistinctPeek && state.targetDetent == HigSheetDetent.Peek) {
                                                settleToTarget(HigSheetDetent.Expanded, velocityYDown = 0f, isThrow = false)
                                            } else {
                                                settleToTarget(HigSheetDetent.Hidden, velocityYDown = 0f, isThrow = false)
                                            }
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        HigGrabber()
                    }

                    CompositionLocalProvider(LocalPopupHost provides LocalView.current) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .layout { measurable, constraints ->
                                    val maxContentH = maxSafeContentHeightPx.roundToInt().coerceAtLeast(0)
                                    val currentHeight = heightPx.value
                                    val currentPeek = detents.peekPx
                                    val currentExpanded = detents.expandedPx
                                    val visibleCap = when {
                                        !hasMeasuredNatural -> maxContentH
                                        currentHeight < currentPeek -> (currentPeek - grabberHeightPx - bottomInsetPx)
                                            .roundToInt()
                                            .coerceIn(0, maxContentH)
                                        else -> (currentHeight.coerceAtMost(currentExpanded) - grabberHeightPx - bottomInsetPx)
                                            .roundToInt()
                                            .coerceIn(0, maxContentH)
                                    }
                                    val placeable = measurable.measure(
                                        constraints.copy(minHeight = 0, maxHeight = visibleCap),
                                    )
                                    if (!hasMeasuredNatural || visibleCap >= maxContentH - 1 || placeable.height < visibleCap - 1) {
                                        val measured = placeable.height.toFloat()
                                        if (!hasMeasuredNatural || abs(measured - naturalContentHeightPx) > 1f) {
                                            naturalContentHeightPx = measured
                                            hasMeasuredNatural = true
                                        }
                                    }
                                    val overshoot = (currentHeight - currentExpanded).coerceAtLeast(0f).roundToInt()
                                    val placedH = (placeable.height + overshoot).coerceAtLeast(placeable.height)
                                    layout(placeable.width, placedH) {
                                        placeable.placeRelative(0, 0)
                                    }
                                },
                            content = content,
                        )
                    }
                }
            }
        }
    }
}

/** Temporary bridge keeping existing Material3 [SheetState] callers compiling during Stage 2 migration. */
@Deprecated(
    message = "Use HigSheet with HigSheetState instead of Material3 SheetState.",
    replaceWith = ReplaceWith(
        "HigSheet(onDismissRequest = onDismissRequest, modifier = modifier, state = rememberHigSheetState(), content = content)",
    ),
)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HigSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") sheetState: SheetState,
    content: @Composable ColumnScope.() -> Unit,
) {
    HigSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        state = rememberHigSheetState(),
        content = content,
    )
}

/**
 * Material colors a sheet's system bars from the phone's own light or dark setting. They have to
 * follow the app's theme, or a light phone puts a white navigation bar over a dark sheet.
 */
@Composable
private fun SheetSystemBars(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = view.hostWindow() ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

@Composable
fun HigGrabber(modifier: Modifier = Modifier) {
    val colors = rememberHigColors()
    Box(
        modifier = modifier
            .padding(top = 6.dp, bottom = HigSpacing.x1)
            .size(width = 36.dp, height = 5.dp)
            .background(color = colors.tertiaryLabel, shape = CircleShape),
    )
}

/**
 * Shared spring-materialized dialog shell that honors reduced motion, deep performance mode, and opaque surface finishes.
 */
@Composable
fun HigOverlayDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = remember { ContinuousRoundedShape(HigRadius.sheet) },
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = true),
    content: @Composable (progress: Float) -> Unit,
) {
    if (blockedByLock(onDismissRequest)) return
    val policy = rememberHigSurfacePolicy()
    val scale = remember { Animatable(if (policy.animateMotion) 0.94f else 1f) }
    val alpha = remember { Animatable(if (policy.animateMotion) 0f else 1f) }
    val enterScaleSpring = higSnappySpring<Float>(visibilityThreshold = 0.005f)
    val enterAlphaSpring = higSnappySpring<Float>(visibilityThreshold = 0.01f)

    LaunchedEffect(policy.animateMotion, enterScaleSpring, enterAlphaSpring) {
        if (policy.animateMotion) {
            launch { scale.animateTo(1f, enterScaleSpring) }
            launch { alpha.animateTo(1f, enterAlphaSpring) }
        } else {
            scale.snapTo(1f)
            alpha.snapTo(1f)
        }
    }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties,
    ) {
        app.dazzit.player.dap.BindDapWindow(onDismissRequest)
        BackHandler(
            enabled = properties.dismissOnBackPress && (usingDapKeys() || dapControlsEnabled()),
            onBack = onDismissRequest,
        )
        // PopupGlass already clips to [shape]; skip duplicate squircle clipping on the animated outer layer.
        PopupGlass(
            shape = shape,
            modifier = modifier
                .fillMaxWidth()
                .dapFocusBoundary()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    this.alpha = alpha.value.coerceIn(0f, 1f)
                },
        ) {
            CompositionLocalProvider(LocalPopupHost provides LocalView.current) {
                content(alpha.value.coerceIn(0f, 1f))
            }
        }
    }
}

/**
 * Apple HIG dialog surface using continuous squircle corners, Thick frosted material,
 * spring scale/opacity materialization, and dark audiophile legibility.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HigAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = true),
) {
    val shape = remember { ContinuousRoundedShape(HigRadius.sheet) }
    val scroll = rememberScrollState()
    val configHeightDp = LocalConfiguration.current.screenHeightDp.dp
    val dialogMaxHeight = (configHeightDp - 48.dp).coerceAtLeast(180.dp)
    HigOverlayDialog(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = shape,
        properties = properties,
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = dialogMaxHeight)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (title != null) {
                title()
            }
            if (text != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .dapScroll(scroll)
                        .verticalScroll(scroll),
                ) {
                    text()
                }
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

/**
 * Convenience overload matching simple text confirmation dialogs cleanly.
 */
@Composable
fun HigSimpleAlertDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    dismissLabel: String? = null,
    destructive: Boolean = false,
) {
    val colors = rememberHigColors()
    HigAlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = title, style = HigType.headline, color = colors.label)
        },
        text = {
            Text(text = message, style = HigType.subheadline, color = colors.secondaryLabel)
        },
        dismissButton = dismissLabel?.let { label ->
            {
                HigButton(
                    text = label,
                    onClick = onDismissRequest,
                    style = HigButtonStyle.Gray,
                    size = HigButtonSize.Medium,
                )
            }
        },
        confirmButton = {
            HigButton(
                text = confirmLabel,
                onClick = onConfirm,
                style = HigButtonStyle.Filled,
                size = HigButtonSize.Medium,
                destructive = destructive,
            )
        },
    )
}
