package app.dazzit.player.ui.hig

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion

/**
 * Normalized stroke control points for the SF-style checkmark.
 */
internal val HigCheckmarkPoints: List<Pair<Float, Float>> = listOf(
    0.16f to 0.54f,
    0.40f to 0.76f,
    0.84f to 0.26f,
)

/**
 * Crisp SF-style animated checkmark drawn with [PathMeasure.getSegment].
 */
@Composable
fun HigCheckmark(
    visible: Boolean,
    modifier: Modifier = Modifier,
    color: Color = rememberHigColors().accent,
    size: Dp = 14.dp,
) {
    val motion = LocalDazzitMotion.current
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = if (!motion.enabled) {
            snap()
        } else {
            tween(durationMillis = motion.duration(260), easing = HigEase)
        },
        label = "higCheckmarkProgress",
    )

    val fullPath = remember { Path() }
    val segmentPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    Canvas(modifier = modifier.size(size)) {
        if (progress <= 0f) return@Canvas
        val w = this.size.width
        val h = this.size.height

        fullPath.reset()
        val p0 = HigCheckmarkPoints[0]
        val p1 = HigCheckmarkPoints[1]
        val p2 = HigCheckmarkPoints[2]
        fullPath.moveTo(p0.first * w, p0.second * h)
        fullPath.lineTo(p1.first * w, p1.second * h)
        fullPath.lineTo(p2.first * w, p2.second * h)

        segmentPath.reset()
        pathMeasure.setPath(fullPath, false)
        pathMeasure.getSegment(0f, pathMeasure.length * progress, segmentPath, true)

        drawPath(
            path = segmentPath,
            color = color,
            style = Stroke(
                width = w * 0.15f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}
