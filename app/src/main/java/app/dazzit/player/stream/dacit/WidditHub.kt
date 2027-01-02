package app.dazzit.player.stream.dacit

import app.dazzit.player.stream.AuthLockoutTracker
import java.io.*
import java.net.*
import java.nio.ByteBuffer
import java.util.concurrent.*
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow

internal const val ROOM_STATE = 0x51
internal const val ROOM_MUTE = 0x52
internal const val ROOM_SONG = 0x53
internal const val ROOM_CLOCK = 0x54
internal const val ROOM_LOCAL = 0x55
internal const val ROOM_BOOT = 0x56
internal const val ROOM_LIGHT = 0x57494433
internal const val ROOM_MAGIC = 0x57494432

internal fun hostProbe(code: String) = roomProbe(code) + "!HOST".toByteArray()

// A LAN access check, not encryption of the audio stream.
internal fun roomProof(password: String, ticket: ByteArray): ByteArray {
    if (password.isEmpty()) return ByteArray(32)
    return javax.crypto.Mac.getInstance("HmacSHA256").run {
        init(javax.crypto.spec.SecretKeySpec(password.toByteArray(), "HmacSHA256"))
        doFinal(ticket)
    }
}

internal data class RoomPerson(val id: Long, val name: String)
internal class RoomRoster {
    val members = MutableStateFlow<List<RoomPerson>>(emptyList())
    val requests = MutableStateFlow<List<RoomPerson>>(emptyList())
    private val decisions = mutableMapOf<Long, CompletableFuture<Boolean>>()
    @Synchronized fun ask(person: RoomPerson): CompletableFuture<Boolean> {
        val decision = CompletableFuture<Boolean>()
        decisions[person.id] = decision
        requests.value = requests.value + person
        return decision
    }
    @Synchronized fun decide(id: Long, accept: Boolean) {
        decisions.remove(id)?.complete(accept)
        requests.value = requests.value.filterNot { it.id == id }
    }
    @Synchronized fun clear() {
        decisions.keys.toList().forEach { decide(it, false) }
        members.value = emptyList()
    }
}

