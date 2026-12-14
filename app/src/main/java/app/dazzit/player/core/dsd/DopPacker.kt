package app.dazzit.player.core.dsd

import app.dazzit.player.core.LocalCodec
import java.io.InputStream

data class DopPackResult(
    val samplesMsbI32: IntArray,
    val dopFrames: Int,
    val nextOddMarker: Boolean,
)

/**
 * Clean-room DoP v1.1 packer and 1-bit DSD stream reader:
 * - Converts DSF (block-interleaved, LSB-first if bitsPerSample == 1) and DFF (byte-interleaved, MSB-first)
 *   into chronological MSB-first per-channel byte blocks.
 * - Packs 16 DSD bits (2 chronological bytes) per channel into 24-bit DoP PCM words with alternating
 *   0x05 / 0xFA MSB marker bytes (stored MSB-justified in 32-bit `i32` or packed 24-bit/32-bit LE).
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
     * Preserve any partial final word for transport-specific padding.
     */
    fun readNextMsbBlock(preferredBytesPerChannel: Int = 2048): Pair<Array<ByteArray>, Int>? {
        val remaining = (totalValidBytesPerChannel - bytesReadPerChannel)
        if (remaining <= 0L) return null

        if (meta.codec == LocalCodec.DSF) {
            val blockBytes = meta.blockSizePerChannel
            val totalBlock = blockBytes * channels
            val read = DsdContainerParser.readFullyUpTo(input, dsfBlockBuffer, totalBlock)
            if (read < channels) throw java.io.EOFException("Incomplete DSF block")
            val perChRead = minOf(blockBytes.toLong(), remaining).toInt()
            require(read >= (channels - 1) * blockBytes + perChRead) { "Truncated DSF channel" }
            val usable = perChRead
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
            val wantEven = wantPerCh
            if (wantEven <= 0) return null
            val toRead = wantEven * channels
            val read = DsdContainerParser.readFullyUpTo(input, dffInterleavedBuffer, toRead)
            val gotFrames = read / channels
            require(read == toRead) { "Truncated DFF channel" }
            val usable = gotFrames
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
