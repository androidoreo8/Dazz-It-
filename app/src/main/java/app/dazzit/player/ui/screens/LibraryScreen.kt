package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.core.PlaylistSortOption
import app.dazzit.player.core.PlaylistSorter
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import app.dazzit.player.ui.components.navMorphElement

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
import app.dazzit.player.ui.hig.HigType
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Image
import app.dazzit.player.data.LibraryFilterQuery
import app.dazzit.player.data.StarRatingsStore
import app.dazzit.player.data.filterTracks
import app.dazzit.player.ui.components.LibraryFilterAndSavedViewsSheet
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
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
import app.dazzit.player.ui.localOnly
import app.dazzit.player.stream.needsMatch
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.HigSheet
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.derivedStateOf
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.LibraryBrowserItem
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.PlaylistNameDialog
import app.dazzit.player.ui.components.rememberPortraitPlaySwipeCornerMargins
import app.dazzit.player.ui.components.SubpageSwipePillBar
import app.dazzit.player.ui.components.subpageRailInset
import dev.chrisbanes.haze.HazeState
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.QuestLoadingIndicator
import app.dazzit.player.ui.components.SpotlightContextMenuHost
import app.dazzit.player.ui.components.SpotlightMenuTarget
import app.dazzit.player.ui.components.StitchCollapsibleMiniplayerSlot
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchPrimaryNavRail
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.TrackActionsSheet
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.formatDurationMs
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.dazzit.player.dap.dapCollection
import app.dazzit.player.dap.dapTarget
import app.dazzit.player.dap.usingDapKeys
import app.dazzit.player.ui.components.observeVerticalScrollForChrome
import app.dazzit.player.ui.components.oneUiImeSearchDockPadding
import app.dazzit.player.ui.components.searchReveal
import app.dazzit.player.ui.components.rememberIsImeVisible
import app.dazzit.player.ui.components.rememberScrollChromeCollapseState
import app.dazzit.player.ui.components.StitchDockDeck
import app.dazzit.player.ui.components.rememberDockBackdrop
import app.dazzit.player.ui.components.rememberDockPageHeight
import app.dazzit.player.ui.components.dockUnderlapsPage
import app.dazzit.player.ui.hig.higBlurSource
import app.dazzit.player.ui.components.stitchActionPillOffset
import app.dazzit.player.ui.components.stitchDockTopPadding
import app.dazzit.player.ui.components.supportsCollapsedNavMiniplayer
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.liquidSurfaceActive
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.higReorderRow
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
    val filteredQueue = remember(uiState.queue, activeFilterQuery, starRatings, uiState.settings.likedTrackIds) {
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

    val (headerTitle, items) = remember(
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
        searchQuery,
    ) {
        buildCategoryItems(
            queue = filteredQueue,
            category = selectedCategory,
            sortDescending = sortDescending,
            sortBy = localSortBy,
            customPlaylists = uiState.customPlaylists,
            query = searchQuery,
            savedTracks = uiState.savedTracks,
            localRecentlyAddedLimit = uiState.settings.localRecentlyAddedLimit,
            streamingRecentlyAddedLimit = uiState.settings.streamingRecentlyAddedLimit,
            likedTracks = mergedLikedTracks,
            spotifyPlaylists = uiState.spotifyPlaylists,
            youtubeMusicPlaylists = uiState.youtubeMusicPlaylists,
            playlistCoverOverrides = uiState.settings.playlistCoverOverrides,
            homeFeedMode = uiState.settings.homeFeedMode,
            sourceFilter = uiState.settings.librarySourceFilter,
            linkedTracks = uiState.linkedTracks,
        )
    }

    val activeDrillDownItem = remember(items, activeDrillDownId) {
        activeDrillDownId?.let { id -> items.firstOrNull { it.id == id } }
    }

    LaunchedEffect(activeDrillDownId, items) {
        if (activeDrillDownId != null && activeDrillDownItem == null) {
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

    LaunchedEffect(items.size) {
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

    val currentTheme = uiState.settings.libraryTheme
    val scrollMode = uiState.settings.libraryScrollMode
    val autoPlayOnSelect = uiState.settings.autoPlayOnLibrarySelect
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
        animationSpec = motion.smoothSpringSpec(),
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

    val openSpotlightForTrack: (LibraryTrack, String?, String?, String?) -> Unit = { track, titleOverride, subtitleOverride, badge ->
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
                onPlayNow = onSelectTrack,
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
                ) { onRemoveTrackFromPlaylist(playlistId, track.id) }
            }),
        )
    }

    val openSpotlightForItem: (LibraryBrowserItem) -> Unit = { item ->
        openSpotlightForTrack(
            item.primaryTrack,
            item.title,
            item.subtitle,
            item.codecLabel,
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
            menu.copy(actions = pinActions + menu.actions)
        }
    }

    SpotlightContextMenuHost(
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
        val measuredDockHeight = remember(adaptive.isLandscape) { mutableIntStateOf(0) }
        val shadowSurfaceHeightPx by rememberDockPageHeight(measuredDockHeight, collapseFraction)
        val dockBackdrop = rememberDockBackdrop()

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.Transparent),
        ) {
            if (currentTheme == LibraryTheme.DEFAULT &&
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
                    .then(if (dockBackdrop != null) Modifier.higBlurSource(dockBackdrop) else Modifier)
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
                                text = "${activeDrillDownItem.tracks.size} ${if (activeDrillDownItem.tracks.size == 1) "Track" else "Tracks"} · ${activeDrillDownItem.durationLabel}",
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
                                    text = "Filtered · ${filteredQueue.size} tracks",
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
                            onPlayAll = { onPlayTrackList(drillItem.tracks, 0, false) },
                            onShuffleAll = { onPlayTrackList(drillItem.tracks, 0, true) },
                            onDownloadPlaylist = if (uiState.localOnly) null else {
                                { vm.downloadCollection(sourceItem.title, "${selectedCategory.name}:${sourceItem.id}", sourceItem.tracks) }
                            },
                            onExportPlaylist = {
                                exportingPlaylistPair = drillItem.title to drillItem.tracks
                            },
                            onPlayTrackAt = { idx ->
                                onPlayTrackList(drillItem.tracks, idx, false)
                            },
                            onMoveTrack = { fromIdx, toIdx ->
                                drillItem.customPlaylistId?.let { plId ->
                                    val ids = uiState.customPlaylists.firstOrNull { it.id == plId }?.trackIds.orEmpty()
                                    val from = ids.indexOf(drillItem.tracks.getOrNull(fromIdx)?.id)
                                    val to = ids.indexOf(drillItem.tracks.getOrNull(toIdx)?.id)
                                    if (from >= 0 && to >= 0) onMoveTrackInPlaylist(plId, from, to)
                                }
                            },
                            onMoreTrack = { track ->
                                openSpotlightForTrack(track, null, null, null)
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
                            val (catItems) = remember(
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
                                categoryState,
                                sortDescending,
                                localSortBy,
                                searchQuery,
                            ) {
                                buildCategoryItems(
                                    queue = filteredQueue,
                                    category = categoryState,
                                    sortDescending = sortDescending,
                                    sortBy = localSortBy,
                                    customPlaylists = uiState.customPlaylists,
                                    query = searchQuery,
                                    savedTracks = uiState.savedTracks,
                                    localRecentlyAddedLimit = uiState.settings.localRecentlyAddedLimit,
                                    streamingRecentlyAddedLimit = uiState.settings.streamingRecentlyAddedLimit,
                                    likedTracks = mergedLikedTracks,
                                    spotifyPlaylists = uiState.spotifyPlaylists,
                                    youtubeMusicPlaylists = uiState.youtubeMusicPlaylists,
                                    playlistCoverOverrides = uiState.settings.playlistCoverOverrides,
                                    homeFeedMode = uiState.settings.homeFeedMode,
                                    sourceFilter = uiState.settings.librarySourceFilter,
                                    linkedTracks = uiState.linkedTracks,
                                ).let { (_, list) -> list to Unit }
                            }
                            if (categoryState == LibraryCategory.FOLDERS) {
                                app.dazzit.player.ui.components.FolderFileManagerBrowser(
                                    tracks = filteredQueue,
                                    activeTrackId = uiState.activeTrack?.id,
                                    searchQuery = searchQuery,
                                    youtubeSignedIn = uiState.youtubeMusicPlaylists.isNotEmpty() || uiState.settings.youtubeMusicAutoSyncPlaylists,
                                    spotifyReady = uiState.settings.spotifyUnofficialEnabled,
                                    onPlayTracks = { list, idx -> onPlayTrackList(list, idx, false) },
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
                                EmptyLibraryStage(
                                    hasSearchFilter = searchQuery.isNotBlank() || isFilterActive,
                                    onClearFilter = {
                                        searchQuery = ""
                                        activeFilterQuery = LibraryFilterQuery()
                                    },
                                )
                            } else if (catItems.isNotEmpty()) {
                                val safeIdx = activeIndex.coerceIn(0, catItems.lastIndex)
                                var liveScrollPos by remember(currentTheme, categoryState, catItems.size) {
                                    mutableFloatStateOf(safeIdx.toFloat())
                                }
                                val wheel = app.dazzit.player.dap.usingDapKeys()
                                val itemLetters = remember(catItems) { catItems.map { it.letter } }
                                val latestCatItems by rememberUpdatedState(catItems)
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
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
                                            LibraryTheme.DEFAULT -> uiState.settings.arcConfig.artResolution.maxDimPx
                                            LibraryTheme.CARD_DECK -> uiState.settings.cardDeckConfig.artResolution.maxDimPx
                                            LibraryTheme.CLUSTER -> uiState.settings.clusterConfig.artResolution.maxDimPx
                                            LibraryTheme.DOOR_FLIP -> uiState.settings.doorFlipConfig.artResolution.maxDimPx
                                            LibraryTheme.WALL_3D -> uiState.settings.wall3DConfig.artResolution.maxDimPx
                                            LibraryTheme.COVER_FLOW -> uiState.settings.coverFlowConfig.artResolution.maxDimPx
                                        }

                                        LaunchedEffect(currentTheme, categoryState, safeIdx, catItems.size, prewarmDim) {
                                            if (catItems.isNotEmpty()) {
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
                                        ) {
                                        when (currentTheme) {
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

                                    Box(modifier = Modifier.padding(start = 2.dp, end = 6.dp)) {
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
                                }
                            }
                        }
                        }
                    }
                }
            }

                Spacer(modifier = Modifier.height(with(density) { shadowSurfaceHeightPx.toDp() }))
            }

            val activeOrFirst = uiState.activeTrack ?: uiState.queue.firstOrNull()
            val showFloatingPill = activeDrillDownItem == null && !isEmptyUnfilteredLibrary
            var pillWidthPx by remember { mutableIntStateOf(0) }
            var pillHeightPx by remember { mutableIntStateOf(0) }
            var lowerChromeHeightPx by remember { mutableIntStateOf(0) }
            var miniplayerSlotHeightPx by remember { mutableIntStateOf(0) }
            val fallbackPillWidthDp = remember(selectedCategory, items.isNotEmpty(), isSingleTrackCategory) {
                val hasMiddleButton = selectedCategory == LibraryCategory.PLAYLISTS ||
                    (isSingleTrackCategory && items.isNotEmpty())
                if (hasMiddleButton) 156.dp else 106.dp
            }
            val measuredPillWidthDp = if (pillWidthPx > 0) {
                with(density) { pillWidthPx.toDp() }
            } else {
                fallbackPillWidthDp
            }
            val pillReserveWidthDp by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (showFloatingPill && !searchExpanded) measuredPillWidthDp + 8.dp else 0.dp,
                animationSpec = motion.smoothSpringSpec(),
                label = "libraryPillReserveWidth",
            )

            val librarySearchFocusRequester = remember { FocusRequester() }
            LaunchedEffect(searchExpanded) {
                if (searchExpanded) {
                    runCatching { librarySearchFocusRequester.requestFocus() }
                }
            }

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
                    modifier = placement
                        .navMorphElement(app.dazzit.player.ui.components.NavMorphKeys.BOTTOM_ACTION_PILL)
                        .testTag("library_bottom_action_dock"),
                ) {
                    val pillBtnSize = if (adaptive.isShortWindow) HigSpacing.minTouch else 48.dp
                    Row(
                        modifier = Modifier.padding(if (adaptive.isShortWindow) 0.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        IconButton(
                            onClick = {
                                if (searchExpanded) {
                                    searchExpanded = false
                                    searchQuery = ""
                                } else {
                                    searchExpanded = true
                                }
                            },
                            modifier = Modifier
                                .size(pillBtnSize)
                                .navMorphElement(app.dazzit.player.ui.components.NavMorphKeys.SEARCH_ACTION)
                                .applePressScale(0.92f)
                                .clip(CircleShape)
                                .testTag("library_search_toggle"),
                        ) {
                            Icon(
                                imageVector = if (searchExpanded) Icons.Outlined.Close else Icons.Outlined.Search,
                                modifier = Modifier.glassIconShadow(),
                                contentDescription = if (searchExpanded) "Close search" else "Search library",
                                tint = if (searchExpanded || searchQuery.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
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
                                    imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Outlined.PlaylistAdd,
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
                                            "Enter a route (free OpenStreetMap/OSRM) or set minutes manually.",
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
                                        app.dazzit.player.ui.hig.HigButton(
                    text = if (isFilterActive) "Filters & Saved Views (${filteredQueue.size})" else "Filters & Saved Views",
                    onClick = {
                        showSortOptionsDialog = false
                        showFilterSheet = true
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("library_sort_open_filters_button"),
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
                                                            "Created $label · ${tracks.size} tracks",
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
                        } else if (items.isNotEmpty()) {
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
                                    activeIndex = 0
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
                                            Box(modifier = Modifier.weight(1f)) {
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
                        categoryBar(Modifier.fillMaxWidth())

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
                            .padding(horizontal = hPad),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        actionDock(
                            Modifier.offset {
                                stitchActionPillOffset(
                                    lowerHeight = lowerChromeHeightPx,
                                    slotHeight = if (uiState.isMiniplayerVisible) miniplayerSlotHeightPx else 0,
                                    pillHeight = pillHeightPx,
                                    footerSpacing = adaptive.footerSpacing,
                                    compact = isCompactVertical,
                                    short = adaptive.isShortWindow,
                                    fraction = collapseFraction.value,
                                )
                            }
                                .onSizeChanged {
                                    pillWidthPx = it.width
                                    pillHeightPx = it.height
                                },
                        )
                    }
                }
            }
        }
    }
    }

    if (showSortOptionsDialog) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showSortOptionsDialog = false },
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
                    text = "${localSortBy.title} · ${if (sortDescending) "Descending" else "Ascending"}",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                app.dazzit.player.data.LibrarySortBy.entries.forEach { option ->
                    val isSelected = localSortBy == option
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
                                localSortBy = option
                                onSelectSortBy(option)
                                showSortOptionsDialog = false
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
                    text = if (isFilterActive) "Filters & Saved Views (${filteredQueue.size})" else "Filters & Saved Views",
                    onClick = {
                        showSortOptionsDialog = false
                        showFilterSheet = true
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("library_sort_open_filters_button"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Close",
                        onClick = { showSortOptionsDialog = false },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = if (sortDescending) "Switch to Asc" else "Switch to Desc",
                        onClick = {
                            sortDescending = !sortDescending
                            showSortOptionsDialog = false
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f).testTag("library_sort_flip_order_button"),
                    )
                }
            }
        }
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
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { playlistPickerTrack = null },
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
                if (uiState.customPlaylists.isEmpty()) {
                    Text(
                        text = "No playlists yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    uiState.customPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    onAddTrackToPlaylist(pl.id, pickTrack)
                                    playlistPickerTrack = null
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
                    text = if (isFilterActive) "Filters & Saved Views (${filteredQueue.size})" else "Filters & Saved Views",
                    onClick = {
                        showSortOptionsDialog = false
                        showFilterSheet = true
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("library_sort_open_filters_button"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        onClick = { playlistPickerTrack = null },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "New Playlist",
                        onClick = {
                            onCreatePlaylist(pickTrack.title.take(24).ifBlank { "New Playlist" }, listOf(pickTrack))
                            playlistPickerTrack = null
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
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
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { deletingPlaylistId = null },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Delete Playlist", style = MaterialTheme.typography.titleMedium)
                Text("Remove playlist only?", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                app.dazzit.player.ui.hig.HigButton(
                    text = if (isFilterActive) "Filters & Saved Views (${filteredQueue.size})" else "Filters & Saved Views",
                    onClick = {
                        showSortOptionsDialog = false
                        showFilterSheet = true
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("library_sort_open_filters_button"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        onClick = { deletingPlaylistId = null },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Delete",
                        onClick = {
                            deletingPlaylistId = null
                            activeDrillDownId = null
                            onDeletePlaylist(deleteId)
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                        modifier = Modifier.weight(1f).testTag("confirm_delete_playlist"),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryDrillDownOverlay(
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
    onMoreTrack: (LibraryTrack) -> Unit,
) {
    val tracks = groupItem.tracks
    val isCustomPlaylist = groupItem.customPlaylistId != null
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
        val countLabel = "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}"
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

        if (tracks.isEmpty()) {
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
            val displayedDrillTracks = remember(tracks, drillReverseSort) {
                if (drillReverseSort) tracks.reversed() else tracks
            }
            val canReorder = isCustomPlaylist && tracks.size > 1 && !drillReverseSort && sortOption == PlaylistSortOption.MANUAL
            val keyedDrillTracks = remember(displayedDrillTracks) {
                val seen = HashMap<String, Int>()
                displayedDrillTracks.map { t ->
                    val copy = seen.merge(t.id, 1, Int::plus)
                    ("${t.id}_$copy" as Any) to t
                }
            }
            val drillReorder = app.dazzit.player.ui.hig.rememberHigLazyReorder(keyedDrillTracks, drillListState, onMoveTrack)
            val drillBrowserItems = remember(displayedDrillTracks) {
                displayedDrillTracks.map { t ->
                    LibraryBrowserItem(
                        id = "drill_${t.id}",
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
                    ) { idx, (rowKey, track) ->
                        val isPlayingTrack = track.id == activeTrackId
                        val actualIdx = if (drillReverseSort) (tracks.lastIndex - idx) else idx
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
                                        onMoreTrack(track)
                                        true
                                    } else false
                                }
                                .combinedClickable(
                                    onClick = {
                                        if (canRetry && recovery != null) recovery.matchTarget.value = track
                                        else onPlayTrackAt(actualIdx)
                                    },
                                    onLongClick = { onMoreTrack(track) },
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
                                        "${track.artist} · ${track.codec.name} · ${formatDurationMs(track.durationMs)}"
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
                                onClick = { onMoreTrack(track) },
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

/** Reads the scroll position on its own, so scrolling moves the rail without rebuilding the view beside it. */
@Composable
private fun LiveScrollRail(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    scrollPos: () -> Float,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
    onLongPressSort: () -> Unit,
) {
    val wheel = usingDapKeys()
    var showLetterPicker by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (wheel && items.size > 1) {
            KeyLetterJumpButton(onClick = { showLetterPicker = true })
        }
        Box(Modifier.weight(1f)) {
            VerticalAzRail(
                items = items,
                activeIndex = activeIndex,
                scrollPos = scrollPos(),
                onSelectIndex = onSelectIndex,
                onToggleSort = onToggleSort,
                onLongPressSort = onLongPressSort,
            )
        }
    }
    if (showLetterPicker) {
        KeyLetterPickerSheet(
            items = items,
            activeIndex = activeIndex,
            onSelectIndex = { idx ->
                showLetterPicker = false
                onSelectIndex(idx)
            },
            onOpenSort = {
                showLetterPicker = false
                onLongPressSort()
            },
            onDismiss = { showLetterPicker = false },
        )
    }
}

/** The same for an opened album, artist or playlist. */
@Composable
private fun DrillScrollRail(
    items: List<LibraryBrowserItem>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onSelectIndex: (Int) -> Unit,
    onToggleSort: () -> Unit,
) {
    if (items.isEmpty()) return
    val wheel = usingDapKeys()
    val activeIndex by remember(listState, items.size) {
        derivedStateOf { listState.firstVisibleItemIndex.coerceIn(0, items.lastIndex) }
    }
    var showLetterPicker by remember { mutableStateOf(false) }
    val scrollPos by remember(listState, items.size) {
        derivedStateOf {
            val info = listState.layoutInfo
            val firstIdx = listState.firstVisibleItemIndex.toFloat()
            val firstSize = info.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
            val itemFraction = (listState.firstVisibleItemScrollOffset.toFloat() / firstSize).coerceIn(0f, 1f)
            val visibleCount = info.visibleItemsInfo.size.coerceAtLeast(1)
            val span = (items.size - visibleCount).coerceAtLeast(1)
            ((firstIdx + itemFraction) / span.toFloat()).coerceIn(0f, 1f) * (items.size - 1)
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (wheel && items.size > 1) {
            KeyLetterJumpButton(onClick = { showLetterPicker = true })
        }
        Box(Modifier.weight(1f)) {
            VerticalAzRail(
                items = items,
                activeIndex = activeIndex,
                scrollPos = scrollPos,
                onSelectIndex = onSelectIndex,
                onToggleSort = onToggleSort,
            )
        }
    }
    if (showLetterPicker) {
        KeyLetterPickerSheet(
            items = items,
            activeIndex = activeIndex,
            onSelectIndex = { idx ->
                showLetterPicker = false
                onSelectIndex(idx)
            },
            onOpenSort = null,
            onDismiss = { showLetterPicker = false },
        )
    }
}

@Composable
private fun KeyLetterJumpButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
            .clickable(onClickLabel = "Jump to letter", onClick = onClick)
            .testTag("az_jump_button"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "A-Z",
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeyLetterPickerSheet(
    items: List<LibraryBrowserItem>,
    activeIndex: Int,
    onSelectIndex: (Int) -> Unit,
    onOpenSort: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val itemLetters = remember(items) { items.map { it.letter } }
    val letters = remember(itemLetters) { app.dazzit.player.dap.distinctLetters(itemLetters) }
    val currentLetter = itemLetters.getOrNull(activeIndex.coerceIn(0, (itemLetters.size - 1).coerceAtLeast(0)))
    val scroll = rememberScrollState()
    HigSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dapScroll(scroll)
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Jump to letter", style = MaterialTheme.typography.titleMedium)
            if (onOpenSort != null) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "Sort options",
                    onClick = onOpenSort,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("az_picker_sort_button"),
                )
            }
            letters.chunked(4).forEach { rowLetters ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowLetters.forEach { letter ->
                        app.dazzit.player.ui.hig.HigButton(
                            text = letter.toString(),
                            onClick = {
                                app.dazzit.player.dap.jumpToLetterIndex(itemLetters, letter)?.let(onSelectIndex)
                                    ?: onDismiss()
                            },
                            style = if (letter == currentLetter) {
                                app.dazzit.player.ui.hig.HigButtonStyle.Filled
                            } else {
                                app.dazzit.player.ui.hig.HigButtonStyle.Gray
                            },
                            size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                            modifier = Modifier.weight(1f).testTag("az_picker_letter_$letter"),
                        )
                    }
                    repeat(4 - rowLetters.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
            app.dazzit.player.ui.hig.HigButton(
                text = "Close",
                onClick = onDismiss,
                style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LibraryCategoryTabs(
    selected: LibraryCategory,
    modifier: Modifier,
    dockBackdrop: HazeState?,
    onSelect: (LibraryCategory) -> Unit,
) {
    val vertical = LocalDazzitAdaptive.current.isLandscape
    SubpageSwipePillBar(
        count = LibraryCategory.entries.size,
        selectedIndex = selected.ordinal,
        label = { LibraryCategory.entries[it].label },
        tag = { index ->
            val category = LibraryCategory.entries[index]
            "library_cat_${category.name.lowercase()}"
        },
        modifier = modifier,
        dockBackdrop = dockBackdrop,
        onSelect = { onSelect(LibraryCategory.entries[it]) },
    ) { index, tint, _ ->
        val category = LibraryCategory.entries[index]
        if (vertical) {
            val icon = when (category) {
                LibraryCategory.SONGS -> Icons.Outlined.MusicNote
                LibraryCategory.ALBUMS -> Icons.Outlined.Album
                LibraryCategory.ARTISTS -> Icons.Outlined.Person
                LibraryCategory.PLAYLISTS -> Icons.AutoMirrored.Outlined.QueueMusic
                LibraryCategory.SAVED -> Icons.Outlined.Bookmark
                LibraryCategory.LIKED -> Icons.Outlined.FavoriteBorder
                LibraryCategory.FOLDERS -> Icons.Outlined.Folder
            }
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp).glassIconShadow())
        } else {
            Text(
                text = category.label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = HigSpacing.half),
            )
        }
    }
}

@Composable
private fun XmbVerticalGuideArcs(modifier: Modifier = Modifier) {
    if (LocalDeepPerformanceMode.current) return
    val primary = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val secondary = MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)
    Spacer(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val p1 = Path().apply {
            moveTo(w * 0.28f, -h * 0.02f)
            cubicTo(w * 0.63f, h * 0.27f, w * 0.63f, h * 0.72f, w * 0.28f, h * 1.02f)
        }
        val p2 = Path().apply {
            moveTo(w * 0.22f, -h * 0.02f)
            cubicTo(w * 0.56f, h * 0.27f, w * 0.56f, h * 0.72f, w * 0.22f, h * 1.02f)
        }
        val primaryStroke = Stroke(width = 1.25.dp.toPx(), cap = StrokeCap.Round)
        val secondaryStroke = Stroke(width = 0.75.dp.toPx(), cap = StrokeCap.Round)
        onDrawBehind {
            drawPath(p1, primary, style = primaryStroke)
            drawPath(p2, secondary, style = secondaryStroke)
        }
    })
}

@Composable
private fun EmptyLibraryStage(
    hasSearchFilter: Boolean = false,
    title: String = if (hasSearchFilter) "No search results" else "No matching tracks",
    onClearFilter: () -> Unit = {},
) {
    val shortWindow = LocalDazzitAdaptive.current.isShortWindow
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = HigSpacing.x2, vertical = if (shortWindow) HigSpacing.half else HigSpacing.x1),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = if (hasSearchFilter) Icons.Outlined.Search else Icons.Outlined.Album,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(if (shortWindow) 36.dp else HigSpacing.x6),
        )
        Spacer(modifier = Modifier.height(HigSpacing.x1))
        Text(
            text = title,
            style = HigType.headline,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (hasSearchFilter) {
            Spacer(modifier = Modifier.height(HigSpacing.x2))
            HigButton(
                text = "Clear Search",
                onClick = onClearFilter,
                style = HigButtonStyle.Tinted,
                modifier = Modifier.testTag("empty_library_clear_search_button"),
            )
        }
    }
}
