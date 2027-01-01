package app.dazzit.player

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import app.dazzit.player.data.DisplayRefreshRateTarget
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.screens.HomeScreen
import app.dazzit.player.ui.screens.LibraryScreen
import app.dazzit.player.ui.screens.PeqScreen
import app.dazzit.player.ui.screens.SettingsScreen

/** What the player's performance switch turns off. */
internal fun app.dazzit.player.ui.DazzitUiState.withPerformance(on: Boolean) = if (!on) this else copy(
    settings = settings.copy(animationsEnabled = false, showArtworkWaveOverlay = false, lyricsCanvasBackdrop = false),
)

/** Follows the song position inside [content] only, so its ticks never redraw the app around it. */
@androidx.compose.runtime.Composable
internal fun LiveState(
    vm: DazzitViewModel,
    performance: Boolean,
    content: @androidx.compose.runtime.Composable (app.dazzit.player.ui.DazzitUiState) -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    content(remember(state, performance) { state.withPerformance(performance) })
}

internal fun applyPreferredRefreshRate(
    activity: ComponentActivity,
    target: DisplayRefreshRateTarget,
) {
    val window = activity.window ?: return
    val params = window.attributes
    val desiredHz = target.targetHz
    if (desiredHz <= 0) {
        if (params.preferredDisplayModeId != 0) {
            params.preferredDisplayModeId = 0
            window.attributes = params
        }
        return
    }
    val activeDisplay = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        activity.display
    } else {
        @Suppress("DEPRECATION")
        activity.windowManager.defaultDisplay
    } ?: return
    val currentMode = activeDisplay.mode
    val candidates = activeDisplay.supportedModes.filter {
        it.physicalWidth == currentMode.physicalWidth &&
            it.physicalHeight == currentMode.physicalHeight
    }
    val preferred = app.dazzit.player.data.preferredModeId(
        desiredHz, candidates.map { it.modeId to it.refreshRate },
    )
    if (params.preferredDisplayModeId != preferred) {
        params.preferredDisplayModeId = preferred
        window.attributes = params
    }
}

@androidx.compose.runtime.Composable
internal fun renderHomeScreen(
    uiState: app.dazzit.player.ui.DazzitUiState,
    vm: DazzitViewModel,
    navController: androidx.navigation.NavHostController,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onShareRecap: () -> Unit,
) {
    HomeScreen(
        onRecap = { navController.navigate(DazzWazzItRoute()) },
        onOpenRanking = { navController.navigate(DazzWazzItRoute(leaderboard = true)) },
        onOpenEarmagination = { navController.navigate(EarmaginationRoute) },
        uiState = uiState,
        onOpenNowPlaying = onOpenNowPlaying,
        onNavigateTab = onNavigateTab,
        onSelectTrack = { vm.selectTrackAndPlay(it) },
        onTogglePlayPause = { vm.togglePlayPause() },
        onSkipNext = { vm.skipNext() },
        onSkipPrevious = { vm.skipPrevious() },
        onShufflePlay = vm::shufflePlay,
        onDismissMiniplayer = vm::dismissMiniplayer,
        onSeekTo = vm::seekTo,
        onEnqueueTrack = vm::enqueueTrack,
        onOpenCookieLogin = {
            if (navController.currentBackStackEntry?.destination?.hasRoute<InnerTubeLoginRoute>() != true) {
                navController.navigate(InnerTubeLoginRoute)
            }
        },
        onShareRecap = onShareRecap,
        onOpenExplore = { q -> navController.navigate(ExploreSearchRoute(initialQuery = q)) },
        onOpenRadio = { title, artist ->
            navController.navigate(RadioStationRoute(seedTitle = title, seedArtist = artist))
        },
    )
}

