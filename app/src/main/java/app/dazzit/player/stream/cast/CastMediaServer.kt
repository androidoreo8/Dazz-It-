package app.dazzit.player.stream.cast

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore

/** One readable item with a known length. */
internal interface CastSource {
    val length: Long
    val mime: String
    val fileName: String

    /** A new stream starting [offset] bytes in. The caller closes it. */
    fun open(offset: Long): InputStream
    fun open(offset: Long, count: Long): InputStream = open(offset)
}

internal sealed interface ByteRange {
    /** No usable Range header: send everything with 200. */
    data object Whole : ByteRange
    data class Part(val start: Long, val end: Long) : ByteRange
    data object Unsatisfiable : ByteRange

    companion object {
        /** RFC 7233, single ranges only. Malformed headers are ignored. */
        fun parse(header: String?, length: Long): ByteRange {
            val match = header?.let { PATTERN.matchEntire(it.trim()) } ?: return Whole
            val (first, last) = match.destructured
            if (first.isEmpty() && last.isEmpty()) return Whole
            if (first.isEmpty()) {
                val suffix = last.toLongOrNull() ?: return Whole
                if (suffix <= 0 || length <= 0) return Unsatisfiable
                return Part((length - suffix).coerceAtLeast(0), length - 1)
            }
            val start = first.toLongOrNull() ?: return Whole
            val end = if (last.isEmpty()) null else last.toLongOrNull() ?: return Whole
            if (end != null && end < start) return Whole
            if (start >= length) return Unsatisfiable
            return Part(start, minOf(end ?: (length - 1), length - 1))
        }

        private val PATTERN = Regex("""bytes\s*=\s*(\d*)\s*-\s*(\d*)""")
    }
}

/** In-memory cover image served alongside its track on [CastMediaServer]. */
internal class CastCover(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    override val mime: String = "image/jpeg",
) : CastSource {
    override val length: Long get() = bytes.size.toLong()
    override val fileName: String get() = "cover.jpg"

    override fun open(offset: Long): InputStream = open(offset, length - offset)

    override fun open(offset: Long, count: Long): InputStream {
        val start = offset.toInt().coerceIn(0, bytes.size)
        val size = count.toInt().coerceIn(0, bytes.size - start)
        return ByteArrayInputStream(bytes, start, size)
    }
}

internal data class PublishedMedia(val audioUrl: String, val coverUrl: String?)

/**
 * Serves exactly one item (and optional cover image), read only, at unguessable paths on one local address.
 * Nothing else can be requested: there is no directory and no file name lookup.
 */
internal class CastMediaServer(address: InetAddress, private val receiver: InetAddress) : Closeable {
    private class PublishedCover(val path: String, val source: CastCover)
    private class Published(val path: String, val source: CastSource, val cover: PublishedCover?)

    private val server = ServerSocket().apply {
        reuseAddress = true
        bind(InetSocketAddress(address, 0))
    }
    private val host = address.hostAddress.orEmpty()
    private val random = SecureRandom()
    private val slots = Semaphore(MAX_CONNECTIONS)
    private val open = Collections.synchronizedSet(HashSet<Socket>())
    private val pool = Executors.newCachedThreadPool { task -> Thread(task, "Cast server").apply { isDaemon = true } }

    @Volatile
    private var published: Published? = null

    init {
        Thread(::accept, "Cast accept").apply { isDaemon = true }.start()
    }

    /** Replaces the served item and returns its address. The previous address stops working. */
    @Synchronized
    fun publish(source: CastSource): String = publish(source, null).audioUrl

    /** Replaces the served item and optional cover image, returning both addresses. */
    @Synchronized
    fun publish(source: CastSource, cover: CastCover?): PublishedMedia {
        check(!server.isClosed)
        val extension = source.fileName.substringAfterLast('.', "")
            .filter { it.isLetterOrDigit() && it.code < 128 }.take(5).lowercase()
        val path = "/${nextToken()}/track" + if (extension.isEmpty()) "" else ".$extension"
        val publishedCover = cover?.takeIf { it.length > 0 }?.let {
            PublishedCover("/${nextToken()}/cover.jpg", it)
        }
        published = Published(path, source, publishedCover)
        dropConnections()
        return PublishedMedia(urlFor(path), publishedCover?.let { urlFor(it.path) })
    }

