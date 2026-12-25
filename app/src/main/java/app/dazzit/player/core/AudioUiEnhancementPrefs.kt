package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HeadphoneJackOverride(val label: String) {
    AUTO("Auto"),
    JACK("Jack"),
    SPEAKER("Speaker"),
}

data class AudioUiEnhancementSettings(
    val fitArtworkNoCrop: Boolean = false,
    val dragOnlyVolumeSliders: Boolean = false,
    val headphoneJackOverride: HeadphoneJackOverride = HeadphoneJackOverride.AUTO,
    val mqaPassthroughReporting: Boolean = false,
    val qobuzEnabled: Boolean = false,
    val qobuzAuthToken: String = "",
    val tidalEnabled: Boolean = false,
    val tidalAccessToken: String = "",
    val sereinManifestUrl: String = "",
)

/**
 * Shared persistent preferences + live StateFlow for ReChord-parity toggles:
 * - Fit Artwork (ContentScale.Fit, no crop)
 * - Drag-Only Volume Sliders
 * - Headphone Jack Route Override (Auto / Jack / Speaker)
 * - MQA Passthrough Reporting
 * - Direct Qobuz Hi-Res Streaming
 */
object AudioUiEnhancementPrefs {
    private const val PREFS = "dazzit_audio_ui_enhancements"
    private const val KEY_FIT_ARTWORK = "fit_artwork_no_crop"
    private const val KEY_DRAG_ONLY_VOL = "drag_only_volume_sliders"
    private const val KEY_JACK_OVERRIDE = "headphone_jack_override"
    private const val KEY_MQA_REPORTING = "mqa_passthrough_reporting"
    private const val KEY_QOBUZ_ENABLED = "qobuz_enabled"
    private const val KEY_QOBUZ_TOKEN = "qobuz_auth_token"
    private const val KEY_TIDAL_ENABLED = "tidal_enabled"
    private const val KEY_TIDAL_TOKEN = "tidal_access_token"
    private const val KEY_SEREIN_URL = "serein_manifest_url"

    private val _state = MutableStateFlow(AudioUiEnhancementSettings())
    val state: StateFlow<AudioUiEnhancementSettings> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): AudioUiEnhancementSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val jackName = prefs.getString(KEY_JACK_OVERRIDE, HeadphoneJackOverride.AUTO.name)
        val jack = HeadphoneJackOverride.entries.firstOrNull { it.name == jackName } ?: HeadphoneJackOverride.AUTO
        val parsed = AudioUiEnhancementSettings(
            fitArtworkNoCrop = prefs.getBoolean(KEY_FIT_ARTWORK, false),
            dragOnlyVolumeSliders = prefs.getBoolean(KEY_DRAG_ONLY_VOL, false),
            headphoneJackOverride = jack,
            mqaPassthroughReporting = prefs.getBoolean(KEY_MQA_REPORTING, false),
            qobuzEnabled = prefs.getBoolean(KEY_QOBUZ_ENABLED, false),
            qobuzAuthToken = prefs.getString(KEY_QOBUZ_TOKEN, "").orEmpty(),
            tidalEnabled = prefs.getBoolean(KEY_TIDAL_ENABLED, false),
            tidalAccessToken = prefs.getString(KEY_TIDAL_TOKEN, "").orEmpty(),
            sereinManifestUrl = prefs.getString(KEY_SEREIN_URL, "").orEmpty(),
        )
        _state.value = parsed
        loaded = true
        return parsed
    }

    fun ensureLoaded(context: Context): AudioUiEnhancementSettings =
        if (loaded) _state.value else load(context)

    fun save(context: Context, next: AudioUiEnhancementSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_FIT_ARTWORK, next.fitArtworkNoCrop)
            putBoolean(KEY_DRAG_ONLY_VOL, next.dragOnlyVolumeSliders)
            putString(KEY_JACK_OVERRIDE, next.headphoneJackOverride.name)
            putBoolean(KEY_MQA_REPORTING, next.mqaPassthroughReporting)
            putBoolean(KEY_QOBUZ_ENABLED, next.qobuzEnabled)
            putString(KEY_QOBUZ_TOKEN, next.qobuzAuthToken.trim())
            putBoolean(KEY_TIDAL_ENABLED, next.tidalEnabled)
            putString(KEY_TIDAL_TOKEN, next.tidalAccessToken.trim())
            putString(KEY_SEREIN_URL, next.sereinManifestUrl.trim())
        }
        _state.value = next
        loaded = true
    }

    fun update(context: Context, transform: (AudioUiEnhancementSettings) -> AudioUiEnhancementSettings) {
        val current = ensureLoaded(context)
        save(context, transform(current))
    }
}
