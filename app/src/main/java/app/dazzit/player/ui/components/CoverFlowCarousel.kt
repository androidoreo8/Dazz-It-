package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.runtime.snapshotFlow
import app.dazzit.player.data.CardGradientStyle
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Shared 3D Cover Flow carousel with inward-angled side covers and soft floor reflections.
 * Used by both [LibraryTheme.COVER_FLOW] and [PlayerUiStyle.COVERFLOW].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CoverFlowCarousel(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    config: CoverFlowConfig,
    scrollMode: LibraryScrollMode,
    onActiveIndexChange: (Int) -> Unit,
    onItemClick: (Int, LibraryBrowserItem) -> Unit,
    modifier: Modifier = Modifier,
    itemTagPrefix: String = "coverflow_item",
    enableUiSoundTick: Boolean = true,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onItemLongPress: ((Int, LibraryBrowserItem) -> Unit)? = null,
    centerCover: Boolean = false,
    centerOverlay: (@Composable () -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val safeConfig = config.clamped()
    val safeActive = activeIndex.coerceIn(0, items.lastIndex)
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val emitUiTick = LocalUiSoundTick.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val animIdx = remember { Animatable(safeActive.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var liveDragPos by remember { mutableFloatStateOf(safeActive.toFloat()) }
    var settlingTarget by remember { mutableStateOf<Int?>(null) }
    var dragAccumPx by remember { mutableFloatStateOf(0f) }
    var startDragIndex by remember { mutableFloatStateOf(safeActive.toFloat()) }

    val latestSize by rememberUpdatedState(items.size)
    val latestActive by rememberUpdatedState(safeActive)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestDeepPerf by rememberUpdatedState(deepPerf)
    val latestOnChange by rememberUpdatedState(onActiveIndexChange)
    val latestSensitivity by rememberUpdatedState(safeConfig.swipeSensitivity)

    LaunchedEffect(animIdx, items.size) {
        snapshotFlow { if (isDragging) liveDragPos else animIdx.value }.collect { onLiveScrollPos?.invoke(it) }
    }

    LaunchedEffect(animIdx, items.size, enableUiSoundTick) {
        if (enableUiSoundTick && items.size > 1) {
            snapshotFlow {
                val p = if (isDragging) liveDragPos else animIdx.value
                p.roundToInt().coerceIn(0, items.lastIndex)
            }
                .distinctUntilChanged()
                .drop(1)
                .collect { emitUiTick() }
        }
    }

    LaunchedEffect(safeActive, motion.enabled, deepPerf, items.size) {
        if (!isDragging && settlingTarget != safeActive && abs(animIdx.value - safeActive.toFloat()) > 0.004f) {
            settlingTarget = null
            if (motion.enabled && !deepPerf) {
                val fromPos = animIdx.value
                animIdx.animateTo(
                    targetValue = safeActive.toFloat(),
                    animationSpec = motion.iceGlideKeyframes(
                        from = fromPos,
                        to = safeActive.toFloat(),
                        baseMs = (440 + (abs(safeActive - fromPos) * 55f).roundToInt()).coerceIn(420, 740),
                    ),
                )
            } else {
                animIdx.snapTo(safeActive.toFloat())
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        val adaptiveSizeDp: Dp = min(
            safeConfig.coverSizeDp,
            min(maxWidth.value * 0.56f, maxHeight.value * 0.64f),
        ).coerceAtLeast(108f).dp
        val reflectionHeightDp = adaptiveSizeDp * 0.34f
        val showReflection = safeConfig.showReflection && safeConfig.reflectionAlpha > 0.01f
        // Only the player centres the sleeve itself. The library centres the whole column.
        val offsetY = if (centerCover && showReflection) {
            minOf(reflectionHeightDp + 2.dp, (maxHeight - adaptiveSizeDp).coerceAtLeast(0.dp)) / 2
        } else 0.dp
        val coverPx = with(density) { adaptiveSizeDp.toPx() }
        val stepPx = (coverPx * 0.54f * safeConfig.sideSpacing).coerceAtLeast(48f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items.size, stepPx) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            val currentPos = animIdx.value
                            isDragging = true
                            settlingTarget = null
                            liveDragPos = currentPos
                            dragAccumPx = 0f
                            startDragIndex = currentPos
                            tracker.resetTracking()
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { animIdx.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val count = latestSize
                            if (count <= 0) return@detectHorizontalDragGestures
                            val last = (count - 1).toFloat()
                            val sensDrag = dragAmount * latestSensitivity
                            dragAccumPx += sensDrag
                            liveDragPos = when (latestScrollMode) {
                                LibraryScrollMode.ONE_STEP -> {
                                    val nudge = (-dragAccumPx / (stepPx * 1.4f)).coerceIn(-0.48f, 0.48f)
                                    (startDragIndex + nudge).coerceIn(0f, last)
                                }
                                LibraryScrollMode.EXPONENTIAL -> {
                                    val mag = abs(sensDrag)
                                    val boost = 1f + (mag / 48f).coerceIn(0f, 1.4f)
                                    val raw = liveDragPos - (sensDrag * boost) / stepPx
                                    when {
                                        raw < 0f -> -app.dazzit.player.ui.theme.rubberBandPx(-raw, 0.72f, 0.55f)
                                        raw > last -> last + app.dazzit.player.ui.theme.rubberBandPx(raw - last, 0.72f, 0.55f)
                                        else -> raw
                                    }
                                }
                                LibraryScrollMode.LINEAR,
                                LibraryScrollMode.FIXED,
                                -> {
                                    val raw = liveDragPos - sensDrag / stepPx
                                    when {
                                        raw < 0f -> -app.dazzit.player.ui.theme.rubberBandPx(-raw, 0.72f, 0.55f)
                                        raw > last -> last + app.dazzit.player.ui.theme.rubberBandPx(raw - last, 0.72f, 0.55f)
                                        else -> raw
                                    }
                                }
                            }
                        },
                        onDragEnd = {
                            val count = latestSize
                            if (count <= 0) {
                                isDragging = false
                                return@detectHorizontalDragGestures
                            }
                            val last = count - 1
                            val vx = tracker.calculateVelocity().x * latestSensitivity
                            val fromPos = liveDragPos
                            val target = when (latestScrollMode) {
                                LibraryScrollMode.ONE_STEP -> {
                                    val dir = when {
                                        dragAccumPx < -32f || vx < -320f -> 1
                                        dragAccumPx > 32f || vx > 320f -> -1
                                        else -> 0
                                    }
                                    (latestActive + dir).coerceIn(0, last)
                                }
                                LibraryScrollMode.FIXED -> {
                                    fromPos.roundToInt().coerceIn(0, last)
                                }
                                LibraryScrollMode.LINEAR -> {
                                    val speedSlots = abs(vx) / stepPx
                                    val throwSlots = -sign(vx) * (speedSlots * 0.22f)
                                    (fromPos + throwSlots).roundToInt().coerceIn(0, last)
                                }
                                LibraryScrollMode.EXPONENTIAL -> {
                                    val speedSlots = abs(vx) / stepPx
                                    val throwSlots = -sign(vx) * (speedSlots * 0.26f + speedSlots.pow(1.42f) * 0.055f)
                                    (fromPos + throwSlots).roundToInt().coerceIn(0, last)
                                }
                            }
                            settlingTarget = target
                            isDragging = false
                            latestOnChange(target)
                            val initialSlotVel = (-vx / stepPx).coerceIn(-18f, 18f)
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                animIdx.snapTo(fromPos)
                                if (latestMotion.enabled && !latestDeepPerf) {
                                    animIdx.animateTo(
                                        targetValue = target.toFloat(),
                                        animationSpec = latestMotion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.36f),
                                        initialVelocity = initialSlotVel,
                                    )
                                } else {
                                    animIdx.snapTo(target.toFloat())
                                }
                                if (settlingTarget == target) settlingTarget = null
                            }
                        },
                        onDragCancel = {
                            val fromPos = liveDragPos
                            val target = fromPos.roundToInt().coerceIn(0, (latestSize - 1).coerceAtLeast(0))
                            settlingTarget = target
                            isDragging = false
                            latestOnChange(target)
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                                animIdx.snapTo(fromPos)
                                if (latestMotion.enabled && !latestDeepPerf) {
                                    animIdx.animateTo(
                                        targetValue = target.toFloat(),
                                        animationSpec = latestMotion.smoothSpringSpec(),
                                    )
                                } else {
                                    animIdx.snapTo(target.toFloat())
                                }
                                if (settlingTarget == target) settlingTarget = null
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val centerIdx by remember(items.size) {
                derivedStateOf {
                    val cur = if (isDragging) liveDragPos else animIdx.value
                    cur.roundToInt().coerceIn(0, items.lastIndex)
                }
            }
            val minSlot = max(0, centerIdx - 5)
            val maxSlot = min(items.lastIndex, centerIdx + 5)
            // Symmetric 3D CoverFlow placement: side covers recede inward toward center
            val centerGap = coverPx * 0.56f * safeConfig.sideSpacing
            val outerStep = coverPx * 0.30f * safeConfig.sideSpacing
            val offsetYPx = with(density) { offsetY.toPx() }
            val centerShape = remember { RoundedCornerShape(10.dp) }
            val sideShape = remember { RoundedCornerShape(8.dp) }
            val reflectionShape = remember { RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp) }
            val bgSurface = MaterialTheme.colorScheme.surface
            val reflectionFade = remember(bgSurface) {
                Brush.verticalGradient(
                    0.0f to bgSurface.copy(alpha = 0.25f),
                    0.62f to bgSurface.copy(alpha = 0.88f),
                    1.0f to bgSurface,
                )
            }

            for (idx in minSlot..maxSlot) {
                val item = items[idx]
                key(idx, item.id) {
                    val distSlots = abs(idx - centerIdx)
                    val isCenter = distSlots == 0
                    val zOrder = 50f - distSlots * 5f
                    val shape = if (isCenter) centerShape else sideShape

                    Column(
                        modifier = Modifier
                            .zIndex(zOrder)
                            .graphicsLayer {
                                val cur = if (isDragging) liveDragPos else animIdx.value
                                val rel = idx - cur
                                val absRel = abs(rel)
                                val offsetX = when {
                                    absRel <= 1f -> rel * centerGap
                                    else -> sign(rel) * (centerGap + (absRel - 1f) * outerStep)
                                }
                                val tiltDeg = -sign(rel) * (min(absRel, 1.0f) * safeConfig.sideTiltDeg +
                                    ((absRel - 1f).coerceAtLeast(0f)) * 4f).coerceIn(0f, 78f)
                                val coverScale = if (absRel < 1f) {
                                    1.0f - absRel * 0.24f
                                } else {
                                    (0.76f - (absRel - 1f) * 0.045f).coerceIn(0.56f, 0.76f)
                                }
                                val itemAlpha = (1f - ((absRel - 3.6f).coerceAtLeast(0f) / 1.4f)).coerceIn(0f, 1f)
                                translationX = offsetX
                                translationY = offsetYPx
                                rotationY = if (absRel < 0.01f) 0f else tiltDeg
                                scaleX = coverScale
                                scaleY = coverScale
                                alpha = itemAlpha
                                cameraDistance = 12f * density.density
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(adaptiveSizeDp)
                                .clip(shape)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(
                                    width = if (isCenter && safeConfig.showGlow) 1.5.dp else 0.75.dp,
                                    color = if (isCenter && safeConfig.showGlow) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                    },
                                    shape = shape,
                                )
                                .spotlightAnchorBounds(item.primaryTrack.id)
                                .combinedClickable(
                                    onClick = { onItemClick(idx, item) },
                                    onLongClick = onItemLongPress?.let { cb -> { cb(idx, item) } },
                                )
                                .testTag("${itemTagPrefix}_$idx"),
                        ) {
                            if (safeConfig.gradientStyle == CardGradientStyle.DEFAULT) {
                                StitchTrackArtwork(
                                    uri = item.primaryTrack.uri,
                                    coverUrl = item.primaryTrack.coverUrl,
                                    contentDescription = "${item.title} artwork",
                                    maxDimPx = safeConfig.artResolution.maxDimPx,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                LibraryCardArtworkLayer(
                                    uri = item.primaryTrack.uri,
                                    trackKey = item.id,
                                    contentDescription = "${item.title} artwork",
                                    gradientStyle = safeConfig.gradientStyle,
                                    resolutionPx = safeConfig.artResolution.maxDimPx,
                                    isHorizontalGradient = false,
                                    isFocused = isCenter,
                                    shape = shape,
                                    coverUrl = item.primaryTrack.coverUrl,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            if (idx == safeActive) centerOverlay?.invoke()
                        }

                        if (showReflection) {
                            Box(
                                modifier = Modifier
                                    .size(width = adaptiveSizeDp, height = reflectionHeightDp)
                                    .clip(reflectionShape)
                                    .clipToBounds(),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(adaptiveSizeDp)
                                        .graphicsLayer {
                                            scaleY = -1f
                                            alpha = safeConfig.reflectionAlpha
                                        },
                                ) {
                                    StitchTrackArtwork(
                                        uri = item.primaryTrack.uri,
                                        coverUrl = item.primaryTrack.coverUrl,
                                        contentDescription = null,
                                        maxDimPx = min(180, if (safeConfig.artResolution.maxDimPx == 0) 180 else safeConfig.artResolution.maxDimPx),
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(reflectionFade),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
