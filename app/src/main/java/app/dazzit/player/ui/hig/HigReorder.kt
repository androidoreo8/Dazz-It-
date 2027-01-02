package app.dazzit.player.ui.hig

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import app.dazzit.player.dap.Action as DapAction
import app.dazzit.player.dap.dapTarget
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** The slot a dragged row belongs in once its middle has passed the middle of its neighbours. */
internal fun reorderSlot(heights: List<Int>, gap: Float, from: Int, drag: Float): Int {
    var slot = from
    var edge = 0f
    if (drag > 0f) {
        for (i in from + 1..heights.lastIndex) {
            if (drag <= edge + (heights[i] + gap) / 2f) break
            edge += heights[i] + gap
            slot = i
        }
    } else {
        for (i in from - 1 downTo 0) {
            if (-drag <= edge + (heights[i] + gap) / 2f) break
            edge += heights[i] + gap
            slot = i
        }
    }
    return slot
}

/** How far a row travels, in pixels, to go from one slot to another. */
internal fun reorderTravel(heights: List<Int>, gap: Float, from: Int, to: Int): Float = when {
    to > from -> (from + 1..to).sumOf { (heights[it] + gap).toDouble() }.toFloat()
    to < from -> -(to until from).sumOf { (heights[it] + gap).toDouble() }.toFloat()
    else -> 0f
}

