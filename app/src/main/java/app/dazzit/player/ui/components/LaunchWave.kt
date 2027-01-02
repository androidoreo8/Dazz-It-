package app.dazzit.player.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.util.lerp
import app.dazzit.player.ui.theme.LocalDazzitMotion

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
