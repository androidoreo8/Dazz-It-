package app.dazzit.player

import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.hig.cardVeil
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.dazzit.player.ui.hig.LocalPopupHost
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higBlurSource
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.dazzit.player.ui.theme.projectMomentumPx
import app.dazzit.player.ui.theme.rubberBandPx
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
import app.dazzit.player.dap.DapWindow
import app.dazzit.player.dap.DapRadialQuickMenuBus
import app.dazzit.player.dap.dapPrefs
import app.dazzit.player.dap.enableF20
import app.dazzit.player.dap.F20
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import app.dazzit.player.dap.Action as DapAction
import app.dazzit.player.dap.dapPlayback
import app.dazzit.player.dap.DapApps
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import kotlinx.coroutines.flow.first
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
object EarmaginationRoute

@Serializable
object ProbeRoute

@Serializable
object DazzWazzItRoute
private var openRankingOnNextRecap = false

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

    internal val dapControls by lazy { DapControls(this) }
    internal val dapKeys = mutableStateOf(false)
    internal val dapWindows = mutableMapOf<android.view.View, DapWindow>()
    internal var mainDapWindow: DapWindow? = null
    private val showDapApps = androidx.compose.runtime.mutableStateOf(false)

    internal fun openDapApps() {
        DapRadialQuickMenuBus.dismiss()
        showDapApps.value = true
    }

    /** While a speaker is playing, the volume keys belong to it. */
    private fun speakerVolumeKey(event: android.view.KeyEvent): Boolean {
        val step = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> 4
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> -4
            else -> return false
        }
        if (!player.cast.active) return false
        if (player.cast.state.value.volume == null) return false
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            player.cast.adjustVolume(step) { level ->
                app.dazzit.player.ui.components.CustomVolumeHudBus.show(level / 100f)
            }
        }
        return true
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        AppPowerPolicy.interact()
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_SCROLL) AppPowerPolicy.interact()
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        AppPowerPolicy.interact()
        val surface = mainDapWindow
        // Without DAP keys the volume keys work even before the first page is ready.
        val handled = if (surface != null && hasWindowFocus()) routeDap(surface, event) else volumeKey(event)
        return handled || super.dispatchKeyEvent(event)
    }

    /** Reverse steps back. On a top page it goes to the tab bar, then leaves unless this is Home. */
    private fun dapBack(surface: DapWindow) {
        if (dapControls.enabled() && !onBackPressedDispatcher.hasEnabledCallbacks()) {
            if (surface.toLast()) return
            val home = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            if (home == packageName) return
        }
        onBackPressedDispatcher.onBackPressed()
    }

    internal fun routeDap(surface: DapWindow, event: android.view.KeyEvent): Boolean {
        if (dapControls.dispatch(event, surface.menu, { key ->
                dapKeys.value = true
                // The first press only shows where focus is.
                if (surface.enter()) surface.forward(key) else true
            }) { action ->
                when (action) {
                    DapAction.BACK, DapAction.SELECT, DapAction.EARLIER, DapAction.LATER -> {
                        dapKeys.value = true
                        surface.navigate(action) { dapBack(surface) }
                        surface.view.invalidate()
                    }
                    DapAction.RADIAL_MENU -> {
                        dapKeys.value = true
                        if (surface.target?.invoke(action) != true) {
                            DapRadialQuickMenuBus.toggle()
                        }
                    }
                    DapAction.APPS -> {
                        dapKeys.value = true
                        openDapApps()
                    }
                    DapAction.SWITCH_MODE -> {
                        dapKeys.value = dapControls.isNavMode()
                        DapRadialQuickMenuBus.dismiss()
                        if (dapKeys.value) surface.enter()
                        surface.view.invalidate()
                    }
                    else -> player.dapPlayback(action)
                }
            }) return true
        // The volume HUD is drawn in the main window, so dialogs keep the system one.
        if (surface !== mainDapWindow) return dapControls.enabled() && speakerVolumeKey(event)
        return volumeKey(event)
    }

    private fun volumeKey(event: android.view.KeyEvent): Boolean {
        if (speakerVolumeKey(event)) return true
        if (
            (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP ||
                event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) &&
            app.dazzit.player.core.AudioUiEnhancementPrefs.ensureLoaded(this).customVolumeHudEnabled
        ) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                val am = getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                val dir = if (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) {
                    android.media.AudioManager.ADJUST_RAISE
                } else {
                    android.media.AudioManager.ADJUST_LOWER
                }
                am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, dir, 0)
                val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                val cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).coerceIn(0, max)
                val direction = if (event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) 1 else -1
                app.dazzit.player.ui.components.CustomVolumeHudBus.show(cur.toFloat() / max.toFloat(), direction)
            }
            return true
        }
        return false
    }

    private fun handleHome(intent: Intent) {
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        // An enabled Home alias is an opt-in, including upgrades from a previous build.
        val alias = android.content.ComponentName(this, "app.dazzit.player.DapHome")
        if (!dapControls.enabled() && !dapPrefs().contains(F20) && (packageManager.getComponentEnabledSetting(alias) ==
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                app.dazzit.player.dap.DapLauncherManager.isEnabled(this))) enableF20()
        dapKeys.value = dapControls.enabled()
        openDapApps()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) dapControls.clear()
    }

    private val player by lazy { PlaybackOwner.player(application) }

    private var leavingForLock = false
    private var screenOffRegistered = false

    /** Puts the lockscreen player up when the screen is locked while Dazz It! is in front. */
    private val screenOffReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            val off = intent.action == Intent.ACTION_SCREEN_OFF
            AppPowerPolicy.update { it.copy(screenInteractive = !off) }
            if (!off) {
                leavingForLock = false
                return
            }
            if (AppPowerPolicy.state.value.lockscreenVisible || isFinishing || isDestroyed) return
            val state = player.uiState.value
            if (!state.settings.lockscreenPlayer || !state.isPlaying) return
            val inFront = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) ||
                leavingForLock
            leavingForLock = false
            if (!inFront) return
            runCatching {
                startActivity(
                    Intent(context, app.dazzit.player.ui.LockscreenPlayerActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
    }

    override fun onDestroy() {
        if (screenOffRegistered) runCatching { unregisterReceiver(screenOffReceiver) }
        screenOffRegistered = false
        PlaybackOwner.detach(isChangingConfigurations)
        super.onDestroy()
    }

    private var freezeMonitor: java.util.concurrent.ScheduledFuture<*>? = null
    override fun onStart() {
        super.onStart()
        leavingForLock = false
        AppPowerPolicy.refreshScreen(this)
        AppPowerPolicy.interact()
        freezeMonitor = app.dazzit.player.hardware.PlaybackDiagnosticsLog.watchForeground()
        player.setAppVisible(true)
    }

    override fun onResume() {
        super.onResume()
        AppPowerPolicy.refreshScreen(this)
    }

    override fun onPause() {
        player.flushListeningProgress()
        super.onPause()
    }

    override fun onStop() {
        freezeMonitor?.cancel(false)
        leavingForLock = !isChangingConfigurations &&
            getSystemService(android.os.PowerManager::class.java)?.isInteractive == false
        if (isChangingConfigurations) AppPowerPolicy.update { it.copy(appVisible = false) }
        else player.setAppVisible(false)
        super.onStop()
    }

    private val widgetDestination = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleHome(intent)
        setIntent(intent)
        widgetDestination.value = intent.getStringExtra(app.dazzit.player.widget.EXTRA_WIDGET_OPEN)
        player.muzoConnect.handle(intent.data)
        player.handleDiscordOAuthRedirect(intent.data)
        app.dazzit.player.ui.components.PlayerShortcuts.handle(intent)
        if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) player.setAppVisible(true)
    }

    @OptIn(ExperimentalSharedTransitionApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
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
        AppPowerPolicy.initialize(this)
        PlaybackOwner.attach()
        runCatching {
            androidx.core.content.ContextCompat.registerReceiver(
                this, screenOffReceiver, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) },
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            screenOffRegistered = true
        }
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            widgetDestination.value = intent?.getStringExtra(app.dazzit.player.widget.EXTRA_WIDGET_OPEN)
        }
        enableEdgeToEdge()
        intent?.data?.let { data ->
            player.muzoConnect.handle(data)
            player.handleDiscordOAuthRedirect(data)
        }
        if (savedInstanceState == null) app.dazzit.player.ui.components.PlayerShortcuts.handle(intent)
        if (savedInstanceState == null) intent?.let(::handleHome)
        val firstState = player.uiState.value
        setContent {
            app.dazzit.player.dap.BindDapWindow()
            val vm = player
            // The position moves many times a second. Only the open player and the mini player follow it.
            val originalState by vm.screenState.collectAsStateWithLifecycle(firstState)
            val songPosition = vm.songPosition.collectAsStateWithLifecycle(firstState.positionMs)
            val performance = app.dazzit.player.ui.screens.PlayerControls.performance(this@MainActivity)
            val uiState = remember(originalState, performance.value) { originalState.withPerformance(performance.value) }
            val navController = rememberNavController()
            val coroutineScope = rememberCoroutineScope()
            var isPlayerExpanded by rememberSaveable { mutableStateOf(false) }
            var showDapQueue by remember { mutableStateOf(false) }
            var showOutputHubSheet by remember { mutableStateOf(false) }
            var showPreDazzSheet by remember { mutableStateOf(false) }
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
                    restoreState = true
                    popUpTo(startId) {
                        inclusive = false
                        saveState = true
                    }
                }
            }

            val selectTab: (PrimaryNavTab) -> Unit = { tab ->
                val before = navController.currentBackStackEntry
                navigateTopLevel(tab)
                if (before !== navController.currentBackStackEntry) {
                    vm.playInterfaceSound(app.dazzit.player.sound.InterfaceSound.SELECT)
                }
            }

            val handleViewLocalMetadata: (LibraryCategory, String) -> Unit = { category, query ->
                pendingLibraryJump = category to query
                isPlayerExpanded = false
                navigateTopLevel(PrimaryNavTab.LIBRARY)
            }

            // The start page the person chose. Skipped when a widget asked for something else.
            var startPlaceOpened by rememberSaveable { mutableStateOf(savedInstanceState != null) }
            LaunchedEffect(uiState.isStartupReady) {
                if (!uiState.isStartupReady || startPlaceOpened) return@LaunchedEffect
                startPlaceOpened = true
                val place = uiState.settings.startPlace
                if (uiState.settings.startupPageMode == app.dazzit.player.data.StartupPageMode.LIBRARY_PLACE &&
                    place != null && widgetDestination.value == null
                ) {
                    LibraryCategory.entries.firstOrNull { it.name == place.category }?.let {
                        app.dazzit.player.ui.screens.LibraryOpenRequest.place.value =
                            app.dazzit.player.ui.screens.LibraryPlace(it, place.itemId)
                    }
                }
            }

            // A widget button that names a place in the app.
            LaunchedEffect(widgetDestination.value) {
                val destination = widgetDestination.value ?: return@LaunchedEffect
                navController.currentBackStackEntryFlow.first()
                when {
                    destination == "recap" -> {
                        isPlayerExpanded = false
                        navController.navigate(DazzWazzItRoute) { launchSingleTop = true }
                    }
                    destination == "search" -> {
                        isPlayerExpanded = false
                        navController.navigate(ExploreSearchRoute()) { launchSingleTop = true }
                    }
                    destination.startsWith("find:") ->
                        handleViewLocalMetadata(LibraryCategory.SONGS, destination.removePrefix("find:"))
                    destination.startsWith("library:") -> {
                        val parts = destination.split(":", limit = 3)
                        val category = LibraryCategory.entries.firstOrNull { it.name == parts[1] }
                        val item = parts.getOrNull(2)
                        if (category != null && item == null) {
                            handleViewLocalMetadata(category, "")
                        } else if (category != null) {
                            app.dazzit.player.ui.screens.LibraryOpenRequest.place.value =
                                app.dazzit.player.ui.screens.LibraryPlace(category, item)
                            isPlayerExpanded = false
                            navigateTopLevel(PrimaryNavTab.LIBRARY)
                        }
                    }
                }
                widgetDestination.value = null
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
                    append("Dazz It! — 2026 Dazz Wazzit!")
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
                    putExtra(Intent.EXTRA_SUBJECT, "Dazz It! — Dazz Wazzit!")
                    putExtra(Intent.EXTRA_TEXT, summary)
                }
                startActivity(Intent.createChooser(shareIntent, "Share Dazz Wazzit!"))
            }

            LaunchedEffect(uiState.transientStatus, uiState.settings.hudFadeSeconds) {
                if (uiState.transientStatus != null && uiState.settings.hudFadeSeconds > 0) {
                    delay(uiState.settings.hudFadeSeconds * 1000L)
                    vm.clearTransientStatus()
                }
            }

            LaunchedEffect(uiState.settings.hideStatusBar, uiState.settings.darkTheme) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !uiState.settings.darkTheme
                controller.isAppearanceLightNavigationBars = !uiState.settings.darkTheme
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    window.isStatusBarContrastEnforced = false
                }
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
                app.dazzit.player.ui.components.ProvidePlayerSurroundings(uiState, vm) {
                app.dazzit.player.ui.screens.TrackRecoverySheets(vm)
                if (showDapApps.value) DapApps { showDapApps.value = false }
                if (uiState.nativePrompt) {
                    HigSimpleAlertDialog(
                        title = "Exclusive USB",
                        message = "Lower your DAC volume first. Native DSD bypasses app volume and EQ. Allow for this connection?",
                        confirmLabel = "Dazzit!",
                        dismissLabel = "Noddit",
                        onConfirm = { vm.confirmNative(true) },
                        onDismissRequest = { vm.confirmNative(false) },
                    )
                }
                val shellContext = LocalContext.current
                var showFirstLaunchShellPicker by remember {
                    mutableStateOf(!app.dazzit.player.ui.components.ObbyShellPrefs.hasPickedOnFirstLaunch(shellContext))
                }
                var showFirstLaunchTutorial by remember {
                    mutableStateOf(!app.dazzit.player.ui.components.GesturesTutorialPrefs.hasShown(shellContext))
                }
                app.dazzit.player.ui.components.TagEditorHost(vm.tagEditor, online = !uiState.localOnly)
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
                if (!showFirstLaunchShellPicker && showFirstLaunchTutorial && !splashOverlayActive) {
                    app.dazzit.player.ui.components.FirstLaunchGesturesTutorialDialog(
                        onDismiss = {
                            app.dazzit.player.ui.components.GesturesTutorialPrefs.markShown(shellContext)
                            showFirstLaunchTutorial = false
                        },
                    )
                }
                var launchPendingUpdate by remember { mutableStateOf<app.dazzit.player.core.CheckedUpdateResult?>(null) }
                var launchCheckRanForSlug by remember { mutableStateOf<String?>(null) }
                // Runs on app startup exactly like tapping "Check for Updates" in Settings.
                LaunchedEffect(uiState.settings.githubUpdaterRepoSlug, uiState.isStartupReady, uiState.localOnly) {
                    if (!uiState.isStartupReady || uiState.localOnly) return@LaunchedEffect
                    val slug = uiState.settings.githubUpdaterRepoSlug.ifBlank { "androidoreo8/Dazz-It-" }
                    if (launchCheckRanForSlug == slug) return@LaunchedEffect
                    launchCheckRanForSlug = slug
                    val channel = app.dazzit.player.core.GitHubReleaseUpdater.loadChannel(shellContext)
                    val res = app.dazzit.player.core.GitHubReleaseUpdater.checkLatestRelease(
                        repoSlug = slug,
                        currentVersion = BuildConfig.VERSION_NAME,
                        neverRemindVersion = uiState.settings.updaterNeverRemindVersion,
                        snoozedUntilMs = uiState.settings.updaterSnoozedUntilMs,
                        channel = channel,
                    )
                    res.onSuccess { checked ->
                        android.util.Log.i(
                            "DazzItUpdater",
                            "Startup check: cur=${BuildConfig.VERSION_NAME} latest=${checked.latestVersion} avail=${checked.updateAvailable} ch=${channel.id}",
                        )
                        if (checked.updateAvailable && !checked.suppressedByPreference) {
                            launchPendingUpdate = checked
                        }
                    }.onFailure { err ->
                        android.util.Log.w("DazzItUpdater", "Startup update check failed: ${err.message}")
                    }
                }
                val updateScope = rememberCoroutineScope()
                launchPendingUpdate?.let { rel ->
                    var dlProgress by remember(rel.latestVersion) { mutableStateOf<Int?>(null) }
                    var dlStatus by remember(rel.latestVersion) { mutableStateOf<String?>(null) }
                    app.dazzit.player.ui.components.GitHubUpdateChangelogDialog(
                        result = rel,
                        downloadProgress = dlProgress,
                        downloadStatus = dlStatus,
                        onUpdate = {
                            val url = rel.releasePageUrl
                            if (url.endsWith(".apk", ignoreCase = true)) {
                                if (!app.dazzit.player.core.InAppApkInstaller.canInstallPackages(shellContext)) {
                                    dlStatus = "Allow \"Install unknown apps\" then tap Update again"
                                    app.dazzit.player.core.InAppApkInstaller.openInstallPermissionSettings(shellContext)
                                } else {
                                    dlProgress = 0
                                    dlStatus = "Starting download…"
                                    updateScope.launch {
                                        val dl = app.dazzit.player.core.InAppApkInstaller.downloadApk(
                                            context = shellContext,
                                            apkUrl = url,
                                            versionTag = rel.latestVersion,
                                            sha256 = rel.apkSha256,
                                            onProgress = { pct ->
                                                dlProgress = pct
                                                dlStatus = "$pct% downloaded"
                                            },
                                        )
                                        dl.onSuccess { apkFile ->
                                            if (app.dazzit.player.core.InAppApkInstaller.launchInstaller(shellContext, apkFile)) {
                                                launchPendingUpdate = null
                                            } else {
                                                dlProgress = null
                                                dlStatus = "Installer unavailable. Download the APK from GitHub."
                                            }
                                        }.onFailure { err ->
                                            dlProgress = null
                                            dlStatus = err.message ?: "Update download failed"
                                        }
                                    }
                                }
                            } else if (url.isNotBlank()) {
                                launchPendingUpdate = null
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
                            if (dlProgress == null) vm.snoozeUpdateLater()
                        },
                        onNeverRemind = {
                            launchPendingUpdate = null
                            vm.neverRemindUpdateVersion(rel.latestVersion)
                        },
                    )
                }
                AttachFrameMetricsTelemetry(
                    uiState.isStartupReady && uiState.settings.performanceTelemetryEnabled && !uiState.settings.deepPerformanceMode,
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
                    if (!isPlayerExpanded) {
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
                        dest?.hasRoute<DazzWazzItRoute>() == true -> "Screen: Dazz Wazzit!"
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

                val widditState by vm.widditController.state.collectAsStateWithLifecycle()
                

                ProvideDazzitAdaptive {
                AppUiShellHost(activeShell = uiState.settings.appUiShell) {
                app.dazzit.player.ui.components.ShortcutPlaylistSheetHost(uiState, vm)
                SharedTransitionLayout {
                // Stop at the end instead of jumping to the top on a fast spin.
                // Turning back from the first control still reaches the tab bar.
                val wheelEdge = if (dapKeys.value) Modifier.focusProperties {
                    onExit = {
                        if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Next) cancelFocusChange()
                    }
                }.focusGroup() else Modifier
                BoxWithConstraints(modifier = Modifier.fillMaxSize().then(wheelEdge)) {
                    val maxHeightPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
                    val splashContentAlpha by animateFloatAsState(
                        targetValue = if (splashContentRevealed) 1f else 0f,
                        animationSpec = motion.tweenSpec(360),
                        label = "splashRevealAlpha",
                    )

                    val playerSettled = remember { mutableStateOf(false) }
                    val power = AppPowerPolicy.state.collectAsState()
                    val playerCovers = remember {
                        { !power.value.appVisible || !power.value.screenInteractive || (isPlayerExpanded && playerSettled.value) }
                    }
                    // Pause root XMB wallpaper whenever an opaque detail/sub route or modal covers the window
                    // while keeping `playerCovers` scoped strictly to the foreground player & app visibility.
                    val wallpaperObscured = !splashOverlayActive && (
                        (dest != null && activeTopTab == null) ||
                            isNowPlayingRoute ||
                            showOutputHubSheet ||
                            showPreDazzSheet ||
                            showDapQueue ||
                            showDapApps.value ||
                            uiState.nativePrompt ||
                            launchPendingUpdate != null ||
                            showFirstLaunchShellPicker ||
                            showFirstLaunchTutorial
                        )
                    val wallpaperObscuredState = androidx.compose.runtime.rememberUpdatedState(wallpaperObscured)
                    val wallpaperCovers = remember {
                        { playerCovers() || wallpaperObscuredState.value }
                    }
                    val railSource = app.dazzit.player.ui.components.LocalRailBackdrop.current
                    val wallpaper = Modifier.fillMaxSize().then(
                        if (railSource != null) Modifier.higBlurSource(railSource) else Modifier
                    )
                    if (uiState.settings.appUiShell == app.dazzit.player.ui.components.AppUiShell.XROSS_MEDIA_BAR) {
                        XmbPspGoWallpaper(
                            pageIndex = xmbPageIndex,
                            darkTheme = uiState.settings.darkTheme,
                            isPlaying = uiState.isPlaying,
                            covered = wallpaperCovers,
                            waveState = waveState,
                            xmbColorTheme = uiState.settings.xmbColorTheme,
                            xmbGradientVariant = uiState.settings.xmbGradientVariant,
                            modifier = wallpaper,
                        )
                    } else if (railSource != null) {
                        Box(wallpaper.background(MaterialTheme.colorScheme.background))
                    }

                    val clusterLaunch = remember { app.dazzit.player.ui.components.ClusterLaunch() }
                    val paintDropletState = remember { PaintDropletTransitionState() }
                    paintDropletState.style = uiState.settings.miniplayerTransitionStyle
                    paintDropletState.playerUiStyle = uiState.settings.playerUiStyle
                    val activityContext = LocalContext.current
                    val themePrimary = MaterialTheme.colorScheme.primary
                    val themeSecondary = MaterialTheme.colorScheme.secondary
                    val themeTertiary = MaterialTheme.colorScheme.tertiary
                    val activeArtUri = uiState.activeTrack?.uri
                    val useDroplet = motion.enabled && !uiState.settings.deepPerformanceMode &&
                        uiState.settings.miniplayerTransitionStyle == MiniplayerTransitionStyle.PAINT_DROPLET
                    LaunchedEffect(useDroplet, activeArtUri, themePrimary, themeSecondary, themeTertiary) {
                        if (!useDroplet) return@LaunchedEffect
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
                        useDroplet,
                        uiState.settings.miniplayerTransitionStyle,
                        uiState.settings.playerUiStyle,
                        motion.enabled,
                        motion.clampedSpeed,
                    ) {
                        val expandingNow = isPlayerExpanded && !wasPlayerExpandedForDroplet
                        wasPlayerExpandedForDroplet = isPlayerExpanded
                        if (!isPlayerExpanded) clusterLaunch.clear()
                        val shouldRunDroplet = expandingNow && clusterLaunch.flight == null && useDroplet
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
                        } else {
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
                            onEditTags = vm.tagEditor::open,
                            onOpenDacIt = {
                                isPlayerExpanded = false
                                navController.navigate(StreamReceiverRoute) { launchSingleTop = true }
                            },
                            onOpenPreDazz = { showPreDazzSheet = true },
                        )
                    }

                    CompositionLocalProvider(
                        app.dazzit.player.ui.components.LocalClusterLaunch provides remember(clusterLaunch) { clusterLaunch::record },
                        app.dazzit.player.ui.components.LocalDockCollapse provides app.dazzit.player.ui.components.rememberScrollChromeCollapseState(),
                        LocalPopupHost provides androidx.compose.ui.platform.LocalView.current,
                        app.dazzit.player.ui.components.LocalPlayerCovers provides playerCovers,
                        app.dazzit.player.ui.components.LocalSongPosition provides songPosition,
                        LocalPlayerExtraActions provides playerExtraActions,
                        app.dazzit.player.ui.components.LocalNavPill provides app.dazzit.player.ui.components.rememberSharedNavPill(activeTopTab),
                        LocalSharedPlayerTransition provides SharedPlayerTransitionContext(
                            sharedTransitionScope = this@SharedTransitionLayout,
                            isExpanded = isPlayerExpanded,
                            activeSourceTab = activeTopTab,
                            playerUiStyle = uiState.settings.playerUiStyle,
                            morphProgressProvider = { playerArtworkMorphProgress },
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
                    val deckFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                    val wheel = dapKeys.value
                    app.dazzit.player.dap.DapPlace(backStackEntry?.id to isPlayerExpanded, restore = !isPlayerExpanded)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            // Nothing behind an open player may take focus.
                            .then(if (wheel) Modifier.focusProperties {
                                onEnter = { if (isPlayerExpanded) cancelFocusChange() }
                            }.focusGroup() else Modifier)
                            // Only the foreground player moves. Never scale the destination.
                            // A fully open player hides everything here, so the screen behind it costs nothing.
                            .graphicsLayer { alpha = if (playerCovers()) 0f else splashContentAlpha },
                    ) {
                    app.dazzit.player.ui.components.PixelWorkspace(xmbPageIndex) {
                    NavHost(
                        navController = navController,
                        startDestination = initialStartRoute,
                        enterTransition = { fadeIn(motion.microSpringSpec()) },
                        exitTransition = { fadeOut(motion.microSpringSpec()) },
                        popEnterTransition = { fadeIn(motion.microSpringSpec()) },
                        popExitTransition = { fadeOut(motion.microSpringSpec()) },
                    ) {
                        composable<HomeRoute> {
                            CompositionLocalProvider(
                                app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                                renderHomeScreen(
                                    uiState = uiState,
                                    vm = vm,
                                    navController = navController,
                                    onNavigateTab = selectTab,
                                    onOpenNowPlaying = { isPlayerExpanded = true },
                                    onShareRecap = ::shareDazzWazzItSummary,
                                )
                            }
                        }

                        composable<DazzWazzItRoute>(
                            enterTransition = { motion.pushEnter(fromRight = true) },
                            exitTransition = { motion.pushExit(toLeft = true) },
                            popEnterTransition = { motion.pushEnter(fromRight = false) },
                            popExitTransition = { motion.pushExit(toLeft = false) },
                        ) {
                            val recapAudioState by vm.recapStoryAudioState.collectAsStateWithLifecycle()
                            DazzWazzItScreen(
                                uiState = uiState,
                                onBack = { navController.popBackStack() },
                                onShare = ::shareDazzWazzItSummary,
                                onSelectTrack = { track ->
                                    vm.selectTrackAndPlay(track)
                                    isPlayerExpanded = true
                                },
                                onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                                isPlayerOverlayOpen = isPlayerExpanded || isNowPlayingRoute,
                                openLeaderboardInitially = openRankingOnNextRecap,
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
                            LiveState(vm, performance.value) { live -> app.dazzit.player.ui.components.NowPlayingDeckHost(
                                uiState = live,
                                vm = vm,
                                onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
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
                                renderLibraryScreen(
                                    uiState = uiState,
                                    vm = vm,
                                    navController = navController,
                                    onNavigateTab = selectTab,
                                    onOpenNowPlaying = {
                                        if (motion.enabled && !uiState.settings.deepPerformanceMode) clusterLaunch.open()
                                        isPlayerExpanded = true
                                    },
                                    onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                                    onAddFolder = ::launchAddFolder,
                                    onScanAllStorage = ::launchScanAllStorage,
                                    onImportPlaylist = { importPlaylistFile.launch(arrayOf("*/*")) },
                                    onExportPlaylist = ::launchExportPlaylist,
                                    onOpenEq = {
                                        returnToPlayerAfterEq = false
                                        navController.navigate(EqRoute)
                                    },
                                    pendingLibraryJump = pendingLibraryJump,
                                    onConsumePendingLibraryJump = { pendingLibraryJump = null },
                                )
                            }
                        }

                        composable<SettingsRoute> {
                            CompositionLocalProvider(
                                app.dazzit.player.ui.components.LocalNavAnimatedVisibilityScope provides this@composable,
                            ) {
                                renderSettingsScreen(
                                    uiState = uiState,
                                    vm = vm,
                                    navController = navController,
                                    onNavigateTab = selectTab,
                                    onOpenNowPlaying = { isPlayerExpanded = true },
                                    onAddFiles = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                                    onAddFolder = ::launchAddFolder,
                                    onScanAllStorage = ::launchScanAllStorage,
                                    onPickCustomUiSound = { pickCustomUiSound.launch(arrayOf("audio/*")) },
                                    onOpenEq = {
                                        returnToPlayerAfterEq = false
                                        navController.navigate(EqRoute)
                                    },
                                    onOpenEditPlayerLayout = {
                                        app.dazzit.player.core.FreeformLayoutPrefs.setEditing(uiState.settings.playerUiStyle.name)
                                        isPlayerExpanded = true
                                    },
                                )
                            }
                        }

                        composable<EqRoute>(
                            enterTransition = { if (returnToPlayerAfterEq) fadeIn(motion.microSpringSpec()) else motion.pushEnter(fromRight = true) },
                            exitTransition = { motion.pushExit(toLeft = true) },
                            popEnterTransition = { motion.pushEnter(fromRight = false) },
                            popExitTransition = { motion.pushExit(toLeft = false) },
                        ) {
                            renderEqScreen(
                                uiState = uiState,
                                vm = vm,
                                returnToPlayerAfterEq = returnToPlayerAfterEq,
                                onClearReturn = { returnToPlayerAfterEq = false },
                                onBackStack = { navController.popBackStack() },
                                onRestorePlayer = { isPlayerExpanded = true },
                                onOpenEarmagination = { navController.navigate(EarmaginationRoute) },
                            )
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
                            LiveState(vm, performance.value) { live -> StreamReceiverScreen(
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
                                    isPlayerExpanded = true
                                },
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
                    val showFloatingEarmaginationPill = uiState.earmagination.enabled &&
                        !isPlayerExpanded &&
                        !isNowPlayingRoute &&
                        !splashOverlayActive &&
                        dest?.hasRoute<EarmaginationRoute>() != true &&
                        dest?.hasRoute<EqRoute>() != true
                    if (showFloatingEarmaginationPill) {
                        app.dazzit.player.ui.components.EarmaginationPill(
                            state = uiState.earmagination,
                            onClick = { navController.navigate(EarmaginationRoute) { launchSingleTop = true } },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                                .padding(top = 8.dp, start = 16.dp, end = 16.dp),
                        )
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
                        LaunchedEffect(wheel, isPlayerExpanded) {
                            // A deck can need a few frames before its buttons take focus.
                            if (wheel && isPlayerExpanded) repeat(60) {
                                if (deckFocus.requestFocus()) return@LaunchedEffect
                                androidx.compose.runtime.withFrameNanos { }
                            }
                        }
                        // Keep the dragged position until the outgoing surface is disposed.
                        // Only an interrupted dismissal should pull the player back up.
                        val sheetDragOffsetY = remember { Animatable(0f) }
                        val animateSheet = motion.enabled && !performance.value
                        LaunchedEffect(isPlayerExpanded, animateSheet) {
                            if (isPlayerExpanded && sheetDragOffsetY.value != 0f) {
                                if (animateSheet) {
                                    sheetDragOffsetY.animateTo(0f, motion.smoothSpringSpec())
                                } else {
                                    sheetDragOffsetY.snapTo(0f)
                                }
                            }
                        }
                        LaunchedEffect(transition) {
                            androidx.compose.runtime.snapshotFlow {
                                transition.currentState == androidx.compose.animation.EnterExitState.Visible &&
                                    transition.targetState == androidx.compose.animation.EnterExitState.Visible &&
                                    !transition.isRunning && sheetDragOffsetY.value == 0f
                            }.collect { playerSettled.value = it }
                        }
                        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { playerSettled.value = false } }
                        val dismissProgress = (sheetDragOffsetY.value / (maxHeightPx * 0.48f)).coerceIn(0f, 1f)
                        val sheetRadiusDp = lerp(0f, 28f, dismissProgress).dp
                        val sheetShape = app.dazzit.player.ui.hig.ContinuousRoundedShape(sheetRadiusDp)
                        val canSharePlayerBounds = uiState.isMiniplayerVisible && activeTopTab != null && !useDroplet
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
                                }
                                .then(if (wheel) Modifier.focusRequester(deckFocus).focusGroup() else Modifier)
                                .then(sharedBoundsModifier)
                                .clip(sheetShape)
                                // Absorb unconsumed touches only while expanded so users can touch
                                // Home/Library/Settings immediately once dismissal begins.
                                .then(
                                    if (isPlayerExpanded) {
                                        Modifier.pointerInput(Unit) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                                                        .changes
                                                        .forEach { it.consume() }
                                                }
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            val handleSheetDragDelta: (Float) -> Unit = { dy ->
                                coroutineScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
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
                                        if (animateSheet) {
                                            sheetDragOffsetY.animateTo(
                                                targetValue = 0f,
                                                animationSpec = motion.momentumSpringSpec(),
                                                initialVelocity = vy,
                                            )
                                        } else {
                                            sheetDragOffsetY.snapTo(0f)
                                        }
                                    }
                                }
                            }
                            val handleSheetDragCancel: () -> Unit = {
                                coroutineScope.launch {
                                    if (animateSheet) {
                                        sheetDragOffsetY.animateTo(0f, motion.smoothSpringSpec())
                                    } else {
                                        sheetDragOffsetY.snapTo(0f)
                                    }
                                }
                            }
                            LiveState(vm, performance.value) { live -> app.dazzit.player.ui.components.NowPlayingDeckHost(
                                uiState = live,
                                vm = vm,
                                onOpenAudioFile = { pickSingleAudio.launch(arrayOf("audio/*")) },
                                onLoadLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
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
                                onViewLocalMetadata = handleViewLocalMetadata,
                                sharedVisibilityScope = this@AnimatedVisibility,
                                onSheetDragDelta = handleSheetDragDelta,
                                onSheetDragEnd = handleSheetDragEnd,
                                onSheetDragCancel = handleSheetDragCancel,
                            ) }
                        }
                    }

                    // Global top floating pill notification:
                    // - Preserves last text during exit so it never shrinks into a lone circle while sliding up.
                    // - Tapping expands in place to show full untruncated text (never dismisses on first tap).
                    // - Shows a bottom-right action button when the notification reports a problem/issue.
                    var lastPillText by remember { mutableStateOf("") }
                    var pillExpanded by remember { mutableStateOf(false) }
                    LaunchedEffect(uiState.transientStatus) {
                        val incoming = uiState.transientStatus
                        if (!incoming.isNullOrBlank()) {
                            pillExpanded = false
                            lastPillText = incoming
                        }
                    }
                    val displayPillText = uiState.transientStatus ?: lastPillText
                    val pillLower = displayPillText.lowercase()
                    val isIssuePill = pillLower.contains("fail") ||
                        pillLower.contains("error") ||
                        pillLower.contains("could not") ||
                        pillLower.contains("couldn't") ||
                        pillLower.contains("unable") ||
                        pillLower.contains("disconnect") ||
                        pillLower.contains("missing") ||
                        pillLower.contains("denied") ||
                        pillLower.contains("blocked") ||
                        pillLower.contains("warning") ||
                        pillLower.contains("stopped") ||
                        pillLower.contains("no usb") ||
                        pillLower.contains("unverified") ||
                        pillLower.contains("permission")
                    val issueActionLabel = when {
                        pillLower.contains("usb") || pillLower.contains("dac") || pillLower.contains("output") || pillLower.contains("audio") || pillLower.contains("dsd") -> "Audio Settings"
                        pillLower.contains("login") || pillLower.contains("sign in") || pillLower.contains("token") || pillLower.contains("spotify") || pillLower.contains("qobuz") || pillLower.contains("tidal") -> "Sources"
                        isIssuePill -> "Settings"
                        else -> null
                    }
                    val animatePill = motion.enabled && !uiState.settings.deepPerformanceMode
                    AnimatedVisibility(
                        visible = !uiState.transientStatus.isNullOrBlank(),
                        enter = if (!animatePill) {
                            EnterTransition.None
                        } else {
                            slideInVertically(motion.smoothSpringSpec()) { -it / 2 } +
                                scaleIn(initialScale = 0.97f, animationSpec = motion.smoothSpringSpec()) +
                                fadeIn(motion.smoothSpringSpec())
                        },
                        exit = if (!animatePill) {
                            ExitTransition.None
                        } else {
                            slideOutVertically(motion.smoothSpringSpec()) { -it / 2 } +
                                scaleOut(targetScale = 0.97f, animationSpec = motion.smoothSpringSpec()) +
                                fadeOut(motion.smoothSpringSpec())
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 12.dp, start = 20.dp, end = 20.dp),
                    ) {
                        val pillShape = RoundedCornerShape(HigSpacing.minTouch / 2)
                        Surface(
                            modifier = Modifier
                                .widthIn(max = 420.dp)
                                .then(if (animatePill) Modifier.animateContentSize(animationSpec = motion.smoothSpringSpec(), alignment = Alignment.TopCenter) else Modifier)
                                .clip(pillShape)
                                .border(
                                    width = higHairline(),
                                    color = if (isIssuePill) {
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.72f)
                                    } else {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)
                                    },
                                    shape = pillShape,
                                )
                                .semantics {
                                    liveRegion = LiveRegionMode.Polite
                                    stateDescription = if (pillExpanded) "Expanded" else "Collapsed"
                                }
                                .higPressable(onClick = { pillExpanded = !pillExpanded })
                                .testTag("top_notification_pill"),
                            shape = pillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.94f),
                            shadowElevation = 6.dp,
                        ) {
                            if (pillExpanded) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(
                                                    if (isIssuePill) MaterialTheme.colorScheme.error
                                                    else MaterialTheme.colorScheme.primary,
                                                )
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.NotificationsActive,
                                                contentDescription = "Notification",
                                                tint = if (isIssuePill) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Text(
                                            text = displayPillText,
                                            style = HigType.body,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        app.dazzit.player.ui.hig.HigButton(
                                            text = "Dismiss",
                                            style = app.dazzit.player.ui.hig.HigButtonStyle.Plain,
                                            size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                                            onClick = {
                                                vm.clearTransientStatus()
                                            },
                                        )
                                        if (issueActionLabel != null) {
                                            Spacer(Modifier.width(6.dp))
                                            app.dazzit.player.ui.hig.HigButton(
                                                text = issueActionLabel,
                                                style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                                                size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                                                onClick = {
                                                    vm.clearTransientStatus()
                                                    navigateTopLevel(PrimaryNavTab.SETTINGS)
                                                },
                                            )
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = HigSpacing.minTouch)
                                        .padding(horizontal = HigSpacing.x1, vertical = HigSpacing.half),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(
                                                if (isIssuePill) MaterialTheme.colorScheme.error
                                                else MaterialTheme.colorScheme.primary,
                                            )
                                            .padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.NotificationsActive,
                                            contentDescription = "Notification",
                                            tint = if (isIssuePill) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = displayPillText,
                                        style = HigType.footnote,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(end = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                    // The status message uses the same spot, so the banner steps aside for it.
                    if (uiState.transientStatus.isNullOrBlank()) app.dazzit.player.ui.components.CastBanner(
                        vm = vm,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    app.dazzit.player.ui.components.CustomVolumeHudOverlay(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 14.dp),
                    )
                    app.dazzit.player.dap.DapRadialQuickMenuOverlay(
                        navigationMode = dapControls::isNavMode,
                        isPlaying = uiState.isPlaying,
                        onPlayPause = { vm.togglePlayPause() },
                        onToggleLyrics = {
                            isPlayerExpanded = true
                            vm.toggleLyrics()
                        },
                        onPrevious = { vm.skipPrevious() },
                        onNext = { vm.skipNext() },
                        onOrder = { vm.cyclePlaybackMode() },
                        onOpenQueue = { showDapQueue = true },
                        onToggleLike = { vm.toggleLikeTrack() },
                        onSwitchMode = {
                            dapControls.toggleNavMode()
                            dapKeys.value = dapControls.isNavMode()
                        },
                    )
                    if (showDapQueue) CompositionLocalProvider(app.dazzit.player.dap.LocalDapMenu provides true) {
                        app.dazzit.player.ui.hig.HigSheet(onDismissRequest = { showDapQueue = false }) {
                            CompositionLocalProvider(
                                app.dazzit.player.ui.screens.LocalSortQueueByHarmony provides vm::sortUpNextByAutomixHarmony,
                            ) {
                                app.dazzit.player.ui.screens.QueueSheet(
                                    uiState = uiState,
                                    onPlayFromUpNext = { showDapQueue = false; vm.playFromUpNext(it) },
                                    onMoveUpNext = vm::moveUpNext,
                                    onRemoveFromUpNext = vm::removeFromUpNext,
                                    onClearUpNext = vm::clearUpNext,
                                    onToggleAutoContinue = vm::setQueueAutoContinueEnabled,
                                    onToggleStopAfterTrack = vm::toggleStopAfterTrack,
                                )
                            }
                        }
                    }
                    clusterLaunch.flight?.let { source ->
                        if (isPlayerExpanded && playerArtworkMorphProgress < 0.999f) {
                            app.dazzit.player.ui.components.ClusterFlight(
                                source, { paintDropletState.targetBoundsInRoot }, { playerArtworkMorphProgress },
                                with(this@SharedTransitionLayout) {
                                    Modifier.fillMaxSize().renderInSharedTransitionScopeOverlay(zIndexInOverlay = 15f)
                                },
                            )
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
                            confirmLabel = "Dazzit!",
                            dismissLabel = "Noddit",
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
                    speakerContent = { app.dazzit.player.ui.components.CastSpeakerSection(vm, autoSearch = true) },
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
                    if (showPreDazzSheet) {
                        app.dazzit.player.ui.components.PreDazzSheet(
                            localTracks = uiState.queue,
                            readMain = vm::preDazzMain,
                            onPlayNext = vm::playNext,
                            onAddToQueue = vm::enqueueTrack,
                            onDismiss = { showPreDazzSheet = false },
                        )
                    }
                    } // Shared overlay depth includes Output and global dialogs.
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

/** What the player's performance switch turns off. */
private fun app.dazzit.player.ui.DazzitUiState.withPerformance(on: Boolean) = if (!on) this else copy(
    settings = settings.copy(animationsEnabled = false, showArtworkWaveOverlay = false, lyricsCanvasBackdrop = false),
)

/** Follows the song position inside [content] only, so its ticks never redraw the app around it. */
@androidx.compose.runtime.Composable
private fun LiveState(
    vm: DazzitViewModel,
    performance: Boolean,
    content: @androidx.compose.runtime.Composable (app.dazzit.player.ui.DazzitUiState) -> Unit,
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    content(remember(state, performance) { state.withPerformance(performance) })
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

@androidx.compose.runtime.Composable
private fun renderHomeScreen(
    uiState: app.dazzit.player.ui.DazzitUiState,
    vm: DazzitViewModel,
    navController: androidx.navigation.NavHostController,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onOpenNowPlaying: () -> Unit,
    onShareRecap: () -> Unit,
) {
    HomeScreen(
        onRecap = {
            openRankingOnNextRecap = false
            navController.navigate(DazzWazzItRoute)
        },
        onOpenRanking = {
            openRankingOnNextRecap = true
            navController.navigate(DazzWazzItRoute)
        },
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
private fun renderLibraryScreen(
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
private fun renderSettingsScreen(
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
private fun renderEqScreen(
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
private fun renderEarmaginationScreen(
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

