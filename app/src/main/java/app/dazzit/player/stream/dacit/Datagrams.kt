package app.dazzit.player.stream.dacit

// Adapted from the owner’s DACIt v6 (androidoreo8/DACIt, fc05b16).

import java.io.OutputStream
import java.net.*
import java.nio.ByteBuffer
import kotlin.random.Random
import android.net.Network
import app.dazzit.player.core.AudioFormat

private const val UDP_HDR_SIZE = 18
private const val UDP_MAX_PCM_PAYLOAD = 1344

internal class UdpAudioOutputStream(
    private val host: InetAddress,
    private val port: Int,
    private val network: Network? = null
) : OutputStream() {
    private val socket = DatagramSocket().also { sock ->
        try { network?.bindSocket(sock) } catch (_: Throwable) {}
    }
    private val streamId = Random.nextInt()
    private var seq = 0
    private var headerParsed = false
    private var rate = 48000
    private var ch = 2
    private var enc = ENC_PCM_16
    private val sendLock = Any()

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        if (len <= 0) return
        synchronized(sendLock) {
            if (!headerParsed) {
                if (len >= 16) {
                    val bb = ByteBuffer.wrap(b, off, 16)
                    bb.int // skip magic
                    rate = bb.int.coerceIn(8000, 768000)
                    ch = bb.int.coerceIn(1, 2)
                    enc = bb.int
                    headerParsed = true
                }
                return
            }

            val isRawPcm = enc == ENC_PCM_16 || enc == ENC_PCM_24 || enc == ENC_PCM_FLOAT || enc == ENC_DOP_64
            if (isRawPcm) {
                val align = when (enc) {
                    ENC_PCM_24, ENC_DOP_64 -> 3 * ch
                    ENC_PCM_FLOAT -> 4 * ch
                    else -> 2 * ch
                }
                val chunkMax = (UDP_MAX_PCM_PAYLOAD / align) * align
                var pos = 0
                while (pos < len) {
                    val take = minOf(chunkMax, len - pos)
                    sendPacket(b, off + pos, take)
                    pos += take
                }
            } else {
                // Compressed frames arrive as discrete [len:4][payload] buffers; split only if huge
                val chunkMax = 1400
                if (len <= chunkMax) {
                    sendPacket(b, off, len)
                } else {
                    var pos = 0
                    while (pos < len) {
                        val take = minOf(chunkMax, len - pos)
                        sendPacket(b, off + pos, take)
                        pos += take
                    }
                }
            }
        }
    }

    private fun sendPacket(b: ByteArray, off: Int, len: Int) {
        val pkt = ByteArray(UDP_HDR_SIZE + len)
        val bb = ByteBuffer.wrap(pkt)
        bb.putInt(MAGIC_UDP)
        bb.putInt(streamId)
        bb.putInt(seq++)
        bb.putInt(rate)
        bb.put(ch.toByte())
        bb.put(enc.toByte())
        System.arraycopy(b, off, pkt, UDP_HDR_SIZE, len)
        socket.send(DatagramPacket(pkt, pkt.size, host, port))
    }

    override fun close() {
        try { socket.close() } catch (_: Throwable) {}
    }
}

internal data class DatagramAudio(val stream: Int, val seq: Int, val format: AudioFormat, val pcm: ByteArray) {
    companion object {
        fun parse(packet: DatagramPacket): DatagramAudio {
            require(packet.length in (UDP_HEADER + 1)..(UDP_HEADER + UDP_MAX_PCM_PAYLOAD))
            val b = ByteBuffer.wrap(packet.data, packet.offset, packet.length)
            require(b.int == MAGIC_UDP)
            val stream = b.int
            val seq = b.int
            val format = pcmFormat(b.int, b.get().toInt(), b.get().toInt())
            require(b.remaining() % (format.channels * (format.bitDepth / 8)) == 0)
            return DatagramAudio(stream, seq, format, ByteArray(b.remaining()).also { b.get(it) })
        }
    }
}

/** Reorder a bounded burst. Expired gaps are counted, never filled with invented samples. */
internal class UdpWindow(private val emit: (DatagramAudio) -> Unit) {
    private val pending = HashMap<Int, DatagramAudio>()
    private var expected = 0
    private var waitingSince = 0L
    var lost = 0L
        private set

    fun offer(packet: DatagramAudio, now: Long) {
        if (packet.seq - expected < 0) return
        pending.putIfAbsent(packet.seq, packet)
        flush(now)
    }

    fun flush(now: Long, force: Boolean = false) {
        while (pending.isNotEmpty()) {
            val next = pending.remove(expected)
            if (next != null) {
                expected++
                emit(next)
                waitingSince = 0L
            } else {
                if (waitingSince == 0L) waitingSince = now
                if (!force && pending.size < 32 && now - waitingSince < 35_000_000L) return
                val distance = pending.keys.minOf { it - expected }
                expected += distance
                lost += distance
            }
        }
    }
}
