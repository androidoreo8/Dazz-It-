package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.spotlightAnchorBounds
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.CardGradientStyle
import app.dazzit.player.data.ClusterConfig
import app.dazzit.player.data.DoorFlipConfig
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCardArtworkLayer
import app.dazzit.player.ui.components.LocalClusterLaunch
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.components.cardSubtitleColorForGradient
import app.dazzit.player.ui.components.cardTitleColorForGradient
import androidx.compose.runtime.snapshotFlow
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.higSpringStiffness
import app.dazzit.player.ui.theme.projectMomentumPx
import kotlinx.coroutines.Job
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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Generates spiral axial hex coordinates (q, r) starting at (0, 0) moving outward ring by ring.
 * Used by Cluster to display up to [count] strictly unique tracks with zero wrap duplication.
 */
internal fun buildHexSpiralCoords(count: Int): List<Pair<Int, Int>> {
    if (count <= 0) return emptyList()
    val result = ArrayList<Pair<Int, Int>>(count)
    result.add(0 to 0)
    val dirs = arrayOf(
        1 to 0,
        1 to -1,
        0 to -1,
        -1 to 0,
        -1 to 1,
        0 to 1,
    )
    var ring = 1
    while (result.size < count) {
        var q = -ring
        var r = ring
        for (dirIdx in 0 until 6) {
            val (dq, dr) = dirs[dirIdx]
            for (step in 0 until ring) {
                if (result.size >= count) return result
                result.add(q to r)
                q += dq
                r += dr
            }
        }
        ring++
    }
    return result
}

internal fun computeFiniteGridDimensions(totalItems: Int, columns: Int): Pair<Int, Int> {
    if (totalItems <= 0) return 0 to 0
    val safeCols = columns.coerceIn(1, 12).coerceAtMost(totalItems)
    val rows = ceil(totalItems / safeCols.toFloat()).toInt().coerceAtLeast(1)
    return safeCols to rows
}

/**
 * Stacked physical card deck:
 * - Forward swipe (drag right) follows the finger seamlessly and launches out from the exact release point.
 * - Backward swipe (drag left) keeps the top card anchored in place (never slides left) and animates
 *   the previous card placing cleanly back down onto the top of the deck.
 */
