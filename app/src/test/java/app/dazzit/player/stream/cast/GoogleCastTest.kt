package app.dazzit.player.stream.cast

import com.google.android.gms.cast.MediaStatus
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GoogleCastTest {
    @Test
    fun onlyLocalFilesAndRelayedServerAudioReachTheReceiver() {
        fun route(base: CastRoute, id: String = "local", video: String? = null, localOnly: Boolean = false) =
            CastSources.googleRoute(base, id, video, localOnly)
        assertEquals(CastRoute.CONTENT, route(CastRoute.CONTENT))
        assertEquals(CastRoute.FILE, route(CastRoute.FILE))
        assertEquals(CastRoute.PROXY, route(CastRoute.HANDOVER, "upnp:42"))
        for (id in listOf("subsonic:s:42", "jellyfin:s:42", "nas:42")) {
            val base = CastSources.route(id, "https", "music.example.org", null, 0, 0, false)
            assertEquals(CastRoute.PROXY, route(base, id))
            assertEquals(CastRoute.NONE, route(base, id, localOnly = true))
        }
        assertEquals(CastRoute.NONE, route(CastRoute.CONTENT, video = "downloaded"))
        assertEquals(CastRoute.NONE, route(CastRoute.FILE, "yt:42"))
        assertEquals(CastRoute.NONE, route(CastRoute.FILE, localOnly = true))
        assertEquals(CastRoute.NONE, route(CastRoute.NONE))
    }

    @Test
    fun upstreamProbeAndSeekDoNotFollowRedirects() {
        for (offset in listOf(0L, 4096L)) {
            val connection = URL("https://music.example.org/stream?api_key=private")
                .openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = true
            CastSources.configureUpstream(connection, offset)
            assertFalse(connection.instanceFollowRedirects)
            assertEquals("bytes=$offset-", connection.getRequestProperty("Range"))
            assertEquals("identity", connection.getRequestProperty("Accept-Encoding"))
        }
    }

    @Test
    fun upstreamFailuresCarryNoSignInDetailsAndCancellationIsPreserved() {
        val failure = assertThrows(IOException::class.java) {
            prepareCastItem { throw IOException("https://music.example.org/?api_key=private") }
        }
        assertEquals(CastSources.NOT_CASTABLE, failure.message)
        assertNull(failure.cause)
        assertThrows(CancellationException::class.java) {
            prepareCastItem { throw CancellationException() }
        }
    }

    @Test
    fun onlyNaturalCompletionOfOurItemAdvancesTheQueue() {
        fun idle(reason: Int, reported: String? = "ours") =
            googlePlayback("ours", reported, MediaStatus.PLAYER_STATE_IDLE, reason)
        assertEquals(GooglePlayback.FINISHED, idle(MediaStatus.IDLE_REASON_FINISHED))
        assertEquals(GooglePlayback.STOPPED, idle(MediaStatus.IDLE_REASON_CANCELED))
        assertEquals(GooglePlayback.STOPPED, idle(MediaStatus.IDLE_REASON_INTERRUPTED))
        assertEquals(GooglePlayback.FAILED, idle(MediaStatus.IDLE_REASON_ERROR))
        assertEquals(GooglePlayback.REPLACED, idle(MediaStatus.IDLE_REASON_FINISHED, "theirs"))
        assertEquals(GooglePlayback.PAUSED,
            googlePlayback("ours", "ours", MediaStatus.PLAYER_STATE_PAUSED, MediaStatus.IDLE_REASON_NONE))
        assertEquals(GooglePlayback.PLAYING,
            googlePlayback("ours", "ours", MediaStatus.PLAYER_STATE_PLAYING, MediaStatus.IDLE_REASON_NONE))
    }
}
