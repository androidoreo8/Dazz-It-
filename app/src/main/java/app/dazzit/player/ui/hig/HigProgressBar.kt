package app.dazzit.player.ui.hig

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Semantic tone rules for both [HigProgressBar] and [HigProgressArc], shared across
 * every AppUiShell (`Daxx` and `Obby`):
 * - [Accent]: routine tasks (updates, downloads, scans, playback progress)
 * - [Success]: verified, complete, bit-perfect, or healthy state (`#30D158`)
 * - [Warning]: caution, resampled, moderate buffer/score (`#FF9F0A`)
 * - [Critical]: underrun, clipping, error, or critically low state (`#FF453A`)
 */
enum class HigProgressTone {
    Accent,
    Success,
    Warning,
    Critical,
}

@Composable
fun HigProgressTone.resolveColor(): Color = when (this) {
    HigProgressTone.Accent -> MaterialTheme.colorScheme.primary
    HigProgressTone.Success -> Color(0xFF30D158)
    HigProgressTone.Warning -> Color(0xFFFF9F0A)
    HigProgressTone.Critical -> Color(0xFFFF453A)
}

/**
 * Apple-style capsule linear progress bar with smooth damped spring fill.
 * Ideal for downloads, file scans, backups, and software updates.
 */
@Composable
fun HigProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    tone: HigProgressTone = HigProgressTone.Accent,
    trackColor: Color = rememberHigColors().fill,
    fillColor: Color = tone.resolveColor(),
) {
    val clamped = progress.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = clamped,
        animationSpec = higSmoothSpring(),
        label = "higProgressBar",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor, CircleShape),
    ) {
        if (animated > 0.002f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(fillColor, CircleShape),
            )
        }
    }
}

/**
 * Apple-style semicircle gauge arc for instantaneous meters (VU, buffer health, scores).
 */
@Composable
fun HigProgressArc(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    strokeWidth: Dp = 5.dp,
    tone: HigProgressTone = HigProgressTone.Accent,
    trackColor: Color = rememberHigColors().fill,
    fillColor: Color = tone.resolveColor(),
) {
    val clamped = progress.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = clamped,
        animationSpec = higSmoothSpring(),
        label = "higProgressArc",
    )
    Canvas(modifier = modifier.size(size)) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx * 0.5f
        val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
        val topLeft = Offset(inset, inset)
        val style = Stroke(width = strokePx, cap = StrokeCap.Round)
        drawArc(
            color = trackColor,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = style,
        )
        if (animated > 0.002f) {
            drawArc(
                color = fillColor,
                startAngle = 180f,
                sweepAngle = 180f * animated,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = style,
            )
        }
    }
}
