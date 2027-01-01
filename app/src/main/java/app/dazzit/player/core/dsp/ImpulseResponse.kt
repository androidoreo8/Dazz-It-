package app.dazzit.player.core.dsp

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A headphone or room correction recording: one channel for both ears, two for left and right,
 * or four for left to left, left to right, right to left and right to right.
 */
internal class ImpulseWave(val sampleRate: Int, val channels: List<FloatArray>) {
    val length: Int get() = channels[0].size

    companion object {
        const val MAX_FILE_BYTES = 32L * 1024 * 1024
        const val MAX_SECONDS = 3

        fun parse(wav: ByteArray): ImpulseWave {
            fun fail(why: String): Nothing = throw IOException(why)
            fun tag(at: Int) = String(wav, at, 4, Charsets.ISO_8859_1)
            fun u16(at: Int) = (wav[at].toInt() and 0xFF) or ((wav[at + 1].toInt() and 0xFF) shl 8)
            fun i32(at: Int) = u16(at) or (u16(at + 2) shl 16)
            if (wav.size < 44 || tag(0) != "RIFF" || tag(8) != "WAVE") fail("Choose a WAV file")

            var format = 0
            var channelCount = 0
            var rate = 0
            var bits = 0
            var dataAt = -1
            var dataSize = 0
            var at = 12
            while (at + 8 <= wav.size) {
                val size = i32(at + 4).toLong() and 0xFFFFFFFFL
                val body = at + 8
                when (tag(at)) {
                    "fmt " -> {
                        if (size < 16 || body + size > wav.size) fail("This WAV file is damaged")
                        format = u16(body)
                        channelCount = u16(body + 2)
                        rate = i32(body + 4)
                        bits = u16(body + 14)
                        // The "extensible" header keeps the real format in the first bytes of its GUID.
                        if (format == 0xFFFE && size >= 26) format = u16(body + 24)
                    }
                    "data" -> if (dataAt < 0) {
                        dataAt = body
                        dataSize = min(size, (wav.size - body).toLong()).toInt()
                    }
                }
                val next = body + size + (size and 1L)
                if (next > wav.size) break
                at = next.toInt()
            }
            if (dataAt < 0 || format == 0) fail("This WAV file is damaged")
            if (channelCount !in setOf(1, 2, 4)) fail("Use a WAV with 1, 2 or 4 channels")
            if (rate !in 8_000..768_000) fail("This sample rate isn't supported")
            val bytes = bits / 8
            val float = format == 3
            if (!(format == 1 && bits in setOf(16, 24, 32)) && !(float && bits == 32)) {
                fail("Use a 16, 24 or 32-bit WAV")
            }

            fun sample(p: Int): Float = when {
                float -> Float.fromBits(i32(p))
                bits == 16 -> u16(p).toShort() / 32_768f
                bits == 24 -> ((u16(p) shl 8) or ((wav[p + 2].toInt() and 0xFF) shl 24)) / 2_147_483_648f
                else -> i32(p) / 2_147_483_648f
            }
            val frames = dataSize / (bytes * channelCount)
            val all = List(channelCount) { ch ->
                FloatArray(frames) { n -> sample(dataAt + (n * channelCount + ch) * bytes) }
            }
            var peak = 0f
            for (channel in all) for (value in channel) {
                if (!value.isFinite()) fail("This WAV file is damaged")
                peak = max(peak, abs(value))
            }
            if (peak == 0f) fail("This file is silent")
            val floor = peak * 1e-5f
            var end = frames
            while (end > 1 && all.all { abs(it[end - 1]) < floor }) end--
            if (end > rate.toLong() * MAX_SECONDS) fail("Use a file up to $MAX_SECONDS seconds long")
            return ImpulseWave(rate, all.map { it.copyOf(end) })
        }
    }
}

/** One saved correction file. Playback asks for it by sample rate and never waits for it to be prepared. */
internal class ImpulseResponse(val name: String, private val read: () -> ImpulseWave) {
    private class PlanarPcm(val sampleRate: Int, val channels: Int, val bytes: ByteArray)

    // Retain only the encoded copy, not another full set of channel arrays.
    private val planarPcm by lazy {
        val wave = read()
        val bytes = ByteArray(wave.length * wave.channels.size * Float.SIZE_BYTES)
        val floats = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        for (channel in wave.channels) floats.put(channel)
        PlanarPcm(wave.sampleRate, wave.channels.size, bytes)
    }

