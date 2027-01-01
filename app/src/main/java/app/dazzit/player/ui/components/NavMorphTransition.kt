package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.applePressScale
import app.dazzit.player.ui.theme.higSpringStiffness

val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

object NavMorphKeys {
    const val BOTTOM_ACTION_PILL = "nav_morph_bottom_action_pill"
    const val PLAYER = "nav_morph_dock_player"
    const val CATEGORY = "nav_morph_dock_category"
}

/** One visible element per slot. The search glyph travels inside its glass, never in a second overlay. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.navMorphElement(key: String): Modifier {
    val motion = LocalDazzitMotion.current
    if (!motion.enabled || LocalDeepPerformanceMode.current) return this
    val sharedScope = LocalSharedPlayerTransition.current?.sharedTransitionScope ?: return this
    val navScope = LocalNavAnimatedVisibilityScope.current ?: return this
    val boundsSpring = remember(motion.clampedSpeed) {
        spring(
            dampingRatio = 1f,
            stiffness = higSpringStiffness(0.28f, motion.clampedSpeed),
            visibilityThreshold = Rect.VisibilityThreshold,
        )
    }
    return with(sharedScope) {
        this@navMorphElement.sharedElement(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = navScope,
            boundsTransform = { _, _ -> boundsSpring },
        )
    }
}

/** Keep the leading button fixed. Only the space after it is revealed by the shared bounds. */
@Composable
internal fun BoxScope.NavActionRow(
    short: Boolean,
    actions: NavDockActions?,
    onSearch: () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val shared = LocalNavPill.current
    if (actions != null && shared != null) SideEffect { shared.lastLibraryActions.value = actions }
    val button = if (short) HigSpacing.minTouch else HigSpacing.x6
    val diameter = navDockWidthDp(short, null).dp
    val stride = button + 2.dp
    // Only this spacer determines the destination size. Intermediate widths never feed back
    // into the miniplayer's endpoint, even when a tab switch is interrupted.
    Spacer(Modifier.size(navDockWidthDp(short, actions).dp, diameter))
    Row(
        Modifier.matchParentSize().clip(CircleShape).padding(if (short) 0.dp else HigSpacing.half),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onSearch,
            modifier = Modifier.size(button).applePressScale(0.92f).clip(CircleShape)
                .testTag(if (actions == null) "settings_search_toggle" else "library_search_toggle"),
        ) {
            Icon(
                Icons.Outlined.Search,
                contentDescription = if (actions == null) "Search settings" else "Search library",
                modifier = Modifier.glassIconShadow(),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.weight(1f)
                .graphicsLayer { alpha = navDockActionAlpha(size.width, stride.toPx()) }
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .padding(start = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (actions != null) {
                trailing()
            } else {
                // During collapse only. These silhouettes have no input or accessibility nodes.
                shared?.lastLibraryActions?.value?.let { last ->
                    if (last.playlists) for (icon in listOf(Icons.Outlined.DirectionsCar, Icons.AutoMirrored.Outlined.PlaylistAdd)) {
                        Icon(icon, null,
                            Modifier.size(button).padding((button - 24.dp) / 2), MaterialTheme.colorScheme.primary)
                    }
                    if (last.more) Icon(Icons.Outlined.MoreHoriz, null,
                        Modifier.size(button).padding((button - 24.dp) / 2), MaterialTheme.colorScheme.onSurfaceVariant)
                    Icon(Icons.Outlined.Add, null,
                        Modifier.size(button).padding((button - 24.dp) / 2), MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
