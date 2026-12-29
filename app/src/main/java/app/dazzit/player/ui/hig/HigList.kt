package app.dazzit.player.ui.hig

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.sound.toggleSound

/** Side space around a list section. Pages that already have their own gutter set it to zero. */
val LocalListSectionInset = androidx.compose.runtime.compositionLocalOf<androidx.compose.ui.unit.Dp?> { null }

/**
 * iOS inset-grouped list section with optional uppercase header and footer captions.
 */
@Composable
fun HigListSection(
    header: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = rememberHigColors()
    val groupShape = remember { ContinuousRoundedShape(HigRadius.group) }
    val (cardBg, cardBorder) = rememberPopupCardSurface(fallback = colors.secondaryGroupedBackground)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = LocalListSectionInset.current ?: LocalDazzitAdaptive.current.horizontalPadding),
    ) {
        if (!header.isNullOrBlank()) {
            Text(
                text = header.uppercase(),
                style = HigType.footnote,
                color = colors.secondaryLabel,
                modifier = Modifier.padding(start = HigSpacing.x2, end = HigSpacing.x2, bottom = HigSpacing.x1),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(groupShape)
                .background(color = cardBg, shape = groupShape)
                .then(if (cardBorder != null) Modifier.border(higHairline(), cardBorder, groupShape) else Modifier),
            content = content,
        )
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                style = HigType.footnote,
                color = colors.secondaryLabel,
                modifier = Modifier.padding(start = HigSpacing.x2, end = HigSpacing.x2, top = HigSpacing.x1),
            )
        }
    }
}

@Composable
fun HigListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    leadingTint: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
    showChevron: Boolean = false,
    showDivider: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val colors = rememberHigColors()
    val compact = LocalDazzitAdaptive.current.isTinyScreen
    val inset = if (compact) HigSpacing.x1 + HigSpacing.half else HigSpacing.x2
    val gap = if (compact) HigSpacing.x1 else HigSpacing.x1 + HigSpacing.half
    val iconSize = if (compact) HigSpacing.x3 + HigSpacing.half else HigSpacing.x4
    val iconShape = remember { ContinuousRoundedShape(HigRadius.control) }
    val dividerStart = if (leadingIcon != null) inset + iconSize + gap else inset

    val clickModifier = if (onClick != null) {
        Modifier.higPressable(onClick = onClick, role = Role.Button, pressedScale = 0.99f)
    } else {
        Modifier
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(clickModifier)
                .heightIn(min = HigSpacing.x6)
                .padding(horizontal = inset, vertical = gap),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (leadingIcon != null) {
                Box(
                    modifier = Modifier
                        .size(iconSize)
                        .clip(iconShape)
                        .background(color = leadingTint ?: colors.accent, shape = iconShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = if (compact) HigType.callout else HigType.body,
                    color = colors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            }
            if (showChevron) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.tertiaryLabel,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = dividerStart),
                thickness = higHairline(),
                color = colors.separator,
            )
        }
    }
}

@Composable
fun HigToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    leadingTint: Color? = null,
    enabled: Boolean = true,
    showDivider: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val sound = LocalInterfaceSound.current
    HigListRow(
        title = title,
        subtitle = subtitle,
        leadingIcon = leadingIcon,
        leadingTint = leadingTint,
        showDivider = showDivider,
        modifier = modifier.higPressFeedback(source, enabled, 0.99f).toggleable(
            value = checked,
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(it)
                sound(toggleSound(it))
            },
        ),
        trailing = {
            HigSwitch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
            )
        },
    )
}

@Composable
fun HigSelectRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    leadingTint: Color? = null,
    showDivider: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val sound = LocalInterfaceSound.current
    HigListRow(
        title = title,
        subtitle = subtitle,
        leadingIcon = leadingIcon,
        leadingTint = leadingTint,
        showDivider = showDivider,
        modifier = modifier.higPressFeedback(source, true, 0.99f).selectable(
            selected = selected,
            interactionSource = source,
            indication = null,
            role = Role.RadioButton,
            onClick = {
                if (!selected) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
                if (!selected) sound(InterfaceSound.SELECT)
            },
        ),
        trailing = {
            HigCheckmark(visible = selected)
        },
    )
}

@Composable
fun HigNavigationRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    leadingTint: Color? = null,
    value: String? = null,
    showDivider: Boolean = true,
) {
    val colors = rememberHigColors()
    HigListRow(
        title = title,
        subtitle = subtitle,
        leadingIcon = leadingIcon,
        leadingTint = leadingTint,
        showChevron = true,
        showDivider = showDivider,
        onClick = onClick,
        modifier = modifier,
        trailing = if (!value.isNullOrBlank()) {
            {
                Text(
                    text = value,
                    style = HigType.body,
                    color = colors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            null
        },
    )
}
