package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.core.PlaylistSortOption
import app.dazzit.player.core.PlaylistSorter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.ui.components.navMorphElement
import app.dazzit.player.ui.components.NavActionRow
import app.dazzit.player.ui.components.NavMorphKeys
import app.dazzit.player.ui.components.navDockWidthDp
import app.dazzit.player.ui.components.NavDockActions
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Image
import app.dazzit.player.data.LibraryFilterQuery
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.data.filterTracks
import app.dazzit.player.ui.components.LibraryFilterAndSavedViewsSheet
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.PinKind
import app.dazzit.player.data.SpeedDialPin
import app.dazzit.player.ui.components.speedDialActions
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.shownTrack
import app.dazzit.player.ui.allowsPlayback
import app.dazzit.player.ui.hasEditableTags
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigSheet
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.derivedStateOf
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.PlaylistNameDialog
import app.dazzit.player.ui.components.rememberPortraitPlaySwipeCornerMargins
import app.dazzit.player.ui.components.subpageRailInset
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.SpotlightContextMenuHost
import app.dazzit.player.ui.components.SpotlightMenuTarget
import app.dazzit.player.ui.components.StitchCollapsibleMiniplayerSlot
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchPrimaryNavRail
import app.dazzit.player.ui.components.TrackActionsSheet
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.libraryCardArtPx
import app.dazzit.player.ui.components.stitchArtworkMaxPx
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.dazzit.player.dap.dapCollection
import app.dazzit.player.dap.usingDapKeys
import app.dazzit.player.ui.components.observeVerticalScrollForChrome
import app.dazzit.player.ui.components.oneUiImeSearchDockPadding
import app.dazzit.player.ui.components.searchReveal
import app.dazzit.player.ui.components.rememberIsImeVisible
import app.dazzit.player.ui.components.rememberScrollChromeCollapseState
import app.dazzit.player.ui.components.StitchDockDeck
import app.dazzit.player.ui.components.rememberDockBackdrop
import app.dazzit.player.ui.components.rememberDockPageHeight
import app.dazzit.player.ui.hig.higBlurSource
import app.dazzit.player.ui.components.stitchActionPillOffset
import app.dazzit.player.ui.components.stitchDockTopPadding
import app.dazzit.player.ui.components.supportsCollapsedNavMiniplayer
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.liquidSurfaceActive
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

// The page always runs behind the bottom buttons. The portrait arcs and wheel only keep their
// focused card centered above them; their other cards still carry on underneath.
internal fun libraryStageUnderlapsDock(theme: LibraryTheme, landscape: Boolean): Boolean =
    landscape || theme == LibraryTheme.CLUSTER || theme == LibraryTheme.DOOR_FLIP || theme == LibraryTheme.WALL_3D

/** Height of the bottom buttons over a stage that draws behind them. Its focus sits midway above them. */
internal val LocalStageDock = androidx.compose.runtime.staticCompositionLocalOf { 0.dp }

