package app.dazzit.player.ui.hig

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.theme.LocalDazzitMotion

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
    val sound = LocalInterfaceSound.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val stretch = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    val down = remember { mutableStateOf(false) }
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
    val press by animateFloatAsState(
        targetValue = if (stretch && (down.value || pressed) && enabled && onCheckedChange != null) 1f else 0f,
        animationSpec = higSnappySpring(),
        label = "higSwitchThumbWidth",
    )

    val toggleModifier = if (onCheckedChange != null) {
        Modifier
            .observeHigPress(down, enabled)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = interactionSource,
                indication = null,
                onValueChange = { next ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    sound(if (next) InterfaceSound.TOGGLE_ON else InterfaceSound.TOGGLE_OFF)
                    onCheckedChange(next)
                },
            )
            .minimumInteractiveComponentSize()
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
            .drawBehind { drawRect(trackColor) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(HigSwitchMetrics.ThumbDiameterDp.dp)
                .graphicsLayer {
                    val progress = slideFraction.coerceIn(0f, 1f)
                    val inTransit = if (stretch) progress * (1f - progress) else 0f
                    val extra = (HigSwitchMetrics.ThumbPressedWidthDp - HigSwitchMetrics.ThumbDiameterDp) *
                        maxOf(press, inTransit).coerceIn(0f, 1f)
                    // Anchor the outside edge at each end without measuring a new thumb on every frame.
                    scaleX = 1f + extra / HigSwitchMetrics.ThumbDiameterDp
                    translationX = direction * (higSwitchThumbOffsetDp(progress) + (0.5f - progress) * extra).dp.toPx()
                }
                .shadow(elevation = 1.5.dp, shape = CircleShape, clip = false)
                .background(Color.White, CircleShape),
        )
    }
}
