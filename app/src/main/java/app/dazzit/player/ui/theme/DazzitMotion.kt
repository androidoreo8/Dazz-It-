package app.dazzit.player.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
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
import kotlin.math.pow
import kotlin.math.roundToInt

// iOS / CoreAnimation fluid timing curves: quick responsive takeoff, long velvety deceleration, zero hard stop.
val AppleEase: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
val AppleEntranceEase: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
val AppleExitEase: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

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
        baseMs: Int = 340,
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
        dampingRatio: Float = 0.90f,
        baseStiffness: Float = 360f,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> {
        if (!enabled) return snap()
        // Milder power curve keeps slow/fast speed multipliers creamy instead of overly slack or harsh.
        val speedFactor = clampedSpeed.pow(1.35f)
        val scaledStiffness = (baseStiffness * speedFactor).coerceIn(135f, 1950f)
        return spring(
            dampingRatio = dampingRatio.coerceIn(0.65f, 1.0f),
            stiffness = scaledStiffness,
            visibilityThreshold = visibilityThreshold,
        )
    }

    fun tabEnter(): EnterTransition {
        if (!enabled) return EnterTransition.None
        return fadeIn(tweenSpec(280, easing = AppleEase)) +
            scaleIn(tweenSpec(340, easing = AppleEase), initialScale = 0.986f)
    }

    fun tabExit(): ExitTransition {
        if (!enabled) return ExitTransition.None
        return fadeOut(tweenSpec(220, easing = AppleExitEase)) +
            scaleOut(tweenSpec(240, easing = AppleExitEase), targetScale = 0.992f)
    }

    fun pushEnter(fromRight: Boolean = true): EnterTransition {
        if (!enabled) return EnterTransition.None
        val factor = if (fromRight) 1 else -1
        return slideInHorizontally(tweenSpec<IntOffset>(380, easing = AppleEase)) { (it * 0.24f * factor).roundToInt() } +
            fadeIn(tweenSpec(300, easing = AppleEase))
    }

    fun pushExit(toLeft: Boolean = true): ExitTransition {
        if (!enabled) return ExitTransition.None
        val factor = if (toLeft) -1 else 1
        return slideOutHorizontally(tweenSpec<IntOffset>(320, easing = AppleExitEase)) { (it * 0.14f * factor).roundToInt() } +
            fadeOut(tweenSpec(240, easing = AppleExitEase))
    }

    fun sheetUpEnter(): EnterTransition {
        if (!enabled) return EnterTransition.None
        return slideInVertically(tweenSpec<IntOffset>(400, easing = AppleEase)) { (it * 0.26f).roundToInt() } +
            fadeIn(tweenSpec(280, easing = AppleEase))
    }

    fun sheetDownExit(): ExitTransition {
        if (!enabled) return ExitTransition.None
        return slideOutVertically(tweenSpec<IntOffset>(320, easing = AppleExitEase)) { (it * 0.26f).roundToInt() } +
            fadeOut(tweenSpec(240, easing = AppleExitEase))
    }

    fun expandVerticalEnter(baseMs: Int = 320): EnterTransition {
        if (!enabled) return EnterTransition.None
        return expandVertically(tweenSpec<IntSize>(baseMs, easing = AppleEase)) +
            fadeIn(tweenSpec((baseMs - 40).coerceAtLeast(16), easing = AppleEase))
    }

    fun shrinkVerticalExit(baseMs: Int = 260): ExitTransition {
        if (!enabled) return ExitTransition.None
        return shrinkVertically(tweenSpec<IntSize>(baseMs, easing = AppleExitEase)) +
            fadeOut(tweenSpec((baseMs - 40).coerceAtLeast(16), easing = AppleExitEase))
    }
}

val LocalDazzitMotion = staticCompositionLocalOf { DazzitMotionConfig() }

@Composable
fun rememberDazzitMotion(): DazzitMotionConfig = LocalDazzitMotion.current

fun Modifier.applePressScale(
    pressedScale: Float = 0.97f,
): Modifier = composed {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled) return@composed this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = motion.springSpec(dampingRatio = 0.78f, baseStiffness = 560f),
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
