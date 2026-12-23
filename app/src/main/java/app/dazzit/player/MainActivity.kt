package app.dazzit.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import app.dazzit.player.hardware.PlaybackOwner
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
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
import androidx.navigation.toRoute
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.data.AppleMusicPlayerConfig
import app.dazzit.player.data.AttachFrameMetricsTelemetry
import app.dazzit.player.ui.hig.HigSimpleAlertDialog
import app.dazzit.player.ui.hig.LocalHigHazeState
import app.dazzit.player.ui.hig.higBlurSource
import app.dazzit.player.ui.theme.projectMomentumPx
import app.dazzit.player.ui.theme.rubberBandPx
import dev.chrisbanes.haze.HazeState
import app.dazzit.player.data.DisplayRefreshRateTarget
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.MiniplayerTransitionStyle
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AppUiShellHost
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LaunchWave
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.OutputCastWidditSheet
import app.dazzit.player.ui.components.PaintDropletFlightOverlay
import app.dazzit.player.ui.components.PaintDropletTransitionState
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.SharedPlayerTransitionContext
import app.dazzit.player.ui.components.XmbPspGoWallpaper
import app.dazzit.player.ui.components.extractPaintDropletPaletteFromBitmap
import app.dazzit.player.ui.components.rememberXmbWaveState
import app.dazzit.player.ui.components.usesAnalogOverlayLayers
import app.dazzit.player.ui.screens.AlbumDetailScreen
import app.dazzit.player.ui.screens.ArtistDetailScreen
import app.dazzit.player.ui.screens.CassetteNowPlayingScreen
import app.dazzit.player.ui.screens.CdPlayerNowPlayingScreen
import app.dazzit.player.ui.screens.CdTrayNowPlayingScreen
import app.dazzit.player.ui.screens.CoverFlowNowPlayingScreen
import app.dazzit.player.ui.screens.DazzWazzItScreen
import app.dazzit.player.ui.screens.ExploreSearchScreen
import app.dazzit.player.ui.screens.HomeScreen
import app.dazzit.player.ui.screens.InnerTubeLoginScreen
import app.dazzit.player.ui.screens.LibraryScreen
import app.dazzit.player.ui.hig.HigGalleryScreen
import app.dazzit.player.ui.screens.LibraryUiStudioScreen
import app.dazzit.player.ui.screens.LocalPlayerExtraActions
import app.dazzit.player.ui.screens.ModuleDetailsScreen
import app.dazzit.player.ui.screens.PeqScreen
import app.dazzit.player.ui.screens.PlayerExtraActions
import app.dazzit.player.ui.screens.PlayerUiStudioScreen
import app.dazzit.player.ui.screens.ProbeScreen
import app.dazzit.player.ui.screens.RadioStationScreen
import app.dazzit.player.ui.screens.SettingsScreen
import app.dazzit.player.ui.screens.SpotifyLoginScreen
import app.dazzit.player.ui.screens.StreamReceiverScreen
import app.dazzit.player.ui.screens.AppleMusicNowPlayingScreen
import app.dazzit.player.ui.screens.VinylNowPlayingScreen
import app.dazzit.player.ui.screens.XmbNowPlayingScreen
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.dap.DapControls
import app.dazzit.player.dap.Action as DapAction
import app.dazzit.player.dap.dapPlayback
import app.dazzit.player.dap.DapApps
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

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

class MainActivity : ComponentActivity() {

