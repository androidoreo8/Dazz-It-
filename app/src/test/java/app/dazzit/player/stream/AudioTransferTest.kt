package app.dazzit.player.stream

import app.dazzit.player.core.LocalCodec
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioTransferTest {
    @get:Rule val temp = TemporaryFolder()
    private val part = 1_048_576
    private val first = Stream("https://example.invalid/audio", LocalCodec.AAC, 128, 44100, 140, part + 1L)

    private class Reply(val status: Int, val body: ByteArray, val range: String? = null) :
        HttpURLConnection(URL("https://example.invalid/")) {
        override fun getResponseCode() = status
        override fun getHeaderField(name: String?) = if (name == "Content-Range") range else null
        override fun getContentLengthLong() = body.size.toLong()
        override fun getInputStream() = body.inputStream()
        override fun connect() = Unit
        override fun usingProxy() = false
        override fun disconnect() = Unit
    }

    @Test fun renewResumesOnlyForTheSameKnownFormatAndLength() {
        for (next in listOf(first.copy(), first.copy(itag = 141), first.copy(length = 1))) {
            val file = temp.newFile()
            var calls = 0
            val same = first == next
            val open: StreamConnection = {
                when (++calls) {
                    1 -> Reply(206, ByteArray(part) { 1 }, "bytes 0-${part - 1}/${first.length}")
                    2 -> Reply(403, byteArrayOf())
                    3 -> if (same) Reply(206, byteArrayOf(2), "bytes $part-$part/${first.length}")
                         else Reply(200, ByteArray(next.length.toInt()) { 2 })
                    else -> error("Unexpected request")
                }
            }
            assertSame(next, transferAudio("aaaaaaaaaaa", first, file, first.length, open, { next }) {})
            assertEquals(next.length, file.length())
            assertEquals(if (same) 1 else 2, file.inputStream().use { it.read() })
            assertEquals(2, file.readBytes().last().toInt())
        }
    }

    @Test fun refusesPartialRangesAndLimitsRenewalsAcrossTheWholeFile() {
        val file = temp.newFile()
        var renewals = 0
        assertThrows(YouTubeAccessDenied::class.java) {
            transferAudio("aaaaaaaaaaa", first, file, first.length, { Reply(403, byteArrayOf()) },
                { renewals++; first.copy() }) {}
        }
        assertEquals(2, renewals)
        assertThrows(IOException::class.java) {
            transferAudio("aaaaaaaaaaa", first, file, first.length,
                { Reply(206, byteArrayOf(1), "bytes 0-0/${first.length}") }, { error("unexpected renewal") }) {}
        }
    }

    @Test fun cancellationDuringFileRenewalIsNotReportedAsARefusal() {
        val file = temp.newFile()
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            transferAudio("aaaaaaaaaaa", first, file, first.length, { Reply(403, byteArrayOf()) },
                { throw kotlinx.coroutines.CancellationException("Cancelled") }) {}
        }
    }

    @Test fun rejectsHtmlAndTruncatedAudio() {
        val file = temp.newFile()
        assertThrows(IOException::class.java) {
            copyAudio("<html>".byteInputStream(), file, 0, 6, "text/html; charset=utf-8") {}
        }
        assertThrows(IOException::class.java) {
            copyAudio(byteArrayOf(1, 2).inputStream(), file, 0, 3, "audio/mp4") {}
        }
    }
}
