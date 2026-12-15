package app.dazzit.player.data

import app.dazzit.player.ui.LibraryTrack
import java.util.Locale

data class GroupedAlbum(
    val key: String,
    val albumTitle: String,
    val displayArtist: String,
    val isCompilation: Boolean,
    val tracks: List<LibraryTrack>,
)

/**
 * Groups local tracks into albums, automatically tagging compilation albums as "Various Artists"
 * when either an explicit Various Artists / VA albumArtist tag is present or two or more distinct
 * named artists share the same non-generic album title. Individual track artists stay untouched.
 */
object AlbumGrouping {
    const val VARIOUS_ARTISTS = "Various Artists"

    private val GENERIC_ALBUM_TITLES = setOf(
        "",
        "unknown",
        "unknown album",
        "<unknown>",
        "local storage",
        "singles",
        "single",
        "downloads",
        "music",
        "audio",
    )

    private val UNKNOWN_ARTISTS = setOf(
        "",
        "unknown",
        "unknown artist",
        "<unknown>",
    )

    fun isExplicitVariousArtists(tag: String?): Boolean {
        val norm = tag?.trim()?.lowercase(Locale.US)?.replace(".", "")?.replace("_", " ") ?: return false
        return norm == "various artists" ||
            norm == "various" ||
            norm == "va" ||
            norm == "v a" ||
            norm == "v/a" ||
            norm == "compilation"
    }

    fun groupByAlbum(tracks: List<LibraryTrack>): List<GroupedAlbum> {
        if (tracks.isEmpty()) return emptyList()

        val byAlbumTitle = tracks.groupBy { track ->
            track.album.trim().ifBlank { "Single" }.lowercase(Locale.US)
        }

        val result = mutableListOf<GroupedAlbum>()
        for ((normAlbum, albumTracks) in byAlbumTitle) {
            val displayAlbum = albumTracks.firstNotNullOfOrNull { it.album.trim().takeIf { a -> a.isNotBlank() } }
                ?: "Single"
            val isGeneric = normAlbum in GENERIC_ALBUM_TITLES || normAlbum == "single"

            val explicitVa = albumTracks.any { isExplicitVariousArtists(it.albumArtist) }
            val distinctArtists = albumTracks
                .map { it.artist.trim() }
                .filter { it.lowercase(Locale.US) !in UNKNOWN_ARTISTS }
                .distinctBy { it.lowercase(Locale.US) }

            val isCompilation = explicitVa || (!isGeneric && distinctArtists.size >= 2)

            if (isCompilation) {
                result += GroupedAlbum(
                    key = "${normAlbum}::va",
                    albumTitle = displayAlbum,
                    displayArtist = VARIOUS_ARTISTS,
                    isCompilation = true,
                    tracks = albumTracks,
                )
            } else if (isGeneric && distinctArtists.size >= 2) {
                // Keep generic album names ("Local Storage", "Unknown Album") separated per artist
                val byArtist = albumTracks.groupBy { it.artist.trim().ifBlank { "Unknown Artist" }.lowercase(Locale.US) }
                for ((normArtist, subTracks) in byArtist) {
                    val artistLabel = subTracks.firstNotNullOfOrNull { it.artist.trim().takeIf { a -> a.isNotBlank() } }
                        ?: "Unknown Artist"
                    result += GroupedAlbum(
                        key = "${normAlbum}::$normArtist",
                        albumTitle = displayAlbum,
                        displayArtist = artistLabel,
                        isCompilation = false,
                        tracks = subTracks,
                    )
                }
            } else {
                val explicitAlbumArtist = albumTracks
                    .firstNotNullOfOrNull { it.albumArtist.trim().takeIf { aa -> aa.isNotBlank() && aa.lowercase(Locale.US) !in UNKNOWN_ARTISTS } }
                val artistLabel = explicitAlbumArtist
                    ?: distinctArtists.firstOrNull()
                    ?: albumTracks.first().artist.ifBlank { "Unknown Artist" }
                result += GroupedAlbum(
                    key = "${normAlbum}::${artistLabel.lowercase(Locale.US)}",
                    albumTitle = displayAlbum,
                    displayArtist = artistLabel,
                    isCompilation = false,
                    tracks = albumTracks,
                )
            }
        }
        return result
    }
}
