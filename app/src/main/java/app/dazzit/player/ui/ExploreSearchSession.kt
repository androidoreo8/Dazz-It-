package app.dazzit.player.ui

import app.dazzit.player.stream.YoutubeArtistResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class ExploreSearchSessionState(
    val draft: String = "",
    val activeQuery: String = "",
    val primaryArtist: YoutubeArtistResult? = null,
    val remoteResults: List<LibraryTrack> = emptyList(),
    val isSearching: Boolean = false,
    val resultCache: Map<String, List<LibraryTrack>> = emptyMap(),
    val artistCache: Map<String, YoutubeArtistResult?> = emptyMap(),
    val firstVisibleItemIndex: Int = 0,
    val firstVisibleItemScrollOffset: Int = 0,
    val lastConsumedInitialQuery: String? = null,
)

/**
 * The query an Explore page must load as it appears, or null to leave the session alone.
 * A page adopts its route query once, so Back from an artist or album changes nothing.
 * [savedQuery] brings the search back only when the process, and the session with it, was lost.
 */
internal fun exploreEntryQuery(
    adopted: Boolean,
    routeQuery: String,
    savedQuery: String,
    session: ExploreSearchSessionState,
): String? {
    if (!adopted) return routeQuery
    val lost = session.activeQuery.isBlank() && session.draft.isBlank() && session.lastConsumedInitialQuery == null
    return savedQuery.takeIf { lost && it.isNotBlank() }
}

/**
 * ViewModel-owned persistent session holder for [ExploreSearchScreen].
 *
 * Preserves draft text, active query, loaded remote results, and list scroll offset
 * across forward navigation to Artist/Album/Radio detail pages and backstack return.
 */
class ExploreSearchSessionController(
    private val maxCachedQueries: Int = 24,
) {
    private val _state = MutableStateFlow(ExploreSearchSessionState())
    val state: StateFlow<ExploreSearchSessionState> = _state.asStateFlow()

    private fun cacheKey(query: String): String = query.trim().lowercase(Locale.US)

    /**
     * Adopts a newly opened page's [initialQuery]. The caller decides, through [exploreEntryQuery],
     * that the page is new; Back to an existing page never reaches here.
     *
     * @return the normalized query string if a network fetch is needed, or null if satisfied
     *         immediately from memory/cache or blank.
     */
    fun adoptInitialQuery(initialQuery: String): String? {
        val clean = initialQuery.trim()
        val current = _state.value
        if (clean.isBlank()) {
            return null
        }
        if (clean.equals(current.activeQuery, ignoreCase = true) && current.remoteResults.isNotEmpty()) {
            _state.update { it.copy(lastConsumedInitialQuery = clean) }
            return null
        }
        val key = cacheKey(clean)
        val cached = current.resultCache[key]
        if (cached != null && cached.isNotEmpty()) {
            _state.update {
                it.copy(
                    draft = clean,
                    activeQuery = clean,
                    primaryArtist = current.artistCache[key],
                    remoteResults = cached,
                    isSearching = false,
                    firstVisibleItemIndex = 0,
                    firstVisibleItemScrollOffset = 0,
                    lastConsumedInitialQuery = clean,
                )
            }
            return null
        }
        _state.update {
            it.copy(
                draft = clean,
                activeQuery = clean,
                primaryArtist = null,
                remoteResults = emptyList(),
                isSearching = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                lastConsumedInitialQuery = clean,
            )
        }
        return clean
    }

    fun updateDraft(draft: String) {
        _state.update { it.copy(draft = draft) }
    }

    /**
     * Submits a user-entered search query. Returns the query to fetch if not cached,
     * or null when empty or served directly from [ExploreSearchSessionState.resultCache].
     */
    fun submitQuery(raw: String, forceRefresh: Boolean = false): String? {
        val clean = raw.trim()
        if (clean.isBlank()) {
            clearSearch()
            return null
        }
        val current = _state.value
        val key = cacheKey(clean)
        val cached = if (forceRefresh) null else current.resultCache[key]
        if (cached != null && cached.isNotEmpty()) {
            _state.update {
                it.copy(
                    draft = clean,
                    activeQuery = clean,
                    primaryArtist = current.artistCache[key],
                    remoteResults = cached,
                    isSearching = false,
                    firstVisibleItemIndex = 0,
                    firstVisibleItemScrollOffset = 0,
                )
            }
            return null
        }
        _state.update {
            it.copy(
                draft = clean,
                activeQuery = clean,
                primaryArtist = null,
                remoteResults = emptyList(),
                isSearching = true,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
            )
        }
        return clean
    }

    fun recordRemoteResults(
        query: String,
        results: List<LibraryTrack>,
        primaryArtist: YoutubeArtistResult? = null,
    ) {
        val clean = query.trim()
        val key = cacheKey(clean)
        _state.update { current ->
            val shouldCache = results.isNotEmpty() || primaryArtist != null
            val updatedCache = if (shouldCache) {
                LinkedHashMap<String, List<LibraryTrack>>(current.resultCache).apply {
                    remove(key)
                    put(key, results)
                    while (size > maxCachedQueries) {
                        val oldest = keys.firstOrNull() ?: break
                        remove(oldest)
                    }
                }
            } else {
                current.resultCache
            }
            val updatedArtistCache = if (shouldCache) {
                LinkedHashMap<String, YoutubeArtistResult?>(current.artistCache).apply {
                    remove(key)
                    put(key, primaryArtist)
                    while (size > maxCachedQueries) {
                        val oldest = keys.firstOrNull() ?: break
                        remove(oldest)
                    }
                }
            } else {
                current.artistCache
            }
            val stillMatches = current.activeQuery.equals(clean, ignoreCase = true)
            current.copy(
                resultCache = updatedCache,
                artistCache = updatedArtistCache,
                primaryArtist = if (stillMatches) primaryArtist else current.primaryArtist,
                remoteResults = if (stillMatches) results else current.remoteResults,
                isSearching = if (stillMatches) false else current.isSearching,
            )
        }
    }

    fun markSearchFailed(query: String) {
        val clean = query.trim()
        _state.update { current ->
            if (current.activeQuery.equals(clean, ignoreCase = true)) {
                current.copy(isSearching = false)
            } else {
                current
            }
        }
    }

    fun updateScrollPosition(firstVisibleItemIndex: Int, firstVisibleItemScrollOffset: Int) {
        val idx = firstVisibleItemIndex.coerceAtLeast(0)
        val off = firstVisibleItemScrollOffset.coerceAtLeast(0)
        _state.update { current ->
            if (current.firstVisibleItemIndex == idx && current.firstVisibleItemScrollOffset == off) {
                current
            } else {
                current.copy(
                    firstVisibleItemIndex = idx,
                    firstVisibleItemScrollOffset = off,
                )
            }
        }
    }

    fun clearSearch() {
        _state.update { current ->
            current.copy(
                draft = "",
                activeQuery = "",
                primaryArtist = null,
                remoteResults = emptyList(),
                isSearching = false,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 0,
                lastConsumedInitialQuery = "",
            )
        }
    }
}
