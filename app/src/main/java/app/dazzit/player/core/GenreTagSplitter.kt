package app.dazzit.player.core

/**
 * Clean-room multi-value genre tag splitter.
 * Splits common separators (`;`, `/`, `|`, `,`, `\\`, `\u0000`) while preserving
 * compound genres like "R&B", "Rock & Roll", "Lo-Fi", or "Hip-Hop".
 */
object GenreTagSplitter {
    private val SEPARATORS = Regex("""\s*(?:;|/|\||,|\\\\|\u0000)\s*""")

    fun split(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        raw.split(SEPARATORS).forEach { part ->
            val cleaned = part.trim()
            if (cleaned.isNotEmpty()) {
                val key = cleaned.lowercase()
                if (seen.none { it.lowercase() == key }) {
                    seen.add(cleaned)
                }
            }
        }
        return seen.toList()
    }
}
