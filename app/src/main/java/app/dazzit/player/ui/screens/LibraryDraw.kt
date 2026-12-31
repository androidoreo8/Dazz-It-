package app.dazzit.player.ui.screens

import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibrarySourceFilter
import app.dazzit.player.stream.isCatalogOnlyTrackId
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.canPlayOffline

internal fun visibleLibrarySource(mode: HomeFeedMode, saved: LibrarySourceFilter): LibrarySourceFilter =
    if (mode == HomeFeedMode.LOCAL) LibrarySourceFilter.LOCAL else saved

internal fun allowsLocalDraw(mode: HomeFeedMode, source: LibrarySourceFilter): Boolean =
    when (source) {
        LibrarySourceFilter.LOCAL -> true
        LibrarySourceFilter.ALL -> mode != HomeFeedMode.ONLINE
        LibrarySourceFilter.YOUTUBE, LibrarySourceFilter.SPOTIFY -> false
    }

/** Resolve only indexed files in the current view. A playlist entry alone cannot grant access. */
internal fun localDrawCatalog(
    library: List<LibraryTrack>,
    visible: Sequence<LibraryTrack>,
    unavailable: Set<String>,
): List<LibraryTrack> {
    val unique = HashMap<String, LibraryTrack?>()
    for (track in library) {
        // Conflicting IDs must not silently substitute one file for another.
        unique[track.id] = if (track.id in unique && unique[track.id] != track) null else track
    }
    return visible.mapNotNull { row ->
        unique[row.id]?.takeIf { it.uri == row.uri && row.videoId == null }
    }.filter { track ->
        track.id.isNotBlank() && track.id !in unavailable &&
            track.videoId == null && !track.id.startsWith("sp_") && !isCatalogOnlyTrackId(track.id) &&
            !track.isReferenceTone && !track.streamUnavailable && track.canPlayOffline()
    }.distinctBy { it.id }.toList()
}
