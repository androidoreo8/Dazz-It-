package app.dazzit.player.core

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * Clean-room local MP3 -> M4A (AAC-LC) converter using Android's built-in
 * MediaExtractor + MediaCodec + MediaMuxer pipeline.
 * Runs off the main thread and writes to a sibling `.m4a` file without deleting the source.
 */
object Mp3ToM4aConverter {
    suspend fun convert(
        context: Context,
        sourceUri: Uri,
        outputFile: File,
        bitrateBps: Int = 256_000,
        onProgress: (Float) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = MediaExtractor()
            var decoder: MediaCodec? = null
            var encoder: MediaCodec? = null
            var muxer: MediaMuxer? = null
            var muxerStarted = false
            try {
                extractor.setDataSource(context, sourceUri, null)
                var audioTrackIndex = -1
                var inputFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        inputFormat = fmt
                        break
                    }
                }
                require(audioTrackIndex >= 0 && inputFormat != null) { "No audio track found in source file." }
                extractor.selectTrack(audioTrackIndex)

                val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)!!
                val sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
                } else {
                    1L
                }

                decoder = MediaCodec.createDecoderByType(inputMime).apply {
                    configure(inputFormat, null, null, 0)
                    start()
                }

                val encFormat = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    sampleRate,
                    channelCount,
                ).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
                }
                encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                    configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    start()
                }

                outputFile.parentFile?.mkdirs()
                muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var muxerTrack = -1

                val decInfo = MediaCodec.BufferInfo()
                val encInfo = MediaCodec.BufferInfo()
                var extractorDone = false
                var decoderDone = false
                var encoderDone = false
                val timeoutUs = 10_000L

                while (!encoderDone) {
                    if (!extractorDone) {
                        val inIdx = decoder.dequeueInputBuffer(timeoutUs)
                        if (inIdx >= 0) {
                            val inBuf: ByteBuffer? = decoder.getInputBuffer(inIdx)
                            val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                            } else {
                                val pts = extractor.sampleTime
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                onProgress((pts.toFloat() / durationUs.toFloat()).coerceIn(0f, 0.99f))
                                extractor.advance()
                            }
                        }
                    }

                    if (!decoderDone) {
                        val outIdx = decoder.dequeueOutputBuffer(decInfo, timeoutUs)
                        if (outIdx >= 0) {
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            val encInIdx = encoder.dequeueInputBuffer(timeoutUs)
                            if (encInIdx >= 0) {
                                val encInBuf = encoder.getInputBuffer(encInIdx)
                                encInBuf?.clear()
                                if (outBuf != null && decInfo.size > 0) {
                                    outBuf.position(decInfo.offset)
                                    outBuf.limit(decInfo.offset + decInfo.size)
                                    encInBuf?.put(outBuf)
                                }
                                val flags = if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    decoderDone = true
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                } else 0
                                encoder.queueInputBuffer(encInIdx, 0, decInfo.size, decInfo.presentationTimeUs, flags)
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                        }
                    }

                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, timeoutUs)
                    when {
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(!muxerStarted) { "Muxer format changed twice." }
                            muxerTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        encOutIdx >= 0 -> {
                            val encOutBuf = encoder.getOutputBuffer(encOutIdx)
                            if (encOutBuf != null && encInfo.size > 0 && muxerStarted &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                encOutBuf.position(encInfo.offset)
                                encOutBuf.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxerTrack, encOutBuf, encInfo)
                            }
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                            }
                            encoder.releaseOutputBuffer(encOutIdx, false)
                        }
                    }
                }
                onProgress(1f)
                outputFile
            } finally {
                runCatching { extractor.release() }
                runCatching { decoder?.stop(); decoder?.release() }
                runCatching { encoder?.stop(); encoder?.release() }
                runCatching {
                    if (muxerStarted) muxer?.stop()
                    muxer?.release()
                }
            }
        }
    }
}
