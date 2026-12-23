package app.dazzit.player.ui.screens

import app.dazzit.player.BuildConfig
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSwitch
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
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
import app.dazzit.player.ui.components.rememberIsImeVisible
import app.dazzit.player.ui.components.rememberScrollChromeCollapseState
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.components.DixxitMixerSheet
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
    pickedRepairCoverBytes: ByteArray? = null,
    onClearPickedRepairCover: () -> Unit = {},
    onPickRepairCoverImage: () -> Unit = {},
    onSearchRepairMetadata: (String, String, String) -> Unit = { _, _, _ -> },
    onClearRepairSearchResults: () -> Unit = {},
    onApplyRepairMetadataAndCover: (
        LibraryTrack,
        String,
        String,
        String,
        ByteArray?,
        String?,
    ) -> Unit = { _, _, _, _, _, _ -> },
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
    onBuildBackupJson: (Set<app.dazzit.player.core.BackupSection>) -> String = { "{}" },
    onApplyBackupJson: (String, Set<app.dazzit.player.core.BackupSection>) -> Result<app.dazzit.player.core.BackupRestoreSummary> = { _, _ ->
        Result.failure(IllegalStateException("Backup restore unavailable"))
    },
    onImportThemePackJson: (String) -> Boolean = { false },
    smartLyricStates: Map<String, app.dazzit.player.core.SmartLyricDownloadState> = emptyMap(),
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
    var editingRepairTrack by remember { mutableStateOf<LibraryTrack?>(null) }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val activeCategory = uiState.settings.lastSettingsCategory
    var selectedSubmenuId by rememberSaveable(activeCategory) { mutableStateOf<String?>(null) }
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
    val canMorphMiniplayer = uiState.isMiniplayerVisible && !adaptive.useNavigationRail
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

    val isObbyShell = app.dazzit.player.ui.components.LocalAppUiShell.current == app.dazzit.player.ui.components.AppUiShell.OBBY
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isObbyShell) Color.Black else Color.Transparent),
    ) {
        if (adaptive.useNavigationRail) {
            StitchPrimaryNavRail(
                activeTab = PrimaryNavTab.SETTINGS,
                onSelectTab = onNavigateTab,
                onOpenNowPlaying = onOpenNowPlaying,
            )
        }

        var shadowSurfaceHeightPx by remember { mutableIntStateOf(0) }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.Transparent),
        ) {
            if (!isObbyShell) {
                XmbSilkWaveBackdrop(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .align(Alignment.TopCenter),
                    alpha = 0.07f,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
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

                val normalizedQuery = searchQuery.trim().lowercase(Locale.US)
                if (normalizedQuery.isNotBlank()) {
                    fun matches(vararg keywords: String): Boolean =
                        keywords.any { it.lowercase(Locale.US).contains(normalizedQuery) }

                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .nestedScroll(collapseState.nestedScrollConnection)
                            .observeVerticalScrollForChrome(collapseState)
                            .testTag("settings_search_results"),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        var matchCount = 0

                        // PLAYER UI
                        if (matches("style", "player ui", "player studio", "studio", "preview", "customize", "cassette", "vinyl", "cd player", "cd tray", "discman", "tray", "full-disc", "full disc", "tonearm", "cover flow", "seekbar", "wave", "size", "scale", "opacity", "translucency", "transition", "droplet", "paint", "morph", "z-index")) {
                            matchCount++
                            item(key = "srch_style_seekbar") {
                                SectionHeader("Player Interface")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsNavRow(
                                        icon = Icons.Outlined.Tune,
                                        title = "Player UI Studio",
                                        value = settings.playerUiStyle.title,
                                        onClick = onOpenPlayerUiStudio,
                                        tag = "settings_search_open_player_ui_studio",
                                    )
                                    MiniplayerTransitionStyle.entries.forEach { trStyle ->
                                        SelectableOptionCard(
                                            icon = if (trStyle == MiniplayerTransitionStyle.PAINT_DROPLET) {
                                                Icons.Outlined.AutoAwesome
                                            } else {
                                                Icons.Outlined.Tune
                                            },
                                            title = "Open Transition · ${trStyle.title}",
                                            badge = if (trStyle == MiniplayerTransitionStyle.PAINT_DROPLET) "~750ms" else "Behind",
                                            selected = settings.miniplayerTransitionStyle == trStyle,
                                            tag = "settings_search_transition_${trStyle.name.lowercase()}",
                                            onClick = { onSelectMiniplayerTransitionStyle(trStyle) },
                                        )
                                    }
                                }
                            }
                        }
                        if (matches("gesture", "swipe", "play up", "play down", "mode left", "mode right", "transport")) {
                            matchCount++
                            item(key = "srch_gestures") {
                                SectionHeader("Transport Gestures")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsNavRow(Icons.Outlined.ArrowUpward, "Play · Up", settings.playSwipeUpAction.title, { editingSlot = GestureSlot.PLAY_UP }, "settings_search_play_up")
                                    SettingsNavRow(Icons.Outlined.ArrowDownward, "Play · Down", settings.playSwipeDownAction.title, { editingSlot = GestureSlot.PLAY_DOWN }, "settings_search_play_down")
                                    SettingsNavRow(Icons.AutoMirrored.Outlined.ArrowBack, "Mode · Left", settings.modeSwipeLeftAction.title, { editingSlot = GestureSlot.MODE_LEFT }, "settings_search_mode_left")
                                    SettingsNavRow(Icons.AutoMirrored.Outlined.ArrowForward, "Mode · Right", settings.modeSwipeRightAction.title, { editingSlot = GestureSlot.MODE_RIGHT }, "settings_search_mode_right")
                                }
                            }
                        }
                        if (matches("fade", "auto-fade", "ghost", "timer", "hud", "controls")) {
                            matchCount++
                            item(key = "srch_autofade") {
                                SectionHeader("Auto-Fade")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsNavRow(Icons.Outlined.Timer, "Controls Auto-Fade", formatFadeSeconds(settings.controlsFadeSeconds), { editingFadeSlot = FadeTimerSlot.CONTROLS }, "settings_search_controls_fade")
                                    SettingsNavRow(Icons.Outlined.Subtitles, "Track Text Auto-Fade", formatFadeSeconds(settings.textFadeSeconds), { editingFadeSlot = FadeTimerSlot.TEXT }, "settings_search_text_fade")
                                    SettingsNavRow(Icons.Outlined.VisibilityOff, "Status HUD Auto-Fade", formatFadeSeconds(settings.hudFadeSeconds), { editingFadeSlot = FadeTimerSlot.HUD }, "settings_search_hud_fade")
                                    SettingsSwitchRow(Icons.Outlined.BlurOn, "Ghost Fade", settings.fadeGhostOpacity, "settings_search_ghost_fade", onSetFadeGhostOpacity)
                                }
                            }
                        }
                        if (matches("performance", "animation", "speed", "status bar", "battery", "startup", "remaining", "wave overlay", "center player", "chrome")) {
                            matchCount++
                            item(key = "srch_display_chrome") {
                                SectionHeader("Display & Chrome")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (matches("performance", "animation", "speed")) {
                                        PerformanceSwitch()
                                    SettingsSwitchRow(Icons.Outlined.SlowMotionVideo, "Animations", settings.animationsEnabled, "settings_search_animations", onSetAnimationsEnabled)
                                        AnimationSpeedSliderCard(settings.animationsEnabled, settings.animationSpeed, onSetAnimationSpeed)
                                    }
                                    if (matches("status bar", "battery", "hide")) {
                                        SettingsSwitchRow(Icons.Outlined.Fullscreen, "Hide Status Bar", settings.hideStatusBar, "settings_search_hide_status", onSetHideStatusBar)
                                        SettingsSwitchRow(Icons.Outlined.BatteryStd, "Battery Indicator", settings.batteryBarIndicatorEnabled, "settings_search_battery_bar", onSetBatteryBarIndicatorEnabled)
                                    }
                                    if (matches("startup", "page")) {
                                        StartupPageRow(settings.startupPageMode, onSetStartupPageMode)
                                    }
                                    if (matches("remaining", "time", "wave", "center player")) {
                                        SettingsSwitchRow(Icons.Outlined.Schedule, "Remaining Time", settings.showRemainingTime, "settings_search_remaining_time", onSetShowRemainingTime)
                                        SettingsSwitchRow(Icons.Outlined.Waves, "Wave Overlay", settings.showArtworkWaveOverlay, "settings_search_wave_overlay", onSetShowArtworkWaveOverlay)
                                        SettingsSwitchRow(Icons.Outlined.Verified, "Audio Codec Logo", settings.showAudioCodecBadge, "settings_search_audio_codec_badge", onSetShowAudioCodecBadge)
                                        PlayerNavTargetRow(settings.playerNavButtonTarget, onSetPlayerNavButtonTarget)
                                    }
                                }
                            }
                        }
                        if (matches("lyric", "romanize", "caption", "backdrop", "font", "size", "align", "cache", "japanese", "chinese", "korean", "provider", "lrclib", "karalyr", "netease", "kugou", "qq", "lyrics.ovh", "custom", "window", "apple", "spotify", "youtube", "karaoke", "cinema", "minimal", "offset", "delay", "advance", "behavior", "word", "disappear", "fade", "single line")) {
                            matchCount++
                            item(key = "srch_lyrics") {
                                SectionHeader("Lyrics & Romanization")
                                Spacer(Modifier.height(6.dp))
                                LyricsCustomizationSection(
                                    settings = settings,
                                    tagPrefix = "settings_search_",
                                    onSetAutoRomanizeLyrics = onSetAutoRomanizeLyrics,
                                    onSetSwapRomanizationAsMain = onSetSwapRomanizationAsMain,
                                    onSetMiniLyricsStyle = onSetMiniLyricsStyle,
                                    onSetLyricsAnimationStyle = onSetLyricsAnimationStyle,
                                    onSetShowBottomLyricsCaption = onSetShowBottomLyricsCaption,
                                    onSetLyricsCanvasBackdrop = onSetLyricsCanvasBackdrop,
                onSetTrackArtworkVideoEnabled = onSetTrackArtworkVideoEnabled,
                onSetPlayAlongsideOtherApps = onSetPlayAlongsideOtherApps,
                onSetStreamQualityWifi = onSetStreamQualityWifi,
                onSetStreamQualityCellular = onSetStreamQualityCellular,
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
                        }
                        if (matches("dap", "home", "launcher", "wheel", "buttons", "scroll", "physics", "auto-play", "first-tap", "smart transition", "smart dj", "voice")) {
                            matchCount++
                            item(key = "srch_behavior") {
                                SectionHeader("Scroll & Smart DJ")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    DapSettingsRow()
                                    SettingsSwitchRow(Icons.Outlined.PlayCircleOutline, "Auto-Play Select", settings.autoPlayOnLibrarySelect, "settings_search_autoplay", onSetAutoPlayOnLibrarySelect)
                                    SettingsSwitchRow(Icons.Outlined.TouchApp, "First-Tap Play", settings.firstTapInstaPlay, "settings_search_first_tap", onSetFirstTapInstaPlay)
                                    SettingsSwitchRow(Icons.Outlined.AutoAwesome, "Smart Transitions", settings.smartTransitions, "settings_search_smart_transitions", onSetSmartTransitions)
                                    SettingsSwitchRow(Icons.Outlined.RecordVoiceOver, "Smart DJ Voice", settings.smartDjVoice, "settings_search_smart_dj", onSetSmartDjVoice)
                                }
                            }
                        }

                        // STREAMING
                        if (matches("stream", "youtube", "opus", "stats", "merge", "recently added", "limit", "spotify", "canvas", "sp_dc", "playlist", "sync", "client-token", "pathfinder", "canvaz", "addon", "web module", "module", "manifest", "allowlist", "sandbox", "http", "local server", "monochrome", "muzo", "flacdownloader", "github", "source", "scrobble", "last.fm", "libre.fm", "listenbrainz", "discord", "rich presence")) {
                            matchCount++
                            item(key = "srch_streaming") {
                                SectionHeader("Streaming")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (matches("stream", "youtube", "opus", "spotify", "canvas", "sp_dc", "playlist", "sync", "client-token", "pathfinder", "canvaz", "addon", "web module", "module", "manifest", "allowlist", "sandbox", "http", "local server", "monochrome", "muzo", "flacdownloader", "github", "source", "scrobble", "last.fm", "libre.fm", "listenbrainz", "discord", "rich presence")) {
                                        StreamingSettings(
                                            options = uiState.streaming,
                                            report = uiState.opusReport,
                                            onOpenSpotifyLogin = onOpenSpotifyLogin,
                                            onOpenModuleDetails = onOpenModuleDetails,
                                        )
                                    }
                                    SettingsSwitchRow(Icons.AutoMirrored.Outlined.CompareArrows, "Merge Stats", settings.mergeListeningStats, "settings_search_merge_stats", onSetMergeListeningStats)
                                    SettingsNavRow(Icons.Outlined.Schedule, "Streaming Recently Added Limit", "${settings.streamingRecentlyAddedLimit} tracks", { editingRecentLimitKind = RecentLimitKind.STREAMING }, "settings_search_streaming_limit")
                                }
                            }
                        }

                        // AUDIO / DAC
                        if (matches("dac", "usb", "probe", "bit-perfect", "direct usb", "dsd", "dop", "scan", "add & scan", "facts", "buffer", "dap", "surfans", "fiio", "hiby", "shanling", "ibasso", "rate-match", "internal dac")) {
                            matchCount++
                            item(key = "srch_dac") {
                                val realCount = uiState.queue.count { !it.isReferenceTone }
                                SectionHeader("Audio & DAC")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsNavRow(Icons.Outlined.ManageSearch, "Add & Scan", if (uiState.isScanningLibrary) "Scanning..." else "$realCount tracks", { showIndexingScanSheet = true }, "settings_search_open_files")
                                    SettingsNavRow(Icons.Outlined.Usb, "USB DAC Probe", uiState.usbDacName ?: uiState.outputFacts?.deviceType?.name ?: "Scan", onOpenProbe, "settings_search_open_probe")
                                    SettingsNavRow(Icons.Outlined.WifiTethering, "DAC It!", if (uiState.receiverSnapshot.listening) ":${uiState.receiverSnapshot.controlPort}" else "Off", onOpenStreamReceiver, "settings_search_open_stream_receiver")
                                    SettingsSwitchRow(Icons.Outlined.Verified, "Bit-Perfect Mode", settings.tierABitPerfectEnabled, "settings_search_tier_a", onSetTierABitPerfectEnabled)
                                    SettingsSwitchRow(Icons.Outlined.Usb, "Direct USB", settings.tierBUsbExclusiveEnabled, "settings_search_tier_b", onSetTierBUsbExclusiveEnabled)
                                    if (matches("dsd", "dop")) {
                                        DsdOutputMode.entries.forEach { mode ->
                                            SelectableOptionCard(Icons.Outlined.GraphicEq, "DSD · ${mode.title}", mode.badge, settings.dsdOutputMode == mode, "settings_search_dsd_${mode.name.lowercase()}", mode.subtitle) {
                                                onSetDsdOutputMode(mode)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // LIBRARY UI
                        if (matches(
                                "library ui", "library studio", "library theme", "studio", "preview", "customize",
                                "default", "arc", "card deck", "cluster", "door flip", "3d wall", "cover flow", "book spread",
                            )
                        ) {
                            matchCount++
                            item(key = "srch_lib_studio") {
                                SectionHeader("Library Interface")
                                Spacer(Modifier.height(6.dp))
                                SettingsNavRow(
                                    icon = Icons.Outlined.Tune,
                                    title = "Library UI Studio",
                                    value = settings.libraryTheme.title,
                                    onClick = onOpenLibraryUiStudio,
                                    tag = "settings_search_open_library_ui_studio",
                                )
                            }
                        }
                        if (matches("sound", "ui sound", "sfx", "click", "volume", "rescan", "indexing", "recently added", "local", "folder", "media", "notification", "system", "player sound", "vinyl", "cassette", "cd", "cd tray", "disc")) {
                            matchCount++
                            item(key = "srch_sounds_indexing") {
                                val realCount = uiState.queue.count { !it.isReferenceTone }
                                SectionHeader("UI Sounds & Library Indexing")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (matches("sound", "ui sound", "sfx", "click", "volume", "media", "notification", "system", "player sound", "vinyl", "cassette", "cd", "cd tray", "disc")) {
                                        SettingsSwitchRow(Icons.Outlined.VolumeUp, "Library UI Sounds", settings.libraryUiSoundsEnabled, "settings_search_ui_sounds", onSetUiSoundsEnabled)
                                        UiSoundOutputChannelRow(
                                            title = "Library Sound Output",
                                            selected = settings.libraryUiSoundChannel,
                                            tagPrefix = "settings_search_library_ui_sound_channel",
                                            onSelect = onSetLibraryUiSoundChannel,
                                        )
                                        SettingsSwitchRow(Icons.Outlined.VolumeUp, "Player UI Sounds", settings.playerUiSoundsEnabled, "settings_search_player_ui_sounds", onSetPlayerUiSoundsEnabled)
                                        UiSoundOutputChannelRow(
                                            title = "Player Sound Output",
                                            selected = settings.playerUiSoundChannel,
                                            tagPrefix = "settings_search_player_ui_sound_channel",
                                            onSelect = onSetPlayerUiSoundChannel,
                                        )
                                        UiSoundVolumeSliderCard(settings.libraryUiSoundsEnabled || settings.playerUiSoundsEnabled, settings.uiSoundVolume, onSetUiSoundVolume)
                                        SettingsSwitchRow(Icons.Outlined.VolumeOff, "Mute Library Sounds While Playing", settings.muteUiSoundsWhilePlaying, "settings_search_ui_sounds_mute", onSetMuteUiSoundsWhilePlaying)
                                    }
                                    if (matches("rescan", "indexing", "recently added", "local", "folder", "scan", "metadata", "cover", "art", "tag")) {
                                        SettingsSwitchRow(Icons.Outlined.AutoAwesome, "Auto Online Art & Tags", settings.onlineMetadataAndArtEnabled, "settings_search_online_metadata_art", onSetOnlineMetadataAndArtEnabled)
                                        SettingsNavRow(Icons.Outlined.Schedule, "Auto-Rescan", formatRescanInterval(settings.rescanIntervalValue, settings.rescanIntervalUnit), { editingRescanInterval = true }, "settings_search_rescan_interval")
                                        SettingsNavRow(Icons.Outlined.ManageSearch, "Add & Scan", if (uiState.isScanningLibrary) "Scanning..." else "$realCount tracks", { showIndexingScanSheet = true }, "settings_search_rescan_now")
                                        SettingsNavRow(Icons.Outlined.Schedule, "Local Recently Added Limit", "${settings.localRecentlyAddedLimit} tracks", { editingRecentLimitKind = RecentLimitKind.LOCAL }, "settings_search_local_limit")
                                    }
                                }
                            }
                        }

                        // DSP / PEQ
                        if (matches("eq", "equalizer", "peq", "geq", "dsp", "dither", "tone", "432", "432hz", "tuning", "varispeed", "speed", "tube", "triode", "pentode", "300b", "el34", "kt88", "12ax7", "amp", "saturation", "harmonic")) {
                            matchCount++
                            item(key = "srch_dsp") {
                                val modeSummary = when {
                                    settings.graphicEqEnabled -> "10-Band GEQ"
                                    uiState.eqEnabled -> uiState.eqPreset.name
                                    else -> "Bypass"
                                }
                                SectionHeader("DSP & Equalizer")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsNavRow(Icons.Outlined.GraphicEq, "Equalizer", modeSummary, onOpenEq, "settings_search_open_eq")
                                    Tuning432Card(settings = settings.tuning432, onUpdate = onSetTuning432)
                                    TubeAmpSimulatorCard(settings = settings.tubeAmp, onUpdate = onSetTubeAmp)
                                    DitherCustomizableCard(settings = settings.ditherSettings, onUpdate = onSetDitherSettings)
                                }
                            }
                        }

                        // ADVANCED
                        if (matches("update", "dark", "theme", "telemetry", "diagnostic", "report", "memory", "fps", "jank", "metadata", "cover", "duplicate", "enrich", "batch", "security", "privacy", "terms", "tos", "legal", "about", "issue", "bug", "support", "contact", "http", "local server", "sandbox", "ssrf", "dazzer", "points", "score", "grade", "badge", "crash", "log")) {
                            matchCount++
                            item(key = "srch_advanced") {
                                SectionHeader("Advanced & Diagnostics")
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SettingsSwitchRow(Icons.Outlined.Security, "Allow HTTP for local servers", settings.allowLocalHttpForModules, "settings_search_allow_local_http", onSetAllowLocalHttpForModules)
                                    SettingsSwitchRow(Icons.Outlined.DarkMode, "Dark Surface", settings.darkTheme, "settings_search_dark_theme", onToggleDarkTheme)
                                    SettingsSwitchRow(Icons.Outlined.Analytics, "Performance Telemetry", settings.performanceTelemetryEnabled, "settings_search_telemetry", onSetPerformanceTelemetryEnabled)
                                    val searchDazzerMode by app.dazzit.player.core.DazzerPointsState.displayMode.collectAsStateWithLifecycle()
                                    SettingsNavRow(
                                        icon = Icons.Outlined.AutoAwesome,
                                        title = "Dazzer Points Badge",
                                        value = searchDazzerMode.title,
                                        onClick = { app.dazzit.player.core.DazzerPointsState.cycle() },
                                        tag = "settings_search_dazzer_points_mode",
                                    )
                                    SettingsNavRow(
                                        icon = Icons.Outlined.ManageSearch,
                                        title = "Songs with differing metadata and cover",
                                        value = if (uiState.isScanningConflicts) "Scanning..." else "${uiState.metadataConflicts.size} flagged",
                                        onClick = {
                                            showConflictsSheet = true
                                            if (uiState.metadataConflicts.isEmpty() && !uiState.isScanningConflicts) {
                                                onScanMetadataConflicts()
                                            }
                                        },
                                        tag = "settings_search_diagnostics_conflicts",
                                    )
                                    SettingsNavRow(
                                        icon = Icons.Outlined.ContentCopy,
                                        title = "Potential Duplicates",
                                        value = if (uiState.isScanningDuplicates) "Scanning..." else "${uiState.potentialDuplicates.size} groups",
                                        onClick = {
                                            showDuplicatesSheet = true
                                            if (uiState.potentialDuplicates.isEmpty() && !uiState.isScanningDuplicates) {
                                                onScanPotentialDuplicates()
                                            }
                                        },
                                        tag = "settings_search_diagnostics_duplicates",
                                    )
                                    SettingsNavRow(
                                        icon = Icons.Outlined.AutoAwesome,
                                        title = "Add lyrics, cover, and metadata to all songs if matched",
                                        value = if (uiState.batchEnrichProgress?.isRunning == true) "Running..." else "Batch",
                                        onClick = { showBatchEnrichSheet = true },
                                        tag = "settings_search_diagnostics_batch_enrich",
                                    )
                                }
                            }
                        }

                        if (matchCount == 0) {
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
                        if (selectedSubmenuId != id) {
                            selectedSubmenuId = id
                        } else {
                            expandedSubmenuId = if (expandedSubmenuId == id) null else id
                        }
                    }

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val oneUiHeaderHeight = if (maxHeight < 280.dp) {
                            (maxHeight * 0.28f).coerceAtLeast(52.dp)
                        } else {
                            (maxHeight * 0.48f).coerceIn(136.dp, 350.dp)
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(collapseState.nestedScrollConnection)
                                .testTag("settings_category_list_${category.name.lowercase()}"),
                            contentPadding = PaddingValues(horizontal = adaptive.horizontalPadding, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(key = "oneui_half_header_${category.name}") {
                                OneUiSettingsCategoryHeader(
                                    category = category,
                                    height = oneUiHeaderHeight,
                                )
                            }
                            when (category) {
                            SettingsCategory.PLAYER_UI -> {
                                item(key = "btn_player_ui_studio") {
                                    SettingsNavRow(
                                        icon = Icons.Outlined.Tune,
                                        title = "Player UI Studio",
                                        value = settings.playerUiStyle.title,
                                        onClick = onOpenPlayerUiStudio,
                                        tag = "settings_open_player_ui_studio",
                                    )
                                }

                                item(key = "grp_miniplayer_transition") {
                                    SettingsSubmenuGroupCard(
                                        title = "Miniplayer Open Transition",
                                        valueBadge = settings.miniplayerTransitionStyle.title,
                                        icon = Icons.Outlined.AutoAwesome,
                                        selected = selectedSubmenuId == "miniplayer_transition",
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

                            item(key = "grp_player_ui_sounds") {
                                SettingsSubmenuGroupCard(
                                    title = "Player UI Sounds",
                                    valueBadge = if (settings.playerUiSoundsEnabled) settings.playerUiSoundChannel.badge else "Off",
                                    icon = Icons.Outlined.VolumeUp,
                                    selected = selectedSubmenuId == "player_ui_sounds",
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
                            }

                            item(key = "grp_gestures") {
                                SettingsSubmenuGroupCard(
                                    title = "Transport Gestures",
                                    valueBadge = "4 slots",
                                    icon = Icons.Outlined.Swipe,
                                    selected = selectedSubmenuId == "gestures",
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
                                }
                            }

                            item(key = "grp_autofade") {
                                SettingsSubmenuGroupCard(
                                    title = "Auto-Fade",
                                    valueBadge = formatFadeSeconds(settings.controlsFadeSeconds),
                                    icon = Icons.Outlined.Timer,
                                    selected = selectedSubmenuId == "autofade",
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
                            }

                            item(key = "grp_display_chrome") {
                                SettingsSubmenuGroupCard(
                                    title = "Display & Chrome",
                                    valueBadge = formatAnimationSpeed(settings.animationsEnabled, settings.animationSpeed),
                                    icon = Icons.Outlined.SlowMotionVideo,
                                    selected = selectedSubmenuId == "display_chrome",
                                    expanded = expandedSubmenuId == "display_chrome",
                                    tag = "settings_group_display_chrome",
                                    onClick = { handleSubmenuTap("display_chrome") },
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
                                    StartupPageRow(
                                        selected = settings.startupPageMode,
                                        onSelect = onSetStartupPageMode,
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
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        app.dazzit.player.ui.components.AudioCodecLogoBadge(
                                            spec = app.dazzit.player.ui.components.AudioCodecBadgeSpec(
                                                kind = app.dazzit.player.ui.components.AudioCodecBadgeKind.HI_RES_GOLD,
                                                primaryLabel = "Hi-Res",
                                                secondaryLabel = "24/96k",
                                                contentDescription = "Hi-Res preview",
                                            ),
                                        )
                                        app.dazzit.player.ui.components.AudioCodecLogoBadge(
                                            spec = app.dazzit.player.ui.components.AudioCodecBadgeSpec(
                                                kind = app.dazzit.player.ui.components.AudioCodecBadgeKind.DSD,
                                                primaryLabel = "DSD",
                                                secondaryLabel = "128",
                                                contentDescription = "DSD preview",
                                            ),
                                        )
                                        app.dazzit.player.ui.components.AudioCodecLogoBadge(
                                            spec = app.dazzit.player.ui.components.AudioCodecBadgeSpec(
                                                kind = app.dazzit.player.ui.components.AudioCodecBadgeKind.MQA,
                                                primaryLabel = "MQA",
                                                secondaryLabel = "96k",
                                                contentDescription = "MQA preview",
                                            ),
                                        )
                                        app.dazzit.player.ui.components.AudioCodecLogoBadge(
                                            spec = app.dazzit.player.ui.components.AudioCodecBadgeSpec(
                                                kind = app.dazzit.player.ui.components.AudioCodecBadgeKind.FLAC,
                                                primaryLabel = "FLAC",
                                                secondaryLabel = "16/44.1k",
                                                contentDescription = "FLAC preview",
                                            ),
                                        )
                                    }
                                    PlayerNavTargetRow(
                                        selected = settings.playerNavButtonTarget,
                                        onSelect = onSetPlayerNavButtonTarget,
                                    )
                                }
                            }

                            item(key = "grp_lyrics") {
                                SettingsSubmenuGroupCard(
                                    title = "Lyrics & Romanization",
                                    valueBadge = "${settings.lyricsWindowStyle.title} · ${if (settings.autoRomanizeLyrics) "Rom" else "Plain"}",
                                    icon = Icons.Outlined.Translate,
                                    selected = selectedSubmenuId == "lyrics",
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
                onSetTrackArtworkVideoEnabled = onSetTrackArtworkVideoEnabled,
                onSetPlayAlongsideOtherApps = onSetPlayAlongsideOtherApps,
                onSetStreamQualityWifi = onSetStreamQualityWifi,
                onSetStreamQualityCellular = onSetStreamQualityCellular,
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
                            }

                            item(key = "grp_behavior") {
                                SettingsSubmenuGroupCard(
                                    title = "Scroll & Smart DJ",
                                    valueBadge = settings.libraryScrollMode.title,
                                    icon = Icons.Outlined.ShowChart,
                                    selected = selectedSubmenuId == "behavior",
                                    expanded = expandedSubmenuId == "behavior",
                                    tag = "settings_group_behavior",
                                    onClick = { handleSubmenuTap("behavior") },
                                ) {
                                    DapSettingsRow()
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
                                    SettingsNavRow(
                                        icon = Icons.Outlined.GraphicEq,
                                        title = "Dixxit! Automix",
                                        value = "Custom",
                                        onClick = { showDixxitSheet = true },
                                        tag = "settings_open_dixxit_button",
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

                        SettingsCategory.STREAMING -> {
                            item {
                                StreamingSettings(
                                    options = uiState.streaming,
                                    report = uiState.opusReport,
                                    onOpenSpotifyLogin = onOpenSpotifyLogin,
                                    onOpenModuleDetails = onOpenModuleDetails,
                                )
                            }
                            item(key = "grp_stream_stats") {
                                SettingsSubmenuGroupCard(
                                    title = "Listening Stats",
                                    valueBadge = if (settings.mergeListeningStats) "Merged" else "Local",
                                    icon = Icons.AutoMirrored.Outlined.CompareArrows,
                                    selected = selectedSubmenuId == "stream_stats",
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

                        SettingsCategory.AUDIO_DAC -> {
                            item(key = "audio_quality_upgrade_card") {
                                app.dazzit.player.ui.components.QualityUpgradeSettingsCard(
                                    seamlessUpgradeEnabled = settings.seamlessQualityUpgradeEnabled,
                                    directSourceEnabled = settings.directSourceStreamEnabled,
                                    onToggleSeamlessUpgrade = onSetSeamlessQualityUpgrade,
                                    onToggleDirectSource = onSetDirectSourceStream,
                                )
                            }
                            item(key = "audio_smart_lyric_sync_card") {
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
                            item {
                                val realCount = uiState.queue.count { !it.isReferenceTone }
                                SettingsNavRow(
                                    icon = Icons.Outlined.ManageSearch,
                                    title = "Add & Scan",
                                    value = if (uiState.isScanningLibrary) "Scanning..." else "$realCount tracks",
                                    onClick = { showIndexingScanSheet = true },
                                    tag = "settings_open_files",
                                )
                            }
                            item {
                                SettingsNavRow(
                                    icon = Icons.Outlined.Usb,
                                    title = "USB DAC Probe",
                                    value = uiState.usbDacName ?: uiState.outputFacts?.deviceType?.name ?: "Scan",
                                    onClick = onOpenProbe,
                                    tag = "settings_open_probe",
                                )
                            }
                            item {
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
                            }
                            item(key = "card_gapless_replaygain") {
                                GaplessAndReplayGainCard(vm = playerModel())
                            }
                            item(key = "grp_dac_routing") {
                                val policy = settings.usbPolicy
                                SettingsSubmenuGroupCard(
                                    title = "Output & USB",
                                    valueBadge = if (settings.tierBUsbExclusiveEnabled) "Direct USB" else if (settings.tierABitPerfectEnabled) "Bit-Perfect" else "Default",
                                    icon = Icons.Outlined.Verified,
                                    selected = selectedSubmenuId == "dac_routing",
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
                                        icon = Icons.Outlined.Usb,
                                        title = "Direct USB",
                                        checked = settings.tierBUsbExclusiveEnabled,
                                        tag = "settings_tier_b_toggle",
                                        onToggle = onSetTierBUsbExclusiveEnabled,
                                    )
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
                                            Slider(
                                                value = seconds,
                                                onValueChange = { seconds = it },
                                                valueRange = 0f..120f,
                                                steps = 119,
                                                onValueChangeFinished = { onUsbPolicy(policy.copy(delaySeconds = seconds.roundToInt())) },
                                            )
                                        }
                                        androidx.compose.material3.OutlinedButton(onClick = onReleaseUsb) {
                                            Text("Release USB")
                                        }
                                    }
                                }
                            }
                            item(key = "grp_dsd_mode") {
                                SettingsSubmenuGroupCard(
                                    title = "DSD Output",
                                    valueBadge = settings.dsdOutputMode.badge ?: "DSD",
                                    icon = Icons.Outlined.GraphicEq,
                                    selected = selectedSubmenuId == "dsd_mode",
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
                            }
                            item(key = "grp_hw_facts") {
                                val facts = uiState.outputFacts
                                SettingsSubmenuGroupCard(
                                    title = "Audio Facts",
                                    valueBadge = facts?.verification?.name ?: "ASSUMED",
                                    icon = Icons.Outlined.Analytics,
                                    selected = selectedSubmenuId == "hw_facts",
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

                        SettingsCategory.LIBRARY_UI -> {
                            item(key = "btn_library_ui_studio") {
                                SettingsNavRow(
                                    icon = Icons.Outlined.Tune,
                                    title = "Library UI Studio",
                                    value = settings.libraryTheme.title,
                                    onClick = onOpenLibraryUiStudio,
                                    tag = "settings_open_library_ui_studio",
                                )
                            }
                            item(key = "grp_ui_sounds") {
                                SettingsSubmenuGroupCard(
                                    title = "Library UI Sounds",
                                    valueBadge = if (settings.libraryUiSoundsEnabled) {
                                        "${settings.uiSoundPreset.title} · ${settings.libraryUiSoundChannel.badge}"
                                    } else {
                                        "Off"
                                    },
                                    icon = Icons.Outlined.VolumeUp,
                                    selected = selectedSubmenuId == "ui_sounds",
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
                                        enabled = settings.libraryUiSoundsEnabled,
                                        volume = settings.uiSoundVolume,
                                        onVolumeChange = onSetUiSoundVolume,
                                    )
                                    SettingsSwitchRow(
                                        icon = Icons.Outlined.VolumeOff,
                                        title = "Mute Playback",
                                        checked = settings.muteUiSoundsWhilePlaying,
                                        tag = "settings_ui_sounds_mute_playing",
                                        onToggle = onSetMuteUiSoundsWhilePlaying,
                                    )
                                }
                            }
                            item(key = "grp_indexing") {
                                val realCount = uiState.queue.count { !it.isReferenceTone }
                                SettingsSubmenuGroupCard(
                                    title = "Library Indexing",
                                    valueBadge = "$realCount tracks",
                                    icon = Icons.Outlined.ManageSearch,
                                    selected = selectedSubmenuId == "indexing",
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
                        }

                        SettingsCategory.DSP_PEQ -> {
                            item {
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
                            item(key = "grp_dsp_432") {
                                Tuning432Card(
                                    settings = settings.tuning432,
                                    onUpdate = onSetTuning432,
                                )
                            }
                            item(key = "grp_dsp_tube") {
                                TubeAmpSimulatorCard(
                                    settings = settings.tubeAmp,
                                    onUpdate = onSetTubeAmp,
                                )
                            }
                            item(key = "grp_dsp_r2r") {
                                R2rDacSimulatorCard(
                                    settings = settings.r2rDac,
                                    onUpdate = onSetR2rDac,
                                )
                            }
                            item(key = "grp_dsp_dither") {
                                DitherCustomizableCard(
                                    settings = settings.ditherSettings,
                                    onUpdate = onSetDitherSettings,
                                )
                            }
                            item(key = "grp_dsp_summary") {
                                val ditherSummary = if (settings.ditherSettings.enabled) {
                                    "${settings.ditherSettings.shape.title} · ${settings.ditherSettings.bitDepth.title}"
                                } else {
                                    "Off"
                                }
                                SettingsSubmenuGroupCard(
                                    title = "DSP Chain Status",
                                    valueBadge = listOfNotNull(
                                        if (settings.tuning432.enabled) "432Hz" else null,
                                        if (settings.tubeAmp.enabled) "Tube" else null,
                                        if (settings.r2rDac.enabled) "R2R" else null,
                                        if (settings.ditherSettings.enabled) "Dither" else null,
                                    ).ifEmpty { listOf("Bit-Perfect") }.joinToString(" · "),
                                    icon = Icons.Outlined.Tune,
                                    selected = selectedSubmenuId == "dsp_summary",
                                    expanded = expandedSubmenuId == "dsp_summary",
                                    tag = "settings_group_dsp_summary",
                                    onClick = { handleSubmenuTap("dsp_summary") },
                                ) {
                                    FactLine("10-Band GEQ", if (settings.graphicEqEnabled) "Active" else "Off")
                                    FactLine("Squig / PEQ", if (uiState.eqEnabled) uiState.eqPreset.name else "Off")
                                    FactLine("Tone", if (settings.toneEnabled) "Active" else "Flat")
                                    FactLine(
                                        "Concert Tuning",
                                        if (settings.tuning432.enabled) {
                                            if (settings.tuning432.speedChangeEnabled) "432 Hz (Varispeed)" else "432 Hz (Tempo Lock)"
                                        } else {
                                            "440 Hz"
                                        },
                                    )
                                    FactLine("Tube Amp Sim", if (settings.tubeAmp.enabled) settings.tubeAmp.topology.title else "Off")
                                    FactLine("Dither", ditherSummary)
                                }
                            }
                        }

                        SettingsCategory.ADVANCED -> {
                            item(key = "adv_perf_and_fps") {
                                app.dazzit.player.ui.components.PerformanceAndFpsSettingsCard(
                                    deepPerformanceMode = settings.deepPerformanceMode,
                                    refreshRateTarget = settings.displayRefreshRateTarget,
                                    onToggleDeepPerformance = onSetDeepPerformanceMode,
                                    onSelectRefreshRate = onSetDisplayRefreshRateTarget,
                                )
                            }
                            item(key = "adv_github_updater") {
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
                            item(key = "adv_selectable_backup") {
                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                var selectedSections by remember {
                                    mutableStateOf(app.dazzit.player.core.BackupSection.entries.toSet())
                                }
                                var backupStatus by remember { mutableStateOf<String?>(null) }
                                val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                    contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
                                ) { uri ->
                                    if (uri != null) {
                                        val ok = runCatching {
                                            val payload = onBuildBackupJson(selectedSections)
                                            ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                                                it.write(payload)
                                            }
                                        }.isSuccess
                                        backupStatus = if (ok) {
                                            "Exported ${selectedSections.size} section(s)"
                                        } else {
                                            "Export failed"
                                        }
                                    }
                                }
                                val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                                ) { uri ->
                                    if (uri != null) {
                                        val text = runCatching {
                                            ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                                                it.readText()
                                            }
                                        }.getOrNull().orEmpty()
                                        onApplyBackupJson(text, selectedSections).onSuccess { sum ->
                                            backupStatus = "Restored ${sum.restoredSections.size}, skipped ${sum.skippedSections.size}"
                                        }.onFailure { err ->
                                            backupStatus = err.message ?: "Import failed"
                                        }
                                    }
                                }
                                app.dazzit.player.ui.components.SelectableBackupSettingsCard(
                                    selectedSections = selectedSections,
                                    statusMessage = backupStatus,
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
                            item(key = "adv_custom_theme_import") {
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
                            item(key = "grp_security_privacy") {
                                SettingsSubmenuGroupCard(
                                    title = "Security & Privacy",
                                    valueBadge = if (settings.allowLocalHttpForModules) "Local HTTP On" else "HTTPS Only",
                                    icon = Icons.Outlined.Security,
                                    selected = selectedSubmenuId == "security_privacy",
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
                                }
                            }
                            item(key = "grp_appearance_status") {
                                SettingsSubmenuGroupCard(
                                    title = "Theme & Status",
                                    valueBadge = "${settings.xmbColorTheme.title} · ${if (settings.darkTheme) "Dark" else "Light"}",
                                    icon = Icons.Outlined.DarkMode,
                                    selected = selectedSubmenuId == "appearance_status",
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

                                    // Sony PS3 XMB 14-Color Theme Palette
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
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
                                                text = "XMB Theme Color",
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
                                                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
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
                                                                tint = if (colorTheme == XmbColorTheme.SOFT_WHITE || colorTheme == XmbColorTheme.YELLOW_DULL) {
                                                                    androidx.compose.ui.graphics.Color(0xFF141820)
                                                                } else {
                                                                    androidx.compose.ui.graphics.Color.White
                                                                },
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

                                    // Canonical Sony XMB Gradient Variants
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Sony XMB Gradient Variant",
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
                                                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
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
                                            .clip(RoundedCornerShape(14.dp))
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
                                            .clip(RoundedCornerShape(14.dp))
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
                            }
                            item(key = "grp_diagnostics") {
                                SettingsSubmenuGroupCard(
                                    title = "Diagnostics",
                                    valueBadge = "${telemetry.totalFramesRecorded} frames",
                                    icon = Icons.Outlined.Analytics,
                                    selected = selectedSubmenuId == "diagnostics",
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
                                            title = "Apple HIG Gallery (Debug)",
                                            value = "Preview",
                                            onClick = onOpenHigGallery,
                                            tag = "settings_diagnostics_hig_gallery",
                                        )
                                    }
                                    DiagnosticsOverviewCard(telemetry = telemetry)
                                    val diagContext = androidx.compose.ui.platform.LocalContext.current
                                    val dazzerMode by app.dazzit.player.core.DazzerPointsState.displayMode.collectAsStateWithLifecycle()
                                    Surface(
                                        shape = ContinuousRoundedShape(HigRadius.group),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp, vertical = 4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text("Dazzer Points Badge", style = MaterialTheme.typography.bodyMedium)
                                            TextButton(
                                                onClick = { app.dazzit.player.core.DazzerPointsState.cycle() },
                                                modifier = Modifier.testTag("settings_dazzer_points_mode_btn"),
                                            ) {
                                                Text(dazzerMode.title)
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
                }

                Spacer(modifier = Modifier.height(with(density) { shadowSurfaceHeightPx.toDp() }))
            }

            // Lower Stack: Shadowed container (shortened-from-left Miniplayer -> XMB Category Tabs -> NavBar)
            // + independent Floating Search Pill on bottom-left (outside the shadow container).
            val activeOrFirst = uiState.activeTrack ?: uiState.queue.firstOrNull()
            var pillWidthPx by remember { mutableIntStateOf(0) }
            var pillHeightPx by remember { mutableIntStateOf(0) }
            var lowerChromeHeightPx by remember { mutableIntStateOf(0) }
            var miniplayerSlotHeightPx by remember { mutableIntStateOf(0) }
            val surfaceTopPadding = with(density) { lerp(6.dp.toPx(), 3.dp.toPx(), collapseFraction).toDp() }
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

            val imeVisible = rememberIsImeVisible()
            val hideBottomChromeForKeyboard = searchExpanded && imeVisible
            val settingsSearchFocusRequester = remember { FocusRequester() }
            LaunchedEffect(searchExpanded) {
                if (searchExpanded) {
                    runCatching { settingsSearchFocusRequester.requestFocus() }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { shadowSurfaceHeightPx = it.height },
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                shadowElevation = 8.dp,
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
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            placeholder = { Text("Search settings...") },
                            leadingIcon = {
                                Icon(Icons.Outlined.Search, contentDescription = null)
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
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = adaptive.horizontalPadding)
                                .padding(
                                    top = surfaceTopPadding + 2.dp,
                                    bottom = if (hideBottomChromeForKeyboard) 8.dp else 4.dp,
                                )
                                .focusRequester(settingsSearchFocusRequester)
                                .testTag("settings_search_input"),
                        )
                    }

                    if (!hideBottomChromeForKeyboard) {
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

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { lowerChromeHeightPx = it.height }
                            .padding(horizontal = adaptive.horizontalPadding)
                            .padding(bottom = adaptive.footerBottomPadding),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        XmbSettingsCategoryBar(
                            selectedIndex = selectedTab,
                            onSelect = { idx ->
                                searchExpanded = false
                                searchQuery = ""
                                onSelectSettingsCategory(SettingsCategory.entries[idx])
                            },
                        )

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

            if (!hideBottomChromeForKeyboard) {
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
                        .padding(end = adaptive.horizontalPadding, bottom = 104.dp),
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
                Surface(
                    modifier = Modifier
                        .offset { IntOffset(0, -pillBottomOffsetPx.roundToInt()) }
                        .onSizeChanged {
                            pillWidthPx = it.width
                            pillHeightPx = it.height
                        }
                        .navMorphElement(app.dazzit.player.ui.components.NavMorphKeys.BOTTOM_ACTION_PILL)
                        .testTag("settings_bottom_search_dock"),
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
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
        GesturePickerSheet(
            slot = gestureSlot,
            uiState = uiState,
            onSelectPlaySwipeUp = onSelectPlaySwipeUp,
            onSelectPlaySwipeDown = onSelectPlaySwipeDown,
            onSelectModeSwipeLeft = onSelectModeSwipeLeft,
            onSelectModeSwipeRight = onSelectModeSwipeRight,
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
            onRepair = { track ->
                onClearPickedRepairCover()
                onClearRepairSearchResults()
                editingRepairTrack = track
            },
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
            onRepairTrack = { track ->
                onClearPickedRepairCover()
                onClearRepairSearchResults()
                editingRepairTrack = track
            },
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

    val repairTrack = editingRepairTrack
    if (repairTrack != null) {
        CoverAndMetadataRepairSheet(
            track = repairTrack,
            pickedLocalImageBytes = pickedRepairCoverBytes,
            searchResults = uiState.repairSearchResults,
            isSearching = uiState.isSearchingRepairMetadata,
            onPickLocalImage = onPickRepairCoverImage,
            onSearchOnline = onSearchRepairMetadata,
            onApply = { newTitle, newArtist, newAlbum, localBytes, onlineUrl ->
                onApplyRepairMetadataAndCover(
                    repairTrack,
                    newTitle,
                    newArtist,
                    newAlbum,
                    localBytes,
                    onlineUrl,
                )
                onClearPickedRepairCover()
                onClearRepairSearchResults()
                editingRepairTrack = null
            },
            onDismiss = {
                onClearPickedRepairCover()
                onClearRepairSearchResults()
                editingRepairTrack = null
            },
        )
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
    val subtitle = when (category) {
        SettingsCategory.PLAYER_UI -> "Now playing look, motion, and controls"
        SettingsCategory.STREAMING -> "YouTube session, Opus format, and stats"
        SettingsCategory.AUDIO_DAC -> "USB DAC routing, bit-perfect, and DSD"
        SettingsCategory.LIBRARY_UI -> "Catalog views, UI sounds, and scanning"
        SettingsCategory.DSP_PEQ -> "Parametric EQ, 10-band GEQ, tone, and dither"
        SettingsCategory.ADVANCED -> "Surface theme, telemetry, and updates"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .padding(horizontal = 4.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Text(
            text = category.label,
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun XmbSettingsCategoryBar(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clickable(
                            interactionSource = interactionSource,
                            indication = if (selected) null else LocalIndication.current,
                            role = Role.Tab,
                            onClick = { if (!selected) onSelect(idx) },
                        )
                        .semantics { contentDescription = cat.label }
                        .padding(vertical = 8.dp)
                        .testTag("settings_cat_$idx"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Canvas(
                            modifier = Modifier
                                .size(24.dp)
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
                                0 -> {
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
                                3 -> {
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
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
            .clip(RoundedCornerShape(14.dp))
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
        Slider(
            value = speed.coerceIn(0.4f, 2.0f),
            onValueChange = { raw ->
                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.4f, 2.0f)
                onSpeedChange(snapped)
            },
            enabled = enabled,
            valueRange = 0.4f..2.0f,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier
                .fillMaxWidth()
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
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(14.dp),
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
private fun FadeTargetChip(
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
            .defaultMinSize(minHeight = 42.dp)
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
    val rowShape = remember { ContinuousRoundedShape(HigRadius.group) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .higPressable(onClick = { onToggle(!checked) }, pressedScale = 0.99f)
            .clip(rowShape)
            .background(higColors.secondaryGroupedBackground, rowShape)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = higColors.accent, modifier = Modifier.size(22.dp))
        Text(
            text = title,
            style = HigType.body,
            color = higColors.label,
            modifier = Modifier.weight(1f),
        )
        HigSwitch(checked = checked, onCheckedChange = onToggle)
    }
}

@Composable
private fun SettingsSubmenuGroupCard(
    title: String,
    valueBadge: String,
    icon: ImageVector,
    selected: Boolean,
    expanded: Boolean,
    tag: String,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motion.smoothSpringSpec(),
        label = "submenuChevron_$tag",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected || expanded) MaterialTheme.colorScheme.surfaceContainerHighest
        else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = motion.tweenSpec(200),
        label = "submenuBg_$tag",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected || expanded) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        animationSpec = motion.tweenSpec(200),
        label = "submenuBorder_$tag",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = motion.smoothSpringSpec()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .applePressScale(0.985f)
                .clip(RoundedCornerShape(14.dp))
                .background(bgColor)
                .border(
                    width = if (selected || expanded) 1.5.dp else 1.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(14.dp),
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag(tag),
        ) {
            val stackVertically = maxWidth < 320.dp || (maxWidth < 400.dp && title.length + valueBadge.length > 24)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected || expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                if (stackVertically) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (valueBadge.isNotBlank()) {
                            Text(
                                text = valueBadge,
                                style = MonoSmStyle,
                                color = if (selected || expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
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
                    if (valueBadge.isNotBlank()) {
                        Text(
                            text = valueBadge,
                            style = MonoSmStyle,
                            color = if (selected || expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(chevronRot),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = motion.expandVerticalEnter(260),
            exit = motion.shrinkVerticalExit(200),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        RoundedCornerShape(14.dp),
                    )
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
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
private fun FactLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MonoMdStyle,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsNavRow(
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
            .clip(rowShape)
            .background(higColors.secondaryGroupedBackground, rowShape)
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
            .clip(RoundedCornerShape(14.dp))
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
            .clip(RoundedCornerShape(14.dp))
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
) {
    val motion = LocalDazzitMotion.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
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
                        .defaultMinSize(minHeight = 40.dp)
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
                        text = mode.title,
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
private fun DiagnosticsActionRow(
    onCopyReport: () -> Unit,
    onResetStats: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .applePressScale(0.97f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .clickable(onClick = onCopyReport)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("diagnostics_copy_report"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "  Copy Report",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .applePressScale(0.97f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                .clickable(onClick = onResetStats)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("diagnostics_reset_stats"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.RestartAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "  Reset",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun DiagnosticsOverviewCard(telemetry: TelemetrySnapshot) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("diagnostics_overview_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FactLine("Screen Profile", telemetry.screenProfileLabel)
        FactLine("Active Location", telemetry.currentLocation)
        FactLine(
            "Memory Heap",
            String.format(Locale.US, "%.1f / %.0f MB", telemetry.heapUsedMb, telemetry.heapMaxMb),
        )
        FactLine(
            "Art Cache",
            "${telemetry.artHitRatePercent}% (${telemetry.artCacheHits} hits / ${telemetry.artCacheMisses} miss)",
        )
        FactLine("Total Frames", "${telemetry.totalFramesRecorded}")

        telemetry.worstLocation?.let { worst ->
            val highlightColor = when {
                worst.lagginessScore >= 45f -> MaterialTheme.colorScheme.error
                worst.lagginessScore >= 20f -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(highlightColor.copy(alpha = 0.14f))
                    .border(1.dp, highlightColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Primary Bottleneck",
                        style = MonoSmStyle,
                        color = highlightColor,
                    )
                    Text(
                        text = worst.location,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "%.1f ms · %.0f%% jank",
                        worst.avgFrameMs,
                        worst.jankPercent,
                    ),
                    style = MonoSmStyle,
                    color = highlightColor,
                )
            }
        } ?: Text(
            text = "Browse to record frame timings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DiagnosticsLocationCard(stat: LocationPerfStats) {
    val statusColor = when {
        stat.frameCount < 10 -> MaterialTheme.colorScheme.onSurfaceVariant
        stat.lagginessScore >= 45f -> MaterialTheme.colorScheme.error
        stat.lagginessScore >= 20f -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                width = 1.dp,
                color = statusColor.copy(alpha = 0.30f),
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("diagnostics_loc_${stat.location.lowercase().replace(' ', '_')}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stat.location,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stat.statusLabel.uppercase(),
                style = MonoSmStyle,
                color = statusColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = String.format(
                    Locale.US,
                    "Avg %.1f ms · Max %.1f ms",
                    stat.avgFrameMs,
                    stat.maxFrameMs,
                ),
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = String.format(
                    Locale.US,
                    "%.0f fps · %.1f%% slow",
                    stat.estFps,
                    stat.jankPercent,
                ),
                style = MonoSmStyle,
                color = statusColor,
            )
        }
        Text(
            text = String.format(
                Locale.US,
                "Layout %.2f ms · Draw %.2f ms · %d frames (%d slow / %d jank)",
                stat.avgLayoutMs,
                stat.avgDrawMs,
                stat.frameCount,
                stat.slowFrames,
                stat.jankFrames,
            ),
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DiagnosticsOperationsCard(ops: List<FeatureOpStats>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("diagnostics_ops_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ops.forEach { op ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${op.feature} (${op.callCount}×)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = String.format(Locale.US, "%.1f ms avg · %.1f max", op.avgMs, op.maxMs),
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun LyricsFontScaleSliderCard(
    fontScale: Float,
    onScaleChange: (Float) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.FormatSize,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Lyrics Size",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = String.format(Locale.US, "%.2f×", fontScale.coerceIn(0.80f, 1.45f)),
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("settings_lyrics_font_scale_value"),
            )
        }
        Slider(
            value = fontScale.coerceIn(0.80f, 1.45f),
            onValueChange = { raw ->
                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.80f, 1.45f)
                onScaleChange(snapped)
            },
            valueRange = 0.80f..1.45f,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_lyrics_font_scale_slider"),
        )
    }
}

@Composable
private fun UiSoundVolumeSliderCard(
    enabled: Boolean,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.55f,
        animationSpec = motion.tweenSpec(200),
        label = "uiSoundVolAlpha",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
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
                imageVector = Icons.Outlined.VolumeUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = "Sound Volume",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${(volume.coerceIn(0.05f, 1f) * 100f).roundToInt()}%",
                style = MonoSmStyle,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings_ui_sound_volume_value"),
            )
        }
        Slider(
            value = volume.coerceIn(0.05f, 1f),
            onValueChange = { raw ->
                val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.05f, 1f)
                onVolumeChange(snapped)
            },
            enabled = enabled,
            valueRange = 0.05f..1f,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_ui_sound_volume_slider"),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LyricsCustomizationSection(
    settings: app.dazzit.player.data.UserSettings,
    tagPrefix: String,
    onSetAutoRomanizeLyrics: (Boolean) -> Unit,
    onSetSwapRomanizationAsMain: (Boolean) -> Unit,
    onSetMiniLyricsStyle: (MiniLyricsStyle) -> Unit,
    onSetLyricsAnimationStyle: (LyricsAnimationStyle) -> Unit,
    onSetShowBottomLyricsCaption: (Boolean) -> Unit,
    onSetLyricsCanvasBackdrop: (Boolean) -> Unit,
    onSetTrackArtworkVideoEnabled: (Boolean) -> Unit,
    onSetPlayAlongsideOtherApps: (Boolean) -> Unit,
    onSetStreamQualityWifi: (app.dazzit.player.data.StreamQuality) -> Unit,
    onSetStreamQualityCellular: (app.dazzit.player.data.StreamQuality) -> Unit,
    onSetOnlineLyricsEnabled: (Boolean) -> Unit,
    onMoveLyricProvider: (String, Int) -> Unit,
    onToggleLyricProvider: (String, Boolean) -> Unit,
    onAddCustomLyricProvider: (String, String) -> Boolean,
    onRemoveCustomLyricProvider: (String) -> Unit,
    onSetLyricsWindowStyle: (LyricsWindowStyle) -> Unit,
    onSetLyricsBehavior: (LyricsBehaviorConfig) -> Unit,
    onSetLyricsOffsetMs: (Int) -> Unit,
    onSetLyricsCenterAligned: (Boolean) -> Unit,
    onSetLyricsFontScale: (Float) -> Unit,
    onSetLyricsSaveDestination: (LyricsSaveDestination) -> Unit,
    onClearLyricsCache: () -> Unit,
) {
    val normProviders = remember(settings.lyricsProviders) { settings.lyricsProviders.normalized() }
    var customName by rememberSaveable { mutableStateOf("") }
    var customUrl by rememberSaveable { mutableStateOf("") }
    var customUrlError by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsSwitchRow(
            icon = Icons.Outlined.Translate,
            title = "Auto-Romanize (Context CJK)",
            checked = settings.autoRomanizeLyrics,
            tag = "${tagPrefix}lyrics_auto_romanize",
            onToggle = onSetAutoRomanizeLyrics,
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.Translate,
            title = "Swap Romanization as Main Text",
            checked = settings.swapRomanizationAsMain,
            tag = "${tagPrefix}lyrics_swap_romanization",
            onToggle = onSetSwapRomanizationAsMain,
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.Subtitles,
            title = "Bottom Captions",
            checked = settings.showBottomLyricsCaption,
            tag = "${tagPrefix}lyrics_bottom_caption",
            onToggle = onSetShowBottomLyricsCaption,
        )
        SectionHeader("Mini-Lyrics Window Look", modifier = Modifier.padding(top = 4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiniLyricsStyle.entries.forEach { miniStyle ->
                FadeTargetChip(
                    label = miniStyle.title,
                    checked = settings.miniLyricsStyle == miniStyle,
                    tag = "${tagPrefix}mini_lyrics_style_${miniStyle.name.lowercase(Locale.US)}",
                    onToggle = { onSetMiniLyricsStyle(miniStyle) },
                )
            }
        }
        SectionHeader("Lyrics Scroll Effect", modifier = Modifier.padding(top = 4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LyricsAnimationStyle.entries.forEach { animStyle ->
                FadeTargetChip(
                    label = animStyle.title,
                    checked = settings.lyricsAnimationStyle == animStyle,
                    tag = "${tagPrefix}lyrics_anim_${animStyle.name.lowercase(Locale.US)}",
                    onToggle = { onSetLyricsAnimationStyle(animStyle) },
                )
            }
        }
        SettingsSwitchRow(
            icon = Icons.Outlined.AutoAwesome,
            title = "Canvas Backdrop",
            checked = settings.lyricsCanvasBackdrop,
            tag = "${tagPrefix}lyrics_canvas_backdrop",
            onToggle = onSetLyricsCanvasBackdrop,
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.GraphicEq,
            title = "Track Artwork Video",
            checked = settings.trackArtworkVideoEnabled,
            tag = "${tagPrefix}track_artwork_video",
            onToggle = onSetTrackArtworkVideoEnabled,
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.Apps,
            title = "Play Alongside Other Apps",
            checked = settings.playAlongsideOtherApps,
            tag = "${tagPrefix}play_alongside_other_apps",
            onToggle = onSetPlayAlongsideOtherApps,
        )
        SectionHeader("Streaming Quality", modifier = Modifier.padding(top = 6.dp))
        Text(
            text = "Wi-Fi",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        app.dazzit.player.ui.hig.HigSegmentedControl(
            options = app.dazzit.player.data.StreamQuality.entries.map { it.label },
            selectedIndex = settings.streamQualityWifi.ordinal,
            onSelect = { idx -> onSetStreamQualityWifi(app.dazzit.player.data.StreamQuality.entries[idx]) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${tagPrefix}stream_quality_wifi"),
        )
        Text(
            text = "Cellular",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        app.dazzit.player.ui.hig.HigSegmentedControl(
            options = app.dazzit.player.data.StreamQuality.entries.map { it.label },
            selectedIndex = settings.streamQualityCellular.ordinal,
            onSelect = { idx -> onSetStreamQualityCellular(app.dazzit.player.data.StreamQuality.entries[idx]) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${tagPrefix}stream_quality_cellular"),
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.CloudDownload,
            title = "Online Lyrics",
            checked = settings.onlineLyricsEnabled,
            tag = "${tagPrefix}lyrics_online",
            onToggle = onSetOnlineLyricsEnabled,
        )

        SectionHeader("Lyrics Window UI", modifier = Modifier.padding(top = 6.dp))
        LyricsWindowStyle.entries.forEach { windowStyle ->
            SelectableOptionCard(
                icon = Icons.Outlined.Lyrics,
                title = windowStyle.title,
                subtitle = windowStyle.subtitle,
                badge = windowStyle.badge,
                selected = settings.lyricsWindowStyle == windowStyle,
                tag = "${tagPrefix}lyrics_window_${windowStyle.name.lowercase(Locale.US)}",
                onClick = { onSetLyricsWindowStyle(windowStyle) },
            )
        }

        SectionHeader("Lyrics Scroll & Display Behavior", modifier = Modifier.padding(top = 6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LyricsBehaviorMode.entries.forEach { mode ->
                FadeTargetChip(
                    label = mode.title,
                    checked = settings.lyricsBehavior.mode == mode,
                    tag = "${tagPrefix}lyrics_behavior_mode_${mode.name.lowercase(Locale.US)}",
                    onToggle = { onSetLyricsBehavior(settings.lyricsBehavior.withMode(mode)) },
                )
            }
        }
        val behavior = settings.lyricsBehavior
        SettingsSwitchRow(
            icon = Icons.Outlined.Waves,
            title = "Word Scroll Sweep",
            checked = behavior.wordSweepEnabled,
            tag = "${tagPrefix}lyrics_behavior_word_sweep",
            onToggle = { onSetLyricsBehavior(behavior.copy(wordSweepEnabled = it)) },
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.VisibilityOff,
            title = "Line Disappear (Past Lines)",
            checked = behavior.lineDisappearPast,
            tag = "${tagPrefix}lyrics_behavior_line_disappear",
            onToggle = { onSetLyricsBehavior(behavior.copy(lineDisappearPast = it)) },
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.BlurOn,
            title = "Progressive Line Fade",
            checked = behavior.progressiveLineFade,
            tag = "${tagPrefix}lyrics_behavior_progressive_fade",
            onToggle = { onSetLyricsBehavior(behavior.copy(progressiveLineFade = it)) },
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.Subtitles,
            title = "Only One Line",
            checked = behavior.singleLineOnly,
            tag = "${tagPrefix}lyrics_behavior_single_line",
            onToggle = { onSetLyricsBehavior(behavior.copy(singleLineOnly = it)) },
        )
        SettingsSwitchRow(
            icon = Icons.Outlined.BlurOn,
            title = "Blur Inactive Lines",
            checked = behavior.blurInactiveLines,
            tag = "${tagPrefix}lyrics_behavior_blur_inactive",
            onToggle = { onSetLyricsBehavior(behavior.copy(blurInactiveLines = it)) },
        )

        SectionHeader("Lyrics Timing Offset (Delay / Advance)", modifier = Modifier.padding(top = 6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Timer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "Offset",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                val offsetSign = if (settings.lyricsOffsetMs > 0) "+" else ""
                val offsetSummary = when {
                    settings.lyricsOffsetMs > 0 -> "$offsetSign${settings.lyricsOffsetMs} ms (Earlier)"
                    settings.lyricsOffsetMs < 0 -> "${settings.lyricsOffsetMs} ms (Later)"
                    else -> "0 ms"
                }
                Text(
                    text = offsetSummary,
                    style = MonoSmStyle,
                    color = if (settings.lyricsOffsetMs != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${tagPrefix}lyrics_offset_value"),
                )
            }
            Slider(
                value = settings.lyricsOffsetMs.coerceIn(-5_000, 5_000).toFloat(),
                onValueChange = { raw ->
                    val snapped = ((raw / 50f).roundToInt() * 50).coerceIn(-5_000, 5_000)
                    onSetLyricsOffsetMs(snapped)
                },
                valueRange = -5_000f..5_000f,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}lyrics_offset_slider"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onSetLyricsOffsetMs((settings.lyricsOffsetMs - 100).coerceIn(-5_000, 5_000)) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${tagPrefix}lyrics_offset_minus_100"),
                ) {
                    Icon(Icons.Outlined.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("-0.1s")
                }
                OutlinedButton(
                    onClick = { onSetLyricsOffsetMs(0) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${tagPrefix}lyrics_offset_reset"),
                ) {
                    Text("Reset 0ms")
                }
                OutlinedButton(
                    onClick = { onSetLyricsOffsetMs((settings.lyricsOffsetMs + 100).coerceIn(-5_000, 5_000)) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${tagPrefix}lyrics_offset_plus_100"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("+0.1s")
                }
            }
        }

        SettingsSwitchRow(
            icon = Icons.Outlined.FormatAlignCenter,
            title = "Center Align",
            checked = settings.lyricsCenterAligned,
            tag = "${tagPrefix}lyrics_center_align",
            onToggle = onSetLyricsCenterAligned,
        )
        LyricsFontScaleSliderCard(
            fontScale = settings.lyricsFontScale,
            onScaleChange = onSetLyricsFontScale,
        )

        SectionHeader("Provider Priority (Local Always First)", modifier = Modifier.padding(top = 6.dp))
        val customById = remember(normProviders.customProviders) {
            normProviders.customProviders.associateBy { it.id }
        }
        normProviders.providerOrder.forEachIndexed { index, id ->
            val custom = customById[id]
            val title = custom?.name ?: BuiltInLyricProviders.displayTitle(id)
            val subtitle = custom?.baseUrl ?: BuiltInLyricProviders.displaySubtitle(id)
            val enabled = normProviders.isProviderEnabled(id)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("${tagPrefix}lyrics_provider_${id.lowercase(Locale.US)}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "#${index + 1}",
                    style = MonoSmStyle,
                    color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = { onMoveLyricProvider(id, -1) },
                    enabled = index > 0,
                    modifier = Modifier.testTag("${tagPrefix}lyrics_provider_up_${id.lowercase(Locale.US)}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ArrowUpward,
                        contentDescription = "Move $title up",
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = { onMoveLyricProvider(id, 1) },
                    enabled = index < normProviders.providerOrder.lastIndex,
                    modifier = Modifier.testTag("${tagPrefix}lyrics_provider_down_${id.lowercase(Locale.US)}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ArrowDownward,
                        contentDescription = "Move $title down",
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (custom != null) {
                    IconButton(
                        onClick = { onRemoveCustomLyricProvider(id) },
                        modifier = Modifier.testTag("${tagPrefix}lyrics_provider_delete_${id.lowercase(Locale.US)}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Remove $title",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                HigSwitch(
                    checked = enabled,
                    onCheckedChange = { onToggleLyricProvider(id, it) },
                    modifier = Modifier.testTag("${tagPrefix}lyrics_provider_toggle_${id.lowercase(Locale.US)}"),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(14.dp)
                .testTag("${tagPrefix}lyrics_add_provider_card"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Add Custom Lyric Provider URL", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Supports LRCLIB-compatible base URLs or templates with {title}, {artist}, {album}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = customName,
                onValueChange = { customName = it },
                label = { Text("Provider Name (optional)") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}lyrics_custom_name_input"),
            )
            OutlinedTextField(
                value = customUrl,
                onValueChange = {
                    customUrl = it
                    customUrlError = null
                },
                label = { Text("https://example.com/api/search?q={title}+{artist}") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${tagPrefix}lyrics_custom_url_input"),
            )
            if (customUrlError != null) {
                Text(
                    text = customUrlError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    val added = onAddCustomLyricProvider(customName, customUrl)
                    if (added) {
                        customName = ""
                        customUrl = ""
                        customUrlError = null
                    } else {
                        customUrlError = "Enter a valid http:// or https:// provider URL."
                    }
                },
                modifier = Modifier
                    .align(Alignment.End)
                    .testTag("${tagPrefix}lyrics_custom_add_button"),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Provider")
            }
        }

        SectionHeader("Lyrics Save Location", modifier = Modifier.padding(top = 6.dp))
        LyricsSaveDestination.entries.forEach { dest ->
            SelectableOptionCard(
                icon = Icons.Outlined.Lyrics,
                title = dest.title,
                subtitle = dest.subtitle,
                badge = null,
                selected = settings.lyricsSaveDestination == dest,
                tag = "${tagPrefix}lyrics_dest_${dest.name.lowercase(Locale.US)}",
                onClick = { onSetLyricsSaveDestination(dest) },
            )
        }
        SettingsNavRow(
            icon = Icons.Outlined.DeleteOutline,
            title = "Clear Lyrics Cache",
            value = "Clear",
            onClick = onClearLyricsCache,
            tag = "${tagPrefix}clear_lyrics_cache",
        )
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
