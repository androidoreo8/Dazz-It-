package app.dazzit.player.stream.dacit

import app.dazzit.player.stream.Bpa1Protocol
import app.dazzit.player.stream.Bpa1Sender
import java.io.Closeable
import java.nio.ByteBuffer

internal data class WirePlan(val rate: Int, val encoding: Int, val kbps: Int = 0) {
    fun header() = ByteBuffer.allocate(16).putInt(MAGIC).putInt(rate).putInt(2).putInt(encoding).array()
    val frameBytes get() = if (encoding == ENC_PCM_24) 6 else 4
}

/** Avoid a byte copy and a UniFFI call entirely when forwarding native PCM. */
internal class RateAdapter(
    private val item: Bpa1Sender.Item,
    private val plan: WirePlan,
) : Closeable {
    private val fmt = item.start.format
    private val encoder = if (plan.kbps == 0 && plan.rate == fmt.sampleRate) null
        else uniffi.dazzit_core.LinkEncoder(fmt.sampleRate.toUInt(), fmt.bitDepth.toUShort(),
            plan.rate.toUInt(), plan.kbps.toUInt())
    private val pending = ArrayDeque<ByteArray>()
    private var end = false
    var offset = 0
        private set
    fun next(limit: UInt): ByteArray? {
        while (pending.isEmpty() && !end) {
            val bytes = item.packet(limit)
            if (bytes == null) {
                end = true
                encoder?.let { pending.addAll(it.push(byteArrayOf(), true)) }
            } else {
                val header = Bpa1Protocol.Bpa1Header.decode(bytes)
                require(header.audioFormat == fmt && bytes.size == 16 + header.payloadBytes)
                if (encoder == null) {
                    offset = 16
                    return bytes
                }
                pending.addAll(encoder.push(bytes.copyOfRange(16, bytes.size), false))
            }
        }
        return pending.removeFirstOrNull()
    }
    override fun close() { encoder?.close() }
}
