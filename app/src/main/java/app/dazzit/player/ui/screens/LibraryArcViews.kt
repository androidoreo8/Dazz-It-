package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.IntOffset
import app.dazzit.player.data.ArcLibraryConfig
import app.dazzit.player.data.CardGradientStyle
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCardArtworkLayer
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.cardSubtitleColorForGradient
import app.dazzit.player.ui.components.cardTitleColorForGradient
import app.dazzit.player.ui.components.computeMaxVisibleRailLetters
import app.dazzit.player.ui.components.computeScrubTargetIndex
import app.dazzit.player.ui.components.computeVerticalScrubTargetIndex
import app.dazzit.player.ui.components.computeWrappedScrollFraction
import app.dazzit.player.ui.components.resolveActiveScrollbarLetter
import app.dazzit.player.ui.components.sampleAlphabetLetters
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/**
 * Default Library view dispatcher across the 6 nested arc & first-person cylinder variants.
 * Right Arc is the Default.
 */
@Composable
fun DefaultLibraryView(
    style: DefaultLibraryStyle,
    config: ArcLibraryConfig,
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    firstTapInstaPlay: Boolean = false,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: (String?) -> Unit,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val safeConfig = config.clamped()
    when (style) {
        DefaultLibraryStyle.RIGHT_ARC,
        DefaultLibraryStyle.LEFT_ARC,
        -> VerticalArcLibraryStage(
            isRightAnchored = style == DefaultLibraryStyle.RIGHT_ARC,
            config = safeConfig,
            scrollMode = scrollMode,
            items = items,
            activeIndex = activeIndex,
            firstTapInstaPlay = firstTapInstaPlay,
            onActiveIndexChange = onActiveIndexChange,
            onActivateItem = onActivateItem,
            onToggleSort = onToggleSort,
            onHeaderReadout = { onHeaderReadout(null) },
            onLiveScrollPos = onLiveScrollPos,
            onLongPressItem = onLongPressItem,
            modifier = modifier,
        )

        DefaultLibraryStyle.TOP_ARC,
        DefaultLibraryStyle.BOTTOM_ARC,
        -> HorizontalArcLibraryStage(
            isBottomAnchored = style == DefaultLibraryStyle.BOTTOM_ARC,
            config = safeConfig,
            scrollMode = scrollMode,
            items = items,
            activeIndex = activeIndex,
            firstTapInstaPlay = firstTapInstaPlay,
            onActiveIndexChange = onActiveIndexChange,
            onActivateItem = onActivateItem,
            onToggleSort = onToggleSort,
            onHeaderReadout = { onHeaderReadout(null) },
            onLiveScrollPos = onLiveScrollPos,
            onLongPressItem = onLongPressItem,
            modifier = modifier,
        )

        DefaultLibraryStyle.POV_HORIZONTAL,
        DefaultLibraryStyle.POV_VERTICAL,
        -> PovCylinderLibraryStage(
            isVertical = style == DefaultLibraryStyle.POV_VERTICAL,
            config = safeConfig,
            scrollMode = scrollMode,
            items = items,
            activeIndex = activeIndex,
            firstTapInstaPlay = firstTapInstaPlay,
            onActiveIndexChange = onActiveIndexChange,
            onActivateItem = onActivateItem,
            onToggleSort = onToggleSort,
            onHeaderReadout = onHeaderReadout,
            onLiveScrollPos = onLiveScrollPos,
            onLongPressItem = onLongPressItem,
            modifier = modifier,
        )

        DefaultLibraryStyle.WHEEL -> {
            LaunchedEffect(Unit) { onHeaderReadout(null) }
            WheelLibraryStage(
                items = items,
                activeIndex = activeIndex,
                scrollMode = scrollMode,
                onSelect = onActiveIndexChange,
                onActivate = onActivateItem,
                onLongPress = { onLongPressItem?.invoke(it) },
                onPosition = { onLiveScrollPos?.invoke(it) },
            )
        }
    }
}

