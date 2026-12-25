package app.dazzit.player.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists track IDs / video IDs whose streams were confirmed unavailable after checking
 * primary, local, and enabled addon sources. Used to exclude dead streams from Library/Search
 * while showing "?" artwork + "Missing from all fetched sources" inside synced online playlists.
 */
object UnavailableTracksStore {
    private const val PREFS = "dazzit_unavailable_tracks_prefs"
    private const val KEY_IDS = "unavailable_ids"

    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_IDS, emptySet())
                ?.toSet()
                .orEmpty()
            _ids.value = stored
            loaded = true
        }
    }

    fun isUnavailable(trackId: String?, videoId: String? = null): Boolean {
        val cur = _ids.value
        if (cur.isEmpty()) return false
        return (trackId != null && trackId in cur) || (videoId != null && videoId in cur)
    }

    fun markUnavailable(context: Context, trackId: String, videoId: String? = null) {
        ensureLoaded(context)
        val next = buildSet {
            addAll(_ids.value)
            if (trackId.isNotBlank()) add(trackId)
            if (!videoId.isNullOrBlank()) add(videoId)
        }
        _ids.value = next
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_IDS, next)
            .apply()
    }

    fun clearAvailable(context: Context, trackId: String, videoId: String? = null) {
        ensureLoaded(context)
        val cur = _ids.value
        if (trackId !in cur && (videoId == null || videoId !in cur)) return
        val next = cur.filterNot { it == trackId || (videoId != null && it == videoId) }.toSet()
        _ids.value = next
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_IDS, next)
            .apply()
    }
}
