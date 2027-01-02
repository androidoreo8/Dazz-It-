package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigSwitch
import app.dazzit.player.ui.hig.higIconMorph
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.sound.toggleSound
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.data.SettingsCategory
import app.dazzit.player.data.StartupPageMode
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.ui.components.SubpageSwipePillBar
import dev.chrisbanes.haze.HazeState
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import app.dazzit.player.ui.theme.formatAnimationSpeed
import java.util.Locale
import kotlin.math.roundToInt

internal enum class RecentLimitKind {
    LOCAL,
    STREAMING,
}

@Composable
internal fun OneUiSettingsCategoryHeader(
    category: SettingsCategory,
    height: androidx.compose.ui.unit.Dp,
) {
    val isCompact = height < 96.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .padding(horizontal = 4.dp, vertical = if (isCompact) 6.dp else 14.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(
            text = category.label,
            style = if (isCompact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun XmbSettingsCategoryBar(
    selectedIndex: Int,
    modifier: Modifier,
    dockBackdrop: HazeState?,
    onSelect: (Int) -> Unit,
) {
    val adaptive = LocalDazzitAdaptive.current
    val iconSize = if (adaptive.isShortWindow && !adaptive.isLandscape) 20.dp else 24.dp
    SubpageSwipePillBar(
        count = SettingsCategory.entries.size,
        selectedIndex = selectedIndex,
        label = { SettingsCategory.entries[it].label },
        tag = { idx -> "settings_cat_$idx" },
        usePrimarySlots = false,
        modifier = modifier,
        dockBackdrop = dockBackdrop,
        onSelect = onSelect,
    ) { idx, tint, selected ->
        Canvas(Modifier.size(iconSize).glassIconShadow()) {
            val sx = size.width / 24f
            val sy = size.height / 24f
            val stroke = Stroke(
                width = (if (selected) 1.75f else 1.65f).dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
            when (idx) {
                SettingsCategory.PLAYER_UI.ordinal -> {
                    listOf(6f, 12f, 18f).forEach { x ->
                        drawLine(tint, Offset(x * sx, 4f * sy), Offset(x * sx, 20f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
                    }
                    drawCircle(tint, radius = 2f * sx, center = Offset(6f * sx, 9f * sy))
                    drawCircle(tint, radius = 2f * sx, center = Offset(12f * sx, 15f * sy))
                    drawCircle(tint, radius = 2f * sx, center = Offset(18f * sx, 10f * sy))
                }
                SettingsCategory.AUDIO_DAC.ordinal -> {
                    // USB Dongle DAC icon (USB-C connector -> flex cable -> DAC body + output jack)
                    drawRoundRect(
                        tint,
                        Offset(1.4f * sx, 10.6f * sy),
                        Size(1.5f * sx, 2.8f * sy),
                        CornerRadius(0.6f * sx),
                        style = stroke,
                    )
                    drawRoundRect(
                        tint,
                        Offset(2.9f * sx, 9.2f * sy),
                        Size(3.9f * sx, 5.6f * sy),
                        CornerRadius(1.2f * sx),
                        style = stroke,
                    )
                    val cable = androidx.compose.ui.graphics.Path().apply {
                        moveTo(6.8f * sx, 12f * sy)
                        cubicTo(8.3f * sx, 10.4f * sy, 9.7f * sx, 13.6f * sy, 11.2f * sx, 12f * sy)
                    }
                    drawPath(cable, tint, style = stroke)
                    drawRoundRect(
                        tint,
                        Offset(11.2f * sx, 7.6f * sy),
                        Size(8.8f * sx, 8.8f * sy),
                        CornerRadius(2.0f * sx),
                        style = stroke,
                    )
                    drawCircle(
                        tint,
                        radius = 1.15f * sx,
                        center = Offset(15.6f * sx, 12f * sy),
                    )
                    drawRoundRect(
                        tint,
                        Offset(20.0f * sx, 9.9f * sy),
                        Size(2.3f * sx, 4.2f * sy),
                        CornerRadius(0.9f * sx),
                        style = stroke,
                    )
                }
                SettingsCategory.LIBRARY_UI.ordinal -> {
                    // Stacked books / bookshelf icon for Library Interface
                    drawRoundRect(tint, Offset(4f * sx, 5f * sy), Size(16f * sx, 4.2f * sy), CornerRadius(1.2f * sx), style = stroke)
                    drawRoundRect(tint, Offset(5.5f * sx, 9.8f * sy), Size(14.5f * sx, 4.2f * sy), CornerRadius(1.2f * sx), style = stroke)
                    drawRoundRect(tint, Offset(3.5f * sx, 14.6f * sy), Size(16.5f * sx, 4.4f * sy), CornerRadius(1.2f * sx), style = stroke)
                    drawLine(tint, Offset(8f * sx, 7.1f * sy), Offset(16f * sx, 7.1f * sy), strokeWidth = stroke.width * 0.7f, cap = StrokeCap.Round)
                    drawLine(tint, Offset(9f * sx, 11.9f * sy), Offset(16f * sx, 11.9f * sy), strokeWidth = stroke.width * 0.7f, cap = StrokeCap.Round)
                }
                SettingsCategory.WIDGETS_UI.ordinal -> {
                    // One wide widget over two small ones
                    drawRoundRect(tint, Offset(3.5f * sx, 4f * sy), Size(17f * sx, 7f * sy), CornerRadius(2f * sx), style = stroke)
                    drawRoundRect(tint, Offset(3.5f * sx, 14f * sy), Size(7f * sx, 6f * sy), CornerRadius(1.8f * sx), style = stroke)
                    drawRoundRect(tint, Offset(13.5f * sx, 14f * sy), Size(7f * sx, 6f * sy), CornerRadius(1.8f * sx), style = stroke)
                }
                SettingsCategory.DSP_PEQ.ordinal -> {
                    // Headphones icon swapped onto DSP/PEQ category
                    val arc = androidx.compose.ui.graphics.Path().apply {
                        moveTo(4f * sx, 14f * sy)
                        lineTo(4f * sx, 12f * sy)
                        cubicTo(4f * sx, 7.6f * sy, 7.6f * sx, 4f * sy, 12f * sx, 4f * sy)
                        cubicTo(16.4f * sx, 4f * sy, 20f * sx, 7.6f * sy, 20f * sx, 12f * sy)
                        lineTo(20f * sx, 14f * sy)
                    }
                    drawPath(arc, tint, style = stroke)
                    drawRoundRect(tint, Offset(3f * sx, 13f * sy), Size(3.5f * sx, 6f * sy), CornerRadius(1.5f * sx), style = stroke)
                    drawRoundRect(tint, Offset(17.5f * sx, 13f * sy), Size(3.5f * sx, 6f * sy), CornerRadius(1.5f * sx), style = stroke)
                }
                SettingsCategory.STREAMING.ordinal -> {
                    drawCircle(tint, 1.7f * sx, Offset(12f * sx, 19f * sy))
                    for (r in listOf(6f, 10f, 14f)) {
                        drawArc(tint, 225f, 90f, false,
                            Offset((12f - r) * sx, (19f - r) * sy),
                            Size(2 * r * sx, 2 * r * sy), style = stroke)
                    }
                }
                else -> {
                    drawCircle(tint, radius = 9f * sx, center = Offset(12f * sx, 12f * sy), style = stroke)
                    drawLine(tint, Offset(12f * sx, 11f * sy), Offset(12f * sx, 16f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
                    drawCircle(tint, radius = 0.9f * sx, center = Offset(12f * sx, 8f * sy))
                }
            }
        }
    }
}

@Composable
internal fun AnimationSpeedSliderCard(
    enabled: Boolean,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.55f,
        animationSpec = motion.tweenSpec(200),
        label = "animSpeedCardAlpha",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface()
            .animateContentSize(animationSpec = motion.springSpec(dampingRatio = 0.86f, baseStiffness = 380f))
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .alpha(contentAlpha),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Speed,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Animation Speed",
                style = HigType.body,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatAnimationSpeed(enabled, speed),
                style = MonoSmStyle,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings_animation_speed_value"),
            )
        }
        HigSlider(
            value = speed.coerceIn(0.4f, 2.0f),
            onValueChange = { raw ->
                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.4f, 2.0f)
                onSpeedChange(snapped)
            },
            enabled = enabled,
            valueRange = 0.4f..2.0f,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 36.dp)
                .testTag("settings_animation_speed_slider"),
        )
    }
}

@Composable
internal fun SelectableOptionCard(
    icon: ImageVector,
    title: String,
    badge: String?,
    selected: Boolean,
    tag: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val higColors = rememberHigColors()
    val bgColor by animateColorAsState(
        targetValue = if (selected) higColors.tertiaryGroupedBackground
        else higColors.secondaryGroupedBackground,
        animationSpec = motion.tweenSpec(200),
        label = "selectableCardBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else Color.Transparent,
        animationSpec = motion.tweenSpec(200),
        label = "selectableCardBorder",
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else higColors.secondaryLabel,
        animationSpec = motion.tweenSpec(200),
        label = "selectableCardTint",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .applePressScale(0.985f)
            .then(
                if (LocalGroupedRows.current) Modifier
                else Modifier
                    .clip(SettingsCardShape)
                    .background(bgColor, SettingsCardShape)
                    .then(
                        if (selected) Modifier.border(1.5.dp, borderColor, SettingsCardShape)
                        else Modifier,
                    ),
            )
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .searchTarget(tag).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = HigType.body,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (badge != null) {
                Text(
                    text = badge.uppercase(),
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HigCheckmark(
            visible = selected,
            size = 16.dp,
        )
    }
}

@Composable
internal fun FadeTargetChip(
    label: String,
    checked: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val higColors = rememberHigColors()
    val bgColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else higColors.tertiaryGroupedBackground,
        animationSpec = motion.tweenSpec(180),
        label = "fadeChipBg",
    )
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = HigSpacing.minTouch)
            .applePressScale(0.95f)
            .clip(SettingsControlShape)
            .background(bgColor, SettingsControlShape)
            .then(
                if (checked) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, SettingsControlShape)
                else Modifier,
            )
            .toggleable(value = checked, role = Role.Checkbox) { onToggle() }
            .padding(horizontal = if (LocalDazzitAdaptive.current.isShortWindow) 8.dp else 12.dp, vertical = 8.dp)
            .searchTarget(tag).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    tag: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    onToggle: (Boolean) -> Unit,
) {
    val higColors = rememberHigColors()
    val sound = LocalInterfaceSound.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .higPressable(onClick = {
                onToggle(!checked)
                sound(toggleSound(!checked))
            }, pressedScale = 0.99f)
            .settingsRowSurface()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .searchTarget(tag).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = higColors.accent, modifier = Modifier.size(22.dp).higIconMorph(checked))
        Column(Modifier.weight(1f)) {
            Text(text = title, style = HigType.body, color = higColors.label)
            if (subtitle != null) {
                Text(text = subtitle, style = HigType.caption1, color = higColors.secondaryLabel)
            }
        }
        HigSwitch(checked = checked, onCheckedChange = onToggle)
    }
}

/** True inside [SettingsGroup], where the group draws the card and its rows stay plain. */
internal val LocalGroupedRows = androidx.compose.runtime.compositionLocalOf { false }

internal val SettingsCardShape: Shape = ContinuousRoundedShape(HigRadius.group)
internal val SettingsControlShape: Shape = ContinuousRoundedShape(HigRadius.control)

/**
 * Shared card surface for settings pages: opaque `secondaryGroupedBackground` with
 * `ContinuousRoundedShape(HigRadius.group)` and no border. Inside [SettingsGroup]
 * rows stay plain so they never draw a second card. Pass `nested = true` for
 * controls or sub-panels placed inside a card (`tertiaryGroupedBackground`).
 */
@Composable
internal fun Modifier.settingsRowSurface(
    nested: Boolean = false,
    shape: Shape = SettingsCardShape,
): Modifier = when {
    nested -> clip(shape).background(rememberHigColors().tertiaryGroupedBackground, shape)
    LocalGroupedRows.current -> this
    else -> clip(shape).background(rememberHigColors().secondaryGroupedBackground, shape)
}

/** Rows that belong together share one card, with a hairline between them. */
@Composable
internal fun SettingsGroup(header: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = rememberHigColors()
    val hairline = app.dazzit.player.ui.hig.higHairline()
    var seams by remember { mutableStateOf(emptyList<Int>()) }
    Column(modifier.fillMaxWidth()) {
        if (header != null) SectionHeader(header, Modifier.searchTarget(header))
        androidx.compose.runtime.CompositionLocalProvider(LocalGroupedRows provides true) {
            androidx.compose.ui.layout.Layout(
                content = content,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SettingsCardShape)
                    .background(colors.secondaryGroupedBackground, SettingsCardShape)
                    .drawWithContent {
                        drawContent()
                        seams.forEach { y ->
                            drawLine(
                                colors.separator,
                                Offset(50.dp.toPx(), y.toFloat()),
                                Offset(size.width, y.toFloat()),
                                hairline.toPx(),
                            )
                        }
                    },
            ) { measurables, constraints ->
                val rows = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
                layout(constraints.maxWidth, rows.sumOf { it.height }) {
                    var y = 0
                    val found = mutableListOf<Int>()
                    rows.forEach { row ->
                        if (row.height > 0 && y > 0) found += y
                        row.place(0, y)
                        y += row.height
                    }
                    if (seams != found) seams = found
                }
            }
        }
    }
}