/** Centres the stage on the screen, with the letter strip over its edge, or keeps it beside the strip. */
@Composable
private fun LibraryStageWithRail(
    centered: Boolean,
    modifier: Modifier,
    stage: @Composable () -> Unit,
    rail: @Composable () -> Unit,
) {
    androidx.compose.ui.layout.Layout(contents = listOf(stage, rail), modifier = modifier) { (stages, rails), constraints ->
        val strip = rails.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
        val stripWidth = strip.maxOfOrNull { it.width } ?: 0
        val width = (constraints.maxWidth - if (centered) 0 else stripWidth).coerceAtLeast(0)
        val body = stages.map {
            it.measure(androidx.compose.ui.unit.Constraints.fixed(width, constraints.maxHeight))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            body.forEach { it.placeRelative(0, 0) }
            strip.forEach { it.placeRelative(constraints.maxWidth - it.width, 0) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: DazzitUiState,
    onOpenNowPlaying: () -> Unit,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onAddFiles: () -> Unit,
    onAddFolder: (LibraryScanDepth) -> Unit,
    onScanLibrary: (LibraryScanDepth) -> Unit,
    onScanAllStorage: (LibraryScanDepth) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onPlayTrackList: (List<LibraryTrack>, Int, Boolean) -> Unit = { list, idx, _ ->
        list.getOrNull(idx)?.let(onSelectTrack)
    },
    onPlayNext: (LibraryTrack) -> Unit = {},
    onEnqueueTrack: (LibraryTrack) -> Unit = {},
    onRemoveTrackFromLibrary: (LibraryTrack) -> Unit = {},
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit = { _, _ -> },
    onRenamePlaylist: (String, String) -> Unit = { _, _ -> },
    onDeletePlaylist: (String) -> Unit = {},
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit = { _, _ -> },
    onRemoveTrackFromPlaylist: (String, String) -> Unit = { _, _ -> },
    onMoveTrackInPlaylist: (String, Int, Int) -> Unit = { _, _, _ -> },
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onDismissMiniplayer: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onImportPlaylist: () -> Unit = {},
    onExportPlaylist: (String, List<LibraryTrack>, PlaylistFormat) -> Unit = { _, _, _ -> },
    onNavigateEq: () -> Unit = {},
    onNavigateProbe: () -> Unit = {},
    pendingLibraryJump: Pair<LibraryCategory, String>? = null,
    onConsumePendingLibraryJump: () -> Unit = {},
    onSelectSortBy: (app.dazzit.player.data.LibrarySortBy) -> Unit = {},
) {
    var selectedCategory by rememberSaveable { mutableStateOf(LibraryCategory.SONGS) }
    var sortDescending by rememberSaveable { mutableStateOf(false) }
    var localSortBy by remember(uiState.settings.librarySortBy) {
        mutableStateOf(uiState.settings.librarySortBy)
    }
    var showSortOptionsDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var activeFilterQuery by remember { mutableStateOf(LibraryFilterQuery()) }
    val isFilterActive = activeFilterQuery != LibraryFilterQuery()
    val starRatings by StarRatingsStore.ratings.collectAsStateWithLifecycle()
    val filterContext = LocalContext.current
    LaunchedEffect(filterContext) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            StarRatingsStore.ensureLoaded(filterContext)
        }
    }
    val mediaPaths by app.dazzit.player.hardware.MediaFolders.paths.collectAsStateWithLifecycle()
    val filteredQueue = remember(uiState.queue, activeFilterQuery, starRatings, mediaPaths.takeIf { activeFilterQuery.folderContains.isNotBlank() }, uiState.settings.likedTrackIds) {
        if (!isFilterActive) uiState.queue
        else filterTracks(uiState.queue, activeFilterQuery, starRatings, uiState.settings.likedTrackIds)
    }
    var activeIndex by rememberSaveable { mutableIntStateOf(0) }
    var wallJumpNonce by remember { mutableIntStateOf(0) }
    var headerReadout by remember { mutableStateOf<String?>(null) }
    var showImportSheet by remember { mutableStateOf(false) }
    var showLinkImport by rememberSaveable { mutableStateOf(false) }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var activeDrillDownId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(pendingLibraryJump) {
        val jump = pendingLibraryJump ?: return@LaunchedEffect
        selectedCategory = jump.first
        searchQuery = jump.second
        searchExpanded = jump.second.isNotBlank()
        activeDrillDownId = null
        activeIndex = 0
        onConsumePendingLibraryJump()
    }
    var actionTargetTrack by remember { mutableStateOf<LibraryTrack?>(null) }
    var actionTargetFromPlaylistId by remember { mutableStateOf<String?>(null) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renamingPlaylistPair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var deletingPlaylistId by remember { mutableStateOf<String?>(null) }
    var exportingPlaylistPair by remember { mutableStateOf<Pair<String, List<LibraryTrack>>?>(null) }
    var showInfoForTrack by remember { mutableStateOf<LibraryTrack?>(null) }
    var lastTappedTrackId by remember { mutableStateOf<String?>(null) }
    var lastTappedTimeMs by remember { mutableLongStateOf(0L) }

    val vm = playerModel()
    val firstTapInstaPlay = uiState.settings.firstTapInstaPlay
    val adaptive = LocalDazzitAdaptive.current
    var editingCoverPlaylistKey by remember { mutableStateOf<String?>(null) }
    val playlistCoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { pickedUri ->
        val key = editingCoverPlaylistKey
        editingCoverPlaylistKey = null
        if (pickedUri != null && !key.isNullOrBlank()) {
            vm.savePlaylistCoverOverride(key, pickedUri)
        }
    }

    val handleTrackTap: (LibraryTrack) -> Unit = { track ->
        val now = SystemClock.elapsedRealtime()
        val alreadyActiveAndPlaying = uiState.activeTrack?.id == track.id && uiState.isPlaying
        val isQuickDoubleTap = lastTappedTrackId == track.id && (now - lastTappedTimeMs) <= 650L
        lastTappedTrackId = track.id
        lastTappedTimeMs = now
        if (alreadyActiveAndPlaying || isQuickDoubleTap) {
            onOpenNowPlaying()
        } else {
            onSelectTrack(track)
        }
    }

    val spotifyLiked = uiState.spotifyLikedTracks
    val mergedLikedTracks = remember(
        uiState.settings.likedTrackIds,
        uiState.queue,
        uiState.savedTracks,
        uiState.upNextQueue,
        uiState.activeTrack,
        uiState.youtubeLikedTracks,
        spotifyLiked,
    ) {
        val pool = (uiState.queue + uiState.savedTracks + uiState.upNextQueue + listOfNotNull(uiState.activeTrack) + uiState.youtubeLikedTracks + spotifyLiked)
            .distinctBy { it.id }
        val localLiked = pool.filter { it.id in uiState.settings.likedTrackIds }
        (localLiked + uiState.youtubeLikedTracks + spotifyLiked).distinctBy { it.videoId ?: it.id }
    }

    val visibleSource = visibleLibrarySource(uiState.settings.homeFeedMode, uiState.settings.librarySourceFilter)
    val buildResults = remember(
        filteredQueue,
        uiState.customPlaylists,
        uiState.spotifyPlaylists,
        uiState.youtubeMusicPlaylists,
        uiState.linkedTracks,
        uiState.settings.playlistCoverOverrides,
        uiState.settings.homeFeedMode,
        uiState.settings.librarySourceFilter,
        uiState.savedTracks,
        mergedLikedTracks,
        uiState.settings.localRecentlyAddedLimit,
        uiState.settings.streamingRecentlyAddedLimit,
        selectedCategory,
        sortDescending,
        localSortBy,
        mediaPaths.takeIf { selectedCategory == LibraryCategory.FOLDERS },
    ) {
        // Capture the category and sort before handing the immutable inputs to a worker.
        val category = selectedCategory
        val descending = sortDescending
        val sort = localSortBy
        fun build(query: String) = buildCategoryItems(
            queue = filteredQueue,
            category = category,
            sortDescending = descending,
            sortBy = sort,
            customPlaylists = uiState.customPlaylists,
            query = query,
            savedTracks = uiState.savedTracks,
            localRecentlyAddedLimit = uiState.settings.localRecentlyAddedLimit,
            streamingRecentlyAddedLimit = uiState.settings.streamingRecentlyAddedLimit,
            likedTracks = mergedLikedTracks,
            spotifyPlaylists = uiState.spotifyPlaylists,
            youtubeMusicPlaylists = uiState.youtubeMusicPlaylists,
            playlistCoverOverrides = uiState.settings.playlistCoverOverrides,
            homeFeedMode = uiState.settings.homeFeedMode,
            sourceFilter = visibleSource,
            linkedTracks = uiState.linkedTracks,
        )
        val builder: (String) -> Pair<String, List<LibraryBrowserItem>> = { build(it) }
        builder
    }
    // A source or category change invalidates old rows immediately. Only typing retains them.
    var results by remember(buildResults) { mutableStateOf(searchQuery to buildResults(searchQuery)) }
    LaunchedEffect(buildResults, searchQuery) {
        val requested = searchQuery
        if (requested != results.first) {
            val updated = librarySearch(requested, buildResults)
            if (searchQuery == requested) {
                results = requested to updated
                activeIndex = 0
            }
        }
    }
    val (headerTitle, items) = results.second

    val activeDrillDownItem = remember(items, activeDrillDownId) {
        activeDrillDownId?.let { id -> items.firstOrNull { it.id == id } }
    }

    LaunchedEffect(activeDrillDownId, items, uiState.isStartupReady) {
        if (uiState.isStartupReady && activeDrillDownId != null && activeDrillDownItem == null) {
            activeDrillDownId = null
        }
    }

    // A playlist pinned on Home, or the chosen start page. Declared after the guard above, which would clear it.
    val latestItems by rememberUpdatedState(items)
    LaunchedEffect(Unit) {
        LibraryOpenRequest.place.filterNotNull().collectLatest { place ->
            try {
                selectedCategory = place.category
                searchQuery = ""
                searchExpanded = false
                activeDrillDownId = place.itemId
                activeIndex = 0
                val id = place.itemId ?: return@collectLatest
                // Playlists from online accounts can arrive a moment later. After that the list stays open.
                withTimeoutOrNull(5_000L) { snapshotFlow { latestItems.any { it.id == id } }.first { it } } ?: return@collectLatest
                if (activeDrillDownId == null && selectedCategory == place.category && !searchExpanded) activeDrillDownId = id
            } finally {
                LibraryOpenRequest.place.compareAndSet(place, null)
            }
        }
    }

    LaunchedEffect(items.size, uiState.isStartupReady) {
        if (!uiState.isStartupReady) return@LaunchedEffect
        if (items.isEmpty()) {
            activeIndex = 0
        } else if (activeIndex !in items.indices) {
            activeIndex = activeIndex.coerceIn(0, items.lastIndex)
        }
    }

    if (activeDrillDownItem != null) {
        BackHandler {
            activeDrillDownId = null
        }
    } else if (searchExpanded) {
        BackHandler {
            searchExpanded = false
            searchQuery = ""
        }
    }

    app.dazzit.player.dap.DapPlace(activeDrillDownId, restore = activeDrillDownId == null)

    // A tape is made of songs. Albums, artists and search results still need a view to browse.
    val currentTheme = uiState.settings.libraryTheme.let {
        val songs = selectedCategory == LibraryCategory.SONGS || selectedCategory == LibraryCategory.SAVED ||
            selectedCategory == LibraryCategory.LIKED
        if (it == LibraryTheme.MIXTAPE && (!songs || searchQuery.isNotBlank())) LibraryTheme.DEFAULT else it
    }
    val scrollMode = uiState.settings.libraryScrollMode
    val wheelStyle = currentTheme == LibraryTheme.DEFAULT &&
        uiState.settings.defaultLibraryStyle == app.dazzit.player.data.DefaultLibraryStyle.WHEEL
    val autoPlayOnSelect = !wheelStyle && uiState.settings.autoPlayOnLibrarySelect
    val motion = LocalDazzitMotion.current

    val isSingleTrackCategory = selectedCategory == LibraryCategory.SONGS ||
        selectedCategory == LibraryCategory.SAVED ||
        selectedCategory == LibraryCategory.LIKED

    val wheelNavActive = usingDapKeys()
    var pendingAutoPlayTrackId by remember { mutableStateOf<String?>(null) }
    var pendingAutoPlayNonce by remember { mutableIntStateOf(0) }
    val latestActiveTrackId by rememberUpdatedState(uiState.activeTrack?.id)
    val latestOnSelectTrack by rememberUpdatedState(onSelectTrack)
    LaunchedEffect(
        pendingAutoPlayNonce,
        autoPlayOnSelect,
        isSingleTrackCategory,
        wheelNavActive,
        activeDrillDownId,
        selectedCategory,
    ) {
        val trackId = pendingAutoPlayTrackId ?: return@LaunchedEffect
        if (!wheelNavActive || !autoPlayOnSelect || !isSingleTrackCategory || activeDrillDownId != null) {
            pendingAutoPlayTrackId = null
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(app.dazzit.player.dap.AUTO_PLAY_REST_MS)
        val target = latestItems.firstOrNull { it.primaryTrack.id == trackId }?.primaryTrack
        pendingAutoPlayTrackId = null
        if (target != null && app.dazzit.player.dap.shouldTriggerAutoPlay(
                settledTrackId = target.id,
                activeTrackId = latestActiveTrackId,
                autoPlayEnabled = autoPlayOnSelect,
                isSingleTrackCategory = isSingleTrackCategory,
            )
        ) {
            latestOnSelectTrack(target)
        }
    }

    val handleSelectionChanged: (Int) -> Unit = { newIdx ->
        if (items.isNotEmpty()) {
            val wrapped = ((newIdx % items.size) + items.size) % items.size
            if (wrapped != activeIndex) {
                activeIndex = wrapped
                if (autoPlayOnSelect && isSingleTrackCategory) {
                    if (wheelNavActive) {
                        pendingAutoPlayTrackId = items[wrapped].primaryTrack.id
                        pendingAutoPlayNonce++
                    } else {
                        onSelectTrack(items[wrapped].primaryTrack)
                    }
                }
            }
        }
    }

    val handleItemActivated: (LibraryBrowserItem) -> Unit = { item ->
        if (isSingleTrackCategory) {
            handleTrackTap(item.primaryTrack)
        } else {
            activeDrillDownId = item.id
        }
    }

    val isCompactVertical = adaptive.isCompactVertical
    val hPad = adaptive.horizontalPadding
    val emitUiTick = LocalUiSoundTick.current
    val context = LocalContext.current
    val collapseState = rememberScrollChromeCollapseState()
    LaunchedEffect(uiState.settings.miniplayerManualToggleEnabled) {
        collapseState.setManualMode(uiState.settings.miniplayerManualToggleEnabled)
    }
    val imeVisible = rememberIsImeVisible()
    val hideBottomChromeForKeyboard = searchExpanded && imeVisible
    val appUiShell = app.dazzit.player.ui.components.LocalAppUiShell.current
    val isEmptyUnfilteredLibrary =
        items.isEmpty() && activeDrillDownItem == null && !searchExpanded && searchQuery.isBlank() && !isFilterActive
    val canMorphMiniplayer =
        uiState.isMiniplayerVisible &&
            !isEmptyUnfilteredLibrary &&
            !adaptive.useNavigationRail &&
            !hideBottomChromeForKeyboard &&
            appUiShell.supportsCollapsedNavMiniplayer
    val collapseFraction = animateFloatAsState(
        targetValue = if (collapseState.isCollapsed && canMorphMiniplayer) 1f else 0f,
        animationSpec = app.dazzit.player.ui.hig.higSmoothSpring(),
        label = "libraryCollapseFraction",
    )
    val shareMiniplayer by remember(collapseFraction) {
        derivedStateOf { collapseFraction.value < 0.5f }
    }

    val extraActions = LocalPlayerExtraActions.current
    var spotlightTarget by remember { mutableStateOf<SpotlightMenuTarget?>(null) }
    var playlistPickerTrack by remember { mutableStateOf<LibraryTrack?>(null) }
    var editingSpotify by remember(uiState.localOnly, uiState.settings.spotifyUnofficialEnabled) {
        mutableStateOf<SpotifyEditTarget?>(null)
    }
    editingSpotify?.let { target ->
        SpotifyEditSheet(target, vm, onDismiss = { editingSpotify = null })
    }

    val openSpotlightForTrack: (LibraryTrack, String?, String?, String?, String?) -> Unit = { track, titleOverride, subtitleOverride, badge, occurrence ->
        val spotifyList = if (!uiState.localOnly && vm.spotify.isSignedIn) {
            uiState.spotifyPlaylists.singleOrNull { pl ->
                !pl.isLikedSongs && (activeDrillDownItem?.customPlaylistId == "spotify_${pl.id}" ||
                    activeDrillDownItem?.id == "spotify_playlist_${pl.id}") &&
                    pl.tracks.any { "spotify:${it.spotifyId}" == track.id }
            }
        } else null
        spotlightTarget = SpotlightMenuTarget(
            track = track,
            title = titleOverride ?: track.title,
            subtitle = subtitleOverride ?: track.artist,
            badge = badge ?: track.codec.name,
            actions = listOfNotNull(spotifyList?.let { pl ->
                app.dazzit.player.ui.components.SpotlightMenuAction(
                    "edit_on_spotify", "Edit on Spotify", Icons.Outlined.Edit,
                ) { editingSpotify = SpotifyEditTarget(pl, track) }
            }) + buildStandardTrackSpotlightActions(
                track = track,
                onAddToQueue = onEnqueueTrack,
                onAddToPlaylist = { t -> playlistPickerTrack = t },
                onPlayNext = onPlayNext,
                onPlayNow = if (isSingleTrackCategory || activeDrillDownItem != null) null else onSelectTrack,
                onStartRadio = extraActions.onStartTrackRadio,
                onOpenArtist = extraActions.onOpenArtist,
                onOpenAlbum = extraActions.onOpenAlbum,
                onDownload = extraActions.onDownloadTrack,
                onShare = extraActions.onShareTrack,
                onRepairMetadata = { t -> extraActions.onEditTags(listOf(t)) },
                onRemove = if (activeDrillDownItem?.customPlaylistId == null && spotifyList == null) onRemoveTrackFromLibrary else null,
            ) + listOfNotNull(activeDrillDownItem?.customPlaylistId?.let { playlistId ->
                app.dazzit.player.ui.components.SpotlightMenuAction(
                    "remove_from_playlist", if (playlistId.startsWith("spotify_")) "Remove from local copy" else "Remove from playlist",
                    Icons.Outlined.DeleteOutline, true,
                ) {
                    if (occurrence != null) vm.playlists.removeOccurrence(playlistId, occurrence)
                    else onRemoveTrackFromPlaylist(playlistId, track.id)
                }
            }),
        )
    }

    val openSpotlightForItem: (LibraryBrowserItem) -> Unit = { item ->
        openSpotlightForTrack(
            item.primaryTrack,
            item.title,
            item.subtitle,
            item.codecLabel,
            null,
        )
        val kind = when (selectedCategory) {
            LibraryCategory.PLAYLISTS -> PinKind.PLAYLIST
            LibraryCategory.ALBUMS -> PinKind.ALBUM
            LibraryCategory.ARTISTS -> PinKind.ARTIST
            else -> null
        }
        if (kind != null) spotlightTarget = spotlightTarget?.let { menu ->
            val pinActions = speedDialActions(
                context, SpeedDialPin(kind, item.id, item.title, item.subtitle), item.customPlaylistId,
            )
            val realTracks = item.tracks.filter { !it.isReferenceTone && it.id != "empty_playlist_placeholder" }
            val editableTracks = realTracks.filter { it.hasEditableTags() }
            // Collection menus must never apply single-song actions (Remove, Edit Tags, Share, or rating) to only the first track.
            val collectionActions = buildList {
                if (realTracks.isNotEmpty()) {
                    add(
                        app.dazzit.player.ui.components.SpotlightMenuAction(
                            "share", "Share", Icons.Outlined.Share,
                        ) { vm.shareCollection(item.title, item.subtitle, realTracks) },
                    )
                }
                if (editableTracks.isNotEmpty()) {
                    add(
                        app.dazzit.player.ui.components.SpotlightMenuAction(
                            "repair_metadata", "Edit Tags", Icons.Outlined.Edit,
                        ) { extraActions.onEditTags(editableTracks) },
                    )
                }
                item.customPlaylistId?.takeIf { kind == PinKind.PLAYLIST }?.let { id ->
                    add(
                        app.dazzit.player.ui.components.SpotlightMenuAction(
                            "delete_playlist", "Delete playlist", Icons.Outlined.DeleteOutline, true,
                        ) { deletingPlaylistId = id },
                    )
                }
            }
            val singleTrackOnly = setOf("remove", "repair_metadata", "share")
            menu.copy(
                actions = pinActions + menu.actions.filterNot { it.id in singleTrackOnly } + collectionActions,
                isCollection = true,
            )
        }
    }

    val measuredDockHeight = remember(adaptive.isLandscape) { mutableIntStateOf(0) }
    SpotlightContextMenuHost(
        dockHeightPx = measuredDockHeight.intValue,
        target = spotlightTarget,
        onDismiss = { spotlightTarget = null },
        modifier = Modifier.fillMaxSize(),
    ) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
    ) {
        if (adaptive.useNavigationRail) {
            StitchPrimaryNavRail(
                activeTab = PrimaryNavTab.LIBRARY,
                onSelectTab = onNavigateTab,
                onOpenNowPlaying = onOpenNowPlaying,
            )
        }

        val density = LocalDensity.current
        val shadowSurfaceHeightPx by rememberDockPageHeight(measuredDockHeight, collapseFraction)
        val dockBackdrop = rememberDockBackdrop()
        // Cover stages can pan past the dock. Keep finite lists and the A–Z rail fully reachable.
        val floatingDock = libraryStageUnderlapsDock(currentTheme, adaptive.isLandscape) && !searchExpanded
        val dockInset = with(density) { shadowSurfaceHeightPx.toDp() }
        // On a phone held sideways the buttons fill the lower right corner, so the stage keeps to their left.
        val stageEnd = if (adaptive.isLandscape && adaptive.heightDp < 520.dp && !searchExpanded &&
            currentTheme != LibraryTheme.CLUSTER && currentTheme != LibraryTheme.WALL_3D
        ) {
            val taken = if (uiState.isMiniplayerVisible) app.dazzit.player.ui.components.SideMiniplayerWidth else 150.dp
            (taken + rememberPortraitPlaySwipeCornerMargins().end + HigSpacing.x1).coerceAtMost(adaptive.widthDp * .42f)
        } else 0.dp

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.Transparent),
        ) {
            if (currentTheme == LibraryTheme.DEFAULT && !wheelStyle &&
                activeDrillDownItem == null &&
                uiState.settings.arcConfig.showBackgroundGuideArcs
            ) {
                XmbVerticalGuideArcs(
                    modifier = Modifier.fillMaxSize(),
                )
            }

            val isObbyShell = app.dazzit.player.ui.components.LocalAppUiShell.current == app.dazzit.player.ui.components.AppUiShell.OBBY
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = if (adaptive.isLandscape) subpageRailInset else 0.dp)
                    .background(Color.Transparent)
                    .browseAmbience(uiState.activeTrack?.uri)
                    .widthIn(max = adaptive.stageMaxWidth)
                    .align(Alignment.Center),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                if (isObbyShell && activeDrillDownItem == null) {
                    app.dazzit.player.ui.hig.HigLargeTitleBar(
                        title = "Library",
                        collapseFraction = 0f,
                        modifier = Modifier.statusBarsPadding(),
                    )
                }
                // Top XMB Library Header (switches cleanly when Drill-Down is open)
                if (activeDrillDownItem != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = if (adaptive.isTinyScreen) 6.dp else 12.dp)
                            .padding(top = if (isCompactVertical) 4.dp else 10.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(
                            onClick = { activeDrillDownId = null },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("drilldown_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = activeDrillDownItem.title,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("drilldown_header_title"),
                            )
                            Text(
                                text = if (activeDrillDownItem.playlistRows.isNotEmpty()) activeDrillDownItem.subtitle else "${activeDrillDownItem.tracks.size} ${if (activeDrillDownItem.tracks.size == 1) "Track" else "Tracks"}, ${activeDrillDownItem.durationLabel}",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                    }

                    val coverKey = activeDrillDownItem.playlistCoverKey
                    val customPlId = activeDrillDownItem.customPlaylistId
                    if (coverKey != null || customPlId != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (coverKey != null) {
                                IconButton(
                                    onClick = {
                                        editingCoverPlaylistKey = coverKey
                                        playlistCoverPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("drilldown_edit_cover"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Image,
                                        contentDescription = "Edit playlist cover",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (uiState.settings.playlistCoverOverrides.containsKey(coverKey)) {
                                    IconButton(
                                        onClick = { vm.clearPlaylistCoverOverride(coverKey) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("drilldown_reset_cover"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.RestartAlt,
                                            contentDescription = "Reset playlist cover",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (customPlId != null) {
                                IconButton(
                                    onClick = { renamingPlaylistPair = customPlId to activeDrillDownItem.title },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("drilldown_rename_playlist"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = "Rename playlist",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = { deletingPlaylistId = customPlId },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("drilldown_delete_playlist"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Delete playlist",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = hPad)
                            .padding(
                                top = if (adaptive.isShortWindow) 2.dp else if (isCompactVertical) 6.dp else 14.dp,
                                bottom = if (adaptive.isShortWindow) 0.dp else 2.dp,
                            ),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = headerTitle,
                            style = when {
                                adaptive.isShortWindow -> MaterialTheme.typography.titleMedium
                                adaptive.isTinyScreen -> MaterialTheme.typography.titleLarge
                                else -> MaterialTheme.typography.headlineMedium
                            },
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("library_header_count"),
                        )
                        IconButton(
                            onClick = { showFilterSheet = true },
                            modifier = Modifier
                                .size(HigSpacing.minTouch)
                                .testTag("library_filters_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FilterList,
                                contentDescription = "Filters & Saved Views",
                                tint = if (isFilterActive) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (isFilterActive) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad)
                                .padding(bottom = HigSpacing.half),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f))
                                    .clickable { showFilterSheet = true }
                                    .defaultMinSize(minHeight = HigSpacing.minTouch)
                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                                    .testTag("library_active_filter_chip"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "${filteredQueue.size} tracks match",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                )
                            }
                            TextButton(
                                onClick = { activeFilterQuery = LibraryFilterQuery() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.testTag("library_clear_filter_button"),
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    val readout = headerReadout
                    val showSourceChips = uiState.settings.homeFeedMode != app.dazzit.player.data.HomeFeedMode.LOCAL &&
                        selectedCategory != LibraryCategory.FOLDERS
                    if (showSourceChips || !readout.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad)
                                .padding(bottom = if (adaptive.isShortWindow) 0.dp else 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (showSourceChips) {
                                LazyRow(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    items(app.dazzit.player.data.LibrarySourceFilter.entries, key = { it.name }) { filter ->
                                        val isSelected = uiState.settings.librarySourceFilter == filter
                                        Box(
                                            modifier = Modifier
                                                .defaultMinSize(
                                                    minWidth = if (adaptive.isShortWindow) HigSpacing.minTouch else 48.dp,
                                                    minHeight = if (adaptive.isShortWindow) HigSpacing.minTouch else 48.dp,
                                                )
                                                .clickable { vm.setLibrarySourceFilter(filter) }
                                                .testTag("library_source_chip_${filter.name.lowercase()}"),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                                        else MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.65f),
                                                    )
                                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                            ) {
                                                Text(
                                                    text = filter.title,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isSelected) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            if (!readout.isNullOrBlank()) {
                                Text(
                                    text = readout,
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .padding(start = 6.dp)
                                        .testTag("library_header_readout"),
                                )
                            }
                        }
                    }
                }
            }

            if (uiState.isScanningLibrary) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuestLoadingIndicator(
                        modifier = Modifier
                            .size(24.dp)
                            .testTag("library_scan_loading_indicator"),
                        contentDescription = "Scanning library",
                    )
                    Text(
                        text = uiState.scanProgressLabel ?: "Scanning library…",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Main Stage: Drill-Down Overlay OR active Library Theme + A-Z Rail
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .observeVerticalScrollForChrome(collapseState),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (dockBackdrop != null) Modifier.higBlurSource(dockBackdrop) else Modifier),
                ) {
                AnimatedContent(
                    targetState = activeDrillDownItem,
                    contentKey = { it?.id ?: "browse_stage" },
                    transitionSpec = {
                        if (!motion.enabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else if (targetState != null && initialState == null) {
                            motion.pushEnter(fromRight = true) togetherWith motion.pushExit(toLeft = true)
                        } else if (targetState == null && initialState != null) {
                            motion.pushEnter(fromRight = false) togetherWith motion.pushExit(toLeft = false)
                        } else {
                            motion.tabEnter() togetherWith motion.tabExit()
                        }
                    },
                    label = "libraryDrillDownTransition",
                ) { sourceItem ->
                    if (sourceItem != null) {
                        var drillSort by rememberSaveable(sourceItem.id) { mutableStateOf(PlaylistSortOption.MANUAL) }
                        val drillItem = remember(sourceItem, drillSort) {
                            if (drillSort == PlaylistSortOption.MANUAL) sourceItem else sourceItem.copy(
                                tracks = PlaylistSorter.sort(
                                    sourceItem.tracks, drillSort,
                                    // Newest first for dates, A–Z and shortest first otherwise.
                                    ascending = drillSort != PlaylistSortOption.ADDED_DATE &&
                                        drillSort != PlaylistSortOption.RELEASE_DATE,
                                    releaseDateById = sourceItem.tracks.associate { it.id to it.releaseDate },
                                ),
                            )
                        }
                        LibraryDrillDownOverlay(
                            sortOption = drillSort,
                            onSortChange = { drillSort = it },
                            groupItem = drillItem,
                            activeTrackId = uiState.activeTrack?.id,
                            showExportButton = selectedCategory == LibraryCategory.PLAYLISTS && drillItem.tracks.isNotEmpty(),
                            collapseState = collapseState,
                            bottomInset = dockInset,
                            onPlayAll = { onPlayTrackList(drillItem.tracks, 0, false) },
                            onShuffleAll = { onPlayTrackList(drillItem.tracks, 0, true) },
                            onDownloadPlaylist = if (uiState.localOnly) null else {
                                { vm.downloadCollection(sourceItem.title, "${selectedCategory.name}:${sourceItem.id}", sourceItem.tracks) }
                            },
                            onExportPlaylist = {
                                exportingPlaylistPair = drillItem.title to drillItem.tracks
                            },
                            onPlayTrackAt = { idx ->
                                val selected = drillItem.tracks.getOrNull(idx)
                                if (selected != null && uiState.allowsPlayback(selected)) onPlayTrackList(drillItem.tracks, idx, false)
                                else vm.setTransientStatus("This track isn’t available offline.")
                            },
                            onMoveTrack = { from, to ->
                                drillItem.customPlaylistId?.let { onMoveTrackInPlaylist(it, from, to) }
                            },
                            onRemoveMissing = { key ->
                                drillItem.customPlaylistId?.let { vm.playlists.removeOccurrence(it, key) }
                            },
                            onMoreTrack = { track, key ->
                                openSpotlightForTrack(track, null, null, null, key)
                            },
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                        if (selectedCategory == LibraryCategory.ARTISTS) {
                            app.dazzit.player.ui.components.StanShelfSection(
                                localTracks = uiState.queue,
                                onSelectArtist = { artist, _ ->
                                    activeDrillDownId = "artist_$artist"
                                },
                            )
                        }
                        AnimatedContent(
                            targetState = selectedCategory,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            transitionSpec = {
                                if (!motion.enabled) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    val forward = targetState.ordinal >= initialState.ordinal
                                    (slideInHorizontally(motion.tweenSpec(280)) {
                                        (it * 0.14f * if (forward) 1 else -1).roundToInt()
                                    } + motion.tabEnter()) togetherWith
                                        (slideOutHorizontally(motion.tweenSpec(220)) {
                                            (it * 0.10f * if (forward) -1 else 1).roundToInt()
                                        } + motion.tabExit())
                                }
                            },
                            label = "libraryCategoryTransition",
                        ) { categoryState ->
                            // Keep the outgoing animation's last rows, never run a second search.
                            var previous by remember(categoryState) { mutableStateOf(items) }
                            val catItems = if (categoryState == selectedCategory) items else previous
                            androidx.compose.runtime.SideEffect { previous = catItems }
                            if (categoryState == LibraryCategory.FOLDERS) {
                                app.dazzit.player.ui.components.FolderFileManagerBrowser(
                                    tracks = filteredQueue,
                                    activeTrackId = uiState.activeTrack?.id,
                                    searchQuery = results.first,
                                    bottomInset = dockInset,
                                    youtubeSignedIn = uiState.youtubeMusicPlaylists.isNotEmpty() || uiState.settings.youtubeMusicAutoSyncPlaylists,
                                    spotifyReady = uiState.settings.spotifyUnofficialEnabled,
                                    onPlayTracks = { list, idx -> onPlayTrackList(list, idx, false) },
                                    canPlayFile = uiState::allowsPlayback,
                                    onFileUnavailable = { vm.setTransientStatus("This track isn’t available offline.") },
                                    onCreateSmartPlaylist = { name, tracks ->
                                        onCreatePlaylist(name, tracks)
                                    },
                                    onSyncPlaylistToYoutubeMusic = { name, tracks ->
                                        onCreatePlaylist(name, tracks)
                                        vm.exportPlaylistsToYoutubeMusic()
                                    },
                                    onSyncPlaylistToSpotify = { name, tracks ->
                                        onCreatePlaylist(name, tracks)
                                        vm.exportPlaylistsToSpotify()
                                    },
                                    onExportFolderM3u8 = { name, tracks ->
                                        onExportPlaylist(name, tracks, PlaylistFormat.M3U8)
                                    },
                                )
                            } else if (catItems.isEmpty() && !uiState.isScanningLibrary) {
                                Box(Modifier.padding(bottom = dockInset)) {
                                    EmptyLibraryStage(
                                        hasSearchFilter = searchQuery.isNotBlank() || isFilterActive,
                                        onClearFilter = {
                                            searchQuery = ""
                                            activeFilterQuery = LibraryFilterQuery()
                                        },
                                    )
                                }
                            } else if (catItems.isNotEmpty() && currentTheme == LibraryTheme.MIXTAPE && categoryState == selectedCategory) {
                                LaunchedEffect(Unit) { headerReadout = null }
                                val visible = remember(catItems) { catItems.map { it.primaryTrack } }
                                MixtapeStage(
                                    vm = vm,
                                    category = categoryState,
                                    library = uiState.queue,
                                    visible = visible,
                                    playing = uiState.activeTrack,
                                    isPlaying = uiState.isPlaying,
                                    bottom = dockInset,
                                    onPlay = { list, at -> onPlayTrackList(list, at, false) },
                                    onSave = onCreatePlaylist,
                                    onMenu = { openSpotlightForTrack(it, null, null, null, null) },
                                )
                            } else if (catItems.isNotEmpty()) {
                                val safeIdx = activeIndex.coerceIn(0, catItems.lastIndex)
                                var liveScrollPos by remember(currentTheme, categoryState, catItems.size) {
                                    mutableFloatStateOf(safeIdx.toFloat())
                                }
                                val wheel = app.dazzit.player.dap.usingDapKeys()
                                val itemLetters = remember(catItems) { catItems.map { it.letter } }
                                val latestCatItems by rememberUpdatedState(catItems)
                                LibraryStageWithRail(
                                    // A narrow screen has no spare width, so its wide arc cards stay beside the strip.
                                    centered = !wheelStyle &&
                                        (currentTheme != LibraryTheme.DEFAULT && currentTheme != LibraryTheme.BOOK || adaptive.widthDp >= 480.dp),
                                    modifier = Modifier.fillMaxSize()
                                        .padding(bottom = if (floatingDock) 0.dp else dockInset),
                                    stage = {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(end = stageEnd)
                                            .dapCollection(
                                                count = catItems.size,
                                                index = safeIdx,
                                                onMove = { idx ->
                                                    handleSelectionChanged(idx)
                                                    if (currentTheme == LibraryTheme.WALL_3D) wallJumpNonce++
                                                },
                                                onOpen = { latestCatItems.getOrNull(it)?.let(handleItemActivated) },
                                                onMenu = { latestCatItems.getOrNull(it)?.let(openSpotlightForItem) },
                                                onFastStep = if (app.dazzit.player.dap.shouldUseLetterJumpBurst(catItems.size)) {
                                                    { cur, dir -> app.dazzit.player.dap.nextLetterJumpIndex(itemLetters, cur, dir) }
                                                } else {
                                                    null
                                                },
                                            ),
                                    ) {
                                        val prewarmDim = when (currentTheme) {
                                            LibraryTheme.BOOK -> 720
                                            LibraryTheme.MIXTAPE -> null
                                            LibraryTheme.DEFAULT -> if (wheelStyle) null else {
                                                val arc = uiState.settings.arcConfig
                                                stitchArtworkMaxPx(libraryCardArtPx(arc.gradientStyle, arc.artResolution.maxDimPx))
                                            }
                                            LibraryTheme.CARD_DECK -> uiState.settings.cardDeckConfig.artResolution.cardPx
                                            LibraryTheme.CLUSTER -> uiState.settings.clusterConfig.artResolution.maxDimPx
                                            LibraryTheme.DOOR_FLIP -> uiState.settings.doorFlipConfig.artResolution.cardPx
                                            LibraryTheme.WALL_3D -> uiState.settings.wall3DConfig.artResolution.maxDimPx
                                            LibraryTheme.COVER_FLOW -> uiState.settings.coverFlowConfig.artResolution.maxDimPx
                                        }

                                        LaunchedEffect(currentTheme, categoryState, safeIdx, catItems.size, prewarmDim) {
                                            if (prewarmDim != null && catItems.isNotEmpty()) {
                                                val windowUris = (-3..5).map { offset ->
                                                    val idx = ((safeIdx + offset) % catItems.size + catItems.size) % catItems.size
                                                    catItems[idx].primaryTrack.uri
                                                }
                                                EmbeddedArtCache.prewarm(context, windowUris, prewarmDim)
                                            }
                                        }

                                        // Use the renderers' existing snap paths during key navigation.
                                        androidx.compose.runtime.CompositionLocalProvider(
                                            LocalDazzitMotion provides if (wheel) motion.copy(enabled = false) else motion,
                                            LocalStageDock provides if (floatingDock && !adaptive.isLandscape) dockInset else 0.dp,
                                        ) {
                                        when (currentTheme) {
                                            LibraryTheme.MIXTAPE -> Unit
                                            LibraryTheme.BOOK -> {
                                                LaunchedEffect(Unit) { headerReadout = null }
                                                BookLibraryStage(
                                                    items = catItems,
                                                    activeIndex = safeIdx,
                                                    scrollMode = scrollMode,
                                                    onSelect = handleSelectionChanged,
                                                    onActivate = handleItemActivated,
                                                    onLongPress = openSpotlightForItem,
                                                    onPosition = { liveScrollPos = it },
                                                )
                                            }
                                            LibraryTheme.DEFAULT -> DefaultLibraryView(
                                                style = uiState.settings.defaultLibraryStyle,
                                                config = uiState.settings.arcConfig,
                                                scrollMode = scrollMode,
                                                items = catItems,
                                                activeIndex = safeIdx,
                                                firstTapInstaPlay = firstTapInstaPlay,
                                                onActiveIndexChange = handleSelectionChanged,
                                                onActivateItem = handleItemActivated,
                                                onToggleSort = { sortDescending = !sortDescending },
                                                onHeaderReadout = { headerReadout = it },
                                                onLiveScrollPos = { liveScrollPos = it },
                                                onLongPressItem = openSpotlightForItem,
                                            )

                                            LibraryTheme.CARD_DECK -> CardDeckLibraryStage(
                                                scrollMode = scrollMode,
                                                config = uiState.settings.cardDeckConfig,
                                                items = catItems,
                                                activeIndex = safeIdx,
                                                onActiveIndexChange = handleSelectionChanged,
                                                onActivateItem = handleItemActivated,
                                                onHeaderReadout = { headerReadout = it },
                                                onLiveScrollPos = { liveScrollPos = it },
                                                onLongPressItem = openSpotlightForItem,
                                            )

                                            LibraryTheme.CLUSTER -> ClusterHoneycombStage(
                                                scrollMode = scrollMode,
                                                config = uiState.settings.clusterConfig,
                                                items = catItems,
                                                activeIndex = safeIdx,
                                                firstTapInstaPlay = firstTapInstaPlay,
                                                onActiveIndexChange = handleSelectionChanged,
                                                onActivateItem = handleItemActivated,
                                                onHeaderReadout = { headerReadout = it },
                                                onLiveScrollPos = { liveScrollPos = it },
                                                onLongPressItem = openSpotlightForItem,
                                            )

                                            LibraryTheme.DOOR_FLIP -> DoorFlipLibraryStage(
                                                scrollMode = scrollMode,
                                                config = uiState.settings.doorFlipConfig,
                                                items = catItems,
                                                activeIndex = safeIdx,
                                                firstTapInstaPlay = firstTapInstaPlay,
                                                onActiveIndexChange = handleSelectionChanged,
                                                onActivateItem = handleItemActivated,
                                                onHeaderReadout = { headerReadout = it },
                                                onLiveScrollPos = { liveScrollPos = it },
                                                onLongPressItem = openSpotlightForItem,
                                            )

                                            LibraryTheme.WALL_3D -> Wall3DLibraryStage(
                                                scrollMode = scrollMode,
                                                config = uiState.settings.wall3DConfig,
                                                autoPlayOnSelect = autoPlayOnSelect && isSingleTrackCategory && !wheel,
                                                firstTapInstaPlay = firstTapInstaPlay,
                                                items = catItems,
                                                onActiveIndexChange = handleSelectionChanged,
                                                onAutoPlayTrack = onSelectTrack,
                                                onActivateItem = handleItemActivated,
                                                onShowTrackInfo = { showInfoForTrack = it },
                                                onHeaderReadout = { headerReadout = it },
                                                jumpIndex = safeIdx,
                                                jumpNonce = wallJumpNonce,
                                                onLiveScrollPos = { liveScrollPos = it },
                                                onLongPressItem = openSpotlightForItem,
                                            )

                                            LibraryTheme.COVER_FLOW -> CoverFlowLibraryStage(
                                                scrollMode = scrollMode,
                                                config = uiState.settings.coverFlowConfig,
                                                items = catItems,
                                                activeIndex = safeIdx,
                                                firstTapInstaPlay = firstTapInstaPlay,
                                                onActiveIndexChange = handleSelectionChanged,
                                                onActivateItem = handleItemActivated,
                                                onHeaderReadout = { headerReadout = it },
                                                onLiveScrollPos = { liveScrollPos = it },
                                                onLongPressItem = openSpotlightForItem,
                                            )
                                        }
                                        }
                                    }
                                    },
                                    rail = {
                                    Box(
                                        modifier = Modifier
                                            .padding(start = 2.dp, end = 6.dp, bottom = if (floatingDock) dockInset else 0.dp),
                                    ) {
                                        LiveScrollRail(
                                            items = catItems,
                                            activeIndex = activeIndex.coerceIn(0, catItems.lastIndex),
                                            scrollPos = { liveScrollPos },
                                            onSelectIndex = { idx ->
                                                handleSelectionChanged(idx)
                                                if (currentTheme == LibraryTheme.WALL_3D) {
                                                    wallJumpNonce++
                                                }
                                            },
                                            onToggleSort = { sortDescending = !sortDescending },
                                            onLongPressSort = { showSortOptionsDialog = true },
                                        )
                                    }
                                    },
                                )
                            }
                        }
                        }
                    }
                }
                }
                // Sibling above the stage hazeSource so the top header, chips, and drill-down chrome stay sharp.
                TopProgressiveBlurScrim(
                    hazeState = dockBackdrop,
                    modifier = Modifier.align(Alignment.TopCenter),
                    includeStatusBars = false,
                    bandHeight = if (adaptive.isShortWindow) 20.dp else 36.dp,
                    visible = true,
                )
            }

            }

            val activeOrFirst = uiState.shownTrack
            val showFloatingPill = activeDrillDownItem == null && !isEmptyUnfilteredLibrary
            var lowerChromeHeightPx by remember { mutableIntStateOf(0) }
            var miniplayerSlotHeightPx by remember { mutableIntStateOf(0) }
            val playlistDock = selectedCategory == LibraryCategory.PLAYLISTS
            val showItemActions = currentTheme != LibraryTheme.MIXTAPE && items.isNotEmpty() && (!playlistDock || wheelNavActive)
            val dockActions = NavDockActions(playlistDock, showItemActions)
            val pillReserveWidthDp by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (showFloatingPill && !searchExpanded) {
                    navDockWidthDp(adaptive.isShortWindow, dockActions).dp + HigSpacing.x1
                } else 0.dp,
                animationSpec = if (app.dazzit.player.ui.components.LocalDeepPerformanceMode.current)
                    androidx.compose.animation.core.snap() else motion.smoothSpringSpec(),
                label = "actionReserve",
            )

            val librarySearchFocusRequester = remember { FocusRequester() }
            // Save the query and results, never the user's one-time intent to open the IME.
            var focusSearchOnOpen by remember { mutableStateOf(false) }

            val categoryBar: @Composable (Modifier) -> Unit = { placement ->
                LibraryCategoryTabs(
                    selected = selectedCategory,
                    modifier = placement,
                    dockBackdrop = dockBackdrop,
                    onSelect = { cat ->
                        if (cat != selectedCategory) emitUiTick()
                        selectedCategory = cat
                        activeIndex = 0
                        activeDrillDownId = null
                    },
                )
            }
            val miniplayer: @Composable () -> Unit = {
                StitchMiniplayerCard(
                    track = activeOrFirst,
                    isPlaying = uiState.isPlaying,
                    onOpenNowPlaying = onOpenNowPlaying,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious,
                    onShufflePlay = onShufflePlay,
                    onTogglePlayPause = onTogglePlayPause,
                    onDismissMiniplayer = onDismissMiniplayer,
                    positionMs = uiState.positionMs,
                    durationMs = uiState.durationMs,
                    onSeekTo = onSeekTo,
                    ownerTab = PrimaryNavTab.LIBRARY,
                    shareTransitionEnabled = shareMiniplayer,
                    minHeight = navDockWidthDp(adaptive.isShortWindow, null).dp,
                )
            }
            val addToLibrary: @Composable () -> Unit = {
                Button(
                    onClick = { showImportSheet = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = adaptive.miniplayerMinHeight)
                        .applePressScale(0.98f)
                        .testTag("library_empty_add_to_library_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = "Add to Library",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            val actionDock: @Composable (Modifier) -> Unit = { placement ->
                NavigationGlass(
                    shape = CircleShape,
                    hazeState = dockBackdrop,
                    coverTinted = true,
                    modifier = placement
                        .navMorphElement(NavMorphKeys.BOTTOM_ACTION_PILL)
                        .testTag("library_bottom_action_dock"),
                ) {
                    val pillBtnSize = if (adaptive.isShortWindow) HigSpacing.minTouch else 48.dp
                    NavActionRow(
                        short = adaptive.isShortWindow,
                        actions = dockActions,
                        onSearch = {
                            focusSearchOnOpen = true
                            searchExpanded = true
                        },
                    ) {
                        if (selectedCategory == LibraryCategory.PLAYLISTS) {
                            var showTripDialog by remember { mutableStateOf(false) }
                            IconButton(
                                onClick = { showTripDialog = true },
                                modifier = Modifier
                                    .size(pillBtnSize)
                                    .applePressScale(0.92f)
                                    .clip(CircleShape)
                                    .testTag("library_trip_playlist_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DirectionsCar,
                                    contentDescription = "Trip Playlist",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (showTripDialog) {
                                val tripScope = rememberCoroutineScope()
                                val tripCtx = androidx.compose.ui.platform.LocalContext.current
                                var originDraft by remember { mutableStateOf("") }
                                var destDraft by remember { mutableStateOf("") }
                                var manualMinutes by remember { mutableFloatStateOf(30f) }
                                var isFetchingRoute by remember { mutableStateOf(false) }
                                app.dazzit.player.ui.hig.HigSheet(
                                    onDismissRequest = { showTripDialog = false },
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .verticalScroll(rememberScrollState())
                                            .imePadding()
                                            .navigationBarsPadding()
                                            .padding(horizontal = 20.dp, vertical = 16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text("Trip Playlist", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "Enter a route (free OpenStreetMap) or set minutes manually.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        OutlinedTextField(
                                            value = originDraft,
                                            onValueChange = { originDraft = it },
                                            label = { Text("Origin (optional)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        OutlinedTextField(
                                            value = destDraft,
                                            onValueChange = { destDraft = it },
                                            label = { Text("Destination (optional)") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Text(
                                            "Offline fallback: ${manualMinutes.toInt()} min",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                        HigSlider(
                                            value = manualMinutes,
                                            onValueChange = { manualMinutes = it },
                                            valueRange = 10f..180f,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                            app.dazzit.player.ui.hig.HigButton(
                                                text = "Cancel",
                                                onClick = { showTripDialog = false },
                                                style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                                                modifier = Modifier.weight(1f),
                                            )
                                            app.dazzit.player.ui.hig.HigButton(
                                                text = if (isFetchingRoute) "Routing…" else "Create",
                                                enabled = !isFetchingRoute,
                                                onClick = {
                                                    tripScope.launch {
                                                        isFetchingRoute = true
                                                        val est = if (originDraft.isNotBlank() && destDraft.isNotBlank()) {
                                                            app.dazzit.player.core.TripPlaylistEngine.estimateRoute(originDraft, destDraft)
                                                        } else null
                                                        val targetMin = est?.durationMinutes ?: manualMinutes.toInt()
                                                        val label = if (est != null) {
                                                            "Trip: ${est.destinationLabel} (${targetMin}m)"
                                                        } else {
                                                            "Trip (${targetMin}m)"
                                                        }
                                                        val tracks = app.dazzit.player.core.TripPlaylistEngine.buildPlaylistForDuration(
                                                            library = uiState.queue,
                                                            targetMinutes = targetMin,
                                                        )
                                                        onCreatePlaylist(label, tracks)
                                                        isFetchingRoute = false
                                                        showTripDialog = false
                                                        android.widget.Toast.makeText(
                                                            tripCtx,
                                                            "Created $label, ${tracks.size} tracks",
                                                            android.widget.Toast.LENGTH_SHORT,
                                                        ).show()
                                                    }
                                                },
                                                style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                            IconButton(
                                onClick = { showCreatePlaylistDialog = true },
                                modifier = Modifier
                                    .size(pillBtnSize)
                                    .applePressScale(0.92f)
                                    .clip(CircleShape)
                                    .testTag("library_new_playlist_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                                    contentDescription = "New playlist",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (wheelNavActive && items.isNotEmpty()) {
                                val focusedItem = items.getOrNull(activeIndex.coerceIn(0, items.lastIndex))
                                if (focusedItem != null) {
                                    IconButton(
                                        onClick = { openSpotlightForItem(focusedItem) },
                                        modifier = Modifier
                                            .size(pillBtnSize)
                                            .applePressScale(0.92f)
                                            .clip(CircleShape)
                                            .testTag("library_active_more_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.MoreHoriz,
                                            contentDescription = "Playlist actions",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else if (showItemActions) {
                            val focusedItem = items.getOrNull(activeIndex.coerceIn(0, items.lastIndex))
                            if (focusedItem != null) {
                                IconButton(
                                    onClick = { openSpotlightForItem(focusedItem) },
                                    modifier = Modifier
                                        .size(pillBtnSize)
                                        .applePressScale(0.92f)
                                        .clip(CircleShape)
                                        .testTag("library_active_more_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.MoreHoriz,
                                        contentDescription = if (isSingleTrackCategory) "Track actions" else "Item actions",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { showImportSheet = true },
                            modifier = Modifier
                                .size(pillBtnSize)
                                .applePressScale(0.92f)
                                .clip(CircleShape)
                                .testTag("library_add_files_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Add,
                                contentDescription = "Add and Scan",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (adaptive.isLandscape && !hideBottomChromeForKeyboard) {
                categoryBar(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(HigSpacing.x1))
            }
            StitchDockDeck(
                backdrop = dockBackdrop,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(if (adaptive.isLandscape) Alignment.BottomEnd else Alignment.BottomCenter)
                    .onSizeChanged { measuredDockHeight.intValue = it.height },
            ) {
                val surfaceTopPadding = stitchDockTopPadding(isCompactVertical, collapseFraction.value, adaptive.isShortWindow)
                val placement = if (adaptive.isLandscape) {
                    val cornerMargins = rememberPortraitPlaySwipeCornerMargins()
                    Modifier.align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(
                            start = subpageRailInset,
                            end = cornerMargins.end,
                            bottom = if (hideBottomChromeForKeyboard) 0.dp else cornerMargins.bottom,
                        )
                } else {
                    Modifier.fillMaxWidth().oneUiImeSearchDockPadding(imeVisible = hideBottomChromeForKeyboard)
                }
                Column(
                    modifier = placement,
                    horizontalAlignment = Alignment.End,
                ) {
                    // OneUI Thumb-Reach Search Bar — stays cleanly flush above keyboard in portrait & landscape
                    AnimatedVisibility(
                        visible = searchExpanded,
                        enter = motion.expandVerticalEnter(220),
                        exit = motion.shrinkVerticalExit(180),
                    ) {
                        LaunchedEffect(focusSearchOnOpen, searchExpanded) {
                            if (focusSearchOnOpen && searchExpanded) {
                                focusSearchOnOpen = false
                                librarySearchFocusRequester.requestFocus()
                            }
                        }
                        val liquidSearch = liquidSurfaceActive()
                        val searchShape = CircleShape
                        val reveal = searchReveal()
                        val searchText = androidx.compose.material3.LocalTextStyle.current.let {
                            if (liquidSearch) it.copy(shadow = GlassTextShadow) else it
                        }
                        NavigationGlass(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = hPad)
                                .padding(
                                    top = surfaceTopPadding + 2.dp,
                                    bottom = if (hideBottomChromeForKeyboard) 8.dp else 4.dp,
                                ).then(reveal),
                            shape = searchShape,
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = {
                                    searchQuery = it
                                },
                                singleLine = true,
                                textStyle = searchText,
                                placeholder = { Text(style = searchText, text = "Filter ${selectedCategory.label}...") },
                                leadingIcon = {
                                    Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.glassIconShadow())
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            if (searchQuery.isNotEmpty()) {
                                                searchQuery = ""
                                            } else {
                                                searchExpanded = false
                                            }
                                        },
                                        modifier = Modifier.testTag("library_search_clear_or_close"),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = if (searchQuery.isNotEmpty()) "Clear search" else "Close search",
                                        )
                                    }
                                },
                                shape = searchShape,
                                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedBorderColor = if (liquidSearch) Color.Transparent else MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = Color.Transparent,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(librarySearchFocusRequester)
                                    .testTag("library_search_input"),
                            )
                        }
                    }

                    if (!hideBottomChromeForKeyboard && adaptive.isLandscape) {
                        if (isEmptyUnfilteredLibrary) addToLibrary()
                        if (showFloatingPill && !searchExpanded) actionDock(Modifier)
                        if (uiState.isMiniplayerVisible && !isEmptyUnfilteredLibrary) {
                            if (showFloatingPill) Spacer(Modifier.height(HigSpacing.x1))
                            miniplayer()
                        }
                    } else if (!hideBottomChromeForKeyboard) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = hPad)
                            .padding(top = surfaceTopPadding),
                    ) {
                        if (isEmptyUnfilteredLibrary) {
                            addToLibrary()
                            Spacer(modifier = Modifier.height(adaptive.footerSpacing))
                        } else {
                            AnimatedVisibility(
                                visible = uiState.isMiniplayerVisible,
                                enter = motion.expandVerticalEnter(280),
                                exit = motion.shrinkVerticalExit(220),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onSizeChanged { miniplayerSlotHeightPx = it.height },
                                ) {
                                    StitchCollapsibleMiniplayerSlot(
                                        collapseFraction = collapseFraction,
                                        bottomGap = adaptive.footerSpacing,
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (pillReserveWidthDp > 0.dp) {
                                                Spacer(modifier = Modifier.width(pillReserveWidthDp))
                                            }
                                            Box(modifier = Modifier.weight(1f).navMorphElement(NavMorphKeys.PLAYER)) {
                                                miniplayer()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { lowerChromeHeightPx = it.height }
                            .padding(horizontal = hPad)
                            .padding(bottom = adaptive.footerBottomPadding),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        categoryBar(Modifier.fillMaxWidth().navMorphElement(NavMorphKeys.CATEGORY))

                        if (!adaptive.useNavigationRail) {
                            Spacer(modifier = Modifier.height(adaptive.footerSpacing))
                            StitchPrimaryNavBar(
                                activeTab = PrimaryNavTab.LIBRARY,
                                onSelectTab = onNavigateTab,
                                onOpenNowPlaying = onOpenNowPlaying,
                                previousTab = uiState.previousNavTab,
                                hideStatusBar = uiState.settings.hideStatusBar,
                                batteryBarEnabled = uiState.settings.batteryBarIndicatorEnabled,
                                collapseProgress = collapseFraction,
                                collapsedMiniplayerVisible = uiState.isMiniplayerVisible && !isEmptyUnfilteredLibrary,
                                miniplayerTrack = activeOrFirst,
                                isPlaying = uiState.isPlaying,
                                positionMs = uiState.positionMs,
                                durationMs = uiState.durationMs,
                                onSeekTo = onSeekTo,
                                onSkipNext = onSkipNext,
                                onSkipPrevious = onSkipPrevious,
                                onShufflePlay = onShufflePlay,
                                onTogglePlayPause = onTogglePlayPause,
                            )
                        }
                    }
                    }
                }
            }

            if (!adaptive.isLandscape && showFloatingPill && !hideBottomChromeForKeyboard) {
                if (uiState.settings.miniplayerManualToggleEnabled && canMorphMiniplayer) {
                    app.dazzit.player.ui.components.MiniplayerManualToggleButton(
                        isCollapsed = collapseState.isCollapsed,
                        onToggle = { collapseState.toggle() },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = hPad, bottom = 10.dp)
                            .offset { IntOffset(0, -measuredDockHeight.intValue) },
                    )
                }

                if (!searchExpanded) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .widthIn(max = adaptive.contentMaxWidth)
                            // The dock it rests on sits above the system bar, so this must too.
                            .navigationBarsPadding()
                            .padding(horizontal = hPad),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        // Measure and place alongside the other slots on the very first frame.
                        actionDock(
                            Modifier.offset {
                                stitchActionPillOffset(
                                    lowerHeight = lowerChromeHeightPx,
                                    slotHeight = if (uiState.isMiniplayerVisible) miniplayerSlotHeightPx else 0,
                                    pillHeight = navDockWidthDp(adaptive.isShortWindow, null).dp.roundToPx(),
                                    footerSpacing = adaptive.footerSpacing,
                                    compact = isCompactVertical,
                                    short = adaptive.isShortWindow,
                                    fraction = collapseFraction.value,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
    }

    if (showSortOptionsDialog) {
        LibrarySortOptionsSheet(
            sortBy = localSortBy,
            sortDescending = sortDescending,
            isFilterActive = isFilterActive,
            filteredCount = filteredQueue.size,
            onSelectSortBy = { option ->
                localSortBy = option
                onSelectSortBy(option)
                showSortOptionsDialog = false
            },
            onToggleDescending = {
                sortDescending = !sortDescending
                showSortOptionsDialog = false
            },
            onOpenFilters = {
                showSortOptionsDialog = false
                showFilterSheet = true
            },
            onDismiss = { showSortOptionsDialog = false },
        )
    }

    if (showFilterSheet) {
        LibraryFilterAndSavedViewsSheet(
            tracks = uiState.queue,
            likedIds = uiState.settings.likedTrackIds,
            initialQuery = activeFilterQuery,
            onApply = { activeFilterQuery = it },
            onDismissRequest = { showFilterSheet = false },
        )
    }

    val pickTrack = playlistPickerTrack
    if (pickTrack != null) {
        LibraryPlaylistPickerSheet(
            track = pickTrack,
            customPlaylists = uiState.customPlaylists,
            onAddTrackToPlaylist = { plId, t ->
                onAddTrackToPlaylist(plId, t)
                playlistPickerTrack = null
            },
            onCreatePlaylist = { name, tracks ->
                onCreatePlaylist(name, tracks)
                playlistPickerTrack = null
            },
            onDismiss = { playlistPickerTrack = null },
        )
    }

    if (showImportSheet) {
        LibraryImportSheet(
            folders = uiState.libraryFolders,
            includeAllStorage = uiState.includeAllStorageInIndex,
            trackCount = uiState.queue.count { !it.isReferenceTone },
            lastScanEpochMs = uiState.lastScanEpochMs,
            onAddFiles = onAddFiles,
            onAddFolder = onAddFolder,
            onScanLibrary = onScanLibrary,
            onScanAllStorage = onScanAllStorage,
            onRemoveFolder = onRemoveFolder,
            onImportPlaylist = {
                showImportSheet = false
                onImportPlaylist()
            },
            onImportFromLink = {
                showImportSheet = false
                showLinkImport = true
            },
            onDismiss = { showImportSheet = false },
        )
    }

    if (showLinkImport) {
        PlaylistLinkImportSheet(vm, uiState.customPlaylists, onDismiss = { showLinkImport = false })
    }

    val exportPair = exportingPlaylistPair
    if (exportPair != null) {
        ExportPlaylistFormatSheet(
            playlistName = exportPair.first,
            onSelectFormat = { fmt ->
                exportingPlaylistPair = null
                onExportPlaylist(exportPair.first, exportPair.second, fmt)
            },
            onDismiss = { exportingPlaylistPair = null },
        )
    }

    val targetTrack = actionTargetTrack
    if (targetTrack != null) {
        val fromPlaylistId = actionTargetFromPlaylistId
        TrackActionsSheet(
            track = targetTrack,
            customPlaylists = uiState.customPlaylists,
            onPlayNow = { onSelectTrack(targetTrack) },
            onPlayNext = { onPlayNext(targetTrack) },
            onAddToQueue = { onEnqueueTrack(targetTrack) },
            onAddToPlaylist = { plId -> onAddTrackToPlaylist(plId, targetTrack) },
            onCreatePlaylistWithTrack = { name -> onCreatePlaylist(name, listOf(targetTrack)) },
            onRemoveFromPlaylist = if (fromPlaylistId != null) {
                { onRemoveTrackFromPlaylist(fromPlaylistId, targetTrack.id) }
            } else {
                null
            },
            onRemoveFromLibrary = { onRemoveTrackFromLibrary(targetTrack) },
            onShowFileInfo = { showInfoForTrack = targetTrack },
            onEditMetadataAndCover = { extraActions.onEditTags(listOf(targetTrack)) },
            onDismiss = {
                actionTargetTrack = null
                actionTargetFromPlaylistId = null
            },
        )
    }

    if (showInfoForTrack != null) {
        val infoTrack = showInfoForTrack
        HigSheet(
            onDismissRequest = { showInfoForTrack = null },
        ) {
            FileInfoSheet(
                uiState = uiState.copy(activeTrack = infoTrack),
                onOpenProbe = {
                    showInfoForTrack = null
                    onNavigateProbe()
                },
                onOpenEq = {
                    showInfoForTrack = null
                    onNavigateEq()
                },
                onViewLocalMetadata = { cat, query ->
                    showInfoForTrack = null
                    selectedCategory = cat
                    searchQuery = query
                    searchExpanded = query.isNotBlank()
                    activeDrillDownId = null
                    activeIndex = 0
                },
                onDismiss = { showInfoForTrack = null },
            )
        }
    }

    if (showCreatePlaylistDialog) {
        PlaylistNameDialog(
            title = "New Playlist",
            initialName = "",
            confirmLabel = "Create",
            onConfirm = { name ->
                showCreatePlaylistDialog = false
                onCreatePlaylist(name, emptyList())
            },
            onDismiss = { showCreatePlaylistDialog = false },
        )
    }

    val renamePair = renamingPlaylistPair
    if (renamePair != null) {
        PlaylistNameDialog(
            title = "Rename Playlist",
            initialName = renamePair.second,
            confirmLabel = "Save",
            onConfirm = { newName ->
                renamingPlaylistPair = null
                onRenamePlaylist(renamePair.first, newName)
            },
            onDismiss = { renamingPlaylistPair = null },
        )
    }

    val deleteId = deletingPlaylistId
    if (deleteId != null) {
        LibraryDeletePlaylistSheet(
            onConfirmDelete = {
                deletingPlaylistId = null
                activeDrillDownId = null
                onDeletePlaylist(deleteId)
            },
            onDismiss = { deletingPlaylistId = null },
        )
    }
}
