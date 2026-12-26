package app.dazzit.player.ui.hig

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.AppleEntranceEase
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.higSpringStiffness

/**
 * Shared Apple HIG entrance curve (cubic-bezier(0.22, 1, 0.36, 1)).
 */
val HigEase: Easing = AppleEntranceEase

@Composable
fun <T> higSnappySpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) return snap()
    return spring(
        dampingRatio = 0.88f,
        stiffness = higSpringStiffness(responseSeconds = 0.22f, speed = motion.clampedSpeed),
        visibilityThreshold = visibilityThreshold,
    )
}

@Composable
fun <T> higSmoothSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) return snap()
    return spring(
        dampingRatio = 0.86f,
        stiffness = higSpringStiffness(responseSeconds = 0.34f, speed = motion.clampedSpeed),
        visibilityThreshold = visibilityThreshold,
    )
}

@Composable
fun <T> higToggleSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) return snap()
    return spring(
        dampingRatio = 0.78f,
        stiffness = higSpringStiffness(responseSeconds = 0.26f, speed = motion.clampedSpeed),
        visibilityThreshold = visibilityThreshold,
    )
}

/**
 * Tightly damped, interruptible spring for backdrop blur and layer-depth recession.
 * Zero overshoot keeps focus transitions calm during rapid open/close reversals.
 */
@Composable
fun <T> higDepthSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) return snap()
    return spring(
        dampingRatio = 0.92f,
        stiffness = higSpringStiffness(responseSeconds = 0.28f, speed = motion.clampedSpeed),
        visibilityThreshold = visibilityThreshold,
    )
}

// Scroll containers delay PressInteraction. Observe down without taking ownership of taps or drags.
internal fun Modifier.observeHigPress(pressed: MutableState<Boolean>, enabled: Boolean): Modifier =
    if (!enabled) this else pointerInput(pressed) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pressed.value = true
            try {
                waitForUpOrCancellation()
            } finally {
                pressed.value = false
            }
        }
    }

@Composable
internal fun Modifier.higPressFeedback(
    source: MutableInteractionSource,
    enabled: Boolean,
    pressedScale: Float,
): Modifier {
    val down = remember { mutableStateOf(false) }
    val interacting by source.collectIsPressedAsState()
    val animate = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val feedback by animateFloatAsState(
        targetValue = if (enabled && (down.value || interacting)) 1f else 0f,
        animationSpec = higSnappySpring(),
        label = "higPressFeedback",
    )
    return observeHigPress(down, enabled).graphicsLayer {
        val fraction = feedback.coerceIn(0f, 1f)
        scaleX = if (animate) 1f - (1f - pressedScale) * fraction else 1f
        scaleY = scaleX
        alpha = 1f - (if (animate) 0.08f else 0.16f) * fraction
    }
}

fun Modifier.higPressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role? = null,
    pressedScale: Float = 0.97f,
    interactionSource: MutableInteractionSource? = null,
): Modifier = composed {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    this
        .higPressFeedback(source, enabled, pressedScale)
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}
