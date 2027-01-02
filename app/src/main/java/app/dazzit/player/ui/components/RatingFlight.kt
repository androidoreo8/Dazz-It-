package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val gold = Color(0xFFFFD563)
private val light = Color(0xFFFFF3C2)

internal fun DrawScope.drawRating(
    session: RatingSession,
    flights: List<Animatable<Float, AnimationVector1D>>,
    opacity: Float,
    flourish: Float,
    motion: Boolean,
    deep: Boolean,
) {
    val dim = opacity.coerceIn(0f, 1f)
    drawRect(Color.Black, alpha = dim * 0.68f)
    val strip = session.strip
    val rating = if (session.selecting) session.value else session.fill.value
    val burst = if (motion && !session.selecting && session.value == 5f) flourish.coerceIn(0f, 1f) else 1f
    val pulse = 4f * burst * (1f - burst)
    val ink = if (pulse > 0f) lerp(gold, light, pulse) else gold
    repeat(5) { i ->
        val t = if (motion) flights[i].value else 1f
        if (t <= 0f) return@repeat
        val end = Offset(strip.center(i), session.middle.y)
        val arc = Offset((i - 2) * strip.pitch * 0.23f, -strip.pitch * (1.8f - 0.15f * i))
        fun point(f: Float) = session.origin + (end - session.origin) * f + arc * (4f * f * (1f - f))
        val at = point(t)
        val size = strip.width * (0.32f + 0.68f * t) * (1f + 0.1f * pulse)
        val alpha = if (motion) (t * 5).coerceAtMost(1f) else dim
        if (!deep && t < 1f) {
            val trail = (4f * t * (1f - t)).coerceIn(0f, 1f)
            val tail = if (session.closing) minOf(1f, t + 0.08f) else maxOf(0f, t - 0.08f)
            drawLine(gold, point(tail), at, 3.dp.toPx(), StrokeCap.Round, alpha = trail * 0.45f)
            drawCircle(light, 2.dp.toPx(), point(tail), alpha = trail)
        }
        ratingStar(at, size, starFill(rating, i), ink, light, alpha)
        if (!deep && pulse > 0f) {
            repeat(6) { spark ->
                val angle = PI * (spark + i * 0.3) / 3.0
                val ray = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                val from = at + ray * (size * (0.45f + burst * 0.45f))
                drawLine(light, from, from + ray * (size * 0.17f * pulse),
                    2.dp.toPx(), StrokeCap.Round, alpha = pulse * alpha)
            }
        }
    }
}