@androidx.compose.runtime.Composable
internal fun renderLibraryScreen(
    uiState: app.dazzit.player.ui.DazzitUiState,
    vm: DazzitViewModel,
    navController: androidx.navigation.NavHostController,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onAddFiles: () -> Unit,
    onAddFolder: (LibraryScanDepth) -> Unit,
    onScanAllStorage: (LibraryScanDepth) -> Unit,
    onImportPlaylist: () -> Unit,
    onExportPlaylist: (String, List<LibraryTrack>, PlaylistFormat) -> Unit,
    onOpenEq: () -> Unit,
    pendingLibraryJump: Pair<LibraryCategory, String>?,
    onConsumePendingLibraryJump: () -> Unit,
) {
    LibraryScreen(
        uiState = uiState,
        onOpenNowPlaying = onOpenNowPlaying,
        onNavigateTab = onNavigateTab,
        onAddFiles = onAddFiles,
        onAddFolder = onAddFolder,
        onScanLibrary = vm::scanLibrary,
        onScanAllStorage = onScanAllStorage,
        onRemoveFolder = vm::removeFolderFromLibrary,
        onSelectTrack = { vm.selectTrackAndPlay(it) },
        onPlayTrackList = vm::playTrackList,
        onPlayNext = vm::playNext,
        onEnqueueTrack = vm::enqueueTrack,
        onRemoveTrackFromLibrary = vm::removeTrackFromLibrary,
        onCreatePlaylist = vm::createPlaylist,
        onRenamePlaylist = vm::renamePlaylist,
        onDeletePlaylist = vm::deletePlaylist,
        onAddTrackToPlaylist = vm::addTrackToPlaylist,
        onRemoveTrackFromPlaylist = vm::removeTrackFromPlaylist,
        onMoveTrackInPlaylist = vm::moveTrackInPlaylist,
        onTogglePlayPause = { vm.togglePlayPause() },
        onSkipNext = { vm.skipNext() },
        onSkipPrevious = { vm.skipPrevious() },
        onShufflePlay = vm::shufflePlay,
        onDismissMiniplayer = vm::dismissMiniplayer,
        onSeekTo = vm::seekTo,
        onImportPlaylist = onImportPlaylist,
        onExportPlaylist = onExportPlaylist,
        onNavigateEq = onOpenEq,
        onNavigateProbe = { navController.navigate(ProbeRoute) },
        onSelectSortBy = vm::setLibrarySortBy,
        pendingLibraryJump = pendingLibraryJump,
        onConsumePendingLibraryJump = onConsumePendingLibraryJump,
    )
}

// Group stable callbacks to keep the generated settings method below the JVM size limit.
private class DisplayActions(vm: DazzitViewModel) {
    val setControlsFadeSeconds = vm::setControlsFadeSeconds
    val setFadeSeekbar = vm::setFadeSeekbar
    val setFadeBottomButtons = vm::setFadeBottomButtons
    val setFadeTopButtons = vm::setFadeTopButtons
    val setFadeActionDock = vm::setFadeActionDock
    val setTextFadeSeconds = vm::setTextFadeSeconds
    val setHudFadeSeconds = vm::setHudFadeSeconds
    val setFadeGhostOpacity = vm::setFadeGhostOpacity
    val setShowRemainingTime = vm::setShowRemainingTime
    val setShowPlaybackNotes = vm::setShowPlaybackNotes
    val setShowArtworkWaveOverlay = vm::setShowArtworkWaveOverlay
    val setShowAudioCodecBadge = vm::setShowAudioCodecBadge
    val setPlayerNavButtonTarget = vm::setPlayerNavButtonTarget
    val setLastSettingsCategory = vm::setLastSettingsCategory
    val setStartupPageMode = vm::setStartupPageMode
    val setAnimationsEnabled = vm::setAnimationsEnabled
    val setAnimationSpeed = vm::setAnimationSpeed
    val setHideStatusBar = vm::setHideStatusBar
    val setBatteryBarIndicatorEnabled = vm::setBatteryBarIndicatorEnabled
}

