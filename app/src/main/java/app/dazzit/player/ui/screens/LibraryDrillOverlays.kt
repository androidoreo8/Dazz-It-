package app.dazzit.player.ui.screens

import app.dazzit.player.ui.components.spotlightAnchorBounds
import app.dazzit.player.data.PlaylistDisplayRow
import app.dazzit.player.data.PlaylistReference
import app.dazzit.player.data.sortedRows

import app.dazzit.player.ui.canPlayOffline
import app.dazzit.player.core.PlaylistSortOption
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigPopoverMenu
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
    bottomInset: androidx.compose.ui.unit.Dp,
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

    val drillListState = rememberLazyListState()
    app.dazzit.player.ui.components.TrackLowRamScroll(drillListState)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp)
            .testTag("library_drilldown_overlay"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val countLabel = songCount(rows.size)
        // The cover changes size each frame while the header folds. The collection doesn't.
        val lengthLabel = remember(tracks) { detailLength(tracks.map { it.durationMs }) }
        val dirOrSub = remember(groupItem.subtitle) { groupItem.subtitle.replace(countSuffix, "") }
        // Long lists trade artwork size for rows once scrolled. Short ones stay put, so the
        // taller list can never make itself unscrollable and flicker.
        val collapsed by remember(drillListState, rows.size) {
            derivedStateOf { rows.size > 10 && drillListState.firstVisibleItemIndex > 0 }
        }
        val motion = LocalDazzitMotion.current
        val openArtSize = if (LocalDazzitAdaptive.current.heightDp < 600.dp) 72.dp else 112.dp
        val artSize by animateDpAsState(
            targetValue = if (collapsed) 44.dp else openArtSize,
            animationSpec = motion.smoothSpringSpec(),
            label = "drillArtSize",
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tracks.isNotEmpty()) {
                val lead = groupItem.primaryTrack
                val localOnly = recovery?.uiState?.value?.localOnly == true
                val coverUrl = if (localOnly) "" else lead.coverUrl
                StitchTrackArtwork(
                    uri = if (coverUrl.isBlank()) lead.uri else null,
                    contentDescription = null,
                    maxDimPx = 384,
                    coverUrl = coverUrl,
                    modifier = Modifier
                        .size(artSize)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = groupItem.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (collapsed) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                if (dirOrSub.isNotBlank() && dirOrSub != countLabel && !collapsed) {
                    Text(
                        text = dirOrSub,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = detailMeta(countLabel, lengthLabel),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (tracks.isNotEmpty()) {
            // Both words stay whole beside the More button; the icons go first on a narrow screen.
            val showIcons = LocalDazzitAdaptive.current.widthDp >= 360.dp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HigButton(
                    text = "Play",
                    onClick = onPlayAll,
                    size = HigButtonSize.Large,
                    leadingIcon = Icons.Filled.PlayArrow.takeIf { showIcons },
                    modifier = Modifier.weight(1f).testTag("drilldown_play_all"),
                )
                HigButton(
                    text = "Shuffle",
                    onClick = onShuffleAll,
                    style = HigButtonStyle.Tinted,
                    size = HigButtonSize.Large,
                    leadingIcon = Icons.Outlined.Shuffle.takeIf { showIcons },
                    modifier = Modifier.weight(1f).testTag("drilldown_shuffle"),
                )
                // Songs already on this phone have nothing to download.
                val downloadable = remember(tracks, showExportButton, onDownloadPlaylist != null) {
                    onDownloadPlaylist != null && showExportButton && tracks.any { it.uri == null || it.videoId != null }
                }
                val download = onDownloadPlaylist?.takeIf { downloadable }
                val canSort = tracks.size > 1
                if (canSort || showExportButton) {
                    var menuOpen by remember { mutableStateOf(false) }
                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(48.dp).testTag("drilldown_more"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreHoriz,
                                contentDescription = "More actions",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HigPopoverMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            alignEnd = true,
                        ) {
                            if (download != null) {
                                HigMenuItem(
                                    title = "Download",
                                    icon = Icons.Outlined.Download,
                                    onClick = { menuOpen = false; download() },
                                    modifier = Modifier.testTag("drilldown_download_playlist"),
                                )
                            }
                            if (showExportButton) {
                                HigMenuItem(
                                    title = "Export",
                                    icon = Icons.Outlined.IosShare,
                                    onClick = { menuOpen = false; onExportPlaylist() },
                                    modifier = Modifier.testTag("drilldown_export_playlist"),
                                )
                            }
                            if (canSort) {
                                PlaylistSortOption.entries.forEach { option ->
                                    HigMenuItem(
                                        title = "Sort: ${option.label}",
                                        checked = option == sortOption,
                                        onClick = {
                                            onSortChange(option)
                                            menuOpen = false
                                        },
                                        modifier = Modifier.testTag("drilldown_sort_${option.name}"),
                                    )
                                }
                            }
                        }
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
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottomInset + 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        drillReorder.items,
                        key = { _, row -> row.first },
                        contentType = { _, _ -> "drill_track" },
                    ) { idx, (rowKey, item) ->
                        // Only a manually ordered playlist has drag handles or needs the lift layer.
                        val rowModifier = if (canReorder) higReorderRow(drillReorder, rowKey) else Modifier
                        val track = item.track
                        if (track == null) {
                            Row(
                                modifier = rowModifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    listOf(item.ref.issue.ifBlank { "Unavailable" }, item.ref.title)
                                        .filter { it.isNotBlank() }.joinToString(", "),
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
                            modifier = rowModifier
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
                                .spotlightAnchorBounds(track.id)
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
                                .semantics { if (isPlayingTrack) stateDescription = "Now playing" }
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
                                        if (canRetry) "Unavailable. Tap to find a match" else "Unavailable"
                                    } else {
                                        "$sourceLabel${track.artist}, ${track.codec.name}, ${formatDurationMs(track.durationMs)}"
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
                    Box(Modifier.padding(bottom = bottomInset)) {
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
}

// Drop only the trailing count: names such as "Tyler, The Creator" keep their comma.
private val countSuffix = Regex(""", \d+ (?:songs?|tracks?)\b.*$""", RegexOption.IGNORE_CASE)

// Small cache avoids re-opening ContentResolver descriptors on every scroll back/forth in a playlist.
private val playlistSourceReadability = android.util.LruCache<String, Int>(512)

// A provider URI can represent a cloud item. Never open an unknown provider to test it.
@Composable
private fun playlistSourceLabel(track: LibraryTrack): String {
    if (track.isReferenceTone) return "Test signal, "
    if (!track.canPlayOffline()) {
        return if (track.videoId != null || app.dazzit.player.stream.server.ServerLinks.isServerTrack(track.id) ||
            app.dazzit.player.data.LinkedTracks.isRememberable(track)) "Online only, " else "No local file, "
    }
    val uri = track.uri ?: return "No local file, "
    val uriKey = uri.toString()
    val cached = remember(uriKey) { playlistSourceReadability.get(uriKey) }
    if (cached != null) {
        return when (cached) {
            1 -> "Local file, "
            0 -> "File unavailable, "
            else -> "Access unverified, "
        }
    }
    val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
    return androidx.compose.runtime.key(uri) {
        val status = androidx.compose.runtime.produceState("Indexed, ", uri) {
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
                val code = when (readable) {
                    true -> 1
                    false -> 0
                    null -> -1
                }
                playlistSourceReadability.put(uriKey, code)
                when (readable) {
                    true -> "Local file, "
                    false -> "File unavailable, "
                    null -> "Access unverified, "
                }
            }
        }
        status.value
    }
}