    val sampleRateHz: Int get() = planarPcm.sampleRate
    val channelCount: Int get() = planarPcm.channels

    /** Shared read-only PCM in channel order, with all frames of each channel contiguous. */
    fun toPlanarPcmLeBytes(): ByteArray = planarPcm.bytes

    fun prepareNative(outputRate: Int): CompletableFuture<uniffi.dazzit_core.RustDspImpulse?> =
        CompletableFuture.supplyAsync({
            runCatching {
                uniffi.dazzit_core.RustDspImpulse(
                    sampleRateHz.toUInt(), channelCount.toUByte(), toPlanarPcmLeBytes(), outputRate.toUInt(),
                )
            }.getOrNull()
        }, worker)

    private class Slot {
        @Volatile var kernel: ConvolutionKernel? = null
    }

    private val slots = ConcurrentHashMap<Int, Slot>()

    /** Null until the file is ready, or for good when it can't be read. */
    fun kernel(sampleRate: Int): ConvolutionKernel? {
        slots[sampleRate]?.let { return it.kernel }
        val slot = Slot()
        slots.putIfAbsent(sampleRate, slot)?.let { return it.kernel }
        worker.execute { runCatching { slot.kernel = ConvolutionKernel.prepare(read(), sampleRate) } }
        return null
    }

    /** A processor of its own for one output, ready to use when the future completes. */
    fun convolver(sampleRate: Int): CompletableFuture<Convolver?> {
        kernel(sampleRate)
        // The worker runs one task at a time, so the kernel above is finished first.
        return CompletableFuture.supplyAsync({
            runCatching { slots[sampleRate]?.kernel?.let(::Convolver) }.getOrNull()
        }, worker)
    }

    private companion object {
        val worker = Executors.newSingleThreadExecutor { task ->
            Thread(task, "ImpulseResponse").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
        }
    }
}

/** The files the listener added, kept inside the app. */
internal class ImpulseLibrary(private val folder: File) {
    private val loaded = ConcurrentHashMap<String, ImpulseResponse>()

    fun names(): List<String> = folder.listFiles { file -> file.isFile && file.extension == EXTENSION }
        .orEmpty().map { it.nameWithoutExtension }.sortedWith(String.CASE_INSENSITIVE_ORDER)

    fun find(name: String): ImpulseResponse? {
        if (name.isBlank()) return null
        loaded[name]?.let { return it }
        val file = fileOf(name)
        if (!file.isFile) return null
        return loaded.getOrPut(name) { ImpulseResponse(name) { ImpulseWave.parse(file.readBytes()) } }
    }

    /** Checks the whole file first, so a bad one is never saved. Returns the name it was saved under. */
    fun add(displayName: String, bytes: ByteArray): String {
        ImpulseWave.parse(bytes)
        val name = displayName.substringBeforeLast('.').replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .trim(' ', '.').take(80).ifEmpty { "Correction" }
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Can't save this file")
        val scratch = File.createTempFile("new_", ".tmp", folder)
        try {
            scratch.writeBytes(bytes)
            val target = fileOf(name)
            if (!scratch.renameTo(target)) scratch.copyTo(target, overwrite = true)
        } finally {
            scratch.delete()
        }
        loaded.remove(name)
        return name
    }

    fun remove(name: String) {
        loaded.remove(name)
        fileOf(name).delete()
    }

    private fun fileOf(name: String) = File(folder, "${File(name).name}.$EXTENSION")

    private companion object {
        const val EXTENSION = "wav"
    }
}

