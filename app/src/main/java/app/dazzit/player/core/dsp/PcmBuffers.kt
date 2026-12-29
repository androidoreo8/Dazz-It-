package app.dazzit.player.core.dsp

import android.media.AudioFormat as AndroidFormat
import java.nio.ByteBuffer

/** A blocking write can accept only part of a block. Finish it before reusing the array. */
internal inline fun writePcmBlock(size: Int, write: (offset: Int, remaining: Int) -> Int) {
    var offset = 0
    while (offset < size) {
        val written = write(offset, size - offset)
        check(written in 1..(size - offset)) { "Audio write failed ($written)" }
        offset += written
    }
}

/**
 * Turns little-endian decoder PCM into floats, reusing its arrays while the block size stays the same.
 *
 * The returned array always has exactly the block's length, because the effects and outputs go by its size.
 * It is overwritten by the next [read], so nothing may keep it. One instance belongs to one thread.
 */
internal class PcmFloatReader {
    private var floats = FloatArray(0)
    private var shorts = ShortArray(0)
    private var ints = IntArray(0)
    private var bytes = ByteArray(0)

    /** Reads [byteCount] bytes from [pcm]'s position, which stays where it was. */
    fun read(pcm: ByteBuffer, byteCount: Int, encoding: Int): FloatArray = when (encoding) {
        AndroidFormat.ENCODING_PCM_FLOAT -> {
            val out = block(byteCount / 4)
            pcm.asFloatBuffer().get(out)
            out
        }
        AndroidFormat.ENCODING_PCM_32BIT -> {
            val out = block(byteCount / 4)
            if (ints.size < out.size) ints = IntArray(out.size)
            val source = ints
            pcm.asIntBuffer().get(source, 0, out.size)
            for (i in out.indices) out[i] = source[i] / Int.MAX_VALUE.toFloat()
            out
        }
        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
            val out = block(byteCount / 3)
            if (bytes.size < out.size * 3) bytes = ByteArray(out.size * 3)
            val source = bytes
            pcm.duplicate().get(source, 0, out.size * 3)
            var at = 0
            for (i in out.indices) {
                val sample = (source[at + 2].toInt() shl 16) or
                    ((source[at + 1].toInt() and 0xFF) shl 8) or (source[at].toInt() and 0xFF)
                out[i] = sample / 8388608.0f
                at += 3
            }
            out
        }
        else -> {
            val out = block(byteCount / 2)
            if (shorts.size < out.size) shorts = ShortArray(out.size)
            val source = shorts
            pcm.asShortBuffer().get(source, 0, out.size)
            for (i in out.indices) out[i] = source[i] / 32768.0f
            out
        }
    }

    private fun block(count: Int): FloatArray {
        if (floats.size != count) floats = FloatArray(count)
        return floats
    }
}

/** Moves the level from [from] towards [target] sample by sample, and returns where it got to. */
internal fun glideGain(samples: FloatArray, from: Float, target: Float): Float {
    var gain = from
    for (i in samples.indices) {
        gain += (target - gain) * 0.0025f
        samples[i] *= gain
    }
    return gain
}

/**
 * Frames to ask the Rust decoder for: about 45 ms, since every call costs the same however little it returns.
 * A fade in sets its level once per block, so it keeps the short blocks it was tuned with.
 */
internal fun rustReadFrames(sampleRate: Int, fadingIn: Boolean): Int =
    if (fadingIn) 1_024 else (sampleRate / 22_050 * 1_024).coerceIn(1_024, 16_384)
