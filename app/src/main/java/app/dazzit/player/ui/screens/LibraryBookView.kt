package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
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
import app.dazzit.player.data.BookSpreadConfig
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCardArtworkLayer
import app.dazzit.player.ui.components.cardSubtitleColorForGradient
import app.dazzit.player.ui.components.cardTitleColorForGradient
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Physical Book Spread Library view:
 * - Settled on a Left Page: smoothly zoomed in onto that track's leaf.
 * - Swiping forward (left) moves cleanly from Left -> Right Page: camera zooms out smoothly,
 *   pans right across the spine to center the Right Page, then zooms in seamlessly in one curve.
 * - Swiping past the Right Page turns the physical leaf over the center spine into the next spread.
 */
@Composable
fun BookSpreadLibraryStage(
    scrollMode: LibraryScrollMode,
    config: BookSpreadConfig,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    firstTapInstaPlay: Boolean = false,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val safeConfig = config.clamped()
    val motion = LocalDazzitMotion.current
    val emitUiTick = LocalUiSoundTick.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val scrollPos = remember(items.size) { Animatable(activeIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }

    val latestSize by rememberUpdatedState(items.size)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestConfig by rememberUpdatedState(safeConfig)
    val latestOnIndex by rememberUpdatedState(onActiveIndexChange)

    LaunchedEffect(scrollPos, items.size) {
        snapshotFlow { scrollPos.value }.collect { v ->
            onLiveScrollPos?.invoke(v)
        }
    }

    LaunchedEffect(scrollPos, items.size) {
        if (items.size > 1) {
            snapshotFlow { scrollPos.value.roundToInt() }
                .distinctUntilChanged()
                .drop(1)
                .collect { emitUiTick() }
        }
    }

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty()) {
            val currentWrapped = wrapIndex(scrollPos.value.roundToInt(), items.size)
            if (currentWrapped != activeIndex) {
                val target = shortestWrapTarget(scrollPos.value, activeIndex, items.size)
                if (latestMotion.enabled) {
                    scrollPos.animateTo(
                        targetValue = target,
                        animationSpec = latestMotion.smoothSpringSpec(),
                    )
                } else {
                    scrollPos.snapTo(target)
                }
            }
        }
    }

    LaunchedEffect(activeIndex, items.size) {
        onHeaderReadout("Pg ${activeIndex + 1}/${items.size}")
    }

    val surfaceColor = MaterialTheme.colorScheme.surface
    val surfaceContainerHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val primaryColor = MaterialTheme.colorScheme.primary

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .testTag("book_spread_library_stage"),
        contentAlignment = Alignment.Center,
    ) {
        val bookWidthDp = (maxWidth.value - 24f).coerceIn(260f, 540f)
        val bookHeightDp = (maxHeight.value - 36f).coerceIn(220f, 430f)
        val pageWidthDp = bookWidthDp * 0.485f
        val pageOffsetPx = with(density) { (pageWidthDp * 0.52f).dp.toPx() }
        val stepPx = with(density) { (pageWidthDp * 0.92f).dp.toPx().coerceAtLeast(110f) }

        val pos = scrollPos.value
        val spreadFloat = floor(pos / 2.0f)
        val spreadIdx = spreadFloat.toInt()
        val localU = (pos - spreadFloat * 2.0f).coerceIn(0f, 2f)

        // Two consecutive spreads so page turn curl seamlessly reveals the underlying next spread
        val leftIdxNow = wrapIndex(spreadIdx * 2, items.size)
        val rightIdxNow = wrapIndex(spreadIdx * 2 + 1, items.size)
        val nextLeftIdx = wrapIndex((spreadIdx + 1) * 2, items.size)
        val nextRightIdx = wrapIndex((spreadIdx + 1) * 2 + 1, items.size)

        // Camera physics:
        // u in [0, 1]: settled Left (u=0) -> pan right + dip zoom out mid-way -> settled Right (u=1)
        // u in (1, 2]: page turn curl (flip = u - 1) + zoom out mid-turn + pan back onto Left page (u=2 -> next spread u=0)
        val inTurn = localU > 1f
        val turnT = (localU - 1f).coerceIn(0f, 1f)
        val panProgress = if (!inTurn) localU else (1f - turnT)
        val zoomCurve = if (!inTurn) {
            sin(PI * localU.toDouble()).toFloat()
        } else {
            sin(PI * turnT.toDouble()).toFloat()
        }
        val settledZoom = safeConfig.zoomDepth
        val zoomedOutScale = (settledZoom * 0.72f).coerceIn(0.76f, 0.92f)
        val cameraScale = settledZoom - (settledZoom - zoomedOutScale) * zoomCurve
        // When panning from Left Page (-pageOffsetPx) to Right Page (+pageOffsetPx), camera shifts left-to-right
        val cameraPanX = (1f - 2f * panProgress) * pageOffsetPx * cameraScale
        val cameraDistPx = with(density) { 1200.dp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items.size, stepPx) {
                    val tracker = VelocityTracker()
                    var startSlot = 0
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            totalDrag = 0f
                            tracker.resetTracking()
                            startSlot = scrollPos.value.roundToInt()
                            scope.launch { scrollPos.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val scaledDelta = dragAmount * latestConfig.pageTurnSpeed
                            totalDrag += scaledDelta
                            if (latestSize > 1) {
                                val stepDelta = computeSlotDragStep(scaledDelta, stepPx, latestScrollMode)
                                val candidate = scrollPos.value + stepDelta
                                val clamped = if (latestScrollMode == LibraryScrollMode.ONE_STEP) {
                                    candidate.coerceIn(startSlot - 1.05f, startSlot + 1.05f)
                                } else {
                                    candidate
                                }
                                scope.launch { scrollPos.snapTo(clamped) }
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            if (latestSize > 1) {
                                val vx = tracker.calculateVelocity().x * latestConfig.pageTurnSpeed
                                val fromPos = scrollPos.value
                                val snapped = computeReleaseSlot(
                                    startSlot = startSlot,
                                    currentVal = fromPos,
                                    velocityPx = vx,
                                    totalDragPx = totalDrag,
                                    slotStepPx = stepPx,
                                    mode = latestScrollMode,
                                )
                                latestOnIndex(wrapIndex(snapped, latestSize))
                                scope.launch {
                                    if (latestMotion.enabled) {
                                        scrollPos.animateTo(
                                            targetValue = snapped.toFloat(),
                                            animationSpec = latestMotion.smoothSpringSpec(),
                                        )
                                    } else {
                                        scrollPos.snapTo(snapped.toFloat())
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            if (latestSize > 1) {
                                val snapped = scrollPos.value.roundToInt()
                                latestOnIndex(wrapIndex(snapped, latestSize))
                                scope.launch {
                                    if (latestMotion.enabled) {
                                        scrollPos.animateTo(
                                            targetValue = snapped.toFloat(),
                                            animationSpec = latestMotion.smoothSpringSpec(),
                                        )
                                    } else {
                                        scrollPos.snapTo(snapped.toFloat())
                                    }
                                }
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // Book desk / spine container transformed smoothly on GPU
            Box(
                modifier = Modifier
                    .width(bookWidthDp.dp)
                    .height(bookHeightDp.dp)
                    .graphicsLayer {
                        scaleX = cameraScale
                        scaleY = cameraScale
                        translationX = cameraPanX
                    }
                    .clip(RoundedCornerShape(16.dp))
                    .background(surfaceContainerHigh)
                    .border(1.dp, outlineVariant.copy(alpha = 0.7f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // LEFT LEAF
                    val showNextLeftUnder = inTurn && turnT >= 0.5f
                    val visibleLeftIdx = if (showNextLeftUnder) nextLeftIdx else leftIdxNow
                    val leftItem = items[visibleLeftIdx]
                    BookLeafSurface(
                        item = leftItem,
                        pageNumber = visibleLeftIdx + 1,
                        isRightLeaf = false,
                        isFocused = !inTurn && localU < 0.5f,
                        config = safeConfig,
                        surfaceColor = surfaceColor,
                        outlineColor = outlineVariant,
                        primaryColor = primaryColor,
                        onClick = {
                            if (firstTapInstaPlay || (localU < 0.45f && !inTurn)) {
                                onActiveIndexChange(visibleLeftIdx)
                                onActivateItem(leftItem)
                            } else {
                                val targetSlot = if (showNextLeftUnder) ((spreadIdx + 1) * 2).toFloat() else (spreadIdx * 2).toFloat()
                                onActiveIndexChange(visibleLeftIdx)
                                scope.launch {
                                    if (latestMotion.enabled) {
                                        scrollPos.animateTo(targetSlot, latestMotion.smoothSpringSpec())
                                    } else {
                                        scrollPos.snapTo(targetSlot)
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .zIndex(if (showNextLeftUnder) 2f else 1f),
                    )

                    // Center Book Spine Crease
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to Color.Black.copy(alpha = 0.28f),
                                    0.5f to primaryColor.copy(alpha = 0.25f),
                                    1.0f to Color.Black.copy(alpha = 0.28f),
                                ),
                            ),
                    )

                    // RIGHT LEAF (with underlying next-spread right page revealed during curl)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        if (inTurn) {
                            val underRight = items[nextRightIdx]
                            BookLeafSurface(
                                item = underRight,
                                pageNumber = nextRightIdx + 1,
                                isRightLeaf = true,
                                isFocused = false,
                                config = safeConfig,
                                surfaceColor = surfaceColor,
                                outlineColor = outlineVariant,
                                primaryColor = primaryColor,
                                onClick = {
                                    onActiveIndexChange(nextRightIdx)
                                    onActivateItem(underRight)
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zIndex(0f),
                            )
                        }

                        val frontRight = items[rightIdxNow]
                        val backLeftPreview = items[nextLeftIdx]
                        val flipAngle = if (inTurn) -180f * turnT else 0f
                        val showingBack = flipAngle < -90f
                        BookLeafSurface(
                            item = if (showingBack) backLeftPreview else frontRight,
                            pageNumber = if (showingBack) nextLeftIdx + 1 else rightIdxNow + 1,
                            isRightLeaf = !showingBack,
                            isFocused = (!inTurn && localU >= 0.5f) || showingBack,
                            config = safeConfig,
                            surfaceColor = surfaceColor,
                            outlineColor = outlineVariant,
                            primaryColor = primaryColor,
                            onClick = {
                                val targetItem = if (showingBack) backLeftPreview else frontRight
                                val targetIndex = if (showingBack) nextLeftIdx else rightIdxNow
                                if (firstTapInstaPlay || abs(localU - 1f) < 0.45f) {
                                    onActiveIndexChange(targetIndex)
                                    onActivateItem(targetItem)
                                } else {
                                    val targetSlot = (spreadIdx * 2 + 1).toFloat()
                                    onActiveIndexChange(rightIdxNow)
                                    scope.launch {
                                        if (latestMotion.enabled) {
                                            scrollPos.animateTo(targetSlot, latestMotion.smoothSpringSpec())
                                        } else {
                                            scrollPos.snapTo(targetSlot)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(3f)
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    rotationY = flipAngle
                                    cameraDistance = cameraDistPx
                                    if (showingBack) {
                                        scaleX = -1f
                                    }
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BookLeafSurface(
    item: LibraryBrowserItem,
    pageNumber: Int,
    isRightLeaf: Boolean,
    isFocused: Boolean,
    config: BookSpreadConfig,
    surfaceColor: Color,
    outlineColor: Color,
    primaryColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val leafShape = if (isRightLeaf) {
        RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp)
    } else {
        RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp, topEnd = 4.dp, bottomEnd = 4.dp)
    }
    val titleColor = cardTitleColorForGradient(config.gradientStyle)
    val subtitleColor = cardSubtitleColorForGradient(config.gradientStyle)

    Box(
        modifier = modifier
            .clip(leafShape)
            .background(surfaceColor)
            .border(
                width = if (isFocused) 1.5.dp else 0.75.dp,
                color = if (isFocused) primaryColor.copy(alpha = 0.85f) else outlineColor.copy(alpha = 0.45f),
                shape = leafShape,
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = "${item.title} page $pageNumber" }
            .testTag("book_leaf_$pageNumber"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp)),
            ) {
                LibraryCardArtworkLayer(
                    uri = item.primaryTrack.uri,
                    trackKey = item.id,
                    contentDescription = "${item.title} art",
                    gradientStyle = config.gradientStyle,
                    resolutionPx = config.artResolution.maxDimPx,
                    isHorizontalGradient = false,
                    isFocused = isFocused,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (config.showTrackNumber) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Pg $pageNumber",
                            style = MonoSmStyle,
                            color = primaryColor,
                            maxLines = 1,
                        )
                        Text(
                            text = item.codecLabel,
                            style = MonoSmStyle,
                            color = subtitleColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
