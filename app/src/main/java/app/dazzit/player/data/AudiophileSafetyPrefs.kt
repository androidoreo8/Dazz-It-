package app.dazzit.player.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import app.dazzit.player.core.dsp.Iso226LoudnessSettings
import app.dazzit.player.core.dsp.LookaheadLimiterSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val safetyPrefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Persistent opt-in store for ISO 226:2023 equal-loudness compensation in `dazzit_settings_v2`.
 * Off by default so existing playback and Bit-Perfect output stay untouched until enabled.
 */
object Iso226LoudnessPrefs {
    private val KEY_ENABLED = booleanPreferencesKey("iso226_loudness_enabled")
    private val KEY_REFERENCE_DB = floatPreferencesKey("iso226_loudness_reference_db")
    private val KEY_STRENGTH = floatPreferencesKey("iso226_loudness_strength")

    private val _state = MutableStateFlow(Iso226LoudnessSettings())
    val state: StateFlow<Iso226LoudnessSettings> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun ensureLoaded(context: Context): Iso226LoudnessSettings {
        if (loaded) return _state.value
        val prefs = context.applicationContext.dazzitDataStore.data.first()
        val settings = Iso226LoudnessSettings(
            enabled = prefs[KEY_ENABLED] ?: false,
            referenceDb = (prefs[KEY_REFERENCE_DB] ?: 80.0f).finiteOr(80.0f).coerceIn(65.0f, 90.0f),
            attenuationDb = 0.0f,
            strength = (prefs[KEY_STRENGTH] ?: 1.0f).finiteOr(1.0f).coerceIn(0.0f, 1.0f),
        )
        if (!loaded) {
            _state.value = settings
            loaded = true
        }
        return _state.value
    }

    fun update(context: Context, next: Iso226LoudnessSettings) {
        val clean = Iso226LoudnessSettings(
            enabled = next.enabled,
            referenceDb = next.referenceDb.finiteOr(80.0f).coerceIn(65.0f, 90.0f),
            attenuationDb = 0.0f,
            strength = next.strength.finiteOr(1.0f).coerceIn(0.0f, 1.0f),
        )
        loaded = true
        _state.value = clean
        val appCtx = context.applicationContext
        safetyPrefsScope.launch {
            runCatching {
                appCtx.dazzitDataStore.edit { prefs ->
                    prefs[KEY_ENABLED] = clean.enabled
                    prefs[KEY_REFERENCE_DB] = clean.referenceDb
                    prefs[KEY_STRENGTH] = clean.strength
                }
            }
        }
    }

    private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback
}

/**
 * Persistent opt-in store for the linked lookahead peak limiter in `dazzit_settings_v2`.
 * Off by default so existing playback and Bit-Perfect output stay untouched until enabled.
 */
object LookaheadLimiterPrefs {
    private val KEY_ENABLED = booleanPreferencesKey("lookahead_limiter_enabled")
    private val KEY_CEILING_DB = floatPreferencesKey("lookahead_limiter_ceiling_db")
    private val KEY_LOOKAHEAD_MS = floatPreferencesKey("lookahead_limiter_lookahead_ms")
    private val KEY_RELEASE_MS = floatPreferencesKey("lookahead_limiter_release_ms")

    private val _state = MutableStateFlow(LookaheadLimiterSettings())
    val state: StateFlow<LookaheadLimiterSettings> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun ensureLoaded(context: Context): LookaheadLimiterSettings {
        if (loaded) return _state.value
        val prefs = context.applicationContext.dazzitDataStore.data.first()
        val settings = LookaheadLimiterSettings(
            enabled = prefs[KEY_ENABLED] ?: false,
            ceilingDb = (prefs[KEY_CEILING_DB] ?: -0.5f).finiteOr(-0.5f).coerceIn(-6.0f, -0.1f),
            lookaheadMs = (prefs[KEY_LOOKAHEAD_MS] ?: 3.0f).finiteOr(3.0f).coerceIn(1.0f, 6.0f),
            releaseMs = (prefs[KEY_RELEASE_MS] ?: 80.0f).finiteOr(80.0f).coerceIn(20.0f, 300.0f),
        )
        if (!loaded) {
            _state.value = settings
            loaded = true
        }
        return _state.value
    }

    fun update(context: Context, next: LookaheadLimiterSettings) {
        val clean = LookaheadLimiterSettings(
            enabled = next.enabled,
            ceilingDb = next.ceilingDb.finiteOr(-0.5f).coerceIn(-6.0f, -0.1f),
            lookaheadMs = next.lookaheadMs.finiteOr(3.0f).coerceIn(1.0f, 6.0f),
            releaseMs = next.releaseMs.finiteOr(80.0f).coerceIn(20.0f, 300.0f),
        )
        loaded = true
        _state.value = clean
        val appCtx = context.applicationContext
        safetyPrefsScope.launch {
            runCatching {
                appCtx.dazzitDataStore.edit { prefs ->
                    prefs[KEY_ENABLED] = clean.enabled
                    prefs[KEY_CEILING_DB] = clean.ceilingDb
                    prefs[KEY_LOOKAHEAD_MS] = clean.lookaheadMs
                    prefs[KEY_RELEASE_MS] = clean.releaseMs
                }
            }
        }
    }

    private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback
}
