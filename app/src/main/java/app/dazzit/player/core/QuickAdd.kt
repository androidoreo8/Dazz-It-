package app.dazzit.player.core

import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack

/** What tapping "add to playlist" outside the app should do. */
internal sealed interface QuickAddOutcome {
    data object NoTrack : QuickAddOutcome

    /** Playlists aren't loaded yet; writing now could overwrite them. */
    data object NotReady : QuickAddOutcome

    /** No quick-add playlist is chosen, or it was deleted. */
    data object NoTarget : QuickAddOutcome

    data class Duplicate(val playlistName: String) : QuickAddOutcome

    data class Add(val playlistId: String, val playlistName: String) : QuickAddOutcome
}

internal fun quickAddOutcome(
    track: LibraryTrack?,
    playlists: List<CustomPlaylist>,
    targetId: String?,
    ready: Boolean = true,
): QuickAddOutcome {
    if (track == null || track.isReferenceTone) return QuickAddOutcome.NoTrack
    if (!ready) return QuickAddOutcome.NotReady
    val target = playlists.firstOrNull { it.id == targetId } ?: return QuickAddOutcome.NoTarget
    return if (track.id in target.trackIds) QuickAddOutcome.Duplicate(target.name)
    else QuickAddOutcome.Add(target.id, target.name)
}
