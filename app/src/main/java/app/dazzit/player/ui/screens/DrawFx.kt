package app.dazzit.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.components.runVisualizerFrames
import app.dazzit.player.ui.components.visualizerVisible
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Fixed scatter shared by every effect, so a frame never allocates and a replay looks the same. */
private object Scatter {
    const val SIZE = 96
    private val random = Random(7)
    val phase = FloatArray(SIZE) { random.nextFloat() }
    val speed = FloatArray(SIZE) { .55f + .45f * random.nextFloat() }
    val dx = FloatArray(SIZE) { cos(it * 2.39996f) }
    val dy = FloatArray(SIZE) { sin(it * 2.39996f) }
}

/** A landing that overshoots once and settles. 1 at rest. */
internal fun slamScale(sinceHit: Float, strength: Float): Float {
    val t = (sinceHit / 1000f).coerceAtLeast(0f)
    return 1f + strength * exp(-9f * t) * cos(17f * t)
}

/** Sideways kick in pixels after the cover lands. It dies out within half a second. */
internal fun kick(sinceHit: Float, strength: Float): Float {
    if (sinceHit <= 0f) return 0f
    val t = sinceHit / 1000f
    return strength * exp(-9f * t) * sin(70f * t)
}

/** Light behind the record: a halo, slow beams and dust being pulled in until the cover lands. */
@Composable
internal fun DrawAura(color: Color, level: Int, hit: Float, chime: Float, full: Boolean, time: () -> Float) {
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val reach = size.maxDimension * .72f
        val middle = size.center
        val halo = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), middle, size.minDimension * .78f)
        val beam = Brush.radialGradient(
            0f to color.copy(alpha = 0f), .2f to color, 1f to color.copy(alpha = 0f), center = middle, radius = reach)
        fun fan(count: Int, width: Float) = Path().apply {
            repeat(count) { i ->
                val angle = (2 * PI * i / count).toFloat() + Scatter.phase[i] * .3f
                val half = width * (.5f + Scatter.speed[i])
                moveTo(middle.x, middle.y)
                lineTo(middle.x + cos(angle - half) * reach, middle.y + sin(angle - half) * reach)
                lineTo(middle.x + cos(angle + half) * reach, middle.y + sin(angle + half) * reach)
                close()
            }
        }
        val wide = fan(7 + level, .085f)
        val thin = fan(11 + 2 * level, .03f)
        val bright = lerp(color, Color.White, .45f)
        onDrawBehind {
            val ms = time()
            val start = if (full) 840f else 0f
            val charge = ms.range(start, hit).ease()
            if (charge == 0f) return@onDrawBehind
            val after = ms.range(hit, hit + 900f)
            drawCircle(halo, size.minDimension * .78f, middle, alpha = (.28f + .5f * charge) * (1f - .6f * after))
            val beams = (.2f + .14f * level) * charge * (1f - .45f * after)
            rotate(ms * .011f + 70f * charge * charge) { drawPath(wide, beam, alpha = beams) }
            if (level > 0) rotate(-ms * .017f) { drawPath(thin, beam, alpha = beams) }
            if (full) ring(color, ms.range(chime, chime + 620f), reach, 9.dp.toPx())
            if (ms >= hit) return@onDrawBehind
            val seconds = ms / 1000f
            val pull = .34f * seconds + .16f * seconds * seconds
            repeat(20 + 16 * level) { i ->
                val p = (Scatter.phase[i] + pull * Scatter.speed[i]) % 1f
                val far = size.minDimension * .2f + reach * (1f - p).pow(1.5f)
                val at = middle + Offset(Scatter.dx[i], Scatter.dy[i]) * far
                val tail = Offset(Scatter.dx[i], Scatter.dy[i]) * (size.minDimension * .05f * p * charge)
                drawLine(if (i % 3 == 0) bright else color, at, at + tail, (1.2f + 1.6f * p).dp.toPx(),
                    StrokeCap.Round, alpha = charge * sin(PI.toFloat() * p))
            }
        }
    })
}

private fun DrawScope.ring(color: Color, p: Float, reach: Float, width: Float) {
    if (p <= 0f || p >= 1f) return
    val grow = 1f - (1f - p) * (1f - p)
    drawCircle(color, size.minDimension * .18f + reach * grow, alpha = (1f - p) * .85f,
        style = Stroke((width * (1f - p)).coerceAtLeast(1f)))
}

