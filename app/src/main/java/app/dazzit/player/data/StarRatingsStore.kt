package app.dazzit.player.data

import android.content.Context
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Load once on IO before observing ratings or exporting a backup. Zero is represented by absence. */
object StarRatingsStore {
    private val state = MutableStateFlow<Map<String, Int>>(emptyMap())
    val ratings: StateFlow<Map<String, Int>> = state.asStateFlow()
    private var loaded = false

    fun trackKey(track: LibraryTrack): String = track.id.trim().ifEmpty {
        trackKey("", track.uri?.toString(), track.title, track.artist)
    }

    fun trackKey(trackId: String, path: String? = null, title: String = "", artist: String = ""): String {
        if (trackId.isNotBlank()) return trackId.trim()
        if (!path.isNullOrBlank()) return "path:${path.trim()}"
        if (title.isBlank()) return ""
        val name = title.trim().lowercase()
        return "tags:${name.length}:$name:${artist.trim().lowercase()}"
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("dazzit_star_ratings", Context.MODE_PRIVATE)

    @Synchronized
    fun ensureLoaded(context: Context): Map<String, Int> {
        if (!loaded) {
            state.value = buildMap {
                for ((id, value) in preferences(context).all) {
                    if (id.isNotBlank() && value is Int && value > 0) put(id, value.coerceAtMost(5))
                }
            }
            loaded = true
        }
        return state.value
    }

    fun ratingOf(trackId: String): Int = state.value[trackId.trim()] ?: 0

    internal fun afterTap(current: Int, stars: Int): Int =
        if (current == stars) 0 else stars.coerceIn(0, 5)

    @Synchronized
    fun setRating(context: Context, trackId: String, stars: Int) {
        val id = trackId.trim()
        if (id.isEmpty()) return
        val current = ensureLoaded(context)
        val next = afterTap(current[id] ?: 0, stars)
        if (next == 0 && id !in current) return
        val editor = preferences(context).edit()
        if (next == 0) editor.remove(id) else editor.putInt(id, next)
        editor.apply()
        state.value = if (next == 0) current - id else current + (id to next)
    }

    fun exportJson(): String = encodeRatings(state.value)

    internal fun encodeRatings(ratings: Map<String, Int>): String = Json.encodeToString(ratings)

    // Decode the entire backup before editing preferences. A malformed replacement must never wipe ratings.
    internal fun decodeRatings(json: String): Map<String, Int>? {
        val values = try {
            Json.decodeFromString<Map<String, Int>>(json)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return buildMap {
            for ((id, stars) in values) {
                if (id.isBlank()) return null
                put(id.trim(), stars.coerceIn(0, 5))
            }
        }
    }

    internal fun mergeRatings(current: Map<String, Int>, incoming: Map<String, Int>, merge: Boolean) =
        buildMap {
            if (merge) putAll(current)
            for ((id, stars) in incoming) {
                if (stars == 0) remove(id) else put(id, stars)
            }
        }

    /** Returns the number of rated tracks in the import. Explicit zeros also clear entries when merging. */
    @Synchronized
    fun importJson(context: Context, json: String, merge: Boolean): Int {
        val incoming = decodeRatings(json) ?: return 0
        val next = mergeRatings(ensureLoaded(context), incoming, merge)
        val editor = preferences(context).edit()
        editor.clear()
        next.forEach { (id, stars) -> editor.putInt(id, stars) }
        editor.apply()
        state.value = next
        return incoming.values.count { it > 0 }
    }
}
