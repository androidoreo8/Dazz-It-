package app.dazzit.player

import android.os.Build
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.dazzit.player.dap.BindDapWindow
import app.dazzit.player.dap.DapControls
import app.dazzit.player.dap.DapWindow
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.AppUiShellHost
import app.dazzit.player.ui.components.ProvidePlayerSurroundings
import app.dazzit.player.ui.components.StatusBarScrim
import app.dazzit.player.ui.theme.LocalUiSizeMode
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme

/** Focus and held keys belong to one window. Each player decides which actions it permits. */
abstract class PlayerActivity : ComponentActivity() {
    internal val wheelLayout = mutableStateOf(false)
    internal val dapControls by lazy {
        DapControls(this).also { controls -> controls.wheelLayout = { wheelLayout.value } }
    }
    internal val dapKeys = mutableStateOf(false)
    internal val dapWindows = mutableMapOf<View, DapWindow>()
    internal var mainDapWindow: DapWindow? = null

    internal abstract fun routeDap(surface: DapWindow, event: KeyEvent): Boolean
}

/** Both windows use the same saved theme, icon contrast, motion and player inputs. */
@Composable
internal fun PlayerActivity.PlayerWindow(
    state: DazzitUiState,
    vm: DazzitViewModel,
    modifier: Modifier = Modifier,
    content: @Composable (DazzitMotionConfig, @Composable () -> Unit) -> Unit,
) {
    BindDapWindow()
    val settings = state.settings
    LaunchedEffect(settings.hideStatusBar, settings.darkTheme) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !settings.darkTheme
        controller.isAppearanceLightNavigationBars = !settings.darkTheme
        if (Build.VERSION.SDK_INT >= 29) window.isStatusBarContrastEnforced = false
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (settings.hideStatusBar) controller.hide(WindowInsetsCompat.Type.statusBars())
        else controller.show(WindowInsetsCompat.Type.statusBars())
    }
    val motion = remember(settings.animationsEnabled, settings.animationSpeed) {
        DazzitMotionConfig(enabled = settings.animationsEnabled, speed = settings.animationSpeed)
    }
    DazzitTheme(
        darkTheme = settings.darkTheme,
        xmbColorTheme = settings.xmbColorTheme,
        customAccent = settings.customAccent,
        motionConfig = motion,
        onUiSoundTick = vm::playUiNavigationTick,
        onPlayerUiSfx = vm::playPlayerUiSfx,
    ) {
        ProvidePlayerSurroundings(state, vm) {
            ProvideDazzitAdaptive {
                CompositionLocalProvider(LocalUiSizeMode provides settings.uiSizeMode) {
                    AppUiShellHost(activeShell = settings.appUiShell, modifier = modifier) {
                        // Both hosts draw the scrim above artwork and below window overlays.
                        content(motion) { StatusBarScrim(settings.darkTheme) }
                    }
                }
            }
        }
    }
}