/** A correction file converted to one output rate and split into blocks the player can apply quickly. */
internal class ConvolutionKernel private constructor(
    val block: Int,
    val fft: Fft,
    val straightRe: Array<FloatArray>,
    val straightIm: Array<FloatArray>,
    val crossRe: Array<FloatArray>?,
    val crossIm: Array<FloatArray>?,
) {
    val parts: Int get() = straightRe.size

    companion object {
        fun prepare(wave: ImpulseWave, sampleRate: Int): ConvolutionKernel {
            val taps = wave.channels.map { resample(it, wave.sampleRate, sampleRate) }
            val size = taps[0].size
            val silent = FloatArray(size)
            val ll = taps[0]
            val lr = if (taps.size == 4) taps[1] else silent
            val rl = if (taps.size == 4) taps[2] else silent
            val rr = when (taps.size) {
                4 -> taps[3]
                2 -> taps[1]
                else -> taps[0]
            }
            val gain = safeGain(ll, lr, rl, rr)

            // Left and right travel through one FFT as the real and imaginary halves of a single signal.
            // "straight" filters that signal, and "cross" filters its mirror image. With one shared
            // correction for both ears the mirror image cancels out and is skipped.
            val sRe = FloatArray(size) { gain * (ll[it] + rr[it]) / 2f }
            val sIm = FloatArray(size) { gain * (lr[it] - rl[it]) / 2f }
            val block = when {
                sampleRate <= 50_000 -> 1024
                sampleRate <= 100_000 -> 2048
                sampleRate <= 200_000 -> 4096
                else -> 8192
            }
            val fft = Fft(block * 2)
            val parts = (size + block - 1) / block
            fun split(source: FloatArray) = Array(parts) { p ->
                FloatArray(block * 2).also { source.copyInto(it, 0, p * block, min(size, (p + 1) * block)) }
            }
            val straightRe = split(sRe)
            val straightIm = split(sIm)
            for (p in 0 until parts) fft.forward(straightRe[p], straightIm[p])
            if (taps.size == 1) return ConvolutionKernel(block, fft, straightRe, straightIm, null, null)
            val crossRe = split(FloatArray(size) { gain * (ll[it] - rr[it]) / 2f })
            val crossIm = split(FloatArray(size) { gain * (lr[it] + rl[it]) / 2f })
            for (p in 0 until parts) fft.forward(crossRe[p], crossIm[p])
            return ConvolutionKernel(block, fft, straightRe, straightIm, crossRe, crossIm)
        }

        /** Turns the whole correction down so that its loudest boost can't clip. */
        private fun safeGain(ll: FloatArray, lr: FloatArray, rl: FloatArray, rr: FloatArray): Float {
            var size = 1024
            while (size < ll.size) size *= 2
            val fft = Fft(size)
            // Two real responses share each FFT; both are recovered from the mirrored halves.
            fun loudest(first: FloatArray, second: FloatArray): Float {
                val re = first.copyOf(size)
                val im = second.copyOf(size)
                fft.forward(re, im)
                var top = 0f
                for (k in 0..size / 2) {
                    val m = (size - k) and (size - 1)
                    val aRe = (re[k] + re[m]) / 2f
                    val aIm = (im[k] - im[m]) / 2f
                    val bRe = (im[k] + im[m]) / 2f
                    val bIm = (re[m] - re[k]) / 2f
                    top = max(top, sqrt(aRe * aRe + aIm * aIm) + sqrt(bRe * bRe + bIm * bIm))
                }
                return top
            }
            return 1f / max(1f, max(loudest(ll, rl), loudest(lr, rr)))
        }

        internal fun resample(taps: FloatArray, from: Int, to: Int): FloatArray {
            if (from == to) return taps
            val step = from.toDouble() / to
            val cutoff = min(1.0, 1.0 / step)
            val reach = SINC_ZEROS / cutoff
            // Keeps the part of the filter that rings just before the first sample.
            val lead = ceil(reach / step).toInt()
            val size = lead + ceil(taps.size / step).toInt() + lead
            return FloatArray(size) { n ->
                val centre = (n - lead) * step
                var sum = 0.0
                for (k in max(0, ceil(centre - reach).toInt())..min(taps.size - 1, (centre + reach).toInt())) {
                    val x = centre - k
                    val angle = PI * x * cutoff
                    val sinc = if (abs(angle) < 1e-9) 1.0 else sin(angle) / angle
                    val phase = PI * x / reach
                    val window = 0.42 + 0.5 * cos(phase) + 0.08 * cos(2 * phase)
                    sum += taps[k] * sinc * window
                }
                (sum * cutoff * step).toFloat()
            }
        }

        private const val SINC_ZEROS = 32.0
    }
}