@androidx.compose.runtime.Composable
internal fun renderSettingsScreen(
    uiState: app.dazzit.player.ui.DazzitUiState,
    vm: DazzitViewModel,
    navController: androidx.navigation.NavHostController,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onAddFiles: () -> Unit,
    onAddFolder: (LibraryScanDepth) -> Unit,
    onScanAllStorage: (LibraryScanDepth) -> Unit,
    onPickCustomUiSound: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenEditPlayerLayout: () -> Unit,
) {
    val displayActions = androidx.compose.runtime.remember(vm) { DisplayActions(vm) }
    SettingsScreen(
        onSearchScreenOpened = { id ->
            navController.currentBackStackEntry?.savedStateHandle?.set("settingsTarget", id)
        },
        uiState = uiState,
        onNavigateTab = onNavigateTab,
        onOpenNowPlaying = onOpenNowPlaying,
        onAddFiles = onAddFiles,
        onSelectLibraryTheme = vm::setLibraryTheme,
        onSelectDefaultLibraryStyle = vm::setDefaultLibraryStyle,
        onSelectPlayerUiStyle = vm::setPlayerUiStyle,
        onSelectMiniplayerTransitionStyle = vm::setMiniplayerTransitionStyle,
        onSelectSeekbarStyle = vm::setSeekbarStyle,
        onSelectPlaySwipeUp = vm::setPlaySwipeUpAction,
        onSelectPlaySwipeDown = vm::setPlaySwipeDownAction,
        onSelectModeSwipeLeft = vm::setModeSwipeLeftAction,
        onSelectModeSwipeRight = vm::setModeSwipeRightAction,
        onSetControlsFadeSeconds = displayActions.setControlsFadeSeconds,
        onSetFadeSeekbar = displayActions.setFadeSeekbar,
        onSetFadeBottomButtons = displayActions.setFadeBottomButtons,
        onSetFadeTopButtons = displayActions.setFadeTopButtons,
        onSetFadeActionDock = displayActions.setFadeActionDock,
        onSetTextFadeSeconds = displayActions.setTextFadeSeconds,
        onSetHudFadeSeconds = displayActions.setHudFadeSeconds,
        onSetFadeGhostOpacity = displayActions.setFadeGhostOpacity,
        onSetShowRemainingTime = displayActions.setShowRemainingTime,
        onSetShowPlaybackNotes = displayActions.setShowPlaybackNotes,
        onSetShowArtworkWaveOverlay = displayActions.setShowArtworkWaveOverlay,
        onSetShowAudioCodecBadge = displayActions.setShowAudioCodecBadge,
        onSetPlayerNavButtonTarget = displayActions.setPlayerNavButtonTarget,
        onSelectSettingsCategory = displayActions.setLastSettingsCategory,
        onSetStartupPageMode = displayActions.setStartupPageMode,
        onSetAnimationsEnabled = displayActions.setAnimationsEnabled,
        onSetAnimationSpeed = displayActions.setAnimationSpeed,
        onSetHideStatusBar = displayActions.setHideStatusBar,
        onSetBatteryBarIndicatorEnabled = displayActions.setBatteryBarIndicatorEnabled,
        onSetLocalRecentlyAddedLimit = vm::setLocalRecentlyAddedLimit,
        onSetStreamingRecentlyAddedLimit = vm::setStreamingRecentlyAddedLimit,
        onSetLibraryScrollMode = vm::setLibraryScrollMode,
        onSetAutoPlayOnLibrarySelect = vm::setAutoPlayOnLibrarySelect,
        onSetFirstTapInstaPlay = vm::setFirstTapInstaPlay,
        onSetPerformanceTelemetryEnabled = vm::setPerformanceTelemetryEnabled,
        onSetRescanInterval = vm::setRescanInterval,
        onAddFolder = onAddFolder,
        onScanLibrary = vm::scanLibrary,
        onScanAllStorage = onScanAllStorage,
        onRemoveFolder = vm::removeFolderFromLibrary,
        onSetSmartTransitions = vm::setSmartTransitions,
        onSetSmartDjVoice = vm::setSmartDjVoice,
        onSetMergeListeningStats = vm::setMergeListeningStats,
        onToggleDarkTheme = vm::setDarkTheme,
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
        onSetUiSoundsEnabled = vm::setLibraryUiSoundsEnabled,
        onSetInterfaceSoundsEnabled = vm::setInterfaceSoundsEnabled,
        onSetLibraryUiSoundChannel = vm::setLibraryUiSoundChannel,
        onSetPlayerUiSoundsEnabled = vm::setPlayerUiSoundsEnabled,
        onSetPlayerUiSoundChannel = vm::setPlayerUiSoundChannel,
        onSetUiSoundPreset = vm::setUiSoundPreset,
        onSetUiSoundVolume = vm::setUiSoundVolume,
        onSetMuteUiSoundsWhilePlaying = vm::setMuteUiSoundsWhilePlaying,
        onPickCustomUiSound = onPickCustomUiSound,
        onSetShowBottomLyricsCaption = vm::setShowBottomLyricsCaption,
        onSetLyricsCanvasBackdrop = vm::setLyricsCanvasBackdrop,
        onSetTrackArtworkVideoEnabled = vm::setTrackArtworkVideoEnabled,
        onSetArtworkVideoNetworks = vm::setArtworkVideoNetworks,
        onSetPlayAlongsideOtherApps = vm::setPlayAlongsideOtherApps,
        onSetStreamQualityWifi = vm::setStreamQualityWifi,
        onSetStreamQualityCellular = vm::setStreamQualityCellular,
        onSetOnlineLyricsEnabled = vm::setOnlineLyricsEnabled,
        onSetLyricsProviders = vm::setLyricsProviders,
        onMoveLyricProvider = vm::moveLyricProvider,
        onToggleLyricProvider = vm::toggleLyricProvider,
        onAddCustomLyricProvider = vm::addCustomLyricProvider,
        onRemoveCustomLyricProvider = vm::removeCustomLyricProvider,
        onSetLyricsWindowStyle = vm::setLyricsWindowStyle,
        onSetLyricsBehavior = vm::setLyricsBehavior,
        onSetLyricsOffsetMs = vm::setLyricsOffsetMs,
        onSetAutoRomanizeLyrics = vm::setAutoRomanizeLyrics,
        onSetSwapRomanizationAsMain = vm::setSwapRomanizationAsMain,
        onSetMiniLyricsStyle = vm::setMiniLyricsStyle,
        onSetLyricsAnimationStyle = vm::setLyricsAnimationStyle,
        onSetLyricsFontScale = vm::setLyricsFontScale,
        onSetLyricsCenterAligned = vm::setLyricsCenterAligned,
        onClearLyricsCache = vm::clearLyricsCache,
        onSetOnlineMetadataAndArtEnabled = vm::setOnlineMetadataAndArtEnabled,
        onSetLyricsSaveDestination = vm::setLyricsSaveDestination,
        onScanMetadataConflicts = vm::scanMetadataConflicts,
        onApproveMetadataConflict = vm::approveMetadataConflict,
        onRejectMetadataConflict = vm::rejectMetadataConflict,
        onMassApproveMetadataConflicts = vm::massApproveMetadataConflicts,
        onMassRejectMetadataConflicts = vm::massRejectMetadataConflicts,
        onScanPotentialDuplicates = vm::scanPotentialDuplicates,
        onApproveDuplicateGroup = vm::approveDuplicateGroup,
        onRejectDuplicateGroup = vm::rejectDuplicateGroup,
        onMassCleanPotentialDuplicates = vm::massCleanPotentialDuplicates,
        onMassRejectPotentialDuplicates = vm::massRejectPotentialDuplicates,
        onStartBatchEnrich = vm::startBatchEnrichMatchedSongs,
        onCancelBatchEnrich = vm::cancelBatchEnrich,
        onShowTransientStatus = vm::setTransientStatus,
        onToggleEq = vm::toggleEqEnabled,
        onSetDitherSettings = vm::setDitherSettings,
        onSetTuning432 = vm::setTuning432,
        onSetTubeAmp = vm::setTubeAmp,
        onSetR2rDac = vm::setR2rDac,
        onSelectXmbColorTheme = vm::setXmbColorTheme,
        onSelectCustomAccent = vm::setCustomAccent,
        onSetCoverColoursEnabled = vm::setCoverColoursEnabled,
        onSelectXmbGradientVariant = vm::setXmbGradientVariant,
        onSelectAppUiShell = vm::setAppUiShell,
        onSetTierABitPerfectEnabled = vm::setTierABitPerfectEnabled,
        onSetTierBUsbExclusiveEnabled = vm::setTierBUsbExclusiveEnabled,
        onUsbPolicy = vm::setUsbPolicy,
        onReleaseUsb = vm::releaseUsb,
        onSetDsdOutputMode = vm::setDsdOutputMode,
        onOpenEq = onOpenEq,
        onOpenProbe = { navController.navigate(ProbeRoute) },
        onOpenStreamReceiver = { navController.navigate(StreamReceiverRoute) },
        onOpenPlayerUiStudio = { navController.navigate(PlayerUiStudioRoute) },
        onOpenEditPlayerLayout = onOpenEditPlayerLayout,
        onOpenLibraryUiStudio = { navController.navigate(LibraryUiStudioRoute) },
        onOpenHigGallery = {
            if (BuildConfig.DEBUG) {
                navController.navigate(HigGalleryRoute)
            }
        },
        onOpenSpotifyLogin = {
            if (uiState.settings.spotifyUnofficialEnabled &&
                navController.currentBackStackEntry?.destination?.hasRoute<SpotifyLoginRoute>() != true
            ) {
                navController.navigate(SpotifyLoginRoute)
            }
        },
        onSetAllowLocalHttpForModules = vm::setAllowLocalHttpForModules,
        onOpenModuleDetails = { moduleId ->
            navController.navigate(ModuleDetailsRoute(moduleId))
        },
        onTogglePlayPause = { vm.togglePlayPause() },
        onSkipNext = { vm.skipNext() },
        onSkipPrevious = { vm.skipPrevious() },
        onShufflePlay = vm::shufflePlay,
        onDismissMiniplayer = vm::dismissMiniplayer,
        onSeekTo = vm::seekTo,
        onPreviewAppUpdate = vm::setPreviewAppUpdateAvailable,
        onSetDeepPerformanceMode = vm::setDeepPerformanceMode,
        onSetSurfaceFinish = vm::setSurfaceFinish,
        onSetWoodSpecies = vm::setWoodSpecies,
        onSetWoodGrain = vm::setWoodGrain,
        onSetWoodTint = vm::setWoodTint,
        onSetLiquidGlassEnabled = vm::setLiquidGlassEnabled,
        onSetGlassTransparency = vm::setGlassTransparency,
        onSetWaveStrength = vm::setWaveStrength,
        onSetWavesFollowMusic = vm::setWavesFollowMusic,
        onSetPlayerWaves = { on ->
            vm.setDefaultPlayerConfig(vm.uiState.value.settings.defaultPlayerConfig.copy(showArtworkWaveOverlay = on))
        },
        onSetCardTransparency = vm::setCardTransparency,
        onSetDisplayRefreshRateTarget = vm::setDisplayRefreshRateTarget,
        onSetSeamlessQualityUpgrade = vm::setSeamlessQualityUpgradeEnabled,
        onSetDirectSourceStream = vm::setDirectSourceStreamEnabled,
        onSetSmartLyricSyncEnabled = vm::setSmartLyricSyncEnabled,
        onToggleSmartLyricModel = vm::toggleSmartLyricModel,
        onDownloadSmartLyricModel = vm::downloadSmartLyricModel,
        onImportSmartLyricModel = vm::importSmartLyricModel,
        onDeleteSmartLyricModel = vm::deleteSmartLyricModel,
        onSetGithubUpdaterRepoSlug = vm::setGithubUpdaterRepoSlug,
        onNeverRemindUpdate = vm::neverRemindUpdateVersion,
        onSnoozeUpdateLater = { vm.snoozeUpdateLater(24L) },
        backups = vm.backups,
        onImportThemePackJson = { raw ->
            val pack = app.dazzit.player.data.DeclarativeThemePack.parseAndValidate(raw).getOrNull()
            if (pack != null) {
                vm.applyDeclarativeThemePack(pack)
                true
            } else false
        },
        smartLyricStates = vm.smartLyricSyncManager.states.collectAsStateWithLifecycle().value,
    )
}

