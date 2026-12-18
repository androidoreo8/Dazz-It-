package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.BookSpreadConfig
import app.dazzit.player.data.CardGradientStyle
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCardArtworkLayer
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.cardSubtitleColorForGradient
import app.dazzit.player.ui.components.cardTitleColorForGradient
import app.dazzit.player.ui.theme.AppleIceGlideEasing
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

private val PaperFoldCurve = CubicBezierEasing(0.24f, 0.04f, 0.16f, 1.0f)
private val BookTurnGlideEasing = CubicBezierEasing(0.22f, 0.08f, 0.18f, 1.0f)

internal data class PaperCurveSlice(
    val index: Int,
    val angleDeg: Float,
    val centerX: Float,
    val centerZ: Float,
    val liftYDp: Float,
    val perspScale: Float,
    val showingBack: Boolean,
    val shadeAlpha: Float,
    val foldHighlightAlpha: Float = 0f,
)

internal fun computePaperCurveSlices(
    turnT: Float,
    pageWidthPx: Float,
    cameraDistPx: Float,
    sliceCount: Int = 30,
): List<PaperCurveSlice> {
    if (sliceCount <= 0 || pageWidthPx <= 0f) return emptyList()
    val t = turnT.coerceIn(0f, 1f)
    val stripW = pageWidthPx / sliceCount.toFloat()
    val peelWave = sin(2.0 * PI * t.toDouble()).toFloat() * 0.22f
    val archLift = sin(PI * t.toDouble()).toFloat()
    val safeCam = cameraDistPx.coerceAtLeast(pageWidthPx * 2.6f)

    var curX = 0f
    var curZ = 0f
    val out = ArrayList<PaperCurveSlice>(sliceCount)
    for (s in 0 until sliceCount) {
        val u = (s + 0.5f) / sliceCount.toFloat()
        // Smooth C2-continuous cylindrical bow along the curling paper sheet.
        val edgeCurlFactor = 0.18f + 0.82f * sin(PI * 0.5 * u.toDouble()).toFloat()
        val dragBelly = archLift * 0.145f * sin(PI * u.toDouble()).toFloat()
        val stripT = (t + peelWave * (edgeCurlFactor - 0.20f) + dragBelly).coerceIn(0f, 1f)
        val angleDeg = 180f * stripT
        val thetaRad = (angleDeg * PI / 180.0)
        val dx = (cos(thetaRad) * stripW).toFloat()
        val dz = (sin(thetaRad) * stripW).toFloat()
        val centerX = curX + dx * 0.5f
        val centerZ = curZ + dz * 0.5f
        curX += dx
        curZ += dz

        val persp = (safeCam / (safeCam - centerZ)).coerceIn(0.88f, 1.15f)
        val showingBack = angleDeg > 90f
        val bellyCurve = sin(PI * u.toDouble()).toFloat()
        val liftYDp = -archLift * (4.5f + 13.5f * bellyCurve)
        val shade = if (!showingBack) {
            (sin(thetaRad).toFloat() * 0.17f * (1f - 0.30f * u)).coerceIn(0f, 0.22f)
        } else {
            (sin(thetaRad).toFloat() * 0.15f * (0.35f + 0.65f * u)).coerceIn(0f, 0.20f)
        }
        val highlight = (archLift * sin(PI * u.toDouble()).toFloat() * 0.14f).coerceIn(0f, 0.16f)
        out.add(
            PaperCurveSlice(
                index = s,
                angleDeg = angleDeg,
                centerX = centerX,
                centerZ = centerZ,
                liftYDp = liftYDp,
                perspScale = persp,
                showingBack = showingBack,
                shadeAlpha = shade,
                foldHighlightAlpha = highlight,
            ),
        )
    }
    return out
}

private class HorizontalPaperStripShape(
    private val sliceIndex: Int,
    private val sliceCount: Int,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val left = (size.width * sliceIndex) / sliceCount.toFloat()
        val rawRight = (size.width * (sliceIndex + 1)) / sliceCount.toFloat()
        // Slight subpixel overlap bleed fuses adjacent paper strips cleanly with zero hairline seams.
        val bleedPx = if (sliceIndex < sliceCount - 1) 1.5f else 0f
        val right = (rawRight + bleedPx).coerceAtMost(size.width)
        return Outline.Rectangle(Rect(left = left, top = 0f, right = right, bottom = size.height))
    }
}

