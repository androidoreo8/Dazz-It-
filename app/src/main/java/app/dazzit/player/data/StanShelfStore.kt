package app.dazzit.player.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.util.Locale

/**
 * Offline store for Stan Shelf (Favorite / Pinned Local Music artists).
 * Persisted in SharedPreferences and included in portable JSON backups.
 */
object StanShelfStore {
    private const val PREFS = "dazzit_stan_shelf"
    private const val KEY_ARTISTS = "pinned_artists_json"

    private val _artists = MutableStateFlow<Set<String>>(emptySet())
    val artistsFlow: StateFlow<Set<String>> = _artists.asStateFlow()
    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): Set<String> {
        if (loaded) return _artists.value
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ARTISTS, null)
        val parsed = decodeJson(raw)
        _artists.value = parsed
        loaded = true
        return parsed
    }

    fun isPinned(context: Context, artist: String): Boolean {
        val norm = normalize(artist)
        if (norm.isEmpty()) return false
        return ensureLoaded(context).any { normalize(it) == norm }
    }

    fun toggle(context: Context, artist: String): Boolean {
        val clean = artist.trim()
        val norm = normalize(clean)
        if (norm.isEmpty()) return false
        val current = ensureLoaded(context).toMutableSet()
        val existing = current.firstOrNull { normalize(it) == norm }
        val pinned = if (existing != null) {
            current.remove(existing)
            false
        } else {
            current.add(clean)
            true
        }
        persist(context, current)
        return pinned
    }

    fun exportJson(context: Context): String {
        val arr = JSONArray()
        ensureLoaded(context).sortedBy { it.lowercase(Locale.US) }.forEach { arr.put(it) }
        return arr.toString()
    }

    fun importJson(context: Context, rawJson: String?) {
        if (rawJson.isNullOrBlank()) return
        val incoming = decodeJson(rawJson)
        if (incoming.isEmpty()) return
        restore(context, incoming)
    }

    internal fun restore(context: Context, incoming: Set<String>) {
        val merged = (ensureLoaded(context) + incoming).map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy(::normalize).toSet()
        persist(context, merged, sync = true)
    }

    internal fun sync(context: Context, add: Set<String>, drop: Set<String>) {
        val gone = drop.mapTo(hashSetOf(), ::normalize)
        val next = (ensureLoaded(context).filterNot { normalize(it) in gone } + add).distinctBy(::normalize).toSet()
        persist(context, next, sync = true)
    }

    private fun persist(context: Context, set: Set<String>, sync: Boolean = false) {
        val arr = JSONArray()
        set.sortedBy { it.lowercase(Locale.US) }.forEach { arr.put(it) }
        val edit = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ARTISTS, arr.toString())
        if (sync) check(edit.commit()) else edit.apply()
        _artists.value = set.toSet()
        app.dazzit.player.sync.profileEdited()
        loaded = true
    }

    private fun decodeJson(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
        }.getOrDefault(emptySet())
    }

    private fun normalize(name: String): String = name.trim().lowercase(Locale.US)
}
