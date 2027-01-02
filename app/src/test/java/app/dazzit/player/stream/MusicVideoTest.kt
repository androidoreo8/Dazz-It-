package app.dazzit.player.stream

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MusicVideoTest {
    private val song = LibraryTrack("a", "Home", "Artist", "", LocalCodec.FLAC,
        AudioFormat(48000, 16, 2), 180_000L, 500)
    private val video = song.copy(videoId = "abcdefghijk", title = "Artist - Home (Official Video)",
        musicVideoType = "MUSIC_VIDEO_TYPE_OMV")

    @Test fun preferSameCutThenOfficialThenLonger() {
        val long = video.copy(durationMs = 184_000)
        val close = video.copy(durationMs = 183_000)
        val plain = song.copy(videoId = "12345678901")
        assertEquals(close, chooseMusicVideo(song, listOf(long, plain, close)))
        assertEquals(long, chooseMusicVideo(song, listOf(long, plain)))
        assertNull(chooseMusicVideo(song, listOf(plain, video.copy(musicVideoType = "MUSIC_VIDEO_TYPE_UGC"))))
        val official = video.copy(musicVideoType = "")
        assertEquals(official, chooseMusicVideo(song, listOf(long, official)))
        assertEquals(long, chooseMusicVideo(song, listOf(long)))
        assertEquals(video, chooseMusicVideo(song.copy(title = "Home (Official Audio)"), listOf(video)))
        assertNull(chooseMusicVideo(song, listOf(video.copy(durationMs = 176_999),
            video.copy(artist = "Artist tribute"), video.copy(title = "Home (Live)"),
            video.copy(title = "Home (Official Cover)"), video.copy(title = "Home reaction"),
            video.copy(title = "Going Home (Lyrics)"), video.copy(musicVideoType = "MUSIC_VIDEO_TYPE_ATV"))))
    }

    @Test fun conflictingFeaturedArtistsAreDifferentRecordings() {
        val duet = song.copy(title = "Home (feat. Guest)")
        for (credit in listOf("(ft. Other)", "[with Other]", "featuring Other", "(feat.Other)", "(feat. Guest & Other)")) {
            assertNull(chooseMusicVideo(duet, listOf(video.copy(title = "Home $credit (Official Video)"))))
        }
        val same = video.copy(title = "Artist - Home [FT. guest] (Official Video)")
        assertEquals(same, chooseMusicVideo(duet, listOf(same)))
        val prefix = video.copy(title = "Artist feat. Guest - Home (Official Video)")
        assertEquals(prefix, chooseMusicVideo(duet, listOf(prefix)))
        assertEquals(same, chooseMusicVideo(song, listOf(same)))
        assertEquals(video, chooseMusicVideo(duet, listOf(video)))
    }

    private fun answer(expire: Long = 4_000_000_000L) =
        """{"playabilityStatus":{"status":"OK"},"streamingData":{"adaptiveFormats":[
        {"itag":134,"mimeType":"video/mp4; codecs=avc1","url":"https://media.googlevideo.com/file?expire=$expire"},
        {"itag":135,"mimeType":"video/mp4; codecs=avc1","url":"https://media.googlevideo.com.example.com/file"},
        {"itag":133,"mimeType":"audio/mp4","url":"https://media.googlevideo.com/file"}]}}"""

    @Test fun boundedSizeAndVideoOnly() {
        assertEquals(240, pictureHeight(960, false, true))
        assertEquals(240, pictureHeight(280, false, false))
        assertEquals(360, pictureHeight(480, false, false))
        assertEquals(360, pictureHeight(960, true, false))
        assertEquals(480, pictureHeight(960, false, false))
        val formats = checkNotNull(pictureFormats("abcdefghijk", answer()))
        assertEquals(134, formats.choices.single().itag)
        assertFalse(formats.choices.single().toString().contains("googlevideo"))
    }

    @Test fun artTracksAndAudioTitlesAreNotPictures() {
        for (field in listOf("musicVideoType" to "MUSIC_VIDEO_TYPE_ATV", "author" to "Artist - Topic",
                "title" to "Home (Official Audio)", "title" to "Home [Audio]")) {
            val raw = org.json.JSONObject(answer()).put("videoDetails",
                org.json.JSONObject().put(field.first, field.second)).toString()
            assertTrue(checkNotNull(pictureFormats("abcdefghijk", raw)).choices.isEmpty())
        }
        assertNull(pictureFormats("abcdefghijk", answer().replace("OK", "AGE_RESTRICTED")))
        assertNull(pictureFormats("abcdefghijk", answer().replace("playabilityStatus", "missing")))
    }

    @Test fun sameVideoUsesGuestRangesAndAtMostOneRenewalAcrossReopens() = runBlocking {
        for (expiry in listOf(false, true)) {
            var reads = 0
            var allowed = true
            val answers = mutableListOf<Boolean>()
            val open: StreamConnection = { address ->
                object : HttpURLConnection(URL(address)) {
                    override fun getResponseCode(): Int {
                        assertEquals("identity", getRequestProperty("Accept-Encoding"))
                        assertEquals("bytes=0-3", getRequestProperty("Range"))
                        assertNull(getRequestProperty("Cookie"))
                        assertNull(getRequestProperty("Authorization"))
                        reads++
                        return 403
                    }
                    override fun connect() = Unit
                    override fun usingProxy() = false
                    override fun disconnect() = Unit
                }
            }
            val session = MusicVideoSession(video, { allowed }, open) { id, fresh, _ ->
                assertEquals(video.videoId, id)
                answers.add(fresh)
                if (expiry && !fresh) answer(1L) else answer()
            }
            assertSame(session, session.resolve(video) { allowed })
            assertSame(session, session.resolve(video) { allowed })
            assertThrows(IOException::class.java) { session.read(134, 0, 4) { true } }
            assertEquals(listOf(false, true), answers)
            assertEquals(if (expiry) 1 else 2, reads)
            allowed = false
            assertThrows(IOException::class.java) { session.read(134, 0, 4) { true } }
            assertEquals(if (expiry) 1 else 2, reads)
        }
    }

    @Test fun onlyTheSameSourceCanReuseAnAnswerAfterNetworkRecovery() = runBlocking {
        var permitted = false
        var answers = 0
        val session = MusicVideoSession(video, { permitted }) { _, _, _ ->
            answers++
            answer()
        }
        repeat(3) {
            permitted = false
            assertNull(session.resolve(video) { permitted })
            permitted = true
            assertSame(session, session.resolve(video.copy(durationMs = 181_000)) { permitted })
        }
        for (other in listOf(video.copy(id = "b"), video.copy(videoId = "12345678901"), song)) {
            assertFalse(session.matches(other))
            assertNull(session.resolve(other) { true })
        }
        assertEquals(1, answers)
    }

    @Test fun refusalDoesNotChangeClientsOrTrySearch() = runBlocking {
        var answers = 0
        val session = MusicVideoSession(video, { true }, { error("Unexpected request") }) { _, _, _ ->
            answers++
            answer().replace("OK", "LOGIN_REQUIRED")
        }
        repeat(3) { assertNull(session.resolve(video) { true }) }
        assertEquals(1, answers)
    }

    @Test fun correctRangeAfterRenewalIsUsableButWrongOffsetsAndShortBodiesAreTerminal() = runBlocking {
        for (kind in listOf("good", "offset", "short", "mime", "whole")) {
            var reads = 0
            var disconnects = 0
            val open: StreamConnection = { address ->
                object : HttpURLConnection(URL(address)) {
                    override fun getResponseCode(): Int {
                        assertEquals("bytes=8-11", getRequestProperty("Range"))
                        assertFalse(instanceFollowRedirects)
                        assertFalse(useCaches)
                        reads++
                        return if (reads == 1) 403 else if (kind == "whole") 200 else 206
                    }
                    override fun getHeaderField(name: String?) =
                        if (kind == "offset") "bytes 0-3/16" else "bytes 8-11/16"
                    override fun getContentType() = if (kind == "mime") "text/html" else "video/mp4"
                    override fun getInputStream() = ByteArray(if (kind == "short") 2 else 4).inputStream()
                    override fun connect() = Unit
                    override fun usingProxy() = false
                    override fun disconnect() { disconnects++ }
                }
            }
            val session = MusicVideoSession(video, { true }, open) { _, _, _ -> answer() }
            assertSame(session, session.resolve(video) { true })
            if (kind == "good") {
                assertEquals(16L, session.read(134, 8, 4) { true }.first)
            } else {
                val error = assertThrows(IOException::class.java) { session.read(134, 8, 4) { true } }
                assertEquals("Video unavailable", error.message)
                assertNull(error.cause)
                assertNull(session.resolve(video) { true })
            }
            assertEquals(2, reads)
            assertEquals(reads, disconnects)
        }
    }

    @Test fun sampleCanCrossARangeAndEndAtEof() {
        val end = 256 * 1024 + 4L
        val window = PictureWindow { start, count ->
            end to ByteArray(minOf(count.toLong(), end - start).toInt()) { (start + it).toByte() }
        }
        val buffer = ByteArray(12)
        assertEquals(1, window.read(0, buffer, 0, 1))
        assertEquals(8, window.read(end - 8, buffer, 1, 10))
        assertArrayEquals(byteArrayOf(0, -4, -3, -2, -1, 0, 1, 2, 3, 0, 0, 0), buffer)
        assertEquals(-1, window.read(end, buffer, 0, 1))
        assertThrows(IOException::class.java) { window.read(0, buffer, 1, buffer.size) }
        val short = PictureWindow { _, _ -> 10L to ByteArray(9) }
        assertThrows(IOException::class.java) { short.read(0, buffer, 0, 1) }
    }

    @Test fun oneRangeIsReusedAndSeekingDoesNotReadTheWholeVideo() {
        var requests = 0
        val window = PictureWindow { start, count ->
            requests++
            assertEquals(256 * 1024, count)
            1_000_000L to ByteArray(count) { (it + start).toByte() }
        }
        val bytes = ByteArray(16)
        assertEquals(0, window.read(0, bytes, 0, 0))
        assertEquals(12, window.read(0, bytes, 4, 12))
        assertEquals(1, window.read(20, bytes, 0, 1))
        assertEquals(20, bytes[0].toInt())
        assertEquals(1, requests)
        assertEquals(16, window.read(500_000, bytes, 0, 16))
        assertEquals(-1, window.read(1_000_000, bytes, 0, 16))
        assertEquals(2, requests)
    }
}
