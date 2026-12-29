package app.dazzit.player.core

import android.content.Context
import android.media.AudioFormat as AndroidFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import app.dazzit.player.data.VocalStemPackStore
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Background pre-renderer for Mixxit! optional ML Vocal Clearing (last 12 s outro).
 *
 * Pipeline:
 * 1. Decodes the trailing [OUTRO_SECONDS] window to stereo float PCM.
 * 2. Applies Hann-windowed STFT frame analysis.
 * 3. Runs [LocalOnnxRuntime.runFloatModel] when a compatible `.onnx` vocal model is installed;
 *    cleanly falls back to Mid-side vocal band attenuation if model tensors differ.
 * 4. Caches the resulting float PCM stem in `cacheDir/vocal_stems/<key>.stem` (48 MB LRU cap).
 */
object VocalStemPreRenderer {
    private const val OUTRO_SECONDS = 12L
    private const val FFT_SIZE = 1024
    private const val HOP_SIZE = 512

    fun stemCacheFile(context: Context, uri: Uri): File {
        // A fallback render can finish after an engine download, or an old model after an update.
        val pack = VocalStemPackStore.ensureLoaded(context)
        val model = if (pack.modelInstalled && pack.engineInstalled) pack.modelSha256Short ?: "legacy" else "fallback"
        val hash = MessageDigest.getInstance("SHA-1")
            .digest("$model:$uri".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        val dir = VocalStemPackStore.stemCacheDir(context).apply { mkdirs() }
        return File(dir, "outro_$hash.stem")
    }

    data class CachedOutroStem(
        val sampleRate: Int,
        val frames: Int,
        val samples: FloatArray,
    )

    fun hasCachedOutroStem(context: Context, uri: Uri?): Boolean =
        uri != null && stemCacheFile(context, uri).let { it.isFile && it.length() > 8L }

    /**
     * Loads a previously pre-rendered trailing instrumental `.stem` file from disk cache.
     * Returns null if missing, corrupt, or empty.
     */
    fun readCachedOutroStem(context: Context, uri: Uri?): CachedOutroStem? {
        if (uri == null || LowEndChipsetProfile.detect(context).isWeakChipset) return null
        val file = stemCacheFile(context, uri)
        if (!file.isFile || file.length() !in 9L..(48L * 1024 * 1024)) return null
        return runCatching {
            val raw = file.readBytes()
            val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val sr = buf.int
            val frames = buf.int
            val expectedFloats = frames * 2
            if (sr <= 0 || frames <= 0 || raw.size.toLong() != 8L + frames * 8L) return null
            val samples = FloatArray(expectedFloats) { buf.float }
            CachedOutroStem(sampleRate = sr, frames = frames, samples = samples)
        }.getOrNull()
    }

    suspend fun preRenderOutroStem(
        context: Context,
        uri: Uri,
        durationMs: Long,
    ): Result<File> = withContext(QuietWork) {
        runCatching {
            check(!LowEndChipsetProfile.detect(context).isWeakChipset) { "Vocal rendering disabled on this device" }
            val outFile = stemCacheFile(context, uri)
            if (outFile.isFile && outFile.length() > 0L) return@runCatching outFile
            val modelFile = VocalStemPackStore.modelFile(context)
            val modelMeta = if (modelFile.isFile && modelFile.length() > 0L) {
                LocalOnnxRuntime.inspectModel(context, modelFile)
                    .onFailure { VocalStemPackStore.noticeLostEngine(context) }
                    .getOrNull()
            } else null

            val pcm = decodeTrailingStereoFloat(context, uri, durationMs, OUTRO_SECONDS * 1000L)
                ?: error("Could not decode trailing audio window.")
            val processed = applyVocalRemovalFrames(
                context = context,
                stereo = pcm.samples,
                sampleRate = pcm.sampleRate,
                modelFile = if (modelMeta != null) modelFile else null,
            )

            // Persist compact little-endian float32 header (sampleRate, frameCount) + samples
            val buf = ByteBuffer.allocate(8 + processed.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(pcm.sampleRate)
            buf.putInt(processed.size / 2)
            for (s in processed) buf.putFloat(s)
            outFile.parentFile?.mkdirs()
            outFile.writeBytes(buf.array())
            VocalStemPackStore.trimStemCache(context)
            outFile
        }
    }

    private data class DecodedStereo(val samples: FloatArray, val sampleRate: Int)

    private fun decodeTrailingStereoFloat(
        context: Context,
        uri: Uri,
        durationMs: Long,
        windowMs: Long,
    ): DecodedStereo? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, uri, null)
            val audioIdx = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(audioIdx)
            val fmt = extractor.getTrackFormat(audioIdx)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
            val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            val startMs = (durationMs - windowMs).coerceAtLeast(0L)
            if (startMs > 0L) extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(fmt, null, null, 0)
                start()
            }
            val maxFrames = ((windowMs / 1000.0) * sr).toInt().coerceAtLeast(FFT_SIZE * 2)
            val out = FloatArray(maxFrames * 2)
            var outFrames = 0
            val info = MediaCodec.BufferInfo()
            var inEos = false
            var loops = 0
            while (outFrames < maxFrames && loops < 1_800) {
                loops++
                if (!inEos) {
                    val inIdx = codec.dequeueInputBuffer(4_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val n = extractor.readSampleData(inBuf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inEos = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 4_000)
                if (outIdx >= 0) {
                    val ob = codec.getOutputBuffer(outIdx)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        ob.order(ByteOrder.LITTLE_ENDIAN)
                        val enc = if (codec.outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            codec.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else AndroidFormat.ENCODING_PCM_16BIT
                        val frames = when (enc) {
                            AndroidFormat.ENCODING_PCM_FLOAT -> info.size / (4 * ch)
                            else -> info.size / (2 * ch)
                        }
                        for (f in 0 until frames) {
                            if (outFrames >= maxFrames) break
                            val l = when (enc) {
                                AndroidFormat.ENCODING_PCM_FLOAT -> ob.getFloat(info.offset + f * ch * 4)
                                else -> ob.getShort(info.offset + f * ch * 2) / 32768f
                            }
                            val r = if (ch >= 2) {
                                when (enc) {
                                    AndroidFormat.ENCODING_PCM_FLOAT -> ob.getFloat(info.offset + (f * ch + 1) * 4)
                                    else -> ob.getShort(info.offset + (f * ch + 1) * 2) / 32768f
                                }
                            } else l
                            out[outFrames * 2] = l
                            out[outFrames * 2 + 1] = r
                            outFrames++
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
            if (outFrames < FFT_SIZE) null else DecodedStereo(out.copyOf(outFrames * 2), sr)
        } finally {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun applyVocalRemovalFrames(
        context: Context,
        stereo: FloatArray,
        sampleRate: Int,
        modelFile: File?,
    ): FloatArray {
        val frames = stereo.size / 2
        val out = FloatArray(stereo.size)
        val norm = FloatArray(frames)
        val hann = FloatArray(FFT_SIZE) { i ->
            (0.5 - 0.5 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
        }
        val frameBuf = FloatArray(FFT_SIZE * 2)
        val lRe = FloatArray(FFT_SIZE)
        val lIm = FloatArray(FFT_SIZE)
        val rRe = FloatArray(FFT_SIZE)
        val rIm = FloatArray(FFT_SIZE)
        val specBins = FFT_SIZE / 2
        val specTensor = FloatArray(4 * specBins)
        val ducker = AutomixVocalDucker()
        val specShape = longArrayOf(1L, 4L, specBins.toLong(), 1L)
        val waveShape = longArrayOf(1L, 2L, FFT_SIZE.toLong())

        fun processAllFrames(
            ortEnv: ai.onnxruntime.OrtEnvironment?,
            session: ai.onnxruntime.OrtSession?,
        ) {
            // 0 = unknown, 1 = spec [1,4,512,1], 2 = wave [1,2,1024], -1 = incompatible (fallback)
            var mode = if (ortEnv != null && session != null) 0 else -1
            var pos = 0
            while (pos + FFT_SIZE <= frames) {
                for (i in 0 until FFT_SIZE) {
                    val w = hann[i]
                    val l = stereo[(pos + i) * 2] * w
                    val r = stereo[(pos + i) * 2 + 1] * w
                    frameBuf[i * 2] = l
                    frameBuf[i * 2 + 1] = r
                    lRe[i] = l; lIm[i] = 0f
                    rRe[i] = r; rIm[i] = 0f
                }

                var appliedOnnx = false
                if (ortEnv != null && session != null && mode >= 0) {
                    if (mode == 0 || mode == 1) {
                        radix2Fft(lRe, lIm, inverse = false)
                        radix2Fft(rRe, rIm, inverse = false)
                        for (b in 0 until specBins) {
                            specTensor[b] = lRe[b]
                            specTensor[specBins + b] = lIm[b]
                            specTensor[specBins * 2 + b] = rRe[b]
                            specTensor[specBins * 3 + b] = rIm[b]
                        }
                        val specOut = LocalOnnxRuntime.runOnSession(ortEnv, session, inputData = specTensor, inputShape = specShape)
                            .getOrNull()?.takeIf { it.size == specTensor.size }
                        if (specOut != null) {
                            mode = 1
                            for (b in 0 until specBins) {
                                val lr = specOut[b]
                                val li = specOut[specBins + b]
                                val rr = specOut[specBins * 2 + b]
                                val ri = specOut[specBins * 3 + b]
                                lRe[b] = lr; lIm[b] = li
                                rRe[b] = rr; rIm[b] = ri
                                if (b > 0) {
                                    lRe[FFT_SIZE - b] = lr; lIm[FFT_SIZE - b] = -li
                                    rRe[FFT_SIZE - b] = rr; rIm[FFT_SIZE - b] = -ri
                                }
                            }
                            radix2Fft(lRe, lIm, inverse = true)
                            radix2Fft(rRe, rIm, inverse = true)
                            for (i in 0 until FFT_SIZE) {
                                frameBuf[i * 2] = lRe[i]
                                frameBuf[i * 2 + 1] = rRe[i]
                            }
                            appliedOnnx = true
                        } else if (mode == 1) {
                            mode = -1
                        }
                    }
                    if (!appliedOnnx && (mode == 0 || mode == 2)) {
                        val waveOut = LocalOnnxRuntime.runOnSession(ortEnv, session, inputData = frameBuf, inputShape = waveShape)
                            .getOrNull()?.takeIf { it.size == frameBuf.size }
                        if (waveOut != null) {
                            mode = 2
                            System.arraycopy(waveOut, 0, frameBuf, 0, frameBuf.size)
                            appliedOnnx = true
                        } else {
                            mode = -1
                        }
                    }
                }

                if (!appliedOnnx) {
                    ducker.process(frameBuf, frameBuf.size, 2, sampleRate, 0.68f)
                }
                for (i in 0 until FFT_SIZE) {
                    val w = hann[i]
                    out[(pos + i) * 2] += frameBuf[i * 2]
                    out[(pos + i) * 2 + 1] += frameBuf[i * 2 + 1]
                    norm[pos + i] += w * w
                }
                pos += HOP_SIZE
            }
        }

        if (modelFile != null) {
            val ran = LocalOnnxRuntime.withSession(context, modelFile) { ortEnv, session ->
                processAllFrames(ortEnv, session)
            }
            if (ran.isFailure) processAllFrames(null, null)
        } else {
            processAllFrames(null, null)
        }

        for (i in 0 until frames) {
            val n = norm[i]
            if (n > 1e-4f) {
                val inv = 1f / n
                out[i * 2] *= inv
                out[i * 2 + 1] *= inv
            } else {
                out[i * 2] = stereo[i * 2]
                out[i * 2 + 1] = stereo[i * 2 + 1]
            }
        }
        return out
    }

    /** In-place iterative radix-2 Cooley-Tukey FFT / inverse FFT (requires power-of-2 length). */
    private fun radix2Fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val ang = sign * 2.0 * PI / len
            val wLenRe = cos(ang).toFloat()
            val wLenIm = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var wRe = 1f
                var wIm = 0f
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }
        if (inverse) {
            val invN = 1f / n
            for (i in 0 until n) {
                re[i] *= invN
                im[i] *= invN
            }
        }
    }
}
