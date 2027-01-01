package app.dazzit.player.stream.cast

import app.dazzit.player.core.LocalCodec
import app.dazzit.player.stream.Stream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class YouTubeCastSourceTest {
    private fun stream(expiry: Long) = Stream(
        "https://example.invalid/audio?expire=$expiry", LocalCodec.AAC, 128, 44100, 140, 10,
    )

    private class Reply(val code: Int) : HttpURLConnection(URL("https://example.invalid")) {
        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() = Unit
        override fun getResponseCode() = code
        override fun getContentType() = "audio/mp4"
        override fun getHeaderField(name: String?) = if (name == "Content-Range") "bytes 3-5/10" else null
        override fun getInputStream(): ByteArrayInputStream {
            assertEquals("bytes=3-5", getRequestProperty("Range"))
            assertEquals("identity", getRequestProperty("Accept-Encoding"))
            return ByteArrayInputStream("345".toByteArray())
        }
    }

    @Test
    fun expiryAndMediaDenialShareTwoRenewalsEvenAcrossSuccessfulSeeks() {
        var renewals = 0
        var status = 206
        val source = YouTubeCastSource(stream(1), { Reply(status) }) {
            renewals++
            status = 206
            stream(4_000_000_000)
        }
        fun seek() = source.open(3, 3).use { String(it.readBytes()) }
        assertEquals("345", seek())
        assertEquals(1, renewals)
        status = 403
        assertEquals("345", seek())
        status = 403
        assertThrows(IOException::class.java) { seek() }
        assertEquals(2, renewals)
    }

    @Test
    fun refuseChangedFilesIgnoredRangesAndAccountDenials() {
        val live = stream(4_000_000_000)
        for (changed in listOf(live.copy(itag = 141), live.copy(length = 11))) {
            val source = YouTubeCastSource(stream(1), { error("Changed file") }) { changed }
            assertThrows(IOException::class.java) { source.open(3, 3).read() }
        }
        for (status in listOf(200, 401, 429)) {
            val source = YouTubeCastSource(live, { Reply(status) }) { throw AssertionError("No renewal") }
            assertThrows(IOException::class.java) { source.open(3, 3).read() }
        }
    }
}
