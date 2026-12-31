package app.dazzit.player

import app.dazzit.player.stream.StreamFailureAction
import app.dazzit.player.stream.playerPlayabilityError
import app.dazzit.player.stream.streamFailureAction
import app.dazzit.player.stream.streamFailureDropsTrack
import app.dazzit.player.stream.streamFailureMessage
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StreamFailureHotfixTest {

    @Test fun signInRefusalsClassifyAsSignIn() {
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("YouTube player: LOGIN_REQUIRED: Please sign in")),
        )
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("Stream unplayable (LOGIN_REQUIRED): Sign in to confirm you're not a bot")),
        )
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("wrapped", IOException("InnerTube session expired (HTTP 401)"))),
        )
    }

    @Test fun unavailableAndNoStreamClassify() {
        // Generic UNPLAYABLE/"Video unavailable" is also a needs-sign-in/blocked
        // refusal (observed for known-playable videos), so it must not drop.
        assertEquals(
            StreamFailureAction.NO_PLAYABLE_STREAM,
            streamFailureAction(IOException("YouTube player: UNPLAYABLE: Video unavailable")),
        )
        assertEquals(
            StreamFailureAction.TRACK_UNAVAILABLE,
            streamFailureAction(IOException("YouTube player: UNPLAYABLE: This video is private")),
        )
        assertEquals(
            StreamFailureAction.NO_PLAYABLE_STREAM,
            streamFailureAction(IOException("No playable stream (cipher-protected formats only)")),
        )
        assertEquals(
            StreamFailureAction.NO_PLAYABLE_STREAM,
            streamFailureAction(IOException("No playable stream")),
        )
        assertEquals(StreamFailureAction.UNKNOWN, streamFailureAction(IOException("boom")))
    }

    @Test fun ageRefusalsAreRecoverableSignInCase() {
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("Content is age-restricted")),
        )
        assertEquals(
            StreamFailureAction.SIGN_IN_REQUIRED,
            streamFailureAction(IOException("YouTube player: LOGIN_REQUIRED: Sign in to confirm your age")),
        )
    }

    @Test fun onlyConfirmedUnavailableDropsTheTrack() {
        assertTrue(streamFailureDropsTrack(StreamFailureAction.TRACK_UNAVAILABLE))
        assertFalse(streamFailureDropsTrack(StreamFailureAction.SIGN_IN_REQUIRED))
        assertFalse(streamFailureDropsTrack(StreamFailureAction.NO_PLAYABLE_STREAM))
        assertFalse(streamFailureDropsTrack(StreamFailureAction.UNKNOWN))
        // And the classifier agrees for representative failures.
        assertFalse(streamFailureDropsTrack(streamFailureAction(IOException("UNPLAYABLE: Video unavailable"))))
        assertTrue(streamFailureDropsTrack(streamFailureAction(IOException("UNPLAYABLE: This video is private"))))
        assertFalse(streamFailureDropsTrack(streamFailureAction(IOException("No playable stream"))))
        assertFalse(streamFailureDropsTrack(streamFailureAction(IOException("boom"))))
    }

    @Test fun signInMessageIsActionableAndNeverBlamesAddons() {
        val msg = streamFailureMessage(StreamFailureAction.SIGN_IN_REQUIRED)
        assertTrue(msg.contains("Sign in"))
        assertFalse(msg.lowercase().contains("addon"))
        assertFalse(streamFailureMessage(StreamFailureAction.UNKNOWN).lowercase().contains("addon"))
    }

    @Test fun playabilityErrorSurfacesStatusAndReason() {
        val refused = playerPlayabilityError(
            JSONObject("""{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Please sign in"}}""")
        )
        assertNotNull(refused)
        assertTrue(refused!!.message!!.contains("LOGIN_REQUIRED"))
        assertTrue(refused.message!!.contains("Please sign in"))
        assertEquals(StreamFailureAction.SIGN_IN_REQUIRED, streamFailureAction(refused))

        val unplayable = playerPlayabilityError(
            JSONObject("""{"playabilityStatus":{"status":"UNPLAYABLE","reason":"Video unavailable"}}""")
        )
        assertEquals(StreamFailureAction.NO_PLAYABLE_STREAM, streamFailureAction(unplayable!!))
    }

    @Test fun resolvePreservesSignInFailureOverGenericFallback() {
        val failure = runCatching {
            app.dazzit.player.stream.StreamSettings(fallback = true).resolve<String> { resolver ->
                when (resolver) {
                    app.dazzit.player.stream.Resolver.InnerTube ->
                        throw IOException("InnerTube session expired (HTTP 401)")
                    else -> throw IOException("YouTube player: UNPLAYABLE: Video unavailable")
                }
            }
        }.exceptionOrNull()
        assertNotNull(failure)
        assertEquals(StreamFailureAction.SIGN_IN_REQUIRED, streamFailureAction(failure!!))
    }

    @Test fun playabilityErrorPassesOkResponses() {
        assertNull(playerPlayabilityError(JSONObject("""{"playabilityStatus":{"status":"OK"}}""")))
        assertNull(playerPlayabilityError(JSONObject("""{}""")))
    }
}
