package app.dazzit.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.PinKind
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.components.BatchActionPopupHost
import app.dazzit.player.ui.components.BatchSelectionFloatingBar
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.SpotlightContextMenuHost
import app.dazzit.player.ui.components.SpotlightMenuTarget
import app.dazzit.player.ui.components.StitchCollapsibleMiniplayerSlot
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchPrimaryNavRail
import app.dazzit.player.ui.components.buildStandardTrackSpotlightActions
import app.dazzit.player.ui.components.oneUiImeSearchDockPadding
import app.dazzit.player.ui.components.rememberBatchTrackSelectionState
import app.dazzit.player.ui.components.rememberIsImeVisible
import app.dazzit.player.ui.components.rememberPortraitPlaySwipeCornerMargins
import app.dazzit.player.ui.components.rememberScrollChromeCollapseState
import app.dazzit.player.ui.components.StitchDockDeck
import app.dazzit.player.ui.components.rememberDockBackdrop
import app.dazzit.player.ui.components.dockUnderlapsPage
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higBlurSource
import app.dazzit.player.ui.components.stitchDockThumbBandHeight
import app.dazzit.player.ui.components.stitchDockTopPadding
import app.dazzit.player.ui.components.supportsCollapsedNavMiniplayer
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onRecap: () -> Unit,
    onOpenRanking: () -> Unit = onRecap,
    onOpenEarmagination: () -> Unit = {},
    uiState: DazzitUiState,
    onOpenNowPlaying: () -> Unit,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onDismissMiniplayer: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onEnqueueTrack: (LibraryTrack) -> Unit,
    onOpenCookieLogin: () -> Unit = {},
    onShareRecap: () -> Unit = {},
    onOpenExplore: (String) -> Unit = {},
    onOpenRadio: (String, String) -> Unit = { _, _ -> },
) {
    val activeOrFirst = uiState.activeTrack ?: uiState.queue.firstOrNull()
    val vm = playerModel()
    val feedState = rememberMusicHomeFeedState(vm)
    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current
    val isObby = app.dazzit.player.ui.components.LocalAppUiShell.current == app.dazzit.player.ui.components.AppUiShell.OBBY
    val appUiShell = app.dazzit.player.ui.components.LocalAppUiShell.current
    val isCompactVertical = adaptive.isCompactVertical
    val density = LocalDensity.current
    var shadowSurfaceHeightPx by remember { mutableIntStateOf(0) }
    val dockBackdrop = rememberDockBackdrop()
    val landscape = adaptive.isLandscape
    val cornerMargins = if (landscape) rememberPortraitPlaySwipeCornerMargins() else null
    val dockInset = if (landscape || dockUnderlapsPage()) with(density) { shadowSurfaceHeightPx.toDp() } else 0.dp
    val extraActions = LocalPlayerExtraActions.current
    val hPad = adaptive.horizontalPadding
    val collapseState = rememberScrollChromeCollapseState()
    androidx.compose.runtime.LaunchedEffect(uiState.settings.miniplayerManualToggleEnabled) {
        collapseState.setManualMode(uiState.settings.miniplayerManualToggleEnabled)
    }
    val imeVisible = rememberIsImeVisible()
    var isSearchFocused by remember { mutableStateOf(false) }
    var spotlightTarget by remember { mutableStateOf<SpotlightMenuTarget?>(null) }
    val batchSelection = rememberBatchTrackSelectionState()
    var homeFeedTracks by remember { mutableStateOf<List<LibraryTrack>>(emptyList()) }
    var showHomeHistorySheet by remember { mutableStateOf(false) }
    val speedDial = rememberSpeedDialState()
    val speedDialTiles = rememberSpeedDialTiles(uiState, speedDial.pins)
    val openPin: (SpeedDialTile) -> Unit = open@{ tile ->
        when (tile.pin.kind) {
            PinKind.SONG -> tile.art?.let(onSelectTrack)
            PinKind.ALBUM -> extraActions.onOpenAlbum(tile.title, tile.art?.artist.orEmpty())
            PinKind.ARTIST -> extraActions.onOpenArtist(tile.title)
            PinKind.PLAYLIST -> {
                val itemId = tile.item?.id ?: return@open
                LibraryOpenRequest.place.value = LibraryPlace(app.dazzit.player.ui.components.LibraryCategory.PLAYLISTS, itemId)
                onNavigateTab(PrimaryNavTab.LIBRARY)
            }
        }
    }
    val speedDialRow: (@Composable () -> Unit)? = if (speedDialTiles.isEmpty()) null else {
        {
            SpeedDialRow(
                tiles = speedDialTiles,
                quickAddId = speedDial.quickAddId,
                showOnlineArt = !uiState.localOnly,
                horizontalPadding = hPad,
                onOpen = openPin,
                modifier = if (isObby) Modifier else Modifier.statusBarsPadding(),
            )
        }
    }

    BackHandler(enabled = batchSelection.isActive && !batchSelection.isMenuOpen) {
        batchSelection.clear()
    }

    val hideBottomChromeForKeyboard = imeVisible && isSearchFocused
    val canMorphMiniplayer = uiState.isMiniplayerVisible &&
        !adaptive.useNavigationRail &&
        !hideBottomChromeForKeyboard &&
        appUiShell.supportsCollapsedNavMiniplayer
    val collapseFraction by animateFloatAsState(
        targetValue = if (collapseState.isCollapsed && canMorphMiniplayer) 1f else 0f,
        animationSpec = motion.smoothSpringSpec(),
        label = "homeCollapseFraction",
    )

    val openHomeSpotlight: (LibraryTrack) -> Unit = { track ->
        spotlightTarget = SpotlightMenuTarget(
            track = track,
            badge = track.codec.name,
            actions = buildStandardTrackSpotlightActions(
                track = track,
                onAddToQueue = onEnqueueTrack,
                onAddToPlaylist = { t ->
                    val firstPl = uiState.customPlaylists.firstOrNull()
                    if (firstPl != null) {
                        vm.addTrackToPlaylist(firstPl.id, t)
                    } else {
                        vm.createPlaylist(t.title.take(24).ifBlank { "New Playlist" }, listOf(t))
                    }
                },
                onPlayNext = extraActions.onPlayNext,
                onPlayNow = onSelectTrack,
                onStartRadio = extraActions.onStartTrackRadio,
                onOpenArtist = extraActions.onOpenArtist,
                onOpenAlbum = extraActions.onOpenAlbum,
                onDownload = vm::downloadStreamTrack,
                onShare = extraActions.onShareTrack,
            ),
        )
    }

    SpotlightContextMenuHost(
        target = spotlightTarget,
        onDismiss = { spotlightTarget = null },
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
                    .browseAmbience(uiState.activeTrack?.uri),
            ) {
                if (adaptive.useNavigationRail) {
                    StitchPrimaryNavRail(
                        activeTab = PrimaryNavTab.HOME,
                        onSelectTab = onNavigateTab,
                        onOpenNowPlaying = onOpenNowPlaying,
                    )
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .background(Color.Transparent),
                ) {
                    val fullHeight = maxHeight

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (dockBackdrop != null) Modifier.higBlurSource(dockBackdrop) else Modifier)
                            .widthIn(max = adaptive.contentMaxWidth)
                            .align(Alignment.Center),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (isObby) {
                            app.dazzit.player.ui.hig.HigLargeTitleBar(
                                title = "Home",
                                collapseFraction = collapseFraction,
                                modifier = Modifier.statusBarsPadding().padding(top = 6.dp),
                            )
                        }
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            // Keep the hero card fully legible above the bottom dock in both Daxx and Obby.
                            val heroCardHeight = if (adaptive.isShortWindow) {
                                (maxHeight - dockInset - 12.dp).coerceIn(160.dp, 220.dp)
                            } else {
                                minOf(fullHeight * 0.65f, (maxHeight - dockInset) * 0.94f).coerceAtLeast(260.dp)
                            }
                            MusicHomeFeedList(
                                uiState = uiState,
                                feedState = feedState,
                                halfScreenHeroHeight = heroCardHeight,
                                dockInset = dockInset,
                                horizontalPadding = hPad,
                                onSelectTrack = onSelectTrack,
                                onEnqueueTrack = onEnqueueTrack,
                                onLongPressTrack = openHomeSpotlight,
                                onRecap = onRecap,
                                onOpenRanking = onOpenRanking,
                                onOpenEarmagination = onOpenEarmagination,
                                onShareRecap = onShareRecap,
                                onOpenCookieLogin = onOpenCookieLogin,
                                onNavigateLibrary = { onNavigateTab(PrimaryNavTab.LIBRARY) },
                                onOpenArtist = extraActions.onOpenArtist,
                                onOpenRadio = onOpenRadio,
                                batchSelection = batchSelection,
                                onDisplayedSongsChanged = { homeFeedTracks = it },
                                topContent = speedDialRow,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .nestedScroll(collapseState.nestedScrollConnection),
                            )
                        }

                        if (dockInset == 0.dp) Spacer(Modifier.height(with(density) { shadowSurfaceHeightPx.toDp() }))
                    }

                    // In landscape the controls float above the feed, leaving the rail and list usable.
                    val surfaceTopPadding = stitchDockTopPadding(isCompactVertical, collapseFraction, adaptive.isShortWindow)
                    StitchDockDeck(
                        backdrop = dockBackdrop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = adaptive.contentMaxWidth)
                            .align(if (landscape) Alignment.BottomEnd else Alignment.BottomCenter)
                            .onSizeChanged { shadowSurfaceHeightPx = it.height },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .oneUiImeSearchDockPadding(imeVisible = hideBottomChromeForKeyboard)
                                .padding(
                                    start = hPad,
                                    end = cornerMargins?.end ?: hPad,
                                    top = surfaceTopPadding,
                                    bottom = if (hideBottomChromeForKeyboard) HigSpacing.x1
                                        else cornerMargins?.bottom ?: adaptive.footerBottomPadding,
                                ),
                            horizontalAlignment = if (landscape) Alignment.End else Alignment.Start,
                        ) {
                            @Composable
                            fun SearchOrSelection() {
                                if (batchSelection.isActive) {
                                    BatchSelectionFloatingBar(
                                        selectedCount = batchSelection.count,
                                        totalCount = homeFeedTracks.size,
                                        onSelectAll = { batchSelection.selectAll(homeFeedTracks) },
                                        onClear = { batchSelection.clear() },
                                        onOpenBatchMenu = { batchSelection.isMenuOpen = true },
                                    )
                                } else {
                                    MusicHomeBottomThumbDock(
                                        feedState = feedState,
                                        uiState = uiState,
                                        isFocused = isSearchFocused,
                                        onFocusChanged = { isSearchFocused = it },
                                        onOpenExplore = onOpenExplore,
                                        onQuickPickArtist = extraActions.onOpenArtist,
                                    )
                                }
                            }

                            if (landscape) SearchOrSelection()
                            AnimatedVisibility(
                                visible = uiState.isMiniplayerVisible && !hideBottomChromeForKeyboard && !batchSelection.isActive,
                                enter = motion.expandVerticalEnter(280),
                                exit = motion.shrinkVerticalExit(220),
                            ) {
                                StitchCollapsibleMiniplayerSlot(
                                    collapseFraction = collapseFraction,
                                    bottomGap = if (landscape) 0.dp else adaptive.footerSpacing,
                                    modifier = if (landscape) Modifier.padding(top = HigSpacing.x1) else Modifier,
                                ) {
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
                                        ownerTab = PrimaryNavTab.HOME,
                                        shareTransitionEnabled = collapseFraction < 0.5f,
                                    )
                                }
                            }

                            if (!landscape) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = stitchDockThumbBandHeight(isCompactVertical, adaptive.isShortWindow)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SearchOrSelection()
                                }
                            }

                            if (!adaptive.useNavigationRail && !hideBottomChromeForKeyboard) {
                                Spacer(modifier = Modifier.height(adaptive.footerSpacing))
                                StitchPrimaryNavBar(
                                    activeTab = PrimaryNavTab.HOME,
                                    onSelectTab = onNavigateTab,
                                    onOpenNowPlaying = onOpenNowPlaying,
                                    previousTab = uiState.previousNavTab,
                                    hideStatusBar = uiState.settings.hideStatusBar,
                                    batteryBarEnabled = uiState.settings.batteryBarIndicatorEnabled,
                                    collapseFraction = collapseFraction,
                                    collapsedMiniplayerVisible = uiState.isMiniplayerVisible,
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

            if (uiState.settings.miniplayerManualToggleEnabled && canMorphMiniplayer) {
                app.dazzit.player.ui.components.MiniplayerManualToggleButton(
                    isCollapsed = collapseState.isCollapsed,
                    onToggle = { collapseState.toggle() },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = hPad, bottom = with(density) { shadowSurfaceHeightPx.toDp() } + 10.dp),
                )
            }

            BatchActionPopupHost(
                selectionState = batchSelection,
                allTracks = homeFeedTracks,
                customPlaylists = uiState.customPlaylists,
                onAddToPlaylist = vm::batchAddTracksToPlaylist,
                onCreatePlaylist = { name, tracks -> vm.createPlaylist(name, tracks) },
                onAddToLibrarySaved = vm::batchSaveTracksToLibrary,
                onAddToLikes = vm::batchLikeTracks,
                onDownloadTracks = vm::batchDownloadTracks,
            )
        }
    }
}
