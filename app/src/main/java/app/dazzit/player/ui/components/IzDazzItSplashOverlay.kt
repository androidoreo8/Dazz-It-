package app.dazzit.player.ui.components

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.R
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private data class WarpStreak(
    val angleRad: Float,
    val baseRadiusFrac: Float,
    val speedMult: Float,
    val widthPx: Float,
    val tint: Color,
)

/**
 * Full-screen transition launched from the exact coordinates of the long-pressed top-left Dazz It! logo:
 * 1) Concentric power ripples burst outward from [originPx].
 * 2) Star-streaks accelerate radially into hyperspeed warp.
 * 3) Crisp flash reveal invokes [onFinished] so the "Iz Dazz It?" game settles seamlessly into place.
 */
@Composable
fun IzDazzItSplashOverlay(
    originPx: Offset,
    onRevealGame: () -> Unit,
    onFinished: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }

    val streakCount = if (deepPerf) 36 else 92
    val streaks = remember(streakCount) {
        val rng = Random(4207)
        val palette = listOf(
            Color(0xFF7BE8FF),
            Color(0xFFFFFFFF),
            Color(0xFFA7B4FF),
            Color(0xFF4CD6E8),
            Color(0xFFFFD166),
        )
        List(streakCount) { i ->
            val spread = (i.toFloat() / streakCount.toFloat()) * (2f * PI.toFloat())
            val jitter = (rng.nextFloat() - 0.5f) * 0.14f
            WarpStreak(
                angleRad = spread + jitter,
                baseRadiusFrac = 0.04f + rng.nextFloat() * 0.28f,
                speedMult = 0.65f + rng.nextFloat() * 1.1f,
                widthPx = 1.5f + rng.nextFloat() * 3.4f,
                tint = palette[rng.nextInt(palette.size)],
            )
        }
    }

    LaunchedEffect(Unit) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!motion.enabled) {
            onRevealGame()
            onFinished()
            return@LaunchedEffect
        }
        // Synthesize deep cinematic "VRRRRRM" sub-engine + dark warp roar + heavy drop off the main thread.
        launch(Dispatchers.Default) { playHyperspeedWarpSfx(durationMs = 1650) }
        var revealed = false
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 1650, easing = LinearEasing),
        ) {
            if (!revealed && value >= 0.72f) {
                revealed = true
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onRevealGame()
            }
        }
        if (!revealed) onRevealGame()
        onFinished()
    }

    val p = progress.value
    val logoHalfPx = with(density) { 24.dp.toPx() }
    val bgAlpha = when {
        p < 0.15f -> (p / 0.15f).coerceIn(0f, 1f) * 0.94f
        p < 0.74f -> 0.94f
        else -> (1f - (p - 0.74f) / 0.26f).coerceIn(0f, 1f) * 0.94f
    }
    val flashAlpha = when {
        p < 0.60f -> 0f
        p < 0.76f -> ((p - 0.60f) / 0.16f).pow(1.6f) * 0.85f
        else -> (1f - (p - 0.76f) / 0.24f).coerceIn(0f, 1f) * 0.85f
    }
    val logoScale = when {
        p < 0.28f -> 1f + (p / 0.28f) * 0.35f
        p < 0.70f -> 1.35f + ((p - 0.28f) / 0.42f).pow(2f) * 3.8f
        else -> 5.15f
    }
    val logoAlpha = when {
        p < 0.56f -> 1f
        p < 0.72f -> (1f - (p - 0.56f) / 0.16f).coerceIn(0f, 1f)
        else -> 0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(999f)
            .background(Color(0xFF040712).copy(alpha = bgAlpha)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val origin = if (originPx == Offset.Unspecified || (originPx.x <= 0f && originPx.y <= 0f)) {
                Offset(size.width * 0.14f, size.height * 0.08f)
            } else {
                originPx
            }
            val maxDist = hypot(
                maxOf(origin.x, size.width - origin.x),
                maxOf(origin.y, size.height - origin.y),
            ) * 1.15f

            // Phase 1: Power ripples bursting outward from the long-pressed logo
            val ringCount = if (deepPerf) 3 else 5
            for (r in 0 until ringCount) {
                val startT = r * 0.08f
                val localT = ((p - startT) / 0.46f).coerceIn(0f, 1f)
                if (localT > 0f && localT < 1f) {
                    val eased = 1f - (1f - localT).pow(2.4f)
                    val radius = eased * maxDist * 0.92f
                    val alpha = (1f - localT).pow(1.4f) * (0.9f - r * 0.1f).coerceAtLeast(0.35f)
                    val ringColor = when (r % 3) {
                        0 -> Color(0xFF66E4FF)
                        1 -> Color(0xFFA7B4FF)
                        else -> Color(0xFFFFD166)
                    }
                    drawCircle(
                        color = ringColor.copy(alpha = alpha),
                        radius = radius,
                        center = origin,
                        style = Stroke(width = (10f - r * 1.4f).coerceAtLeast(2.5f) * (1f - localT * 0.55f)),
                    )
                }
            }

            // Phase 2: Radial hyperspeed warp streaks
            val warpT = ((p - 0.16f) / 0.68f).coerceIn(0f, 1f)
            if (warpT > 0f) {
                val accel = warpT.pow(2.15f)
                val fadeOut = if (p > 0.72f) (1f - (p - 0.72f) / 0.24f).coerceIn(0f, 1f) else 1f
                val baseGlow = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF66E4FF).copy(alpha = 0.42f * accel * fadeOut),
                        Color(0xFF1D4ED8).copy(alpha = 0.16f * accel * fadeOut),
                        Color.Transparent,
                    ),
                    center = origin,
                    radius = (maxDist * 0.55f).coerceAtLeast(120f),
                )
                drawCircle(brush = baseGlow, radius = maxDist * 0.55f, center = origin)

                for (s in streaks) {
                    val cosA = cos(s.angleRad)
                    val sinA = sin(s.angleRad)
                    val head = (s.baseRadiusFrac * 0.25f + accel * 1.35f * s.speedMult) * maxDist
                    val trailLen = (0.04f + accel * 0.46f * s.speedMult) * maxDist
                    val tail = (head - trailLen).coerceAtLeast(12f)
                    val alpha = (warpT * 2.2f).coerceIn(0f, 1f) * fadeOut * 0.92f
                    drawLine(
                        color = s.tint.copy(alpha = alpha),
                        start = Offset(origin.x + cosA * tail, origin.y + sinA * tail),
                        end = Offset(origin.x + cosA * head, origin.y + sinA * head),
                        strokeWidth = s.widthPx * (0.8f + accel * 1.4f),
                        cap = StrokeCap.Round,
                    )
                }
            }

            // Phase 3: Hyperspeed exit flash
            if (flashAlpha > 0.005f) {
                drawRect(color = Color(0xFFE6FAFF).copy(alpha = flashAlpha))
            }
        }

        // Expanding origin logo emblem charging straight into the jump
        if (logoAlpha > 0.01f) {
            Image(
                painter = painterResource(id = R.drawable.ic_home_mode_logo),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (originPx.x - logoHalfPx).roundToInt(),
                            (originPx.y - logoHalfPx).roundToInt(),
                        )
                    }
                    .size(48.dp)
                    .graphicsLayer {
                        scaleX = logoScale
                        scaleY = logoScale
                        alpha = logoAlpha
                    }
                    .clip(RoundedCornerShape(12.dp)),
            )
        }
    }
}

