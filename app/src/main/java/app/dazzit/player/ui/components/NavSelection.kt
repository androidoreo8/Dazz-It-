package app.dazzit.player.ui.components

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.offset
import app.dazzit.player.ui.hig.NavLensShader
import app.dazzit.player.ui.hig.liquidSurfaceActive
import app.dazzit.player.ui.hig.rememberHigSurfacePolicy
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.higSpringStiffness
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Bright translucent white droplet fill for the selected tab on both shells. */
internal fun navSelectionColor(visibility: Float = 1f): Color =
    Color.White.copy(alpha = 0.14f * visibility.coerceIn(0f, 1f))

/** Crisp specular rim tracing the droplet edge. */
internal fun navSelectionRimColor(visibility: Float = 1f): Color =
    Color.White.copy(alpha = 0.42f * visibility.coerceIn(0f, 1f))

/** Soft ambient shadow alpha for the droplet. */
internal fun navSelectionShadowColor(visibility: Float = 1f): Color =
    Color.Black.copy(alpha = 0.22f * visibility.coerceIn(0f, 1f))

/** Static droplet plate for fixed nav containers such as the expanded side rail. */
internal fun Modifier.navDroplet(
    visibility: Float,
    cornerRadius: Dp,
): Modifier = drawBehind {
    val v = visibility.coerceIn(0f, 1f)
    if (v <= 0.001f) return@drawBehind
    val radius = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
    drawDroplet(Rect(Offset.Zero, size), radius, v)
}

private fun DrawScope.drawDroplet(bounds: Rect, radius: Float, visibility: Float) {
    if (visibility <= 0f || bounds.isEmpty) return
    val shadow = navSelectionShadowColor(visibility)
    // Paint only the outer halo, so the droplet face never receives a dark undercoat.
    for (layer in 3 downTo 1) {
        val spread = layer * 0.65.dp.toPx()
        drawRoundRect(
            color = shadow.copy(alpha = shadow.alpha * (0.42f / layer)),
            topLeft = Offset(bounds.left - spread, bounds.top - spread + 1.dp.toPx()),
            size = Size(bounds.width + spread * 2f, bounds.height + spread * 2f),
            cornerRadius = CornerRadius(radius + spread),
            style = Stroke(1.5.dp.toPx()),
        )
    }
    drawRoundRect(navSelectionColor(visibility), bounds.topLeft, bounds.size, CornerRadius(radius))
    val rim = 1.dp.toPx().coerceAtMost(bounds.size.minDimension / 2f)
    val inset = bounds.deflate(rim / 2f)
    drawRoundRect(
        color = navSelectionRimColor(visibility),
        topLeft = inset.topLeft,
        size = inset.size,
        cornerRadius = CornerRadius((radius - rim / 2f).coerceAtLeast(0f)),
        style = Stroke(rim),
    )
}

/** Where the tabs sit inside their row, in pixels. */
internal data class NavTrack(val stride: Float, val width: Float, val height: Float, val inset: Float = 0f)

/** The moving parts of a tab change. Everything is read while drawing, so no tab is ever measured again. */
@Stable
internal class NavLensState(initial: Int) {
    var target by mutableIntStateOf(initial)
    var previous by mutableIntStateOf(initial)
    val position = Animatable(initial.toFloat())

    /** 0 at rest, 1 when the pill has lifted into a lens, a little below 0 as it lands. */
    val lift = Animatable(0f)

    /** How far the new pill has grown out of the touched tab. */
    val bloom = Animatable(1f)

    // Written by the row and read by the lens around it. Both draw in the same frame.
    var track = NavTrack(0f, 0f, 0f)
    var rowWidth = 0f
    var visibility = 1f
}

@Composable
internal fun rememberNavLens(index: Int): NavLensState {
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val state = remember { NavLensState(index) }
    val latest by rememberUpdatedState(index)
    LaunchedEffect(state, motion, animate) {
        snapshotFlow { latest }.collect { next ->
            if (next != state.target) {
                state.previous = state.target
                state.target = next
            }
            if (!animate) {
                state.position.snapTo(next.toFloat())
                state.lift.snapTo(0f)
                state.bloom.snapTo(1f)
            } else if (state.position.targetValue != next.toFloat()) {
                val speed = motion.clampedSpeed
                launch { state.position.animateTo(next.toFloat(), spring(0.94f, higSpringStiffness(0.38f, speed), 0.002f)) }
                launch {
                    state.lift.animateTo(1f, spring(1f, higSpringStiffness(0.18f, speed), 0.03f))
                    state.lift.animateTo(0f, spring(0.55f, higSpringStiffness(0.30f, speed), 0.002f))
                }
                launch {
                    state.bloom.snapTo(0f)
                    state.bloom.animateTo(1f, spring(1f, higSpringStiffness(0.46f, speed), 0.004f))
                }
            }
        }
    }
    return state
}

