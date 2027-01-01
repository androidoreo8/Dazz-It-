package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.LayoutDirection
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

private fun DrawScope.drawDroplet(bounds: Rect, radius: Float, visibility: Float, tint: Color) {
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
    if (tint.alpha > 0f) {
        drawRoundRect(tint.copy(alpha = tint.alpha * visibility), bounds.topLeft, bounds.size, CornerRadius(radius))
    }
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

/** Where the tabs sit along their bar, in pixels. [inset] is the gap before the first pill. */
internal data class NavTrack(val stride: Float, val width: Float, val height: Float, val inset: Float = 0f)

/** Shared pill geometry for every primary/subpage capsule: 8 dp slot inset, 5 dp vertical inset. */
internal val navPillSlotInset = 8.dp

/** Shared selected-pill height inside a bar of [barHeight]: bar minus 5 dp top/bottom insets, clamped. */
internal fun primaryNavPillHeight(barHeight: Dp): Dp = (barHeight - 10.dp).coerceIn(32.dp, 42.dp)

/** Match the category strip to the primary bar, preserving full-size touch slots on both. */
internal fun Density.primaryNavTrack(stride: Float, barHeight: Dp): NavTrack {
    val width = (stride - navPillSlotInset.toPx() * 2f).coerceAtLeast(24.dp.toPx())
    val height = primaryNavPillHeight(barHeight).toPx()
    return NavTrack(stride, width, height, (stride - width) / 2f)
}

/**
 * Pill centred on its own item rather than its stride: same slot inset and pill height as
 * [primaryNavTrack], for bars whose items are narrower than the stride (Obby spacing/search slot).
 */
internal fun Density.centeredNavPillTrack(stride: Float, itemWidth: Float, barHeight: Dp): NavTrack {
    val width = (itemWidth - navPillSlotInset.toPx() * 2f).coerceAtLeast(0f)
    return NavTrack(stride, width, primaryNavPillHeight(barHeight).toPx(), (itemWidth - width) / 2f)
}

/**
 * Horizontal subpage strips (Settings/Library) share the primary pill geometry and rim in the
 * Daxx and Obby shells. The vertical rail and the Pixel shell keep their own treatment.
 */
internal fun subpageAlignsWithPrimary(vertical: Boolean, useNavigationRail: Boolean, shell: AppUiShell): Boolean =
    !vertical && !useNavigationRail && shell != AppUiShell.PIXEL

/**
 * The sliding pill. One is shared by the bars of every screen, so it travels on when the screen changes.
 * It is only read while drawing, so no tab is measured again.
 */
@Stable
internal class NavPillState(initial: Int) {
    val position = Animatable(initial.toFloat())
    val lastLibraryActions = androidx.compose.runtime.mutableStateOf<NavDockActions?>(null)
}

/** Set around the main screens. A bar on its own falls back to its own pill. */
internal val LocalNavPill = staticCompositionLocalOf<NavPillState?> { null }

/** The pill shared by all main screens. A null [tab] means another page is open and the pill stays put. */
@Composable
internal fun rememberSharedNavPill(tab: PrimaryNavTab?): NavPillState {
    val state = remember { NavPillState((tab ?: PrimaryNavTab.HOME).ordinal) }
    if (tab != null) NavPillMotion(state, tab.ordinal)
    return state
}

@Composable
internal fun rememberNavPill(index: Int): NavPillState {
    LocalNavPill.current?.let { return it }
    val state = remember { NavPillState(index) }
    NavPillMotion(state, index)
    return state
}

@Composable
private fun NavPillMotion(state: NavPillState, index: Int) {
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val latest by rememberUpdatedState(index.toFloat())
    LaunchedEffect(state, motion, animate) {
        snapshotFlow { latest }.collect { next ->
            if (!animate) {
                state.position.snapTo(next)
            } else if (state.position.targetValue != next || state.position.value != next) {
                // A new launch takes over from the running one, so the pill turns around at its present speed.
                launch { state.position.animateTo(next, spring(0.62f, higSpringStiffness(0.42f, motion.clampedSpeed), 0.001f)) }
            }
        }
    }
}

/** Draws the pill under the tabs. It stretches as it moves, runs a little past its tab and settles. */
internal fun Modifier.navPill(
    state: NavPillState,
    color: Color,
    corner: Dp? = null,
    rim: Boolean = true,
    vertical: Boolean = false,
    slotMap: (Float) -> Float = { it },
    tint: State<Color>? = null,
    track: Density.(Size) -> NavTrack,
): Modifier = drawBehind {
    val pill = navPillBounds(track(size), size, slotMap(state.position.value), state.position.velocity, vertical, layoutDirection)
    if (pill.isEmpty) return@drawBehind
    val radius = (corner?.toPx() ?: (pill.minDimension / 2f)).coerceAtMost(pill.minDimension / 2f)
    if (rim) drawDroplet(pill, radius, (color.alpha / 0.14f).coerceIn(0f, 1f), tint?.value ?: Color.Transparent)
    else drawRoundRect(color, pill.topLeft, pill.size, CornerRadius(radius))
}

/**
 * Maps a [PrimaryNavTab] ordinal position onto a bar's slot positions when extra non-tab items
 * (such as a Search action button) sit between tabs. Interpolates linearly and preserves overshoot.
 */
internal fun mapNavPillSlot(position: Float, slotIndices: List<Int>): Float {
    if (slotIndices.isEmpty()) return position
    if (slotIndices.size == 1) return slotIndices[0].toFloat() + position
    val last = slotIndices.lastIndex
    return when {
        position <= 0f -> slotIndices[0].toFloat() + position
        position >= last.toFloat() -> slotIndices[last].toFloat() + (position - last.toFloat())
        else -> {
            val lo = position.toInt().coerceIn(0, last - 1)
            val frac = position - lo.toFloat()
            val start = slotIndices[lo].toFloat()
            val end = slotIndices[lo + 1].toFloat()
            start + (end - start) * frac
        }
    }
}

/**
 * The moving pill. Speed makes it longer and thinner. At either end of the bar it squashes against the edge
 * instead of leaving the bar.
 */
internal fun navPillBounds(
    track: NavTrack,
    bar: Size,
    position: Float,
    velocity: Float,
    vertical: Boolean,
    direction: LayoutDirection,
): Rect {
    val barLength = if (vertical) bar.height else bar.width
    val barDepth = if (vertical) bar.width else bar.height
    val restLength = (if (vertical) track.height else track.width).coerceAtMost(barLength)
    val restDepth = (if (vertical) track.width else track.height).coerceAtMost(barDepth)
    if (restLength <= 0f || restDepth <= 0f) return Rect.Zero
    val stretch = (abs(velocity) * 0.024f).coerceAtMost(0.26f)
    val centre = track.inset + restLength / 2f + position * track.stride
    val half = restLength / 2f * (1f + stretch)
    var start = (centre - half).coerceAtLeast(0f)
    var end = (centre + half).coerceAtMost(barLength)
    val least = restLength * 0.86f
    if (end - start < least) {
        if (centre < barLength / 2f) { start = 0f; end = least } else { start = barLength - least; end = barLength }
    }
    val squash = ((end - start) / restLength - 1f) * 0.42f
    val depth = (restDepth * (1f - squash)).coerceAtMost(barDepth)
    val side = (barDepth - depth) / 2f
    return when {
        vertical -> Rect(side, start, side + depth, end)
        direction == LayoutDirection.Rtl -> Rect(barLength - end, side, barLength - start, side + depth)
        else -> Rect(start, side, end, side + depth)
    }
}
