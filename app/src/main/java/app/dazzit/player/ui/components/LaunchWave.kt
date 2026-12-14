package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.dazzit.player.R
import kotlin.math.sin

/** Startup overlay only. Home loads beneath it and owns the back stack. */
@Composable
internal fun LaunchWave(enabled: Boolean) {
    var finished by remember { mutableStateOf(!enabled) }
    if (finished) return
    val clock = remember { Animatable(0f) }
    LaunchedEffect(enabled) {
        if (enabled) clock.animateTo(1f, tween(1350, easing = LinearEasing))
        finished = true
    }
    if (!enabled) return
    val ink = Color(0xFF041120)
    val mint = Color(0xFF8FFFF0)
    val sky = Color(0xFF49BFFF)
    val violet = Color(0xFF9376FF)
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            alpha = 1f - ramp(clock.value, .72f, 1f)
        }.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent().changes.forEach { it.consume() }
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = clock.value
            val w = size.width
            val h = size.height
            val unit = size.minDimension
            val sweep = ramp(t, 0f, .85f)
            val bloom = sin(t * 3.14159f)
            val focus = Offset(w * (sweep * 1.4f - .2f), h * .56f)
            drawRect(ink)
            drawRect(Brush.radialGradient(listOf(Color(0xFF145879), ink), focus, w * .95f), alpha = bloom)
            val path = Path()
            for (band in 0..2) {
                val brush = Brush.horizontalGradient(
                    when (band) {
                        0 -> listOf(violet, sky, mint)
                        1 -> listOf(sky, mint, sky)
                        else -> listOf(mint, sky, violet)
                    },
                )
                for (strand in 0..13) {
                    path.reset()
                    val v = strand / 13f
                    for (i in 0..80) {
                        val u = i / 80f
                        val phase = u * 5.4f - t * 3.8f + band * 1.7f
                        val wave = sin(phase + v * .65f) * .09f +
                            sin(phase * 1.55f - v * .8f) * .035f
                        val y = h * .5f + unit * (.12f + wave * bloom + .032f * (v - .5f))
                        if (i == 0) path.moveTo(0f, y) else path.lineTo(w * u, y)
                    }
                    val light = if (strand == 0) .72f else .115f
                    drawPath(path, brush, alpha = light * bloom, style = Stroke(unit * .002f))
                }
            }
            drawCircle(Brush.radialGradient(listOf(mint, Color.Transparent), focus, unit * .24f),
                radius = unit * .24f, center = focus, alpha = .32f * bloom)
        }
        Text(
            stringResource(R.string.app_name),
            color = Color.White,
            fontSize = 32.sp,
            fontWeight = FontWeight.Light,
            letterSpacing = 6.sp,
            modifier = Modifier.graphicsLayer {
                val reveal = ramp(clock.value, .1f, .48f)
                alpha = reveal
                scaleX = .94f + .06f * reveal
                scaleY = scaleX
                translationY = -size.height * .35f * reveal
            },
        )
    }
}

private fun ramp(t: Float, start: Float, end: Float): Float {
    val x = ((t - start) / (end - start)).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}
