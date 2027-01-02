package app.dazzit.player.stream.dacit

// Adapted from the owner’s DACIt v6 (androidoreo8/DACIt, fc05b16).

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.stream.*
import java.io.*
import java.net.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val CONTROL_READ_TIMEOUT_MS = 15_000
private const val PC_APPROVAL_TIMEOUT_MS = 40_000L

internal data class PcApprovalRequest(
    val id: Long,
    val address: String,
    val name: String,
)

internal fun sanitizePeerName(raw: String?, address: String): String {
    val clean = raw.orEmpty()
        .filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }
        .trim()
        .take(64)
    return if (clean.isBlank() || clean == address) "Computer" else clean
}

private fun resolvePeerName(host: InetAddress): String =
    runCatching {
        val address = host.hostAddress.orEmpty()
        sanitizePeerName(InetAddress.getByAddress(host.address).canonicalHostName, address)
    }.getOrDefault("Computer")

/** Session-scoped approval gate for PC receiver connections. */
internal class PcPeerGate(
    private val trusted: InetAddress?,
    private val timeoutMs: Long = PC_APPROVAL_TIMEOUT_MS,
    private val onApprovalChanged: (PcApprovalRequest?) -> Unit = {},
    private val resolveName: (InetAddress) -> String = ::resolvePeerName,
) : Closeable {
    private class Pending(
        val host: InetAddress,
        var request: PcApprovalRequest,
        val decision: CompletableFuture<Boolean>,
    )

    private val lock = Any()
    private val ids = java.util.concurrent.atomic.AtomicLong()
    private var approved: InetAddress? = null
    private var pending: Pending? = null
    @Volatile private var closed = false

    fun isApproved(host: InetAddress): Boolean = synchronized(lock) {
        !closed && (if (trusted != null) host == trusted else approved == host)
    }

    fun canDiscover(host: InetAddress): Boolean = synchronized(lock) {
        if (closed) return false
        if (trusted != null) return host == trusted
        if (approved != null) return host == approved
        return host is Inet4Address && host.isSiteLocalAddress
    }

    fun authorize(host: InetAddress): Boolean {
        if (closed) return false
        if (trusted != null) return host == trusted
        if (host !is Inet4Address || !host.isSiteLocalAddress) return false

        val created: Pending?
        val waitTarget: CompletableFuture<Boolean>
        val stillPending: Boolean
        synchronized(lock) {
            if (closed) return false
            approved?.let { return host == it }
            val current = pending
            if (current != null) {
                if (current.host != host) return false
                created = null
                waitTarget = current.decision
                stillPending = false
            } else {
                val address = host.hostAddress.orEmpty()
                val req = PcApprovalRequest(ids.incrementAndGet(), address, "Computer")
                val decision = CompletableFuture<Boolean>()
                created = Pending(host, req, decision)
                pending = created
                waitTarget = decision
                onApprovalChanged(req)
                stillPending = pending?.decision === decision && !closed
            }
        }

        if (created != null && stillPending) {
            thread(isDaemon = true, name = "DACItPeerName") {
                val resolved = runCatching { sanitizePeerName(resolveName(host), created.request.address) }
                    .getOrDefault("Computer")
                synchronized(lock) {
                    val active = pending
                    if (!closed && active != null && active.decision === created.decision &&
                        resolved != active.request.name) {
                        val next = active.request.copy(name = resolved)
                        active.request = next
                        onApprovalChanged(next)
                    }
                }
            }
        }

        return try {
            waitTarget.get(timeoutMs, TimeUnit.MILLISECONDS) && isApproved(host)
        } catch (_: Exception) {
            false
        } finally {
            if (created != null) {
                synchronized(lock) {
                    val active = pending
                    if (active != null && active.decision === created.decision) {
                        pending = null
                        active.decision.complete(false)
                        onApprovalChanged(null)
                    }
                }
            }
        }
    }

    fun decide(id: Long, allow: Boolean) {
        synchronized(lock) {
            val active = pending ?: return
            if (active.request.id != id) return
            val grant = allow && !closed && approved == null
            if (grant) approved = active.host
            pending = null
            active.decision.complete(grant)
            onApprovalChanged(null)
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            approved = null
            val active = pending
            pending = null
            if (active != null) {
                active.decision.complete(false)
                onApprovalChanged(null)
            }
        }
    }
}

