package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.ArcLibraryConfig
import app.dazzit.player.data.ArtResolution
import app.dazzit.player.data.BookSpreadConfig
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.CardGradientStyle
import app.dazzit.player.data.ClusterConfig
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.DoorFlipConfig
import app.dazzit.player.data.Wall3DConfig
import app.dazzit.player.data.Wall3DOrientation
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun ExpandableLibraryThemeCard(
    icon: ImageVector,
    title: String,
    badge: String?,
    selected: Boolean,
    expanded: Boolean,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motion.springSpec(dampingRatio = 0.88f, baseStiffness = 320f),
        label = "libThemeChevron_$tag",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = motion.tweenSpec(200),
        label = "libThemeBg_$tag",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        animationSpec = motion.tweenSpec(200),
        label = "libThemeBorder_$tag",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .applePressScale(0.985f)
                .clip(RoundedCornerShape(14.dp))
                .background(bgColor)
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(14.dp),
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (badge != null) {
                    Text(
                        text = badge.uppercase(),
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(22.dp)
                    .rotate(chevronRot),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = motion.expandVerticalEnter(280),
            exit = motion.shrinkVerticalExit(220),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 2.dp, bottom = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArcCustomizationPanel(
    selectedVariant: DefaultLibraryStyle,
    config: ArcLibraryConfig,
    onSelectVariant: (DefaultLibraryStyle) -> Unit,
    onUpdateConfig: (ArcLibraryConfig) -> Unit,
    onReset: () -> Unit,
) {
    PanelSubLabel("Variants")
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DefaultLibraryStyle.entries.forEach { variant ->
            CompactChoiceChip(
                label = variant.title,
                selected = selectedVariant == variant,
                tag = "settings_default_variant_${variant.name.lowercase()}",
                onClick = { onSelectVariant(variant) },
            )
        }
    }

    PanelSubLabel("Geometry")
    ConfigFloatSlider(
        label = "Curvature",
        valueText = String.format(Locale.US, "%.2f×", config.curvature),
        value = config.curvature,
        range = 0.25f..2.20f,
        step = 0.05f,
        tag = "arc_curvature_slider",
        onValueChange = { onUpdateConfig(config.copy(curvature = it)) },
    )
    ConfigFloatSlider(
        label = "X Position",
        valueText = "${config.offsetXDp.roundToInt()}dp",
        value = config.offsetXDp,
        range = -80f..80f,
        step = 2f,
        tag = "arc_offset_x_slider",
        onValueChange = { onUpdateConfig(config.copy(offsetXDp = it)) },
    )
    ConfigFloatSlider(
        label = "Y Position",
        valueText = "${config.offsetYDp.roundToInt()}dp",
        value = config.offsetYDp,
        range = -80f..80f,
        step = 2f,
        tag = "arc_offset_y_slider",
        onValueChange = { onUpdateConfig(config.copy(offsetYDp = it)) },
    )
    ConfigFloatSlider(
        label = "Horizontal Reach",
        valueText = String.format(Locale.US, "%.2f×", config.horizontalReach),
        value = config.horizontalReach,
        range = 0.45f..1.85f,
        step = 0.05f,
        tag = "arc_horizontal_reach_slider",
        onValueChange = { onUpdateConfig(config.copy(horizontalReach = it)) },
    )
    ConfigFloatSlider(
        label = "Vertical Spacing",
        valueText = String.format(Locale.US, "%.2f×", config.verticalSpacing),
        value = config.verticalSpacing,
        range = 0.55f..1.75f,
        step = 0.05f,
        tag = "arc_vertical_spacing_slider",
        onValueChange = { onUpdateConfig(config.copy(verticalSpacing = it)) },
    )

    PanelSubLabel("Cards & Focus")
    ConfigFloatSlider(
        label = "Card Size",
        valueText = String.format(Locale.US, "%.2f×", config.cardScale),
        value = config.cardScale,
        range = 0.65f..1.45f,
        step = 0.05f,
        tag = "arc_card_scale_slider",
        onValueChange = { onUpdateConfig(config.copy(cardScale = it)) },
    )
    ConfigFloatSlider(
        label = "Card Width",
        valueText = "${config.cardWidthDp.roundToInt()}dp",
        value = config.cardWidthDp,
        range = 170f..380f,
        step = 4f,
        tag = "arc_card_width_slider",
        onValueChange = { onUpdateConfig(config.copy(cardWidthDp = it)) },
    )
    ConfigFloatSlider(
        label = "Card Length",
        valueText = "${config.cardLengthDp.roundToInt()}dp",
        value = config.cardLengthDp,
        range = 80f..250f,
        step = 4f,
        tag = "arc_card_length_slider",
        onValueChange = { onUpdateConfig(config.copy(cardLengthDp = it)) },
    )
    ConfigFloatSlider(
        label = "Selected Size",
        valueText = String.format(Locale.US, "%.2f×", config.focusScale),
        value = config.focusScale,
        range = 0.85f..1.45f,
        step = 0.02f,
        tag = "arc_focus_scale_slider",
        onValueChange = { onUpdateConfig(config.copy(focusScale = it)) },
    )
    ConfigFloatSlider(
        label = "Selected Depth",
        valueText = "${config.focusDepthDp.roundToInt()}dp",
        value = config.focusDepthDp,
        range = 0f..36f,
        step = 1f,
        tag = "arc_focus_depth_slider",
        onValueChange = { onUpdateConfig(config.copy(focusDepthDp = it)) },
    )
    ConfigFloatSlider(
        label = "Swipe Sensitivity",
        valueText = String.format(Locale.US, "%.2f×", config.swipeSensitivity),
        value = config.swipeSensitivity,
        range = 0.25f..1.80f,
        step = 0.05f,
        tag = "arc_sensitivity_slider",
        onValueChange = { onUpdateConfig(config.copy(swipeSensitivity = it)) },
    )

    GradientPickerSection(
        selected = config.gradientStyle,
        prefixTag = "arc_grad",
        onSelect = { onUpdateConfig(config.copy(gradientStyle = it)) },
    )
    ArtResolutionPickerSection(
        selected = config.artResolution,
        prefixTag = "arc_res",
        onSelect = { onUpdateConfig(config.copy(artResolution = it)) },
    )

    CompactToggleRow(
        label = "Show Arc Path",
        checked = config.showArcPath,
        tag = "arc_show_path_toggle",
        onToggle = { onUpdateConfig(config.copy(showArcPath = it)) },
    )
    CompactToggleRow(
        label = "Background Guide Arcs",
        checked = config.showBackgroundGuideArcs,
        tag = "library_studio_bg_guide_arcs_toggle",
        onToggle = { onUpdateConfig(config.copy(showBackgroundGuideArcs = it)) },
    )
    CompactToggleRow(
        label = "Show Glow",
        checked = config.showGlow,
        tag = "arc_show_glow_toggle",
        onToggle = { onUpdateConfig(config.copy(showGlow = it)) },
    )
    ResetConfigButton(tag = "arc_reset_button", onClick = onReset)
}

@Composable
internal fun CardDeckCustomizationPanel(
    config: CardDeckConfig,
    onUpdateConfig: (CardDeckConfig) -> Unit,
    onReset: () -> Unit,
) {
    ConfigFloatSlider(
        label = "Card Width",
        valueText = "${config.cardWidthDp.roundToInt()}dp",
        value = config.cardWidthDp,
        range = 180f..360f,
        step = 4f,
        tag = "deck_width_slider",
        onValueChange = { onUpdateConfig(config.copy(cardWidthDp = it)) },
    )
    ConfigFloatSlider(
        label = "Card Length",
        valueText = "${config.cardHeightDp.roundToInt()}dp",
        value = config.cardHeightDp,
        range = 220f..480f,
        step = 4f,
        tag = "deck_height_slider",
        onValueChange = { onUpdateConfig(config.copy(cardHeightDp = it)) },
    )
    ConfigIntSlider(
        label = "Stack Layers",
        value = config.stackLayers,
        range = 1..14,
        tag = "deck_layers_slider",
        onValueChange = { onUpdateConfig(config.copy(stackLayers = it)) },
    )
    ConfigFloatSlider(
        label = "Stack Spread",
        valueText = String.format(Locale.US, "%.2f×", config.stackSpread),
        value = config.stackSpread,
        range = 0.4f..2.0f,
        step = 0.05f,
        tag = "deck_spread_slider",
        onValueChange = { onUpdateConfig(config.copy(stackSpread = it)) },
    )
    ConfigFloatSlider(
        label = "Swipe Sensitivity",
        valueText = String.format(Locale.US, "%.2f×", config.throwSensitivity),
        value = config.throwSensitivity,
        range = 0.25f..1.80f,
        step = 0.05f,
        tag = "deck_sensitivity_slider",
        onValueChange = { onUpdateConfig(config.copy(throwSensitivity = it)) },
    )
    GradientPickerSection(
        selected = config.gradientStyle,
        prefixTag = "deck_grad",
        onSelect = { onUpdateConfig(config.copy(gradientStyle = it)) },
    )
    ArtResolutionPickerSection(
        selected = config.artResolution,
        prefixTag = "deck_res",
        onSelect = { onUpdateConfig(config.copy(artResolution = it)) },
    )
    CompactToggleRow(
        label = "Show Glow",
        checked = config.showGlow,
        tag = "deck_show_glow_toggle",
        onToggle = { onUpdateConfig(config.copy(showGlow = it)) },
    )
    ResetConfigButton(tag = "deck_reset_button", onClick = onReset)
}

@Composable
internal fun ClusterCustomizationPanel(
    config: ClusterConfig,
    onUpdateConfig: (ClusterConfig) -> Unit,
    onReset: () -> Unit,
) {
    ConfigFloatSlider(
        label = "Orb Size",
        valueText = "${config.nodeSizeDp.roundToInt()}dp",
        value = config.nodeSizeDp,
        range = 72f..190f,
        step = 4f,
        tag = "cluster_size_slider",
        onValueChange = { onUpdateConfig(config.copy(nodeSizeDp = it)) },
    )
    ConfigFloatSlider(
        label = "Spacing",
        valueText = String.format(Locale.US, "%.2f×", config.hexSpacing),
        value = config.hexSpacing,
        range = 0.65f..1.55f,
        step = 0.05f,
        tag = "cluster_spacing_slider",
        onValueChange = { onUpdateConfig(config.copy(hexSpacing = it)) },
    )
    CompactToggleRow(
        label = "Pinch Zoom",
        checked = config.zoomEnabled,
        tag = "cluster_zoom_enabled_toggle",
        onToggle = { onUpdateConfig(config.copy(zoomEnabled = it)) },
    )
    if (config.zoomEnabled) {
        ConfigFloatSlider(
            label = "Min Zoom",
            valueText = String.format(Locale.US, "%.2f×", config.minZoom),
            value = config.minZoom,
            range = 0.30f..1.00f,
            step = 0.05f,
            tag = "cluster_min_zoom_slider",
            onValueChange = { onUpdateConfig(config.copy(minZoom = it).clamped()) },
        )
        ConfigFloatSlider(
            label = "Max Zoom",
            valueText = String.format(Locale.US, "%.2f×", config.maxZoom),
            value = config.maxZoom,
            range = 1.05f..3.00f,
            step = 0.05f,
            tag = "cluster_max_zoom_slider",
            onValueChange = { onUpdateConfig(config.copy(maxZoom = it).clamped()) },
        )
    }
    ConfigFloatSlider(
        label = "Fisheye",
        valueText = String.format(Locale.US, "%.2f×", config.fisheyeStrength),
        value = config.fisheyeStrength,
        range = 0f..1.80f,
        step = 0.05f,
        tag = "cluster_fisheye_slider",
        onValueChange = { onUpdateConfig(config.copy(fisheyeStrength = it)) },
    )
    ConfigFloatSlider(
        label = "Swipe Sensitivity",
        valueText = String.format(Locale.US, "%.2f×", config.swipeSensitivity),
        value = config.swipeSensitivity,
        range = 0.25f..1.80f,
        step = 0.05f,
        tag = "cluster_sensitivity_slider",
        onValueChange = { onUpdateConfig(config.copy(swipeSensitivity = it)) },
    )
    GradientPickerSection(
        selected = config.gradientStyle,
        prefixTag = "cluster_grad",
        onSelect = { onUpdateConfig(config.copy(gradientStyle = it)) },
    )
    ArtResolutionPickerSection(
        selected = config.artResolution,
        prefixTag = "cluster_res",
        onSelect = { onUpdateConfig(config.copy(artResolution = it)) },
    )
    CompactToggleRow(
        label = "Show Glow",
        checked = config.showGlow,
        tag = "cluster_show_glow_toggle",
        onToggle = { onUpdateConfig(config.copy(showGlow = it)) },
    )
    ResetConfigButton(tag = "cluster_reset_button", onClick = onReset)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DoorFlipCustomizationPanel(
    config: DoorFlipConfig,
    onUpdateConfig: (DoorFlipConfig) -> Unit,
    onReset: () -> Unit,
) {
    PanelSubLabel("Scroll Mode")
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompactChoiceChip(
            label = "Continuous",
            selected = config.continuousScroll,
            tag = "door_scroll_continuous",
            onClick = { onUpdateConfig(config.copy(continuousScroll = true)) },
        )
        CompactChoiceChip(
            label = "One Door",
            selected = !config.continuousScroll,
            tag = "door_scroll_one_door",
            onClick = { onUpdateConfig(config.copy(continuousScroll = false)) },
        )
    }

    ConfigFloatSlider(
        label = "Door Width",
        valueText = "${config.doorWidthDp.roundToInt()}dp",
        value = config.doorWidthDp,
        range = 200f..380f,
        step = 4f,
        tag = "door_width_slider",
        onValueChange = { onUpdateConfig(config.copy(doorWidthDp = it)) },
    )
    ConfigFloatSlider(
        label = "Door Height",
        valueText = "${config.doorHeightDp.roundToInt()}dp",
        value = config.doorHeightDp,
        range = 260f..520f,
        step = 4f,
        tag = "door_height_slider",
        onValueChange = { onUpdateConfig(config.copy(doorHeightDp = it)) },
    )
    ConfigIntSlider(
        label = "Hallway Depth",
        value = config.hallwayDepth,
        range = 2..7,
        tag = "door_depth_slider",
        onValueChange = { onUpdateConfig(config.copy(hallwayDepth = it)) },
    )
    ConfigFloatSlider(
        label = "Door Weight",
        valueText = String.format(Locale.US, "%.2f×", config.doorWeight),
        value = config.doorWeight,
        range = 0.50f..2.00f,
        step = 0.05f,
        tag = "door_weight_slider",
        onValueChange = { onUpdateConfig(config.copy(doorWeight = it)) },
    )
    ConfigFloatSlider(
        label = "Swipe Sensitivity",
        valueText = String.format(Locale.US, "%.2f×", config.swipeSensitivity),
        value = config.swipeSensitivity,
        range = 0.25f..1.80f,
        step = 0.05f,
        tag = "door_sensitivity_slider",
        onValueChange = { onUpdateConfig(config.copy(swipeSensitivity = it)) },
    )
    CompactToggleRow(
        label = "Camera Shake",
        checked = config.cameraShake,
        tag = "door_camera_shake_toggle",
        onToggle = { onUpdateConfig(config.copy(cameraShake = it)) },
    )
    if (config.cameraShake) {
        ConfigFloatSlider(
            label = "Shake Amount",
            valueText = String.format(Locale.US, "%.2f×", config.shakeIntensity),
            value = config.shakeIntensity,
            range = 0.20f..2.00f,
            step = 0.05f,
            tag = "door_shake_amount_slider",
            onValueChange = { onUpdateConfig(config.copy(shakeIntensity = it)) },
        )
    }
    CompactToggleRow(
        label = "Hallway Lines",
        checked = config.showHallwayLines,
        tag = "door_hallway_lines_toggle",
        onToggle = { onUpdateConfig(config.copy(showHallwayLines = it)) },
    )
    GradientPickerSection(
        selected = config.gradientStyle,
        prefixTag = "door_grad",
        onSelect = { onUpdateConfig(config.copy(gradientStyle = it)) },
    )
    ArtResolutionPickerSection(
        selected = config.artResolution,
        prefixTag = "door_res",
        onSelect = { onUpdateConfig(config.copy(artResolution = it)) },
    )
    ResetConfigButton(tag = "door_reset_button", onClick = onReset)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Wall3DCustomizationPanel(
    config: Wall3DConfig,
    onUpdateConfig: (Wall3DConfig) -> Unit,
    onReset: () -> Unit,
) {
    PanelSubLabel("Orientation & Scroll")
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Wall3DOrientation.entries.forEach { mode ->
            CompactChoiceChip(
                label = mode.title,
                selected = config.orientation == mode,
                tag = "wall_orientation_${mode.name.lowercase()}",
                onClick = { onUpdateConfig(config.copy(orientation = mode)) },
            )
        }
    }
    ConfigIntSlider(
        label = "Visible Rows",
        value = config.rows,
        range = 1..8,
        tag = "wall_rows_slider",
        onValueChange = { onUpdateConfig(config.copy(rows = it)) },
    )
    ConfigIntSlider(
        label = "Columns",
        value = config.columns,
        range = 2..12,
        tag = "wall_columns_slider",
        onValueChange = { onUpdateConfig(config.copy(columns = it)) },
    )
    ConfigFloatSlider(
        label = "Track Spacing",
        valueText = String.format(Locale.US, "%.2f×", config.tileSpacing),
        value = config.tileSpacing,
        range = 1.04f..1.85f,
        step = 0.02f,
        tag = "wall_tile_spacing_slider",
        onValueChange = { onUpdateConfig(config.copy(tileSpacing = it)) },
    )
    ConfigFloatSlider(
        label = "Tile Size",
        valueText = "${config.tileSizeDp.roundToInt()}dp",
        value = config.tileSizeDp,
        range = 56f..148f,
        step = 2f,
        tag = "wall_tile_size_slider",
        onValueChange = { onUpdateConfig(config.copy(tileSizeDp = it)) },
    )
    ConfigFloatSlider(
        label = "Min Zoom",
        valueText = String.format(Locale.US, "%.2f×", config.minZoom),
        value = config.minZoom,
        range = 0.25f..1.00f,
        step = 0.05f,
        tag = "wall_min_zoom_slider",
        onValueChange = { onUpdateConfig(config.copy(minZoom = it).clamped()) },
    )
    ConfigFloatSlider(
        label = "Max Zoom",
        valueText = String.format(Locale.US, "%.2f×", config.maxZoom),
        value = config.maxZoom,
        range = 1.10f..3.50f,
        step = 0.05f,
        tag = "wall_max_zoom_slider",
        onValueChange = { onUpdateConfig(config.copy(maxZoom = it).clamped()) },
    )
    ConfigFloatSlider(
        label = "Resting Skew",
        valueText = "${config.restingSkewDeg.roundToInt()}°",
        value = config.restingSkewDeg,
        range = 0f..32f,
        step = 1f,
        tag = "wall_resting_skew_slider",
        onValueChange = { onUpdateConfig(config.copy(restingSkewDeg = it)) },
    )
    ConfigFloatSlider(
        label = "Skew Tilt",
        valueText = String.format(Locale.US, "%.2f×", config.skewIntensity),
        value = config.skewIntensity,
        range = 0f..1.80f,
        step = 0.05f,
        tag = "wall_skew_slider",
        onValueChange = { onUpdateConfig(config.copy(skewIntensity = it)) },
    )
    ConfigFloatSlider(
        label = "Swipe Sensitivity",
        valueText = String.format(Locale.US, "%.2f×", config.swipeSensitivity),
        value = config.swipeSensitivity,
        range = 0.25f..1.80f,
        step = 0.05f,
        tag = "wall_sensitivity_slider",
        onValueChange = { onUpdateConfig(config.copy(swipeSensitivity = it)) },
    )
    CompactToggleRow(
        label = "Left Details Panel",
        checked = config.showDetailsPanel,
        tag = "wall_details_panel_toggle",
        onToggle = { onUpdateConfig(config.copy(showDetailsPanel = it)) },
    )
    CompactToggleRow(
        label = "Floor Reflection",
        checked = config.showFloorReflection,
        tag = "wall_floor_reflection_toggle",
        onToggle = { onUpdateConfig(config.copy(showFloorReflection = it)) },
    )
    CompactToggleRow(
        label = "Camera Shake",
        checked = config.cameraShake,
        tag = "wall_camera_shake_toggle",
        onToggle = { onUpdateConfig(config.copy(cameraShake = it)) },
    )
    if (config.cameraShake) {
        ConfigFloatSlider(
            label = "Shake Amount",
            valueText = String.format(Locale.US, "%.2f×", config.shakeIntensity),
            value = config.shakeIntensity,
            range = 0.20f..2.00f,
            step = 0.05f,
            tag = "wall_shake_amount_slider",
            onValueChange = { onUpdateConfig(config.copy(shakeIntensity = it)) },
        )
    }
    GradientPickerSection(
        selected = config.gradientStyle,
        prefixTag = "wall_grad",
        onSelect = { onUpdateConfig(config.copy(gradientStyle = it)) },
    )
    ArtResolutionPickerSection(
        selected = config.artResolution,
        prefixTag = "wall_res",
        onSelect = { onUpdateConfig(config.copy(artResolution = it)) },
    )
    ResetConfigButton(tag = "wall_reset_button", onClick = onReset)
}

@Composable
internal fun CoverFlowCustomizationPanel(
    config: CoverFlowConfig,
    onUpdateConfig: (CoverFlowConfig) -> Unit,
    onReset: () -> Unit,
) {
    ConfigFloatSlider(
        label = "Cover Size",
        valueText = "${config.coverSizeDp.roundToInt()}dp",
        value = config.coverSizeDp,
        range = 120f..340f,
        step = 4f,
        tag = "coverflow_size_slider",
        onValueChange = { onUpdateConfig(config.copy(coverSizeDp = it)) },
    )
    ConfigFloatSlider(
        label = "Side Tilt",
        valueText = "${config.sideTiltDeg.roundToInt()}°",
        value = config.sideTiltDeg,
        range = 20f..75f,
        step = 1f,
        tag = "coverflow_tilt_slider",
        onValueChange = { onUpdateConfig(config.copy(sideTiltDeg = it)) },
    )
    ConfigFloatSlider(
        label = "Side Spacing",
        valueText = String.format(Locale.US, "%.2f×", config.sideSpacing),
        value = config.sideSpacing,
        range = 0.65f..1.55f,
        step = 0.05f,
        tag = "coverflow_spacing_slider",
        onValueChange = { onUpdateConfig(config.copy(sideSpacing = it)) },
    )
    ConfigFloatSlider(
        label = "Swipe Sensitivity",
        valueText = String.format(Locale.US, "%.2f×", config.swipeSensitivity),
        value = config.swipeSensitivity,
        range = 0.25f..1.80f,
        step = 0.05f,
        tag = "coverflow_sensitivity_slider",
        onValueChange = { onUpdateConfig(config.copy(swipeSensitivity = it)) },
    )
    CompactToggleRow(
        label = "Floor Reflection",
        checked = config.showReflection,
        tag = "coverflow_reflection_toggle",
        onToggle = { onUpdateConfig(config.copy(showReflection = it)) },
    )
    if (config.showReflection) {
        ConfigFloatSlider(
            label = "Reflection Opacity",
            valueText = "${(config.reflectionAlpha * 100f).roundToInt()}%",
            value = config.reflectionAlpha,
            range = 0.05f..0.70f,
            step = 0.05f,
            tag = "coverflow_reflection_alpha_slider",
            onValueChange = { onUpdateConfig(config.copy(reflectionAlpha = it)) },
        )
    }
    CompactToggleRow(
        label = "Track Metadata",
        checked = config.showTrackMetadata,
        tag = "coverflow_metadata_toggle",
        onToggle = { onUpdateConfig(config.copy(showTrackMetadata = it)) },
    )
    CompactToggleRow(
        label = "Show Glow",
        checked = config.showGlow,
        tag = "coverflow_glow_toggle",
        onToggle = { onUpdateConfig(config.copy(showGlow = it)) },
    )
    GradientPickerSection(
        selected = config.gradientStyle,
        prefixTag = "coverflow_grad",
        onSelect = { onUpdateConfig(config.copy(gradientStyle = it)) },
    )
    ArtResolutionPickerSection(
        selected = config.artResolution,
        prefixTag = "coverflow_res",
        onSelect = { onUpdateConfig(config.copy(artResolution = it)) },
    )
    ResetConfigButton(tag = "coverflow_reset_button", onClick = onReset)
}

@Composable
fun BookSpreadCustomizationPanel(
    config: BookSpreadConfig,
    onUpdateConfig: (BookSpreadConfig) -> Unit,
    onReset: () -> Unit,
) {
    ConfigFloatSlider(
        label = "Turn Speed",
        valueText = String.format(Locale.US, "%.2f×", config.pageTurnSpeed),
        value = config.pageTurnSpeed,
        range = 0.65f..1.45f,
        step = 0.05f,
        tag = "book_turn_speed_slider",
        onValueChange = { onUpdateConfig(config.copy(pageTurnSpeed = it)) },
    )
    ConfigFloatSlider(
        label = "Page Zoom",
        valueText = String.format(Locale.US, "%.2f×", config.zoomDepth),
        value = config.zoomDepth,
        range = 1.06f..1.34f,
        step = 0.02f,
        tag = "book_zoom_depth_slider",
        onValueChange = { onUpdateConfig(config.copy(zoomDepth = it)) },
    )
    CompactToggleRow(
        label = "Page Numbers",
        checked = config.showTrackNumber,
        tag = "book_page_numbers_toggle",
        onToggle = { onUpdateConfig(config.copy(showTrackNumber = it)) },
    )
    GradientPickerSection(
        selected = config.gradientStyle,
        prefixTag = "book_grad",
        onSelect = { onUpdateConfig(config.copy(gradientStyle = it)) },
    )
    ArtResolutionPickerSection(
        selected = config.artResolution,
        prefixTag = "book_res",
        onSelect = { onUpdateConfig(config.copy(artResolution = it)) },
    )
    ResetConfigButton(tag = "book_reset_button", onClick = onReset)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GradientPickerSection(
    selected: CardGradientStyle,
    prefixTag: String,
    onSelect: (CardGradientStyle) -> Unit,
) {
    PanelSubLabel("Gradient")
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CardGradientStyle.entries.forEach { grad ->
            CompactChoiceChip(
                label = grad.title,
                selected = selected == grad,
                tag = "${prefixTag}_${grad.name.lowercase()}",
                onClick = { onSelect(grad) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtResolutionPickerSection(
    selected: ArtResolution,
    prefixTag: String,
    onSelect: (ArtResolution) -> Unit,
) {
    PanelSubLabel("Art Resolution")
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ArtResolution.entries.forEach { res ->
            CompactChoiceChip(
                label = res.title,
                selected = selected == res,
                tag = "${prefixTag}_${res.name.lowercase()}",
                onClick = { onSelect(res) },
            )
        }
    }
}

@Composable
private fun PanelSubLabel(text: String) {
    Text(
        text = text,
        style = MonoSmStyle,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun CompactChoiceChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val bg by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else MaterialTheme.colorScheme.surfaceContainer,
        animationSpec = motion.tweenSpec(180),
        label = "choiceBg_$tag",
    )
    val border by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        animationSpec = motion.tweenSpec(180),
        label = "choiceBorder_$tag",
    )
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minHeight = 38.dp)
            .applePressScale(0.95f)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ConfigFloatSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    tag: String,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueText,
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = { raw ->
                val snapped = ((raw / step).roundToInt() * step).coerceIn(range.start, range.endInclusive)
                onValueChange(snapped)
            },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag),
        )
    }
}

@Composable
private fun ConfigIntSlider(
    label: String,
    value: Int,
    range: IntRange,
    tag: String,
    onValueChange: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "$value",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.coerceIn(range.first, range.last).toFloat(),
            onValueChange = { raw ->
                onValueChange(raw.roundToInt().coerceIn(range.first, range.last))
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag),
        )
    }
}

@Composable
private fun CompactToggleRow(
    label: String,
    checked: Boolean,
    tag: String,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onToggle(!checked) }
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}

@Composable
private fun ResetConfigButton(
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .applePressScale(0.97f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.RestartAlt,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = "  Reset to Defaults",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
