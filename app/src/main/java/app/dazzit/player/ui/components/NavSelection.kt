package app.dazzit.player.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.LayoutDirection
import app.dazzit.player.ui.theme.LocalDazzitMotion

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

/** Two followers stretch the capsule on travel and swap sides naturally on reversal. */
@Composable
internal fun Modifier.navSelection(
    index: Int,
    step: Dp,
    width: Dp,
    height: Dp,
    color: Color,
    inset: Dp = (step - width) / 2f,
): Modifier {
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val spec = if (animate) motion else motion.copy(enabled = false)
    val fast by animateFloatAsState(index.toFloat(), spec.springSpec(0.90f, 620f), label = "navLead")
    val slow by animateFloatAsState(index.toFloat(), spec.smoothSpringSpec(), label = "navTrail")
    // Read both springs only in draw. Neither the row nor its children need remeasurement.
    return drawBehind {
        val bounds = navSelectionBounds(
            size, step.toPx(), width.toPx(), height.toPx(), inset.toPx(),
            if (animate) fast else index.toFloat(),
            if (animate) slow else index.toFloat(),
            layoutDirection,
        )
        drawDroplet(bounds, bounds.height / 2f, (color.alpha / 0.14f).coerceIn(0f, 1f))
    }
}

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
