package app.dazzit.player.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.higSpringStiffness
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What a deck tells the immersive view. All positions are px inside [coords].
 * [machine] is moved and scaled as a whole; null means the deck lays itself out from [ImmersiveStage.move].
 * [outline] is the closed polygon (x, y pairs) of the part that leads back; [hits] tells whether a tap is on it.
 */
internal class ImmersiveTarget(
    val coords: LayoutCoordinates,
    val outline: () -> FloatArray,
    val hits: (Offset) -> Boolean,
    val lyricsTop: Float,
    val machine: Rect? = null,
    /** The tap that leads back does nothing else. */
    val swallowsTap: Boolean = false,
)

/** Layer transform with its origin at the stage's top left. */
internal data class ImmersiveMove(val x: Float, val y: Float, val scale: Float)

internal data class ImmersivePlan(val withLyrics: ImmersiveMove, val centred: ImmersiveMove)

/**
 * Keeps the whole machine in the upper half of the screen, over the lyrics,
 * or in the middle when there are no lyrics to make room for. It rises before it shrinks.
 * In [split] landscape the lyrics sit beside it, so it stays in the left half for them.
 * [machine] is in stage px, [origin] is the stage's place on a screen of [width] x [height].
 */
internal fun immersiveMove(
    machine: Rect,
    origin: Offset,
    width: Float,
    height: Float,
    centred: Boolean,
    split: Boolean = false,
    paneWidth: Float = width / 2f,
): ImmersiveMove {
    if (split) {
        val room = if (centred) width else paneWidth
        val scale = minOf(room * 0.97f / machine.width, height * 0.9f / machine.height).coerceIn(0.7f, 1.618f)
        return ImmersiveMove(
            x = room / 2f - (if (centred) origin.x else 0f) - scale * machine.center.x,
            y = height / 2f - origin.y - scale * machine.center.y,
            scale = scale,
        )
    }
    // Lyrics get the lower half. Without them the machine has the whole screen.
    val centreAt = height * if (centred) 0.5f else 0.28f
    val floor = height * if (centred) 0.93f else 0.5f
    val top = height * if (centred) 0.07f else 0.04f
    val scale = minOf(width * 0.97f / machine.width, (floor - top) / machine.height).coerceIn(0.6f, 1.618f)
    val cy = if (centred) centreAt else minOf(centreAt, floor - machine.height * scale / 2f)
    return ImmersiveMove(
        x = width / 2f - origin.x - scale * machine.center.x,
        y = cy - origin.y - scale * machine.center.y,
        scale = scale,
    )
}

/** Clockwise outline of [rect] with round corners. A square with half its side as radius is a circle. */
internal fun roundedRectOutline(rect: Rect, radius: Float): FloatArray {
    val r = radius.coerceIn(0f, minOf(rect.width, rect.height) / 2f)
    val steps = 8
    val out = FloatArray(4 * (steps + 1) * 2)
    var k = 0
    val quarter = (PI / 2).toFloat()
    for (corner in 0..3) {
        val cx = if (corner == 0 || corner == 1) rect.right - r else rect.left + r
        val cy = if (corner == 1 || corner == 2) rect.bottom - r else rect.top + r
        for (s in 0..steps) {
            val angle = quarter * (corner - 1 + s.toFloat() / steps)
            out[k++] = cx + cos(angle) * r
            out[k++] = cy + sin(angle) * r
        }
    }
    return out
}

/** The tight band around all of [points] (x, y pairs). */
internal fun hullOutline(points: FloatArray): FloatArray {
    val sorted = (0 until points.size / 2).map { Offset(points[it * 2], points[it * 2 + 1]) }
        .sortedWith(compareBy<Offset> { it.x }.thenBy { it.y })
    fun turn(a: Offset, b: Offset, c: Offset) = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
    fun half(order: List<Offset>): List<Offset> {
        val chain = ArrayList<Offset>()
        for (p in order) {
            while (chain.size > 1 && turn(chain[chain.size - 2], chain[chain.size - 1], p) <= 0f) chain.removeAt(chain.size - 1)
            chain.add(p)
        }
        chain.removeAt(chain.size - 1)
        return chain
    }
    val hull = half(sorted) + half(sorted.asReversed())
    return FloatArray(hull.size * 2) { if (it % 2 == 0) hull[it / 2].x else hull[it / 2].y }
}

