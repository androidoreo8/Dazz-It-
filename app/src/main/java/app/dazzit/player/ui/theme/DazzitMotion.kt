package app.dazzit.player.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.KeyframesSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.util.Locale
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

// iOS / CoreAnimation fluid timing curves: creamy takeoff with an extended, weightless asymptotic settle.
val AppleEase: Easing = CubicBezierEasing(0.20f, 0.90f, 0.16f, 1.0f)
val AppleEntranceEase: Easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
val AppleExitEase: Easing = CubicBezierEasing(0.32f, 0.72f, 0.0f, 1.0f)

// Exponential icy deceleration normalized across [0, 1] so motion glides out smoothly without abrupt stops.
private val ExpNorm54 = 1f - exp(-5.4f)
val AppleIceGlideEasing: Easing = Easing { fraction ->
    val x = fraction.coerceIn(0f, 1f)
    ((1f - exp(-5.4f * x)) / ExpNorm54).coerceIn(0f, 1f)
}

@Immutable
data class DazzitMotionConfig(
    val enabled: Boolean = true,
    val speed: Float = 1.0f,
) {
    val clampedSpeed: Float
        get() = speed.coerceIn(0.4f, 2.0f)

    fun duration(baseMs: Int): Int {
        if (!enabled || baseMs <= 0) return 0
        return (baseMs / clampedSpeed).roundToInt().coerceAtLeast(16)
    }

    fun <T> tweenSpec(
        baseMs: Int = 420,
        delayMs: Int = 0,
        easing: Easing = AppleEase,
    ): FiniteAnimationSpec<T> {
        if (!enabled) return snap()
        return tween(
            durationMillis = duration(baseMs),
            delayMillis = if (delayMs <= 0) 0 else duration(delayMs),
            easing = easing,
        )
    }

    fun <T> springSpec(
        dampingRatio: Float = 0.92f,
        baseStiffness: Float = 260f,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> {
        if (!enabled) return snap()
        val speedFactor = clampedSpeed.pow(1.25f)
        val scaledStiffness = (baseStiffness * speedFactor).coerceIn(115f, 1450f)
        return spring(
            dampingRatio = dampingRatio.coerceIn(0.72f, 1.0f),
            stiffness = scaledStiffness,
            visibilityThreshold = visibilityThreshold,
        )
    }

    /**
     * Multi-keyframe icy deceleration curve for settling scroll offsets smoothly from finger release.
     */
    fun iceGlideKeyframes(
        from: Float,
        to: Float,
        baseMs: Int = 520,
    ): FiniteAnimationSpec<Float> {
        if (!enabled) return snap()
        val totalMs = duration(baseMs)
        val delta = to - from
        return keyframes {
            durationMillis = totalMs
            from at 0 using AppleEase
            (from + delta * 0.48f) at (totalMs * 0.18f).roundToInt().coerceAtLeast(1) using AppleEase
            (from + delta * 0.77f) at (totalMs * 0.42f).roundToInt().coerceAtLeast(2) using AppleIceGlideEasing
            (from + delta * 0.93f) at (totalMs * 0.68f).roundToInt().coerceAtLeast(3) using AppleIceGlideEasing
            (from + delta * 0.985f) at (totalMs * 0.86f).roundToInt().coerceAtLeast(4) using AppleIceGlideEasing
            to at totalMs
        }
    }

    fun tabEnter(directionSign: Int = 0): EnterTransition {
        if (!enabled) return EnterTransition.None
        return if (directionSign != 0) {
            slideInHorizontally(tweenSpec<IntOffset>(440, easing = AppleEase)) {
                (it * 0.16f * directionSign).roundToInt()
            } + fadeIn(tweenSpec(380, easing = AppleEase)) +
                scaleIn(tweenSpec(440, easing = AppleEase), initialScale = 0.988f)
        } else {
            fadeIn(tweenSpec(380, easing = AppleEase)) +
                scaleIn(tweenSpec(440, easing = AppleEase), initialScale = 0.982f)
        }
    }

    fun tabExit(directionSign: Int = 0): ExitTransition {
        if (!enabled) return ExitTransition.None
        return if (directionSign != 0) {
            slideOutHorizontally(tweenSpec<IntOffset>(380, easing = AppleExitEase)) {
                (it * 0.12f * directionSign).roundToInt()
            } + fadeOut(tweenSpec(300, easing = AppleExitEase)) +
                scaleOut(tweenSpec(360, easing = AppleExitEase), targetScale = 0.992f)
        } else {
            fadeOut(tweenSpec(300, easing = AppleExitEase)) +
                scaleOut(tweenSpec(360, easing = AppleExitEase), targetScale = 0.992f)
        }
    }

    fun pushEnter(fromRight: Boolean = true): EnterTransition {
        if (!enabled) return EnterTransition.None
        val factor = if (fromRight) 1 else -1
        return slideInHorizontally(tweenSpec<IntOffset>(460, easing = AppleEase)) { (it * 0.24f * factor).roundToInt() } +
            fadeIn(tweenSpec(380, easing = AppleEase))
    }

    fun pushExit(toLeft: Boolean = true): ExitTransition {
        if (!enabled) return ExitTransition.None
        val factor = if (toLeft) -1 else 1
        return slideOutHorizontally(tweenSpec<IntOffset>(400, easing = AppleExitEase)) { (it * 0.14f * factor).roundToInt() } +
            fadeOut(tweenSpec(300, easing = AppleExitEase))
    }

    fun sheetUpEnter(): EnterTransition {
        if (!enabled) return EnterTransition.None
        return slideInVertically(tweenSpec<IntOffset>(480, easing = AppleEase)) { (it * 0.26f).roundToInt() } +
            fadeIn(tweenSpec(360, easing = AppleEase))
    }

    fun sheetDownExit(): ExitTransition {
        if (!enabled) return ExitTransition.None
        return slideOutVertically(tweenSpec<IntOffset>(380, easing = AppleExitEase)) { (it * 0.26f).roundToInt() } +
            fadeOut(tweenSpec(300, easing = AppleExitEase))
    }

    fun expandVerticalEnter(baseMs: Int = 400): EnterTransition {
        if (!enabled) return EnterTransition.None
        return expandVertically(tweenSpec<IntSize>(baseMs, easing = AppleEase)) +
            fadeIn(tweenSpec((baseMs - 40).coerceAtLeast(16), easing = AppleEase))
    }

    fun shrinkVerticalExit(baseMs: Int = 320): ExitTransition {
        if (!enabled) return ExitTransition.None
        return shrinkVertically(tweenSpec<IntSize>(baseMs, easing = AppleExitEase)) +
            fadeOut(tweenSpec((baseMs - 40).coerceAtLeast(16), easing = AppleExitEase))
    }
}

val LocalDazzitMotion = staticCompositionLocalOf { DazzitMotionConfig() }

@Composable
fun rememberDazzitMotion(): DazzitMotionConfig = LocalDazzitMotion.current

fun Modifier.applePressScale(
    pressedScale: Float = 0.972f,
): Modifier = composed {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled) return@composed this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = motion.springSpec(dampingRatio = 0.88f, baseStiffness = 300f),
        label = "applePressScale",
    )
    this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    pressed = event.changes.any { it.pressed }
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

fun formatAnimationSpeed(enabled: Boolean, speed: Float): String {
    if (!enabled) return "Off"
    val clamped = speed.coerceIn(0.4f, 2.0f)
    val roundedHundredths = (clamped * 100f).roundToInt()
    return if (roundedHundredths % 10 == 0) {
        String.format(Locale.US, "%.1f×", roundedHundredths / 100f)
    } else {
        String.format(Locale.US, "%.2f×", roundedHundredths / 100f)
    }
}
