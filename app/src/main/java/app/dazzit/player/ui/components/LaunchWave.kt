package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.dazzit.player.R
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.sin

/**
 * Transparent launch wave overlay that shares exact phase and ribbon geometry with
 * [XmbPspGoWallpaper], dissolving cleanly with an app-logo placeholder emblem (no splash text).
 */
@Composable
internal fun LaunchWave(
    enabled: Boolean,
    waveState: XmbWaveState,
    pageIndex: Float,
) {
    var finished by remember { mutableStateOf(!enabled) }
    if (finished) return
    val motion = LocalDazzitMotion.current
    val clock = remember { Animatable(0f) }

    LaunchedEffect(enabled) {
        if (enabled && motion.enabled) {
            waveState.directionalVelocity = 1.85f
            clock.animateTo(1f, tween(motion.duration(1280).coerceAtLeast(350), easing = FastOutSlowInEasing))
        }
        finished = true
    }
    if (!enabled) return

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val mint = Color(0xFF8FFFF0)
    val sky = Color(0xFF49BFFF)

    val fadeOut = 1f - ramp(clock.value, 0.62f, 1.0f)

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fadeOut }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            }
            .testTag("launch_splash_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = clock.value
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val unit = size.minDimension
            val sweep = ramp(t, 0f, 0.9f)
            val bloom = sin(t * kotlin.math.PI.toFloat()).coerceIn(0f, 1f)
            val focus = Offset(w * (sweep * 1.25f - 0.12f), h * 0.50f)
            val travelRad = waveState.travelPhase + pageIndex * 1.15f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(sky.copy(alpha = 0.24f), mint.copy(alpha = 0.08f), Color.Transparent),
                    center = focus,
                    radius = unit * 0.45f,
                ),
                radius = unit * 0.45f,
                center = focus,
                alpha = bloom,
            )

            val path = Path()
            val specs = listOf(
                Triple(0.44f, 0.095f, 0.85f) to 0.0f,
                Triple(0.51f, 0.078f, 1.05f) to 0.28f,
                Triple(0.58f, 0.060f, 0.72f) to 0.62f,
            )
            specs.forEachIndexed { band, (geom, phaseOffset) ->
                val (centerFrac, ampFrac, freq) = geom
                val brush = Brush.horizontalGradient(
                    when (band) {
                        0 -> listOf(primary, mint, sky)
                        1 -> listOf(sky, primary, secondary)
                        else -> listOf(mint, secondary, primary)
                    },
                )
                for (strand in 0..8) {
                    path.reset()
                    val offsetFrac = (strand - 4) * 0.008f
                    for (i in 0..48) {
                        val u = i / 48f
                        val x = -w * 0.04f + u * (w * 1.08f)
                        val y = sampleXmbRibbonY(
                            u = u,
                            heightPx = h,
                            centerFrac = centerFrac + offsetFrac,
                            ampFrac = ampFrac * (1f + 0.14f * bloom),
                            freq = freq,
                            phaseOffset = phaseOffset + strand * 0.015f,
                            travelRad = travelRad,
                        )
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    val strandAlpha = if (strand == 4) 0.48f else 0.12f
                    drawPath(
                        path = path,
                        brush = brush,
                        alpha = strandAlpha * bloom,
                        style = Stroke(width = (unit * 0.0022f).coerceAtLeast(1.2f), cap = StrokeCap.Round),
                    )
                }
            }
        }

        // App logo placeholder asset (swap img_splash_logo_* once custom emblem is ready)
        Box(
            modifier = Modifier
                .size(104.dp)
                .graphicsLayer {
                    val reveal = ramp(clock.value, 0.06f, 0.40f)
                    val dismiss = 1f - ramp(clock.value, 0.60f, 0.94f)
                    alpha = reveal * dismiss
                    val s = 0.86f + 0.14f * reveal
                    scaleX = s
                    scaleY = s
                }
                .clip(RoundedCornerShape(26.dp))
                .border(
                    width = 1.dp,
                    color = primary.copy(alpha = 0.38f),
                    shape = RoundedCornerShape(26.dp),
                )
                .testTag("launch_splash_logo_placeholder"),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_splash_logo_1797308624502),
                contentDescription = "App logo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun ramp(t: Float, start: Float, end: Float): Float {
    val x = ((t - start) / (end - start)).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}
