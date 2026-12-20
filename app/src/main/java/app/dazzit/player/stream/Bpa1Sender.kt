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
    data class Item(val start: ControlMessage.TrackStart, val packet: (UInt) -> ByteArray?)
    var progress: (Long) -> Unit = {}
    var advance: () -> Item? = { null }
    @Volatile var paused = false
    private val skip = AtomicBoolean()
    fun consumeSwitch() = skip.getAndSet(false)
    fun next() { skip.set(true); paused = false }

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

    // Retry only before the handshake. Never replay an ambiguous write.
    private fun connectWithRetry(address: InetSocketAddress): Socket {
        for (i in 1..2) {
            try {
                return connect(address)
            } catch (e: IOException) {
                if (closed.get()) throw e
                Thread.sleep(300L * i)
            }
        }
        return connect(address)
    }

    fun sendLan(
        endpoint: Bpa1Protocol.PairingEndpoint,
        track: ControlMessage.TrackStart,
        nextPacket: (UInt) -> ByteArray?,
    ): Long = use {
        require(endpoint.token.isNotBlank())
        val address = InetSocketAddress(endpoint.host, endpoint.controlPort)
        val control = connectWithRetry(address)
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
        try {
            transfer(input.buffered(), output, token, track, nextPacket) { output }
        } finally {
            // Closing the Android host interface alone does not signal EOF to an accessory.
            if (closed.get()) runCatching { output.write(ControlMessage.encode(ControlMessage.Stop)) }
        }
    }

    // DACIt v6 ReceiverMixer expects DAC1 over TCP with raw little-endian stereo PCM.
    // The DAC1 protocol has no token or sample acknowledgement. Explicit private LAN only.
    fun sendDacIt(host: String, item: Item): Long = use {
        val address = java.net.InetAddress.getByName(host)
        require(address.isSiteLocalAddress) { "Use the receiver's private LAN address" }
        val socket = connectWithRetry(InetSocketAddress(address, 7345))
        val output = socket.getOutputStream()
        output.write(dacHeader(item.start.format))
        val bytesPerSecond = item.start.format.run { sampleRate * channels * (bitDepth / 8) }
        var due = System.nanoTime()
        var total = 0L
        while (!closed.get()) {
            while (paused && !closed.get()) {
                Thread.sleep(25)
                due = System.nanoTime()
            }
            if (closed.get()) throw IOException("Cancelled")
            val frame = item.packet(65535u) ?: break
            val header = Bpa1Protocol.Bpa1Header.decode(frame)
            require(header.audioFormat == item.start.format)
            output.write(frame, Bpa1Protocol.HEADER_BYTES, header.payloadBytes)
            total += header.payloadBytes
            due += header.payloadBytes * 1_000_000_000L / bytesPerSecond
            val delay = due - System.nanoTime()
            if (delay > 0) java.util.concurrent.TimeUnit.NANOSECONDS.sleep(delay)
            if (delay < -100_000_000L) due = System.nanoTime()
        }
        total
    }

    internal fun dacHeader(format: app.dazzit.player.core.AudioFormat): ByteArray {
        require(format.channels == 2 && format.bitDepth in listOf(16, 24)) { "DACIt requires 16/24-bit stereo" }
        return java.nio.ByteBuffer.allocate(16).putInt(0x44414331).putInt(format.sampleRate)
            .putInt(2).putInt(if (format.bitDepth == 16) 1 else 2).array()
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
        write(ControlMessage.Hello(pairingToken = token, peerName = "Dazz It", capabilities = required or Bpa1Protocol.CAPABILITY_WINDOW))
        val ack = read() as? ControlMessage.HelloAck ?: throw IOException("Missing receiver handshake")
        if (!ack.accepted) throw IOException(ack.reason)
        require(ack.version == Bpa1Protocol.PROTOCOL_VERSION && (ack.capabilities and required) == required) {
            "Update the BPA1 receiver for packet credits"
        }
        // Only LAN peers advertising windowed credits may have multiple writes pending.
        val window = if ((ack.capabilities and Bpa1Protocol.CAPABILITY_WINDOW) != 0 && ack.audioPort > 0) 8 else 1
        val audio by lazy { openAudio(ack.audioPort) }
        var item = Item(track, nextPacket)
        var total = 0L
        while (true) {
            write(item.start)
            var report = read() as? ControlMessage.BufferReport ?: throw IOException("No initial credit")
            var sequence = item.start.startingSequence
            val pending = java.util.ArrayDeque<Int>()
            var outstanding = 0L
            var received = 0L
            val format = item.start.format
            val frameBytes = format.channels * (format.bitDepth / 8)
            fun confirm() {
                report = read() as? ControlMessage.BufferReport ?: throw IOException("Missing packet credit")
                val bytes = pending.removeFirst()
                outstanding -= bytes
                received += bytes
                progress((received / frameBytes * 1000 / format.sampleRate - report.bufferedMs).coerceAtLeast(0))
            }
            fun barrier() {
                while (pending.isNotEmpty()) confirm()
            }
            while (!closed.get()) {
                if (paused) {
                    barrier()
                    write(ControlMessage.Pause)
                    while (paused && !closed.get() && !skip.get()) Thread.sleep(25)
                    if (closed.get()) throw IOException("Cancelled")
                    write(ControlMessage.Resume)
                }
                if (skip.getAndSet(false)) {
                    barrier()
                    write(ControlMessage.Stop)
                    break
                }
                if (pending.size >= window || report.freeBytes - outstanding < frameBytes) {
                    check(pending.isNotEmpty()) { "No space for a PCM frame" }
                    confirm()
                    continue
                }
                val credit = (report.freeBytes - outstanding).coerceAtMost(65535L)
                val packet = item.packet(credit.toUInt())
                if (packet == null) {
                    barrier()
                    write(ControlMessage.TrackEnd)
                    if (read() != ControlMessage.TrackEnd) throw IOException("Missing drain confirmation")
                    break
                }
                val header = Bpa1Protocol.Bpa1Header.decode(packet)
                require(header.audioFormat == format && header.sequence == sequence)
                require(header.payloadBytes in 1..credit.toInt() &&
                    packet.size == Bpa1Protocol.HEADER_BYTES + header.payloadBytes)
                audio.write(packet)
                audio.flush()
                pending.addLast(header.payloadBytes)
                outstanding += header.payloadBytes
                total += header.payloadBytes
                sequence++
            }
            if (closed.get()) throw IOException("Cancelled")
            item = advance() ?: return total
        }
    }
}