/** Both reels and the tape head as one shape. The head is 64 x 34 dp, as drawn. */
internal fun openReelOutline(layout: OpenReelLayout, dp: Float): FloatArray {
    val steps = 36
    val points = FloatArray((steps * 2 + 4) * 2)
    var k = 0
    for (centre in listOf(layout.supply, layout.takeup)) {
        for (s in 0 until steps) {
            val angle = (2 * PI).toFloat() * s / steps
            points[k++] = centre.x + cos(angle) * layout.radius
            points[k++] = centre.y + sin(angle) * layout.radius
        }
    }
    for (x in floatArrayOf(-32f, 32f)) {
        for (y in floatArrayOf(-17f, 17f)) {
            points[k++] = layout.head.x + x * dp
            points[k++] = layout.head.y + y * dp
        }
    }
    return hullOutline(points)
}

internal fun outlineBounds(outline: FloatArray): Rect {
    var left = outline[0]
    var top = outline[1]
    var right = left
    var bottom = top
    for (i in 0 until outline.size / 2) {
        left = minOf(left, outline[i * 2])
        right = maxOf(right, outline[i * 2])
        top = minOf(top, outline[i * 2 + 1])
        bottom = maxOf(bottom, outline[i * 2 + 1])
    }
    return Rect(left, top, right, bottom)
}

internal fun insideOutline(outline: FloatArray, at: Offset): Boolean {
    val n = outline.size / 2
    var inside = false
    var j = n - 1
    for (i in 0 until n) {
        val xi = outline[i * 2]
        val yi = outline[i * 2 + 1]
        val xj = outline[j * 2]
        val yj = outline[j * 2 + 1]
        if ((yi > at.y) != (yj > at.y) && at.x < (xj - xi) * (at.y - yi) / (yj - yi) + xi) inside = !inside
        j = i
    }
    return inside
}

/** Outline around a thick line through [joints] (x, y, radius triples), with round ends. */
internal fun capsuleOutline(joints: FloatArray): FloatArray {
    val n = joints.size / 3
    val cap = 6
    val out = FloatArray((n * 2 + (cap - 1) * 2) * 2)
    var k = 0
    fun add(x: Float, y: Float) { out[k++] = x; out[k++] = y }
    fun heading(i: Int): Float {
        val a = maxOf(i - 1, 0) * 3
        val b = minOf(i + 1, n - 1) * 3
        return atan2(joints[b + 1] - joints[a + 1], joints[b] - joints[a])
    }
    fun around(i: Int, angle: Float) = add(
        joints[i * 3] + cos(angle) * joints[i * 3 + 2],
        joints[i * 3 + 1] + sin(angle) * joints[i * 3 + 2],
    )
    val quarter = (PI / 2).toFloat()
    for (i in 0 until n) around(i, heading(i) + quarter)
    for (s in 1 until cap) around(n - 1, heading(n - 1) + quarter - s * (2 * quarter / cap))
    for (i in n - 1 downTo 0) around(i, heading(i) - quarter)
    for (s in 1 until cap) around(0, heading(0) - quarter - s * (2 * quarter / cap))
    return out
}

/** Fills [out] with points evenly spaced along the closed polygon [poly]. Both are x, y pairs. */
internal fun resampleOutline(poly: FloatArray, out: FloatArray) {
    val n = poly.size / 2
    val count = out.size / 2
    fun edge(i: Int): Float {
        val j = (i + 1) % n
        return hypot(poly[j * 2] - poly[i * 2], poly[j * 2 + 1] - poly[i * 2 + 1])
    }
    var total = 0f
    for (i in 0 until n) total += edge(i)
    var i = 0
    var length = edge(0)
    var before = 0f
    for (p in 0 until count) {
        val at = total * p / count
        while (before + length < at && i < n - 1) {
            before += length
            i++
            length = edge(i)
        }
        val f = if (length > 0f) ((at - before) / length).coerceIn(0f, 1f) else 0f
        val j = (i + 1) % n
        out[p * 2] = lerp(poly[i * 2], poly[j * 2], f)
        out[p * 2 + 1] = lerp(poly[i * 2 + 1], poly[j * 2 + 1], f)
    }
}

