package app.dazzit.player.core.dsd

import app.dazzit.player.core.LocalCodec
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class DopPackResult(
    val samplesMsbI32: IntArray,
    val dopFrames: Int,
    val nextOddMarker: Boolean,
)

/**
 * Clean-room DoP v1.1 packer and 1-bit DSD stream reader/decimator:
 * - Converts DSF (block-interleaved, LSB-first if bitsPerSample == 1) and DFF (byte-interleaved, MSB-first)
 *   into chronological MSB-first per-channel byte blocks.
 * - Packs 16 DSD bits (2 chronological bytes) per channel into 24-bit DoP PCM words with alternating
 *   0x05 / 0xFA MSB marker bytes (stored MSB-justified in 32-bit `i32` or packed 24-bit/32-bit LE).
 * - Provides a two-stage FIR low-pass decimator for Tier C playback / active DSP.
 */
object DopPacker {
    const val DOP_MARKER_EVEN = 0x05
    const val DOP_MARKER_ODD = 0xFA

    val BIT_REVERSE_LUT = ByteArray(256) { v ->
        var x = v
        var rev = 0
        repeat(8) {
            rev = (rev shl 1) or (x and 1)
            x = x ushr 1
        }
        rev.toByte()
    }

    fun markerFor(isOddFrame: Boolean): Int = if (isOddFrame) DOP_MARKER_ODD else DOP_MARKER_EVEN

    /**
     * Pack two chronological MSB-first DSD bytes into a signed 32-bit MSB-justified DoP word:
     * `[31..24]=marker`, `[23..16]=b0`, `[15..8]=b1`, `[7..0]=0`.
     */
    fun packDopWordMsbI32(b0Msb: Int, b1Msb: Int, marker: Int): Int =
        ((marker and 0xFF) shl 24) or
            ((b0Msb and 0xFF) shl 16) or
            ((b1Msb and 0xFF) shl 8)

    /**
     * Pack chronological MSB-first per-channel DSD byte arrays into interleaved MSB-justified DoP `i32` words.
     * `bytesPerChannel` must be even (2 DSD bytes = 16 DSD bits = 1 DoP PCM frame).
     */
    fun packMsbChannelsToDopI32(
        channelBytesMsb: Array<ByteArray>,
        bytesPerChannel: Int,
        startOddMarker: Boolean,
    ): DopPackResult {
        val ch = channelBytesMsb.size
        val frames = bytesPerChannel / 2
        val out = IntArray(frames * ch)
        var odd = startOddMarker
        var outIdx = 0
        for (f in 0 until frames) {
            val byteIdx = f * 2
            val marker = markerFor(odd)
            for (c in 0 until ch) {
                val b0 = channelBytesMsb[c][byteIdx].toInt() and 0xFF
                val b1 = channelBytesMsb[c][byteIdx + 1].toInt() and 0xFF
                out[outIdx++] = packDopWordMsbI32(b0, b1, marker)
            }
            odd = !odd
        }
        return DopPackResult(out, frames, odd)
    }

    /**
     * Write MSB-justified 32-bit DoP words into 3-byte little-endian packed PCM (`ENCODING_PCM_24BIT_PACKED`).
     */
    fun writeDopI32AsPacked24Le(dopMsbI32: IntArray, count: Int, outBytes: ByteArray): Int {
        var o = 0
        for (i in 0 until count) {
            val w = dopMsbI32[i]
            outBytes[o++] = ((w ushr 8) and 0xFF).toByte()
            outBytes[o++] = ((w ushr 16) and 0xFF).toByte()
            outBytes[o++] = ((w ushr 24) and 0xFF).toByte()
        }
        return o
    }

    /**
     * Write MSB-justified 32-bit DoP words into 4-byte little-endian PCM (`ENCODING_PCM_32BIT`).
     */
    fun writeDopI32As32Le(dopMsbI32: IntArray, count: Int, outBytes: ByteArray): Int {
        var o = 0
        for (i in 0 until count) {
            val w = dopMsbI32[i]
            outBytes[o++] = 0
            outBytes[o++] = ((w ushr 8) and 0xFF).toByte()
            outBytes[o++] = ((w ushr 16) and 0xFF).toByte()
            outBytes[o++] = ((w ushr 24) and 0xFF).toByte()
        }
        return o
    }
}

/**
 * Normalizes block-interleaved DSF and byte-interleaved DFF payloads into
 * clean per-channel MSB-first chronological byte arrays, clipping trailing padding
 * at [DsdMetadata.sampleCountPerChannel].
 */
