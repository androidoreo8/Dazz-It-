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
    private val seek: (Long) -> Unit = {},
    private val ready: () -> Unit = {},
) {
    var context: android.content.Context? = null
    var options: DacItOptions? = null
    var formatLabel: (String) -> Unit = {}
    var artworkUri: () -> android.net.Uri? = { null }

    private fun coverFrame(): ByteArray? {
        val ctx = context ?: return null
        val uri = artworkUri() ?: return null
        return runCatching {
            val bitmap = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                app.dazzit.player.hardware.ArtworkLoader.loadNotificationBitmap(ctx, uri, 192)
            } ?: return null
            val bytes = ByteArrayOutputStream()
            if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.WEBP, 65, bytes) || bytes.size() !in 1..15000) return null
            val data = bytes.toByteArray()
            ControlEnvelope.encodeArt(data.contentHashCode().toString(), data)
        }.getOrNull()
    }

    var roster = RoomRoster()
    var videoId: () -> String? = { null }
    var changeMute: (Boolean) -> Unit = {}
    @Volatile var hub: WidditHub? = null
        private set
    private var currentKind = 0
    var monitor: OfflineMonitor? = null
    var allowCommands: () -> Boolean = { true }

    private class Sink(val audio: OutputStream, val control: OutputStream?) {
        val window = PlaybackWindow()
        val capabilities = java.util.concurrent.CompletableFuture<CapabilitiesPayload>()
        fun signal(bytes: ByteArray) {
            val out = control ?: return
            synchronized(out) { out.write(bytes); out.flush() }
        }
    }

    @Volatile private var sessionPeers = emptyList<Sink>()

    fun adjustVolume(code: Int) {
        if (sender.cancelled || code !in CMD_VOL_UP..CMD_VOL_DOWN) return
        sessionPeers.forEach { runCatching { it.signal(byteArrayOf(code.toByte())) } }
    }

    private val owned = java.util.concurrent.CopyOnWriteArrayList<Closeable>()
    private fun <T : Closeable> keep(value: T): T = value.also { owned.add(it) }

    private fun listen(input: InputStream, sink: Sink, persistent: Boolean = false) {
        thread(isDaemon = true, name = "DACItCommands") {
            try {
                parseCommands(input, ControlStreamParser({ cmd ->
                    if (!sender.cancelled && allowCommands() && (options?.room == null || cmd != CMD_SHUTDOWN)) command(cmd)
                }, { type, body ->
                    if (type == CREDIT && body.size == 8) sink.window.acknowledge(java.nio.ByteBuffer.wrap(body).long)
                    if (type == EXT_CAPABILITIES) ControlEnvelope.decodeCapabilities(body)?.let { sink.capabilities.complete(it) }
                    if (allowCommands() && type == SEEK_ABSOLUTE && body.size == 8 && !sender.cancelled) {
                        seek(java.nio.ByteBuffer.wrap(body).long.coerceAtLeast(0))
                    }
                    if (type == EXT_PONG) ControlEnvelope.decodePong(body)?.let {
                        latency((System.nanoTime() - it.first) / 1_000_000L)
                    }
                    if (type == EXT_PING) ControlEnvelope.decodePing(body)?.let {
                        sink.signal(ControlEnvelope.encodePong(it, System.nanoTime()))
                    }
                }))
            } catch (_: IOException) { /* endpoint closed */ }
            finally { if (persistent && !sender.cancelled) command(CMD_SHUTDOWN) }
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

    private fun plan(item: Bpa1Sender.Item, peers: List<Sink>, session: Boolean, bluetooth: Boolean): WirePlan {
        val fmt = item.start.format
        val prefs = options?.preferences ?: LinkPreferences()
        val codec = when {
            !session || options?.room != null -> StreamCodec.PCM
            prefs.codec == StreamCodec.AUTO -> if (bluetooth) StreamCodec.OPUS else StreamCodec.PCM
            !bluetooth && prefs.codec == StreamCodec.ADPCM -> StreamCodec.PCM
            else -> prefs.codec
        }
        if (codec == StreamCodec.OPUS) return WirePlan(48000, ENC_OPUS, prefs.kbps)
        if (codec == StreamCodec.ADPCM) return WirePlan(fmt.sampleRate, ADPCM)
        val rates = if (options == null || (!session && options?.pc != true)) emptyList()
            else peers.map { runCatching { it.capabilities.get(650, TimeUnit.MILLISECONDS).supportedRates }.getOrDefault(emptyList()) }
        val rate = chooseRate(fmt.sampleRate, prefs.sampleRate, rates)
        return WirePlan(rate, if (fmt.bitDepth == 16 && rate == fmt.sampleRate) ENC_PCM_16 else ENC_PCM_24)
    }

    fun lan(addresses: String, udp: Boolean, first: Bpa1Sender.Item?): Long {
        val hosts = addresses.split(',').map(::trustedPeer).distinct()
        require(hosts.size in 1..4)
        if (first == null) ready()
        var item = first ?: sender.advance() ?: return 0L
        var sent = 0L
        while (!sender.cancelled) {
            try {
                val peers = hosts.map { network(it, udp) }
                val plan = plan(item, peers, false, false)
                sent += stream(peers, plan.header(), item, plan = plan)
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

    fun sessionLan(addresses: String, item: Bpa1Sender.Item?): Long {
        val hosts = addresses.split(',').map(::trustedPeer).distinct()
        require(hosts.size in 1..4)
        return session(hosts.map {
            val token = QuickLan.search(it, options?.room)[it]?.second ?: error("Receiver unavailable")
            val socket = sender.link(InetSocketAddress(it, PORT))
            QuickLan.connect(socket, token)
            socket.getInputStream() to socket.getOutputStream()
        }, item, false, paced = true)
    }

    fun session(links: List<Pair<InputStream, OutputStream>>, first: Bpa1Sender.Item?, bluetooth: Boolean, paced: Boolean = false): Long {
        val peers = links.map { (input, output) ->
            val mux = FramedTransportMux(output)
            mux.audioOut.write(java.nio.ByteBuffer.allocate(4).putInt(SESSION).array())
            Sink(mux.audioOut, mux.cmdOut).also { listen(input, it, persistent = first == null) }
        }
        sessionPeers = peers
        options?.takeIf { it.room != null }?.let {
            val room = sender.trackLink(WidditHub(it, roster, command, seek, changeMute, listenBindAddress(context)))
            hub = room
            room.start()
        }
        ready()
        var item = first ?: sender.advance() ?: return 0L
        var total = 0L
        while (!sender.cancelled) {
            val format = item.start.format
            val plan = plan(item, peers, true, bluetooth)
            val header = plan.header()
            val divisor = if (plan.encoding == ADPCM) bluetoothDivisor(format.sampleRate) else 0
            if (divisor > 0) java.nio.ByteBuffer.wrap(header).putInt(4, format.sampleRate / divisor).putInt(12, ADPCM)
            val kind = when {
                plan.kbps != 0 || divisor > 0 -> 2
                plan.rate != format.sampleRate -> maxOf(1, sender.sourceKind)
                else -> sender.sourceKind
            }
            currentKind = kind
            peers.forEach {
                it.signal(ControlEnvelope.buildFrame(SOURCE_EXT, byteArrayOf(kind.toByte())))
                it.signal(ControlEnvelope.buildFrame(TRACK_EXT, header))
            }
            total += stream(peers, header, item, true, divisor, paced, plan)
            if (sender.cancelled) break
            item = sender.advance() ?: break
        }
        sessionPeers = emptyList()
        return total
    }

    private fun stream(peers: List<Sink>, header: ByteArray, item: Bpa1Sender.Item,
        session: Boolean = false, divisor: Int = 0, paced: Boolean = false,
        plan: WirePlan = WirePlan(item.start.format.sampleRate, if (item.start.format.bitDepth == 16) ENC_PCM_16 else ENC_PCM_24),
    ): Long = PlaybackLease(context, options?.network == true && options?.preferences?.wifi == true).use { lease ->
        RateAdapter(item, plan).use { adapter ->
            try {
                monitor?.start(item.start.format, plan, options?.preferences ?: LinkPreferences())
                transfer(peers, header, item, session, divisor, paced, plan, adapter, lease.wifiBoost)
            } finally { monitor?.stop() }
        }
    }

    private fun transfer(peers: List<Sink>, header: ByteArray, item: Bpa1Sender.Item,
        session: Boolean, divisor: Int, paced: Boolean, plan: WirePlan, adapter: RateAdapter, wifiBoost: PlaybackWifiBoost?): Long {
        val info = item.start
        val art = if (session) coverFrame() else null
        hub?.begin(header, currentKind, info, sender.positionBase, art, videoId())
        val meta = ControlEnvelope.encodeMeta(info.title, info.artist, info.album, "Dazz It",
            info.durationMs + sender.positionBase, sender.positionBase, true, "")
        peers.forEach {
            if (!session) it.audio.write(header)
            it.signal(meta)
            if (art != null) it.signal(art)
            it.signal(ControlEnvelope.encodePing(System.nanoTime()))
            it.signal(byteArrayOf(CMD_STATE_PLAYING.toByte()))
        }
        val rate = if (divisor > 0) info.format.sampleRate * info.format.bitDepth / 4 else plan.rate * plan.frameBytes
        formatLabel(when {
            divisor > 0 -> "ADPCM, ${plan.rate / divisor} Hz"
            plan.kbps > 0 -> "Opus, ${plan.kbps} kbps"
            else -> "PCM, ${plan.rate} Hz, ${plan.frameBytes * 4} bit"
        })
        val framed = header.size >= 4 &&
            (((header[0].toInt() and 0xFF) shl 24) or
                ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)) == MAGIC_FRAMED
        var sent = 0L
        // Limit UDP bursts to roughly 5 ms and USB transfers to a single bulk buffer.
        val packetLimit = when {
            divisor > 0 -> minOf(65535, rate / 50) / (divisor * info.format.bitDepth / 4) * (divisor * info.format.bitDepth / 4)
            session -> minOf(16384 - 5, info.format.sampleRate / 25 * (info.format.bitDepth / 4))
            peers.first().audio is UdpAudioOutputStream -> minOf(rate / 200, 65535)
            framed -> 16384 - 5
            else -> 65535
        }.let { limit ->
            val stride = info.format.channels * (info.format.bitDepth / 8)
            limit - limit % stride
        }.toUInt()
        var due = System.nanoTime()
        var nextReport = 0L
        var switched = false
        while (!sender.cancelled) {
            val waitedForResume = sender.paused
            if (waitedForResume) {
                monitor?.pause()
                hub?.pause(true)
                peers.forEach { it.signal(byteArrayOf(CMD_STATE_PAUSED.toByte())) }
                wifiBoost?.setPlaying(false)
                sender.awaitResume()
                if (sender.cancelled) break
                monitor?.resume()
                hub?.pause(false)
                peers.forEach { it.signal(byteArrayOf(CMD_STATE_PLAYING.toByte())) }
                due = System.nanoTime()
            }
            if (sender.consumeSwitch()) { switched = true; break }
            // A track switch also wakes awaitResume. Only boost the continuing track.
            if (waitedForResume && !sender.cancelled) wifiBoost?.setPlaying(true)
            val packet = adapter.next(packetLimit) ?: break
            val offset = adapter.offset
            val decodedBytes = if (plan.kbps == 0) packet.size - offset
                else (((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)) * 4
            if (paced) peers.forEach { it.window.reserve(decodedBytes, rate) { sender.cancelled } }
            if (divisor > 0) {
                val compressed = uniffi.dazzit_core.btPack(packet.copyOfRange(offset, packet.size),
                    info.format.bitDepth.toUShort(), divisor.toUByte())
                peers.forEach { it.audio.write(compressed) }
            } else peers.forEach { it.audio.write(packet, offset, packet.size - offset) }
            monitor?.write(packet, offset) { sender.cancelled || sender.switching() }
            sent += decodedBytes
            val position = sent * 1000 / rate
            hub?.emit(packet, offset, position + sender.positionBase)
            sender.progress(position)
            if (position >= nextReport) {
                val report = ControlEnvelope.encodeSeekPos(position + sender.positionBase)
                peers.forEach { it.signal(report) }
                nextReport = position + 1000
            }
            if (paced && hub == null) continue
            due += decodedBytes * 1_000_000_000L / rate
            val delay = due - System.nanoTime()
            if (delay > 0) TimeUnit.NANOSECONDS.sleep(delay)
            if (delay < -100_000_000L) due = System.nanoTime()
        }
        hub?.end(switched)
        if (session && !sender.cancelled) {
            peers.forEach { it.signal(ControlEnvelope.buildFrame(END_EXT, byteArrayOf(if (switched) 1 else 0))) }
        } else if (framed || peers.first().audio is UdpAudioOutputStream) {
            peers.forEach { runCatching { it.signal(byteArrayOf(CMD_SHUTDOWN.toByte())) } }
        }
        if (!switched && !sender.cancelled) monitor?.drain()
        return sent
    }
}
