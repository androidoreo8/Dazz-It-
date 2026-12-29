package app.dazzit.player.stream.cast

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * A very small HTTP/1.1 client for speakers on the local network. Speakers only speak plain
 * HTTP, which the app's other HTTP stacks refuse. Keeping it to private addresses means
 * nothing else in the app has to allow cleartext traffic.
 */
internal object LanHttp {
    private const val MAX_BODY = 512 * 1024
    private const val MAX_LINE = 8 * 1024

    class Reply(val status: Int, val body: String)

    fun isLocalAddress(address: InetAddress): Boolean =
        app.dazzit.player.stream.isLocalInetAddress(address)

    fun get(url: URL, timeoutMs: Int = 4_000, maxBody: Int = MAX_BODY): Reply =
        request(url, "GET", emptyMap(), null, timeoutMs, maxBody)

    fun post(
        url: URL,
        headers: Map<String, String>,
        body: ByteArray,
        timeoutMs: Int = 6_000,
        maxBody: Int = MAX_BODY,
    ): Reply = request(url, "POST", headers, body, timeoutMs, maxBody)

    private fun request(
        url: URL,
        method: String,
        headers: Map<String, String>,
        body: ByteArray?,
        timeoutMs: Int,
        maxBody: Int = MAX_BODY,
    ): Reply {
        if (!url.protocol.equals("http", ignoreCase = true)) throw IOException("Not a plain HTTP device")
        val host = url.host.removePrefix("[").removeSuffix("]")
        val address = InetAddress.getByName(host)
        if (!isLocalAddress(address)) throw IOException("Device is not on the local network")
        val port = if (url.port == -1) 80 else url.port
        Socket().use { socket ->
            socket.connect(InetSocketAddress(address, port), timeoutMs)
            socket.soTimeout = timeoutMs
            socket.getOutputStream().apply {
                write(requestHead(url, method, headers, body?.size))
                if (body != null) write(body)
                flush()
            }
            return readReply(BufferedInputStream(socket.getInputStream()), maxBody)
        }
    }

    class StreamReply(val status: Int, val headers: Map<String, String>, val body: InputStream)

    /**
     * GET that leaves the body unread, for passing a song along. The caller closes [StreamReply.body].
     * Only bodies of a stated length are accepted, so no chunk decoding is needed.
     */
    fun stream(url: URL, headers: Map<String, String>): StreamReply {
        if (!url.protocol.equals("http", ignoreCase = true)) throw IOException("Not a plain HTTP server")
        val address = InetAddress.getByName(url.host.removePrefix("[").removeSuffix("]"))
        if (!isLocalAddress(address)) throw IOException("Server is not on the local network")
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(address, if (url.port == -1) 80 else url.port), 8_000)
            socket.soTimeout = 20_000
            socket.getOutputStream().apply {
                write(requestHead(url, "GET", headers, null))
                flush()
            }
            val input = BufferedInputStream(socket.getInputStream())
            val status = readLine(input).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Bad reply")
            val received = HashMap<String, String>()
            while (true) {
                val line = readLine(input)
                if (line.isEmpty()) break
                if (received.size > 100) throw IOException("Too many headers")
                received[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':', "").trim()
            }
            if (received["transfer-encoding"]?.contains("chunked", true) == true) {
                throw IOException("Server sends no length")
            }
            val body = object : FilterInputStream(input) {
                override fun close() {
                    socket.close()
                }
            }
            return StreamReply(status, received, body)
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }

    private fun requestHead(url: URL, method: String, headers: Map<String, String>, bodySize: Int?): ByteArray {
        val path = url.file.ifEmpty { "/" }
        require(path.none { it == '\r' || it == '\n' || it == ' ' }) { "Bad address" }
        val head = StringBuilder()
        head.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
        head.append("Host: ").append(url.authority.substringAfterLast('@')).append("\r\n")
        head.append("Connection: close\r\n")
        headers.forEach { (name, value) ->
            require(value.none { it == '\r' || it == '\n' }) { "Bad header" }
            head.append(name).append(": ").append(value).append("\r\n")
        }
        if (bodySize != null) head.append("Content-Length: ").append(bodySize).append("\r\n")
        head.append("\r\n")
        return head.toString().toByteArray(Charsets.ISO_8859_1)
    }

    fun readReply(input: InputStream, maxBody: Int = MAX_BODY): Reply {
        val status = readLine(input).split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Bad reply")
        var length: Int? = null
        var chunked = false
        var headerCount = 0
        while (true) {
            val line = readLine(input)
            if (line.isEmpty()) break
            if (++headerCount > 100) throw IOException("Too many headers")
            val name = line.substringBefore(':').trim()
            val value = line.substringAfter(':', "").trim()
            if (name.equals("Content-Length", true)) length = value.toIntOrNull()
            if (name.equals("Transfer-Encoding", true)) chunked = value.contains("chunked", true)
        }
        val body = when {
            chunked -> readChunked(input, maxBody)
            length != null -> readExactly(input, length, maxBody)
            else -> readToEnd(input, maxBody)
        }
        return Reply(status, body.toString(Charsets.UTF_8))
    }

    private fun readLine(input: InputStream): String {
        val line = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1) {
                if (line.size() == 0) throw IOException("Connection closed")
                break
            }
            if (byte == '\n'.code) break
            if (byte != '\r'.code) line.write(byte)
            if (line.size() > MAX_LINE) throw IOException("Header too long")
        }
        return line.toString("ISO-8859-1")
    }

    private fun readExactly(input: InputStream, length: Int, maxBody: Int): ByteArray {
        if (length < 0 || length > maxBody) throw IOException("Reply too large")
        val bytes = ByteArray(length)
        var filled = 0
        while (filled < length) {
            val count = input.read(bytes, filled, length - filled)
            if (count == -1) throw IOException("Reply cut short")
            filled += count
        }
        return bytes
    }

    private fun readChunked(input: InputStream, maxBody: Int): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = readLine(input).substringBefore(';').trim().toIntOrNull(16)
                ?: throw IOException("Bad chunk")
            if (size == 0) return out.toByteArray()
            if (size < 0 || size > maxBody - out.size()) throw IOException("Reply too large")
            out.write(readExactly(input, size, maxBody))
            readLine(input)
        }
    }

    private fun readToEnd(input: InputStream, maxBody: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) return out.toByteArray()
            out.write(buffer, 0, count)
            if (out.size() > maxBody) throw IOException("Reply too large")
        }
    }
}