/** 1 when the points run clockwise on screen, else -1. */
internal fun outlineWinding(points: FloatArray): Float {
    val n = points.size / 2
    var area = 0f
    for (i in 0 until n) {
        val j = (i + 1) % n
        area += points[i * 2] * points[j * 2 + 1] - points[j * 2] * points[i * 2 + 1]
    }
    return if (area >= 0f) 1f else -1f
}

/** One per player shell. A deck joins by registering an [ImmersiveTarget]. */
internal class ImmersiveStage {
    var active by mutableStateOf(false)
    val move = Animatable(0f)
    val centre = Animatable(0f)
    // An edge-anchored deck needs both columns as soon as it starts growing beyond the split.
    val spansBothColumns by derivedStateOf { move.value > 0f && centre.value > 0f }
    val morph = Animatable(0f)
    val glow = Animatable(0f)
    var target by mutableStateOf<ImmersiveTarget?>(null)
        private set
    var plan by mutableStateOf<ImmersivePlan?>(null)
        private set
    /** Screen px where the lyrics may start. */
    var lyricsTop by mutableFloatStateOf(0f)
        private set

    /** Top of the action dock on screen. The Edge Deck keeps its arm's base above it. */
    var dockTop by mutableFloatStateOf(Float.MAX_VALUE)
        private set

    fun placeDock(dock: LayoutCoordinates) {
        val root = shell?.takeIf { it.isAttached } ?: return
        dockTop = root.localPositionOf(dock, Offset.Zero).y
    }

    var split = false
    /** The finger that went down on one of the machine's own buttons. */
    var buttonPress: PointerId? = null
    var shell: LayoutCoordinates? = null
    var outer: LayoutCoordinates? = null
    var inner: LayoutCoordinates? = null
    var button: LayoutCoordinates? = null
    var buttonRect: Rect? = null
        private set

    fun register(next: ImmersiveTarget) {
        target = next
        val root = shell?.takeIf { it.isAttached } ?: return
        val deck = next.coords.takeIf { it.isAttached } ?: return
        val machine = next.machine
        if (machine == null) {
            plan = null
            lyricsTop = root.localPositionOf(deck, Offset(0f, next.lyricsTop)).y
            return
        }
        val before = outer?.takeIf { it.isAttached } ?: return
        val after = inner?.takeIf { it.isAttached } ?: return
        val inStage = Rect(after.localPositionOf(deck, machine.topLeft), after.localPositionOf(deck, machine.bottomRight))
        val origin = root.localPositionOf(before, Offset.Zero)
        val width = root.size.width.toFloat()
        val height = root.size.height.toFloat()
        val moves = ImmersivePlan(
            immersiveMove(
                inStage, origin, width, height, centred = false, split = split,
                paneWidth = before.size.width.toFloat(),
            ),
            immersiveMove(inStage, origin, width, height, centred = true, split = split),
        )
        plan = moves
        lyricsTop = origin.y + moves.withLyrics.y +
            moves.withLyrics.scale * after.localPositionOf(deck, Offset(0f, next.lyricsTop)).y
    }

    /** Taken while the controls are still placed. */
    fun captureButton() {
        val root = shell?.takeIf { it.isAttached } ?: return
        buttonRect = button?.takeIf { it.isAttached }?.let { root.localBoundingBoxOf(it, clipBounds = false) }
    }
}

internal val LocalImmersiveStage = staticCompositionLocalOf<ImmersiveStage?> { null }

@Composable
internal fun ImmersiveMotion(stage: ImmersiveStage, immersive: Boolean, hasLyrics: Boolean) {
    val motion = LocalDazzitMotion.current
    val still = !motion.enabled || LocalDeepPerformanceMode.current
    fun soft(response: Float, damping: Float = 0.92f) =
        spring<Float>(damping, higSpringStiffness(response, motion.clampedSpeed))

    LaunchedEffect(immersive, still) {
        if (immersive) stage.captureButton()
        val end = if (immersive) 1f else 0f
        if (still) stage.move.snapTo(end) else stage.move.animateTo(end, soft(0.55f))
    }
    LaunchedEffect(immersive, hasLyrics, still) {
        if (!immersive) return@LaunchedEffect
        if (!hasLyrics) delay(2500L)
        val end = if (hasLyrics) 0f else 1f
        if (still) stage.centre.snapTo(end) else stage.centre.animateTo(end, soft(0.7f))
    }
    // The outline leaves the button, breathes twice where it lands and rests faint.
    LaunchedEffect(immersive, still) {
        if (still) {
            stage.morph.snapTo(if (immersive) 1f else 0f)
            stage.glow.snapTo(if (immersive) 0.2f else 0f)
        } else if (immersive) {
            launch { stage.morph.animateTo(1f, soft(0.8f, 1f)) }
            for (level in floatArrayOf(1f, 0.35f, 1f, 0.2f)) stage.glow.animateTo(level, soft(1.1f, 1f))
        } else {
            stage.morph.animateTo(0f, soft(0.55f, 1f))
            stage.glow.animateTo(0f, soft(0.3f, 1f))
        }
    }
}