/** The three-line grip shown on rows that can be dragged. */
@Composable
fun HigDragHandle(modifier: Modifier, tint: Color = rememberHigColors().secondaryLabel) {
    Box(modifier.size(HigSpacing.minTouch), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.DragHandle, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Modifier.dragHandle(
    label: String,
    index: Int,
    count: Int,
    onStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onEnd: (cancelled: Boolean) -> Unit,
    onStep: (Int) -> Unit,
): Modifier {
    val start by rememberUpdatedState(onStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onEnd)
    // With keys: Select picks the row up, the wheel moves it, Select or Back puts it down.
    val keys = app.dazzit.player.dap.usingDapKeys()
    var grabbed by remember { mutableStateOf(false) }
    val step by rememberUpdatedState(onStep)
    val accent = MaterialTheme.colorScheme.primary
    val wheel = if (!keys) Modifier else Modifier
        .dapTarget { action ->
            when {
                action == DapAction.SELECT -> { grabbed = !grabbed; true }
                !grabbed -> false
                action == DapAction.BACK -> { grabbed = false; true }
                action == DapAction.EARLIER -> { if (index > 0) step(-1); true }
                action == DapAction.LATER -> { if (index < count - 1) step(1); true }
                else -> false
            }
        }
        .onFocusChanged { if (!it.isFocused) grabbed = false }
        .drawBehind { if (grabbed) drawRect(accent.copy(alpha = 0.3f)) }
        .focusable()
    return this
        .then(wheel)
        .semantics {
            contentDescription = "Reorder $label"
            customActions = listOfNotNull(
                if (index > 0) CustomAccessibilityAction("Move up") { onStep(-1); true } else null,
                if (index < count - 1) CustomAccessibilityAction("Move down") { onStep(1); true } else null,
            )
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val slop = awaitVerticalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    ?: return@awaitEachGesture
                start()
                var finished = false
                try {
                    drag(slop.position.y - down.position.y)
                    finished = verticalDrag(slop.id) { change ->
                        drag(change.positionChange().y)
                        change.consume()
                    }
                } finally {
                    end(!finished)
                }
            }
        }
}

/**
 * A short list you reorder by dragging. The row follows the finger, its neighbours step aside, and [onMove]
 * runs once, when the row is dropped.
 */
@Composable
fun <T> HigReorderColumn(
    items: List<T>,
    keyOf: (T) -> Any,
    labelOf: (T) -> String,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    row: @Composable (index: Int, item: T, handle: Modifier) -> Unit,
) {
    // Shows the new order at once. The saved order replaces it as soon as it arrives.
    var order by remember(items) { mutableStateOf(items) }
    val saved by rememberUpdatedState(items)
    val heights = remember { mutableStateMapOf<Any, Int>() }
    val gap = with(LocalDensity.current) { spacing.toPx() }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val moveNow by rememberUpdatedState(onMove)
    val settleSpec = higSnappySpring<Float>()
    var active by remember { mutableStateOf<Any?>(null) }
    var target by remember { mutableStateOf(0) }
    val offset = remember { Animatable(0f) }
    var finger by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }

    fun sizes() = order.map { heights[keyOf(it)] ?: 0 }
    fun drop() {
        val from = order.indexOfFirst { keyOf(it) == active }
        val to = target
        active = null
        if (from >= 0 && from != to) {
            order = order.moved(from, to)
            moveNow(from, to)
        }
    }
    LaunchedEffect(order) {
        if (order === saved) return@LaunchedEffect
        delay(2_000)
        order = saved
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        order.forEachIndexed { index, item ->
            val id = keyOf(item)
            key(id) {
                val from = order.indexOfFirst { keyOf(it) == active }
                val lifted = id == active
                val aside = when {
                    from < 0 || lifted -> 0f
                    index in (from + 1)..target -> -((heights[active] ?: 0) + gap)
                    index in target until from -> (heights[active] ?: 0) + gap
                    else -> 0f
                }
                val shift by animateFloatAsState(aside, higSnappySpring(), label = "reorderShift")
                val lift by animateFloatAsState(if (lifted) 1f else 0f, higSnappySpring(), label = "reorderLift")
                val handle = Modifier.dragHandle(
                    label = labelOf(item), index = index, count = order.size,
                    onStart = {
                        settling?.cancel()
                        settling = null
                        val regrabbingSame = active == id
                        if (!regrabbingSame && active != null) drop()
                        active = id
                        target = order.indexOfFirst { keyOf(it) == id }
                        if (regrabbingSame) {
                            finger = offset.value
                        } else {
                            finger = 0f
                            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { offset.snapTo(0f) }
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDrag = { delta ->
                        finger += delta
                        val at = order.indexOfFirst { keyOf(it) == id }
                        val sizes = sizes()
                        // Rows cannot leave the list, so resist a little past either end.
                        val low = reorderTravel(sizes, gap, at, 0)
                        val high = reorderTravel(sizes, gap, at, order.lastIndex)
                        val shown = when {
                            finger < low -> low + (finger - low) * 0.25f
                            finger > high -> high + (finger - high) * 0.25f
                            else -> finger
                        }
                        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { offset.snapTo(shown) }
                        val slot = reorderSlot(sizes, gap, at, finger)
                        if (slot != target) {
                            target = slot
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    },
                    onEnd = { cancelled ->
                        val at = order.indexOfFirst { keyOf(it) == id }
                        if (cancelled) target = at
                        settling = scope.launch {
                            offset.animateTo(reorderTravel(sizes(), gap, at, target), settleSpec)
                            if (active == id) drop()
                        }
                    },
                    onStep = { step ->
                        if (active == null) {
                            val to = index + step
                            order = order.moved(index, to)
                            moveNow(index, to)
                        }
                    },
                )
                Box(
                    Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .onSizeChanged { heights[id] = it.height }
                        .graphicsLayer {
                            translationY = if (id == active) offset.value else if (active != null) shift else 0f
                            val grow = 1f + 0.02f * lift
                            scaleX = grow
                            scaleY = grow
                        },
                ) { row(index, item, handle) }
            }
        }
    }
}

/** Drag to reorder inside a long scrolling list. Scrolls on its own near the top and bottom edges. */
@Stable
class HigLazyReorder<T> internal constructor(
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val haptic: HapticFeedback,
    private val edge: Float,
    private val animate: Boolean,
) {
    val items = mutableStateListOf<Pair<Any, T>>()
    internal var move: (Int, Int) -> Unit = { _, _ -> }
    internal var settleSpec: androidx.compose.animation.core.FiniteAnimationSpec<Float> =
        androidx.compose.animation.core.spring()
    internal var active by mutableStateOf<Any?>(null)
    private var startOffset = 0f
    private var from = -1
    private var dragged by mutableFloatStateOf(0f)
    private val settle = Animatable(0f)
    private var settlingKey by mutableStateOf<Any?>(null)
    private var settleJob: Job? = null
    private var scroller: Job? = null

    private fun info(key: Any?): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    internal fun translation(key: Any): Float = when (key) {
        active -> info(key)?.let { startOffset + dragged - it.offset } ?: 0f
        settlingKey -> settle.value
        else -> 0f
    }

    internal fun start(key: Any) {
        val at = info(key) ?: return
        val carry = if (settlingKey == key) settle.value else 0f
        settleJob?.cancel()
        settleJob = null
        settlingKey = null
        active = key
        startOffset = at.offset.toFloat()
        dragged = carry
        from = items.indexOfFirst { it.first == key }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scroller?.cancel()
        scroller = scope.launch {
            while (isActive && active != null) {
                val speed = edgeSpeed()
                if (speed != 0f && list.scrollBy(speed) != 0f) swap()
                withFrameNanos { }
            }
        }
    }

    internal fun drag(delta: Float) {
        if (active == null) return
        dragged += delta
        swap()
    }

    private fun edgeSpeed(): Float {
        val size = info(active)?.size ?: return 0f
        val top = startOffset + dragged
        val above = list.layoutInfo.viewportStartOffset + edge - top
        val below = top + size - (list.layoutInfo.viewportEndOffset - list.layoutInfo.afterContentPadding - edge)
        return when {
            above > 0f -> -(above / edge).coerceAtMost(1.5f) * edge * 0.22f
            below > 0f -> (below / edge).coerceAtMost(1.5f) * edge * 0.22f
            else -> 0f
        }
    }

    private fun swap() {
        val key = active ?: return
        val current = info(key) ?: return
        val middle = startOffset + dragged + current.size / 2f
        val other = list.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            item.key != key && middle >= item.offset && middle <= item.offset + item.size &&
                items.any { it.first == item.key }
        } ?: return
        val a = items.indexOfFirst { it.first == key }
        val b = items.indexOfFirst { it.first == other.key }
        if (a < 0 || b < 0 || a == b) return
        // The list holds its place by its top row, so moving that row would drag the whole list along.
        if (current.index == list.firstVisibleItemIndex || other.index == list.firstVisibleItemIndex) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        items.add(b, items.removeAt(a))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    internal fun end(cancelled: Boolean) {
        val key = active ?: return
        val rest = translation(key)
        val to = items.indexOfFirst { it.first == key }
        active = null
        scroller?.cancel()
        if (animate) {
            settlingKey = key
            settleJob?.cancel()
            settleJob = scope.launch {
                settle.snapTo(rest)
                settle.animateTo(0f, settleSpec)
                if (settlingKey == key) settlingKey = null
            }
        }
        if (from >= 0 && to >= 0 && from != to) {
            if (cancelled) items.add(from, items.removeAt(to)) else move(from, to)
        }
        from = -1
    }

    internal fun step(key: Any, by: Int) {
        val at = items.indexOfFirst { it.first == key }
        if (at < 0 || at + by !in items.indices) return
        items.add(at + by, items.removeAt(at))
        move(at, at + by)
    }
}

/** [items] must be paired with keys that stay the same when a row moves. */
@Composable
fun <T> rememberHigLazyReorder(
    items: List<Pair<Any, T>>,
    list: LazyListState,
    onMove: (from: Int, to: Int) -> Unit,
): HigLazyReorder<T> {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val settleSpec = higSnappySpring<Float>()
    val state = remember(list, edge, animate) { HigLazyReorder<T>(list, scope, haptic, edge, animate) }
    state.move = onMove
    state.settleSpec = settleSpec
    remember(state, items) {
        state.items.clear()
        state.items.addAll(items)
        items
    }
    return state
}

/** Put this on the row itself. */
@Composable
fun <T> LazyItemScope.higReorderRow(state: HigLazyReorder<T>, key: Any): Modifier {
    val lifted = state.active == key
    return Modifier
        .zIndex(if (lifted) 1f else 0f)
        .then(if (state.active != null && !lifted) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier)
        .graphicsLayer {
            translationY = state.translation(key)
            val grow = if (lifted) 1.02f else 1f
            scaleX = grow
            scaleY = grow
        }
}

/** Put this on the row's [HigDragHandle]. */
@Composable
fun <T> higReorderHandle(state: HigLazyReorder<T>, key: Any, index: Int, label: String): Modifier =
    Modifier.dragHandle(
        label = label, index = index, count = state.items.size,
        onStart = { state.start(key) },
        onDrag = state::drag,
        onEnd = state::end,
        onStep = { state.step(key, it) },
    )
