package app.dazzit.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Default Library view dispatcher across the 6 nested arc & first-person cylinder variants.
 */
@Composable
internal fun DefaultLibraryView(
    style: DefaultLibraryStyle,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onPlayTrack: (MusicLibrary.Song) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (style) {
        DefaultLibraryStyle.DECK -> CardDeckLibraryStage(items,activeIndex,onActiveIndexChange,onPlayTrack,onHeaderReadout,modifier)
        DefaultLibraryStyle.CLUSTER -> ClusterHoneycombStage(items,activeIndex,onActiveIndexChange,onPlayTrack,onHeaderReadout,modifier)
        DefaultLibraryStyle.DOOR -> DoorFlipLibraryStage(items,activeIndex,onActiveIndexChange,onPlayTrack,onHeaderReadout,modifier)
        DefaultLibraryStyle.WALL -> Wall3DLibraryStage(items,onPlayTrack,onHeaderReadout,modifier)
        DefaultLibraryStyle.LIST -> JRiverDpadLibraryStage(items,Playback.tracks.singleOrNull()?.toString(),onPlayTrack,onHeaderReadout,modifier)
        DefaultLibraryStyle.LEFT_ARC,
        DefaultLibraryStyle.RIGHT_ARC,
        -> VerticalArcLibraryStage(
            isRightAnchored = style == DefaultLibraryStyle.RIGHT_ARC,
            items = items,
            activeIndex = activeIndex,
            onActiveIndexChange = onActiveIndexChange,
            onPlayTrack = onPlayTrack,
            onToggleSort = onToggleSort,
            onHeaderReadout = { onHeaderReadout(null) },
            modifier = modifier,
        )

        DefaultLibraryStyle.TOP_ARC,
        DefaultLibraryStyle.BOTTOM_ARC,
        -> HorizontalArcLibraryStage(
            isBottomAnchored = style == DefaultLibraryStyle.BOTTOM_ARC,
            items = items,
            activeIndex = activeIndex,
            onActiveIndexChange = onActiveIndexChange,
            onPlayTrack = onPlayTrack,
            onToggleSort = onToggleSort,
            onHeaderReadout = { onHeaderReadout(null) },
            modifier = modifier,
        )

        DefaultLibraryStyle.POV_HORIZONTAL,
        DefaultLibraryStyle.POV_VERTICAL,
        -> PovCylinderLibraryStage(
            isVertical = style == DefaultLibraryStyle.POV_VERTICAL,
            items = items,
            activeIndex = activeIndex,
            onActiveIndexChange = onActiveIndexChange,
            onPlayTrack = onPlayTrack,
            onHeaderReadout = onHeaderReadout,
            modifier = modifier,
        )
    }
}

