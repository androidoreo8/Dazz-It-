package app.dazzit.player.ui

import app.dazzit.player.core.AppPowerPolicy
import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.PersistedPlaybackCheckpoint
import app.dazzit.player.stream.*
import app.dazzit.player.stream.server.ServerLinks

internal fun boundedPosition(position: Long, duration: Long): Long =
    if (duration > 0) position.coerceIn(0L, duration) else position.coerceAtLeast(0L)

/** A Play press that arrived before the settings. It is used once, and dropped if anything else was done since. */
internal class StartupPlayWish {
    private var wish: Pair<Long, Boolean>? = null

    fun keep(transportRevision: Long, bypassMechanicalGate: Boolean) {
        wish = transportRevision to bypassMechanicalGate
    }

    /** The kept gate choice, or null when there is nothing left to honour. */
    fun take(transportRevision: Long): Boolean? =
        wish?.takeIf { it.first == transportRevision }?.second.also { wish = null }
}

internal class PlaybackCheckpoints(private val save: (PersistedPlaybackCheckpoint) -> Unit) {
    private var lastWrite: Long? = null
    private var lastId: String? = null

    @Synchronized
    fun persist(st: DazzitUiState, force: Boolean, now: Long) {
        if (!force && st.activeTrack?.id == lastId &&
            lastWrite?.let { now - it < AppPowerPolicy.checkpointIntervalMs() } == true
        ) return
        val track = st.activeTrack?.takeIf(::canRestore) ?: return
        save(snapshot(track, st.positionMs, st.durationMs))
        lastId = track.id
        lastWrite = now
    }

    fun canRestore(track: LibraryTrack): Boolean =
        !track.isReferenceTone && !track.id.startsWith("peer:") &&
            (ServerLinks.isServerTrack(track.id) || track.uri != null || !track.videoId.isNullOrBlank())

    fun snapshot(track: LibraryTrack, position: Long, duration: Long): PersistedPlaybackCheckpoint {
        val server = ServerLinks.isServerTrack(track.id)
        val safePos = boundedPosition(position, maxOf(duration, track.durationMs))
        return PersistedPlaybackCheckpoint(
            id = track.id,
            title = track.title,
            artist = track.artist,
            album = track.album,
            codecName = track.codec.name,
            sampleRate = track.format.sampleRate,
            bitDepth = track.format.bitDepth,
            channels = track.format.channels,
            durationMs = duration.coerceAtLeast(track.durationMs),
            bitrateKbps = track.bitrateKbps,
            uriString = if (server) track.id else track.uri?.toString(),
            videoId = if (server) null else track.videoId,
            coverUrl = if (server) "" else track.coverUrl,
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
    }

    fun restore(saved: PersistedPlaybackCheckpoint): Pair<LibraryTrack, Long>? {
        val codec = runCatching { LocalCodec.valueOf(saved.codecName) }.getOrDefault(LocalCodec.FLAC)
        val server = ServerLinks.isServerTrack(saved.id)
        val location = if (server) saved.id else saved.uriString
        val uri = location?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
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
            videoId = if (server) null else saved.videoId,
            coverUrl = if (server) "" else upgradeYouTubeArtworkUrl(saved.coverUrl),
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
