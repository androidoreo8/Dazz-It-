package app.dazzit.player.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private val QuestEase: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
private val QuestLoopEase: Easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)
private val QuestRingEaseOut: Easing = CubicBezierEasing(0f, 0f, 0.58f, 1f)

private val QuestBowlCyan = Color(0xFF69D6DF)
private val QuestStemLavender = Color(0xFFBFC4F0)
private val QuestAmber = Color(0xFFFFBA36)

internal data class QuestLogoMotionFrame(
    val dRotationDeg: Float,
    val dTranslateY: Float,
    val dotTranslateY: Float,
    val dotScale: Float,
    val dotAlpha: Float,
    val ringScale: Float,
    val ringAlpha: Float,
)

private fun keyframeSegment(
    t: Float,
    start: Float,
    end: Float,
    easing: Easing,
): Float {
    if (end <= start) return 1f
    val u = ((t - start) / (end - start)).coerceIn(0f, 1f)
    return easing.transform(u)
}

/**
 * Evaluates the play-once Quest logo CSS keyframes (`dOnce`, `dotOnce`, `ringOnce`) for a
 * normalized linear timeline progress [t] in `0f..1f` matching the HTML/SVG splash logo.
 */
internal fun evaluateQuestLogoMotion(t: Float): QuestLogoMotionFrame {
    val p = t.coerceIn(0f, 1f)

    val dRotationDeg: Float
    val dTranslateY: Float
    when {
        p <= 0.45f -> {
            val k = keyframeSegment(p, 0f, 0.45f, QuestEase)
            dRotationDeg = lerp(180f, 360f, k)
            dTranslateY = 0f
        }
        p <= 0.60f -> {
            dRotationDeg = 360f
            dTranslateY = lerp(0f, 3f, keyframeSegment(p, 0.45f, 0.60f, QuestEase))
        }
        p <= 0.76f -> {
            dRotationDeg = 360f
            dTranslateY = lerp(3f, -5f, keyframeSegment(p, 0.60f, 0.76f, QuestEase))
        }
        else -> {
            dRotationDeg = 360f
            dTranslateY = lerp(-5f, 0f, keyframeSegment(p, 0.76f, 1.0f, QuestEase))
        }
    }

    val dotTranslateY: Float
    val dotScale: Float
    val dotAlpha: Float
    when {
        p <= 0.42f -> {
            dotTranslateY = 140f
            dotScale = 0.2f
            dotAlpha = 0f
        }
        p <= 0.50f -> {
            val k = keyframeSegment(p, 0.42f, 0.50f, QuestEase)
            dotTranslateY = lerp(140f, 115f, k)
            dotScale = lerp(0.2f, 0.5f, k)
            dotAlpha = lerp(0f, 1f, k)
        }
        p <= 0.74f -> {
            val k = keyframeSegment(p, 0.50f, 0.74f, QuestEase)
            dotTranslateY = lerp(115f, -10f, k)
            dotScale = lerp(0.5f, 1.16f, k)
            dotAlpha = 1f
        }
        p <= 0.88f -> {
            val k = keyframeSegment(p, 0.74f, 0.88f, QuestEase)
            dotTranslateY = lerp(-10f, 3f, k)
            dotScale = lerp(1.16f, 0.95f, k)
            dotAlpha = 1f
        }
        else -> {
            val k = keyframeSegment(p, 0.88f, 1.0f, QuestEase)
            dotTranslateY = lerp(3f, 0f, k)
            dotScale = lerp(0.95f, 1f, k)
            dotAlpha = 1f
        }
    }

    val ringScale: Float
    val ringAlpha: Float
    when {
        p <= 0.66f -> {
            ringScale = 0.7f
            ringAlpha = 0f
        }
        p <= 0.74f -> {
            val k = keyframeSegment(p, 0.66f, 0.74f, QuestRingEaseOut)
            ringScale = lerp(0.7f, 1.0f, k)
            ringAlpha = lerp(0f, 0.7f, k)
        }
        else -> {
            val k = keyframeSegment(p, 0.74f, 1.0f, QuestRingEaseOut)
            ringScale = lerp(1.0f, 2.2f, k)
            ringAlpha = lerp(0.7f, 0f, k)
        }
    }

    return QuestLogoMotionFrame(
        dRotationDeg = dRotationDeg,
        dTranslateY = dTranslateY,
        dotTranslateY = dotTranslateY,
        dotScale = dotScale,
        dotAlpha = dotAlpha,
        ringScale = ringScale,
        ringAlpha = ringAlpha,
    )
}