@androidx.compose.runtime.Composable
internal fun renderEqScreen(
    uiState: app.dazzit.player.ui.DazzitUiState,
    vm: DazzitViewModel,
    returnToPlayerAfterEq: Boolean,
    onClearReturn: () -> Unit,
    onBackStack: () -> Unit,
    onRestorePlayer: () -> Unit,
    onOpenEarmagination: () -> Unit,
) {
    val exitEq: () -> Unit = {
        val restorePlayer = returnToPlayerAfterEq
        onClearReturn()
        onBackStack()
        if (restorePlayer) onRestorePlayer()
    }
    BackHandler(onBack = exitEq)
    PeqScreen(
        uiState = uiState,
        onBack = exitEq,
        onToggleEq = vm::toggleEqEnabled,
        onSelectPreset = vm::selectEqPreset,
        onPreampChange = vm::updatePreampDb,
        onAutoPreamp = vm::applyRecommendedPreamp,
        onUpdateBand = vm::updateBand,
        onAddBand = vm::addBand,
        onRemoveBand = vm::removeBand,
        onImportText = vm::importPeqText,
        onExportText = vm::exportCurrentPeqText,
        onToggleAutoSwitchDeviceEq = vm::setAutoSwitchEqByDevice,
        onPinEqToDevice = vm::pinCurrentEqToActiveDevice,
        onUnpinEqForDevice = vm::unpinEqForActiveDevice,
        onToggleGraphicEq = vm::setGraphicEqEnabled,
        onUpdateGraphicEqBand = vm::updateGraphicEqBand,
        onApplyGraphicEqPreset = vm::applyGraphicEqPreset,
        onToggleToneControls = vm::setToneEnabled,
        onBassChange = vm::setBassDb,
        onTrebleChange = vm::setTrebleDb,
        onChannelBalanceChange = vm::setChannelBalance,
        onSelectDitherMode = vm::setDitherMode,
        onUpdateDitherSettings = vm::setDitherSettings,
        onUpdateTuning432 = vm::setTuning432,
        onUpdateTubeAmp = vm::setTubeAmp,
        onUpdateR2rDac = vm::setR2rDac,
        onOpenEarmagination = onOpenEarmagination,
    )
}

@androidx.compose.runtime.Composable
internal fun renderEarmaginationScreen(
    uiState: app.dazzit.player.ui.DazzitUiState,
    vm: DazzitViewModel,
    onBack: () -> Unit,
) {
    app.dazzit.player.ui.screens.EarmaginationScreen(
        onBack = onBack,
        initialState = uiState.earmagination,
        sampleRate = uiState.activeTrack?.format?.sampleRate
            ?: app.dazzit.player.core.EarmaginationEngine.DEFAULT_SAMPLE_RATE,
        onStateChange = vm::updateEarmagination,
    )
}
