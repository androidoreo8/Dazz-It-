package app.dazzit.player

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.ProvidePlayerSurroundings
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme

/** Both windows use the same saved theme, icon contrast, motion and player inputs. */
@Composable
internal fun ComponentActivity.PlayerWindow(
    state: DazzitUiState,
    vm: DazzitViewModel,
    content: @Composable (DazzitMotionConfig) -> Unit,
) {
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
        ProvidePlayerSurroundings(state, vm) { content(motion) }
    }
}
