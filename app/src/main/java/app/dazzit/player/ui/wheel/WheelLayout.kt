package app.dazzit.player.ui.wheel

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.dap.F20
import app.dazzit.player.dap.WHEEL_LAYOUT
import app.dazzit.player.dap.dapPrefs
import app.dazzit.player.dap.wheelLayoutOn

/** Follows the DAP settings and the screen size. */
@Composable
internal fun rememberWheelLayoutOn(): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) { context.dapPrefs() }
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changes++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val screen = LocalConfiguration.current
    return remember(changes, screen.screenWidthDp, screen.screenHeightDp) {
        wheelLayoutOn(
            prefs.getString(WHEEL_LAYOUT, null), prefs.getBoolean(F20, false),
            screen.screenWidthDp, screen.screenHeightDp,
        )
    }
}
