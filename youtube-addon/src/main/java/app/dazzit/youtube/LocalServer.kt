package app.dazzit.youtube

import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Hands songs to the player on this phone only. The secret in the path keeps other apps out. */
internal class LocalServer(private val songs: Songs) {
    private val secret = UUID.randomUUID().toString()
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val workers = Executors.newCachedThreadPool { Thread(it, "Song reader").apply { isDaemon = true } }

    init {
        thread(name = "Song server", isDaemon = true) {
            while (true) {
                val client = socket.accept()
                workers.execute { client.use { runCatching { answer(it) } } }
            }
        }
    }

    fun url(id: String) = "http://127.0.0.1:${socket.localPort}/$secret/$id"

    private fun answer(client: Socket) {
        client.soTimeout = 15_000
        val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val (method, path) = reader.readLine().orEmpty().split(' ').takeIf { it.size == 3 } ?: return
        var range: String? = null
        while (true) {
            val line = reader.readLine() ?: return
            if (line.isEmpty()) break
            if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
        }
        val out = BufferedOutputStream(client.getOutputStream(), 64 * 1024)
        fun head(status: String, vararg headers: String) = out.write(
            (listOf("HTTP/1.1 $status", "Connection: close") + headers).joinToString("\r\n", postfix = "\r\n\r\n")
                .toByteArray(Charsets.ISO_8859_1),
        )
        val id = path.removePrefix("/$secret/")
        var song = if (id == path || !ID.matches(id) || method !in setOf("GET", "HEAD")) null else songs.existing(id)
        if (song == null) {
            head("404 Not Found", "Content-Length: 0")
            out.flush()
            return
        }
        val asked = range?.let(RANGE::matchEntire)
        val start = asked?.groupValues?.get(1)?.toLongOrNull() ?: 0
        val end = minOf(asked?.groupValues?.get(2)?.toLongOrNull() ?: Long.MAX_VALUE, song.length - 1)
        if (start > end) {
            head("416 Range Not Satisfiable", "Content-Range: bytes */${song.length}", "Content-Length: 0")
            out.flush()
            return
        }
        // The first piece comes before the headers, so a stream that broke is reported as an error.
        val first = try {
            if (method == "HEAD") ByteArray(0) else song.read(start, minOf(PIECE.toLong(), end - start + 1).toInt())
        } catch (e: IOException) {
            val next = songs.replace(id, song)
            val again = next?.let { runCatching { it.read(start, minOf(PIECE.toLong(), end - start + 1).toInt()) }.getOrNull() }
            if (next == null || again == null) {
                songs.drop(id)
                head("503 Service Unavailable", "Content-Length: 0")
                out.flush()
                return
            }
            song = next
            again
        }
        val common = arrayOf("Content-Type: ${song.mime}", "Accept-Ranges: bytes", "Content-Length: ${end - start + 1}")
        if (asked == null) head("200 OK", *common)
        else head("206 Partial Content", "Content-Range: bytes $start-$end/${song.length}", *common)
        out.write(first)
        var at = start + first.size
        while (method == "GET" && at <= end) {
            val piece = song.read(at, minOf(PIECE.toLong(), end - at + 1).toInt())
            out.write(piece)
            at += piece.size
        }
        out.flush()
    }

    private companion object {
        const val PIECE = 64 * 1024
        val ID = Regex("[A-Za-z0-9_-]{11}")
        val RANGE = Regex("bytes=(\\d+)-(\\d*)")
    }
}
