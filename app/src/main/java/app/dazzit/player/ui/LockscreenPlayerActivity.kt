package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.LiveState
import app.dazzit.player.PlayerActivity
import app.dazzit.player.PlayerVolumeKeys
import app.dazzit.player.PlayerWindow
import app.dazzit.player.applyPreferredRefreshRate
import app.dazzit.player.dap.Action
import app.dazzit.player.dap.DapWindow
import app.dazzit.player.dap.dapPlayback
import app.dazzit.player.ui.components.CustomVolumeHudBus
import app.dazzit.player.ui.components.VolumeHudHost
import app.dazzit.player.ui.wheel.rememberWheelLayoutOn
import app.dazzit.player.hardware.PlaybackOwner
import app.dazzit.player.ui.components.NowPlayingDeckHost
import app.dazzit.player.ui.hig.LocalUnlockFirst
import app.dazzit.player.ui.screens.LocalPlayerExtraActions
import app.dazzit.player.ui.screens.PlayerExtraActions
import app.dazzit.player.ui.screens.PlayerControls
import app.dazzit.player.withPerformance

/**
 * The player chosen in Player UI settings, shown over the lock screen.
 * Playback works while locked. Anything that opens a file, a menu or another screen asks for the unlock first.
 */
class LockscreenPlayerActivity : PlayerActivity() {

    private val player by lazy { PlaybackOwner.player(application) }
    private val keyguardManager by lazy { getSystemService(KeyguardManager::class.java) }
    private val volumeKeys by lazy { PlayerVolumeKeys(this, player) }
    private var wheelMoved = false

