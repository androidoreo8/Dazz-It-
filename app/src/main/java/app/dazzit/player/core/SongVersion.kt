package app.dazzit.player.core

import app.dazzit.player.ui.LibraryTrack
import kotlin.math.abs

enum class SongVersionKind(val label: String, val meaning: String) {
    LIVE("Live", "Recorded in front of an audience or in a live session."),
    ACOUSTIC("Acoustic", "Played with acoustic or stripped-back instruments."),
    DEMO("Demo", "An early or unused recording."),
    COVER("Cover", "Someone else's song, played by this artist."),
    RERECORDED("Re-recorded", "The artist recorded the song again."),
    REMIX("Remix", "Rebuilt from the original recording."),
    INSTRUMENTAL("Instrumental", "The same song without the lead vocal."),
    KARAOKE("Karaoke", "A backing track to sing along to."),
    SPED_UP("Sped up", "The original played faster."),
    SLOWED("Slowed", "The original played slower."),
    EXTENDED("Extended", "A longer cut of the song."),
    SHORT_EDIT("Short edit", "A shorter cut, often made for radio."),
    REMASTER("Remaster", "The same recording with updated sound."),
    MONO("Mono", "The one-channel mix."),
}

/** What a song seems to be and the clues that say so. No clues usually means the normal studio recording. */
data class SongVersion(val kinds: List<SongVersionKind>, val reasons: List<String>) {
    val label: String get() = if (kinds.isEmpty()) "Probably studio" else kinds.joinToString(" · ") { it.label }
}

/** Reads the version from the names people give recordings. It never listens to the sound itself. */
object SongVersions {
    private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    // These only run on the extra part of a title, such as "(Live at Wembley)" or "- 2011 Remaster",
    // so "Live and Let Die" and "Cover Me" stay studio songs.
    private val inTitle = listOf(
        SongVersionKind.LIVE to words(
            """^live$|^live[ /,-]+(at|in|from|on|version|sessions?|recording|performance|take|edit|mix|acoustic|remaster\w*|\d{4}|bbc)\b""" +
                """|\blive$|\blive (version|session|recording|performance)\b|\bin concert\b|\bunplugged\b""" +
                """|\ben vivo\b|\bao vivo\b|\ben directo\b|\bdal vivo\b|ライブ|라이브""",
        ),
        SongVersionKind.ACOUSTIC to words("""\bacoustic\b|\bunplugged\b|\bstripped\b|\bacústic[oa]\b"""),
        SongVersionKind.DEMO to words("""\bdemo\b|\bouttake\b|\balternate (take|version)\b|\bearly version\b|\brehearsal\b"""),
        SongVersionKind.COVER to words("""\bcover$|\bcover(ed)? (by|version|of)\b|\btribute to\b"""),
        SongVersionKind.RERECORDED to words("""\bre-?recorded\b|\bre-?recording\b|\btaylor['’]s version\b"""),
        SongVersionKind.REMIX to words(
            """\bremix(ed)?\b|\brmx\b|\brework(ed)?\b|\bbootleg\b|\bmashup\b""" +
                """|^(?!.*\b(original|album|single|stereo|mono|radio|extended|live)\b).*\bmix$""",
        ),
        SongVersionKind.INSTRUMENTAL to words("""\binstrumental\b|\bwithout vocals?\b"""),
        SongVersionKind.KARAOKE to words("""\bkaraoke\b|\bbacking track\b|\boff vocal\b|カラオケ"""),
        SongVersionKind.SPED_UP to words("""\bspe?e?d up\b|\bnightcore\b"""),
        SongVersionKind.SLOWED to words("""\bslowed\b"""),
        SongVersionKind.EXTENDED to words("""\bextended\b|\blong version\b|\b12["”] (mix|version)\b"""),
        SongVersionKind.SHORT_EDIT to words("""\b(radio|single|short) (edit|version|mix)\b|\btv size\b|^edit$"""),
        SongVersionKind.REMASTER to words("""\bremaster(ed)?\b|リマスター"""),
        SongVersionKind.MONO to words("""\bmono\b"""),
    )

