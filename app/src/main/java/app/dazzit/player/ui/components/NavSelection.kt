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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import app.dazzit.player.ui.theme.LocalDazzitMotion

/** Keep the accent on the icon, with a neutral contrast plate over changing artwork. */
@Composable
internal fun navSelectionColor(visibility: Float = 1f): Color {
    val palette = androidx.compose.material3.MaterialTheme.colorScheme
    val alpha = visibility.coerceIn(0f, 1f)
    if (!dockUnderlapsPage()) return palette.onSurface.copy(alpha = 0.10f * alpha)
    return if (palette.primary.luminance() > 0.36f) Color.Black.copy(alpha = 0.46f * alpha)
    else Color.White.copy(alpha = 0.62f * alpha)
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
        drawRoundRect(color, bounds.topLeft, bounds.size, CornerRadius(bounds.height / 2f))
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