/**
 * Evaluates the infinite-looping Quest loading icon CSS keyframes (`dLoop`, `dotLoop`,
 * `ringLoop`) for a normalized cycle progress [t] in `0f..1f` matching
 * `app_logo_quest_animation_cbdfd354.html`.
 */
internal fun evaluateQuestLogoLoopMotion(t: Float): QuestLogoMotionFrame {
    val p = t.coerceIn(0f, 1f)

    val dRotationDeg: Float
    val dTranslateY: Float
    when {
        p <= 0.32f -> {
            val k = keyframeSegment(p, 0f, 0.32f, QuestLoopEase)
            dRotationDeg = lerp(180f, 360f, k)
            dTranslateY = 0f
        }
        p <= 0.42f -> {
            dRotationDeg = 360f
            dTranslateY = lerp(0f, 3f, keyframeSegment(p, 0.32f, 0.42f, QuestLoopEase))
        }
        p <= 0.52f -> {
            dRotationDeg = 360f
            dTranslateY = lerp(3f, -4f, keyframeSegment(p, 0.42f, 0.52f, QuestLoopEase))
        }
        p <= 0.60f -> {
            dRotationDeg = 360f
            dTranslateY = lerp(-4f, 0f, keyframeSegment(p, 0.52f, 0.60f, QuestLoopEase))
        }
        p <= 0.70f -> {
            dRotationDeg = 360f
            dTranslateY = 0f
        }
        else -> {
            dRotationDeg = lerp(360f, 540f, keyframeSegment(p, 0.70f, 1.0f, QuestLoopEase))
            dTranslateY = 0f
        }
    }

    val dotTranslateY: Float
    val dotScale: Float
    val dotAlpha: Float
    when {
        p <= 0.28f -> {
            dotTranslateY = 135f
            dotScale = 0.2f
            dotAlpha = 0f
        }
        p <= 0.34f -> {
            val k = keyframeSegment(p, 0.28f, 0.34f, QuestEase)
            dotTranslateY = lerp(135f, 110f, k)
            dotScale = lerp(0.2f, 0.5f, k)
            dotAlpha = lerp(0f, 1f, k)
        }
        p <= 0.48f -> {
            val k = keyframeSegment(p, 0.34f, 0.48f, QuestEase)
            dotTranslateY = lerp(110f, -8f, k)
            dotScale = lerp(0.5f, 1.12f, k)
            dotAlpha = 1f
        }
        p <= 0.56f -> {
            val k = keyframeSegment(p, 0.48f, 0.56f, QuestEase)
            dotTranslateY = lerp(-8f, 2f, k)
            dotScale = lerp(1.12f, 0.96f, k)
            dotAlpha = 1f
        }
        p <= 0.62f -> {
            val k = keyframeSegment(p, 0.56f, 0.62f, QuestEase)
            dotTranslateY = lerp(2f, 0f, k)
            dotScale = lerp(0.96f, 1f, k)
            dotAlpha = 1f
        }
        p <= 0.70f -> {
            dotTranslateY = 0f
            dotScale = 1f
            dotAlpha = 1f
        }
        p <= 0.82f -> {
            val k = keyframeSegment(p, 0.70f, 0.82f, QuestEase)
            dotTranslateY = lerp(0f, -10f, k)
            dotScale = lerp(1f, 0.3f, k)
            dotAlpha = lerp(1f, 0f, k)
        }
        else -> {
            val k = keyframeSegment(p, 0.82f, 1.0f, QuestEase)
            dotTranslateY = lerp(-10f, 135f, k)
            dotScale = lerp(0.3f, 0.2f, k)
            dotAlpha = 0f
        }
    }

    val ringScale: Float
    val ringAlpha: Float
    when {
        p <= 0.44f -> {
            ringScale = 0.7f
            ringAlpha = 0f
        }
        p <= 0.50f -> {
            val k = keyframeSegment(p, 0.44f, 0.50f, QuestRingEaseOut)
            ringScale = lerp(0.7f, 1.0f, k)
            ringAlpha = lerp(0f, 0.65f, k)
        }
        p <= 0.68f -> {
            val k = keyframeSegment(p, 0.50f, 0.68f, QuestRingEaseOut)
            ringScale = lerp(1.0f, 2.1f, k)
            ringAlpha = lerp(0.65f, 0f, k)
        }
        else -> {
            ringScale = 2.1f
            ringAlpha = 0f
        }
    }

    return QuestLogoMotionFrame(
        dRotationDeg = dRotationDeg,
        dTranslateY = dTranslateY,
        dotTranslateY = dotTranslateY,
        dotScale = dotScale,
        dotAlpha = dotAlpha,
        ringScale = ringScale,
        ringAlpha = ringAlpha,
    )
}

