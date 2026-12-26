package app.dazzit.player.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
data class DacUsbPreference(
    val directModeEnabled: Boolean = true,
    val forceSoftwareVolume: Boolean = false,
    val lastVolumeFraction: Float? = null,
) {
    fun normalized(): DacUsbPreference = copy(
        lastVolumeFraction = PerDacUsbPrefs.clampVolume(lastVolumeFraction),
    )
}

/**
 * Per-DAC USB playback preferences keyed by stable device identity
 * (`vendorId:productId:serialOrName`).
 *
 * Serialization and map helpers are pure Kotlin and testable on the JVM
 * without Android framework dependencies.
 */
object PerDacUsbPrefs {
    const val PREFS_NAME = "dazzit_per_dac_usb_prefs"
    const val KEY_PREFS_JSON = "per_dac_usb_prefs_json"

    private const val FALLBACK_SUFFIX = "default"
    private val whitespaceRegex = Regex("\\s+")

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    /**
     * Builds a normalized stable key in the form `vvvv:pppp:serialOrName`.
     * Uses lowercase 4-digit hex VID/PID so colons inside serial/name cannot collide
     * with another device's VID/PID prefix.
     */
    fun deviceKey(
        vendorId: Int,
        productId: Int,
        serial: String? = null,
        deviceName: String? = null,
    ): String {
        val vid = vendorId and 0xFFFF
        val pid = productId and 0xFFFF
        val suffix = normalizeToken(serial)
            .takeUnless { it.isEmpty() || it == "unknown" }
            ?: normalizeToken(deviceName).ifEmpty { FALLBACK_SUFFIX }
        return String.format(Locale.US, "%04x:%04x:%s", vid, pid, suffix)
    }

    /** Clamps finite values to `0f..1f`; maps `null`, `NaN`, and infinities to `null`. */
    fun clampVolume(fraction: Float?): Float? {
        if (fraction == null || !fraction.isFinite()) return null
        return fraction.coerceIn(0f, 1f)
    }

    fun encodeJson(entries: Map<String, DacUsbPreference>): String {
        val clean = linkedMapOf<String, DacUsbPreference>()
        entries.entries
            .mapNotNull { (rawKey, pref) ->
                val key = normalizeKey(rawKey)
                if (key.isEmpty()) null else key to pref.normalized()
            }
            .sortedBy { it.first }
            .forEach { (key, pref) -> clean[key] = pref }
        return json.encodeToString(clean)
    }

    fun decodeJson(raw: String?): Map<String, DacUsbPreference> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val decoded = json.decodeFromString<Map<String, DacUsbPreference>>(raw)
            buildMap {
                decoded.forEach { (rawKey, pref) ->
                    val key = normalizeKey(rawKey)
                    if (key.isNotEmpty()) put(key, pref.normalized())
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun get(entries: Map<String, DacUsbPreference>, key: String): DacUsbPreference {
        val cleanKey = normalizeKey(key)
        if (cleanKey.isEmpty()) return DacUsbPreference()
        return entries[cleanKey]?.normalized() ?: DacUsbPreference()
    }

    fun put(
        entries: Map<String, DacUsbPreference>,
        key: String,
        pref: DacUsbPreference,
    ): Map<String, DacUsbPreference> {
        val cleanKey = normalizeKey(key)
        if (cleanKey.isEmpty()) return entries
        return entries + (cleanKey to pref.normalized())
    }

    fun remove(entries: Map<String, DacUsbPreference>, key: String): Map<String, DacUsbPreference> {
        val cleanKey = normalizeKey(key)
        if (cleanKey.isEmpty()) return entries
        return entries - cleanKey
    }

    fun loadAll(context: Context): Map<String, DacUsbPreference> = loadAll(prefs(context))

    fun loadAll(prefs: SharedPreferences): Map<String, DacUsbPreference> =
        decodeJson(prefs.getString(KEY_PREFS_JSON, null))

    fun get(context: Context, key: String): DacUsbPreference = get(loadAll(context), key)

    fun save(context: Context, key: String, pref: DacUsbPreference) =
        save(prefs(context), key, pref)

    fun save(prefs: SharedPreferences, key: String, pref: DacUsbPreference) {
        val updated = put(loadAll(prefs), key, pref)
        prefs.edit().putString(KEY_PREFS_JSON, encodeJson(updated)).apply()
    }

    fun remove(context: Context, key: String) = remove(prefs(context), key)

    fun remove(prefs: SharedPreferences, key: String) {
        val updated = remove(loadAll(prefs), key)
        prefs.edit().putString(KEY_PREFS_JSON, encodeJson(updated)).apply()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun normalizeKey(raw: String): String = raw.trim().lowercase(Locale.US)

    private fun normalizeToken(raw: String?): String =
        raw?.trim()?.replace(whitespaceRegex, " ")?.lowercase(Locale.US).orEmpty()
}