/** The resting pill. A new one glows out from the touched tab while the old one fades. */
internal fun Modifier.navSelection(
    state: NavLensState,
    color: Color,
    corner: Dp? = null,
    rim: Boolean = true,
    track: Density.(Size) -> NavTrack,
): Modifier = drawBehind {
    val at = track(size)
    val shown = if (rim) (color.alpha / 0.14f).coerceIn(0f, 1f) else 1f
    state.track = at
    state.rowWidth = size.width
    state.visibility = shown
    fun bounds(index: Int) = navSelectionBounds(
        size, at.stride, at.width, at.height, at.inset, index.toFloat(), index.toFloat(), layoutDirection,
    )
    val bloom = state.bloom.value.coerceIn(0f, 1f)
    // As the lens lands the pill dips just under its size, then settles.
    val dip = 1f + 0.3f * state.lift.value.coerceAtMost(0f)
    val pill = bounds(state.target).let { it.inflate(it.height / 2f * (dip - 1f)) }
    val radius = corner?.toPx() ?: (pill.height / 2f)
    if (bloom >= 0.999f) {
        if (rim) drawDroplet(pill, radius, shown) else drawRoundRect(color, pill.topLeft, pill.size, CornerRadius(radius))
        return@drawBehind
    }
    val old = bounds(state.previous)
    val left = (1f - bloom * 2.2f).coerceIn(0f, 1f)
    if (rim) drawDroplet(old, radius, shown * left)
    else drawRoundRect(color.copy(alpha = color.alpha * left), old.topLeft, old.size, CornerRadius(radius))
    val face = if (rim) navSelectionColor(shown) else color
    val glow = face.copy(alpha = (face.alpha * (1f + 0.8f * (1f - bloom))).coerceAtMost(1f))
    drawRoundRect(
        brush = Brush.radialGradient(
            0f to glow,
            (bloom * 0.86f).coerceIn(0f, 0.86f) to glow,
            1f to face.copy(alpha = face.alpha * bloom * bloom),
            center = pill.center,
            radius = (pill.width * (0.28f + 0.72f * bloom)).coerceAtLeast(1f),
        ),
        topLeft = pill.topLeft, size = pill.size, cornerRadius = CornerRadius(radius),
    )
    if (rim) drawRoundRect(
        navSelectionRimColor(shown * bloom * bloom),
        pill.topLeft, pill.size, CornerRadius(radius), style = Stroke(1.dp.toPx()),
    )
}

/** The lifted pill, a little larger than at rest and slightly stretched while it travels. */
internal fun navLensBounds(track: NavTrack, row: Size, position: Float, velocity: Float, lift: Float, direction: LayoutDirection): Rect {
    val rest = navSelectionBounds(row, track.stride, track.width, track.height, track.inset, position, position, direction)
    val stretch = (abs(velocity) * 0.012f).coerceAtMost(0.10f)
    val halfWidth = rest.width / 2f * (1f + 0.15f * lift + stretch)
    val halfHeight = rest.height / 2f * (1f + 0.24f * lift - stretch * 0.5f)
    val c = rest.center
    return Rect(c.x - halfWidth, c.y - halfHeight, c.x + halfWidth, c.y + halfHeight)
}

/**
 * Put this around the whole bar. With liquid glass on, the travelling pill is a real lens that bends the bar
 * and its icons. Every other surface shows the same movement as a plain outlined pill.
 */
@Composable
internal fun Modifier.navLens(state: NavLensState, corner: Dp? = null): Modifier {
    val glass = liquidSurfaceActive() && !rememberHigSurfacePolicy().skipBlur
    val ink = MaterialTheme.colorScheme.onSurface
    val shader = if (Build.VERSION.SDK_INT >= 33 && glass) remember { NavLensShader.create() } else null
    fun lens(size: Size, extra: Float, direction: LayoutDirection): Rect {
        val row = Size(state.rowWidth, size.height - extra * 2f)
        return navLensBounds(state.track, row, state.position.value, state.position.velocity, state.lift.value, direction)
            .translate((size.width - state.rowWidth) / 2f, extra)
    }
    val room = Modifier.layout { measurable, constraints ->
        val pad = NAV_LENS_ROOM.roundToPx()
        val placeable = measurable.measure(constraints.offset(pad * 2, pad * 2))
        layout((placeable.width - pad * 2).coerceAtLeast(0), (placeable.height - pad * 2).coerceAtLeast(0)) {
            placeable.place(-pad, -pad)
        }
    }
    val direction = LocalLayoutDirection.current
    val effect = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
        Modifier.graphicsLayer {
            val lift = (state.lift.value * state.visibility).coerceIn(0f, 1f)
            renderEffect = if (lift < 0.01f || state.rowWidth <= 0f) null else {
                val at = lens(size, NAV_LENS_ROOM.toPx(), direction)
                NavLensShader.effect(shader, at, corner?.toPx() ?: (at.height / 2f), lift, density)
            }
        }
    } else {
        Modifier.drawWithContent {
            drawContent()
            val lift = (state.lift.value * state.visibility).coerceIn(0f, 1f)
            if (lift < 0.01f || state.rowWidth <= 0f) return@drawWithContent
            val at = lens(size, NAV_LENS_ROOM.toPx(), direction)
            val radius = CornerRadius(corner?.toPx() ?: (at.height / 2f))
            drawRoundRect(ink.copy(alpha = 0.07f * lift), at.topLeft, at.size, radius)
            drawRoundRect(ink.copy(alpha = 0.46f * lift), at.topLeft, at.size, radius, style = Stroke(1.dp.toPx()))
        }
    }
    return this.then(room).then(effect).padding(NAV_LENS_ROOM)
}

private val NAV_LENS_ROOM = 8.dp

internal fun navSelectionBounds(
    size: Size,
    stride: Float,
    width: Float,
    height: Float,
    inset: Float,
    fast: Float,
    slow: Float,
    direction: LayoutDirection,
): Rect {
    val w = width.coerceAtMost(size.width)
    val h = height.coerceAtMost(size.height)
    fun position(value: Float) = (value * stride + inset).coerceIn(0f, size.width - w)
    val left = position(minOf(fast, slow))
    val right = position(maxOf(fast, slow)) + w
    val x = if (direction == LayoutDirection.Ltr) left else size.width - right
    return Rect(Offset(x, (size.height - h) / 2f), Size(right - left, h))
}
