package app.dazzit.player.ui

sealed interface RecapStoryAudioState {
    data object Idle : RecapStoryAudioState
    data class Playing(val trackId: String, val title: String) : RecapStoryAudioState
    data class Paused(val trackId: String, val title: String) : RecapStoryAudioState
    data class Muted(val trackId: String, val title: String) : RecapStoryAudioState
    data class Finished(val trackId: String, val title: String) : RecapStoryAudioState
    data class Unavailable(val reason: String) : RecapStoryAudioState
}

internal sealed interface RecapTrackResolution {
    data class Ready(val track: LibraryTrack) : RecapTrackResolution
    data object Missing : RecapTrackResolution
    data object NotLocal : RecapTrackResolution
}

internal data class RecapPlaybackSnapshot(
    val track: LibraryTrack?,
    val positionMs: Long,
    val durationMs: Long,
    val wasPlaying: Boolean,
    val pendingRestorePosMs: Long?,
    val explicitlyPaused: Boolean = false,
)

internal fun isLocalRecapCandidate(
    track: LibraryTrack,
    scheme: String?,
    hasUri: Boolean = track.uri != null,
): Boolean {
    if (!hasUri || scheme == null) return false
    val isLocalScheme = scheme.equals("file", ignoreCase = true) ||
        scheme.equals("content", ignoreCase = true)
    if (!isLocalScheme) return false
    if (track.videoId != null) return false
    if (track.id.startsWith("peer:") || track.id.startsWith("spotify:") || track.id.startsWith("byos:")) {
        return false
    }
    if (track.isReferenceTone || track.streamUnavailable) return false
    return true
}

internal fun resolveExactLocalTopTrack(
    topStatId: String?,
    queue: List<LibraryTrack>,
    schemeOf: (LibraryTrack) -> String?,
    hasUriOf: (LibraryTrack) -> Boolean = { it.uri != null },
): RecapTrackResolution {
    if (topStatId.isNullOrBlank()) return RecapTrackResolution.Missing
    val match = queue.firstOrNull { it.id == topStatId } ?: return RecapTrackResolution.Missing
    return if (isLocalRecapCandidate(match, schemeOf(match), hasUriOf(match))) {
        RecapTrackResolution.Ready(match)
    } else {
        RecapTrackResolution.NotLocal
    }
}

internal fun checkRecapPreviewBlocker(
    remoteRouteActive: Boolean,
    activeStream: Boolean,
    activeTrack: LibraryTrack?,
    nativeDsdActive: Boolean,
    usbDirectPlaying: Boolean,
): String? = when {
    remoteRouteActive || activeTrack?.id?.startsWith("peer:") == true -> "Remote output active"
    activeStream -> "Stream active"
    activeTrack?.isReferenceTone == true -> "Reference tone active"
    nativeDsdActive -> "Direct DSD active"
    usbDirectPlaying -> "USB DAC active"
    else -> null
}

internal fun shouldRestoreRecapSnapshot(
    snapshot: RecapPlaybackSnapshot?,
    superseded: Boolean,
    remoteRouteActive: Boolean,
    activeStream: Boolean,
    currentActiveTrackId: String?,
): Boolean {
    if (snapshot == null || superseded || remoteRouteActive || activeStream) return false
    if (snapshot.track != null && currentActiveTrackId != snapshot.track.id) return false
    return true
}

internal fun shouldResumeRestoredPlayback(
    snapshot: RecapPlaybackSnapshot,
    allowResume: Boolean,
): Boolean = snapshot.wasPlaying && allowResume && !snapshot.explicitlyPaused
