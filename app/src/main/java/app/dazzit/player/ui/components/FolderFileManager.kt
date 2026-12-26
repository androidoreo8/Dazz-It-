package app.dazzit.player.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale

data class FolderChildEntry(
    val name: String,
    val fullPath: List<String>,
    val subfolderCount: Int,
    val recursiveTracks: List<LibraryTrack>,
)

data class FolderLevelView(
    val currentPath: List<String>,
    val subfolders: List<FolderChildEntry>,
    val files: List<LibraryTrack>,
    val allTracksUnderCurrent: List<LibraryTrack>,
)

/**
 * Extracts clean hierarchical path segments from a track URI so Library → Folders
 * behaves like a nested file manager regardless of SAF tree vs raw file URI format.
 */
fun extractTrackFolderSegments(track: LibraryTrack): List<String> {
    if (track.isReferenceTone) return listOf("Core Test Signals")
    val uri = track.uri ?: return listOf("Local Library")
    val decodedLast = runCatching { Uri.decode(uri.lastPathSegment.orEmpty()) }.getOrDefault(uri.lastPathSegment.orEmpty())
    val decodedPath = runCatching { Uri.decode(uri.path.orEmpty()) }.getOrDefault(uri.path.orEmpty())
    val candidate = when {
        decodedLast.contains('/') || decodedLast.contains(':') -> decodedLast
        decodedPath.contains(':') -> decodedPath.substringAfterLast("/document/", decodedPath)
        decodedPath.count { it == '/' } >= 2 && !decodedPath.startsWith("/external/audio/media/") -> decodedPath
        else -> ""
    }
    val cleanedPath = candidate
        .substringAfterLast(':', candidate)
        .substringBeforeLast('/', "")
        .removePrefix("/storage/emulated/0")
        .removePrefix("storage/emulated/0")
        .trim('/')
    if (cleanedPath.isBlank()) {
        val albumSeg = track.album.trim().takeIf { it.isNotBlank() && !it.equals("Unknown Album", ignoreCase = true) }
        val artistSeg = track.artist.trim().takeIf { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
        return listOfNotNull("Device Storage", artistSeg, albumSeg)
    }
    return cleanedPath.split('/')
        .map { it.trim() }
        .filter { it.isNotBlank() && it != "." && it != ".." }
        .ifEmpty { listOf("Device Storage") }
}

/**
 * Builds the immediate subfolders and audio files visible at [currentPath].
 */
fun buildFolderLevel(
    tracks: List<LibraryTrack>,
    currentPath: List<String>,
    searchQuery: String = "",
): FolderLevelView {
    val cleanQuery = searchQuery.trim().lowercase(Locale.US)
    val localOnly = tracks.filter { it.videoId == null }
    val matchingTracks = if (cleanQuery.isEmpty()) {
        localOnly
    } else {
        localOnly.filter { t ->
            t.title.lowercase(Locale.US).contains(cleanQuery) ||
                t.artist.lowercase(Locale.US).contains(cleanQuery) ||
                t.album.lowercase(Locale.US).contains(cleanQuery) ||
                extractTrackFolderSegments(t).any { seg -> seg.lowercase(Locale.US).contains(cleanQuery) }
        }
    }

    val underCurrent = mutableListOf<LibraryTrack>()
    val directFiles = mutableListOf<LibraryTrack>()
    val childBuckets = linkedMapOf<String, MutableList<LibraryTrack>>()
    val childFullPaths = linkedMapOf<String, List<String>>()

    if (currentPath.isEmpty()) {
        // Poweramp-style flat folder list: every folder directly containing audio appears
        // on one equal top-level layer regardless of subfolder nesting.
        for (track in matchingTracks) {
            val segs = extractTrackFolderSegments(track)
            val key = segs.joinToString("/") { it.lowercase(Locale.US) }
            underCurrent.add(track)
            childBuckets.getOrPut(key) { mutableListOf() }.add(track)
            childFullPaths.putIfAbsent(key, segs)
        }
        val flatFolders = childBuckets.entries
            .map { (key, list) ->
                val fullPath = childFullPaths[key].orEmpty()
                FolderChildEntry(
                    name = fullPath.lastOrNull() ?: "Local Library",
                    fullPath = fullPath,
                    subfolderCount = 0,
                    recursiveTracks = list.sortedBy { it.title.lowercase(Locale.US) },
                )
            }
            .sortedBy { it.name.lowercase(Locale.US) }
        return FolderLevelView(
            currentPath = currentPath,
            subfolders = flatFolders,
            files = emptyList(),
            allTracksUnderCurrent = underCurrent.sortedBy { it.title.lowercase(Locale.US) },
        )
    }

    for (track in matchingTracks) {
        val segs = extractTrackFolderSegments(track)
        if (segs.size != currentPath.size) continue
        var matchesPrefix = true
        for (i in currentPath.indices) {
            if (!segs[i].equals(currentPath[i], ignoreCase = true)) {
                matchesPrefix = false
                break
            }
        }
        if (!matchesPrefix) continue
        underCurrent.add(track)
        directFiles.add(track)
    }

    return FolderLevelView(
        currentPath = currentPath,
        subfolders = emptyList(),
        files = directFiles.sortedBy { it.title.lowercase(Locale.US) },
        allTracksUnderCurrent = underCurrent.sortedBy { it.title.lowercase(Locale.US) },
    )
}

/**
 * File-manager-style hierarchical browser for Library → Folders with breadcrumbs,
 * nested navigation, one-tap Smart Playlist creation from folder metadata,
 * direct YouTube Music & Spotify sync triggers, and simplified M3U8 export.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun FolderFileManagerBrowser(
    tracks: List<LibraryTrack>,
    activeTrackId: String?,
    searchQuery: String,
    youtubeSignedIn: Boolean,
    spotifyReady: Boolean,
    onPlayTracks: (List<LibraryTrack>, Int) -> Unit,
    onCreateSmartPlaylist: (String, List<LibraryTrack>) -> Unit,
    onSyncPlaylistToYoutubeMusic: (String, List<LibraryTrack>) -> Unit,
    onSyncPlaylistToSpotify: (String, List<LibraryTrack>) -> Unit,
    onExportFolderM3u8: (String, List<LibraryTrack>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var currentPathKey by rememberSaveable { mutableStateOf("") }
    val currentPath = remember(currentPathKey) {
        currentPathKey.split('/').filter { it.isNotBlank() }
    }
    var smartPlaylistDialogFolder by remember { mutableStateOf<Pair<String, List<LibraryTrack>>?>(null) }

    BackHandler(enabled = currentPath.isNotEmpty()) {
        currentPathKey = currentPath.dropLast(1).joinToString("/")
    }

    val level = remember(tracks, currentPath, searchQuery) {
        buildFolderLevel(tracks = tracks, currentPath = currentPath, searchQuery = searchQuery)
    }

    val currentFolderName = currentPath.lastOrNull() ?: "All Local Folders"

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("folder_file_manager"),
    ) {
        // Breadcrumb & Up Navigation Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (currentPath.isNotEmpty()) {
                IconButton(
                    onClick = { currentPathKey = currentPath.dropLast(1).joinToString("/") },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("folder_nav_up_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Parent folder",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BreadcrumbSegment(
                    label = "Folders",
                    selected = currentPath.isEmpty(),
                    onClick = { currentPathKey = "" },
                )
                currentPath.forEachIndexed { idx, seg ->
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    BreadcrumbSegment(
                        label = seg,
                        selected = idx == currentPath.lastIndex,
                        onClick = {
                            currentPathKey = currentPath.take(idx + 1).joinToString("/")
                        },
                    )
                }
            }
        }

        // Current Folder Quick Actions (Play All / Smart Playlist / Export M3U8)
        if (level.allTracksUnderCurrent.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { onPlayTracks(level.allTracksUnderCurrent, 0) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("folder_play_all_button"),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play (${level.allTracksUnderCurrent.size})")
                }
                OutlinedButton(
                    onClick = {
                        smartPlaylistDialogFolder = currentFolderName to level.allTracksUnderCurrent
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("folder_smart_playlist_button"),
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.PlaylistAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Smart Playlist")
                }
                OutlinedButton(
                    onClick = { onExportFolderM3u8(currentFolderName, level.allTracksUnderCurrent) },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("folder_export_m3u8_button"),
                ) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export M3U8")
                }
            }
        }

        if (level.subfolders.isEmpty() && level.files.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (searchQuery.isNotBlank()) "No matching folders or files" else "No local folders indexed yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            androidx.compose.foundation.layout.BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                val oneUiTopPad = if (maxHeight >= 520.dp) (maxHeight * 0.36f) else 6.dp
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = oneUiTopPad, bottom = 128.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                items(level.subfolders, key = { "dir_${it.fullPath.joinToString("/")}" }) { dir ->
                    val losslessCount = dir.recursiveTracks.count { it.codec.isLossless() }
                    val meta = buildString {
                        if (dir.subfolderCount > 0) {
                            append("${dir.subfolderCount} ${if (dir.subfolderCount == 1) "folder" else "folders"} · ")
                        }
                        append("${dir.recursiveTracks.size} ${if (dir.recursiveTracks.size == 1) "track" else "tracks"}")
                        if (losslessCount > 0) append(" · $losslessCount lossless")
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .clickable { currentPathKey = dir.fullPath.joinToString("/") }
                            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                            .testTag("folder_dir_${dir.name.lowercase(Locale.US)}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = "Folder",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dir.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = meta,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { smartPlaylistDialogFolder = dir.name to dir.recursiveTracks },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                contentDescription = "Create smart playlist from ${dir.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { onExportFolderM3u8(dir.name, dir.recursiveTracks) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FileDownload,
                                contentDescription = "Export ${dir.name} as M3U8",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                items(level.files, key = { "file_${it.id}" }) { track ->
                    val isActive = track.id == activeTrackId
                    val fileIndex = level.files.indexOf(track).coerceAtLeast(0)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 60.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.36f)
                                else MaterialTheme.colorScheme.surfaceContainerLowest,
                            )
                            .clickable { onPlayTracks(level.files, fileIndex) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StitchTrackArtwork(
                            uri = track.uri,
                            contentDescription = track.title,
                            maxDimPx = 120,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull(
                                    track.artist.takeIf { it.isNotBlank() },
                                    track.album.takeIf { it.isNotBlank() },
                                ).joinToString(" · ").ifBlank { track.codec.name },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${track.codec.name} · ${formatDurationMs(track.durationMs)}",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            }
        }
    }

    smartPlaylistDialogFolder?.let { (folderName, folderTracks) ->
        val artistCount = remember(folderTracks) {
            folderTracks.map { it.artist }.filter { it.isNotBlank() }.distinct().size
        }
        val albumCount = remember(folderTracks) {
            folderTracks.map { it.album }.filter { it.isNotBlank() }.distinct().size
        }
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { smartPlaylistDialogFolder = null },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Smart Playlist: $folderName", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${folderTracks.size} tracks · $artistCount artists · $albumCount albums",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Uses each local track's title, artist, album, and duration metadata to match and sync directly to YouTube Music or Spotify, or save as a folder M3U8 file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = if (youtubeSignedIn) "Create & Sync to YouTube Music" else "Save & Sync (Sign into YT Music)",
                    onClick = {
                        onSyncPlaylistToYoutubeMusic(folderName, folderTracks)
                        smartPlaylistDialogFolder = null
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                    modifier = Modifier.fillMaxWidth(),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = if (spotifyReady) "Create & Sync to Spotify" else "Save & Sync (Connect Spotify)",
                    onClick = {
                        onSyncPlaylistToSpotify(folderName, folderTracks)
                        smartPlaylistDialogFolder = null
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.fillMaxWidth(),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Export Folder as M3U8",
                    onClick = {
                        onExportFolderM3u8(folderName, folderTracks)
                        smartPlaylistDialogFolder = null
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        onClick = { smartPlaylistDialogFolder = null },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Save Local Only",
                        onClick = {
                            onCreateSmartPlaylist(folderName, folderTracks)
                            smartPlaylistDialogFolder = null
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun BreadcrumbSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
