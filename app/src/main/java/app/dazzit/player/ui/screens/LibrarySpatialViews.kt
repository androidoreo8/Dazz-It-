package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Stacked physical card deck with peel-away swipe right/left.
 */
@Composable
fun CardDeckLibraryStage(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onPlayTrack: (LibraryTrack) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val remaining = (items.size - activeIndex).coerceAtLeast(0)
    LaunchedEffect(remaining) {
        onHeaderReadout("$remaining LEFT")
    }

    var dragX by remember { mutableFloatStateOf(0f) }
    val flyProgress = remember { Animatable(0f) }
    var flyingItem by remember { mutableStateOf<LibraryBrowserItem?>(null) }
    val scope = rememberCoroutineScope()
    val latestIdx by rememberUpdatedState(activeIndex)
    val latestItems by rememberUpdatedState(items)
    val latestOnIdx by rememberUpdatedState(onActiveIndexChange)
    val latestOnPlay by rememberUpdatedState(onPlayTrack)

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
                    detectHorizontalDragGestures(
                        onDragStart = { dragX = 0f },
                        onHorizontalDrag = { _, delta -> dragX += delta },
                        onDragEnd = {
                            val list = latestItems
                            val idx = latestIdx
                            if (dragX > 36f && idx < list.lastIndex) {
                                val departing = list[idx]
                                flyingItem = departing
                                val nextIdx = idx + 1
                                latestOnIdx(nextIdx)
                                latestOnPlay(list[nextIdx].primaryTrack)
                                scope.launch {
                                    flyProgress.snapTo(0f)
                                    flyProgress.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
                                    flyingItem = null
                                }
                            } else if (dragX < -36f && idx > 0) {
                                val prevIdx = idx - 1
                                latestOnIdx(prevIdx)
                                latestOnPlay(list[prevIdx].primaryTrack)
                            }
                            dragX = 0f
                        },
                        onDragCancel = { dragX = 0f },
                    )
                }
                .testTag("card_deck_stage"),
        ) {
            // Physical deck thickness layers behind top card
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

            // Current top card
            val currentItem = items[wrapIndex(activeIndex, items.size)]
            val rotZ = if (dragX > 0f && activeIndex < items.lastIndex) min(18f, dragX * 0.09f) else 0f
            val liftY = if (dragX > 0f && activeIndex < items.lastIndex) -min(28f, dragX * 0.14f) else 0f
            val peelX = if (dragX > 0f && activeIndex < items.lastIndex) dragX else dragX * 0.18f

            DeckRichCard(
                item = currentItem,
                borderColor = MaterialTheme.colorScheme.primary,
                onClick = { onPlayTrack(currentItem.primaryTrack) },
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .graphicsLayer {
                        translationX = peelX
                        translationY = liftY.dp.toPx()
                        rotationZ = rotZ
                    }
                    .testTag("card_deck_top"),
            )

            // Flying card overlay when swiping forward
            val departed = flyingItem
            if (departed != null) {
                val t = flyProgress.value
                DeckRichCard(
                    item = departed,
                    borderColor = MaterialTheme.colorScheme.outline,
                    onClick = {},
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(3f)
                        .graphicsLayer {
                            translationX = t * 300.dp.toPx()
                            translationY = -t * 42.dp.toPx()
                            rotationZ = t * 22f
                            alpha = 1f - t
                        },
                )
            }
        }
    }
}

/**
 * 37-node Hexagonal Honeycomb Fisheye Cluster (center + rings 1..3).
 */
