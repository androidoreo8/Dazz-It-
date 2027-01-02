package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioFormat as AndroidFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal class MixProducerState {
    val deck = AtomicReference<MixDeck?>()
    val failed = AtomicBoolean()
    val stop = AtomicBoolean()
    var inputEos = false
    var outputEos = false
    var skipped = 0L
    @Volatile var finished = false

    fun requestStop(thread: Thread?) {
        if (thread != null && stop.compareAndSet(false, true)) {
            java.util.concurrent.locks.LockSupport.unpark(thread)
        }
    }

    // Release the decoder while A's last buffers are still playing. Leave room for
    // tempo stretch, resampler lookahead and a final codec block in the ring.
    fun prepareHandoff(thread: Thread?, remainingMs: Long, complete: Boolean) {
        if (stop.get() || (!complete && remainingMs > 120L)) return
        val incoming = deck.get() ?: return
        if (complete || incoming.queuedFrames >= incoming.sourceRate * 3 / 10) requestStop(thread)
    }
}

internal data class PreloadedSource(
    val candidate: GaplessTrackCandidate,
    val source: android.media.MediaDataSource?,
    val extractor: MediaExtractor,
    val codec: MediaCodec,
    val durationMs: Long,
    val introMs: Long?,
    @Volatile var sampleRate: Int,
    @Volatile var channels: Int,
    @Volatile var pcmEncoding: Int,
) {
    fun releaseQuietly(closeSource: Boolean = true) {
        if (closeSource) runCatching { source?.close() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching {
            extractor.release()
        }
    }
}

internal fun prepareDeck(
    context: Context,
    candidate: GaplessTrackCandidate,
    source: android.media.MediaDataSource?,
    introMs: Long?,
    highRes: Boolean = false,
): PreloadedSource? {
    val opened = openDecoderForUri(context, candidate.uri, source, highRes)
    if (opened == null) {
        source?.close()
        return null
    }
    val (ext, codec, fmt) = opened
    return try {
        val duration = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L
        val start = candidate.cueStartMs
        val length = when {
            candidate.cueEndMs > start -> candidate.cueEndMs - start
            duration > start -> duration - start
            else -> candidate.durationMs
        }
        val intro = introMs?.coerceIn(0L, (length - 2_000L).coerceAtLeast(0L))
        val seek = start + (intro ?: 0L)
        if (seek > 0L) ext.seekTo(seek * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        require(sr >= 8000 && ch in 1..2)
        val enc = if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
            else AndroidFormat.ENCODING_PCM_16BIT
        PreloadedSource(candidate, source, ext, codec, length, intro, sr, ch, enc)
    } catch (_: Exception) {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { ext.release() }
        runCatching { source?.close() }
        null
    }
}

/** With [highRes] the codec is asked for float. The returned format then says what it really gives. */
internal fun openDecoderForUri(
    context: Context,
    targetUri: Uri,
    source: android.media.MediaDataSource? = null,
    highRes: Boolean = false,
): Triple<MediaExtractor, MediaCodec, MediaFormat>? {
    val ext = MediaExtractor()
    var mc: MediaCodec? = null
    return try {
        if (source == null) ext.setDataSource(context, targetUri, null) else ext.setDataSource(source)
        var audioTrackIndex = -1
        var inputFormat: MediaFormat? = null
        for (i in 0 until ext.trackCount) {
            val fmt = ext.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                audioTrackIndex = i
                inputFormat = fmt
                break
            }
        }
        if (audioTrackIndex < 0 || inputFormat == null) {
            ext.release()
            return null
        }
        ext.selectTrack(audioTrackIndex)
        val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
        mc = MediaCodec.createDecoderByType(mime)
        // For raw PCM the key describes the file's own samples, so it must stay as it is.
        val askFloat = highRes && mime != MediaFormat.MIMETYPE_AUDIO_RAW
        if (askFloat) inputFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AndroidFormat.ENCODING_PCM_FLOAT)
        mc.configure(inputFormat, null, null, 0)
        if (askFloat) {
            val given = mc.outputFormat
            inputFormat.setInteger(
                MediaFormat.KEY_PCM_ENCODING,
                if (given.containsKey(MediaFormat.KEY_PCM_ENCODING)) given.getInteger(MediaFormat.KEY_PCM_ENCODING)
                else AndroidFormat.ENCODING_PCM_16BIT,
            )
        }
        mc.start()
        Triple(ext, mc, inputFormat)
    } catch (_: Exception) {
        runCatching { mc?.stop() }
        runCatching { mc?.release() }
        runCatching { ext.release() }
        null
    }
}
