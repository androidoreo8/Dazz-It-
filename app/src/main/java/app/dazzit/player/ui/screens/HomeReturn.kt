package app.dazzit.player.ui.screens

/** One Home entry, one current source. Never put session or feed contents in saved state. */
internal class HomeReturn<T : Any>(private val create: () -> T) {
    private var source: List<Any?>? = null
    private var value: T? = null

    fun current(mode: Any, session: Any?, library: List<*>, saved: List<*>, scan: Long): T {
        val key = listOf(mode, session, library, saved, scan)
        if (source == key) value?.let { return it }
        source = key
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

    fun insertedSpeedDial(visible: Boolean): Boolean {
        val inserted = visible && !speedDial
        speedDial = visible
        return inserted
    }
}
