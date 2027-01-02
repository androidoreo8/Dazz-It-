package app.dazzit.player.stream.cast

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.net.URL

class CastMediaServerTest {
    private val content = "0123456789"
    private val source = object : CastSource {
        override val length = content.length.toLong()
        override val mime = "audio/flac"
        override val fileName = "My Song.flac"

        override fun open(offset: Long): InputStream =
            ByteArrayInputStream(content.toByteArray(), offset.toInt(), content.length - offset.toInt())
    }
    private val local = InetAddress.getByName("127.0.0.1")
    private val server = CastMediaServer(local, local)

    @Test
    fun evenTheRightPathIsHiddenFromOtherDevices() {
        CastMediaServer(local, InetAddress.getByName("127.0.0.2")).use { other ->
            val url = URL(other.publish(source))
            for (method in listOf("GET", "HEAD", "OPTIONS")) {
                assertTrue(request(url, method).startsWith("HTTP/1.1 404 "))
            }
        }
    }

    @After
    fun close() = server.close()

    private fun request(url: URL, method: String = "GET", path: String = url.path, range: String? = null): String =
        Socket(url.host, url.port).use { socket ->
            socket.soTimeout = 5_000
            val header = range?.let { "Range: $it\r\n" }.orEmpty()
            socket.getOutputStream().write("$method $path HTTP/1.1\r\nHost: x\r\n$header\r\n".toByteArray())
            socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
        }

    /** A closing socket may refuse the connection or drop it without a reply. Neither may carry the song. */
    private fun assertGone(url: URL) =
        assertEquals("", runCatching { request(url) }.getOrDefault(""))

    private fun body(reply: String) = reply.substringAfter("\r\n\r\n")

    @Test
    fun parsesRanges() {
        assertEquals(ByteRange.Whole, ByteRange.parse(null, 10))
        assertEquals(ByteRange.Part(2, 5), ByteRange.parse("bytes=2-5", 10))
        assertEquals(ByteRange.Part(7, 9), ByteRange.parse("bytes=7-", 10))
        assertEquals(ByteRange.Part(6, 9), ByteRange.parse("bytes=-4", 10))
        assertEquals(ByteRange.Part(0, 9), ByteRange.parse("bytes=-400", 10))
        assertEquals(ByteRange.Part(8, 9), ByteRange.parse("bytes=8-100", 10))
    }

    @Test
    fun handlesInvalidRanges() {
        assertEquals(ByteRange.Unsatisfiable, ByteRange.parse("bytes=10-", 10))
        assertEquals(ByteRange.Unsatisfiable, ByteRange.parse("bytes=-0", 10))
        for (header in listOf("bytes=5-2", "bytes=-", "bytes=a-b", "items=0-1", "bytes=0-1,3-4",
            "bytes=99999999999999999999-")) {
            assertEquals(header, ByteRange.Whole, ByteRange.parse(header, 10))
        }
    }