@Composable
fun CardDeckLibraryStage(
    scrollMode: LibraryScrollMode,
    config: CardDeckConfig,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    onLiveScrollPos: ((Float) -> Unit)? = null,
    onLongPressItem: ((LibraryBrowserItem) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val safeConfig = config.clamped()
    val remaining = (items.size - activeIndex).coerceAtLeast(0)
    LaunchedEffect(remaining) {
        onHeaderReadout("$remaining LEFT")
    }
    LaunchedEffect(activeIndex) {
        onLiveScrollPos?.invoke(activeIndex.toFloat())
    }

    val dragAnim = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var liveDragX by remember { mutableFloatStateOf(0f) }
    val flyProgress = remember { Animatable(0f) }
    var flyingItemIdx by remember { mutableStateOf<Int?>(null) }
    var flyDirection by remember { mutableIntStateOf(1) }
    var flyStartXPx by remember { mutableFloatStateOf(0f) }
    var flyStartYDp by remember { mutableFloatStateOf(0f) }
    var flyStartRotZ by remember { mutableFloatStateOf(0f) }

    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val emitUiTick = LocalUiSoundTick.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val latestIdx by rememberUpdatedState(activeIndex)
    val latestItems by rememberUpdatedState(items)
    val latestOnIdx by rememberUpdatedState(onActiveIndexChange)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestDeepPerf by rememberUpdatedState(deepPerf)
    val latestConfig by rememberUpdatedState(safeConfig)

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        XmbSilkWaveBackdrop(modifier = Modifier.fillMaxSize(), alpha = 0.25f)

        val fitW = min(safeConfig.cardWidthDp, (maxWidth.value * 0.86f).coerceAtLeast(140f))
        val fitH = min(safeConfig.cardHeightDp, (maxHeight.value * 0.86f).coerceAtLeast(160f))
        val aspectScale = min(fitW / safeConfig.cardWidthDp, fitH / safeConfig.cardHeightDp).coerceIn(0.45f, 1.35f)
        val deckWidthDp = (safeConfig.cardWidthDp * aspectScale).dp
        val deckHeightDp = (safeConfig.cardHeightDp * aspectScale).dp

        Box(
            modifier = Modifier
                .width(deckWidthDp)
                .height(deckHeightDp)
                .pointerInput(Unit) {
                    val velocityTracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            liveDragX = dragAnim.value
                            velocityTracker.resetTracking()
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { dragAnim.stop() }
                        },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val sens = latestConfig.throwSensitivity
                            liveDragX += delta * sens
                        },
                        onDragEnd = {
                            val list = latestItems
                            val idx = latestIdx
                            val dx = liveDragX
                            val vx = velocityTracker.calculateVelocity().x * latestConfig.throwSensitivity
                            val mode = latestScrollMode

                            val threshold = 32f
                            if (abs(dx) > threshold || (mode != LibraryScrollMode.ONE_STEP && abs(vx) > 420f)) {
                                val dir = if (abs(dx) > 12f) sign(dx) else sign(vx)
                                val steps = when (mode) {
                                    LibraryScrollMode.EXPONENTIAL -> {
                                        val speedBonus = (exp(min(abs(vx) / 950f, 1.8f)) - 1f) * 1.15f
                                        (1 + speedBonus.roundToInt()).coerceIn(1, 5)
                                    }
                                    LibraryScrollMode.LINEAR -> {
                                        (1 + (abs(vx) / 1100f).roundToInt()).coerceIn(1, 3)
                                    }
                                    LibraryScrollMode.FIXED -> {
                                        if (abs(dx) > 190f) 2 else 1
                                    }
                                    LibraryScrollMode.ONE_STEP -> 1
                                }
                                if (dir > 0f && idx < list.lastIndex) {
                                    val releasedX = dx.coerceAtLeast(0f)
                                    val releasedXdp = releasedX / density.density
                                    val releasedYdp = -min(30f, releasedXdp * 0.14f)
                                    val releasedRot = min(20f, releasedXdp * 0.08f)
                                    flyStartXPx = releasedX
                                    flyStartYDp = releasedYdp
                                    flyStartRotZ = releasedRot
                                    flyingItemIdx = idx
                                    flyDirection = 1
                                    liveDragX = 0f
                                    isDragging = false
                                    val nextIdx = (idx + steps).coerceAtMost(list.lastIndex)
                                    emitUiTick()
                                    latestOnIdx(nextIdx)
                                    scope.launch {
                                        dragAnim.snapTo(0f)
                                        if (latestMotion.enabled && !latestDeepPerf) {
                                            flyProgress.snapTo(0f)
                                            flyProgress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = latestMotion.iceGlideKeyframes(
                                                    from = 0f,
                                                    to = 1f,
                                                    baseMs = 420,
                                                ),
                                            )
                                        }
                                        if (flyingItemIdx == idx && flyDirection == 1) flyingItemIdx = null
                                    }
                                } else if (dir < 0f && idx > 0) {
                                    val prevIdx = (idx - steps).coerceAtLeast(0)
                                    flyStartXPx = with(density) { 220.dp.toPx() }
                                    flyStartYDp = -52f
                                    flyStartRotZ = 15f
                                    flyingItemIdx = prevIdx
                                    flyDirection = -1
                                    liveDragX = 0f
                                    isDragging = false
                                    emitUiTick()
                                    latestOnIdx(prevIdx)
                                    scope.launch {
                                        dragAnim.snapTo(0f)
                                        if (latestMotion.enabled && !latestDeepPerf) {
                                            flyProgress.snapTo(0f)
                                            flyProgress.animateTo(
                                                targetValue = 1f,
                                                animationSpec = latestMotion.iceGlideKeyframes(
                                                    from = 0f,
                                                    to = 1f,
                                                    baseMs = 440,
                                                ),
                                            )
                                        }
                                        if (flyingItemIdx == prevIdx && flyDirection == -1) flyingItemIdx = null
                                    }
                                } else {
                                    isDragging = false
                                    scope.launch {
                                        dragAnim.snapTo(dx)
                                        if (latestMotion.enabled && !latestDeepPerf && abs(dx) > 0.5f) {
                                            dragAnim.animateTo(
                                                targetValue = 0f,
                                                animationSpec = latestMotion.momentumSpringSpec(dampingRatio = 0.82f, responseSeconds = 0.30f),
                                                initialVelocity = vx.coerceIn(-4000f, 4000f),
                                            )
                                        } else {
                                            dragAnim.snapTo(0f)
                                        }
                                    }
                                }
                            } else {
                                isDragging = false
                                scope.launch {
                                    dragAnim.snapTo(dx)
                                    if (latestMotion.enabled && !latestDeepPerf && abs(dx) > 0.5f) {
                                        dragAnim.animateTo(
                                            targetValue = 0f,
                                            animationSpec = latestMotion.momentumSpringSpec(dampingRatio = 0.82f, responseSeconds = 0.30f),
                                            initialVelocity = vx.coerceIn(-4000f, 4000f),
                                        )
                                    } else {
                                        dragAnim.snapTo(0f)
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            val curDrag = liveDragX
                            isDragging = false
                            scope.launch {
                                dragAnim.snapTo(curDrag)
                                if (latestMotion.enabled && !latestDeepPerf && abs(curDrag) > 0.5f) {
                                    dragAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = latestMotion.momentumSpringSpec(dampingRatio = 0.82f, responseSeconds = 0.30f),
                                    )
                                } else {
                                    dragAnim.snapTo(0f)
                                }
                            }
                        },
                    )
                }
                .testTag("card_deck_stage"),
        ) {
            val visibleLayers = (remaining - 1).coerceIn(0, safeConfig.stackLayers)
            val spread = safeConfig.stackSpread
            for (layer in visibleLayers downTo 1) {
                val offX = layer * 1.2f * spread
                val offY = layer * 3.5f * spread
                val layerScale = (1f - layer * 0.014f).coerceAtLeast(0.80f)
                val layerAlpha = (0.92f - layer * 0.06f).coerceAtLeast(0.20f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = offX.dp.toPx()
                            translationY = offY.dp.toPx()
                            scaleX = layerScale
                            scaleY = layerScale
                            alpha = layerAlpha
                        }
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                )
            }

            val safeIdx = wrapIndex(activeIndex, items.size)
            val isPuttingCardBack = flyingItemIdx != null && flyDirection < 0
            val deckSlots = buildList {
                if (items.size > 1 && safeIdx < items.lastIndex) add(safeIdx + 1)
                add(safeIdx)
            }

            deckSlots.forEach { slotIdx ->
                key(slotIdx) {
                    val item = items[slotIdx]
                    val isTop = slotIdx == safeIdx
                    // While a returned previous card is landing back on top during backward seek, keep the previous-top card slightly beneath
                    val showUnderOverlay = isTop && isPuttingCardBack
                    DeckRichCard(
                        item = item,
                        gradientStyle = safeConfig.gradientStyle,
                        artResolutionPx = safeConfig.artResolution.maxDimPx,
                        showGlow = safeConfig.showGlow && isTop && !showUnderOverlay,
                        borderColor = if (isTop) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        onClick = { if (isTop) onActivateItem(item) },
                        onLongClick = if (isTop) onLongPressItem?.let { cb -> { cb(item) } } else null,
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(if (isTop) 2f else 1f)
                            .graphicsLayer {
                                val currentDragX = if (isDragging) liveDragX else dragAnim.value
                                if (isTop && !isPuttingCardBack) {
                                    if (currentDragX > 0f && activeIndex < items.lastIndex) {
                                        val dxDp = currentDragX / density.density
                                        translationX = currentDragX
                                        translationY = -min(30f, dxDp * 0.14f).dp.toPx()
                                        rotationZ = min(20f, dxDp * 0.08f)
                                        scaleX = 1f
                                        scaleY = 1f
                                    } else {
                                        // Left drag never pulls the top card left! Just a subtle tactile settle while triggering back-seek.
                                        val press = (abs(currentDragX.coerceAtMost(0f)) / 220f).coerceIn(0f, 1f)
                                        translationX = 0f
                                        translationY = 0f
                                        rotationZ = 0f
                                        val s = 1f - press * 0.025f
                                        scaleX = s
                                        scaleY = s
                                    }
                                } else if (showUnderOverlay) {
                                    // Returning card settles onto top while underlying card drops smoothly to deck height
                                    val t = flyProgress.value
                                    val s = 0.96f + 0.04f * (1f - t)
                                    scaleX = s
                                    scaleY = s
                                    alpha = 0.96f - 0.08f * t
                                } else {
                                    val pull = (max(currentDragX, 0f) / 220f).coerceIn(0f, 1f)
                                    val s = 0.96f + 0.04f * pull
                                    scaleX = s
                                    scaleY = s
                                    alpha = 0.85f + 0.15f * pull
                                }
                            }
                            .then(if (isTop) Modifier.testTag("card_deck_top") else Modifier),
                    )
                }
            }

            val departedIdx = flyingItemIdx
            if (departedIdx != null) {
                key("fly_$departedIdx") {
                    val departed = items[wrapIndex(departedIdx, items.size)]
                    val t = flyProgress.value
                    DeckRichCard(
                        item = departed,
                        gradientStyle = safeConfig.gradientStyle,
                        artResolutionPx = safeConfig.artResolution.maxDimPx,
                        showGlow = safeConfig.showGlow,
                        borderColor = MaterialTheme.colorScheme.primary,
                        onClick = {},
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(3f)
                            .graphicsLayer {
                                if (flyDirection > 0) {
                                    // Smoothly continues directly from the exact finger release position
                                    val exitXPx = 340.dp.toPx()
                                    val endX = max(flyStartXPx + 220.dp.toPx(), exitXPx)
                                    translationX = flyStartXPx + (endX - flyStartXPx) * t
                                    translationY = (flyStartYDp + (-48f - flyStartYDp) * t).dp.toPx()
                                    rotationZ = flyStartRotZ + (24f - flyStartRotZ) * t
                                    alpha = (1f - t * t).coerceIn(0f, 1f)
                                } else {
                                    // Physically place the returned card smoothly from air down onto top of deck
                                    val inv = 1f - t
                                    translationX = flyStartXPx * inv
                                    translationY = (flyStartYDp * inv).dp.toPx()
                                    rotationZ = flyStartRotZ * inv
                                    val landScale = 1f + 0.11f * inv
                                    scaleX = landScale
                                    scaleY = landScale
                                    alpha = (0.35f + 0.65f * t).coerceIn(0f, 1f)
                                    shadowElevation = (18f * inv).dp.toPx()
                                }
                            },
                    )
                }
            }
        }
    }
}

