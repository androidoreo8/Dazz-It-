package app.dazzit.player.core

import app.dazzit.player.data.ListeningStatsData

/**
 * Normalizes a song's `(title, artist)` into a canonical duplicate-matching key.
 * Strips common release qualifiers like `(Remastered)`, `(Single Version)`, `[Live]`,
 * punctuation, and extra whitespace so local files, streamed tracks, and alternate
 * album editions can share a combined play count while keeping isolated per-file counts.
 */
object CanonicalSongMatcher {
    private val qualifierRegex = Regex(
        pattern = """\s*[\(\[][^)\]]*(remaster|single|album|version|edit|radio|bonus|deluxe|explicit|clean|mono|stereo|live|acoustic|demo|instrumental)[^)\]]*[\)\]]""",
        option = RegexOption.IGNORE_CASE,
    )
    private val nonAlnumRegex = Regex("""[^\p{L}\p{N}]+""")

    fun normalizePart(raw: String): String {
        val stripped = qualifierRegex.replace(raw, " ")
        return nonAlnumRegex.replace(stripped.lowercase(), " ").trim()
    }

    fun canonicalKey(title: String, artist: String): String {
        val t = normalizePart(title)
        val a = normalizePart(artist)
        return "$a::$t"
    }

    fun isolatedPlayCount(stats: ListeningStatsData, trackId: String): Int =
        stats.tracks[trackId]?.plays ?: 0

    fun combinedPlayCount(stats: ListeningStatsData, title: String, artist: String): Int {
        val target = canonicalKey(title, artist)
        if (target == "::") return 0
        return stats.tracks.values
            .filter { canonicalKey(it.title, it.artist) == target }
            .sumOf { it.plays }
    }
}
