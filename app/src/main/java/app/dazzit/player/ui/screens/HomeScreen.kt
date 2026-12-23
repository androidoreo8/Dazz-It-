package app.dazzit.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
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
import app.dazzit.player.ui.components.rememberScrollChromeCollapseState
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onRecap: () -> Unit,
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

    BackHandler(enabled = batchSelection.isActive && !batchSelection.isMenuOpen) {
        batchSelection.clear()
    }

    val hideBottomChromeForKeyboard = imeVisible && isSearchFocused
    val canMorphMiniplayer = uiState.isMiniplayerVisible && !adaptive.useNavigationRail && !hideBottomChromeForKeyboard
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
                    .background(if (isObby) Color.Black else Color.Transparent),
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
                    // Extend Recommendation Card to 65% of the screen height (strictly preserved).
                    val heroCardHeight = (maxHeight * 0.65f).coerceAtLeast(260.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = adaptive.contentMaxWidth)
                            .align(Alignment.Center),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (isObby) {
                            app.dazzit.player.ui.hig.HigLargeTitleBar(
                                title = "Home",
                                collapseFraction = collapseFraction,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        if (uiState.listeningStatsData.playLog.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = hPad, vertical = 2.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                app.dazzit.player.ui.hig.HigButton(
                                    text = "History",
                                    onClick = { showHomeHistorySheet = true },
                                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                                    size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                                )
                            }
                        }
                        if (showHomeHistorySheet) {
                            app.dazzit.player.ui.hig.HigSheet(
                                onDismissRequest = { showHomeHistorySheet = false },
                            ) {
                                QueueSheet(
                                    uiState = uiState,
                                    onPlayFromUpNext = { showHomeHistorySheet = false },
                                    onMoveUpNext = { _, _ -> },
                                    onRemoveFromUpNext = {},
                                    onClearUpNext = {},
                                )
                            }
                        }
                        MusicHomeFeedList(
                            uiState = uiState,
                            feedState = feedState,
                            halfScreenHeroHeight = heroCardHeight,
                            horizontalPadding = hPad,
                            onSelectTrack = onSelectTrack,
                            onEnqueueTrack = onEnqueueTrack,
                            onLongPressTrack = openHomeSpotlight,
                            onRecap = onRecap,
                            onShareRecap = onShareRecap,
                            onOpenCookieLogin = onOpenCookieLogin,
                            onNavigateLibrary = { onNavigateTab(PrimaryNavTab.LIBRARY) },
                            onOpenArtist = extraActions.onOpenArtist,
                            onOpenRadio = onOpenRadio,
                            batchSelection = batchSelection,
                            onDisplayedSongsChanged = { homeFeedTracks = it },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .nestedScroll(collapseState.nestedScrollConnection),
                        )

                        // Bottom OneUI Thumb Zone: Search Bar lifts cleanly above keyboard while hiding bottom chrome
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.90f))
                                .oneUiImeSearchDockPadding(imeVisible = hideBottomChromeForKeyboard)
                                .padding(horizontal = hPad)
                                .padding(
                                    top = if (adaptive.isTinyScreen) 6.dp else 8.dp,
                                    bottom = if (hideBottomChromeForKeyboard) 8.dp else adaptive.footerBottomPadding,
                                ),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (!hideBottomChromeForKeyboard) {
                                androidx.compose.material3.AssistChip(
                                    onClick = { onNavigateTab(PrimaryNavTab.LIBRARY) },
                                    label = { androidx.compose.material3.Text("Trip Playlist") },
                                )
                            }
                            if (batchSelection.isActive) {
                                BatchSelectionFloatingBar(
                                    selectedCount = batchSelection.count,
                                    totalCount = homeFeedTracks.size,
                                    onSelectAll = { batchSelection.selectAll(homeFeedTracks) },
                                    onClear = { batchSelection.clear() },
                                    onOpenBatchMenu = { batchSelection.isMenuOpen = true },
                                    modifier = Modifier.padding(bottom = 8.dp),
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
                            if (!hideBottomChromeForKeyboard) {
                                Spacer(modifier = Modifier.height(adaptive.footerSpacing))
                            }

                            AnimatedVisibility(
                                visible = uiState.isMiniplayerVisible && !hideBottomChromeForKeyboard && !batchSelection.isActive,
                                enter = motion.expandVerticalEnter(),
                                exit = motion.shrinkVerticalExit() +
                                    if (motion.enabled) slideOutVertically(motion.tweenSpec(220)) { -it / 2 } else ExitTransition.None,
                            ) {
                                StitchCollapsibleMiniplayerSlot(
                                    collapseFraction = collapseFraction,
                                    bottomGap = adaptive.footerSpacing,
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

                            if (!adaptive.useNavigationRail && !hideBottomChromeForKeyboard) {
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
                        .padding(end = hPad, bottom = 104.dp),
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
