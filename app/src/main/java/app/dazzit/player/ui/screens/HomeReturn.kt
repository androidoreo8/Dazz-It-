package app.dazzit.player.ui.screens

/**
 * What makes Home's loaded feed a different feed: the chosen source and the signed-in account.
 * The library is deliberately not here. Playing a song saves it and changes those lists, and
 * local rows already follow them live.
 */
internal data class HomeSource(val mode: Any, val account: Any?)

/** One Home entry, one current source. Never put session or feed contents in saved state. */
internal class HomeReturn<T : Any>(private val create: () -> T) {
    private var source: HomeSource? = null
    private var value: T? = null

    /** [account] must stay the same while the same person is signed in, even if the session is copied. */
    fun current(mode: Any, account: Any?): T {
        val next = HomeSource(mode, account)
        if (source == next) value?.let { return it }
        source = next
        return create().also { value = it }
    }
}

/** A new composition is not a refresh, a page turn or a newly inserted row. */
internal class HomeRequests {
    private var completed: Pair<String, Int>? = null
    private var consumed = 0
    private var lastPage: Pair<Int, Int>? = null
    private var speedDial = false
    var anchor = 0 to 0
        private set

    fun leave(index: Int, offset: Int) { anchor = index to offset }

    fun needsLoad(revision: Pair<String, Int>) = completed != revision
    fun complete(revision: Pair<String, Int>) { completed = revision }

    fun pageChanged(page: Int, size: Int): Boolean {
        val next = page to size
        if (lastPage == next) return false
        lastPage = next
        return size > 0 && page >= size - 2
    }

    // The composition owns the fetch. Leaving Home can cancel it before any rows arrive.
    fun needsMore(nonce: Int) = nonce > consumed

    fun completeMore(nonce: Int) {
        consumed = maxOf(consumed, nonce)
    }

    private var shownSearch: Pair<String, Int>? = null
    private var beforeSearch: Pair<Int, Int>? = null

    /** Where Home should jump: the top for a new search, the old spot once it is cleared. */
    fun searchScroll(query: String, reload: Int, index: Int, offset: Int): Pair<Int, Int>? {
        if (query.isBlank()) {
            shownSearch = null
            return beforeSearch.also { beforeSearch = null }
        }
        val next = query to reload
        if (shownSearch == next) return null
        if (shownSearch == null) beforeSearch = index to offset
        shownSearch = next
        return 0 to 0
    }

    fun insertedSpeedDial(visible: Boolean): Boolean {
        val inserted = visible && !speedDial
        speedDial = visible
        return inserted
    }
}
