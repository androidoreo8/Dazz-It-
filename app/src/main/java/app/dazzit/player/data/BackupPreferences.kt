package app.dazzit.player.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import app.dazzit.player.core.BackupBundleCodec
import app.dazzit.player.core.BackupPreference

private val excludedKeys = setOf(
    "startup_volume_enabled", "startup_volume_percent",
    "subsonic_servers_json", "jellyfin_servers_json", "network_shares_json",
    "scrobble_config_json", "discord_presence_config_json", "addon_sources_json",
    "lyrics_providers_json", "allow_local_http_for_modules", "recent_searches_json",
    "verification_checklist_json", "playlist_cover_overrides_json", "custom_ui_sound_name",
    "impulse_name", "impulse_enabled", "tier_a_bit_perfect_enabled", "dsd_output_mode",
    "active_theme_pack_name", "previous_theme_snapshot_json", "liked_track_ids_json",
)
private val excludedFragments = listOf(
    "cookie", "token", "secret", "password", "session", "credential", "api_key", "auth",
    "permission", "_uri", "treeuri", "last_", "lastplayed", "lastposition", "checkpoint", "install", "seen", "snooz",
    "remind", "dac", "usb",
)

// These belong exclusively to Equalizer, including the older route-type bindings.
private val eqKeys = setOf(
    "auto_switch_eq_by_device", "device_eq_bindings_json", "graphic_eq_enabled",
    "graphic_eq_bands_json", "tone_enabled", "bass_db", "treble_db", "channel_balance",
    "pure_mode", "crossfeed", "dazzmosphere_json", "dither_mode", "dither_settings_json", "tuning_432_json", "tube_amp_json",
)

internal fun isPortableSetting(name: String): Boolean {
    val key = name.lowercase()
    return key !in excludedKeys && key !in eqKeys && excludedFragments.none { it in key }
}

/** Register the actual DataStore key types at declaration time, even on an empty install. */
internal open class BackupPreferenceSchema {
    private class Entry(val type: String, val write: (MutablePreferences, String) -> Unit)
    private val entries = mutableMapOf<String, Entry>()

    private fun <T : Any> register(key: Preferences.Key<T>, type: String, parse: (String) -> T?): Preferences.Key<T> {
        entries[key.name] = Entry(type) { prefs, text -> prefs[key] = requireNotNull(parse(text)) }
        return key
    }

    protected fun booleanPreferencesKey(name: String) =
        register(androidx.datastore.preferences.core.booleanPreferencesKey(name), "boolean", String::toBooleanStrictOrNull)
    protected fun intPreferencesKey(name: String) =
        register(androidx.datastore.preferences.core.intPreferencesKey(name), "int", String::toIntOrNull)
    protected fun longPreferencesKey(name: String) =
        register(androidx.datastore.preferences.core.longPreferencesKey(name), "long", String::toLongOrNull)
    protected fun floatPreferencesKey(name: String) =
        register(androidx.datastore.preferences.core.floatPreferencesKey(name), "float") { it.toFloatOrNull()?.takeIf(Float::isFinite) }
    protected fun stringPreferencesKey(name: String) =
        register(androidx.datastore.preferences.core.stringPreferencesKey(name), "string") { it }

    private fun allowed(key: String, eq: Boolean) = if (eq) key in eqKeys else isPortableSetting(key)

    fun snapshot(prefs: Preferences, eq: Boolean): Map<String, BackupPreference> = buildMap {
        for ((key, value) in prefs.asMap()) {
            val entry = this@BackupPreferenceSchema.entries[key.name] ?: continue
            if (!allowed(key.name, eq)) continue
            if (value is String && value.contains("content://", ignoreCase = true)) continue
            put(key.name, BackupPreference(entry.type, value.toString()))
        }
    }

    fun restore(prefs: MutablePreferences, values: Map<String, BackupPreference>, eq: Boolean): Boolean {
        var written = false
        for ((key, value) in values) {
            val entry = entries[key] ?: continue
            if (!allowed(key, eq)) continue
            require(entry.type == value.type && !value.value.contains("content://", ignoreCase = true))
            if (key.endsWith("_json") || key == "start_place") BackupBundleCodec.checkStructure(value.value)
            entry.write(prefs, value.value)
            written = true
        }
        return written
    }
}