/** Applies a [ConvolutionKernel] to stereo sound of any chunk size. Adds one block of delay, about 20 ms. */
internal class Convolver(private val kernel: ConvolutionKernel) {
    private val block = kernel.block
    private val size = block * 2
    private val historyRe = Array(kernel.parts) { FloatArray(size) }
    private val historyIm = Array(kernel.parts) { FloatArray(size) }
    private val inputRe = FloatArray(size)
    private val inputIm = FloatArray(size)
    private val sumRe = FloatArray(size)
    private val sumIm = FloatArray(size)
    private val outRe = FloatArray(block)
    private val outIm = FloatArray(block)
    private var newest = 0
    private var filled = 0

    val delayFrames: Int get() = block

    fun reset() {
        for (part in historyRe) part.fill(0f)
        for (part in historyIm) part.fill(0f)
        inputRe.fill(0f)
        inputIm.fill(0f)
        outRe.fill(0f)
        outIm.fill(0f)
        filled = 0
    }

    fun processInterleaved(samples: FloatArray) {
        var i = 0
        while (i + 1 < samples.size) {
            inputRe[block + filled] = samples[i]
            inputIm[block + filled] = samples[i + 1]
            samples[i] = outRe[filled]
            samples[i + 1] = outIm[filled]
            i += 2
            if (++filled == block) {
                runBlock()
                filled = 0
            }
        }
    }

    private fun runBlock() {
        newest = if (newest == 0) kernel.parts - 1 else newest - 1
        inputRe.copyInto(historyRe[newest])
        inputIm.copyInto(historyIm[newest])
        kernel.fft.forward(historyRe[newest], historyIm[newest])
        sumRe.fill(0f)
        sumIm.fill(0f)
        for (p in 0 until kernel.parts) {
            val at = (newest + p) % kernel.parts
            addStraight(historyRe[at], historyIm[at], kernel.straightRe[p], kernel.straightIm[p])
            if (kernel.crossRe != null && kernel.crossIm != null) {
                addCross(historyRe[at], historyIm[at], kernel.crossRe[p], kernel.crossIm[p])
            }
        }
        kernel.fft.inverse(sumRe, sumIm)
        sumRe.copyInto(outRe, 0, block, size)
        sumIm.copyInto(outIm, 0, block, size)
        inputRe.copyInto(inputRe, 0, block, size)
        inputIm.copyInto(inputIm, 0, block, size)
    }

    private fun addStraight(xRe: FloatArray, xIm: FloatArray, hRe: FloatArray, hIm: FloatArray) {
        for (k in 0 until size) {
            sumRe[k] += xRe[k] * hRe[k] - xIm[k] * hIm[k]
            sumIm[k] += xRe[k] * hIm[k] + xIm[k] * hRe[k]
        }
    }

    private fun addCross(xRe: FloatArray, xIm: FloatArray, hRe: FloatArray, hIm: FloatArray) {
        for (k in 0 until size) {
            val mirror = (size - k) and (size - 1)
            val re = xRe[mirror]
            val im = -xIm[mirror]
            sumRe[k] += re * hRe[k] - im * hIm[k]
            sumIm[k] += re * hIm[k] + im * hRe[k]
        }
    }
}

/** In-place FFT for power-of-two sizes. It holds no working state, so one instance can serve several threads. */
internal class Fft(private val size: Int) {
    private val cosines = FloatArray(size / 2) { cos(2.0 * PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { sin(2.0 * PI * it / size).toFloat() }

    init {
        require(size >= 2 && size and (size - 1) == 0)
    }

    fun forward(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val r = re[i]
                re[i] = re[j]
                re[j] = r
                val m = im[i]
                im[i] = im[j]
                im[j] = m
            }
        }
        var half = 1
        while (half < size) {
            val stride = size / (half * 2)
            var start = 0
            while (start < size) {
                for (k in 0 until half) {
                    val wr = cosines[k * stride]
                    val wi = -sines[k * stride]
                    val a = start + k
                    val b = a + half
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                }
                start += half * 2
            }
            half *= 2
        }
    }

    fun inverse(re: FloatArray, im: FloatArray) {
        // Swapping the two halves on the way in and out turns the forward transform into its inverse.
        forward(im, re)
        val scale = 1f / size
        for (i in 0 until size) {
            re[i] *= scale
            im[i] *= scale
        }
    }
}