class DsdFrameBlockReader(
    private val meta: DsdMetadata,
    private val input: InputStream,
) {
    private val channels = meta.channels.coerceAtLeast(1)
    private val totalValidBytesPerChannel =
        ((meta.sampleCountPerChannel + 7L) / 8L)
            .coerceAtMost(meta.dataSizeBytes / channels.toLong())
    private var bytesReadPerChannel = 0L

    private val dsfBlockBuffer = if (meta.codec == LocalCodec.DSF) {
        ByteArray(meta.blockSizePerChannel * channels)
    } else {
        ByteArray(0)
    }
    private val dffInterleavedBuffer = ByteArray(2048 * channels)

    init {
        DsdContainerParser.skipFully(input, meta.dataOffsetBytes)
    }

    fun seekToMs(targetMs: Long) {
        val targetBytesPerCh = ((targetMs.coerceAtLeast(0L) * meta.sampleRateHz.toLong()) / 8_000L)
            .coerceIn(0L, totalValidBytesPerChannel)
        val alignedBytesPerCh = if (meta.codec == LocalCodec.DSF) {
            val bs = meta.blockSizePerChannel.toLong().coerceAtLeast(1L)
            (targetBytesPerCh / bs) * bs
        } else {
            (targetBytesPerCh / 2L) * 2L
        }
        val toSkip = alignedBytesPerCh * channels.toLong()
        DsdContainerParser.skipFully(input, toSkip)
        bytesReadPerChannel = alignedBytesPerCh
    }

    val currentPositionMs: Long
        get() = if (meta.sampleRateHz <= 0) 0L else (bytesReadPerChannel * 8_000L) / meta.sampleRateHz.toLong()

    /**
     * Reads next chunk of DSD data as chronological MSB-first per-channel arrays.
     * Returned byte count per channel is rounded down to an even number (>= 2) unless EOF remainder < 2.
     */
    fun readNextMsbBlock(preferredBytesPerChannel: Int = 2048): Pair<Array<ByteArray>, Int>? {
        val remaining = (totalValidBytesPerChannel - bytesReadPerChannel)
        if (remaining <= 0L) return null

        if (meta.codec == LocalCodec.DSF) {
            val blockBytes = meta.blockSizePerChannel
            val totalBlock = blockBytes * channels
            val read = DsdContainerParser.readFullyUpTo(input, dsfBlockBuffer, totalBlock)
            if (read < channels) return null
            val perChRead = minOf(blockBytes.toLong(), remaining).toInt()
            // Keep even byte count per channel when possible so DoP 16-bit pairs stay aligned.
            val usable = if (perChRead >= 2) perChRead and 1.inv() else perChRead
            if (usable <= 0) return null
            val out = Array(channels) { ByteArray(usable) }
            for (c in 0 until channels) {
                val srcBase = c * blockBytes
                val dst = out[c]
                if (meta.lsbFirst) {
                    for (i in 0 until usable) {
                        dst[i] = DopPacker.BIT_REVERSE_LUT[dsfBlockBuffer[srcBase + i].toInt() and 0xFF]
                    }
                } else {
                    System.arraycopy(dsfBlockBuffer, srcBase, dst, 0, usable)
                }
            }
            bytesReadPerChannel += usable.toLong()
            return out to usable
        } else {
            val wantPerCh = minOf(preferredBytesPerChannel.toLong(), remaining).toInt()
            val wantEven = if (wantPerCh >= 2) wantPerCh and 1.inv() else wantPerCh
            if (wantEven <= 0) return null
            val toRead = wantEven * channels
            val read = DsdContainerParser.readFullyUpTo(input, dffInterleavedBuffer, toRead)
            val gotFrames = read / channels
            val usable = if (gotFrames >= 2) gotFrames and 1.inv() else gotFrames
            if (usable <= 0) return null
            val out = Array(channels) { ByteArray(usable) }
            for (i in 0 until usable) {
                val base = i * channels
                for (c in 0 until channels) {
                    out[c][i] = dffInterleavedBuffer[base + c]
                }
            }
            bytesReadPerChannel += usable.toLong()
            return out to usable
        }
    }
}

/**
 * Clean-room two-stage DSD-to-PCM FIR low-pass decimator targeting 88,200 Hz (or 96,000 Hz base) PCM output:
 * - Stage 1 converts MSB-first 1-bit DSD byte blocks into an intermediate 176.4 kHz stream via a 64-tap
 *   Blackman-windowed sinc FIR evaluated with precomputed 256-entry byte lookup tables.
 * - Stage 2 applies a 31-tap symmetric low-pass FIR (~24 kHz cutoff) and decimates 2:1 to 88.2 kHz PCM,
 *   attenuating ultrasonic sigma-delta noise (>40 kHz) cleanly and normalizing SACD 0 dBFS -> -6 dBFS (0.5f).
 */
