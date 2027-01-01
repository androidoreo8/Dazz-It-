package app.dazzit.player.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.roundToInt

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

// A row tap must not silently start the next eligible song when the queue
// filters unavailable tracks. Play All intentionally uses the recursive list.
internal fun FolderLevelView.playFileAt(
    index: Int,
    canPlay: (LibraryTrack) -> Boolean,
    unavailable: () -> Unit,
    play: (List<LibraryTrack>, Int) -> Unit,
) {
    val selected = files.getOrNull(index) ?: return
    if (canPlay(selected)) play(files, index) else unavailable()
}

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
 * Builds the hierarchical folder level visible at [currentPath]: every immediate child folder
 * (with recursive track rollups and nested-folder counts) plus audio files directly inside it.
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
    val childDisplayNames = linkedMapOf<String, String>()
    val childNestedFolders = linkedMapOf<String, MutableSet<String>>()

    for (track in matchingTracks) {
        val segs = extractTrackFolderSegments(track)
        if (segs.size < currentPath.size) continue
        var matchesPrefix = true
        for (i in currentPath.indices) {
            if (!segs[i].equals(currentPath[i], ignoreCase = true)) {
                matchesPrefix = false
                break
            }
        }
        if (!matchesPrefix) continue

        underCurrent.add(track)
        if (segs.size == currentPath.size) {
            directFiles.add(track)
        } else {
            val childName = segs[currentPath.size]
            val key = childName.lowercase(Locale.US)
            childDisplayNames.putIfAbsent(key, childName)
            childBuckets.getOrPut(key) { mutableListOf() }.add(track)
            if (segs.size > currentPath.size + 1) {
                childNestedFolders.getOrPut(key) { linkedSetOf() }
                    .add(segs[currentPath.size + 1].lowercase(Locale.US))
            }
        }
    }

    val subfolders = childBuckets.entries
        .map { (key, list) ->
            val displayName = childDisplayNames[key] ?: key
            FolderChildEntry(
                name = displayName,
                fullPath = currentPath + displayName,
                subfolderCount = childNestedFolders[key]?.size ?: 0,
                recursiveTracks = list.sortedBy { it.title.lowercase(Locale.US) },
            )
        }
        .sortedBy { it.name.lowercase(Locale.US) }

    return FolderLevelView(
        currentPath = currentPath,
        subfolders = subfolders,
        files = directFiles.sortedBy { it.title.lowercase(Locale.US) },
        allTracksUnderCurrent = underCurrent.sortedBy { it.title.lowercase(Locale.US) },
    )
}

