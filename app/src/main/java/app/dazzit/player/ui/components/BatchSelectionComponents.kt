package app.dazzit.player.ui.components

import app.dazzit.player.ui.hasEditableTags
import androidx.compose.material.icons.outlined.Edit
import app.dazzit.player.ui.hig.cardVeil
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigMaterial
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.hig.tintColor
import app.dazzit.player.ui.theme.EditorialDisplayFontFamily
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MetaPillShape
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import coil.compose.AsyncImage
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Pure range-selection computation for long-press + vertical drag/slide batch selection.
 */
fun computeBatchDragRangeSelection(
    orderedIds: List<String>,
    baseSelection: Set<String>,
    anchorIndex: Int,
    currentIndex: Int,
    selecting: Boolean = true,
): LinkedHashSet<String> {
    val result = LinkedHashSet<String>(baseSelection)
    if (orderedIds.isEmpty()) return result
    val clampedAnchor = anchorIndex.coerceIn(0, orderedIds.lastIndex)
    val clampedCurrent = currentIndex.coerceIn(0, orderedIds.lastIndex)
    val low = minOf(clampedAnchor, clampedCurrent)
    val high = maxOf(clampedAnchor, clampedCurrent)
    for (i in low..high) {
        val id = orderedIds[i]
        if (selecting) result.add(id) else result.remove(id)
    }
    return result
}

@Stable
class BatchTrackSelectionState {
    var selectedIds by mutableStateOf<Set<String>>(linkedSetOf())
        private set

    var isMenuOpen by mutableStateOf(false)

    val count: Int get() = selectedIds.size
    val isActive: Boolean get() = selectedIds.isNotEmpty()

    fun isSelected(trackId: String): Boolean = trackId in selectedIds

    fun toggle(trackId: String) {
        val next = LinkedHashSet(selectedIds)
        if (!next.add(trackId)) next.remove(trackId)
        selectedIds = next
        if (next.isEmpty()) isMenuOpen = false
    }

    fun applyDragRange(
        orderedIds: List<String>,
        baseSelection: Set<String>,
        anchorIndex: Int,
        currentIndex: Int,
        selecting: Boolean = true,
    ) {
        selectedIds = computeBatchDragRangeSelection(
            orderedIds = orderedIds,
            baseSelection = baseSelection,
            anchorIndex = anchorIndex,
            currentIndex = currentIndex,
            selecting = selecting,
        )
    }

    fun selectAll(tracks: List<LibraryTrack>) {
        val next = LinkedHashSet<String>()
        tracks.forEach { next.add(it.id) }
        selectedIds = next
    }

    fun clear() {
        selectedIds = linkedSetOf()
        isMenuOpen = false
    }

    fun resolveSelectedTracks(allTracks: List<LibraryTrack>): List<LibraryTrack> {
        if (selectedIds.isEmpty()) return emptyList()
        val byId = allTracks.associateBy { it.id }
        return selectedIds.mapNotNull { byId[it] }
    }
}

@Composable
fun rememberBatchTrackSelectionState(): BatchTrackSelectionState =
    remember { BatchTrackSelectionState() }

/**
 * Enables long-press + vertical drag/slide up-or-down batch selection across a [LazyListState]
 * without breaking normal scrolling, tapping, or single-track long-press Spotlight menus.
 *
 * - Normal swipe -> passes untouched to `LazyColumn`.
 * - Long-press + lift (without vertical drag > 18.dp) -> invokes [onSingleLongPress] if not in
 *   batch mode, or toggles the item if already in batch mode.
 * - Long-press + slide up or down -> immediately sweeps batch selection across every crossed
 *   track row, auto-scrolls near viewport edges, and opens the dedicated Batch Action Popup Menu
 *   on release when 2+ tracks are swept.
 */
