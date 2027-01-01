package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.LibraryFolderEntry
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.data.RescanIntervalUnit
import app.dazzit.player.data.formatFadeSeconds
import app.dazzit.player.data.formatRescanInterval
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class GestureSlot {
    PLAY_UP,
    PLAY_DOWN,
    MODE_LEFT,
    MODE_RIGHT,
    QUEUE_UP,
    QUEUE_DOWN,
    QUEUE_LEFT,
    QUEUE_RIGHT,
    SHUFFLE_TAP,
    QUEUE_TAP,
}

enum class FadeTimerSlot(val title: String, val defaultSeconds: Int) {
    CONTROLS("Controls Fade", 5),
    TEXT("Track Text Fade", 5),
    HUD("Status HUD Fade", 2),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GesturePickerSheet(
    slot: GestureSlot,
    uiState: DazzitUiState,
    onSelectPlaySwipeUp: (PlaySwipeAction) -> Unit,
    onSelectPlaySwipeDown: (PlaySwipeAction) -> Unit,
    onSelectModeSwipeLeft: (ModeSwipeAction) -> Unit,
    onSelectModeSwipeRight: (ModeSwipeAction) -> Unit,
    onSelectQueueSwipeUp: (app.dazzit.player.data.QueueSwipeAction) -> Unit = {},
    onSelectQueueSwipeDown: (app.dazzit.player.data.QueueSwipeAction) -> Unit = {},
    onSelectQueueSwipeLeft: (app.dazzit.player.data.QueueSwipeAction) -> Unit = {},
    onSelectQueueSwipeRight: (app.dazzit.player.data.QueueSwipeAction) -> Unit = {},
    onSelectShuffleTap: (app.dazzit.player.data.TransportTapAction) -> Unit = {},
    onSelectQueueTap: (app.dazzit.player.data.TransportTapAction) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val sheetTitle = when (slot) {
        GestureSlot.PLAY_UP -> "Play button, swipe up"
        GestureSlot.PLAY_DOWN -> "Play button, swipe down"
        GestureSlot.MODE_LEFT -> "Mode button, swipe left"
        GestureSlot.MODE_RIGHT -> "Mode button, swipe right"
        GestureSlot.QUEUE_UP -> "Queue button, swipe up"
        GestureSlot.QUEUE_DOWN -> "Queue button, swipe down"
        GestureSlot.QUEUE_LEFT -> "Queue button, swipe left"
        GestureSlot.QUEUE_RIGHT -> "Queue button, swipe right"
        GestureSlot.SHUFFLE_TAP -> "Shuffle button, tap"
        GestureSlot.QUEUE_TAP -> "Queue button, tap"
    }
    HigSheet(
        onDismissRequest = onDismiss,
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
                        selected = action == currentAction,
                        isDefault = action == PlaySwipeAction.UNASSIGNED,
                        tag = "gesture_option_${slot.name.lowercase()}_${action.name.lowercase()}",
                        onSelect = {
                            if (isUp) onSelectPlaySwipeUp(action) else onSelectPlaySwipeDown(action)
                            onDismiss()
                        },
                    )
                }
            } else if (slot == GestureSlot.MODE_LEFT || slot == GestureSlot.MODE_RIGHT) {
                val isLeft = slot == GestureSlot.MODE_LEFT
                val currentAction = if (isLeft) {
                    uiState.settings.modeSwipeLeftAction
                } else {
                    uiState.settings.modeSwipeRightAction
                }
                ModeSwipeAction.entries.forEach { action ->
                    GestureOptionRow(
                        title = action.title,
                        selected = action == currentAction,
                        isDefault = action == ModeSwipeAction.UNASSIGNED,
                        tag = "gesture_option_${slot.name.lowercase()}_${action.name.lowercase()}",
                        onSelect = {
                            if (isLeft) onSelectModeSwipeLeft(action) else onSelectModeSwipeRight(action)
                            onDismiss()
                        },
                    )
                }
            } else if (slot == GestureSlot.SHUFFLE_TAP || slot == GestureSlot.QUEUE_TAP) {
                val isShuffle = slot == GestureSlot.SHUFFLE_TAP
                val currentAction = if (isShuffle) uiState.settings.shuffleTapAction else uiState.settings.queueTapAction
                app.dazzit.player.data.TransportTapAction.entries.forEach { action ->
                    GestureOptionRow(
                        title = action.title,
                        selected = action == currentAction,
                        isDefault = action == app.dazzit.player.data.TransportTapAction.DEFAULT,
                        tag = "gesture_option_${slot.name.lowercase()}_${action.name.lowercase()}",
                        onSelect = {
                            if (isShuffle) onSelectShuffleTap(action) else onSelectQueueTap(action)
                            onDismiss()
                        },
                    )
                }
            } else {
                val currentAction = when (slot) {
                    GestureSlot.QUEUE_UP -> uiState.settings.queueSwipeUpAction
                    GestureSlot.QUEUE_DOWN -> uiState.settings.queueSwipeDownAction
                    GestureSlot.QUEUE_LEFT -> uiState.settings.queueSwipeLeftAction
                    else -> uiState.settings.queueSwipeRightAction
                }
                app.dazzit.player.data.QueueSwipeAction.entries.forEach { action ->
                    GestureOptionRow(
                        title = action.title,
                        selected = action == currentAction,
                        isDefault = action == app.dazzit.player.data.QueueSwipeAction.UNASSIGNED,
                        tag = "gesture_option_${slot.name.lowercase()}_${action.name.lowercase()}",
                        onSelect = {
                            when (slot) {
                                GestureSlot.QUEUE_UP -> onSelectQueueSwipeUp(action)
                                GestureSlot.QUEUE_DOWN -> onSelectQueueSwipeDown(action)
                                GestureSlot.QUEUE_LEFT -> onSelectQueueSwipeLeft(action)
                                else -> onSelectQueueSwipeRight(action)
                            }
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FadeSecondsSheet(
    slot: FadeTimerSlot,
    currentSeconds: Int,
    onSelectSeconds: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var inputText by remember(slot, currentSeconds) { mutableStateOf(currentSeconds.toString()) }
    val parsedSeconds = inputText.toIntOrNull()?.coerceIn(0, 300) ?: currentSeconds

    HigSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = slot.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = formatFadeSeconds(parsedSeconds),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(0, 2, 3, 5, 10, 15).forEach { preset ->
                    val selected = parsedSeconds == preset
                    Text(
                        text = if (preset == 0) "0 (Never)" else "${preset}s",
                        style = MonoSmStyle,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .clickable {
                                inputText = preset.toString()
                                onSelectSeconds(preset)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("fade_preset_${slot.name.lowercase()}_$preset"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconButton(
                    onClick = {
                        val next = (parsedSeconds - 1).coerceAtLeast(0)
                        inputText = next.toString()
                        onSelectSeconds(next)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("fade_dec_${slot.name.lowercase()}"),
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = "Decrease seconds")
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        inputText = digits
                        digits.toIntOrNull()?.let { onSelectSeconds(it.coerceIn(0, 300)) }
                    },
                    singleLine = true,
                    label = { Text("Seconds (0 = Never)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("fade_input_${slot.name.lowercase()}"),
                )

                IconButton(
                    onClick = {
                        val next = (parsedSeconds + 1).coerceAtMost(300)
                        inputText = next.toString()
                        onSelectSeconds(next)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("fade_inc_${slot.name.lowercase()}"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Increase seconds")
                }
            }

            Button(
                onClick = {
                    onSelectSeconds(inputText.toIntOrNull()?.coerceIn(0, 300) ?: 0)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("fade_done_${slot.name.lowercase()}"),
            ) {
                Text("Done")
            }
        }
    }
}

@Composable
private fun GestureOptionRow(
    title: String,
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
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        HigCheckmark(
            visible = selected,
            color = MaterialTheme.colorScheme.primary,
            size = 18.dp,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryImportSheet(
    folders: List<LibraryFolderEntry>,
    includeAllStorage: Boolean,
    trackCount: Int,
    lastScanEpochMs: Long,
    onAddFiles: () -> Unit,
    onAddFolder: (LibraryScanDepth) -> Unit,
    onScanLibrary: (LibraryScanDepth) -> Unit,
    onScanAllStorage: (LibraryScanDepth) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onImportPlaylist: (() -> Unit)? = null,
    onImportFromLink: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var selectedDepth by remember { mutableStateOf(LibraryScanDepth.QUICK) }

    HigSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Add and Scan",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                Text(
                    text = "$trackCount TRACKS",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }

            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackVertically = maxWidth < 340.dp || fontScale >= 1.25f
                if (stackVertically) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LibraryScanDepth.entries.forEach { depth ->
                            val isSelected = selectedDepth == depth
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = HigSpacing.minTouch)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.surfaceContainerHighest
                                        else MaterialTheme.colorScheme.surfaceContainer
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    .clickable { selectedDepth = depth }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("scan_depth_${depth.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = when (depth) {
                                        LibraryScanDepth.QUICK -> Icons.Outlined.Bolt
                                        LibraryScanDepth.FULL -> Icons.Outlined.ManageSearch
                                        LibraryScanDepth.FORCE_REBUILD -> Icons.Outlined.Refresh
                                    },
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = depth.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = depth.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                HigCheckmark(
                                    visible = isSelected,
                                    color = MaterialTheme.colorScheme.primary,
                                    size = 18.dp,
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LibraryScanDepth.entries.forEach { depth ->
                            val isSelected = selectedDepth == depth
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.surfaceContainerHighest
                                        else MaterialTheme.colorScheme.surfaceContainer
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(14.dp),
                                    )
                                    .clickable { selectedDepth = depth }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("scan_depth_${depth.name.lowercase()}"),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = when (depth) {
                                            LibraryScanDepth.QUICK -> Icons.Outlined.Bolt
                                            LibraryScanDepth.FULL -> Icons.Outlined.ManageSearch
                                            LibraryScanDepth.FORCE_REBUILD -> Icons.Outlined.Refresh
                                        },
                                        contentDescription = null,
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = depth.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = depth.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            ImportActionRow(
                icon = Icons.Outlined.AudioFile,
                title = "Add Files",
                tag = "import_action_add_files",
                onClick = {
                    onDismiss()
                    onAddFiles()
                },
            )

            if (onImportPlaylist != null) {
                ImportActionRow(
                    icon = Icons.Outlined.ManageSearch,
                    title = "Import Playlist",
                    trailing = "M3U, PLS, CUE…",
                    tag = "import_action_playlist_file",
                    onClick = {
                        onDismiss()
                        onImportPlaylist()
                    },
                )
            }

            if (onImportFromLink != null) {
                ImportActionRow(
                    icon = Icons.Outlined.ManageSearch,
                    title = "Import from link",
                    trailing = "Spotify, Deezer, YouTube",
                    tag = "import_action_playlist_link",
                    onClick = {
                        onDismiss()
                        onImportFromLink()
                    },
                )
            }

            ImportActionRow(
                icon = Icons.Outlined.CreateNewFolder,
                title = "Add Folder",
                trailing = "Selected folder only",
                tag = "import_action_add_folder",
                onClick = {
                    onDismiss()
                    onAddFolder(selectedDepth)
                },
            )

            val sourceBadge = when {
                folders.isNotEmpty() && includeAllStorage -> "${folders.size} + Storage"
                folders.isNotEmpty() -> "${folders.size} folder${if (folders.size == 1) "" else "s"}"
                includeAllStorage -> "Storage"
                else -> null
            }

            ImportActionRow(
                icon = Icons.Outlined.Refresh,
                title = "Scan Library",
                trailing = sourceBadge,
                tag = "import_action_scan_library",
                onClick = {
                    onDismiss()
                    onScanLibrary(selectedDepth)
                },
            )

            ImportActionRow(
                icon = Icons.Outlined.SdStorage,
                title = "Scan All Storage",
                trailing = "Once",
                tag = "import_action_scan_all_storage",
                onClick = {
                    onDismiss()
                    onScanAllStorage(selectedDepth)
                },
            )

            if (folders.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    folders.forEach { folder ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    RoundedCornerShape(999.dp),
                                )
                                .padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = folder.displayName,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Box(
                                modifier = Modifier
                                    .size(HigSpacing.minTouch)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { onRemoveFolder(folder.uriString) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Remove ${folder.displayName}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (lastScanEpochMs > 0L) {
                val formatted = remember(lastScanEpochMs) {
                    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(lastScanEpochMs))
                }
                Text(
                    text = "Indexed $formatted",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ImportActionRow(
    icon: ImageVector,
    title: String,
    trailing: String? = null,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RescanIntervalSheet(
    currentValue: Int,
    currentUnit: RescanIntervalUnit,
    onSelectInterval: (Int, RescanIntervalUnit) -> Unit,
    onDismiss: () -> Unit,
) {
    var valueText by remember(currentValue) { mutableStateOf(currentValue.toString()) }
    var selectedUnit by remember(currentUnit) { mutableStateOf(currentUnit) }
    val parsedValue = valueText.toIntOrNull()?.coerceIn(0, 365) ?: currentValue

    val presets = listOf(
        Triple(0, RescanIntervalUnit.DAYS, "Manual (Off)"),
        Triple(1, RescanIntervalUnit.HOURS, "1h"),
        Triple(6, RescanIntervalUnit.HOURS, "6h"),
        Triple(12, RescanIntervalUnit.HOURS, "12h"),
        Triple(1, RescanIntervalUnit.DAYS, "1d (Default)"),
        Triple(3, RescanIntervalUnit.DAYS, "3d"),
        Triple(1, RescanIntervalUnit.WEEKS, "1w"),
    )

    HigSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Auto-Rescan Library",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = formatRescanInterval(parsedValue, selectedUnit),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEach { (pVal, pUnit, label) ->
                    val selected = parsedValue == pVal && (pVal == 0 || selectedUnit == pUnit)
                    Text(
                        text = label,
                        style = MonoSmStyle,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .clickable {
                                valueText = pVal.toString()
                                selectedUnit = pUnit
                                onSelectInterval(pVal, pUnit)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("rescan_preset_${pVal}_${pUnit.name.lowercase()}"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RescanIntervalUnit.entries.forEach { unit ->
                    val selected = selectedUnit == unit
                    BoxButtonChip(
                        label = unit.title,
                        selected = selected,
                        tag = "rescan_unit_${unit.name.lowercase()}",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            selectedUnit = unit
                            onSelectInterval(parsedValue, unit)
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconButton(
                    onClick = {
                        val next = (parsedValue - 1).coerceAtLeast(0)
                        valueText = next.toString()
                        onSelectInterval(next, selectedUnit)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("rescan_dec"),
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = "Decrease interval")
                }

                OutlinedTextField(
                    value = valueText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        valueText = digits
                        digits.toIntOrNull()?.let { onSelectInterval(it.coerceIn(0, 365), selectedUnit) }
                    },
                    singleLine = true,
                    label = { Text("${selectedUnit.title} (0 = Manual)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rescan_input"),
                )

                IconButton(
                    onClick = {
                        val next = (parsedValue + 1).coerceAtMost(365)
                        valueText = next.toString()
                        onSelectInterval(next, selectedUnit)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("rescan_inc"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Increase interval")
                }
            }

            Button(
                onClick = {
                    val finalVal = valueText.toIntOrNull()?.coerceIn(0, 365) ?: 0
                    onSelectInterval(finalVal, selectedUnit)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rescan_done"),
            ) {
                Text("Done")
            }
        }
    }
}

@Composable
private fun BoxButtonChip(
    label: String,
    selected: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.surfaceContainerHigh
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecentlyAddedLimitSheet(
    title: String,
    currentLimit: Int,
    onSelectLimit: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var inputText by remember(title, currentLimit) { mutableStateOf(currentLimit.toString()) }
    val parsedLimit = (inputText.toIntOrNull() ?: currentLimit).coerceIn(10, 500)

    HigSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "$parsedLimit tracks",
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(10, 25, 50, 100, 200, 500).forEach { preset ->
                    val selected = parsedLimit == preset
                    Text(
                        text = "$preset",
                        style = MonoSmStyle,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                            .clickable {
                                inputText = preset.toString()
                                onSelectLimit(preset)
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("recent_limit_preset_$preset"),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconButton(
                    onClick = {
                        val next = (parsedLimit - 5).coerceAtLeast(10)
                        inputText = next.toString()
                        onSelectLimit(next)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("recent_limit_dec"),
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = "Decrease limit")
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        inputText = digits
                        digits.toIntOrNull()?.let { onSelectLimit(it.coerceIn(10, 500)) }
                    },
                    singleLine = true,
                    label = { Text("Track Limit (10–500)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("recent_limit_input"),
                )

                IconButton(
                    onClick = {
                        val next = (parsedLimit + 5).coerceAtMost(500)
                        inputText = next.toString()
                        onSelectLimit(next)
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("recent_limit_inc"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Increase limit")
                }
            }

            Button(
                onClick = {
                    onSelectLimit(parsedLimit)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("recent_limit_done"),
            ) {
                Text("Done")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportPlaylistFormatSheet(
    playlistName: String,
    onSelectFormat: (PlaylistFormat) -> Unit,
    onDismiss: () -> Unit,
) {
    HigSheet(
        onDismissRequest = onDismiss,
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
                text = "Export $playlistName",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            PlaylistFormat.entries.forEach { fmt ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(14.dp),
                        )
                        .clickable {
                            onDismiss()
                            onSelectFormat(fmt)
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("export_format_${fmt.extension}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = fmt.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = ".${fmt.extension.uppercase(Locale.US)}",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
