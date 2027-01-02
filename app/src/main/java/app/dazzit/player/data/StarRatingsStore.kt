package app.dazzit.player.data

import android.content.Context
import app.dazzit.player.ui.LibraryTrack
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Load once on IO before observing ratings or exporting a backup. Zero is represented by absence. */
object StarRatingsStore {
    private val state = MutableStateFlow<Map<String, Float>>(emptyMap())
    val ratings: StateFlow<Map<String, Float>> = state.asStateFlow()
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
    fun ensureLoaded(context: Context): Map<String, Float> {
        if (!loaded) {
            state.value = buildMap {
                for ((id, value) in preferences(context).all) {
                    if (id.isNotBlank()) storedRating(value)?.let { put(id, it) }
                }
            }
            loaded = true
        }
        return state.value
    }

    internal fun nearestQuarter(value: Float): Float? =
        if (value in 0f..5f) (value * 4).roundToInt() / 4f else null

    // Preferences may contain whole stars (Int) and quarter stars (Float) side by side.
    internal fun storedRating(value: Any?): Float? = when (value) {
        is Int -> value.toFloat()
        is Float -> value
        else -> null
    }?.let(::nearestQuarter)?.takeIf { it > 0f }

    fun ratingOf(trackId: String): Float = state.value[trackId.trim()] ?: 0f

    internal fun afterTap(current: Float, stars: Int): Float =
        if (current == stars.toFloat()) 0f else stars.coerceIn(0, 5).toFloat()

    @Synchronized
    fun setRating(context: Context, trackId: String, stars: Float) {
        val id = trackId.trim()
        if (id.isEmpty()) return
        val next = nearestQuarter(stars) ?: return
        val current = ensureLoaded(context)
        if ((current[id] ?: 0f) == next) return
        val editor = preferences(context).edit()
        if (next == 0f) editor.remove(id) else editor.putFloat(id, next)
        editor.apply()
        state.value = if (next == 0f) current - id else current + (id to next)
        app.dazzit.player.sync.profileEdited()
    }

    fun exportJson(): String = encodeRatings(state.value)

    internal fun encodeRatings(ratings: Map<String, Float>): String = Json.encodeToString(ratings)

    // Decode the entire backup before editing preferences. A malformed replacement must never wipe ratings.
    internal fun decodeRatings(json: String): Map<String, Float>? {
        val values = try {
            Json.decodeFromString<Map<String, Float>>(json)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return validateRatings(values)
    }

    internal fun validateRatings(values: Map<String, Float>): Map<String, Float>? =
        buildMap {
            for ((id, stars) in values) {
                if (id.isBlank()) return null
                put(id.trim(), nearestQuarter(stars) ?: return null)
            }
        }

    internal fun mergeRatings(current: Map<String, Float>, incoming: Map<String, Float>, merge: Boolean) =
        buildMap {
            if (merge) putAll(current)
            for ((id, stars) in incoming) {
                if (stars == 0f) remove(id) else put(id, stars)
            }
        }

    /** Returns the number of rated tracks in the import. Explicit zeros also clear entries when merging. */
    fun importJson(context: Context, json: String, merge: Boolean): Int {
        val incoming = decodeRatings(json) ?: return 0
        return restore(context, incoming, merge)
    }

    @Synchronized
    internal fun restore(context: Context, incoming: Map<String, Float>, merge: Boolean, durable: Boolean = false): Int {
        val next = mergeRatings(ensureLoaded(context), incoming, merge)
        val editor = preferences(context).edit()
        editor.clear()
        next.forEach { (id, stars) -> editor.putFloat(id, stars) }
        if (durable) check(editor.commit()) else editor.apply()
        state.value = next
        app.dazzit.player.sync.profileEdited()
        return incoming.values.count { it > 0 }
    }
}