fun Modifier.dragSlideBatchSelection(
    listState: LazyListState,
    orderedTracks: List<LibraryTrack>,
    selectionState: BatchTrackSelectionState,
    keyToTrackId: (Any) -> String?,
    onSingleLongPress: (LibraryTrack) -> Unit,
    onSelectionTick: () -> Unit = {},
): Modifier = composed {
    val latestTracks by rememberUpdatedState(orderedTracks)
    val latestKeyMapper by rememberUpdatedState(keyToTrackId)
    val spotlight = LocalSpotlightAnchorRegistry.current
    val latestSingleLongPress by rememberUpdatedState(onSingleLongPress)
    val latestTick by rememberUpdatedState(onSelectionTick)

    pointerInput(listState, selectionState) {
        val dragStartSlopPx = 18.dp.toPx()
        val edgeAutoScrollZonePx = 68.dp.toPx()
        val touchSlopPx = viewConfiguration.touchSlop
        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

        fun hitTrackAtY(y: Float): Pair<Int, LibraryTrack>? {
            val tracks = latestTracks
            if (tracks.isEmpty()) return null
            val byId = tracks.withIndex().associateBy { it.value.id }
            val visible = listState.layoutInfo.visibleItemsInfo
            val hit = visible.firstOrNull { y >= it.offset && y <= it.offset + it.size } ?: return null
            val trackId = latestKeyMapper(hit.key) ?: return null
            val indexed = byId[trackId] ?: return null
            return indexed.index to indexed.value
        }

        coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val startPos = down.position
                val initialHit = hitTrackAtY(startPos.y) ?: return@awaitEachGesture

                // Wait for long-press timeout while allowing normal taps/scrolls to pass through
                var longPressed = false
                val startTime = System.currentTimeMillis()
                while (true) {
                    val elapsed = System.currentTimeMillis() - startTime
                    val remaining = longPressTimeoutMs - elapsed
                    if (remaining <= 0L) {
                        longPressed = true
                        break
                    }
                    val event = withTimeoutOrNull(remaining) {
                        awaitPointerEvent(PointerEventPass.Initial)
                    }
                    if (event == null) {
                        longPressed = true
                        break
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        // Normal tap — let clickable handle it
                        return@awaitEachGesture
                    }
                    val dist = (change.position - startPos).getDistance()
                    if (dist > touchSlopPx) {
                        // Normal scroll — let LazyColumn scroll naturally
                        return@awaitEachGesture
                    }
                }

                if (!longPressed) return@awaitEachGesture

                val orderedIds = latestTracks.map { it.id }
                val anchorIndex = initialHit.first
                val anchorTrack = initialHit.second
                val baseSelection = LinkedHashSet(selectionState.selectedIds)
                val targetSelect = !selectionState.isSelected(anchorTrack.id)
                var hasDraggedIntoBatch = false
                var lastHoverIndex = anchorIndex
                var activePointerId = down.id

                // Track pointer until lift to distinguish single long-press from drag-slide sweep
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    // A row opened Spotlight during the hold. Its host now owns slide and release.
                    if (spotlight?.menuOpen == true) return@awaitEachGesture
                    val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
                    if (!change.pressed) {
                        change.consume()
                        break
                    }
                    if (change.positionChanged()) {
                        val dy = abs(change.position.y - startPos.y)
                        if (!hasDraggedIntoBatch && dy >= dragStartSlopPx) {
                            hasDraggedIntoBatch = true
                            selectionState.applyDragRange(
                                orderedIds = orderedIds,
                                baseSelection = baseSelection,
                                anchorIndex = anchorIndex,
                                currentIndex = anchorIndex,
                                selecting = targetSelect,
                            )
                            latestTick()
                        }
                        if (hasDraggedIntoBatch) {
                            change.consume()
                            val hit = hitTrackAtY(change.position.y)
                            if (hit != null && hit.first != lastHoverIndex) {
                                lastHoverIndex = hit.first
                                selectionState.applyDragRange(
                                    orderedIds = orderedIds,
                                    baseSelection = baseSelection,
                                    anchorIndex = anchorIndex,
                                    currentIndex = hit.first,
                                    selecting = targetSelect,
                                )
                                latestTick()
                            }
                            val viewportH = size.height.toFloat()
                            if (change.position.y < edgeAutoScrollZonePx) {
                                launch { listState.scrollBy(-22f) }
                            } else if (change.position.y > viewportH - edgeAutoScrollZonePx) {
                                launch { listState.scrollBy(22f) }
                            }
                        }
                    }
                }

                if (hasDraggedIntoBatch) {
                    if (selectionState.count >= 2) {
                        selectionState.isMenuOpen = true
                    }
                } else {
                    if (selectionState.isActive) {
                        selectionState.toggle(anchorTrack.id)
                        latestTick()
                    } else {
                        latestSingleLongPress(anchorTrack)
                    }
                }
            }
        }
    }
}

/**
 * Compact selection checkbox indicator shown beside tracks when batch selection is active.
 */
