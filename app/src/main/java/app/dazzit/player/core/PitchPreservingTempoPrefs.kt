package app.dazzit.player.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TempoConfig(
    val speed: Float = 1.0f,
    val pitchLocked: Boolean = true,
)

/**
 * Persistent pitch-preserving playback tempo configuration (0.5x – 2.0x).
 * Pitch lock keeps original vocal/instrument pitch while stretching or compressing tempo.
 */
object PitchPreservingTempoPrefs {
    private const val PREFS = "dazzit_tempo"
    private const val KEY_SPEED = "speed"
    private const val KEY_PITCH_LOCKED = "pitch_locked"

    private val _state = MutableStateFlow(TempoConfig())
    val state: StateFlow<TempoConfig> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    fun load(context: Context): TempoConfig {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val parsed = TempoConfig(
            speed = prefs.getFloat(KEY_SPEED, 1.0f).coerceIn(0.5f, 2.0f),
            pitchLocked = prefs.getBoolean(KEY_PITCH_LOCKED, true),
        )
        _state.value = parsed
        loaded = true
        return parsed
    }

    fun ensureLoaded(context: Context): TempoConfig =
        if (loaded) _state.value else load(context)

    fun save(context: Context, next: TempoConfig) {
        val clamped = next.copy(speed = next.speed.coerceIn(0.5f, 2.0f))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putFloat(KEY_SPEED, clamped.speed)
            putBoolean(KEY_PITCH_LOCKED, clamped.pitchLocked)
        }
        _state.value = clamped
        loaded = true
    }
}
