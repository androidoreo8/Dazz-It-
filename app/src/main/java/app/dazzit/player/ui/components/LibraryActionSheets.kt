package app.dazzit.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigMaterial
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.hig.tintColor
import app.dazzit.player.ui.theme.MonoSmStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionsSheet(
    track: LibraryTrack,
    customPlaylists: List<CustomPlaylist>,
    onPlayNow: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: (String) -> Unit,
    onCreatePlaylistWithTrack: (String) -> Unit,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
    onShowFileInfo: (() -> Unit)? = null,
    onEditMetadataAndCover: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    val higColors = rememberHigColors()
    val cardShape = remember { ContinuousRoundedShape(HigRadius.group) }
    val hairline = higHairline()

    HigSheet(
        onDismissRequest = onDismiss,
    ) {
        val actionScroll = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dapScroll(actionScroll)
                .verticalScroll(actionScroll)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StitchTrackArtwork(
                    uri = track.uri,
                    contentDescription = "${track.title} artwork",
                    coverUrl = track.coverUrl,
                    maxDimPx = 336,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${track.artist} · ${track.codec.name} ${track.format.formatted()}",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            SheetActionRow(
                icon = Icons.Filled.PlayArrow,
                label = "Play",
                tag = "track_action_play",
                onClick = {
                    onDismiss()
                    onPlayNow()
                },
            )
            SheetActionRow(
                icon = Icons.AutoMirrored.Outlined.PlaylistPlay,
                label = "Play Next",
                tag = "track_action_play_next",
                onClick = {
                    onDismiss()
                    onPlayNext()
                },
            )
            SheetActionRow(
                icon = Icons.AutoMirrored.Outlined.QueueMusic,
                label = "Add to Queue",
                tag = "track_action_add_queue",
                onClick = {
                    onDismiss()
                    onAddToQueue()
                },
            )

            // Playlist picker row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(higColors.secondaryGroupedBackground, cardShape)
                    .border(
                        hairline,
                        higColors.separator.copy(alpha = 0.5f),
                        cardShape,
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Add to Playlist",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                            .clickable { showCreateDialog = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("track_action_new_playlist"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "New",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    customPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable {
                                    onDismiss()
                                    onAddToPlaylist(pl.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("track_action_playlist_${pl.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = pl.name,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            if (onShowFileInfo != null) {
                SheetActionRow(
                    icon = Icons.Outlined.Info,
                    label = "File Info",
                    tag = "track_action_file_info",
                    onClick = {
                        onDismiss()
                        onShowFileInfo()
                    },
                )
            }

            if (onEditMetadataAndCover != null && !track.isReferenceTone && track.videoId == null) {
                SheetActionRow(
                    icon = Icons.Outlined.Edit,
                    label = "Edit Cover & Metadata",
                    tag = "track_action_edit_metadata",
                    onClick = {
                        onDismiss()
                        onEditMetadataAndCover()
                    },
                )
            }

            if (onRemoveFromPlaylist != null) {
                SheetActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Remove from Playlist",
                    tintError = true,
                    tag = "track_action_remove_playlist",
                    onClick = {
                        onDismiss()
                        onRemoveFromPlaylist()
                    },
                )
            }

            if (onRemoveFromLibrary != null && !track.isReferenceTone) {
                SheetActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "Remove",
                    tintError = true,
                    tag = "track_action_remove",
                    onClick = {
                        onDismiss()
                        onRemoveFromLibrary()
                    },
                )
            }
        }
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = "New Playlist",
            initialName = "",
            confirmLabel = "Create",
            onConfirm = { name ->
                showCreateDialog = false
                onDismiss()
                onCreatePlaylistWithTrack(name)
            },
            onDismiss = { showCreateDialog = false },
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tag: String,
    tintError: Boolean = false,
    onClick: () -> Unit,
) {
    val higColors = rememberHigColors()
    val accent = if (tintError) higColors.systemRed else higColors.accent
    val rowShape = remember { ContinuousRoundedShape(HigRadius.group) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(rowShape)
            .background(higColors.secondaryGroupedBackground, rowShape)
            .border(
                width = higHairline(),
                color = higColors.separator.copy(alpha = 0.5f),
                shape = rowShape,
            )
            .higPressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = HigType.body,
            color = if (tintError) higColors.systemRed else higColors.label,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    val higColors = rememberHigColors()
    val dialogShape = remember { ContinuousRoundedShape(HigRadius.menu) }
    HigSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = HigType.headline,
                color = higColors.label,
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Playlist name") },
                singleLine = true,
                shape = ContinuousRoundedShape(HigRadius.control),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("playlist_name_input"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                HigButton(
                    text = "Cancel",
                    style = HigButtonStyle.Gray,
                    size = HigButtonSize.Medium,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                HigButton(
                    text = confirmLabel,
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Medium,
                    enabled = text.trim().isNotEmpty(),
                    onClick = { onConfirm(text.trim()) },
                    modifier = Modifier.weight(1f).testTag("playlist_name_confirm"),
                )
            }
        }
    }
}
