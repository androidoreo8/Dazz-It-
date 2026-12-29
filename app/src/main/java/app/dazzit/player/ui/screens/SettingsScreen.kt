package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.BuildConfig
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigSwitch
import app.dazzit.player.ui.hig.higIconMorph
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.sound.toggleSound
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.rememberHigColors

import app.dazzit.player.ui.components.navMorphElement

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoAwesome
import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.BlurOn
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoorSliding
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LinearScale
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.SlowMotionVideo
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.rotate
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.XmbGradientVariant
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.ArcLibraryConfig
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.ClusterConfig
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.UsbPolicy
import app.dazzit.player.data.UsbRelease
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.DoorFlipConfig
import app.dazzit.player.data.FeatureOpStats
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.LibraryScrollMode
import androidx.compose.ui.graphics.Color
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.LocationPerfStats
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
import app.dazzit.player.data.TelemetrySnapshot
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UiSoundPreset
import app.dazzit.player.data.Wall3DConfig
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.data.formatFadeSeconds
import app.dazzit.player.data.formatRescanInterval
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchCollapsibleMiniplayerSlot
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchPrimaryNavIcon
import app.dazzit.player.ui.components.StitchPrimaryNavRail
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.data.BuiltInLyricProviders
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsBehaviorMode
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.MiniplayerTransitionStyle
import app.dazzit.player.ui.components.observeVerticalScrollForChrome
import app.dazzit.player.ui.components.oneUiImeSearchDockPadding
import app.dazzit.player.ui.components.searchReveal
import app.dazzit.player.ui.components.rememberIsImeVisible
import app.dazzit.player.ui.components.rememberScrollChromeCollapseState
import app.dazzit.player.ui.components.StitchDockDeck
import app.dazzit.player.ui.components.rememberDockBackdrop
import app.dazzit.player.ui.components.dockUnderlapsPage
import app.dazzit.player.ui.hig.higBlurSource
import app.dazzit.player.ui.components.stitchDockThumbBandHeight
import app.dazzit.player.ui.components.stitchDockTopPadding
import app.dazzit.player.ui.components.supportsCollapsedNavMiniplayer
import app.dazzit.player.ui.hig.NavigationGlass
import app.dazzit.player.ui.hig.liquidSurfaceActive
import app.dazzit.player.ui.hig.GlassTextShadow
import app.dazzit.player.ui.hig.glassIconShadow
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.components.DixxitMixerSheet
import app.dazzit.player.ui.components.LicencesSheet
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import app.dazzit.player.ui.theme.formatAnimationSpeed
import java.util.Locale
import kotlin.math.roundToInt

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
    onSetShowArtworkWaveOverlay: (Boolean) -> Unit,
    onSetShowAudioCodecBadge: (Boolean) -> Unit = {},
    onSetPlayerNavButtonTarget: (PlayerNavButtonTarget) -> Unit,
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
    onSetTrackArtworkVideoEnabled: (Boolean) -> Unit = {},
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
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val activeCategory = uiState.settings.lastSettingsCategory
    var expandedSubmenuId by rememberSaveable(activeCategory) { mutableStateOf<String?>(null) }
    val selectedTab = activeCategory.ordinal
    val settings = uiState.settings
    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current
    val density = LocalDensity.current
    val telemetry by PerformanceTelemetry.snapshot.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboardManager.current
    val collapseState = rememberScrollChromeCollapseState()
    androidx.compose.runtime.LaunchedEffect(uiState.settings.miniplayerManualToggleEnabled) {
        collapseState.setManualMode(uiState.settings.miniplayerManualToggleEnabled)
    }
    val isShort = adaptive.isShortWindow
    val showSettingsMiniplayer = app.dazzit.player.ui.theme.shouldShowSettingsMiniplayer(adaptive.heightDp)
    val isCompactVertical = adaptive.isCompactVertical
    val imeVisible = rememberIsImeVisible()
    val hideBottomChromeForKeyboard = searchExpanded && imeVisible
    val appUiShell = app.dazzit.player.ui.components.LocalAppUiShell.current
    val canMorphMiniplayer = uiState.isMiniplayerVisible &&
        showSettingsMiniplayer &&
        !adaptive.useNavigationRail &&
        !hideBottomChromeForKeyboard &&
        appUiShell.supportsCollapsedNavMiniplayer
    val collapseFraction by animateFloatAsState(
        targetValue = if (collapseState.isCollapsed && canMorphMiniplayer) 1f else 0f,
        animationSpec = motion.smoothSpringSpec(),
        label = "settingsCollapseFraction",
    )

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

        var shadowSurfaceHeightPx by remember { mutableIntStateOf(0) }
        val dockBackdrop = rememberDockBackdrop()
        val dockInset = if (dockUnderlapsPage()) with(density) { shadowSurfaceHeightPx.toDp() } else 0.dp

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.Transparent),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (dockBackdrop != null) Modifier.higBlurSource(dockBackdrop) else Modifier)
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.Center),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Minimal Header + Expandable Search Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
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
                                text = if (searchQuery.isBlank()) activeCategory.label else "Settings",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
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
                                    top = if (adaptive.isTinyScreen) 8.dp else 16.dp,
                                    bottom = if (adaptive.isTinyScreen) 4.dp else 6.dp,
                                ),
                        ) {
                            Text(
                                text = "Settings",
                                style = if (adaptive.isTinyScreen) {
                                    MaterialTheme.typography.titleLarge
                                } else {
                                    MaterialTheme.typography.headlineMedium
                                },
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                val normalizedQuery = searchQuery.trim().lowercase(Locale.US)
                val settingsGutter = adaptive.horizontalPadding + if (adaptive.isTinyScreen) 6.dp else 14.dp
                if (normalizedQuery.isNotBlank()) {
                    val rankedResults = remember(normalizedQuery) {
                        SettingsSearchEngine.search(normalizedQuery)
                    }
                    val searchList = rememberLazyListState()
                    LazyColumn(
                        state = searchList,
                        modifier = Modifier
                            .weight(1f)
                            .dapScroll(searchList, dockInset)
                            .fillMaxWidth()
                            .nestedScroll(collapseState.nestedScrollConnection)
                            .observeVerticalScrollForChrome(collapseState)
                            .testTag("settings_search_results"),
                        contentPadding = PaddingValues(start = settingsGutter, end = settingsGutter, top = if (isShort) 4.dp else 16.dp, bottom = 16.dp + dockInset),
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
                                        when (entry.action) {
                                            SettingsSearchAction.OPEN_MIXXIT -> showDixxitSheet = true
                                            SettingsSearchAction.OPEN_PLAYER_UI_STUDIO -> onOpenPlayerUiStudio()
                                            SettingsSearchAction.OPEN_USB_PROBE -> onOpenProbe()
                                            SettingsSearchAction.OPEN_ADD_AND_SCAN -> showIndexingScanSheet = true
                                            SettingsSearchAction.OPEN_LICENCES -> showLicencesSheet = true
                                            SettingsSearchAction.OPEN_CATEGORY -> {
                                                searchQuery = ""
                                                onSelectSettingsCategory(entry.category)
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
                        .weight(1f)
                        .fillMaxWidth()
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
                        expandedSubmenuId = if (expandedSubmenuId == id) null else id
                    }

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val categoryListState = rememberLazyListState()
                        val oneUiHeaderHeight = if (maxHeight < 280.dp) {
                            (maxHeight * 0.24f).coerceAtLeast(48.dp)
                        } else {
                            (maxHeight * 0.2f).coerceIn(80.dp, 132.dp)
                        }
                        androidx.compose.runtime.CompositionLocalProvider(app.dazzit.player.ui.hig.LocalListSectionInset provides 0.dp) {
                        LazyColumn(
                            state = categoryListState,
                            modifier = Modifier
                                .dapScroll(categoryListState, dockInset)
                                .fillMaxSize()
                                .nestedScroll(collapseState.nestedScrollConnection)
                                .testTag("settings_category_list_${category.name.lowercase()}"),
                            contentPadding = PaddingValues(
                                // One width for everything, with room at both edges to scroll without touching a row.
                                start = settingsGutter,
                                end = settingsGutter,
                                top = if (isShort) 4.dp else 12.dp,
                                bottom = dockInset + if (isShort) 16.dp else if (maxHeight - dockInset < 520.dp) 96.dp else 44.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(if (isShort) 10.dp else 14.dp),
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
                                        SettingsGroup("Player") {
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
                                                ArtworkVideoSettings(settings, onSetTrackArtworkVideoEnabled, onSetArtworkVideoNetworks)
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
                                                    icon = Icons.Outlined.Waves,
                                                    title = "Wave Overlay",
                                                    checked = settings.showArtworkWaveOverlay,
                                                    tag = "settings_wave_overlay_toggle",
                                                    onToggle = onSetShowArtworkWaveOverlay,
                                                )
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.Verified,
                                                    title = "Audio Codec Logo",
                                                    checked = settings.showAudioCodecBadge,
                                                    tag = "settings_audio_codec_badge_toggle",
                                                    onToggle = onSetShowAudioCodecBadge,
                                                )
                                                app.dazzit.player.ui.components.DisplayArtworkAndVolumeTogglesCard()
                                                app.dazzit.player.ui.components.CustomPlayerBarsSettingsCard()
                                                PlayerNavTargetRow(
                                                    selected = settings.playerNavButtonTarget,
                                                    onSelect = onSetPlayerNavButtonTarget,
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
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
                                                title = "Transport Gestures",
                                                valueBadge = "4 slots",
                                                icon = Icons.Outlined.Swipe,
                                                expanded = expandedSubmenuId == "gestures",
                                                tag = "settings_group_gestures",
                                                onClick = { handleSubmenuTap("gestures") },
                                            ) {
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ArrowUpward,
                                                    title = "Play · Up",
                                                    value = settings.playSwipeUpAction.title,
                                                    onClick = { editingSlot = GestureSlot.PLAY_UP },
                                                    tag = "settings_play_swipe_up",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ArrowDownward,
                                                    title = "Play · Down",
                                                    value = settings.playSwipeDownAction.title,
                                                    onClick = { editingSlot = GestureSlot.PLAY_DOWN },
                                                    tag = "settings_play_swipe_down",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                                    title = "Mode · Left",
                                                    value = settings.modeSwipeLeftAction.title,
                                                    onClick = { editingSlot = GestureSlot.MODE_LEFT },
                                                    tag = "settings_mode_swipe_left",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                                    title = "Mode · Right",
                                                    value = settings.modeSwipeRightAction.title,
                                                    onClick = { editingSlot = GestureSlot.MODE_RIGHT },
                                                    tag = "settings_mode_swipe_right",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ArrowUpward,
                                                    title = "Queue · Up",
                                                    value = settings.queueSwipeUpAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_UP },
                                                    tag = "settings_queue_swipe_up",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ArrowDownward,
                                                    title = "Queue · Down",
                                                    value = settings.queueSwipeDownAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_DOWN },
                                                    tag = "settings_queue_swipe_down",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                                                    title = "Queue · Left",
                                                    value = settings.queueSwipeLeftAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_LEFT },
                                                    tag = "settings_queue_swipe_left",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                                    title = "Queue · Right",
                                                    value = settings.queueSwipeRightAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_RIGHT },
                                                    tag = "settings_queue_swipe_right",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.TouchApp,
                                                    title = "Shuffle · Tap",
                                                    value = settings.shuffleTapAction.title,
                                                    onClick = { editingSlot = GestureSlot.SHUFFLE_TAP },
                                                    tag = "settings_shuffle_tap",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.TouchApp,
                                                    title = "Queue · Tap",
                                                    value = settings.queueTapAction.title,
                                                    onClick = { editingSlot = GestureSlot.QUEUE_TAP },
                                                    tag = "settings_queue_tap",
                                                )
                                            }
                                            DapSettingsRow()
                                            SettingsSubmenuGroupCard(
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
                                                    modifier = Modifier.fillMaxWidth(),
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
                                            }
                                            SettingsSubmenuGroupCard(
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
                                                                valueBadge = "${settings.lyricsWindowStyle.title} · ${if (settings.translateLyrics) settings.lyricLanguage.uppercase() else if (settings.autoRomanizeLyrics) "Rom" else "Plain"}",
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
                                                SectionHeader("Scroll Physics")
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
                                    item(key = "grp_extra_features") {
                                        ExtraFeatureSettings(vm = playerModel())
                                    }
                                }
                                SettingsCategory.STREAMING -> {
                                    item(key = "g_stream") {
                                        SettingsGroup("Playback") {
                                            SettingsSubmenuGroupCard(
                                                title = "Streaming quality",
                                                valueBadge = "${settings.streamQualityWifi.label} · ${settings.streamQualityCellular.label}",
                                                icon = Icons.Outlined.GraphicEq,
                                                expanded = expandedSubmenuId == "stream_quality",
                                                tag = "settings_group_stream_quality",
                                                onClick = { handleSubmenuTap("stream_quality") },
                                            ) {
                                                StreamQualitySettings(settings, onSetStreamQualityWifi, onSetStreamQualityCellular)
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Listening Stats",
                                                valueBadge = if (settings.mergeListeningStats) "Merged" else "Local",
                                                icon = Icons.AutoMirrored.Outlined.CompareArrows,
                                                expanded = expandedSubmenuId == "stream_stats",
                                                tag = "settings_group_stream_stats",
                                                onClick = { handleSubmenuTap("stream_stats") },
                                            ) {
                                                SettingsSwitchRow(
                                                    icon = Icons.AutoMirrored.Outlined.CompareArrows,
                                                    title = "Merge Stats",
                                                    checked = settings.mergeListeningStats,
                                                    tag = "settings_merge_stats_toggle",
                                                    onToggle = onSetMergeListeningStats,
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.Schedule,
                                                    title = "Recently Added Limit",
                                                    value = "${settings.streamingRecentlyAddedLimit} tracks",
                                                    onClick = { editingRecentLimitKind = RecentLimitKind.STREAMING },
                                                    tag = "settings_streaming_recently_added_limit",
                                                )
                                            }
                                        }
                                    }
                                    item(key = "streaming_services") {
                                        StreamingSettings(
                                            options = uiState.streaming,
                                            report = uiState.opusReport,
                                            onOpenSpotifyLogin = onOpenSpotifyLogin,
                                            onOpenModuleDetails = onOpenModuleDetails,
                                        )
                                    }
                                    item(key = "grp_secure_dns") {
                                        SecureDnsSettings(vm = playerModel())
                                    }
                                }
                                SettingsCategory.AUDIO_DAC -> {
                                    item(key = "g_sound") {
                                        SettingsGroup("Sound") {
                                            SettingsNavRow(
                                                icon = Icons.Outlined.GraphicEq,
                                                title = "Equalizer",
                                                value = if (uiState.eqEnabled) uiState.eqPreset.name else "Import PEQ",
                                                onClick = onOpenEq,
                                                tag = "audio_open_eq",
                                            )
                                            SettingsSubmenuGroupCard(
                                                title = "Speed and pitch",
                                                valueBadge = settings.tuning432.summaryLabel,
                                                icon = Icons.Outlined.Schedule,
                                                expanded = expandedSubmenuId == "speed_pitch",
                                                tag = "settings_group_speed_pitch",
                                                onClick = { handleSubmenuTap("speed_pitch") },
                                            ) {
                                                app.dazzit.player.ui.components.SpeedPitchPanel(settings.tuning432, onSetTuning432)
                                            }
                                            SettingsNavRow(
                                                icon = Icons.Outlined.GraphicEq,
                                                title = "MixxIt!",
                                                value = "Auto & Custom",
                                                onClick = { showDixxitSheet = true },
                                                tag = "settings_open_dixxit_button",
                                            )
                                        }
                                    }
                                    item(key = "audio_listening_effects") {
                                        ListeningEffects()
                                    }
                                    item(key = "g_playback") {
                                        SettingsGroup("Playback") {
                                            SettingsSubmenuGroupCard(
                                                title = "Better copies",
                                                valueBadge = if (settings.seamlessQualityUpgradeEnabled) "On" else "Off",
                                                icon = Icons.Outlined.AutoAwesome,
                                                expanded = expandedSubmenuId == "quality_upgrade",
                                                tag = "settings_group_quality_upgrade",
                                                onClick = { handleSubmenuTap("quality_upgrade") },
                                            ) {
                                                app.dazzit.player.ui.components.QualityUpgradeSettingsCard(
                                                    seamlessUpgradeEnabled = settings.seamlessQualityUpgradeEnabled,
                                                    directSourceEnabled = settings.directSourceStreamEnabled,
                                                    onToggleSeamlessUpgrade = onSetSeamlessQualityUpgrade,
                                                    onToggleDirectSource = onSetDirectSourceStream,
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Gapless and ReplayGain",
                                                valueBadge = "Track joins and loudness",
                                                icon = Icons.Outlined.LinearScale,
                                                expanded = expandedSubmenuId == "gapless",
                                                tag = "settings_group_gapless",
                                                onClick = { handleSubmenuTap("gapless") },
                                            ) {
                                                GaplessAndReplayGainCard(vm = playerModel())
                                            }
                                        }
                                    }
                                    item(key = "g_output") {
                                        SettingsGroup("Output") {
                                            run {
                                                val policy = settings.usbPolicy
                                                SettingsSubmenuGroupCard(
                                                    title = "Output & USB",
                                                    valueBadge = if (settings.tierBUsbExclusiveEnabled) "Direct USB" else if (settings.tierABitPerfectEnabled) "Bit-Perfect" else "Default",
                                                    icon = Icons.Outlined.Verified,
                                                    expanded = expandedSubmenuId == "dac_routing",
                                                    tag = "settings_group_dac_routing",
                                                    onClick = { handleSubmenuTap("dac_routing") },
                                                ) {
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Verified,
                                                        title = "Bit-Perfect Mode",
                                                        checked = settings.tierABitPerfectEnabled,
                                                        tag = "settings_tier_a_toggle",
                                                        onToggle = onSetTierABitPerfectEnabled,
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Apps,
                                                        title = "Play Alongside Other Apps",
                                                        checked = settings.playAlongsideOtherApps,
                                                        tag = "settings_audio_play_alongside_other_apps",
                                                        onToggle = onSetPlayAlongsideOtherApps,
                                                    )
                                                    Text(
                                                        text = "Does not work with bit-perfect output.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(start = 50.dp, end = 16.dp, bottom = 6.dp),
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Usb,
                                                        title = "Direct USB",
                                                        checked = settings.tierBUsbExclusiveEnabled,
                                                        tag = "settings_tier_b_toggle",
                                                        onToggle = onSetTierBUsbExclusiveEnabled,
                                                    )
                                                    if (settings.tierBUsbExclusiveEnabled) DacAppVolumeRow(playerModel())
                                                    val dapCtx = androidx.compose.ui.platform.LocalContext.current
                                                    val dapAudioMgr = remember(dapCtx) {
                                                        dapCtx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                                                    }
                                                    var dapCfg by remember(dapCtx) {
                                                        mutableStateOf(app.dazzit.player.hardware.DapDirectOutput.loadConfig(dapCtx))
                                                    }
                                                    val dapReport = remember(dapCfg.enabled, dapCfg.vendorHint) {
                                                        app.dazzit.player.hardware.DapDirectOutput.buildReport(dapCtx, dapAudioMgr)
                                                    }
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Usb,
                                                        title = "DAP Direct Output",
                                                        checked = dapCfg.enabled,
                                                        tag = "settings_dap_direct_toggle",
                                                        onToggle = { enabled ->
                                                            val updated = dapCfg.copy(enabled = enabled)
                                                            dapCfg = updated
                                                            app.dazzit.player.hardware.DapDirectOutput.saveConfig(dapCtx, updated)
                                                        },
                                                    )
                                                    app.dazzit.player.ui.components.AudioPathStatusAndControlsCard(
                                                        tierABitPerfectEnabled = settings.tierABitPerfectEnabled,
                                                        tierBUsbExclusiveEnabled = settings.tierBUsbExclusiveEnabled,
                                                        usbDacConnected = uiState.usbDacName != null,
                                                        dapDirectEnabled = dapCfg.enabled,
                                                        playAlongsideOtherApps = settings.playAlongsideOtherApps,
                                                    )
                                                    app.dazzit.player.ui.components.GamingModeCard()
                                                    if (dapCfg.enabled) {
                                                        FactLine(
                                                            "DAP Status",
                                                            "${dapReport.deviceLabel} · ${dapReport.androidVersionLabel} · ${dapReport.activeWiredOutput}",
                                                        )
                                                        FactLine("Output Truth", dapReport.summary)
                                                        var draftHint by remember(dapCfg.vendorHint) { mutableStateOf(dapCfg.vendorHint) }
                                                        OutlinedTextField(
                                                            value = draftHint,
                                                            onValueChange = { draftHint = it },
                                                            label = { Text("Vendor HAL hint (optional, e.g. key=value)") },
                                                            singleLine = true,
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .testTag("settings_dap_vendor_hint_input"),
                                                        )
                                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                            OutlinedButton(
                                                                onClick = {
                                                                    val updated = dapCfg.copy(vendorHint = draftHint.trim())
                                                                    dapCfg = updated
                                                                    app.dazzit.player.hardware.DapDirectOutput.saveConfig(dapCtx, updated)
                                                                    app.dazzit.player.hardware.DapDirectOutput.applyVendorDirectHint(dapAudioMgr, updated)
                                                                },
                                                                modifier = Modifier.testTag("settings_dap_vendor_hint_apply"),
                                                            ) {
                                                                Text("Apply Hint")
                                                            }
                                                        }
                                                    }
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.Usb,
                                                        title = "Open Connect",
                                                        checked = policy.autoOpen,
                                                        tag = "usb_auto_open",
                                                        onToggle = { onUsbPolicy(policy.copy(autoOpen = it)) },
                                                    )
                                                    if (settings.tierBUsbExclusiveEnabled) {
                                                        SectionHeader("USB Permission")
                                                        app.dazzit.player.data.UsbPrompt.entries.forEach { timing ->
                                                            SelectableOptionCard(
                                                                icon = Icons.Outlined.Usb,
                                                                title = timing.label,
                                                                badge = null,
                                                                selected = policy.prompt == timing,
                                                                tag = timing.tag,
                                                                onClick = { onUsbPolicy(policy.copy(prompt = timing)) },
                                                            )
                                                        }
                                                        SectionHeader("Release USB")
                                                        UsbRelease.entries.forEach { rule ->
                                                            SelectableOptionCard(
                                                                icon = Icons.Outlined.Usb,
                                                                title = rule.label,
                                                                subtitle = rule.hint,
                                                                badge = null,
                                                                selected = policy.release == rule,
                                                                tag = "usb_release_${rule.name}",
                                                                onClick = { onUsbPolicy(policy.copy(release = rule)) },
                                                            )
                                                        }
                                                        if (policy.release == UsbRelease.PAUSE || policy.release == UsbRelease.BACKGROUND) {
                                                            var seconds by remember(policy.delaySeconds) {
                                                                androidx.compose.runtime.mutableFloatStateOf(policy.delaySeconds.toFloat())
                                                            }
                                                            Text("Delay · ${seconds.roundToInt()} s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                            HigSlider(
                                                                value = seconds,
                                                                onValueChange = { seconds = it },
                                                                valueRange = 0f..120f,
                                                                steps = 119,
                                                                onValueChangeFinished = { onUsbPolicy(policy.copy(delaySeconds = seconds.roundToInt())) },
                                                                modifier = Modifier.fillMaxWidth().padding(end = 36.dp),
                                                            )
                                                        }
                                                        androidx.compose.material3.OutlinedButton(onClick = onReleaseUsb) {
                                                            Text("Release USB")
                                                        }
                                                    }
                                                }
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "DSD Output",
                                                valueBadge = settings.dsdOutputMode.badge ?: "DSD",
                                                icon = Icons.Outlined.GraphicEq,
                                                expanded = expandedSubmenuId == "dsd_mode",
                                                tag = "settings_group_dsd_mode",
                                                onClick = { handleSubmenuTap("dsd_mode") },
                                            ) {
                                                DsdOutputMode.entries.forEach { mode ->
                                                    SelectableOptionCard(
                                                        icon = Icons.Outlined.GraphicEq,
                                                        title = mode.title,
                                                        subtitle = mode.subtitle,
                                                        badge = mode.badge,
                                                        selected = settings.dsdOutputMode == mode,
                                                        tag = "settings_dsd_mode_${mode.name.lowercase()}",
                                                        onClick = { onSetDsdOutputMode(mode) },
                                                    )
                                                }
                                                val dsdModCtx = androidx.compose.ui.platform.LocalContext.current
                                                val dsdModPrefs = remember { dsdModCtx.getSharedPreferences("dazzit_dsd_mod", android.content.Context.MODE_PRIVATE) }
                                                val dsdRatios = listOf(0, 64, 128, 256, 512, 1024)
                                                val dsdLabels = listOf("Off", "64", "128", "256", "512", "1024")
                                                var pcmToDsdRatio by remember { mutableIntStateOf(dsdModPrefs.getInt("pcm_to_dsd_ratio", 0)) }
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = "PCM → DSD Modulator (Processing)",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                    app.dazzit.player.ui.hig.HigSegmentedControl(
                                                        options = dsdLabels,
                                                        selectedIndex = dsdRatios.indexOf(pcmToDsdRatio).coerceAtLeast(0),
                                                        onSelect = { idx ->
                                                            val ratio = dsdRatios.getOrNull(idx) ?: 0
                                                            pcmToDsdRatio = ratio
                                                            dsdModPrefs.edit()
                                                                .putInt("pcm_to_dsd_ratio", ratio)
                                                                .putBoolean("pcm_to_dsd64", ratio > 0)
                                                                .apply()
                                                        },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .testTag("settings_pcm_to_dsd_segmented"),
                                                    )
                                                }
                                            }
                                            SettingsNavRow(
                                                icon = Icons.Outlined.Usb,
                                                title = "USB DAC Probe",
                                                value = uiState.usbDacName ?: uiState.outputFacts?.deviceType?.name ?: "Scan",
                                                onClick = onOpenProbe,
                                                tag = "settings_open_probe",
                                            )
                                            SettingsNavRow(
                                                icon = Icons.Outlined.WifiTethering,
                                                title = "DAC It!",
                                                value = if (uiState.receiverSnapshot.listening) {
                                                    uiState.receiverSnapshot.connectedPeerName ?: ":${uiState.receiverSnapshot.controlPort}"
                                                } else {
                                                    "Off"
                                                },
                                                onClick = onOpenStreamReceiver,
                                                tag = "settings_open_stream_receiver",
                                            )
                                            run {
                                                val facts = uiState.outputFacts
                                                SettingsSubmenuGroupCard(
                                                    title = "Audio Facts",
                                                    valueBadge = facts?.verification?.name ?: "ASSUMED",
                                                    icon = Icons.Outlined.Analytics,
                                                    expanded = expandedSubmenuId == "hw_facts",
                                                    tag = "settings_group_hw_facts",
                                                    onClick = { handleSubmenuTap("hw_facts") },
                                                ) {
                                                    FactLine("Device", facts?.deviceType?.name ?: "Unprobed")
                                                    FactLine("Mixer", facts?.mixerBehaviorGranted?.name ?: "DEFAULT")
                                                    FactLine("Format", facts?.actualFormat?.formatted() ?: "—")
                                                    FactLine("Verification", facts?.verification?.name ?: "ASSUMED")
                                                    FactLine("Stream Buffer", "${uiState.streamBufferMs} ms · ${uiState.streamUnderruns} underruns")
                                                    uiState.usbSelectedAltSummary?.let { alt ->
                                                        FactLine("USB Alt Setting", alt)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    item(key = "grp_cast_speakers") {
                                        app.dazzit.player.ui.components.CastSpeakerSection(vm = playerModel())
                                    }
                                }
                                SettingsCategory.LIBRARY_UI -> {
                                    item(key = "g_library") {
                                        SettingsGroup(null) {
                                            SettingsNavRow(
                                                icon = Icons.Outlined.Tune,
                                                title = "Library UI Studio",
                                                value = settings.libraryTheme.title,
                                                onClick = onOpenLibraryUiStudio,
                                                tag = "settings_open_library_ui_studio",
                                            )
                                            run {
                                                val realCount = uiState.queue.count { !it.isReferenceTone }
                                                SettingsSubmenuGroupCard(
                                                    title = "Library Indexing",
                                                    valueBadge = "$realCount tracks",
                                                    icon = Icons.Outlined.ManageSearch,
                                                    expanded = expandedSubmenuId == "indexing",
                                                    tag = "settings_group_indexing",
                                                    onClick = { handleSubmenuTap("indexing") },
                                                ) {
                                                    SettingsNavRow(
                                                        icon = Icons.Outlined.Schedule,
                                                        title = "Auto-Rescan",
                                                        value = formatRescanInterval(
                                                            settings.rescanIntervalValue,
                                                            settings.rescanIntervalUnit,
                                                        ),
                                                        onClick = { editingRescanInterval = true },
                                                        tag = "settings_rescan_interval",
                                                    )
                                                    SettingsNavRow(
                                                        icon = Icons.Outlined.ManageSearch,
                                                        title = "Add & Scan",
                                                        value = if (uiState.isScanningLibrary) "Scanning..." else "$realCount tracks",
                                                        onClick = { showIndexingScanSheet = true },
                                                        tag = "settings_rescan_now",
                                                    )
                                                    SettingsSwitchRow(
                                                        icon = Icons.Outlined.AutoAwesome,
                                                        title = "Auto Online Art & Tags",
                                                        checked = settings.onlineMetadataAndArtEnabled,
                                                        tag = "settings_online_metadata_art_toggle",
                                                        onToggle = onSetOnlineMetadataAndArtEnabled,
                                                    )
                                                    SettingsNavRow(
                                                        icon = Icons.Outlined.Schedule,
                                                        title = "Recently Added Limit",
                                                        value = "${settings.localRecentlyAddedLimit} tracks",
                                                        onClick = { editingRecentLimitKind = RecentLimitKind.LOCAL },
                                                        tag = "settings_local_recently_added_limit",
                                                    )
                                                }
                                            }
                                            run {
                                                var open by rememberSaveable { mutableStateOf(false) }
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.HealthAndSafety,
                                                    title = "Library health",
                                                    value = "Copies, covers, tags",
                                                    onClick = { open = true },
                                                    tag = "settings_open_library_health",
                                                )
                                                if (open) LibraryHealthSheet(playerModel()) { open = false }
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Library UI Sounds",
                                                valueBadge = if (settings.libraryUiSoundsEnabled) {
                                                    "${settings.uiSoundPreset.title} · ${settings.libraryUiSoundChannel.badge}"
                                                } else {
                                                    "Off"
                                                },
                                                icon = Icons.Outlined.VolumeUp,
                                                expanded = expandedSubmenuId == "ui_sounds",
                                                tag = "settings_group_ui_sounds",
                                                onClick = { handleSubmenuTap("ui_sounds") },
                                            ) {
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.VolumeUp,
                                                    title = "Library UI Sounds",
                                                    checked = settings.libraryUiSoundsEnabled,
                                                    tag = "settings_ui_sounds_toggle",
                                                    onToggle = onSetUiSoundsEnabled,
                                                )
                                                UiSoundOutputChannelRow(
                                                    title = "Library Sound Output",
                                                    selected = settings.libraryUiSoundChannel,
                                                    tagPrefix = "settings_library_ui_sound_channel",
                                                    onSelect = onSetLibraryUiSoundChannel,
                                                )
                                                UiSoundPreset.entries.forEach { preset ->
                                                    val badgeText = if (preset == UiSoundPreset.CUSTOM) {
                                                        settings.customUiSoundName
                                                    } else {
                                                        null
                                                    }
                                                    SelectableOptionCard(
                                                        icon = if (preset == UiSoundPreset.CUSTOM) {
                                                            Icons.Outlined.AudioFile
                                                        } else {
                                                            Icons.Outlined.VolumeUp
                                                        },
                                                        title = preset.title,
                                                        badge = badgeText,
                                                        selected = settings.uiSoundPreset == preset,
                                                        tag = "settings_ui_sound_${preset.name.lowercase()}",
                                                        onClick = { onSetUiSoundPreset(preset) },
                                                    )
                                                }
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.FolderOpen,
                                                    title = "Custom Sound",
                                                    value = settings.customUiSoundName ?: "Pick audio",
                                                    onClick = onPickCustomUiSound,
                                                    tag = "settings_ui_sound_import",
                                                )
                                                UiSoundVolumeSliderCard(
                                                    enabled = settings.libraryUiSoundsEnabled || settings.interfaceSoundsEnabled,
                                                    volume = settings.uiSoundVolume,
                                                    onVolumeChange = onSetUiSoundVolume,
                                                )
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.VolumeOff,
                                                    title = "Mute while music plays",
                                                    checked = settings.muteUiSoundsWhilePlaying,
                                                    tag = "settings_ui_sounds_mute_playing",
                                                    onToggle = onSetMuteUiSoundsWhilePlaying,
                                                )
                                            }
                                        }
                                    }
                                }
                                SettingsCategory.WIDGETS_UI -> {
                                    item(key = "g_widgets") { app.dazzit.player.widget.WidgetsUiSection(settings) }
                                }
                                SettingsCategory.DSP_PEQ -> {
                                    item(key = "g_eq") {
                                        SettingsGroup(null) {
                                            run {
                                                val modeSummary = when {
                                                    settings.graphicEqEnabled -> "10-Band GEQ"
                                                    uiState.eqEnabled -> uiState.eqPreset.name
                                                    else -> "Bypass"
                                                }
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.GraphicEq,
                                                    title = "Equalizer",
                                                    value = modeSummary,
                                                    onClick = onOpenEq,
                                                    tag = "settings_open_eq",
                                                )
                                            }
                                        }
                                    }
                                    item(key = "dsp_listening_effects") {
                                        ListeningEffects()
                                    }
                                    item(key = "g_character") {
                                        SettingsGroup("Character") {
                                            SettingsSubmenuGroupCard(
                                                title = "Tuning",
                                                valueBadge = settings.tuning432.summaryLabel,
                                                icon = Icons.Outlined.Tune,
                                                expanded = expandedSubmenuId == "dsp_432",
                                                tag = "settings_group_dsp_432",
                                                onClick = { handleSubmenuTap("dsp_432") },
                                            ) {
                                                Tuning432Card(
                                                    settings = settings.tuning432,
                                                    onUpdate = onSetTuning432,
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Tube amplifier",
                                                valueBadge = if (settings.tubeAmp.enabled) settings.tubeAmp.topology.title else "Off",
                                                icon = Icons.Outlined.LightMode,
                                                expanded = expandedSubmenuId == "dsp_tube",
                                                tag = "settings_group_dsp_tube",
                                                onClick = { handleSubmenuTap("dsp_tube") },
                                            ) {
                                                TubeAmpSimulatorCard(
                                                    settings = settings.tubeAmp,
                                                    onUpdate = onSetTubeAmp,
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "R2R DAC",
                                                valueBadge = if (settings.r2rDac.enabled) "On" else "Off",
                                                icon = Icons.Outlined.Memory,
                                                expanded = expandedSubmenuId == "dsp_r2r",
                                                tag = "settings_group_dsp_r2r",
                                                onClick = { handleSubmenuTap("dsp_r2r") },
                                            ) {
                                                R2rDacSimulatorCard(
                                                    settings = settings.r2rDac,
                                                    onUpdate = onSetR2rDac,
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Dither",
                                                valueBadge = if (settings.ditherSettings.enabled) settings.ditherSettings.shape.title else "Off",
                                                icon = Icons.Outlined.BlurOn,
                                                expanded = expandedSubmenuId == "dsp_dither",
                                                tag = "settings_group_dsp_dither",
                                                onClick = { handleSubmenuTap("dsp_dither") },
                                            ) {
                                                DitherCustomizableCard(
                                                    settings = settings.ditherSettings,
                                                    onUpdate = onSetDitherSettings,
                                                )
                                            }
                                        }
                                    }
                                    item(key = "g_chain") {
                                        SettingsGroup(null) {
                                            run {
                                                val ditherSummary = if (settings.ditherSettings.enabled) {
                                                    "${settings.ditherSettings.shape.title} · ${settings.ditherSettings.bitDepth.title}"
                                                } else {
                                                    "Off"
                                                }
                                                SettingsSubmenuGroupCard(
                                                    title = "DSP Chain Status",
                                                    valueBadge = listOfNotNull(
                                                        if (settings.tuning432.enabled) settings.tuning432.referenceLabel else null,
                                                        if (settings.tubeAmp.enabled) "Tube" else null,
                                                        if (settings.r2rDac.enabled) "R2R" else null,
                                                        if (settings.ditherSettings.enabled) "Dither" else null,
                                                        if (settings.crossfeed != app.dazzit.player.core.dsp.CrossfeedLevel.OFF) "Crossfeed" else null,
                                                        if (settings.impulseEnabled) "Correction" else null,
                                                    ).ifEmpty { listOf("Off") }.let { if (settings.pureMode) listOf("Pure Mode") else it }.joinToString(" · "),
                                                    icon = Icons.Outlined.Tune,
                                                    expanded = expandedSubmenuId == "dsp_summary",
                                                    tag = "settings_group_dsp_summary",
                                                    onClick = { handleSubmenuTap("dsp_summary") },
                                                ) {
                                                    FactLine("10-Band GEQ", if (settings.graphicEqEnabled) "Active" else "Off")
                                                    FactLine("Squig / PEQ", if (uiState.eqEnabled) uiState.eqPreset.name else "Off")
                                                    FactLine("Tone", if (settings.toneEnabled) "Active" else "Flat")
                                                    FactLine(
                                                        "Concert Tuning",
                                                        settings.tuning432.summaryLabel,
                                                    )
                                                    FactLine("Tube Amp Sim", if (settings.tubeAmp.enabled) settings.tubeAmp.topology.title else "Off")
                                                    FactLine("Dither", ditherSummary)
                                                }
                                            }
                                        }
                                    }
                                }
                                SettingsCategory.ADVANCED -> {
                                    item(key = "g_look") {
                                        SettingsGroup("Appearance") {
                                            SettingsSubmenuGroupCard(
                                                title = "Theme & Status",
                                                valueBadge = "${settings.xmbColorTheme.title} · ${if (settings.darkTheme) "Dark" else "Light"}",
                                                icon = Icons.Outlined.DarkMode,
                                                expanded = expandedSubmenuId == "appearance_status",
                                                tag = "settings_group_appearance_status",
                                                onClick = { handleSubmenuTap("appearance_status") },
                                            ) {
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.DarkMode,
                                                    title = "Dark Surface",
                                                    checked = settings.darkTheme,
                                                    tag = "settings_dark_theme_toggle",
                                                    onToggle = onToggleDarkTheme,
                                                )

                                                // Theme palette
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(HigRadius.group))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Text(
                                                            text = "Theme Colors",
                                                            style = MaterialTheme.typography.titleSmall,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                        )
                                                        Text(
                                                            text = settings.xmbColorTheme.title,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.primary,
                                                        )
                                                    }
                                                    Text(
                                                        text = settings.xmbColorTheme.subtitle,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                    @OptIn(ExperimentalLayoutApi::class)
                                                    FlowRow(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        XmbColorTheme.entries.forEach { colorTheme ->
                                                            val isSelected = settings.xmbColorTheme == colorTheme
                                                            Row(
                                                                modifier = Modifier
                                                                    .defaultMinSize(minHeight = 48.dp)
                                                                    .clip(RoundedCornerShape(999.dp))
                                                                    .background(
                                                                        if (isSelected) {
                                                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                                                        } else {
                                                                            MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f)
                                                                        },
                                                                    )
                                                                    .border(
                                                                        width = if (isSelected) 1.5.dp else 1.dp,
                                                                        color = if (isSelected) {
                                                                            MaterialTheme.colorScheme.primary
                                                                        } else {
                                                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                                                        },
                                                                        shape = RoundedCornerShape(999.dp),
                                                                    )
                                                                    .clickable { onSelectXmbColorTheme(colorTheme) }
                                                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                                                    .testTag("xmb_color_swatch_${colorTheme.name.lowercase()}"),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                            ) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .size(18.dp)
                                                                        .clip(CircleShape)
                                                                        .background(colorTheme.swatchColor)
                                                                        .border(
                                                                            width = 1.dp,
                                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                                                            shape = CircleShape,
                                                                        ),
                                                                    contentAlignment = Alignment.Center,
                                                                ) {
                                                                    if (isSelected) {
                                                                        Icon(
                                                                            imageVector = Icons.Outlined.Check,
                                                                            contentDescription = "${colorTheme.title} selected",
                                                                            tint = app.dazzit.player.ui.theme.contrastingInk(colorTheme.swatchColor),
                                                                            modifier = Modifier.size(12.dp),
                                                                        )
                                                                    }
                                                                }
                                                                Text(
                                                                    text = colorTheme.title,
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = if (isSelected) {
                                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                                    } else {
                                                                        MaterialTheme.colorScheme.onSurface
                                                                    },
                                                                    maxLines = 1,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }

                                                // Daxx background gradients
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(HigRadius.group))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Text(
                                                        text = "Daxx Background",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                    XmbGradientVariant.entries.forEach { variant ->
                                                        val isSelected = settings.xmbGradientVariant == variant
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .defaultMinSize(minHeight = 48.dp)
                                                                .clip(RoundedCornerShape(12.dp))
                                                                .background(
                                                                    if (isSelected) {
                                                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                                                    } else {
                                                                        MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.55f)
                                                                    },
                                                                )
                                                                .border(
                                                                    width = if (isSelected) 1.5.dp else 1.dp,
                                                                    color = if (isSelected) {
                                                                        MaterialTheme.colorScheme.primary
                                                                    } else {
                                                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                                                    },
                                                                    shape = RoundedCornerShape(12.dp),
                                                                )
                                                                .clickable { onSelectXmbGradientVariant(variant) }
                                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                                                .testTag("xmb_gradient_${variant.name.lowercase()}"),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        ) {
                                                            HigCheckmark(
                                                                visible = isSelected,
                                                                size = 16.dp,
                                                            )
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = variant.title,
                                                                    style = MaterialTheme.typography.bodyMedium,
                                                                    color = MaterialTheme.colorScheme.onSurface,
                                                                )
                                                                Text(
                                                                    text = variant.subtitle,
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }

                                                // Modular App UI Shell Switcher
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(HigRadius.group))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Text(
                                                        text = "App UI Shell",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                    AppUiShell.entries.forEach { shell ->
                                                        val isSelected = settings.appUiShell == shell
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .defaultMinSize(minHeight = 48.dp)
                                                                .clip(RoundedCornerShape(12.dp))
                                                                .background(
                                                                    if (isSelected) {
                                                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                                                    } else {
                                                                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f)
                                                                    },
                                                                )
                                                                .clickable(enabled = shell.isAvailable) {
                                                                    onSelectAppUiShell(shell)
                                                                }
                                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                                                .testTag("app_ui_shell_${shell.name.lowercase()}"),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Outlined.Apps,
                                                                contentDescription = null,
                                                                tint = if (shell.isAvailable) {
                                                                    MaterialTheme.colorScheme.primary
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                                                },
                                                                modifier = Modifier.size(18.dp),
                                                            )
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = shell.title,
                                                                    style = MaterialTheme.typography.bodyMedium,
                                                                    color = if (shell.isAvailable) {
                                                                        MaterialTheme.colorScheme.onSurface
                                                                    } else {
                                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                                    },
                                                                )
                                                                Text(
                                                                    text = shell.subtitle,
                                                                    style = MaterialTheme.typography.bodySmall,
                                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                )
                                                            }
                                                            Text(
                                                                text = if (isSelected) "Active" else if (shell.isAvailable) "Select" else "Ready",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = if (isSelected) {
                                                                    MaterialTheme.colorScheme.primary
                                                                } else {
                                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                                },
                                                            )
                                                        }
                                                    }
                                                }

                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(HigRadius.group))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Text(
                                                        text = "Output Status",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    FidelityStatusPill(status = uiState.outputStatus)
                                                }
                                            }
                                            run {
                                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                                val themeLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                                                ) { uri ->
                                                    if (uri != null) {
                                                        val text = runCatching {
                                                            ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                                                                it.readText()
                                                            }
                                                        }.getOrNull().orEmpty()
                                                        if (text.isNotBlank()) onImportThemePackJson(text)
                                                    }
                                                }
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.AutoAwesome,
                                                    title = "Import Custom Theme",
                                                    value = settings.activeThemePackName ?: "JSON",
                                                    onClick = { themeLauncher.launch(arrayOf("application/json", "text/plain")) },
                                                    tag = "settings_import_custom_theme",
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Surfaces and performance",
                                                valueBadge = settings.displayRefreshRateTarget.title,
                                                icon = Icons.Outlined.Speed,
                                                expanded = expandedSubmenuId == "perf_and_fps",
                                                tag = "settings_group_perf_and_fps",
                                                onClick = { handleSubmenuTap("perf_and_fps") },
                                            ) {
                                                app.dazzit.player.ui.components.PerformanceAndFpsSettingsCard(
                                                    deepPerformanceMode = settings.deepPerformanceMode,
                                                    liquidGlassEnabled = settings.liquidGlassEnabled,
                                                    glassTransparency = settings.glassTransparency,
                                                    cardTransparency = settings.cardTransparency,
                                                    onCardTransparencyChange = onSetCardTransparency,
                                                    refreshRateTarget = settings.displayRefreshRateTarget,
                                                    onToggleDeepPerformance = onSetDeepPerformanceMode,
                                                    onSelectFinish = onSetSurfaceFinish,
                                                    onSelectWoodSpecies = onSetWoodSpecies,
                                                    onSelectWoodGrain = onSetWoodGrain,
                                                    onSelectWoodTint = onSetWoodTint,
                                                    onToggleLiquidGlass = onSetLiquidGlassEnabled,
                                                    onGlassTransparencyChange = onSetGlassTransparency,
                                                    onSelectRefreshRate = onSetDisplayRefreshRateTarget,
                                                )
                                            }
                                        }
                                    }
                                    item(key = "content_and_background") {
                                        ContentAndBackgroundSettings()
                                    }
                                    item(key = "g_app") {
                                        SettingsGroup("App") {
                                            SettingsSubmenuGroupCard(
                                                title = "Updates",
                                                valueBadge = app.dazzit.player.BuildConfig.VERSION_NAME,
                                                icon = Icons.Outlined.SystemUpdateAlt,
                                                expanded = expandedSubmenuId == "updates",
                                                tag = "settings_group_updates",
                                                onClick = { handleSubmenuTap("updates") },
                                            ) {
                                                val updaterScope = androidx.compose.runtime.rememberCoroutineScope()
                                                val updaterCtx = androidx.compose.ui.platform.LocalContext.current
                                                var updateChannel by remember {
                                                    mutableStateOf(app.dazzit.player.core.GitHubReleaseUpdater.loadChannel(updaterCtx))
                                                }
                                                var checkingUpdate by remember { mutableStateOf(false) }
                                                var updateMsg by remember { mutableStateOf<String?>(null) }
                                                var pendingRelease by remember { mutableStateOf<app.dazzit.player.core.CheckedUpdateResult?>(null) }
                                                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                                                app.dazzit.player.ui.components.GitHubUpdaterSettingsCard(
                                                    repoSlug = settings.githubUpdaterRepoSlug,
                                                    currentVersion = app.dazzit.player.BuildConfig.VERSION_NAME,
                                                    isChecking = checkingUpdate,
                                                    statusMessage = updateMsg,
                                                    selectedChannel = updateChannel,
                                                    onSelectChannel = { ch ->
                                                        updateChannel = ch
                                                        app.dazzit.player.core.GitHubReleaseUpdater.saveChannel(updaterCtx, ch)
                                                        updateMsg = "Channel set to ${ch.label}"
                                                    },
                                                    onSaveRepoSlug = onSetGithubUpdaterRepoSlug,
                                                    onCheckNow = {
                                                        val slug = settings.githubUpdaterRepoSlug
                                                        checkingUpdate = true
                                                        updateMsg = "Checking ${updateChannel.label} releases…"
                                                        updaterScope.launch {
                                                            val res = app.dazzit.player.core.GitHubReleaseUpdater.checkLatestRelease(
                                                                repoSlug = slug,
                                                                currentVersion = app.dazzit.player.BuildConfig.VERSION_NAME,
                                                                neverRemindVersion = settings.updaterNeverRemindVersion,
                                                                snoozedUntilMs = settings.updaterSnoozedUntilMs,
                                                                channel = updateChannel,
                                                            )
                                                            checkingUpdate = false
                                                            res.onSuccess { checked ->
                                                                if (checked.updateAvailable) {
                                                                    updateMsg = "Update ${checked.latestVersion} available"
                                                                    pendingRelease = checked
                                                                } else {
                                                                    updateMsg = "You're up to date (${checked.latestVersion})"
                                                                }
                                                            }.onFailure { err ->
                                                                updateMsg = err.message ?: "Update check failed"
                                                            }
                                                        }
                                                    },
                                                )
                                                pendingRelease?.let { rel ->
                                                    var settingsDlProgress by remember(rel.latestVersion) { mutableStateOf<Int?>(null) }
                                                    var settingsDlStatus by remember(rel.latestVersion) { mutableStateOf<String?>(null) }
                                                    app.dazzit.player.ui.components.GitHubUpdateChangelogDialog(
                                                        result = rel,
                                                        downloadProgress = settingsDlProgress,
                                                        downloadStatus = settingsDlStatus,
                                                        onUpdate = {
                                                            val url = rel.releasePageUrl
                                                            if (url.endsWith(".apk", ignoreCase = true)) {
                                                                if (!app.dazzit.player.core.InAppApkInstaller.canInstallPackages(updaterCtx)) {
                                                                    updateMsg = "Allow \"Install unknown apps\" then tap Update again"
                                                                    settingsDlStatus = updateMsg
                                                                    app.dazzit.player.core.InAppApkInstaller.openInstallPermissionSettings(updaterCtx)
                                                                } else {
                                                                    checkingUpdate = true
                                                                    settingsDlProgress = 0
                                                                    settingsDlStatus = "Starting download…"
                                                                    updateMsg = "Downloading ${rel.latestVersion}… 0%"
                                                                    updaterScope.launch {
                                                                        val dl = app.dazzit.player.core.InAppApkInstaller.downloadApk(
                                                                            context = updaterCtx,
                                                                            apkUrl = url,
                                                                            versionTag = rel.latestVersion,
                                                                            sha256 = rel.apkSha256,
                                                                            onProgress = { pct ->
                                                                                settingsDlProgress = pct
                                                                                settingsDlStatus = "$pct% downloaded"
                                                                                updateMsg = "Downloading ${rel.latestVersion}… $pct%"
                                                                            },
                                                                        )
                                                                        checkingUpdate = false
                                                                        dl.onSuccess { apkFile ->
                                                                            settingsDlProgress = 100
                                                                            settingsDlStatus = "Opening installer…"
                                                                            updateMsg = "Opening installer for ${rel.latestVersion}…"
                                                                            app.dazzit.player.core.InAppApkInstaller.launchInstaller(updaterCtx, apkFile)
                                                                            pendingRelease = null
                                                                        }.onFailure { err ->
                                                                            settingsDlProgress = null
                                                                            settingsDlStatus = err.message ?: "Download failed"
                                                                            updateMsg = settingsDlStatus
                                                                        }
                                                                    }
                                                                }
                                                            } else if (url.isNotBlank()) {
                                                                pendingRelease = null
                                                                uriHandler.openUri(url)
                                                            }
                                                        },
                                                        onLater = {
                                                            pendingRelease = null
                                                            if (settingsDlProgress == null) onSnoozeUpdateLater()
                                                        },
                                                        onNeverRemind = {
                                                            pendingRelease = null
                                                            onNeverRemindUpdate(rel.latestVersion)
                                                        },
                                                    )
                                                }
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Backup and restore",
                                                valueBadge = "Settings, playlists, history",
                                                icon = Icons.Outlined.Save,
                                                expanded = expandedSubmenuId == "backup",
                                                tag = "settings_group_backup",
                                                onClick = { handleSubmenuTap("backup") },
                                            ) {
                                                var selectedSections by rememberSaveable {
                                                    mutableStateOf(app.dazzit.player.core.BackupSection.entries.toSet())
                                                }
                                                val backupStatus = backups?.status?.collectAsStateWithLifecycle()?.value
                                                val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                                    contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
                                                ) { uri ->
                                                    if (uri != null) backups?.export(uri, selectedSections)
                                                }
                                                val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                                                ) { uri ->
                                                    if (uri != null) backups?.restore(uri, selectedSections)
                                                }
                                                app.dazzit.player.ui.components.SelectableBackupSettingsCard(
                                                    selectedSections = selectedSections,
                                                    statusMessage = backupStatus?.message,
                                                    enabled = backupStatus?.busy == false,
                                                    onToggleSection = { section, checked ->
                                                        selectedSections = if (checked) {
                                                            selectedSections + section
                                                        } else {
                                                            selectedSections - section
                                                        }
                                                    },
                                                    onExportBackup = { exportLauncher.launch("dazzit-backup.json") },
                                                    onImportBackup = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Security & Privacy",
                                                valueBadge = if (settings.allowLocalHttpForModules) "Local HTTP On" else "HTTPS Only",
                                                icon = Icons.Outlined.Security,
                                                expanded = expandedSubmenuId == "security_privacy",
                                                tag = "settings_group_security_privacy",
                                                onClick = { handleSubmenuTap("security_privacy") },
                                            ) {
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.Security,
                                                    title = "Allow HTTP for local servers",
                                                    checked = settings.allowLocalHttpForModules,
                                                    tag = "settings_allow_local_http_toggle",
                                                    onToggle = onSetAllowLocalHttpForModules,
                                                )
                                                FactLine(
                                                    "Module Sandbox",
                                                    if (settings.allowLocalHttpForModules) {
                                                        "Local RFC1918/loopback HTTP permitted; public hosts still enforce HTTPS"
                                                    } else {
                                                        "Strict HTTPS only · loopback/RFC1918/link-local blocked"
                                                    },
                                                )
                                                val legalUriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                                                FactLine(
                                                    "About",
                                                    "Dazz It! v${BuildConfig.VERSION_NAME} · Maintainer: androidoreo8 (jjjbal123@gmail.com)",
                                                )
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    TextButton(
                                                        onClick = {
                                                            runCatching {
                                                                legalUriHandler.openUri("https://github.com/androidoreo8/Dazz-It-/blob/main/PRIVACY.md")
                                                            }
                                                        },
                                                    ) { Text("Privacy Policy") }
                                                    TextButton(
                                                        onClick = {
                                                            runCatching {
                                                                legalUriHandler.openUri("https://github.com/androidoreo8/Dazz-It-/blob/main/TERMS.md")
                                                            }
                                                        },
                                                    ) { Text("Terms") }
                                                    TextButton(
                                                        onClick = {
                                                            runCatching {
                                                                legalUriHandler.openUri("https://github.com/androidoreo8/Dazz-It-/issues")
                                                            }
                                                        },
                                                    ) { Text("Report Issue") }
                                                }
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.MenuBook,
                                                    title = "Open-source licences",
                                                    value = "",
                                                    onClick = { showLicencesSheet = true },
                                                    tag = "settings_open_source_licences",
                                                )
                                            }
                                            SettingsSubmenuGroupCard(
                                                title = "Diagnostics",
                                                valueBadge = "${telemetry.totalFramesRecorded} frames",
                                                icon = Icons.Outlined.Analytics,
                                                expanded = expandedSubmenuId == "diagnostics",
                                                tag = "settings_group_diagnostics",
                                                onClick = { handleSubmenuTap("diagnostics") },
                                            ) {
                                                SettingsSwitchRow(
                                                    icon = Icons.Outlined.Analytics,
                                                    title = "Telemetry",
                                                    checked = settings.performanceTelemetryEnabled,
                                                    tag = "settings_telemetry_toggle",
                                                    onToggle = onSetPerformanceTelemetryEnabled,
                                                )
                                                DiagnosticsActionRow(
                                                    onCopyReport = {
                                                        val report = PerformanceTelemetry.formatReport(telemetry)
                                                        clipboardManager.setText(AnnotatedString(report))
                                                        onShowTransientStatus("Diagnostics copied")
                                                    },
                                                    onResetStats = {
                                                        PerformanceTelemetry.reset()
                                                        onShowTransientStatus("Diagnostics reset")
                                                    },
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ManageSearch,
                                                    title = "Songs with differing metadata and cover",
                                                    value = if (uiState.isScanningConflicts) {
                                                        "Scanning..."
                                                    } else {
                                                        "${uiState.metadataConflicts.size} flagged"
                                                    },
                                                    onClick = {
                                                        showConflictsSheet = true
                                                        if (uiState.metadataConflicts.isEmpty() && !uiState.isScanningConflicts) {
                                                            onScanMetadataConflicts()
                                                        }
                                                    },
                                                    tag = "settings_diagnostics_conflicts",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.ContentCopy,
                                                    title = "Potential Duplicates",
                                                    value = if (uiState.isScanningDuplicates) {
                                                        "Scanning..."
                                                    } else {
                                                        "${uiState.potentialDuplicates.size} groups"
                                                    },
                                                    onClick = {
                                                        showDuplicatesSheet = true
                                                        if (uiState.potentialDuplicates.isEmpty() && !uiState.isScanningDuplicates) {
                                                            onScanPotentialDuplicates()
                                                        }
                                                    },
                                                    tag = "settings_diagnostics_duplicates",
                                                )
                                                SettingsNavRow(
                                                    icon = Icons.Outlined.AutoAwesome,
                                                    title = "Add lyrics, cover, and metadata to all songs if matched",
                                                    value = uiState.batchEnrichProgress?.let { prog ->
                                                        if (prog.isRunning) "${prog.processed}/${prog.total}" else "Done"
                                                    } ?: "Batch",
                                                    onClick = { showBatchEnrichSheet = true },
                                                    tag = "settings_diagnostics_batch_enrich",
                                                )
                                                if (BuildConfig.DEBUG) {
                                                    SettingsNavRow(
                                                        icon = Icons.Outlined.AutoAwesome,
                                                        title = "Component Gallery (Debug)",
                                                        value = "Preview",
                                                        onClick = onOpenHigGallery,
                                                        tag = "settings_diagnostics_hig_gallery",
                                                    )
                                                }
                                                DiagnosticsOverviewCard(telemetry = telemetry)
                                                val diagContext = androidx.compose.ui.platform.LocalContext.current
                                                remember(diagContext) { app.dazzit.player.core.DazzerPointsState.ensureLoaded(diagContext) }
                                                val dazzerMode by app.dazzit.player.core.DazzerPointsState.displayMode.collectAsStateWithLifecycle()
                                                val showPlayCountPill by app.dazzit.player.core.DazzerPointsState.showPlayCountPill.collectAsStateWithLifecycle()
                                                Surface(
                                                    shape = ContinuousRoundedShape(HigRadius.group),
                                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                                ) {
                                                    Column(modifier = Modifier.fillMaxWidth()) {
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text("Dazzer Points Badge", style = MaterialTheme.typography.bodyMedium)
                                                            TextButton(
                                                                onClick = { app.dazzit.player.core.DazzerPointsState.cycle(diagContext) },
                                                                modifier = Modifier.testTag("settings_dazzer_points_mode_btn"),
                                                            ) {
                                                                Text(dazzerMode.title)
                                                            }
                                                        }
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(horizontal = 14.dp, vertical = 4.dp),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text("Play Counts Pill", style = MaterialTheme.typography.bodyMedium)
                                                            app.dazzit.player.ui.hig.HigSwitch(
                                                                checked = showPlayCountPill,
                                                                onCheckedChange = { app.dazzit.player.core.DazzerPointsState.setShowPlayCountPill(it, diagContext) },
                                                                modifier = Modifier.testTag("settings_play_counts_pill_switch"),
                                                            )
                                                        }
                                                    }
                                                }
                                                var playbackDiagRefresh by remember { mutableIntStateOf(0) }
                                                val playbackDiagText = remember(playbackDiagRefresh) {
                                                    app.dazzit.player.hardware.PlaybackDiagnosticsLog.readAll(diagContext)
                                                }
                                                val clipboardManager = LocalClipboardManager.current
                                                Surface(
                                                    shape = ContinuousRoundedShape(HigRadius.group),
                                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                                ) {
                                                    Column(
                                                        modifier = Modifier.padding(12.dp),
                                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            Text(
                                                                text = "Playback & Crash Log",
                                                                style = MaterialTheme.typography.titleSmall,
                                                            )
                                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                                TextButton(onClick = {
                                                                    clipboardManager.setText(AnnotatedString(playbackDiagText))
                                                                    onShowTransientStatus("Playback log copied")
                                                                }) { Text("Copy") }
                                                                TextButton(onClick = {
                                                                    app.dazzit.player.hardware.PlaybackDiagnosticsLog.clear(diagContext)
                                                                    playbackDiagRefresh += 1
                                                                }) { Text("Clear") }
                                                            }
                                                        }
                                                        Text(
                                                            text = playbackDiagText,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                                if (telemetry.locations.isNotEmpty()) {
                                                    SectionHeader("Slowest Locations", modifier = Modifier.padding(top = 4.dp))
                                                    telemetry.locations.forEach { loc ->
                                                        DiagnosticsLocationCard(stat = loc)
                                                    }
                                                }
                                                if (telemetry.operations.isNotEmpty()) {
                                                    SectionHeader("Operations", modifier = Modifier.padding(top = 4.dp))
                                                    DiagnosticsOperationsCard(ops = telemetry.operations)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                    }
                        }
                        SettingsRightEdgeScrollRail(
                            listState = categoryListState,
                            modifier = Modifier.align(Alignment.CenterEnd).padding(bottom = dockInset),
                        )
                }
                }
                }

                if (dockInset == 0.dp) Spacer(Modifier.height(with(density) { shadowSurfaceHeightPx.toDp() }))
            }

            // Lower Stack: Shadowed container (shortened-from-left Miniplayer -> XMB Category Tabs -> NavBar)
            // + independent Floating Search Pill on bottom-left (outside the shadow container).
            val activeOrFirst = uiState.activeTrack ?: uiState.queue.firstOrNull()
            var pillWidthPx by remember { mutableIntStateOf(0) }
            var pillHeightPx by remember { mutableIntStateOf(0) }
            var lowerChromeHeightPx by remember { mutableIntStateOf(0) }
            var miniplayerSlotHeightPx by remember { mutableIntStateOf(0) }
            val surfaceTopPadding = stitchDockTopPadding(isCompactVertical, collapseFraction, isShort)
            val measuredPillWidthDp = if (pillWidthPx > 0) {
                with(density) { pillWidthPx.toDp() }
            } else {
                56.dp
            }
            val pillReserveWidthDp by animateDpAsState(
                targetValue = measuredPillWidthDp + 8.dp,
                animationSpec = motion.smoothSpringSpec(),
                label = "settingsPillReserveWidth",
            )

            val settingsSearchFocusRequester = remember { FocusRequester() }
            LaunchedEffect(searchExpanded) {
                if (searchExpanded) {
                    runCatching { settingsSearchFocusRequester.requestFocus() }
                }
            }

            StitchDockDeck(
                backdrop = dockBackdrop,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { shadowSurfaceHeightPx = it.height },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .oneUiImeSearchDockPadding(imeVisible = hideBottomChromeForKeyboard),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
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
                                    top = surfaceTopPadding + 2.dp,
                                    bottom = if (hideBottomChromeForKeyboard) 8.dp else 4.dp,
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

                    if (!hideBottomChromeForKeyboard) {
                    if (showSettingsMiniplayer) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = adaptive.horizontalPadding)
                                .padding(top = surfaceTopPadding),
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
                                            Box(modifier = Modifier.weight(1f)) {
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
                                                    shareTransitionEnabled = collapseFraction < 0.5f,
                                                )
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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = stitchDockThumbBandHeight(isCompactVertical, isShort))
                                .graphicsLayer(compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                                            0f to Color.Transparent,
                                            0.07f to Color.Black,
                                            0.93f to Color.Black,
                                            1f to Color.Transparent,
                                        ),
                                        blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                                    )
                                },
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            XmbSettingsCategoryBar(
                                selectedIndex = selectedTab,
                                compact = isShort,
                                onSelect = { idx ->
                                    searchExpanded = false
                                    searchQuery = ""
                                    onSelectSettingsCategory(SettingsCategory.entries[idx])
                                },
                            )
                        }

                        if (!adaptive.useNavigationRail) {
                            Spacer(modifier = Modifier.height(adaptive.footerSpacing))
                            StitchPrimaryNavBar(
                                activeTab = PrimaryNavTab.SETTINGS,
                                onSelectTab = onNavigateTab,
                                onOpenNowPlaying = onOpenNowPlaying,
                                previousTab = uiState.previousNavTab,
                                hideStatusBar = settings.hideStatusBar,
                                batteryBarEnabled = settings.batteryBarIndicatorEnabled,
                                collapseFraction = collapseFraction,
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

            if (!hideBottomChromeForKeyboard && showSettingsMiniplayer) {
            val floatingClearGapPx = with(density) { (surfaceTopPadding + 10.dp).toPx() }
            val collapsedPillBottomOffsetPx = lowerChromeHeightPx + floatingClearGapPx
            val footerGapPx = with(density) { adaptive.footerSpacing.toPx() }
            val expandedCenterOffsetPx = if (uiState.isMiniplayerVisible && miniplayerSlotHeightPx > 0 && pillHeightPx > 0) {
                val bodyH = (miniplayerSlotHeightPx - footerGapPx).coerceAtLeast(pillHeightPx.toFloat())
                lowerChromeHeightPx + footerGapPx +
                    ((bodyH - pillHeightPx) * 0.5f).coerceAtLeast(0f)
            } else {
                collapsedPillBottomOffsetPx
            }
            val pillBottomOffsetPx = if (uiState.isMiniplayerVisible) {
                lerp(expandedCenterOffsetPx, collapsedPillBottomOffsetPx, collapseFraction)
            } else {
                collapsedPillBottomOffsetPx
            }

            if (uiState.settings.miniplayerManualToggleEnabled && canMorphMiniplayer) {
                app.dazzit.player.ui.components.MiniplayerManualToggleButton(
                    isCollapsed = collapseState.isCollapsed,
                    onToggle = { collapseState.toggle() },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = adaptive.horizontalPadding, bottom = with(density) { shadowSurfaceHeightPx.toDp() } + 10.dp),
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .padding(horizontal = adaptive.horizontalPadding),
                contentAlignment = Alignment.BottomStart,
            ) {
                NavigationGlass(
                        shape = CircleShape,
                        hazeState = dockBackdrop,
                    modifier = Modifier
                        .offset { IntOffset(0, -pillBottomOffsetPx.roundToInt()) }
                        .onSizeChanged {
                            pillWidthPx = it.width
                            pillHeightPx = it.height
                        }
                        .navMorphElement(app.dazzit.player.ui.components.NavMorphKeys.BOTTOM_ACTION_PILL)
                        .testTag("settings_bottom_search_dock"),
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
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
                                .size(48.dp)
                                .navMorphElement(app.dazzit.player.ui.components.NavMorphKeys.SEARCH_ACTION)
                                .applePressScale(0.92f)
                                .clip(CircleShape)
                                .testTag("settings_search_toggle"),
                        ) {
                            Icon(
                                imageVector = if (searchExpanded) Icons.Outlined.Close else Icons.Outlined.Search,
                                modifier = Modifier.glassIconShadow(),
                                contentDescription = if (searchExpanded) "Close settings search" else "Search settings",
                                tint = if (searchExpanded || searchQuery.isNotBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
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
            trackCount = uiState.queue.count { !it.isReferenceTone },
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
        val song1 = uiState.activeTrack ?: uiState.queue.firstOrNull()
        val song2 = uiState.upNextQueue.firstOrNull { it.id != song1?.id }
            ?: uiState.queue.firstOrNull { it.id != song1?.id }
        DixxitMixerSheet(
            song1 = song1,
            song2 = song2,
            onDismiss = { showDixxitSheet = false },
        )
    }

    if (showLicencesSheet) {
        LicencesSheet(onDismiss = { showLicencesSheet = false })
    }
}

private enum class RecentLimitKind {
    LOCAL,
    STREAMING,
}

@Composable
private fun OneUiSettingsCategoryHeader(
    category: SettingsCategory,
    height: androidx.compose.ui.unit.Dp,
) {
    val isCompact = height < 96.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .padding(horizontal = 4.dp, vertical = if (isCompact) 6.dp else 14.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(
            text = category.label,
            style = if (isCompact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun XmbSettingsCategoryBar(
    selectedIndex: Int,
    compact: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val scrollState = rememberScrollState()
    Column(modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // Show ~3 full items with a peek sliver of the next tab to invite horizontal swiping
            val itemWidth = maxWidth / 3.25f
            // The saved tab, or one that search jumped to, may sit outside the strip.
            val itemPx = with(LocalDensity.current) { itemWidth.toPx() }
            LaunchedEffect(selectedIndex, itemPx, scrollState.maxValue) {
                val view = itemPx * 3.25f
                val left = itemPx * selectedIndex
                if (scrollState.maxValue == Int.MAX_VALUE) return@LaunchedEffect
                if (left >= scrollState.value && left + itemPx <= scrollState.value + view) return@LaunchedEffect
                val target = (left - itemPx).roundToInt().coerceIn(0, scrollState.maxValue)
                if (motion.enabled) scrollState.animateScrollTo(target) else scrollState.scrollTo(target)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .dapScroll(scrollState, horizontal = true)
                    .horizontalScroll(scrollState),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsCategory.entries.forEachIndexed { idx, cat ->
                    val selected = idx == selectedIndex
                    val interactionSource = remember { MutableInteractionSource() }
                    val tint by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = motion.tweenSpec(200),
                        label = "settingsCatTint",
                    )
                    val indicatorColor by animateColorAsState(
                        targetValue = if (selected) MaterialTheme.colorScheme.primary
                        else Color.Transparent,
                        animationSpec = motion.tweenSpec(200),
                        label = "settingsCatBarColor",
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.07f else 1.0f,
                        animationSpec = motion.springSpec(dampingRatio = 0.78f, baseStiffness = 460f),
                        label = "settingsCatScale",
                    )
                    Box(
                        modifier = Modifier
                            .width(itemWidth)
                            .then(
                                if (compact) Modifier.heightIn(min = HigSpacing.minTouch)
                                else Modifier.minimumInteractiveComponentSize(),
                            )
                        .clickable(
                            interactionSource = interactionSource,
                            indication = if (selected) null else LocalIndication.current,
                            role = Role.Tab,
                            onClick = { if (!selected) onSelect(idx) },
                        )
                        .semantics { contentDescription = cat.label }
                        .padding(vertical = if (compact) 2.dp else 5.dp)
                        .testTag("settings_cat_$idx"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
                    ) {
                        Canvas(
                            modifier = Modifier
                                .size(if (compact) 20.dp else 24.dp)
                                .scale(iconScale),
                        ) {
                            val sx = size.width / 24f
                            val sy = size.height / 24f
                            val stroke = Stroke(
                                width = (if (selected) 1.75f else 1.65f).dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                            )
                            when (idx) {
                                SettingsCategory.PLAYER_UI.ordinal -> {
                                    listOf(6f, 12f, 18f).forEach { x ->
                                        drawLine(tint, Offset(x * sx, 4f * sy), Offset(x * sx, 20f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
                                    }
                                    drawCircle(tint, radius = 2f * sx, center = Offset(6f * sx, 9f * sy))
                                    drawCircle(tint, radius = 2f * sx, center = Offset(12f * sx, 15f * sy))
                                    drawCircle(tint, radius = 2f * sx, center = Offset(18f * sx, 10f * sy))
                                }
                                SettingsCategory.AUDIO_DAC.ordinal -> {
                                    // USB Dongle DAC icon (USB-C connector -> flex cable -> DAC body + output jack)
                                    drawRoundRect(
                                        tint,
                                        Offset(1.4f * sx, 10.6f * sy),
                                        Size(1.5f * sx, 2.8f * sy),
                                        CornerRadius(0.6f * sx),
                                        style = stroke,
                                    )
                                    drawRoundRect(
                                        tint,
                                        Offset(2.9f * sx, 9.2f * sy),
                                        Size(3.9f * sx, 5.6f * sy),
                                        CornerRadius(1.2f * sx),
                                        style = stroke,
                                    )
                                    val cable = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(6.8f * sx, 12f * sy)
                                        cubicTo(8.3f * sx, 10.4f * sy, 9.7f * sx, 13.6f * sy, 11.2f * sx, 12f * sy)
                                    }
                                    drawPath(cable, tint, style = stroke)
                                    drawRoundRect(
                                        tint,
                                        Offset(11.2f * sx, 7.6f * sy),
                                        Size(8.8f * sx, 8.8f * sy),
                                        CornerRadius(2.0f * sx),
                                        style = stroke,
                                    )
                                    drawCircle(
                                        tint,
                                        radius = 1.15f * sx,
                                        center = Offset(15.6f * sx, 12f * sy),
                                    )
                                    drawRoundRect(
                                        tint,
                                        Offset(20.0f * sx, 9.9f * sy),
                                        Size(2.3f * sx, 4.2f * sy),
                                        CornerRadius(0.9f * sx),
                                        style = stroke,
                                    )
                                }
                                SettingsCategory.LIBRARY_UI.ordinal -> {
                                    // Stacked books / bookshelf icon for Library Interface
                                    drawRoundRect(tint, Offset(4f * sx, 5f * sy), Size(16f * sx, 4.2f * sy), CornerRadius(1.2f * sx), style = stroke)
                                    drawRoundRect(tint, Offset(5.5f * sx, 9.8f * sy), Size(14.5f * sx, 4.2f * sy), CornerRadius(1.2f * sx), style = stroke)
                                    drawRoundRect(tint, Offset(3.5f * sx, 14.6f * sy), Size(16.5f * sx, 4.4f * sy), CornerRadius(1.2f * sx), style = stroke)
                                    drawLine(tint, Offset(8f * sx, 7.1f * sy), Offset(16f * sx, 7.1f * sy), strokeWidth = stroke.width * 0.7f, cap = StrokeCap.Round)
                                    drawLine(tint, Offset(9f * sx, 11.9f * sy), Offset(16f * sx, 11.9f * sy), strokeWidth = stroke.width * 0.7f, cap = StrokeCap.Round)
                                }
                                SettingsCategory.WIDGETS_UI.ordinal -> {
                                    // One wide widget over two small ones
                                    drawRoundRect(tint, Offset(3.5f * sx, 4f * sy), Size(17f * sx, 7f * sy), CornerRadius(2f * sx), style = stroke)
                                    drawRoundRect(tint, Offset(3.5f * sx, 14f * sy), Size(7f * sx, 6f * sy), CornerRadius(1.8f * sx), style = stroke)
                                    drawRoundRect(tint, Offset(13.5f * sx, 14f * sy), Size(7f * sx, 6f * sy), CornerRadius(1.8f * sx), style = stroke)
                                }
                                SettingsCategory.DSP_PEQ.ordinal -> {
                                    // Headphones icon swapped onto DSP/PEQ category
                                    val arc = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(4f * sx, 14f * sy)
                                        lineTo(4f * sx, 12f * sy)
                                        cubicTo(4f * sx, 7.6f * sy, 7.6f * sx, 4f * sy, 12f * sx, 4f * sy)
                                        cubicTo(16.4f * sx, 4f * sy, 20f * sx, 7.6f * sy, 20f * sx, 12f * sy)
                                        lineTo(20f * sx, 14f * sy)
                                    }
                                    drawPath(arc, tint, style = stroke)
                                    drawRoundRect(tint, Offset(3f * sx, 13f * sy), Size(3.5f * sx, 6f * sy), CornerRadius(1.5f * sx), style = stroke)
                                    drawRoundRect(tint, Offset(17.5f * sx, 13f * sy), Size(3.5f * sx, 6f * sy), CornerRadius(1.5f * sx), style = stroke)
                                }
                                SettingsCategory.STREAMING.ordinal -> {
                                    drawCircle(tint, 1.7f * sx, Offset(12f * sx, 19f * sy))
                                    for (r in listOf(6f, 10f, 14f)) {
                                        drawArc(tint, 225f, 90f, false,
                                            Offset((12f - r) * sx, (19f - r) * sy),
                                            Size(2 * r * sx, 2 * r * sy), style = stroke)
                                    }
                                }
                                else -> {
                                    drawCircle(tint, radius = 9f * sx, center = Offset(12f * sx, 12f * sy), style = stroke)
                                    drawLine(tint, Offset(12f * sx, 11f * sy), Offset(12f * sx, 16f * sy), strokeWidth = stroke.width, cap = StrokeCap.Round)
                                    drawCircle(tint, radius = 0.9f * sx, center = Offset(12f * sx, 8f * sy))
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(2.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(indicatorColor),
                        )
                    }
                }
            }
        }
        }
        // Subtle horizontal swipe progress bar matching Library's 3-item scrollable tab strip
        val maxScroll = scrollState.maxValue
        if (maxScroll > 0) {
            val scrollFrac = (scrollState.value.toFloat() / maxScroll.toFloat()).coerceIn(0f, 1f)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = if (compact) 1.dp else 3.dp)
                    .height(if (compact) 2.dp else 2.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
                val thumbW = (maxWidth * 0.42f).coerceAtLeast(36.dp)
                val travel = (maxWidth - thumbW).coerceAtLeast(0.dp)
                Box(
                    modifier = Modifier
                        .offset(x = travel * scrollFrac)
                        .width(thumbW)
                        .height(if (compact) 2.dp else 2.5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) app.dazzit.player.ui.hig.higHairline() else 1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
    }
}

@Composable
private fun AnimationSpeedSliderCard(
    enabled: Boolean,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.55f,
        animationSpec = motion.tweenSpec(200),
        label = "animSpeedCardAlpha",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HigRadius.group))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .animateContentSize(animationSpec = motion.springSpec(dampingRatio = 0.86f, baseStiffness = 380f))
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .alpha(contentAlpha),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Speed,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Animation Speed",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = formatAnimationSpeed(enabled, speed),
                style = MonoSmStyle,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings_animation_speed_value"),
            )
        }
        HigSlider(
            value = speed.coerceIn(0.4f, 2.0f),
            onValueChange = { raw ->
                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.4f, 2.0f)
                onSpeedChange(snapped)
            },
            enabled = enabled,
            valueRange = 0.4f..2.0f,
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 36.dp)
                .testTag("settings_animation_speed_slider"),
        )
    }
}

@Composable
internal fun SelectableOptionCard(
    icon: ImageVector,
    title: String,
    badge: String?,
    selected: Boolean,
    tag: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = motion.tweenSpec(200),
        label = "selectableCardBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        animationSpec = motion.tweenSpec(200),
        label = "selectableCardBorder",
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = motion.tweenSpec(200),
        label = "selectableCardTint",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .applePressScale(0.985f)
            .clip(RoundedCornerShape(HigRadius.group))
            .background(bgColor)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(HigRadius.group),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(22.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (badge != null) {
                    Text(
                        text = badge.uppercase(),
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HigCheckmark(
            visible = selected,
            size = 16.dp,
        )
    }
}

@Composable
internal fun FadeTargetChip(
    label: String,
    checked: Boolean,
    tag: String,
    onToggle: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val bgColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = motion.tweenSpec(180),
        label = "fadeChipBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        animationSpec = motion.tweenSpec(180),
        label = "fadeChipBorder",
    )
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = HigSpacing.minTouch)
            .applePressScale(0.95f)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(
                width = 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (checked) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    tag: String,
    onToggle: (Boolean) -> Unit,
) {
    val higColors = rememberHigColors()
    val sound = LocalInterfaceSound.current
    val rowShape = remember { ContinuousRoundedShape(HigRadius.group) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .higPressable(onClick = {
                onToggle(!checked)
                sound(toggleSound(!checked))
            }, pressedScale = 0.99f)
            .then(
                if (LocalGroupedRows.current) Modifier
                else Modifier.clip(rowShape).background(higColors.secondaryGroupedBackground, rowShape),
            )
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = higColors.accent, modifier = Modifier.size(22.dp).higIconMorph(checked))
        Text(
            text = title,
            style = HigType.body,
            color = higColors.label,
            modifier = Modifier.weight(1f),
        )
        HigSwitch(checked = checked, onCheckedChange = onToggle)
    }
}

/** True inside [SettingsGroup], where the group draws the card and its rows stay plain. */
internal val LocalGroupedRows = androidx.compose.runtime.compositionLocalOf { false }

/** Rows that belong together share one card, with a hairline between them. */
@Composable
internal fun SettingsGroup(header: String?, content: @Composable () -> Unit) {
    val colors = rememberHigColors()
    val shape = remember { ContinuousRoundedShape(HigRadius.group) }
    val hairline = app.dazzit.player.ui.hig.higHairline()
    var seams by remember { mutableStateOf(emptyList<Int>()) }
    Column(Modifier.fillMaxWidth()) {
        if (header != null) SectionHeader(header)
        androidx.compose.runtime.CompositionLocalProvider(LocalGroupedRows provides true) {
            androidx.compose.ui.layout.Layout(
                content = content,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.secondaryGroupedBackground)
                    .drawWithContent {
                        drawContent()
                        seams.forEach { y ->
                            drawLine(
                                colors.separator,
                                Offset(50.dp.toPx(), y.toFloat()),
                                Offset(size.width, y.toFloat()),
                                hairline.toPx(),
                            )
                        }
                    },
            ) { measurables, constraints ->
                val rows = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
                layout(constraints.maxWidth, rows.sumOf { it.height }) {
                    var y = 0
                    val found = mutableListOf<Int>()
                    rows.forEach { row ->
                        if (row.height > 0 && y > 0) found += y
                        row.place(0, y)
                        y += row.height
                    }
                    if (seams != found) seams = found
                }
            }
        }
    }
}

/** One row that shows the current choice and opens the rest on its own sheet. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSubmenuGroupCard(
    title: String,
    valueBadge: String,
    icon: ImageVector,
    expanded: Boolean,
    tag: String,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    SettingsNavRow(icon = icon, title = title, value = valueBadge, onClick = onClick, tag = tag)
    if (!expanded) return
    app.dazzit.player.ui.hig.HigSheet(
        onDismissRequest = onClick,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            LocalGroupedRows provides false,
            app.dazzit.player.ui.hig.LocalListSectionInset provides 0.dp,
        ) {
            val scroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .dapScroll(scroll)
                    .verticalScroll(scroll)
                    .padding(horizontal = LocalDazzitAdaptive.current.horizontalPadding)
                    .padding(bottom = HigSpacing.x3),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Text(
                    text = title,
                    style = HigType.title2,
                    color = rememberHigColors().label,
                    modifier = Modifier.padding(horizontal = HigSpacing.half, vertical = HigSpacing.x1),
                )
                content()
            }
        }
    }
}

@Composable
internal fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    val higColors = rememberHigColors()
    Text(
        text = title.uppercase(Locale.US),
        style = HigType.footnote,
        color = higColors.secondaryLabel,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp),
    )
}

@Composable
internal fun FactLine(label: String, value: String) {
    if (value.length > 22) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MonoMdStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false).padding(end = 12.dp),
            )
            Text(
                text = value,
                style = MonoMdStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit,
    tag: String,
) {
    val higColors = rememberHigColors()
    val rowShape = remember { ContinuousRoundedShape(HigRadius.group) }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .higPressable(onClick = onClick, pressedScale = 0.99f)
            .then(
                if (LocalGroupedRows.current) Modifier
                else Modifier.clip(rowShape).background(higColors.secondaryGroupedBackground, rowShape),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(tag),
    ) {
        val stackVertically = maxWidth < 320.dp || (maxWidth < 410.dp && title.length + value.length > 22) || value.length > 16
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = higColors.accent,
                modifier = Modifier.size(22.dp),
            )
            if (stackVertically) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = title,
                        style = HigType.body,
                        color = higColors.label,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (value.isNotBlank()) {
                        Text(
                            text = value,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = value,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PlayerNavTargetRow(
    selected: PlayerNavButtonTarget,
    onSelect: (PlayerNavButtonTarget) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HigRadius.group))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selected != PlayerNavButtonTarget.OFF) {
                PlayerNavTargetIcon(
                    target = selected,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Home / Nav Button",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (selected == PlayerNavButtonTarget.OFF) "Hidden on player screens"
                    else "Opens ${selected.title} with its matching icon",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PlayerNavButtonTarget.entries.forEach { target ->
                val isSelected = target == selected
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.surfaceContainer,
                    animationSpec = motion.tweenSpec(180),
                    label = "playerNavChipBg",
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    animationSpec = motion.tweenSpec(180),
                    label = "playerNavChipBorder",
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .applePressScale(0.95f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bgColor)
                        .border(
                            width = 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onSelect(target) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("settings_player_nav_${target.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = target.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun UiSoundOutputChannelRow(
    title: String,
    selected: UiSoundOutputChannel,
    tagPrefix: String,
    onSelect: (UiSoundOutputChannel) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(HigRadius.group))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.VolumeUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = selected.badge,
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UiSoundOutputChannel.entries.forEach { channel ->
                val isSelected = channel == selected
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.surfaceContainer,
                    animationSpec = motion.tweenSpec(180),
                    label = "${tagPrefix}_bg_${channel.name}",
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    animationSpec = motion.tweenSpec(180),
                    label = "${tagPrefix}_border_${channel.name}",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .defaultMinSize(minHeight = 48.dp)
                        .applePressScale(0.95f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bgColor)
                        .border(
                            width = 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onSelect(channel) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("${tagPrefix}_${channel.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = channel.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartupPageRow(
    selected: StartupPageMode,
    onSelect: (StartupPageMode) -> Unit,
    place: String? = null,
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HigRadius.group))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Apps,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Startup Page",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StartupPageMode.entries.forEach { mode ->
                val isSelected = mode == selected
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.surfaceContainer,
                    animationSpec = motion.tweenSpec(180),
                    label = "startupChipBg_${mode.name}",
                )
                val borderColor by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    animationSpec = motion.tweenSpec(180),
                    label = "startupChipBorder_${mode.name}",
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = HigSpacing.minTouch)
                        .applePressScale(0.95f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bgColor)
                        .border(
                            width = 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onSelect(mode) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("settings_startup_page_${mode.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (mode == StartupPageMode.LIBRARY_PLACE && isSelected && !place.isNullOrBlank()) place else mode.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DapSettingsRow() {
    val open = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    SettingsNavRow(Icons.Outlined.Tune, "DAP controls", "Buttons & Home", { open.value = true }, "settings_dap")
    if (open.value) app.dazzit.player.dap.DapSettings { open.value = false }
}

@Composable
private fun PerformanceSwitch() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state = PlayerControls.performance(context)
    SettingsSwitchRow(Icons.Outlined.SlowMotionVideo, "Performance mode", state.value, "settings_performance") {
        state.value = it
        PlayerControls.prefs(context).edit().putBoolean("performance", it).apply()
    }
}

/**
 * Non-blocking right-edge scroll indicator paired with generous right-side slider padding
 * so thumb-scrolling on the right margin scrolls smoothly without accidentally dragging sliders
 * or blocking taps on switches and rows.
 */
@Composable
private fun SettingsRightEdgeScrollRail(
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val showIndicator = listState.isScrollInProgress
    val pillAlpha by animateFloatAsState(
        targetValue = if (showIndicator) 0.34f else 0f,
        animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
        label = "settingsRightEdgeScrollAlpha",
    )
    if (pillAlpha <= 0.01f) return

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(end = 5.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = pillAlpha)),
        )
    }
}