/**
 * Finite Hexagonal Honeycomb Fisheye Cluster with zero duplicate tracks, clamped pan bounds,
 * and configurable zoom limits.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClusterHoneycombStage(
    scrollMode: LibraryScrollMode,
    config: ClusterConfig,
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
    val safeConfig = config.clamped()
    val visibleCount = items.size
    val coords = remember(visibleCount) { buildHexSpiralCoords(visibleCount) }
    val index = remember(coords) { HexIndex(coords) }

    val density = LocalDensity.current
    val hexRadiusPx = with(density) { (64f * safeConfig.hexSpacing * (safeConfig.nodeSizeDp / 96f)).dp.toPx() }
    val nodeSizeDp = safeConfig.nodeSizeDp.dp
    val nodeHalfPx = with(density) { (nodeSizeDp / 2).toPx() }
    fun hexToPixel(q: Int, r: Int): Offset {
        val x = hexRadiusPx * (sqrt(3f) * q + (sqrt(3f) / 2f) * r)
        val y = hexRadiusPx * (1.5f * r)
        return Offset(x, y)
    }

    val boundRadiusPx = remember(coords, hexRadiusPx) {
        val maxR = coords.maxOfOrNull { (q, r) ->
            val p = hexToPixel(q, r)
            hypot(p.x, p.y)
        } ?: 0f
        maxR + hexRadiusPx * 0.45f
    }

    fun clampPan(px: Float, py: Float, elastic: Boolean = false): Offset {
        if (boundRadiusPx <= 1f) return Offset.Zero
        val d = hypot(px, py)
        return if (d > boundRadiusPx) {
            val stretch = if (elastic) clusterResistance(d - boundRadiusPx, hexRadiusPx) else 0f
            val s = (boundRadiusPx + stretch) / d
            Offset(px * s, py * s)
        } else {
            Offset(px, py)
        }
    }

    fun nearestNodeIdx(px: Float, py: Float): Int {
        if (coords.isEmpty()) return 0
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        var reach = 2f
        var candidates = index.window(-px / hexRadiusPx, -py / hexRadiusPx, reach, reach)
        while (candidates.isEmpty() && reach < boundRadiusPx / hexRadiusPx + 2f) {
            reach *= 2f
            candidates = index.window(-px / hexRadiusPx, -py / hexRadiusPx, reach, reach)
        }
        for (i in candidates) {
            val (q, r) = coords[i]
            val pos = hexToPixel(q, r)
            val d = (pos.x + px) * (pos.x + px) + (pos.y + py) * (pos.y + py)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    val motion = LocalDazzitMotion.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val deepPerf = LocalDeepPerformanceMode.current || remember(context) {
        app.dazzit.player.core.LowEndChipsetProfile.detect(context).disableHeavyBlur
    }
    val onClusterLaunch = LocalClusterLaunch.current
    val emitUiTick = LocalUiSoundTick.current
    val panXAnim = remember(visibleCount) { Animatable(0f) }
    val panYAnim = remember(visibleCount) { Animatable(0f) }
    val cascade = remember(visibleCount) { ClusterCascadeField() }
    var cascadeTick by remember(visibleCount) { mutableIntStateOf(0) }
    var focusPulseTrigger by remember(visibleCount) { mutableIntStateOf(0) }
    var isGesturing by remember { mutableStateOf(false) }
    var livePanX by remember(visibleCount) { mutableFloatStateOf(0f) }
    var livePanY by remember(visibleCount) { mutableFloatStateOf(0f) }
    var settlingTargetIdx by remember(visibleCount) { mutableIntStateOf(-1) }
    var userZoom by remember { mutableFloatStateOf(1.0f) }
    var coastJob by remember { mutableStateOf<Job?>(null) }
    val blurCache = remember(density) { arrayOfNulls<BlurEffect>(CLUSTER_BLUR_STEPS + 1) }
    val scope = rememberCoroutineScope()
    val latestItems by rememberUpdatedState(items)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestDeepPerf by rememberUpdatedState(deepPerf)
    val latestConfig by rememberUpdatedState(safeConfig)
    val latestOnClusterLaunch by rememberUpdatedState(onClusterLaunch)

    LaunchedEffect(visibleCount, safeConfig.zoomEnabled, safeConfig.minZoom, safeConfig.maxZoom) {
        val clampedZ = if (safeConfig.zoomEnabled) {
            userZoom.coerceIn(safeConfig.minZoom, safeConfig.maxZoom)
        } else {
            1.0f
        }
        userZoom = clampedZ
    }

    LaunchedEffect(userZoom, visibleCount, safeConfig.zoomEnabled) {
        if (safeConfig.zoomEnabled && abs(userZoom - 1.0f) > 0.03f) {
            onHeaderReadout(String.format("%.1f× · %d", userZoom, visibleCount))
        } else {
            onHeaderReadout("$visibleCount TRACKS")
        }
    }

    // Single idle-sleeping frame driver for all cascading per-cover springs + focus bloom.
    LaunchedEffect(cascade, motion.enabled, deepPerf, visibleCount) {
        if (!motion.enabled || deepPerf || visibleCount == 0) {
            val tx = if (isGesturing) livePanX else panXAnim.value
            val ty = if (isGesturing) livePanY else panYAnim.value
            cascade.snapTo(tx, ty)
            cascadeTick++
            return@LaunchedEffect
        }
        while (true) {
            snapshotFlow {
                val tx = if (isGesturing) livePanX else panXAnim.value
                val ty = if (isGesturing) livePanY else panYAnim.value
                val pulse = focusPulseTrigger
                pulse >= 0 && cascade.needsFrame(tx, ty)
            }.first { it }

            var lastNanos = 0L
            while (true) {
                var active = false
                withFrameNanos { nanos ->
                    val dt = if (lastNanos == 0L) 0.016f
                    else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNanos = nanos
                    val tx = if (isGesturing) livePanX else panXAnim.value
                    val ty = if (isGesturing) livePanY else panYAnim.value
                    active = cascade.step(tx, ty, dt, latestMotion.clampedSpeed)
                    cascadeTick++
                }
                if (!active) break
            }
        }
    }

    val centeredNodeIdx by remember(coords, hexRadiusPx) {
        derivedStateOf {
            val px = if (isGesturing) livePanX else panXAnim.value
            val py = if (isGesturing) livePanY else panYAnim.value
            nearestNodeIdx(px, py)
        }
    }

    LaunchedEffect(visibleCount) {
        if (visibleCount > 1) {
            snapshotFlow { centeredNodeIdx }
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    emitUiTick()
                    if (latestMotion.enabled && !latestDeepPerf) {
                        cascade.pulseFocus(0.85f)
                        focusPulseTrigger++
                    }
                }
        }
    }

    LaunchedEffect(visibleCount) {
        snapshotFlow { centeredNodeIdx.toFloat() }.collect {
            onLiveScrollPos?.invoke(it)
        }
    }

    LaunchedEffect(activeIndex, visibleCount) {
        if (visibleCount > 0 && activeIndex in 0 until visibleCount) {
            if (!isGesturing && settlingTargetIdx != activeIndex && centeredNodeIdx != activeIndex) {
                coastJob?.cancel()
                val targetPos = hexToPixel(coords[activeIndex].first, coords[activeIndex].second)
                if (latestMotion.enabled) {
                    launch { panXAnim.animateTo(-targetPos.x, latestMotion.smoothSpringSpec()) }
                    launch { panYAnim.animateTo(-targetPos.y, latestMotion.smoothSpringSpec()) }
                } else {
                    launch { panXAnim.snapTo(-targetPos.x) }
                    launch { panYAnim.snapTo(-targetPos.y) }
                }
            }
        }
    }

    val dockPx = with(LocalDensity.current) { LocalStageDock.current.toPx() }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(coords, hexRadiusPx, dockPx, safeConfig.zoomEnabled, safeConfig.minZoom, safeConfig.maxZoom) {
                val velocityTracker = VelocityTracker()
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    if (coords.isEmpty()) return@awaitEachGesture

                    coastJob?.cancel()
                    settlingTargetIdx = -1
                    val touchSlop = viewConfiguration.touchSlop
                    var gestureClaimed = false
                    var movedPan = false
                    var dragStartPanX = panXAnim.value
                    var dragStartPanY = panYAnim.value
                    var startNodeIdx = centeredNodeIdx
                    var accumX = 0f
                    var accumY = 0f
                    var rawAccumX = 0f
                    var rawAccumY = 0f
                    var wasPinching = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        val zoomChange = event.calculateZoom()
                        val pan = event.calculatePan()
                        val isMultiTouch = pressed.size >= 2

                        if (isMultiTouch) {
                            wasPinching = true
                        }

                        rawAccumX += pan.x
                        rawAccumY += pan.y

                        if (!gestureClaimed && (isMultiTouch || hypot(rawAccumX, rawAccumY) > touchSlop || abs(zoomChange - 1f) > 0.02f)) {
                            gestureClaimed = true
                            isGesturing = true
                            livePanX = panXAnim.value
                            livePanY = panYAnim.value
                            // Undo resistance on re-grab so the first delta doesn't apply it twice.
                            val distance = hypot(livePanX, livePanY)
                            val stretch = distance - boundRadiusPx
                            val grabScale = if (stretch > 0f && latestMotion.enabled) {
                                val raw = stretch * hexRadiusPx / (0.55f * (hexRadiusPx - stretch).coerceAtLeast(1f))
                                (boundRadiusPx + raw) / distance
                            } else 1f
                            dragStartPanX = livePanX * grabScale
                            dragStartPanY = livePanY * grabScale
                            startNodeIdx = centeredNodeIdx
                            accumX = 0f
                            accumY = 0f
                            velocityTracker.resetTracking()
                            scope.launch {
                                panXAnim.stop()
                                panYAnim.stop()
                            }
                        }

                        if (gestureClaimed) {
                            if (pan == Offset.Zero && abs(zoomChange - 1f) <= 0.001f) {
                                // Still consume while multi-touch active so parent never intercepts pinch
                                if (isMultiTouch) {
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                                continue
                            }

                            if (latestConfig.zoomEnabled && isMultiTouch && abs(zoomChange - 1f) > 0.002f) {
                                val before = userZoom
                                userZoom = (before * zoomChange).coerceIn(latestConfig.minZoom, latestConfig.maxZoom)
                                // Keep the same cover under the midpoint of the two fingers.
                                val pivot = event.calculateCentroid(useCurrent = false)
                                val correction = 1f / userZoom - 1f / before
                                accumX += (pivot.x - size.width * 0.5f) * correction
                                accumY += (pivot.y - (size.height - dockPx) * 0.5f) * correction
                            }

                            val mode = latestScrollMode
                            val sens = if (isMultiTouch) 1f else latestConfig.swipeSensitivity
                            val gain = if (mode == LibraryScrollMode.EXPONENTIAL && !isMultiTouch) {
                                val d = hypot(pan.x, pan.y)
                                1f + (exp(min(d / 28f, 1.75f)) - 1f) * 0.55f
                            } else 1f
                            val zoomDiv = userZoom.coerceAtLeast(0.4f)
                            accumX += pan.x * sens * gain / zoomDiv
                            accumY += pan.y * sens * gain / zoomDiv
                            if (hypot(accumX, accumY) > 6f) movedPan = true

                            var fingerSpeed = 0f
                            if (!isMultiTouch && !wasPinching) {
                                val lead = pressed.first()
                                velocityTracker.addPosition(lead.uptimeMillis, lead.position)
                                val v = velocityTracker.calculateVelocity()
                                fingerSpeed = hypot(v.x, v.y)
                            }

                            val candidate = if (mode == LibraryScrollMode.ONE_STEP && !isMultiTouch) {
                                val limit = hexRadiusPx * 1.15f
                                val mag = hypot(accumX, accumY)
                                val scale = if (mag > limit && mag > 0f) limit / mag else 1f
                                clampPan(dragStartPanX + accumX * scale, dragStartPanY + accumY * scale)
                            } else {
                                clampPan(dragStartPanX + accumX, dragStartPanY + accumY, elastic = latestMotion.enabled)
                            }
                            if (latestMotion.enabled && !isMultiTouch && !wasPinching && mode != LibraryScrollMode.ONE_STEP) {
                                val cellIdx = nearestNodeIdx(candidate.x, candidate.y)
                                val cellPos = hexToPixel(coords[cellIdx].first, coords[cellIdx].second)
                                val (pullX, pullY) = clusterMagneticPull(
                                    panX = candidate.x,
                                    panY = candidate.y,
                                    cellX = cellPos.x,
                                    cellY = cellPos.y,
                                    hexRadiusPx = hexRadiusPx,
                                    fingerSpeedPxPerSec = fingerSpeed,
                                    strength = 1f,
                                )
                                livePanX = candidate.x + pullX
                                livePanY = candidate.y + pullY
                            } else {
                                livePanX = candidate.x
                                livePanY = candidate.y
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }

                    // A tap can interrupt an elastic return before drag slop is reached.
                    val finalX = if (gestureClaimed) livePanX else panXAnim.value
                    val finalY = if (gestureClaimed) livePanY else panYAnim.value
                    val stretched = hypot(finalX, finalY) > boundRadiusPx
                    if (gestureClaimed || stretched) {
                        val mode = latestScrollMode
                        val vel = if (!gestureClaimed || wasPinching) Offset.Zero else velocityTracker.calculateVelocity().let { Offset(it.x, it.y) }
                        val zoomDiv = userZoom.coerceAtLeast(0.4f)
                        val sens = latestConfig.swipeSensitivity
                        var vx = (vel.x * sens) / zoomDiv
                        var vy = (vel.y * sens) / zoomDiv
                        if (mode == LibraryScrollMode.EXPONENTIAL && !wasPinching && hypot(vx, vy) > 95f) {
                            val spd = hypot(vx, vy)
                            val boost = 1f + (exp(min(spd / 1350f, 1.35f)) - 1f) * 0.42f
                            vx *= boost
                            vy *= boost
                        }

                        val snapIdx = when (mode) {
                            LibraryScrollMode.EXPONENTIAL,
                            LibraryScrollMode.LINEAR,
                            LibraryScrollMode.FIXED,
                            -> {
                                if (!stretched && movedPan && !wasPinching && latestMotion.enabled) {
                                    val decel = when (mode) {
                                        LibraryScrollMode.EXPONENTIAL -> 0.9972f
                                        LibraryScrollMode.LINEAR -> 0.9958f
                                        else -> 0.990f
                                    }
                                    val projected = clampPan(
                                        finalX + projectMomentumPx(vx, decel),
                                        finalY + projectMomentumPx(vy, decel),
                                    )
                                    nearestNodeIdx(projected.x, projected.y)
                                } else {
                                    nearestNodeIdx(finalX, finalY)
                                }
                            }
                            LibraryScrollMode.ONE_STEP -> {
                                if (hypot(accumX, accumY) < 22f || wasPinching) {
                                    nearestNodeIdx(finalX, finalY)
                                } else {
                                    val (q0, r0) = coords[startNodeIdx]
                                    val p0 = hexToPixel(q0, r0)
                                    var bestNeighbor = startNodeIdx
                                    var bestDot = Float.NEGATIVE_INFINITY
                                    for (i in coords.indices) {
                                        val (q, r) = coords[i]
                                        val hexDist = (abs(q - q0) + abs(q + r - q0 - r0) + abs(r - r0)) / 2
                                        if (hexDist == 1) {
                                            val p = hexToPixel(q, r)
                                            val dot = (p.x - p0.x) * (-accumX) + (p.y - p0.y) * (-accumY)
                                            if (dot > bestDot) {
                                                bestDot = dot
                                                bestNeighbor = i
                                            }
                                        }
                                    }
                                    bestNeighbor
                                }
                            }
                        }

                        val targetPos = hexToPixel(coords[snapIdx].first, coords[snapIdx].second)
                        settlingTargetIdx = snapIdx
                        coastJob?.cancel()
                        coastJob = scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                            panXAnim.snapTo(finalX)
                            panYAnim.snapTo(finalY)
                            isGesturing = false
                            if (latestItems.isNotEmpty() && snapIdx in latestItems.indices) {
                                onActiveIndexChange(snapIdx)
                            }
                            if (latestMotion.enabled) {
                                val flickSpeed = hypot(vx, vy)
                                val settle = when {
                                    stretched -> spring<Float>(
                                        dampingRatio = 0.90f,
                                        stiffness = higSpringStiffness(0.42f, latestMotion.clampedSpeed),
                                    )
                                    flickSpeed > 320f -> spring<Float>(
                                        dampingRatio = 0.86f,
                                        stiffness = higSpringStiffness(0.42f, latestMotion.clampedSpeed),
                                    )
                                    else -> spring<Float>(
                                        dampingRatio = 0.84f,
                                        stiffness = higSpringStiffness(0.30f, latestMotion.clampedSpeed),
                                    )
                                }
                                val jx = launch {
                                    panXAnim.animateTo(-targetPos.x, settle, initialVelocity = vx.coerceIn(-2800f, 2800f))
                                }
                                val jy = launch {
                                    panYAnim.animateTo(-targetPos.y, settle, initialVelocity = vy.coerceIn(-2800f, 2800f))
                                }
                                jx.join()
                                jy.join()
                            } else {
                                panXAnim.snapTo(-targetPos.x)
                                panYAnim.snapTo(-targetPos.y)
                            }
                            if (settlingTargetIdx == snapIdx) settlingTargetIdx = -1
                        }
                    } else {
                        isGesturing = false
                    }
                    firstDown.let {}
                }
            }
            .testTag("cluster_honeycomb_stage"),
    ) {
        val cx = constraints.maxWidth * 0.5f
        // The covers fill the screen, and the focused one sits midway between the header and the buttons.
        val cy = (constraints.maxHeight - dockPx) * 0.5f
        val halfH = constraints.maxHeight - cy
        val activeZoom = if (safeConfig.zoomEnabled) userZoom.coerceIn(safeConfig.minZoom, safeConfig.maxZoom) else 1.0f
        val effZoom = activeZoom.coerceAtLeast(0.25f)
        // Allow for the fisheye pulling the outer ring inward, plus one moving ring.
        val warpMargin = 1f / (1f - 0.14f * safeConfig.fisheyeStrength.coerceIn(0f, 1.8f))
        val cullHalfW = cx / effZoom * warpMargin + nodeHalfPx
        val cullHalfH = halfH / effZoom * warpMargin + nodeHalfPx
        val useCascade = motion.enabled && !deepPerf
        val moving = isGesturing || panXAnim.isRunning || panYAnim.isRunning || settlingTargetIdx >= 0
        val useGpuBlur = Build.VERSION.SDK_INT >= 31 && motion.enabled && !deepPerf && !moving

        // Derived integer tile-window key: only recomposes ClusterHoneycombStage on cell crossings.
        val windowKey by remember(index, hexRadiusPx, cullHalfW, cullHalfH) {
            derivedStateOf {
                val px = if (isGesturing) livePanX else panXAnim.value
                val py = if (isGesturing) livePanY else panYAnim.value
                ClusterWindowKey(
                    gx = (-px / hexRadiusPx).roundToInt(),
                    gy = (-py / hexRadiusPx).roundToInt(),
                    hw = ceil(cullHalfW / hexRadiusPx).toInt() + 1,
                    hh = ceil(cullHalfH / hexRadiusPx).toInt() + 1,
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = activeZoom
                    scaleY = activeZoom
                    transformOrigin = TransformOrigin(0.5f, if (size.height > 0f) cy / size.height else 0.5f)
                },
        ) {
            val sharp = coverPixels(nodeHalfPx * 2f * activeZoom, safeConfig.artResolution.maxDimPx)
            val thumbnail = if (sharp in 1..144) sharp else 144
            val nodes = remember(index, windowKey) {
                index.window(
                    windowKey.gx.toFloat(),
                    windowKey.gy.toFloat(),
                    windowKey.hw.toFloat(),
                    windowKey.hh.toFloat(),
                ).sortedBy { id ->
                    val (q, r) = coords[id]
                    val dx = CLUSTER_SQRT3 * (q + r * 0.5f) - windowKey.gx
                    val dy = 1.5f * r - windowKey.gy
                    dx * dx + dy * dy
                }
            }
            val ahead = remember(index, windowKey) {
                // Prefetch the next ring without composing it or giving it a GPU layer.
                index.window(windowKey.gx.toFloat(), windowKey.gy.toFloat(),
                    windowKey.hw + 2f, windowKey.hh + 2f).filterNot(nodes.toHashSet()::contains)
            }
            WarmSpatialCovers(items, ahead, thumbnail)
            val maxLagPx = hexRadiusPx * 1.15f
            nodes.forEach { nodeIdx ->
                val (q, r) = coords[nodeIdx]
                val basePos = hexToPixel(q, r)
                key(nodeIdx) {
                    val item = items[nodeIdx]
                    val isCentered = nodeIdx == centeredNodeIdx
                    val pixels = if (isCentered && !moving) sharp else thumbnail
                    val nodeCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }

                    Box(
                        modifier = Modifier
                            .size(nodeSizeDp)
                            .zIndex(if (isCentered) 100f else 10f)
                            .onGloballyPositioned { nodeCoords[0] = it }
                            .graphicsLayer {
                                val tick = cascadeTick
                                val activePanX = if (isGesturing) livePanX else panXAnim.value
                                val activePanY = if (isGesturing) livePanY else panYAnim.value
                                val baseDx = basePos.x + activePanX
                                val baseDy = basePos.y + activePanY
                                val ringDist = hypot(baseDx, baseDy) / (hexRadiusPx * CLUSTER_SQRT3)
                                val nodePanX = if (useCascade && tick >= 0) {
                                    activePanX + cascade.lagOffsetX(ringDist, activePanX, maxLagPx)
                                } else activePanX
                                val nodePanY = if (useCascade && tick >= 0) {
                                    activePanY + cascade.lagOffsetY(ringDist, activePanY, maxLagPx)
                                } else activePanY
                                val focusIdx = centeredNodeIdx
                                val hasFocus = coords.isNotEmpty() && focusIdx in coords.indices && focusIdx != nodeIdx
                                val focusDx: Float
                                val focusDy: Float
                                val focusExtra: Float
                                if (hasFocus) {
                                    val fc = coords[focusIdx]
                                    val fp = hexToPixel(fc.first, fc.second)
                                    focusDx = fp.x + activePanX
                                    focusDy = fp.y + activePanY
                                    val fEdge = clusterEdge(focusDx, focusDy, cx, halfH, activeZoom)
                                    focusExtra = (clusterFisheyeScale(fEdge, safeConfig.fisheyeStrength) - 1f).coerceAtLeast(0f)
                                } else {
                                    focusDx = 0f
                                    focusDy = 0f
                                    focusExtra = 0f
                                }
                                val sample = clusterSampleVisual(
                                    rawDx = basePos.x + nodePanX,
                                    rawDy = basePos.y + nodePanY,
                                    hexRadiusPx = hexRadiusPx,
                                    halfWidth = cx,
                                    halfHeight = halfH,
                                    zoom = activeZoom,
                                    fisheyeStrength = safeConfig.fisheyeStrength,
                                    hasFocusAnchor = hasFocus,
                                    focusDx = focusDx,
                                    focusDy = focusDy,
                                    focusExtraScale = focusExtra,
                                )
                                translationX = cx + sample.dx - nodeHalfPx
                                translationY = cy + sample.dy - nodeHalfPx
                                val catchup = if (useCascade && tick >= 0) {
                                    cascade.ringCatchupScale(ringDist, activePanX, activePanY, hexRadiusPx)
                                } else 1f
                                val bloom = if (isCentered && useCascade && tick >= 0) {
                                    1f + cascade.focusBloomScale()
                                } else 1f
                                val nodeScale = (sample.scale * catchup * bloom)
                                    .coerceIn(0.32f, 1.30f)
                                val blurAmt = sample.blur
                                shape = CircleShape
                                scaleX = nodeScale
                                scaleY = nodeScale
                                alpha = if (useGpuBlur) sample.alpha else sample.alpha * (1f - 0.14f * blurAmt)
                                if (useGpuBlur && Build.VERSION.SDK_INT >= 31) {
                                    val step = (blurAmt * CLUSTER_BLUR_STEPS + 0.5f).toInt().coerceIn(0, CLUSTER_BLUR_STEPS)
                                    renderEffect = if (step == 0) {
                                        null
                                    } else {
                                        blurCache[step] ?: run {
                                            val radius = (CLUSTER_MAX_BLUR_DP * step / CLUSTER_BLUR_STEPS).dp.toPx()
                                            if (radius > 0.1f) {
                                                BlurEffect(radius, radius, TileMode.Clamp).also { blurCache[step] = it }
                                            } else null
                                        }
                                    }
                                } else {
                                    renderEffect = null
                                }
                                shadowElevation = if (!moving && isCentered && safeConfig.showGlow) 14.dp.toPx() else 0f
                            }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .then(
                                if (isCentered && safeConfig.showGlow) {
                                    Modifier.border(2.2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                } else if (isCentered) {
                                    Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                } else Modifier,
                            )
                            .spotlightAnchorBounds(item.primaryTrack.id)
                            .combinedClickable(
                                onClick = {
                                    if (firstTapInstaPlay || isCentered) {
                                        if (!isCentered) {
                                            onActiveIndexChange(nodeIdx)
                                        }
                                        val lc = nodeCoords[0]
                                        if (lc != null && lc.isAttached) {
                                            latestOnClusterLaunch(lc.boundsInRoot(), item.primaryTrack.uri.toString())
                                        }
                                        onActivateItem(item)
                                    } else {
                                        coastJob?.cancel()
                                        settlingTargetIdx = nodeIdx
                                        onActiveIndexChange(nodeIdx)
                                        coastJob = scope.launch {
                                            if (motion.enabled) {
                                                val jx = launch {
                                                    panXAnim.animateTo(-basePos.x, motion.smoothSpringSpec())
                                                }
                                                val jy = launch {
                                                    panYAnim.animateTo(-basePos.y, motion.smoothSpringSpec())
                                                }
                                                jx.join()
                                                jy.join()
                                            } else {
                                                panXAnim.snapTo(-basePos.x)
                                                panYAnim.snapTo(-basePos.y)
                                            }
                                            if (settlingTargetIdx == nodeIdx) settlingTargetIdx = -1
                                        }
                                    }
                                },
                                onLongClick = onLongPressItem?.let { cb -> { cb(item) } },
                            )
                            .semantics { contentDescription = "${item.title} by ${item.subtitle}" }
                            .testTag("cluster_node_$nodeIdx"),
                    ) {
                        if (safeConfig.gradientStyle == CardGradientStyle.DEFAULT) {
                            StitchTrackArtwork(
                                uri = item.primaryTrack.uri,
                                contentDescription = "${item.title} artwork",
                                maxDimPx = pixels,
                                coverUrl = item.primaryTrack.coverUrl,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            LibraryCardArtworkLayer(
                                uri = item.primaryTrack.uri,
                                trackKey = item.id,
                                contentDescription = "${item.title} artwork",
                                gradientStyle = safeConfig.gradientStyle,
                                resolutionPx = pixels,
                                isHorizontalGradient = false,
                                isFocused = isCentered,
                                shape = CircleShape,
                                coverUrl = item.primaryTrack.coverUrl,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 1-point perspective hallway with physical running cadence and heavy doors:
 * - Forward seek slams/bashes through each door threshold with inertial hinge swing & stride bounce.
 * - Backward seek pulls & slams the previous heavy door firmly back into its frame.
 * - Customizable Camera Shake attribute.
 */
