package app.dazzit.player.ui.screens

import app.dazzit.player.net.withCancellableHttp
import app.dazzit.player.stream.DiscoveryFilter
import app.dazzit.player.stream.drawRecommendations
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.onePerRecording
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

// Personal sources only. A paired draw would need a separate session and explicit grant.
internal enum class DrawCatalog(val label: String) { Phone("This phone"), Online("Online"), Mixed("Mixed") }

internal data class DrawPool(val tracks: List<LibraryTrack>, val notice: String? = null)

internal fun drawPool(
    source: DrawCatalog, phone: List<LibraryTrack>, online: List<LibraryTrack>?, localOnly: Boolean,
): DrawPool = when {
    source == DrawCatalog.Phone || localOnly -> DrawPool(phone)
    online == null -> DrawPool(phone, if (phone.isEmpty()) "Online songs unavailable"
        else "Using this phone because online songs are unavailable.")
    source == DrawCatalog.Online -> DrawPool(online)
    online.isEmpty() -> DrawPool(phone)
    else -> DrawPool(onePerRecording(phone + online))
}

internal fun LibraryTrack.drawAllowed(unavailable: Set<String>, ratings: Map<String, Float>): Boolean {
    if (streamUnavailable || id in unavailable || videoId in unavailable) return false
    val stars = ratings[id] ?: videoId?.let(ratings::get) ?: 0f
    return (stars == 0f || stars > 1f) && DiscoveryFilter.visible(this)
}

internal fun onlineDrawChoices(
    songs: List<LibraryTrack>, active: LibraryTrack?, seen: Set<String>, unavailable: Set<String>,
    ratings: Map<String, Float>, saved: Set<String>?, liked: Set<String>?,
): List<LibraryTrack> = songs.filter { track ->
    val video = track.videoId
    video != null && video.matches(videoPattern) && track.id == "yt:$video" &&
        track.uri == null && !track.isReferenceTone && track.id != active?.id && video != active?.videoId &&
        track.id !in seen && track.drawAllowed(unavailable, ratings) &&
        (liked == null || track.id in liked) && (saved == null || track.drawKey() in saved)
}.distinctBy { it.id }

private val videoPattern = Regex("[A-Za-z0-9_-]{11}")

internal fun DazzitUiState.drawLikes() = settings.likedTrackIds + youtubeLikedTracks.map { it.id }

internal fun DazzitUiState.drawSeed(
    phone: List<LibraryTrack>, likes: Set<String>, unavailable: Set<String>, ratings: Map<String, Float>,
): LibraryTrack? {
    val known = youtubeLikedTracks.asSequence() + sequenceOf(activeTrack).filterNotNull() +
        savedTracks.asSequence() + linkedTracks.asSequence() + phone.asSequence()
    return known.filter { (it.videoId != null || it.artist.isNotBlank()) && !it.isReferenceTone &&
        !it.id.startsWith("peer:") && it.drawAllowed(unavailable, ratings) }
        .maxByOrNull { (if (it.id in likes) 100 else 0) + (playCountsById[it.id] ?: 0).coerceIn(0, 50) +
            (if (it.id == activeTrack?.id) 10 else 0) + (if (it.videoId != null) 1 else 0) }
}

/** Held only for the open Draw. Never put station responses in saved state or backups. */
internal class DrawStation {
    private class Batch(val account: Any, val songs: List<LibraryTrack>)
    @Volatile private var batch: Batch? = null

    fun clear() { batch = null }

    fun contains(vm: DazzitViewModel, track: LibraryTrack): Boolean =
        batch?.let { it.account === vm.musicLogin.playbackGeneration && track in it.songs } == true

    suspend fun songs(
        vm: DazzitViewModel, seen: Set<String>, seed: () -> LibraryTrack?,
    ): List<LibraryTrack>? {
        if (vm.uiState.value.localOnly) return null
        val account = vm.musicLogin.playbackGeneration
        batch?.takeIf { it.account === account && it.songs.any { song -> song.id !in seen } }
            ?.let { return it.songs }
        val attempt = vm.musicLogin.capture(vm.songs)
        val request = vm.onlineScope.async(Dispatchers.IO) {
            withCancellableHttp {
                drawRecommendations(seed(), attempt) { attempt.current && !vm.uiState.value.localOnly }
                    .take(50).map { track ->
                        // Derive public artwork from the video ID, never persist response URLs.
                        track.copy(coverUrl = "https://i.ytimg.com/vi/" + track.videoId + "/hqdefault.jpg")
                    }
            }
        }
        val songs = try {
            withTimeoutOrNull(10_000L) { request.await() }
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            null
        } finally {
            request.cancel()
        }
        currentCoroutineContext().ensureActive()
        if (songs.isNullOrEmpty() || vm.uiState.value.localOnly ||
            account !== vm.musicLogin.playbackGeneration) return null
        batch = Batch(account, songs)
        return songs
    }
}

internal fun DazzitUiState.drawArtists(likes: Set<String>): Set<String> =
    (queue.asSequence() + youtubeLikedTracks + linkedTracks + savedTracks)
        .filter { it.id in likes || (playCountsById[it.id] ?: 0) >= 3 }
        .map { it.artist.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

/** Fit comes from known likes and artists. Frequent plays lower the highlight. */
internal fun discoveryTier(
    track: LibraryTrack, plays: Int, liked: Boolean, artists: Set<String>,
): DrawTier {
    val familiar = track.artist.trim().lowercase() in artists
    val tint = when {
        liked && plays == 0 -> DrawTint.Gold
        (liked && plays < 3) || (familiar && plays == 0) -> DrawTint.Violet
        plays < 3 || (liked && plays < 10) -> DrawTint.Blue
        else -> DrawTint.Accent
    }
    val label = when {
        liked -> "Liked"
        familiar -> "Familiar artist"
        track.videoId != null -> "Online"
        else -> "This phone"
    }
    val frequency = when (plays) {
        0 -> "Unplayed"
        1 -> "Played once"
        else -> "$plays plays"
    }
    return DrawTier("$label  $frequency", tint)
}