internal class WidditHub(
    private val options: DacItOptions,
    val roster: RoomRoster,
    val commands: (Int) -> Unit,
    val seek: (Long) -> Unit,
    val changeMute: (Boolean) -> Unit,
    private val bindAddress: InetAddress? = null,
) : Closeable {
    private val tickets = JoinTickets()
    private val authLockout = AuthLockoutTracker(maxFailures = 5, cooldownNanos = 30_000_000_000L)
    private val pendingApprovals = ConcurrentHashMap.newKeySet<InetAddress>()
    private val tcp = ServerSocket()
    private val udp = DatagramSocket(null)
    private val sockets = CopyOnWriteArraySet<Socket>()
    private val slots = Semaphore(8)
    private val guests = linkedMapOf<Long, Guest>()
    private val ids = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var stopped = false
    @Volatile private var allow = options.guestControl
    private var muted = options.muteHost
    private var epoch = 0L
    private var position = 0L
    private var paused = false
    private var replay: ((Long, Boolean) -> List<ByteArray>)? = null
    private var encoder: uniffi.dazzit_core.LinkEncoder? = null
    private var rate = 0
    private var bits = 0
    private fun releaseEncoder() {
        encoder?.close()
        encoder = null
    }
    private var clockAt = 0L
    private data class Message(val audio: Boolean, val bytes: ByteArray, val last: Boolean = false)
    private inner class Guest(val person: RoomPerson, val socket: Socket, val light: Boolean) {
        val queue = ArrayBlockingQueue<Message>(96)
        var local = false
        fun offer(bytes: ByteArray, audio: Boolean = false, last: Boolean = false) {
            if (!queue.offer(Message(audio, bytes, last))) runCatching { socket.close() }
        }
        fun start() = thread(isDaemon = true, name = "Widdit output") {
            try {
                val mux = FramedTransportMux(socket.getOutputStream())
                mux.audioOut.write(ByteBuffer.allocate(4).putInt(SESSION).array())
                while (!socket.isClosed && !stopped) {
                    val message = queue.poll(1, TimeUnit.SECONDS) ?: continue
                    (if (message.audio) mux.audioOut else mux.cmdOut).write(message.bytes)
                    if (message.last) break
                }
            } catch (_: IOException) { } finally { runCatching { socket.close() } }
        }
    }

    fun start() {
        tcp.reuseAddress = true
        tcp.bind(InetSocketAddress(bindAddress, PORT))
        // Discovery stays on wildcard so limited UDP broadcasts still arrive on Linux/Android.
        udp.reuseAddress = true
        udp.bind(InetSocketAddress(DISCO_PORT))
        val query = hostProbe(requireNotNull(options.room))
        thread(isDaemon = true, name = "Widdit discovery") {
            while (!stopped) try {
                val packet = DatagramPacket(ByteArray(64), 64)
                udp.receive(packet)
                if (packet.address !is Inet4Address || !packet.address.isSiteLocalAddress ||
                    !query.contentEquals(packet.data.copyOf(packet.length))) continue
                val msg = (RESPONSE + "Widdit").toByteArray() + tickets.issue(packet.address, System.nanoTime())
                udp.send(DatagramPacket(msg, msg.size, packet.address, packet.port))
            } catch (_: IOException) { if (udp.isClosed) break }
        }
        thread(isDaemon = true, name = "Widdit lobby") {
            while (!stopped) {
                val socket = try { tcp.accept() } catch (_: IOException) { break }
                if (!socket.inetAddress.isSiteLocalAddress || !slots.tryAcquire()) { socket.close(); continue }
                sockets.add(socket)
                thread(isDaemon = true, name = "Widdit guest") {
                    val id = ids.incrementAndGet()
                    try { if (!stopped) socket.use { serve(it, id) } }
                    catch (_: Exception) { /* Never tear down the other guest streams. */ }
                    finally {
                        roster.decide(id, false)
                        synchronized(this) { guests.remove(id); publish() }
                        sockets.remove(socket)
                        runCatching { socket.close() }
                        slots.release()
                    }
                }
            }
        }
    }

    private fun serve(socket: Socket, id: Long) {
        socket.soTimeout = 4000
        socket.tcpNoDelay = true
        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        val protocol = input.readInt()
        if (protocol != ROOM_MAGIC && protocol != ROOM_LIGHT) return
        val addrKey = socket.inetAddress.hostAddress.orEmpty()
        if (authLockout.isLockedOut(addrKey, System.nanoTime())) return
        val token = ByteArray(16).also { input.readFully(it) }
        if (!tickets.consume(socket.inetAddress, token, System.nanoTime())) return
        val proof = ByteArray(32).also { input.readFully(it) }
        if (!java.security.MessageDigest.isEqual(proof, roomProof(options.password, token))) {
            authLockout.recordFailure(addrKey, System.nanoTime())
            output.writeInt(1); return
        }
        authLockout.recordSuccess(addrKey)
        val name = input.readUTF().filterNot { it.isISOControl() }.take(40).ifBlank { "Guest" }
        val person = RoomPerson(id, name)
        if (options.approve) {
            if (!pendingApprovals.add(socket.inetAddress)) { output.writeInt(2); return }
            val approved = try {
                roster.ask(person).get(40, TimeUnit.SECONDS)
            } finally {
                pendingApprovals.remove(socket.inetAddress)
            }
            if (!approved) { output.writeInt(2); return }
        }
        socket.soTimeout = 0
        val guest = Guest(person, socket, protocol == ROOM_LIGHT)
        synchronized(this) {
            if (stopped || guests.size >= 4) { output.writeInt(3); return }
            guests[id] = guest
            publish()
            guest.offer(state())
            replay?.invoke(position, guest.light)?.forEach { guest.offer(it) }
        }
        output.writeInt(0)
        guest.start()
        parseCommands(input, ControlStreamParser({ code ->
            if (allowed(id) && code != CMD_SHUTDOWN) commands(code)
        }, { type, bytes ->
            when (type) {
                ROOM_MUTE -> if (allowed(id) && bytes.size == 1) changeMute(bytes[0].toInt() == 1)
                SEEK_ABSOLUTE -> if (allowed(id) && bytes.size == 8) seek(ByteBuffer.wrap(bytes).long.coerceAtLeast(0))
                ROOM_LOCAL -> synchronized(this) {
                    if (bytes.size == 9 && ByteBuffer.wrap(bytes).long == epoch) guest.local = bytes[8].toInt() == 1
                }
            }
        }))
    }

    @Synchronized private fun allowed(id: Long) = allow && id in guests && !stopped
    private fun publish() { roster.members.value = guests.values.map { it.person } }
    @Synchronized fun kick(id: Long) {
        val guest = guests.remove(id) ?: return
        guest.queue.clear()
        guest.offer(ControlEnvelope.buildFrame(ROOM_BOOT, byteArrayOf(1)), last = true)
        publish()
    }
    private fun state() = ControlEnvelope.buildFrame(ROOM_STATE,
        byteArrayOf(if (muted) 1 else 0, if (allow) 1 else 0))
    @Synchronized fun controls(mute: Boolean, grant: Boolean) {
        muted = mute
        allow = grant
        val frame = state()
        guests.values.forEach { it.offer(frame) }
    }
    @Synchronized fun begin(header: ByteArray, kind: Int, info: app.dazzit.player.stream.Bpa1Protocol.ControlMessage.TrackStart,
                            base: Long, art: ByteArray?, video: String?) {
        epoch++
        position = base
        clockAt = base
        paused = false
        val identity = ControlEnvelope.buildFrame(ROOM_SONG, ByteBuffer.allocate(8).putLong(epoch).array() +
            video.orEmpty().take(32).toByteArray())
        releaseEncoder()
        val wire = ByteBuffer.wrap(header)
        rate = wire.getInt(4)
        bits = if (wire.getInt(12) == ENC_PCM_16) 16 else 24
        val start = ControlEnvelope.buildFrame(TRACK_EXT, header)
        val compressed = ControlEnvelope.buildFrame(TRACK_EXT, WirePlan(48000, ENC_OPUS).header())
        val lossy = ControlEnvelope.buildFrame(SOURCE_EXT, byteArrayOf(2))
        val source = ControlEnvelope.buildFrame(SOURCE_EXT, byteArrayOf(kind.toByte()))
        replay = { at, light ->
            listOfNotNull(if (light) lossy else source, if (light) compressed else start, ControlEnvelope.encodeMeta(info.title, info.artist, info.album,
                "Widdit", info.durationMs + base, at, !paused, ""), art, identity,
                byteArrayOf((if (paused) CMD_STATE_PAUSED else CMD_STATE_PLAYING).toByte()))
        }
        guests.values.forEach { guest ->
            guest.local = false
            replay!!(base, guest.light).forEach { guest.offer(it) }
        }
    }
    @Synchronized fun pause(value: Boolean) {
        paused = value
        guests.values.forEach { it.offer(byteArrayOf((if (value) CMD_STATE_PAUSED else CMD_STATE_PLAYING).toByte())) }
    }
    @Synchronized fun emit(packet: ByteArray, offset: Int, endMs: Long) {
        position = endMs
        if (guests.values.any { !it.local }) {
            val audio = packet.copyOfRange(offset, packet.size)
            guests.values.forEach { if (!it.local && !it.light) it.offer(audio, audio = true) }
            if (guests.values.any { it.light && !it.local }) compress(audio, false)
            else releaseEncoder()
        } else releaseEncoder()
        if (position - clockAt >= 40) tick()
    }
    private fun compress(bytes: ByteArray, flush: Boolean) {
        try {
            val current = encoder ?: uniffi.dazzit_core.LinkEncoder(rate.toUInt(), bits.toUShort(),
                48000u, 96u).also { encoder = it }
            for (frame in current.push(bytes, flush)) {
                guests.values.forEach { if (it.light && !it.local) it.offer(frame, audio = true) }
            }
        } catch (_: Exception) {
            // Never feed raw PCM to an Opus decoder or interrupt the PCM group.
            releaseEncoder()
            guests.values.filter { it.light && !it.local }.forEach { runCatching { it.socket.close() } }
        }
    }
    private fun tick() {
        clockAt = position
        val frame = ControlEnvelope.buildFrame(ROOM_CLOCK, ByteBuffer.allocate(16).putLong(epoch).putLong(position).array())
        guests.values.forEach { it.offer(frame) }
    }
    @Synchronized fun end(switched: Boolean) {
        if (!switched && encoder != null) compress(byteArrayOf(), true)
        releaseEncoder()
        tick()
        val frame = ControlEnvelope.buildFrame(END_EXT, byteArrayOf(if (switched) 1 else 0))
        guests.values.forEach { it.offer(frame) }
        replay = null
    }
    override fun close() {
        stopped = true
        runCatching { tcp.close() }
        udp.close()
        sockets.forEach { runCatching { it.close() } }
        pendingApprovals.clear()
        authLockout.clear()
        synchronized(this) { releaseEncoder(); guests.clear(); roster.clear() }
    }
}
