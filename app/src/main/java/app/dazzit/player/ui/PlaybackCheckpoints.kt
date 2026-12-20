package app.dazzit.player.ui

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.PersistedPlaybackCheckpoint
import app.dazzit.player.stream.*

internal fun boundedPosition(position: Long, duration: Long): Long =
    if (duration > 0) position.coerceIn(0L, duration) else position.coerceAtLeast(0L)

internal class PlaybackCheckpoints(private val save: (PersistedPlaybackCheckpoint) -> Unit) {
    private var lastWrite: Long? = null

    @Synchronized
    fun persist(st: DazzitUiState, force: Boolean, now: Long) {
        if (!force && lastWrite?.let { now - it < 4500L } == true) return
        val track = st.activeTrack ?: return
        if (track.isReferenceTone || track.id.startsWith("peer:")) return
        if (track.uri == null && track.videoId.isNullOrBlank()) return
        val safePos = boundedPosition(st.positionMs, maxOf(st.durationMs, track.durationMs))
        val checkpoint = PersistedPlaybackCheckpoint(
            id = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            codecName = track.codec.name,
            sampleRate = track.format.sampleRate,
            bitDepth = track.format.bitDepth,
            channels = track.format.channels,
            durationMs = st.durationMs.coerceAtLeast(track.durationMs),
            bitrateKbps = track.bitrateKbps,
            uriString = track.uri?.toString(),
            videoId = track.videoId,
            coverUrl = track.coverUrl,
            albumArtist = track.albumArtist,
            cueStartMs = track.cueStartMs,
            cueEndMs = track.cueEndMs,
            replayGainTrackDb = track.replayGainTrackDb,
            replayGainTrackPeak = track.replayGainTrackPeak,
            replayGainAlbumDb = track.replayGainAlbumDb,
            replayGainAlbumPeak = track.replayGainAlbumPeak,
            positionMs = safePos,
            savedAtMs = System.currentTimeMillis(),
        )
        save(checkpoint)
        lastWrite = now
    }

    fun restore(saved: PersistedPlaybackCheckpoint): Pair<LibraryTrack, Long>? {
        val codec = runCatching { LocalCodec.valueOf(saved.codecName) }.getOrDefault(LocalCodec.FLAC)
        val uri = saved.uriString?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        if (uri == null && saved.videoId.isNullOrBlank()) return null
        val restoredTrack = LibraryTrack(
            id = saved.id,
            title = saved.title,
            artist = saved.artist,
            album = saved.album,
            codec = codec,
            format = AudioFormat(
                sampleRate = saved.sampleRate.coerceAtLeast(8000),
                bitDepth = saved.bitDepth.coerceAtLeast(1),
                channels = saved.channels.coerceIn(1, 8),
            ),
            durationMs = saved.durationMs.coerceAtLeast(0L),
            bitrateKbps = saved.bitrateKbps,
            uri = uri,
            videoId = saved.videoId,
            coverUrl = upgradeYouTubeArtworkUrl(saved.coverUrl),
            albumArtist = saved.albumArtist,
            cueStartMs = saved.cueStartMs,
            cueEndMs = saved.cueEndMs,
            replayGainTrackDb = saved.replayGainTrackDb,
            replayGainTrackPeak = saved.replayGainTrackPeak,
            replayGainAlbumDb = saved.replayGainAlbumDb,
            replayGainAlbumPeak = saved.replayGainAlbumPeak,
        )
        return restoredTrack to boundedPosition(saved.positionMs, restoredTrack.durationMs)
    }
}
