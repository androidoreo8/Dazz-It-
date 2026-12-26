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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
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
import app.dazzit.player.data.WoodGrain
import app.dazzit.player.data.WoodSpecies
import app.dazzit.player.data.WoodTint
import app.dazzit.player.data.resolveWoodPalette
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.LocalSurfaceFinish
import app.dazzit.player.ui.hig.LocalWoodFinish
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higLiquidGlass
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitMotion

/**
 * Compact, accessible finish selector. Shows the active finish (and live wood controls
 * when Wood is selected); tapping unfolds all finishes along a top-hinged spring.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinishPicker(
    onSelectFinish: (SurfaceFinish) -> Unit,
    onSelectWoodSpecies: (WoodSpecies) -> Unit = {},
    onSelectWoodGrain: (WoodGrain) -> Unit = {},
    onSelectWoodTint: (WoodTint) -> Unit = {},
) {
    val colors = rememberHigColors()
    val current = LocalSurfaceFinish.current
    val wood = LocalWoodFinish.current
    val accent = MaterialTheme.colorScheme.primary
    val motion = LocalDazzitMotion.current
    val haptics = LocalHapticFeedback.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current
    var expanded by remember { mutableStateOf(false) }

    val triggerShape = remember { ContinuousRoundedShape(HigRadius.group) }
    val panelShape = remember { ContinuousRoundedShape(HigRadius.group) }
    val chipShape = remember { ContinuousRoundedShape(HigRadius.control) }
    val swatchShape = CircleShape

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

    val summaryLabel = remember(current, wood) {
        if (current == SurfaceFinish.WOOD) {
            "${current.title} · ${wood.species.title}"
        } else {
            current.title
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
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
            FinishSwatchDot(
                finish = current,
                woodColor = Color(resolveWoodPalette(wood, accent.toArgb().toLong() and 0xFFFFFFFFL).base),
                accent = accent,
                tertiary = MaterialTheme.colorScheme.tertiary,
            )
            Text(
                text = "Finish",
                style = HigType.footnote,
                color = colors.secondaryLabel,
                maxLines = 1,
            )
            Text(
                text = summaryLabel,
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
                    .padding(top = HigSpacing.x1)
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
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                if (current.subtitle.isNotEmpty()) {
                    Text(
                        text = current.subtitle,
                        style = HigType.caption1,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = HigSpacing.half),
                    )
                }
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                ) {
                    val resolvedWoodColor = Color(
                        resolveWoodPalette(wood, accent.toArgb().toLong() and 0xFFFFFFFFL).base,
                    )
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
                                        if (finish != SurfaceFinish.WOOD) {
                                            expanded = false
                                        }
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
                            } else {
                                FinishSwatchDot(
                                    finish = finish,
                                    woodColor = resolvedWoodColor,
                                    accent = accent,
                                    tertiary = MaterialTheme.colorScheme.tertiary,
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

        AnimatedVisibility(
            visible = current == SurfaceFinish.WOOD,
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
                    .padding(top = HigSpacing.x1)
                    .fillMaxWidth()
                    .clip(panelShape)
                    .background(colors.secondaryGroupedBackground, panelShape)
                    .border(higHairline(), colors.separator.copy(alpha = 0.45f), panelShape)
                    .padding(HigSpacing.x1 + HigSpacing.half),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                val previewBg = Color(
                    resolveWoodPalette(wood, accent.toArgb().toLong() and 0xFFFFFFFFL).base,
                )
                val previewLum = 0.2126f * previewBg.red + 0.7152f * previewBg.green + 0.0722f * previewBg.blue
                val previewText = if (previewLum > 0.42f) Color(0xFF1C1611) else Color.White.copy(alpha = 0.94f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .higLiquidGlass(LiquidGlassStyle.NavPill, chipShape),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = "${wood.species.title} · ${wood.grain.title} · ${wood.tint.title}",
                        style = HigType.caption1.copy(fontWeight = FontWeight.SemiBold),
                        color = previewText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = HigSpacing.x1 + HigSpacing.half),
                    )
                }

                WoodOptionRow(
                    label = "Species",
                    options = WoodSpecies.entries,
                    selected = wood.species,
                    titleOf = { it.title },
                    swatchOf = { Color(it.baseArgb) },
                    swatchShape = swatchShape,
                    chipShape = chipShape,
                    onSelect = {
                        if (it != wood.species) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onSelectWoodSpecies(it)
                    },
                )

                WoodOptionRow(
                    label = "Grain",
                    options = WoodGrain.entries,
                    selected = wood.grain,
                    titleOf = { it.title },
                    swatchOf = null,
                    swatchShape = swatchShape,
                    chipShape = chipShape,
                    onSelect = {
                        if (it != wood.grain) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onSelectWoodGrain(it)
                    },
                )

                WoodOptionRow(
                    label = "Color",
                    options = WoodTint.entries,
                    selected = wood.tint,
                    titleOf = { it.title },
                    swatchOf = { tint ->
                        when (tint) {
                            WoodTint.NATURAL -> Color(wood.species.baseArgb)
                            WoodTint.ACCENT -> accent
                            else -> Color(tint.stainArgb)
                        }
                    },
                    swatchShape = swatchShape,
                    chipShape = chipShape,
                    onSelect = {
                        if (it != wood.tint) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onSelectWoodTint(it)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> WoodOptionRow(
    label: String,
    options: List<T>,
    selected: T,
    titleOf: (T) -> String,
    swatchOf: ((T) -> Color)?,
    swatchShape: androidx.compose.ui.graphics.Shape,
    chipShape: androidx.compose.ui.graphics.Shape,
    onSelect: (T) -> Unit,
) {
    val colors = rememberHigColors()
    Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.half)) {
        Text(
            text = label,
            style = HigType.caption1,
            color = colors.secondaryLabel,
            maxLines = 1,
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.half + 2.dp),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.half + 2.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                val interaction = remember { MutableInteractionSource() }
                val bg = if (isSelected) colors.accent else colors.tertiaryGroupedBackground
                val fg = if (isSelected) MaterialTheme.colorScheme.onPrimary else colors.label
                Row(
                    modifier = Modifier
                        .heightIn(min = HigSpacing.minTouch)
                        .clip(chipShape)
                        .background(bg, chipShape)
                        .border(
                            width = higHairline(),
                            color = if (isSelected) colors.accent else colors.separator.copy(alpha = 0.35f),
                            shape = chipShape,
                        )
                        .selectable(
                            selected = isSelected,
                            interactionSource = interaction,
                            indication = null,
                            role = Role.RadioButton,
                            onClick = { onSelect(option) },
                        )
                        .padding(horizontal = HigSpacing.x1 + 2.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
                ) {
                    val swatch = swatchOf?.invoke(option)
                    if (swatch != null) {
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(swatchShape)
                                .background(swatch, swatchShape)
                                .border(higHairline(), Color.White.copy(alpha = 0.45f), swatchShape),
                        )
                    }
                    Text(
                        text = titleOf(option),
                        style = HigType.caption1.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun FinishSwatchDot(
    finish: SurfaceFinish,
    woodColor: Color,
    accent: Color,
    tertiary: Color,
) {
    val brush = remember(finish, woodColor, accent, tertiary) {
        when (finish) {
            SurfaceFinish.LIQUID -> Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.85f), accent.copy(alpha = 0.65f)),
            )
            SurfaceFinish.TRANSLUCENT -> Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.35f), Color.Gray.copy(alpha = 0.25f)),
            )
            SurfaceFinish.ACRYLIC -> Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.65f), Color(0xFF9EA4B0)),
            )
            SurfaceFinish.FROST -> Brush.linearGradient(
                listOf(Color(0xFFDDE2EC), Color(0xFF8A92A2)),
            )
            SurfaceFinish.PRISM -> Brush.linearGradient(
                listOf(accent, Color.White, tertiary),
            )
            SurfaceFinish.TONAL -> Brush.linearGradient(listOf(accent, accent))
            SurfaceFinish.MATTE -> Brush.linearGradient(listOf(Color(0xFF42454D), Color(0xFF2E3036)))
            SurfaceFinish.BRUSHED -> Brush.horizontalGradient(
                listOf(Color(0xFF6B7079), Color(0xFFD0D4DC), Color(0xFF5D626B)),
            )
            SurfaceFinish.Y2K -> Brush.verticalGradient(
                listOf(Color.White, accent, Color(0xFF1F2229)),
            )
            SurfaceFinish.WOOD -> Brush.linearGradient(listOf(woodColor, woodColor))
            SurfaceFinish.ANODIZED -> Brush.verticalGradient(
                listOf(Color(0xFFB5BAC4), Color(0xFF4F545E)),
            )
            SurfaceFinish.CARBON -> Brush.linearGradient(
                listOf(Color(0xFF3A3F48), Color(0xFF14161A)),
            )
        }
    }
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(brush, CircleShape)
            .border(higHairline(), Color.White.copy(alpha = 0.38f), CircleShape),
    )
}