@Composable
private fun VerticalArcLibraryStage(
    isRightAnchored: Boolean,
    config: ArcLibraryConfig,
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    firstTapInstaPlay: Boolean,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: () -> Unit,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    val spacingScale = config.verticalSpacing
    val slotStepPx = with(density) { (108f * spacingScale).dp.toPx() }
    val scope = rememberCoroutineScope()

    val scrollAnim = remember(items.size) { Animatable(activeIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var settlingTarget by remember { mutableStateOf<Int?>(null) }

    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val emitUiTick = LocalUiSoundTick.current
    val latestSize by rememberUpdatedState(items.size)
    val latestOnIndex by rememberUpdatedState(onActiveIndexChange)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestDeepPerf by rememberUpdatedState(deepPerf)
    val latestConfig by rememberUpdatedState(config)

    LaunchedEffect(scrollAnim, items.size) {
        snapshotFlow { scrollAnim.value }.collect { onLiveScrollPos?.invoke(it) }
    }

    LaunchedEffect(scrollAnim, items.size) {
        if (items.size > 1) {
            snapshotFlow { scrollAnim.value.roundToInt() }
                .distinctUntilChanged()
                .drop(1)
                .collect { emitUiTick() }
        }
    }

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty() && settlingTarget != activeIndex) {
            settlingTarget = null
            val currentWrapped = wrapIndex(scrollAnim.value.roundToInt(), items.size)
            if (currentWrapped != activeIndex) {
                val fromPos = scrollAnim.value
                val target = shortestWrapTarget(fromPos, activeIndex, items.size)
                if (latestMotion.enabled && !latestDeepPerf) {
                    scrollAnim.animateTo(
                        targetValue = target,
                        animationSpec = latestMotion.iceGlideKeyframes(
                            from = fromPos,
                            to = target,
                            baseMs = (440 + (abs(target - fromPos) * 55f).roundToInt()).coerceIn(420, 720),
                        ),
                    )
                } else {
                    scrollAnim.snapTo(target)
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (config.showArcPath) {
            val p1 = remember { Path() }
            val p2 = remember { Path() }
            val primaryStroke = remember(density) { Stroke(width = with(density) { 1.25.dp.toPx() }) }
            val secondaryStroke = remember(density) { Stroke(width = with(density) { 0.75.dp.toPx() }) }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val sx = size.width / 390f
                val sy = size.height / 760f
                val ox = config.offsetXDp.dp.toPx()
                val oy = config.offsetYDp.dp.toPx()
                val curveDelta = 135f * config.curvature * config.horizontalReach
                val anchorX1 = if (!isRightAnchored) 110f else 280f
                val ctrlX1 = if (!isRightAnchored) anchorX1 + curveDelta else anchorX1 - curveDelta
                val anchorX2 = if (!isRightAnchored) 85f else 305f
                val ctrlX2 = if (!isRightAnchored) anchorX2 + curveDelta else anchorX2 - curveDelta

                p1.rewind()
                p1.moveTo(anchorX1 * sx + ox, -20f * sy + oy)
                p1.cubicTo(
                    ctrlX1 * sx + ox,
                    200f * sy + oy,
                    ctrlX1 * sx + ox,
                    560f * sy + oy,
                    anchorX1 * sx + ox,
                    780f * sy + oy,
                )
                p2.rewind()
                p2.moveTo(anchorX2 * sx + ox, -20f * sy + oy)
                p2.cubicTo(
                    ctrlX2 * sx + ox,
                    200f * sy + oy,
                    ctrlX2 * sx + ox,
                    560f * sy + oy,
                    anchorX2 * sx + ox,
                    780f * sy + oy,
                )
                drawPath(p1, primaryColor.copy(alpha = 0.30f), style = primaryStroke)
                drawPath(p2, secondaryColor.copy(alpha = 0.24f), style = secondaryStroke)
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clipBelowHeader()
                .pointerInput(items.size, slotStepPx) {
                        val velocityTracker = VelocityTracker()
                        var startSlot = 0
                        var totalDrag = 0f
                        detectVerticalDragGestures(
                            onDragStart = {
                                isDragging = true
                                settlingTarget = null
                                totalDrag = 0f
                                velocityTracker.resetTracking()
                                startSlot = scrollAnim.value.roundToInt()
                                scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { scrollAnim.stop() }
                            },
                            onVerticalDrag = { change, delta ->
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val sensDelta = delta * latestConfig.swipeSensitivity
                                totalDrag += sensDelta
                                if (latestSize > 1) {
                                    val stepDelta = computeSlotDragStep(sensDelta, slotStepPx, latestScrollMode)
                                    val candidate = scrollAnim.value + stepDelta
                                    val clamped = if (latestScrollMode == LibraryScrollMode.ONE_STEP) {
                                        val rel = candidate - startSlot
                                        if (abs(rel) > 0.72f) {
                                            val signDir = if (rel > 0f) 1f else -1f
                                            startSlot + signDir * (0.72f + app.dazzit.player.ui.theme.rubberBandPx(abs(rel) - 0.72f, 0.75f, 0.55f))
                                        } else {
                                            candidate
                                        }
                                    } else {
                                        candidate
                                    }
                                    scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { scrollAnim.snapTo(clamped) }
                                }
                            },
                            onDragEnd = {
                                isDragging = false
                                if (latestSize > 1) {
                                    val vy = velocityTracker.calculateVelocity().y * latestConfig.swipeSensitivity
                                    val fromPos = scrollAnim.value
                                    val snappedSlot = computeReleaseSlot(
                                        startSlot = startSlot,
                                        currentVal = fromPos,
                                        velocityPx = vy,
                                        totalDragPx = totalDrag,
                                        slotStepPx = slotStepPx,
                                        mode = latestScrollMode,
                                    )
                                    val targetIdx = wrapIndex(snappedSlot, latestSize)
                                    settlingTarget = targetIdx
                                    latestOnIndex(targetIdx)
                                    val initialSlotVel = (computeSlotDragStep(vy, slotStepPx, latestScrollMode)).coerceIn(-18f, 18f)
                                    scope.launch {
                                        if (latestMotion.enabled && !latestDeepPerf) {
                                            scrollAnim.animateTo(
                                                targetValue = snappedSlot.toFloat(),
                                                animationSpec = latestMotion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.36f),
                                                initialVelocity = initialSlotVel,
                                            )
                                        } else {
                                            scrollAnim.snapTo(snappedSlot.toFloat())
                                        }
                                        if (settlingTarget == targetIdx) settlingTarget = null
                                    }
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                                if (latestSize > 1) {
                                    val fromPos = scrollAnim.value
                                    val snappedSlot = fromPos.roundToInt()
                                    val targetIdx = wrapIndex(snappedSlot, latestSize)
                                    settlingTarget = targetIdx
                                    latestOnIndex(targetIdx)
                                    scope.launch {
                                        if (latestMotion.enabled && !latestDeepPerf) {
                                            scrollAnim.animateTo(
                                                targetValue = snappedSlot.toFloat(),
                                                animationSpec = latestMotion.iceGlideKeyframes(
                                                    from = fromPos,
                                                    to = snappedSlot.toFloat(),
                                                    baseMs = 380,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(snappedSlot.toFloat())
                                        }
                                        if (settlingTarget == targetIdx) settlingTarget = null
                                    }
                                }
                            },
                        )
                    }
                    .testTag("default_vertical_wheel"),
                contentAlignment = Alignment.Center,
            ) {
                val curPos by remember(scrollAnim) { derivedStateOf { arcCompositionPosition(scrollAnim.value) } }
                val virtualSlots = rememberVirtualSlots(curPos, items.size)
                // Mirror TransformOrigin cleanly so Left Arc bends just as dramatically as Right Arc!
                val origin = if (isRightAnchored) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
                val targetCardW = arcCardWidthDp(config.cardWidthDp * config.cardScale, config.focusScale, maxWidth.value).dp
                val focusInsetDp = arcFocusInsetDp(targetCardW.value, config.focusScale) *
                    (if (isRightAnchored) 1f else -1f)
                val targetCardH = arcCardHeightDp(config.cardLengthDp * config.cardScale, config.focusScale, maxHeight.value).dp

                for (virtualSlot in virtualSlots) {
                    key(virtualSlot) {
                        val idx = wrapIndex(virtualSlot, items.size)
                        val item = items[idx]
                        val relNow = virtualSlot - curPos
                        val absNow = abs(relNow)
                        val isCenterCard = absNow < 0.5f
                        val isNearCard = absNow < 1.5f

                        ArcTrackCard(
                            item = item,
                            isCenter = isCenterCard,
                            isNear = isNearCard,
                            isVertical = true,
                            gradientStyle = config.gradientStyle,
                            artResolutionPx = config.artResolution.maxDimPx,
                            showGlow = config.showGlow,
                            focusElevationDp = if (isCenterCard) config.focusDepthDp else 0f,
                            onClick = {
                                val currentRel = virtualSlot - scrollAnim.value
                                if (firstTapInstaPlay || abs(currentRel) < 0.35f) {
                                    if (abs(currentRel) >= 0.35f) {
                                        onActiveIndexChange(idx)
                                    }
                                    onActivateItem(item)
                                } else {
                                    settlingTarget = idx
                                    onActiveIndexChange(idx)
                                    scope.launch {
                                        if (motion.enabled && !deepPerf) {
                                            val fromPos = scrollAnim.value
                                            scrollAnim.animateTo(
                                                targetValue = virtualSlot.toFloat(),
                                                animationSpec = motion.iceGlideKeyframes(
                                                    from = fromPos,
                                                    to = virtualSlot.toFloat(),
                                                    baseMs = 460,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(virtualSlot.toFloat())
                                        }
                                        if (settlingTarget == idx) settlingTarget = null
                                    }
                                }
                            },
                            onLongClick = onLongPressItem?.let { cb -> { cb(item) } },
                            modifier = Modifier
                                .size(targetCardW, targetCardH)
                                .zIndex(10f - absNow)
                                .graphicsLayer {
                                    val r = virtualSlot - scrollAnim.value
                                    val ar = abs(r)
                                    val stepBase = 114f * spacingScale
                                    val tyDp = config.offsetYDp +
                                        sign(r) * (stepBase * ar - 16f * spacingScale * ar * (ar - 1f).coerceAtLeast(0f))
                                    val arcCurveShift = (13.5f * config.curvature * config.horizontalReach * ar * ar) *
                                        (if (isRightAnchored) 1f else -1f)
                                    val shiftDp = config.offsetXDp + arcCurveShift + focusInsetDp * (1f - min(ar, 1f))
                                    val focusBoost = (1f - min(ar, 1f)) * (config.focusScale - 1f)
                                    val baseScale = (1f - 0.125f * ar).coerceIn(0.58f, 1f) + focusBoost
                                    val cardAlpha = (1f - 0.28f * ar - 0.08f * ar * ar).coerceIn(0f, 1f)

                                    translationY = tyDp.dp.toPx()
                                    translationX = shiftDp.dp.toPx()
                                    scaleX = baseScale
                                    scaleY = baseScale
                                    transformOrigin = origin
                                    alpha = cardAlpha
                                    if (isCenterCard && config.focusDepthDp > 0f) {
                                        shadowElevation = (config.focusDepthDp * (1f - ar)).coerceAtLeast(0f).dp.toPx()
                                    }
                                },
                        )
                    }
                }
            }
        }
    }

@Composable
private fun HorizontalArcLibraryStage(
    isBottomAnchored: Boolean,
    config: ArcLibraryConfig,
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    firstTapInstaPlay: Boolean,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: () -> Unit,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    val slotStepPx = with(density) { (156f * config.horizontalReach).dp.toPx() }
    val scope = rememberCoroutineScope()

    val scrollAnim = remember(items.size) { Animatable(activeIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var settlingTarget by remember { mutableStateOf<Int?>(null) }

    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val emitUiTick = LocalUiSoundTick.current
    val latestSize by rememberUpdatedState(items.size)
    val latestOnIndex by rememberUpdatedState(onActiveIndexChange)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestDeepPerf by rememberUpdatedState(deepPerf)
    val latestConfig by rememberUpdatedState(config)

    LaunchedEffect(scrollAnim, items.size) {
        snapshotFlow { scrollAnim.value }.collect { onLiveScrollPos?.invoke(it) }
    }

    LaunchedEffect(scrollAnim, items.size) {
        if (items.size > 1) {
            snapshotFlow { scrollAnim.value.roundToInt() }
                .distinctUntilChanged()
                .drop(1)
                .collect { emitUiTick() }
        }
    }

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty() && settlingTarget != activeIndex) {
            settlingTarget = null
            val currentWrapped = wrapIndex(scrollAnim.value.roundToInt(), items.size)
            if (currentWrapped != activeIndex) {
                val fromPos = scrollAnim.value
                val target = shortestWrapTarget(fromPos, activeIndex, items.size)
                if (latestMotion.enabled && !latestDeepPerf) {
                    scrollAnim.animateTo(
                        targetValue = target,
                        animationSpec = latestMotion.iceGlideKeyframes(
                            from = fromPos,
                            to = target,
                            baseMs = (440 + (abs(target - fromPos) * 55f).roundToInt()).coerceIn(420, 720),
                        ),
                    )
                } else {
                    scrollAnim.snapTo(target)
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (config.showArcPath) {
            val p1 = remember { Path() }
            val p2 = remember { Path() }
            val primaryStroke = remember(density) { Stroke(width = with(density) { 1.25.dp.toPx() }) }
            val secondaryStroke = remember(density) { Stroke(width = with(density) { 0.75.dp.toPx() }) }
            Canvas(modifier = Modifier.fillMaxSize()) {
                val sx = size.width / 390f
                val sy = size.height / 760f
                val ox = config.offsetXDp.dp.toPx()
                val oy = config.offsetYDp.dp.toPx()
                val bend = 165f * config.curvature
                p1.rewind()
                if (!isBottomAnchored) {
                    p1.moveTo(-20f * sx + ox, 145f * sy + oy)
                    p1.cubicTo(
                        115f * sx + ox,
                        (145f + bend) * sy + oy,
                        275f * sx + ox,
                        (145f + bend) * sy + oy,
                        410f * sx + ox,
                        145f * sy + oy,
                    )
                } else {
                    p1.moveTo(-20f * sx + ox, 430f * sy + oy)
                    p1.cubicTo(
                        115f * sx + ox,
                        (430f - bend) * sy + oy,
                        275f * sx + ox,
                        (430f - bend) * sy + oy,
                        410f * sx + ox,
                        430f * sy + oy,
                    )
                }
                p2.rewind()
                if (!isBottomAnchored) {
                    p2.moveTo(-20f * sx + ox, 118f * sy + oy)
                    p2.cubicTo(
                        115f * sx + ox,
                        (118f + bend) * sy + oy,
                        275f * sx + ox,
                        (118f + bend) * sy + oy,
                        410f * sx + ox,
                        118f * sy + oy,
                    )
                } else {
                    p2.moveTo(-20f * sx + ox, 457f * sy + oy)
                    p2.cubicTo(
                        115f * sx + ox,
                        (457f - bend) * sy + oy,
                        275f * sx + ox,
                        (457f - bend) * sy + oy,
                        410f * sx + ox,
                        457f * sy + oy,
                    )
                }
                drawPath(p1, primaryColor.copy(alpha = 0.30f), style = primaryStroke)
                drawPath(p2, secondaryColor.copy(alpha = 0.24f), style = secondaryStroke)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipBelowHeader()
                    .pointerInput(items.size, slotStepPx) {
                        val velocityTracker = VelocityTracker()
                        var startSlot = 0
                        var totalDrag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                settlingTarget = null
                                totalDrag = 0f
                                velocityTracker.resetTracking()
                                startSlot = scrollAnim.value.roundToInt()
                                scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { scrollAnim.stop() }
                            },
                            onHorizontalDrag = { change, delta ->
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                val sensDelta = delta * latestConfig.swipeSensitivity
                                totalDrag += sensDelta
                                if (latestSize > 1) {
                                    val stepDelta = computeSlotDragStep(sensDelta, slotStepPx, latestScrollMode)
                                    val candidate = scrollAnim.value + stepDelta
                                    val clamped = if (latestScrollMode == LibraryScrollMode.ONE_STEP) {
                                        val rel = candidate - startSlot
                                        if (abs(rel) > 0.72f) {
                                            val signDir = if (rel > 0f) 1f else -1f
                                            startSlot + signDir * (0.72f + app.dazzit.player.ui.theme.rubberBandPx(abs(rel) - 0.72f, 0.75f, 0.55f))
                                        } else {
                                            candidate
                                        }
                                    } else {
                                        candidate
                                    }
                                    scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { scrollAnim.snapTo(clamped) }
                                }
                            },
                            onDragEnd = {
                                isDragging = false
                                if (latestSize > 1) {
                                    val vx = velocityTracker.calculateVelocity().x * latestConfig.swipeSensitivity
                                    val fromPos = scrollAnim.value
                                    val snappedSlot = computeReleaseSlot(
                                        startSlot = startSlot,
                                        currentVal = fromPos,
                                        velocityPx = vx,
                                        totalDragPx = totalDrag,
                                        slotStepPx = slotStepPx,
                                        mode = latestScrollMode,
                                    )
                                    val targetIdx = wrapIndex(snappedSlot, latestSize)
                                    settlingTarget = targetIdx
                                    latestOnIndex(targetIdx)
                                    val initialSlotVel = (computeSlotDragStep(vx, slotStepPx, latestScrollMode)).coerceIn(-18f, 18f)
                                    scope.launch {
                                        if (latestMotion.enabled && !latestDeepPerf) {
                                            scrollAnim.animateTo(
                                                targetValue = snappedSlot.toFloat(),
                                                animationSpec = latestMotion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.36f),
                                                initialVelocity = initialSlotVel,
                                            )
                                        } else {
                                            scrollAnim.snapTo(snappedSlot.toFloat())
                                        }
                                        if (settlingTarget == targetIdx) settlingTarget = null
                                    }
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                                if (latestSize > 1) {
                                    val fromPos = scrollAnim.value
                                    val snappedSlot = fromPos.roundToInt()
                                    val targetIdx = wrapIndex(snappedSlot, latestSize)
                                    settlingTarget = targetIdx
                                    latestOnIndex(targetIdx)
                                    scope.launch {
                                        if (latestMotion.enabled && !latestDeepPerf) {
                                            scrollAnim.animateTo(
                                                targetValue = snappedSlot.toFloat(),
                                                animationSpec = latestMotion.iceGlideKeyframes(
                                                    from = fromPos,
                                                    to = snappedSlot.toFloat(),
                                                    baseMs = 380,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(snappedSlot.toFloat())
                                        }
                                        if (settlingTarget == targetIdx) settlingTarget = null
                                    }
                                }
                            },
                        )
                    }
                    .testTag("default_horizontal_wheel"),
                contentAlignment = Alignment.Center,
            ) {
                val scaleFit = (maxWidth / 400.dp).coerceIn(0.75f, 1.15f)
                val baseW = (config.cardWidthDp * 0.78f * config.cardScale * scaleFit).dp
                val baseH = (config.cardLengthDp * 2.15f * config.cardScale * scaleFit).dp
                val curPos by remember(scrollAnim) { derivedStateOf { arcCompositionPosition(scrollAnim.value) } }
                val virtualSlots = rememberVirtualSlots(curPos, items.size)
                val origin = if (isBottomAnchored) TransformOrigin(0.5f, 1f) else TransformOrigin(0.5f, 0f)

                for (virtualSlot in virtualSlots) {
                    key(virtualSlot) {
                        val idx = wrapIndex(virtualSlot, items.size)
                        val item = items[idx]
                        val relNow = virtualSlot - curPos
                        val absNow = abs(relNow)
                        val isCenterCard = absNow < 0.5f
                        val isNearCard = absNow < 1.5f

                        ArcTrackCard(
                            item = item,
                            isCenter = isCenterCard,
                            isNear = isNearCard,
                            isVertical = false,
                            gradientStyle = config.gradientStyle,
                            artResolutionPx = config.artResolution.maxDimPx,
                            showGlow = config.showGlow,
                            focusElevationDp = if (isCenterCard) config.focusDepthDp else 0f,
                            onClick = {
                                val currentRel = virtualSlot - scrollAnim.value
                                if (firstTapInstaPlay || abs(currentRel) < 0.35f) {
                                    if (abs(currentRel) >= 0.35f) {
                                        onActiveIndexChange(idx)
                                    }
                                    onActivateItem(item)
                                } else {
                                    settlingTarget = idx
                                    onActiveIndexChange(idx)
                                    scope.launch {
                                        if (motion.enabled && !deepPerf) {
                                            val fromPos = scrollAnim.value
                                            scrollAnim.animateTo(
                                                targetValue = virtualSlot.toFloat(),
                                                animationSpec = motion.iceGlideKeyframes(
                                                    from = fromPos,
                                                    to = virtualSlot.toFloat(),
                                                    baseMs = 460,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(virtualSlot.toFloat())
                                        }
                                        if (settlingTarget == idx) settlingTarget = null
                                    }
                                }
                            },
                            onLongClick = onLongPressItem?.let { cb -> { cb(item) } },
                            modifier = Modifier
                                .size(baseW, baseH)
                                .zIndex(10f - absNow)
                                .graphicsLayer {
                                    val r = virtualSlot - scrollAnim.value
                                    val ar = abs(r)
                                    val txDp = config.offsetXDp +
                                        (r * 158f * config.horizontalReach - sign(r) * 18f * (ar - 1f).coerceAtLeast(0f)) * scaleFit
                                    val arcCurve = (18f * ar + 6f * ar * ar) * config.curvature * config.verticalSpacing
                                    val tyDp = config.offsetYDp + if (isBottomAnchored) -10f + arcCurve else 10f - arcCurve
                                    val rot = r * (if (isBottomAnchored) 5.2f else -5.2f) * config.curvature
                                    val focusBoost = (1f - min(ar, 1f)) * (config.focusScale - 1f)
                                    val scale = (1f - 0.16f * ar - 0.02f * ar * ar).coerceIn(0.45f, 1f) + focusBoost
                                    val cardAlpha = (1f - 0.28f * ar - 0.08f * ar * ar).coerceIn(0f, 1f)

                                    translationX = txDp.dp.toPx()
                                    translationY = tyDp.dp.toPx()
                                    rotationZ = rot
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = origin
                                    alpha = cardAlpha
                                    if (isCenterCard && config.focusDepthDp > 0f) {
                                        shadowElevation = (config.focusDepthDp * (1f - ar)).coerceAtLeast(0f).dp.toPx()
                                    }
                                },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Rewritten POV Azimuth & POV Pitch with constant angular spacing and virtual windowing.
 * Zero accordion overlap and zero per-frame card recomposition.
 */
@Composable
private fun PovCylinderLibraryStage(
    isVertical: Boolean,
    config: ArcLibraryConfig,
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    firstTapInstaPlay: Boolean,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: (String?) -> Unit,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    // Fixed angular spacing per slot (32°..48°) guarantees airy perspective regardless of track count!
    val spacingBoost = (if (isVertical) config.verticalSpacing else config.horizontalReach).coerceIn(0.55f, 1.85f)
    val stepDeg = (39f * spacingBoost).coerceIn(24f, 56f)
    val slotAnim = remember(items.size, isVertical) { Animatable(activeIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var settlingTarget by remember { mutableStateOf<Int?>(null) }

    // Natural smooth handheld camera shake damped exponentially with dt
    var shakeEnergy by remember { mutableFloatStateOf(0f) }
    var shakeTimeSec by remember { mutableFloatStateOf(0f) }
    var shakeX by remember { mutableFloatStateOf(0f) }
    var shakeY by remember { mutableFloatStateOf(0f) }
    var shakeRoll by remember { mutableFloatStateOf(0f) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    val baseRadiusDp = if (isVertical) 280f else 330f
    val radiusPx = with(density) { (baseRadiusDp * (0.72f + config.curvature * 0.28f)).dp.toPx() }
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val emitUiTick = LocalUiSoundTick.current
    val scope = rememberCoroutineScope()
    val latestItems by rememberUpdatedState(items)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestDeepPerf by rememberUpdatedState(deepPerf)
    val latestConfig by rememberUpdatedState(config)
    val slotStepPx = with(density) { (if (isVertical) 128f else 150f).dp.toPx() }

    LaunchedEffect(slotAnim, items.size) {
        snapshotFlow { slotAnim.value }.collect { onLiveScrollPos?.invoke(it) }
    }

    LaunchedEffect(slotAnim, items.size) {
        if (items.size > 1) {
            snapshotFlow { slotAnim.value.roundToInt() }
                .distinctUntilChanged()
                .drop(1)
                .collect { emitUiTick() }
        }
    }

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty() && settlingTarget != activeIndex) {
            settlingTarget = null
            val currentWrapped = wrapIndex(slotAnim.value.roundToInt(), items.size)
            if (currentWrapped != activeIndex) {
                val fromPos = slotAnim.value
                val target = shortestWrapTarget(fromPos, activeIndex, items.size)
                if (latestMotion.enabled && !latestDeepPerf) {
                    slotAnim.animateTo(
                        targetValue = target,
                        animationSpec = latestMotion.iceGlideKeyframes(
                            from = fromPos,
                            to = target,
                            baseMs = (440 + (abs(target - fromPos) * 55f).roundToInt()).coerceIn(420, 720),
                        ),
                    )
                } else {
                    slotAnim.snapTo(target)
                }
            }
        }
    }

    LaunchedEffect(motion.enabled, deepPerf) {
        if (!motion.enabled || deepPerf) {
            shakeEnergy = 0f
            shakeX = 0f
            shakeY = 0f
            shakeRoll = 0f
            return@LaunchedEffect
        }
        var lastNanos = 0L
        var prevSlot = slotAnim.value
        while (true) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos

                if (!latestMotion.enabled) {
                    shakeEnergy = 0f
                    shakeX = 0f
                    shakeY = 0f
                    shakeRoll = 0f
                    prevSlot = slotAnim.value
                    return@withFrameNanos
                }

                val slotSpeed = abs(slotAnim.value - prevSlot) / dt
                prevSlot = slotAnim.value
                val targetEnergy = (slotSpeed / 4.2f).coerceIn(0f, 1f)
                val alpha = 1f - exp(-10f * dt)
                shakeEnergy += (targetEnergy - shakeEnergy) * alpha
                if (shakeEnergy > 0.005f) {
                    shakeTimeSec += dt
                    val t = shakeTimeSec
                    shakeX = (sin(t * 7.1f) * 0.6f + sin(t * 14.3f + 0.9f) * 0.4f) * 3.0f * shakeEnergy
                    shakeY = (cos(t * 6.3f + 1.4f) * 0.6f + sin(t * 12.1f) * 0.4f) * 3.0f * shakeEnergy
                    shakeRoll = (sin(t * 5.2f + 0.5f) * 0.65f + cos(t * 10.7f) * 0.35f) * 0.95f * shakeEnergy
                } else {
                    shakeX = 0f
                    shakeY = 0f
                    shakeRoll = 0f
                }
            }
            if (shakeEnergy < 0.005f && slotAnim.value == prevSlot) {
                // Nothing moves, so sleep until the wheel turns again.
                shakeEnergy = 0f
                snapshotFlow { slotAnim.value }.first { it != prevSlot }
                lastNanos = 0L
            }
        }
    }

    val latestHeaderReadout by rememberUpdatedState(onHeaderReadout)
    LaunchedEffect(slotAnim, stepDeg) {
        snapshotFlow { ((((slotAnim.value * stepDeg).roundToInt() % 360) + 360) % 360) }
            .distinctUntilChanged()
            .collect { normDeg ->
                latestHeaderReadout(normDeg.toString().padStart(3, '0') + "°")
            }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipBelowHeader()
                .pointerInput(items.size, stepDeg, slotStepPx, isVertical) {
                    var startSlot = 0
                    var totalDrag = 0f
                    val velocityTracker = VelocityTracker()
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            settlingTarget = null
                            totalDrag = 0f
                            velocityTracker.resetTracking()
                            startSlot = slotAnim.value.roundToInt()
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { slotAnim.stop() }
                        },
                        onDrag = { change, drag ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val delta = (if (isVertical) drag.y else drag.x) * latestConfig.swipeSensitivity
                            totalDrag += delta
                            if (latestItems.size > 1) {
                                val stepDelta = computeSlotDragStep(delta, slotStepPx, latestScrollMode)
                                val candidate = slotAnim.value + stepDelta
                                val clamped = if (latestScrollMode == LibraryScrollMode.ONE_STEP) {
                                    val rel = candidate - startSlot
                                    if (abs(rel) > 0.72f) {
                                        val signDir = if (rel > 0f) 1f else -1f
                                        startSlot + signDir * (0.72f + app.dazzit.player.ui.theme.rubberBandPx(abs(rel) - 0.72f, 0.75f, 0.55f))
                                    } else {
                                        candidate
                                    }
                                } else {
                                    candidate
                                }
                                scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { slotAnim.snapTo(clamped) }
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            val list = latestItems
                            if (list.size > 1) {
                                val rawVel = if (isVertical) velocityTracker.calculateVelocity().y else velocityTracker.calculateVelocity().x
                                val vel = rawVel * latestConfig.swipeSensitivity
                                val fromPos = slotAnim.value
                                val snappedSlot = computeReleaseSlot(
                                    startSlot = startSlot,
                                    currentVal = fromPos,
                                    velocityPx = vel,
                                    totalDragPx = totalDrag,
                                    slotStepPx = slotStepPx,
                                    mode = latestScrollMode,
                                )
                                val targetIdx = wrapIndex(snappedSlot, list.size)
                                settlingTarget = targetIdx
                                onActiveIndexChange(targetIdx)
                                val initialSlotVel = (computeSlotDragStep(vel, slotStepPx, latestScrollMode)).coerceIn(-18f, 18f)
                                scope.launch {
                                    if (latestMotion.enabled && !latestDeepPerf) {
                                        slotAnim.animateTo(
                                            targetValue = snappedSlot.toFloat(),
                                            animationSpec = latestMotion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.36f),
                                            initialVelocity = initialSlotVel,
                                        )
                                    } else {
                                        slotAnim.snapTo(snappedSlot.toFloat())
                                    }
                                    if (settlingTarget == targetIdx) settlingTarget = null
                                }
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            val list = latestItems
                            if (list.size > 1) {
                                val fromPos = slotAnim.value
                                val snappedSlot = fromPos.roundToInt()
                                val targetIdx = wrapIndex(snappedSlot, list.size)
                                settlingTarget = targetIdx
                                onActiveIndexChange(targetIdx)
                                scope.launch {
                                    if (latestMotion.enabled && !latestDeepPerf) {
                                        slotAnim.animateTo(
                                            targetValue = snappedSlot.toFloat(),
                                            animationSpec = latestMotion.iceGlideKeyframes(
                                                from = fromPos,
                                                to = snappedSlot.toFloat(),
                                                baseMs = 380,
                                            ),
                                        )
                                    } else {
                                        slotAnim.snapTo(snappedSlot.toFloat())
                                    }
                                    if (settlingTarget == targetIdx) settlingTarget = null
                                }
                            }
                        },
                    )
                }
                .graphicsLayer {
                    translationX = shakeX.dp.toPx() + config.offsetXDp.dp.toPx()
                    translationY = shakeY.dp.toPx() + config.offsetYDp.dp.toPx()
                    rotationZ = shakeRoll
                }
                .testTag(if (isVertical) "default_pov_vertical" else "default_pov_horizontal"),
            contentAlignment = Alignment.Center,
        ) {
            if (config.showArcPath) {
                val pFirst = remember { Path() }
                val pSecond = remember { Path() }
                val dashedStroke = remember(density) {
                    with(density) {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 6.dp.toPx()), 0f)
                        Stroke(width = 1.dp.toPx(), pathEffect = dash)
                    }
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val sx = size.width / 390f
                    val sy = size.height / 760f
                    if (!isVertical) {
                        pFirst.rewind()
                        pFirst.moveTo(-30f * sx, 130f * sy)
                        pFirst.quadraticTo(195f * sx, 210f * sy, 420f * sx, 130f * sy)
                        pSecond.rewind()
                        pSecond.moveTo(-30f * sx, 560f * sy)
                        pSecond.quadraticTo(195f * sx, 480f * sy, 420f * sx, 560f * sy)
                        drawPath(pFirst, primaryColor.copy(alpha = 0.30f), style = dashedStroke)
                        drawPath(pSecond, secondaryColor.copy(alpha = 0.25f), style = dashedStroke)
                        drawLine(
                            color = primaryColor.copy(alpha = 0.45f),
                            start = Offset(195f * sx, 80f * sy),
                            end = Offset(195f * sx, 104f * sy),
                            strokeWidth = 1.5.dp.toPx(),
                        )
                    } else {
                        pFirst.rewind()
                        pFirst.moveTo(55f * sx, 40f * sy)
                        pFirst.quadraticTo(105f * sx, 380f * sy, 55f * sx, 720f * sy)
                        pSecond.rewind()
                        pSecond.moveTo(335f * sx, 40f * sy)
                        pSecond.quadraticTo(285f * sx, 380f * sy, 335f * sx, 720f * sy)
                        drawPath(pFirst, primaryColor.copy(alpha = 0.30f), style = dashedStroke)
                        drawPath(pSecond, secondaryColor.copy(alpha = 0.25f), style = dashedStroke)
                        drawLine(
                            color = primaryColor.copy(alpha = 0.45f),
                            start = Offset(28f * sx, 380f * sy),
                            end = Offset(48f * sx, 380f * sy),
                            strokeWidth = 1.5.dp.toPx(),
                        )
                    }
                }
            }

            val cardW = ((if (isVertical) config.cardWidthDp * 1.05f else config.cardWidthDp * 0.92f) * config.cardScale).dp
            val cardH = ((if (isVertical) config.cardLengthDp * 1.72f else config.cardLengthDp * 2.55f) * config.cardScale).dp
            val curPos by remember(slotAnim) { derivedStateOf { arcCompositionPosition(slotAnim.value) } }
            val virtualSlots = rememberVirtualSlots(curPos, items.size)

            for (virtualSlot in virtualSlots) {
                key(virtualSlot) {
                    val idx = wrapIndex(virtualSlot, items.size)
                    val item = items[idx]
                    val relNow = virtualSlot - curPos
                    val absNow = abs(relNow)
                    val isCentered = absNow < 0.45f
                    val isNear = absNow < 1.5f

                    ArcTrackCard(
                        item = item,
                        isCenter = isCentered,
                        isNear = isNear,
                        isVertical = false,
                        gradientStyle = config.gradientStyle,
                        artResolutionPx = config.artResolution.maxDimPx,
                        showGlow = config.showGlow,
                        focusElevationDp = if (isCentered) config.focusDepthDp else 0f,
                        onClick = {
                            val currentRel = virtualSlot - slotAnim.value
                            if (firstTapInstaPlay || abs(currentRel) < 0.35f) {
                                if (abs(currentRel) >= 0.35f) {
                                    onActiveIndexChange(idx)
                                }
                                onActivateItem(item)
                            } else {
                                settlingTarget = idx
                                onActiveIndexChange(idx)
                                scope.launch {
                                    if (motion.enabled && !deepPerf) {
                                        val fromPos = slotAnim.value
                                        slotAnim.animateTo(
                                            targetValue = virtualSlot.toFloat(),
                                            animationSpec = motion.iceGlideKeyframes(
                                                from = fromPos,
                                                to = virtualSlot.toFloat(),
                                                baseMs = 460,
                                            ),
                                        )
                                    } else {
                                        slotAnim.snapTo(virtualSlot.toFloat())
                                    }
                                    if (settlingTarget == idx) settlingTarget = null
                                }
                            }
                        },
                        onLongClick = onLongPressItem?.let { cb -> { cb(item) } },
                        modifier = Modifier
                            .size(cardW, cardH)
                            .zIndex(100f - absNow * 10f)
                            .graphicsLayer {
                                val r = virtualSlot - slotAnim.value
                                val relDeg = (r * stepDeg).coerceIn(-92f, 92f)
                                val absDeg = abs(relDeg)
                                val rad = relDeg * (PI.toFloat() / 180f)
                                val tx = if (isVertical) 0f else radiusPx * sin(rad)
                                val ty = if (isVertical) radiusPx * sin(rad) else 0f
                                val rotX = if (isVertical) relDeg * 0.72f else 0f
                                val rotY = if (isVertical) 0f else -relDeg * 0.72f
                                val focusBoost = (1f - min(abs(r), 1f)) * (config.focusScale - 1f)
                                val depthScale = (0.74f + 0.26f * cos(rad)).coerceIn(0.62f, 1.0f) + focusBoost
                                val cardAlpha = if (absDeg >= 88f) 0f else (1f - (absDeg / 92f) * 0.80f).coerceIn(0f, 1f)

                                translationX = tx
                                translationY = ty
                                rotationX = rotX
                                rotationY = rotY
                                scaleX = depthScale
                                scaleY = depthScale
                                cameraDistance = 13f * density.density
                                alpha = cardAlpha
                                if (isCentered && config.focusDepthDp > 0f) {
                                    shadowElevation = (config.focusDepthDp * (1f - abs(r))).coerceAtLeast(0f).dp.toPx()
                                }
                            }
                            .testTag("pov_card_${item.id}_$virtualSlot"),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArcTrackCard(
    item: LibraryBrowserItem,
    isCenter: Boolean,
    isNear: Boolean,
    isVertical: Boolean,
    gradientStyle: CardGradientStyle,
    artResolutionPx: Int,
    showGlow: Boolean,
    focusElevationDp: Float,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val shape = if (isCenter) RoundedCornerShape(14.dp) else RoundedCornerShape(10.dp)
    val primary = MaterialTheme.colorScheme.primary
    val borderColor = when {
        isCenter && showGlow -> primary
        isCenter -> primary.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val glowBorderWidth = if (isCenter && showGlow) 1.75.dp else 1.dp
    val titleColor = cardTitleColorForGradient(gradientStyle)
    val subtitleColor = cardSubtitleColorForGradient(gradientStyle)

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = if (isVertical) 80.dp else 110.dp)
            .then(
                if (isCenter && showGlow && focusElevationDp > 0f) {
                    Modifier.border(
                        width = glowBorderWidth,
                        color = borderColor,
                        shape = shape,
                    )
                } else {
                    Modifier.border(1.dp, borderColor, shape)
                },
            )
            .clip(shape)
            .spotlightAnchorBounds(item.primaryTrack.id)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .testTag("arc_card_${item.id}_${if (isCenter) 0 else if (isNear) 1 else 2}"),
    ) {
        LibraryCardArtworkLayer(
            uri = item.primaryTrack.uri,
            trackKey = item.id,
            contentDescription = if (isCenter) "${item.title} artwork" else null,
            gradientStyle = gradientStyle,
            resolutionPx = artResolutionPx,
            isHorizontalGradient = isVertical,
            isFocused = isCenter,
            shape = shape,
            coverUrl = item.primaryTrack.coverUrl,
            modifier = Modifier.matchParentSize(),
        )

        if (isCenter && showGlow) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(
                        width = 1.5.dp,
                        color = primary.copy(alpha = 0.48f),
                        shape = shape,
                    ),
            )
        }

        if (isCenter) {
            Column(
                modifier = Modifier
                    .align(if (isVertical) Alignment.CenterStart else Alignment.BottomStart)
                    .padding(if (isVertical) 16.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = titleColor,
                    maxLines = if (isVertical) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CodecChip(label = item.codecLabel, isHiRes = item.isHiRes)
                    Text(
                        text = if (isVertical) "${item.durationLabel}, ${item.bitrateLabel}" else item.durationLabel,
                        style = MonoSmStyle,
                        color = titleColor,
                        maxLines = 1,
                    )
                }
            }
        } else if (isNear) {
            Column(
                modifier = Modifier
                    .align(if (isVertical) Alignment.CenterStart else Alignment.BottomStart)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isVertical) "${item.subtitle}, ${item.durationLabel}" else item.subtitle,
                    style = MonoSmStyle,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun VerticalAzRail(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
    onLongPressSort: (() -> Unit)? = null,
    scrollPos: () -> Float = { activeIndex.toFloat() },
    showSortButton: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val emitUiTick = LocalUiSoundTick.current
    val density = LocalDensity.current
    val latestItems by rememberUpdatedState(items)
    val latestOnSelect by rememberUpdatedState(onSelectIndex)
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubbingYRatio by remember { mutableFloatStateOf(0f) }
    var lastDispatchedIdx by remember { mutableIntStateOf(-1) }
    var pendingJumpTargetIdx by remember { mutableIntStateOf(-1) }

    val itemLetters = remember(items) { items.map { it.letter } }
    val latestLetters by rememberUpdatedState(itemLetters)
    val rawLetters = remember(itemLetters) { itemLetters.distinct() }
    val latestScrollPos by rememberUpdatedState(scrollPos)
    val latestItemCount by rememberUpdatedState(items.size)
    val continuousIdx by remember {
        derivedStateOf {
            val size = latestItemCount
            if (size <= 0) 0
            else {
                val pos = latestScrollPos()
                val rounded = if (pos.isNaN()) 0 else pos.roundToInt()
                ((rounded % size) + size) % size
            }
        }
    }
    // Only a pending jump needs the exact position to restart its timeout as the list moves.
    val jumpPosition = if (pendingJumpTargetIdx >= 0 && !isScrubbing) scrollPos() else 0f
    LaunchedEffect(pendingJumpTargetIdx, jumpPosition, isScrubbing) {
        if (pendingJumpTargetIdx >= 0 && !isScrubbing) {
            if (kotlin.math.abs(jumpPosition - pendingJumpTargetIdx.toFloat()) <= 0.6f) {
                pendingJumpTargetIdx = -1
            } else {
                kotlinx.coroutines.delay(650L)
                pendingJumpTargetIdx = -1
            }
        }
    }
    val effectiveActiveIndex = if (items.isEmpty()) {
        0
    } else if (pendingJumpTargetIdx >= 0) {
        pendingJumpTargetIdx.coerceIn(0, items.lastIndex)
    } else {
        continuousIdx.coerceIn(0, items.lastIndex)
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(44.dp)
            .padding(vertical = 4.dp)
            .testTag("right_alphabet_scrollbar_column"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .width(44.dp)
                .testTag("right_alphabet_scrollbar"),
            contentAlignment = Alignment.TopCenter,
        ) {
            val trackHeightDp = maxHeight
            val shortRail = trackHeightDp < 260.dp
            val verticalInsetDp = 6.dp
            val fontScale = density.fontScale.coerceAtLeast(1f)
            val pillHeightDp = ((if (shortRail) 14f else 13f) * fontScale).dp
            val innerHeightPx = with(density) { (trackHeightDp - verticalInsetDp * 2).toPx() }.coerceAtLeast(1f)
            val pillHeightPx = with(density) { pillHeightDp.toPx() }
            // Allow fewer evenly spaced letters on short landscape/DAP screens so labels never collapse or overflow.
            val maxVisibleLetters = computeMaxVisibleRailLetters(
                trackHeightDp = trackHeightDp.value,
                fontScale = fontScale,
                verticalInsetDp = verticalInsetDp.value,
            )
            val visibleLetters = remember(rawLetters, maxVisibleLetters) {
                sampleAlphabetLetters(rawLetters, maxVisibleLetters)
            }
            val resolvedActiveLetter = remember(itemLetters, effectiveActiveIndex, visibleLetters, isScrubbing, scrubbingYRatio) {
                if (isScrubbing && visibleLetters.isNotEmpty()) {
                    val slotIdx = if (visibleLetters.size == 1) {
                        0
                    } else {
                        (scrubbingYRatio * (visibleLetters.size - 1)).roundToInt().coerceIn(0, visibleLetters.lastIndex)
                    }
                    visibleLetters[slotIdx]
                } else {
                    resolveActiveScrollbarLetter(itemLetters, effectiveActiveIndex, visibleLetters)
                }
            }
            val selectedSlotIdx = remember(resolvedActiveLetter, visibleLetters) {
                if (visibleLetters.isEmpty()) 0
                else visibleLetters.indexOf(resolvedActiveLetter).takeIf { it >= 0 } ?: visibleLetters.lastIndex
            }
            val targetFraction = if (visibleLetters.size <= 1) {
                0f
            } else if (isScrubbing) {
                scrubbingYRatio.coerceIn(0f, 1f)
            } else {
                (selectedSlotIdx.toFloat() / (visibleLetters.size - 1).toFloat()).coerceIn(0f, 1f)
            }
            val thumbFraction by animateFloatAsState(
                targetValue = targetFraction,
                animationSpec = if (isScrubbing || !motion.enabled) motion.tweenSpec(0) else motion.microSpringSpec(),
                label = "rightRailThumbFraction",
            )

            val thumbHeightDp = if (shortRail) 15.dp else 20.dp
            val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
            val travelPx = (innerHeightPx - thumbHeightPx).coerceAtLeast(1f)

            fun dispatchVerticalAtY(yPx: Float, isTap: Boolean) {
                val list = latestItems
                if (list.isEmpty()) return
                val curLetters = latestLetters
                val spanPx = (innerHeightPx - pillHeightPx).coerceAtLeast(1f)
                val normalized = ((yPx - pillHeightPx * 0.5f) / spanPx).coerceIn(0f, 1f)
                scrubbingYRatio = normalized
                val targetIdx = if (isTap && visibleLetters.isNotEmpty()) {
                    val slotIdx = if (visibleLetters.size == 1) {
                        0
                    } else {
                        (normalized * (visibleLetters.size - 1)).roundToInt().coerceIn(0, visibleLetters.lastIndex)
                    }
                    val tappedLetter = visibleLetters[slotIdx]
                    list.indexOfFirst { it.letter == tappedLetter }.takeIf { it >= 0 }
                        ?: computeVerticalScrubTargetIndex(yPx, innerHeightPx, curLetters, visibleLetters)
                } else {
                    computeVerticalScrubTargetIndex(yPx, innerHeightPx, curLetters, visibleLetters)
                }
                if (isTap || targetIdx != lastDispatchedIdx) {
                    lastDispatchedIdx = targetIdx
                    pendingJumpTargetIdx = targetIdx
                    emitUiTick()
                    latestOnSelect(targetIdx)
                }
            }

            // Visual slim track pill (width 28.dp) inside 44.dp touch corridor
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .width(28.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.90f))
                    .border(
                        width = 1.dp,
                        color = if (isScrubbing) MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f),
                        shape = CircleShape,
                    ),
            )

            // Full 44.dp touchable scrub area
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = verticalInsetDp)
                    .pointerInput(visibleLetters, innerHeightPx, items.size) {
                        detectTapGestures { offset ->
                            dispatchVerticalAtY(offset.y, isTap = true)
                        }
                    }
                    .pointerInput(visibleLetters, innerHeightPx, items.size) {
                        detectVerticalDragGestures(
                            onDragStart = { offset ->
                                isScrubbing = true
                                lastDispatchedIdx = -1
                                dispatchVerticalAtY(offset.y, isTap = false)
                            },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                dispatchVerticalAtY(change.position.y, isTap = false)
                            },
                            onDragEnd = { isScrubbing = false },
                            onDragCancel = { isScrubbing = false },
                        )
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                if (items.size > 1 && visibleLetters.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(0, (thumbFraction * travelPx).roundToInt()) }
                            .width(24.dp)
                            .height(thumbHeightDp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (isScrubbing) 0.30f else 0.16f))
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                shape = CircleShape,
                            )
                            .testTag("right_alphabet_thumb"),
                    )
                }

                Column(
                    modifier = Modifier.fillMaxHeight(),
                    verticalArrangement = if (visibleLetters.size == 1) Arrangement.Center else Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    visibleLetters.forEach { letter ->
                        val isSelected = letter == resolvedActiveLetter
                        Box(
                            modifier = Modifier
                                .size(width = 22.dp, height = pillHeightDp)
                                .clip(CircleShape)
                                .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .semantics { contentDescription = "Jump to $letter" }
                                .testTag("az_rail_$letter"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = letter.toString(),
                                style = MonoSmStyle,
                                maxLines = 1,
                                softWrap = false,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }

        if (showSortButton) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .applePressScale(0.92f)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .combinedClickable(
                        onClick = onToggleSort,
                        onLongClick = { onLongPressSort?.invoke() },
                    )
                    .testTag("library_sort_button"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Sort,
                    contentDescription = "Sort library (long press for options)",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun CodecChip(label: String, isHiRes: Boolean) {
    Text(
        text = label,
        style = MonoSmStyle,
        color = if (isHiRes) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (isHiRes) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

internal fun computeSlotDragStep(
    deltaPx: Float,
    slotStepPx: Float,
    mode: LibraryScrollMode,
): Float {
    val raw = -deltaPx / slotStepPx
    return when (mode) {
        LibraryScrollMode.EXPONENTIAL -> {
            val r = abs(raw)
            sign(raw) * (r + 0.55f * (exp(min(r * 2.4f, 2.2f)) - 1f))
        }
        LibraryScrollMode.LINEAR,
        LibraryScrollMode.FIXED,
        LibraryScrollMode.ONE_STEP,
        -> raw
    }
}

internal fun computeReleaseSlot(
    startSlot: Int,
    currentVal: Float,
    velocityPx: Float,
    totalDragPx: Float,
    slotStepPx: Float,
    mode: LibraryScrollMode,
): Int {
    return when (mode) {
        LibraryScrollMode.EXPONENTIAL -> {
            val speedSlots = abs(velocityPx) / slotStepPx
            val expCoast = if (speedSlots > 0.35f) {
                sign(velocityPx) * (exp(min(speedSlots * 0.25f, 2.3f)) - 1f) * 2.1f
            } else {
                0f
            }
            (currentVal - expCoast).roundToInt()
        }
        LibraryScrollMode.LINEAR -> {
            (currentVal - (velocityPx / slotStepPx) * 0.22f).roundToInt()
        }
        LibraryScrollMode.FIXED -> {
            if (abs(totalDragPx) < 18f) {
                startSlot
            } else {
                val moved = currentVal.roundToInt()
                if (moved != startSlot) moved else startSlot + (if (totalDragPx < 0f) 1 else -1)
            }
        }
        LibraryScrollMode.ONE_STEP -> {
            when {
                totalDragPx < -20f -> startSlot + 1
                totalDragPx > 20f -> startSlot - 1
                else -> startSlot
            }
        }
    }
}

/**
 * Only slot membership, centre/near labels and sibling draw order need composition. All three
 * stay constant between consecutive half slots. The layer and tap handlers use the live position.
 */
internal fun arcCompositionPosition(position: Float): Float {
    val half = floor(position * 2f) * 0.5f
    val fraction = position - half
    // Keep float ties in 10f - distance (and the exact midpoint with no focused card).
    if (fraction <= 0.000001f || fraction >= 0.499999f) return position
    return half + 0.25f
}

@Composable
private fun rememberVirtualSlots(scrollPos: Float, itemCount: Int): IntRange {
    // Keep the extra entering card only between slots, including when wrapping backwards.
    val low: Int
    val high: Int
    when {
        itemCount <= 1 -> {
            low = 0
            high = 0
        }
        itemCount == 2 -> {
            low = floor(scrollPos).toInt()
            high = low + 1
        }
        itemCount <= 4 -> {
            val center = scrollPos.roundToInt()
            low = center - 1
            high = center + 1
        }
        else -> {
            low = floor(scrollPos).toInt() - 2
            high = ceil(scrollPos).toInt() + 2
        }
    }
    return remember(low, high) { low..high }
}

internal fun shortestWrapTarget(currentPos: Float, targetIdx: Int, size: Int): Float {
    if (size <= 0) return 0f
    val mod = ((currentPos % size) + size) % size
    var diff = targetIdx - mod
    if (diff > size * 0.5f) diff -= size
    if (diff < -size * 0.5f) diff += size
    return currentPos + diff
}

internal fun wrapIndex(idx: Int, size: Int): Int {
    if (size <= 0) return 0
    return ((idx % size) + size) % size
}

/** Widest arc card that still fits once the focused card grows. */
internal fun arcCardWidthDp(wantedDp: Float, focusScale: Float, availableDp: Float): Float =
    wantedDp.coerceAtMost(availableDp / focusScale.coerceAtLeast(1f))

/** Tallest arc card that still fits once the focused card grows, but never too short for its text. */
internal fun arcCardHeightDp(wantedDp: Float, focusScale: Float, availableDp: Float): Float =
    wantedDp.coerceAtMost((availableDp / focusScale.coerceAtLeast(1f)).coerceAtLeast(96f))

/**
 * How far the focused card moves toward its anchored edge to stay centred.
 * It grows from that edge, so without this all of the growth would land on the other side.
 */
internal fun arcFocusInsetDp(widthDp: Float, focusScale: Float): Float = widthDp * (focusScale - 1f) / 2f

/** Cards slide under the letter strip, behind the bottom buttons and off the screen. Only the header stops them. */
private fun Modifier.clipBelowHeader() = drawWithContent {
    clipRect(left = -size.width, right = size.width * 2f, bottom = size.height * 4f) { this@drawWithContent.drawContent() }
}
