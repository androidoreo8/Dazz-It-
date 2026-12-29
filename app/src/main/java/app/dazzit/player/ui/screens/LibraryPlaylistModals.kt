package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.LibraryTrack
import androidx.compose.foundation.rememberScrollState
import app.dazzit.player.ui.theme.MonoSmStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibrarySortOptionsSheet(
    sortBy: app.dazzit.player.data.LibrarySortBy,
    sortDescending: Boolean,
    isFilterActive: Boolean,
    filteredCount: Int,
    onSelectSortBy: (app.dazzit.player.data.LibrarySortBy) -> Unit,
    onToggleDescending: () -> Unit,
    onOpenFilters: () -> Unit,
    onDismiss: () -> Unit,
) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { onDismiss() },
        ) {
            val sortScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .dapScroll(sortScroll)
                    .verticalScroll(sortScroll)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Sort Library By", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${sortBy.title} · ${if (sortDescending) "Descending" else "Ascending"}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                app.dazzit.player.data.LibrarySortBy.entries.forEach { option ->
                    val isSelected = sortBy == option
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else Color.Transparent,
                            )
                            .clickable {
                                onSelectSortBy(option)
                                onDismiss()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("library_sort_option_${option.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = option.subtitle,
                                style = MonoSmStyle,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isSelected) {
                            Text(
                                text = if (sortDescending) "DESC" else "ASC",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                app.dazzit.player.ui.hig.HigButton(
                    text = if (isFilterActive) "Filters & Saved Views (${filteredCount})" else "Filters & Saved Views",
                    onClick = {
                        onOpenFilters()
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("library_sort_open_filters_button"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Close",
                        onClick = { onDismiss() },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = if (sortDescending) "Switch to Asc" else "Switch to Desc",
                        onClick = {
                            onToggleDescending()
                            onDismiss()
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f).testTag("library_sort_flip_order_button"),
                    )
                }
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryPlaylistPickerSheet(
    track: LibraryTrack,
    customPlaylists: List<app.dazzit.player.data.CustomPlaylist>,
    isFilterActive: Boolean,
    filteredCount: Int,
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit,
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit,
    onOpenFilters: () -> Unit,
    onDismiss: () -> Unit,
) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { onDismiss() },
        ) {
            val pickerScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .dapScroll(pickerScroll)
                    .verticalScroll(pickerScroll)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Add to Playlist", style = MaterialTheme.typography.titleMedium)
                if (customPlaylists.isEmpty()) {
                    Text(
                        text = "No playlists yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    customPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onAddTrackToPlaylist(pl.id, track)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = pl.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${pl.trackIds.size}",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                app.dazzit.player.ui.hig.HigButton(
                    text = if (isFilterActive) "Filters & Saved Views (${filteredCount})" else "Filters & Saved Views",
                    onClick = {
                        onOpenFilters()
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("library_sort_open_filters_button"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        onClick = { onDismiss() },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "New Playlist",
                        onClick = {
                            onCreatePlaylist(track.title.take(24).ifBlank { "New Playlist" }, listOf(track))
                            onDismiss()
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryDeletePlaylistSheet(
    isFilterActive: Boolean,
    filteredCount: Int,
    onOpenFilters: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { onDismiss() },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Delete Playlist", style = MaterialTheme.typography.titleMedium)
                Text("Remove playlist only?", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                app.dazzit.player.ui.hig.HigButton(
                    text = if (isFilterActive) "Filters & Saved Views (${filteredCount})" else "Filters & Saved Views",
                    onClick = {
                        onOpenFilters()
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("library_sort_open_filters_button"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        onClick = { onDismiss() },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Delete",
                        onClick = {
                            onConfirmDelete()
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                        modifier = Modifier.weight(1f).testTag("confirm_delete_playlist"),
                    )
                }
            }
        }
}
