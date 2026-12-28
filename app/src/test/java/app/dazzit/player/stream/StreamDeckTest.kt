package app.dazzit.player.stream

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.ui.LibraryTrack
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class StreamDeckTest {
    private val track = LibraryTrack("b", "Title", "Artist", "Album", LocalCodec.AAC,
        AudioFormat(48000, 16, 2), 180000, 128, videoId = "test")

    private fun reader(): ReadAhead {
        val file = File.createTempFile("streamdeck", ".tmp").apply { deleteOnExit() }
        return ReadAhead(file, 3L, BufferWindow(CacheMode.AHEAD, 128, 5), byteArrayOf(1,2,3),
            { _, _ -> error("No network expected") }, {}).apply { introCueMs = 120L }
    }

    @Test fun cancellationAfterHandoffLeavesAudioReadable() {
        reader().use { audio ->
            val deck = StreamDeck("a", track, audio)
            assertEquals(120L, deck.intro)
            assertSame(audio, deck.claim())
            assertNull(deck.claim())
            deck.close()
            assertEquals(3, audio.read(0, ByteArray(3), 0, 3))
        }
    }

    @Test fun cancellationBeforeHandoffDiscardsTheReader() {
        val deck = StreamDeck("a", track, reader())
        deck.close()
        assertNull(deck.claim())
    }

    @Test fun completeCacheEntryRequiresNoReader() {
        val deck = StreamDeck("a", track, null)
        assertFalse(deck.progressive)
        assertNull(deck.claim())
    }

    @Test fun localSelectionRevokesClaimedNetworkAudioAndInvalidatesPostedHandoffs() {
        val claims = MixStreamClaims()
        val deck = StreamDeck("a", track, reader())
        val audio = requireNotNull(claims.claim(deck) { true })
        val postedToken = deck.token
        deck.close()
        assertSame(audio, claims.reader(postedToken))
        claims.revoke()
        assertEquals(-1, audio.read(0, ByteArray(3), 0, 3))
        assertNull(claims.reader(postedToken))

        val retry = StreamDeck("a", track, reader())
        assertNull(claims.claim(retry) { false })
        assertNotNull(claims.claim(retry) { true })
        assertNull(claims.reader(postedToken))
        claims.release(postedToken)
        assertNotNull(claims.reader(retry.token))
        claims.revoke()
    }
}
