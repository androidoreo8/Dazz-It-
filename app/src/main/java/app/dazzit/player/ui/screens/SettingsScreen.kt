package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.components.navMorphElement
import app.dazzit.player.ui.components.NavActionRow
import app.dazzit.player.ui.components.NavMorphKeys
import app.dazzit.player.ui.components.navDockWidthDp
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.clip
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.XmbGradientVariant
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.ArcLibraryConfig
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.ClusterConfig
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.UsbPolicy
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.DoorFlipConfig
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.LibraryScrollMode
import androidx.compose.ui.graphics.Color
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsProvidersConfig
import app.dazzit.player.data.LyricsSaveDestination
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.RescanIntervalUnit
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SettingsCategory
import app.dazzit.player.data.StartupPageMode
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UiSoundPreset
import app.dazzit.player.data.Wall3DConfig
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.data.formatFadeSeconds
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.shownTrack
import app.dazzit.player.ui.components.rememberPortraitPlaySwipeCornerMargins
import app.dazzit.player.ui.components.subpageRailInset
import app.dazzit.player.ui.components.bounceRejectOverscroll
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchCollapsibleMiniplayerSlot
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchPrimaryNavRail
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.MiniplayerTransitionStyle
import app.dazzit.player.ui.components.observeVerticalScrollForChrome
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.platform.LocalFocusManager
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
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.components.DixxitMixerSheet
import app.dazzit.player.ui.components.LicencesSheet
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import app.dazzit.player.ui.theme.formatAnimationSpeed
import java.util.Locale
import kotlin.math.roundToInt

