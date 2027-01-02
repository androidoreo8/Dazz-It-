package app.dazzit.player.ui

import kotlin.random.Random

internal val DazzitUiState.localOnly: Boolean
    get() = settings.homeFeedMode == app.dazzit.player.data.HomeFeedMode.LOCAL

// Downloads retain provider IDs for fidelity and listening history. A partial stream
// can also have a file URI, but still needs a live network reader.
internal fun LibraryTrack.canPlayOffline(): Boolean {
    if (app.dazzit.player.stream.server.ServerLinks.isServerTrack(id)) return false
    if (isReferenceTone) return true
    if (id.startsWith("peer:")) return false // This URI is the peer's cover.
    val source = uri ?: return false
    return when (source.scheme) {
        "content" -> !source.authority.isNullOrBlank()
        "file" -> !source.path.isNullOrBlank() && source.authority.isNullOrEmpty() &&
            !(videoId != null && source.path.orEmpty().contains("/songs/.part-"))
        else -> false
    }
}

internal fun DazzitUiState.allowsPlayback(track: LibraryTrack) = !localOnly || track.canPlayOffline()

/** The mini player and the full player name the same song. With nothing chosen, it is the one Play would start. */
internal val DazzitUiState.shownTrack: LibraryTrack?
    get() = activeTrack ?: queue.firstOrNull { allowsPlayback(it) }

internal fun DazzitUiState.withShownTrack(): DazzitUiState {
    if (activeTrack != null) return this
    val next = shownTrack ?: return this
    return copy(activeTrack = next, durationMs = next.durationMs)
}

internal fun DazzitUiState.playableTracks(tracks: List<LibraryTrack>) =
    if (localOnly) tracks.filter { it.canPlayOffline() } else tracks

internal fun DazzitUiState.playableLibrary() = playableTracks(queue)

internal fun mergeTracks(queue: List<LibraryTrack>, incoming: Sequence<LibraryTrack>) =
    (queue.asSequence() + incoming).distinctBy { it.id }.toList()

internal fun DazzitUiState.localCandidates() =
    (queue.asSequence() + savedTracks.asSequence() + youtubeLikedTracks.asSequence())
        .filter { allowsPlayback(it) }.distinctBy { it.id }

internal fun buildAllTracksLookup(state: DazzitUiState): Map<String, LibraryTrack> {
    val map = LinkedHashMap<String, LibraryTrack>()
    for (source in listOf(state.queue, state.savedTracks, state.youtubeLikedTracks)) {
        for (track in source) if (state.allowsPlayback(track)) map.putIfAbsent(track.id, track)
    }
    if (state.localOnly) return map
    for (track in state.linkedTracks) map.putIfAbsent(track.id, track)
    for (playlist in state.spotifyPlaylists) {
        for (item in playlist.tracks) {
            val track = item.toLibraryTrack()
            map.putIfAbsent(track.id, track)
        }
    }
    return map
}

/** Keep the first familiar tracks and a uniform sample of the other artists. */
internal fun DazzitUiState.sameQueueSource(anchor: LibraryTrack, track: LibraryTrack) =
    localOnly || streaming.mixed || (anchor.videoId == null) == (track.videoId == null)

internal fun DazzitUiState.radioCandidates(seed: LibraryTrack) =
    localCandidates().filter { sameQueueSource(seed, it) }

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

internal fun LibraryTrack.isOfflineDownload() = id.startsWith("dl:") && !isReferenceTone && canPlayOffline()

internal fun DazzitUiState.matchOfflineRecording(track: LibraryTrack): LibraryTrack? {
    if (!track.videoId.isNullOrBlank()) {
        (queue.asSequence() + savedTracks.asSequence()).firstOrNull {
            (track.durationMs <= 0 || it.durationMs <= 0) && it.videoId == track.videoId && it.isOfflineDownload()
        }?.let { return it }
    }
    val target = track.recording()
    return (queue.asSequence() + savedTracks.asSequence().filter { it.isOfflineDownload() })
        .filter { !it.isReferenceTone && it.canPlayOffline() && target.matches(it.recording()) }
        .maxByOrNull { if (it.codec.isLossless()) 1 else 0 }
}
