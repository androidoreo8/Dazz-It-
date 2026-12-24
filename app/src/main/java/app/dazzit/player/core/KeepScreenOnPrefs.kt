package app.dazzit.player.core

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.content.edit

/**
 * User-configurable prevent-sleep (keep screen on) rules.
 * All three default to `false` (off).
 */
data class KeepScreenOnRules(
    val preventSleepInPlayer: Boolean = false,
    val preventSleepInPlayerFullscreen: Boolean = false,
    val preventSleepInLyricsFullscreen: Boolean = false,
)

object KeepScreenOnPrefs {
    private const val PREFS_NAME = "dazzit_keep_screen_on_rules"

    fun load(context: Context): KeepScreenOnRules {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return KeepScreenOnRules(
            preventSleepInPlayer = p.getBoolean("keep_on_player", false),
            preventSleepInPlayerFullscreen = p.getBoolean("keep_on_player_fs", false),
            preventSleepInLyricsFullscreen = p.getBoolean("keep_on_lyrics_fs", false),
        )
    }

    fun save(context: Context, rules: KeepScreenOnRules) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean("keep_on_player", rules.preventSleepInPlayer)
            putBoolean("keep_on_player_fs", rules.preventSleepInPlayerFullscreen)
            putBoolean("keep_on_lyrics_fs", rules.preventSleepInLyricsFullscreen)
        }
    }
}

/**
 * Keeps the screen awake while [enabled] is true and cleanly restores the previous
 * `View.keepScreenOn` value when leaving composition or turning off.
 */
@Composable
fun KeepScreenOnEffect(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, enabled) {
        val prev = view.keepScreenOn
        if (enabled) view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = prev
        }
    }
}
