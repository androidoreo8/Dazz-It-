package app.dazzit.player.ui

import app.dazzit.player.data.references
import app.dazzit.player.data.withReferences
import app.dazzit.player.data.appendUnique

import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.stream.YoutubeMusicPlaylistSync
import app.dazzit.player.stream.spotify.SpotifyPlaylistEdit
import app.dazzit.player.stream.spotify.SpotifySyncedPlaylist
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Persist after a successful update. StateFlow may retry the transform. */
internal class PlaylistEdits(
    private val stateFlow: MutableStateFlow<DazzitUiState>,
    private val requestSave: () -> Unit,
) {
    fun change(transform: (DazzitUiState) -> DazzitUiState) {
        stateFlow.update(transform)
        requestSave()
    }

    fun createPlaylist(name: String, initialTracks: List<LibraryTrack> = emptyList()) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        val newPl = CustomPlaylist(
            id = "pl_${java.util.UUID.randomUUID()}",
            name = clean,
        ).withReferences(app.dazzit.player.data.snapshotReferences(initialTracks))
        change { state ->
            val updated = listOf(newPl) + state.customPlaylists
            state.copy(
                customPlaylists = updated,
                statusEvent = statusMessage("Created $clean"),
            )
        }
    }

    /** A new playlist for ids that are already resolvable; the library queue isn't touched. */
    fun importPlaylist(name: String, trackIds: List<String>) {
        val clean = name.trim().ifEmpty { "Imported Playlist" }
        val imported = CustomPlaylist(
            id = "pl_${System.currentTimeMillis()}_${clean.hashCode()}",
            name = clean,
            trackIds = trackIds.distinct(),
        )
        change { it.copy(customPlaylists = listOf(imported) + it.customPlaylists) }
    }

    fun appendTrackIds(playlistId: String, trackIds: List<String>) {
        change { state ->
            state.copy(customPlaylists = state.customPlaylists.map { pl ->
                if (pl.id == playlistId) pl.appendUnique(trackIds) else pl
            })
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        change { state ->
            val updated = state.customPlaylists.map { pl ->
                if (pl.id == playlistId) pl.copy(name = clean) else pl
            }
            state.copy(customPlaylists = updated)
        }
    }

    fun deletePlaylist(playlistId: String) {
        change { state ->
            val updated = state.customPlaylists.filterNot { it.id == playlistId }
            state.copy(customPlaylists = updated, statusEvent = statusMessage("Deleted playlist"))
        }
    }

    fun addTrackToPlaylist(playlistId: String, track: LibraryTrack) {
        change { state ->
            val updated = state.customPlaylists.map { pl ->
                if (pl.id == playlistId && track.id !in pl.trackIds) {
                    pl.appendUnique(listOf(track.id))
                } else pl
            }
            val plName = updated.firstOrNull { it.id == playlistId }?.name ?: "Playlist"
            state.copy(queue = mergeTracks(state.queue, sequenceOf(track)), customPlaylists = updated, statusEvent = statusMessage("Added to $plName"))
        }
    }

    fun removeOccurrence(playlistId: String, key: String) {
        change { state ->
            state.copy(customPlaylists = state.customPlaylists.map { pl ->
                if (pl.id == playlistId) pl.withReferences(pl.references().filterNot { it.key == key }) else pl
            })
        }
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        change { state ->
            val updated = state.customPlaylists.map { pl ->
                if (pl.id == playlistId) pl.copy(trackIds = pl.trackIds.filterNot { it == trackId }) else pl
            }
            state.copy(customPlaylists = updated)
        }
    }

    fun moveTrackInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        change { state ->
            val updated = state.customPlaylists.map { pl ->
                if (pl.id != playlistId) pl
                else {
                    val list = pl.references().toMutableList()
                    if (fromIndex in list.indices && toIndex in list.indices && fromIndex != toIndex) {
                        val moved = list.removeAt(fromIndex)
                        list.add(toIndex, moved)
                    }
                    pl.withReferences(list)
                }
            }
            state.copy(customPlaylists = updated)
        }
    }

    /** Commit only the selected edit. Keep local-only additions, gaps and other playlists intact. */
    fun applySpotifyEdit(edit: SpotifyPlaylistEdit, verified: SpotifySyncedPlaylist) {
        val before = edit.playlist
        require(before.id == verified.id && edit.applyTo(before.tracks) == verified.tracks)
        val moved = "spotify:${before.tracks[edit.index].spotifyId}"
        val destination = edit.destination
        change { state ->
            if (state.spotifyPlaylists.none { it == before }) return@change state
            state.copy(
                spotifyPlaylists = state.spotifyPlaylists.map { if (it.id == before.id) verified else it },
                customPlaylists = state.customPlaylists.map { pl ->
                    if (pl.id != "spotify_${before.id}" || moved !in pl.trackIds) return@map pl
                    val ids = pl.trackIds.toMutableList()
                    ids.remove(moved)
                    if (destination != null) {
                        val anchor = "spotify:${before.tracks[destination].spotifyId}"
                        val position = ids.indexOf(anchor)
                        if (position < 0) return@map pl
                        ids.add(if (edit.index < destination) position + 1 else position, moved)
                    }
                    pl.copy(trackIds = ids)
                },
            )
        }
    }

    fun batchAddTracksToPlaylist(playlistId: String, tracks: List<LibraryTrack>) {
        if (tracks.isEmpty()) return
        change { state ->
            val mergedQueue = mergeTracks(state.queue, tracks.asSequence())
            val updated = state.customPlaylists.map { pl ->
                if (pl.id != playlistId) {
                    pl
                } else {
                    pl.appendUnique(tracks.map { it.id })
                }
            }
            val plName = updated.firstOrNull { it.id == playlistId }?.name ?: "Playlist"
            state.copy(
                queue = mergedQueue,
                customPlaylists = updated,
                statusEvent = statusMessage("Added ${tracks.size} track(s) to $plName"),
            )
        }
    }

    fun mergeImportedPlaylistsIntoLocal(
        imported: List<Triple<String, String, List<LibraryTrack>>>,
    ) {
        if (imported.isEmpty()) return
        change { state ->
            val mergedQueue = mergeTracks(state.queue, imported.asSequence().flatMap { it.third.asSequence() })
            val updatedList = state.customPlaylists.toMutableList()
            val positions = HashMap<String, Int>()
            updatedList.forEachIndexed { index, playlist ->
                positions[YoutubeMusicPlaylistSync.normalizePlaylistKey(playlist.name)] = index
            }
            for ((stableId, name, tracks) in imported) {
                if (name.isBlank() || tracks.isEmpty()) continue
                val key = YoutubeMusicPlaylistSync.normalizePlaylistKey(name)
                val incomingIds = tracks.asSequence().map { it.id }
                val idx = updatedList.indexOfFirst { it.id == stableId }.takeIf { it >= 0 }
                    ?: positions[key]?.takeUnless { stableId.startsWith("spotify_") || stableId.startsWith("ytm_") }
                if (idx != null) {
                    val existing = updatedList[idx]
                    // A known remote song absent from the saved copy was removed locally.
                    // Append only new arrivals, even after the source cache is restored.
                    val previous = state.spotifyPlaylists.firstOrNull { "spotify_${it.id}" == stableId }
                        ?.tracks?.mapTo(hashSetOf()) { "spotify:${it.spotifyId}" }.orEmpty()
                    updatedList[idx] = existing.appendUnique(incomingIds.filterNot { it in previous }.toList())
                } else {
                    val created = CustomPlaylist(
                        id = stableId,
                        name = name,
                        trackIds = incomingIds.distinct().toList(),
                    )
                    updatedList += created
                    positions[key] = updatedList.lastIndex
                }
            }
            state.copy(
                queue = mergedQueue,
                customPlaylists = updatedList,
            )
        }
    }
}
