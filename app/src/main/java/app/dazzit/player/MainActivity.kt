package app.dazzit.player

import app.dazzit.player.core.AppPowerPolicy
import app.dazzit.player.ui.keepOwnLyrics
import app.dazzit.player.ui.replaceOwnLyrics
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.applyStartupMediaVolume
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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.data.AttachFrameMetricsTelemetry
import app.dazzit.player.ui.hig.HigSimpleAlertDialog
import app.dazzit.player.ui.hig.LocalPopupHost
import app.dazzit.player.ui.hig.higBlurSource
import app.dazzit.player.ui.theme.projectMomentumPx
import app.dazzit.player.ui.theme.rubberBandPx
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.MiniplayerTransitionStyle
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AppUiShellHost
import app.dazzit.player.ui.components.CustomVolumeHudBus
import app.dazzit.player.ui.components.EmbeddedArtCache
import app.dazzit.player.ui.components.LaunchWave
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.PaintDropletTransitionState
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.SharedPlayerTransitionContext
import app.dazzit.player.ui.components.XmbPspGoWallpaper
import app.dazzit.player.ui.components.extractPaintDropletPaletteFromBitmap
import app.dazzit.player.ui.components.rememberXmbWaveState
import app.dazzit.player.ui.screens.LocalPlayerExtraActions
import app.dazzit.player.ui.screens.PlayerExtraActions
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
import app.dazzit.player.dap.WHEEL_LAYOUT
import app.dazzit.player.dap.WHEEL_STALE_MS
import app.dazzit.player.dap.WheelAccel
import app.dazzit.player.dap.WheelLayout
import app.dazzit.player.ui.wheel.LocalWheelHost
import app.dazzit.player.ui.wheel.WheelHost
import app.dazzit.player.ui.wheel.WheelShellState
import app.dazzit.player.ui.wheel.WheelText
import app.dazzit.player.ui.wheel.WheelTextDialog
import app.dazzit.player.ui.wheel.rememberWheelLayoutOn
import app.dazzit.player.dap.dapPlayback
import app.dazzit.player.dap.DapApps
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    internal val dapControls by lazy {
        DapControls(this).also { controls -> controls.wheelLayout = { wheelLayout.value } }
    }
    private val wheelState = WheelShellState()
    private val wheelLayout = mutableStateOf(false)
    private var wheelOnList = false
    private var wheelPlayerOpen = false
    private var wheelMoved = false
    private val wheelText = mutableStateOf<WheelText?>(null)
    private var wheelModal: ((DapAction) -> Boolean)? = null
    private val wheelBurst = WheelAccel()
    internal val dapKeys = mutableStateOf(false)
    internal val dapWindows = mutableMapOf<android.view.View, DapWindow>()
    internal var mainDapWindow: DapWindow? = null
    internal val dapPocketLocked = mutableStateOf(false)
    private val dapPlayerHome = mutableStateOf(false)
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
            if (hasWindowFocus()) CustomVolumeHudBus.pressKey(if (step > 0) 1 else -1)
            player.cast.adjustVolume(step) { level ->
                CustomVolumeHudBus.show(level / 100f)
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
        val handled = if (surface != null && hasWindowFocus()) {
            routeDap(surface, event)
        } else {
            releaseVolumeEdge(event)
            volumeKey(event)
        }
        return handled || super.dispatchKeyEvent(event)
    }

    private fun releaseVolumeEdge(event: android.view.KeyEvent) {
        // Release even if focus or DAP routing changed between the two key events.
        if (event.action == android.view.KeyEvent.ACTION_UP) {
            when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_VOLUME_UP -> CustomVolumeHudBus.releaseKey(1)
                android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> CustomVolumeHudBus.releaseKey(-1)
            }
        }
    }

    /** Reverse steps back. On a top page it goes to the tab bar, then leaves unless this is Home. */
    private fun dapBack(surface: DapWindow) {
        if (dapControls.enabled() && !onBackPressedDispatcher.hasEnabledCallbacks()) {
            // The wheel layout has no tab bar to jump to.
            if (!wheelLayout.value && surface.toLast()) return
            val home = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            if (home == packageName) return
        }
        onBackPressedDispatcher.onBackPressed()
    }

    private fun wheelSelect(surface: DapWindow) {
        dapKeys.value = true
        val field = if (wheelLayout.value) surface.textField() else null
        if (field != null) wheelText.value = field
        else surface.navigate(DapAction.SELECT) { dapBack(surface) }
        surface.view.invalidate()
    }

    /** Keys the wheel layout and its pickers answer themselves. False leaves them to the ordinary handling. */
    private fun wheelKey(surface: DapWindow, action: DapAction, sentMs: Long): Boolean {
        val turn = when (action) {
            DapAction.EARLIER -> -1
            DapAction.LATER -> 1
            else -> 0
        }
        val now = android.os.SystemClock.uptimeMillis()
        // Old turns are dropped, so a busy moment never leaves the wheel running on by itself.
        if (turn != 0 && wheelLayout.value && now - sentMs > WHEEL_STALE_MS) return true
        if (wheelModal?.invoke(action) == true) return true
        if (turn != 0) wheelMoved = true
        val main = surface === mainDapWindow && !surface.menu
        if (main && wheelOnList && wheelState.handler?.invoke(action) == true) {
            dapKeys.value = true
            return true
        }
        when (action) {
            // On the player, Play stays Play until the wheel has picked out a button.
            DapAction.PLAY_SELECT ->
                if (main && wheelPlayerOpen && !wheelMoved) player.dapPlayback(DapAction.PLAY) else wheelSelect(surface)
            DapAction.SELECT -> wheelSelect(surface)
            DapAction.PREVIOUS, DapAction.NEXT ->
                if (surface.target?.invoke(action) != true) player.dapPlayback(action)
            DapAction.ITEM_MENU -> {
                dapKeys.value = true
                if (!surface.itemMenu()) DapRadialQuickMenuBus.toggle()
            }
            DapAction.EARLIER, DapAction.LATER -> {
                dapKeys.value = true
                val steps = if (wheelLayout.value) minOf(2, wheelBurst.record(now, turn)) else 1
                surface.navigate(action, steps) { dapBack(surface) }
                surface.view.invalidate()
            }
            else -> return false
        }
        return true
    }

    /** The wheel layout for this frame, or null when the ordinary screens are in charge. */
    @androidx.compose.runtime.Composable
    private fun bindWheel(
        place: Any?,
        playerOpen: Boolean,
        onList: Boolean,
        openPlayer: () -> Unit,
        openSettings: () -> Unit,
        navigate: (Any) -> Unit,
        openOutput: () -> Unit,
    ): WheelHost? {
        val on = rememberWheelLayoutOn()
        androidx.compose.runtime.SideEffect {
            wheelLayout.value = on
            wheelPlayerOpen = playerOpen
            wheelOnList = on && onList && !playerOpen
        }
        LaunchedEffect(playerOpen) { wheelMoved = false }
        // A screen opened from the list shows its highlight straight away.
        LaunchedEffect(place) {
            if (on && !onList && !playerOpen && dapKeys.value) {
                kotlinx.coroutines.delay(300)
                mainDapWindow?.takeIf { it.view.hasWindowFocus() }?.enter()
            }
        }
        wheelText.value?.let { field ->
            WheelTextDialog(field, bind = { wheelModal = it }, close = { wheelText.value = null })
        }
        val toPlayer by rememberUpdatedState(openPlayer)
        val settings by rememberUpdatedState(openSettings)
        val go by rememberUpdatedState(navigate)
        val output by rememberUpdatedState(openOutput)
        return remember(on) {
            if (!on) null else WheelHost(
                state = wheelState,
                openPlayer = { toPlayer() },
                openSettings = { settings() },
                navigate = { go(it) },
                openOutput = { output() },
                openApps = if (dapControls.enabled()) ({ openDapApps() }) else null,
                switchMode = {
                    dapControls.toggleNavMode()
                    dapKeys.value = dapControls.isNavMode()
                },
                leave = { dapPrefs().edit().putString(WHEEL_LAYOUT, WheelLayout.OFF.name).apply() },
                typeText = { wheelText.value = it },
            )
        }
    }

    internal fun routeDap(surface: DapWindow, event: android.view.KeyEvent): Boolean {
        releaseVolumeEdge(event)
        val power = AppPowerPolicy.state.value
        if (!power.screenInteractive || power.lockscreenVisible) {
            dapControls.clear()
            return false
        }
        // Session-only lock. Only the focused app's mapped keys participate.
        if (dapPocketLocked.value && dapControls.enabled() && event.hasNoModifiers()) {
            val key = app.dazzit.player.dap.buttonFor(event.keyCode) ?: return false
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled &&
                app.dazzit.player.dap.unlockPocket(key, event.eventTime - event.downTime)
            ) {
                dapPocketLocked.value = false
                android.widget.Toast.makeText(this, "Keys unlocked", android.widget.Toast.LENGTH_SHORT).show()
            }
            return true
        }
        val modal = surface !== mainDapWindow || surface.menu
        if (dapControls.dispatch(event, modal, { key ->
                dapKeys.value = true
                // The first press only shows where focus is.
                if (surface.enter()) surface.forward(key) else true
            }) { action ->
                if (!wheelKey(surface, action, event.eventTime)) when (action) {
                    DapAction.BACK, DapAction.NEXT_REGION -> {
                        dapKeys.value = true
                        surface.navigate(action) { dapBack(surface) }
                        surface.view.invalidate()
                    }
                    DapAction.RADIAL_MENU -> {
                        dapKeys.value = true
                        if ((!modal && !dapControls.isNavMode()) || surface.target?.invoke(action) != true) {
                            DapRadialQuickMenuBus.toggle()
                        }
                    }
                    DapAction.PLAYER_HOME -> {
                        if (modal) surface.navigate(DapAction.BACK) { dapBack(surface) }
                        else dapPlayerHome.value = true
                    }
                    DapAction.APPS -> {
                        dapKeys.value = true
                        if (modal) surface.navigate(DapAction.NEXT_REGION) { dapBack(surface) }
                        else openDapApps()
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
        // The volume editor draws its own preview above the sheet. Keep other dialogs unchanged.
        if (app.dazzit.player.ui.components.isVolumeEditor(surface.view)) return volumeKey(event)
        if (surface !== mainDapWindow && player.directMain?.get()?.isNativeTransportActive != true) return dapControls.enabled() && speakerVolumeKey(event)
        return volumeKey(event)
    }

    private fun volumeKey(event: android.view.KeyEvent): Boolean {
        if (speakerVolumeKey(event)) return true
        val directionUsb = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> 1
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> -1
            else -> 0
        }
        if (directionUsb != 0 && player.directMain?.get()?.isNativeTransportActive == true) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                val level = (player.uiState.value.volume + 0.02f * directionUsb).coerceIn(0f, 1f)
                player.setVolume(level)
                CustomVolumeHudBus.pressKey(directionUsb)
                CustomVolumeHudBus.show(level, directionUsb)
            }
            return true
        }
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
                CustomVolumeHudBus.pressKey(direction)
                CustomVolumeHudBus.show(cur.toFloat() / max.toFloat(), direction)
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

    private var refreshPreference: app.dazzit.player.data.DisplayRefreshRateTarget? = null

    private fun refreshWindowMode() {
        refreshPreference?.let { applyPreferredRefreshRate(this, it) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) refreshWindowMode()
        if (!hasFocus) {
            CustomVolumeHudBus.releaseKey()
            dapControls.clear()
        }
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
            dapControls.clear()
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
        refreshWindowMode()
        AppPowerPolicy.refreshScreen(this)
    }

    private var startupVolumeJob: kotlinx.coroutines.Job? = null

    override fun onPause() {
        startupVolumeJob?.cancel()
        startupVolumeJob = null
        CustomVolumeHudBus.releaseKey()
        player.flushListeningProgress()
        super.onPause()
    }

    override fun onStop() {
        startupVolumeJob?.cancel()
        startupVolumeJob = null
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
        if (app.dazzit.player.share.DazzMeHub.acceptView(intent)) return
        handleHome(intent)
        if (intent.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED && intent.component?.className == "app.dazzit.player.UsbLaunch") player.onUsbLaunch()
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
        startupVolumeJob = applyStartupMediaVolume(savedInstanceState != null) { player }
        if (savedInstanceState == null && app.dazzit.player.share.DazzMeHub.acceptView(intent)) {
            setIntent(Intent(this, MainActivity::class.java))
        }
        if (savedInstanceState == null) {
            widgetDestination.value = intent?.getStringExtra(app.dazzit.player.widget.EXTRA_WIDGET_OPEN)
        }
        enableEdgeToEdge()
        intent?.data?.let { data ->
            player.muzoConnect.handle(data)
            player.handleDiscordOAuthRedirect(data)
        }
        if (savedInstanceState == null && intent.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED &&
            intent.component?.className == "app.dazzit.player.UsbLaunch") {
            player.onUsbLaunch()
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
                // A Settings page opened from a status message is not part of any tab's saved screens.
                if (tab != PrimaryNavTab.SETTINGS &&
                    navController.currentBackStackEntry?.savedStateHandle?.get<Boolean>(SETTINGS_JUMP_KEY) == true
                ) {
                    navController.popBackStack()
                }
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

            fun openSettingsPage(category: app.dazzit.player.data.SettingsCategory) {
                val onSettings = navController.currentBackStackEntry?.destination?.hasRoute<SettingsRoute>() == true
                val fromPlayer = isPlayerExpanded
                vm.setLastSettingsCategory(category)
                isPlayerExpanded = false
                if (!settingsJumpNeedsEntry(onSettings, fromPlayer)) return
                navController.navigate(SettingsRoute)
                navController.currentBackStackEntry?.savedStateHandle?.let {
                    it[SETTINGS_JUMP_KEY] = true
                    it[SETTINGS_JUMP_PLAYER_KEY] = fromPlayer
                }
            }

            LaunchedEffect(dapPlayerHome.value) {
                if (!dapPlayerHome.value) return@LaunchedEffect
                dapPlayerHome.value = false
                dapKeys.value = true
                if (uiState.activeTrack != null && !isPlayerExpanded &&
                    navController.currentDestination?.hasRoute<NowPlayingRoute>() != true
                ) {
                    isPlayerExpanded = true
                } else {
                    isPlayerExpanded = false
                    wheelState.toRoot()
                    if (wheelLayout.value) {
                        // Pop rather than switch tabs, which would restore the screens just left.
                        navController.popBackStack(navController.graph.findStartDestination().id, false)
                    }
                    navigateTopLevel(PrimaryNavTab.HOME)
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
                        navController.navigate(DazzWazzItRoute()) { launchSingleTop = true }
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

            // An expanded (pinned) status pill never times out; collapsing restarts this timer.
            val statusPillPin = vm.statusPillPin.value
            val statusEvent = uiState.statusEvent
            LaunchedEffect(statusEvent, uiState.settings.hudFadeSeconds, statusPillPin) {
                if (app.dazzit.player.ui.components.statusPillAutoDismissAllowed(
                        statusEvent?.text, uiState.settings.hudFadeSeconds, statusPillPin,
                    )
                ) {
                    delay(uiState.settings.hudFadeSeconds * 1000L)
                    if (vm.statusPillPin.value == null && statusEvent != null) vm.clearTransientStatus(statusEvent)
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
                customAccent = uiState.settings.customAccent,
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
                    refreshPreference = uiState.settings.displayRefreshRateTarget
                    refreshWindowMode()
                }

                ProvideDazzitAdaptive {
                AppUiShellHost(activeShell = uiState.settings.appUiShell) {
                app.dazzit.player.ui.components.ShortcutPlaylistSheetHost(uiState, vm)
                app.dazzit.player.share.DazzMeHub.Host(vm)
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
                    val onWheelList = dest?.hasRoute<HomeRoute>() == true || dest?.hasRoute<LibraryRoute>() == true
                    val wheelHost = bindWheel(
                        place = backStackEntry?.id,
                        playerOpen = isPlayerExpanded || isNowPlayingRoute,
                        onList = onWheelList,
                        openPlayer = { isPlayerExpanded = true },
                        openSettings = { navigateTopLevel(PrimaryNavTab.SETTINGS) },
                        navigate = { navController.navigate(it) },
                        openOutput = { showOutputHubSheet = true },
                    )
                    val wallpaperObscured = !splashOverlayActive && (
                        // The wheel list holds the wallpaper still.
                        (wheelHost != null && onWheelList) ||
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
                                navController.navigate(DazzWazzItRoute())
                            },
                            onEditTags = vm.tagEditor::open,
                            onReplaceOwnLyrics = vm::replaceOwnLyrics,
                            onKeepOwnLyrics = vm::keepOwnLyrics,
                            onOpenDacIt = {
                                isPlayerExpanded = false
                                navController.navigate(StreamReceiverRoute) { launchSingleTop = true }
                            },
                            onOpenPreDazz = { showPreDazzSheet = true },
                        )
                    }

                    CompositionLocalProvider(
                        LocalWheelHost provides wheelHost,
                        app.dazzit.player.ui.components.LocalClusterLaunch provides remember(clusterLaunch) { clusterLaunch::record },
                        app.dazzit.player.ui.components.LocalDockCollapse provides app.dazzit.player.ui.components.rememberScrollChromeCollapseState(),
                        LocalPopupHost provides androidx.compose.ui.platform.LocalView.current,
                        app.dazzit.player.ui.components.LocalPlayerCovers provides playerCovers,
                        app.dazzit.player.ui.components.LocalSongPosition provides songPosition,
                        LocalPlayerExtraActions provides playerExtraActions,
                        app.dazzit.player.ui.components.LocalNavPill provides app.dazzit.player.ui.components.rememberSharedNavPill(activeTopTab),
                        app.dazzit.player.ui.hig.LocalCoverTint provides app.dazzit.player.ui.components.rememberCoverTint(
                            uri = uiState.activeTrack?.uri,
                            coverUrl = uiState.activeTrack?.coverUrl,
                            trackId = uiState.activeTrack?.id,
                            enabled = uiState.settings.coverColoursEnabled && !uiState.settings.deepPerformanceMode,
                        ),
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
                        registerDazzitRoutes(
                            uiState = uiState,
                            vm = vm,
                            navController = navController,
                            motion = motion,
                            performanceEnabled = { performance.value },
                            isPlayerExpanded = { isPlayerExpanded },
                            onSetPlayerExpanded = { isPlayerExpanded = it },
                            isNowPlayingRoute = isNowPlayingRoute,
                            returnToPlayerAfterEq = { returnToPlayerAfterEq },
                            onSetReturnToPlayerAfterEq = { returnToPlayerAfterEq = it },
                            pendingLibraryJump = { pendingLibraryJump },
                            onConsumePendingLibraryJump = { pendingLibraryJump = null },
                            clusterLaunch = clusterLaunch,
                            selectTab = selectTab,
                            navigateTopLevel = ::navigateTopLevel,
                            shareDazzWazzItSummary = ::shareDazzWazzItSummary,
                            handleViewLocalMetadata = handleViewLocalMetadata,
                            launchAddFolder = ::launchAddFolder,
                            launchScanAllStorage = ::launchScanAllStorage,
                            launchExportPlaylist = ::launchExportPlaylist,
                            onPickSingleAudio = { pickSingleAudio.launch(arrayOf("audio/*")) },
                            onPickLrcFile = { pickLrcFile.launch(arrayOf("*/*")) },
                            onPickCustomUiSound = { pickCustomUiSound.launch(arrayOf("audio/*")) },
                            onPickMultipleAudio = { pickMultipleAudio.launch(arrayOf("audio/*")) },
                            onImportPlaylistFile = { importPlaylistFile.launch(arrayOf("*/*")) },
                        )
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
                        // Register above the covered navigation/search handlers and below
                        // nested deck actions (expanded lyrics, artwork, game and sheets).
                        BackHandler(enabled = isPlayerExpanded) { isPlayerExpanded = false }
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
                                // Being touchable is enough to keep touches from the page behind. Never consume them
                                // here: the first small move of a swipe would then cancel it for the decks and buttons.
                                // Only while expanded, so that page answers once dismissal begins.
                                .then(
                                    if (isPlayerExpanded) {
                                        Modifier.pointerInput(Unit) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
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

                    // Covers run under the status bar on Home and in the player.
                    if (!splashOverlayActive &&
                        (isPlayerExpanded || isNowPlayingRoute || activeTopTab == PrimaryNavTab.HOME)
                    ) {
                        app.dazzit.player.ui.components.StatusBarScrim(uiState.settings.darkTheme)
                    }

                    MainActivityOverlays(
                        sharedTransitionScope = this@SharedTransitionLayout,
                        uiState = uiState,
                        vm = vm,
                        motion = motion,
                        dapControls = dapControls,
                        dapKeys = dapKeys,
                        isPlayerExpanded = isPlayerExpanded,
                        onSetPlayerExpanded = { isPlayerExpanded = it },
                        showDapQueue = showDapQueue,
                        onSetShowDapQueue = { showDapQueue = it },
                        showOutputHubSheet = showOutputHubSheet,
                        onSetShowOutputHubSheet = { showOutputHubSheet = it },
                        showPreDazzSheet = showPreDazzSheet,
                        onSetShowPreDazzSheet = { showPreDazzSheet = it },
                        clusterLaunch = clusterLaunch,
                        paintDropletState = paintDropletState,
                        playerArtworkMorphProgress = playerArtworkMorphProgress,
                        navigateTopLevel = ::navigateTopLevel,
                        openSettingsPage = ::openSettingsPage,
                    )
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
