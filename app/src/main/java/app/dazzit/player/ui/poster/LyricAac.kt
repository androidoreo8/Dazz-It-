package app.dazzit.player.ui.poster

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import app.dazzit.player.hardware.transferToRust
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import uniffi.dazzit_core.lyricClipPcm

/** The chosen parts of one song as AAC. About 2 MB for the longest selection, so it stays in memory. */
internal class LyricAac private constructor(val format: MediaFormat) {
    private class Packet(val timeUs: Long, val data: ByteArray)

    private val packets = mutableListOf<Packet>()
    private var next = 0

    fun rewind() {
        next = 0
    }

    /** Writes what is due up to [untilUs]. */
    fun write(muxer: MediaMuxer, track: Int, untilUs: Long) {
        val info = MediaCodec.BufferInfo()
        while (next < packets.size && packets[next].timeUs <= untilUs) {
            val packet = packets[next++]
            info.set(0, packet.data.size, packet.timeUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            muxer.writeSampleData(track, ByteBuffer.wrap(packet.data), info)
        }
    }

    companion object {
        private const val RATE = 48_000
        private const val FRAME_BYTES = 4 // stereo PCM16 from Rust

        /** Everything is decoded in Rust. An AAC file it cannot read keeps its own packets instead. */
        suspend fun load(context: Context, uri: Uri, ranges: List<AudioRange>): LyricAac {
            require(uri.scheme == "content" || uri.scheme == "file")
            require(ranges.isNotEmpty() && ranges.all { it.startMs >= 0 })
            return try {
                encode(context, uri, ranges)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                try {
                    copy(context, uri, ranges)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    throw error
                }
            }
        }

        private suspend fun copy(context: Context, uri: Uri, ranges: List<AudioRange>): LyricAac {
            val source = MediaExtractor()
            try {
                source.setDataSource(context, uri, null)
                val index = (0 until source.trackCount).first {
                    val format = source.getTrackFormat(it)
                    format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC && format.containsKey("csd-0")
                }
                source.selectTrack(index)
                val result = LyricAac(source.getTrackFormat(index))
                val buffer = ByteBuffer.allocateDirect(256 * 1024)
                var offset = 0L
                for (range in ranges) {
                    val start = range.startMs * 1000
                    val length = range.durationMs * 1000
                    source.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    while (source.sampleTime in 0L until start + length) {
                        currentCoroutineContext().ensureActive()
                        val time = source.sampleTime - start
                        if (time >= 0) {
                            check(source.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0)
                            buffer.clear()
                            val data = ByteArray(source.readSampleData(buffer, 0))
                            buffer.get(data)
                            result.packets += Packet(offset + time, data)
                        }
                        if (!source.advance()) break
                    }
                    offset += length
                }
                check(result.packets.isNotEmpty())
                return result
            } finally {
                source.release()
            }
        }

        private suspend fun encode(context: Context, uri: Uri, ranges: List<AudioRange>): LyricAac {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
            }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            try {
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                val info = MediaCodec.BufferInfo()
                val limitUs = ranges.sumOf { it.durationMs } * 1000
                var result: LyricAac? = null
                var part = 0
                var pcm = ByteArray(0)
                var offset = 0
                var frames = 0L
                var ended = false
                var idle = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    check(++idle < 1000) { "AAC encoder stalled" }
                    if (offset == pcm.size && part < ranges.size) {
                        val range = ranges[part++]
                        pcm = checkNotNull(context.contentResolver.openFileDescriptor(uri, "r")).use { fd ->
                            fd.transferToRust {
                                lyricClipPcm(it, range.startMs.toULong(), range.durationMs.toULong(), range.fadeOutMs.toULong())
                            }
                        }
                        check(pcm.size.toLong() == range.durationMs * 48 * FRAME_BYTES)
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
                            checkNotNull(result).packets += Packet(info.presentationTimeUs, data)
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
