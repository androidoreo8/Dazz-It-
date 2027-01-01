package app.dazzit.player

import app.dazzit.player.ui.wheel.LocalWheelHost
import app.dazzit.player.ui.wheel.WheelShell
import androidx.activity.compose.BackHandler
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.fadeIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import app.dazzit.player.data.AppleMusicPlayerConfig
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.screens.AlbumDetailScreen
import app.dazzit.player.ui.screens.ArtistDetailScreen
import app.dazzit.player.ui.screens.DazzWazzItScreen
import app.dazzit.player.ui.screens.ExploreSearchScreen
import app.dazzit.player.ui.screens.InnerTubeLoginScreen
import app.dazzit.player.ui.hig.HigGalleryScreen
import app.dazzit.player.ui.screens.LibraryUiStudioScreen
import app.dazzit.player.ui.screens.ModuleDetailsScreen
import app.dazzit.player.ui.screens.PlayerUiStudioScreen
import app.dazzit.player.ui.screens.ProbeScreen
import app.dazzit.player.ui.screens.RadioStationScreen
import app.dazzit.player.ui.screens.SpotifyLoginScreen
import app.dazzit.player.ui.screens.StreamReceiverScreen
import app.dazzit.player.ui.theme.DazzitMotionConfig
import kotlinx.serialization.Serializable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import app.dazzit.player.ui.DazzitUiState

@Serializable
object HomeRoute

@Serializable
object NowPlayingRoute

/** The ordinary Home or Library, opened from the wheel list. */
@Serializable
data class WheelClassicRoute(val library: Boolean = false)

@Serializable
object LibraryRoute

@Serializable
object SettingsRoute

@Serializable
object EqRoute

@Serializable
object EarmaginationRoute

@Serializable
object ProbeRoute

@Serializable
data class DazzWazzItRoute(val leaderboard: Boolean = false)

@Serializable
object InnerTubeLoginRoute

@Serializable
object SpotifyLoginRoute

@Serializable
object StreamReceiverRoute

@Serializable
object PlayerUiStudioRoute

@Serializable
object LibraryUiStudioRoute

@Serializable
object HigGalleryRoute

@Serializable
data class ArtistDetailRoute(val artistName: String)

@Serializable
data class AlbumDetailRoute(val albumTitle: String, val artistName: String = "")

@Serializable
data class ExploreSearchRoute(val initialQuery: String = "")

@Serializable
data class RadioStationRoute(val seedTitle: String, val seedArtist: String = "")

@Serializable
data class ModuleDetailsRoute(val moduleId: String)


