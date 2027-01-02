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
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.core.content.ContextCompat
import app.dazzit.player.applyPreferredRefreshRate
import app.dazzit.player.hardware.PlaybackOwner
import app.dazzit.player.ui.components.AppUiShellHost
import app.dazzit.player.ui.components.NowPlayingDeckHost
import app.dazzit.player.ui.components.ProvidePlayerSurroundings
import app.dazzit.player.ui.hig.LocalUnlockFirst
import app.dazzit.player.ui.screens.LocalPlayerExtraActions
import app.dazzit.player.ui.screens.PlayerExtraActions
import app.dazzit.player.ui.screens.PlayerControls
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import app.dazzit.player.withPerformance

/**
 * The player chosen in Player UI settings, shown over the lock screen.
 * Playback works while locked. Anything that opens a file, a menu or another screen asks for the unlock first.
 */
class LockscreenPlayerActivity : ComponentActivity() {

    private val player by lazy { PlaybackOwner.player(application) }
    private val keyguardManager by lazy { getSystemService(KeyguardManager::class.java) }
    private var isKeyguardLocked by mutableStateOf(true)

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
        isKeyguardLocked = keyguardManager?.isKeyguardLocked != false
        ContextCompat.registerReceiver(
            this,
            unlockedReceiver,
            IntentFilter(Intent.ACTION_USER_PRESENT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        setContent {
            val power by AppPowerPolicy.state.collectAsState()
            if (!power.screenInteractive || !power.lockscreenVisible) return@setContent
            val live by player.uiState.collectAsState()
            val performance by PlayerControls.performance(this@LockscreenPlayerActivity)
            val uiState = remember(live, performance) { live.withPerformance(performance) }
            LaunchedEffect(uiState.settings.displayRefreshRateTarget) {
                applyPreferredRefreshRate(this@LockscreenPlayerActivity, uiState.settings.displayRefreshRateTarget)
            }
            val motion = remember(uiState.settings.animationsEnabled, uiState.settings.animationSpeed) {
                DazzitMotionConfig(
                    enabled = uiState.settings.animationsEnabled,
                    speed = uiState.settings.animationSpeed,
                )
            }
            val leave = remember { { unlockOrDismiss() } }
            BackHandler(onBack = leave)
            DazzitTheme(
                darkTheme = uiState.settings.darkTheme,
                xmbColorTheme = uiState.settings.xmbColorTheme,
                customAccent = uiState.settings.customAccent,
                motionConfig = motion,
                onUiSoundTick = player::playUiNavigationTick,
                onPlayerUiSfx = player::playPlayerUiSfx,
            ) {
                ProvidePlayerSurroundings(uiState, player) {
                    CompositionLocalProvider(
                        LocalUnlockFirst provides if (isKeyguardLocked) leave else null,
                        LocalPlayerExtraActions provides remember { lockedActions(leave) },
                    ) {
                        ProvideDazzitAdaptive {
                            AppUiShellHost(
                                activeShell = uiState.settings.appUiShell,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.background)
                                    .testTag("lockscreen_player"),
                            ) {
                                NowPlayingDeckHost(
                                    uiState = uiState,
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
                    }
                }
            }
        }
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
        isKeyguardLocked = keyguardManager?.isKeyguardLocked != false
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
