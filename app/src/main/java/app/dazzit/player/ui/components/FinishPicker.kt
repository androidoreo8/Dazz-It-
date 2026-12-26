package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.LocalSurfaceFinish
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitMotion

/**
 * Compact, accessible finish selector. The collapsed control shows the active
 * finish; tapping it unfolds the remaining choices along a top-hinged spring.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinishPicker(onSelectFinish: (SurfaceFinish) -> Unit) {
    val colors = rememberHigColors()
    val current = LocalSurfaceFinish.current
    val motion = LocalDazzitMotion.current
    val haptics = LocalHapticFeedback.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    var expanded by remember { mutableStateOf(false) }

    val triggerShape = remember { ContinuousRoundedShape(HigRadius.group) }
    val panelShape = remember { ContinuousRoundedShape(HigRadius.group) }
    val chipShape = remember { ContinuousRoundedShape(HigRadius.control) }

    val foldProgress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = if (animate) higSmoothSpring() else snap(),
        label = "finishPickerFold",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (animate) higSnappySpring() else snap(),
        label = "finishPickerChevron",
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = HigSpacing.minTouch)
                .clip(triggerShape)
                .background(colors.secondaryGroupedBackground, triggerShape)
                .border(higHairline(), colors.separator.copy(alpha = 0.45f), triggerShape)
                .higPressable(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        expanded = !expanded
                    },
                    role = Role.Button,
                    pressedScale = 0.985f,
                )
                .semantics {
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }
                .padding(horizontal = HigSpacing.x1 + HigSpacing.half),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Text(
                text = "Finish",
                style = HigType.footnote,
                color = colors.secondaryLabel,
                maxLines = 1,
            )
            Text(
                text = current.title,
                style = HigType.subheadline.copy(fontWeight = FontWeight.SemiBold),
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.secondaryLabel,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = chevronRotation },
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = if (animate) {
                expandVertically(
                    animationSpec = higSmoothSpring<IntSize>(),
                    expandFrom = Alignment.Top,
                ) + fadeIn(animationSpec = higSnappySpring<Float>())
            } else {
                EnterTransition.None
            },
            exit = if (animate) {
                shrinkVertically(
                    animationSpec = higSmoothSpring<IntSize>(),
                    shrinkTowards = Alignment.Top,
                ) + fadeOut(animationSpec = higSnappySpring<Float>())
            } else {
                ExitTransition.None
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (animate) {
                            val fold = 1f - foldProgress
                            rotationX = -64f * fold
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            cameraDistance = 16f * density
                            alpha = 1f - 0.35f * fold
                        }
                    }
                    .clip(panelShape)
                    .background(colors.secondaryGroupedBackground, panelShape)
                    .border(higHairline(), colors.separator.copy(alpha = 0.45f), panelShape)
                    .padding(HigSpacing.x1),
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    SurfaceFinish.entries.forEach { finish ->
                        val selected = finish == current
                        val interaction = remember { MutableInteractionSource() }
                        val chipBackground = if (selected) colors.accent else colors.tertiaryGroupedBackground
                        val chipContent = if (selected) MaterialTheme.colorScheme.onPrimary else colors.label

                        Row(
                            modifier = Modifier
                                .heightIn(min = HigSpacing.minTouch)
                                .clip(chipShape)
                                .background(chipBackground, chipShape)
                                .border(
                                    width = higHairline(),
                                    color = if (selected) {
                                        colors.accent
                                    } else {
                                        colors.separator.copy(alpha = 0.35f)
                                    },
                                    shape = chipShape,
                                )
                                .selectable(
                                    selected = selected,
                                    interactionSource = interaction,
                                    indication = null,
                                    role = Role.RadioButton,
                                    onClick = {
                                        if (!selected) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        onSelectFinish(finish)
                                        expanded = false
                                    },
                                )
                                .padding(horizontal = HigSpacing.x1 + HigSpacing.half),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
                        ) {
                            if (selected) {
                                HigCheckmark(
                                    visible = true,
                                    color = chipContent,
                                    size = 12.dp,
                                )
                            }
                            Text(
                                text = finish.title,
                                style = HigType.subheadline.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = chipContent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
