package app.dazzit.player.hardware

import java.nio.ByteBuffer
import java.nio.ByteOrder
import uniffi.dazzit_core.AudioFormat as NativeFormat
import uniffi.dazzit_core.MixUsbConverter

/**
 * Android's open output, kept past the end of a blend. Opening another one there would cut the music.
 * The next song is converted to its clock until a seek or the song's own end.
 */
internal class MixOutputHold(
    val encoding: Int,
    val outputRate: Int,
    private val sourceRate: Int,
    private val channels: Int,
    private var carried: FloatArray = FloatArray(0),
) : AutoCloseable {
    private val converter = if (sourceRate == outputRate) null else MixUsbConverter(
        NativeFormat(sourceRate.toUInt(), 32u, channels.toUByte()),
        NativeFormat(outputRate.toUInt(), 32u, channels.toUByte()),
    )

    fun fits(rate: Int, channelCount: Int) = rate == sourceRate && channelCount == channels

    fun convert(samples: FloatArray): FloatArray {
        val fresh = converter?.convert(samples.bytes(), false)?.floats() ?: samples
        if (carried.isEmpty()) return fresh
        return (carried + fresh).also { carried = FloatArray(0) }
    }

    /** The last frames the converter was still holding back. */
    fun finish(): FloatArray = carried + (converter?.convert(ByteArray(0), true)?.floats() ?: FloatArray(0))

    override fun close() { converter?.close() }

    private fun FloatArray.bytes(): ByteArray {
        val buffer = ByteBuffer.allocate(size * 4).order(ByteOrder.LITTLE_ENDIAN)
        buffer.asFloatBuffer().put(this)
        return buffer.array()
    }

    private fun ByteArray.floats(): FloatArray {
        val whole = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        return FloatArray(whole.remaining()) { whole.get(it) / 2_147_483_648f }
    }
}