/** Moves the whole stage, so the deck's gestures follow without any change of their own. */
internal fun Modifier.immersiveMachine(stage: ImmersiveStage): Modifier =
    onPlaced { stage.outer = it }
        .graphicsLayer {
            val t = stage.move.value
            val plan = stage.plan
            if (t != 0f && plan != null) {
                val c = stage.centre.value
                transformOrigin = TransformOrigin(0f, 0f)
                val scale = lerp(1f, lerp(plan.withLyrics.scale, plan.centred.scale, c), t)
                scaleX = scale
                scaleY = scale
                translationX = lerp(plan.withLyrics.x, plan.centred.x, c) * t
                translationY = lerp(plan.withLyrics.y, plan.centred.y, c) * t
            }
        }
        .onPlaced { stage.inner = it }

/** Keeps its room in the layout but fades out and is then not placed, so it cannot be hit. */
internal fun Modifier.immersiveHidden(stage: ImmersiveStage): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val t = stage.move.value
        if (t <= 0f) {
            placeable.place(0, 0)
        } else if (t < 0.5f) {
            placeable.placeWithLayer(0, 0) {
                alpha = (1f - 2f * stage.move.value).coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
    }
}

/** Fills the screen from [ImmersiveStage.lyricsTop] down. */
internal fun Modifier.immersiveLyrics(stage: ImmersiveStage): Modifier = layout { measurable, constraints ->
    val top = stage.lyricsTop.roundToInt().coerceIn(0, constraints.maxHeight)
    val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight - top))
    layout(constraints.maxWidth, constraints.maxHeight) {
        if (top > 0) placeable.placeWithLayer(0, top) {
            alpha = stage.move.value.coerceIn(0f, 1f)
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    }
}

/** A tap on the target leads back. Consumption is ignored: the turntable consumes its own taps. */
internal fun Modifier.immersiveExit(stage: ImmersiveStage, exit: () -> Unit): Modifier = pointerInput(stage) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
        if (!stage.active) return@awaitEachGesture
        val target = stage.target ?: return@awaitEachGesture
        val root = stage.shell ?: return@awaitEachGesture
        if (!root.isAttached || !target.coords.isAttached || stage.buttonPress == down.id) return@awaitEachGesture
        if (!target.hits(target.coords.localPositionOf(root, down.position))) return@awaitEachGesture
        // Seen before the deck, so a swallowed tap never reaches it.
        val pass = if (target.swallowsTap) PointerEventPass.Initial else PointerEventPass.Final
        while (true) {
            val change = awaitPointerEvent(pass).changes.firstOrNull { it.id == down.id }
                ?: break
            if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
            if (!change.pressed) {
                if (change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                    if (target.swallowsTap) change.consume()
                    exit()
                }
                break
            }
        }
    }
}

/** A machine in its own coordinates: [body] is moved and scaled; a tap inside [outline] or [reach] leads back. */
internal class ImmersiveDevice(val body: Rect, val outline: () -> FloatArray, val reach: Rect? = null)

/** Registers the machine drawn in the box this modifier is put on. Every tap on it but its buttons leads back. */
@Composable
internal fun immersiveDevice(device: Density.(Size) -> ImmersiveDevice): Modifier {
    val stage = LocalImmersiveStage.current ?: return Modifier
    val density = LocalDensity.current
    var placed by remember { mutableStateOf<LayoutCoordinates?>(null) }
    fun register(coords: LayoutCoordinates) {
        if (!coords.isAttached) return
        val made = density.device(coords.size.toSize())
        stage.register(
            ImmersiveTarget(
                coords = coords,
                outline = made.outline,
                hits = { insideOutline(made.outline(), it) || made.reach?.contains(it) == true },
                lyricsTop = made.body.bottom + 8f * density.density,
                machine = made.body,
                swallowsTap = true,
            ),
        )
    }
    SideEffect { placed?.let(::register) }
    return Modifier.onGloballyPositioned {
        placed = it
        register(it)
    }
}

