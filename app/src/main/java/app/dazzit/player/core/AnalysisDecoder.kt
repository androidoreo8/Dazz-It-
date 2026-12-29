package app.dazzit.player.core

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import java.nio.ByteOrder

// MediaFormat.KEY_ENCODER_DELAY is public from API 30. Older extractors can
// supply the same key. Negative preroll PTS and this tag describe overlapping
// leading frames, so don't add them. Opus handles pre-skip via csd-1/OpusHead.
// https://developer.android.com/reference/android/media/MediaCodec#CSD
internal fun analysisLeadFrames(
    delay: Int,
    firstUs: Long,
    rate: Int,
    opus: Boolean,
    inputRate: Int = rate,
): Int {
    if (opus) return 0
    val preroll = ((-firstUs.coerceIn(-2_000_000L, 0L) * rate + 500_000L) / 1_000_000L).toInt()
    val effectiveDelay = if (inputRate in 8_000..192_000 && inputRate != rate) {
        val scaled = ((delay.toLong() * rate + inputRate / 2) / inputRate).toInt()
        // HE-AAC muxers may report delay at either core or SBR output rate; let negative preroll disambiguate.
        if (preroll > 0 && kotlin.math.abs(preroll - delay) < kotlin.math.abs(preroll - scaled)) delay else scaled
    } else delay
    return maxOf(effectiveDelay, preroll)
}

private fun softwareDecoder(mime: String): MediaCodec? {
    val match = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
        !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } &&
            if (Build.VERSION.SDK_INT >= 29) info.isSoftwareOnly
            else info.name.startsWith("OMX.google.") || info.name.startsWith("c2.android.")
    } ?: return null
    return MediaCodec.createByCodecName(match.name)
}

private data class PcmFormat(val rate: Int, val channels: Int, val encoding: Int) {
    val width = if (encoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
    init {
        require(rate in 8_000..192_000 && channels in 1..8)
        require(encoding == AudioFormat.ENCODING_PCM_FLOAT || encoding == AudioFormat.ENCODING_PCM_16BIT)
    }
}

private fun MediaFormat.pcmFormat() = PcmFormat(
    getInteger(MediaFormat.KEY_SAMPLE_RATE),
    getInteger(MediaFormat.KEY_CHANNEL_COUNT),
    if (containsKey(MediaFormat.KEY_PCM_ENCODING)) getInteger(MediaFormat.KEY_PCM_ENCODING)
    else AudioFormat.ENCODING_PCM_16BIT,
)

/**
 * Independent synchronous analysis reader shared by mix profiles and lyrics.
 * The callback borrows interleaved PCM until it returns. Return false to end
 * a preview early. Only a clean end of stream returns true to a full scan.
 */
internal fun decodeAnalysisAudio(
    context: Context,
    uri: Uri,
    startUs: Long = 0,
    softwareOnly: Boolean = false,
    canContinue: () -> Boolean,
    consume: (samples: FloatArray, frames: Int, rate: Int, channels: Int) -> Boolean,
): Boolean {
    if (!canContinue()) return false
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(context, uri, null)
        val audio = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: return false
        extractor.selectTrack(audio)
        val format = extractor.getTrackFormat(audio)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return false
        if (startUs > 0) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        if (!canContinue() || extractor.drmInitData != null) return false
        val opus = mime == MediaFormat.MIMETYPE_AUDIO_OPUS
        val inputRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else 0
        val delay = if (startUs == 0L && format.containsKey("encoder-delay")) {
            val frames = format.getInteger("encoder-delay")
            // Own this trim exactly once. Preserve decoder-specific Opus data.
            format.setInteger("encoder-delay", 0)
            frames
        } else 0
        if (delay !in 0..384_000) return false
        format.setInteger(MediaFormat.KEY_PRIORITY, 1)
        val decoder = if (softwareOnly) softwareDecoder(mime) ?: return false
            else MediaCodec.createDecoderByType(mime)
        codec = decoder // retain before configure/start, either can throw
        decoder.configure(format, null, null, 0)
        if (!canContinue()) return false
        decoder.start()

        val info = MediaCodec.BufferInfo()
        val floats = FloatArray(4096)
        val shorts = ShortArray(floats.size)
        var pcm: PcmFormat? = null
        var skip = -1
        var inputDone = false
        var lastProgress = SystemClock.elapsedRealtime()
        while (canContinue()) {
            if (SystemClock.elapsedRealtime() - lastProgress > 2_000L) return false
            var queued = false
            if (!inputDone) {
                val index = decoder.dequeueInputBuffer(0)
                if (index >= 0) {
                    val input = decoder.getInputBuffer(index) ?: return false
                    input.clear()
                    val size = extractor.readSampleData(input, 0)
                    if (size < 0) {
                        decoder.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        val flags = extractor.sampleFlags
                        if (flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) return false
                        val partial = flags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0
                        decoder.queueInputBuffer(index, 0, size, extractor.sampleTime,
                            if (partial) MediaCodec.BUFFER_FLAG_PARTIAL_FRAME else 0)
                        extractor.advance()
                    }
                    queued = true
                }
            }
            val out = decoder.dequeueOutputBuffer(info, if (queued) 0L else 2_000L)
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                pcm = decoder.outputFormat.pcmFormat()
                continue
            }
            if (out < 0) continue
            try {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    lastProgress = SystemClock.elapsedRealtime()
                    val fmt = pcm ?: decoder.getOutputFormat(out).pcmFormat().also { pcm = it }
                    val stride = fmt.width * fmt.channels
                    if (info.size % stride != 0) return false
                    if (skip < 0) {
                        skip = if (startUs > 0) 0 else analysisLeadFrames(delay, info.presentationTimeUs, fmt.rate, opus, inputRate)
                    }
                    val drop = minOf(skip, info.size / stride)
                    skip -= drop
                    val buffer = decoder.getOutputBuffer(out) ?: return false
                    buffer.order(ByteOrder.nativeOrder())
                    buffer.limit(info.offset + info.size)
                    buffer.position(info.offset + drop * stride)
                    val floatSource = if (fmt.width == 4) buffer.asFloatBuffer() else null
                    val shortSource = if (fmt.width == 2) buffer.asShortBuffer() else null
                    var left = info.size / stride - drop
                    while (left > 0) {
                        if (!canContinue()) return false
                        val frames = minOf(left, floats.size / fmt.channels)
                        val count = frames * fmt.channels
                        if (floatSource != null) floatSource.get(floats, 0, count)
                        else {
                            checkNotNull(shortSource).get(shorts, 0, count)
                            for (i in 0 until count) floats[i] = shorts[i] / 32768f
                        }
                        if (!consume(floats, frames, fmt.rate, fmt.channels)) return false
                        left -= frames
                    }
                }
            } finally {
                decoder.releaseOutputBuffer(out, false)
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return inputDone && skip == 0
        }
        return false
    } finally {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor.release() }
    }
}
