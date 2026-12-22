package app.dazzit.player.ui.hig

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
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
    if (!motion.enabled) return snap()
    return spring(
        dampingRatio = 0.85f,
        stiffness = higSpringStiffness(responseSeconds = 0.30f, speed = motion.clampedSpeed),
        visibilityThreshold = visibilityThreshold,
    )
}

@Composable
fun <T> higSmoothSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled) return snap()
    return spring(
        dampingRatio = 0.88f,
        stiffness = higSpringStiffness(responseSeconds = 0.50f, speed = motion.clampedSpeed),
        visibilityThreshold = visibilityThreshold,
    )
}

@Composable
fun <T> higToggleSpring(visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled) return snap()
    return spring(
        dampingRatio = 0.78f,
        stiffness = higSpringStiffness(responseSeconds = 0.35f, speed = motion.clampedSpeed),
        visibilityThreshold = visibilityThreshold,
    )
}

/**
 * Apple HIG tactile press feedback scaling down to [pressedScale] (0.97 default) on a damped spring.
 */
fun Modifier.higPressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role? = null,
    pressedScale: Float = 0.97f,
    interactionSource: MutableInteractionSource? = null,
): Modifier = composed {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = higSnappySpring(),
        label = "higPressableScale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}
