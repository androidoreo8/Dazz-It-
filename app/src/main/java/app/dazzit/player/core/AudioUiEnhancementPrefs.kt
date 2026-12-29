package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import app.dazzit.player.data.SurfaceFinish
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

val GLASS_VOLUME_HUD_FINISHES: List<SurfaceFinish> = listOf(
    SurfaceFinish.LIQUID,
    SurfaceFinish.TRANSLUCENT,
    SurfaceFinish.ACRYLIC,
    SurfaceFinish.FROST,
    SurfaceFinish.PRISM,
)

fun resolveVolumeHudFinish(
    overrideFinish: SurfaceFinish?,
    appFinish: SurfaceFinish,
): SurfaceFinish = when {
    overrideFinish != null && overrideFinish in GLASS_VOLUME_HUD_FINISHES -> overrideFinish
    appFinish in GLASS_VOLUME_HUD_FINISHES -> appFinish
    else -> SurfaceFinish.TRANSLUCENT
}

internal fun parseVolumeHudFinish(raw: String?): SurfaceFinish? =
    raw?.let { name -> SurfaceFinish.entries.firstOrNull { it.name == name && it in GLASS_VOLUME_HUD_FINISHES } }

enum class HeadphoneJackOverride(val label: String) {
    AUTO("Auto"),
    JACK("Jack"),
    SPEAKER("Speaker"),
}

data class AudioUiEnhancementSettings(
    val fitArtworkNoCrop: Boolean = false,
    val dragOnlyVolumeSliders: Boolean = true,
    val customVolumeHudEnabled: Boolean = true,
    val volumeHudFinish: SurfaceFinish? = null,
    val seekbarVolumeDragDistancePx: Float = 620f,
    val seekbarVolumeSensitivity: Float = 1.0f,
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
    private const val KEY_CUSTOM_VOL_HUD = "custom_volume_hud_enabled"
    private const val KEY_VOL_HUD_FINISH = "volume_hud_finish"
    private const val KEY_SEEKBAR_VOL_DIST = "seekbar_vol_drag_distance_px"
    private const val KEY_SEEKBAR_VOL_SENS = "seekbar_vol_sensitivity"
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
        val volFinish = parseVolumeHudFinish(prefs.getString(KEY_VOL_HUD_FINISH, null))
        val parsed = AudioUiEnhancementSettings(
            fitArtworkNoCrop = prefs.getBoolean(KEY_FIT_ARTWORK, false),
            dragOnlyVolumeSliders = prefs.getBoolean(KEY_DRAG_ONLY_VOL, true),
            customVolumeHudEnabled = prefs.getBoolean(KEY_CUSTOM_VOL_HUD, true),
            volumeHudFinish = volFinish,
            seekbarVolumeDragDistancePx = prefs.getFloat(KEY_SEEKBAR_VOL_DIST, 620f).coerceIn(260f, 1400f),
            seekbarVolumeSensitivity = prefs.getFloat(KEY_SEEKBAR_VOL_SENS, 1.0f).coerceIn(0.25f, 2.0f),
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
        val validFinish = next.volumeHudFinish?.takeIf { it in GLASS_VOLUME_HUD_FINISHES }
        val sanitized = next.copy(volumeHudFinish = validFinish)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_FIT_ARTWORK, sanitized.fitArtworkNoCrop)
            putBoolean(KEY_DRAG_ONLY_VOL, sanitized.dragOnlyVolumeSliders)
            putBoolean(KEY_CUSTOM_VOL_HUD, sanitized.customVolumeHudEnabled)
            if (validFinish != null) {
                putString(KEY_VOL_HUD_FINISH, validFinish.name)
            } else {
                remove(KEY_VOL_HUD_FINISH)
            }
            putFloat(KEY_SEEKBAR_VOL_DIST, sanitized.seekbarVolumeDragDistancePx.coerceIn(260f, 1400f))
            putFloat(KEY_SEEKBAR_VOL_SENS, sanitized.seekbarVolumeSensitivity.coerceIn(0.25f, 2.0f))
            putString(KEY_JACK_OVERRIDE, sanitized.headphoneJackOverride.name)
            putBoolean(KEY_MQA_REPORTING, sanitized.mqaPassthroughReporting)
            putBoolean(KEY_QOBUZ_ENABLED, sanitized.qobuzEnabled)
            putString(KEY_QOBUZ_TOKEN, sanitized.qobuzAuthToken.trim())
            putBoolean(KEY_TIDAL_ENABLED, sanitized.tidalEnabled)
            putString(KEY_TIDAL_TOKEN, sanitized.tidalAccessToken.trim())
            putString(KEY_SEREIN_URL, sanitized.sereinManifestUrl.trim())
        }
        _state.value = sanitized
        loaded = true
    }

    fun update(context: Context, transform: (AudioUiEnhancementSettings) -> AudioUiEnhancementSettings) {
        val current = ensureLoaded(context)
        save(context, transform(current))
    }
}
