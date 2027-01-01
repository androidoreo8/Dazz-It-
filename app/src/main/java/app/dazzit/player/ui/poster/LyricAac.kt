package app.dazzit.player.ui.poster

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import app.dazzit.player.hardware.transferToRust
import java.nio.ByteBuffer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import uniffi.dazzit_core.lyricClipPcm

/** Keep only encoded packets (about 2 MB for the longest selection) until both tracks are ready. */
internal class LyricAac private constructor(val format: MediaFormat) {
    private val packets = mutableListOf<Pair<Long, ByteArray>>()

    fun write(muxer: MediaMuxer, track: Int) {
        val info = MediaCodec.BufferInfo()
        for ((time, data) in packets) {
            info.set(0, data.size, time, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            muxer.writeSampleData(track, ByteBuffer.wrap(data), info)
        }
    }

    companion object {
        private const val RATE = 48_000
        private const val FRAME_BYTES = 4 // stereo PCM16 from Rust

        suspend fun encode(context: Context, uri: Uri, segments: List<ClipSegment>): LyricAac {
            require(uri.scheme == "content" || uri.scheme == "file")
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
            }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            try {
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                val info = MediaCodec.BufferInfo()
                val limitUs = segments.sumOf { it.durationMs } * 1000
                var result: LyricAac? = null
                var line = 0
                var pcm = ByteArray(0)
                var offset = 0
                var frames = 0L
                var ended = false
                var idle = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    check(++idle < 1000) { "AAC encoder stalled" }
                    if (offset == pcm.size && line < segments.size) {
                        val segment = segments[line++]
                        val start = requireNotNull(segment.startMs)
                        require(start >= 0)
                        pcm = checkNotNull(context.contentResolver.openFileDescriptor(uri, "r")).use { fd ->
                            fd.transferToRust { lyricClipPcm(it, start.toULong(), segment.durationMs.toULong()) }
                        }
                        check(pcm.size.toLong() == segment.durationMs * 48 * FRAME_BYTES)
                        offset = 0
                    }
                    val input = if (ended) -1 else encoder.dequeueInputBuffer(10_000)
                    if (input >= 0) {
                        idle = 0
                        val pts = frames * 1_000_000 / RATE
                        if (offset == pcm.size) {
                            encoder.queueInputBuffer(input, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            ended = true
                        } else {
                            val buf = checkNotNull(encoder.getInputBuffer(input))
                            buf.clear()
                            val size = minOf(buf.remaining(), pcm.size - offset, 4096) / FRAME_BYTES * FRAME_BYTES
                            check(size > 0)
                            buf.put(pcm, offset, size)
                            encoder.queueInputBuffer(input, 0, size, pts, 0)
                            offset += size
                            frames += size / FRAME_BYTES
                        }
                    }
                    val output = encoder.dequeueOutputBuffer(info, if (input < 0) 10_000L else 0L)
                    if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        result = LyricAac(encoder.outputFormat)
                    } else if (output >= 0) {
                        idle = 0
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 &&
                            info.presentationTimeUs in 0L until limitUs) {
                            val data = ByteArray(info.size)
                            checkNotNull(encoder.getOutputBuffer(output)).get(data)
                            checkNotNull(result).packets.add(info.presentationTimeUs to data)
                        }
                        encoder.releaseOutputBuffer(output, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                encoder.stop()
                return checkNotNull(result).also { check(it.packets.isNotEmpty()) }
            } finally {
                encoder.release()
            }
        }
    }
}