    private val inAlbum = listOf(
        SongVersionKind.LIVE to words(
            """\bunplugged\b|\bin concert\b|\blive (at|in|from|on)\b|[(\[]\s*live\b|[-:] live\b|^live$|\bao vivo\b|\ben vivo\b""",
        ),
        SongVersionKind.ACOUSTIC to words("""\bunplugged\b|\bacoustic\b"""),
        SongVersionKind.DEMO to words("""\bdemos\b"""),
        SongVersionKind.COVER to words("""\btribute to\b"""),
        SongVersionKind.REMIX to words("""\bremix(es|ed)?\b"""),
        SongVersionKind.INSTRUMENTAL to words("""\binstrumentals?\b"""),
        SongVersionKind.KARAOKE to words("""\bkaraoke\b"""),
        SongVersionKind.REMASTER to words("""[(\[][^)\]]*\bremaster(ed)?\b"""),
    )

    private val inGenre = mapOf(
        "live" to SongVersionKind.LIVE,
        "acoustic" to SongVersionKind.ACOUSTIC,
        "instrumental" to SongVersionKind.INSTRUMENTAL,
        "karaoke" to SongVersionKind.KARAOKE,
        "remix" to SongVersionKind.REMIX,
    )

    private val brackets = Regex("""[(\[]([^()\[\]]*)[)\]]""")
    private val dash = Regex("""\s[-–—]\s""")
    private val guests = Regex("""\s+(feat|ft)\.?\s.*$""", RegexOption.IGNORE_CASE)
    private val other = Regex("""[^\p{L}\p{N}]+""")

    fun describe(title: String, album: String = "", genres: List<String> = emptyList(), fileName: String = ""): SongVersion {
        val found = linkedMapOf<SongVersionKind, String>()
        for (part in extras(title)) for ((kind, pattern) in inTitle) {
            if (pattern.containsMatchIn(part)) found.putIfAbsent(kind, "The title says “$part”.")
        }
        for ((kind, pattern) in inAlbum) {
            if (pattern.containsMatchIn(album)) found.putIfAbsent(kind, "The album is called “${album.trim()}”.")
        }
        for (genre in genres) inGenre[genre.trim().lowercase()]?.let {
            found.putIfAbsent(it, "The genre is “${genre.trim()}”.")
        }
        val stem = fileName.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ')
        for (part in bracketed(stem)) for ((kind, pattern) in inTitle) {
            if (pattern.containsMatchIn(part)) found.putIfAbsent(kind, "The file name says “$part”.")
        }
        val kinds = found.keys.sortedBy { it.ordinal }
        return SongVersion(kinds, found.values.distinct().ifEmpty {
            listOf("Nothing in its title, album, genre or file name points to another version.")
        })
    }

    fun describe(track: LibraryTrack): SongVersion = describe(
        track.title, track.album, track.genres,
        if (track.uri?.scheme == "file") track.uri.lastPathSegment.orEmpty() else "",
    )

    /** The song's name without its version, used to line recordings of the same song up with each other. */
    fun songKey(title: String, artist: String): String {
        var name = title
        for (part in extras(title)) {
            if (inTitle.any { (_, pattern) -> pattern.containsMatchIn(part) }) name = name.replace(part, " ")
        }
        fun clean(text: String) = other.replace(guests.replace(text, "").lowercase(), " ").trim()
        val lead = artist.split(Regex(""",|&|;|/|\bfeat\.?\b|\bft\.?\b""", RegexOption.IGNORE_CASE)).first()
        return clean(lead) + "|" + clean(brackets.replace(name) { if (it.groupValues[1].isBlank()) " " else it.value })
    }

    /** Other recordings of this song in the library. Copies of the same version belong in Library health instead. */
    fun others(track: LibraryTrack, library: List<LibraryTrack>): List<Pair<LibraryTrack, SongVersion>> {
        val key = songKey(track.title, track.artist)
        if (key.startsWith("|") || key.endsWith("|")) return emptyList()
        val mine = describe(track).kinds
        return library.asSequence()
            .filter { it.id != track.id && !it.isReferenceTone && songKey(it.title, it.artist) == key }
            .map { it to describe(it) }
            .filter { (song, version) -> version.kinds != mine || abs(song.durationMs - track.durationMs) > 15_000L }
            .distinctBy { (song, version) -> Triple(version.kinds, song.album.lowercase(), song.durationMs / 5_000L) }
            .take(20)
            .toList()
    }

    private fun extras(title: String): List<String> {
        val outside = brackets.replace(title, " ")
        val after = dash.split(outside).drop(1).map { it.trim() }
        return bracketed(title) + after.filter { it.isNotEmpty() }
    }

    private fun bracketed(text: String): List<String> =
        brackets.findAll(text).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()
}
