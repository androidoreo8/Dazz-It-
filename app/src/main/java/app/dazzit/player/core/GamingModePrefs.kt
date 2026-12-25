package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class GamingModeConfig(
    val enabled: Boolean = false,
    val musicDuckPercent: Int = 25,
    val bypassDspInGame: Boolean = true,
    val enableDeepPerfMode: Boolean = true,
    val onlyWhenPlayingInBackground: Boolean = true,
    val triggerPackages: Set<String> = emptySet(),
    val savedPlayAlongside: Boolean? = null,
    val savedVolume: Float? = null,
)

/**
 * Persistent Gaming Mode configuration with auto-restore state & per-app background trigger list.
 * Designed for button-crowded competitive games (e.g., Valorant Mobile):
 * - Keeps game SFX & team comms clear with an optional music mix level
 * - Optionally bypasses heavy DSP and enables Deep Performance Mode for stable FPS
 * - Per-app triggers ONLY fire when Dazz It! is actively playing in the background
 */
object GamingModePrefs {
    private const val PREFS = "dazzit_gaming_mode"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_DUCK_PCT = "music_duck_percent"
    private const val KEY_BYPASS_DSP = "bypass_dsp_in_game"
    private const val KEY_DEEP_PERF = "enable_deep_perf_mode"
    private const val KEY_ONLY_BG_PLAYING = "only_when_playing_in_bg"
    private const val KEY_TRIGGER_PKGS = "trigger_packages"
    private const val KEY_SAVED_ALONGSIDE = "saved_play_alongside"
    private const val KEY_SAVED_VOL = "saved_volume"

    const val VALORANT_MOBILE_PKG = "com.riotgames.valorantmobile"

    private val _state = MutableStateFlow(GamingModeConfig())
    val state: StateFlow<GamingModeConfig> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): GamingModeConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val savedAlongside = if (prefs.contains(KEY_SAVED_ALONGSIDE)) prefs.getBoolean(KEY_SAVED_ALONGSIDE, false) else null
        val savedVol = if (prefs.contains(KEY_SAVED_VOL)) prefs.getFloat(KEY_SAVED_VOL, 1f) else null
        val parsed = GamingModeConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            musicDuckPercent = prefs.getInt(KEY_DUCK_PCT, 25).coerceIn(0, 100),
            bypassDspInGame = prefs.getBoolean(KEY_BYPASS_DSP, true),
            enableDeepPerfMode = prefs.getBoolean(KEY_DEEP_PERF, true),
            onlyWhenPlayingInBackground = prefs.getBoolean(KEY_ONLY_BG_PLAYING, true),
            triggerPackages = prefs.getStringSet(KEY_TRIGGER_PKGS, emptySet())?.toSet().orEmpty(),
            savedPlayAlongside = savedAlongside,
            savedVolume = savedVol,
        )
        _state.value = parsed
        loaded = true
        return parsed
    }

    fun ensureLoaded(context: Context): GamingModeConfig =
        if (loaded) _state.value else load(context)

    fun save(context: Context, next: GamingModeConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_ENABLED, next.enabled)
            putInt(KEY_DUCK_PCT, next.musicDuckPercent.coerceIn(0, 100))
            putBoolean(KEY_BYPASS_DSP, next.bypassDspInGame)
            putBoolean(KEY_DEEP_PERF, next.enableDeepPerfMode)
            putBoolean(KEY_ONLY_BG_PLAYING, next.onlyWhenPlayingInBackground)
            putStringSet(KEY_TRIGGER_PKGS, next.triggerPackages)
            if (next.savedPlayAlongside != null) putBoolean(KEY_SAVED_ALONGSIDE, next.savedPlayAlongside)
            else remove(KEY_SAVED_ALONGSIDE)
            if (next.savedVolume != null) putFloat(KEY_SAVED_VOL, next.savedVolume)
            else remove(KEY_SAVED_VOL)
        }
        _state.value = next
        loaded = true
    }

    fun update(context: Context, transform: (GamingModeConfig) -> GamingModeConfig) {
        save(context, transform(ensureLoaded(context)))
    }

    /**
     * Returns true if Gaming Mode should auto-activate for [foregroundPackage].
     * Strictly refuses to trigger when Dazz It! is paused/idle if [onlyWhenPlayingInBackground] is on.
     */
    fun shouldAutoTriggerFor(
        config: GamingModeConfig,
        foregroundPackage: String?,
        isActivelyPlayingInBackground: Boolean,
    ): Boolean {
        if (foregroundPackage.isNullOrBlank()) return false
        if (config.onlyWhenPlayingInBackground && !isActivelyPlayingInBackground) return false
        return config.triggerPackages.any { it.equals(foregroundPackage, ignoreCase = true) }
    }
}
