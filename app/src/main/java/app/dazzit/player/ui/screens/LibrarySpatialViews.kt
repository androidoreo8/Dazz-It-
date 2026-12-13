package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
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
 * Stacked physical card deck with peel-away swipe right/left and key-stable underlying cards.
 */
@Composable
fun CardDeckLibraryStage(
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val remaining = (items.size - activeIndex).coerceAtLeast(0)
    LaunchedEffect(remaining) {
        onHeaderReadout("$remaining LEFT")
    }

    val dragAnim = remember { Animatable(0f) }
    val flyProgress = remember { Animatable(0f) }
    var flyingItemIdx by remember { mutableStateOf<Int?>(null) }
    var flyDirection by remember { mutableIntStateOf(1) }
    val motion = LocalDazzitMotion.current
    val scope = rememberCoroutineScope()
    val latestIdx by rememberUpdatedState(activeIndex)
    val latestItems by rememberUpdatedState(items)
    val latestOnIdx by rememberUpdatedState(onActiveIndexChange)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        XmbSilkWaveBackdrop(modifier = Modifier.fillMaxSize(), alpha = 0.25f)

        Box(
            modifier = Modifier
                .width(256.dp)
                .height(352.dp)
                .pointerInput(Unit) {
                    val velocityTracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                            scope.launch { dragAnim.stop() }
                        },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            scope.launch { dragAnim.snapTo(dragAnim.value + delta) }
                        },
                        onDragEnd = {
                            val list = latestItems
                            val idx = latestIdx
                            val dx = dragAnim.value
                            val vx = velocityTracker.calculateVelocity().x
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
                                    val nextIdx = (idx + steps).coerceAtMost(list.lastIndex)
                                    flyingItemIdx = idx
                                    flyDirection = 1
                                    latestOnIdx(nextIdx)
                                    scope.launch {
                                        dragAnim.snapTo(0f)
                                        if (latestMotion.enabled) {
                                            flyProgress.snapTo(0f)
                                            flyProgress.animateTo(1f, latestMotion.tweenSpec(320, easing = FastOutSlowInEasing))
                                        }
                                        flyingItemIdx = null
                                    }
                                } else if (dir < 0f && idx > 0) {
                                    val prevIdx = (idx - steps).coerceAtLeast(0)
                                    flyingItemIdx = prevIdx
                                    flyDirection = -1
                                    latestOnIdx(prevIdx)
                                    scope.launch {
                                        dragAnim.snapTo(0f)
                                        if (latestMotion.enabled) {
                                            flyProgress.snapTo(0f)
                                            flyProgress.animateTo(1f, latestMotion.tweenSpec(320, easing = FastOutSlowInEasing))
                                        }
                                        flyingItemIdx = null
                                    }
                                } else {
                                    scope.launch {
                                        if (latestMotion.enabled) {
                                            dragAnim.animateTo(0f, latestMotion.springSpec(dampingRatio = 0.82f, baseStiffness = 380f))
                                        } else {
                                            dragAnim.snapTo(0f)
                                        }
                                    }
                                }
                            } else {
                                scope.launch {
                                    if (latestMotion.enabled) {
                                        dragAnim.animateTo(0f, latestMotion.springSpec(dampingRatio = 0.82f, baseStiffness = 380f))
                                    } else {
                                        dragAnim.snapTo(0f)
                                    }
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                if (latestMotion.enabled) {
                                    dragAnim.animateTo(0f, latestMotion.springSpec(dampingRatio = 0.82f, baseStiffness = 380f))
                                } else {
                                    dragAnim.snapTo(0f)
                                }
                            }
                        },
                    )
                }
                .testTag("card_deck_stage"),
        ) {
            // Physical deck thickness layers behind cards
            val visibleLayers = (remaining - 1).coerceIn(0, 10)
            for (layer in visibleLayers downTo 1) {
                val offX = layer * 1.2f
                val offY = layer * 3.5f
                val layerScale = (1f - layer * 0.014f).coerceAtLeast(0.86f)
                val layerAlpha = (0.92f - layer * 0.07f).coerceAtLeast(0.25f)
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

            // Render next card underneath and active top card with stable track index keys so artwork never flickers
            val safeIdx = wrapIndex(activeIndex, items.size)
            val deckSlots = buildList {
                if (items.size > 1 && safeIdx < items.lastIndex) add(safeIdx + 1)
                add(safeIdx)
            }

            deckSlots.forEach { slotIdx ->
                key(slotIdx) {
                    val item = items[slotIdx]
                    val isTop = slotIdx == safeIdx
                    DeckRichCard(
                        item = item,
                        borderColor = if (isTop) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        onClick = { if (isTop) onActivateItem(item) },
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(if (isTop) 2f else 1f)
                            .graphicsLayer {
                                if (isTop) {
                                    val dx = dragAnim.value
                                    val rotZ = if (dx > 0f && activeIndex < items.lastIndex) min(18f, dx * 0.09f) else 0f
                                    val liftY = if (dx > 0f && activeIndex < items.lastIndex) -min(28f, dx * 0.14f) else 0f
                                    val peelX = if (dx > 0f && activeIndex < items.lastIndex) dx else dx * 0.18f
                                    translationX = peelX
                                    translationY = liftY.dp.toPx()
                                    rotationZ = rotZ
                                } else {
                                    val pull = (abs(dragAnim.value) / 220f).coerceIn(0f, 1f)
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

            // Flying card overlay when swiping forward or back
            val departedIdx = flyingItemIdx
            if (departedIdx != null) {
                key("fly_$departedIdx") {
                    val departed = items[wrapIndex(departedIdx, items.size)]
                    val t = flyProgress.value
                    DeckRichCard(
                        item = departed,
                        borderColor = MaterialTheme.colorScheme.outline,
                        onClick = {},
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(3f)
                            .graphicsLayer {
                                if (flyDirection > 0) {
                                    translationX = t * 300.dp.toPx()
                                    translationY = -t * 42.dp.toPx()
                                    rotationZ = t * 22f
                                    alpha = 1f - t
                                } else {
                                    val rev = 1f - t
                                    translationX = rev * 300.dp.toPx()
                                    translationY = -rev * 42.dp.toPx()
                                    rotationZ = rev * 22f
                                    alpha = t
                                }
                            },
                    )
                }
            }
        }
    }
}

/**
 * 61-node Hexagonal Honeycomb Fisheye Cluster with zero-recomposition pan/inertia and stable artwork keys.
 */
@Composable
fun ClusterHoneycombStage(
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout(null) }
    val coords = remember {
        buildList {
            for (r in -4..4) {
                for (q in -4..4) {
                    if (abs(q + r) <= 4) add(q to r)
                }
            }
        }
    }
    val density = LocalDensity.current
    val hexRadiusPx = with(density) { 58.dp.toPx() }
    val nodeSizeDp = 96.dp
    val nodeHalfPx = with(density) { (nodeSizeDp / 2).toPx() }
    val maxPanPx = with(density) { 220.dp.toPx() }
    val maxDistPx = with(density) { 260.dp.toPx() }

    fun hexToPixel(q: Int, r: Int): Offset {
        val x = hexRadiusPx * (sqrt(3f) * q + (sqrt(3f) / 2f) * r)
        val y = hexRadiusPx * (1.5f * r)
        return Offset(x, y)
    }

    val motion = LocalDazzitMotion.current
    val panXAnim = remember { Animatable(0f) }
    val panYAnim = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val latestItems by rememberUpdatedState(items)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)

    // Derived centered node index so panning does not recompose all 61 nodes; only the highlighted ring updates.
    val centeredNodeIdx by remember(coords, hexRadiusPx) {
        derivedStateOf {
            val px = panXAnim.value
            val py = panYAnim.value
            var bestIdx = 0
            var bestDist = Float.MAX_VALUE
            for (i in coords.indices) {
                val (q, r) = coords[i]
                val pos = hexToPixel(q, r)
                val d = hypot(pos.x + px, pos.y + py)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = i
                }
            }
            bestIdx
        }
    }

    LaunchedEffect(activeIndex, items.size) {
        if (items.isNotEmpty()) {
            val currentWrapped = wrapIndex(centeredNodeIdx, items.size)
            if (currentWrapped != activeIndex) {
                val targetNodeIdx = coords.indices.firstOrNull { wrapIndex(it, items.size) == activeIndex } ?: 0
                val targetPos = hexToPixel(coords[targetNodeIdx].first, coords[targetNodeIdx].second)
                if (latestMotion.enabled) {
                    val spec = latestMotion.springSpec<Float>(dampingRatio = 0.84f, baseStiffness = 280f)
                    launch { panXAnim.animateTo(-targetPos.x, spec) }
                    launch { panYAnim.animateTo(-targetPos.y, spec) }
                } else {
                    launch { panXAnim.snapTo(-targetPos.x) }
                    launch { panYAnim.snapTo(-targetPos.y) }
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                var moved = false
                var dragStartPanX = 0f
                var dragStartPanY = 0f
                var startNodeIdx = 0
                var accumX = 0f
                var accumY = 0f
                val velocityTracker = VelocityTracker()
                detectDragGestures(
                    onDragStart = {
                        moved = false
                        velocityTracker.resetTracking()
                        scope.launch {
                            panXAnim.stop()
                            panYAnim.stop()
                        }
                        dragStartPanX = panXAnim.value
                        dragStartPanY = panYAnim.value
                        startNodeIdx = centeredNodeIdx
                        accumX = 0f
                        accumY = 0f
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val mode = latestScrollMode
                        val gain = if (mode == LibraryScrollMode.EXPONENTIAL) {
                            val d = hypot(drag.x, drag.y)
                            1f + (exp(min(d / 28f, 1.75f)) - 1f) * 0.55f
                        } else 1f
                        accumX += drag.x * gain
                        accumY += drag.y * gain
                        if (hypot(accumX, accumY) > 6f) moved = true
                        val nx: Float
                        val ny: Float
                        if (mode == LibraryScrollMode.ONE_STEP) {
                            val limit = hexRadiusPx * 1.15f
                            val mag = hypot(accumX, accumY)
                            val scale = if (mag > limit && mag > 0f) limit / mag else 1f
                            nx = (dragStartPanX + accumX * scale).coerceIn(-maxPanPx, maxPanPx)
                            ny = (dragStartPanY + accumY * scale).coerceIn(-maxPanPx, maxPanPx)
                        } else {
                            nx = (dragStartPanX + accumX).coerceIn(-maxPanPx, maxPanPx)
                            ny = (dragStartPanY + accumY).coerceIn(-maxPanPx, maxPanPx)
                        }
                        scope.launch {
                            panXAnim.snapTo(nx)
                            panYAnim.snapTo(ny)
                        }
                    },
                    onDragEnd = {
                        if (moved) {
                            val mode = latestScrollMode
                            val vel = velocityTracker.calculateVelocity()
                            val snapIdx = when (mode) {
                                LibraryScrollMode.EXPONENTIAL -> {
                                    val speed = hypot(vel.x, vel.y)
                                    val boost = if (speed > 120f) {
                                        (exp(min(speed / 1200f, 2.0f)) - 1f) * 0.16f
                                    } else 0f
                                    val projX = (panXAnim.value + (if (speed > 0f) (vel.x / speed) * speed * boost else 0f) + vel.x * 0.10f)
                                        .coerceIn(-maxPanPx, maxPanPx)
                                    val projY = (panYAnim.value + (if (speed > 0f) (vel.y / speed) * speed * boost else 0f) + vel.y * 0.10f)
                                        .coerceIn(-maxPanPx, maxPanPx)
                                    var bestI = 0
                                    var bestD = Float.MAX_VALUE
                                    for (i in coords.indices) {
                                        val p = hexToPixel(coords[i].first, coords[i].second)
                                        val d = hypot(p.x + projX, p.y + projY)
                                        if (d < bestD) {
                                            bestD = d
                                            bestI = i
                                        }
                                    }
                                    bestI
                                }
                                LibraryScrollMode.LINEAR -> {
                                    val projX = (panXAnim.value + vel.x * 0.14f).coerceIn(-maxPanPx, maxPanPx)
                                    val projY = (panYAnim.value + vel.y * 0.14f).coerceIn(-maxPanPx, maxPanPx)
                                    var bestI = 0
                                    var bestD = Float.MAX_VALUE
                                    for (i in coords.indices) {
                                        val p = hexToPixel(coords[i].first, coords[i].second)
                                        val d = hypot(p.x + projX, p.y + projY)
                                        if (d < bestD) {
                                            bestD = d
                                            bestI = i
                                        }
                                    }
                                    bestI
                                }
                                LibraryScrollMode.FIXED -> centeredNodeIdx
                                LibraryScrollMode.ONE_STEP -> {
                                    if (hypot(accumX, accumY) < 22f) {
                                        startNodeIdx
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
                            if (latestItems.isNotEmpty()) {
                                onActiveIndexChange(wrapIndex(snapIdx, latestItems.size))
                            }
                            if (latestMotion.enabled) {
                                val spec = latestMotion.springSpec<Float>(dampingRatio = 0.82f, baseStiffness = 300f)
                                scope.launch { panXAnim.animateTo(-targetPos.x, spec) }
                                scope.launch { panYAnim.animateTo(-targetPos.y, spec) }
                            } else {
                                scope.launch { panXAnim.snapTo(-targetPos.x) }
                                scope.launch { panYAnim.snapTo(-targetPos.y) }
                            }
                        }
                    },
                    onDragCancel = {
                        val targetPos = hexToPixel(coords[centeredNodeIdx].first, coords[centeredNodeIdx].second)
                        if (latestMotion.enabled) {
                            val spec = latestMotion.springSpec<Float>(dampingRatio = 0.82f, baseStiffness = 300f)
                            scope.launch { panXAnim.animateTo(-targetPos.x, spec) }
                            scope.launch { panYAnim.animateTo(-targetPos.y, spec) }
                        } else {
                            scope.launch { panXAnim.snapTo(-targetPos.x) }
                            scope.launch { panYAnim.snapTo(-targetPos.y) }
                        }
                    },
                )
            }
            .testTag("cluster_honeycomb_stage"),
    ) {
        val cx = constraints.maxWidth * 0.5f
        val cy = constraints.maxHeight * 0.5f

        // Fixed node order + key(nodeIdx): panXAnim/panYAnim are read ONLY inside offset/graphicsLayer!
        // Result: ZERO recomposition and ZERO artwork flicker on touch input or drag movement.
        coords.forEachIndexed { nodeIdx, (q, r) ->
            key(nodeIdx) {
                val item = items[wrapIndex(nodeIdx, items.size)]
                val basePos = remember(q, r, hexRadiusPx) { hexToPixel(q, r) }
                val isCentered = nodeIdx == centeredNodeIdx

                Box(
                    modifier = Modifier
                        .offset {
                            val rawDx = basePos.x + panXAnim.value
                            val rawDy = basePos.y + panYAnim.value
                            val dist = hypot(rawDx, rawDy)
                            val norm = (dist / maxDistPx).coerceIn(0f, 1f)
                            val warp = 1f - 0.16f * norm * norm
                            val dx = rawDx * warp
                            val dy = rawDy * warp
                            IntOffset(
                                x = (cx + dx - nodeHalfPx).roundToInt(),
                                y = (cy + dy - nodeHalfPx).roundToInt(),
                            )
                        }
                        .size(nodeSizeDp)
                        .zIndex(if (isCentered) 100f else 10f)
                        .graphicsLayer {
                            val rawDx = basePos.x + panXAnim.value
                            val rawDy = basePos.y + panYAnim.value
                            val dist = hypot(rawDx, rawDy)
                            val norm = (dist / maxDistPx).coerceIn(0f, 1f)
                            val nodeScale = (1.18f - norm.pow(0.85f) * 0.90f).coerceAtLeast(0.28f)
                            val nodeAlpha = (1f - norm.pow(1.5f) * 0.58f).coerceAtLeast(0.42f)
                            scaleX = nodeScale
                            scaleY = nodeScale
                            alpha = nodeAlpha
                        }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .then(
                            if (isCentered) {
                                Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                            } else Modifier,
                        )
                        .clickable {
                            if (isCentered) {
                                onActivateItem(item)
                            } else {
                                onActiveIndexChange(wrapIndex(nodeIdx, items.size))
                                if (motion.enabled) {
                                    val spec = motion.springSpec<Float>(dampingRatio = 0.82f, baseStiffness = 280f)
                                    scope.launch { panXAnim.animateTo(-basePos.x, spec) }
                                    scope.launch { panYAnim.animateTo(-basePos.y, spec) }
                                } else {
                                    scope.launch { panXAnim.snapTo(-basePos.x) }
                                    scope.launch { panYAnim.snapTo(-basePos.y) }
                                }
                            }
                        }
                        .semantics { contentDescription = "${item.title} by ${item.subtitle}" }
                        .testTag("cluster_node_$nodeIdx"),
                ) {
                    StitchTrackArtwork(
                        uri = item.primaryTrack.uri,
                        contentDescription = "${item.title} artwork",
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

/**
 * 1-point perspective hallway where skipping forward swings the front door open and walks
 * the camera physically through the threshold into the next door, and skipping back
 * reverses the walk-through and closes the door behind you.
 */
@Composable
fun DoorFlipLibraryStage(
    scrollMode: LibraryScrollMode,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val numText = (activeIndex + 1).toString().padStart(2, '0')
    val totalText = items.size.toString().padStart(2, '0')
    LaunchedEffect(numText, totalText) {
        onHeaderReadout("$numText / $totalText")
    }

    val doorPos = remember(items.size) { Animatable(activeIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var shakeEnergy by remember { mutableFloatStateOf(0f) }
    var shakeTimeSec by remember { mutableFloatStateOf(0f) }
    var camShakeX by remember { mutableFloatStateOf(0f) }
    var camShakeY by remember { mutableFloatStateOf(0f) }
    var camShakeRoll by remember { mutableFloatStateOf(0f) }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val outlineColor = MaterialTheme.colorScheme.outline
    val walkEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }

    val motion = LocalDazzitMotion.current
    val latestItems by rememberUpdatedState(items)
    val latestOnIdx by rememberUpdatedState(onActiveIndexChange)
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestMotion by rememberUpdatedState(motion)

    // Sync external activeIndex updates (e.g. from category change) when not animating a gesture
    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging && items.isNotEmpty() && !doorPos.isRunning) {
            val curWrapped = wrapIndex(doorPos.value.roundToInt(), items.size)
            if (curWrapped != activeIndex) {
                doorPos.snapTo(activeIndex.toFloat())
            }
        }
    }

    // Natural handheld camera shake & footstep bob whenever walking through a door
    LaunchedEffect(Unit) {
        var lastNanos = 0L
        var prevPos = doorPos.value
        while (true) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos

                if (!latestMotion.enabled) {
                    shakeEnergy = 0f
                    camShakeX = 0f
                    camShakeY = 0f
                    camShakeRoll = 0f
                    prevPos = doorPos.value
                    return@withFrameNanos
                }

                val speed = abs(doorPos.value - prevPos) / dt
                prevPos = doorPos.value
                val targetEnergy = (speed / 2.4f).coerceIn(0f, 1f)
                shakeEnergy += (targetEnergy - shakeEnergy) * 0.18f

                if (shakeEnergy > 0.004f) {
                    shakeTimeSec += dt
                    val posFrac = doorPos.value - floor(doorPos.value)
                    val stepBob = -sin(posFrac * PI.toFloat()) * 6.5f * shakeEnergy
                    val t = shakeTimeSec
                    camShakeX = (sin(t * 7.8f) * 0.6f + sin(t * 14.1f + 1.1f) * 0.4f) * 3.2f * shakeEnergy
                    camShakeY = stepBob + (cos(t * 6.5f + 0.7f) * 0.55f + sin(t * 12.8f) * 0.45f) * 2.5f * shakeEnergy
                    camShakeRoll = (sin(t * 5.6f) * 0.65f + cos(t * 11.2f) * 0.35f) * 1.4f * shakeEnergy
                } else {
                    camShakeX = 0f
                    camShakeY = 0f
                    camShakeRoll = 0f
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(items.size) {
                var dragStartDoor = 0f
                var totalDragX = 0f
                val velocityTracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = {
                        isDragging = true
                        totalDragX = 0f
                        velocityTracker.resetTracking()
                        scope.launch { doorPos.stop() }
                        dragStartDoor = doorPos.value
                    },
                    onHorizontalDrag = { change, delta ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        totalDragX += delta
                        if (latestItems.isNotEmpty()) {
                            val mode = latestScrollMode
                            val progress = when (mode) {
                                LibraryScrollMode.EXPONENTIAL -> {
                                    val raw = -totalDragX / 210f
                                    sign(raw) * (abs(raw) + 0.35f * (exp(min(abs(raw) * 1.8f, 1.8f)) - 1f)).coerceAtMost(2.5f)
                                }
                                LibraryScrollMode.LINEAR -> (-totalDragX / 220f).coerceIn(-2.0f, 2.0f)
                                LibraryScrollMode.FIXED -> (-totalDragX / 240f).coerceIn(-1.5f, 1.5f)
                                LibraryScrollMode.ONE_STEP -> (-totalDragX / 240f).coerceIn(-0.65f, 0.65f)
                            }
                            scope.launch {
                                doorPos.snapTo(dragStartDoor + progress)
                            }
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        val list = latestItems
                        if (list.isEmpty()) return@detectHorizontalDragGestures
                        val mode = latestScrollMode
                        val vx = velocityTracker.calculateVelocity().x
                        val baseSlot = dragStartDoor.roundToInt()
                        val targetSlot = when (mode) {
                            LibraryScrollMode.EXPONENTIAL -> {
                                val expCoast = if (abs(vx) > 260f) {
                                    -sign(vx) * (exp(min(abs(vx) / 1100f, 1.9f)) - 1f) * 1.25f
                                } else 0f
                                val rawTarget = (doorPos.value + expCoast).roundToInt()
                                if (rawTarget != baseSlot) {
                                    rawTarget.coerceIn(baseSlot - 4, baseSlot + 4)
                                } else when {
                                    totalDragX < -24f -> baseSlot + 1
                                    totalDragX > 24f -> baseSlot - 1
                                    else -> baseSlot
                                }
                            }
                            LibraryScrollMode.LINEAR -> {
                                val rawTarget = (doorPos.value - vx / 1200f).roundToInt()
                                if (rawTarget != baseSlot) {
                                    rawTarget.coerceIn(baseSlot - 3, baseSlot + 3)
                                } else when {
                                    totalDragX < -26f -> baseSlot + 1
                                    totalDragX > 26f -> baseSlot - 1
                                    else -> baseSlot
                                }
                            }
                            LibraryScrollMode.FIXED -> {
                                val moved = doorPos.value.roundToInt()
                                if (moved != baseSlot) {
                                    moved.coerceIn(baseSlot - 2, baseSlot + 2)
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
                        val stepCount = abs(targetSlot - baseSlot).coerceAtLeast(1)
                        val durMs = (420 + (stepCount - 1) * 170).coerceAtMost(920)
                        latestOnIdx(wrapIndex(targetSlot, list.size))
                        scope.launch {
                            if (latestMotion.enabled) {
                                doorPos.animateTo(
                                    targetValue = targetSlot.toFloat(),
                                    animationSpec = latestMotion.tweenSpec(durMs, easing = walkEase),
                                )
                            } else {
                                doorPos.snapTo(targetSlot.toFloat())
                            }
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        val baseSlot = dragStartDoor.roundToInt()
                        scope.launch {
                            if (latestMotion.enabled) {
                                doorPos.animateTo(
                                    targetValue = baseSlot.toFloat(),
                                    animationSpec = latestMotion.tweenSpec(300, easing = walkEase),
                                )
                            } else {
                                doorPos.snapTo(baseSlot.toFloat())
                            }
                        }
                    },
                )
            }
            .graphicsLayer {
                translationX = camShakeX.dp.toPx()
                translationY = camShakeY.dp.toPx()
                rotationZ = camShakeRoll
            }
            .testTag("door_flip_stage"),
        contentAlignment = Alignment.Center,
    ) {
        // Dynamic 1-point perspective hallway lines & portal frames that advance/recede with doorPos
        Canvas(modifier = Modifier.fillMaxSize()) {
            val sx = size.width / 390f
            val sy = size.height / 760f
            val vx = 195f * sx
            val vy = 345f * sy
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

            // Advancing / receding corridor portal frames synchronized with doorPos
            val frac = doorPos.value - floor(doorPos.value)
            for (ring in -1..5) {
                val depth = (ring - frac).coerceAtLeast(-0.8f)
                val s = 0.56f.pow(depth)
                if (s in 0.05f..1.85f) {
                    val w = 322f * sx * s
                    val h = 560f * sy * s
                    val left = vx - w * 0.5f
                    val top = vy - h * 0.51f
                    val fade = when {
                        depth < 0f -> (1f + depth / 0.8f).coerceIn(0f, 1f)
                        depth > 3.5f -> (1f - (depth - 3.5f) / 1.5f).coerceIn(0f, 1f)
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

        Box(
            modifier = Modifier
                .width(310.dp)
                .height(420.dp),
            contentAlignment = Alignment.Center,
        ) {
            val curDoorPos = doorPos.value
            val lowSlot = floor(curDoorPos).toInt() - 1
            val highSlot = ceil(curDoorPos).toInt() + 4

            for (slot in lowSlot..highSlot) {
                key(slot) {
                    val item = items[wrapIndex(slot, items.size)]
                    val opensRight = (abs(slot) % 2 == 0)
                    val relNow = slot - curDoorPos
                    val isFrontDoor = abs(relNow) < 0.35f

                    DeckRichCard(
                        item = item,
                        borderColor = if (isFrontDoor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        onClick = {
                            if (isFrontDoor) {
                                onActivateItem(item)
                            } else if (items.isNotEmpty()) {
                                val target = slot
                                onActiveIndexChange(wrapIndex(target, items.size))
                                scope.launch {
                                    if (motion.enabled) {
                                        doorPos.animateTo(
                                            targetValue = target.toFloat(),
                                            animationSpec = motion.tweenSpec(480, easing = walkEase),
                                        )
                                    } else {
                                        doorPos.snapTo(target.toFloat())
                                    }
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(20f - relNow)
                            .graphicsLayer {
                                val r = slot - doorPos.value
                                cameraDistance = 14f * density.density
                                if (r >= 0f) {
                                    // Standing in front of this door or approaching it down the hallway
                                    val hallScale = 0.54f.pow(r)
                                    val hallAlpha = when {
                                        r <= 1f -> 1f
                                        r <= 4f -> (1f - (r - 1f) * 0.25f).coerceIn(0.25f, 1f)
                                        else -> (0.25f - (r - 4f) * 0.25f).coerceIn(0f, 0.25f)
                                    }
                                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                                    scaleX = hallScale
                                    scaleY = hallScale
                                    alpha = hallAlpha
                                    rotationY = 0f
                                    translationX = 0f
                                } else {
                                    // Walking through this door (p: 0 = closed in front, 1 = walked past beside camera)
                                    // Back skip reverses p from 1 -> 0 cleanly!
                                    val p = (-r).coerceIn(0f, 1.2f)
                                    val swingT = FastOutSlowInEasing.transform((p / 0.54f).coerceIn(0f, 1f))
                                    val walkT = ((p - 0.08f) / 0.92f).coerceIn(0f, 1f)
                                    val hingeDir = if (opensRight) -1f else 1f
                                    val doorAngle = hingeDir * swingT * 102f
                                    val passScale = 1f + walkT * 0.72f
                                    val passShiftX = (if (opensRight) 1f else -1f) * walkT * 185.dp.toPx()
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

/**
 * Endless 3D album wall:
 * - At neutral (stationary), flat to the camera (0° skew) and subtly zoomed into the center.
 * - On horizontal movement, zooms out first then skews perspective left when moving left,
 *   and right when moving right, returning smoothly to flat & centered zoom on rest.
 * - Includes natural handheld camera shake whenever the perspective moves.
 * - Selecting a track triggers an organic "two invisible hands pick it up and hold it" hover
 *   animation with spring lift, wrist tilt, soft elevation shadow, and subtle breathing hold;
 *   tapping the held tile plays it, and panning/tapping elsewhere sets it gently back down.
 */
@Composable
fun Wall3DLibraryStage(
    scrollMode: LibraryScrollMode,
    autoPlayOnSelect: Boolean,
    items: List<LibraryBrowserItem>,
    onAutoPlayTrack: (LibraryTrack) -> Unit,
    onActivateItem: (LibraryBrowserItem) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    jumpIndex: Int = 0,
    jumpNonce: Int = 0,
    modifier: Modifier = Modifier,
) {
    val cols = 11
    val rows = 11
    val cellDp = 76.dp
    val tileDp = 70.dp
    val density = LocalDensity.current
    val cellPx = with(density) { cellDp.toPx() }
    val tileHalfPx = with(density) { (tileDp / 2).toPx() }
    val wallW = cols * cellPx
    val wallH = rows * cellPx
    val centerCol = cols / 2
    val centerRow = rows / 2

    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var vx by remember { mutableFloatStateOf(0f) }
    var vy by remember { mutableFloatStateOf(0f) }
    var isGesturing by remember { mutableStateOf(false) }
    var stepStartPanX by remember { mutableFloatStateOf(0f) }
    var stepStartPanY by remember { mutableFloatStateOf(0f) }
    var stepAccumX by remember { mutableFloatStateOf(0f) }
    var stepAccumY by remember { mutableFloatStateOf(0f) }
    var oneStepTargetX by remember { mutableStateOf<Float?>(null) }
    var oneStepTargetY by remember { mutableStateOf<Float?>(null) }

    var rotY by remember { mutableFloatStateOf(0f) }
    var rotX by remember { mutableFloatStateOf(0f) }
    var userPinchZoom by remember { mutableFloatStateOf(1.0f) }
    var motionZoom by remember { mutableFloatStateOf(1.08f) }
    var zoomOutAmount by remember { mutableFloatStateOf(0f) }

    // Natural camera shake state driven by perspective changes
    var shakeEnergy by remember { mutableFloatStateOf(0f) }
    var simTimeSec by remember { mutableFloatStateOf(0f) }
    var camShakeX by remember { mutableFloatStateOf(0f) }
    var camShakeY by remember { mutableFloatStateOf(0f) }
    var camShakeRoll by remember { mutableFloatStateOf(0f) }
    var camShakePitch by remember { mutableFloatStateOf(0f) }

    val motion = LocalDazzitMotion.current
    var hoveredKey by remember { mutableStateOf<String?>(null) }
    val latestScrollMode by rememberUpdatedState(scrollMode)
    val latestAutoPlay by rememberUpdatedState(autoPlayOnSelect)
    val latestMotion by rememberUpdatedState(motion)

    LaunchedEffect(hoveredKey, autoPlayOnSelect, items) {
        if (hoveredKey == null) {
            onHeaderReadout(null)
        } else {
            val parts = hoveredKey?.split("-")
            val c = parts?.getOrNull(0)?.toIntOrNull()
            val r = parts?.getOrNull(1)?.toIntOrNull()
            if (c != null && r != null && items.isNotEmpty()) {
                val item = items[wrapIndex(r * cols + c, items.size)]
                val actionHint = if (autoPlayOnSelect) "PLAYING" else "TAP TO PLAY"
                onHeaderReadout("${item.codecLabel} · $actionHint")
            }
        }
    }

    LaunchedEffect(jumpNonce) {
        if (jumpNonce > 0 && items.isNotEmpty()) {
            var bestC = centerCol
            var bestR = centerRow
            var bestDist = Int.MAX_VALUE
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    if (wrapIndex(r * cols + c, items.size) == jumpIndex) {
                        val d = abs(c - centerCol) + abs(r - centerRow)
                        if (d < bestDist) {
                            bestDist = d
                            bestC = c
                            bestR = r
                        }
                    }
                }
            }
            vx = 0f
            vy = 0f
            oneStepTargetX = -(bestC - centerCol) * cellPx
            oneStepTargetY = -(bestR - centerRow) * cellPx
            hoveredKey = "$bestC-$bestR"
        }
    }

    LaunchedEffect(Unit) {
        var lastNanos = 0L
        var prevRotY = rotY
        var prevRotX = rotX
        var prevZoom = motionZoom
        while (true) {
            withFrameNanos { nanos ->
                val dt = if (lastNanos == 0L) 0.016f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNanos = nanos
                simTimeSec += dt

                val mode = latestScrollMode
                if (!latestMotion.enabled) {
                    if (!isGesturing) {
                        val tX = oneStepTargetX
                        val tY = oneStepTargetY
                        if (tX != null && tY != null) {
                            panX = tX
                            panY = tY
                            oneStepTargetX = null
                            oneStepTargetY = null
                        }
                        vx = 0f
                        vy = 0f
                    }
                    zoomOutAmount = 0f
                    motionZoom = 1.0f
                    rotY = 0f
                    rotX = 0f
                    shakeEnergy = 0f
                    camShakeX = 0f
                    camShakeY = 0f
                    camShakeRoll = 0f
                    camShakePitch = 0f
                    prevRotY = 0f
                    prevRotX = 0f
                    prevZoom = 1.0f
                    return@withFrameNanos
                }

                if (!isGesturing) {
                    val tX = oneStepTargetX
                    val tY = oneStepTargetY
                    if (tX != null && tY != null) {
                        val stepBlend = (0.18f * latestMotion.clampedSpeed).coerceIn(0.08f, 0.55f)
                        val dx = tX - panX
                        val dy = tY - panY
                        panX += dx * stepBlend
                        panY += dy * stepBlend
                        vx = dx * stepBlend
                        vy = dy * stepBlend
                        if (hypot(dx, dy) < 0.5f) {
                            panX = tX
                            panY = tY
                            oneStepTargetX = null
                            oneStepTargetY = null
                            vx = 0f
                            vy = 0f
                        }
                    } else {
                        val friction = when (mode) {
                            LibraryScrollMode.EXPONENTIAL -> 0.925f
                            LibraryScrollMode.LINEAR -> 0.90f
                            LibraryScrollMode.FIXED,
                            LibraryScrollMode.ONE_STEP,
                            -> 0f
                        }
                        panX += vx
                        panY += vy
                        vx *= friction
                        vy *= friction
                        if (abs(vx) < 0.05f) vx = 0f
                        if (abs(vy) < 0.05f) vy = 0f
                    }
                }

                val speed = hypot(vx, vy)
                val isMoving = isGesturing || speed > 0.35f

                // 1) Zoom out quickly as movement begins; subtly zoom back into center at neutral
                val targetZoomOut = if (isMoving) {
                    (0.55f + (speed / 28f)).coerceIn(0.55f, 1.0f)
                } else {
                    0f
                }
                val baseZoomBlend = if (targetZoomOut > zoomOutAmount) 0.24f else 0.085f
                val zoomBlend = (baseZoomBlend * latestMotion.clampedSpeed).coerceIn(0.04f, 0.55f)
                zoomOutAmount += (targetZoomOut - zoomOutAmount) * zoomBlend
                motionZoom = 1.08f - zoomOutAmount * 0.28f // 1.08f neutral center -> 0.80f zoomed out during travel

                // 2) After zoom-out engages, skew perspective left when moving left, right when moving right
                val skewGate = ((zoomOutAmount - 0.18f) / 0.82f).coerceIn(0f, 1f)
                val expSkewY = sign(vx) * min(32f, (exp(min(abs(vx) * 0.055f, 2.05f)) - 1f) * 5.2f)
                val expSkewX = -sign(vy) * min(20f, (exp(min(abs(vy) * 0.055f, 1.85f)) - 1f) * 3.8f)
                val targetRotY = expSkewY * skewGate
                val targetRotX = expSkewX * skewGate

                val rotBlend = (0.16f * latestMotion.clampedSpeed).coerceIn(0.06f, 0.45f)
                rotY += (targetRotY - rotY) * rotBlend
                rotX += (targetRotX - rotX) * rotBlend
                if (!isMoving && abs(rotY) < 0.03f) rotY = 0f
                if (!isMoving && abs(rotX) < 0.03f) rotX = 0f

                // 3) Natural handheld camera shake whenever the perspective is moving
                val rotRate = (abs(rotY - prevRotY) + abs(rotX - prevRotX)) / dt
                val zoomRate = (abs(motionZoom - prevZoom) / dt) * 90f
                prevRotY = rotY
                prevRotX = rotX
                prevZoom = motionZoom

                val perspectiveActivity = (rotRate + zoomRate + speed * 3.5f) / 170f
                val targetShake = perspectiveActivity.coerceIn(0f, 1f)
                shakeEnergy += (targetShake - shakeEnergy) * 0.15f

                if (shakeEnergy > 0.004f) {
                    val t = simTimeSec
                    camShakeX = (sin(t * 7.3f) * 0.55f + sin(t * 13.7f + 1.1f) * 0.30f + sin(t * 21.1f) * 0.15f) * 4.2f * shakeEnergy
                    camShakeY = (cos(t * 6.1f + 0.7f) * 0.55f + sin(t * 11.9f + 2.3f) * 0.30f + cos(t * 19.3f) * 0.15f) * 4.2f * shakeEnergy
                    camShakeRoll = (sin(t * 5.2f + 1.9f) * 0.65f + cos(t * 10.4f) * 0.35f) * 1.25f * shakeEnergy
                    camShakePitch = (sin(t * 4.7f) * 0.6f + cos(t * 9.8f) * 0.4f) * 1.0f * shakeEnergy
                } else {
                    camShakeX = 0f
                    camShakeY = 0f
                    camShakeRoll = 0f
                    camShakePitch = 0f
                }
            }
        }
    }

    fun wrapMod(value: Float, span: Float): Float {
        return ((((value + span * 0.5f) % span) + span) % span) - span * 0.5f
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        // Tapping the background sets any held card gently back onto the wall
                        hoveredKey = null
                    },
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoomChange, _ ->
                    val moved = hypot(pan.x, pan.y) > 2f || abs(zoomChange - 1f) > 0.01f
                    if (moved) {
                        if (!isGesturing) {
                            stepStartPanX = panX
                            stepStartPanY = panY
                            stepAccumX = 0f
                            stepAccumY = 0f
                            oneStepTargetX = null
                            oneStepTargetY = null
                        }
                        isGesturing = true
                        if (hoveredKey != null && hypot(pan.x, pan.y) > 4f) {
                            hoveredKey = null
                        }
                        userPinchZoom = (userPinchZoom * zoomChange).coerceIn(0.65f, 1.85f)
                        when (latestScrollMode) {
                            LibraryScrollMode.EXPONENTIAL -> {
                                val mag = hypot(pan.x, pan.y)
                                val gain = 1f + (exp(min(mag / 26f, 1.85f)) - 1f) * 0.55f
                                panX += pan.x * gain
                                panY += pan.y * gain
                                vx = pan.x * gain * 0.92f
                                vy = pan.y * gain * 0.92f
                            }
                            LibraryScrollMode.LINEAR -> {
                                panX += pan.x
                                panY += pan.y
                                vx = pan.x * 0.85f
                                vy = pan.y * 0.85f
                            }
                            LibraryScrollMode.FIXED -> {
                                panX += pan.x
                                panY += pan.y
                                vx = pan.x * 0.35f
                                vy = pan.y * 0.35f
                            }
                            LibraryScrollMode.ONE_STEP -> {
                                stepAccumX += pan.x
                                stepAccumY += pan.y
                                panX = stepStartPanX + (stepAccumX * 0.45f).coerceIn(-cellPx * 0.55f, cellPx * 0.55f)
                                panY = stepStartPanY + (stepAccumY * 0.45f).coerceIn(-cellPx * 0.55f, cellPx * 0.55f)
                                vx = pan.x * 0.55f
                                vy = pan.y * 0.55f
                            }
                        }
                    }
                }
            }
            // Clear isGesturing reliably and finalize FIXED / ONE_STEP settle when fingers lift
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        if (event.changes.all { !it.pressed }) {
                            if (isGesturing) {
                                isGesturing = false
                                when (latestScrollMode) {
                                    LibraryScrollMode.FIXED -> {
                                        vx = 0f
                                        vy = 0f
                                    }
                                    LibraryScrollMode.ONE_STEP -> {
                                        if (max(abs(stepAccumX), abs(stepAccumY)) > 20f) {
                                            if (abs(stepAccumX) >= abs(stepAccumY)) {
                                                oneStepTargetX = stepStartPanX + sign(stepAccumX) * cellPx
                                                oneStepTargetY = stepStartPanY
                                            } else {
                                                oneStepTargetX = stepStartPanX
                                                oneStepTargetY = stepStartPanY + sign(stepAccumY) * cellPx
                                            }
                                        } else {
                                            oneStepTargetX = stepStartPanX
                                            oneStepTargetY = stepStartPanY
                                        }
                                    }
                                    LibraryScrollMode.EXPONENTIAL,
                                    LibraryScrollMode.LINEAR,
                                    -> Unit
                                }
                            }
                        }
                    }
                }
            }
            .testTag("wall_3d_stage"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val effectiveZoom = (userPinchZoom * motionZoom).coerceIn(0.55f, 2.0f)
                    scaleX = effectiveZoom
                    scaleY = effectiveZoom
                    rotationX = rotX + camShakePitch
                    rotationY = rotY
                    rotationZ = camShakeRoll
                    translationX = camShakeX.dp.toPx()
                    translationY = camShakeY.dp.toPx()
                    cameraDistance = 12f * density.density
                },
            contentAlignment = Alignment.Center,
        ) {
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val keyId = "$c-$r"
                    key(keyId) {
                        val isHovered = keyId == hoveredKey
                        val item = items[wrapIndex(r * cols + c, items.size)]
                        val liftAnim = remember { Animatable(0f) }

                        LaunchedEffect(isHovered) {
                            if (latestMotion.enabled) {
                                liftAnim.animateTo(
                                    targetValue = if (isHovered) 1f else 0f,
                                    animationSpec = latestMotion.springSpec(
                                        dampingRatio = 0.74f,
                                        baseStiffness = 140f,
                                    ),
                                )
                            } else {
                                liftAnim.snapTo(if (isHovered) 1f else 0f)
                            }
                        }

                        Box(
                            modifier = Modifier
                                .offset {
                                    val baseWx = wrapMod((c - centerCol) * cellPx + panX, wallW)
                                    val baseWy = wrapMod((r - centerRow) * cellPx + panY, wallH)
                                    val lift = liftAnim.value
                                    // Two invisible hands gently pull the picked-up tile slightly toward center view
                                    val pullFactor = 1f - lift * 0.42f
                                    IntOffset(
                                        x = (baseWx * pullFactor - tileHalfPx).roundToInt(),
                                        y = (baseWy * pullFactor - tileHalfPx).roundToInt(),
                                    )
                                }
                                .size(tileDp)
                                .zIndex(
                                    when {
                                        isHovered -> 100f
                                        liftAnim.value > 0.01f -> 50f + liftAnim.value * 40f
                                        else -> 1f
                                    },
                                )
                                .graphicsLayer {
                                    val lift = liftAnim.value
                                    // Organic pickup curve: brief pinch settle -> lift up toward viewer
                                    val pinchDip = sin(lift * PI.toFloat()) * 0.06f
                                    val scale = 1f + lift * 1.18f - pinchDip

                                    // Living "held by two invisible hands" float & wrist sway when picked up
                                    val breathe = motion.enabled && lift > 0.02f
                                    val floatY = if (breathe) sin(simTimeSec * 1.6f) * 2.4f * lift else 0f
                                    val floatX = if (breathe) cos(simTimeSec * 1.15f) * 1.1f * lift else 0f
                                    val swayZ = if (lift > 0.02f) {
                                        (-1.8f * sin(lift * PI.toFloat())) +
                                            (if (motion.enabled) sin(simTimeSec * 1.35f) * 1.25f * lift else 0f)
                                    } else 0f
                                    val swayX = if (lift > 0.02f) {
                                        4.5f * lift + (if (motion.enabled) cos(simTimeSec * 1.75f) * 1.5f * lift else 0f)
                                    } else 0f
                                    val swayY = if (lift > 0.02f) {
                                        (-rotY * lift * 0.65f) + (if (motion.enabled) sin(simTimeSec * 1.1f) * 1.8f * lift else 0f)
                                    } else 0f

                                    scaleX = scale
                                    scaleY = scale
                                    translationX = floatX.dp.toPx()
                                    translationY = (-lift * 6f + floatY).dp.toPx()
                                    rotationX = swayX
                                    rotationY = swayY
                                    rotationZ = swayZ
                                    shadowElevation = (lift * 20f).dp.toPx()
                                    cameraDistance = 12f * density.density
                                }
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(
                                    width = if (isHovered) 1.5.dp else 0.75.dp,
                                    color = if (isHovered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(6.dp),
                                )
                                .clickable {
                                    if (isHovered) {
                                        onActivateItem(item)
                                    } else {
                                        hoveredKey = keyId
                                        if (latestAutoPlay) {
                                            onAutoPlayTrack(item.primaryTrack)
                                        }
                                    }
                                }
                                .testTag("wall_tile_$keyId"),
                        ) {
                            StitchTrackArtwork(
                                uri = item.primaryTrack.uri,
                                contentDescription = "${item.title} artwork",
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (isHovered || liftAnim.value > 0.05f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { alpha = liftAnim.value }
                                        .background(
                                            Brush.verticalGradient(
                                                0.0f to Color.Transparent,
                                                0.45f to MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                                1.0f to MaterialTheme.colorScheme.surface,
                                            ),
                                        ),
                                )
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .graphicsLayer { alpha = liftAnim.value }
                                        .padding(4.dp),
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.codecLabel,
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top & Bottom seamless fades
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(80.dp)
                .background(
                    Brush.verticalGradient(
                        0.0f to MaterialTheme.colorScheme.surface,
                        1.0f to Color.Transparent,
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(80.dp)
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        1.0f to MaterialTheme.colorScheme.surface,
                    ),
                ),
        )
    }
}

@Composable
private fun DeckRichCard(
    item: LibraryBrowserItem,
    borderColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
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
                        0.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.15f),
                        0.55f to MaterialTheme.colorScheme.surface.copy(alpha = 0.75f),
                        1.0f to MaterialTheme.colorScheme.surface,
                    ),
                ),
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
