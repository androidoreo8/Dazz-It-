package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.spotlightAnchorBounds
import androidx.compose.animation.core.animate
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

internal fun wheelTilt(distance: Float): Float {
    val depth = abs(distance).coerceAtMost(2f)
    return sign(distance) * if (depth <= 1f) 22f * depth else 22f + 15f * (depth - 1f)
}

// Short collections stay finite so no track appears twice.
internal fun wheelSlots(center: Int, count: Int): IntRange =
    if (count < 5) maxOf(0, center - 2)..minOf(count - 1, center + 2) else (center - 2)..(center + 2)

internal fun wheelIndex(slot: Int, count: Int): Int =
    if (count < 5) slot.coerceIn(0, count - 1) else wrapIndex(slot, count)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WheelLibraryStage(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    scrollMode: LibraryScrollMode,
    onSelect: (Int) -> Unit,
    onActivate: (LibraryBrowserItem) -> Unit,
    onLongPress: (LibraryBrowserItem) -> Unit,
    onPosition: (Float) -> Unit,
) {
    val count = items.size
    if (count == 0) return
    val motion = LocalDazzitMotion.current
    val animateWheel = motion.enabled && !LocalDeepPerformanceMode.current
    var position by remember(count) { mutableFloatStateOf(activeIndex.toFloat()) }
    var dragging by remember(count) { mutableStateOf(false) }
    var start by remember { mutableIntStateOf(0) }
    var travel by remember { mutableFloatStateOf(0f) }
    var release by remember { mutableIntStateOf(0) }
    var velocity by remember { mutableFloatStateOf(0f) }
    val latestPositionCallback by rememberUpdatedState(onPosition)

    LaunchedEffect(count) {
        snapshotFlow { position }.collect { value ->
            val remainder = value % count
            latestPositionCallback(if (remainder < 0f) remainder + count else remainder)
        }
    }
    LaunchedEffect(activeIndex, count, dragging, release, animateWheel) {
        if (dragging) return@LaunchedEffect
        val target = if (count < 5) activeIndex.toFloat() else shortestWrapTarget(position, activeIndex, count)
        val speed = velocity
        velocity = 0f
        if (animateWheel && abs(target - position) in 0.001f..20f) {
            animate(
                initialValue = position,
                targetValue = target,
                initialVelocity = speed,
                animationSpec = motion.momentumSpringSpec<Float>(dampingRatio = 0.9f),
            ) { value, _ -> position = value }
        }
        position = target
    }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val rowHeight = (maxHeight / 5).coerceIn(44.dp, 96.dp)
        val step = with(LocalDensity.current) { rowHeight.toPx() }
        val drag = rememberDraggableState { delta ->
            travel += delta
            val next = position - delta / step
            val limited = if (scrollMode == LibraryScrollMode.ONE_STEP) {
                next.coerceIn(start - 1f, start + 1f)
            } else next
            position = if (count < 5) limited.coerceIn(0f, count - 1f) else limited
        }
        Box(
            Modifier.fillMaxWidth().height(rowHeight * 5).clipToBounds()
                .semantics {
                    scrollBy { _, y ->
                        val next = wheelIndex(activeIndex + sign(y).toInt(), count)
                        if (next != activeIndex) onSelect(next)
                        next != activeIndex
                    }
                }
                .draggable(
                    state = drag,
                    orientation = Orientation.Vertical,
                    enabled = count > 1,
                    onDragStarted = {
                        dragging = true
                        start = position.roundToInt()
                        travel = 0f
                    },
                    onDragStopped = { speed ->
                        val slot = computeReleaseSlot(start, position, speed, travel, step, scrollMode)
                        velocity = (-speed / step).coerceIn(-18f, 18f)
                        dragging = false
                        release++
                        onSelect(wheelIndex(slot, count))
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            WheelPlate(Modifier.height(rowHeight))
            val center by remember(count) { derivedStateOf { position.roundToInt() } }
            for (slot in wheelSlots(center, count)) {
                val index = wrapIndex(slot, count)
                val item = items[index]
                key(slot) {
                    WheelRow(
                        item.title, item.subtitle, { slot - position }, slot == center, animateWheel,
                        Modifier.height(rowHeight).semantics { selected = slot == center }
                            .spotlightAnchorBounds(item.primaryTrack.id)
                            .combinedClickable(
                                onLongClickLabel = "Show options",
                                onLongClick = { onLongPress(item) },
                                onClickLabel = if (slot == center) "Open" else "Center",
                                onClick = {
                                    onSelect(index)
                                    if (slot == center) onActivate(item)
                                },
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun WheelPlate(modifier: Modifier) {
    Box(
        modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f), ContinuousRoundedShape(HigRadius.control)),
    )
}

@Composable
private fun WheelRow(
    title: String,
    artist: String,
    distance: () -> Float,
    focused: Boolean,
    tilted: Boolean,
    modifier: Modifier,
) {
    val compact = LocalDensity.current.fontScale > 1.2f
    Column(
        Modifier.graphicsLayer {
            val d = distance()
            translationY = d * size.height
            val depth = abs(d)
            rotationX = if (tilted) wheelTilt(d) else 0f
            cameraDistance = 12f * size.height
            scaleX = if (tilted) 1f - 0.065f * depth else 1f
            scaleY = scaleX
            alpha = (1f - 0.28f * depth) * ((2.5f - depth) * 2f).coerceIn(0f, 1f)
        }.then(modifier).fillMaxWidth().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            if (compact && artist.isNotBlank()) "$title, $artist" else title,
            fontSize = 16.sp, lineHeight = 20.sp,
            fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (!compact && artist.isNotBlank()) {
            Text(artist, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun WheelPreview(index: Int) {
    val tilted = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        WheelPlate(Modifier.height(40.dp))
        for (offset in -2..2) {
            val number = wrapIndex(index + offset, 5) + 1
            WheelRow("Track $number", "Artist $number", { offset.toFloat() }, offset == 0, tilted, Modifier.height(40.dp))
        }
    }
}
