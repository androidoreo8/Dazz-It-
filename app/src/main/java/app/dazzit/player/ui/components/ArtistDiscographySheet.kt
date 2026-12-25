package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.rememberHigColors

/**
 * Reusable Artist All Songs / Full Discography / Album Other Versions sheet.
 * Groups all matching library tracks by title, album edition (deluxe / remastered / explicit),
 * and full artist catalog with live search and sort.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ArtistDiscographySheet(
    artistName: String,
    allTracks: List<LibraryTrack>,
    focusAlbumTitle: String? = null,
    onPlayTrack: (LibraryTrack) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = rememberHigColors()
    var tabIndex by remember { mutableStateOf(if (focusAlbumTitle != null) 2 else 0) }
    var search by remember { mutableStateOf("") }
    var sortByAlbum by remember { mutableStateOf(false) }

    val artistTracks = remember(artistName, allTracks) {
        allTracks.filter { it.artist.equals(artistName, ignoreCase = true) || it.artist.contains(artistName, ignoreCase = true) }
    }
    val filteredSongs = remember(artistTracks, search, sortByAlbum) {
        val q = search.trim()
        val matched = if (q.isBlank()) artistTracks else artistTracks.filter {
            it.title.contains(q, ignoreCase = true) || it.album.contains(q, ignoreCase = true)
        }
        if (sortByAlbum) matched.sortedWith(compareBy({ it.album.lowercase() }, { it.title.lowercase() }))
        else matched.sortedBy { it.title.lowercase() }
    }
    val albums = remember(artistTracks) {
        artistTracks.groupBy { it.album.ifBlank { "Single" } }
            .entries
            .sortedBy { it.key.lowercase() }
    }
    val otherVersions = remember(artistTracks, focusAlbumTitle) {
        if (focusAlbumTitle.isNullOrBlank()) {
            albums.filter { (album, _) ->
                val lower = album.lowercase()
                lower.contains("deluxe") || lower.contains("remaster") || lower.contains("expanded") || lower.contains("explicit") || lower.contains("edition")
            }
        } else {
            val baseKey = focusAlbumTitle
                .replace(Regex("\\((deluxe|remaster(ed)?|expanded|explicit|clean|bonus|anniversary|edition|special)[^)]*\\)", RegexOption.IGNORE_CASE), "")
                .trim()
                .lowercase()
            albums.filter { (album, _) ->
                album.lowercase().contains(baseKey) && !album.equals(focusAlbumTitle, ignoreCase = true)
            }
        }
    }

    HigSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .testTag("artist_discography_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = artistName.ifBlank { "Artist" },
                style = MaterialTheme.typography.titleLarge,
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            HigSegmentedControl(
                options = listOf("All Songs", "Discography", "Other Versions"),
                selectedIndex = tabIndex,
                onSelect = { tabIndex = it },
                modifier = Modifier.fillMaxWidth(),
            )
            if (tabIndex == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search songs or albums") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                HigSegmentedControl(
                    options = listOf("Sort: Title", "Sort: Album"),
                    selectedIndex = if (sortByAlbum) 1 else 0,
                    onSelect = { sortByAlbum = it == 1 },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when (tabIndex) {
                    0 -> {
                        items(filteredSongs, key = { it.id }) { track ->
                            HigListRow(
                                title = track.title,
                                subtitle = track.album.ifBlank { track.artist },
                                leading = {
                                    Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = colors.secondaryLabel)
                                },
                                onClick = {
                                    onPlayTrack(track)
                                    onDismiss()
                                },
                            )
                        }
                    }
                    1 -> {
                        items(albums, key = { it.key }) { (album, tracks) ->
                            HigListRow(
                                title = album,
                                subtitle = "${tracks.size} track${if (tracks.size == 1) "" else "s"}",
                                leading = {
                                    Icon(Icons.Outlined.Album, contentDescription = null, tint = colors.secondaryLabel)
                                },
                                onClick = {
                                    tracks.firstOrNull()?.let {
                                        onPlayTrack(it)
                                        onDismiss()
                                    }
                                },
                            )
                        }
                    }
                    else -> {
                        if (otherVersions.isEmpty()) {
                            item {
                                Text(
                                    text = "No alternate editions (deluxe, remastered, explicit) found in your library.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.secondaryLabel,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        } else {
                            items(otherVersions, key = { "alt_${it.key}" }) { (album, tracks) ->
                                HigListRow(
                                    title = album,
                                    subtitle = "${tracks.size} track${if (tracks.size == 1) "" else "s"}",
                                    leading = {
                                        Icon(Icons.Outlined.Album, contentDescription = null, tint = colors.secondaryLabel)
                                    },
                                    onClick = {
                                        tracks.firstOrNull()?.let {
                                            onPlayTrack(it)
                                            onDismiss()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