    @Test
    fun servesTheWholeItemAndParts() {
        val url = URL(server.publish(source))
        assertTrue(Regex("/[0-9a-f]{32}/track\\.flac").matches(url.path))

        val whole = request(url)
        assertTrue(whole.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue("Content-Type: audio/flac\r\n" in whole)
        assertTrue("Content-Length: 10\r\n" in whole)
        assertTrue("Accept-Ranges: bytes\r\n" in whole)
        assertEquals(content, body(whole))

        val part = request(url, range = "bytes=2-5")
        assertTrue(part.startsWith("HTTP/1.1 206 Partial Content\r\n"))
        assertTrue("Content-Range: bytes 2-5/10\r\n" in part)
        assertEquals("2345", body(part))

        val past = request(url, range = "bytes=50-")
        assertTrue(past.startsWith("HTTP/1.1 416 "))
        assertTrue("Content-Range: bytes */10\r\n" in past)
    }

    @Test
    fun castReceiverCanPreflightOnlyThePublishedPathAndReadRangeHeaders() {
        val url = URL(server.publish(source))
        val preflight = request(url, "OPTIONS")
        assertTrue(preflight.startsWith("HTTP/1.1 204 "))
        assertTrue("Access-Control-Allow-Origin: *\r\n" in preflight)
        assertTrue("Access-Control-Allow-Headers: Range\r\n" in preflight)
        assertEquals("", body(preflight))
        assertTrue(request(url, "OPTIONS", "/").startsWith("HTTP/1.1 404 "))
        val part = request(url, range = "bytes=2-4")
        assertTrue("Access-Control-Allow-Origin: *\r\n" in part)
        assertTrue("Access-Control-Expose-Headers: Accept-Ranges, Content-Length, Content-Range\r\n" in part)
        assertEquals("234", body(part))
    }

    @Test
    fun headSendsNoBodyAndWritesAreRefused() {
        val url = URL(server.publish(source))
        val head = request(url, "HEAD")
        assertTrue(head.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue("Content-Length: 10\r\n" in head)
        assertEquals("", body(head))
        assertTrue(request(url, "POST").startsWith("HTTP/1.1 405 "))
        assertTrue(request(url, "DELETE").startsWith("HTTP/1.1 405 "))
    }

    @Test
    fun rejectsEveryOtherPath() {
        val url = URL(server.publish(source))
        val token = url.path.split('/')[1]
        val wrong = listOf(
            "/", "/track.flac", "/$token", "/$token/", "/$token/My%20Song.flac",
            "/$token/track.flac/..", "/$token/../track.flac", "${url.path}?x=1",
            "/" + "0".repeat(32) + "/track.flac",
        )
        for (path in wrong) assertTrue(path, request(url, path = path).startsWith("HTTP/1.1 404 "))
    }

    @Test
    fun publishingAgainRetiresTheOldAddress() {
        val first = URL(server.publish(source))
        val second = URL(server.publish(source))
        assertTrue(request(second, path = first.path).startsWith("HTTP/1.1 404 "))
        assertTrue(request(second).startsWith("HTTP/1.1 200 "))
    }

    @Test
    fun speakerClientCanStreamFromAnOffset() {
        val url = URL(server.publish(source))
        val reply = LanHttp.stream(url, mapOf("Range" to "bytes=6-"))
        assertEquals(206, reply.status)
        assertEquals("bytes 6-9/10", reply.headers["content-range"])
        assertEquals("6789", reply.body.use { it.readBytes().toString(Charsets.UTF_8) })
    }

    @Test
    fun servesCoverAtSeparateUnguessablePathWithCorsHeaders() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        val published = server.publish(source, CastCover(jpeg, 720, 720))
        val audio = URL(published.audioUrl)
        val cover = URL(requireNotNull(published.coverUrl))
        assertTrue(Regex("/[0-9a-f]{32}/cover\\.jpg").matches(cover.path))
        assertNotEquals(audio.path.split('/')[1], cover.path.split('/')[1])

        val reply = request(cover)
        assertTrue(reply.startsWith("HTTP/1.1 200 OK\r\n"))
        assertTrue("Content-Type: image/jpeg\r\n" in reply)
        assertTrue("Content-Length: 4\r\n" in reply)
        assertTrue("Cache-Control: no-store\r\n" in reply)
        assertTrue("Access-Control-Allow-Origin: *\r\n" in reply)
        assertTrue("Cross-Origin-Resource-Policy: cross-origin\r\n" in reply)
        assertTrue("transferMode.dlna.org: Interactive\r\n" in reply)
        assertFalse("contentFeatures.dlna.org:" in reply)
        assertTrue(jpeg.contentEquals(body(reply).toByteArray(Charsets.ISO_8859_1)))

        val part = request(cover, range = "bytes=1-2")
        assertTrue(part.startsWith("HTTP/1.1 206 Partial Content\r\n"))
        assertTrue(byteArrayOf(0xD8.toByte(), 0xFF.toByte()).contentEquals(body(part).toByteArray(Charsets.ISO_8859_1)))

        val preflight = request(cover, "OPTIONS")
        assertTrue(preflight.startsWith("HTTP/1.1 204 "))
        assertTrue("Access-Control-Allow-Origin: *\r\n" in preflight)
        assertTrue("Access-Control-Allow-Headers: Range\r\n" in preflight)

        val head = request(cover, "HEAD")
        assertTrue(head.startsWith("HTTP/1.1 200 OK\r\n"))
        assertEquals("", body(head))
        assertNull(server.publish(source, CastCover(ByteArray(0), 0, 0)).coverUrl)
    }

    @Test
    fun hidesCoverFromOtherDevicesWrongPathsAndRetiresItWithTrack() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
        CastMediaServer(local, InetAddress.getByName("127.0.0.2")).use { other ->
            val cover = URL(requireNotNull(other.publish(source, CastCover(jpeg, 720, 720)).coverUrl))
            for (method in listOf("GET", "HEAD", "OPTIONS")) {
                assertTrue(request(cover, method).startsWith("HTTP/1.1 404 "))
            }
        }
        val first = server.publish(source, CastCover(jpeg, 720, 720))
        val audioToken = URL(first.audioUrl).path.split('/')[1]
        val coverUrl = URL(requireNotNull(first.coverUrl))
        val coverToken = coverUrl.path.split('/')[1]
        val wrong = listOf(
            "/$audioToken/cover.jpg", "/$coverToken/track.flac", "${coverUrl.path}?x=1",
            "/" + "0".repeat(32) + "/cover.jpg",
        )
        for (path in wrong) assertTrue(path, request(coverUrl, path = path).startsWith("HTTP/1.1 404 "))

        val second = server.publish(source, null)
        assertNull(second.coverUrl)
        assertTrue(request(coverUrl).startsWith("HTTP/1.1 404 "))
        assertTrue(request(URL(second.audioUrl)).startsWith("HTTP/1.1 200 "))
    }

    @Test
    fun retiringOneSongLeavesTheOthersAudioAndCoverReadable() {
        val cover = CastCover(byteArrayOf(1, 2), 1, 1)
        val first = server.publish(source, cover)
        CastMediaServer(local, local).use { next ->
            val second = next.publish(source, cover)
            assertEquals(content, body(request(URL(first.audioUrl))))
            assertEquals(content, body(request(URL(second.audioUrl))))
            server.close()
            assertGone(URL(first.audioUrl))
            assertGone(URL(requireNotNull(first.coverUrl)))
            assertEquals(content, body(request(URL(second.audioUrl))))
            assertEquals(2, body(request(URL(requireNotNull(second.coverUrl)))).length)
        }
    }
}