    private fun nextToken(): String =
        ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    private fun urlFor(path: String): String {
        val literal = if (':' in host) "[$host]" else host
        return "http://$literal:${server.localPort}$path"
    }

    @Synchronized
    override fun close() {
        published = null
        runCatching { server.close() }
        dropConnections()
        pool.shutdown()
    }

    private fun dropConnections() {
        synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
    }

    private fun accept() {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                continue
            }
            if (!LanHttp.isLocalAddress(socket.inetAddress) || !slots.tryAcquire()) {
                runCatching { socket.close() }
                continue
            }
            open += socket
            try {
                pool.execute {
                    try {
                        socket.use { serve(it) }
                    } catch (_: IOException) {
                        // Renderers drop connections when they seek or stop.
                    } catch (_: RuntimeException) {
                        // A source that vanished must not take the app down.
                    } finally {
                        open -= socket
                        slots.release()
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                open -= socket
                slots.release()
                runCatching { socket.close() }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 15_000
        val input = BufferedInputStream(socket.getInputStream())
        val request = readLine(input)?.split(' ') ?: return
        var range: String? = null
        var lines = 0
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            if (++lines > 64) return
            if (line.substringBefore(':').trim().equals("Range", ignoreCase = true)) {
                range = line.substringAfter(':').trim()
            }
        }
        val out = socket.getOutputStream()
        val method = request.getOrNull(0)
        val item = published
        val requestPath = request.getOrNull(1)
        val (source, isCover) = when {
            socket.inetAddress != receiver || item == null || requestPath == null -> null
            requestPath == item.path -> item.source to false
            item.cover != null && requestPath == item.cover.path -> item.cover.source to true
            else -> null
        } ?: return respond(out, "404 Not Found", listOf("Content-Length: 0"))
        // A Cast web receiver can preflight range requests to the current token only.
        if (method == "OPTIONS") return respond(out, "204 No Content", listOf(
            "Access-Control-Allow-Origin: *",
            "Access-Control-Allow-Methods: GET, HEAD, OPTIONS",
            "Access-Control-Allow-Headers: Range",
        ))
        if (method != "GET" && method != "HEAD") {
            return respond(out, "405 Method Not Allowed", listOf("Allow: GET, HEAD, OPTIONS", "Content-Length: 0"))
        }
        val total = source.length
        val wanted = ByteRange.parse(range, total)
        if (wanted == ByteRange.Unsatisfiable) {
            return respond(out, "416 Range Not Satisfiable", listOf("Content-Range: bytes */$total", "Content-Length: 0"))
        }
        val part = wanted as? ByteRange.Part
        val start = part?.start ?: 0L
        val count = if (part == null) total else part.end - part.start + 1
        val headers = mutableListOf(
            "Content-Type: ${source.mime}",
            "Content-Length: $count",
            "Accept-Ranges: bytes",
            "Cache-Control: no-store",
            "Access-Control-Allow-Origin: *",
            "Access-Control-Expose-Headers: Accept-Ranges, Content-Length, Content-Range",
        )
        if (isCover) {
            headers += "Cross-Origin-Resource-Policy: cross-origin"
            headers += "transferMode.dlna.org: Interactive"
        } else {
            headers += "transferMode.dlna.org: Streaming"
            headers += "contentFeatures.dlna.org: ${UpnpProtocol.DLNA_FEATURES}"
        }
        if (part != null) headers += "Content-Range: bytes ${part.start}-${part.end}/$total"
        if (method == "HEAD") return respond(out, if (part == null) "200 OK" else "206 Partial Content", headers)
        source.open(start, count).use { data ->
            respond(out, if (part == null) "200 OK" else "206 Partial Content", headers)
            val buffer = ByteArray(64 * 1024)
            var left = count
            while (left > 0) {
                val read = data.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (read == -1) break
                out.write(buffer, 0, read)
                left -= read
            }
            out.flush()
        }
    }

    private fun respond(out: OutputStream, status: String, headers: List<String>) {
        val head = buildString {
            append("HTTP/1.1 ").append(status).append("\r\n")
            headers.forEach { append(it).append("\r\n") }
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun readLine(input: InputStream): String? {
        val line = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1) return null
            if (byte == '\n'.code) return line.toString("ISO-8859-1")
            if (byte != '\r'.code) line.write(byte)
            if (line.size() > 4096) return null
        }
    }

    private companion object {
        const val MAX_CONNECTIONS = 8
    }
}