/**
 * Synchronized wave-surge curve aligned with [evaluateQuestLogoMotion]:
 * accelerates during the d-spin and dot launch, peaks right at the amber ring burst (`t = 0.74f`),
 * and sustains high wave energy while content finishes loading.
 */
internal fun evaluateSplashWavePulse(t: Float): Float {
    val p = t.coerceIn(0f, 1f)
    return when {
        p <= 0.45f -> lerp(0.15f, 0.65f, keyframeSegment(p, 0f, 0.45f, QuestEase))
        p <= 0.74f -> lerp(0.65f, 1.0f, keyframeSegment(p, 0.45f, 0.74f, QuestEase))
        else -> lerp(1.0f, 0.85f, keyframeSegment(p, 0.74f, 1f, QuestEase))
    }
}

/**
 * Launch splash overlay rendered directly on top of the live [XmbPspGoWallpaper] waves.
 * Drives [XmbWaveState.splashBoostActive] and [XmbWaveState.splashPulse] so the background waves
 * accelerate smoothly in sync with the logo animation, remain fast while startup loading is still
 * in progress, and decelerate gently once ready. The logo never holds the app back: it fades as soon
 * as [isAppReady] is true, even part-way through.
 */
@Composable
internal fun LaunchWave(
    enabled: Boolean,
    waveState: XmbWaveState,
    isAppReady: Boolean = true,
    onRevealContent: () -> Unit = {},
    onFinished: () -> Unit = {},
) {
    var finished by remember { mutableStateOf(false) }
    if (finished) return
    val motion = LocalDazzitMotion.current
    val animateSplash = enabled && motion.enabled && !LocalDeepPerformanceMode.current
    val logoClock = remember { Animatable(if (!animateSplash) 1f else 0f) }
    val loadingHoldClock = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }
    var inLoadingHold by remember { mutableStateOf(false) }
    var revealing by remember { mutableStateOf(false) }
    val latestAppReady by rememberUpdatedState(isAppReady)
    val latestOnReveal by rememberUpdatedState(onRevealContent)
    val latestOnFinished by rememberUpdatedState(onFinished)

    DisposableEffect(Unit) {
        onDispose {
            waveState.splashBoostActive = false
            waveState.splashPulse = 0f
        }
    }

    LaunchedEffect(animateSplash) {
        coroutineScope {
            val introMs = if (animateSplash) motion.duration(1180).coerceAtLeast(380) else 0
            val logo = launch {
                // The logo plays over real loading only. Content takes over the moment it is ready.
                if (!animateSplash) {
                    logoClock.snapTo(1f)
                    return@launch
                }
                waveState.splashBoostActive = true
                logoClock.animateTo(1f, tween(introMs, easing = LinearEasing)) {
                    if (!revealing) waveState.splashPulse = evaluateSplashWavePulse(value)
                }
                inLoadingHold = !revealing
                while (!revealing) {
                    loadingHoldClock.snapTo(0f)
                    loadingHoldClock.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(motion.duration(1400).coerceAtLeast(500), easing = LinearEasing),
                    ) {
                        if (!revealing) {
                            waveState.splashPulse = 0.72f + 0.28f * kotlin.math.sin(value * kotlin.math.PI.toFloat() * 2f)
                        }
                    }
                }
            }
            withTimeoutOrNull(introMs + 4500L) { snapshotFlow { latestAppReady }.first { it } }
            revealing = true
            waveState.splashBoostActive = false
            waveState.splashPulse = 0f
            latestOnReveal()
            if (animateSplash) {
                overlayAlpha.animateTo(0f, tween(motion.duration(380).coerceAtLeast(160), easing = FastOutSlowInEasing))
            }
            logo.cancel()
        }
        finished = true
        latestOnFinished()
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha.value }
            .then(
                // Taps reach the app as soon as it starts to show.
                if (revealing) Modifier else Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                },
            )
            .testTag("launch_splash_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        val logoSize = (minOf(maxWidth, maxHeight) * 0.42f).coerceIn(124.dp, 184.dp)
        val logoFrame = if (inLoadingHold) {
            evaluateQuestLogoLoopMotion(loadingHoldClock.value)
        } else {
            evaluateQuestLogoMotion(logoClock.value)
        }

        QuestSplashLogo(
            frame = logoFrame,
            modifier = Modifier
                .size(logoSize)
                .graphicsLayer {
                    clip = false
                }
                .testTag("launch_splash_logo"),
        )
    }
}