// Navigation bars and the landscape corner margin are already outside this footer.
internal fun settingsFooterHeightPx(resting: Int, ime: Int, bars: Int, margin: Int): Int =
    maxOf(resting, ime - bars - margin)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: DazzitUiState,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onAddFiles: () -> Unit,
    onSelectLibraryTheme: (LibraryTheme) -> Unit,
    onSelectDefaultLibraryStyle: (DefaultLibraryStyle) -> Unit,
    onSelectPlayerUiStyle: (PlayerUiStyle) -> Unit = {},
    onSelectMiniplayerTransitionStyle: (MiniplayerTransitionStyle) -> Unit = {},
    onSelectSeekbarStyle: (SeekbarStyle) -> Unit,
    onSelectPlaySwipeUp: (PlaySwipeAction) -> Unit,
    onSelectPlaySwipeDown: (PlaySwipeAction) -> Unit,
    onSelectModeSwipeLeft: (ModeSwipeAction) -> Unit,
    onSelectModeSwipeRight: (ModeSwipeAction) -> Unit,
    onSetControlsFadeSeconds: (Int) -> Unit,
    onSetFadeSeekbar: (Boolean) -> Unit,
    onSetFadeBottomButtons: (Boolean) -> Unit,
    onSetFadeTopButtons: (Boolean) -> Unit,
    onSetFadeActionDock: (Boolean) -> Unit,
    onSetTextFadeSeconds: (Int) -> Unit,
    onSetHudFadeSeconds: (Int) -> Unit,
    onSetFadeGhostOpacity: (Boolean) -> Unit,
    onSetShowRemainingTime: (Boolean) -> Unit,
    onSetShowPlaybackNotes: (Boolean) -> Unit = {},
    onSetShowArtworkWaveOverlay: (Boolean) -> Unit,
    onSetShowAudioCodecBadge: (Boolean) -> Unit = {},
    onSetPlayerNavButtonTarget: (PlayerNavButtonTarget) -> Unit,
    onSearchScreenOpened: (String) -> Unit = {},
    onSelectSettingsCategory: (SettingsCategory) -> Unit = {},
    onSetStartupPageMode: (StartupPageMode) -> Unit = {},
    onSetAnimationsEnabled: (Boolean) -> Unit,
    onSetAnimationSpeed: (Float) -> Unit,
    onSetHideStatusBar: (Boolean) -> Unit,
    onSetBatteryBarIndicatorEnabled: (Boolean) -> Unit = {},
    onSetLocalRecentlyAddedLimit: (Int) -> Unit = {},
    onSetStreamingRecentlyAddedLimit: (Int) -> Unit = {},
    onSetLibraryScrollMode: (LibraryScrollMode) -> Unit,
    onSetAutoPlayOnLibrarySelect: (Boolean) -> Unit,
    onSetFirstTapInstaPlay: (Boolean) -> Unit = {},
    onSetPerformanceTelemetryEnabled: (Boolean) -> Unit = {},
    onSetRescanInterval: (Int, RescanIntervalUnit) -> Unit,
    onAddFolder: (LibraryScanDepth) -> Unit,
    onScanLibrary: (LibraryScanDepth) -> Unit,
    onScanAllStorage: (LibraryScanDepth) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onSetSmartTransitions: (Boolean) -> Unit,
    onSetSmartDjVoice: (Boolean) -> Unit,
    onSetMergeListeningStats: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onUpdateArcConfig: (ArcLibraryConfig) -> Unit = {},
    onResetArcConfig: () -> Unit = {},
    onUpdateCardDeckConfig: (CardDeckConfig) -> Unit = {},
    onResetCardDeckConfig: () -> Unit = {},
    onUpdateClusterConfig: (ClusterConfig) -> Unit = {},
    onResetClusterConfig: () -> Unit = {},
    onUpdateDoorFlipConfig: (DoorFlipConfig) -> Unit = {},
    onResetDoorFlipConfig: () -> Unit = {},
    onUpdateWall3DConfig: (Wall3DConfig) -> Unit = {},
    onResetWall3DConfig: () -> Unit = {},
    onUpdateCoverFlowConfig: (CoverFlowConfig) -> Unit = {},
    onResetCoverFlowConfig: () -> Unit = {},
    onSetUiSoundsEnabled: (Boolean) -> Unit = {},
    onSetLibraryUiSoundChannel: (UiSoundOutputChannel) -> Unit = {},
    onSetPlayerUiSoundsEnabled: (Boolean) -> Unit = {},
    onSetPlayerUiSoundChannel: (UiSoundOutputChannel) -> Unit = {},
    onSetUiSoundPreset: (UiSoundPreset) -> Unit = {},
    onSetUiSoundVolume: (Float) -> Unit = {},
    onSetMuteUiSoundsWhilePlaying: (Boolean) -> Unit = {},
    onPickCustomUiSound: () -> Unit = {},
    onSetShowBottomLyricsCaption: (Boolean) -> Unit = {},
    onSetLyricsCanvasBackdrop: (Boolean) -> Unit = {},
    onSetArtworkVideo: (Boolean, Boolean) -> Unit = { _, _ -> },
    onSetArtworkVideoNetworks: (Boolean, Boolean) -> Unit = { _, _ -> },
    onSetPlayAlongsideOtherApps: (Boolean) -> Unit = {},
    onSetStreamQualityWifi: (app.dazzit.player.data.StreamQuality) -> Unit = {},
    onSetStreamQualityCellular: (app.dazzit.player.data.StreamQuality) -> Unit = {},
    onSetOnlineLyricsEnabled: (Boolean) -> Unit = {},
    onSetLyricsProviders: (LyricsProvidersConfig) -> Unit = {},
    onMoveLyricProvider: (String, Int) -> Unit = { _, _ -> },
    onToggleLyricProvider: (String, Boolean) -> Unit = { _, _ -> },
    onAddCustomLyricProvider: (String, String) -> Boolean = { _, _ -> false },
    onRemoveCustomLyricProvider: (String) -> Unit = {},
    onSetLyricsWindowStyle: (LyricsWindowStyle) -> Unit = {},
    onSetLyricsBehavior: (LyricsBehaviorConfig) -> Unit = {},
    onSetLyricsOffsetMs: (Int) -> Unit = {},
    onSetAutoRomanizeLyrics: (Boolean) -> Unit = {},
    onSetSwapRomanizationAsMain: (Boolean) -> Unit = {},
    onSetMiniLyricsStyle: (MiniLyricsStyle) -> Unit = {},
    onSetLyricsAnimationStyle: (LyricsAnimationStyle) -> Unit = {},
    onSetLyricsFontScale: (Float) -> Unit = {},
    onSetLyricsCenterAligned: (Boolean) -> Unit = {},
    onClearLyricsCache: () -> Unit = {},
    onSetOnlineMetadataAndArtEnabled: (Boolean) -> Unit = {},
    onSetLyricsSaveDestination: (LyricsSaveDestination) -> Unit = {},
    onScanMetadataConflicts: () -> Unit = {},
    onApproveMetadataConflict: (String) -> Unit = {},
    onRejectMetadataConflict: (String) -> Unit = {},
    onMassApproveMetadataConflicts: () -> Unit = {},
    onMassRejectMetadataConflicts: () -> Unit = {},
    onScanPotentialDuplicates: () -> Unit = {},
    onApproveDuplicateGroup: (String, String) -> Unit = { _, _ -> },
    onRejectDuplicateGroup: (String) -> Unit = {},
    onMassCleanPotentialDuplicates: () -> Unit = {},
    onMassRejectPotentialDuplicates: () -> Unit = {},
    onStartBatchEnrich: (Boolean, Boolean, Boolean, Boolean) -> Unit = { _, _, _, _ -> },
    onCancelBatchEnrich: () -> Unit = {},
    onShowTransientStatus: (String) -> Unit = {},
    onToggleEq: (Boolean) -> Unit,
    onSetDitherSettings: (DitherSettings) -> Unit = {},
    onSetTuning432: (Tuning432Settings) -> Unit = {},
    onSetTubeAmp: (TubeAmpSettings) -> Unit = {},
    onSetR2rDac: (R2rDacSettings) -> Unit = {},
    onSelectXmbColorTheme: (XmbColorTheme) -> Unit = {},
    onSelectCustomAccent: (Long) -> Unit = {},
    onSetCoverColoursEnabled: (Boolean) -> Unit = {},
    onSelectXmbGradientVariant: (XmbGradientVariant) -> Unit = {},
    onSelectAppUiShell: (AppUiShell) -> Unit = {},
    onSetTierABitPerfectEnabled: (Boolean) -> Unit = {},
    onSetTierBUsbExclusiveEnabled: (Boolean) -> Unit = {},
    onUsbPolicy: (UsbPolicy) -> Unit = {},
    onReleaseUsb: () -> Unit = {},
    onSetDsdOutputMode: (DsdOutputMode) -> Unit = {},
    onOpenEq: () -> Unit,
    onOpenProbe: () -> Unit,
    onOpenStreamReceiver: () -> Unit = {},
    onOpenPlayerUiStudio: () -> Unit = {},
    onOpenEditPlayerLayout: () -> Unit = {},
    onOpenLibraryUiStudio: () -> Unit = {},
    onOpenHigGallery: () -> Unit = {},
    onOpenSpotifyLogin: () -> Unit = {},
    onSetAllowLocalHttpForModules: (Boolean) -> Unit = {},
    onOpenModuleDetails: (String) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onDismissMiniplayer: () -> Unit = {},
    onSeekTo: (Long) -> Unit = {},
    onPreviewAppUpdate: (Boolean) -> Unit = {},
    onSetDeepPerformanceMode: (Boolean) -> Unit = {},
    onSetSurfaceFinish: (app.dazzit.player.data.SurfaceFinish) -> Unit = {},
    onSetWoodSpecies: (app.dazzit.player.data.WoodSpecies) -> Unit = {},
    onSetWoodGrain: (app.dazzit.player.data.WoodGrain) -> Unit = {},
    onSetWoodTint: (app.dazzit.player.data.WoodTint) -> Unit = {},
    onSetLiquidGlassEnabled: (Boolean) -> Unit = {},
    onSetGlassTransparency: (Float) -> Unit = {},
    onSetWaveStrength: (Float) -> Unit = {},
    onSetWavesFollowMusic: (Boolean) -> Unit = {},
    onSetPlayerWaves: (Boolean) -> Unit = {},
    onSetCardTransparency: (Float) -> Unit = {},
    onSetDisplayRefreshRateTarget: (app.dazzit.player.data.DisplayRefreshRateTarget) -> Unit = {},
    onSetSeamlessQualityUpgrade: (Boolean) -> Unit = {},
    onSetDirectSourceStream: (Boolean) -> Unit = {},
    onSetSmartLyricSyncEnabled: (Boolean) -> Unit = {},
    onToggleSmartLyricModel: (String, Boolean) -> Unit = { _, _ -> },
    onDownloadSmartLyricModel: (app.dazzit.player.core.SmartLyricModelInfo) -> Unit = {},
    onImportSmartLyricModel: (app.dazzit.player.core.SmartLyricModelInfo, android.net.Uri) -> Unit = { _, _ -> },
    onDeleteSmartLyricModel: (String) -> Unit = {},
    onSetGithubUpdaterRepoSlug: (String) -> Unit = {},
    onNeverRemindUpdate: (String) -> Unit = {},
    onSnoozeUpdateLater: () -> Unit = {},
    backups: app.dazzit.player.ui.BackupActions? = null,
    onImportThemePackJson: (String) -> Boolean = { false },
    smartLyricStates: Map<String, app.dazzit.player.core.SmartLyricDownloadState> = emptyMap(),
    onSetInterfaceSoundsEnabled: (Boolean) -> Unit = {},
) {
    var editingSlot by remember { mutableStateOf<GestureSlot?>(null) }
    var editingFadeSlot by remember { mutableStateOf<FadeTimerSlot?>(null) }
    var editingRescanInterval by remember { mutableStateOf(false) }
    var editingRecentLimitKind by remember { mutableStateOf<RecentLimitKind?>(null) }
    var showIndexingScanSheet by remember { mutableStateOf(false) }
    var showConflictsSheet by remember { mutableStateOf(false) }
    var showDuplicatesSheet by remember { mutableStateOf(false) }
    var showBatchEnrichSheet by remember { mutableStateOf(false) }
    var showDixxitSheet by remember { mutableStateOf(false) }
    var showLicencesSheet by remember { mutableStateOf(false) }
    val editTags = LocalPlayerExtraActions.current.onEditTags
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var choosingStartPlace by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    var selectedResult by remember { mutableStateOf<IndexedSetting?>(null) }
    var searchRow by remember { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val activeCategory = uiState.settings.lastSettingsCategory
    var expandedSubmenuId by rememberSaveable(activeCategory) { mutableStateOf<String?>(null) }
    val selectedTab = activeCategory.ordinal
    val settings = uiState.settings
    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current
    val density = LocalDensity.current
    // Subscribe once. Only the open backup sheet reads the status.
    val backupProgress = remember(backups) {
        backups?.status ?: kotlinx.coroutines.flow.MutableStateFlow(app.dazzit.player.ui.BackupStatus())
    }
    val backupStatus by backupProgress.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboardManager.current
    val collapseState = rememberScrollChromeCollapseState()
    androidx.compose.runtime.LaunchedEffect(uiState.settings.miniplayerManualToggleEnabled) {
        collapseState.setManualMode(uiState.settings.miniplayerManualToggleEnabled)
    }
    val isShort = adaptive.isShortWindow
    // AnimatedContent can briefly keep two lists alive. Only the selected page owns the title.
    val titleLists = remember {
        androidx.compose.runtime.mutableStateMapOf<SettingsCategory, androidx.compose.foundation.lazy.LazyListState>()
    }
    val dockScrolling = remember(activeCategory) {
        derivedStateOf { titleLists[activeCategory]?.isScrollInProgress == true }
    }
    val fixedTitle by remember(activeCategory, isShort, density) {
        derivedStateOf {
            val list = titleLists[activeCategory]
            val layout = list?.layoutInfo
            val first = layout?.visibleItemsInfo?.firstOrNull()
            val headerLine = with(density) { -(if (isShort) 4.dp else 12.dp).roundToPx() }
            settingsTitle(
                category = activeCategory,
                searching = searchQuery.isNotBlank(),
                shortWindow = isShort,
                scrolled = list?.canScrollBackward == true,
                firstIndex = first?.index,
                firstBottom = if (first == null) 0 else first.offset + first.size,
                viewportStart = headerLine,
            )
        }
    }
    val showSettingsMiniplayer = app.dazzit.player.ui.theme.shouldShowSettingsMiniplayer(adaptive.usableHeight)
    val isCompactVertical = adaptive.isCompactVertical
    val imeVisible = rememberIsImeVisible()
    val hideBottomChromeForKeyboard = searchExpanded && imeVisible
    val appUiShell = app.dazzit.player.ui.components.LocalAppUiShell.current
    val canMorphMiniplayer = uiState.isMiniplayerVisible &&
        showSettingsMiniplayer &&
        !adaptive.useNavigationRail &&
        !hideBottomChromeForKeyboard &&
        appUiShell.supportsCollapsedNavMiniplayer
    val collapseFraction = animateFloatAsState(
        targetValue = if (collapseState.isCollapsed && canMorphMiniplayer) 1f else 0f,
        animationSpec = app.dazzit.player.ui.hig.higSmoothSpring(),
        label = "settingsCollapseFraction",
    )
    val shareMiniplayer by remember(collapseFraction) {
        derivedStateOf { collapseFraction.value < 0.5f }
    }

    if (searchExpanded) {
        BackHandler {
            searchExpanded = false
            searchQuery = ""
        }
    }

    LaunchedEffect(activeCategory) {
        if (activeCategory == SettingsCategory.ADVANCED) {
            PerformanceTelemetry.refreshMemoryAndEmit()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
    ) {
        if (adaptive.useNavigationRail) {
            StitchPrimaryNavRail(
                activeTab = PrimaryNavTab.SETTINGS,
                onSelectTab = onNavigateTab,
                onOpenNowPlaying = onOpenNowPlaying,
            )
        }

        val measuredDockHeight = remember(adaptive.isLandscape) { mutableIntStateOf(0) }
        val shadowSurfaceHeightPx by rememberDockPageHeight(measuredDockHeight, collapseFraction)
        val dockBackdrop = rememberDockBackdrop()
        val dockInset = with(density) { shadowSurfaceHeightPx.toDp() }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.Transparent),
        ) {
            var headerHeightDp by remember(isShort) {
                mutableStateOf(if (isShort) 48.dp else 64.dp)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = if (adaptive.isLandscape) subpageRailInset else 0.dp)
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.Center),
            ) {
                val normalizedQuery = searchQuery.trim().lowercase(Locale.US)
                val settingsGutter = adaptive.horizontalPadding + if (adaptive.isTinyScreen || isShort) 6.dp else 14.dp
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (dockBackdrop != null) Modifier.higBlurSource(dockBackdrop) else Modifier),
                ) {
                if (normalizedQuery.isNotBlank()) {
                    val showYoutubeLikes = !uiState.localOnly && playerModel().musicLogin.isSignedIn
                    val rankedResults = remember(normalizedQuery, uiState.localOnly, showYoutubeLikes) {
                        SettingsSearchEngine.search(normalizedQuery).filterNot {
                            (!showYoutubeLikes && it.item.id == "youtube_likes") ||
                                (uiState.localOnly && it.item.id in setOf("streaming_account", "music_servers", "source_status", "youtube_addon", "repair_tracks"))
                        }
                    }
                    val searchList = rememberLazyListState()
                    LazyColumn(
                        state = searchList,
                        modifier = Modifier
                            .fillMaxSize()
                            .dapScroll(searchList, dockInset)
                            .nestedScroll(collapseState.nestedScrollConnection)
                            .observeVerticalScrollForChrome(collapseState)
                            .testTag("settings_search_results"),
                        contentPadding = PaddingValues(start = settingsGutter, end = settingsGutter, top = headerHeightDp + if (isShort) 4.dp else 16.dp, bottom = 16.dp + dockInset),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (rankedResults.isEmpty()) {
                            item(key = "srch_empty") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 36.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "No matching settings",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(onClick = { searchQuery = "" }) {
                                        Text("Clear search")
                                    }
                                }
                            }
                        } else {
                            item(key = "srch_count") {
                                Text(
                                    text = if (rankedResults.size == 1) "1 result" else "${rankedResults.size} results",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            items(rankedResults.size, key = { idx -> "srch_${rankedResults[idx].item.id}" }) { idx ->
                                val entry = rankedResults[idx].item
                                SettingsNavRow(
                                    icon = when (entry.action) {
                                        SettingsSearchAction.OPEN_MIXXIT -> Icons.Outlined.GraphicEq
                                        SettingsSearchAction.OPEN_PLAYER_UI_STUDIO -> Icons.Outlined.Tune
                                        SettingsSearchAction.OPEN_USB_PROBE -> Icons.Outlined.Usb
                                        SettingsSearchAction.OPEN_ADD_AND_SCAN -> Icons.Outlined.ManageSearch
                                        SettingsSearchAction.OPEN_LICENCES -> Icons.Outlined.MenuBook
                                        SettingsSearchAction.OPEN_CATEGORY -> Icons.Outlined.Search
                                    },
                                    title = entry.title,
                                    value = entry.category.label,
                                    onClick = {
                                        focusManager.clearFocus()
                                        searchExpanded = false
                                        searchQuery = ""
                                        searchRow = null
                                        when (entry.action) {
                                            SettingsSearchAction.OPEN_MIXXIT -> showDixxitSheet = true
                                            SettingsSearchAction.OPEN_PLAYER_UI_STUDIO -> onOpenPlayerUiStudio()
                                            SettingsSearchAction.OPEN_USB_PROBE -> onOpenProbe()
                                            SettingsSearchAction.OPEN_ADD_AND_SCAN -> showIndexingScanSheet = true
                                            SettingsSearchAction.OPEN_LICENCES -> showLicencesSheet = true
                                            SettingsSearchAction.OPEN_CATEGORY -> {
                                                when (entry.id) {
                                                    "seekbar_style" -> { onOpenPlayerUiStudio(); onSearchScreenOpened(entry.id) }
                                                    "library_view", "flow_style" -> { onOpenLibraryUiStudio(); onSearchScreenOpened(entry.id) }
                                                    "peq", "geq", "dazzu", "easyeq", "tone" -> { onOpenEq(); onSearchScreenOpened(entry.id) }
                                                    else -> {
                                                        selectedResult = entry
                                                        onSelectSettingsCategory(entry.category)
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    tag = "settings_search_${entry.id}",
                                )
                            }
                        }
                    }
                } else {
                AnimatedContent(
                    targetState = activeCategory,
                    modifier = Modifier
                        .fillMaxSize()
                        .observeVerticalScrollForChrome(collapseState),
                    transitionSpec = {
                        if (!motion.enabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            val forward = targetState.ordinal >= initialState.ordinal
                            (slideInHorizontally(motion.tweenSpec(280)) {
                                (it * 0.16f * if (forward) 1 else -1).roundToInt()
                            } + motion.tabEnter()) togetherWith
                                (slideOutHorizontally(motion.tweenSpec(210)) {
                                    (it * 0.12f * if (forward) -1 else 1).roundToInt()
                                } + motion.tabExit())
                        }
                    },
                    label = "settingsCategoryTransition",
                ) { category ->
                    fun handleSubmenuTap(id: String) {
                        searchRow = null
                        expandedSubmenuId = if (expandedSubmenuId == id) null else id
                    }

                    // See HomeScreen: a measured container can stop following state on the first page.
                    val paneDensity = androidx.compose.ui.platform.LocalDensity.current
                    val windowHeight = app.dazzit.player.ui.theme.LocalDazzitAdaptive.current.heightDp
                    var paneHeight by remember(windowHeight) { mutableStateOf(windowHeight) }
                    var paneTopDp by remember { mutableStateOf(0.dp) }
                    Box(
                        Modifier.fillMaxSize()
                            .onSizeChanged { paneHeight = with(paneDensity) { it.height.toDp() } }
                            .onGloballyPositioned { coords ->
                                paneTopDp = with(paneDensity) { coords.positionInWindow().y.toDp() }
                            },
                    ) {
                        val categoryListState = rememberLazyListState()
                        androidx.compose.runtime.DisposableEffect(category, categoryListState) {
                            titleLists[category] = categoryListState
                            onDispose {
                                if (titleLists[category] === categoryListState) titleLists.remove(category)
                            }
                        }
                        val result = selectedResult?.takeIf { it.category == category && category == activeCategory }
                        LaunchedEffect(result, categoryListState) {
                            val destination = settingsDestination(result?.id ?: return@LaunchedEffect) ?: return@LaunchedEffect
                            categoryListState.scrollToItem(destination.group + if (isShort) 0 else 1)
                            searchRow = if (result.id == "dac_app_volume" && (!settings.tierBUsbExclusiveEnabled || uiState.usbDacName == null))
                                "settings_tier_b_toggle" else destination.row
                            expandedSubmenuId = destination.sheet
                            selectedResult = null
                        }
                        LaunchedEffect(searchRow) {
                            if (searchRow != null) {
                                kotlinx.coroutines.delay(4500)
                                searchRow = null
                            }
                        }
                        val listTopPadding = if (isShort) 4.dp else 12.dp
                        val listItemSpacing = if (isShort) 10.dp else 14.dp
                        val oneUiHeaderHeight = settingsCategoryHeaderHeight(
                            windowHeight = windowHeight,
                            paneHeight = paneHeight,
                            paneTop = paneTopDp,
                            headerChromeHeight = headerHeightDp,
                            listTopPadding = listTopPadding,
                            listItemSpacing = listItemSpacing,
                            isLandscape = adaptive.isLandscape,
                            isTinyScreen = adaptive.isTinyScreen,
                        )
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalSearchRow provides searchRow,
                            app.dazzit.player.ui.hig.LocalListSectionInset provides 0.dp,
                        ) {
                        LazyColumn(
                            state = categoryListState,
                            modifier = Modifier
                                .dapScroll(categoryListState, dockInset)
                                .bounceRejectOverscroll(
                                    categoryListState,
                                    enabled = category == SettingsCategory.LIBRARY_UI || category == SettingsCategory.WIDGETS_UI,
                                )
                                .fillMaxSize()
                                .nestedScroll(collapseState.nestedScrollConnection)
                                .testTag("settings_category_list_${category.name.lowercase()}"),
                            contentPadding = PaddingValues(
                                // One width for everything, with room at both edges to scroll without touching a row.
                                start = settingsGutter,
                                end = settingsGutter,
                                top = headerHeightDp + listTopPadding,
                                bottom = dockInset + if (isShort) 16.dp else if (paneHeight - dockInset < 520.dp) 96.dp else 44.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(listItemSpacing),
                        ) {
                            if (!isShort) {
                                item(key = "oneui_half_header_${category.name}") {
                                    OneUiSettingsCategoryHeader(
                                        category = category,
                                        height = oneUiHeaderHeight,
                                    )
                                }
                            }
                            when (category) {
                                SettingsCategory.PLAYER_UI -> {
                                    item(key = "g_player") {
                                        SettingsGroup(null) {
                                            SettingsNavRow(
                                                icon = Icons.Outlined.Tune,
                                                title = "Player UI Studio",
                                                value = settings.playerUiStyle.title,
                                                onClick = onOpenPlayerUiStudio,
                                                tag = "settings_open_player_ui_studio",
                                            )
                                            if (settings.playerUiStyle != PlayerUiStyle.DAZU_OSU && settings.playerUiStyle != PlayerUiStyle.DAZHU_GD) {
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.DashboardCustomize,
                                                    title = "Edit Player Layout",
                                                    value = "Drag, Pinch & Snap",
                                                    onClick = onOpenEditPlayerLayout,
                                                    tag = "settings_open_edit_player_layout",
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Player display",
                                                valueBadge = if (settings.showRemainingTime) "Remaining time" else "Total time",
                                                icon = Icons.Outlined.Fullscreen,
                                                expanded = expandedSubmenuId == "player_display",
                                                tag = "settings_group_player_display",
                                                onClick = { handleSubmenuTap("player_display") },
                                            ) {
                                                SettingsGroup("Player details") {
                                                    PlayerBadgeSettings()
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Fullscreen,
                                                        title = "Hide Status Bar",
                                                        checked = settings.hideStatusBar,
                                                        tag = "settings_hide_status_bar_toggle",
                                                        onToggle = onSetHideStatusBar,
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.BatteryStd,
                                                        title = "Battery Indicator",
                                                        checked = settings.batteryBarIndicatorEnabled,
                                                        tag = "settings_battery_bar_toggle",
                                                        onToggle = onSetBatteryBarIndicatorEnabled,
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Schedule,
                                                        title = "Remaining Time",
                                                        checked = settings.showRemainingTime,
                                                        tag = "settings_remaining_time_toggle",
                                                        onToggle = onSetShowRemainingTime,
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Info,
                                                        title = "Playback Notes",
                                                        checked = settings.showPlaybackNotes,
                                                        tag = "settings_playback_notes_toggle",
                                                        onToggle = onSetShowPlaybackNotes,
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Verified,
                                                        title = "Audio Codec Logo",
                                                        checked = settings.showAudioCodecBadge,
                                                        tag = "settings_audio_codec_badge_toggle",
                                                        onToggle = onSetShowAudioCodecBadge,
                                                    )
                                                    PlayerNavTargetRow(
                                                        selected = settings.playerNavButtonTarget,
                                                        onSelect = onSetPlayerNavButtonTarget,
                                                    )
                                                }
                                                app.dazzit.player.ui.components.DisplayArtworkAndVolumeTogglesCard {
                                                    ArtworkVideoSettings(settings, onSetArtworkVideo, onSetArtworkVideoNetworks)
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Waves,
                                                        title = "Background Waves",
                                                        checked = settings.showArtworkWaveOverlay,
                                                        tag = "settings_wave_overlay_toggle",
                                                        onToggle = onSetShowArtworkWaveOverlay,
                                                    )
                                                    if (settings.showArtworkWaveOverlay) {
                                                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                                            app.dazzit.player.ui.components.WaveStrengthRow(settings.waveStrength, onSetWaveStrength)
                                                        }
                                                        SettingsSwitchRow(
                                                            icon = Icons.Outlined.MusicNote,
                                                            title = "Move with Music",
                                                            checked = settings.wavesFollowMusic,
                                                            tag = "settings_waves_music_toggle",
                                                            onToggle = onSetWavesFollowMusic,
                                                        )
                                                        SettingsSwitchRow(
                                                            icon = Icons.Outlined.Waves,
                                                            title = "Waves in Player",
                                                            checked = settings.defaultPlayerConfig.showArtworkWaveOverlay,
                                                            tag = "settings_player_waves_toggle",
                                                            onToggle = onSetPlayerWaves,
                                                        )
                                                    }
                                                }
                                                app.dazzit.player.ui.components.CustomPlayerBarsSettingsCard()
                                            }
                                            SettingsSubmenuGroupCard(
                                                groupRows = true,
                                                title = "Miniplayer Open Transition",
                                                valueBadge = settings.miniplayerTransitionStyle.title,
                                                icon = Icons.Outlined.AutoAwesome,
                                                expanded = expandedSubmenuId == "miniplayer_transition",
                                                tag = "settings_group_miniplayer_transition",
                                                onClick = { handleSubmenuTap("miniplayer_transition") },
                                            ) {
                                                MiniplayerTransitionStyle.entries.forEach { trStyle ->
                                                    SelectableOptionCard(
                                                        icon = if (trStyle == MiniplayerTransitionStyle.PAINT_DROPLET) {
                                                            Icons.Outlined.AutoAwesome
                                                        } else {
                                                            Icons.Outlined.Tune
                                                        },
                                                        title = trStyle.title,
                                                        badge = if (trStyle == MiniplayerTransitionStyle.PAINT_DROPLET) "~750ms" else "Behind",
                                                        selected = settings.miniplayerTransitionStyle == trStyle,
                                                        tag = "settings_transition_${trStyle.name.lowercase()}",
                                                        onClick = { onSelectMiniplayerTransitionStyle(trStyle) },
                                                    )
                                                }
                                                val manualToggleVm = playerModel()
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.Swipe,
                                                    title = "Manual Miniplayer Button",
                                                    checked = settings.miniplayerManualToggleEnabled,
                                                    tag = "settings_miniplayer_manual_toggle",
                                                    onToggle = { manualToggleVm.setMiniplayerManualToggleEnabled(it) },
                                                )
                                            }
                                        }
                                    }
                                    item(key = "g_controls") {
                                        SettingsGroup("Controls") {
                                            SettingsSubmenuGroupCard(
                                                groupRows = true,
                                                title = "Transport Gestures",
                                                valueBadge = "4 slots",
                                                icon = Icons.Outlined.Swipe,
                                                expanded = expandedSubmenuId == "gestures",
                                                tag = "settings_group_gestures",
                                                onClick = { handleSubmenuTap("gestures") },
                                            ) {
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ArrowUpward,
                                                    title = "Play button, swipe up",
                                                    value = settings.playSwipeUpAction.title,
                                                    onClick = { editingSlot = GestureSlot.PLAY_UP },
                                                    tag = "settings_play_swipe_up",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ArrowDownward,
                                                    title = "Play button, swipe down",
                                                    value = settings.playSwipeDownAction.title,
                                                    onClick = { editingSlot = GestureSlot.PLAY_DOWN },
                                                    tag = "settings_play_swipe_down",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                                    title = "Mode button, swipe left",
                                                    value = settings.modeSwipeLeftAction.title,
                                                    onClick = { editingSlot = GestureSlot.MODE_LEFT },
                                                    tag = "settings_mode_swipe_left",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                                    title = "Mode button, swipe right",
                                                    value = settings.modeSwipeRightAction.title,
                                                    onClick = { editingSlot = GestureSlot.MODE_RIGHT },
                                                    tag = "settings_mode_swipe_right",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ArrowUpward,
                                                    title = "Queue button, swipe up",
                                                    value = settings.queueSwipeUpAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_UP },
                                                    tag = "settings_queue_swipe_up",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ArrowDownward,
                                                    title = "Queue button, swipe down",
                                                    value = settings.queueSwipeDownAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_DOWN },
                                                    tag = "settings_queue_swipe_down",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                                    title = "Queue button, swipe left",
                                                    value = settings.queueSwipeLeftAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_LEFT },
                                                    tag = "settings_queue_swipe_left",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                                    title = "Queue button, swipe right",
                                                    value = settings.queueSwipeRightAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_RIGHT },
                                                    tag = "settings_queue_swipe_right",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.TouchApp,
                                                    title = "Shuffle button, tap",
                                                    value = settings.shuffleTapAction.title,
                                                    onClick = { editingSlot = GestureSlot.SHUFFLE_TAP },
                                                    tag = "settings_shuffle_tap",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.TouchApp,
                                                    title = "Queue button, tap",
                                                    value = settings.queueTapAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_TAP },
                                                    tag = "settings_queue_tap",
                                                )
                                            }
                                            val sizeVm = playerModel()
                                            UiSizeSettingsRow(
                                                selected = settings.uiSizeMode,
                                                onSelect = sizeVm::setUiSizeMode,
                                            )
                                            DapSettingsRow()
                                            SettingsSubmenuGroupCard(
                                                groupRows = true,
                                                title = "Auto-Fade",
                                                valueBadge = formatFadeSeconds(settings.controlsFadeSeconds),
                                                icon = Icons.Outlined.Timer,
                                                expanded = expandedSubmenuId == "autofade",
                                                tag = "settings_group_autofade",
                                                onClick = { handleSubmenuTap("autofade") },
                                            ) {
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.Timer,
                                                    title = "Controls",
                                                    value = formatFadeSeconds(settings.controlsFadeSeconds),
                                                    onClick = { editingFadeSlot = FadeTimerSlot.CONTROLS },
                                                    tag = "settings_controls_fade",
                                                )
                                                FlowRow(
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    FadeTargetChip(
                                                        label = "Top Buttons",
                                                        checked = settings.fadeTopButtons,
                                                        tag = "settings_fade_top_buttons",
                                                        onToggle = { onSetFadeTopButtons(!settings.fadeTopButtons) },
                                                    )
                                                    FadeTargetChip(
                                                        label = "Action Dock",
                                                        checked = settings.fadeActionDock,
                                                        tag = "settings_fade_action_dock",
                                                        onToggle = { onSetFadeActionDock(!settings.fadeActionDock) },
                                                    )
                                                    FadeTargetChip(
                                                        label = "Seekbar",
                                                        checked = settings.fadeSeekbar,
                                                        tag = "settings_fade_seekbar",
                                                        onToggle = { onSetFadeSeekbar(!settings.fadeSeekbar) },
                                                    )
                                                    FadeTargetChip(
                                                        label = "Bottom Buttons",
                                                        checked = settings.fadeBottomButtons,
                                                        tag = "settings_fade_bottom_buttons",
                                                        onToggle = { onSetFadeBottomButtons(!settings.fadeBottomButtons) },
                                                    )
                                                }
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.Subtitles,
                                                    title = "Track Text",
                                                    value = formatFadeSeconds(settings.textFadeSeconds),
                                                    onClick = { editingFadeSlot = FadeTimerSlot.TEXT },
                                                    tag = "settings_text_fade",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.VisibilityOff,
                                                    title = "Status HUD",
                                                    value = formatFadeSeconds(settings.hudFadeSeconds),
                                                    onClick = { editingFadeSlot = FadeTimerSlot.HUD },
                                                    tag = "settings_hud_fade",
                                                )
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.BlurOn,
                                                    title = "Ghost Fade",
                                                    checked = settings.fadeGhostOpacity,
                                                    tag = "settings_ghost_fade_toggle",
                                                    onToggle = onSetFadeGhostOpacity,
                                                )
                                                val hintTools = LocalAudioTools.current
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.TouchApp,
                                                    title = "Hint Highlights",
                                                    checked = settings.hintHighlights,
                                                    tag = "settings_hint_highlights_toggle",
                                                    onToggle = { hintTools?.setHintHighlights(it) },
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                groupRows = true,
                                                title = "Player UI Sounds",
                                                valueBadge = if (settings.playerUiSoundsEnabled) settings.playerUiSoundChannel.badge else "Off",
                                                icon = Icons.Outlined.VolumeUp,
                                                expanded = expandedSubmenuId == "player_ui_sounds",
                                                tag = "settings_group_player_ui_sounds",
                                                onClick = { handleSubmenuTap("player_ui_sounds") },
                                            ) {
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.VolumeUp,
                                                    title = "Player UI Sounds",
                                                    checked = settings.playerUiSoundsEnabled,
                                                    tag = "settings_player_ui_sounds_toggle",
                                                    onToggle = onSetPlayerUiSoundsEnabled,
                                                )
                                                UiSoundOutputChannelRow(
                                                    title = "Player Sound Output",
                                                    selected = settings.playerUiSoundChannel,
                                                    tagPrefix = "settings_player_ui_sound_channel",
                                                    onSelect = onSetPlayerUiSoundChannel,
                                                )
                                                UiSoundVolumeSliderCard(
                                                    enabled = settings.playerUiSoundsEnabled,
                                                    volume = settings.uiSoundVolume,
                                                    onVolumeChange = onSetUiSoundVolume,
                                                )
                                            }
                                            SettingsSwitchRow(
                                                icon = Icons.Outlined.VolumeUp,
                                                title = "Other UI Sounds",
                                                checked = settings.interfaceSoundsEnabled,
                                                tag = "settings_interface_sounds_toggle",
                                                onToggle = onSetInterfaceSoundsEnabled,
                                            )
                                        }
                                    }
                                    item(key = "g_lyrics") {
                                        SettingsGroup("Lyrics") {
                                                            SettingsSubmenuGroupCard(
                                                                title = "Lyrics & Romanization",
                                                                valueBadge = "${settings.lyricsWindowStyle.title}, ${if (settings.translateLyrics) settings.lyricLanguage.uppercase() else if (settings.autoRomanizeLyrics) "Rom" else "Plain"}",
                                                                icon = Icons.Outlined.Translate,
                                                                expanded = expandedSubmenuId == "lyrics",
                                                                tag = "settings_group_lyrics",
                                                                onClick = { handleSubmenuTap("lyrics") },
                                                            ) {
                                                                LyricsCustomizationSection(
                                                                    settings = settings,
                                                                    tagPrefix = "settings_",
                                                                    onSetAutoRomanizeLyrics = onSetAutoRomanizeLyrics,
                                                                    onSetSwapRomanizationAsMain = onSetSwapRomanizationAsMain,
                                                                    onSetMiniLyricsStyle = onSetMiniLyricsStyle,
                                                                    onSetLyricsAnimationStyle = onSetLyricsAnimationStyle,
                                                                    onSetShowBottomLyricsCaption = onSetShowBottomLyricsCaption,
                                                                    onSetLyricsCanvasBackdrop = onSetLyricsCanvasBackdrop,
                                                                    onSetOnlineLyricsEnabled = onSetOnlineLyricsEnabled,
                                                                    onMoveLyricProvider = onMoveLyricProvider,
                                                                    onToggleLyricProvider = onToggleLyricProvider,
                                                                    onAddCustomLyricProvider = onAddCustomLyricProvider,
                                                                    onRemoveCustomLyricProvider = onRemoveCustomLyricProvider,
                                                                    onSetLyricsWindowStyle = onSetLyricsWindowStyle,
                                                                    onSetLyricsBehavior = onSetLyricsBehavior,
                                                                    onSetLyricsOffsetMs = onSetLyricsOffsetMs,
                                                                    onSetLyricsCenterAligned = onSetLyricsCenterAligned,
                                                                    onSetLyricsFontScale = onSetLyricsFontScale,
                                                                    onSetLyricsSaveDestination = onSetLyricsSaveDestination,
                                                                    onClearLyricsCache = onClearLyricsCache,
                                                                )
                                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Smart lyric sync",
                                                valueBadge = if (settings.smartLyricSyncEnabled) "On" else "Off",
                                                icon = Icons.Outlined.AutoAwesome,
                                                expanded = expandedSubmenuId == "smart_lyric_sync",
                                                tag = "settings_group_smart_lyric_sync",
                                                onClick = { handleSubmenuTap("smart_lyric_sync") },
                                            ) {
                                                app.dazzit.player.ui.components.SmartLyricSyncSettingsCard(
                                                    enabled = settings.smartLyricSyncEnabled,
                                                    selectedModelIds = settings.smartLyricEnabledModels,
                                                    downloadStates = smartLyricStates,
                                                    onToggleEnabled = onSetSmartLyricSyncEnabled,
                                                    onToggleModel = { info, checked -> onToggleSmartLyricModel(info.modelId, checked) },
                                                    onDownloadModel = onDownloadSmartLyricModel,
                                                    onImportLocalModel = onImportSmartLyricModel,
                                                    onDeleteModel = { info -> onDeleteSmartLyricModel(info.modelId) },
                                                )
                                            }
                                        }
                                    }
                                    item(key = "g_behavior") {
                                        SettingsGroup("Behavior") {
                                            SettingsSubmenuGroupCard(
                                                groupRows = true,
                                                title = "Start page",
                                                valueBadge = settings.startPlace?.title?.takeIf { settings.startupPageMode == StartupPageMode.LIBRARY_PLACE } ?: settings.startupPageMode.title,
                                                icon = Icons.Outlined.Apps,
                                                expanded = expandedSubmenuId == "start_page",
                                                tag = "settings_group_start_page",
                                                onClick = { handleSubmenuTap("start_page") },
                                            ) {
                                                StartupPageRow(
                                                    selected = settings.startupPageMode,
                                                    onSelect = { mode ->
                                                        if (mode == StartupPageMode.LIBRARY_PLACE) choosingStartPlace = true
                                                        else onSetStartupPageMode(mode)
                                                    },
                                                    place = settings.startPlace?.title,
                                                )
                                                if (choosingStartPlace) StartPlaceSheet(uiState, playerModel()::setStartPlace) {
                                                    choosingStartPlace = false
                                                }
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Auto pause and resume",
                                                valueBadge = "Volume, Bluetooth, USB, wired",
                                                icon = Icons.Outlined.PlayCircleOutline,
                                                expanded = expandedSubmenuId == "auto_pause",
                                                tag = "settings_group_auto_pause",
                                                onClick = { handleSubmenuTap("auto_pause") },
                                            ) {
                                                PlaybackAutoRulesCard()
                                            }
                                            SettingsSubmenuGroupCard(
                                                groupRows = true,
                                                title = "Keep screen on",
                                                valueBadge = run {
                                                    val ctx = androidx.compose.ui.platform.LocalContext.current
                                                    val rules = app.dazzit.player.core.KeepScreenOnPrefs.load(ctx)
                                                    if (rules.preventSleepInPlayer || rules.preventSleepInPlayerFullscreen || rules.preventSleepInLyricsFullscreen) "On" else "Off"
                                                },
                                                icon = Icons.Outlined.LightMode,
                                                expanded = expandedSubmenuId == "keep_screen_on",
                                                tag = "settings_group_keep_screen_on",
                                                onClick = { handleSubmenuTap("keep_screen_on") },
                                            ) {
                                                val ksoCtx = androidx.compose.ui.platform.LocalContext.current
                                                var ksoRules by remember(ksoCtx) {
                                                    mutableStateOf(app.dazzit.player.core.KeepScreenOnPrefs.load(ksoCtx))
                                                }
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.LightMode,
                                                    title = "In the player",
                                                    checked = ksoRules.preventSleepInPlayer,
                                                    tag = "settings_keep_on_player",
                                                    onToggle = { on ->
                                                        val next = ksoRules.copy(preventSleepInPlayer = on)
                                                        ksoRules = next
                                                        app.dazzit.player.core.KeepScreenOnPrefs.save(ksoCtx, next)
                                                    },
                                                )
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.LightMode,
                                                    title = "In the full-screen player",
                                                    checked = ksoRules.preventSleepInPlayerFullscreen,
                                                    tag = "settings_keep_on_player_fs",
                                                    onToggle = { on ->
                                                        val next = ksoRules.copy(preventSleepInPlayerFullscreen = on)
                                                        ksoRules = next
                                                        app.dazzit.player.core.KeepScreenOnPrefs.save(ksoCtx, next)
                                                    },
                                                )
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.LightMode,
                                                    title = "In full-screen lyrics",
                                                    checked = ksoRules.preventSleepInLyricsFullscreen,
                                                    tag = "settings_keep_on_lyrics_fs",
                                                    onToggle = { on ->
                                                        val next = ksoRules.copy(preventSleepInLyricsFullscreen = on)
                                                        ksoRules = next
                                                        app.dazzit.player.core.KeepScreenOnPrefs.save(ksoCtx, next)
                                                    },
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                groupRows = true,
                                                title = "Motion",
                                                valueBadge = formatAnimationSpeed(settings.animationsEnabled, settings.animationSpeed),
                                                icon = Icons.Outlined.SlowMotionVideo,
                                                expanded = expandedSubmenuId == "motion",
                                                tag = "settings_group_motion",
                                                onClick = { handleSubmenuTap("motion") },
                                            ) {
                                                PerformanceSwitch()
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.SlowMotionVideo,
                                                    title = "Animations",
                                                    checked = settings.animationsEnabled,
                                                    tag = "settings_animations_toggle",
                                                    onToggle = onSetAnimationsEnabled,
                                                )
                                                AnimationSpeedSliderCard(
                                                    enabled = settings.animationsEnabled,
                                                    speed = settings.animationSpeed,
                                                    onSpeedChange = onSetAnimationSpeed,
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Scrolling and Smart DJ",
                                                valueBadge = settings.libraryScrollMode.title,
                                                icon = Icons.Outlined.ShowChart,
                                                expanded = expandedSubmenuId == "behavior",
                                                tag = "settings_group_behavior",
                                                onClick = { handleSubmenuTap("behavior") },
                                            ) {
                                                SettingsGroup("Scroll Physics") {
                                                    LibraryScrollMode.entries.forEach { scrollMode ->
                                                        val icon = when (scrollMode) {
                                                            LibraryScrollMode.EXPONENTIAL -> Icons.Outlined.ShowChart
                                                            LibraryScrollMode.FIXED -> Icons.Outlined.Swipe
                                                            LibraryScrollMode.ONE_STEP -> Icons.Outlined.Apps
                                                            LibraryScrollMode.LINEAR -> Icons.Outlined.LinearScale
                                                        }
                                                        SelectableOptionCard(
                                                            icon = icon,
                                                            title = scrollMode.title,
                                                            badge = null,
                                                            selected = settings.libraryScrollMode == scrollMode,
                                                            tag = "settings_scroll_mode_${scrollMode.name.lowercase()}",
                                                            onClick = { onSetLibraryScrollMode(scrollMode) },
                                                        )
                                                    }
                                                }
                                                SettingsGroup("Playback") {
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.PlayCircleOutline,
                                                        title = "Auto-Play Select",
                                                        checked = settings.autoPlayOnLibrarySelect,
                                                        tag = "settings_auto_play_library_toggle",
                                                        onToggle = onSetAutoPlayOnLibrarySelect,
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.TouchApp,
                                                        title = "First-Tap Play",
                                                        checked = settings.firstTapInstaPlay,
                                                        tag = "settings_first_tap_insta_play_toggle",
                                                        onToggle = onSetFirstTapInstaPlay,
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.AutoAwesome,
                                                        title = "Smart Transitions",
                                                        checked = settings.smartTransitions,
                                                        tag = "settings_smart_transitions_toggle",
                                                        onToggle = onSetSmartTransitions,
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.RecordVoiceOver,
                                                        title = "Smart DJ Voice",
                                                        checked = settings.smartDjVoice,
                                                        tag = "settings_smart_dj_voice_toggle",
                                                        onToggle = onSetSmartDjVoice,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    item(key = "grp_extra_features") {
                                        ExtraFeatureSettings(vm = playerModel())
                                    }
                                }
                                SettingsCategory.STREAMING -> {
                                    settingsStreamingSection(
                                        uiState = uiState,
                                        settings = settings,
                                        expandedSubmenuId = expandedSubmenuId,
                                        onToggleSubmenu = { handleSubmenuTap(it) },
                                        onSetStreamQualityWifi = onSetStreamQualityWifi,
                                        onSetStreamQualityCellular = onSetStreamQualityCellular,
                                        onSetMergeListeningStats = onSetMergeListeningStats,
                                        onEditRecentLimit = { editingRecentLimitKind = it },
                                        onOpenSpotifyLogin = onOpenSpotifyLogin,
                                        onOpenModuleDetails = onOpenModuleDetails,
                                    )
                                }
                                SettingsCategory.AUDIO_DAC -> {
                                    settingsAudioDacSection(
                                        uiState = uiState,
                                        settings = settings,
                                        expandedSubmenuId = expandedSubmenuId,
                                        onToggleSubmenu = { handleSubmenuTap(it) },
                                        onOpenProbe = onOpenProbe,
                                        onOpenStreamReceiver = onOpenStreamReceiver,
                                        onOpenDixxitSheet = { showDixxitSheet = true },
                                        onSetPlayAlongsideOtherApps = onSetPlayAlongsideOtherApps,
                                        onSetSeamlessQualityUpgrade = onSetSeamlessQualityUpgrade,
                                        onSetDirectSourceStream = onSetDirectSourceStream,
                                        onSetTierABitPerfectEnabled = onSetTierABitPerfectEnabled,
                                        onSetTierBUsbExclusiveEnabled = onSetTierBUsbExclusiveEnabled,
                                        onUsbPolicy = onUsbPolicy,
                                        onReleaseUsb = onReleaseUsb,
                                        onSetDsdOutputMode = onSetDsdOutputMode,
                                    )
                                }
                                SettingsCategory.LIBRARY_UI -> {
                                    settingsLibraryUiSection(
                                        onScanMetadataConflicts = onScanMetadataConflicts,
                                        onOpenConflictsSheet = { showConflictsSheet = true },
                                        onScanPotentialDuplicates = onScanPotentialDuplicates,
                                        onOpenDuplicatesSheet = { showDuplicatesSheet = true },
                                        onOpenBatchEnrichSheet = { showBatchEnrichSheet = true },
                                        uiState = uiState,
                                        settings = settings,
                                        expandedSubmenuId = expandedSubmenuId,
                                        onToggleSubmenu = { handleSubmenuTap(it) },
                                        onOpenLibraryUiStudio = onOpenLibraryUiStudio,
                                        onEditRescanInterval = { editingRescanInterval = true },
                                        onOpenIndexingScanSheet = { showIndexingScanSheet = true },
                                        onSetOnlineMetadataAndArtEnabled = onSetOnlineMetadataAndArtEnabled,
                                        onEditRecentLimit = { editingRecentLimitKind = it },
                                        onSetUiSoundsEnabled = onSetUiSoundsEnabled,
                                        onSetLibraryUiSoundChannel = onSetLibraryUiSoundChannel,
                                        onSetUiSoundPreset = onSetUiSoundPreset,
                                        onPickCustomUiSound = onPickCustomUiSound,
                                        onSetUiSoundVolume = onSetUiSoundVolume,
                                        onSetMuteUiSoundsWhilePlaying = onSetMuteUiSoundsWhilePlaying,
                                    )
                                }
                                SettingsCategory.WIDGETS_UI -> {
                                    item(key = "g_widgets") { app.dazzit.player.widget.WidgetsUiSection(settings) }
                                }
                                SettingsCategory.DSP_PEQ -> {
                                    settingsDspPeqSection(
                                        uiState = uiState,
                                        settings = settings,
                                        expandedSubmenuId = expandedSubmenuId,
                                        onToggleSubmenu = { handleSubmenuTap(it) },
                                        onOpenEq = onOpenEq,
                                        onSetTuning432 = onSetTuning432,
                                        onSetTubeAmp = onSetTubeAmp,
                                        onSetR2rDac = onSetR2rDac,
                                        onSetDitherSettings = onSetDitherSettings,
                                    )
                                }
                                SettingsCategory.ADVANCED -> {
                                    settingsAdvancedSection(
                                        uiState = uiState,
                                        settings = settings,
                                        expandedSubmenuId = expandedSubmenuId,
                                        onToggleSubmenu = { handleSubmenuTap(it) },
                                        clipboardManager = clipboardManager,
                                        backups = backups,
                                        backupStatus = backupStatus,
                                        onSelectAppUiShell = onSelectAppUiShell,
                                        onToggleDarkTheme = onToggleDarkTheme,
                                        onSelectXmbColorTheme = onSelectXmbColorTheme,
                                        onSelectCustomAccent = onSelectCustomAccent,
                                        onSetCoverColoursEnabled = onSetCoverColoursEnabled,
                                        onSelectXmbGradientVariant = onSelectXmbGradientVariant,
                                        onSetSurfaceFinish = onSetSurfaceFinish,
                                        onSetWoodSpecies = onSetWoodSpecies,
                                        onSetWoodGrain = onSetWoodGrain,
                                        onSetWoodTint = onSetWoodTint,
                                        onSetLiquidGlassEnabled = onSetLiquidGlassEnabled,
                                        onSetGlassTransparency = onSetGlassTransparency,
                                        onSetCardTransparency = onSetCardTransparency,
                                        onImportThemePackJson = onImportThemePackJson,
                                        onOpenHigGallery = onOpenHigGallery,
                                        onSetDeepPerformanceMode = onSetDeepPerformanceMode,
                                        onSetDisplayRefreshRateTarget = onSetDisplayRefreshRateTarget,
                                        onSetGithubUpdaterRepoSlug = onSetGithubUpdaterRepoSlug,
                                        onNeverRemindUpdate = onNeverRemindUpdate,
                                        onSnoozeUpdateLater = onSnoozeUpdateLater,
                                        onSetAllowLocalHttpForModules = onSetAllowLocalHttpForModules,
                                        onSetPerformanceTelemetryEnabled = onSetPerformanceTelemetryEnabled,
                                        onOpenLicencesSheet = { showLicencesSheet = true },
                                        onShowTransientStatus = onShowTransientStatus,
                                    )
                                }
                            }
                    }
                        }
                        SettingsRightEdgeScrollRail(
                            listState = categoryListState,
                            modifier = Modifier.align(Alignment.CenterEnd).padding(top = headerHeightDp, bottom = dockInset),
                        )
                }
                }
                }
                }
                // Sibling above the content hazeSource so the "Settings" header stays razor sharp.
                TopProgressiveBlurScrim(
                    hazeState = dockBackdrop,
                    modifier = Modifier.align(Alignment.TopCenter),
                    includeStatusBars = false,
                    heightOverride = headerHeightDp + if (isShort) 12.dp else 28.dp,
                    visible = true,
                )
                // Minimal Header + Expandable Search Bar (drawn above progressive blur)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .onSizeChanged { headerHeightDp = with(density) { it.height.toDp() } }
                        .statusBarsPadding(),
                ) {
                    if (isShort) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = HigSpacing.minTouch)
                                .padding(horizontal = adaptive.horizontalPadding, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = fixedTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (!adaptive.isLandscape) IconButton(
                                onClick = {
                                    if (searchExpanded) {
                                        searchExpanded = false
                                        searchQuery = ""
                                    } else {
                                        searchExpanded = true
                                    }
                                },
                                modifier = Modifier
                                    .size(HigSpacing.minTouch)
                                    .applePressScale(0.92f)
                                    .clip(CircleShape)
                                    .testTag("settings_search_toggle"),
                            ) {
                                Icon(
                                    imageVector = if (searchExpanded) Icons.Outlined.Close else Icons.Outlined.Search,
                                    contentDescription = if (searchExpanded) "Close settings search" else "Search settings",
                                    tint = if (searchExpanded || searchQuery.isNotBlank()) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = adaptive.horizontalPadding)
                                .padding(
                                    top = if (adaptive.isTinyScreen || isShort) 8.dp else 16.dp,
                                    bottom = if (adaptive.isTinyScreen || isShort) 4.dp else 6.dp,
                                ),
                        ) {
                            Text(
                                text = fixedTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = if (adaptive.isTinyScreen || isShort) {
                                    MaterialTheme.typography.headlineSmall
                                } else {
                                    MaterialTheme.typography.displaySmall
                                },
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            val activeOrFirst = uiState.shownTrack
            var lowerChromeHeightPx by remember { mutableIntStateOf(0) }
            var miniplayerSlotHeightPx by remember { mutableIntStateOf(0) }
            val pillReserveWidthDp by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (!searchExpanded) {
                    navDockWidthDp(adaptive.isShortWindow, null).dp + HigSpacing.x1
                } else 0.dp,
                animationSpec = if (app.dazzit.player.ui.components.LocalDeepPerformanceMode.current)
                    androidx.compose.animation.core.snap() else motion.smoothSpringSpec(),
                label = "actionReserve",
            )

            val settingsSearchFocusRequester = remember { FocusRequester() }
            LaunchedEffect(searchExpanded) {
                if (searchExpanded) {
                    runCatching { settingsSearchFocusRequester.requestFocus() }
                }
            }

            val categoryBar: @Composable (Modifier) -> Unit = { placement ->
                XmbSettingsCategoryBar(
                    selectedIndex = selectedTab,
                    modifier = placement,
                    dockBackdrop = dockBackdrop,
                    onSelect = { idx ->
                        searchExpanded = false
                        searchQuery = ""
                        onSelectSettingsCategory(SettingsCategory.entries[idx])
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
                    ownerTab = PrimaryNavTab.SETTINGS,
                    shareTransitionEnabled = shareMiniplayer,
                    minHeight = navDockWidthDp(adaptive.isShortWindow, null).dp,
                )
            }
            val actionDock: @Composable (Modifier) -> Unit = { placement ->
                NavigationGlass(
                    shape = CircleShape,
                    hazeState = dockBackdrop,
                    coverTinted = true,
                    modifier = placement
                        .navMorphElement(NavMorphKeys.BOTTOM_ACTION_PILL)
                        .testTag("settings_bottom_search_dock"),
                ) {
                    NavActionRow(
                        short = isShort,
                        actions = null,
                        onSearch = { searchExpanded = true },
                    )
                }
            }

            if (adaptive.isLandscape && !hideBottomChromeForKeyboard) {
                categoryBar(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(HigSpacing.x1))
            }
            StitchDockDeck(
                backdrop = dockBackdrop,
                scrolling = dockScrolling,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(if (adaptive.isLandscape) Alignment.BottomEnd else Alignment.BottomCenter)
                    .onSizeChanged { measuredDockHeight.intValue = it.height },
            ) {
                val cornerMargins = if (adaptive.isLandscape) rememberPortraitPlaySwipeCornerMargins() else null
                val placement = if (cornerMargins != null) {
                    Modifier.align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(
                            start = subpageRailInset,
                            end = cornerMargins.end,
                            bottom = cornerMargins.bottom,
                        )
                } else {
                    Modifier.fillMaxWidth().navigationBarsPadding()
                }
                Column(
                    modifier = placement,
                    horizontalAlignment = Alignment.End,
                ) {
                    // OneUI Thumb-Reach Search Bar — lifts cleanly flush above keyboard in portrait & landscape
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
                                .padding(horizontal = adaptive.horizontalPadding)
                                .padding(
                                    top = stitchDockTopPadding(isCompactVertical, collapseFraction.value, isShort) + 2.dp,
                                    bottom = if (searchExpanded) 8.dp else 4.dp,
                                ).then(reveal),
                            shape = searchShape,
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = searchText,
                                placeholder = { Text(style = searchText, text = "Search settings...") },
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
                                        modifier = Modifier.testTag("settings_search_clear_or_close"),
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
                                    .focusRequester(settingsSearchFocusRequester)
                                    .testTag("settings_search_input"),
                            )
                        }
                    }

                    // Keep the footer measured behind the keyboard. The search field rests on
                    // whichever is higher, so it never visits the bottom of the screen.
                    val ime = WindowInsets.ime
                    val bars = WindowInsets.navigationBars
                    var restingHeight by remember(adaptive.isLandscape) { mutableIntStateOf(0) }
                    val lift = animateDpAsState(
                        targetValue = with(density) {
                            settingsFooterHeightPx(
                                restingHeight, if (searchExpanded) ime.getBottom(this) else 0,
                                bars.getBottom(this), (cornerMargins?.bottom ?: 0.dp).roundToPx(),
                            ).toDp()
                        },
                        animationSpec = if (app.dazzit.player.ui.components.LocalDeepPerformanceMode.current)
                            androidx.compose.animation.core.snap() else motion.smoothSpringSpec(),
                        label = "settingsKeyboardLift",
                    )
                    val footerModifier = if (adaptive.isLandscape) Modifier else Modifier.fillMaxWidth()
                    Column(footerModifier.layout { measurable, constraints ->
                        val footer = measurable.measure(constraints)
                        val height = maxOf(footer.height, lift.value.roundToPx()).coerceAtMost(constraints.maxHeight)
                        layout(footer.width, height) { footer.place(0, height - footer.height) }
                    }.onSizeChanged { restingHeight = it.height }, horizontalAlignment = if (adaptive.isLandscape) Alignment.End else Alignment.Start) {
                        if (adaptive.isLandscape) {
                            if (!searchExpanded) actionDock(Modifier)
                            if (uiState.isMiniplayerVisible) {
                                Spacer(Modifier.height(HigSpacing.x1))
                                miniplayer()
                            }
                        } else {
                            if (showSettingsMiniplayer) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = adaptive.horizontalPadding)
                                        .layout { measurable, constraints ->
                                            val progress = if (isCompactVertical || isShort) 0f else collapseFraction.value
                                            val top = stitchDockTopPadding(isCompactVertical, progress, isShort).roundToPx()
                                            val child = measurable.measure(constraints.offset(vertical = -top))
                                            layout(child.width, constraints.constrainHeight(child.height + top)) {
                                                child.placeRelative(0, top)
                                            }
                                        },
                                ) {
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
                                                    Spacer(modifier = Modifier.width(pillReserveWidthDp))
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
                                    .padding(horizontal = adaptive.horizontalPadding)
                                    .padding(bottom = adaptive.footerBottomPadding),
                                verticalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                categoryBar(Modifier.fillMaxWidth().navMorphElement(NavMorphKeys.CATEGORY))

                                if (!adaptive.useNavigationRail) {
                                    Spacer(modifier = Modifier.height(adaptive.footerSpacing))
                                    StitchPrimaryNavBar(
                                        activeTab = PrimaryNavTab.SETTINGS,
                                        onSelectTab = onNavigateTab,
                                        onOpenNowPlaying = onOpenNowPlaying,
                                        previousTab = uiState.previousNavTab,
                                        hideStatusBar = settings.hideStatusBar,
                                        batteryBarEnabled = settings.batteryBarIndicatorEnabled,
                                        collapseProgress = collapseFraction,
                                        collapsedMiniplayerVisible = uiState.isMiniplayerVisible && showSettingsMiniplayer,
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
            }

            if (!adaptive.isLandscape && !hideBottomChromeForKeyboard && showSettingsMiniplayer) {
                if (uiState.settings.miniplayerManualToggleEnabled && canMorphMiniplayer) {
                    app.dazzit.player.ui.components.MiniplayerManualToggleButton(
                        isCollapsed = collapseState.isCollapsed,
                        onToggle = { collapseState.toggle() },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = adaptive.horizontalPadding, bottom = 10.dp)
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
                            .padding(horizontal = adaptive.horizontalPadding),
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

    val gestureSlot = editingSlot
    if (gestureSlot != null) {
        val queueRepoCtx = androidx.compose.ui.platform.LocalContext.current
        val queueScope = androidx.compose.runtime.rememberCoroutineScope()
        val queueSettingsRepo = androidx.compose.runtime.remember(queueRepoCtx) {
            app.dazzit.player.data.SettingsRepository(queueRepoCtx)
        }
        GesturePickerSheet(
            slot = gestureSlot,
            uiState = uiState,
            onSelectPlaySwipeUp = onSelectPlaySwipeUp,
            onSelectPlaySwipeDown = onSelectPlaySwipeDown,
            onSelectModeSwipeLeft = onSelectModeSwipeLeft,
            onSelectModeSwipeRight = onSelectModeSwipeRight,
            onSelectQueueSwipeUp = { a -> queueScope.launch { queueSettingsRepo.setQueueSwipeUpAction(a) } },
            onSelectQueueSwipeDown = { a -> queueScope.launch { queueSettingsRepo.setQueueSwipeDownAction(a) } },
            onSelectQueueSwipeLeft = { a -> queueScope.launch { queueSettingsRepo.setQueueSwipeLeftAction(a) } },
            onSelectQueueSwipeRight = { a -> queueScope.launch { queueSettingsRepo.setQueueSwipeRightAction(a) } },
            onSelectShuffleTap = { a -> queueScope.launch { queueSettingsRepo.setShuffleTapAction(a) } },
            onSelectQueueTap = { a -> queueScope.launch { queueSettingsRepo.setQueueTapAction(a) } },
            onDismiss = { editingSlot = null },
        )
    }

    val fadeSlot = editingFadeSlot
    if (fadeSlot != null) {
        val currentVal = when (fadeSlot) {
            FadeTimerSlot.CONTROLS -> settings.controlsFadeSeconds
            FadeTimerSlot.TEXT -> settings.textFadeSeconds
            FadeTimerSlot.HUD -> settings.hudFadeSeconds
        }
        FadeSecondsSheet(
            slot = fadeSlot,
            currentSeconds = currentVal,
            onSelectSeconds = { secs ->
                when (fadeSlot) {
                    FadeTimerSlot.CONTROLS -> onSetControlsFadeSeconds(secs)
                    FadeTimerSlot.TEXT -> onSetTextFadeSeconds(secs)
                    FadeTimerSlot.HUD -> onSetHudFadeSeconds(secs)
                }
            },
            onDismiss = { editingFadeSlot = null },
        )
    }

    if (editingRescanInterval) {
        RescanIntervalSheet(
            currentValue = settings.rescanIntervalValue,
            currentUnit = settings.rescanIntervalUnit,
            onSelectInterval = onSetRescanInterval,
            onDismiss = { editingRescanInterval = false },
        )
    }

    val limitKind = editingRecentLimitKind
    if (limitKind != null) {
        val isLocal = limitKind == RecentLimitKind.LOCAL
        RecentlyAddedLimitSheet(
            title = if (isLocal) "Local Recently Added Limit" else "Streaming Recently Added Limit",
            currentLimit = if (isLocal) settings.localRecentlyAddedLimit else settings.streamingRecentlyAddedLimit,
            onSelectLimit = if (isLocal) onSetLocalRecentlyAddedLimit else onSetStreamingRecentlyAddedLimit,
            onDismiss = { editingRecentLimitKind = null },
        )
    }

    if (showIndexingScanSheet) {
        LibraryImportSheet(
            folders = uiState.libraryFolders,
            includeAllStorage = uiState.includeAllStorageInIndex,
            trackCount = uiState.indexedDeviceTrackCount(),
            lastScanEpochMs = uiState.lastScanEpochMs,
            onAddFiles = onAddFiles,
            onAddFolder = onAddFolder,
            onScanLibrary = onScanLibrary,
            onScanAllStorage = onScanAllStorage,
            onRemoveFolder = onRemoveFolder,
            onDismiss = { showIndexingScanSheet = false },
        )
    }

    if (showConflictsSheet) {
        val tracksById = remember(uiState.queue) { uiState.queue.associateBy { it.id } }
        MetadataConflictsSheet(
            conflicts = uiState.metadataConflicts,
            tracksById = tracksById,
            isScanning = uiState.isScanningConflicts,
            onScan = onScanMetadataConflicts,
            onApprove = onApproveMetadataConflict,
            onReject = onRejectMetadataConflict,
            onRepair = { track -> editTags(listOf(track)) },
            onMassApprove = onMassApproveMetadataConflicts,
            onMassReject = onMassRejectMetadataConflicts,
            onDismiss = { showConflictsSheet = false },
        )
    }

    if (showDuplicatesSheet) {
        PotentialDuplicatesSheet(
            groups = uiState.potentialDuplicates,
            isScanning = uiState.isScanningDuplicates,
            onScan = onScanPotentialDuplicates,
            onKeepCopy = onApproveDuplicateGroup,
            onRejectGroup = onRejectDuplicateGroup,
            onRepairTrack = { track -> editTags(listOf(track)) },
            onMassClean = onMassCleanPotentialDuplicates,
            onMassReject = onMassRejectPotentialDuplicates,
            onDismiss = { showDuplicatesSheet = false },
        )
    }

    if (showBatchEnrichSheet) {
        val localCount = remember(uiState.queue) {
            uiState.queue.count { !it.isReferenceTone && it.videoId == null && it.uri != null }
        }
        BatchEnrichSheet(
            localTrackCount = localCount,
            lyricsSaveDestination = settings.lyricsSaveDestination,
            progress = uiState.batchEnrichProgress,
            onSetLyricsSaveDestination = onSetLyricsSaveDestination,
            onStart = onStartBatchEnrich,
            onCancel = onCancelBatchEnrich,
            onDismiss = { showBatchEnrichSheet = false },
        )
    }

    if (showDixxitSheet) {
        DixxitMixerSheet(
            uiState = uiState,
            onDismiss = { showDixxitSheet = false },
        )
    }

    if (showLicencesSheet) {
        LicencesSheet(onDismiss = { showLicencesSheet = false })
    }
}
