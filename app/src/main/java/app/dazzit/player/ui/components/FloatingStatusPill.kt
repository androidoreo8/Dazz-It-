package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.theme.LocalDazzitMotion

/** One slot across shells. Keep the last occupant during exit, never two overlapping actions. */
@Composable
internal fun TopStatusPill(
    notificationVisible: Boolean,
    speakerStatus: String?,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    notification: @Composable () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    val visible = notificationVisible || speakerStatus != null
    val casting = speakerStatus.takeUnless { notificationVisible }
    var lastCastStatus by remember { mutableStateOf<String?>(null) }
    if (visible) SideEffect { lastCastStatus = casting }
    val displayedCastStatus = if (visible) casting else lastCastStatus

    AnimatedVisibility(
        visible = visible,
        enter = if (!animate) EnterTransition.None else {
            slideInVertically(motion.smoothSpringSpec()) { -it / 2 } +
                scaleIn(initialScale = 0.97f, animationSpec = motion.smoothSpringSpec()) +
                fadeIn(motion.smoothSpringSpec())
        },
        exit = if (!animate) ExitTransition.None else {
            slideOutVertically(motion.smoothSpringSpec()) { -it / 2 } +
                scaleOut(targetScale = 0.97f, animationSpec = motion.smoothSpringSpec()) +
                fadeOut(motion.smoothSpringSpec())
        },
        modifier = modifier.statusBarsPadding().padding(top = 12.dp, start = 20.dp, end = 20.dp),
    ) {
        // Anchor the action edge while growing from a shorter notification.
        Box(
            if (animate) Modifier.animateContentSize(
                animationSpec = motion.smoothSpringSpec(),
                alignment = if (displayedCastStatus == null) Alignment.TopCenter else Alignment.TopEnd,
            ) else Modifier,
        ) {
            if (displayedCastStatus != null) CastBanner(displayedCastStatus, onStop, enabled = visible)
            else notification()
        }
    }
}

/** Sheet notices can wrap. Only the top notification expands to a separate action row. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun FloatingStatusPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.NotificationsActive,
    iconDescription: String? = null,
    issue: Boolean = false,
    expanded: Boolean = false,
    singleLine: Boolean = false,
    expandedActions: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (issue) colors.error else colors.primary
    val shape = RoundedCornerShape(HigSpacing.minTouch / 2)
    Surface(
        modifier = Modifier.widthIn(max = 420.dp)
            .clip(shape)
            .border(higHairline(), accent.copy(alpha = 0.72f), shape)
            .then(modifier),
        shape = shape,
        color = colors.surfaceContainerHigh.cardVeil(0.94f),
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = if (expanded) Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                else Modifier.heightIn(min = HigSpacing.minTouch),
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            Row(
                modifier = if (expanded) Modifier else Modifier.padding(
                    horizontal = HigSpacing.x1,
                    vertical = if (trailing == null) HigSpacing.half else 0.dp,
                ),
                verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.clip(CircleShape).background(accent)
                        .padding(horizontal = if (expanded) 8.dp else 10.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = iconDescription,
                        tint = if (issue) colors.onError else colors.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                // Row measures the badge and action first. Only the message gives up width.
                Text(
                    text = text,
                    style = if (expanded) HigType.body else HigType.footnote,
                    color = colors.onSurface,
                    maxLines = if (singleLine && !expanded) 1 else Int.MAX_VALUE,
                    overflow = if (singleLine && !expanded) TextOverflow.Ellipsis else TextOverflow.Clip,
                    modifier = Modifier.weight(1f, fill = expanded)
                        .padding(start = if (expanded) 10.dp else 8.dp, end = if (expanded) 0.dp else 6.dp),
                )
                if (!expanded) trailing?.invoke()
            }
            if (expanded && expandedActions != null) {
                // Three buttons wrap on a 320 dp screen instead of squeezing the last one.
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) { expandedActions() }
            }
        }
    }
}
