package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.abs
import kotlinx.coroutines.launch

/** How far the rounded end may lean while the liquid settles. */
private const val MAX_LEAN = 1f

/** Progress never draws outside its own space, however far the liquid swings. */
internal fun liquidTip(fraction: Float, width: Float): Float = fraction.coerceIn(0f, 1f) * width

/** A jump flows. Ordinary playback moves one pixel at a time and needs no animation. */
internal fun liquidFlows(from: Float, to: Float): Boolean = abs(to - from) > 0.012f

/**
 * The mini player's progress as liquid in a pill. Its front edge keeps the pill's own curve, so a finished
 * song fills an even pill that stops before Shuffle. A seek or a new song makes it flow and sway once.
 * Everything is drawn without layout, and nothing runs between ticks.
 */
@Composable
internal fun BoxScope.MiniplayerSeekFill(
    played: State<Float>,
    scrub: State<Float?>,
    modifier: Modifier = Modifier,
    corner: Dp = Dp.Unspecified,
) {
    val motion = LocalDazzitMotion.current
    val lively = motion.enabled && !LocalDeepPerformanceMode.current
    val color = MaterialTheme.colorScheme.primary
    val level = remember { Animatable(scrub.value ?: played.value) }
    val lean = remember { Animatable(0f) }
    LaunchedEffect(lively, motion, played, scrub) {
        val sway = spring<Float>(dampingRatio = 0.32f, stiffness = 130f * motion.clampedSpeed)
        snapshotFlow { (scrub.value ?: played.value) to (scrub.value != null) }.collect { (next, held) ->
            val from = level.value
            when {
                !lively -> {
                    level.snapTo(next)
                    lean.snapTo(0f)
                }
                held -> {
                    // The edge stays under the finger; only its curve trails behind.
                    level.snapTo(next)
                    val kick = (lean.value + (next - from) * 9f).coerceIn(-MAX_LEAN, MAX_LEAN)
                    launch {
                        lean.snapTo(kick)
                        lean.animateTo(0f, sway)
                    }
                }
                level.isRunning && !liquidFlows(level.targetValue, next) -> Unit
                liquidFlows(from, next) -> {
                    launch { level.animateTo(next, motion.smoothSpringSpec()) }
                    launch { lean.animateTo(0f, sway, initialVelocity = if (next > from) 14f else -14f) }
                }
                else -> level.snapTo(next)
            }
        }
    }
    Spacer(
        // Record just the moving fill on a tick or drag, independently of the glass and text.
        modifier.matchParentSize().graphicsLayer().drawWithCache {
            val fill = Path()
            val edge = Path()
            val line = 2.dp.toPx()
            val inset = line / 2f
            val stroke = Stroke(line, cap = StrokeCap.Round)
            val radius = if (corner == Dp.Unspecified) size.height / 2f else corner.toPx().coerceAtMost(size.height / 2f)
            val ink = Brush.verticalGradient(
                0f to color.copy(alpha = 0f),
                0.45f to color.copy(alpha = 0.28f),
                1f to color,
            )
            onDrawBehind {
                val tip = liquidTip(level.value, size.width)
                if (tip <= size.width * 0.002f) return@onDrawBehind
                val lift = lean.value.coerceIn(-MAX_LEAN, MAX_LEAN) * radius * 0.42f
                fill.front(tip, size.height, radius, lift, 0f)
                fill.lineTo(minOf(0f, tip - radius), 0f)
                fill.close()
                edge.front(tip, size.height, radius, lift, inset)
                drawPath(fill, color, alpha = 0.14f)
                drawPath(edge, ink, style = stroke)
            }
        },
    )
}

/** Along the floor, round the front and back to the ceiling. [lift] moves the nose of the curve up or down. */
private fun Path.front(tip: Float, height: Float, radius: Float, lift: Float, inset: Float) {
    rewind()
    val floor = height - inset
    val nose = tip - inset
    val start = tip - radius
    // A circle quarter as a curve.
    val bend = (radius - inset) * 0.5523f
    val middle = height / 2f
    val straight = (middle - radius).coerceAtLeast(0f)
    moveTo(minOf(0f, start), floor)
    lineTo(start, floor)
    cubicTo(start + bend, floor, nose, middle + straight + lift + bend, nose, middle + straight + lift)
    lineTo(nose, middle - straight + lift)
    cubicTo(nose, middle - straight + lift - bend, start + bend, inset, start, inset)
}
