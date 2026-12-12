package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DoorSliding
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TableRows
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.formatFadeSeconds
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchPrimaryNavIcon
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle

private enum class SettingsCategory(val label: String) {
    PLAYER_UI("Player UI"),
    AUDIO_DAC("Audio"),
    LIBRARY_UI("Library Interface"),
    DSP_PEQ("DSP"),
    ADVANCED("Advanced"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: DazzitUiState,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onAddFiles: () -> Unit,
    onSelectLibraryTheme: (LibraryTheme) -> Unit,
    onSelectDefaultLibraryStyle: (DefaultLibraryStyle) -> Unit,
    onSelectSeekbarStyle: (SeekbarStyle) -> Unit,
    onSelectPlaySwipeUp: (PlaySwipeAction) -> Unit,
    onSelectPlaySwipeDown: (PlaySwipeAction) -> Unit,
    onSelectModeSwipeLeft: (ModeSwipeAction) -> Unit,
    onSelectModeSwipeRight: (ModeSwipeAction) -> Unit,
    onSetControlsFadeSeconds: (Int) -> Unit,
    onSetFadeSeekbar: (Boolean) -> Unit,
    onSetFadeBottomButtons: (Boolean) -> Unit,
    onSetFadeTopButtons: (Boolean) -> Unit,
    onSetFadeActionDock: (Boolean) -> Unit,
    onSetTextFadeSeconds: (Int) -> Unit,
    onSetHudFadeSeconds: (Int) -> Unit,
    onSetFadeGhostOpacity: (Boolean) -> Unit,
    onSetShowRemainingTime: (Boolean) -> Unit,
    onSetShowArtworkWaveOverlay: (Boolean) -> Unit,
    onSetPlayerNavButtonTarget: (PlayerNavButtonTarget) -> Unit,
    onSetSmartTransitions: (Boolean) -> Unit,
    onSetSmartDjVoice: (Boolean) -> Unit,
    onSetMergeListeningStats: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onOpenEq: () -> Unit,
    onOpenProbe: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onDismissMiniplayer: () -> Unit = {},
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var editingSlot by remember { mutableStateOf<GestureSlot?>(null) }
    var editingFadeSlot by remember { mutableStateOf<FadeTimerSlot?>(null) }
    var defaultVariantsExpanded by rememberSaveable {
        mutableStateOf(uiState.settings.libraryTheme == LibraryTheme.DEFAULT)
    }
    val activeCategory = SettingsCategory.entries[selectedTab.coerceIn(0, SettingsCategory.entries.lastIndex)]
    val settings = uiState.settings
    val appleEase = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        XmbSilkWaveBackdrop(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .align(Alignment.TopCenter),
            alpha = 0.25f,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Minimal Header (no top-right category label)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 16.dp, bottom = 6.dp),
            ) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (activeCategory) {
                    SettingsCategory.PLAYER_UI -> {
                        item { SectionHeader("Seekbar") }
                        SeekbarStyle.entries.forEach { style ->
                            item(key = "seekbar_${style.name}") {
                                SelectableOptionCard(
                                    icon = if (style == SeekbarStyle.CENTERED_WAVE) {
                                        Icons.Outlined.GraphicEq
                                    } else {
                                        Icons.Outlined.LinearScale
                                    },
                                    title = style.title,
                                    badge = if (style == SeekbarStyle.CENTERED_WAVE) style.badge else null,
                                    selected = settings.seekbarStyle == style,
                                    tag = "settings_seekbar_style_${style.name.lowercase()}",
                                    onClick = { onSelectSeekbarStyle(style) },
                                )
                            }
                        }

                        item {
                            SectionHeader("Transport Gestures", modifier = Modifier.padding(top = 6.dp))
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.Outlined.ArrowUpward,
                                title = "Play · Up",
                                value = settings.playSwipeUpAction.title,
                                onClick = { editingSlot = GestureSlot.PLAY_UP },
                                tag = "settings_play_swipe_up",
                            )
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.Outlined.ArrowDownward,
                                title = "Play · Down",
                                value = settings.playSwipeDownAction.title,
                                onClick = { editingSlot = GestureSlot.PLAY_DOWN },
                                tag = "settings_play_swipe_down",
                            )
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                title = "Mode · Left",
                                value = settings.modeSwipeLeftAction.title,
                                onClick = { editingSlot = GestureSlot.MODE_LEFT },
                                tag = "settings_mode_swipe_left",
                            )
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                title = "Mode · Right",
                                value = settings.modeSwipeRightAction.title,
                                onClick = { editingSlot = GestureSlot.MODE_RIGHT },
                                tag = "settings_mode_swipe_right",
                            )
                        }

                        item {
                            SectionHeader("Auto-Fade", modifier = Modifier.padding(top = 6.dp))
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.Outlined.Timer,
                                title = "Controls",
                                value = formatFadeSeconds(settings.controlsFadeSeconds),
                                onClick = { editingFadeSlot = FadeTimerSlot.CONTROLS },
                                tag = "settings_controls_fade",
                            )
                        }
                        item {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FadeTargetChip(
                                    label = "Top Buttons",
                                    checked = settings.fadeTopButtons,
                                    tag = "settings_fade_top_buttons",
                                    onToggle = { onSetFadeTopButtons(!settings.fadeTopButtons) },
                                )
                                FadeTargetChip(
                                    label = "Action Dock",
                                    checked = settings.fadeActionDock,
                                    tag = "settings_fade_action_dock",
                                    onToggle = { onSetFadeActionDock(!settings.fadeActionDock) },
                                )
                                FadeTargetChip(
                                    label = "Seekbar",
                                    checked = settings.fadeSeekbar,
                                    tag = "settings_fade_seekbar",
                                    onToggle = { onSetFadeSeekbar(!settings.fadeSeekbar) },
                                )
                                FadeTargetChip(
                                    label = "Bottom Buttons",
                                    checked = settings.fadeBottomButtons,
                                    tag = "settings_fade_bottom_buttons",
                                    onToggle = { onSetFadeBottomButtons(!settings.fadeBottomButtons) },
                                )
                            }
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.Outlined.Subtitles,
                                title = "Track Text",
                                value = formatFadeSeconds(settings.textFadeSeconds),
                                onClick = { editingFadeSlot = FadeTimerSlot.TEXT },
                                tag = "settings_text_fade",
                            )
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.Outlined.VisibilityOff,
                                title = "Status HUD",
                                value = formatFadeSeconds(settings.hudFadeSeconds),
                                onClick = { editingFadeSlot = FadeTimerSlot.HUD },
                                tag = "settings_hud_fade",
                            )
                        }
                        item {
                            SettingsSwitchRow(
                                icon = Icons.Outlined.BlurOn,
                                title = "Ghost Fade",
                                checked = settings.fadeGhostOpacity,
                                tag = "settings_ghost_fade_toggle",
                                onToggle = onSetFadeGhostOpacity,
                            )
                        }

                        item {
                            SectionHeader("Display", modifier = Modifier.padding(top = 6.dp))
                        }
                        item {
                            SettingsSwitchRow(
                                icon = Icons.Outlined.Schedule,
                                title = "Remaining Time",
                                checked = settings.showRemainingTime,
                                tag = "settings_remaining_time_toggle",
                                onToggle = onSetShowRemainingTime,
                            )
                        }
                        item {
                            SettingsSwitchRow(
                                icon = Icons.Outlined.Waves,
                                title = "Wave Overlay",
                                checked = settings.showArtworkWaveOverlay,
                                tag = "settings_wave_overlay_toggle",
                                onToggle = onSetShowArtworkWaveOverlay,
                            )
                        }
                        item {
                            PlayerNavTargetRow(
                                selected = settings.playerNavButtonTarget,
                                onSelect = onSetPlayerNavButtonTarget,
                            )
                        }

                        item {
                            SectionHeader("Smart", modifier = Modifier.padding(top = 6.dp))
                        }
                        item {
                            SettingsSwitchRow(
                                icon = Icons.Outlined.AutoAwesome,
                                title = "Smart Transitions",
                                checked = settings.smartTransitions,
                                tag = "settings_smart_transitions_toggle",
                                onToggle = onSetSmartTransitions,
                            )
                        }
                        item {
                            SettingsSwitchRow(
                                icon = Icons.Outlined.RecordVoiceOver,
                                title = "Smart DJ Voice",
                                checked = settings.smartDjVoice,
                                tag = "settings_smart_dj_voice_toggle",
                                onToggle = onSetSmartDjVoice,
                            )
                        }
                    }

                    SettingsCategory.AUDIO_DAC -> {
                        item { SectionHeader("Audio & DAC") }
                        item {
                            SettingsNavRow(
                                icon = Icons.Outlined.FolderOpen,
                                title = "Open Audio Files",
                                value = "${uiState.queue.size}",
                                onClick = onAddFiles,
                                tag = "settings_open_files",
                            )
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.Outlined.Usb,
                                title = "USB DAC Probe",
                                value = uiState.outputFacts?.deviceType?.name ?: "Scan",
                                onClick = onOpenProbe,
                                tag = "settings_open_probe",
                            )
                        }
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val facts = uiState.outputFacts
                                FactLine("Device", facts?.deviceType?.name ?: "Unprobed")
                                FactLine("Mixer", facts?.mixerBehaviorGranted?.name ?: "DEFAULT")
                                FactLine("Format", facts?.actualFormat?.formatted() ?: "—")
                                FactLine("Verification", facts?.verification?.name ?: "ASSUMED")
                            }
                        }
                    }

                    SettingsCategory.LIBRARY_UI -> {
                        item { SectionHeader("Library Interface") }
                        LibraryTheme.entries.forEach { theme ->
                            item(key = "lib_theme_${theme.name}") {
                                val icon = when (theme) {
                                    LibraryTheme.DEFAULT -> Icons.Outlined.Apps
                                    LibraryTheme.CARD_DECK -> Icons.Outlined.Style
                                    LibraryTheme.CLUSTER -> Icons.Outlined.GridView
                                    LibraryTheme.DOOR_FLIP -> Icons.Outlined.DoorSliding
                                    LibraryTheme.WALL_3D -> Icons.Outlined.ViewInAr
                                    LibraryTheme.JRIVER_DPAD -> Icons.Outlined.TableRows
                                }
                                if (theme == LibraryTheme.DEFAULT) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        DefaultDropdownCard(
                                            icon = icon,
                                            title = theme.title,
                                            badge = theme.badge,
                                            selected = settings.libraryTheme == LibraryTheme.DEFAULT,
                                            expanded = defaultVariantsExpanded,
                                            tag = "settings_library_theme_default",
                                            onClick = {
                                                if (settings.libraryTheme != LibraryTheme.DEFAULT) {
                                                    onSelectLibraryTheme(LibraryTheme.DEFAULT)
                                                    defaultVariantsExpanded = true
                                                } else {
                                                    defaultVariantsExpanded = !defaultVariantsExpanded
                                                }
                                            },
                                        )

                                        AnimatedVisibility(
                                            visible = defaultVariantsExpanded,
                                            enter = expandVertically(
                                                tween(280, easing = appleEase),
                                            ) + fadeIn(tween(240, easing = appleEase)),
                                            exit = shrinkVertically(
                                                tween(220, easing = appleEase),
                                            ) + fadeOut(tween(180, easing = appleEase)),
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 14.dp, top = 2.dp, bottom = 4.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                SectionHeader("Variants")
                                                DefaultLibraryStyle.entries.forEach { variant ->
                                                    SelectableOptionCard(
                                                        icon = Icons.Outlined.GraphicEq,
                                                        title = variant.title,
                                                        badge = if (variant == DefaultLibraryStyle.LEFT_ARC) variant.badge else null,
                                                        selected = settings.defaultLibraryStyle == variant,
                                                        tag = "settings_default_variant_${variant.name.lowercase()}",
                                                        onClick = {
                                                            onSelectLibraryTheme(LibraryTheme.DEFAULT)
                                                            onSelectDefaultLibraryStyle(variant)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    SelectableOptionCard(
                                        icon = icon,
                                        title = theme.title,
                                        badge = null,
                                        selected = settings.libraryTheme == theme,
                                        tag = "settings_library_theme_${theme.name.lowercase()}",
                                        onClick = {
                                            defaultVariantsExpanded = false
                                            onSelectLibraryTheme(theme)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    SettingsCategory.DSP_PEQ -> {
                        item { SectionHeader("DSP") }
                        item {
                            SettingsSwitchRow(
                                icon = Icons.Outlined.Tune,
                                title = "Master EQ",
                                checked = uiState.eqEnabled,
                                tag = "settings_eq_master_toggle",
                                onToggle = onToggleEq,
                            )
                        }
                        item {
                            SettingsNavRow(
                                icon = Icons.Outlined.GraphicEq,
                                title = "Parametric EQ",
                                value = uiState.eqPreset.name,
                                onClick = onOpenEq,
                                tag = "settings_open_eq",
                            )
                        }
                    }

                    SettingsCategory.ADVANCED -> {
                        item { SectionHeader("Advanced") }
                        item {
                            SettingsSwitchRow(
                                icon = Icons.AutoMirrored.Outlined.CompareArrows,
                                title = "Merge Listening Stats",
                                checked = settings.mergeListeningStats,
                                tag = "settings_merge_stats_toggle",
                                onToggle = onSetMergeListeningStats,
                            )
                        }
                        item {
                            SettingsSwitchRow(
                                icon = Icons.Outlined.DarkMode,
                                title = "Dark Surface",
                                checked = settings.darkTheme,
                                tag = "settings_dark_theme_toggle",
                                onToggle = onToggleDarkTheme,
                            )
                        }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Output Status",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                FidelityStatusPill(status = uiState.outputStatus)
                            }
                        }
                    }
                }
            }

            // Lower Stack: Miniplayer -> 5-icon XMB Category Tabs -> Primary Page Nav
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 20.dp)
                    .padding(top = 6.dp, bottom = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AnimatedVisibility(
                    visible = uiState.isMiniplayerVisible,
                    enter = expandVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                    exit = shrinkVertically(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)) +
                        slideOutVertically { -it / 2 } + fadeOut(),
                ) {
                    StitchMiniplayerCard(
                        track = uiState.activeTrack ?: uiState.queue.firstOrNull(),
                        isPlaying = uiState.isPlaying,
                        onOpenNowPlaying = onOpenNowPlaying,
                        onSkipNext = onSkipNext,
                        onSkipPrevious = onSkipPrevious,
                        onShufflePlay = onShufflePlay,
                        onTogglePlayPause = onTogglePlayPause,
                        onDismissMiniplayer = onDismissMiniplayer,
                    )
                }

                XmbSettingsCategoryBar(
                    selectedIndex = selectedTab,
                    onSelect = { selectedTab = it },
                )

                StitchPrimaryNavBar(
                    activeTab = PrimaryNavTab.SETTINGS,
                    onSelectTab = onNavigateTab,
                )
            }
        }
    }

    val gestureSlot = editingSlot
    if (gestureSlot != null) {
        GesturePickerSheet(
            slot = gestureSlot,
            uiState = uiState,
            onSelectPlaySwipeUp = onSelectPlaySwipeUp,
            onSelectPlaySwipeDown = onSelectPlaySwipeDown,
            onSelectModeSwipeLeft = onSelectModeSwipeLeft,
            onSelectModeSwipeRight = onSelectModeSwipeRight,
            onDismiss = { editingSlot = null },
        )
    }

    val fadeSlot = editingFadeSlot
    if (fadeSlot != null) {
        val currentVal = when (fadeSlot) {
            FadeTimerSlot.CONTROLS -> settings.controlsFadeSeconds
            FadeTimerSlot.TEXT -> settings.textFadeSeconds
            FadeTimerSlot.HUD -> settings.hudFadeSeconds
        }
        FadeSecondsSheet(
            slot = fadeSlot,
            currentSeconds = currentVal,
            onSelectSeconds = { secs ->
                when (fadeSlot) {
                    FadeTimerSlot.CONTROLS -> onSetControlsFadeSeconds(secs)
                    FadeTimerSlot.TEXT -> onSetTextFadeSeconds(secs)
                    FadeTimerSlot.HUD -> onSetHudFadeSeconds(secs)
                }
            },
            onDismiss = { editingFadeSlot = null },
        )
    }
}

