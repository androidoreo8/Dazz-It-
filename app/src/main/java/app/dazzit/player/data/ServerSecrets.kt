package app.dazzit.player.data

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.ConcurrentHashMap

/**
 * Sign-in data for music servers and network shares. It lives in files that Android backup skips.
 * The settings store only keeps a marker, which changes on every save so observers notice.
 */
internal class ServerSecrets(private val context: Context) {
    private val known = ConcurrentHashMap<String, String>()

    private val store: SharedPreferences by lazy {
        // Some players ship a broken Keystore. Their copy stays private to the app and out of backups.
        SecurePrefsFactory.openOrNull(context, "dazzit_servers_secure")
            ?: context.getSharedPreferences("dazzit_servers_private", Context.MODE_PRIVATE)
    }

    /** Saves [json] and returns what may go into the settings store. */
    fun put(key: String, json: String): String {
        if (json.isBlank() || json == EMPTY) {
            store.edit().remove(key).commit()
            known[key] = EMPTY
            return EMPTY
        }
        check(store.edit().putString(key, json).commit()) { "Could not save the sign-in" }
        known[key] = json
        return MARKER + System.nanoTime()
    }

    /** The value behind [saved]. Older versions stored the sign-in itself, so that is returned as it is. */
    fun read(key: String, saved: String?): String = when {
        saved == null -> EMPTY
        !isMarker(saved) -> saved
        else -> known.getOrPut(key) { runCatching { store.getString(key, null) }.getOrNull() ?: EMPTY }
    }

    companion object {
        private const val EMPTY = "[]"
        private const val MARKER = "secure:"
        fun isMarker(saved: String) = saved.startsWith(MARKER)
        fun mustMove(saved: String?) = !saved.isNullOrBlank() && saved != EMPTY && !isMarker(saved)
    }
}
