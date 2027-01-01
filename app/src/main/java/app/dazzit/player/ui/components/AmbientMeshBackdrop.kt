package app.dazzit.player.ui.components

import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.data.PlayerBackdropStyle
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.rememberArtworkPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

// Cache the radial shader at unit radius. Drift and audio only change the canvas transform and alpha.
private fun meshBrush(color: Color, stop: Float = 0.55f, middle: Color = color.copy(alpha = 0.42f)) =
    Brush.radialGradient(
        0f to color.copy(alpha = 1f), stop to middle, 1f to Color.Transparent,
        center = Offset.Zero, radius = 1f,
    )

private fun DrawScope.lobe(brush: Brush, center: Offset, radius: Float, opacity: Float) {
    val canvas = drawContext.canvas
    canvas.save()
    canvas.translate(center.x, center.y)
    canvas.scale(radius, radius)
    drawCircle(brush, radius = 1f, center = Offset.Zero, alpha = opacity)
    canvas.restore()
}

/**
 * Shared living artwork backdrop supporting:
 * - **Cider**: multi-lobe swirling fluid mesh reacting subtly to live audio energy.
 * - **Diffuse**: calm, deeply softened radial album-art bloom with gentle slow drift.
 *
 * Gracefully degrades to a static multi-stop gradient when motion is disabled
 * (Performance mode / Reduce Motion) and avoids Modifier.blur below API 31.
 */
