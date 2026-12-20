package app.dazzit.player.ui

import kotlin.random.Random

internal fun mergeTracks(queue: List<LibraryTrack>, incoming: Sequence<LibraryTrack>) =
    (queue.asSequence() + incoming).distinctBy { it.id }.toList()

internal fun DazzitUiState.localCandidates() =
    (queue.asSequence() + savedTracks.asSequence() + youtubeLikedTracks.asSequence()).distinctBy { it.id }

internal fun buildAllTracksLookup(state: DazzitUiState): Map<String, LibraryTrack> {
    val map = LinkedHashMap<String, LibraryTrack>()
    for (source in listOf(state.queue, state.savedTracks, state.youtubeLikedTracks)) {
        for (track in source) map.putIfAbsent(track.id, track)
    }
    for (playlist in state.spotifyPlaylists) {
        for (item in playlist.tracks) {
            val track = item.toLibraryTrack()
            map.putIfAbsent(track.id, track)
        }
    }
    return map
}

/** Keep the first familiar tracks and a uniform sample of the other artists. */
internal fun radioQueue(
    candidates: Sequence<LibraryTrack>,
    seed: LibraryTrack,
    adventurousness: Float,
    random: Random = Random.Default,
): List<LibraryTrack> {
    val familiarCount = ((1f - adventurousness.coerceIn(0f, 1f)) * 8f).toInt().coerceIn(1, 8)
    val capacity = 12 - familiarCount
    val familiar = ArrayList<LibraryTrack>(familiarCount)
    val other = ArrayList<LibraryTrack>(capacity)
    var seen = 0
    for (track in candidates) {
        if (track.id == seed.id) continue
        if (track.artist.equals(seed.artist, ignoreCase = true)) {
            if (familiar.size < familiarCount) familiar.add(track)
        } else {
            seen++
            if (other.size < capacity) other.add(track)
            else {
                val slot = random.nextInt(seen)
                if (slot < capacity) other[slot] = track
            }
        }
    }
    other.shuffle(random)
    return familiar + other
}
