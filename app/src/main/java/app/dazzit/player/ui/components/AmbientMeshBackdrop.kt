package app.dazzit.player.ui.components

import android.net.Uri
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.data.PlayerBackdropStyle
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.rememberArtworkPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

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
    val context = LocalContext.current
    val weakChip = remember(context) { LowEndChipsetProfile.detect(context).disableHeavyBlur }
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
    val animate = motion.enabled && !deepPerf
    val tempoScale = remember(bpm) {
        if (bpm != null && bpm.isFinite() && bpm > 0f) {
            (bpm / 118f).coerceIn(0.65f, 1.55f)
        } else {
            1.0f
        }
    }

    var liveEnergy by remember { mutableFloatStateOf(energyHint?.coerceIn(0f, 1f) ?: 0f) }
    LaunchedEffect(animate, isPlaying, isCider, energyHint) {
        if (!animate || !isPlaying || !isCider) {
            liveEnergy = (energyHint ?: 0f).coerceIn(0f, 1f) * if (isPlaying) 0.45f else 0.1f
            return@LaunchedEffect
        }
        var smoothed = liveEnergy
        while (true) {
            withFrameNanos {
                val rms = LiveAudioTelemetryBus.currentRmsLevel().coerceIn(0f, 1f)
                val target = maxOf(rms * 1.45f, (energyHint ?: 0f) * 0.55f).coerceIn(0f, 1f)
                val alpha = if (target > smoothed) 0.16f else 0.05f
                smoothed += (target - smoothed) * alpha
                liveEnergy = smoothed
            }
        }
    }

    val phaseState = if (animate) {
        val driftTransition = rememberInfiniteTransition(label = "ambientMeshDrift")
        val durationMs = when {
            isCider && isPlaying -> (11000f / tempoScale).toInt().coerceIn(7200, 19000)
            isCider -> 24000
            isPlaying -> 26000
            else -> 40000
        }
        driftTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = durationMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "ambientMeshPhase",
        )
    } else {
        null
    }

    val blurMod = if (!deepPerf && !weakChip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        modifier.blur(if (isCider) 34.dp else 44.dp)
    } else {
        modifier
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
        val phase = phaseState?.value ?: 0.72f
        if (w <= 0f || h <= 0f) return@Canvas
        val maxDim = size.maxDimension

        if (isCider) {
            val energyBoost = 1f + liveEnergy * 0.24f
            val baseAlpha = (if (isPlaying) 0.50f else 0.30f) * (1f + liveEnergy * 0.28f)
                .coerceAtMost(1.25f)

            val lobes = arrayOf(
                Triple(
                    Offset(w * (0.24f + 0.18f * cos(phase)), h * (0.20f + 0.14f * sin(phase * 0.92f))),
                    colorA.copy(alpha = (baseAlpha * 0.96f).coerceAtMost(0.85f)),
                    maxDim * 0.66f * energyBoost,
                ),
                Triple(
                    Offset(w * (0.78f + 0.17f * sin(phase + 1.6f)), h * (0.30f + 0.16f * cos(phase * 1.15f))),
                    colorB.copy(alpha = (baseAlpha * 0.88f).coerceAtMost(0.82f)),
                    maxDim * 0.62f * energyBoost,
                ),
                Triple(
                    Offset(w * (0.46f + 0.20f * cos(phase * 0.78f + 3.0f)), h * (0.64f + 0.15f * sin(phase * 1.05f + 2.2f))),
                    colorC.copy(alpha = (baseAlpha * 0.76f).coerceAtMost(0.75f)),
                    maxDim * 0.58f * energyBoost,
                ),
                Triple(
                    Offset(w * (0.82f + 0.12f * cos(phase * 1.2f + 4.4f)), h * (0.78f + 0.11f * sin(phase * 0.85f + 1.1f))),
                    colorA.copy(alpha = (baseAlpha * 0.70f).coerceAtMost(0.70f)),
                    maxDim * 0.54f * energyBoost,
                ),
                Triple(
                    Offset(w * (0.18f + 0.14f * sin(phase * 0.68f + 5.1f)), h * (0.74f + 0.12f * cos(phase * 0.95f + 3.8f))),
                    colorB.copy(alpha = (baseAlpha * 0.64f).coerceAtMost(0.66f)),
                    maxDim * 0.52f,
                ),
            )
            for ((center, color, radius) in lobes) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to color,
                            0.55f to color.copy(alpha = color.alpha * 0.42f),
                            1.0f to Color.Transparent,
                        ),
                        center = center,
                        radius = radius,
                    ),
                    center = center,
                    radius = radius,
                )
            }
        } else {
            // Diffuse Live Wallpaper: calm, wide, deeply softened radial album bloom
            val orbAlpha = if (isPlaying) 0.46f else 0.30f
            val p1 = Offset(
                x = w * (0.30f + 0.10f * cos(phase)),
                y = h * (0.24f + 0.08f * sin(phase * 0.85f)),
            )
            val r1 = maxDim * 0.82f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to colorA.copy(alpha = orbAlpha),
                        0.50f to colorA.copy(alpha = orbAlpha * 0.45f),
                        1.0f to Color.Transparent,
                    ),
                    center = p1,
                    radius = r1,
                ),
                center = p1,
                radius = r1,
            )

            val p2 = Offset(
                x = w * (0.72f + 0.10f * sin(phase + 2.1f)),
                y = h * (0.50f + 0.09f * cos(phase * 0.9f)),
            )
            val r2 = maxDim * 0.78f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to colorB.copy(alpha = orbAlpha * 0.88f),
                        0.52f to colorB.copy(alpha = orbAlpha * 0.38f),
                        1.0f to Color.Transparent,
                    ),
                    center = p2,
                    radius = r2,
                ),
                center = p2,
                radius = r2,
            )

            val p3 = Offset(
                x = w * (0.45f + 0.09f * cos(phase * 0.7f + 3.4f)),
                y = h * (0.80f + 0.07f * sin(phase + 1.5f)),
            )
            val r3 = maxDim * 0.84f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to lerp(colorC, colorD, 0.35f).copy(alpha = orbAlpha * 0.72f),
                        0.55f to colorD.copy(alpha = orbAlpha * 0.32f),
                        1.0f to Color.Transparent,
                    ),
                    center = p3,
                    radius = r3,
                ),
                center = p3,
                radius = r3,
            )
        }
    }
    VideoWash(modifier.fillMaxSize())
}