/**
 * Tactile hardcover Book Spread Library view:
 * - Deliberate drag thresholds prevent accidental multi-page skipping.
 * - Page turns feature layered paper fore-edges, concave spine gutter shading, vertical arch lift,
 *   dynamic bend highlight/shadow across the curling paper leaf, and cast shadow on the revealed sheet.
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
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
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
    var liveScrollPos by remember(items.size) { mutableFloatStateOf(activeIndex.toFloat()) }
    var settlingTarget by remember { mutableStateOf<Int?>(null) }

    val latestSize by rememberUpdatedState(items.size)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestConfig by rememberUpdatedState(safeConfig)
    val latestOnIndex by rememberUpdatedState(onActiveIndexChange)

    LaunchedEffect(scrollPos, items.size) {
        snapshotFlow { if (isDragging) liveScrollPos else scrollPos.value }.collect { v ->
            onLiveScrollPos?.invoke(v)
        }
    }

    LaunchedEffect(scrollPos, items.size) {
        if (items.size > 1) {
            snapshotFlow {
                val p = if (isDragging) liveScrollPos else scrollPos.value
                p.roundToInt()
            }
                .distinctUntilChanged()
                .drop(1)
                .collect { emitUiTick() }
        }
    }

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty()) {
            val expectedTarget = settlingTarget
            if (expectedTarget != null && wrapIndex(expectedTarget, items.size) == activeIndex) {
                return@LaunchedEffect
            }
            val currentWrapped = wrapIndex(scrollPos.value.roundToInt(), items.size)
            if (currentWrapped != activeIndex) {
                val target = shortestWrapTarget(scrollPos.value, activeIndex, items.size)
                if (latestMotion.enabled) {
                    val turnDur = (1620f / latestConfig.pageTurnSpeed).roundToInt().coerceIn(1150, 2600)
                    scrollPos.animateTo(
                        targetValue = target,
                        animationSpec = tween(
                            durationMillis = latestMotion.duration(turnDur),
                            easing = BookTurnGlideEasing,
                        ),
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
        // Heavy paper resistance: wider travel distance per page so an invisible hand guides each fold deliberately
        val stepPx = with(density) { (pageWidthDp * 1.62f).dp.toPx().coerceAtLeast(210f) }
        val commitThresholdPx = with(density) { 46.dp.toPx() }

        val pos = if (isDragging) liveScrollPos else scrollPos.value
        val spreadFloat = floor(pos / 2.0f)
        val spreadIdx = spreadFloat.toInt()
        val localU = (pos - spreadFloat * 2.0f).coerceIn(0f, 2f)

        val leftIdxNow = wrapIndex(spreadIdx * 2, items.size)
        val rightIdxNow = wrapIndex(spreadIdx * 2 + 1, items.size)
        val nextLeftIdx = wrapIndex((spreadIdx + 1) * 2, items.size)
        val nextRightIdx = wrapIndex((spreadIdx + 1) * 2 + 1, items.size)

        val inTurn = localU > 1f
        val rawTurnT = (localU - 1f).coerceIn(0f, 1f)
        val smoothTurnT = if (inTurn) PaperFoldCurve.transform(rawTurnT) else 0f
        val panProgress = if (!inTurn) localU else (1f - smoothTurnT)
        val archLift = if (!inTurn) {
            sin(PI * localU.toDouble()).toFloat()
        } else {
            sin(PI * smoothTurnT.toDouble()).toFloat()
        }
        val settledZoom = safeConfig.zoomDepth
        val zoomedOutScale = (settledZoom * 0.72f).coerceIn(0.76f, 0.92f)
        val cameraScale = settledZoom - (settledZoom - zoomedOutScale) * archLift
        val cameraPanX = (1f - 2f * panProgress) * pageOffsetPx * cameraScale
        val cameraDistPx = with(density) { 1450.dp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items.size, stepPx, commitThresholdPx) {
                    val tracker = VelocityTracker()
                    var startSlot = 0
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            val currentPos = scrollPos.value
                            isDragging = true
                            settlingTarget = null
                            liveScrollPos = currentPos
                            totalDrag = 0f
                            tracker.resetTracking()
                            startSlot = currentPos.roundToInt()
                            scope.launch { scrollPos.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val scaledDelta = dragAmount * latestConfig.pageTurnSpeed
                            totalDrag += scaledDelta
                            if (latestSize > 1) {
                                // Weighted page drag clamped smoothly so a single gesture never flips multiple spreads wildly
                                val dragStep = when (latestScrollMode) {
                                    LibraryScrollMode.ONE_STEP -> (-totalDrag / stepPx).coerceIn(-1.02f, 1.02f)
                                    LibraryScrollMode.FIXED -> (-totalDrag / stepPx).coerceIn(-1.08f, 1.08f)
                                    LibraryScrollMode.LINEAR -> (-totalDrag / stepPx).coerceIn(-1.35f, 1.35f)
                                    LibraryScrollMode.EXPONENTIAL -> (-totalDrag / (stepPx * 0.92f)).coerceIn(-1.75f, 1.75f)
                                }
                                liveScrollPos = startSlot + dragStep
                            }
                        },
                        onDragEnd = {
                            if (latestSize > 1) {
                                val vx = tracker.calculateVelocity().x * latestConfig.pageTurnSpeed
                                val fromPos = liveScrollPos
                                val snapped = when {
                                    // Require an intentional swipe distance or decisive velocity before advancing a page
                                    abs(totalDrag) < commitThresholdPx && abs(vx) < 720f -> startSlot
                                    latestScrollMode == LibraryScrollMode.ONE_STEP || latestScrollMode == LibraryScrollMode.FIXED -> {
                                        val dir = if (abs(totalDrag) > 12f) -sign(totalDrag).toInt() else -sign(vx).toInt()
                                        startSlot + dir
                                    }
                                    else -> {
                                        val maxJump = if (abs(vx) > 2400f && abs(totalDrag) > stepPx * 0.9f) 2 else 1
                                        val dir = if (abs(totalDrag) > 12f) -sign(totalDrag).toInt() else -sign(vx).toInt()
                                        val deltaSlots = (abs(fromPos - startSlot).roundToInt()).coerceIn(1, maxJump)
                                        startSlot + dir * deltaSlots
                                    }
                                }
                                settlingTarget = snapped
                                isDragging = false
                                latestOnIndex(wrapIndex(snapped, latestSize))
                                val turnDur = (1720f / latestConfig.pageTurnSpeed).roundToInt().coerceIn(1200, 2700)
                                scope.launch {
                                    scrollPos.snapTo(fromPos)
                                    if (latestMotion.enabled) {
                                        scrollPos.animateTo(
                                            targetValue = snapped.toFloat(),
                                            animationSpec = tween(
                                                durationMillis = latestMotion.duration(turnDur),
                                                easing = BookTurnGlideEasing,
                                            ),
                                        )
                                    } else {
                                        scrollPos.snapTo(snapped.toFloat())
                                    }
                                    if (settlingTarget == snapped) settlingTarget = null
                                }
                            } else {
                                isDragging = false
                            }
                        },
                        onDragCancel = {
                            val fromPos = liveScrollPos
                            val snapped = fromPos.roundToInt()
                            settlingTarget = snapped
                            isDragging = false
                            if (latestSize > 1) {
                                latestOnIndex(wrapIndex(snapped, latestSize))
                                scope.launch {
                                    scrollPos.snapTo(fromPos)
                                    if (latestMotion.enabled) {
                                        scrollPos.animateTo(
                                            targetValue = snapped.toFloat(),
                                            animationSpec = tween(
                                                durationMillis = latestMotion.duration(1050),
                                                easing = BookTurnGlideEasing,
                                            ),
                                        )
                                    } else {
                                        scrollPos.snapTo(snapped.toFloat())
                                    }
                                    if (settlingTarget == snapped) settlingTarget = null
                                }
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            // Hardcover book casing + subtle stacked fore-edge paper thickness strips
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
                    .border(1.25.dp, outlineVariant.copy(alpha = 0.78f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                // Subtle stacked paper fore-edge ridges on far left & right covers
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(vertical = 10.dp)
                        .width(8.dp)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to outlineVariant.copy(alpha = 0.25f),
                                0.45f to surfaceColor.copy(alpha = 0.75f),
                                0.75f to outlineVariant.copy(alpha = 0.32f),
                                1.0f to surfaceColor.copy(alpha = 0.9f),
                            ),
                        ),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(vertical = 10.dp)
                        .width(8.dp)
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to surfaceColor.copy(alpha = 0.9f),
                                0.25f to outlineVariant.copy(alpha = 0.32f),
                                0.55f to surfaceColor.copy(alpha = 0.75f),
                                1.0f to outlineVariant.copy(alpha = 0.25f),
                            ),
                        ),
                )

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // LEFT LEAF: Always stays pinned to leftIdxNow during the page turn so artwork never
                    // pops or duplicates beneath the sweeping turning leaf (which reveals nextLeftIdx above).
                    val visibleLeftIdx = leftIdxNow
                    val leftItem = items[visibleLeftIdx]
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .zIndex(1f),
                    ) {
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
                                    val targetSlot = (spreadIdx * 2).toFloat()
                                    onActiveIndexChange(visibleLeftIdx)
                                    scope.launch {
                                        if (latestMotion.enabled) {
                                            scrollPos.animateTo(
                                                targetSlot,
                                                tween(latestMotion.duration(1480), easing = BookTurnGlideEasing),
                                            )
                                        } else {
                                            scrollPos.snapTo(targetSlot)
                                        }
                                    }
                                }
                            },
                            onLongClick = onLongPressItem?.let { cb -> { cb(leftItem) } },
                            modifier = Modifier.fillMaxSize(),
                        )
                        // Natural paper gutter curve shadow along the inner right spine edge
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .width(20.dp)
                                .fillMaxHeight()
                                .background(
                                    Brush.horizontalGradient(
                                        0.0f to Color.Transparent,
                                        0.65f to Color.Black.copy(alpha = 0.08f),
                                        1.0f to Color.Black.copy(alpha = 0.24f),
                                    ),
                                ),
                        )
                        // Cast shadow onto the left stack as turning leaf settles down across 90deg -> 180deg
                        if (inTurn && smoothTurnT > 0.45f) {
                            val settleShadow = sin(((smoothTurnT - 0.45f) / 0.55f).coerceIn(0f, 1f) * PI).toFloat() * 0.26f
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.horizontalGradient(
                                            0.0f to Color.Transparent,
                                            0.45f to Color.Black.copy(alpha = settleShadow * 0.55f),
                                            1.0f to Color.Black.copy(alpha = settleShadow),
                                        ),
                                    ),
                            )
                        }
                    }

                    // Concave Center Book Spine Binding
                    Box(
                        modifier = Modifier
                            .width(5.dp)
                            .fillMaxHeight()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to Color.Black.copy(alpha = 0.34f),
                                    0.38f to Color.Black.copy(alpha = 0.14f),
                                    0.5f to primaryColor.copy(alpha = 0.18f),
                                    0.62f to Color.Black.copy(alpha = 0.14f),
                                    1.0f to Color.Black.copy(alpha = 0.34f),
                                ),
                            ),
                    )

                    // RIGHT LEAF + physical turning paper leaf
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        if (inTurn) {
                            val underRight = items[nextRightIdx]
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zIndex(0f),
                            ) {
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
                                    onLongClick = onLongPressItem?.let { cb -> { cb(underRight) } },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                // Cast shadow from lifted turning page across the newly exposed right page
                                val archShadowAlpha = (sin(PI * smoothTurnT.toDouble()).toFloat() * 0.34f).coerceIn(0f, 0.34f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.horizontalGradient(
                                                0.0f to Color.Black.copy(alpha = archShadowAlpha + 0.12f),
                                                0.55f to Color.Black.copy(alpha = archShadowAlpha * 0.60f),
                                                1.0f to Color.Transparent,
                                            ),
                                        ),
                                )
                            }
                        }

                        val frontRight = items[rightIdxNow]
                        val backLeftPreview = items[nextLeftIdx]
                        val sliceCount = 30
                        val stripShapes = remember(sliceCount) {
                            List(sliceCount) { idx -> HorizontalPaperStripShape(idx, sliceCount) }
                        }

                        if (!inTurn) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zIndex(3f),
                            ) {
                                BookLeafSurface(
                                    item = frontRight,
                                    pageNumber = rightIdxNow + 1,
                                    isRightLeaf = true,
                                    isFocused = localU >= 0.5f,
                                    config = safeConfig,
                                    surfaceColor = surfaceColor,
                                    outlineColor = outlineVariant,
                                    primaryColor = primaryColor,
                                    onClick = {
                                        if (firstTapInstaPlay || abs(localU - 1f) < 0.45f) {
                                            onActiveIndexChange(rightIdxNow)
                                            onActivateItem(frontRight)
                                        } else {
                                            val targetSlot = (spreadIdx * 2 + 1).toFloat()
                                            onActiveIndexChange(rightIdxNow)
                                            scope.launch {
                                                if (latestMotion.enabled) {
                                                    scrollPos.animateTo(
                                                        targetSlot,
                                                        tween(latestMotion.duration(1480), easing = BookTurnGlideEasing),
                                                    )
                                                } else {
                                                    scrollPos.snapTo(targetSlot)
                                                }
                                            }
                                        }
                                    },
                                    onLongClick = onLongPressItem?.let { cb -> { cb(frontRight) } },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .width(20.dp)
                                        .fillMaxHeight()
                                        .background(
                                            Brush.horizontalGradient(
                                                0.0f to Color.Black.copy(alpha = 0.22f),
                                                0.35f to Color.Black.copy(alpha = 0.08f),
                                                1.0f to Color.Transparent,
                                            ),
                                        ),
                                )
                            }
                        } else {
                            val pagePx = with(density) { (pageWidthDp - 8f).coerceAtLeast(60f).dp.toPx() }
                            val slices = computePaperCurveSlices(
                                turnT = smoothTurnT,
                                pageWidthPx = pagePx,
                                cameraDistPx = cameraDistPx,
                                sliceCount = sliceCount,
                            )
                            val turnArch = sin(PI * smoothTurnT.toDouble()).toFloat()

                            slices.forEach { slice ->
                                val showingBack = slice.showingBack
                                val contentSliceIdx = if (showingBack) (sliceCount - 1 - slice.index) else slice.index
                                val origCenterU = (contentSliceIdx + 0.5f) / sliceCount.toFloat()
                                val origCenterPx = origCenterU * pagePx
                                val targetCenterPx = slice.centerX * slice.perspScale
                                val sliceRotY = if (showingBack) (180f - slice.angleDeg) else -slice.angleDeg

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .zIndex(4f + slice.centerZ / pagePx.coerceAtLeast(1f))
                                        .graphicsLayer {
                                            transformOrigin = TransformOrigin(origCenterU, 0.5f)
                                            translationX = targetCenterPx - origCenterPx
                                            translationY = slice.liftYDp.dp.toPx()
                                            rotationY = sliceRotY
                                            // Keep rotationX/rotationZ at 0 across vertical slices to prevent serrated stair-step edges!
                                            scaleX = slice.perspScale * 1.03f
                                            scaleY = slice.perspScale
                                            cameraDistance = cameraDistPx
                                            shadowElevation = (turnArch * 10f).dp.toPx()
                                        }
                                        .clip(stripShapes[contentSliceIdx]),
                                ) {
                                    BookLeafSurface(
                                        item = if (showingBack) backLeftPreview else frontRight,
                                        pageNumber = if (showingBack) nextLeftIdx + 1 else rightIdxNow + 1,
                                        isRightLeaf = !showingBack,
                                        isFocused = showingBack,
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
                                                        scrollPos.animateTo(
                                                            targetSlot,
                                                            tween(latestMotion.duration(1480), easing = BookTurnGlideEasing),
                                                        )
                                                    } else {
                                                        scrollPos.snapTo(targetSlot)
                                                    }
                                                }
                                            }
                                        },
                                        onLongClick = onLongPressItem?.let { cb ->
                                            {
                                                val targetItem = if (showingBack) backLeftPreview else frontRight
                                                cb(targetItem)
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )

                                    if (slice.shadeAlpha > 0.005f || slice.foldHighlightAlpha > 0.005f) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    if (slice.foldHighlightAlpha > 0.02f && turnArch > 0.15f) {
                                                        Brush.horizontalGradient(
                                                            0.0f to Color.Black.copy(alpha = slice.shadeAlpha * 0.48f),
                                                            0.5f to Color.White.copy(alpha = slice.foldHighlightAlpha),
                                                            1.0f to Color.Black.copy(alpha = slice.shadeAlpha * 0.40f),
                                                        )
                                                    } else {
                                                        Brush.horizontalGradient(
                                                            0.0f to Color.Black.copy(alpha = slice.shadeAlpha),
                                                            1.0f to Color.Black.copy(alpha = slice.shadeAlpha * 0.65f),
                                                        )
                                                    },
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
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
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val leafShape = if (isRightLeaf) {
        RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 10.dp, bottomEnd = 10.dp)
    } else {
        RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp, topEnd = 2.dp, bottomEnd = 2.dp)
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
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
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
                if (config.gradientStyle == CardGradientStyle.DEFAULT) {
                    StitchTrackArtwork(
                        uri = item.primaryTrack.uri,
                        contentDescription = "${item.title} art",
                        maxDimPx = config.artResolution.maxDimPx,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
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
