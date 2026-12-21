package app.dazzit.player.stream.dacit

import java.io.*
import java.net.*
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

internal const val QUICK = 0x445a5332 // DZS2
internal const val CREDIT = 0x44
internal const val QUERY = "DAPDAC?DZS2"
internal const val RESPONSE = "DAPDAC!DZS2|"

// Short-lived, single-use discovery tickets bind the TCP connection to the
// requesting LAN address. This prevents stale joins, not LAN impersonation.
internal class JoinTickets {
    private val random = SecureRandom()
    private val tickets = LinkedHashMap<InetAddress, Pair<Long, ByteArray>>()

    @Synchronized fun issue(host: InetAddress, now: Long): ByteArray {
        require(host is Inet4Address && host.isSiteLocalAddress)
        val old = tickets[host]
        if (old != null && now - old.first < 5_000_000_000L) return old.second
        if (tickets.size >= 64) tickets.remove(tickets.keys.first())
        return ByteArray(16).also { random.nextBytes(it); tickets[host] = now to it }
    }

    @Synchronized fun consume(host: InetAddress, token: ByteArray, now: Long): Boolean {
        val (issued, key) = tickets[host] ?: return false
        if (now - issued !in 0L..15_000_000_000L || !key.contentEquals(token)) return false
        tickets.remove(host)
        return true
    }
}

internal fun roomProbe(room: String?): ByteArray {
    if (room == null) return QUERY.toByteArray()
    require(room.length == 6 && room.all { it in '0'..'9' })
    return "WIDDIT?$room".toByteArray()
}

internal object QuickLan {
    fun search(host: InetAddress? = null, room: String? = null, findHost: Boolean = false): Map<InetAddress, Pair<String, ByteArray>> =
        DatagramSocket().use { socket ->
            val result = linkedMapOf<InetAddress, Pair<String, ByteArray>>()
            socket.broadcast = true
            socket.soTimeout = 150
            val targets: Collection<InetAddress> = if (host != null) listOf(host) else buildSet<InetAddress> {
                add(InetAddress.getByName("255.255.255.255"))
                runCatching {
                    NetworkInterface.getNetworkInterfaces().toList().flatMap { it.interfaceAddresses }
                        .filter { it.address is Inet4Address && it.address.isSiteLocalAddress }
                        .mapNotNullTo(this) { it.broadcast }
                }
            }
            val request = if (findHost) hostProbe(requireNotNull(room)) else roomProbe(room)
            repeat(2) {
                targets.forEach { target ->
                    runCatching { socket.send(DatagramPacket(request, request.size, target, DISCO_PORT)) }
                }
                val until = System.nanoTime() + 450_000_000L
                while (System.nanoTime() < until && result.size < 32) {
                    val reply = DatagramPacket(ByteArray(256), 256)
                    try { socket.receive(reply) } catch (_: SocketTimeoutException) { continue }
                    val ip = reply.address
                    if (ip !is Inet4Address || !ip.isSiteLocalAddress || reply.port != DISCO_PORT ||
                        (host != null && ip != host) || reply.length <= RESPONSE.length + 16) continue
                    val size = reply.length - 16
                    val label = String(reply.data, 0, size, Charsets.UTF_8)
                    if (!label.startsWith(RESPONSE)) continue
                    result[ip] = label.drop(RESPONSE.length).filterNot { it.isISOControl() }.take(42) to
                        reply.data.copyOfRange(size, reply.length)
                    if (host != null) return@use result
                }
            }
            result
        }

    fun connect(socket: Socket, token: ByteArray) {
        val output = DataOutputStream(socket.getOutputStream())
        output.writeInt(QUICK)
        output.write(token)
        output.flush()
        socket.soTimeout = 3000
        check(DataInputStream(socket.getInputStream()).readInt() == QUICK) { "Receiver unavailable" }
        socket.soTimeout = 0
    }
}

// Bound unacknowledged audio independently for each destination. Acknowledgements
// are cumulative across track changes, so late replies cannot credit a new track twice.
internal class PlaybackWindow {
    private val lock = Object()
    private var accepted = 0L
    private var sent = 0L

    fun acknowledge(total: Long) = synchronized(lock) {
        if (total > accepted && total <= sent) {
            accepted = total
            lock.notifyAll()
        }
    }

    fun available(bytesPerSecond: Int): Long = synchronized(lock) {
        (bytesPerSecond / 6L - (sent - accepted)).coerceAtLeast(0)
    }

    fun reserve(bytes: Int, bytesPerSecond: Int, cancelled: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        synchronized(lock) {
            while (sent != accepted && (bytesPerSecond / 6L - (sent - accepted)).coerceAtLeast(0) < bytes) {
                if (cancelled()) throw IOException("Disconnected")
                val remainingNs = until - System.nanoTime()
                if (remainingNs <= 0L) throw IOException("Receiver stalled")
                val waitMs = minOf(50L, maxOf(1L, (remainingNs + 999_999L) / 1_000_000L))
                try {
                    lock.wait(waitMs)
                } catch (_: InterruptedException) {
                    if (cancelled()) throw IOException("Disconnected")
                    Thread.currentThread().interrupt()
                    throw IOException("Interrupted")
                }
            }
            sent += bytes
        }
    }
}