@Composable
fun ClusterHoneycombStage(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onPlayTrack: (LibraryTrack) -> Unit,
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

    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }
    var centeredNodeIdx by remember { mutableIntStateOf(0) }
    val latestItems by rememberUpdatedState(items)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                var moved = false
                var dragStartPanX = 0f
                var dragStartPanY = 0f
                var accumX = 0f
                var accumY = 0f
                detectDragGestures(
                    onDragStart = {
                        moved = false
                        dragStartPanX = panX
                        dragStartPanY = panY
                        accumX = 0f
                        accumY = 0f
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        accumX += drag.x
                        accumY += drag.y
                        if (hypot(accumX, accumY) > 6f) moved = true
                        panX = (dragStartPanX + accumX).coerceIn(-maxPanPx, maxPanPx)
                        panY = (dragStartPanY + accumY).coerceIn(-maxPanPx, maxPanPx)
                    },
                    onDragEnd = {
                        if (moved) {
                            val (cq, cr) = coords[centeredNodeIdx]
                            val pos = hexToPixel(cq, cr)
                            panX = -pos.x
                            panY = -pos.y
                            if (latestItems.isNotEmpty()) {
                                onActiveIndexChange(wrapIndex(centeredNodeIdx, latestItems.size))
                            }
                        }
                    },
                )
            }
            .testTag("cluster_honeycomb_stage"),
    ) {
        val cx = constraints.maxWidth * 0.5f
        val cy = constraints.maxHeight * 0.5f

        val computed = coords.mapIndexed { nodeIdx, (q, r) ->
            val pos = hexToPixel(q, r)
            val rawDx = pos.x + panX
            val rawDy = pos.y + panY
            val dist = hypot(rawDx, rawDy)
            val norm = (dist / maxDistPx).coerceIn(0f, 1f)
            val warp = 1f - 0.16f * norm * norm
            val dx = rawDx * warp
            val dy = rawDy * warp
            val scale = (1.18f - norm.pow(0.85f) * 0.90f).coerceAtLeast(0.28f)
            val alpha = (1f - norm.pow(1.5f) * 0.58f).coerceAtLeast(0.42f)
            Triple(nodeIdx, Offset(dx, dy), Pair(scale, alpha)) to dist
        }

        val bestIdx = computed.minByOrNull { it.second }?.first?.first ?: 0
        if (bestIdx != centeredNodeIdx) centeredNodeIdx = bestIdx

        computed.sortedByDescending { it.second }.forEach { (bundle, _) ->
            val (nodeIdx, delta, scaleAlpha) = bundle
            val (nodeScale, nodeAlpha) = scaleAlpha
            val item = items[wrapIndex(nodeIdx, items.size)]
            val isCentered = nodeIdx == bestIdx
            val coord = coords[nodeIdx]

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (cx + delta.x - nodeHalfPx).roundToInt(),
                            y = (cy + delta.y - nodeHalfPx).roundToInt(),
                        )
                    }
                    .size(nodeSizeDp)
                    .zIndex(if (isCentered) 100f else nodeScale * 10f)
                    .graphicsLayer {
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
                            onPlayTrack(item.primaryTrack)
                        } else {
                            val p = hexToPixel(coord.first, coord.second)
                            panX = -p.x
                            panY = -p.y
                            onActiveIndexChange(wrapIndex(nodeIdx, items.size))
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

/**
 * 1-point perspective endless hallway with alternating left/right hinged doors.
 */
@Composable
fun DoorFlipLibraryStage(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onPlayTrack: (LibraryTrack) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val numText = (activeIndex + 1).toString().padStart(2, '0')
    val totalText = items.size.toString().padStart(2, '0')
    LaunchedEffect(numText, totalText) {
        onHeaderReadout("$numText / $totalText")
    }

    var stepCount by remember { mutableIntStateOf(0) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val swingAngle = remember { Animatable(0f) }
    var swingingItem by remember { mutableStateOf<LibraryBrowserItem?>(null) }
    var swingOpensRight by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val outlineColor = MaterialTheme.colorScheme.outline
    val appleEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }

    val latestIdx by rememberUpdatedState(activeIndex)
    val latestItems by rememberUpdatedState(items)
    val latestOnIdx by rememberUpdatedState(onActiveIndexChange)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragX = 0f },
                    onHorizontalDrag = { _, delta -> dragX += delta },
                    onDragEnd = {
                        val list = latestItems
                        if (list.isEmpty()) {
                            dragX = 0f
                            return@detectHorizontalDragGestures
                        }
                        if (dragX < -28f) {
                            val current = list[wrapIndex(latestIdx, list.size)]
                            val opensRight = stepCount % 2 == 0
                            swingOpensRight = opensRight
                            swingingItem = current
                            stepCount += 1
                            latestOnIdx(wrapIndex(latestIdx + 1, list.size))
                            scope.launch {
                                swingAngle.snapTo(0f)
                                swingAngle.animateTo(
                                    if (opensRight) -112f else 112f,
                                    tween(380, easing = appleEase),
                                )
                                swingingItem = null
                            }
                        } else if (dragX > 28f) {
                            val prevIdx = wrapIndex(latestIdx - 1, list.size)
                            val prevStep = stepCount - 1
                            val openedRight = abs(prevStep) % 2 == 0
                            swingOpensRight = openedRight
                            swingingItem = list[prevIdx]
                            scope.launch {
                                swingAngle.snapTo(if (openedRight) -112f else 112f)
                                swingAngle.animateTo(0f, tween(380, easing = appleEase))
                                stepCount = prevStep
                                latestOnIdx(prevIdx)
                                swingingItem = null
                            }
                        }
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                )
            }
            .testTag("door_flip_stage"),
        contentAlignment = Alignment.Center,
    ) {
        // 1-point perspective hallway leading lines & receding frames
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
            val portals = listOf(
                Triple(Offset(34f * sx, 46f * sy), Size(322f * sx, 560f * sy), outlineColor.copy(alpha = 0.25f)),
                Triple(Offset(86f * sx, 136f * sy), Size(218f * sx, 384f * sy), primaryColor.copy(alpha = 0.22f)),
                Triple(Offset(128f * sx, 212f * sy), Size(134f * sx, 238f * sy), secondaryColor.copy(alpha = 0.18f)),
                Triple(Offset(158f * sx, 266f * sy), Size(74f * sx, 132f * sy), secondaryColor.copy(alpha = 0.14f)),
                Triple(Offset(178f * sx, 302f * sy), Size(34f * sx, 60f * sy), primaryColor.copy(alpha = 0.18f)),
            )
            portals.forEach { (topLeft, rectSize, color) ->
                drawRoundRect(
                    color = color,
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    style = Stroke(width = 0.85.dp.toPx()),
                )
            }
        }

        Box(
            modifier = Modifier
                .width(310.dp)
                .height(420.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (items.size > 1) {
                // Distant 3rd & 4th layer doors
                val back3 = items[wrapIndex(activeIndex + 3, items.size)]
                val back2 = items[wrapIndex(activeIndex + 2, items.size)]
                val back1 = items[wrapIndex(activeIndex + 1, items.size)]

                SimpleDoorLayer(
                    item = back3,
                    scale = 0.16f,
                    alpha = 0.40f,
                    modifier = Modifier.fillMaxSize(),
                )
                SimpleDoorLayer(
                    item = back2,
                    scale = 0.31f,
                    alpha = 0.65f,
                    modifier = Modifier.fillMaxSize(),
                )
                DeckRichCard(
                    item = back1,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    onClick = {},
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 0.54f
                            scaleY = 0.54f
                        },
                )
            }

            // Front active door with crack-open preview on horizontal left drag
            val front = items[wrapIndex(activeIndex, items.size)]
            val opensRight = stepCount % 2 == 0
            val crackProgress = if (dragX < 0f) (abs(dragX) / 140f).coerceIn(0f, 1f) else 0f
            val crackDeg = (if (opensRight) -1f else 1f) * crackProgress * 34f
            val nudgeX = if (dragX > 0f) min(18f, dragX * 0.14f) else 0f

            DeckRichCard(
                item = front,
                borderColor = MaterialTheme.colorScheme.primary,
                onClick = { onPlayTrack(front.primaryTrack) },
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(2f)
                    .graphicsLayer {
                        transformOrigin = if (dragX < 0f) {
                            if (opensRight) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
                        } else TransformOrigin(0.5f, 0.5f)
                        rotationY = crackDeg
                        translationX = nudgeX.dp.toPx()
                        cameraDistance = 16f * density.density
                    }
                    .testTag("door_flip_front"),
            )

            val swinging = swingingItem
            if (swinging != null) {
                val angle = swingAngle.value
                val swingAlpha = (1f - abs(angle) / 112f).coerceIn(0f, 1f)
                DeckRichCard(
                    item = swinging,
                    borderColor = MaterialTheme.colorScheme.primary,
                    onClick = {},
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(4f)
                        .graphicsLayer {
                            transformOrigin = if (swingOpensRight) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
                            rotationY = angle
                            alpha = swingAlpha
                            cameraDistance = 16f * density.density
                        },
                )
            }
        }
    }
}