/**
 * File-manager-style hierarchical browser for Library → Folders with a Poweramp-style
 * folder list (folder name, parent path subtitle, track count, duration), smooth drill-down
 * and up navigation with the folder title morphing, one-tap Smart Playlist creation,
 * YouTube Music / Spotify sync triggers, and M3U8 export.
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
    canPlayFile: (LibraryTrack) -> Boolean,
    onFileUnavailable: () -> Unit,
    onCreateSmartPlaylist: (String, List<LibraryTrack>) -> Unit,
    onSyncPlaylistToYoutubeMusic: (String, List<LibraryTrack>) -> Unit,
    onSyncPlaylistToSpotify: (String, List<LibraryTrack>) -> Unit,
    onExportFolderM3u8: (String, List<LibraryTrack>) -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val motion = LocalDazzitMotion.current
    var currentPathKey by rememberSaveable { mutableStateOf("") }
    val currentPath = remember(currentPathKey) {
        currentPathKey.split('/').filter { it.isNotBlank() }
    }
    var smartPlaylistDialogFolder by remember { mutableStateOf<Pair<String, List<LibraryTrack>>?>(null) }

    val navigateTo: (List<String>) -> Unit = { target ->
        currentPathKey = target.joinToString("/")
    }
    val goUp: () -> Unit = {
        if (currentPath.isNotEmpty()) navigateTo(currentPath.dropLast(1))
    }

    BackHandler(enabled = currentPath.isNotEmpty()) {
        goUp()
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
        // Top bar: up-navigation pill + breadcrumb trail
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val canGoUp = currentPath.isNotEmpty()
            Row(
                modifier = Modifier
                    .weight(0.6f, fill = false)
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                        CircleShape,
                    )
                    .then(if (canGoUp) Modifier.clickable(onClick = goUp) else Modifier)
                    .padding(horizontal = 12.dp)
                    .then(
                        if (canGoUp) Modifier.testTag("folder_nav_up_button")
                        else Modifier.testTag("folder_hierarchy_pill"),
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ArrowUpward,
                    contentDescription = if (canGoUp) "Parent folder" else null,
                    tint = if (canGoUp) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
                Text(
                    text = "Folders Hierarchy",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier
                    .weight(0.4f)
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
                            navigateTo(currentPath.take(idx + 1))
                        },
                    )
                }
            }
        }

        // Hero folder title block: morphs smoothly when drilling down or up
        AnimatedContent(
            targetState = currentPathKey,
            transitionSpec = {
                if (!motion.enabled) {
                    androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                } else {
                    val forward = folderPathDepth(targetState) >= folderPathDepth(initialState)
                    val enter = slideInVertically(motion.smoothSpringSpec()) { h ->
                        if (forward) h / 3 else -h / 3
                    } + fadeIn(motion.microSpringSpec())
                    val exit = slideOutVertically(motion.smoothSpringSpec()) { h ->
                        if (forward) -h / 3 else h / 3
                    } + fadeOut(motion.microSpringSpec())
                    (enter togetherWith exit).using(SizeTransform(clip = false))
                }
            },
            label = "folderTitleMorph",
        ) { pathKey ->
            val path = remember(pathKey) { pathKey.split('/').filter { it.isNotBlank() } }
            val headerLevel = remember(tracks, path, searchQuery) {
                buildFolderLevel(tracks = tracks, currentPath = path, searchQuery = searchQuery)
            }
            val title = path.lastOrNull() ?: "All Local Folders"
            val parentLabel = remember(path) {
                (listOf("Device Storage") + path.dropLast(1)).joinToString(" / ")
            }
            val count = headerLevel.allTracksUnderCurrent.size
            val totalMs = remember(headerLevel.allTracksUnderCurrent) {
                headerLevel.allTracksUnderCurrent.sumOf { it.durationMs }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 6.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = (-0.4).sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = parentLabel,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.1.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = "$count ${if (count == 1) "track" else "tracks"} · ${formatTotalDuration(totalMs)}",
                        style = MonoMdStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                        maxLines = 1,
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
                val pillPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
                FilledTonalButton(
                    onClick = { onPlayTracks(level.allTracksUnderCurrent, 0) },
                    shape = CircleShape,
                    contentPadding = pillPadding,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("folder_play_all_button"),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Play (${level.allTracksUnderCurrent.size})",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                OutlinedButton(
                    onClick = {
                        smartPlaylistDialogFolder = currentFolderName to level.allTracksUnderCurrent
                    },
                    shape = CircleShape,
                    contentPadding = pillPadding,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("folder_smart_playlist_button"),
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.PlaylistAdd,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Smart Playlist",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                OutlinedButton(
                    onClick = { onExportFolderM3u8(currentFolderName, level.allTracksUnderCurrent) },
                    shape = CircleShape,
                    contentPadding = pillPadding,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("folder_export_m3u8_button"),
                ) {
                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Export M3U8",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        // Folder / file list: horizontal drill-down and up transitions
        AnimatedContent(
            targetState = currentPathKey,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            transitionSpec = {
                if (!motion.enabled) {
                    androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                } else {
                    val forward = folderPathDepth(targetState) >= folderPathDepth(initialState)
                    val enter = slideInHorizontally(motion.smoothSpringSpec()) { w ->
                        (w * 0.14f * if (forward) 1 else -1).roundToInt()
                    } + fadeIn(motion.microSpringSpec())
                    val exit = slideOutHorizontally(motion.smoothSpringSpec()) { w ->
                        (w * 0.10f * if (forward) -1 else 1).roundToInt()
                    } + fadeOut(motion.microSpringSpec())
                    enter togetherWith exit
                }
            },
            label = "folderLevelTransition",
        ) { pathKey ->
            val path = remember(pathKey) { pathKey.split('/').filter { it.isNotBlank() } }
            val levelForPath = remember(tracks, path, searchQuery) {
                buildFolderLevel(tracks = tracks, currentPath = path, searchQuery = searchQuery)
            }
            if (levelForPath.subfolders.isEmpty() && levelForPath.files.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = bottomInset)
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
                LazyColumn(
                    state = rememberLazyListState(),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomInset + 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = levelForPath.subfolders,
                        key = { "dir_${it.fullPath.joinToString("/")}" },
                    ) { dir ->
                        FolderRow(
                            dir = dir,
                            onOpen = { navigateTo(dir.fullPath) },
                            onCreateSmartPlaylist = { smartPlaylistDialogFolder = dir.name to dir.recursiveTracks },
                            onExportM3u8 = { onExportFolderM3u8(dir.name, dir.recursiveTracks) },
                        )
                    }

                    itemsIndexed(
                        items = levelForPath.files,
                        key = { _, track -> "file_${track.id}" },
                    ) { index, track ->
                        TrackFileRow(
                            track = track,
                            isActive = track.id == activeTrackId,
                            onClick = {
                                levelForPath.playFileAt(index, canPlayFile, onFileUnavailable, onPlayTracks)
                            },
                        )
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
private fun FolderRow(
    dir: FolderChildEntry,
    onOpen: () -> Unit,
    onCreateSmartPlaylist: () -> Unit,
    onExportM3u8: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val trackCount = dir.recursiveTracks.size
    val totalMs = remember(dir.recursiveTracks) { dir.recursiveTracks.sumOf { it.durationMs } }
    val losslessCount = remember(dir.recursiveTracks) { dir.recursiveTracks.count { it.codec.isLossless() } }
    val artTrack = remember(dir.recursiveTracks) { dir.recursiveTracks.firstOrNull { it.uri != null } }
    val parentLabel = remember(dir.fullPath) { folderParentLabel(dir.fullPath) }
    val meta = buildString {
        if (dir.subfolderCount > 0) {
            append("${dir.subfolderCount} ${if (dir.subfolderCount == 1) "folder" else "folders"} · ")
        }
        append("$trackCount ${if (trackCount == 1) "track" else "tracks"}")
        append(" · ${formatTotalDuration(totalMs)}")
        if (losslessCount > 0) append(" · $losslessCount lossless")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), shape)
            .clickable(onClick = onOpen)
            .padding(start = 10.dp, end = 2.dp, top = 9.dp, bottom = 9.dp)
            .testTag("folder_dir_${dir.name.lowercase(Locale.US)}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                            MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (artTrack != null) {
                StitchTrackArtwork(
                    uri = artTrack.uri,
                    coverUrl = artTrack.coverUrl,
                    contentDescription = null,
                    maxDimPx = 160,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp)),
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = "Folder",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(26.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(3.dp)
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xCC0B0E13))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = Color(0xFFF4F7FB),
                    modifier = Modifier.size(12.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = dir.name,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = parentLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = meta,
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onCreateSmartPlaylist,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                    contentDescription = "Create smart playlist from ${dir.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(
                onClick = onExportM3u8,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.FileDownload,
                    contentDescription = "Export ${dir.name} as M3U8",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TrackFileRow(
    track: LibraryTrack,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clip(shape)
            .background(
                if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.36f)
                else MaterialTheme.colorScheme.surfaceContainerLowest,
            )
            .border(
                width = 1.dp,
                color = if (isActive) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                },
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StitchTrackArtwork(
            uri = track.uri,
            coverUrl = track.coverUrl,
            contentDescription = track.title,
            maxDimPx = 120,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp)),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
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
            style = MonoSmStyle.copy(fontWeight = FontWeight.SemiBold),
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun folderParentLabel(fullPath: List<String>): String {
    val parents = fullPath.dropLast(1)
    return if (parents.isEmpty()) "Device Storage" else parents.joinToString(" / ")
}

private fun folderPathDepth(pathKey: String): Int =
    if (pathKey.isBlank()) 0 else pathKey.count { it == '/' } + 1

private fun formatTotalDuration(ms: Long): String {
    val totalSecs = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSecs / 3600L
    val mins = (totalSecs % 3600L) / 60L
    val secs = totalSecs % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%d:%02d", mins, secs)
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
            .defaultMinSize(minHeight = 44.dp)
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
