package app.dazzit.player.core.dsp

import java.util.Locale

// Delimit words and model numbers once per catalog revision. HD600 and HD 600
// are equivalent, but generation 2 must not match 12 or 20.
private val words = Regex("""\p{L}+|\p{N}+""")

private fun normalized(text: String): String = buildString {
    append(' ')
    for (word in words.findAll(text.lowercase(Locale.ROOT))) {
        append(word.value).append(' ')
    }
}

private fun SquigReviewerSite.searchName() = normalized("$displayName $subdomain")

private class SearchRow(val entry: SquigPhoneEntry, val reviewer: String) {
    val label = normalized(entry.displayLabel)
    val model = if (entry.suffix.isBlank()) label else normalized("${entry.brand} ${entry.model}")
}

private class ModelQuery(input: String) {
    private val phrase = normalized(input)
    private val terms = phrase.trim().split(' ').filter { it.isNotEmpty() }
    private val numbers = terms.filter { it.first().isDigit() }.map { " $it " }.toTypedArray()
    private val names = terms.filterNot { it.first().isDigit() }.map { " $it" }.toTypedArray()

    // Never borrow missing words from the reviewer or a generation number from
    // a fit, gain or channel suffix. A reviewer name can still be searched alone.
    fun matchesModel(row: SearchRow): Boolean =
        numbers.all { it in row.model } && names.all { it in row.label }

    fun matchesReviewer(row: SearchRow): Boolean =
        names.isNotEmpty() && names.all { it in row.reviewer } && numbers.all { it in row.reviewer }

    fun exact(row: SearchRow): Boolean = row.model == phrase || row.label == phrase
}

/** For one-pass callers that receive each reviewer's measurements separately. */
internal fun squigMatcher(query: String): (SquigPhoneEntry) -> Boolean {
    val filter = ModelQuery(query)
    return { entry ->
        val row = SearchRow(entry, entry.site.searchName())
        filter.matchesModel(row) || filter.matchesReviewer(row)
    }
}

/** Build off the main thread once, then reuse for every keystroke and both PEQ roles. */
internal class SquigSearch(entries: List<SquigPhoneEntry>) {
    private val rows: List<SearchRow>

    init {
        val reviewers = mutableMapOf<SquigReviewerSite, String>()
        rows = entries.map { entry ->
            SearchRow(entry, reviewers.getOrPut(entry.site) { entry.site.searchName() })
        }.sortedWith(compareBy<SearchRow> { it.label }.thenBy { it.reviewer }.thenBy { it.entry.uniqueId })
    }

    fun search(query: String): List<SquigPhoneEntry> {
        if (query.isBlank()) return rows.map { it.entry }
        val filter = ModelQuery(query)
        val exact = mutableListOf<SquigPhoneEntry>()
        val models = mutableListOf<SquigPhoneEntry>()
        val reviewers = mutableListOf<SquigPhoneEntry>()
        for (row in rows) {
            if (filter.matchesModel(row)) {
                if (filter.exact(row)) exact.add(row.entry) else models.add(row.entry)
            } else if (filter.matchesReviewer(row)) {
                reviewers.add(row.entry)
            }
        }
        exact.addAll(models)
        exact.addAll(reviewers)
        return exact
    }
}