@Composable
fun DoorFlipLibraryStage(
    scrollMode: LibraryScrollMode,
    config: DoorFlipConfig,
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
    val safeConfig = config.clamped()
    val numText = (activeIndex + 1).toString().padStart(2, '0')
    val totalText = items.size.toString().padStart(2, '0')
    LaunchedEffect(numText, totalText) {
        onHeaderReadout("$numText / $totalText")
    }

    val doorPos = remember(items.size) { Animatable(activeIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var settlingTarget by remember { mutableStateOf<Int?>(null) }
    var liveDoorPos by remember(items.size) { mutableFloatStateOf(activeIndex.toFloat()) }
    var shakeEnergy by remember { mutableFloatStateOf(0f) }
    var impactEnergy by remember { mutableFloatStateOf(0f) }
    var strideFov by remember { mutableFloatStateOf(1f) }
    var shakeTimeSec by remember { mutableFloatStateOf(0f) }
    var camShakeX by remember { mutableFloatStateOf(0f) }
    var camShakeY by remember { mutableFloatStateOf(0f) }
    var camShakeRoll by remember { mutableFloatStateOf(0f) }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val outlineColor = MaterialTheme.colorScheme.outline

    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val emitUiTick = LocalUiSoundTick.current
    val latestItems by rememberUpdatedState(items)
    val latestOnIdx by rememberUpdatedState(onActiveIndexChange)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)
    val latestDeepPerf by rememberUpdatedState(deepPerf)
    val latestConfig by rememberUpdatedState(safeConfig)

    LaunchedEffect(doorPos, items.size) {
        snapshotFlow { if (isDragging) liveDoorPos else doorPos.value }.collect { onLiveScrollPos?.invoke(it) }
    }

    LaunchedEffect(doorPos, items.size) {
        if (items.size > 1) {
            snapshotFlow {
                val p = if (isDragging) liveDoorPos else doorPos.value
                floor(p + 0.14f).toInt()
            }
                .distinctUntilChanged()
                .drop(1)
                .collect { emitUiTick() }
        }
    }

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty() && settlingTarget != activeIndex) {
            settlingTarget = null
            val curWrapped = wrapIndex(doorPos.value.roundToInt(), items.size)
            if (curWrapped != activeIndex) {
                val target = shortestWrapTarget(doorPos.value, activeIndex, items.size)
                if (latestMotion.enabled && !latestDeepPerf && abs(target - doorPos.value) <= 3.5f) {
                    doorPos.animateTo(
                        targetValue = target,
                        animationSpec = latestMotion.iceGlideKeyframes(
                            from = doorPos.value,
                            to = target,
                            baseMs = 460,
                        ),
                    )
                } else {
                    doorPos.snapTo(activeIndex.toFloat())
                }
            }
        }
    }

    // Running-down-hallway camera shake + heavy door threshold bash/slam impact simulation (dt-independent)
    LaunchedEffect(motion.enabled, deepPerf) {
        if (!motion.enabled || deepPerf) {
            shakeEnergy = 0f
            impactEnergy = 0f
            strideFov = 1f
            camShakeX = 0f
            camShakeY = 0f
            camShakeRoll = 0f
            return@LaunchedEffect
        }
        var lastNanos = 0L
        var prevPos = if (isDragging) liveDoorPos else doorPos.value
        while (true) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos

                val curPos = if (isDragging) liveDoorPos else doorPos.value
                val speed = (curPos - prevPos) / dt
                val absSpeed = abs(speed)

                if (!latestMotion.enabled) {
                    shakeEnergy = 0f
                    impactEnergy = 0f
                    strideFov = 1f
                    camShakeX = 0f
                    camShakeY = 0f
                    camShakeRoll = 0f
                    prevPos = curPos
                    return@withFrameNanos
                }

                // Detect crossing a heavy door threshold (bash open going forward, slam shut going backward)
                val crossedDoor = floor(curPos + 0.14f) != floor(prevPos + 0.14f)
                if (crossedDoor && absSpeed > 0.35f) {
                    val kick = (0.45f + (absSpeed / 3.5f).coerceIn(0f, 0.55f)) * latestConfig.doorWeight
                    impactEnergy = max(impactEnergy, kick.coerceIn(0f, 1.5f))
                }
                prevPos = curPos

                val targetEnergy = (absSpeed / 2.2f).coerceIn(0f, 1f)
                shakeEnergy += (targetEnergy - shakeEnergy) * (1f - exp(-12f * dt))
                impactEnergy *= exp(-9.5f * dt)

                // Forward running FOV lean (subtle zoom surge between footsteps)
                val posFrac = curPos - floor(curPos)
                val targetFov = 1f + sin(posFrac * PI.toFloat()) * 0.035f * shakeEnergy
                strideFov += (targetFov - strideFov) * (1f - exp(-14f * dt))

                val shakeGain = if (latestConfig.cameraShake) latestConfig.shakeIntensity else 0f
                val totalEnergy = (shakeEnergy + impactEnergy * 0.85f) * shakeGain
                if (totalEnergy > 0.004f) {
                    shakeTimeSec += dt
                    val strideFreq = (6.8f + absSpeed * 2.1f).coerceIn(6.8f, 14.5f)
                    val stepBob = -abs(sin(curPos * PI.toFloat())) * 8.5f * shakeEnergy * shakeGain
                    val bashJoltY = sin(shakeTimeSec * 28f) * 5.2f * impactEnergy * shakeGain
                    val bashJoltX = cos(shakeTimeSec * 24f) * 4.2f * impactEnergy * shakeGain
                    val t = shakeTimeSec
                    camShakeX = bashJoltX + (sin(t * strideFreq) * 0.65f + sin(t * 15.1f) * 0.35f) * 3.8f * shakeEnergy * shakeGain
                    camShakeY = stepBob + bashJoltY + (cos(t * strideFreq * 0.9f) * 0.55f) * 3.0f * shakeEnergy * shakeGain
                    camShakeRoll = (sin(t * strideFreq * 0.5f) * 1.9f + impactEnergy * 1.4f * sign(speed)) * shakeGain *
                        (shakeEnergy + impactEnergy * 0.5f).coerceIn(0f, 1.4f)
                } else {
                    camShakeX = 0f
                    camShakeY = 0f
                    camShakeRoll = 0f
                }
            }
            val restingPos = if (isDragging) liveDoorPos else doorPos.value
            if (restingPos == prevPos && shakeEnergy < 0.002f && impactEnergy < 0.002f && abs(strideFov - 1f) < 0.0005f) {
                // Nothing moves, so sleep until the doors do.
                shakeEnergy = 0f
                impactEnergy = 0f
                strideFov = 1f
                camShakeX = 0f
                camShakeY = 0f
                camShakeRoll = 0f
                snapshotFlow { if (isDragging) liveDoorPos else doorPos.value }.first { it != prevPos }
                lastNanos = 0L
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(items.size, safeConfig.doorWeight, safeConfig.continuousScroll, safeConfig.swipeSensitivity) {
                var dragStartDoor = 0f
                var totalDragX = 0f
                val velocityTracker = VelocityTracker()
                val dragScale = 210f * (0.75f + safeConfig.doorWeight * 0.25f)
                detectHorizontalDragGestures(
                    onDragStart = {
                        val currentPos = doorPos.value
                        isDragging = true
                        settlingTarget = null
                        liveDoorPos = currentPos
                        totalDragX = 0f
                        velocityTracker.resetTracking()
                        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { doorPos.stop() }
                        dragStartDoor = currentPos
                    },
                    onHorizontalDrag = { change, delta ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val sensDelta = delta * latestConfig.swipeSensitivity
                        totalDragX += sensDelta
                        if (latestItems.isNotEmpty()) {
                            val mode = latestScrollMode
                            val continuous = latestConfig.continuousScroll && mode != LibraryScrollMode.ONE_STEP
                            liveDoorPos = if (continuous) {
                                val stepDelta = when (mode) {
                                    LibraryScrollMode.EXPONENTIAL -> {
                                        val raw = -sensDelta / dragScale
                                        sign(raw) * (abs(raw) + 0.45f * (exp(min(abs(raw) * 2.6f, 2.0f)) - 1f))
                                    }
                                    LibraryScrollMode.LINEAR -> -sensDelta / dragScale
                                    LibraryScrollMode.FIXED -> -sensDelta / (dragScale * 1.1f)
                                    LibraryScrollMode.ONE_STEP -> -sensDelta / (dragScale * 1.1f)
                                }
                                liveDoorPos + stepDelta
                            } else {
                                val progress = (-totalDragX / (dragScale * 1.1f)).coerceIn(-0.85f, 0.85f)
                                dragStartDoor + progress
                            }
                        }
                    },
                    onDragEnd = {
                        val list = latestItems
                        if (list.isEmpty()) {
                            isDragging = false
                            return@detectHorizontalDragGestures
                        }
                        val mode = latestScrollMode
                        val vx = velocityTracker.calculateVelocity().x * latestConfig.swipeSensitivity
                        val baseSlot = dragStartDoor.roundToInt()
                        val curPos = liveDoorPos
                        val continuous = latestConfig.continuousScroll && mode != LibraryScrollMode.ONE_STEP
                        val targetSlot = if (!continuous) {
                            when {
                                totalDragX < -24f || vx < -340f -> baseSlot + 1
                                totalDragX > 24f || vx > 340f -> baseSlot - 1
                                else -> baseSlot
                            }
                        } else {
                            when (mode) {
                                LibraryScrollMode.EXPONENTIAL -> {
                                    val expCoast = if (abs(vx) > 220f) {
                                        -sign(vx) * (exp(min(abs(vx) / 1020f, 2.2f)) - 1f) * 1.50f
                                    } else 0f
                                    val rawTarget = (curPos + expCoast).roundToInt()
                                    if (rawTarget != baseSlot) {
                                        rawTarget
                                    } else when {
                                        totalDragX < -24f -> baseSlot + 1
                                        totalDragX > 24f -> baseSlot - 1
                                        else -> baseSlot
                                    }
                                }
                                LibraryScrollMode.LINEAR -> {
                                    val rawTarget = (curPos - vx / 950f).roundToInt()
                                    if (rawTarget != baseSlot) {
                                        rawTarget
                                    } else when {
                                        totalDragX < -26f -> baseSlot + 1
                                        totalDragX > 26f -> baseSlot - 1
                                        else -> baseSlot
                                    }
                                }
                                LibraryScrollMode.FIXED -> {
                                    val moved = curPos.roundToInt()
                                    if (moved != baseSlot) {
                                        moved
                                    } else when {
                                        totalDragX < -28f -> baseSlot + 1
                                        totalDragX > 28f -> baseSlot - 1
                                        else -> baseSlot
                                    }
                                }
                                LibraryScrollMode.ONE_STEP -> {
                                    when {
                                        totalDragX < -28f -> baseSlot + 1
                                        totalDragX > 28f -> baseSlot - 1
                                        else -> baseSlot
                                    }
                                }
                            }
                        }
                        val wrappedTarget = wrapIndex(targetSlot, list.size)
                        settlingTarget = wrappedTarget
                        isDragging = false
                        val stepCount = abs(targetSlot.toFloat() - curPos).coerceAtLeast(1f)
                        val durMs = ((420f + (stepCount - 1f) * 135f) * (0.85f + 0.15f * latestConfig.doorWeight))
                            .roundToInt()
                            .coerceIn(380, 1650)
                        latestOnIdx(wrappedTarget)
                        val initialDoorVel = (-vx / dragScale).coerceIn(-18f, 18f)
                        scope.launch {
                            doorPos.snapTo(curPos)
                            if (latestMotion.enabled && !latestDeepPerf) {
                                doorPos.animateTo(
                                    targetValue = targetSlot.toFloat(),
                                    animationSpec = latestMotion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.36f),
                                    initialVelocity = initialDoorVel,
                                )
                            } else {
                                doorPos.snapTo(targetSlot.toFloat())
                            }
                            if (settlingTarget == wrappedTarget) settlingTarget = null
                        }
                    },
                    onDragCancel = {
                        val baseSlot = dragStartDoor.roundToInt()
                        val curPos = liveDoorPos
                        val wrappedBase = wrapIndex(baseSlot, latestItems.size.coerceAtLeast(1))
                        settlingTarget = wrappedBase
                        isDragging = false
                        scope.launch {
                            doorPos.snapTo(curPos)
                            if (latestMotion.enabled && !latestDeepPerf) {
                                doorPos.animateTo(
                                    targetValue = baseSlot.toFloat(),
                                    animationSpec = latestMotion.smoothSpringSpec(),
                                )
                            } else {
                                doorPos.snapTo(baseSlot.toFloat())
                            }
                            if (settlingTarget == wrappedBase) settlingTarget = null
                        }
                    },
                )
            }
            .graphicsLayer {
                translationX = camShakeX.dp.toPx()
                translationY = camShakeY.dp.toPx()
                rotationZ = camShakeRoll
                scaleX = strideFov
                scaleY = strideFov
            }
            .testTag("door_flip_stage"),
        contentAlignment = Alignment.Center,
    ) {
        val dock = LocalStageDock.current
        if (safeConfig.showHallwayLines) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val sx = size.width / 390f
                val open = size.height - dock.toPx()
                val sy = open / 760f
                val vx = 195f * sx
                val vy = open * 0.5f
                val corners = listOf(
                    Offset(0f, 0f),
                    Offset(size.width, 0f),
                    Offset(0f, size.height),
                    Offset(size.width, size.height),
                )
                corners.forEach { corner ->
                    drawLine(
                        color = primaryColor.copy(alpha = 0.26f),
                        start = corner,
                        end = Offset(vx, vy),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                val secondaryOffsets = listOf(
                    Offset(95f * sx, 0f),
                    Offset(295f * sx, 0f),
                    Offset(95f * sx, size.height),
                    Offset(295f * sx, size.height),
                )
                secondaryOffsets.forEach { pt ->
                    drawLine(
                        color = secondaryColor.copy(alpha = 0.14f),
                        start = pt,
                        end = Offset(vx, vy),
                        strokeWidth = 0.7.dp.toPx(),
                    )
                }

                val frac = (if (isDragging) liveDoorPos else doorPos.value).let { it - floor(it) }
                for (ring in -1..(safeConfig.hallwayDepth + 1)) {
                    val depth = (ring - frac).coerceAtLeast(-0.8f)
                    val s = 0.56f.pow(depth)
                    if (s in 0.05f..1.85f) {
                        val w = 322f * sx * s
                        val h = 560f * sy * s
                        val left = vx - w * 0.5f
                        val top = vy - h * 0.5f
                        val fade = when {
                            depth < 0f -> (1f + depth / 0.8f).coerceIn(0f, 1f)
                            depth > safeConfig.hallwayDepth - 0.5f -> (1f - (depth - (safeConfig.hallwayDepth - 0.5f)) / 1.5f).coerceIn(0f, 1f)
                            else -> 1f
                        }
                        val color = when {
                            ring % 3 == 0 -> primaryColor.copy(alpha = 0.24f * fade)
                            ring % 3 == 1 -> secondaryColor.copy(alpha = 0.18f * fade)
                            else -> outlineColor.copy(alpha = 0.22f * fade)
                        }
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(left, top),
                            size = Size(w, h),
                            cornerRadius = CornerRadius(10.dp.toPx() * s, 10.dp.toPx() * s),
                            style = Stroke(width = 0.85.dp.toPx()),
                        )
                    }
                }
            }
        }

        val doorFitW = min(safeConfig.doorWidthDp, (maxWidth.value * 0.86f).coerceAtLeast(150f))
        val doorFitH = min(safeConfig.doorHeightDp, ((maxHeight - dock).value * 0.88f).coerceAtLeast(180f))
        val doorScale = min(doorFitW / safeConfig.doorWidthDp, doorFitH / safeConfig.doorHeightDp).coerceIn(0.45f, 1.30f)

        Box(
            modifier = Modifier
                .offset(y = -dock / 2)
                .width((safeConfig.doorWidthDp * doorScale).dp)
                .height((safeConfig.doorHeightDp * doorScale).dp),
            contentAlignment = Alignment.Center,
        ) {
            val curDoorPos = if (isDragging) liveDoorPos else doorPos.value
            val lowSlot = floor(curDoorPos).toInt() - 1
            val highSlot = ceil(curDoorPos).toInt() + safeConfig.hallwayDepth

            for (slot in lowSlot..highSlot) {
                key(slot) {
                    val item = items[wrapIndex(slot, items.size)]
                    val opensRight = (abs(slot) % 2 == 0)
                    val relNow = slot - curDoorPos
                    val isFrontDoor = abs(relNow) < 0.35f

                    DeckRichCard(
                        item = item,
                        gradientStyle = safeConfig.gradientStyle,
                        artResolutionPx = safeConfig.artResolution.maxDimPx,
                        showGlow = isFrontDoor,
                        borderColor = if (isFrontDoor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        onClick = {
                            if (firstTapInstaPlay || isFrontDoor) {
                                if (!isFrontDoor && items.isNotEmpty()) {
                                    onActiveIndexChange(wrapIndex(slot, items.size))
                                }
                                onActivateItem(item)
                            } else if (items.isNotEmpty()) {
                                val target = slot
                                val wrappedTarget = wrapIndex(target, items.size)
                                settlingTarget = wrappedTarget
                                onActiveIndexChange(wrappedTarget)
                                scope.launch {
                                    if (motion.enabled && !deepPerf) {
                                        val fromPos = doorPos.value
                                        doorPos.animateTo(
                                            targetValue = target.toFloat(),
                                            animationSpec = motion.iceGlideKeyframes(fromPos, target.toFloat(), 520),
                                        )
                                    } else {
                                        doorPos.snapTo(target.toFloat())
                                    }
                                    if (settlingTarget == wrappedTarget) settlingTarget = null
                                }
                            }
                        },
                        onLongClick = onLongPressItem?.let { cb -> { cb(item) } },
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(20f - relNow)
                            .graphicsLayer {
                                val activeDoorPos = if (isDragging) liveDoorPos else doorPos.value
                                val r = slot - activeDoorPos
                                cameraDistance = 14f * density.density
                                if (r >= 0f) {
                                    // Standing before door or rushing down corridor toward distant doors
                                    val hallScale = 0.54f.pow(r)
                                    val depthLimit = safeConfig.hallwayDepth.toFloat()
                                    val hallAlpha = when {
                                        r <= 1f -> 1f
                                        r <= depthLimit -> (1f - (r - 1f) / depthLimit * 0.72f).coerceIn(0.20f, 1f)
                                        else -> (0.20f - (r - depthLimit) * 0.20f).coerceIn(0f, 0.20f)
                                    }
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                    scaleX = hallScale
                                    scaleY = hallScale
                                    alpha = hallAlpha
                                    rotationY = 0f
                                    translationX = 0f
                                } else {
                                    // Heavy physical door bash open (forward) / slam shut (backward)
                                    val p = (-r).coerceIn(0f, 1.2f)
                                    val weight = safeConfig.doorWeight
                                    val resistanceShift = (0.06f * weight).coerceAtMost(0.14f)
                                    val swingNorm = ((p - resistanceShift * 0.4f) / 0.54f).coerceIn(0f, 1f)
                                    val swingT = FastOutSlowInEasing.transform(swingNorm)
                                    val hingeRecoil = sin(swingNorm * PI.toFloat()) * 10f * weight
                                    val walkT = ((p - 0.08f) / 0.92f).coerceIn(0f, 1f)
                                    val hingeDir = if (opensRight) -1f else 1f
                                    val doorAngle = hingeDir * (swingT * 102f + hingeRecoil)
                                    val passScale = 1f + walkT * (0.72f + 0.14f * weight)
                                    val passShiftX = (if (opensRight) 1f else -1f) * walkT * 188.dp.toPx()
                                    val passAlpha = (1f - ((p - 0.56f) / 0.44f).coerceIn(0f, 1f))

                                    transformOrigin = if (opensRight) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
                                    rotationY = doorAngle
                                    scaleX = passScale
                                    scaleY = passScale
                                    translationX = passShiftX
                                    alpha = passAlpha
                                }
                            }
                            .then(if (isFrontDoor) Modifier.testTag("door_flip_front") else Modifier),
                    )
                }
            }
        }
    }
}




