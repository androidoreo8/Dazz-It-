package app.dazzit.player.core

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import uniffi.dazzit_core.SpectrumScan
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun ByteArray.spectrumFloats(columns: Int, bins: Int): FloatArray {
    require(size == columns * bins * Float.SIZE_BYTES)
    return FloatArray(columns * bins).also {
        ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it)
    }
}

internal data class DecodedWindows(
    val sampleRate: Int,
    val channels: Int,
    val encoding: Int,
    val durationMs: Long,
)

/** Retain each view's seek spacing, codec timeouts and PCM formats. One
 * interleaved float buffer is reused for the entire scan at a given format. */
internal suspend fun <T> withSpectrumWindows(
    context: Context,
    uri: Uri,
    fallbackDurationMs: Long,
    fallbackRate: Int,
    fallbackChannels: Int,
    columns: Int,
    bins: Int,
    detailed: Boolean,
    finish: suspend (SpectrumScan, DecodedWindows) -> T?,
): T? {
    if (columns !in 1..768 || bins !in 1..384) return null
    val coroutine = currentCoroutineContext()
    coroutine.ensureActive()
    return try {
        val scan = SpectrumScan(columns, bins, detailed)
        try {
            val format = decodeWindows(context, uri, fallbackDurationMs, fallbackRate,
                fallbackChannels, columns, detailed, scan) ?: return null
            coroutine.ensureActive()
            finish(scan, format)
        } finally {
            scan.close()
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null
    }
}

private suspend fun decodeWindows(
    context: Context,
    uri: Uri,
    fallbackDurationMs: Long,
    fallbackRate: Int,
    fallbackChannels: Int,
    columns: Int,
    detailed: Boolean,
    scan: SpectrumScan,
): DecodedWindows? {
    val coroutine = currentCoroutineContext()
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
        extractor.setDataSource(context, uri, null)
        var audioTrackIdx = -1
        var trackFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                audioTrackIdx = i
                trackFormat = fmt
                break
            }
        }
        if (audioTrackIdx < 0 || trackFormat == null) return null

        val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return null
        val durationUs = if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
            trackFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
        } else {
            fallbackDurationMs * 1000L
        }
        if (durationUs <= 0L) return null

        extractor.selectTrack(audioTrackIdx)
        val decoder = MediaCodec.createDecoderByType(mime)
        codec = decoder
        decoder.configure(trackFormat, null, null, 0)
        decoder.start()

        var sampleRate = trackFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, fallbackRate)
        var channels = trackFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, fallbackChannels)
        var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
        ) {
            trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }

        val info = MediaCodec.BufferInfo()
        var bytes = ByteArray(0)
        var pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val maxSamplesPerSlice = if (detailed) 4096 else 1024

        for (col in 0 until columns) {
            coroutine.ensureActive()
            pcm.clear()
            val targetUs = ((durationUs * col.toDouble()) / columns.toDouble()).toLong()
                .coerceIn(0L, maxOf(0L, durationUs - (if (detailed) 40_000L else 50_000L)))
            extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            runCatching { decoder.flush() }

            var collected = 0
            var sawEos = false
            var iter = 0
            while (collected < maxSamplesPerSlice && !sawEos && iter < (if (detailed) 14 else 16)) {
                coroutine.ensureActive()
                iter++
                val inIdx = decoder.dequeueInputBuffer(if (detailed) 3_500L else 4_000L)
                if (inIdx >= 0) {
                    val inBuf = decoder.getInputBuffer(inIdx)
                    val sz = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                    if (sz < 0) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        sawEos = true
                    } else {
                        decoder.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(info, if (detailed) 5_000L else 6_000L)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = decoder.outputFormat
                    val newRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                    val newChannels = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                    if (collected > 0 && (sampleRate != newRate || channels != newChannels)) return null
                    sampleRate = newRate
                    channels = newChannels
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                        outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                    ) {
                        pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    }
                } else if (outIdx >= 0) {
                    try {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            val bps = when (pcmEncoding) {
                                AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_32BIT -> 4
                                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                AudioFormat.ENCODING_PCM_16BIT -> 2
                                else -> return null
                            }
                            if (channels !in 1..32) return null
                            val frameBytes = bps * channels
                            val capacity = maxSamplesPerSlice * channels * Float.SIZE_BYTES
                            if (bytes.size != capacity) {
                                if (collected != 0) return null
                                bytes = ByteArray(capacity)
                                pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                            }
                            while (collected < maxSamplesPerSlice && outBuf.remaining() >= frameBytes) {
                                repeat(channels) {
                                    val s = when (pcmEncoding) {
                                        AudioFormat.ENCODING_PCM_FLOAT -> outBuf.float
                                        AudioFormat.ENCODING_PCM_32BIT -> outBuf.int / 2147483648f
                                        AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                                            val b0 = outBuf.get().toInt() and 0xFF
                                            val b1 = outBuf.get().toInt() and 0xFF
                                            val b2 = outBuf.get().toInt()
                                            ((b2 shl 16) or (b1 shl 8) or b0) / 8388608f
                                        }
                                        else -> outBuf.short / 32768f
                                    }
                                    pcm.put(s)
                                }
                                collected++
                            }
                        }
                    } finally {
                        decoder.releaseOutputBuffer(outIdx, false)
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawEos = true
                }
            }
            coroutine.ensureActive()
            if (!scan.push(bytes, collected, sampleRate, channels)) return null
        }
        return DecodedWindows(sampleRate, channels, pcmEncoding, (durationUs / 1000L).coerceAtLeast(fallbackDurationMs))
    } finally {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { extractor.release() }
    }
}

private fun MediaFormat.getIntegerOrDefault(key: String, fallback: Int): Int =
    if (containsKey(key)) getInteger(key).coerceAtLeast(1) else fallback.coerceAtLeast(1)
