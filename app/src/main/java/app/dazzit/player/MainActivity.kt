package app.dazzit.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.dazzit.player.data.AttachFrameMetricsTelemetry
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.LaunchWave
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.XmbPspGoWallpaper
import app.dazzit.player.ui.components.rememberXmbWaveState
import app.dazzit.player.ui.screens.CoverFlowNowPlayingScreen
import app.dazzit.player.ui.screens.DazzWazzItScreen
import app.dazzit.player.ui.screens.HomeScreen
import app.dazzit.player.ui.screens.LibraryScreen
import app.dazzit.player.ui.screens.PeqScreen
import app.dazzit.player.ui.screens.ProbeScreen
import app.dazzit.player.ui.screens.SettingsScreen
import app.dazzit.player.ui.screens.XmbNowPlayingScreen
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

@Serializable
object HomeRoute

@Serializable
object NowPlayingRoute

@Serializable
object LibraryRoute

@Serializable
object SettingsRoute

@Serializable
object EqRoute

@Serializable
object ProbeRoute

@Serializable
object DazzWazzItRoute

class MainActivity : ComponentActivity() {
    internal val targetFiles = TargetFiles(this)

    // A task can be removed while the media service is still playing.
    // Both a relaunched activity and the transport must see the same queue.
    private object PlaybackOwner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }
    private val player by lazy {
        ViewModelProvider(PlaybackOwner,
            ViewModelProvider.AndroidViewModelFactory.getInstance(application)
        )[DazzitViewModel::class.java]
    }

    override fun onStart() {
        super.onStart()
        player.setAppVisible(true)
    }

    override fun onStop() {
        if (!isChangingConfigurations) player.setAppVisible(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        player.musicLogin.handle(intent.data)
        player.setAppVisible(true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        player.musicLogin.handle(intent?.data)
        setContent {
            val vm = player
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val navController = rememberNavController()
            val motion = remember(
                uiState.settings.animationsEnabled,
                uiState.settings.animationSpeed,
            ) {
                DazzitMotionConfig(
                    enabled = uiState.settings.animationsEnabled,
                    speed = uiState.settings.animationSpeed,
                )
            }

            val pickSingleAudio = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    vm.addAndPlayUri(uri)
                }
            }

            val pickLrcFile = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    vm.loadLrcFileForActiveTrack(uri)
                }
            }

            val pickCustomUiSound = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    vm.importCustomUiSound(uri)
                }
            }

            var pendingFolderDepth by remember { mutableStateOf(LibraryScanDepth.QUICK) }
            var pendingStorageDepth by remember { mutableStateOf(LibraryScanDepth.QUICK) }

            val pickMultipleAudio = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments(),
            ) { uris ->
                if (uris.isNotEmpty()) {
                    vm.addUrisToLibrary(uris)
                }
            }

            val pickFolderTree = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree(),
            ) { treeUri ->
                if (treeUri != null) {
                    vm.addFolderToLibrary(treeUri, pendingFolderDepth)
                }
            }

            val requestAudioStoragePermission = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                if (granted) {
                    vm.scanAllStorage(pendingStorageDepth)
                } else {
                    vm.setTransientStatus("Storage permission denied — try Add Folder")
                }
            }

            var notificationPermissionAsked by remember { mutableStateOf(false) }
            val requestNotificationPermission = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { _ -> }

            LaunchedEffect(uiState.isPlaying) {
                if (uiState.isPlaying &&
                    !notificationPermissionAsked &&
                    Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionAsked = true
                    requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            fun launchAddFolder(depth: LibraryScanDepth) {
                pendingFolderDepth = depth
                pickFolderTree.launch(null)
            }

            fun launchScanAllStorage(depth: LibraryScanDepth) {
                if (LibraryScanner.hasAllStorageAudioPermission(this@MainActivity)) {
                    vm.scanAllStorage(depth)
                } else {
                    pendingStorageDepth = depth
                    requestAudioStoragePermission.launch(LibraryScanner.requiredAudioReadPermission())
                }
            }

            fun navigateTopLevel(tab: PrimaryNavTab) {
                val currentDest = navController.currentBackStackEntry?.destination
                val alreadyOnTab = when (tab) {
                    PrimaryNavTab.HOME -> currentDest?.hasRoute<HomeRoute>() == true
                    PrimaryNavTab.LIBRARY -> currentDest?.hasRoute<LibraryRoute>() == true
                    PrimaryNavTab.SETTINGS -> currentDest?.hasRoute<SettingsRoute>() == true
                }
                if (alreadyOnTab) return

                val targetRoute: Any = when (tab) {
                    PrimaryNavTab.HOME -> HomeRoute
                    PrimaryNavTab.LIBRARY -> LibraryRoute
                    PrimaryNavTab.SETTINGS -> SettingsRoute
                }
                val startId = navController.graph.findStartDestination().id
                navController.navigate(targetRoute) {
                    launchSingleTop = true
                    popUpTo(startId) { inclusive = false }
                }
            }

            fun shareDazzWazzItSummary() {
                val activeTrack = uiState.activeTrack ?: uiState.queue.firstOrNull()
                val recap = uiState.dazzWazzItSummary
                val summary = buildString {
                    append("Dazz It! — 2026 Dazz Wazz It!")
                    if (recap.totalPlays > 0) {
                        append("\n${recap.formattedDuration} listened · ${recap.totalPlays} plays · ${recap.losslessPercent}% lossless")
                        recap.topArtists.firstOrNull()?.let { append("\nTop Artist: ${it.artist}") }
                        recap.topTracks.firstOrNull()?.let { append("\nTop Track: ${it.title}") }
                    } else {
                        val losslessCount = uiState.queue.count { it.codec.isLossless() }
                        append("\n${uiState.queue.size} tracks queued ($losslessCount lossless)")
                    }
                    if (activeTrack != null) {
                        append("\nNow Listening: ${activeTrack.title} — ${activeTrack.artist} [${activeTrack.codec.name} ${activeTrack.format.formatted()}]")
                    }
                    append("\nOutput: ${uiState.outputStatus.name}")
                }
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Dazz It! — Dazz Wazz It!")
                    putExtra(Intent.EXTRA_TEXT, summary)
                }
                startActivity(Intent.createChooser(shareIntent, "Share Dazz Wazz It!"))
            }

            LaunchedEffect(uiState.transientStatus, uiState.settings.hudFadeSeconds) {
                if (uiState.transientStatus != null && uiState.settings.hudFadeSeconds > 0) {
                    delay(uiState.settings.hudFadeSeconds * 1000L)
                    vm.clearTransientStatus()
                }
            }

            LaunchedEffect(uiState.settings.hideStatusBar) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (uiState.settings.hideStatusBar) {
                    controller.hide(WindowInsetsCompat.Type.statusBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                }
            }

            DazzitTheme(
                darkTheme = uiState.settings.darkTheme,
                motionConfig = motion,
                onUiSoundTick = vm::playUiNavigationTick,
            ) {
                if (uiState.nativePrompt) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { vm.confirmNative(false) },
                        title = { Text("Exclusive USB") },
                        text = { Text("Lower your DAC volume first. Native DSD bypasses app volume and EQ. Allow for this connection?") },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { vm.confirmNative(true) }) {
                                Text("Allow")
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(onClick = { vm.confirmNative(false) }) { Text("Cancel") }
                        },
                    )
                }
                AttachFrameMetricsTelemetry(uiState.settings.performanceTelemetryEnabled)
                val backStackEntry by navController.currentBackStackEntryAsState()
                val dest = backStackEntry?.destination
                val activeTopTab = when {
                    dest?.hasRoute<HomeRoute>() == true -> PrimaryNavTab.HOME
                    dest?.hasRoute<LibraryRoute>() == true -> PrimaryNavTab.LIBRARY
                    dest?.hasRoute<SettingsRoute>() == true -> PrimaryNavTab.SETTINGS
                    else -> null
                }
                LaunchedEffect(activeTopTab) {
                    if (activeTopTab != null) {
                        vm.recordActiveNavTab(activeTopTab)
                    }
                }
                val xmbPageIndex = when {
                    dest?.hasRoute<HomeRoute>() == true -> 0f
                    dest?.hasRoute<LibraryRoute>() == true -> 1f
                    dest?.hasRoute<SettingsRoute>() == true -> 2f
                    dest?.hasRoute<NowPlayingRoute>() == true -> 3f
                    else -> 4f
                }
                LaunchedEffect(
                    backStackEntry?.destination?.id,
                    uiState.settings.libraryTheme,
                    uiState.settings.defaultLibraryStyle,
                    uiState.settings.playerUiStyle,
                ) {
                    val activeLocation = when {
                        dest?.hasRoute<HomeRoute>() == true -> "Screen: Home"
                        dest?.hasRoute<LibraryRoute>() == true -> if (uiState.settings.libraryTheme == LibraryTheme.DEFAULT) {
                            "Library: Default (${uiState.settings.defaultLibraryStyle.title})"
                        } else {
                            "Library: ${uiState.settings.libraryTheme.title}"
                        }
                        dest?.hasRoute<NowPlayingRoute>() == true -> "Player: ${uiState.settings.playerUiStyle.title}"
                        dest?.hasRoute<SettingsRoute>() == true -> "Screen: Settings"
                        dest?.hasRoute<EqRoute>() == true -> "Screen: Equalizer"
                        dest?.hasRoute<ProbeRoute>() == true -> "Screen: USB Probe"
                        dest?.hasRoute<DazzWazzItRoute>() == true -> "Screen: Dazz Wazz It!"
                        else -> "Screen: Home"
                    }
                    PerformanceTelemetry.setActiveLocation(activeLocation)
                }

                val initialStartRoute: Any = remember {
                    when (vm.initialBootTab) {
                        PrimaryNavTab.HOME -> HomeRoute
                        PrimaryNavTab.LIBRARY -> LibraryRoute
                        PrimaryNavTab.SETTINGS -> SettingsRoute
                    }
                }
                val waveState = rememberXmbWaveState()

                fun tabOrder(destination: NavDestination?): Int = when {
                    destination?.hasRoute<HomeRoute>() == true -> 0
                    destination?.hasRoute<LibraryRoute>() == true -> 1
                    destination?.hasRoute<SettingsRoute>() == true -> 2
                    else -> -1
                }

                ProvideDazzitAdaptive {
                Box(modifier = Modifier.fillMaxSize()) {
                    XmbPspGoWallpaper(
                        pageIndex = xmbPageIndex,
                        darkTheme = uiState.settings.darkTheme,
                        isPlaying = uiState.isPlaying,
                        waveState = waveState,
                        modifier = Modifier.fillMaxSize(),
                    )

                    NavHost(
                        navController = navController,
                        startDestination = initialStartRoute,
                        enterTransition = {
                            val from = tabOrder(initialState.destination)
                            val to = tabOrder(targetState.destination)
                            val dir = if (from >= 0 && to >= 0 && to != from) (if (to > from) 1 else -1) else 1
                            motion.tabEnter(dir)
                        },
                        exitTransition = {
                            val from = tabOrder(initialState.destination)
                            val to = tabOrder(targetState.destination)
                            val dir = if (from >= 0 && to >= 0 && to != from) (if (to > from) -1 else 1) else -1
                            motion.tabExit(dir)
                        },
                        popEnterTransition = { motion.tabEnter(-1) },
                        popExitTransition = { motion.tabExit(1) },
                    ) {
                        composable<HomeRoute> {
                            HomeScreen(
                                onRecap = { navController.navigate(DazzWazzItRoute) },
                                uiState = uiState,
                                onOpenNowPlaying = { navController.navigate(NowPlayingRoute) },
                                onNavigateTab = ::navigateTopLevel,
                                onSelectTrack = vm::selectTrackAndPlay,
                                onTogglePlayPause = vm::togglePlayPause,
                                onSkipNext = vm::skipNext,
                                onSkipPrevious = vm::skipPrevious,
                                onShufflePlay = vm::shufflePlay,
                                onDismissMiniplayer = vm::dismissMiniplayer,
                                onEnqueueTrack = vm::enqueueTrack,
                            )
                        }

                        composable<DazzWazzItRoute>(
                            enterTransition = { motion.pushEnter(fromRight = true) },
                            exitTransition = { motion.pushExit(toLeft = true) },
                            popEnterTransition = { motion.pushEnter(fromRight = false) },
                            popExitTransition = { motion.pushExit(toLeft = false) },
                        ) {
                            DazzWazzItScreen(
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
                                onShare = ::shareDazzWazzItSummary,
                                onSelectTrack = { track ->
                                    vm.selectTrackAndPlay(track)
                                    navController.navigate(NowPlayingRoute)
                                },
                                onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                            )
                        }

                        composable<NowPlayingRoute>(
                            enterTransition = { motion.sheetUpEnter() },
                            exitTransition = { motion.tabExit() },
                            popEnterTransition = { motion.tabEnter() },
                            popExitTransition = { motion.sheetDownExit() },
                        ) {
                            when (uiState.settings.playerUiStyle) {
                                PlayerUiStyle.COVERFLOW -> CoverFlowNowPlayingScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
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
                                    onTogglePlayPause = vm::togglePlayPause,
                                    onSkipNext = vm::skipNext,
                                    onSkipPrevious = vm::skipPrevious,
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = vm::selectTrackAndPlay,
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                )
                                PlayerUiStyle.DEFAULT -> XmbNowPlayingScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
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
                                    onTogglePlayPause = vm::togglePlayPause,
                                    onSkipNext = vm::skipNext,
                                    onSkipPrevious = vm::skipPrevious,
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = vm::selectTrackAndPlay,
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                )
                            }
                        }

                        composable<LibraryRoute> {
                            LibraryScreen(
                                uiState = uiState,
                                onOpenNowPlaying = { navController.navigate(NowPlayingRoute) },
                                onNavigateTab = ::navigateTopLevel,
                                onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                                onAddFolder = ::launchAddFolder,
                                onScanLibrary = vm::scanLibrary,
                                onScanAllStorage = ::launchScanAllStorage,
                                onRemoveFolder = vm::removeFolderFromLibrary,
                                onSelectTrack = vm::selectTrackAndPlay,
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
                                onTogglePlayPause = vm::togglePlayPause,
                                onSkipNext = vm::skipNext,
                                onSkipPrevious = vm::skipPrevious,
                                onShufflePlay = vm::shufflePlay,
                                onDismissMiniplayer = vm::dismissMiniplayer,
                                onNavigateEq = { navController.navigate(EqRoute) },
                                onNavigateProbe = { navController.navigate(ProbeRoute) },
                            )
                        }

                        composable<SettingsRoute> {
                            SettingsScreen(
                                uiState = uiState,
                                onNavigateTab = ::navigateTopLevel,
                                onOpenNowPlaying = { navController.navigate(NowPlayingRoute) },
                                onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                                onSelectLibraryTheme = vm::setLibraryTheme,
                                onSelectDefaultLibraryStyle = vm::setDefaultLibraryStyle,
                                onSelectPlayerUiStyle = vm::setPlayerUiStyle,
                                onSelectSeekbarStyle = vm::setSeekbarStyle,
                                onSelectPlaySwipeUp = vm::setPlaySwipeUpAction,
                                onSelectPlaySwipeDown = vm::setPlaySwipeDownAction,
                                onSelectModeSwipeLeft = vm::setModeSwipeLeftAction,
                                onSelectModeSwipeRight = vm::setModeSwipeRightAction,
                                onSetControlsFadeSeconds = vm::setControlsFadeSeconds,
                                onSetFadeSeekbar = vm::setFadeSeekbar,
                                onSetFadeBottomButtons = vm::setFadeBottomButtons,
                                onSetFadeTopButtons = vm::setFadeTopButtons,
                                onSetFadeActionDock = vm::setFadeActionDock,
                                onSetTextFadeSeconds = vm::setTextFadeSeconds,
                                onSetHudFadeSeconds = vm::setHudFadeSeconds,
                                onSetFadeGhostOpacity = vm::setFadeGhostOpacity,
                                onSetShowRemainingTime = vm::setShowRemainingTime,
                                onSetShowArtworkWaveOverlay = vm::setShowArtworkWaveOverlay,
                                onSetPlayerNavButtonTarget = vm::setPlayerNavButtonTarget,
                                onSelectSettingsCategory = vm::setLastSettingsCategory,
                                onSetStartupPageMode = vm::setStartupPageMode,
                                onSetAnimationsEnabled = vm::setAnimationsEnabled,
                                onSetAnimationSpeed = vm::setAnimationSpeed,
                                onSetHideStatusBar = vm::setHideStatusBar,
                                onSetLibraryScrollMode = vm::setLibraryScrollMode,
                                onSetAutoPlayOnLibrarySelect = vm::setAutoPlayOnLibrarySelect,
                                onSetFirstTapInstaPlay = vm::setFirstTapInstaPlay,
                                onSetPerformanceTelemetryEnabled = vm::setPerformanceTelemetryEnabled,
                                onSetRescanInterval = vm::setRescanInterval,
                                onAddFolder = ::launchAddFolder,
                                onScanLibrary = vm::scanLibrary,
                                onScanAllStorage = ::launchScanAllStorage,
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
                                onSetUiSoundsEnabled = vm::setUiSoundsEnabled,
                                onSetUiSoundPreset = vm::setUiSoundPreset,
                                onSetUiSoundVolume = vm::setUiSoundVolume,
                                onSetMuteUiSoundsWhilePlaying = vm::setMuteUiSoundsWhilePlaying,
                                onPickCustomUiSound = { pickCustomUiSound.launch(arrayOf("audio/*")) },
                                onSetShowBottomLyricsCaption = vm::setShowBottomLyricsCaption,
                                onSetLyricsCanvasBackdrop = vm::setLyricsCanvasBackdrop,
                                onSetOnlineLyricsEnabled = vm::setOnlineLyricsEnabled,
                                onSetLyricsAnimationStyle = vm::setLyricsAnimationStyle,
                                onSetLyricsFontScale = vm::setLyricsFontScale,
                                onSetLyricsCenterAligned = vm::setLyricsCenterAligned,
                                onClearLyricsCache = vm::clearLyricsCache,
                                onShowTransientStatus = vm::setTransientStatus,
                                onToggleEq = vm::toggleEqEnabled,
                                onSetTierABitPerfectEnabled = vm::setTierABitPerfectEnabled,
                                onSetTierBUsbExclusiveEnabled = vm::setTierBUsbExclusiveEnabled,
                                onUsbPolicy = vm::setUsbPolicy,
                                onReleaseUsb = vm::releaseUsb,
                                onSetDsdOutputMode = vm::setDsdOutputMode,
                                onOpenEq = { navController.navigate(EqRoute) },
                                onOpenProbe = { navController.navigate(ProbeRoute) },
                                onTogglePlayPause = vm::togglePlayPause,
                                onSkipNext = vm::skipNext,
                                onSkipPrevious = vm::skipPrevious,
                                onShufflePlay = vm::shufflePlay,
                                onDismissMiniplayer = vm::dismissMiniplayer,
                            )
                        }

                        composable<EqRoute>(
                            enterTransition = { motion.pushEnter(fromRight = true) },
                            exitTransition = { motion.pushExit(toLeft = true) },
                            popEnterTransition = { motion.pushEnter(fromRight = false) },
                            popExitTransition = { motion.pushExit(toLeft = false) },
                        ) {
                            PeqScreen(
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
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
                                onSelectDitherMode = vm::setDitherMode,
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
                            )
                        }
                    }

                    // Global top floating pill notification
                    AnimatedVisibility(
                        visible = uiState.transientStatus != null,
                        enter = if (!motion.enabled) {
                            EnterTransition.None
                        } else {
                            slideInVertically(motion.tweenSpec<IntOffset>(300)) { -it } +
                                fadeIn(motion.tweenSpec(260))
                        },
                        exit = if (!motion.enabled) {
                            ExitTransition.None
                        } else {
                            slideOutVertically(motion.tweenSpec<IntOffset>(220)) { -it } +
                                fadeOut(motion.tweenSpec(200))
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 12.dp, start = 20.dp, end = 20.dp),
                    ) {
                        Surface(
                            modifier = Modifier
                                .widthIn(max = 360.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(999.dp),
                                )
                                .clickable { vm.clearTransientStatus() }
                                .testTag("top_notification_pill"),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
                            shadowElevation = 6.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                                Text(
                                    text = uiState.transientStatus.orEmpty(),
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (savedInstanceState == null) {
                        LaunchWave(
                            enabled = uiState.settings.animationsEnabled,
                            waveState = waveState,
                            pageIndex = xmbPageIndex,
                        )
                    }
                }
                }
            }
        }
    }
}
