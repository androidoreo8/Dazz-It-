package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.TableRows
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.theme.MonoSmStyle

private enum class GestureSlot {
    PLAY_UP,
    PLAY_DOWN,
    MODE_LEFT,
    MODE_RIGHT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onSelectLibraryTheme: (LibraryTheme) -> Unit,
    onSelectSeekbarStyle: (SeekbarStyle) -> Unit,
    onSelectPlaySwipeUp: (PlaySwipeAction) -> Unit,
    onSelectPlaySwipeDown: (PlaySwipeAction) -> Unit,
    onSelectModeSwipeLeft: (ModeSwipeAction) -> Unit,
    onSelectModeSwipeRight: (ModeSwipeAction) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onOpenEq: () -> Unit,
    onOpenProbe: () -> Unit,
) {
    var editingSlot by remember { mutableStateOf<GestureSlot?>(null) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                title = {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    SectionHeader("LIBRARY INTERFACE")
                    Text(
                        text = "Choose which library UI layout to display over your shared audio library.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LibraryTheme.entries.forEach { theme ->
                            val selected = uiState.settings.libraryTheme == theme
                            val icon = when (theme) {
                                LibraryTheme.FLICK_XMB -> Icons.Outlined.Apps
                                LibraryTheme.WATCH_GRID -> Icons.Outlined.GridView
                                LibraryTheme.JRIVER_DPAD -> Icons.Outlined.TableRows
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
                                        else MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .clickable { onSelectLibraryTheme(theme) }
                                    .padding(16.dp)
                                    .testTag("settings_library_theme_${theme.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(26.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = theme.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = theme.badge.uppercase(),
                                            style = MonoSmStyle,
                                            color = if (theme == LibraryTheme.FLICK_XMB) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.secondary
                                            },
                                        )
                                    }
                                    Text(
                                        text = theme.subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                RadioButton(
                                    selected = selected,
                                    onClick = { onSelectLibraryTheme(theme) },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                            }
                        }
                    }
                }

                item {
                    SectionHeader("PLAYER UI · SEEKBAR")
                    Text(
                        text = "Choose how the Now Playing seekbar behaves during playback and scrubbing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SeekbarStyle.entries.forEach { style ->
                            val selected = uiState.settings.seekbarStyle == style
                            val icon = when (style) {
                                SeekbarStyle.CENTERED_WAVE -> Icons.Outlined.GraphicEq
                                SeekbarStyle.CLASSIC_LINEAR -> Icons.Outlined.LinearScale
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
                                        else MaterialTheme.colorScheme.surfaceContainerLow
                                    )
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .clickable { onSelectSeekbarStyle(style) }
                                    .padding(16.dp)
                                    .testTag("settings_seekbar_style_${style.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(26.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = style.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = style.badge.uppercase(),
                                            style = MonoSmStyle,
                                            color = if (style == SeekbarStyle.CENTERED_WAVE) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.secondary
                                            },
                                        )
                                    }
                                    Text(
                                        text = style.subtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                RadioButton(
                                    selected = selected,
                                    onClick = { onSelectSeekbarStyle(style) },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = MaterialTheme.colorScheme.primary,
                                    ),
                                )
                            }
                        }
                    }
                }

                item {
                    SectionHeader("PLAYER UI · TRANSPORT GESTURES")
                    Text(
                        text = "Customize optional swipes on the Now Playing buttons while keeping default tap and primary flick controls intact.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsNavRow(
                            icon = Icons.Outlined.ArrowUpward,
                            title = "Play Button · Swipe Up",
                            subtitle = "${uiState.settings.playSwipeUpAction.title} · ${uiState.settings.playSwipeUpAction.subtitle}",
                            onClick = { editingSlot = GestureSlot.PLAY_UP },
                            tag = "settings_play_swipe_up",
                        )
                        SettingsNavRow(
                            icon = Icons.Outlined.ArrowDownward,
                            title = "Play Button · Swipe Down",
                            subtitle = "${uiState.settings.playSwipeDownAction.title} · ${uiState.settings.playSwipeDownAction.subtitle}",
                            onClick = { editingSlot = GestureSlot.PLAY_DOWN },
                            tag = "settings_play_swipe_down",
                        )
                        SettingsNavRow(
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            title = "Shuffle / Mode · Swipe Left",
                            subtitle = "${uiState.settings.modeSwipeLeftAction.title} · ${uiState.settings.modeSwipeLeftAction.subtitle}",
                            onClick = { editingSlot = GestureSlot.MODE_LEFT },
                            tag = "settings_mode_swipe_left",
                        )
                        SettingsNavRow(
                            icon = Icons.AutoMirrored.Outlined.ArrowForward,
                            title = "Shuffle / Mode · Swipe Right",
                            subtitle = "${uiState.settings.modeSwipeRightAction.title} · ${uiState.settings.modeSwipeRightAction.subtitle}",
                            onClick = { editingSlot = GestureSlot.MODE_RIGHT },
                            tag = "settings_mode_swipe_right",
                        )
                    }
                }

                item {
                    SectionHeader("APPEARANCE")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .clickable { onToggleDarkTheme(!uiState.settings.darkTheme) }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("settings_dark_theme_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Dark XMB Surface",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Obsidian #0F1415 dark backdrop (recommended)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = uiState.settings.darkTheme,
                            onCheckedChange = onToggleDarkTheme,
                        )
                    }
                }

                item {
                    SectionHeader("AUDIO ENGINE & HARDWARE")
                    Column(
                        modifier = Modifier.padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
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
                                text = "Current Fidelity Truth",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            FidelityStatusPill(status = uiState.outputStatus)
                        }

                        SettingsNavRow(
                            icon = Icons.Outlined.Tune,
                            title = "Parametric EQ",
                            subtitle = if (uiState.eqEnabled) "Active · ${uiState.eqPreset.name}" else "Bypassed (Bit-Safe)",
                            onClick = onOpenEq,
                            tag = "settings_open_eq",
                        )
                        SettingsNavRow(
                            icon = Icons.Outlined.Usb,
                            title = "Hardware & USB DAC Probe",
                            subtitle = "Scan AudioManager outputs, UAC2 descriptors & test tone",
                            onClick = onOpenProbe,
                            tag = "settings_open_probe",
                        )
                    }
                }
            }
        }
    }

    val slot = editingSlot
    if (slot != null) {
        val sheetTitle = when (slot) {
            GestureSlot.PLAY_UP -> "Play Button · Swipe Up"
            GestureSlot.PLAY_DOWN -> "Play Button · Swipe Down"
            GestureSlot.MODE_LEFT -> "Shuffle / Mode · Swipe Left"
            GestureSlot.MODE_RIGHT -> "Shuffle / Mode · Swipe Right"
        }
        ModalBottomSheet(
            onDismissRequest = { editingSlot = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = sheetTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                if (slot == GestureSlot.PLAY_UP || slot == GestureSlot.PLAY_DOWN) {
                    val isUp = slot == GestureSlot.PLAY_UP
                    val currentAction = if (isUp) {
                        uiState.settings.playSwipeUpAction
                    } else {
                        uiState.settings.playSwipeDownAction
                    }
                    PlaySwipeAction.entries.forEach { action ->
                        GestureOptionRow(
                            title = action.title,
                            subtitle = action.subtitle,
                            selected = action == currentAction,
                            isDefault = action == PlaySwipeAction.UNASSIGNED,
                            tag = "gesture_option_${slot.name.lowercase()}_${action.name.lowercase()}",
                            onSelect = {
                                if (isUp) onSelectPlaySwipeUp(action) else onSelectPlaySwipeDown(action)
                                editingSlot = null
                            },
                        )
                    }
                } else {
                    val isLeft = slot == GestureSlot.MODE_LEFT
                    val currentAction = if (isLeft) {
                        uiState.settings.modeSwipeLeftAction
                    } else {
                        uiState.settings.modeSwipeRightAction
                    }
                    ModeSwipeAction.entries.forEach { action ->
                        GestureOptionRow(
                            title = action.title,
                            subtitle = action.subtitle,
                            selected = action == currentAction,
                            isDefault = action == ModeSwipeAction.UNASSIGNED,
                            tag = "gesture_option_${slot.name.lowercase()}_${action.name.lowercase()}",
                            onSelect = {
                                if (isLeft) onSelectModeSwipeLeft(action) else onSelectModeSwipeRight(action)
                                editingSlot = null
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GestureOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    isDefault: Boolean,
    tag: String,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
                else MaterialTheme.colorScheme.surfaceContainer
            )
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (isDefault) {
                    Text(
                        text = "DEFAULT",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MonoSmStyle,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun SettingsNavRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
