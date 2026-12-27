package app.dazzit.player.ui.hig

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.min

/**
 * Single-cubic continuous corner distances along each adjacent edge from the vertex:
 * [p] is the curve endpoint distance (1.28r unclamped), [c] is the control point distance (0.354r unclamped).
 */
internal data class CornerGeometry(val p: Float, val c: Float)

internal fun continuousCornerGeometry(
    radiusPx: Float,
    width: Float,
    height: Float,
): CornerGeometry {
    if (radiusPx <= 0f || width <= 0f || height <= 0f) return CornerGeometry(0f, 0f)
    val maxP = min(width, height) / 2f
    val rawP = 1.28f * radiusPx
    val clampedP = min(rawP, maxP)
    val effectiveR = clampedP / 1.28f
    return CornerGeometry(p = clampedP, c = 0.354f * effectiveR)
}

/**
 * Apple-style continuous-curvature rounded rectangle (squircle approximation).
 * When [topOnly] is true, the bottom corners remain square (for bottom sheets).
 */
class ContinuousRoundedShape(
    internal val radius: Dp,
    internal val topOnly: Boolean = false,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val w = size.width
        val h = size.height
        val radiusPx = with(density) { radius.toPx() }
        val (p, c) = continuousCornerGeometry(radiusPx, w, h)

        val path = Path().apply {
            // Start after top-left corner along top edge.
            moveTo(p, 0f)
            // Top edge to top-right corner start.
            lineTo(w - p, 0f)
            // Top-right corner.
            cubicTo(w - c, 0f, w, c, w, p)

            if (topOnly) {
                lineTo(w, h)
                lineTo(0f, h)
            } else {
                // Right edge to bottom-right corner start.
                lineTo(w, h - p)
                // Bottom-right corner.
                cubicTo(w, h - c, w - c, h, w - p, h)
                // Bottom edge to bottom-left corner start.
                lineTo(p, h)
                // Bottom-left corner.
                cubicTo(c, h, 0f, h - c, 0f, h - p)
            }

            // Left edge to top-left corner start.
            lineTo(0f, p)
            // Top-left corner.
            cubicTo(0f, c, c, 0f, p, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}