/** Flash, shock rings and sparks in front of the cover at the moment it lands. */
@Composable
internal fun DrawBurst(color: Color, level: Int, hit: Float, full: Boolean, time: () -> Float) {
    val bright = lerp(color, Color.White, .6f)
    Canvas(Modifier.fillMaxSize()) {
        val since = time() - hit
        if (since < 0f) return@Canvas
        val reach = size.maxDimension * .62f
        // Wider than the padded page, so the flash has no edges.
        val corner = Offset(-size.width, -size.height)
        drawRect(Color.White, corner, size * 3f, alpha = (if (full) .5f + .12f * level else .16f) * (1f - since.range(0f, 90f)))
        drawRect(color, corner, size * 3f, alpha = (if (full) .42f else .2f) * (1f - since.range(30f, 420f)))
        repeat(1 + level) { i -> ring(if (i % 2 == 0) color else bright, since.range(i * 85f, i * 85f + 680f), reach, 7.dp.toPx()) }
        val t = since / 1000f
        val life = (t / (.75f + .28f * level)).coerceAtMost(1f)
        if (life < 1f) repeat(if (full) 18 + 24 * level else 8 + 12 * level) { i ->
            val push = reach * Scatter.speed[i]
            val far = push * (1f - exp(-3.4f * t))
            val fall = size.minDimension * .5f * t * t
            val at = center + Offset(Scatter.dx[i] * far, Scatter.dy[i] * far + fall)
            val streak = Offset(Scatter.dx[i], Scatter.dy[i]) * (push * .07f * (1f - life))
            drawLine(when (i % 4) { 0 -> Color.White; 1 -> bright; else -> color }, at, at + streak,
                (1.4f + 2.2f * Scatter.phase[i]).dp.toPx(), StrokeCap.Round, alpha = (1f - life) * (1f - .4f * life))
        }
        if (level > 1) repeat(4 + level * 2) { i ->
            val p = since.range(120f + i * 90f, 560f + i * 90f)
            if (p > 0f && p < 1f) glint(center + Offset(Scatter.dx[i + 9], Scatter.dy[i + 9]) *
                (size.minDimension * (.24f + .24f * Scatter.phase[i])), sin(PI.toFloat() * p) * 15.dp.toPx(), bright)
        }
    }
}

private fun DrawScope.glint(at: Offset, arm: Float, color: Color) {
    val width = (arm * .13f).coerceAtLeast(1f)
    drawLine(color, at - Offset(arm, 0f), at + Offset(arm, 0f), width, StrokeCap.Round)
    drawLine(color, at - Offset(0f, arm * 1.35f), at + Offset(0f, arm * 1.35f), width, StrokeCap.Round)
}

/** One band of light crossing a cover, like foil being tilted. Nothing is drawn outside 0..1. */
internal fun Modifier.foil(strength: Float, corner: Dp = 0.dp, progress: () -> Float): Modifier = drawWithContent {
    drawContent()
    val p = progress()
    if (strength <= 0f || p <= 0f || p >= 1f) return@drawWithContent
    val x = size.width * (-.7f + 2.1f * p)
    drawRoundRect(Brush.linearGradient(
        0f to Color.Transparent, .42f to Color.White.copy(alpha = strength * .45f), .5f to Color.White.copy(alpha = strength),
        .58f to Color.White.copy(alpha = strength * .45f), 1f to Color.Transparent,
        start = Offset(x, 0f), end = Offset(x + size.width * .55f, size.height * .3f)),
        cornerRadius = CornerRadius(corner.toPx()))
}

/** The record lights up as it is pulled. The rim fills once per full pull. */
@Composable
internal fun DrawCharge(color: Color, modifier: Modifier, pull: () -> Float) {
    Spacer(modifier.drawWithCache {
        val halo = Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), size.center, size.minDimension)
        val rim = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
        val inset = -7.dp.toPx()
        onDrawBehind {
            val p = pull()
            if (p <= .01f) return@onDrawBehind
            // Follows the record: it rests .09 below the middle once armed and travels .46 of its width.
            translate(top = size.height * (.09f + .46f * p)) {
                drawCircle(halo, size.minDimension, alpha = (p * .55f).coerceAtMost(.6f))
                drawArc(color, -90f, 360f * p.coerceAtMost(1f), false, Offset(inset, inset),
                    Size(size.width - 2 * inset, size.height - 2 * inset), style = rim)
            }
        }
    })
}

/** Embers that stay around a rare song. */
@Composable
internal fun DrawEmbers(color: Color, level: Int, modifier: Modifier) {
    if (!visualizerVisible()) return
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var start = 0L
        runVisualizerFrames { now ->
            if (start == 0L) start = now
            seconds = (now - start) / 1e9f
        }
    }
    val bright = lerp(color, Color.White, .4f)
    Canvas(modifier) {
        val fade = (seconds / .8f).coerceAtMost(1f)
        repeat(8 + 9 * level) { i ->
            val p = (Scatter.phase[i] + seconds * .085f * Scatter.speed[i]) % 1f
            val sway = sin(seconds * .9f * Scatter.speed[i] + i) * size.width * .018f
            val at = Offset(size.width * ((i * .61803f) % 1f) + sway, size.height * (1.02f - 1.04f * p))
            drawCircle(if (i % 3 == 0) bright else color, (1f + 1.7f * Scatter.speed[i]).dp.toPx(), at,
                alpha = fade * sin(PI.toFloat() * p) * (.4f + .35f * sin(seconds * 2.1f + i * 1.7f)))
        }
    }
}