class DsdToPcmDecimator(
    dsdSampleRateHz: Int,
    private val channels: Int,
) {
    val outputSampleRateHz: Int = when {
        dsdSampleRateHz % 44_100 == 0 -> 88_200
        else -> 96_000
    }

    // Bytes per Stage-1 output sample: DSD64 (2.8224M)->2 bytes (16 bits->176.4k), DSD128->4 bytes, DSD256->8 bytes
    private val bytesPerIntermediateSample: Int = (dsdSampleRateHz / (outputSampleRateHz * 2 * 8)).coerceAtLeast(1)
    private val stage2Taps = buildWindowedSinc(taps = 31, cutoffNorm = 0.14)
    private val halfBandHist = Array(channels) { FloatArray(stage2Taps.size) }
    private val stage2RingPos = IntArray(channels)
    private var toggleDecim = false

    // 8-byte (64-bit) Blackman-windowed FIR lookup tables for Stage 1 byte chunking
    private val lut8: Array<FloatArray> = buildByteLuts(bytesPerIntermediateSample)

    fun reset() {
        for (c in 0 until channels) {
            halfBandHist[c].fill(0f)
            stage2RingPos[c] = 0
        }
        toggleDecim = false
    }

    /**
     * Decimates MSB-first per-channel DSD byte buffers into interleaved float PCM samples at [outputSampleRateHz].
     */
    fun decimateToInterleavedFloat(
        channelBytesMsb: Array<ByteArray>,
        bytesPerChannel: Int,
    ): FloatArray {
        val step = bytesPerIntermediateSample
        val stage1Count = bytesPerChannel / step
        if (stage1Count <= 0) return FloatArray(0)

        val outFramesEstimate = (stage1Count + 1) / 2
        val out = FloatArray(outFramesEstimate * channels)
        var outFrame = 0
        val lutCount = lut8.size

        for (s in 0 until stage1Count) {
            val baseByte = s * step
            val emitThisFrame = !toggleDecim
            toggleDecim = !toggleDecim

            for (c in 0 until channels) {
                val src = channelBytesMsb[c]
                var acc = 0f
                if (step <= lutCount) {
                    // Spread across symmetric LUT pairs
                    for (k in 0 until step) {
                        val b = src[baseByte + k].toInt() and 0xFF
                        acc += lut8[k][b]
                    }
                } else {
                    for (k in 0 until step) {
                        val b = src[baseByte + k].toInt() and 0xFF
                        acc += lut8[k % lutCount][b] * (lutCount.toFloat() / step.toFloat())
                    }
                }

                // Push into Stage 2 circular delay line
                val hist = halfBandHist[c]
                val pos = stage2RingPos[c]
                hist[pos] = acc
                stage2RingPos[c] = (pos + 1) % stage2Taps.size

                if (emitThisFrame) {
                    var sum = 0f
                    var idx = pos
                    for (t in stage2Taps.indices) {
                        sum += hist[idx] * stage2Taps[t]
                        idx = if (idx == 0) stage2Taps.size - 1 else idx - 1
                    }
                    out[outFrame * channels + c] = sum
                }
            }
            if (emitThisFrame) {
                outFrame++
            }
        }
        val exactLen = outFrame * channels
        return if (exactLen == out.size) out else out.copyOf(exactLen)
    }

    companion object {
        private fun buildWindowedSinc(taps: Int, cutoffNorm: Double): FloatArray {
            val center = (taps - 1) / 2.0
            val coeffs = DoubleArray(taps)
            var sum = 0.0
            for (i in 0 until taps) {
                val x = i - center
                val sinc = if (x == 0.0) 2.0 * cutoffNorm else sin(2.0 * PI * cutoffNorm * x) / (PI * x)
                val w = 0.42 - 0.5 * cos(2.0 * PI * i / (taps - 1)) + 0.08 * cos(4.0 * PI * i / (taps - 1))
                val v = sinc * w
                coeffs[i] = v
                sum += v
            }
            return FloatArray(taps) { i -> (coeffs[i] / sum).toFloat() }
        }

        private fun buildByteLuts(stepBytes: Int): Array<FloatArray> {
            val lutBuckets = stepBytes.coerceIn(1, 8)
            val totalTaps = lutBuckets * 8
            val weights = buildWindowedSinc(totalTaps, cutoffNorm = 0.16 / lutBuckets)
            return Array(lutBuckets) { byteIdx ->
                FloatArray(256) { byteVal ->
                    var acc = 0f
                    for (bit in 0 until 8) {
                        val tapIdx = byteIdx * 8 + bit
                        val isOne = (byteVal and (0x80 ushr bit)) != 0
                        val bipolar = if (isOne) 0.5f else -0.5f
                        acc += bipolar * weights[tapIdx]
                    }
                    acc
                }
            }
        }
    }
}