@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeckRichCard(
    item: LibraryBrowserItem,
    gradientStyle: CardGradientStyle,
    artResolutionPx: Int,
    showGlow: Boolean,
    borderColor: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val titleColor = cardTitleColorForGradient(gradientStyle)
    val subtitleColor = cardSubtitleColorForGradient(gradientStyle)

    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                width = if (showGlow) 1.5.dp else 1.dp,
                color = borderColor,
                shape = shape,
            )
            .spotlightAnchorBounds(item.primaryTrack.id)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        LibraryCardArtworkLayer(
            uri = item.primaryTrack.uri,
            trackKey = item.id,
            contentDescription = "${item.title} artwork",
            gradientStyle = gradientStyle,
            resolutionPx = artResolutionPx,
            isHorizontalGradient = false,
            isFocused = showGlow,
            shape = shape,
            coverUrl = item.primaryTrack.coverUrl,
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.headlineSmall,
                color = titleColor,
                maxLines = 2,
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
                    text = item.durationLabel,
                    style = MonoSmStyle,
                    color = titleColor,
                )
            }
        }
    }
}


internal fun clusterEdge(x: Float, y: Float, halfWidth: Float, halfHeight: Float, zoom: Float): Float =
    (hypot(x / halfWidth.coerceAtLeast(1f), y / halfHeight.coerceAtLeast(1f)) * zoom).coerceIn(0f, 1f)

internal fun clusterResistance(excess: Float, radius: Float): Float =
    (excess * radius * 0.55f) / (radius + 0.55f * excess)
