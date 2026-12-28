package app.dazzit.player.stream

import android.content.Context
import app.dazzit.player.ui.LibraryTrack
import kotlin.math.abs

private val punctuation = Regex("[^\\p{L}\\p{N}]+")
private val versions = Regex("\\b(live|karaoke|cover|instrumental|remix|acoustic|sped up|slowed|nightcore)\\b")
private fun String.key() = lowercase().replace(punctuation, " ").trim()

private val youtubeId = Regex("[A-Za-z0-9_-]{11}")

/** Keep the source ID so retry, playlist edits and saved matches still refer to the same song. */
internal fun recoveryDownloadTarget(source: LibraryTrack, savedId: String?): LibraryTrack {
    if (savedId == null || !youtubeId.matches(savedId) || source.isReferenceTone) return source
    return source.copy(videoId = savedId, uri = null, streamUnavailable = false)
}

internal fun LibraryTrack.needsMatch(unavailable: Set<String>, savedId: String?): Boolean =
    (videoId != null || id.startsWith("spotify:")) && uri == null &&
        (id in unavailable || if (savedId != null) savedId in unavailable
            else streamUnavailable || videoId in unavailable)

/** Failed transfers and unavailable streams are different. A storage error must not hide a song. */
internal fun updateFailedDownloads(
    failures: List<LibraryTrack>,
    track: LibraryTrack,
    failed: Boolean,
): List<LibraryTrack> {
    val other = failures.filterNot { it.id == track.id }
    return if (failed) other + track else other
}

internal fun rankedMatches(source: LibraryTrack, candidates: List<LibraryTrack>): List<LibraryTrack> {
    val title = source.title.key()
    val artist = source.artist.key()
    val edition = versions.findAll(title).map { it.value }.toSet()
    return candidates.filter { !it.videoId.isNullOrBlank() }.distinctBy { it.videoId }.mapNotNull { item ->
        val name = item.title.key()
        val performer = item.artist.key().removeSuffix(" topic")
        val delta = if (source.durationMs > 0 && item.durationMs > 0) abs(source.durationMs - item.durationMs) else null
        if (title.isEmpty() || name.isEmpty() || artist.isEmpty() || performer.isEmpty() ||
            versions.findAll(name).map { it.value }.toSet() != edition ||
            " $title " !in " $name " && " $name " !in " $title " ||
            " $artist " !in " $performer " && " $performer " !in " $artist " && " $artist " !in " $name " ||
            delta != null && delta > 15_000L) return@mapNotNull null
        val score = (if (name == title) 50 else 20) + (if (performer == artist) 30 else 10) +
            (if (source.album.isNotBlank() && source.album.key() == item.album.key()) 10 else 0) +
            (if (delta == null) 0 else 15 - (delta / 1000).toInt())
        item to score
    }.sortedByDescending { it.second }.map { it.first }
}

internal object DiscoveryFilter {
    private val label = Regex("""(?i)\b(?:AI[- ]generated|generated (?:with|by) AI|AI (?:cover|song|music)|made with (?:Suno|Udio))\b""")
    @Volatile private var prefs: android.content.SharedPreferences? = null
    fun load(context: Context) {
        prefs = context.getSharedPreferences("discovery_filter", Context.MODE_PRIVATE)
    }
    var enabled: Boolean
        get() = prefs?.getBoolean("enabled", false) == true
        set(value) { prefs?.edit()?.putBoolean("enabled", value)?.apply() }
    private val allowed get() = prefs?.getStringSet("allowed", emptySet()).orEmpty()
    fun allow(artist: String) {
        prefs?.edit()?.putStringSet("allowed", allowed + artist.key())?.apply()
    }
    fun reset() { prefs?.edit()?.remove("allowed")?.apply() }
    fun visible(track: LibraryTrack) = !enabled || track.videoId == null || track.artist.key() in allowed ||
        !label.containsMatchIn("${track.title} ${track.album}")
}