    private val dapControls by lazy { DapControls(this) }
    private val showDapApps = androidx.compose.runtime.mutableStateOf(false)

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (hasWindowFocus() && dapControls.dispatch(event, { super.dispatchKeyEvent(it) }) { action ->
                when (action) {
                    DapAction.BACK -> onBackPressedDispatcher.onBackPressed()
                    DapAction.APPS -> showDapApps.value = true
                    else -> player.dapPlayback(action)
                }
            }) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) dapControls.clear()
    }

    private val player by lazy { PlaybackOwner.player(application) }

    override fun onDestroy() {
        PlaybackOwner.detach(isChangingConfigurations)
        super.onDestroy()
    }

    override fun onStart() {
        super.onStart()
        player.setAppVisible(true)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        app.dazzit.player.ui.components.EmbeddedArtCache.trim(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            app.dazzit.player.hardware.LyricsRomanizer.releaseDictionary()
        }
    }

    override fun onStop() {
        if (!isChangingConfigurations) player.setAppVisible(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME) && hasWindowFocus()) showDapApps.value = true
        setIntent(intent)
        player.muzoConnect.handle(intent.data)
        player.handleDiscordOAuthRedirect(intent.data)
        player.setAppVisible(true)
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching {
                splashScreen.setOnExitAnimationListener { splashScreenView ->
                    splashScreenView.animate()
                        .alpha(0f)
                        .setDuration(220L)
                        .withEndAction { runCatching { splashScreenView.remove() } }
                        .start()
                }
            }
        }
        app.dazzit.player.hardware.PlaybackDiagnosticsLog.init(this)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (previousHandler?.javaClass?.name?.startsWith("app.dazzit.player") != true) {
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    val stack = android.util.Log.getStackTraceString(throwable).take(1200)
                    app.dazzit.player.hardware.PlaybackDiagnosticsLog.record(
                        "CRASH(${thread.name})",
                        "${throwable.javaClass.simpleName}: ${throwable.message.orEmpty()}\n$stack",
                    )
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
        PlaybackOwner.attach()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        intent?.data?.let { data ->
            player.muzoConnect.handle(data)
            player.handleDiscordOAuthRedirect(data)
        }
        setContent {
            val vm = player
            val originalState by vm.uiState.collectAsStateWithLifecycle()
            val performance = app.dazzit.player.ui.screens.PlayerControls.performance(this@MainActivity)
            val uiState = if (!performance.value) originalState else originalState.copy(
                settings = originalState.settings.copy(animationsEnabled = false,
                    showArtworkWaveOverlay = false, lyricsCanvasBackdrop = false))
            val navController = rememberNavController()
            val coroutineScope = rememberCoroutineScope()
            var isPlayerExpanded by rememberSaveable { mutableStateOf(false) }
    var showOutputHubSheet by remember { mutableStateOf(false) }
    LaunchedEffect(vm) {
        for (message in vm.receiverExits) {
            showOutputHubSheet = false
            isPlayerExpanded = false
            navController.navigate(StreamReceiverRoute) { launchSingleTop = true }
            vm.setTransientStatus(message)
        }
    }
    LaunchedEffect(Unit) {
        app.dazzit.player.ui.screens.PlayerControls.pending.collect { if (it != null) isPlayerExpanded = true }
    }
            var returnToPlayerAfterEq by rememberSaveable { mutableStateOf(false) }
            var pendingLibraryJump by remember { mutableStateOf<Pair<LibraryCategory, String>?>(null) }
            var splashContentRevealed by rememberSaveable { mutableStateOf(savedInstanceState != null) }
            var splashOverlayActive by rememberSaveable { mutableStateOf(savedInstanceState == null) }
            val sheetDragOffsetY = remember { Animatable(0f) }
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

            var pickedRepairCoverBytes by remember { mutableStateOf<ByteArray?>(null) }
            val pickRepairCoverImage = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia(),
            ) { uri ->
                if (uri != null) {
                    coroutineScope.launch(Dispatchers.IO) {
                        val bytes = runCatching {
                            contentResolver.openInputStream(uri)?.use { stream ->
                                val out = java.io.ByteArrayOutputStream()
                                val buf = ByteArray(16 * 1024)
                                var total = 0
                                val maxBytes = 8 * 1024 * 1024
                                while (total < maxBytes) {
                                    val read = stream.read(buf)
                                    if (read <= 0) break
                                    val take = minOf(read, maxBytes - total)
                                    out.write(buf, 0, take)
                                    total += take
                                }
                                if (out.size() > 0) out.toByteArray() else null
                            }
                        }.getOrNull()
                        if (bytes != null) {
                            pickedRepairCoverBytes = bytes
                        } else {
                            vm.setTransientStatus("Could not read selected image")
                        }
                    }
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

            val importPlaylistFile = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    vm.importPlaylistUri(uri)
                }
            }

            var pendingExportPlaylist by remember {
                mutableStateOf<Triple<String, List<LibraryTrack>, PlaylistFormat>?>(null)
            }
            val exportPlaylistFile = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("*/*"),
            ) { uri ->
                val pending = pendingExportPlaylist
                pendingExportPlaylist = null
                if (uri != null && pending != null) {
                    vm.exportPlaylistToUri(pending.first, pending.second, pending.third, uri)
                }
            }

            fun launchExportPlaylist(name: String, tracks: List<LibraryTrack>, format: PlaylistFormat) {
                pendingExportPlaylist = Triple(name, tracks, format)
                val safeName = name.ifBlank { "playlist" }.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim()
                exportPlaylistFile.launch("${safeName.ifBlank { "playlist" }}.${format.extension}")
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

            val handleViewLocalMetadata: (LibraryCategory, String) -> Unit = { category, query ->
                pendingLibraryJump = category to query
                isPlayerExpanded = false
                navigateTopLevel(PrimaryNavTab.LIBRARY)
            }

            fun shareDazzWazzItSummary() {
                if (app.dazzit.player.ui.ShareStatCardExporter.exportAndShareCard(
                        context = this@MainActivity,
                        stats = uiState.listeningStatsData,
                        range = app.dazzit.player.data.JournalRange.ALL,
                    )
                ) {
                    return
                }
                val activeTrack = uiState.activeTrack ?: uiState.queue.firstOrNull()
                val recap = uiState.dazzWazzItSummary
                val summary = buildString {
                    append("Dazz It! — 2026 Dazz Wazz It!")
                    if (recap.totalPlays > 0) {
                        append("\n${recap.formattedDuration} listened · ${recap.losslessPercent}% lossless")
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
                xmbColorTheme = uiState.settings.xmbColorTheme,
                motionConfig = motion,
                onUiSoundTick = vm::playUiNavigationTick,
                onPlayerUiSfx = vm::playPlayerUiSfx,
            ) {
                CompositionLocalProvider(
                    app.dazzit.player.ui.components.LocalDeepPerformanceMode provides uiState.settings.deepPerformanceMode,
                    app.dazzit.player.ui.components.LocalQualityUpgradeStatus provides uiState.qualityUpgradeStatus,
                    app.dazzit.player.ui.components.LocalPidazzItTrigger provides vm::triggerPidazzIt,
                ) {
                if (showDapApps.value) DapApps { showDapApps.value = false }
                if (uiState.nativePrompt) {
                    HigSimpleAlertDialog(
                        title = "Exclusive USB",
                        message = "Lower your DAC volume first. Native DSD bypasses app volume and EQ. Allow for this connection?",
                        confirmLabel = "Allow",
                        dismissLabel = "Cancel",
                        onConfirm = { vm.confirmNative(true) },
                        onDismissRequest = { vm.confirmNative(false) },
                    )
                }
                val shellContext = LocalContext.current
                var showFirstLaunchShellPicker by remember {
                    mutableStateOf(!app.dazzit.player.ui.components.ObbyShellPrefs.hasPickedOnFirstLaunch(shellContext))
                }
                if (showFirstLaunchShellPicker && !splashOverlayActive) {
                    app.dazzit.player.ui.components.FirstLaunchShellPickerDialog(
                        currentShell = uiState.settings.appUiShell,
                        onConfirm = { picked ->
                            app.dazzit.player.ui.components.ObbyShellPrefs.markFirstLaunchPicked(shellContext)
                            showFirstLaunchShellPicker = false
                            vm.setAppUiShell(picked)
                            if (picked == app.dazzit.player.ui.components.AppUiShell.OBBY) {
                                // Auto-pair Dazzle player UI only on first startup when user picks Obby.
                                vm.setPlayerUiStyle(PlayerUiStyle.APPLE_MUSIC)
                            }
                        },
                    )
                }
                var launchPendingUpdate by remember { mutableStateOf<app.dazzit.player.core.CheckedUpdateResult?>(null) }
                LaunchedEffect(splashOverlayActive) {
                    if (!splashOverlayActive && !showFirstLaunchShellPicker) {
                        val channel = app.dazzit.player.core.GitHubReleaseUpdater.loadChannel(shellContext)
                        val res = app.dazzit.player.core.GitHubReleaseUpdater.checkLatestRelease(
                            repoSlug = uiState.settings.githubUpdaterRepoSlug,
                            currentVersion = BuildConfig.VERSION_NAME,
                            neverRemindVersion = uiState.settings.updaterNeverRemindVersion,
                            snoozedUntilMs = uiState.settings.updaterSnoozedUntilMs,
                            channel = channel,
                        )
                        res.onSuccess { checked ->
                            if (checked.updateAvailable && !checked.suppressedByPreference) {
                                launchPendingUpdate = checked
                            }
                        }
                    }
                }
                launchPendingUpdate?.let { rel ->
                    val updateScope = rememberCoroutineScope()
                    app.dazzit.player.ui.components.GitHubUpdateChangelogDialog(
                        result = rel,
                        onUpdate = {
                            launchPendingUpdate = null
                            val url = rel.releasePageUrl
                            if (url.endsWith(".apk", ignoreCase = true)) {
                                if (!app.dazzit.player.core.InAppApkInstaller.canInstallPackages(shellContext)) {
                                    android.widget.Toast.makeText(
                                        shellContext,
                                        "Allow \"Install unknown apps\" then tap Update again",
                                        android.widget.Toast.LENGTH_LONG,
                                    ).show()
                                    app.dazzit.player.core.InAppApkInstaller.openInstallPermissionSettings(shellContext)
                                } else {
                                    android.widget.Toast.makeText(
                                        shellContext,
                                        "Downloading ${rel.latestVersion}…",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                    updateScope.launch {
                                        val dl = app.dazzit.player.core.InAppApkInstaller.downloadApk(
                                            context = shellContext,
                                            apkUrl = url,
                                            versionTag = rel.latestVersion,
                                        )
                                        dl.onSuccess { apkFile ->
                                            app.dazzit.player.core.InAppApkInstaller.launchInstaller(shellContext, apkFile)
                                        }.onFailure { err ->
                                            android.widget.Toast.makeText(
                                                shellContext,
                                                err.message ?: "Update download failed",
                                                android.widget.Toast.LENGTH_LONG,
                                            ).show()
                                        }
                                    }
                                }
                            } else if (url.isNotBlank()) {
                                runCatching {
                                    shellContext.startActivity(
                                        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                        },
                        onLater = {
                            launchPendingUpdate = null
                            vm.snoozeUpdateLater()
                        },
                        onNeverRemind = {
                            launchPendingUpdate = null
                            vm.neverRemindUpdateVersion(rel.latestVersion)
                        },
                    )
                }
                AttachFrameMetricsTelemetry(
                    uiState.settings.performanceTelemetryEnabled && !uiState.settings.deepPerformanceMode,
                )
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
                    isPlayerExpanded -> 3f
                    dest?.hasRoute<HomeRoute>() == true -> 0f
                    dest?.hasRoute<LibraryRoute>() == true -> 1f
                    dest?.hasRoute<SettingsRoute>() == true -> 2f
                    dest?.hasRoute<NowPlayingRoute>() == true -> 3f
                    else -> 4f
                }
                val isNowPlayingRoute = dest?.hasRoute<NowPlayingRoute>() == true
                LaunchedEffect(isPlayerExpanded, isNowPlayingRoute) {
                    vm.setPlayerExpanded(isPlayerExpanded || isNowPlayingRoute)
                    if (isPlayerExpanded) {
                        sheetDragOffsetY.snapTo(0f)
                    } else {
                        sheetDragOffsetY.snapTo(0f)
                        vm.showMiniplayer()
                    }
                }
                BackHandler(enabled = isPlayerExpanded) {
                    isPlayerExpanded = false
                }
                LaunchedEffect(
                    backStackEntry?.destination?.id,
                    isPlayerExpanded,
                    uiState.settings.libraryTheme,
                    uiState.settings.defaultLibraryStyle,
                    uiState.settings.playerUiStyle,
                ) {
                    val activeLocation = when {
                        isPlayerExpanded -> "Player: ${uiState.settings.playerUiStyle.title}"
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
                        dest?.hasRoute<StreamReceiverRoute>() == true -> "Screen: DAC It!"
                        dest?.hasRoute<PlayerUiStudioRoute>() == true -> "Screen: Player UI Studio"
                        dest?.hasRoute<LibraryUiStudioRoute>() == true -> "Screen: Library UI Studio"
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
                LaunchedEffect(splashOverlayActive) {
                    if (!splashOverlayActive) {
                        waveState.splashBoostActive = false
                        waveState.splashSpeedFactor = 0f
                        waveState.splashPulse = 0f
                    }
                }
                LaunchedEffect(uiState.settings.displayRefreshRateTarget) {
                    applyPreferredRefreshRate(this@MainActivity, uiState.settings.displayRefreshRateTarget)
                }

                fun tabOrder(destination: NavDestination?): Int = when {
                    destination?.hasRoute<HomeRoute>() == true -> 0
                    destination?.hasRoute<LibraryRoute>() == true -> 1
                    destination?.hasRoute<SettingsRoute>() == true -> 2
                    else -> -1
                }

                val widditState by vm.widditController.state.collectAsStateWithLifecycle()
                

                ProvideDazzitAdaptive {
                AppUiShellHost(activeShell = uiState.settings.appUiShell) {
                SharedTransitionLayout {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val maxHeightPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
                    val dismissProgress = if (isPlayerExpanded) {
                        (sheetDragOffsetY.value / (maxHeightPx * 0.48f)).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val backgroundScale by animateFloatAsState(
                        targetValue = if (isPlayerExpanded) lerp(0.935f, 1.0f, dismissProgress) else 1.0f,
                        animationSpec = motion.smoothSpringSpec(),
                        label = "playerBackgroundScale",
                    )
                    val backgroundCornerDp = if (isPlayerExpanded) lerp(18f, 0f, dismissProgress).dp else 0.dp
                    val splashContentAlpha by animateFloatAsState(
                        targetValue = if (splashContentRevealed) 1f else 0f,
                        animationSpec = motion.tweenSpec(360),
                        label = "splashRevealAlpha",
                    )

                    XmbPspGoWallpaper(
                        pageIndex = xmbPageIndex,
                        darkTheme = uiState.settings.darkTheme,
                        isPlaying = uiState.isPlaying,
                        waveState = waveState,
                        xmbColorTheme = uiState.settings.xmbColorTheme,
                        xmbGradientVariant = uiState.settings.xmbGradientVariant,
                        modifier = Modifier.fillMaxSize(),
                    )

                    val paintDropletState = remember { PaintDropletTransitionState() }
                    paintDropletState.style = uiState.settings.miniplayerTransitionStyle
                    paintDropletState.playerUiStyle = uiState.settings.playerUiStyle
                    val activityContext = LocalContext.current
                    val themePrimary = MaterialTheme.colorScheme.primary
                    val themeSecondary = MaterialTheme.colorScheme.secondary
                    val themeTertiary = MaterialTheme.colorScheme.tertiary
                    val activeArtUri = uiState.activeTrack?.uri
                    LaunchedEffect(activeArtUri, themePrimary, themeSecondary, themeTertiary) {
                        val bmp = activeArtUri?.let { uri ->
                            EmbeddedArtCache.getBestCached(uri, 128)
                                ?: EmbeddedArtCache.load(activityContext, uri, 128)
                        }
                        paintDropletState.palette = extractPaintDropletPaletteFromBitmap(
                            bitmap = bmp,
                            fallbackPrimary = themePrimary,
                            fallbackSecondary = themeSecondary,
                            fallbackTertiary = themeTertiary,
                        )
                    }
                    var wasPlayerExpandedForDroplet by remember { mutableStateOf(isPlayerExpanded) }
                    LaunchedEffect(
                        isPlayerExpanded,
                        uiState.settings.miniplayerTransitionStyle,
                        uiState.settings.playerUiStyle,
                        motion.enabled,
                        motion.clampedSpeed,
                    ) {
                        val expandingNow = isPlayerExpanded && !wasPlayerExpandedForDroplet
                        wasPlayerExpandedForDroplet = isPlayerExpanded
                        val shouldRunDroplet = expandingNow &&
                            motion.enabled &&
                            uiState.settings.miniplayerTransitionStyle == MiniplayerTransitionStyle.PAINT_DROPLET
                        if (shouldRunDroplet) {
                            paintDropletState.isActive = true
                            paintDropletState.progress = 0f
                            val durationMs = (1050f / motion.clampedSpeed).roundToInt().coerceIn(520, 1550)
                            val anim = Animatable(0f)
                            anim.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = durationMs, easing = LinearEasing),
                            ) {
                                paintDropletState.progress = value
                            }
                            paintDropletState.progress = 1f
                            paintDropletState.isActive = false
                        } else if (!isPlayerExpanded) {
                            paintDropletState.isActive = false
                            paintDropletState.progress = 1f
                        }
                    }

                    val playerArtworkMorphProgress by animateFloatAsState(
                        targetValue = if (isPlayerExpanded) 1f else 0f,
                        animationSpec = if (motion.enabled) {
                            androidx.compose.animation.core.spring(
                                dampingRatio = 0.88f,
                                stiffness = (420f * motion.clampedSpeed * motion.clampedSpeed).coerceIn(220f, 1800f),
                                visibilityThreshold = 0.004f,
                            )
                        } else {
                            motion.tweenSpec(1)
                        },
                        label = "playerArtworkMorphProgress",
                    )

                    val playerExtraActions = remember(navController, vm) {
                        PlayerExtraActions(
                            onShareTrack = { track -> vm.shareTrack(track) },
                            onStartTrackRadio = { track ->
                                if (track != null) {
                                    vm.startTrackRadio(track)
                                    isPlayerExpanded = false
                                    navController.navigate(
                                        RadioStationRoute(
                                            seedTitle = track.title,
                                            seedArtist = track.artist,
                                        ),
                                    )
                                }
                            },
                            onOpenArtist = { artist ->
                                if (artist.isNotBlank()) {
                                    isPlayerExpanded = false
                                    navController.navigate(ArtistDetailRoute(artistName = artist))
                                }
                            },
                            onOpenAlbum = { album, artist ->
                                if (album.isNotBlank()) {
                                    isPlayerExpanded = false
                                    navController.navigate(AlbumDetailRoute(albumTitle = album, artistName = artist))
                                }
                            },
                            onOpenExploreQuery = { query ->
                                if (query.isNotBlank()) {
                                    isPlayerExpanded = false
                                    navController.navigate(ExploreSearchRoute(initialQuery = query))
                                }
                            },
                            onDownloadTrack = { track -> vm.downloadStreamTrack(track) },
                            onOpenOutputHub = { showOutputHubSheet = true },
                            onPlayNext = { track -> vm.playNext(track) },
                            onSetSleepTimerMinutes = { minutes -> vm.setSleepTimerMinutes(minutes) },
                            onToggleQueueAutoContinue = { enabled -> vm.setQueueAutoContinueEnabled(enabled) },
                            onOpenExplore = {
                                isPlayerExpanded = false
                                navController.navigate(ExploreSearchRoute(initialQuery = ""))
                            },
                            onOpenStats = {
                                isPlayerExpanded = false
                                navController.navigate(DazzWazzItRoute)
                            },
                            onOpenDacIt = {
                                isPlayerExpanded = false
                                navController.navigate(StreamReceiverRoute) { launchSingleTop = true }
                            },
                        )
                    }

                    val rootHazeState = remember { HazeState() }
                    CompositionLocalProvider(
                        LocalHigHazeState provides rootHazeState,
                        LocalPlayerExtraActions provides playerExtraActions,
                        LocalSharedPlayerTransition provides SharedPlayerTransitionContext(
                            sharedTransitionScope = this@SharedTransitionLayout,
                            isExpanded = isPlayerExpanded,
                            activeSourceTab = activeTopTab,
                            playerUiStyle = uiState.settings.playerUiStyle,
                            morphProgressProvider = { playerArtworkMorphProgress },
                            discAngleProvider = { paintDropletState.targetDiscAngleDeg },
                            onDiscAngleChanged = { deg -> paintDropletState.targetDiscAngleDeg = deg },
                            transitionStyle = uiState.settings.miniplayerTransitionStyle,
                            paintDropletState = paintDropletState,
                            onMiniplayerArtworkBoundsChanged = { rect ->
                                paintDropletState.sourceBoundsInRoot = rect
                            },
                            onPlayerArtworkBoundsChanged = { rect ->
                                paintDropletState.targetBoundsInRoot = rect
                            },
                        ),
                    ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = backgroundScale
                                scaleY = backgroundScale
                                alpha = splashContentAlpha
                            }
                            .clip(RoundedCornerShape(backgroundCornerDp))
                            .higBlurSource(rootHazeState),
                    ) {
                    NavHost(
                        navController = navController,
                        startDestination = initialStartRoute,
                        enterTransition = {
                            val from = tabOrder(initialState.destination)
                            val to = tabOrder(targetState.destination)
                            if (from >= 0 && to >= 0) {
                                if (motion.enabled) {
                                    val dir = if (to >= from) 1 else -1
                                    fadeIn(motion.microSpringSpec()) +
                                        androidx.compose.animation.slideInHorizontally(motion.smoothSpringSpec()) { (it * 0.04f * dir).roundToInt() }
                                } else androidx.compose.animation.EnterTransition.None
                            } else {
                                motion.tabEnter(1)
                            }
                        },
                        exitTransition = {
                            val from = tabOrder(initialState.destination)
                            val to = tabOrder(targetState.destination)
                            if (from >= 0 && to >= 0) {
                                if (motion.enabled) {
                                    val dir = if (to >= from) -1 else 1
                                    fadeOut(motion.microSpringSpec()) +
                                        androidx.compose.animation.slideOutHorizontally(motion.smoothSpringSpec()) { (it * 0.03f * dir).roundToInt() }
                                } else androidx.compose.animation.ExitTransition.None
                            } else {
                                motion.tabExit(-1)
                            }
                        },
                        popEnterTransition = {
                            val from = tabOrder(initialState.destination)
                            val to = tabOrder(targetState.destination)
                            if (from >= 0 && to >= 0) {
                                if (motion.enabled) {
                                    val dir = if (to >= from) 1 else -1
                                    fadeIn(motion.microSpringSpec()) +
                                        androidx.compose.animation.slideInHorizontally(motion.smoothSpringSpec()) { (it * 0.04f * dir).roundToInt() }
                                } else androidx.compose.animation.EnterTransition.None
                            } else {
                                motion.tabEnter(-1)
                            }
                        },
                        popExitTransition = {
                            val from = tabOrder(initialState.destination)
                            val to = tabOrder(targetState.destination)
                            if (from >= 0 && to >= 0) {
                                if (motion.enabled) {
                                    val dir = if (to >= from) -1 else 1
                                    fadeOut(motion.microSpringSpec()) +
                                        androidx.compose.animation.slideOutHorizontally(motion.smoothSpringSpec()) { (it * 0.03f * dir).roundToInt() }
                                } else androidx.compose.animation.ExitTransition.None
                            } else {
                                motion.tabExit(1)
                            }
                        },
                    ) {
                        composable<HomeRoute> {
                            CompositionLocalProvider(
                                app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                            HomeScreen(
                                onRecap = { navController.navigate(DazzWazzItRoute) },
                                uiState = uiState,
                                onOpenNowPlaying = { isPlayerExpanded = true },
                                onNavigateTab = ::navigateTopLevel,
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
                                onShareRecap = ::shareDazzWazzItSummary,
                                onOpenExplore = { q -> navController.navigate(ExploreSearchRoute(initialQuery = q)) },
                                onOpenRadio = { title, artist ->
                                    navController.navigate(RadioStationRoute(seedTitle = title, seedArtist = artist))
                                },
                            )
                            }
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
                                    isPlayerExpanded = true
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
                                    onTogglePlayPause = { vm.togglePlayPause() },
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                )
                                PlayerUiStyle.CASSETTE -> CassetteNowPlayingScreen(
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
                                    onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
                                    onCancelMechanicalPlayback = vm::cancelMechanicalGate,
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    onRecordSimulationPosition = vm::recordCassetteSimulationPosition,
                                    onClearSimulationPosition = vm::clearCassetteSimulationPosition,
                                )
                                PlayerUiStyle.VINYL -> VinylNowPlayingScreen(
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
                                    onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
                                    onCancelMechanicalPlayback = vm::cancelMechanicalGate,
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                )
                                PlayerUiStyle.APPLE_MUSIC -> AppleMusicNowPlayingScreen(
                                    uiState = uiState,
                                    onBack = {
                                        vm.showMiniplayer()
                                        if (!navController.popBackStack()) {
                                            navigateTopLevel(PrimaryNavTab.HOME)
                                        }
                                    },
                                    onTogglePlay = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onPrevious = { vm.skipPrevious() },
                                    onNext = { vm.skipNext() },
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLike = { vm.toggleLikeTrack(uiState.activeTrack) },
                                    onOpenLyrics = vm::toggleLyrics,
                                    onOpenQueue = { navigateTopLevel(PrimaryNavTab.LIBRARY) },
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleQueueAutoContinue = vm::setQueueAutoContinueEnabled,
                                )
                                PlayerUiStyle.CD_PLAYER -> CdPlayerNowPlayingScreen(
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
                                    onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
                                    onCancelMechanicalPlayback = vm::cancelMechanicalGate,
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                )
                                PlayerUiStyle.CD_TRAY -> CdTrayNowPlayingScreen(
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
                                    onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
                                    onCancelMechanicalPlayback = vm::cancelMechanicalGate,
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                )
                                PlayerUiStyle.DAZU_OSU -> app.dazzit.player.ui.screens.DazuOsuVisualizerScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = {
                                        vm.showMiniplayer()
                                        if (!navController.popBackStack()) navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateHome = { navigateTopLevel(PrimaryNavTab.HOME) },
                                    onNavigateLibrary = { navigateTopLevel(PrimaryNavTab.LIBRARY) },
                                    onNavigateEq = { navController.navigate(EqRoute) },
                                    onNavigateProbe = { navController.navigate(ProbeRoute) },
                                    onNavigateSettings = { navigateTopLevel(PrimaryNavTab.SETTINGS) },
                                    onTogglePlayPause = { vm.togglePlayPause() },
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = { vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics) },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    onToggleInteractiveMode = { enabled ->
                                        vm.setDazuVisualizerConfig(uiState.settings.dazuVisualizerConfig.copy(interactiveMode = enabled))
                                    },
                                    onUpdateConfig = { nextCfg -> vm.setDazuVisualizerConfig(nextCfg) },
                                )
                                PlayerUiStyle.DAZHU_GD -> app.dazzit.player.ui.screens.DazhuGdVisualizerScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = {
                                        vm.showMiniplayer()
                                        if (!navController.popBackStack()) navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateHome = { navigateTopLevel(PrimaryNavTab.HOME) },
                                    onNavigateLibrary = { navigateTopLevel(PrimaryNavTab.LIBRARY) },
                                    onNavigateEq = { navController.navigate(EqRoute) },
                                    onNavigateProbe = { navController.navigate(ProbeRoute) },
                                    onNavigateSettings = { navigateTopLevel(PrimaryNavTab.SETTINGS) },
                                    onTogglePlayPause = { vm.togglePlayPause() },
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = { vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics) },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    onToggleInteractiveMode = { enabled ->
                                        vm.setDazhuVisualizerConfig(uiState.settings.dazhuVisualizerConfig.copy(interactiveMode = enabled))
                                    },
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
                                    onTogglePlayPause = { vm.togglePlayPause() },
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                )
                            }
                        }

                        composable<LibraryRoute> {
                            CompositionLocalProvider(
                                app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                            LibraryScreen(
                                uiState = uiState,
                                onOpenNowPlaying = { isPlayerExpanded = true },
                                onNavigateTab = ::navigateTopLevel,
                                onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                                onAddFolder = ::launchAddFolder,
                                onScanLibrary = vm::scanLibrary,
                                onScanAllStorage = ::launchScanAllStorage,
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
                                onImportPlaylist = { importPlaylistFile.launch(arrayOf("*/*")) },
                                onExportPlaylist = ::launchExportPlaylist,
                                onNavigateEq = {
                                    returnToPlayerAfterEq = false
                                    navController.navigate(EqRoute)
                                },
                                onNavigateProbe = { navController.navigate(ProbeRoute) },
                                pickedRepairCoverBytes = pickedRepairCoverBytes,
                                onClearPickedRepairCover = { pickedRepairCoverBytes = null },
                                onPickRepairCoverImage = {
                                    pickRepairCoverImage.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                onSearchRepairMetadata = vm::searchOnlineMetadataForRepair,
                                onClearRepairSearchResults = vm::clearRepairSearchResults,
                                onApplyRepairMetadataAndCover = vm::applyRepairMetadataAndCover,
                                onSelectSortBy = vm::setLibrarySortBy,
                                pendingLibraryJump = pendingLibraryJump,
                                onConsumePendingLibraryJump = { pendingLibraryJump = null },
                            )
                            }
                        }

                        composable<SettingsRoute> {
                            CompositionLocalProvider(
                                app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                            SettingsScreen(
                                uiState = uiState,
                                onNavigateTab = ::navigateTopLevel,
                                onOpenNowPlaying = { isPlayerExpanded = true },
                                onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                                onSelectLibraryTheme = vm::setLibraryTheme,
                                onSelectDefaultLibraryStyle = vm::setDefaultLibraryStyle,
                                onSelectPlayerUiStyle = vm::setPlayerUiStyle,
                                onSelectMiniplayerTransitionStyle = vm::setMiniplayerTransitionStyle,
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
                                onSetShowAudioCodecBadge = vm::setShowAudioCodecBadge,
                                onSetPlayerNavButtonTarget = vm::setPlayerNavButtonTarget,
                                onSelectSettingsCategory = vm::setLastSettingsCategory,
                                onSetStartupPageMode = vm::setStartupPageMode,
                                onSetAnimationsEnabled = vm::setAnimationsEnabled,
                                onSetAnimationSpeed = vm::setAnimationSpeed,
                                onSetHideStatusBar = vm::setHideStatusBar,
                                onSetBatteryBarIndicatorEnabled = vm::setBatteryBarIndicatorEnabled,
                                onSetLocalRecentlyAddedLimit = vm::setLocalRecentlyAddedLimit,
                                onSetStreamingRecentlyAddedLimit = vm::setStreamingRecentlyAddedLimit,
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
                                onSetUiSoundsEnabled = vm::setLibraryUiSoundsEnabled,
                                onSetLibraryUiSoundChannel = vm::setLibraryUiSoundChannel,
                                onSetPlayerUiSoundsEnabled = vm::setPlayerUiSoundsEnabled,
                                onSetPlayerUiSoundChannel = vm::setPlayerUiSoundChannel,
                                onSetUiSoundPreset = vm::setUiSoundPreset,
                                onSetUiSoundVolume = vm::setUiSoundVolume,
                                onSetMuteUiSoundsWhilePlaying = vm::setMuteUiSoundsWhilePlaying,
                                onPickCustomUiSound = { pickCustomUiSound.launch(arrayOf("audio/*")) },
                                onSetShowBottomLyricsCaption = vm::setShowBottomLyricsCaption,
                                onSetLyricsCanvasBackdrop = vm::setLyricsCanvasBackdrop,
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
                                pickedRepairCoverBytes = pickedRepairCoverBytes,
                                onClearPickedRepairCover = { pickedRepairCoverBytes = null },
                                onPickRepairCoverImage = {
                                    pickRepairCoverImage.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                onSearchRepairMetadata = vm::searchOnlineMetadataForRepair,
                                onClearRepairSearchResults = vm::clearRepairSearchResults,
                                onApplyRepairMetadataAndCover = vm::applyRepairMetadataAndCover,
                                onStartBatchEnrich = vm::startBatchEnrichMatchedSongs,
                                onCancelBatchEnrich = vm::cancelBatchEnrich,
                                onShowTransientStatus = vm::setTransientStatus,
                                onToggleEq = vm::toggleEqEnabled,
                                onSetDitherSettings = vm::setDitherSettings,
                                onSetTuning432 = vm::setTuning432,
                                onSetTubeAmp = vm::setTubeAmp,
                                onSetR2rDac = vm::setR2rDac,
                                onSelectXmbColorTheme = vm::setXmbColorTheme,
                                onSelectXmbGradientVariant = vm::setXmbGradientVariant,
                                onSelectAppUiShell = vm::setAppUiShell,
                                onSetTierABitPerfectEnabled = vm::setTierABitPerfectEnabled,
                                onSetTierBUsbExclusiveEnabled = vm::setTierBUsbExclusiveEnabled,
                                onUsbPolicy = vm::setUsbPolicy,
                                onReleaseUsb = vm::releaseUsb,
                                onSetDsdOutputMode = vm::setDsdOutputMode,
                                onOpenEq = {
                                    returnToPlayerAfterEq = false
                                    navController.navigate(EqRoute)
                                },
                                onOpenProbe = { navController.navigate(ProbeRoute) },
                                onOpenStreamReceiver = { navController.navigate(StreamReceiverRoute) },
                                onOpenPlayerUiStudio = { navController.navigate(PlayerUiStudioRoute) },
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
                                onBuildBackupJson = vm::buildBackupJson,
                                onApplyBackupJson = vm::applyBackupJson,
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
                        }

                        composable<EqRoute>(
                            enterTransition = { motion.pushEnter(fromRight = true) },
                            exitTransition = { motion.pushExit(toLeft = true) },
                            popEnterTransition = { motion.pushEnter(fromRight = false) },
                            popExitTransition = { motion.pushExit(toLeft = false) },
                        ) {
                            val exitEq: () -> Unit = {
                                val restorePlayer = returnToPlayerAfterEq
                                returnToPlayerAfterEq = false
                                navController.popBackStack()
                                if (restorePlayer) {
                                    isPlayerExpanded = true
                                }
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
                            )
                        }

                        composable<InnerTubeLoginRoute>(
                            enterTransition = { motion.sheetUpEnter() },
                            exitTransition = { motion.sheetDownExit() },
                            popEnterTransition = { motion.sheetUpEnter() },
                            popExitTransition = { motion.sheetDownExit() },
                        ) {
                            InnerTubeLoginScreen(
                                onCompleteSignIn = { cookies, datasync, pageId ->
                                    val ok = vm.musicLogin.completeCookieSignIn(cookies, datasync, pageId)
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
                            StreamReceiverScreen(
                                uiState = uiState,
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
                            )
                        }

                        composable<PlayerUiStudioRoute>(
                            enterTransition = { motion.pushEnter(fromRight = true) },
                            exitTransition = { motion.pushExit(toLeft = true) },
                            popEnterTransition = { motion.pushEnter(fromRight = false) },
                            popExitTransition = { motion.pushExit(toLeft = false) },
                        ) {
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
                            )
                        }

                        composable<LibraryUiStudioRoute>(
                            enterTransition = { motion.pushEnter(fromRight = true) },
                            exitTransition = { motion.pushExit(toLeft = true) },
                            popEnterTransition = { motion.pushEnter(fromRight = false) },
                            popExitTransition = { motion.pushExit(toLeft = false) },
                        ) {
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
                    }

                    // Full-screen Now Playing shared-element overlay with finger-tracked drag-to-dismiss
                    val playerContainerBoundsSpec = remember(motion.enabled, motion.clampedSpeed) {
                        if (!motion.enabled) {
                            androidx.compose.animation.core.snap<androidx.compose.ui.geometry.Rect>()
                        } else {
                            val speed = motion.clampedSpeed
                            androidx.compose.animation.core.spring(
                                dampingRatio = 0.88f,
                                stiffness = (420f * speed * speed).coerceIn(220f, 1800f),
                                visibilityThreshold = androidx.compose.ui.geometry.Rect.VisibilityThreshold,
                            )
                        }
                    }
                    AnimatedVisibility(
                        visible = isPlayerExpanded,
                        enter = if (!motion.enabled) EnterTransition.None else fadeIn(motion.microSpringSpec()),
                        exit = if (!motion.enabled) ExitTransition.None else fadeOut(motion.microSpringSpec()),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val sheetRadiusDp = lerp(0f, 28f, dismissProgress).dp
                        val sheetShape = RoundedCornerShape(sheetRadiusDp)
                        val canSharePlayerBounds = uiState.isMiniplayerVisible && activeTopTab != null
                        val sharedBoundsModifier = if (canSharePlayerBounds) {
                            with(this@SharedTransitionLayout) {
                                Modifier.sharedBounds(
                                    sharedContentState = rememberSharedContentState(key = "player_container"),
                                    animatedVisibilityScope = this@AnimatedVisibility,
                                    enter = fadeIn(motion.microSpringSpec()),
                                    exit = fadeOut(motion.microSpringSpec()),
                                    boundsTransform = { _, _ -> playerContainerBoundsSpec },
                                    clipInOverlayDuringTransition = OverlayClip(sheetShape),
                                )
                            }
                        } else {
                            Modifier
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationY = sheetDragOffsetY.value
                                    val s = lerp(1.0f, 0.91f, dismissProgress)
                                    scaleX = s
                                    scaleY = s
                                }
                                .then(sharedBoundsModifier)
                                .clip(sheetShape)
                                // Absorb any unconsumed taps/scrolls so users can never interact
                                // with Home/Library/Settings behind any expanded player UI.
                                .pointerInput(Unit) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                                                .changes
                                                .forEach { it.consume() }
                                        }
                                    }
                                },
                        ) {
                            val handleSheetDragDelta: (Float) -> Unit = { dy ->
                                coroutineScope.launch {
                                    val candidate = sheetDragOffsetY.value + dy
                                    val next = if (candidate < 0f) {
                                        rubberBandPx(candidate, maxHeightPx * 0.28f, constant = 0.45f)
                                    } else {
                                        candidate
                                    }
                                    sheetDragOffsetY.snapTo(next)
                                }
                            }
                            val handleSheetDragEnd: (Float) -> Unit = { vy ->
                                val projectedY = sheetDragOffsetY.value + projectMomentumPx(vy, decelerationRate = 0.996f)
                                if (vy > 850f || projectedY > maxHeightPx * 0.24f) {
                                    isPlayerExpanded = false
                                } else {
                                    coroutineScope.launch {
                                        sheetDragOffsetY.animateTo(
                                            targetValue = 0f,
                                            animationSpec = motion.momentumSpringSpec(),
                                            initialVelocity = vy,
                                        )
                                    }
                                }
                            }
                            val handleSheetDragCancel: () -> Unit = {
                                coroutineScope.launch {
                                    sheetDragOffsetY.animateTo(0f, motion.smoothSpringSpec())
                                }
                            }
                            when (uiState.settings.playerUiStyle) {
                                PlayerUiStyle.COVERFLOW -> CoverFlowNowPlayingScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = { isPlayerExpanded = false },
                                    onNavigateHome = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateLibrary = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onNavigateEq = {
                                        returnToPlayerAfterEq = true
                                        isPlayerExpanded = false
                                        navController.navigate(EqRoute)
                                    },
                                    onNavigateProbe = {
                                        isPlayerExpanded = false
                                        navController.navigate(ProbeRoute)
                                    },
                                    onNavigateSettings = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                                    },
                                    onTogglePlayPause = { vm.togglePlayPause() },
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    sharedVisibilityScope = this@AnimatedVisibility,
                                    onSheetDragDelta = handleSheetDragDelta,
                                    onSheetDragEnd = handleSheetDragEnd,
                                    onSheetDragCancel = handleSheetDragCancel,
                                )
                                PlayerUiStyle.CASSETTE -> CassetteNowPlayingScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = { isPlayerExpanded = false },
                                    onNavigateHome = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateLibrary = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onNavigateEq = {
                                        returnToPlayerAfterEq = true
                                        isPlayerExpanded = false
                                        navController.navigate(EqRoute)
                                    },
                                    onNavigateProbe = {
                                        isPlayerExpanded = false
                                        navController.navigate(ProbeRoute)
                                    },
                                    onNavigateSettings = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                                    },
                                    onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
                                    onCancelMechanicalPlayback = vm::cancelMechanicalGate,
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    sharedVisibilityScope = this@AnimatedVisibility,
                                    onSheetDragDelta = handleSheetDragDelta,
                                    onSheetDragEnd = handleSheetDragEnd,
                                    onSheetDragCancel = handleSheetDragCancel,
                                    onRecordSimulationPosition = vm::recordCassetteSimulationPosition,
                                    onClearSimulationPosition = vm::clearCassetteSimulationPosition,
                                )
                                PlayerUiStyle.VINYL -> VinylNowPlayingScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = { isPlayerExpanded = false },
                                    onNavigateHome = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateLibrary = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onNavigateEq = {
                                        returnToPlayerAfterEq = true
                                        isPlayerExpanded = false
                                        navController.navigate(EqRoute)
                                    },
                                    onNavigateProbe = {
                                        isPlayerExpanded = false
                                        navController.navigate(ProbeRoute)
                                    },
                                    onNavigateSettings = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                                    },
                                    onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
                                    onCancelMechanicalPlayback = vm::cancelMechanicalGate,
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    sharedVisibilityScope = this@AnimatedVisibility,
                                    onSheetDragDelta = handleSheetDragDelta,
                                    onSheetDragEnd = handleSheetDragEnd,
                                    onSheetDragCancel = handleSheetDragCancel,
                                )
                                PlayerUiStyle.APPLE_MUSIC -> AppleMusicNowPlayingScreen(
                                    uiState = uiState,
                                    onBack = { isPlayerExpanded = false },
                                    onTogglePlay = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onPrevious = { vm.skipPrevious() },
                                    onNext = { vm.skipNext() },
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLike = { vm.toggleLikeTrack(uiState.activeTrack) },
                                    onOpenLyrics = vm::toggleLyrics,
                                    onOpenQueue = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleQueueAutoContinue = vm::setQueueAutoContinueEnabled,
                                    onSheetDragDelta = handleSheetDragDelta,
                                    onSheetDragEnd = handleSheetDragEnd,
                                    onSheetDragCancel = handleSheetDragCancel,
                                )
                                PlayerUiStyle.CD_PLAYER -> CdPlayerNowPlayingScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = { isPlayerExpanded = false },
                                    onNavigateHome = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateLibrary = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onNavigateEq = {
                                        returnToPlayerAfterEq = true
                                        isPlayerExpanded = false
                                        navController.navigate(EqRoute)
                                    },
                                    onNavigateProbe = {
                                        isPlayerExpanded = false
                                        navController.navigate(ProbeRoute)
                                    },
                                    onNavigateSettings = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                                    },
                                    onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
                                    onCancelMechanicalPlayback = vm::cancelMechanicalGate,
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    sharedVisibilityScope = this@AnimatedVisibility,
                                    onSheetDragDelta = handleSheetDragDelta,
                                    onSheetDragEnd = handleSheetDragEnd,
                                    onSheetDragCancel = handleSheetDragCancel,
                                )
                                PlayerUiStyle.CD_TRAY -> CdTrayNowPlayingScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = { isPlayerExpanded = false },
                                    onNavigateHome = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateLibrary = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onNavigateEq = {
                                        returnToPlayerAfterEq = true
                                        isPlayerExpanded = false
                                        navController.navigate(EqRoute)
                                    },
                                    onNavigateProbe = {
                                        isPlayerExpanded = false
                                        navController.navigate(ProbeRoute)
                                    },
                                    onNavigateSettings = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                                    },
                                    onTogglePlayPause = { vm.togglePlayPause(bypassMechanicalGate = true) },
                                    onCommitMechanicalPlayback = vm::commitMechanicalPlayback,
                                    onCancelMechanicalPlayback = vm::cancelMechanicalGate,
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    sharedVisibilityScope = this@AnimatedVisibility,
                                    onSheetDragDelta = handleSheetDragDelta,
                                    onSheetDragEnd = handleSheetDragEnd,
                                    onSheetDragCancel = handleSheetDragCancel,
                                )
                                PlayerUiStyle.DAZU_OSU -> app.dazzit.player.ui.screens.DazuOsuVisualizerScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = { isPlayerExpanded = false },
                                    onNavigateHome = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateLibrary = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onNavigateEq = {
                                        returnToPlayerAfterEq = true
                                        isPlayerExpanded = false
                                        navController.navigate(EqRoute)
                                    },
                                    onNavigateProbe = {
                                        isPlayerExpanded = false
                                        navController.navigate(ProbeRoute)
                                    },
                                    onNavigateSettings = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                                    },
                                    onTogglePlayPause = { vm.togglePlayPause() },
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = { vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics) },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    onToggleInteractiveMode = { enabled ->
                                        vm.setDazuVisualizerConfig(uiState.settings.dazuVisualizerConfig.copy(interactiveMode = enabled))
                                    },
                                    onUpdateConfig = { nextCfg -> vm.setDazuVisualizerConfig(nextCfg) },
                                    sharedVisibilityScope = this@AnimatedVisibility,
                                    // Disable swipe/drag-down minimize gestures inside dazu! so slider drags never close the player
                                    onSheetDragDelta = null,
                                    onSheetDragEnd = null,
                                    onSheetDragCancel = null,
                                )
                                PlayerUiStyle.DAZHU_GD -> app.dazzit.player.ui.screens.DazhuGdVisualizerScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = { isPlayerExpanded = false },
                                    onNavigateHome = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateLibrary = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onNavigateEq = {
                                        returnToPlayerAfterEq = true
                                        isPlayerExpanded = false
                                        navController.navigate(EqRoute)
                                    },
                                    onNavigateProbe = {
                                        isPlayerExpanded = false
                                        navController.navigate(ProbeRoute)
                                    },
                                    onNavigateSettings = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                                    },
                                    onTogglePlayPause = { vm.togglePlayPause() },
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = { vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics) },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    onToggleInteractiveMode = { enabled ->
                                        vm.setDazhuVisualizerConfig(uiState.settings.dazhuVisualizerConfig.copy(interactiveMode = enabled))
                                    },
                                    sharedVisibilityScope = this@AnimatedVisibility,
                                    onSheetDragDelta = handleSheetDragDelta,
                                    onSheetDragEnd = handleSheetDragEnd,
                                    onSheetDragCancel = handleSheetDragCancel,
                                )
                                PlayerUiStyle.DEFAULT -> XmbNowPlayingScreen(
                                    uiState = uiState,
                                    onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                    onMinimize = { isPlayerExpanded = false },
                                    onNavigateHome = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.HOME)
                                    },
                                    onNavigateLibrary = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.LIBRARY)
                                    },
                                    onNavigateEq = {
                                        returnToPlayerAfterEq = true
                                        isPlayerExpanded = false
                                        navController.navigate(EqRoute)
                                    },
                                    onNavigateProbe = {
                                        isPlayerExpanded = false
                                        navController.navigate(ProbeRoute)
                                    },
                                    onNavigateSettings = {
                                        isPlayerExpanded = false
                                        navigateTopLevel(PrimaryNavTab.SETTINGS)
                                    },
                                    onTogglePlayPause = { vm.togglePlayPause() },
                                    onSkipNext = { vm.skipNext() },
                                    onSkipPrevious = { vm.skipPrevious() },
                                    onStopAndReset = vm::stopAndReset,
                                    onRestartTrack = vm::restartTrack,
                                    onCyclePlaybackMode = vm::cyclePlaybackMode,
                                    onSeekTo = vm::seekTo,
                                    onVolumeChange = vm::setVolume,
                                    onToggleLyrics = vm::toggleLyrics,
                                    onDockIndexChange = vm::setXmbDockIndex,
                                    onPivotSmartDj = vm::pivotSmartDj,
                                    onSelectTrack = { vm.selectTrackAndPlay(it) },
                                    onSetSmartDjVoice = vm::setSmartDjVoice,
                                    onSetSmartTransitions = vm::setSmartTransitions,
                                    onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                                    onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                                    onToggleAutoRomanize = {
                                        vm.setAutoRomanizeLyrics(!uiState.settings.autoRomanizeLyrics)
                                    },
                                    onAdjustLyricsOffsetMs = vm::setLyricsOffsetMs,
                                    onViewLocalMetadata = handleViewLocalMetadata,
                                    onPlayFromUpNext = vm::playFromUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onMoveUpNext = vm::moveUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleLikeTrack = vm::toggleLikeTrack,
                                    onAddTrackToPlaylist = vm::addTrackToPlaylist,
                                    onCreatePlaylist = vm::createPlaylist,
                                    sharedVisibilityScope = this@AnimatedVisibility,
                                    onSheetDragDelta = handleSheetDragDelta,
                                    onSheetDragEnd = handleSheetDragEnd,
                                    onSheetDragCancel = handleSheetDragCancel,
                                )
                            }
                        }
                    }
                    }

                    // Global top floating pill notification styled identically to Update Pill Preview
                    AnimatedVisibility(
                        visible = uiState.transientStatus != null,
                        enter = if (!motion.enabled) {
                            EnterTransition.None
                        } else {
                            slideInVertically(motion.smoothSpringSpec()) { -it } +
                                scaleIn(initialScale = 0.88f, animationSpec = motion.microSpringSpec()) +
                                fadeIn(motion.microSpringSpec())
                        },
                        exit = if (!motion.enabled) {
                            ExitTransition.None
                        } else {
                            slideOutVertically(motion.smoothSpringSpec()) { -it } +
                                scaleOut(targetScale = 0.90f, animationSpec = motion.microSpringSpec()) +
                                fadeOut(motion.microSpringSpec())
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 12.dp, start = 20.dp, end = 20.dp),
                    ) {
                        Surface(
                            modifier = Modifier
                                .widthIn(max = 360.dp)
                                .animateContentSize(motion.microSpringSpec())
                                .clip(RoundedCornerShape(999.dp))
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.72f),
                                    shape = RoundedCornerShape(999.dp),
                                )
                                .clickable { vm.clearTransientStatus() }
                                .testTag("top_notification_pill"),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                            shadowElevation = 6.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(MaterialTheme.colorScheme.primary)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.NotificationsActive,
                                        contentDescription = "Notification",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = uiState.transientStatus.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(end = 6.dp),
                                )
                            }
                        }
                    }
                    PaintDropletFlightOverlay(
                        state = paintDropletState,
                        modifier = with(this@SharedTransitionLayout) {
                            Modifier
                                .fillMaxSize()
                                .renderInSharedTransitionScopeOverlay(
                                    zIndexInOverlay = 14f,
                                    renderInOverlay = {
                                        paintDropletState.isDropletRevealRunning() &&
                                            paintDropletState.progress < 0.62f
                                    },
                                )
                        },
                    )
                    val requests = vm.roster.requests.collectAsState()
                    requests.value.firstOrNull()?.let { guest ->
                        HigSimpleAlertDialog(
                            title = "Join Widdit?",
                            message = guest.name,
                            confirmLabel = "Allow",
                            dismissLabel = "Decline",
                            onConfirm = { vm.roster.decide(guest.id, true) },
                            onDismissRequest = { vm.roster.decide(guest.id, false) },
                        )
                    }
                    if (showOutputHubSheet) {
                        OutputCastWidditSheet(
                    offlineActive = uiState.offlineRoom != null,
                    streamBusy = uiState.offlineRoom == null && (uiState.dacItStatus != null ||
                        uiState.sendingTrack != null || uiState.receiverSnapshot.listening || uiState.reconnectStatus != null),
                    stopStream = vm::leaveStreamForWiddit,
                    offlineContent = { app.dazzit.player.ui.components.OfflinePanel(uiState, vm) },
                            outputStatus = uiState.outputStatus,
                            currentTrack = uiState.activeTrack,
                            widditState = widditState,
                            onDismiss = { showOutputHubSheet = false },
                            onSelectTransport = vm.widditController::selectTransport,
                            onSetCustomServerUrl = vm.widditController::setCustomServerUrl,
                            onStartWidditHost = vm.widditController::startHostRoom,
                            onJoinWidditRoom = vm.widditController::joinRoom,
                            onCancelPendingJoin = vm.widditController::cancelPendingJoin,
                            onApproveJoinRequest = vm.widditController::approveJoinRequest,
                            onDeclineJoinRequest = vm.widditController::declineJoinRequest,
                            onToggleGuestControl = vm.widditController::setAllowGuestControl,
                            onAddCurrentTrackToWidditQueue = {
                                uiState.activeTrack?.let { vm.widditController.addTrackToSharedQueue(it) }
                            },
                            onPlayWidditQueueItem = vm.widditController::playFromSharedQueue,
                            onRemoveWidditQueueItem = vm.widditController::removeFromSharedQueue,
                            onLeaveOrEndWiddit = vm.widditController::leaveOrEndRoom,
                            onBeforeWidditSignOut = vm.widditController::cleanupBeforeSignOut,
                            onSelectedOutputDevice = { endpoint ->
                                vm.setTransientStatus("Output: ${endpoint.name}")
                                vm.scanOutputs()
                            },
                            widditDisplayName = uiState.settings.widditDisplayName,
                            onSaveWidditDisplayName = vm::setWidditDisplayName,
                        )
                    }
                    if (splashOverlayActive) {
                        LaunchWave(
                            enabled = uiState.settings.animationsEnabled,
                            waveState = waveState,
                            isAppReady = uiState.isStartupReady,
                            onRevealContent = { splashContentRevealed = true },
                            onFinished = {
                                splashContentRevealed = true
                                splashOverlayActive = false
                            },
                        )
                    }
                }
                }
                }
                }
                }
            }
        }
    }
}

private fun applyPreferredRefreshRate(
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
    val bestMode = candidates
        .filter { it.refreshRate <= desiredHz + 1.5f }
        .maxByOrNull { it.refreshRate }
        ?: candidates.minByOrNull { kotlin.math.abs(it.refreshRate - desiredHz) }
    if (bestMode != null && params.preferredDisplayModeId != bestMode.modeId) {
        params.preferredDisplayModeId = bestMode.modeId
        window.attributes = params
    }
}

