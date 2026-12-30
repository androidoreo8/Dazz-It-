package app.dazzit.player.ui.screens

import app.dazzit.player.data.PlaylistDisplayRow
import app.dazzit.player.data.PlaylistReference
import app.dazzit.player.data.sortedRows

import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.core.PlaylistSortOption
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.localOnly
import app.dazzit.player.stream.needsMatch
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.dap.dapTarget
import app.dazzit.player.ui.hig.higReorderRow
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryDrillDownOverlay(
    sortOption: PlaylistSortOption,
    onSortChange: (PlaylistSortOption) -> Unit,
    groupItem: LibraryBrowserItem,
    activeTrackId: String?,
    showExportButton: Boolean,
    collapseState: app.dazzit.player.ui.components.ScrollChromeCollapseState,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onDownloadPlaylist: (() -> Unit)?,
    onExportPlaylist: () -> Unit,
    onPlayTrackAt: (Int) -> Unit,
    onMoveTrack: (Int, Int) -> Unit,
    onMoreTrack: (LibraryTrack, String?) -> Unit,
    onRemoveMissing: (String) -> Unit,
) {
    val tracks = groupItem.tracks
    val isCustomPlaylist = groupItem.customPlaylistId != null
    val rows = remember(groupItem.playlistRows, tracks) {
        if (groupItem.playlistRows.isNotEmpty()) sortedRows(groupItem.playlistRows, tracks)
        else tracks.mapIndexed { i, track -> PlaylistDisplayRow(PlaylistReference("$i:${track.id}", track.id), track, i) }
    }
    val recovery = LocalAudioTools.current
    val unavailable by app.dazzit.player.core.UnavailableTracksStore.ids.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .testTag("library_drilldown_overlay"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val totalDurationLabel = formatDurationMs(tracks.sumOf { it.durationMs })
        val countLabel = "${rows.size} ${if (rows.size == 1) "song" else "songs"}"
        val dirOrSub = groupItem.subtitle.substringBefore(" · ").ifBlank { "" }
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = groupItem.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (dirOrSub.isNotBlank()) {
                Text(
                    text = dirOrSub,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "$countLabel · $totalDurationLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (tracks.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .applePressScale()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onPlayAll)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("drilldown_play_all"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "Play All",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .applePressScale()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            RoundedCornerShape(12.dp),
                        )
                        .clickable(onClick = onShuffleAll)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("drilldown_shuffle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shuffle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "Shuffle",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (groupItem.tracks.size > 1) {
                    var sortMenuOpen by remember { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { sortMenuOpen = true },
                            modifier = Modifier.size(48.dp).testTag("drilldown_sort"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "Sort songs",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        app.dazzit.player.ui.hig.HigPopoverMenu(
                            expanded = sortMenuOpen,
                            onDismissRequest = { sortMenuOpen = false },
                        ) {
                            PlaylistSortOption.entries.forEach { option ->
                                app.dazzit.player.ui.hig.HigMenuItem(
                                    title = option.label,
                                    checked = option == sortOption,
                                    onClick = {
                                        onSortChange(option)
                                        sortMenuOpen = false
                                    },
                                )
                            }
                        }
                    }
                }

                // Songs already on this phone have nothing to download.
                if (showExportButton && onDownloadPlaylist != null && tracks.any { it.uri == null || it.videoId != null }) {
                    IconButton(
                        onClick = onDownloadPlaylist,
                        modifier = Modifier.size(48.dp).testTag("drilldown_download_playlist"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = "Download playlist",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (showExportButton) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .applePressScale()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                RoundedCornerShape(12.dp),
                            )
                            .clickable(onClick = onExportPlaylist)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("drilldown_export_playlist"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.IosShare,
                            contentDescription = "Export playlist",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (rows.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                EmptyLibraryStage(title = "No tracks yet")
            }
        } else {
            val drillListState = rememberLazyListState()
            val drillScope = rememberCoroutineScope()
            var drillReverseSort by remember { mutableStateOf(false) }
            val canReorder = isCustomPlaylist && rows.size > 1 && !drillReverseSort && sortOption == PlaylistSortOption.MANUAL
            val keyedDrillTracks = remember(rows, drillReverseSort) {
                (if (drillReverseSort) rows.asReversed() else rows).map { (it.ref.key as Any) to it }
            }
            val drillReorder = app.dazzit.player.ui.hig.rememberHigLazyReorder(keyedDrillTracks, drillListState, onMoveTrack)
            val drillBrowserItems = remember(keyedDrillTracks) {
                keyedDrillTracks.map { (_, item) ->
                    val t = item.track ?: return@map groupItem.copy(id = item.ref.key, title = item.ref.issue, letter = '#')
                    LibraryBrowserItem(
                        id = "drill_${item.ref.key}",
                        title = t.title,
                        subtitle = t.artist,
                        codecLabel = t.codec.name,
                        isHiRes = t.codec.isLossless(),
                        durationLabel = formatDurationMs(t.durationMs),
                        bitrateLabel = "${t.bitrateKbps}kbps",
                        letter = t.title.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#',
                        primaryTrack = t,
                        tracks = listOf(t),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BrowseList(
                    state = drillListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .dapScroll(drillListState)
                        .nestedScroll(collapseState.nestedScrollConnection),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        drillReorder.items,
                        key = { _, row -> row.first },
                        contentType = { _, _ -> "drill_track" },
                    ) { idx, (rowKey, item) ->
                        val track = item.track
                        if (track == null) {
                            Row(
                                modifier = higReorderRow(drillReorder, rowKey).fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    listOf(item.ref.issue.ifBlank { "Unavailable" }, item.ref.title)
                                        .filter { it.isNotBlank() }.joinToString(" · "),
                                    modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                androidx.compose.material3.TextButton(onClick = { onRemoveMissing(item.ref.key) }) {
                                    Text("Remove")
                                }
                            }
                            return@itemsIndexed
                        }
                        val sourceLabel = if (isCustomPlaylist) playlistSourceLabel(track) else ""
                        val isPlayingTrack = track.id == activeTrackId
                        val actualIdx = item.playableIndex
                        val isMissingStream = track.needsMatch(unavailable, recovery?.savedMatchId(track))
                        val canRetry = recovery != null && !recovery.uiState.value.localOnly && isMissingStream
                        Row(
                            modifier = higReorderRow(drillReorder, rowKey)
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isPlayingTrack) MaterialTheme.colorScheme.surfaceContainerHighest
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                )
                                .border(
                                    width = if (isPlayingTrack) 1.dp else 0.dp,
                                    color = if (isPlayingTrack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .dapTarget { action ->
                                    if (action == app.dazzit.player.dap.Action.RADIAL_MENU) {
                                        onMoreTrack(track, item.ref.key.takeIf { isCustomPlaylist })
                                        true
                                    } else false
                                }
                                .combinedClickable(
                                    onClick = {
                                        if (canRetry && recovery != null) recovery.matchTarget.value = track
                                        else onPlayTrackAt(actualIdx)
                                    },
                                    onLongClick = { onMoreTrack(track, item.ref.key.takeIf { isCustomPlaylist }) },
                                )
                                .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)
                                .testTag("drilldown_track_${track.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StitchTrackArtwork(
                                uri = track.uri,
                                contentDescription = "${track.title} artwork",
                                maxDimPx = 192,
                                coverUrl = track.coverUrl,
                                isUnavailable = isMissingStream,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = when {
                                        isMissingStream -> MaterialTheme.colorScheme.onSurfaceVariant
                                        isPlayingTrack -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (isMissingStream) {
                                        if (canRetry) "Unavailable · Tap to find a match" else "Unavailable"
                                    } else {
                                        "$sourceLabel${track.artist} · ${track.codec.name} · ${formatDurationMs(track.durationMs)}"
                                    },
                                    style = MonoSmStyle,
                                    color = if (isMissingStream) Color(0xFFF87171) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (canReorder) {
                                app.dazzit.player.ui.hig.HigDragHandle(
                                    app.dazzit.player.ui.hig.higReorderHandle(drillReorder, rowKey, idx, track.title)
                                        .testTag("drilldown_drag_${track.id}"),
                                )
                            }
                            IconButton(
                                onClick = { onMoreTrack(track, item.ref.key.takeIf { isCustomPlaylist }) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("drilldown_more_${track.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreHoriz,
                                    contentDescription = "More actions for ${track.title}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (drillBrowserItems.size > 1) {
                    DrillScrollRail(
                        items = drillBrowserItems,
                        listState = drillListState,
                        onSelectIndex = { idx ->
                            drillScope.launch { drillListState.scrollToItem(idx) }
                        },
                        onToggleSort = { drillReverseSort = !drillReverseSort },
                    )
                }
            }
        }
    }
}

// A provider URI can represent a cloud item. Never open an unknown provider to test it.
@Composable
private fun playlistSourceLabel(track: LibraryTrack): String {
    if (track.isReferenceTone) return "Test signal · "
    if (!track.canPlayOffline()) {
        return if (track.videoId != null || app.dazzit.player.stream.server.ServerLinks.isServerTrack(track.id) ||
            app.dazzit.player.data.LinkedTracks.isRememberable(track)) "Online only · " else "No local file · "
    }
    val uri = track.uri ?: return "No local file · "
    val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
    return androidx.compose.runtime.key(uri) {
        val status = androidx.compose.runtime.produceState("Indexed · ", uri) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val readable = try {
                    when {
                        uri.scheme == "file" -> java.io.File(uri.path.orEmpty()).let { it.isFile && it.canRead() }
                        uri.authority == "com.android.externalstorage.documents" ||
                            (uri.authority == "media" && uri.pathSegments.getOrNull(1) == "audio") ->
                            resolver.openFileDescriptor(uri, "r")?.use { true } ?: false
                        else -> null
                    }
                } catch (_: java.io.IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                } catch (_: IllegalArgumentException) {
                    false
                }
                when (readable) {
                    true -> "Local file · "
                    false -> "File unavailable · "
                    null -> "Access unverified · "
                }
            }
        }
        status.value
    }
}
