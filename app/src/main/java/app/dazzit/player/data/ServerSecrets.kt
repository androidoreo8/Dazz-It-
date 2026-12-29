package app.dazzit.player.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Sign-in data for music servers and network shares. It lives in files that Android backup skips.
 * The settings store only keeps a marker, which changes on every save so observers notice.
 */
internal class ServerSecrets(
    private val context: Context,
    private val openSecure: () -> SharedPreferences? = {
        SecurePrefsFactory.openWithoutReset(context, "dazzit_servers_secure")
    },
) {
    private val fallback by lazy { context.getSharedPreferences("dazzit_servers_private", Context.MODE_PRIVATE) }
    private var encrypted: SharedPreferences? = null

    private fun secure() = encrypted ?: openSecure()?.also { encrypted = it }

    private fun SharedPreferences.replace(key: String, value: String?) {
        val previous = getString(key, null)
        fun write(text: String?): Boolean {
            val editor = edit()
            if (text == null) editor.remove(key) else editor.putString(key, text)
            return editor.commit()
        }
        try {
            check(write(value)) { "Could not save the sign-in" }
        } catch (e: Exception) {
            // Android changes the in-memory value even when the disk write fails.
            runCatching { write(previous) }
            throw e
        }
    }

    private fun promote(store: SharedPreferences, key: String, pending: String) {
        store.replace(key, pending.takeUnless { it == EMPTY })
        fallback.replace(key, null)
    }

    /** Saves [json] and returns what may go into the settings store. */
    fun put(key: String, json: String): String = synchronized(lock) {
        val value = json.ifBlank { EMPTY }
        val store = secure()
        if (store == null) {
            // An empty list also records a sign-out while the encrypted copy is inaccessible.
            fallback.replace(key, value)
        } else {
            fallback.getString(key, null)?.let { promote(store, key, it) }
            store.replace(key, value.takeUnless { it == EMPTY })
            if (value == EMPTY) return@synchronized EMPTY
        }
        MARKER + System.nanoTime()
    }

    fun read(key: String, saved: String?): String = synchronized(lock) {
        if (saved == null || !isMarker(saved)) return@synchronized saved ?: EMPTY
        val pending = try { fallback.getString(key, null) } catch (_: Exception) { return@synchronized EMPTY }
        try {
            val store = secure() ?: return@synchronized pending ?: EMPTY
            if (pending != null) {
                promote(store, key, pending)
                pending
            } else store.getString(key, null) ?: EMPTY
        } catch (_: Exception) {
            encrypted = null
            pending ?: EMPTY
        }
    }

    companion object {
        private val lock = Any()
        private const val EMPTY = "[]"
        private const val MARKER = "secure:"
        fun isMarker(saved: String) = saved.startsWith(MARKER)
        fun mustMove(saved: String?) = !saved.isNullOrBlank() && saved != EMPTY && !isMarker(saved)
    }
}
