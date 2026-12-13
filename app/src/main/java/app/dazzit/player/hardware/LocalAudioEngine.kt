package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat as AndroidFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PeqProcessor
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

data class LoadedTrackInfo(
    val uri: Uri?,
    val title: String,
    val artist: String,
    val album: String,
    val codec: LocalCodec,
    val format: AudioFormat,
    val durationMs: Long,
    val bitrateKbps: Int,
)

/**
 * Real Android MediaExtractor + MediaCodec + AudioTrack playback engine
 * with live Parametric EQ DSP processing. Ready to be wired to any UI theme.
 */
class LocalAudioEngine(
    private val context: Context,
    private val audioManager: AudioManager,
) {
    private val isPlayingFlag = AtomicBoolean(false)
    private val isPausedFlag = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    private val eqPresetRef = AtomicReference<PeqPreset?>(null)
    private val volumeRef = AtomicReference(0.68f)
    private val duckGainTargetRef = AtomicReference(1.0f)
    private val seekRequestMs = AtomicReference<Long?>(null)
    private var playbackThread: Thread? = null

    fun inspectUri(uri: Uri): LoadedTrackInfo {
        var title = queryFileName(uri)?.substringBeforeLast('.') ?: "Local Track"
        var artist = "Unknown Artist"
        var album = "Local Storage"
        var durationMs = 0L
        var bitrateKbps = 0

        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
            durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            bitrateKbps = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
        } catch (_: Exception) {
        } finally {
            try {
                mmr.release()
            } catch (_: Exception) {
            }
        }

        val mime = context.contentResolver.getType(uri)
        val fileName = queryFileName(uri)
        var codec = LocalCodec.fromMimeOrExtension(mime, fileName)
        var sampleRate = 44100
        var channels = 2
        var bitDepth = 16

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val trackMime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (trackMime.startsWith("audio/")) {
                    codec = LocalCodec.fromMimeOrExtension(trackMime, fileName)
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (Build.VERSION.SDK_INT >= 30 && fmt.containsKey("bits-per-sample")) {
                        bitDepth = fmt.getInteger("bits-per-sample")
                    } else if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        bitDepth = when (fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                            AndroidFormat.ENCODING_PCM_FLOAT, AndroidFormat.ENCODING_PCM_32BIT -> 32
                            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 24
                            else -> 16
                        }
                    } else if (codec == LocalCodec.FLAC && sampleRate >= 88200) {
                        bitDepth = 24
                    }
                    if (durationMs <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                    break
                }
            }
        } catch (_: Exception) {
        } finally {
            extractor.release()
        }

        return LoadedTrackInfo(
            uri = uri,
            title = title,
            artist = artist,
            album = album,
            codec = codec,
            format = AudioFormat(sampleRate = sampleRate, bitDepth = bitDepth, channels = channels),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
        )
    }

    fun setEqPreset(preset: PeqPreset?) {
        eqPresetRef.set(preset)
    }

    fun setVolume(volume01: Float) {
        volumeRef.set(volume01.coerceIn(0f, 1f))
    }

    fun setDuckGain(gain01: Float) {
        duckGainTargetRef.set(gain01.coerceIn(0.15f, 1.0f))
    }

    fun seekTo(positionMs: Long) {
        seekRequestMs.set(positionMs.coerceAtLeast(0L))
    }

    fun pause() {
        isPausedFlag.set(true)
    }

    fun resume() {
        isPausedFlag.set(false)
    }

    fun stop() {
        stopRequested.set(true)
        isPausedFlag.set(false)
        isPlayingFlag.set(false)
        playbackThread?.join(500)
        playbackThread = null
    }

    fun playUri(
        uri: Uri,
        fadeInMs: Long = 0L,
        tierABitPerfectEncoding: Int? = null,
        tierASampleRate: Int = 0,
        tierAChannels: Int = 0,
        onTierChanged: (isBitPerfect: Boolean, androidEncoding: Int, sampleRate: Int, channels: Int) -> Unit = { _, _, _, _ -> },
        onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        onCompleted: () -> Unit,
        onError: (String) -> Unit,
    ) {
        stop()
        stopRequested.set(false)
        isPausedFlag.set(false)
        isPlayingFlag.set(true)

        playbackThread = Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            var track: AudioTrack? = null
            try {
                extractor.setDataSource(context, uri, null)
                var audioTrackIndex = -1
                var inputFormat: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        inputFormat = fmt
                        break
                    }
                }
                if (audioTrackIndex < 0 || inputFormat == null) {
                    onError("No audio stream found in selected file.")
                    return@Thread
                }
                extractor.selectTrack(audioTrackIndex)
                val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
                val durationMs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                    inputFormat.getLong(MediaFormat.KEY_DURATION) / 1000L
                } else 0L

                val mc = MediaCodec.createDecoderByType(mime)
                codec = mc
                mc.configure(inputFormat, null, null, 0)
                mc.start()

                var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                var pcmEncoding = AndroidFormat.ENCODING_PCM_16BIT
                var lastEqRef: PeqPreset? = eqPresetRef.get()
                var peqProcessor: PeqProcessor? = lastEqRef?.takeIf { PeqEngine.changesAudio(it) }
                    ?.let { PeqProcessor(it, sampleRate, channels) }
                var activeBitPerfectReported: Boolean? = null

                fun canUseTierABitPerfect(sr: Int, ch: Int, decodedEnc: Int): Boolean {
                    val targetEnc = tierABitPerfectEncoding ?: return false
                    if (sr != tierASampleRate || ch != tierAChannels) return false
                    if (decodedEnc == AndroidFormat.ENCODING_PCM_FLOAT) return false
                    val eqChanges = eqPresetRef.get()?.let { PeqEngine.changesAudio(it) } == true
                    if (eqChanges) return false
                    val volBypassed = volumeRef.get() >= 0.995f && duckGainTargetRef.get() >= 0.995f
                    if (!volBypassed) return false
                    return fadeInMs <= 0L
                }

                fun ensureAudioTrack(sr: Int, ch: Int, outEnc: Int, bitPerfectMode: Boolean): AudioTrack {
                    track?.let {
                        if (it.sampleRate == sr && it.channelCount == ch && it.audioFormat == outEnc) {
                            if (activeBitPerfectReported != bitPerfectMode) {
                                activeBitPerfectReported = bitPerfectMode
                                onTierChanged(bitPerfectMode, outEnc, sr, ch)
                            }
                            return it
                        }
                        it.stop()
                        it.release()
                    }
                    val chMask = if (ch == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO
                    val minBuf = AudioTrack.getMinBufferSize(sr, chMask, outEnc).coerceAtLeast(8192)
                    val created = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        .setAudioFormat(
                            AndroidFormat.Builder()
                                .setSampleRate(sr)
                                .setChannelMask(chMask)
                                .setEncoding(outEnc)
                                .build()
                        )
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .setBufferSizeInBytes(minBuf * 2)
                        .build()
                    val usbOut = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        .firstOrNull {
                            it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE ||
                                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                        }
                    if (usbOut != null) {
                        created.preferredDevice = usbOut
                    }
                    created.play()
                    track = created
                    if (activeBitPerfectReported != bitPerfectMode) {
                        activeBitPerfectReported = bitPerfectMode
                        onTierChanged(bitPerfectMode, outEnc, sr, ch)
                    }
                    return created
                }

                val bufferInfo = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false
                var lastPosReport = 0L
                var currentSmoothedGain = if (fadeInMs > 0L) 0.05f else volumeRef.get() * duckGainTargetRef.get()
                var playedFrames = 0L

                while (!stopRequested.get() && !sawOutputEos) {
                    if (isPausedFlag.get()) {
                        Thread.sleep(40)
                        continue
                    }

                    val seekTo = seekRequestMs.getAndSet(null)
                    if (seekTo != null) {
                        extractor.seekTo(seekTo * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        mc.flush()
                        sawInputEos = false
                    }

                    if (!sawInputEos) {
                        val inIdx = mc.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = mc.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                mc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                mc.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = mc.dequeueOutputBuffer(bufferInfo, 10_000)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = mc.outputFormat
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            pcmEncoding = if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            } else AndroidFormat.ENCODING_PCM_16BIT
                            peqProcessor = eqPresetRef.get()?.takeIf { PeqEngine.changesAudio(it) }
                                ?.let { PeqProcessor(it, sampleRate, channels) }
                        }

                        outIdx >= 0 -> {
                            val outBuf = mc.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                outBuf.order(ByteOrder.LITTLE_ENDIAN)

                                val useTierA = canUseTierABitPerfect(sampleRate, channels, pcmEncoding) &&
                                    (pcmEncoding == tierABitPerfectEncoding)
                                if (useTierA && tierABitPerfectEncoding != null) {
                                    val outTrack = ensureAudioTrack(sampleRate, channels, tierABitPerfectEncoding, bitPerfectMode = true)
                                    val bytesPerSample = when (pcmEncoding) {
                                        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                        AndroidFormat.ENCODING_PCM_32BIT -> 4
                                        else -> 2
                                    }
                                    playedFrames += (bufferInfo.size / (bytesPerSample * channels.coerceAtLeast(1)))
                                    outTrack.write(outBuf, bufferInfo.size, AudioTrack.WRITE_BLOCKING)
                                } else {
                                    val outTrack = ensureAudioTrack(
                                        sampleRate,
                                        channels,
                                        AndroidFormat.ENCODING_PCM_FLOAT,
                                        bitPerfectMode = false,
                                    )
                                    val floatSamples = toFloatSamples(outBuf, bufferInfo.size, pcmEncoding)
                                    val currentEq = eqPresetRef.get()
                                    if (currentEq !== lastEqRef) {
                                        lastEqRef = currentEq
                                        peqProcessor = currentEq?.takeIf { PeqEngine.changesAudio(it) }
                                            ?.let { PeqProcessor(it, sampleRate, channels) }
                                    }
                                    peqProcessor?.processInterleaved(floatSamples)

                                    val fadeInFrames = ((fadeInMs / 1000.0) * sampleRate).toLong().coerceAtLeast(1L)
                                    val fadeInEnv = if (fadeInMs > 0L && playedFrames < fadeInFrames) {
                                        (playedFrames.toFloat() / fadeInFrames.toFloat()).coerceIn(0.05f, 1f)
                                    } else {
                                        1f
                                    }
                                    val targetGain = volumeRef.get() * duckGainTargetRef.get() * fadeInEnv
                                    if (currentSmoothedGain < 0.999f || targetGain < 0.999f) {
                                        for (i in floatSamples.indices) {
                                            currentSmoothedGain += (targetGain - currentSmoothedGain) * 0.0025f
                                            floatSamples[i] *= currentSmoothedGain
                                        }
                                    }
                                    playedFrames += (floatSamples.size / channels.coerceAtLeast(1))
                                    outTrack.write(floatSamples, 0, floatSamples.size, AudioTrack.WRITE_BLOCKING)
                                }
                            }
                            mc.releaseOutputBuffer(outIdx, false)

                            val posMs = bufferInfo.presentationTimeUs / 1000L
                            if (posMs - lastPosReport >= 200L || posMs < lastPosReport) {
                                lastPosReport = posMs
                                onPosition(posMs, durationMs)
                            }

                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                sawOutputEos = true
                            }
                        }
                    }
                }
                if (!stopRequested.get()) {
                    onCompleted()
                }
            } catch (e: Exception) {
                if (!stopRequested.get()) {
                    onError(e.message ?: "Playback error")
                }
            } finally {
                isPlayingFlag.set(false)
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Exception) {
                }
                try {
                    codec?.stop()
                    codec?.release()
                } catch (_: Exception) {
                }
                try {
                    extractor.release()
                } catch (_: Exception) {
                }
            }
        }.apply { start() }
    }

    private fun toFloatSamples(buf: java.nio.ByteBuffer, byteCount: Int, encoding: Int): FloatArray {
        return when (encoding) {
            AndroidFormat.ENCODING_PCM_FLOAT -> {
                val count = byteCount / 4
                FloatArray(count).also { buf.asFloatBuffer().get(it) }
            }
            AndroidFormat.ENCODING_PCM_32BIT -> {
                val count = byteCount / 4
                val ints = IntArray(count)
                buf.asIntBuffer().get(ints)
                FloatArray(count) { ints[it] / Int.MAX_VALUE.toFloat() }
            }
            else -> {
                val count = byteCount / 2
                val shorts = ShortArray(count)
                buf.asShortBuffer().get(shorts)
                FloatArray(count) { shorts[it] / 32768.0f }
            }
        }
    }

    private fun queryFileName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }
}
