package app.dazzit.player.ui.poster

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class ClipSegment(val startMs: Long?, val durationMs: Long)

/** Preserve compatible AAC; convert only the selected ranges for other sources. */
internal object LyricVideo {
    private const val WIDTH = 720
    private const val HEIGHT = 1280
    private const val FPS = 15

    private fun audioTrack(context: Context, uri: Uri, extractor: MediaExtractor): MediaFormat {
        require(uri.scheme == "content" || uri.scheme == "file")
        extractor.setDataSource(context, uri, null)
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC &&
                format.containsKey("csd-0") && !format.containsKey("crypto-mode")) {
                extractor.selectTrack(index)
                return format
            }
        }
        error("No compatible audio")
    }

    suspend fun write(context: Context, file: File, spec: PosterSpec, segments: List<ClipSegment>, audio: Uri?) {
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val extractor = audio?.let { MediaExtractor() }
            try {
                val passthrough = if (audio != null && extractor != null)
                    runCatching { audioTrack(context, audio, extractor) }.getOrNull() else null
                val converted = if (audio != null && passthrough == null)
                    LyricAac.encode(context, audio, segments) else null
                val audioIndex = (passthrough ?: converted?.format)?.let(muxer::addTrack) ?: -1
                encode(muxer, spec, segments.map { it.durationMs })
                if (converted != null) converted.write(muxer, audioIndex)
                else if (extractor != null) copyAudio(extractor, muxer, audioIndex, segments)
                muxer.stop()
            } finally {
                extractor?.release()
            }
        } finally {
            muxer.release()
        }
    }

    private suspend fun copyAudio(source: MediaExtractor, muxer: MediaMuxer, track: Int, segments: List<ClipSegment>) {
        val buffer = ByteBuffer.allocateDirect(256 * 1024)
        val info = MediaCodec.BufferInfo()
        var offset = 0L
        for (segment in segments) {
            val start = requireNotNull(segment.startMs) * 1000
            val end = start + segment.durationMs * 1000
            source.seekTo(start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var written = false
            while (source.sampleTime in 0L until end) {
                currentCoroutineContext().ensureActive()
                val time = source.sampleTime
                if (time >= start) {
                    check(source.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0)
                    buffer.clear()
                    val size = source.readSampleData(buffer, 0)
                    check(size > 0)
                    info.set(0, size, offset + time - start, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(track, buffer, info)
                    written = true
                }
                if (!source.advance()) break
            }
            check(written)
            offset += end - start
        }
    }

    private suspend fun encode(muxer: MediaMuxer, spec: PosterSpec, durations: List<Long>) {
        val card = LyricPosterRenderer.card(spec, WIDTH / 1080f, durations)
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pixels = IntArray(WIDTH * HEIGHT)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, WIDTH, HEIGHT).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_400_000)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val duration = durations.sum()
            var track = -1
            var frame = 0L
            var ended = false
            var idle = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                check(++idle < 1000) { "Video encoder stalled" }
                val input = if (ended) -1 else codec.dequeueInputBuffer(10_000)
                if (input >= 0) {
                    idle = 0
                    val pts = frame++ * 1_000_000 / FPS
                    if (pts >= duration * 1000) {
                        codec.queueInputBuffer(input, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        ended = true
                    } else {
                        canvas.drawBitmap(card.background, 0f, 0f, null)
                        card.drawAt(canvas, pts / 1000)
                        bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                        val image = checkNotNull(codec.getInputImage(input))
                        fill(image, pixels)
                        codec.queueInputBuffer(input, 0, WIDTH * HEIGHT * 3 / 2, pts, 0)
                    }
                }
                val output = codec.dequeueOutputBuffer(info, if (input < 0) 10_000L else 0L)
                if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (output >= 0) {
                    idle = 0
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(track, checkNotNull(codec.getOutputBuffer(output)), info)
                    }
                    codec.releaseOutputBuffer(output, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            codec.stop()
        } finally {
            codec.release()
            bitmap.recycle()
            card.background.recycle()
        }
    }

    // BT.601 limited range. Flexible YUV can expose separate or interleaved chroma planes.
    private fun fill(image: Image, pixels: IntArray) {
        val (y, u, v) = image.planes
        val luma = y.buffer
        val blue = u.buffer
        val red = v.buffer
        val ys = y.pixelStride
        val us = u.pixelStride
        val vs = v.pixelStride
        var index = 0
        for (row in 0 until HEIGHT) {
            var yi = row * y.rowStride
            var ui = row / 2 * u.rowStride
            var vi = row / 2 * v.rowStride
            for (col in 0 until WIDTH) {
                val rgb = pixels[index++]
                val r = rgb shr 16 and 255
                val g = rgb shr 8 and 255
                val b = rgb and 255
                luma.put(yi, (((66*r + 129*g + 25*b + 128) shr 8) + 16).toByte())
                yi += ys
                if ((row or col) and 1 == 0) {
                    blue.put(ui, (((-38*r - 74*g + 112*b + 128) shr 8) + 128).toByte())
                    red.put(vi, (((112*r - 94*g - 18*b + 128) shr 8) + 128).toByte())
                    ui += us
                    vi += vs
                }
            }
        }
    }
}