@Composable
internal fun QuestSplashLogo(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    QuestSplashLogo(
        frame = evaluateQuestLogoMotion(progress),
        modifier = modifier,
    )
}

@Composable
internal fun QuestSplashLogo(
    frame: QuestLogoMotionFrame,
    modifier: Modifier = Modifier,
) {
    val (bowlPath, stemPath) = rememberQuestLogoPaths()

    Canvas(modifier = modifier) {
        drawQuestLogoFrame(
            frame = frame,
            bowlPath = bowlPath,
            stemPath = stemPath,
        )
    }
}

/**
 * The app-wide animated loading icon matching `app_logo_quest_animation_cbdfd354.html`.
 */
@Composable
internal fun QuestLoadingIndicator(
    modifier: Modifier = Modifier,
    contentDescription: String? = "Loading",
) {
    val motion = LocalDazzitMotion.current
    val (bowlPath, stemPath) = rememberQuestLogoPaths()
    val cycleProgress = if (motion.enabled && !LocalDeepPerformanceMode.current) {
        val transition = rememberInfiniteTransition(label = "questLoadingLoop")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = motion.duration(1800).coerceAtLeast(600),
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "questLoadingCycle",
        )
    } else {
        null
    }

    val a11yModifier = if (contentDescription != null) {
        modifier.semantics {
            this.contentDescription = contentDescription
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        }
    } else {
        modifier
    }

    Canvas(modifier = a11yModifier) {
        drawQuestLogoFrame(
            frame = evaluateQuestLogoLoopMotion(cycleProgress?.value ?: 0.65f),
            bowlPath = bowlPath,
            stemPath = stemPath,
        )
    }
}