@OptIn(ExperimentalSharedTransitionApi::class)
internal fun NavGraphBuilder.registerDazzitRoutes(
    uiState: DazzitUiState,
    vm: DazzitViewModel,
    navController: NavHostController,
    motion: DazzitMotionConfig,
    performanceEnabled: () -> Boolean,
    isPlayerExpanded: () -> Boolean,
    onSetPlayerExpanded: (Boolean) -> Unit,
    isNowPlayingRoute: Boolean,
    returnToPlayerAfterEq: () -> Boolean,
    onSetReturnToPlayerAfterEq: (Boolean) -> Unit,
    pendingLibraryJump: () -> Pair<LibraryCategory, String>?,
    onConsumePendingLibraryJump: () -> Unit,
    clusterLaunch: app.dazzit.player.ui.components.ClusterLaunch,
    selectTab: (PrimaryNavTab) -> Unit,
    navigateTopLevel: (PrimaryNavTab) -> Unit,
    shareDazzWazzItSummary: () -> Unit,
    handleViewLocalMetadata: (LibraryCategory, String) -> Unit,
    launchAddFolder: (LibraryScanDepth) -> Unit,
    launchScanAllStorage: (LibraryScanDepth) -> Unit,
    launchExportPlaylist: (String, List<LibraryTrack>, PlaylistFormat) -> Unit,
    onPickSingleAudio: () -> Unit,
    onPickLrcFile: () -> Unit,
    onPickCustomUiSound: () -> Unit,
    onPickMultipleAudio: () -> Unit,
    onImportPlaylistFile: () -> Unit,
) {
    composable<HomeRoute> {
        CompositionLocalProvider(
            app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
        ) {
            val wheel = LocalWheelHost.current
            if (wheel != null) WheelShell(uiState, vm, wheel) else renderHomeScreen(
                uiState = uiState,
                vm = vm,
                navController = navController,
                onNavigateTab = selectTab,
                onOpenNowPlaying = { onSetPlayerExpanded(true) },
                onShareRecap = shareDazzWazzItSummary,
            )
        }
    }

    composable<WheelClassicRoute> { entry ->
        // Home and Library tabs lead back to the wheel list underneath.
        val leaveToList: (PrimaryNavTab) -> Unit = { tab ->
            if (tab == PrimaryNavTab.SETTINGS) selectTab(tab) else navController.popBackStack()
        }
        CompositionLocalProvider(
            app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
        ) {
            if (entry.toRoute<WheelClassicRoute>().library) renderLibraryScreen(
                uiState = uiState,
                vm = vm,
                navController = navController,
                onNavigateTab = leaveToList,
                onOpenNowPlaying = { onSetPlayerExpanded(true) },
                onAddFiles = { onPickMultipleAudio() },
                onAddFolder = launchAddFolder,
                onScanAllStorage = launchScanAllStorage,
                onImportPlaylist = { onImportPlaylistFile() },
                onExportPlaylist = launchExportPlaylist,
                onOpenEq = {
                    onSetReturnToPlayerAfterEq(false)
                    navController.navigate(EqRoute)
                },
                pendingLibraryJump = null,
                onConsumePendingLibraryJump = {},
            ) else renderHomeScreen(
                uiState = uiState,
                vm = vm,
                navController = navController,
                onNavigateTab = leaveToList,
                onOpenNowPlaying = { onSetPlayerExpanded(true) },
                onShareRecap = shareDazzWazzItSummary,
            )
        }
    }

    composable<DazzWazzItRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) { entry ->
        val recapAudioState by vm.recapStoryAudioState.collectAsStateWithLifecycle()
        DazzWazzItScreen(
            uiState = uiState,
            onBack = { navController.popBackStack() },
            onShare = shareDazzWazzItSummary,
            onSelectTrack = { track ->
                vm.selectTrackAndPlay(track)
                onSetPlayerExpanded(true)
            },
            onAddFiles = { onPickMultipleAudio() },
            isPlayerOverlayOpen = isPlayerExpanded() || isNowPlayingRoute,
            openLeaderboardInitially = entry.toRoute<DazzWazzItRoute>().leaderboard,
            recapAudioState = recapAudioState,
            onSyncRecapAudio = vm::syncRecapStoryAudio,
            onExitRecapAudio = vm::exitRecapStoryAudio,
        )
    }

    composable<NowPlayingRoute>(
        enterTransition = { motion.sheetUpEnter() },
        exitTransition = { motion.tabExit() },
        popEnterTransition = { motion.tabEnter() },
        popExitTransition = { motion.sheetDownExit() },
    ) {
        LiveState(vm, performanceEnabled()) { live -> app.dazzit.player.ui.components.NowPlayingDeckHost(
            uiState = live,
            vm = vm,
            onOpenAudioFile = { onPickSingleAudio() },
            onLoadLrcFile = { onPickLrcFile() },
            onMinimize = {
                vm.showMiniplayer()
                if (!navController.popBackStack()) {
                    navigateTopLevel(PrimaryNavTab.HOME)
                }
            },
            onNavigateHome = { navigateTopLevel(PrimaryNavTab.HOME) },
            onNavigateLibrary = { navigateTopLevel(PrimaryNavTab.LIBRARY) },
            onNavigateEq = { navController.navigate(EqRoute) },
            onNavigateProbe = { navController.navigate(ProbeRoute) },
            onNavigateSettings = { navigateTopLevel(PrimaryNavTab.SETTINGS) },
            onViewLocalMetadata = handleViewLocalMetadata,
        ) }
    }

    composable<LibraryRoute> {
        CompositionLocalProvider(
            app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
        ) {
            val wheel = LocalWheelHost.current
            if (wheel != null) {
                val jump = pendingLibraryJump()
                LaunchedEffect(jump) {
                    if (jump != null) {
                        wheel.state.jump(jump.first, jump.second.removePrefix("find:"))
                        onConsumePendingLibraryJump()
                    }
                }
                WheelShell(uiState, vm, wheel)
            } else renderLibraryScreen(
                uiState = uiState,
                vm = vm,
                navController = navController,
                onNavigateTab = selectTab,
                onOpenNowPlaying = {
                    if (motion.enabled && !uiState.settings.deepPerformanceMode) clusterLaunch.open()
                    onSetPlayerExpanded(true)
                },
                onAddFiles = { onPickMultipleAudio() },
                onAddFolder = launchAddFolder,
                onScanAllStorage = launchScanAllStorage,
                onImportPlaylist = { onImportPlaylistFile() },
                onExportPlaylist = launchExportPlaylist,
                onOpenEq = {
                    onSetReturnToPlayerAfterEq(false)
                    navController.navigate(EqRoute)
                },
                pendingLibraryJump = pendingLibraryJump(),
                onConsumePendingLibraryJump = onConsumePendingLibraryJump,
            )
        }
    }

    composable<SettingsRoute> { entry ->
        val reopenPlayer by entry.savedStateHandle.getStateFlow(SETTINGS_JUMP_PLAYER_KEY, false)
            .collectAsStateWithLifecycle()
        val playerOpen = isPlayerExpanded()
        // Opening the player again by hand ends the promise to reopen it on Back.
        LaunchedEffect(playerOpen) {
            if (playerOpen) entry.savedStateHandle[SETTINGS_JUMP_PLAYER_KEY] = false
        }
        // Registered before the screen, so its own search Back still comes first.
        BackHandler(enabled = reopenPlayer && !playerOpen) {
            navController.popBackStack()
            onSetPlayerExpanded(true)
        }
        CompositionLocalProvider(
            app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
        ) {
            renderSettingsScreen(
                uiState = uiState,
                vm = vm,
                navController = navController,
                onNavigateTab = selectTab,
                onOpenNowPlaying = { onSetPlayerExpanded(true) },
                onAddFiles = { onPickMultipleAudio() },
                onAddFolder = launchAddFolder,
                onScanAllStorage = launchScanAllStorage,
                onPickCustomUiSound = { onPickCustomUiSound() },
                onOpenEq = {
                    onSetReturnToPlayerAfterEq(false)
                    navController.navigate(EqRoute)
                },
                onOpenEditPlayerLayout = {
                    app.dazzit.player.core.FreeformLayoutPrefs.setEditing(uiState.settings.playerUiStyle.name)
                    onSetPlayerExpanded(true)
                },
            )
        }
    }

    composable<EqRoute>(
        enterTransition = { if (returnToPlayerAfterEq()) fadeIn(motion.microSpringSpec()) else motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) {
        SearchLanding(it) {
            renderEqScreen(
                uiState = uiState,
                vm = vm,
                returnToPlayerAfterEq = returnToPlayerAfterEq(),
                onClearReturn = { onSetReturnToPlayerAfterEq(false) },
                onBackStack = { navController.popBackStack() },
                onRestorePlayer = { onSetPlayerExpanded(true) },
                onOpenEarmagination = { navController.navigate(EarmaginationRoute) },
            )
        }
    }

    composable<EarmaginationRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) {
        renderEarmaginationScreen(
            uiState = uiState,
            vm = vm,
            onBack = { navController.popBackStack() },
        )
    }

    composable<InnerTubeLoginRoute>(
        enterTransition = { motion.sheetUpEnter() },
        exitTransition = { motion.sheetDownExit() },
        popEnterTransition = { motion.sheetUpEnter() },
        popExitTransition = { motion.sheetDownExit() },
    ) {
        InnerTubeLoginScreen(
            onCompleteSignIn = { cookies, datasync, pageId, authUser ->
                val ok = vm.musicLogin.completeCookieSignIn(cookies, datasync, pageId, authUser)
                if (ok) {
                    vm.refreshYoutubeLikedTracks()
                    vm.setTransientStatus("Signed in with YouTube session")
                }
                ok
            },
            onClose = {
                val onLoginRoute = navController.currentBackStackEntry
                    ?.destination
                    ?.hasRoute<InnerTubeLoginRoute>() == true
                if (onLoginRoute) {
                    val popped = navController.popBackStack<InnerTubeLoginRoute>(inclusive = true)
                    if (!popped || navController.currentBackStackEntry == null) {
                        navigateTopLevel(PrimaryNavTab.HOME)
                    }
                } else if (navController.currentBackStackEntry == null) {
                    navigateTopLevel(PrimaryNavTab.HOME)
                }
            },
        )
    }

    composable<SpotifyLoginRoute>(
        enterTransition = { motion.sheetUpEnter() },
        exitTransition = { motion.sheetDownExit() },
        popEnterTransition = { motion.sheetUpEnter() },
        popExitTransition = { motion.sheetDownExit() },
    ) {
        SpotifyLoginScreen(
            onCompleteSignIn = { spDcCookie, accessToken, clientId, expiresAtMs ->
                vm.completeSpotifySignIn(
                    rawCookieOrSpDc = spDcCookie,
                    accessToken = accessToken,
                    clientId = clientId,
                    expiresAtMs = expiresAtMs,
                )
            },
            onClose = {
                val onSpotifyRoute = navController.currentBackStackEntry
                    ?.destination
                    ?.hasRoute<SpotifyLoginRoute>() == true
                if (onSpotifyRoute) {
                    val popped = navController.popBackStack<SpotifyLoginRoute>(inclusive = true)
                    if (!popped || navController.currentBackStackEntry == null) {
                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                    }
                } else if (navController.currentBackStackEntry == null) {
                    navigateTopLevel(PrimaryNavTab.SETTINGS)
                }
            },
        )
    }

    composable<ProbeRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            vm.refreshSavedSongCount()
        }
        ProbeScreen(
            uiState = uiState,
            onBack = { navController.popBackStack() },
            onPingCore = vm::pingCore,
            onScanOutputs = vm::scanOutputs,
            onTryBitPerfect = vm::tryBitPerfect,
            onClearBitPerfect = vm::clearBitPerfect,
            onReadUsbDescriptors = vm::readUsbDescriptors,
            onPlayUsbTestTone = vm::playUsbTestTone,
            onAllowDopFallback = vm::setAllowDopFallback,
            onSetUsbTakeoverEnabled = vm::setUsbTakeoverEnabled,
            onReadUsbHardwareVolume = vm::readUsbHardwareVolume,
            onSetUsbHardwareVolumeDb = vm::setUsbHardwareVolumeDb,
            onSetUsbHardwareMute = vm::setUsbHardwareMute,
            oauthSignedIn = vm.musicLogin.token != null,
            onCycleVerificationCheck = vm::cycleVerificationCheck,
            onResetVerificationChecklist = vm::resetVerificationChecklist,
            buildVerificationReport = vm::buildVerificationReport,
            onShowTransientStatus = vm::setTransientStatus,
        )
    }

    composable<StreamReceiverRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) {
        LaunchedEffect(Unit) {
            vm.refreshStreamNetworkAndUsb()
        }
        LiveState(vm, performanceEnabled()) { live -> StreamReceiverScreen(
            uiState = live,
            onBack = { navController.popBackStack() },
            onStartReceiver = { vm.startStreamReceiver() },
            onStopReceiver = vm::stopStreamReceiver,
            onRotatePairingToken = vm::rotateStreamPairingToken,
            onDisconnectPeer = vm::disconnectStreamPeer,
            onRefreshNetworkAndUsb = vm::refreshStreamNetworkAndUsb,
            onAttachUsbAccessory = vm::attachUsbAccessoryForStream,
            onSendLan = vm::sendLocalTrack,
            onSendUsb = vm::sendLocalTrackUsb,
            onStopSending = vm::stopStreamSender,
            onSenderPause = vm::toggleSenderPause,
            onSenderNext = vm::skipSenderTrack,
            onDacIt = vm::sendDacIt,
        onReceiveDacIt = vm::receiveDacIt,
        onControlDacIt = vm::controlDacIt,
        onSeekDacIt = vm::seekTo,
            onShowTransientStatus = vm::setTransientStatus,
        ) }
    }

    composable<PlayerUiStudioRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) {
        SearchLanding(it) {
            PlayerUiStudioScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onSelectPlayerUiStyle = vm::setPlayerUiStyle,
                onSelectMiniplayerTransitionStyle = vm::setMiniplayerTransitionStyle,
                onSelectSeekbarStyle = vm::setSeekbarStyle,
                onSetPlayerUiSoundsEnabled = vm::setPlayerUiSoundsEnabled,
                onSetPlayerUiSoundChannel = vm::setPlayerUiSoundChannel,
                onUpdateDefaultPlayerConfig = vm::setDefaultPlayerConfig,
                onResetDefaultPlayerConfig = vm::resetDefaultPlayerConfig,
                onUpdateCoverFlowPlayerConfig = vm::setCoverFlowPlayerConfig,
                onResetCoverFlowPlayerConfig = vm::resetCoverFlowPlayerConfig,
                onUpdateCassettePlayerConfig = vm::setCassettePlayerConfig,
                onResetCassettePlayerConfig = vm::resetCassettePlayerConfig,
                onUpdateVinylPlayerConfig = vm::setVinylPlayerConfig,
                onResetVinylPlayerConfig = vm::resetVinylPlayerConfig,
                onUpdateCdPlayerConfig = vm::setCdPlayerConfig,
                onResetCdPlayerConfig = vm::resetCdPlayerConfig,
                onUpdateCdTrayPlayerConfig = vm::setCdTrayPlayerConfig,
                onResetCdTrayPlayerConfig = vm::resetCdTrayPlayerConfig,
                onUpdateDazuVisualizerConfig = vm::setDazuVisualizerConfig,
                onResetDazuVisualizerConfig = vm::resetDazuVisualizerConfig,
                onUpdateDazhuVisualizerConfig = vm::setDazhuVisualizerConfig,
                onResetDazhuVisualizerConfig = vm::resetDazhuVisualizerConfig,
                onUpdateAppleMusicPlayerConfig = vm::setAppleMusicPlayerConfig,
                onResetAppleMusicPlayerConfig = { vm.setAppleMusicPlayerConfig(AppleMusicPlayerConfig()) },
                onSetPlayerElementColorStyle = vm::setPlayerElementColorStyle,
                onSetPlayerBackgroundStyle = vm::setPlayerBackgroundStyle,
                onSetPlayerBackdropStyle = vm::setPlayerBackdropStyle,
                onSetMiniLyricsStyle = vm::setMiniLyricsStyle,
                onSetDisplayRefreshRateTarget = vm::setDisplayRefreshRateTarget,
                onApplyDeclarativeThemePack = vm::applyDeclarativeThemePack,
                onRevertDeclarativeThemePack = vm::revertDeclarativeThemePack,
                onSetPlayerDockActionIds = vm::setPlayerDockActionIds,
                onSetPlayerDockButtonScale = vm::setPlayerDockButtonScale,
                onEditPlayerLayout = { style ->
                    app.dazzit.player.core.FreeformLayoutPrefs.setEditing(style.name)
                    onSetPlayerExpanded(true)
                },
            )
        }
    }

    composable<LibraryUiStudioRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) {
        SearchLanding(it) {
            LibraryUiStudioScreen(
                uiState = uiState,
                onBack = { navController.popBackStack() },
                onSelectLibraryTheme = vm::setLibraryTheme,
                onSelectDefaultLibraryStyle = vm::setDefaultLibraryStyle,
                onUpdateArcConfig = vm::setArcConfig,
                onResetArcConfig = vm::resetArcConfig,
                onUpdateCardDeckConfig = vm::setCardDeckConfig,
                onResetCardDeckConfig = vm::resetCardDeckConfig,
                onUpdateClusterConfig = vm::setClusterConfig,
                onResetClusterConfig = vm::resetClusterConfig,
                onUpdateDoorFlipConfig = vm::setDoorFlipConfig,
                onResetDoorFlipConfig = vm::resetDoorFlipConfig,
                onUpdateWall3DConfig = vm::setWall3DConfig,
                onResetWall3DConfig = vm::resetWall3DConfig,
                onUpdateCoverFlowConfig = vm::setCoverFlowConfig,
                onResetCoverFlowConfig = vm::resetCoverFlowConfig,
                onSetLibraryUiSoundsEnabled = vm::setLibraryUiSoundsEnabled,
                onSetLibraryUiSoundChannel = vm::setLibraryUiSoundChannel,
                onSetUiSoundPreset = vm::setUiSoundPreset,
                onSetMuteUiSoundsWhilePlaying = vm::setMuteUiSoundsWhilePlaying,
            )
        }
    }

    composable<HigGalleryRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) {
        HigGalleryScreen(
            onBack = { navController.popBackStack() },
        )
    }

    composable<ArtistDetailRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) { entry ->
        val route = entry.toRoute<ArtistDetailRoute>()
        ArtistDetailScreen(
            artistName = route.artistName,
            uiState = uiState,
            onBack = { navController.popBackStack() },
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onEnqueueTrack = vm::enqueueTrack,
            onPlayNext = vm::playNext,
            onStartArtistRadio = { artist ->
                vm.startArtistRadio(artist)
                navController.navigate(RadioStationRoute(seedTitle = "$artist Radio", seedArtist = artist))
            },
            onOpenArtist = { artist -> navController.navigate(ArtistDetailRoute(artist)) },
            onOpenAlbum = { album, artist -> navController.navigate(AlbumDetailRoute(album, artist)) },
            onShareTrack = { vm.shareTrack(it) },
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
        )
    }

    composable<AlbumDetailRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) { entry ->
        val route = entry.toRoute<AlbumDetailRoute>()
        AlbumDetailScreen(
            albumTitle = route.albumTitle,
            artistName = route.artistName,
            uiState = uiState,
            onBack = { navController.popBackStack() },
            onPlayTrackList = vm::playTrackList,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onEnqueueTrack = vm::enqueueTrack,
            onPlayNext = vm::playNext,
            onOpenArtist = { artist -> navController.navigate(ArtistDetailRoute(artist)) },
            onOpenAlbum = { album, artist -> navController.navigate(AlbumDetailRoute(album, artist)) },
            onOpenExploreQuery = { query -> navController.navigate(ExploreSearchRoute(query)) },
            onShareTrack = { vm.shareTrack(it) },
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
        )
    }

    composable<ExploreSearchRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) { entry ->
        val route = entry.toRoute<ExploreSearchRoute>()
        ExploreSearchScreen(
            initialQuery = route.initialQuery,
            uiState = uiState,
            onBack = { navController.popBackStack() },
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onEnqueueTrack = vm::enqueueTrack,
            onPlayNext = vm::playNext,
            onOpenArtist = { artist -> navController.navigate(ArtistDetailRoute(artist)) },
            onOpenAlbum = { album, artist -> navController.navigate(AlbumDetailRoute(album, artist)) },
            onOpenRadio = { title, artist -> navController.navigate(RadioStationRoute(title, artist)) },
            onShareTrack = { vm.shareTrack(it) },
            onRecordRecentSearch = vm::addRecentSearch,
            onClearRecentSearches = vm::clearRecentSearches,
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
        )
    }

    composable<RadioStationRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) { entry ->
        val route = entry.toRoute<RadioStationRoute>()
        RadioStationScreen(
            seedTitle = route.seedTitle,
            seedArtist = route.seedArtist,
            uiState = uiState,
            onBack = { navController.popBackStack() },
            onPlayTrackList = vm::playTrackList,
            onSelectTrack = { vm.selectTrackAndPlay(it) },
            onEnqueueTrack = vm::enqueueTrack,
            onPlayNext = vm::playNext,
            onOpenArtist = { artist -> navController.navigate(ArtistDetailRoute(artist)) },
            onOpenAlbum = { album, artist -> navController.navigate(AlbumDetailRoute(album, artist)) },
            onShareTrack = { vm.shareTrack(it) },
            onAddTrackToPlaylist = vm::addTrackToPlaylist,
            onCreatePlaylist = vm::createPlaylist,
        )
    }

    composable<ModuleDetailsRoute>(
        enterTransition = { motion.pushEnter(fromRight = true) },
        exitTransition = { motion.pushExit(toLeft = true) },
        popEnterTransition = { motion.pushEnter(fromRight = false) },
        popExitTransition = { motion.pushExit(toLeft = false) },
    ) { entry ->
        val route = entry.toRoute<ModuleDetailsRoute>()
        val moduleEntry = uiState.settings.addonSources.normalized()
            .sources.firstOrNull { it.id == route.moduleId }
        val securityState = uiState.moduleSecurity.modules[route.moduleId]
        val auditLogs = uiState.moduleSecurity.auditLogs[route.moduleId].orEmpty()
        BackHandler { navController.popBackStack() }
        ModuleDetailsScreen(
            moduleId = route.moduleId,
            entry = moduleEntry,
            securityState = securityState,
            auditLogs = auditLogs,
            allowLocalHttp = uiState.settings.allowLocalHttpForModules,
            onBack = { navController.popBackStack() },
            onToggleHostAllowed = { hostname, allowed ->
                vm.setModuleHostAllowed(route.moduleId, hostname, allowed)
            },
            onClearAuditLog = { vm.clearModuleAuditLog(route.moduleId) },
            onProbeEndpoint = {
                if (moduleEntry != null) {
                    vm.probeAddonSource(moduleEntry)
                }
            },
        )
    }
}

@androidx.compose.runtime.Composable
private fun SearchLanding(
    entry: androidx.navigation.NavBackStackEntry,
    content: @androidx.compose.runtime.Composable () -> Unit,
) {
    val target = androidx.compose.runtime.remember(entry) {
        androidx.compose.runtime.mutableStateOf(entry.savedStateHandle.get<String>("settingsTarget"))
    }
    androidx.compose.runtime.LaunchedEffect(entry) {
        if (target.value != null) {
            entry.savedStateHandle.remove<String>("settingsTarget")
            kotlinx.coroutines.delay(4500)
            target.value = null
        }
    }
    CompositionLocalProvider(app.dazzit.player.ui.screens.LocalSearchRow provides target.value, content = content)
}
