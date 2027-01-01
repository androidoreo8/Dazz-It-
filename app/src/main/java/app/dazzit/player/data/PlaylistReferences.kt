package app.dazzit.player.data

import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline
import java.net.URLDecoder
import java.util.UUID
import kotlinx.serialization.Serializable

/** A playlist occurrence has its own key. Unresolved rows never become playable tracks. */
@Serializable
data class PlaylistReference(
    val key: String,
    val trackId: String,
    val title: String = "",
    val issue: String = "",
)

internal fun CustomPlaylist.references(): List<PlaylistReference> {
    if (entries.size == trackIds.size && entries.indices.all { entries[it].trackId == trackIds[it] }) return entries
    // Old files and legacy writers only know trackIds. Retain any existing occurrence keys.
    val byId = entries.groupBy { it.trackId }
    val seen = mutableMapOf<String, Int>()
    return trackIds.map { trackId ->
        val index = seen[trackId] ?: 0
        seen[trackId] = index + 1
        byId[trackId]?.getOrNull(index) ?: PlaylistReference("legacy:$id:$trackId:$index", trackId)
    }
}

internal fun CustomPlaylist.withReferences(rows: List<PlaylistReference>) =
    copy(trackIds = rows.map { it.trackId }, entries = rows)

internal fun CustomPlaylist.appendUnique(ids: List<String>): CustomPlaylist {
    val known = trackIds.toMutableSet()
    return withReferences(references() + ids.filter(known::add).map { PlaylistReference(UUID.randomUUID().toString(), it) })
}

internal data class PlaylistImport(
    val rows: List<PlaylistReference>,
    val cueSlices: List<LibraryTrack> = emptyList(),
) {
    val summary: String get() {
        val counts = rows.groupingBy { it.issue }.eachCount()
        return listOf("" to "matched", "Missing" to "missing", "Ambiguous" to "ambiguous", "Unsupported" to "unsupported")
            .mapNotNull { (key, label) -> counts[key]?.let { "$it $label" } }.joinToString(" · ")
    }
}

// Locations are comparison strings only. Never resolve a path, open a URI or request a URL.
private fun safeLocation(value: String): String? {
    val raw = value.trim().replace('\\', '/')
    val path = runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrNull()
        ?.replace('\\', '/') ?: return null
    if (path.isBlank() || path.startsWith("//") || path.endsWith('/') ||
        path.any { it.isISOControl() } || path.split('/').any { it == ".." } ||
        '%' in path || '?' in path || '#' in path) return null
    if (':' in path.substringBefore('/') && !raw.startsWith("file:///", true) &&
        !raw.startsWith("content://", true)) return null
    return path.removePrefix("file://").removePrefix("./")
}

private val YOUTUBE_WATCH = Regex("""https://(?:music\.|www\.)?youtube\.com/watch\?v=([A-Za-z0-9_-]{11})""")
private val CUE_SUFFIX = Regex("[0-9]+_[0-9]+")

internal fun importM3u(parsed: ParsedPlaylist, library: List<LibraryTrack>) = importPlaylistRows(parsed, library)

internal fun importPlaylistRows(parsed: ParsedPlaylist, library: List<LibraryTrack>): PlaylistImport {
    val slices = mutableListOf<LibraryTrack>()
    // Previously imported slices share the source URI and must not make it ambiguous.
    val indexed = library.distinctBy { it.id }.filterNot { "#cue_" in it.id && it.id.substringAfterLast("#cue_").matches(CUE_SUFFIX) }
    val servers = indexed.filter { app.dazzit.player.stream.server.ServerLinks.isServerTrack(it.id) }.associateBy { it.id }
    val videos = indexed.filter { it.videoId != null }.groupBy { it.videoId }
    val local = indexed.filter { it.canPlayOffline() && !it.isReferenceTone }
    val encoded = local.groupBy { it.uri.toString() }
    val paths = local.mapNotNull { track ->
        safeLocation(track.uri?.toString() ?: return@mapNotNull null)?.let { it to track }
    }
    val exact = paths.groupBy({ it.first }, { it.second })
    val names = paths.groupBy({ it.first.substringAfterLast('/').lowercase() }, { it.second })
    val rows = parsed.entries.mapIndexed { index, entry ->
        val key = UUID.randomUUID().toString()
        val server = servers[entry.location]
        val video = YOUTUBE_WATCH.matchEntire(entry.location)?.groupValues?.get(1)
        val localMatches = encoded[entry.location]
        val path = if (localMatches == null) safeLocation(entry.location) else entry.location
        val candidates = when {
            server != null -> listOf(server)
            video != null -> videos[video].orEmpty()
            localMatches != null -> localMatches
            path == null -> emptyList()
            path.startsWith('/') || path.startsWith("content://", true) -> exact[path].orEmpty()
            else -> names[path.substringAfterLast('/').lowercase()].orEmpty().filter { track ->
                '/' !in path || safeLocation(track.uri.toString())?.endsWith("/$path", true) == true
            }
        }
        val unique = if (candidates.size > 1 && parsed.format != PlaylistFormat.CUE) {
            candidates.singleOrNull { track ->
                (entry.title.isNullOrBlank() || entry.title.equals(track.title.trim(), true)) &&
                    (entry.artist.isNullOrBlank() || entry.artist.equals(track.artist.trim(), true)) &&
                    (entry.album.isNullOrBlank() || entry.album.equals(track.album.trim(), true))
            }
        } else candidates.singleOrNull()
        val match = if (unique != null && parsed.format == PlaylistFormat.CUE) {
            PlaylistCodec.cueSlice(unique, entry, index).also(slices::add)
        } else unique
        val issue = when {
            match != null -> ""
            path == null && video == null -> "Unsupported"
            candidates.isEmpty() -> "Missing"
            else -> "Ambiguous"
        }
        val title = match?.title ?: entry.title?.takeIf { it.isNotBlank() }
            ?: path?.substringAfterLast('/') ?: video.orEmpty()
        PlaylistReference(key, match?.id ?: "unresolved:$key", title.take(160), issue)
    }
    return PlaylistImport(rows, slices)
}

data class PlaylistDisplayRow(val ref: PlaylistReference, val track: LibraryTrack?, val playableIndex: Int)

internal fun CustomPlaylist.displayRows(lookup: Map<String, LibraryTrack>): List<PlaylistDisplayRow> {
    var index = 0
    return references().map { ref ->
        val track = if (ref.issue.isEmpty()) lookup[ref.trackId] else null
        PlaylistDisplayRow(ref, track, if (track == null) -1 else index++)
    }
}

// Keep unavailable positions visible while sorting the playable projection.
internal fun sortedRows(rows: List<PlaylistDisplayRow>, tracks: List<LibraryTrack>): List<PlaylistDisplayRow> {
    if (rows.isEmpty()) return emptyList()
    val buckets = rows.filter { it.track != null }.groupBy { it.ref.trackId }.mapValues { ArrayDeque(it.value) }
    var index = 0
    return rows.map { row ->
        if (row.track == null) row else buckets.getValue(tracks[index].id).removeFirst().copy(playableIndex = index++)
    }
}

internal fun snapshotReferences(tracks: List<LibraryTrack>): List<PlaylistReference> =
    tracks.map { PlaylistReference(UUID.randomUUID().toString(), it.id, it.title.take(160)) }

internal fun queueSnapshot(active: LibraryTrack?, upcoming: List<LibraryTrack>): List<LibraryTrack> =
    listOfNotNull(active) + upcoming
