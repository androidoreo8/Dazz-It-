package app.dazzit.player.core

import app.dazzit.player.ui.LibraryTrack

enum class PlaylistSortOption(val label: String) {
    MANUAL("Manual"),
    TITLE("Title"),
    ARTIST("Artist"),
    ADDED_DATE("Date added"),
    RELEASE_DATE("Release date"),
    DURATION("Duration"),
}

/**
 * Pure, deterministic playlist track sorter supporting manual order and metadata sorts.
 * Missing, blank, or non-positive values sort last in both directions, with case-insensitive
 * ascending title tie-breaking (reusing [ReleaseDateSort] for release dates).
 */
object PlaylistSorter {
    fun sort(
        tracks: List<LibraryTrack>,
        option: PlaylistSortOption,
        ascending: Boolean = true,
        releaseDateById: Map<String, String?> = emptyMap(),
    ): List<LibraryTrack> = sortBy(
        items = tracks,
        option = option,
        ascending = ascending,
        title = LibraryTrack::title,
        artist = LibraryTrack::artist,
        addedAtMs = LibraryTrack::addedAtMs,
        releaseDate = { releaseDateById[it.id] },
        durationMs = LibraryTrack::durationMs,
    )

    fun <T> sortBy(
        items: List<T>,
        option: PlaylistSortOption,
        ascending: Boolean = true,
        title: (T) -> String,
        artist: (T) -> String? = { null },
        addedAtMs: (T) -> Long? = { null },
        releaseDate: (T) -> String? = { null },
        durationMs: (T) -> Long? = { null },
    ): List<T> {
        if (items.size <= 1) return items.toList()
        val descending = !ascending
        val comparator: Comparator<T> = when (option) {
            PlaylistSortOption.MANUAL -> return if (ascending) items.toList() else items.reversed()
            PlaylistSortOption.TITLE -> Comparator { a, b ->
                compareTextMissingLast(title(a), title(b), descending)
            }
            PlaylistSortOption.ARTIST -> Comparator { a, b ->
                val cmp = compareTextMissingLast(artist(a), artist(b), descending)
                if (cmp != 0) cmp else compareTextMissingLast(title(a), title(b), descending = false)
            }
            PlaylistSortOption.ADDED_DATE -> Comparator { a, b ->
                val cmp = comparePositiveLongMissingLast(addedAtMs(a), addedAtMs(b), descending)
                if (cmp != 0) cmp else compareTextMissingLast(title(a), title(b), descending = false)
            }
            PlaylistSortOption.RELEASE_DATE -> if (descending) {
                ReleaseDateSort.descendingComparator(releaseDate, title)
            } else {
                ReleaseDateSort.ascendingComparator(releaseDate, title)
            }
            PlaylistSortOption.DURATION -> Comparator { a, b ->
                val cmp = comparePositiveLongMissingLast(durationMs(a), durationMs(b), descending)
                if (cmp != 0) cmp else compareTextMissingLast(title(a), title(b), descending = false)
            }
        }
        return items.sortedWith(comparator)
    }

    private fun compareTextMissingLast(
        a: String?,
        b: String?,
        descending: Boolean,
    ): Int {
        val cleanA = a?.trim()?.takeIf { it.isNotEmpty() }
        val cleanB = b?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            cleanA == null && cleanB == null -> 0
            cleanA == null -> 1
            cleanB == null -> -1
            descending -> cleanB.compareTo(cleanA, ignoreCase = true)
            else -> cleanA.compareTo(cleanB, ignoreCase = true)
        }
    }

    private fun comparePositiveLongMissingLast(
        a: Long?,
        b: Long?,
        descending: Boolean,
    ): Int {
        val validA = a?.takeIf { it > 0L }
        val validB = b?.takeIf { it > 0L }
        return when {
            validA == null && validB == null -> 0
            validA == null -> 1
            validB == null -> -1
            descending -> validB.compareTo(validA)
            else -> validA.compareTo(validB)
        }
    }
}
