package app.dazzit.player.stream

import app.dazzit.player.stream.Bpa1Protocol.ControlMessage
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/** One blocking send per instance. Call close from another thread to cancel. */
class Bpa1Sender : Closeable {
    private val closed = AtomicBoolean()
    private val links = CopyOnWriteArrayList<Closeable>()

    private fun <T : Closeable> own(link: T): T {
        links.add(link)
        if (closed.get()) {
            link.close()
            throw IOException("Sender closed")
        }
        return link
    }

    override fun close() {
        closed.set(true)
        links.forEach { runCatching { it.close() } }
        links.clear()
    }

    private fun connect(address: InetSocketAddress): Socket = own(Socket()).apply {
        tcpNoDelay = true
        soTimeout = 8000
        connect(address, 5000)
    }

    fun sendLan(
        endpoint: Bpa1Protocol.PairingEndpoint,
        track: ControlMessage.TrackStart,
        nextPacket: (UInt) -> ByteArray?,
    ): Long = use {
        require(endpoint.token.isNotBlank())
        val control = connect(InetSocketAddress(endpoint.host, endpoint.controlPort))
        transfer(control.getInputStream().buffered(), control.getOutputStream(), endpoint.token, track, nextPacket) { port ->
            require(port in 1..65535)
            connect(InetSocketAddress(control.inetAddress, port)).getOutputStream()
        }
    }

    /** AOA multiplexes whole BPA1 frames on the same pipe as the control messages. */
    fun sendUsb(
        input: InputStream,
        output: OutputStream,
        token: String,
        track: ControlMessage.TrackStart,
        nextPacket: (UInt) -> ByteArray?,
    ): Long = use {
        own(input)
        own(output)
        transfer(input.buffered(), output, token, track, nextPacket) { output }
    }

    private fun transfer(
        input: InputStream,
        control: OutputStream,
        token: String,
        track: ControlMessage.TrackStart,
        nextPacket: (UInt) -> ByteArray?,
        openAudio: (Int) -> OutputStream,
    ): Long {
        fun write(msg: ControlMessage) {
            control.write(ControlMessage.encode(msg))
            control.flush()
        }
        fun read(): ControlMessage {
            val msg = ControlMessage.readFramed(input) ?: throw IOException("Receiver disconnected")
            if (msg is ControlMessage.Error) throw IOException(msg.message)
            return msg
        }
        val required = Bpa1Protocol.CAPABILITY_PCM_EXACT or Bpa1Protocol.CAPABILITY_FLOW_CONTROL or
            Bpa1Protocol.CAPABILITY_PACKET_CREDIT
        write(ControlMessage.Hello(pairingToken = token, peerName = "Dazz It", capabilities = required))
        val ack = read() as? ControlMessage.HelloAck ?: throw IOException("Missing receiver handshake")
        if (!ack.accepted) throw IOException(ack.reason)
        require(ack.version == Bpa1Protocol.PROTOCOL_VERSION && (ack.capabilities and required) == required) {
            "Update the BPA1 receiver for packet credits"
        }
        write(track)
        var report = read() as? ControlMessage.BufferReport ?: throw IOException("No initial credit")
        val audio = openAudio(ack.audioPort)
        var sequence = track.startingSequence
        var sent = 0L
        while (!closed.get()) {
            val credit = report.freeBytes.coerceIn(0L, 65535L)
            require(credit >= track.format.channels * (track.format.bitDepth / 8))
            val packet = nextPacket(credit.toUInt()) ?: break
            val header = Bpa1Protocol.Bpa1Header.decode(packet)
            require(header.audioFormat == track.format && header.sequence == sequence)
            require(header.payloadBytes in 1..credit.toInt() &&
                packet.size == Bpa1Protocol.HEADER_BYTES + header.payloadBytes)
            audio.write(packet)
            audio.flush()
            // A report confirms receipt on the separate data socket before TrackEnd can overtake it.
            report = read() as? ControlMessage.BufferReport ?: throw IOException("Missing packet credit")
            sent += header.payloadBytes
            sequence++
        }
        if (closed.get()) throw IOException("Cancelled")
        write(ControlMessage.TrackEnd)
        if (read() != ControlMessage.TrackEnd) throw IOException("Missing drain confirmation")
        return sent
    }
}