/** One row that shows the current choice and opens the rest on its own sheet. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSubmenuGroupCard(
    title: String,
    valueBadge: String,
    icon: ImageVector,
    expanded: Boolean,
    tag: String,
    onClick: () -> Unit,
    groupRows: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    SettingsNavRow(icon = icon, title = title, value = valueBadge, onClick = onClick, tag = tag)
    if (!expanded) return
    app.dazzit.player.ui.hig.HigSheet(
        onDismissRequest = onClick,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            LocalGroupedRows provides false,
            app.dazzit.player.ui.hig.LocalListSectionInset provides 0.dp,
        ) {
            val scroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .dapScroll(scroll)
                    .verticalScroll(scroll)
                    .padding(horizontal = LocalDazzitAdaptive.current.horizontalPadding)
                    .padding(bottom = HigSpacing.x3),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Text(
                    text = title,
                    style = HigType.title2,
                    color = rememberHigColors().label,
                    modifier = Modifier.searchTarget("sheet:" + tag.removePrefix("settings_group_")).padding(horizontal = HigSpacing.half, vertical = HigSpacing.x1),
                )
                if (groupRows) SettingsGroup(null) { content() } else content()
            }
        }
    }
}

@Composable
internal fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    val higColors = rememberHigColors()
    Text(
        text = title.uppercase(Locale.US),
        style = HigType.footnote,
        color = higColors.secondaryLabel,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
internal fun FactLine(label: String, value: String) {
    if (LocalGroupedRows.current || value.length > 22 || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f) {
        Column(
            modifier = Modifier.fillMaxWidth().then(
                if (LocalGroupedRows.current) Modifier.padding(horizontal = 16.dp, vertical = 10.dp) else Modifier,
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = HigType.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MonoMdStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = HigType.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false).padding(end = 12.dp),
            )
            Text(
                text = value,
                style = MonoMdStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit,
    tag: String,
) {
    val higColors = rememberHigColors()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .higPressable(onClick = onClick, pressedScale = 0.99f)
            .settingsRowSurface()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .searchTarget(tag).testTag(tag),
    ) {
        val stackVertically = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f ||
            maxWidth < 320.dp || (maxWidth < 410.dp && title.length + value.length > 22) || value.length > 16
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = higColors.accent,
                modifier = Modifier.size(22.dp),
            )
            if (stackVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = HigType.body,
                        color = higColors.label,
                    )
                    if (value.isNotBlank()) {
                        Text(
                            text = value,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    text = title,
                    style = HigType.body,
                    color = higColors.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = value,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun PlayerNavTargetRow(
    selected: PlayerNavButtonTarget,
    onSelect: (PlayerNavButtonTarget) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selected != PlayerNavButtonTarget.OFF) {
                PlayerNavTargetIcon(
                    target = selected,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Home button",
                    style = HigType.body,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (selected == PlayerNavButtonTarget.OFF) "Hidden on player screens"
                    else "Opens ${selected.title} with its matching icon",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PlayerNavButtonTarget.entries.forEach { target ->
                val isSelected = target == selected
                val higColors = rememberHigColors()
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else higColors.tertiaryGroupedBackground,
                    animationSpec = motion.tweenSpec(180),
                    label = "playerNavChipBg",
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .applePressScale(0.95f)
                        .clip(SettingsControlShape)
                        .background(bgColor, SettingsControlShape)
                        .then(
                            if (isSelected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, SettingsControlShape)
                            else Modifier,
                        )
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(target) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("settings_player_nav_${target.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = target.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun UiSoundOutputChannelRow(
    title: String,
    selected: UiSoundOutputChannel,
    tagPrefix: String,
    onSelect: (UiSoundOutputChannel) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .settingsRowSurface()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.VolumeUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = title,
                style = HigType.body,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = selected.badge,
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UiSoundOutputChannel.entries.forEach { channel ->
                val isSelected = channel == selected
                val higColors = rememberHigColors()
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else higColors.tertiaryGroupedBackground,
                    animationSpec = motion.tweenSpec(180),
                    label = "${tagPrefix}_bg_${channel.name}",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .defaultMinSize(minHeight = 48.dp)
                        .applePressScale(0.95f)
                        .clip(SettingsControlShape)
                        .background(bgColor, SettingsControlShape)
                        .then(
                            if (isSelected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, SettingsControlShape)
                            else Modifier,
                        )
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(channel) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("${tagPrefix}_${channel.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = channel.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StartupPageRow(
    selected: StartupPageMode,
    onSelect: (StartupPageMode) -> Unit,
    place: String? = null,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .settingsRowSurface()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Apps,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Start page",
                style = HigType.body,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StartupPageMode.entries.forEach { mode ->
                val isSelected = mode == selected
                val higColors = rememberHigColors()
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else higColors.tertiaryGroupedBackground,
                    animationSpec = motion.tweenSpec(180),
                    label = "startupChipBg_${mode.name}",
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = HigSpacing.minTouch)
                        .applePressScale(0.95f)
                        .clip(SettingsControlShape)
                        .background(bgColor, SettingsControlShape)
                        .then(
                            if (isSelected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, SettingsControlShape)
                            else Modifier,
                        )
                        .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(mode) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("settings_startup_page_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (mode == StartupPageMode.LIBRARY_PLACE && isSelected && !place.isNullOrBlank()) place else mode.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun UiSizeSettingsRow(
    selected: app.dazzit.player.ui.theme.UiSizeMode?,
    onSelect: (app.dazzit.player.ui.theme.UiSizeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val adaptive = LocalDazzitAdaptive.current
    val resolved = app.dazzit.player.ui.theme.resolveUiSizeMode(
        selected,
        adaptive.widthDp.value.roundToInt(),
        adaptive.heightDp.value.roundToInt(),
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .searchTarget("settings_ui_size")
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("settings_ui_size"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Size",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        app.dazzit.player.ui.hig.HigSegmentedControl(
            options = app.dazzit.player.ui.theme.UiSizeMode.entries.map { it.label },
            selectedIndex = resolved.ordinal,
            onSelect = { onSelect(app.dazzit.player.ui.theme.UiSizeMode.entries[it]) },
        )
        Text(
            text = "Scales text, icons and rows in wheel lists and the player.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun DapSettingsRow() {
    val open = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    SettingsNavRow(Icons.Outlined.Tune, "DAP controls", "Buttons & Home", { open.value = true }, "settings_dap")
    if (open.value) app.dazzit.player.dap.DapSettings { open.value = false }
}

@Composable
internal fun PerformanceSwitch() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state = PlayerControls.performance(context)
    SettingsSwitchRow(Icons.Outlined.SlowMotionVideo, "Performance mode", state.value, "settings_performance") {
        state.value = it
        PlayerControls.prefs(context).edit().putBoolean("performance", it).apply()
    }
}

/**
 * Non-blocking right-edge scroll indicator paired with generous right-side slider padding
 * so thumb-scrolling on the right margin scrolls smoothly without accidentally dragging sliders
 * or blocking taps on switches and rows.
 */
@Composable
internal fun SettingsRightEdgeScrollRail(
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val showIndicator = listState.isScrollInProgress
    val pillAlpha by animateFloatAsState(
        targetValue = if (showIndicator) 0.34f else 0f,
        animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
        label = "settingsRightEdgeScrollAlpha",
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(end = 5.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(64.dp)
                .clip(CircleShape)
                .graphicsLayer { alpha = pillAlpha }
                .background(MaterialTheme.colorScheme.onSurface),
        )
    }
}
