package app.dazzit.player.data

import android.content.Context
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.extractTrackFolderSegments
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class LibraryFilterQuery(
    val minStars: Float = 0f,
    val onlyLossless: Boolean = false,
    val onlyHiRes: Boolean = false,
    val onlyDsd: Boolean = false,
    val onlyLiked: Boolean = false,
    val codecs: Set<String> = emptySet(),
    val minSampleRateHz: Int = 0,
    val artistContains: String = "",
    val albumContains: String = "",
    val folderContains: String = "",
    val textContains: String = "",
    val excludeUnavailable: Boolean = false,
) {
    internal fun normalized() = copy(
        minStars = StarRatingsStore.nearestQuarter(minStars.coerceIn(0f, 5f)) ?: 0f,
        codecs = codecs.mapNotNullTo(linkedSetOf()) { it.trim().uppercase().ifEmpty { null } },
        minSampleRateHz = minSampleRateHz.coerceAtLeast(0),
        artistContains = artistContains.trim(),
        albumContains = albumContains.trim(),
        folderContains = folderContains.trim(),
        textContains = textContains.trim(),
    )
}

@Serializable
data class SavedLibraryView(
    val id: String,
    val name: String,
    val query: LibraryFilterQuery,
    val createdAtMs: Long,
)

val starterLibraryViews = listOf(
    SavedLibraryView("top", "Top Rated (4★+)", LibraryFilterQuery(minStars = 4f), 0L),
    SavedLibraryView("hires", "Hi-Res Lossless", LibraryFilterQuery(onlyHiRes = true, onlyLossless = true), 0L),
    SavedLibraryView("favorites", "Favorites & 5★", LibraryFilterQuery(onlyLiked = true, minStars = 5f), 0L),
)

/** All active filters must match. Within the codec picker, any selected format qualifies. */
fun filterTracks(
    tracks: List<LibraryTrack>,
    query: LibraryFilterQuery,
    ratings: Map<String, Float>,
    likedIds: Set<String>,
    unavailableIds: Set<String> = emptySet(),
): List<LibraryTrack> {
    val q = query.normalized()
    if (q == LibraryFilterQuery()) return tracks
    return tracks.filter { track ->
        val codec = track.codec
        val format = track.format
        (!q.excludeUnavailable || (!track.streamUnavailable && track.id !in unavailableIds)) &&
            (!q.onlyLiked || track.id in likedIds) &&
            (q.minStars == 0f || (ratings[StarRatingsStore.trackKey(track)] ?: 0f) >= q.minStars) &&
            (!q.onlyLossless || codec.isLossless()) &&
            (!q.onlyDsd || codec.isDsd()) &&
            (!q.onlyHiRes || format.sampleRate > 48_000 || format.bitDepth >= 24 || codec.isDsd()) &&
            (q.minSampleRateHz == 0 || format.sampleRate >= q.minSampleRateHz) &&
            (q.codecs.isEmpty() || codec.name in q.codecs || (codec.isDsd() && "DSD" in q.codecs)) &&
            (q.artistContains.isEmpty() || track.artist.contains(q.artistContains, true) ||
                track.albumArtist.contains(q.artistContains, true)) &&
            (q.albumContains.isEmpty() || track.album.contains(q.albumContains, true)) &&
            (q.textContains.isEmpty() || track.title.contains(q.textContains, true) ||
                track.artist.contains(q.textContains, true) || track.albumArtist.contains(q.textContains, true) ||
                track.album.contains(q.textContains, true) || track.genres.any { it.contains(q.textContains, true) }) &&
            (q.folderContains.isEmpty() || extractTrackFolderSegments(track).joinToString("/")
                .contains(q.folderContains, true))
    }
}

/** User views only. The built-in suggestions never enter the user's preferences. */
object LibrarySavedViewsStore {
    private const val KEY = "views"
    private val json = Json { ignoreUnknownKeys = true }
    private val state = MutableStateFlow<List<SavedLibraryView>>(emptyList())
    val views: StateFlow<List<SavedLibraryView>> = state.asStateFlow()
    private var loaded = false

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("dazzit_library_saved_views", Context.MODE_PRIVATE)

    internal fun encodeViews(views: List<SavedLibraryView>): String = json.encodeToString(views)

    internal fun decodeViews(raw: String): List<SavedLibraryView> =
        runCatching { json.decodeFromString<List<SavedLibraryView>>(raw) }.getOrElse { emptyList() }

    @Synchronized
    fun ensureLoaded(context: Context): List<SavedLibraryView> {
        if (!loaded) {
            val raw = preferences(context).getString(KEY, null)
            state.value = if (raw.isNullOrEmpty()) emptyList() else decodeViews(raw)
            loaded = true
        }
        return state.value
    }

    @Synchronized
    fun create(context: Context, name: String, query: LibraryFilterQuery): SavedLibraryView {
        require(name.isNotBlank())
        val current = ensureLoaded(context)
        val view = SavedLibraryView(UUID.randomUUID().toString(), name.trim(), query.normalized(), System.currentTimeMillis())
        persist(context, listOf(view) + current)
        return view
    }

    fun rename(context: Context, id: String, name: String): Boolean =
        name.isNotBlank() && change(context, id) { it.copy(name = name.trim()) }

    fun update(context: Context, id: String, query: LibraryFilterQuery): Boolean =
        change(context, id) { it.copy(query = query.normalized()) }

    fun delete(context: Context, id: String): Boolean = change(context, id) { null }

    @Synchronized
    private fun change(context: Context, id: String, edit: (SavedLibraryView) -> SavedLibraryView?): Boolean {
        val current = ensureLoaded(context)
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return false
        val edited = edit(current[index])
        val next = current.toMutableList()
        if (edited == null) next.removeAt(index) else next[index] = edited
        persist(context, next)
        return true
    }

    private fun persist(context: Context, next: List<SavedLibraryView>) {
        preferences(context).edit().putString(KEY, encodeViews(next)).apply()
        state.value = next
    }
}
