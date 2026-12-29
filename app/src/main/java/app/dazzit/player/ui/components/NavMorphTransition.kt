package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.higSpringStiffness

/**
 * Provides the active top-level NavHost [AnimatedVisibilityScope] so persistent chrome above
 * the bottom navigation bar (e.g., Search button, action dock pill, miniplayer anchor) can
 * smoothly morph in-place via [SharedTransitionScope.sharedBounds] without horizontal swiping.
 */
val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

object NavMorphKeys {
    const val SEARCH_ACTION = "nav_morph_search_action"
    const val BOTTOM_ACTION_PILL = "nav_morph_bottom_action_pill"
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.navMorphElement(key: String): Modifier {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) return this
    val sharedScope = LocalSharedPlayerTransition.current?.sharedTransitionScope ?: return this
    val navScope = LocalNavAnimatedVisibilityScope.current ?: return this
    val boundsSpring = remember(motion.clampedSpeed) {
        spring(
            dampingRatio = 0.84f,
            stiffness = higSpringStiffness(0.28f, motion.clampedSpeed),
            visibilityThreshold = Rect.VisibilityThreshold,
        )
    }
    val enterDuration = motion.duration(110)
    val enterDelay = motion.duration(50)
    val exitDuration = motion.duration(80)
    return with(sharedScope) {
        val state = rememberSharedContentState(key = key)
        when (key) {
            NavMorphKeys.BOTTOM_ACTION_PILL -> this@navMorphElement.sharedBounds(
                sharedContentState = state,
                animatedVisibilityScope = navScope,
                boundsTransform = { _, _ -> boundsSpring },
                resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                clipInOverlayDuringTransition = OverlayClip(CircleShape),
                enter = fadeIn(tween(enterDuration, delayMillis = enterDelay)),
                exit = fadeOut(tween(exitDuration)),
            )
            NavMorphKeys.SEARCH_ACTION -> this@navMorphElement.sharedElement(
                sharedContentState = state,
                animatedVisibilityScope = navScope,
                boundsTransform = { _, _ -> boundsSpring },
                zIndexInOverlay = 1f,
            )
            else -> this@navMorphElement
        }
    }
}
