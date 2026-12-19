package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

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
    val sharedCtx = LocalSharedPlayerTransition.current
    val sharedScope: SharedTransitionScope = sharedCtx?.sharedTransitionScope ?: return this
    val navScope: AnimatedVisibilityScope = LocalNavAnimatedVisibilityScope.current ?: return this
    return with(sharedScope) {
        this@navMorphElement.sharedBounds(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = navScope,
            boundsTransform = { _, _ ->
                spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                )
            },
        )
    }
}
