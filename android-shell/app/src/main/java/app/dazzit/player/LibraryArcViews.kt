package app.dazzit.player
// Adapted from the repository's XMB player at b4910cf.

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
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
 */
@Composable
internal fun DefaultLibraryView(
    style: DefaultLibraryStyle,
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (style) {
        DefaultLibraryStyle.DECK -> CardDeckLibraryStage(scrollMode,items,activeIndex,onActiveIndexChange,onActivateItem,onHeaderReadout,modifier)
        DefaultLibraryStyle.CLUSTER -> ClusterHoneycombStage(scrollMode,items,activeIndex,onActiveIndexChange,onActivateItem,onHeaderReadout,modifier)
        DefaultLibraryStyle.DOOR -> DoorFlipLibraryStage(scrollMode,items,activeIndex,onActiveIndexChange,onActivateItem,onHeaderReadout,modifier)
        DefaultLibraryStyle.WALL -> Wall3DLibraryStage(scrollMode,false,items,{},onActivateItem,onHeaderReadout,modifier=modifier)
        DefaultLibraryStyle.LIST -> JRiverDpadLibraryStage(items,Playback.uri?.toString(),onActivateItem,onToggleSort,onHeaderReadout,modifier)
        DefaultLibraryStyle.LEFT_ARC,
        DefaultLibraryStyle.RIGHT_ARC,
        -> VerticalArcLibraryStage(
            isRightAnchored = style == DefaultLibraryStyle.RIGHT_ARC,
            scrollMode = scrollMode,
            items = items,
            activeIndex = activeIndex,
            onActiveIndexChange = onActiveIndexChange,
            onActivateItem = onActivateItem,
            onToggleSort = onToggleSort,
            onHeaderReadout = { onHeaderReadout(null) },
            modifier = modifier,
        )

        DefaultLibraryStyle.TOP_ARC,
        DefaultLibraryStyle.BOTTOM_ARC,
        -> HorizontalArcLibraryStage(
            isBottomAnchored = style == DefaultLibraryStyle.BOTTOM_ARC,
            scrollMode = scrollMode,
            items = items,
            activeIndex = activeIndex,
            onActiveIndexChange = onActiveIndexChange,
            onActivateItem = onActivateItem,
            onToggleSort = onToggleSort,
            onHeaderReadout = { onHeaderReadout(null) },
            modifier = modifier,
        )

        DefaultLibraryStyle.POV_HORIZONTAL,
        DefaultLibraryStyle.POV_VERTICAL,
        -> PovCylinderLibraryStage(
            isVertical = style == DefaultLibraryStyle.POV_VERTICAL,
            scrollMode = scrollMode,
            items = items,
            activeIndex = activeIndex,
            onActiveIndexChange = onActiveIndexChange,
            onActivateItem = onActivateItem,
            onToggleSort = onToggleSort,
            onHeaderReadout = onHeaderReadout,
            modifier = modifier,
        )
    }
}

