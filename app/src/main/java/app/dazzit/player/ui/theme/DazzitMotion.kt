package app.dazzit.player.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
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
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

// HIG timing & exponential settle curves kept only for scroll coast telemetry helpers.
val AppleEase: Easing = CubicBezierEasing(0.20f, 0.90f, 0.16f, 1.0f)
val AppleEntranceEase: Easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
val AppleExitEase: Easing = CubicBezierEasing(0.32f, 0.72f, 0.0f, 1.0f)

private val ExpNorm54 = 1f - exp(-5.4f)
val AppleIceGlideEasing: Easing = Easing { fraction ->
    val x = fraction.coerceIn(0f, 1f)
    ((1f - exp(-5.4f * x)) / ExpNorm54).coerceIn(0f, 1f)
}

/**
 * Converts iOS SwiftUI spring (response seconds) to Compose Spring stiffness omega_n^2 = (2pi / response)^2.
 */
fun higSpringStiffness(responseSeconds: Float, speed: Float = 1.0f): Float {
    val safeResponse = (responseSeconds / speed.coerceIn(0.4f, 2.0f)).coerceIn(0.08f, 1.5f)
    val omega = (2.0 * PI) / safeResponse
    return (omega * omega).toFloat().coerceIn(80f, 2400f)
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

    /**
     * Damped spring spec anchored on HIG response & damping without rubbery overshoot.
     * Defaults use the 0.35s / 0.86 damped curve; see [microSpringSpec] and [smoothSpringSpec].
     */
    fun <T> springSpec(
        dampingRatio: Float = 0.86f,
        baseStiffness: Float = 320f,
        visibilityThreshold: T? = null,
    ): FiniteAnimationSpec<T> {
        if (!enabled) return snap()
        val speedFactor = clampedSpeed.pow(1.25f)
        val scaledStiffness = (baseStiffness * speedFactor).coerceIn(90f, 2200f)
        return spring(
            dampingRatio = dampingRatio.coerceIn(0.82f, 1.0f),
            stiffness = scaledStiffness,
            visibilityThreshold = visibilityThreshold,
        )
    }

    /**
     * Snappy HIG spring (response: 0.3s, damping: 0.85) for micro-interactions (play/pause, like, shuffle, skip).
     */
    fun <T> microSpringSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
        if (!enabled) return snap()
        return spring(
            dampingRatio = 0.85f,
            stiffness = higSpringStiffness(0.30f, clampedSpeed),
            visibilityThreshold = visibilityThreshold,
        )
    }

    /**
     * Smooth HIG spring (response: 0.5s, damping: 0.88) for layout transitions, hero morphs, and sheets.
     */
    fun <T> smoothSpringSpec(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
        if (!enabled) return snap()
        return spring(
            dampingRatio = 0.88f,
            stiffness = higSpringStiffness(0.50f, clampedSpeed),
            visibilityThreshold = visibilityThreshold,
        )
    }

    /**
     * Redirects legacy calls away from fixed timers onto damped HIG springs so motion stays interruptible.
     */
    fun <T> tweenSpec(
        baseMs: Int = 360,
        delayMs: Int = 0,
        @Suppress("UNUSED_PARAMETER") easing: Easing = AppleEase,
    ): FiniteAnimationSpec<T> {
        if (!enabled) return snap()
        return if (baseMs <= 300 && delayMs == 0) {
            microSpringSpec()
        } else if (delayMs == 0) {
            smoothSpringSpec()
        } else {
            tween(
                durationMillis = duration(baseMs),
                delayMillis = duration(delayMs),
                easing = AppleEase,
            )
        }
    }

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
            slideInHorizontally(smoothSpringSpec()) {
                (it * 0.16f * directionSign).roundToInt()
            } + fadeIn(microSpringSpec()) +
                scaleIn(smoothSpringSpec(), initialScale = 0.988f)
        } else {
            fadeIn(microSpringSpec()) +
                scaleIn(smoothSpringSpec(), initialScale = 0.985f)
        }
    }

    fun tabExit(directionSign: Int = 0): ExitTransition {
        if (!enabled) return ExitTransition.None
        return if (directionSign != 0) {
            slideOutHorizontally(smoothSpringSpec()) {
                (it * 0.12f * directionSign).roundToInt()
            } + fadeOut(microSpringSpec()) +
                scaleOut(smoothSpringSpec(), targetScale = 0.992f)
        } else {
            fadeOut(microSpringSpec()) +
                scaleOut(smoothSpringSpec(), targetScale = 0.992f)
        }
    }

    fun pushEnter(fromRight: Boolean = true): EnterTransition {
        if (!enabled) return EnterTransition.None
        val factor = if (fromRight) 1 else -1
        return slideInHorizontally(smoothSpringSpec()) { (it * 0.24f * factor).roundToInt() } +
            fadeIn(microSpringSpec())
    }

    fun pushExit(toLeft: Boolean = true): ExitTransition {
        if (!enabled) return ExitTransition.None
        val factor = if (toLeft) -1 else 1
        return slideOutHorizontally(smoothSpringSpec()) { (it * 0.14f * factor).roundToInt() } +
            fadeOut(microSpringSpec())
    }

    fun sheetUpEnter(): EnterTransition {
        if (!enabled) return EnterTransition.None
        return slideInVertically(smoothSpringSpec()) { (it * 0.24f).roundToInt() } +
            fadeIn(microSpringSpec())
    }

    fun sheetDownExit(): ExitTransition {
        if (!enabled) return ExitTransition.None
        return slideOutVertically(smoothSpringSpec()) { (it * 0.24f).roundToInt() } +
            fadeOut(microSpringSpec())
    }

    fun expandVerticalEnter(@Suppress("UNUSED_PARAMETER") baseMs: Int = 400): EnterTransition {
        if (!enabled) return EnterTransition.None
        return expandVertically(smoothSpringSpec<IntSize>()) +
            fadeIn(microSpringSpec())
    }

    fun shrinkVerticalExit(@Suppress("UNUSED_PARAMETER") baseMs: Int = 320): ExitTransition {
        if (!enabled) return ExitTransition.None
        return shrinkVertically(smoothSpringSpec<IntSize>()) +
            fadeOut(microSpringSpec())
    }
}

val LocalDazzitMotion = staticCompositionLocalOf { DazzitMotionConfig() }

@Composable
fun rememberDazzitMotion(): DazzitMotionConfig = LocalDazzitMotion.current

/**
 * Tactile GPU-composited press feedback calibrated to HIG damped micro-spring (0.92 default for controls).
 */
fun Modifier.applePressScale(
    pressedScale: Float = 0.92f,
): Modifier = composed {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled) return@composed this
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = motion.microSpringSpec(),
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
