package app.dazzit.player.ui.hig

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal object HigSwitchMetrics {
    const val TrackWidthDp = 51f
    const val TrackHeightDp = 31f
    const val ThumbDiameterDp = 27f
    const val ThumbPressedWidthDp = 33f
    const val ThumbInsetDp = 2f
    const val ThumbTravelDp = 20f
}

internal fun higSwitchThumbOffsetDp(fraction: Float): Float =
    HigSwitchMetrics.ThumbInsetDp + HigSwitchMetrics.ThumbTravelDp * fraction.coerceIn(0f, 1f)

/**
 * Authentic iOS-style 51×31 pill toggle switch with damped spring thumb slide and press stretch.
 */
@Composable
fun HigSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onColor: Color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
) {
    val colors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val trackColor by animateColorAsState(
        targetValue = if (checked) onColor else colors.fill,
        animationSpec = higSnappySpring(),
        label = "higSwitchTrack",
    )
    val slideFraction by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = higToggleSpring(),
        label = "higSwitchFraction",
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (pressed && enabled && onCheckedChange != null) {
            HigSwitchMetrics.ThumbPressedWidthDp.dp
        } else {
            HigSwitchMetrics.ThumbDiameterDp.dp
        },
        animationSpec = higSnappySpring(),
        label = "higSwitchThumbWidth",
    )

    val stretchExtraDp = (thumbWidth.value - HigSwitchMetrics.ThumbDiameterDp) * if (checked) 1f else 0f
    val thumbOffsetXPx = with(density) { (higSwitchThumbOffsetDp(slideFraction) - stretchExtraDp).dp.toPx() }

    val toggleModifier = if (onCheckedChange != null) {
        Modifier
            .minimumInteractiveComponentSize()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = null,
                onValueChange = { next ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(next)
                },
            )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(toggleModifier)
            .alpha(if (enabled) 1f else 0.5f)
            .size(
                width = HigSwitchMetrics.TrackWidthDp.dp,
                height = HigSwitchMetrics.TrackHeightDp.dp,
            )
            .clip(CircleShape)
            .background(trackColor, CircleShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer { translationX = thumbOffsetXPx }
                .size(width = thumbWidth, height = HigSwitchMetrics.ThumbDiameterDp.dp)
                .shadow(elevation = 1.5.dp, shape = CircleShape, clip = false)
                .background(Color.White, CircleShape),
        )
    }
}