@Composable
private fun VerticalArcLibraryStage(
    isRightAnchored: Boolean,
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    val slotStepPx = with(density) { 108.dp.toPx() }
    val scope = rememberCoroutineScope()

    val scrollAnim = remember(items.size) { Animatable(activeIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }

    val motion = LocalDazzitMotion.current
    val latestSize by rememberUpdatedState(items.size)
    val latestOnIndex by rememberUpdatedState(onActiveIndexChange)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty()) {
            val currentWrapped = wrapIndex(scrollAnim.value.roundToInt(), items.size)
            if (currentWrapped != activeIndex) {
                val target = shortestWrapTarget(scrollAnim.value, activeIndex, items.size)
                if (latestMotion.enabled) {
                    scrollAnim.animateTo(
                        targetValue = target,
                        animationSpec = latestMotion.springSpec(
                            dampingRatio = 0.86f,
                            baseStiffness = 280f,
                        ),
                    )
                } else {
                    scrollAnim.snapTo(target)
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sx = size.width / 390f
            val sy = size.height / 760f
            val p1 = Path().apply {
                if (!isRightAnchored) {
                    moveTo(110f * sx, -20f * sy)
                    cubicTo(245f * sx, 200f * sy, 245f * sx, 560f * sy, 110f * sx, 780f * sy)
                } else {
                    moveTo(280f * sx, -20f * sy)
                    cubicTo(145f * sx, 200f * sy, 145f * sx, 560f * sy, 280f * sx, 780f * sy)
                }
            }
            val p2 = Path().apply {
                if (!isRightAnchored) {
                    moveTo(85f * sx, -20f * sy)
                    cubicTo(220f * sx, 200f * sy, 220f * sx, 560f * sy, 85f * sx, 780f * sy)
                } else {
                    moveTo(305f * sx, -20f * sy)
                    cubicTo(170f * sx, 200f * sy, 170f * sx, 560f * sy, 305f * sx, 780f * sy)
                }
            }
            drawPath(p1, primaryColor.copy(alpha = 0.30f), style = Stroke(width = 1.25.dp.toPx()))
            drawPath(p2, secondaryColor.copy(alpha = 0.24f), style = Stroke(width = 0.75.dp.toPx()))
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clipToBounds()
                    .pointerInput(items.size, slotStepPx) {
                        val velocityTracker = VelocityTracker()
                        var startSlot = 0
                        var totalDrag = 0f
                        detectVerticalDragGestures(
                            onDragStart = {
                                isDragging = true
                                totalDrag = 0f
                                velocityTracker.resetTracking()
                                startSlot = scrollAnim.value.roundToInt()
                                scope.launch { scrollAnim.stop() }
                            },
                            onVerticalDrag = { change, delta ->
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                totalDrag += delta
                                if (latestSize > 1) {
                                    val stepDelta = computeSlotDragStep(delta, slotStepPx, latestScrollMode)
                                    val candidate = scrollAnim.value + stepDelta
                                    val clamped = if (latestScrollMode == LibraryScrollMode.ONE_STEP) {
                                        candidate.coerceIn(startSlot - 1.1f, startSlot + 1.1f)
                                    } else {
                                        candidate
                                    }
                                    scope.launch { scrollAnim.snapTo(clamped) }
                                }
                            },
                            onDragEnd = {
                                isDragging = false
                                if (latestSize > 1) {
                                    val vy = velocityTracker.calculateVelocity().y
                                    val snappedSlot = computeReleaseSlot(
                                        startSlot = startSlot,
                                        currentVal = scrollAnim.value,
                                        velocityPx = vy,
                                        totalDragPx = totalDrag,
                                        slotStepPx = slotStepPx,
                                        mode = latestScrollMode,
                                    )
                                    val targetIdx = wrapIndex(snappedSlot, latestSize)
                                    latestOnIndex(targetIdx)
                                    scope.launch {
                                        if (latestMotion.enabled) {
                                            scrollAnim.animateTo(
                                                targetValue = snappedSlot.toFloat(),
                                                animationSpec = latestMotion.springSpec(
                                                    dampingRatio = 0.86f,
                                                    baseStiffness = 340f,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(snappedSlot.toFloat())
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                                if (latestSize > 1) {
                                    val snappedSlot = scrollAnim.value.roundToInt()
                                    latestOnIndex(wrapIndex(snappedSlot, latestSize))
                                    scope.launch {
                                        if (latestMotion.enabled) {
                                            scrollAnim.animateTo(
                                                targetValue = snappedSlot.toFloat(),
                                                animationSpec = latestMotion.springSpec(
                                                    dampingRatio = 0.86f,
                                                    baseStiffness = 340f,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(snappedSlot.toFloat())
                                        }
                                    }
                                }
                            },
                        )
                    }
                    .testTag("default_vertical_wheel"),
                contentAlignment = Alignment.Center,
            ) {
                val curPos = scrollAnim.value
                val virtualSlots = rememberVirtualSlots(curPos, items.size)
                val origin = if (isRightAnchored) TransformOrigin(1f, 0.5f) else TransformOrigin(0.5f, 0.5f)

                virtualSlots.forEach { virtualSlot ->
                    key(virtualSlot) {
                        val idx = wrapIndex(virtualSlot, items.size)
                        val item = items[idx]
                        val relNow = virtualSlot - scrollAnim.value
                        val absNow = abs(relNow)
                        val isCenterCard = absNow < 0.5f
                        val isNearCard = absNow < 1.5f

                        ArcTrackCard(
                            item = item,
                            isCenter = isCenterCard,
                            isNear = isNearCard,
                            isVertical = true,
                            onClick = {
                                val currentRel = virtualSlot - scrollAnim.value
                                onActivateItem(item)
                                if (abs(currentRel) >= 0.35f) {
                                    onActiveIndexChange(idx)
                                    scope.launch {
                                        if (motion.enabled) {
                                            scrollAnim.animateTo(
                                                targetValue = virtualSlot.toFloat(),
                                                animationSpec = motion.springSpec(
                                                    dampingRatio = 0.86f,
                                                    baseStiffness = 320f,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(virtualSlot.toFloat())
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(126.dp)
                                .zIndex(10f - absNow)
                                .graphicsLayer {
                                    val r = virtualSlot - scrollAnim.value
                                    val ar = abs(r)
                                    val tyDp = sign(r) * (114f * ar - 16f * ar * (ar - 1f).coerceAtLeast(0f))
                                    val shiftDp = (8.5f * ar * ar) * (if (isRightAnchored) 1f else -1f)
                                    val scale = (1f - 0.125f * ar).coerceIn(0.64f, 1f)
                                    val cardAlpha = (1f - 0.28f * ar - 0.08f * ar * ar).coerceIn(0f, 1f)

                                    translationY = tyDp.dp.toPx()
                                    translationX = shiftDp.dp.toPx()
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = origin
                                    alpha = cardAlpha
                                },
                        )
                    }
                }
            }

            VerticalAzRail(
                items = items,
                activeIndex = activeIndex,
                onSelectIndex = onActiveIndexChange,
                onToggleSort = onToggleSort,
            )
        }
    }
}

@Composable
private fun HorizontalArcLibraryStage(
    isBottomAnchored: Boolean,
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    val slotStepPx = with(density) { 156.dp.toPx() }
    val scope = rememberCoroutineScope()

    val scrollAnim = remember(items.size) { Animatable(activeIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }

    val motion = LocalDazzitMotion.current
    val latestSize by rememberUpdatedState(items.size)
    val latestOnIndex by rememberUpdatedState(onActiveIndexChange)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty()) {
            val currentWrapped = wrapIndex(scrollAnim.value.roundToInt(), items.size)
            if (currentWrapped != activeIndex) {
                val target = shortestWrapTarget(scrollAnim.value, activeIndex, items.size)
                if (latestMotion.enabled) {
                    scrollAnim.animateTo(
                        targetValue = target,
                        animationSpec = latestMotion.springSpec(
                            dampingRatio = 0.86f,
                            baseStiffness = 280f,
                        ),
                    )
                } else {
                    scrollAnim.snapTo(target)
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sx = size.width / 390f
            val sy = size.height / 760f
            val p1 = Path().apply {
                if (!isBottomAnchored) {
                    moveTo(-20f * sx, 145f * sy)
                    cubicTo(115f * sx, 310f * sy, 275f * sx, 310f * sy, 410f * sx, 145f * sy)
                } else {
                    moveTo(-20f * sx, 430f * sy)
                    cubicTo(115f * sx, 265f * sy, 275f * sx, 265f * sy, 410f * sx, 430f * sy)
                }
            }
            val p2 = Path().apply {
                if (!isBottomAnchored) {
                    moveTo(-20f * sx, 118f * sy)
                    cubicTo(115f * sx, 283f * sy, 275f * sx, 283f * sy, 410f * sx, 118f * sy)
                } else {
                    moveTo(-20f * sx, 457f * sy)
                    cubicTo(115f * sx, 292f * sy, 275f * sx, 292f * sy, 410f * sx, 457f * sy)
                }
            }
            drawPath(p1, primaryColor.copy(alpha = 0.30f), style = Stroke(width = 1.25.dp.toPx()))
            drawPath(p2, secondaryColor.copy(alpha = 0.24f), style = Stroke(width = 0.75.dp.toPx()))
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
                    .clipToBounds()
                    .pointerInput(items.size, slotStepPx) {
                        val velocityTracker = VelocityTracker()
                        var startSlot = 0
                        var totalDrag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                totalDrag = 0f
                                velocityTracker.resetTracking()
                                startSlot = scrollAnim.value.roundToInt()
                                scope.launch { scrollAnim.stop() }
                            },
                            onHorizontalDrag = { change, delta ->
                                change.consume()
                                velocityTracker.addPosition(change.uptimeMillis, change.position)
                                totalDrag += delta
                                if (latestSize > 1) {
                                    val stepDelta = computeSlotDragStep(delta, slotStepPx, latestScrollMode)
                                    val candidate = scrollAnim.value + stepDelta
                                    val clamped = if (latestScrollMode == LibraryScrollMode.ONE_STEP) {
                                        candidate.coerceIn(startSlot - 1.1f, startSlot + 1.1f)
                                    } else {
                                        candidate
                                    }
                                    scope.launch { scrollAnim.snapTo(clamped) }
                                }
                            },
                            onDragEnd = {
                                isDragging = false
                                if (latestSize > 1) {
                                    val vx = velocityTracker.calculateVelocity().x
                                    val snappedSlot = computeReleaseSlot(
                                        startSlot = startSlot,
                                        currentVal = scrollAnim.value,
                                        velocityPx = vx,
                                        totalDragPx = totalDrag,
                                        slotStepPx = slotStepPx,
                                        mode = latestScrollMode,
                                    )
                                    val targetIdx = wrapIndex(snappedSlot, latestSize)
                                    latestOnIndex(targetIdx)
                                    scope.launch {
                                        if (latestMotion.enabled) {
                                            scrollAnim.animateTo(
                                                targetValue = snappedSlot.toFloat(),
                                                animationSpec = latestMotion.springSpec(
                                                    dampingRatio = 0.86f,
                                                    baseStiffness = 340f,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(snappedSlot.toFloat())
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                isDragging = false
                                if (latestSize > 1) {
                                    val snappedSlot = scrollAnim.value.roundToInt()
                                    latestOnIndex(wrapIndex(snappedSlot, latestSize))
                                    scope.launch {
                                        if (latestMotion.enabled) {
                                            scrollAnim.animateTo(
                                                targetValue = snappedSlot.toFloat(),
                                                animationSpec = latestMotion.springSpec(
                                                    dampingRatio = 0.86f,
                                                    baseStiffness = 340f,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(snappedSlot.toFloat())
                                        }
                                    }
                                }
                            },
                        )
                    }
                    .testTag("default_horizontal_wheel"),
                contentAlignment = Alignment.Center,
            ) {
                val scaleFit = (maxWidth / 400.dp).coerceIn(0.75f, 1.15f)
                val baseW = (206f * scaleFit).dp
                val baseH = (272f * scaleFit).dp
                val curPos = scrollAnim.value
                val virtualSlots = rememberVirtualSlots(curPos, items.size)
                val origin = if (isBottomAnchored) TransformOrigin(0.5f, 1f) else TransformOrigin(0.5f, 0f)

                virtualSlots.forEach { virtualSlot ->
                    key(virtualSlot) {
                        val idx = wrapIndex(virtualSlot, items.size)
                        val item = items[idx]
                        val relNow = virtualSlot - scrollAnim.value
                        val absNow = abs(relNow)
                        val isCenterCard = absNow < 0.5f
                        val isNearCard = absNow < 1.5f

                        ArcTrackCard(
                            item = item,
                            isCenter = isCenterCard,
                            isNear = isNearCard,
                            isVertical = false,
                            onClick = {
                                val currentRel = virtualSlot - scrollAnim.value
                                onActivateItem(item)
                                if (abs(currentRel) >= 0.35f) {
                                    onActiveIndexChange(idx)
                                    scope.launch {
                                        if (motion.enabled) {
                                            scrollAnim.animateTo(
                                                targetValue = virtualSlot.toFloat(),
                                                animationSpec = motion.springSpec(
                                                    dampingRatio = 0.86f,
                                                    baseStiffness = 320f,
                                                ),
                                            )
                                        } else {
                                            scrollAnim.snapTo(virtualSlot.toFloat())
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .size(baseW, baseH)
                                .zIndex(10f - absNow)
                                .graphicsLayer {
                                    val r = virtualSlot - scrollAnim.value
                                    val ar = abs(r)
                                    val txDp = r * 158f * scaleFit - sign(r) * 18f * (ar - 1f).coerceAtLeast(0f) * scaleFit
                                    val arcCurve = 18f * ar + 6f * ar * ar
                                    val tyDp = if (isBottomAnchored) -10f + arcCurve else 10f - arcCurve
                                    val rot = r * (if (isBottomAnchored) 5.2f else -5.2f)
                                    val scale = (1f - 0.16f * ar - 0.02f * ar * ar).coerceIn(0.45f, 1f)
                                    val cardAlpha = (1f - 0.28f * ar - 0.08f * ar * ar).coerceIn(0f, 1f)

                                    translationX = txDp.dp.toPx()
                                    translationY = tyDp.dp.toPx()
                                    rotationZ = rot
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = origin
                                    alpha = cardAlpha
                                },
                        )
                    }
                }
            }

            HorizontalAzRail(
                items = items,
                activeIndex = activeIndex,
                onSelectIndex = onActiveIndexChange,
                onToggleSort = onToggleSort,
            )
        }
    }
}

@Composable
private fun PovCylinderLibraryStage(
    isVertical: Boolean,
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val slotCount = maxOf(items.size, 8)
    val stepDeg = 360f / slotCount
    var cameraAngle by remember(items.size, isVertical) { mutableFloatStateOf(activeIndex * stepDeg) }
    var targetAngle by remember(items.size, isVertical) { mutableFloatStateOf(activeIndex * stepDeg) }
    var isDragging by remember { mutableStateOf(false) }

    // Natural handheld camera shake energy when perspective rotates
    var shakeEnergy by remember { mutableFloatStateOf(0f) }
    var shakeTimeSec by remember { mutableFloatStateOf(0f) }
    var shakeX by remember { mutableFloatStateOf(0f) }
    var shakeY by remember { mutableFloatStateOf(0f) }
    var shakeRoll by remember { mutableFloatStateOf(0f) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    val radiusPx = with(density) { (if (isVertical) 290.dp else 345.dp).toPx() }
    val motion = LocalDazzitMotion.current
    val latestItems by rememberUpdatedState(items)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging) {
            val currentNearest = wrapIndex((cameraAngle / stepDeg).roundToInt(), items.size)
            if (currentNearest != activeIndex) {
                targetAngle = activeIndex * stepDeg
            }
        }
    }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        var prevAngle = cameraAngle
        while (true) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos

                if (!latestMotion.enabled) {
                    if (!isDragging) cameraAngle = targetAngle
                    shakeEnergy = 0f
                    shakeX = 0f
                    shakeY = 0f
                    shakeRoll = 0f
                    prevAngle = cameraAngle
                    return@withFrameNanos
                }

                if (!isDragging) {
                    val diff = targetAngle - cameraAngle
                    if (abs(diff) > 0.08f) {
                        val blend = (0.18f * latestMotion.clampedSpeed).coerceIn(0.08f, 0.55f)
                        cameraAngle += diff * blend
                    } else if (diff != 0f) {
                        cameraAngle = targetAngle
                    }
                }

                val angSpeed = abs(cameraAngle - prevAngle) / dt
                prevAngle = cameraAngle
                val targetEnergy = (angSpeed / 160f).coerceIn(0f, 1f)
                shakeEnergy += (targetEnergy - shakeEnergy) * 0.14f
                if (shakeEnergy > 0.005f) {
                    shakeTimeSec += dt
                    val t = shakeTimeSec
                    shakeX = (sin(t * 7.1f) * 0.6f + sin(t * 14.3f + 0.9f) * 0.4f) * 3.5f * shakeEnergy
                    shakeY = (cos(t * 6.3f + 1.4f) * 0.6f + sin(t * 12.1f) * 0.4f) * 3.5f * shakeEnergy
                    shakeRoll = (sin(t * 5.2f + 0.5f) * 0.65f + cos(t * 10.7f) * 0.35f) * 1.1f * shakeEnergy
                } else {
                    shakeX = 0f
                    shakeY = 0f
                    shakeRoll = 0f
                }
            }
        }
    }

    val normDeg = ((cameraAngle.roundToInt() % 360) + 360) % 360
    LaunchedEffect(normDeg) {
        onHeaderReadout(String.format("%03d°", normDeg))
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
                .pointerInput(stepDeg) {
                var startAngle = cameraAngle
                var totalDrag = 0f
                val velocityTracker = VelocityTracker()
                detectDragGestures(
                    onDragStart = {
                        isDragging = true
                        startAngle = cameraAngle
                        totalDrag = 0f
                        velocityTracker.resetTracking()
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val delta = if (isVertical) drag.y else drag.x
                        totalDrag += delta
                        val boosted = if (latestScrollMode == LibraryScrollMode.EXPONENTIAL) {
                            delta * (1f + (exp(min(abs(delta) / 28f, 1.8f)) - 1f) * 0.55f)
                        } else {
                            delta
                        }
                        cameraAngle += boosted * 0.28f
                        if (latestScrollMode == LibraryScrollMode.ONE_STEP) {
                            cameraAngle = cameraAngle.coerceIn(startAngle - stepDeg * 1.05f, startAngle + stepDeg * 1.05f)
                        }
                        targetAngle = cameraAngle
                    },
                    onDragEnd = {
                        isDragging = false
                        val vel = if (isVertical) velocityTracker.calculateVelocity().y else velocityTracker.calculateVelocity().x
                        val snapped = when (latestScrollMode) {
                            LibraryScrollMode.EXPONENTIAL -> {
                                val expAngle = if (abs(vel) > 120f) {
                                    sign(vel) * (exp(min(abs(vel) / 480f, 2.2f)) - 1f) * stepDeg * 1.9f
                                } else 0f
                                ((cameraAngle + expAngle) / stepDeg).roundToInt() * stepDeg
                            }
                            LibraryScrollMode.LINEAR -> {
                                ((cameraAngle + vel * 0.12f * 0.28f) / stepDeg).roundToInt() * stepDeg
                            }
                            LibraryScrollMode.FIXED -> {
                                (cameraAngle / stepDeg).roundToInt() * stepDeg
                            }
                            LibraryScrollMode.ONE_STEP -> {
                                val baseSlot = (startAngle / stepDeg).roundToInt()
                                val stepDir = when {
                                    totalDrag > 22f -> 1
                                    totalDrag < -22f -> -1
                                    else -> 0
                                }
                                (baseSlot + stepDir) * stepDeg
                            }
                        }
                        targetAngle = snapped
                        val list = latestItems
                        if (list.isNotEmpty()) {
                            onActiveIndexChange(wrapIndex((snapped / stepDeg).roundToInt(), list.size))
                        }
                    },
                    onDragCancel = { isDragging = false },
                )
            }
            .graphicsLayer {
                translationX = shakeX.dp.toPx()
                translationY = shakeY.dp.toPx()
                rotationZ = shakeRoll
            }
            .testTag(if (isVertical) "default_pov_vertical" else "default_pov_horizontal"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sx = size.width / 390f
            val sy = size.height / 760f
            val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 6.dp.toPx()), 0f)
            if (!isVertical) {
                val pTop = Path().apply {
                    moveTo(-30f * sx, 130f * sy)
                    quadraticTo(195f * sx, 210f * sy, 420f * sx, 130f * sy)
                }
                val pBot = Path().apply {
                    moveTo(-30f * sx, 560f * sy)
                    quadraticTo(195f * sx, 480f * sy, 420f * sx, 560f * sy)
                }
                drawPath(pTop, primaryColor.copy(alpha = 0.30f), style = Stroke(width = 1.dp.toPx(), pathEffect = dash))
                drawPath(pBot, secondaryColor.copy(alpha = 0.25f), style = Stroke(width = 1.dp.toPx(), pathEffect = dash))
                drawLine(
                    color = primaryColor.copy(alpha = 0.45f),
                    start = Offset(195f * sx, 80f * sy),
                    end = Offset(195f * sx, 104f * sy),
                    strokeWidth = 1.5.dp.toPx(),
                )
            } else {
                val pLeft = Path().apply {
                    moveTo(55f * sx, 40f * sy)
                    quadraticTo(105f * sx, 380f * sy, 55f * sx, 720f * sy)
                }
                val pRight = Path().apply {
                    moveTo(335f * sx, 40f * sy)
                    quadraticTo(285f * sx, 380f * sy, 335f * sx, 720f * sy)
                }
                drawPath(pLeft, primaryColor.copy(alpha = 0.30f), style = Stroke(width = 1.dp.toPx(), pathEffect = dash))
                drawPath(pRight, secondaryColor.copy(alpha = 0.25f), style = Stroke(width = 1.dp.toPx(), pathEffect = dash))
                drawLine(
                    color = primaryColor.copy(alpha = 0.45f),
                    start = Offset(28f * sx, 380f * sy),
                    end = Offset(48f * sx, 380f * sy),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
        }

        val cardW = if (isVertical) 290.dp else 244.dp
        val cardH = if (isVertical) 220.dp else 332.dp

        // Keep stable slotIdx keys in ascending order; zIndex controls depth sorting without reordering Compose slots.
        for (slotIdx in 0 until slotCount) {
            key(slotIdx) {
                val relDeg = normalizeDeg(slotIdx * stepDeg - cameraAngle)
                val absDeg = abs(relDeg)
                if (absDeg < 110f) {
                    val item = items[wrapIndex(slotIdx, items.size)]
                    val rad = relDeg * (PI.toFloat() / 180f)
                    val tx = if (isVertical) 0f else radiusPx * sin(rad)
                    val ty = if (isVertical) radiusPx * sin(rad) else 0f
                    val rotX = if (isVertical) relDeg else 0f
                    val rotY = if (isVertical) 0f else -relDeg
                    val depthScale = (0.76f + 0.24f * cos(rad)).coerceIn(0.68f, 1.0f)
                    val cardAlpha = (1f - (absDeg / 105f) * 0.82f).coerceIn(0.18f, 1f)
                    val isCentered = absDeg < 18f

                    Box(
                        modifier = Modifier
                            .size(cardW, cardH)
                            .zIndex(100f - absDeg)
                            .graphicsLayer {
                                translationX = tx
                                translationY = ty
                                rotationX = rotX
                                rotationY = rotY
                                scaleX = depthScale
                                scaleY = depthScale
                                cameraDistance = 12f * density.density
                                alpha = cardAlpha
                            }
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(
                                width = if (isCentered) 1.5.dp else 1.dp,
                                color = if (isCentered) primaryColor else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable {
                                onActivateItem(item)
                                if (!isCentered) {
                                    targetAngle = cameraAngle + relDeg
                                    onActiveIndexChange(wrapIndex(slotIdx, items.size))
                                }
                            }
                            .testTag("pov_card_${item.id}_$slotIdx"),
                    ) {
                        StitchTrackArtwork(
                            uri = item.primaryTrack.uri,
                            contentDescription = "${item.title} artwork",
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.20f),
                                        0.5f to MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                        1.0f to MaterialTheme.colorScheme.surface,
                                    ),
                                ),
                        )
                        if (isCentered) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    modifier = Modifier.padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CodecChip(label = item.codecLabel, isHiRes = item.isHiRes)
                                    Text(
                                        text = item.durationLabel,
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        HorizontalAzRail(
            items = items,
            activeIndex = activeIndex,
            onSelectIndex = onActiveIndexChange,
            onToggleSort = onToggleSort,
        )
    }
}

@Composable
private fun ArcTrackCard(
    item: LibraryBrowserItem,
    isCenter: Boolean,
    isNear: Boolean,
    isVertical: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = if (isCenter) RoundedCornerShape(12.dp) else RoundedCornerShape(8.dp)
    val borderColor = if (isCenter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = if (isVertical) 96.dp else 120.dp)
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .testTag("arc_card_${item.id}_${if (isCenter) 0 else if (isNear) 1 else 2}"),
    ) {
        StitchTrackArtwork(
            uri = item.primaryTrack.uri,
            contentDescription = if (isCenter) "${item.title} artwork" else null,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    when {
                        isCenter && isVertical -> Brush.horizontalGradient(
                            0.0f to MaterialTheme.colorScheme.surface,
                            0.55f to MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                            1.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.40f),
                        )
                        isCenter && !isVertical -> Brush.verticalGradient(
                            0.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.20f),
                            0.55f to MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
                            1.0f to MaterialTheme.colorScheme.surface,
                        )
                        isNear && isVertical -> Brush.horizontalGradient(
                            0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                            1f to MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        )
                        isNear && !isVertical -> Brush.verticalGradient(
                            0.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.40f),
                            0.5f to MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                            1.0f to MaterialTheme.colorScheme.surface,
                        )
                        else -> Brush.verticalGradient(
                            0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            1f to MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        )
                    },
                ),
        )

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
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (isVertical) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        text = if (isVertical) "${item.durationLabel} · ${item.bitrateLabel}" else item.durationLabel,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurface,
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
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isVertical) "${item.subtitle} · ${item.durationLabel}" else item.subtitle,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun VerticalAzRail(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
) {
    val letters = remember(items) { items.map { it.letter }.distinct() }
    val activeLetter = items.getOrNull(activeIndex)?.letter

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f,fill=false)
                .clip(CircleShape)
                .verticalScroll(rememberScrollState())
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .padding(horizontal = 4.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            letters.forEach { letter ->
                val isSelected = letter == activeLetter
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable {
                            val found = items.indexOfFirst { it.letter == letter }
                            if (found >= 0) onSelectIndex(found)
                        }
                        .semantics { contentDescription = "Jump to $letter" }
                        .testTag("az_rail_$letter"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = letter.toString(),
                        style = MonoSmStyle,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .applePressScale(0.92f)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .clickable(onClick = onToggleSort)
                .testTag("library_sort_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.List,
                contentDescription = "Sort library",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun HorizontalAzRail(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
) {
    val letters = remember(items) { items.map { it.letter }.distinct() }
    val activeLetter = items.getOrNull(activeIndex)?.letter

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(CircleShape)
                .horizontalScroll(rememberScrollState())
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            letters.forEach { letter ->
                val isSelected = letter == activeLetter
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable {
                            val found = items.indexOfFirst { it.letter == letter }
                            if (found >= 0) onSelectIndex(found)
                        }
                        .semantics { contentDescription = "Jump to $letter" }
                        .testTag("az_rail_$letter"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = letter.toString(),
                        style = MonoSmStyle,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .applePressScale(0.92f)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                .clickable(onClick = onToggleSort)
                .testTag("library_sort_button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.List,
                contentDescription = "Sort library",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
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

private fun computeSlotDragStep(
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

private fun computeReleaseSlot(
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

private fun rememberVirtualSlots(scrollPos: Float, itemCount: Int): List<Int> {
    if (itemCount <= 1) return listOf(0)
    if (itemCount == 2) {
        val base = floor(scrollPos).toInt()
        return listOf(base, base + 1)
    }
    if (itemCount <= 4) {
        val center = scrollPos.roundToInt()
        return listOf(center - 1, center, center + 1)
    }
    val low = floor(scrollPos).toInt() - 2
    val high = ceil(scrollPos).toInt() + 2
    return (low..high).toList()
}

private fun shortestWrapTarget(currentPos: Float, targetIdx: Int, size: Int): Float {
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

private fun normalizeDeg(deg: Float): Float {
    return ((((deg + 180f) % 360f) + 360f) % 360f) - 180f
}

internal enum class LibraryScrollMode { ONE_STEP, EXPONENTIAL, LINEAR, FIXED }
internal enum class DefaultLibraryStyle(val label:String) {
    LEFT_ARC("Left orbit"), RIGHT_ARC("Right orbit"), TOP_ARC("Top orbit"),
    BOTTOM_ARC("Bottom orbit"), POV_HORIZONTAL("POV orbit"), POV_VERTICAL("POV vertical"),
    DECK("Card deck"), CLUSTER("Cluster"), DOOR("Door flip"), WALL("3D wall"), LIST("List")
}

internal class LibraryBrowserItem(val primaryTrack: MusicLibrary.Song) {
    val id = primaryTrack.uri.toString()
    val title = primaryTrack.title
    val letter = title.take(1).uppercase()
    private val parts = primaryTrack.detail.split(" · ")
    val durationLabel = parts.lastOrNull { ':' in it }.orEmpty()
    val bitrateLabel = parts.firstOrNull { it.endsWith(" Hz") }.orEmpty()
    val subtitle = parts.firstOrNull { it != durationLabel && it != bitrateLabel }.orEmpty()
    val codecLabel = primaryTrack.file.substringAfterLast('.', "Audio").uppercase()
    val isHiRes = parts.any { it == "24 bit" || it == "32 bit" }
}