@Composable
fun AmbientAlbumMeshBackdrop(
    trackUri: Uri?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    backdropStyle: PlayerBackdropStyle = PlayerBackdropStyle.CIDER,
    coverUrl: String? = null,
    fallbackKey: String? = null,
    bpm: Float? = null,
    energyHint: Float? = null,
) {
    val motion = LocalDazzitMotion.current
    val weakChip = rememberWeakChip()
    val covered = LocalPlayerCovers.current
    val deepPerf = LocalDeepPerformanceMode.current
    val surfaceColor = MaterialTheme.colorScheme.surface
    val palette = rememberArtworkPalette(
        artworkUri = trackUri,
        coverUrl = coverUrl,
        fallbackKey = fallbackKey ?: trackUri?.toString(),
    )

    val colorA by animateColorAsState(
        targetValue = palette.dominant,
        animationSpec = motion.smoothSpringSpec(),
        label = "meshColorA",
    )
    val colorB by animateColorAsState(
        targetValue = palette.secondary,
        animationSpec = motion.smoothSpringSpec(),
        label = "meshColorB",
    )
    val colorC by animateColorAsState(
        targetValue = palette.vibrant,
        animationSpec = motion.smoothSpringSpec(),
        label = "meshColorC",
    )
    val colorD by animateColorAsState(
        targetValue = lerp(palette.deepAmbient, surfaceColor, 0.25f),
        animationSpec = motion.smoothSpringSpec(),
        label = "meshColorD",
    )

    val isCider = backdropStyle == PlayerBackdropStyle.CIDER
    val animate = motion.enabled && !deepPerf && !weakChip && !systemMotionOff()
    val tempoScale = remember(bpm) {
        if (bpm != null && bpm.isFinite() && bpm > 0f) {
            (bpm / 118f).coerceIn(0.65f, 1.55f)
        } else {
            1.0f
        }
    }

    var liveEnergy by remember { mutableFloatStateOf(energyHint?.coerceIn(0f, 1f) ?: 0f) }
    var driftPhase by remember { mutableFloatStateOf(0f) }
    val turnMs = when {
        isCider && isPlaying -> (11000f / tempoScale).toInt().coerceIn(7200, 19000)
        isCider -> 24000
        isPlaying -> 26000
        else -> 40000
    }
    // One clock for drift and energy.
    LaunchedEffect(animate, isPlaying, isCider, energyHint, turnMs, weakChip) {
        val followsMusic = animate && isPlaying && isCider
        if (!followsMusic) {
            liveEnergy = (energyHint ?: 0f).coerceIn(0f, 1f) * if (isPlaying) 0.45f else 0.1f
        }
        if (!animate) return@LaunchedEffect
        val fullTurn = (2.0 * PI).toFloat()
        runAmbientFrames(relaxed = { !isPlaying }, hidden = covered, homeOnly = false) { seconds ->
            // The colours move at 0.68 to 1.2 of this phase, and only meet their start again after 100 turns.
            driftPhase = (driftPhase + fullTurn * seconds * 1000f / turnMs) % (fullTurn * 100f)
            if (followsMusic) {
                val rms = LiveAudioTelemetryBus.currentRmsLevel().coerceIn(0f, 1f)
                val target = maxOf(rms * 1.45f, (energyHint ?: 0f) * 0.55f).coerceIn(0f, 1f)
                val perFrame = if (target > liveEnergy) 0.16f else 0.05f
                liveEnergy += (target - liveEnergy) * (1f - (1f - perFrame).pow(seconds * 60f))
            }
        }
    }

    val blurMod = if (!deepPerf && !weakChip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        modifier.blur(if (isCider) 34.dp else 44.dp)
    } else {
        modifier
    }

    val first = remember(colorA, isCider) {
        if (isCider) meshBrush(colorA) else meshBrush(colorA, 0.5f, colorA.copy(alpha = 0.45f))
    }
    val second = remember(colorB, isCider) {
        if (isCider) meshBrush(colorB) else meshBrush(colorB, 0.52f, colorB.copy(alpha = 0.38f / 0.88f))
    }
    val third = remember(colorC, colorD, isCider) {
        if (isCider) meshBrush(colorC)
        else meshBrush(lerp(colorC, colorD, 0.35f), middle = colorD.copy(alpha = 0.32f / 0.72f))
    }
    Canvas(
        modifier = blurMod
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(colorD, lerp(colorD, colorB, 0.20f)),
                ),
            ),
    ) {
        val w = size.width
        val h = size.height
        val phase = if (animate) driftPhase else 0.72f
        if (w <= 0f || h <= 0f) return@Canvas
        val maxDim = size.maxDimension

        if (isCider) {
            val energyBoost = 1f + liveEnergy * 0.24f
            val baseAlpha = (if (isPlaying) 0.50f else 0.30f) * (1f + liveEnergy * 0.28f)
                .coerceAtMost(1.25f)

            lobe(first,
                Offset(w * (0.24f + 0.18f * cos(phase)), h * (0.20f + 0.14f * sin(phase * 0.92f))),
                maxDim * 0.66f * energyBoost, (baseAlpha * 0.96f).coerceAtMost(0.85f),
            )
            lobe(second,
                Offset(w * (0.78f + 0.17f * sin(phase + 1.6f)), h * (0.30f + 0.16f * cos(phase * 1.15f))),
                maxDim * 0.62f * energyBoost, (baseAlpha * 0.88f).coerceAtMost(0.82f),
            )
            lobe(third,
                Offset(w * (0.46f + 0.20f * cos(phase * 0.78f + 3.0f)), h * (0.64f + 0.15f * sin(phase * 1.05f + 2.2f))),
                maxDim * 0.58f * energyBoost, (baseAlpha * 0.76f).coerceAtMost(0.75f),
            )
            lobe(first,
                Offset(w * (0.82f + 0.12f * cos(phase * 1.2f + 4.4f)), h * (0.78f + 0.11f * sin(phase * 0.85f + 1.1f))),
                maxDim * 0.54f * energyBoost, (baseAlpha * 0.70f).coerceAtMost(0.70f),
            )
            lobe(second,
                Offset(w * (0.18f + 0.14f * sin(phase * 0.68f + 5.1f)), h * (0.74f + 0.12f * cos(phase * 0.95f + 3.8f))),
                maxDim * 0.52f, (baseAlpha * 0.64f).coerceAtMost(0.66f),
            )
        } else {
            // Diffuse Live Wallpaper: calm, wide, deeply softened radial album bloom
            val orbAlpha = if (isPlaying) 0.46f else 0.30f
            val p1 = Offset(
                x = w * (0.30f + 0.10f * cos(phase)),
                y = h * (0.24f + 0.08f * sin(phase * 0.85f)),
            )
            val r1 = maxDim * 0.82f
            lobe(first, p1, r1, orbAlpha)

            val p2 = Offset(
                x = w * (0.72f + 0.10f * sin(phase + 2.1f)),
                y = h * (0.50f + 0.09f * cos(phase * 0.9f)),
            )
            val r2 = maxDim * 0.78f
            lobe(second, p2, r2, orbAlpha * 0.88f)

            val p3 = Offset(
                x = w * (0.45f + 0.09f * cos(phase * 0.7f + 3.4f)),
                y = h * (0.80f + 0.07f * sin(phase + 1.5f)),
            )
            val r3 = maxDim * 0.84f
            lobe(third, p3, r3, orbAlpha * 0.72f)
        }
    }
    VideoWash(modifier.fillMaxSize())
}
