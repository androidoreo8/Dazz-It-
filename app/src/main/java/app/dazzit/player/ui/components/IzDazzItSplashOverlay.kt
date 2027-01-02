package app.dazzit.player.ui.components

import android.media.MediaPlayer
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.R
import app.dazzit.player.ui.theme.LocalDazzitMotion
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
    soundEnabled: Boolean,
    onRevealGame: () -> Unit,
    onFinished: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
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

    var activePlayer: MediaPlayer? = null
    DisposableEffect(Unit) {
        onDispose {
            runCatching { activePlayer?.stop() }
            runCatching { activePlayer?.release() }
            activePlayer = null
        }
    }

    LaunchedEffect(Unit) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!motion.enabled || deepPerf) {
            onRevealGame()
            onFinished()
            return@LaunchedEffect
        }
        // Play bundled studio hyperspeed warp SFX (res/raw/iz_dazz_it_warp.ogg, 2000ms).
        if (soundEnabled) runCatching {
            val mp = MediaPlayer.create(context, R.raw.iz_dazz_it_warp)
            activePlayer = mp
            // Keep peak ear-safe on sensitive IEMs (-5.2 dBFS file * 0.45 ≈ -12.1 dBFS peak, -30.2 dBFS RMS).
            mp?.setVolume(0.45f, 0.45f)
            mp?.setOnCompletionListener { player ->
                runCatching { player.release() }
                if (activePlayer === player) activePlayer = null
            }
            mp?.start()
        }
        var revealed = false
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 2000, easing = LinearEasing),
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

        // Expanding origin logo emblem charging straight into the jump.
        // Rendered at 288dp (6× base) and scaled down via graphicsLayer so GPU stays razor-sharp throughout zoom.
        if (logoAlpha > 0.01f) {
            val largeLogoDp = 288.dp
            val largeHalfPx = with(density) { (largeLogoDp / 2f).toPx() }
            val sharpnessScale = logoScale * (48f / 288f)
            Image(
                painter = painterResource(id = R.drawable.ic_home_mode_logo),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (originPx.x - largeHalfPx).roundToInt(),
                            (originPx.y - largeHalfPx).roundToInt(),
                        )
                    }
                    .size(largeLogoDp)
                    .graphicsLayer {
                        scaleX = sharpnessScale
                        scaleY = sharpnessScale
                        alpha = logoAlpha
                    }
                    .clip(RoundedCornerShape(72.dp)),
            )
        }
    }
}
