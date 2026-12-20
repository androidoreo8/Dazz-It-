package app.dazzit.player.stream.dacit

// Adapted from the owner’s DACIt v6 (androidoreo8/DACIt, fc05b16).

import app.dazzit.player.stream.Bpa1Sender
import app.dazzit.player.stream.Bpa1Protocol
import java.io.*
import java.net.*
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

enum class DacLink { TCP, UDP, USB, BLUETOOTH }

internal class DacItSender(
    private val sender: Bpa1Sender,
    private val command: (Int) -> Unit,
    private val latency: (Long) -> Unit,
) {
    private class Sink(val audio: OutputStream, val control: OutputStream?) {
        fun signal(bytes: ByteArray) {
            val out = control ?: return
            synchronized(out) { out.write(bytes); out.flush() }
        }
    }

    private val owned = java.util.concurrent.CopyOnWriteArrayList<Closeable>()
    private fun <T : Closeable> keep(value: T): T = value.also { owned.add(it) }

    private fun listen(input: InputStream, sink: Sink) {
        thread(isDaemon = true, name = "DACItCommands") {
            try {
                parseCommands(input, ControlStreamParser({ cmd ->
                    if (!sender.cancelled) command(cmd)
                }, { type, body ->
                    if (type == EXT_PONG) ControlEnvelope.decodePong(body)?.let {
                        latency((System.nanoTime() - it.first) / 1_000_000L)
                    }
                    if (type == EXT_PING) ControlEnvelope.decodePing(body)?.let {
                        sink.signal(ControlEnvelope.encodePong(it, System.nanoTime()))
                    }
                }))
            } catch (_: IOException) { /* endpoint closed */ }
        }
    }

    private fun network(host: InetAddress, udp: Boolean): Sink {
        val control = try {
            keep(sender.link(InetSocketAddress(host, CMD_PORT))).apply { soTimeout = 0 }
        } catch (error: IOException) {
            if (udp) throw IOException("UDP needs the peer control connection", error)
            null
        }
        val data = if (udp) null else keep(sender.link(InetSocketAddress(host, PORT))).apply { soTimeout = 0 }
        val output = data?.getOutputStream() ?: keep(sender.trackLink(UdpAudioOutputStream(host, PORT)))
        val sink = Sink(output, control?.getOutputStream())
        data?.let { listen(it.getInputStream(), sink) }
        control?.let { listen(it.getInputStream(), sink) }
        return sink
    }

    fun lan(addresses: String, udp: Boolean, first: Bpa1Sender.Item): Long {
        val hosts = addresses.split(',').map(::trustedPeer).distinct()
        require(hosts.size in 1..4)
        var item = first
        var sent = 0L
        while (!sender.cancelled) {
            try {
                val header = sender.dacHeader(item.start.format)
                val peers = hosts.map { network(it, udp) }
                sent += stream(peers, header, item)
            } finally {
                owned.forEach(sender::release)
                owned.clear()
            }
            if (sender.cancelled) break
            item = sender.advance() ?: break
        }
        return sent
    }

    fun framed(input: InputStream, output: OutputStream, item: Bpa1Sender.Item): Long {
        val mux = FramedTransportMux(output)
        val sink = Sink(mux.audioOut, mux.cmdOut)
        val header = sender.dacHeader(item.start.format)
        java.nio.ByteBuffer.wrap(header).putInt(MAGIC_FRAMED)
        listen(input, sink)
        return stream(listOf(sink), header, item)
    }

    private fun stream(peers: List<Sink>, header: ByteArray, item: Bpa1Sender.Item): Long {
        val info = item.start
        val meta = ControlEnvelope.encodeMeta(info.title, info.artist, info.album, "Dazz It",
            info.durationMs, 0, true, "")
        peers.forEach {
            it.audio.write(header)
            it.signal(meta)
            it.signal(ControlEnvelope.encodePing(System.nanoTime()))
            it.signal(byteArrayOf(CMD_STATE_PLAYING.toByte()))
        }
        val rate = info.format.run { sampleRate * channels * (bitDepth / 8) }
        var sent = 0L
        // Limit UDP bursts to roughly 5 ms and USB transfers to a single bulk buffer.
        val packetLimit = when {
            peers.first().audio is UdpAudioOutputStream -> minOf(rate / 200, 65535)
            java.nio.ByteBuffer.wrap(header).int == MAGIC_FRAMED -> 16384 - 5
            else -> 65535
        }.toUInt()
        var due = System.nanoTime()
        var nextReport = 0L
        while (!sender.cancelled) {
            if (sender.paused) {
                peers.forEach { it.signal(byteArrayOf(CMD_STATE_PAUSED.toByte())) }
                while (!sender.cancelled && sender.paused && !sender.switching()) Thread.sleep(25)
                if (sender.cancelled) break
                peers.forEach { it.signal(byteArrayOf(CMD_STATE_PLAYING.toByte())) }
                due = System.nanoTime()
            }
            if (sender.consumeSwitch()) break
            val packet = item.packet(packetLimit) ?: break
            val h = Bpa1Protocol.Bpa1Header.decode(packet)
            require(h.audioFormat == info.format && packet.size == 16 + h.payloadBytes)
            peers.forEach { it.audio.write(packet, 16, h.payloadBytes) }
            sent += h.payloadBytes
            val position = sent * 1000 / rate
            sender.progress(position)
            if (position >= nextReport) {
                val report = ControlEnvelope.encodeSeekPos(position)
                peers.forEach { it.signal(report) }
                nextReport = position + 1000
            }
            due += h.payloadBytes * 1_000_000_000L / rate
            val delay = due - System.nanoTime()
            if (delay > 0) TimeUnit.NANOSECONDS.sleep(delay)
            if (delay < -100_000_000L) due = System.nanoTime()
        }
        if (java.nio.ByteBuffer.wrap(header).int == MAGIC_FRAMED || peers.first().audio is UdpAudioOutputStream) {
            peers.forEach { runCatching { it.signal(byteArrayOf(CMD_SHUTDOWN.toByte())) } }
        }
        return sent
    }
}