@Composable
fun BatchSelectionCheckBadge(
    selected: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val higColors = rememberHigColors()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .then(
                    if (selected) {
                        Modifier.background(higColors.accent, CircleShape)
                    } else {
                        Modifier.border(higHairline(), higColors.secondaryLabel, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            HigCheckmark(
                visible = selected,
                color = Color.White,
                size = 13.dp,
            )
        }
    }
}

/**
 * Floating bottom command pill shown whenever 1+ tracks are selected via batch mode.
 */
@Composable
fun BatchSelectionFloatingBar(
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onOpenBatchMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    AnimatedVisibility(
        visible = selectedCount > 0,
        enter = slideInVertically(motion.smoothSpringSpec()) { it } + fadeIn(motion.tweenSpec(180)),
        exit = slideOutVertically(motion.smoothSpringSpec()) { it } + fadeOut(motion.tweenSpec(150)),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest.cardVeil(0.96f),
            tonalElevation = 10.dp,
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                .testTag("batch_selection_floating_bar"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.testTag("batch_bar_clear_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear selection",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$selectedCount selected",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = "Drag or tap to select",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onSelectAll,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("batch_bar_select_all_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DoneAll,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(if (selectedCount >= totalCount && totalCount > 0) "All ($totalCount)" else "All")
                }
                Button(
                    onClick = onOpenBatchMenu,
                    shape = MetaPillShape,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("batch_bar_actions_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreHoriz,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text("Actions")
                }
            }
        }
    }
}

/**
 * Dedicated Batch Action Popup Menu — visually distinct from the single-track Spotlight menu.
 * Features a fanned multi-cover header, Select All / Clear controls, and a 2x2 Audiophile
 * Command Tile Grid for:
 *  1. Add to Playlist (with inline playlist picker / create-new dialog)
 *  2. Library (Saved)
 *  3. Likes
 *  4. Download (Highest Quality)
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BatchActionPopupHost(
    selectionState: BatchTrackSelectionState,
    allTracks: List<LibraryTrack>,
    customPlaylists: List<CustomPlaylist>,
    onAddToPlaylist: (playlistId: String, tracks: List<LibraryTrack>) -> Unit,
    onCreatePlaylist: (name: String, tracks: List<LibraryTrack>) -> Unit,
    onAddToLibrarySaved: (List<LibraryTrack>) -> Unit,
    onAddToLikes: (List<LibraryTrack>) -> Unit,
    onDownloadTracks: (List<LibraryTrack>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val selectedTracks = remember(selectionState.selectedIds, allTracks) {
        selectionState.resolveSelectedTracks(allTracks)
    }
    val isVisible = selectionState.isMenuOpen && selectedTracks.isNotEmpty()
    var showPlaylistPicker by remember { mutableStateOf(false) }

    BackHandler(enabled = isVisible) {
        selectionState.isMenuOpen = false
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(motion.tweenSpec(180)),
        exit = fadeOut(motion.tweenSpec(150)),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.56f else 0.78f),
                            Color.Black.copy(alpha = 0.84f),
                        ),
                    ),
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { selectionState.isMenuOpen = false },
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .testTag("batch_action_popup_overlay"),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.98f),
                tonalElevation = 14.dp,
                shadowElevation = 24.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                        RoundedCornerShape(26.dp),
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .testTag("batch_action_popup_card"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Header: fanned cover stack + count + Select All / Clear
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        val previewTracks = selectedTracks.take(3)
                        Box(
                            modifier = Modifier.size(width = 64.dp, height = 50.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            previewTracks.forEachIndexed { idx, track ->
                                Box(
                                    modifier = Modifier
                                        .offset(x = (idx * 10).dp)
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(1.5.dp, MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                ) {
                                    if (track.coverUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = upgradeYouTubeArtworkUrl(track.coverUrl),
                                            contentDescription = track.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        StitchTrackArtwork(
                                            uri = track.uri,
                                            coverUrl = track.coverUrl,
                                            contentDescription = track.title,
                                            maxDimPx = 336,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Batch Actions",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = EditorialDisplayFontFamily,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "${selectedTracks.size} of ${allTracks.size} tracks selected",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        IconButton(
                            onClick = { selectionState.isMenuOpen = false },
                            modifier = Modifier.testTag("batch_popup_close_btn"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Close batch menu",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // Select All / Clear quick pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = MetaPillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(MetaPillShape)
                                .clickable { selectionState.selectAll(allTracks) }
                                .testTag("batch_popup_select_all"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DoneAll,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(
                                    text = "Select All (${allTracks.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                        Surface(
                            shape = MetaPillShape,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(MetaPillShape)
                                .clickable { selectionState.clear() }
                                .testTag("batch_popup_clear"),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "Clear",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                    // 2x2 Audiophile Command Tile Grid (distinct from single-track list)
                    val streamableCount = selectedTracks.count { t ->
                        !t.isReferenceTone && (!t.videoId.isNullOrBlank() || t.uri == null || t.id.startsWith("yt:") || t.id.startsWith("spotify:"))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BatchCommandTile(
                            title = "Add to Playlist",
                            subtitle = "${customPlaylists.size} playlists",
                            icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
                            accent = MaterialTheme.colorScheme.primary,
                            testTag = "batch_action_add_playlist",
                            onClick = { showPlaylistPicker = true },
                            modifier = Modifier.weight(1f),
                        )
                        BatchCommandTile(
                            title = "Add to Library",
                            subtitle = "Saved section",
                            icon = Icons.Outlined.BookmarkAdd,
                            accent = MaterialTheme.colorScheme.secondary,
                            testTag = "batch_action_add_library",
                            onClick = {
                                onAddToLibrarySaved(selectedTracks)
                                selectionState.clear()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BatchCommandTile(
                            title = "Add to Likes",
                            subtitle = "${selectedTracks.size} tracks",
                            icon = Icons.Outlined.FavoriteBorder,
                            accent = MaterialTheme.colorScheme.tertiary,
                            testTag = "batch_action_add_likes",
                            onClick = {
                                onAddToLikes(selectedTracks)
                                selectionState.clear()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        BatchCommandTile(
                            title = "Download",
                            subtitle = if (streamableCount > 0) "$streamableCount max quality" else "Stream tracks",
                            icon = Icons.Outlined.Download,
                            accent = MaterialTheme.colorScheme.primary,
                            enabled = streamableCount > 0,
                            testTag = "batch_action_download",
                            onClick = {
                                onDownloadTracks(selectedTracks)
                                selectionState.clear()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    val editable = remember(selectedTracks) { selectedTracks.filter { it.hasEditableTags() } }
                    if (editable.isNotEmpty()) {
                        val editTags = app.dazzit.player.ui.screens.LocalPlayerExtraActions.current.onEditTags
                        BatchCommandTile(
                            title = "Edit Tags",
                            subtitle = if (editable.size == 1) "1 song" else "${editable.size} songs",
                            icon = Icons.Outlined.Edit,
                            accent = MaterialTheme.colorScheme.secondary,
                            testTag = "batch_action_edit_tags",
                            onClick = {
                                editTags(editable)
                                selectionState.clear()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (showPlaylistPicker && selectedTracks.isNotEmpty()) {
        var newName by remember { mutableStateOf("") }
        val higColors = rememberHigColors()
        val dialogShape = remember { ContinuousRoundedShape(HigRadius.menu) }
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showPlaylistPicker = false },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Add ${selectedTracks.size} tracks to playlist",
                    style = HigType.headline,
                    color = higColors.label,
                )
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("New playlist name") },
                    shape = ContinuousRoundedShape(HigRadius.control),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_new_playlist_input"),
                )
                if (newName.trim().isNotBlank()) {
                    HigButton(
                        text = "Create \"${newName.trim()}\"",
                        style = HigButtonStyle.Filled,
                        size = HigButtonSize.Large,
                        onClick = {
                            onCreatePlaylist(newName.trim(), selectedTracks)
                            showPlaylistPicker = false
                            selectionState.clear()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("batch_create_playlist_confirm"),
                    )
                }
                if (customPlaylists.isNotEmpty()) {
                    HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        customPlaylists.take(8).forEach { pl ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onAddToPlaylist(pl.id, selectedTracks)
                                        showPlaylistPicker = false
                                        selectionState.clear()
                                    }
                                    .testTag("batch_pick_playlist_${pl.id}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = pl.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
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
                    }
                }
                HigButton(
                    text = "Cancel",
                    style = HigButtonStyle.Gray,
                    onClick = { showPlaylistPicker = false },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun BatchCommandTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val alpha = if (enabled) 1f else 0.45f
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.cardVeil(0.92f),
        modifier = modifier
            .defaultMinSize(minHeight = 92.dp)
            .border(
                1.dp,
                if (enabled) accent.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                RoundedCornerShape(18.dp),
            )
            .applePressScale(0.95f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f * alpha)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent.copy(alpha = alpha),
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
