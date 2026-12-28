package app.dazzit.player.ui.hig

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound

enum class HigButtonStyle {
    Filled,
    Tinted,
    Gray,
    Plain,
}

enum class HigButtonSize(val height: Dp) {
    Small(28.dp),
    Medium(34.dp),
    Large(50.dp),
}

/**
 * Apple HIG button supporting Filled, Tinted, Gray, and Plain styles with spring press scaling.
 */
@Composable
fun HigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: HigButtonStyle = HigButtonStyle.Filled,
    size: HigButtonSize = HigButtonSize.Medium,
    destructive: Boolean = false,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
) {
    val colors = rememberHigColors()
    val sound = LocalInterfaceSound.current
    val tint = if (destructive) colors.systemRed else colors.accent
    val minTargetPx = with(LocalDensity.current) { HigSpacing.minTouch.roundToPx() }

    val containerColor = when (style) {
        HigButtonStyle.Filled -> tint
        HigButtonStyle.Tinted -> tint.copy(alpha = 0.15f)
        HigButtonStyle.Gray -> colors.fill
        HigButtonStyle.Plain -> Color.Transparent
    }
    val contentColor = when (style) {
        HigButtonStyle.Filled -> Color.White
        HigButtonStyle.Tinted,
        HigButtonStyle.Gray,
        HigButtonStyle.Plain,
        -> tint
    }

    val shape = remember(size) {
        if (size == HigButtonSize.Large) {
            ContinuousRoundedShape(HigRadius.group)
        } else {
            CircleShape
        }
    }
    val horizontalPadding = when (size) {
        HigButtonSize.Small -> 12.dp
        HigButtonSize.Medium -> 14.dp
        HigButtonSize.Large -> 20.dp
    }
    val textStyle = if (size == HigButtonSize.Large) {
        HigType.headline
    } else {
        HigType.subheadline.copy(fontWeight = FontWeight.SemiBold)
    }

    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .higPressable(
                onClick = {
                    // Filled buttons are the main action of a screen, so they get the confirm sound.
                    if (style == HigButtonStyle.Filled) sound(InterfaceSound.CONFIRM)
                    onClick()
                },
                enabled = enabled,
                role = Role.Button,
            )
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                val width = maxOf(placeable.width, minOf(minTargetPx, constraints.maxWidth))
                val height = maxOf(placeable.height, minOf(minTargetPx, constraints.maxHeight))
                layout(width, height) {
                    placeable.placeRelative(
                        x = (width - placeable.width) / 2,
                        y = (height - placeable.height) / 2,
                    )
                }
            }
            .heightIn(min = size.height)
            .clip(shape)
            .background(color = containerColor, shape = shape)
            .padding(horizontal = horizontalPadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(if (size == HigButtonSize.Large) 20.dp else 16.dp),
            )
        }
        Text(
            text = text,
            style = textStyle,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
