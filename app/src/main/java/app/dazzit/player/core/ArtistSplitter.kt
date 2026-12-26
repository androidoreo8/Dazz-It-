package app.dazzit.player.core

import java.util.Locale

/**
 * Clean-room multi-artist tag splitter for library indexing.
 * Splits credited artists on `;`, `/`, `feat.`, `ft.`, `featuring`, `&`, and `,`
 * while preserving known single-artist names that contain those delimiters.
 */
object ArtistSplitter {
    const val UNKNOWN_ARTIST = "Unknown Artist"

    private val PROTECTED_ARTISTS = listOf(
        "Crosby, Stills, Nash & Young",
        "The Good, the Bad & the Queen",
        "King Gizzard & the Lizard Wizard",
        "Tom Petty & the Heartbreakers",
        "Nick Cave & the Bad Seeds",
        "Bob Marley & the Wailers",
        "Joan Jett & the Blackhearts",
        "Gladys Knight & the Pips",
        "Daryl Hall & John Oates",
        "Siouxsie & the Banshees",
        "Crosby, Stills & Nash",
        "Emerson, Lake & Palmer",
        "Macklemore & Ryan Lewis",
        "Prince & the Revolution",
        "Huey Lewis & the News",
        "Hootie & the Blowfish",
        "Sly & the Family Stone",
        "Blood, Sweat & Tears",
        "Peter, Paul & Mary",
        "Tyler, the Creator",
        "Earth, Wind & Fire",
        "Toots & the Maytals",
        "Angus & Julia Stone",
        "Up, Bustle & Out",
        "Simon & Garfunkel",
        "Belle & Sebastian",
        "Ike & Tina Turner",
        "Mumford & Sons",
        "Above & Beyond",
        "Chase & Status",
        "Brooks & Dunn",
        "Hall & Oates",
        "Tegan & Sara",
        "Sonny & Cher",
        "Kool & the Gang",
        "Iron & Wine",
        "Oh, Sleeper",
        "Now, Now",
        "M/A/R/R/S",
        "S/S/S",
        "AC/DC",
    ).sortedByDescending { it.length }

    private val PROTECTED_ARTIST_REGEX = Regex(
        PROTECTED_ARTISTS.joinToString("|", prefix = """(?<![\p{L}\p{N}])(?:""", postfix = """)(?![\p{L}\p{N}])""") { name ->
            Regex.escape(name).replace(" ", """\E\s+\Q""")
        },
        RegexOption.IGNORE_CASE,
    )

    private const val FEAT_WORD = """(?:featuring(?=\s|$|\)|\])|(?:feat|ft)(?:\.|(?=\s|$|\)|\])))"""

    private val DELIMITER_REGEX = Regex(
        """\s*(?:([(\[])\s*\b$FEAT_WORD\s*|\b$FEAT_WORD|;|/|&|,(?!\s*(?:jr|sr|inc|ltd)(?![\p{L}\p{N}])))""" + """\s*""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Splits a raw artist credit string into deduplicated artist names in original order.
     * Case-insensitive deduplication keeps the first seen display casing.
     * Returns `listOf(UNKNOWN_ARTIST)` when input is null, blank, or yields no usable tokens.
     */
    fun split(raw: String?): List<String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return listOf(UNKNOWN_ARTIST)

        val protected = BooleanArray(text.length)
        for (match in PROTECTED_ARTIST_REGEX.findAll(text)) {
            for (i in match.range) protected[i] = true
        }

        val result = ArrayList<String>()
        val seen = HashSet<String>()
        val openClosers = ArrayDeque<Char>()
        var cursor = 0

        for (sep in DELIMITER_REGEX.findAll(text)) {
            if (sep.range.any { protected[it] }) continue
            val segment = stripUnmatchedTrailingCloser(text.substring(cursor, sep.range.first), openClosers)
            addIfUnique(segment, result, seen)
            val opened = sep.groupValues[1]
            if (opened.isNotEmpty()) {
                openClosers.addLast(if (opened == "(") ')' else ']')
            }
            cursor = sep.range.last + 1
        }

        val tail = stripUnmatchedTrailingCloser(text.substring(cursor), openClosers)
        addIfUnique(tail, result, seen)

        return if (result.isEmpty()) listOf(UNKNOWN_ARTIST) else result
    }

    private fun stripUnmatchedTrailingCloser(raw: String, openClosers: ArrayDeque<Char>): String {
        var text = raw.trim()
        while (openClosers.isNotEmpty() && text.endsWith(openClosers.last())) {
            val closer = openClosers.last()
            val opener = if (closer == ')') '(' else '['
            if (text.count { it == closer } <= text.count { it == opener }) break
            openClosers.removeLast()
            text = text.dropLast(1).trimEnd()
        }
        return text
    }

    private fun addIfUnique(candidate: String, out: MutableList<String>, seen: MutableSet<String>) {
        val cleaned = candidate.trim()
        if (cleaned.isEmpty()) return
        if (seen.add(cleaned.lowercase(Locale.ROOT))) {
            out.add(cleaned)
        }
    }
}