@Composable
private fun VerticalArcLibraryStage(
    isRightAnchored: Boolean,
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onPlayTrack: (MusicLibrary.Song) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val latestIdx by rememberUpdatedState(activeIndex)
    val latestSize by rememberUpdatedState(items.size)
    val latestOnIndex by rememberUpdatedState(onActiveIndexChange)

    Box(modifier = modifier.fillMaxSize()) {
        // Silk-wave guide arc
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
            // 5-slot curved vertical track wheel
            var dragY by remember { mutableFloatStateOf(0f) }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { dragY = 0f },
                            onVerticalDrag = { _, delta -> dragY += delta },
                            onDragEnd = {
                                if (latestSize > 1 && abs(dragY) > 18f) {
                                    val steps = (abs(dragY) / 55f).roundToInt().coerceIn(1, 4)
                                    val dir = if (dragY < 0f) 1 else -1
                                    val next = ((latestIdx + dir * steps) % latestSize + latestSize) % latestSize
                                    latestOnIndex(next)
                                }
                                dragY = 0f
                            },
                        )
                    }
                    .testTag("default_vertical_wheel"),
                verticalArrangement = Arrangement.Center,
            ) {
                val offsets = visibleSlotOffsets(items.size)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    offsets.forEach { offset ->
                        val idx = wrapIndex(activeIndex + offset, items.size)
                        val item = items[idx]
                        val absOff = abs(offset)
                        val targetScale = when (absOff) {
                            0 -> 1f
                            1 -> 0.88f
                            else -> 0.74f
                        }
                        val targetAlpha = when (absOff) {
                            0 -> 1f
                            1 -> 0.72f
                            else -> 0.26f
                        }
                        val targetShiftDp = when (absOff) {
                            0 -> 0f
                            1 -> if (isRightAnchored) 10f else -10f
                            else -> if (isRightAnchored) 28f else -28f
                        }
                        val animScale by animateFloatAsState(targetScale, tween(220), label = "vScale")
                        val animAlpha by animateFloatAsState(targetAlpha, tween(220), label = "vAlpha")
                        val animShift by animateFloatAsState(targetShiftDp, tween(220), label = "vShift")
                        val origin = if (isRightAnchored) TransformOrigin(1f, 0.5f) else TransformOrigin(0.5f, 0.5f)

                        ArcTrackCard(
                            item = item,
                            absOffset = absOff,
                            isVertical = true,
                            onClick = {
                                onActiveIndexChange(idx)
                                onPlayTrack(item.primaryTrack)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    translationX = animShift.dp.toPx()
                                    scaleX = animScale
                                    scaleY = animScale
                                    transformOrigin = origin
                                    alpha = animAlpha
                                },
                        )
                    }
                }
            }

            // Right A–Z Quick-Jump Rail + Sort button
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
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onPlayTrack: (MusicLibrary.Song) -> Unit,
    onToggleSort: () -> Unit,
    onHeaderReadout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) { onHeaderReadout() }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val latestIdx by rememberUpdatedState(activeIndex)
    val latestSize by rememberUpdatedState(items.size)
    val latestOnIndex by rememberUpdatedState(onActiveIndexChange)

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
            var dragX by remember { mutableFloatStateOf(0f) }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { dragX = 0f },
                            onHorizontalDrag = { _, delta -> dragX += delta },
                            onDragEnd = {
                                if (latestSize > 1 && abs(dragX) > 18f) {
                                    val steps = (abs(dragX) / 55f).roundToInt().coerceIn(1, 4)
                                    val dir = if (dragX < 0f) 1 else -1
                                    val next = ((latestIdx + dir * steps) % latestSize + latestSize) % latestSize
                                    latestOnIndex(next)
                                }
                                dragX = 0f
                            },
                        )
                    }
                    .testTag("default_horizontal_wheel"),
                contentAlignment = Alignment.Center,
            ) {
                val scaleFit = (maxWidth / 400.dp).coerceIn(0.75f, 1.15f)
                val offsets = visibleSlotOffsets(items.size)
                Row(
                    horizontalArrangement = Arrangement.spacedBy((8 * scaleFit).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    offsets.forEach { offset ->
                        val idx = wrapIndex(activeIndex + offset, items.size)
                        val item = items[idx]
                        val absOff = abs(offset)
                        val widthDp = when (absOff) {
                            0 -> 212f
                            1 -> 136f
                            else -> 78f
                        } * scaleFit
                        val heightDp = when (absOff) {
                            0 -> 276f
                            1 -> 214f
                            else -> 168f
                        } * scaleFit

                        val targetRot = when (absOff) {
                            0 -> 0f
                            1 -> if (isBottomAnchored) {
                                if (offset < 0) -5f else 5f
                            } else {
                                if (offset < 0) 5f else -5f
                            }
                            else -> if (isBottomAnchored) {
                                if (offset < 0) -11f else 11f
                            } else {
                                if (offset < 0) 11f else -11f
                            }
                        }
                        val targetTy = when (absOff) {
                            0 -> if (isBottomAnchored) -10f else 10f
                            1 -> if (isBottomAnchored) 14f else -14f
                            else -> if (isBottomAnchored) 36f else -36f
                        }
                        val targetScale = when (absOff) {
                            0 -> 1f
                            1 -> 0.86f
                            else -> 0.72f
                        }
                        val targetAlpha = when (absOff) {
                            0 -> 1f
                            1 -> 0.72f
                            else -> 0.26f
                        }
                        val animRot by animateFloatAsState(targetRot, tween(220), label = "hRot")
                        val animTy by animateFloatAsState(targetTy, tween(220), label = "hTy")
                        val animScale by animateFloatAsState(targetScale, tween(220), label = "hScale")
                        val animAlpha by animateFloatAsState(targetAlpha, tween(220), label = "hAlpha")
                        val origin = if (isBottomAnchored) TransformOrigin(0.5f, 1f) else TransformOrigin(0.5f, 0f)

                        ArcTrackCard(
                            item = item,
                            absOffset = absOff,
                            isVertical = false,
                            onClick = {
                                onActiveIndexChange(idx)
                                onPlayTrack(item.primaryTrack)
                            },
                            modifier = Modifier
                                .width(widthDp.dp)
                                .height(heightDp.dp)
                                .zIndex(if (offset == 0) 3f else if (absOff == 1) 2f else 1f)
                                .graphicsLayer {
                                    translationY = animTy.dp.toPx()
                                    rotationZ = animRot
                                    scaleX = animScale
                                    scaleY = animScale
                                    transformOrigin = origin
                                    alpha = animAlpha
                                },
                        )
                    }
                }
            }

            // Bottom Horizontal A–Z Quick-Jump Pill + Sort circle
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
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onActiveIndexChange: (Int) -> Unit,
    onPlayTrack: (MusicLibrary.Song) -> Unit,
    onHeaderReadout: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val slotCount = maxOf(items.size, 8)
    val stepDeg = 360f / slotCount
    var cameraAngle by remember(items.size, isVertical) { mutableFloatStateOf(activeIndex * stepDeg) }
    var targetAngle by remember(items.size, isVertical) { mutableFloatStateOf(activeIndex * stepDeg) }
    var isDragging by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current
    val radiusPx = with(density) { (if (isVertical) 290.dp else 345.dp).toPx() }
    val latestItems by rememberUpdatedState(items)

    LaunchedEffect(activeIndex, items.size) {
        if (!isDragging) {
            val currentNearest = wrapIndex((cameraAngle / stepDeg).roundToInt(), items.size)
            if (currentNearest != activeIndex) {
                targetAngle = activeIndex * stepDeg
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos {
                if (!isDragging) {
                    val diff = targetAngle - cameraAngle
                    if (abs(diff) > 0.08f) {
                        cameraAngle += diff * 0.18f
                    } else if (diff != 0f) {
                        cameraAngle = targetAngle
                    }
                }
            }
        }
    }

    val normDeg = ((cameraAngle.roundToInt() % 360) + 360) % 360
    LaunchedEffect(normDeg) {
        onHeaderReadout(String.format("%03d°", normDeg))
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(stepDeg) {
                var startAngle = cameraAngle
                var totalDrag = 0f
                detectDragGestures(
                    onDragStart = {
                        isDragging = true
                        startAngle = cameraAngle
                        totalDrag = 0f
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        totalDrag += if (isVertical) drag.y else drag.x
                        cameraAngle = startAngle + totalDrag * 0.28f
                        targetAngle = cameraAngle
                    },
                    onDragEnd = {
                        isDragging = false
                        val snapped = (cameraAngle / stepDeg).roundToInt() * stepDeg
                        targetAngle = snapped
                        val list = latestItems
                        if (list.isNotEmpty()) {
                            onActiveIndexChange(wrapIndex((snapped / stepDeg).roundToInt(), list.size))
                        }
                    },
                    onDragCancel = { isDragging = false },
                )
            }
            .testTag(if (isVertical) "default_pov_vertical" else "default_pov_horizontal"),
        contentAlignment = Alignment.Center,
    ) {
        // Dashed horizon / vertical pitch arcs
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

        val visibleSlots = remember(slotCount, cameraAngle, items) {
            (0 until slotCount).mapNotNull { slotIdx ->
                val relDeg = normalizeDeg(slotIdx * stepDeg - cameraAngle)
                val absDeg = abs(relDeg)
                if (absDeg < 110f) Triple(slotIdx, relDeg, absDeg) else null
            }.sortedByDescending { it.third }
        }

        visibleSlots.forEach { (slotIdx, relDeg, absDeg) ->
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
                        
                            targetAngle = cameraAngle + relDeg
                            onActiveIndexChange(wrapIndex(slotIdx, items.size))
                        onPlayTrack(item.primaryTrack)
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

@Composable
private fun ArcTrackCard(
    item: LibraryBrowserItem,
    absOffset: Int,
    isVertical: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = if (absOffset == 0) RoundedCornerShape(12.dp) else RoundedCornerShape(8.dp)
    val borderColor = if (absOffset == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant

    Box(
        modifier = modifier
            .then(
                if (isVertical) {
                    when (absOffset) {
                        0 -> Modifier.defaultMinSize(minHeight = 128.dp)
                        1 -> Modifier.defaultMinSize(minHeight = 80.dp)
                        else -> Modifier.height(48.dp)
                    }
                } else Modifier,
            )
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .clickable(onClick = onClick)
            .testTag("arc_card_${item.id}_$absOffset"),
    ) {
        StitchTrackArtwork(
            uri = item.primaryTrack.uri,
            contentDescription = if (absOffset == 0) "${item.title} artwork" else null,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    when {
                        absOffset == 0 && isVertical -> Brush.horizontalGradient(
                            0.0f to MaterialTheme.colorScheme.surface,
                            0.55f to MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                            1.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.40f),
                        )
                        absOffset == 0 && !isVertical -> Brush.verticalGradient(
                            0.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.20f),
                            0.55f to MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
                            1.0f to MaterialTheme.colorScheme.surface,
                        )
                        absOffset == 1 && isVertical -> Brush.horizontalGradient(
                            0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                            1f to MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        )
                        absOffset == 1 && !isVertical -> Brush.verticalGradient(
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

        if (absOffset == 0) {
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
        } else if (absOffset == 1) {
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
private fun VerticalAzRail(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
) {
    val letters = remember(items) { items.map { it.letter }.distinct().take(16) }
    val activeLetter = items.getOrNull(activeIndex)?.letter

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier
                .clip(CircleShape)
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
private fun HorizontalAzRail(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
) {
    val letters = remember(items) { items.map { it.letter }.distinct().take(12) }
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

internal fun visibleSlotOffsets(size: Int): List<Int> = when {
    size <= 1 -> listOf(0)
    size == 2 -> listOf(0, 1)
    size == 3 || size == 4 -> listOf(-1, 0, 1)
    else -> listOf(-2, -1, 0, 1, 2)
}

internal fun wrapIndex(idx: Int, size: Int): Int {
    if (size <= 0) return 0
    return ((idx % size) + size) % size
}

private fun normalizeDeg(deg: Float): Float {
    return ((((deg + 180f) % 360f) + 360f) % 360f) - 180f
}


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
