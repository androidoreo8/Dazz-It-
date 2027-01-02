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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.hardware.MediaFolders
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.roundToInt

/** One folder that holds songs itself, wherever it sits on the device. */
data class FolderChildEntry(
    val name: String,
    val fullPath: List<String>,
    val files: List<LibraryTrack>,
) {
    /** Cards and systems disagree about capitals, so the same folder must not appear twice. */
    val key: String = folderKey(fullPath)
}

internal fun folderKey(path: List<String>): String = path.joinToString("/").lowercase(Locale.US)

// A row tap must not silently start the next eligible song when the queue
// filters unavailable tracks.
internal fun List<LibraryTrack>.playFileAt(
    index: Int,
    canPlay: (LibraryTrack) -> Boolean,
    unavailable: () -> Unit,
    play: (List<LibraryTrack>, Int) -> Unit,
) {
    val selected = getOrNull(index) ?: return
    if (canPlay(selected)) play(this, index) else unavailable()
}

/**
 * Reads the folder path from a song's address, for both picked folders and plain files.
 */
fun extractTrackFolderSegments(track: LibraryTrack): List<String> {
    if (track.isReferenceTone) return listOf("Core Test Signals")
    val uri = track.uri ?: return listOf("Local Library")
    if (MediaFolders.isMedia(uri)) return MediaFolders.of(uri) ?: listOf("Device Storage")
    val decodedLast = runCatching { Uri.decode(uri.lastPathSegment.orEmpty()) }.getOrDefault(uri.lastPathSegment.orEmpty())
    val decodedPath = runCatching { Uri.decode(uri.path.orEmpty()) }.getOrDefault(uri.path.orEmpty())
    val candidate = when {
        decodedLast.contains('/') || decodedLast.contains(':') -> decodedLast
        decodedPath.contains(':') -> decodedPath.substringAfterLast("/document/", decodedPath)
        decodedPath.count { it == '/' } >= 2 -> decodedPath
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
 * Every folder that directly holds songs, side by side in one list. A folder inside another
 * folder is an equal entry, and each folder counts only its own songs.
 */
fun buildFolderList(tracks: List<LibraryTrack>, searchQuery: String = ""): List<FolderChildEntry> {
    val query = searchQuery.trim().lowercase(Locale.US)
    val paths = HashMap<String, List<String>>()
    val files = HashMap<String, MutableList<LibraryTrack>>()
    for (track in tracks) {
        if (track.videoId != null) continue
        val path = extractTrackFolderSegments(track)
        val matches = query.isEmpty() || track.title.lowercase(Locale.US).contains(query) ||
            track.artist.lowercase(Locale.US).contains(query) ||
            track.album.lowercase(Locale.US).contains(query) ||
            path.any { it.lowercase(Locale.US).contains(query) }
        if (!matches) continue
        val key = folderKey(path)
        paths.putIfAbsent(key, path)
        files.getOrPut(key) { mutableListOf() }.add(track)
    }
    return files.map { (key, songs) ->
        val path = paths.getValue(key)
        FolderChildEntry(path.last(), path, songs.sortedBy { it.title.lowercase(Locale.US) })
    }.sortedWith(compareBy({ it.name.lowercase(Locale.US) }, { it.key }))
}

/**
 * Library → Folders: one flat list of every folder with songs (name, where it sits, song count,
 * duration). Opening one shows its own songs; going back returns to the same place in the list.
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
    var openKey by rememberSaveable { mutableStateOf("") }
    var smartPlaylistDialogFolder by remember { mutableStateOf<Pair<String, List<LibraryTrack>>?>(null) }

    val mediaPaths by MediaFolders.paths.collectAsStateWithLifecycle()
    val folders = remember(tracks, searchQuery, mediaPaths) { buildFolderList(tracks, searchQuery) }
    val allSongs = remember(folders) { folders.flatMap { it.files } }
    val foldersByKey = remember(folders) { folders.associateBy { it.key } }
    // Kept outside the transition so leaving a folder returns to the same row.
    val listState = rememberLazyListState()
    val goUp: () -> Unit = { openKey = "" }

    BackHandler(enabled = openKey.isNotEmpty(), onBack = goUp)

    val openSongs = if (openKey.isEmpty()) allSongs else foldersByKey[openKey]?.files.orEmpty()
    val currentFolderName = if (openKey.isEmpty()) "All Folders" else foldersByKey[openKey]?.name ?: openKey.substringAfterLast('/')

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("folder_file_manager"),
    ) {
        if (openKey.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), CircleShape)
                    .clickable(onClick = goUp)
                    .padding(horizontal = 12.dp)
                    .testTag("folder_nav_up_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp),
                )
                Text(
                    text = "All Folders",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }

        // Hero folder title block: morphs smoothly when drilling down or up
        AnimatedContent(
            targetState = openKey,
            transitionSpec = {
                if (!motion.enabled) {
                    androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                } else {
                    val forward = targetState.isNotEmpty()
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
            val folder = foldersByKey[pathKey]
            val songs = if (pathKey.isEmpty()) allSongs else folder?.files.orEmpty()
            val title = if (pathKey.isEmpty()) "All Folders" else folder?.name ?: pathKey.substringAfterLast('/')
            val subtitle = when {
                folder != null -> folderParentLabel(folder.fullPath)
                pathKey.isEmpty() -> "${folders.size} ${if (folders.size == 1) "folder" else "folders"}"
                else -> ""
            }
            val count = songs.size
            val totalMs = remember(songs) { songs.sumOf { it.durationMs } }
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
                    text = subtitle,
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
                        text = "$count ${if (count == 1) "track" else "tracks"}, ${formatTotalDuration(totalMs)}",
                        style = MonoMdStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                        maxLines = 1,
                    )
                }
            }
        }

        // Current Folder Quick Actions (Play All / Smart Playlist / Export M3U8)
        if (openSongs.isNotEmpty()) {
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
                    onClick = { onPlayTracks(openSongs, 0) },
                    shape = CircleShape,
                    contentPadding = pillPadding,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("folder_play_all_button"),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Play (${openSongs.size})",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                OutlinedButton(
                    onClick = {
                        smartPlaylistDialogFolder = currentFolderName to openSongs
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
                    onClick = { onExportFolderM3u8(currentFolderName, openSongs) },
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
            targetState = openKey,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            transitionSpec = {
                if (!motion.enabled) {
                    androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                } else {
                    val forward = targetState.isNotEmpty()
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
            val files = foldersByKey[pathKey]?.files.orEmpty()
            val root = pathKey.isEmpty()
            if (if (root) folders.isEmpty() else files.isEmpty()) {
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
                val activeListState = if (root) listState else rememberLazyListState()
                TrackLowRamScroll(activeListState)
                LazyColumn(
                    state = activeListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomInset + 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (root) items(
                        items = folders,
                        key = { "dir_${it.key}" },
                        contentType = { "folder_dir" },
                    ) { dir ->
                        FolderRow(
                            dir = dir,
                            onOpen = { openKey = dir.key },
                            onCreateSmartPlaylist = { smartPlaylistDialogFolder = dir.name to dir.files },
                            onExportM3u8 = { onExportFolderM3u8(dir.name, dir.files) },
                        )
                    }

                    itemsIndexed(
                        items = files,
                        key = { _, track -> "file_${track.id}" },
                        contentType = { _, _ -> "folder_file" },
                    ) { index, track ->
                        TrackFileRow(
                            track = track,
                            isActive = track.id == activeTrackId,
                            onClick = {
                                files.playFileAt(index, canPlayFile, onFileUnavailable, onPlayTracks)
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
                    text = "${folderTracks.size} tracks, $artistCount artists, $albumCount albums",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Uses each local track's title, artist, album, and duration metadata to match and sync directly to YouTube Music or Spotify, or save as a folder M3U8 file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = if (youtubeSignedIn) "Create & Sync to YouTube Music" else "Save & Sync (Sign into YouTube Music)",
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
    val trackCount = dir.files.size
    val totalMs = remember(dir.files) { dir.files.sumOf { it.durationMs } }
    val losslessCount = remember(dir.files) { dir.files.count { it.codec.isLossless() } }
    val artTrack = remember(dir.files) { dir.files.firstOrNull { it.uri != null } }
    val parentLabel = remember(dir.fullPath) { folderParentLabel(dir.fullPath) }
    val meta = buildString {
        append("$trackCount ${if (trackCount == 1) "track" else "tracks"}")
        append(", ${formatTotalDuration(totalMs)}")
        if (losslessCount > 0) append(", $losslessCount lossless")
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
                ).joinToString(", ").ifBlank { track.codec.name },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "${track.codec.name}, ${formatDurationMs(track.durationMs)}",
            style = MonoSmStyle.copy(fontWeight = FontWeight.SemiBold),
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun folderParentLabel(fullPath: List<String>): String {
    val parents = fullPath.dropLast(1)
    return if (parents.isEmpty()) "Device Storage" else parents.joinToString(" › ")
}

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