@Composable
private fun XmbSettingsCategoryBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsCategory.entries.forEachIndexed { idx, cat ->
                val selected = idx == selectedIndex
                val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Tab) { onSelect(idx) }
                        .semantics { contentDescription = cat.label }
                        .padding(vertical = 8.dp)
                        .testTag("settings_cat_$idx"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Canvas(modifier = Modifier.size(24.dp)) {
                            val sx = size.width / 24f
                            val sy = size.height / 24f
                            val stroke = Stroke(
                                width = (if (selected) 1.75f else 1.65f).dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            )
                            when (idx) {
                                0 -> {
                                    listOf(6f, 12f, 18f).forEach { x ->
                                        drawLine(tint, Offset(x * sx, 4f * sy), Offset(x * sx, 20f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
                                    }
                                    drawCircle(tint, radius = 2f * sx, center = Offset(6f * sx, 9f * sy))
                                    drawCircle(tint, radius = 2f * sx, center = Offset(12f * sx, 15f * sy))
                                    drawCircle(tint, radius = 2f * sx, center = Offset(18f * sx, 10f * sy))
                                }
                                1 -> {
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
                                2 -> {
                                    // Stacked books / bookshelf icon for Library Interface
                                    drawRoundRect(tint, Offset(4f * sx, 5f * sy), Size(16f * sx, 4.2f * sy), CornerRadius(1.2f * sx), style = stroke)
                                    drawRoundRect(tint, Offset(5.5f * sx, 9.8f * sy), Size(14.5f * sx, 4.2f * sy), CornerRadius(1.2f * sx), style = stroke)
                                    drawRoundRect(tint, Offset(3.5f * sx, 14.6f * sy), Size(16.5f * sx, 4.4f * sy), CornerRadius(1.2f * sx), style = stroke)
                                    drawLine(tint, Offset(8f * sx, 7.1f * sy), Offset(16f * sx, 7.1f * sy), strokeWidth = stroke.width * 0.7f, cap = StrokeCap.Round)
                                    drawLine(tint, Offset(9f * sx, 11.9f * sy), Offset(16f * sx, 11.9f * sy), strokeWidth = stroke.width * 0.7f, cap = StrokeCap.Round)
                                }
                                3 -> {
                                    drawCircle(tint, radius = 9f * sx, center = Offset(12f * sx, 12f * sy), style = stroke)
                                    drawCircle(tint, radius = 2.5f * sx, center = Offset(12f * sx, 12f * sy), style = stroke)
                                }
                                else -> {
                                    drawCircle(tint, radius = 9f * sx, center = Offset(12f * sx, 12f * sy), style = stroke)
                                    drawLine(tint, Offset(12f * sx, 11f * sy), Offset(12f * sx, 16f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
                                    drawCircle(tint, radius = 0.9f * sx, center = Offset(12f * sx, 8f * sy))
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surface
                                )
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
    }
}

@Composable
private fun SelectableOptionCard(
    icon: ImageVector,
    title: String,
    badge: String?,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
                else MaterialTheme.colorScheme.surfaceContainerLow
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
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
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(selectedColor = MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun FadeTargetChip(
    label: String,
    checked: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.surfaceContainerLow
            )
            .border(
                width = 1.dp,
                color = if (checked) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(tag),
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
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    tag: String,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable { onToggle(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}

@Composable
private fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MonoSmStyle,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

@Composable
private fun FactLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoMdStyle, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlayerNavTargetRow(
    selected: PlayerNavButtonTarget,
    onSelect: (PlayerNavButtonTarget) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StitchPrimaryNavIcon(
            tab = if (selected == PlayerNavButtonTarget.HOME) PrimaryNavTab.HOME else PrimaryNavTab.LIBRARY,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = "Bottom Nav",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PlayerNavButtonTarget.entries.forEach { target ->
                val isSelected = target == selected
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceContainer,
                        )
                        .border(
                            width = 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onSelect(target) }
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
private fun DefaultDropdownCard(
    icon: ImageVector,
    title: String,
    badge: String?,
    selected: Boolean,
    expanded: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "defaultChevronRotation",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
                else MaterialTheme.colorScheme.surfaceContainerLow,
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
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
            contentDescription = if (expanded) "Collapse variants" else "Expand variants",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(22.dp)
                .rotate(chevronRot),
        )
    }
}
