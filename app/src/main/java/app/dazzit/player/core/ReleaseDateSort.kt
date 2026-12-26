package app.dazzit.player.core

/**
 * Parses release-date tags into sortable `YYYYMMDD` keys and builds comparators
 * that keep undated items last in both directions with title tie-breaking.
 */
object ReleaseDateSort {
    private val DATE_REGEX = Regex(
        """^(\d{4})(?:-(\d{2})(?:-(\d{2})(?:[Tt ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?(?:[Zz]|[+-]\d{2}:?\d{2})?|[Zz])?)?)?$"""
    )

    /**
     * Parses `YYYY-MM-DD`, `YYYY-MM`, `YYYY`, or `YYYY-MM-DD` with an ISO timestamp
     * into a `YYYYMMDD` integer key, filling missing month/day with `00`.
     * Returns `null` for null, blank, or invalid date strings.
     */
    fun parseSortKey(raw: String?): Int? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = DATE_REGEX.matchEntire(text) ?: return null

        val year = match.groupValues[1].toInt()
        if (year !in 1000..9999) return null

        val monthText = match.groupValues[2]
        val month = if (monthText.isEmpty()) 0 else monthText.toInt()
        if (monthText.isNotEmpty() && month !in 1..12) return null

        val dayText = match.groupValues[3]
        val day = if (dayText.isEmpty()) 0 else dayText.toInt()
        if (dayText.isNotEmpty() && day !in 1..daysInMonth(year, month)) return null

        val hourText = match.groupValues[4]
        if (hourText.isNotEmpty()) {
            val hour = hourText.toInt()
            val minute = match.groupValues[5].toInt()
            val second = match.groupValues[6].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        }

        return year * 10_000 + month * 100 + day
    }

    fun <T> ascendingComparator(
        releaseDate: (T) -> String?,
        title: (T) -> String,
    ): Comparator<T> = buildComparator(releaseDate, title, descending = false)

    fun <T> descendingComparator(
        releaseDate: (T) -> String?,
        title: (T) -> String,
    ): Comparator<T> = buildComparator(releaseDate, title, descending = true)

    private fun <T> buildComparator(
        releaseDate: (T) -> String?,
        title: (T) -> String,
        descending: Boolean,
    ): Comparator<T> = Comparator { a, b ->
        val keyA = parseSortKey(releaseDate(a))
        val keyB = parseSortKey(releaseDate(b))
        val dateCmp = when {
            keyA == null && keyB == null -> 0
            keyA == null -> 1
            keyB == null -> -1
            descending -> keyB.compareTo(keyA)
            else -> keyA.compareTo(keyB)
        }
        if (dateCmp != 0) dateCmp else title(a).compareTo(title(b), ignoreCase = true)
    }

    private fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
        else -> 0
    }
}