/** One explicitly chosen DACIt peer. No public unauthenticated receiver by default. */
internal class DacItReceiver(
    private val listener: Bpa1ReceiverServer.Listener,
    private val status: (String) -> Unit,
    private val metadata: (ParsedMetaPayload) -> Unit,
    private val onApprovalChanged: (PcApprovalRequest?) -> Unit = {},
) : Closeable {
    var context: android.content.Context? = null
    var options: DacItOptions? = null
    // The audio worker alone creates and closes the lease. Serialize control commands
    // with publication and removal so a pause before the first packet is also respected.
    private val boostGuard = Any()
    private var lease: PlaybackLease? = null
    @Volatile private var lead = AdaptiveLead(BufferMode.AUTO)
    private fun caps() = context?.let { runCatching { ControlEnvelope.encodeCapabilities(receiverCaps(it)) }.getOrNull() }
    private val links = CopyOnWriteArrayList<Closeable>()
    @Volatile private var closed = false
    @Volatile private var commandOut: OutputStream? = null
    @Volatile private var audioReply: OutputStream? = null
    @Volatile var coverUri: android.net.Uri? = null
        private set

    private fun storeCover(payload: ByteArray): android.net.Uri? {
        val ctx = context ?: return null
        val data = ControlEnvelope.decodeArt(payload)?.second ?: return null
        if (data.size !in 1..49152) return null
        return runCatching {
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.size, opts)
            if (opts.outWidth !in 1..512 || opts.outHeight !in 1..512 || opts.outMimeType != "image/webp") return null
            val dir = java.io.File(ctx.cacheDir, "peer_art").apply { mkdirs() }
            val file = java.io.File.createTempFile("cover", ".webp", dir)
            file.writeBytes(data)
            dir.listFiles()?.filter { it != file }?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
            android.net.Uri.fromFile(file)
        }.getOrNull()
    }

    @Volatile private var meta: ParsedMetaPayload? = null
    @Volatile var wasConnected = false
        private set
    @Volatile private var active = false
    @Volatile private var paused = false
        set(value) {
            synchronized(boostGuard) {
                field = value
                lease?.wifiBoost?.setPlaying(!value && !closed)
            }
        }
    @Volatile private var finish = false
    private var sequence = 0u
    private var paced = false
    private var accepted = 0L
    @Volatile var enhanced = false
        private set
    @Volatile var sourceKind = 0
        private set
    @Volatile var lossy = false
        private set
    @Volatile var offsetMs = 0L
        private set
    var exclusive = false
    var volume: (Int) -> Unit = {}
    var roomState: (Boolean, Boolean) -> Unit = { _, _ -> }
    var replica: (Long, ParsedMetaPayload, String) -> app.dazzit.player.ui.WidditReplica? = { _, _, _ -> null }
    @Volatile var removed = false

    fun joinRoom(config: DacItOptions) {
        status("Looking for room…")
        val hosts = QuickLan.search(room = config.room, findHost = true)
        check(hosts.size == 1) { if (hosts.isEmpty()) "Room not found" else "Room code in use twice" }
        val (address, reply) = hosts.entries.single()
        val socket = own(Socket())
        socket.connect(InetSocketAddress(address, PORT), 3500)
        socket.tcpNoDelay = true
        socket.soTimeout = 45000
        val output = DataOutputStream(socket.getOutputStream())
        output.writeInt(if (config.lightGuest) ROOM_LIGHT else ROOM_MAGIC)
        output.write(reply.second)
        output.write(roomProof(config.password, reply.second))
        output.writeUTF(android.os.Build.MODEL.take(40))
        output.flush()
        status("Waiting for host…")
        val data = DataInputStream(socket.getInputStream().buffered(65536))
        when (data.readInt()) {
            0 -> Unit
            1 -> error("Incorrect room password")
            2 -> error("Request declined")
            else -> error("Room full")
        }
        check(data.readInt() == SESSION) { "Room unavailable" }
        socket.soTimeout = 0
        audioReply = output
        wasConnected = true
        session(data, "Widdit", Bpa1TransportMode.DACIT_TCP)
    }

    fun <T : Closeable> own(link: T): T {
        links.add(link)
        if (closed) {
            link.close()
            throw IOException("Receiver closed")
        }
        return link
    }

    @Synchronized override fun close() {
        synchronized(boostGuard) {
            closed = true
            lease?.wifiBoost?.close()
        }
        pcGate?.close()
        links.forEach { runCatching { it.close() } }
        links.clear()
    }

    fun send(bytes: ByteArray): Boolean {
        val output = audioReply ?: commandOut ?: return false
        return runCatching {
            synchronized(output) { output.write(bytes); output.flush() }
        }.isSuccess
    }

    private fun parser(extension: (Int, ByteArray) -> Unit = { _, _ -> }) = ControlStreamParser({ code ->
        if (!closed) when (code) {
            CMD_STATE_PLAYING, CMD_RESUME_STREAM -> {
                if (paused) {
                    lead.resume()
                    if (active) listener.onResume()
                }
                paused = false
            }
            CMD_STATE_PAUSED, CMD_PAUSE_STREAM -> {
                paused = true
                if (active) listener.onPause()
            }
            CMD_VOL_UP, CMD_VOL_DOWN -> if (enhanced && active && !exclusive) volume(code)
            CMD_SHUTDOWN -> finish = true
        }
    }, { type, payload ->
        when (type) {
            EXT_ART -> if (!active) coverUri = storeCover(payload)
            EXT_META -> ControlEnvelope.decodeMeta(payload)?.let { meta = it; if (active) metadata(it) }
            EXT_PING -> ControlEnvelope.decodePing(payload)?.let {
                send(ControlEnvelope.encodePong(it, System.nanoTime()))
            }
            else -> extension(type, payload)
        }
    })

    @Synchronized private fun begin(format: AudioFormat, label: String, mode: Bpa1TransportMode) {
        check(!closed)
        lead = AdaptiveLead(options?.preferences?.buffer ?: BufferMode.AUTO)
        val m = meta
        offsetMs = m?.let { it.positionMs.coerceIn(0L, it.durationMs.coerceAtLeast(0)) } ?: 0L
        sequence = 0u
        finish = false
        listener.onTrackStart(Bpa1IncomingTrack(m?.title?.takeIf { it.isNotBlank() } ?: "DACIt",
            m?.artist.orEmpty(), m?.album.orEmpty(), format, m?.durationMs?.coerceAtLeast(0) ?: 0, 0u), label, mode)
        active = true
        wasConnected = true
        synchronized(boostGuard) {
            lease = PlaybackLease(context, options?.network == true && options?.preferences?.wifi == true,
                initiallyPlaying = !paused && !closed)
        }
        if (meta !== m) meta?.let(metadata)
        if (paused) listener.onPause()
        status("$label, ${format.formatted()}" + if (lossy) ", lossy" else "")
    }

    private fun push(format: AudioFormat, data: ByteArray, length: Int) {
        var deadline = System.nanoTime() + 8_000_000_000L
        var limit = -1
        while (!closed) {
            // Ordered sessions carry the resume command in this same stream.
            // Reject out-of-order audio before adjusting lead or accepting a packet.
            if (paused && enhanced) throw IOException("Unexpected audio while paused")
            val report = listener.queryBufferReport() ?: throw IOException("Output unavailable")
            if (limit < 0) limit = if (paced) lead.observe(System.nanoTime(), report.underruns, report.bufferedMs) else report.targetMs
            if (report.freeBytes >= length && report.bufferedMs <= limit) break
            if (paused) deadline = System.nanoTime() + 8_000_000_000L
            if (System.nanoTime() > deadline) throw IOException("Audio output stalled")
            Thread.sleep(5)
        }
        if (closed) return
        val header = Bpa1Protocol.Bpa1Header(format.sampleRate, format.bitDepth, format.channels, length, sequence++)
        val packet = header.encode().copyOf(16 + length)
        data.copyInto(packet, 16, 0, length)
        synchronized(this) { if (!closed) listener.onPacket(packet, header) }
        if (paced && !closed) {
            accepted += length
            if (!send(ControlEnvelope.buildFrame(CREDIT, java.nio.ByteBuffer.allocate(8).putLong(accepted).array()))) {
                throw IOException("Sender disconnected")
            }
        }
    }

    private fun end(discard: Boolean = false) {
        synchronized(boostGuard) { lease.also { lease = null } }?.close()
        val previous = meta
        if (active && !closed) {
            if (!paused && !discard) {
                listener.onTrackEnd()
                listener.awaitDrain()
            }
            synchronized(this) { if (!closed) listener.onStop() }
        }
        active = false
        paused = false
        finish = false
        if (previous === meta) meta = null
    }

    @Volatile private var pcGate: PcPeerGate? = null
    private val controlSlots = Semaphore(8)
    @Volatile private var activeControlSocket: Socket? = null

    fun decidePcApproval(id: Long, allow: Boolean) {
        pcGate?.decide(id, allow)
    }

    private fun serve(server: ServerSocket, gate: PcPeerGate, block: (Socket) -> Unit) {
        while (!closed) {
            val socket = own(server.accept())
            try {
                val host = socket.inetAddress
                if (!closed && gate.authorize(host)) {
                    socket.tcpNoDelay = true
                    block(socket)
                }
            } finally {
                links.remove(socket)
                socket.close()
            }
        }
    }

    fun quick(name: String) {
        val tickets = JoinTickets()
        val bindAddr = listenBindAddress(context)
        val server = own(ServerSocket()).apply { reuseAddress = true; bind(InetSocketAddress(bindAddr, PORT)) }
        // Discovery stays on wildcard so limited UDP broadcasts still arrive on Linux/Android.
        val discovery = own(DatagramSocket(null)).apply { reuseAddress = true; bind(InetSocketAddress(DISCO_PORT)) }
        val label = (RESPONSE + name.take(42)).toByteArray()
        thread(isDaemon = true, name = "DazzItDiscovery") {
            runCatching {
                val query = roomProbe(options?.room)
                while (!closed && !discovery.isClosed) {
                    val packet = DatagramPacket(ByteArray(64), 64)
                    discovery.receive(packet)
                    if (packet.address !is Inet4Address || !packet.address.isSiteLocalAddress ||
                        packet.length != query.size || !query.contentEquals(packet.data.copyOf(packet.length))) continue
                    val reply = label + tickets.issue(packet.address, System.nanoTime())
                    discovery.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
                }
            }
        }
        status("Visible as $name")
        while (!closed) {
            val socket = own(server.accept())
            try {
                val host = socket.inetAddress
                if (host !is Inet4Address || !host.isSiteLocalAddress) continue
                socket.tcpNoDelay = true
                socket.soTimeout = 2500
                val input = DataInputStream(socket.getInputStream().buffered(65536))
                val key = ByteArray(16)
                val joined = runCatching {
                    input.readInt() == QUICK && tickets.consume(host, key.also { input.readFully(it) }, System.nanoTime())
                }.getOrDefault(false)
                if (!joined) continue
                val output = DataOutputStream(socket.getOutputStream())
                output.writeInt(QUICK)
                output.flush()
                if (runCatching { input.readInt() }.getOrNull() != SESSION) continue
                discovery.close()
                server.close()
                socket.soTimeout = 0
                audioReply = output
                wasConnected = true
                paced = true
                session(input, host.hostAddress ?: "Wi-Fi", Bpa1TransportMode.DACIT_TCP)
                return
            } finally {
                links.remove(socket)
                socket.close()
            }
        }
    }

    fun lan(address: String, udp: Boolean, pc: Boolean = false) {
        val trusted = if (pc && address.isBlank() && !udp) null else trustedPeer(address)
        val gate = PcPeerGate(trusted, onApprovalChanged = onApprovalChanged)
        synchronized(this) {
            if (closed) return
            pcGate = gate
        }
        try {
            val bindAddr = listenBindAddress(context)
            val control = own(ServerSocket()).apply { reuseAddress = true; bind(InetSocketAddress(bindAddr, CMD_PORT)) }
            thread(isDaemon = true, name = "DACItControl") {
                runCatching {
                    while (!closed && !control.isClosed) {
                        val socket = own(control.accept())
                        val host = socket.inetAddress
                        if (closed || (trusted != null && host != trusted) ||
                            (trusted == null && (host !is Inet4Address || !host.isSiteLocalAddress)) ||
                            !controlSlots.tryAcquire()) {
                            links.remove(socket)
                            runCatching { socket.close() }
                            continue
                        }
                        thread(isDaemon = true, name = "DACItControlClient") {
                            try {
                                if (!gate.authorize(host) || closed || socket.isClosed) return@thread
                                socket.tcpNoDelay = true
                                socket.keepAlive = true // Ends links whose device has gone away.
                                socket.soTimeout = CONTROL_READ_TIMEOUT_MS
                                val out = socket.getOutputStream()
                                activeControlSocket = socket
                                commandOut = out
                                caps()?.let { out.write(it) }
                                val input = socket.getInputStream()
                                val buffer = ByteArray(4096)
                                val commandParser = parser()
                                while (!closed && !socket.isClosed) {
                                    val count = try {
                                        input.read(buffer)
                                    } catch (_: SocketTimeoutException) {
                                        // A sender may stay quiet for long before it plays.
                                        continue
                                    }
                                    if (count < 0) break
                                    if (count > 0) commandParser.feedBytes(buffer, 0, count)
                                }
                            } catch (_: Exception) {
                                // Never let one stalled control client block others.
                            } finally {
                                if (activeControlSocket === socket) {
                                    activeControlSocket = null
                                    commandOut = null
                                    if (paused && !closed) {
                                        lead.resume()
                                        paused = false
                                        if (active) listener.onResume()
                                    }
                                }
                                links.remove(socket)
                                runCatching { socket.close() }
                                controlSlots.release()
                            }
                        }
                    }
                }
            }
            // Discovery stays on wildcard so limited UDP broadcasts still arrive on Linux/Android.
            val discovery = own(DatagramSocket(null)).apply { reuseAddress = true; bind(InetSocketAddress(DISCO_PORT)) }
            thread(isDaemon = true, name = "DACItDiscovery") {
                runCatching {
                    while (!closed) {
                        val q = DatagramPacket(ByteArray(128), 128)
                        discovery.receive(q)
                        if (gate.canDiscover(q.address) && String(q.data, 0, q.length) == "DAPDAC?") {
                            val body = if (gate.isApproved(q.address)) caps()?.let { String(it, 6, it.size - 6) } ?: "{}" else "{}"
                            val reply = "DAPDAC!Dazz It|$body".toByteArray()
                            discovery.send(DatagramPacket(reply, reply.size, q.address, q.port))
                        }
                    }
                }
            }
            status(if (pc) "Ready for PC" else "Waiting for $address")
            if (udp) return receiveUdp(requireNotNull(trusted), bindAddr)
            val server = own(ServerSocket()).apply { reuseAddress = true; bind(InetSocketAddress(bindAddr, PORT)) }
            serve(server, gate) { socket ->
                try {
                    audioReply = socket.getOutputStream()
                    socket.soTimeout = 5000
                    val input = DataInputStream(socket.getInputStream().buffered(65536))
                    input.mark(4)
                    if (input.readInt() == SESSION) {
                        socket.soTimeout = 0
                        session(input, address, Bpa1TransportMode.DACIT_TCP)
                        return@serve
                    }
                    input.reset()
                    require(input.readInt() == MAGIC)
                    val sr = input.readInt()
                    val channels = input.readInt()
                    val code = input.readInt()
                    val floating = code == ENC_PCM_FLOAT
                    val fmt = pcmFormat(sr, if (floating) 2 else channels, if (floating) ENC_PCM_24 else code)
                    require(channels in 1..2)
                    socket.soTimeout = 0
                    begin(fmt, if (pc) "PC" else address, Bpa1TransportMode.DACIT_TCP)
                    val stride = if (floating) channels * 4 else fmt.channels * (fmt.bitDepth / 8)
                    val bytes = ByteArray(minOf(fmt.sampleRate / 50, 65535 / maxOf(6, stride)) * stride)
                    while (!closed) {
                        var n = 0
                        while (n < bytes.size) {
                            val got = input.read(bytes, n, bytes.size - n)
                            if (got < 0) break
                            n += got
                        }
                        require(n % stride == 0)
                        if (n > 0 && floating) {
                            val pcm = uniffi.dazzit_core.playerStereo(bytes.copyOf(n), 0u, channels.toUByte())
                            push(fmt, pcm, pcm.size)
                        } else if (n > 0) push(fmt, bytes, n)
                        if (n < bytes.size) break
                    }
                } finally {
                    audioReply = null
                    end()
                    if (!closed && wasConnected) throw IOException("Sender disconnected")
                }
            }
        } finally {
            gate.close()
            synchronized(this) { if (pcGate === gate) pcGate = null }
        }
    }

    private fun receiveUdp(trusted: InetAddress, bindAddr: InetAddress?) {
        val socket = own(DatagramSocket(null)).apply {
            reuseAddress = true
            bind(InetSocketAddress(bindAddr, PORT))
        }
        socket.soTimeout = 40
        socket.receiveBufferSize = 512 * 1024
        var stream: Int? = null
        var format: AudioFormat? = null
        var window: UdpWindow? = null
        var last = 0L
        val retired = LinkedHashSet<Int>()
        fun complete() {
            window?.flush(System.nanoTime(), true)
            stream?.let { retired.add(it) }
            if (retired.size > 8) retired.remove(retired.first())
            status("UDP, ${window?.lost ?: 0} packets lost")
            end()
            window = null
            stream = null
        }
        val data = ByteArray(2048)
        while (!closed) {
            val packet = DatagramPacket(data, data.size)
            try {
                socket.receive(packet)
            } catch (_: SocketTimeoutException) {
                val now = System.nanoTime()
                window?.flush(now)
                if (active && (finish || (!paused && now - last > 2_000_000_000L))) {
                    complete()
                    if (!closed) throw IOException("Sender disconnected")
                }
                continue
            }
            if (packet.address != trusted) continue
            val chunk = runCatching { DatagramAudio.parse(packet) }.getOrNull() ?: continue
            if (chunk.stream in retired) continue
            if (stream != chunk.stream) {
                if (active) complete()
                stream = chunk.stream
                format = chunk.format
                begin(chunk.format, "DACIt UDP", Bpa1TransportMode.DACIT_UDP)
                window = UdpWindow { push(it.format, it.pcm, it.pcm.size) }
            }
            if (format != chunk.format) continue
            last = System.nanoTime()
            window?.offer(chunk, last)
        }
    }

    // One ordered stream carries format boundaries, metadata, controls and PCM.
    // The reverse direction remains available when the queue is idle.
    private fun session(data: DataInputStream, label: String, mode: Bpa1TransportMode) {
        enhanced = true
        wasConnected = true
        caps()?.let { send(it) }
        var opus: uniffi.dazzit_core.LinkDecoder? = null
        status("$label, Connected")
        var format: AudioFormat? = null
        var guest: app.dazzit.player.ui.WidditReplica? = null
        var local = false
        fun useLocal(epoch: Long, yes: Boolean) {
            send(ControlEnvelope.buildFrame(ROOM_LOCAL, java.nio.ByteBuffer.allocate(9)
                .putLong(epoch).put(if (yes) 1.toByte() else 0.toByte()).array()))
        }
        val parser = parser { type, payload ->
            when (type) {
                ROOM_STATE -> if (options?.room != null && payload.size == 2) {
                    roomState(payload[0].toInt() == 1, payload[1].toInt() == 1)
                }
                ROOM_BOOT -> if (options?.room != null) { removed = true; finish = true }
                ROOM_SONG -> if (options?.room != null && payload.size in 8..40 && format != null) {
                    val epoch = java.nio.ByteBuffer.wrap(payload).long
                    val video = String(payload, 8, payload.size - 8, Charsets.UTF_8)
                    guest?.close()
                    guest = meta?.let { replica(epoch, it, video) }
                }
                ROOM_CLOCK -> if (options?.room != null && payload.size == 16) {
                    val clock = java.nio.ByteBuffer.wrap(payload)
                    val epoch = clock.long
                    val at = clock.long
                    val copy = guest
                    if (copy != null && copy.epoch == epoch && at >= copy.position && at - copy.position <= 2000) {
                        val source = copy.source()
                        if (source == null) copy.position = at
                        else if (!paused) {
                            val current = meta
                            try {
                                if (!local) {
                                    end(true)
                                    meta = current?.copy(positionMs = copy.position)
                                    sourceKind = 1
                                    begin(source.item.start.format, label, mode)
                                    useLocal(epoch, true)
                                    local = true
                                    status(source.label)
                                }
                                copy.render(at) { push(source.item.start.format, it, it.size) }
                            } catch (e: Exception) {
                                copy.close()
                                guest = null
                                end(true)
                                meta = current?.copy(positionMs = at)
                                local = false
                                useLocal(epoch, false)
                                status("Using host audio")
                            }
                        }
                    }
                }
                SOURCE_EXT -> {
                    require(format == null && payload.size == 1) { "Unexpected source type during playback" }
                    sourceKind = payload[0].toInt()
                    require(sourceKind in 0..2)
                }
                TRACK_EXT -> {
                    coverUri = null
                    require(format == null && payload.size == 16) { "Invalid track header or missing track end" }
                    val header = java.nio.ByteBuffer.wrap(payload)
                    require(header.int == MAGIC)
                    val rate = header.int
                    val channels = header.int
                    val encoding = header.int
                    lossy = encoding == ADPCM || encoding == ENC_OPUS
                    if (encoding == ADPCM) require(mode == Bpa1TransportMode.DACIT_BT && channels == 2 && rate <= 48000)
                    if (encoding == ENC_OPUS) {
                        require(rate == 48000 && channels == 2)
                        opus = uniffi.dazzit_core.LinkDecoder()
                    }
                    format = pcmFormat(rate, channels, if (lossy) ENC_PCM_16 else encoding)
                }
                END_EXT -> {
                    guest?.close()
                    guest = null
                    local = false
                    require(payload.size == 1)
                    end(payload[0].toInt() != 0)
                    opus?.close()
                    opus = null
                    format = null
                    sourceKind = 0
                    status("$label, Ready")
                }
            }
        }
        try {
            while (!closed && !finish) {
                val kind = data.read()
                if (kind == -1) break
                val size = data.readInt()
                require(size in 1..(if (kind == PKT_AUDIO) 16384 else 262150)) { "Invalid session packet length: $size" }
                val frame = ByteArray(size)
                data.readFully(frame)
                when (kind) {
                    PKT_CMD -> parser.feedBytes(frame)
                    PKT_AUDIO -> {
                        if (local) continue
                        val fmt = requireNotNull(format)
                        val pcm = opus?.decode(frame) ?: if (lossy) uniffi.dazzit_core.btUnpack(frame) else frame
                        require(pcm.size % (fmt.channels * fmt.bitDepth / 8) == 0) { "Partial PCM frame: ${pcm.size} bytes at ${fmt.bitDepth} bit, ${fmt.channels} ch" }
                        if (!active) begin(fmt, label, mode)
                        push(fmt, pcm, pcm.size)
                    }
                    else -> throw IOException("Invalid session packet")
                }
            }
        } finally {
            guest?.close()
            opus?.close()
            end(true)
            enhanced = false
            lossy = false
        }
    }

    fun framed(input: InputStream, output: OutputStream, label: String) {
        val data = DataInputStream(input.buffered(65536))
        data.mark(4)
        if (data.readInt() == SESSION) {
            audioReply = output
            session(data, label, if (label == "USB") Bpa1TransportMode.USB_AOA else Bpa1TransportMode.DACIT_BT)
            return
        }
        data.reset()
        val fmt = readHeader(data, true)
        val parser = parser()
        audioReply = output
        begin(fmt, label, if (label == "USB") Bpa1TransportMode.USB_AOA else Bpa1TransportMode.DACIT_BT)
        try {
            while (!closed && !finish) {
                val kind = data.read()
                if (kind < 0) break
                val size = data.readInt()
                require(size in 1..262150)
                val payload = ByteArray(size)
                data.readFully(payload)
                when (kind) {
                    PKT_AUDIO -> {
                        val stride = fmt.channels * (fmt.bitDepth / 8)
                        require(size % stride == 0)
                        val step = (65535 / stride) * stride
                        for (offset in payload.indices step step) {
                            val length = minOf(size - offset, step)
                            push(fmt, if (offset == 0) payload else payload.copyOfRange(offset, offset + length), length)
                        }
                    }
                    PKT_CMD -> parser.feedBytes(payload)
                    else -> throw IOException("Unknown frame")
                }
            }
        } finally {
            end()
        }
    }
}