@Composable
private fun rememberQuestLogoPaths(): Pair<Path, Path> = remember {
    val bowlPath = Path().apply {
        moveTo(134f, 114f)
        cubicTo(122f, 108f, 108f, 106f, 96f, 108f)
        cubicTo(70f, 112f, 56f, 134f, 56f, 160f)
        cubicTo(56f, 186f, 70f, 208f, 96f, 212f)
        cubicTo(108f, 214f, 122f, 212f, 134f, 206f)
        lineTo(134f, 182f)
        cubicTo(124f, 188f, 112f, 190f, 102f, 188f)
        cubicTo(89f, 185f, 83f, 174f, 83f, 160f)
        cubicTo(83f, 146f, 89f, 135f, 102f, 132f)
        cubicTo(112f, 130f, 124f, 132f, 134f, 138f)
        close()
    }
    val stemPath = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(left = 128f, top = 76f, right = 160f, bottom = 212f),
                cornerRadius = CornerRadius(16f, 16f),
            ),
        )
    }
    bowlPath to stemPath
}

private fun DrawScope.drawQuestLogoFrame(
    frame: QuestLogoMotionFrame,
    bowlPath: Path,
    stemPath: Path,
) {
    val minDim = size.minDimension
    if (minDim <= 0f) return
    val s = minDim / 256f
    val ox = (size.width - 256f * s) * 0.5f
    val oy = (size.height - 256f * s) * 0.5f

    withTransform({
        translate(left = ox + 12f * s, top = oy)
        scale(scaleX = s, scaleY = s, pivot = Offset.Zero)
    }) {
        // .d-body (rotates around fill-box center, then vertical recoil)
        withTransform({
            translate(left = 0f, top = frame.dTranslateY)
            rotate(degrees = frame.dRotationDeg, pivot = Offset(108f, 144.35f))
        }) {
            // Soft drop shadow (feDropShadow dx=0, dy=3, stdDeviation=4, opacity=0.45)
            withTransform({ translate(left = 0f, top = 3f) }) {
                drawPath(bowlPath, Color.Black.copy(alpha = 0.06f), style = Stroke(width = 8f))
                drawPath(stemPath, Color.Black.copy(alpha = 0.06f), style = Stroke(width = 8f))
                drawPath(bowlPath, Color.Black.copy(alpha = 0.12f), style = Stroke(width = 4f))
                drawPath(stemPath, Color.Black.copy(alpha = 0.12f), style = Stroke(width = 4f))
                drawPath(bowlPath, Color.Black.copy(alpha = 0.22f))
                drawPath(stemPath, Color.Black.copy(alpha = 0.22f))
            }
            drawPath(path = bowlPath, color = QuestBowlCyan)
            drawPath(path = stemPath, color = QuestStemLavender)
        }

        // .quest-ring
        if (frame.ringAlpha > 0.001f && frame.ringScale > 0.01f) {
            drawCircle(
                color = QuestAmber.copy(alpha = frame.ringAlpha),
                radius = 16f * frame.ringScale,
                center = Offset(144f, 45f),
                style = Stroke(width = 2.5f * frame.ringScale),
            )
        }

        // .quest-dot
        if (frame.dotAlpha > 0.001f && frame.dotScale > 0.01f) {
            val dotCenter = Offset(144f, 45f + frame.dotTranslateY)
            val dotRadius = 16f * frame.dotScale
            drawCircle(
                color = Color.Black.copy(alpha = 0.12f * frame.dotAlpha),
                radius = dotRadius + 2.5f,
                center = Offset(dotCenter.x, dotCenter.y + 3f),
            )
            drawCircle(
                color = Color.Black.copy(alpha = 0.24f * frame.dotAlpha),
                radius = dotRadius,
                center = Offset(dotCenter.x, dotCenter.y + 3f),
            )
            drawCircle(
                color = QuestAmber.copy(alpha = frame.dotAlpha),
                radius = dotRadius,
                center = dotCenter,
            )
        }
    }
}