/**
 * Clean-room cinematic SFX for the "Iz Dazz It?" long-press splash ("VRRRRRM" dimensional jump):
 * - Massive low-passed detuned sub-bass drone (28–56 Hz) with slow beating growl
 * - Dark pressurized low-mid warp roar (40–230 Hz max, no squealy arcade sweep)
 * - Heavy cinematic sub-drop arrival (82–26 Hz) with warm tanh() saturation
 */
private suspend fun playHyperspeedWarpSfx(durationMs: Int) = withContext(Dispatchers.Default) {
    val sampleRate = 44100
    val totalSamples = (sampleRate * (durationMs / 1000.0)).toInt().coerceAtLeast(1)
    val pcm = ShortArray(totalSamples)
    val rng = Random(90210)
    var subPhase = 0.0
    var dronePhaseA = 0.0
    var dronePhaseB = 0.0
    var roarPhase = 0.0
    var dropPhase = 0.0
    var noiseLp1 = 0.0
    var noiseLp2 = 0.0
    var masterLp = 0.0

    for (i in 0 until totalSamples) {
        val t = i.toFloat() / totalSamples.toFloat()
        val fadeIn = (t / 0.08f).coerceIn(0f, 1f)
        val fadeOut = ((1f - t) / 0.16f).coerceIn(0f, 1f)

        // Deep chest-shaking sub-bass + slowly beating "VRRRRRM" engine drone
        val subFreq = 28.0 + t * 14.0
        val droneFreqA = 41.2 + t * 16.0
        val droneFreqB = 42.1 + t * 16.4
        subPhase += 2.0 * PI * subFreq / sampleRate
        dronePhaseA += 2.0 * PI * droneFreqA / sampleRate
        dronePhaseB += 2.0 * PI * droneFreqB / sampleRate
        val droneEnv = when {
            t < 0.30f -> (t / 0.30f).pow(0.6f)
            t < 0.80f -> 1f
            else -> (1f - (t - 0.80f) / 0.20f).coerceIn(0f, 1f)
        }
        val growl = (
            kotlin.math.tanh((sin(dronePhaseA) + sin(dronePhaseB)) * 1.65) * 0.52 +
                sin(subPhase) * 0.68 +
                sin(dronePhaseA * 2.0) * 0.16
            ) * droneEnv * 0.84

        // Dark pressurized low-mid warp roar (capped low — no poppy/high pitch!)
        val warpT = ((t - 0.18f) / 0.64f).coerceIn(0f, 1f)
        val roarFreq = 38.0 + warpT.toDouble().pow(1.9) * 195.0
        roarPhase += 2.0 * PI * roarFreq / sampleRate
        val warpEnv = if (t in 0.14f..0.86f) sin(((t - 0.14f) / 0.72f) * PI.toFloat()).pow(0.75f) else 0f
        val white = rng.nextDouble() * 2.0 - 1.0
        // 2-pole low-pass filtered dark wind/pressure rumble
        val lpCoeff = 0.018 + warpT * 0.055
        noiseLp1 += lpCoeff * (white - noiseLp1)
        noiseLp2 += lpCoeff * (noiseLp1 - noiseLp2)
        val roar = (sin(roarPhase) * 0.42 + noiseLp2 * 1.85) * warpEnv * 0.52

        // Heavy cinematic arrival drop (82 -> 26 Hz)
        val drop = if (t >= 0.66f) {
            val dt = ((t - 0.66f) / 0.34f).coerceIn(0f, 1f)
            val dropFreq = 82.0 * (1.0 - dt * 0.68)
            dropPhase += 2.0 * PI * dropFreq / sampleRate
            sin(dropPhase) * (1.0 - dt).pow(1.35) * 0.92
        } else {
            0.0
        }

        // Master warm low-pass + soft saturation so it stays dark, massive, and smooth
        val driven = kotlin.math.tanh((growl + roar + drop) * fadeIn * fadeOut * 1.38)
        masterLp += 0.18 * (driven - masterLp)
        val mixed = masterLp.coerceIn(-0.97, 0.97)
        pcm[i] = (mixed * Short.MAX_VALUE).toInt().toShort()
    }

    var track: AudioTrack? = null
    try {
        val byteSize = pcm.size * 2
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(byteSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.play()
        kotlinx.coroutines.delay(durationMs.toLong() + 80L)
    } catch (_: Exception) {
        // Silent fallback if audio device is unavailable.
    } finally {
        runCatching { track?.stop() }
        runCatching { track?.release() }
    }
}