    /** Unlocking with a finger or face leaves this screen on top, so it closes itself. */
    private val unlockedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppPowerPolicy.initialize(this)
        applyLockscreenWindowFlags()
        PlaybackOwner.attach()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        window.decorView.setBackgroundColor(AndroidColor.BLACK)
        ContextCompat.registerReceiver(
            this,
            unlockedReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        setContent {
            // Dispose video and animation work while dark without losing fullscreen on wake.
            val deckState = rememberSaveableStateHolder()
            val power by AppPowerPolicy.state.collectAsState()
            if (!power.screenInteractive || !power.lockscreenVisible) return@setContent
            val leave = remember { { unlockOrDismiss() } }
            BackHandler(onBack = leave)
            val screen by player.screenState.collectAsStateWithLifecycle(player.uiState.value)
            // Android may recreate this activity before the saved settings arrive.
            if (!screen.isStartupReady) return@setContent
            if (!screen.settings.lockscreenPlayer) {
                LaunchedEffect(Unit) { finish() }
                return@setContent
            }
            val performance by PlayerControls.performance(this@LockscreenPlayerActivity)
            val uiState = remember(screen, performance) { screen.withPerformance(performance) }
            val wheel = rememberWheelLayoutOn()
            SideEffect { wheelLayout.value = wheel }
            LaunchedEffect(uiState.settings.displayRefreshRateTarget) {
                applyPreferredRefreshRate(this@LockscreenPlayerActivity, uiState.settings.displayRefreshRateTarget)
            }
            // Keep the guard until destruction, even while Android is dismissing keyguard.
            val playFocus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(dapKeys.value) {
                if (!dapKeys.value) return@LaunchedEffect
                repeat(60) {
                    if (runCatching { playFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
                    androidx.compose.runtime.withFrameNanos { }
                }
            }
            CompositionLocalProvider(
                LocalUnlockFirst provides leave,
                LocalPlayerExtraActions provides remember { lockedActions(leave) },
                app.dazzit.player.ui.screens.LocalPlayFocusRequester provides playFocus,
            ) {
                PlayerWindow(uiState, player, Modifier.testTag("lockscreen_player")) { _, statusBarScrim ->
                    deckState.SaveableStateProvider("player") {
                        LiveState(player, performance) { live ->
                            NowPlayingDeckHost(
                                uiState = live,
                                vm = player,
                                onOpenAudioFile = leave,
                                onLoadLrcFile = leave,
                                onMinimize = leave,
                                onNavigateHome = leave,
                                onNavigateLibrary = leave,
                                onNavigateEq = leave,
                                onNavigateProbe = leave,
                                onNavigateSettings = leave,
                                onViewLocalMetadata = { _, _ -> leave() },
                            )
                        }
                    }
                    statusBarScrim()
                    VolumeHudHost()
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val surface = mainDapWindow
        if (hasWindowFocus()) {
            if (surface != null) {
                if (routeDap(surface, event)) return true
            } else if (AppPowerPolicy.state.value.screenInteractive) {
                // A USB or cast volume press can arrive before Compose has its focus surface.
                volumeKeys.releaseVolumeEdge(event)
                if (volumeKeys.volumeKey(event)) return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    internal override fun routeDap(surface: DapWindow, event: KeyEvent): Boolean {
        volumeKeys.releaseVolumeEdge(event)
        val power = AppPowerPolicy.state.value
        if (!power.screenInteractive || !power.lockscreenVisible || !surface.view.hasWindowFocus()) {
            dapControls.clear()
            return false
        }
        val modal = surface !== mainDapWindow || surface.menu
        if (app.dazzit.player.dap.routeDedicatedMediaKey(
                event = event,
                onPlayOnly = { player.sessionTransport.onPlayFromSession() },
                onPauseOnly = { player.sessionTransport.onPauseFromSession() },
            )
        ) return true
        val handled = dapControls.dispatch(event, modal, { key ->
            dapKeys.value = true
            if (surface.enter()) surface.forward(key) else true
        }) { action ->
            fun navigate(key: Action) {
                dapKeys.value = true
                surface.navigate(key) { onBackPressedDispatcher.onBackPressed() }
                surface.view.invalidate()
            }
            when (action) {
                Action.EARLIER, Action.LATER -> {
                    wheelMoved = true
                    navigate(action)
                }
                Action.BACK, Action.NEXT_REGION, Action.SELECT -> navigate(action)
                Action.PLAY_SELECT -> if (modal || wheelMoved) navigate(Action.SELECT) else player.dapPlayback(Action.PLAY)
                Action.PREVIOUS, Action.NEXT -> if (surface.target?.invoke(action) != true) player.dapPlayback(action)
                Action.PLAY, Action.REWIND, Action.FORWARD, Action.LIKE -> player.dapPlayback(action)
                Action.SWITCH_MODE -> {
                    dapKeys.value = dapControls.isNavMode()
                    if (dapKeys.value) surface.enter()
                    surface.view.invalidate()
                }
                else -> unlockOrDismiss()
            }
        }
        return handled || volumeKeys.volumeKey(event)
    }

    private fun releaseKeys() {
        dapControls.clear()
        wheelMoved = false
        CustomVolumeHudBus.releaseKey()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) releaseKeys()
    }

    /** Sharing, opening pages and editing tags all wait for the unlock. */
    private fun lockedActions(leave: () -> Unit) = PlayerExtraActions(
        onShareTrack = { leave() },
        onStartTrackRadio = { leave() },
        onOpenArtist = { leave() },
        onOpenAlbum = { _, _ -> leave() },
        onOpenExploreQuery = { leave() },
        onDownloadTrack = { leave() },
        onPlayNext = player::playNext,
        onSetSleepTimerMinutes = player::setSleepTimerMinutes,
        onToggleQueueAutoContinue = player::setQueueAutoContinueEnabled,
        onOpenOutputHub = leave,
        onOpenExplore = leave,
        onOpenStats = leave,
        onOpenDacIt = leave,
        onOpenPreDazz = leave,
        onEditTags = { leave() },
    )

    override fun onStart() {
        super.onStart()
        AppPowerPolicy.refreshScreen(this)
        player.setLockPlayerVisible(true)
    }

    override fun onPause() {
        releaseKeys()
        player.flushListeningProgress()
        super.onPause()
    }

    override fun onStop() {
        player.setLockPlayerVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        AppPowerPolicy.refreshScreen(this)
        // USER_PRESENT can be missed while the task is being recreated.
        if (AppPowerPolicy.state.value.screenInteractive && keyguardManager?.isKeyguardLocked == false) finish()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(unlockedReceiver) }
        PlaybackOwner.detach(isChangingConfigurations)
        super.onDestroy()
    }

    private fun applyLockscreenWindowFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
            )
        }
    }

    private fun unlockOrDismiss() {
        val km = keyguardManager
        if (km != null && km.isKeyguardLocked) {
            km.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        finish()
                    }
                },
            )
        } else {
            finish()
        }
    }
}