/**
 * Endless 3D tilted album wall with pinch-zoom, inertia, exponential velocity skew, and tap-to-inspect.
 */
@Composable
fun Wall3DLibraryStage(
    items: List<LibraryBrowserItem>,
    onPlayTrack: (LibraryTrack) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout(null) }
    val cols = 11
    val rows = 9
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
    var rotY by remember { mutableFloatStateOf(-24f) }
    var rotX by remember { mutableFloatStateOf(5f) }
    var zoom by remember { mutableFloatStateOf(0.82f) }
    var hoveredKey by remember { mutableStateOf("$centerCol-$centerRow") }

    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos {
                panX += vx
                panY += vy
                vx *= 0.92f
                vy *= 0.92f
                if (abs(vx) < 0.05f) vx = 0f
                if (abs(vy) < 0.05f) vy = 0f

                val expSkewX = sign(vx) * min(32f, (exp(min(abs(vx) * 0.05f, 2.1f)) - 1f) * 5.0f)
                val expSkewY = sign(vy) * min(24f, (exp(min(abs(vy) * 0.05f, 2.1f)) - 1f) * 4.0f)
                rotY += (-24f + expSkewX - rotY) * 0.18f
                rotX += (5f - expSkewY - rotX) * 0.18f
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
                detectTransformGestures { _, pan, zoomChange, _ ->
                    zoom = (zoom * zoomChange).coerceIn(0.55f, 1.85f)
                    panX += pan.x
                    panY += pan.y
                    vx = pan.x * 0.85f
                    vy = pan.y * 0.85f
                }
            }
            .testTag("wall_3d_stage"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    rotationX = rotX
                    rotationY = rotY
                    cameraDistance = 12f * density.density
                },
            contentAlignment = Alignment.Center,
        ) {
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val key = "$c-$r"
                    val isHovered = key == hoveredKey
                    val item = items[wrapIndex(r * cols + c, items.size)]
                    val wx = wrapMod((c - centerCol) * cellPx + panX, wallW)
                    val wy = wrapMod((r - centerRow) * cellPx + panY, wallH)
                    val tileScale by animateFloatAsState(if (isHovered) 1.75f else 1f, tween(180), label = "tileScale")

                    Box(
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    x = (wx - tileHalfPx).roundToInt(),
                                    y = (wy - tileHalfPx).roundToInt(),
                                )
                            }
                            .size(tileDp)
                            .zIndex(if (isHovered) 50f else 1f)
                            .graphicsLayer {
                                scaleX = tileScale
                                scaleY = tileScale
                            }
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .border(
                                width = if (isHovered) 1.5.dp else 0.75.dp,
                                color = if (isHovered) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(6.dp),
                            )
                            .clickable {
                                hoveredKey = key
                                onPlayTrack(item.primaryTrack)
                            }
                            .testTag("wall_tile_$key"),
                    ) {
                        StitchTrackArtwork(
                            uri = item.primaryTrack.uri,
                            contentDescription = "${item.title} artwork",
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isHovered) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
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

/**
 * High-density focusable tabular browser for DAPs & hardware D-Pad navigation.
 */
@Composable
fun JRiverDpadLibraryStage(
    items: List<LibraryBrowserItem>,
    activeTrackId: String?,
    onPlayTrack: (LibraryTrack) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout("DAP D-PAD") }
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("TITLE / ARTIST", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(1.8f))
            Text("CODEC", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(0.7f))
            Text("FORMAT", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline, modifier = Modifier.weight(0.9f), textAlign = TextAlign.End)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(items, key = { it.id }) { item ->
                val track = item.primaryTrack
                val isActive = track.id == activeTrackId
                var isFocused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                        .focusable()
                        .background(
                            when {
                                isFocused -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                isActive -> MaterialTheme.colorScheme.surfaceContainerHigh
                                else -> MaterialTheme.colorScheme.surface
                            },
                        )
                        .then(
                            if (isFocused || isActive) {
                                Modifier.border(
                                    width = if (isFocused) 1.5.dp else 0.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else Modifier,
                        )
                        .clickable { onPlayTrack(track) }
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .testTag("jriver_row_${item.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1.8f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = track.codec.name,
                        style = MonoSmStyle,
                        color = if (track.codec.isLossless()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(0.7f),
                    )
                    Text(
                        text = "${track.format.sampleRate / 1000}k/${track.format.bitDepth}b",
                        style = MonoMdStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.9f),
                    )
                }
            }
        }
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

@Composable
private fun SimpleDoorLayer(
    item: LibraryBrowserItem,
    scale: Float,
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.alpha = alpha
            }
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
    ) {
        StitchTrackArtwork(
            uri = item.primaryTrack.uri,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.70f)),
        )
    }
}