/** A button on the machine: a press on it is its own and does not lead back. */
@Composable
internal fun immersiveButton(): Modifier {
    val stage = LocalImmersiveStage.current ?: return Modifier
    return Modifier.pointerInput(stage) {
        awaitEachGesture {
            stage.buttonPress = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).id
        }
    }
}

/** D-pad centre, Enter and TalkBack's way back. */
@Composable
internal fun ImmersiveExitKey(exit: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val name = "Show player controls"
    Box(
        Modifier
            .size(1.dp)
            .focusRequester(focus)
            .onKeyEvent {
                if (it.key == Key.DirectionCenter || it.key == Key.Enter || it.key == Key.NumPadEnter) {
                    if (it.type == KeyEventType.KeyUp) exit()
                    true
                } else {
                    false
                }
            }
            .focusable()
            .semantics {
                contentDescription = name
                customActions = listOf(CustomAccessibilityAction(name) { exit(); true })
            },
    )
}

private const val OUTLINE_POINTS = 144

/** The faint line that leaves the full screen button and settles around the way back. */
@Composable
internal fun ImmersiveHint(stage: ImmersiveStage) {
    val colour = lerp(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.primary, 0.35f)
    val points = remember { FloatArray(OUTLINE_POINTS * 2) }
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val alpha = 0.34f * stage.glow.value.coerceIn(0f, 1f)
        if (alpha < 0.004f) return@Canvas
        // Reading these redraws the line while the machine moves.
        stage.move.value
        stage.centre.value
        val target = stage.target ?: return@Canvas
        val root = stage.shell?.takeIf { it.isAttached } ?: return@Canvas
        if (!target.coords.isAttached) return@Canvas
        val poly = target.outline()
        val origin = root.localPositionOf(target.coords, Offset.Zero)
        val right = (root.localPositionOf(target.coords, Offset(1000f, 0f)) - origin) / 1000f
        val down = (root.localPositionOf(target.coords, Offset(0f, 1000f)) - origin) / 1000f
        for (i in 0 until poly.size / 2) {
            val x = poly[i * 2]
            val y = poly[i * 2 + 1]
            poly[i * 2] = origin.x + right.x * x + down.x * y
            poly[i * 2 + 1] = origin.y + right.y * x + down.y * y
        }
        resampleOutline(poly, points)
        val from = stage.buttonRect
        val morph = stage.morph.value.coerceIn(0f, 1f)
        if (from != null && morph < 1f) {
            var mx = 0f
            var my = 0f
            for (i in 0 until OUTLINE_POINTS) {
                mx += points[i * 2]
                my += points[i * 2 + 1]
            }
            // The circle starts where the outline starts and runs the same way, so nothing twists.
            val phase = atan2(points[1] - my / OUTLINE_POINTS, points[0] - mx / OUTLINE_POINTS)
            val step = outlineWinding(points) * (2f * PI.toFloat() / OUTLINE_POINTS)
            val radius = 20.dp.toPx()
            for (i in 0 until OUTLINE_POINTS) {
                val angle = phase + step * i
                points[i * 2] = lerp(from.center.x + radius * cos(angle), points[i * 2], morph)
                points[i * 2 + 1] = lerp(from.center.y + radius * sin(angle), points[i * 2 + 1], morph)
            }
        }
        path.rewind()
        val last = (OUTLINE_POINTS - 1) * 2
        path.moveTo((points[last] + points[0]) / 2f, (points[last + 1] + points[1]) / 2f)
        for (i in 0 until OUTLINE_POINTS) {
            val a = i * 2
            val b = (i + 1) % OUTLINE_POINTS * 2
            path.quadraticTo(points[a], points[a + 1], (points[a] + points[b]) / 2f, (points[a + 1] + points[b + 1]) / 2f)
        }
        path.close()
        // Three strokes stand in for a blur.
        drawPath(path, colour, alpha * 0.16f, Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path, colour, alpha * 0.34f, Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path, colour, alpha, Stroke(1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
