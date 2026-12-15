package app.dazzit.player

import android.app.Activity
import android.net.Uri
import app.dazzit.player.stream.MUZO_REDIRECT_URI
import app.dazzit.player.stream.MuzoConnect
import app.dazzit.player.stream.MuzoPkce
import app.dazzit.player.stream.MuzoPkceChallenge
import app.dazzit.player.stream.MuzoSession
import app.dazzit.player.stream.MuzoTokenStore
import app.dazzit.player.stream.parseMuzoTokenResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MuzoConnectTest {

    private class InMemoryTokenStore : MuzoTokenStore {
        override val isSecureStorageAvailable: Boolean = true
        var saved: MuzoSession? = null
        var pendingState: String? = null
        var pendingVerifier: String? = null

        override fun loadSession(): MuzoSession? = saved

        override fun saveSession(session: MuzoSession): Boolean {
            saved = session
            return true
        }

        override fun clearSession() {
            saved = null
        }

        override fun savePending(state: String, verifier: String): Boolean {
            pendingState = state
            pendingVerifier = verifier
            return true
        }

        override fun takePending(receivedState: String): String? {
            val s = pendingState
            val v = pendingVerifier
            clearPending()
            return if (!s.isNullOrBlank() && s == receivedState) v else null
        }

        override fun clearPending() {
            pendingState = null
            pendingVerifier = null
        }
    }

    @Test
    fun pkceChallengeAndAuthorizeUriMatchSpec() {
        val pkce = MuzoPkce.create()
        val expectedDigest = MessageDigest.getInstance("SHA-256")
            .digest(pkce.verifier.toByteArray(Charsets.US_ASCII))
        assertEquals(MuzoPkce.base64UrlNoPadding(expectedDigest), pkce.challenge)

        val uri = MuzoPkce.buildAuthorizeUri(pkce)
        assertEquals("https", uri.scheme)
        assertEquals("data.kouzu.in", uri.host)
        assertEquals("/api/connect/authorize", uri.path)
        assertEquals(MUZO_REDIRECT_URI, uri.getQueryParameter("redirect_uri"))
        assertEquals(pkce.state, uri.getQueryParameter("state"))
        assertEquals(pkce.challenge, uri.getQueryParameter("code_challenge"))
        assertEquals("S256", uri.getQueryParameter("code_challenge_method"))
        assertEquals("Dazz It!", uri.getQueryParameter("app"))
    }

    @Test
    fun stateMismatchIsRejectedAndClearsPendingState() {
        val store = InMemoryTokenStore()
        var exchanged = false
        val connect = MuzoConnect(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            store = store,
            pkceFactory = { MuzoPkceChallenge("expected-state", "verifier-123", "challenge-123") },
            tokenExchanger = { _, _ ->
                exchanged = true
                MuzoSession("key", "user", false)
            },
            customTabLauncher = { _, _ -> },
        )
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        connect.startConnect(activity)

        connect.handle(Uri.parse("$MUZO_REDIRECT_URI?code=abc&state=wrong-state"))
        assertFalse(exchanged)
        assertNull(connect.session)
        assertNotNull(connect.error)
        assertNull(store.pendingState)

        // Replaying with the real state fails because pending state was cleared on mismatch
        connect.handle(Uri.parse("$MUZO_REDIRECT_URI?code=abc&state=expected-state"))
        assertFalse(exchanged)
    }

    @Test
    fun validRedirectExchangesCodeAndPersistsSession() {
        val store = InMemoryTokenStore()
        var launchedUri: Uri? = null
        var receivedCode: String? = null
        var receivedVerifier: String? = null
        val pkce = MuzoPkceChallenge("state-42", "verifier-secret", "challenge-secret")
        val connect = MuzoConnect(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            store = store,
            pkceFactory = { pkce },
            tokenExchanger = { code, verifier ->
                receivedCode = code
                receivedVerifier = verifier
                MuzoSession(apiKey = "muzo_live_key", user = "muque_listener", isNewUser = true)
            },
            customTabLauncher = { _, uri -> launchedUri = uri },
        )
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        connect.startConnect(activity)

        assertEquals("state-42", launchedUri?.getQueryParameter("state"))
        connect.handle(Uri.parse("$MUZO_REDIRECT_URI?code=auth_code_99&state=state-42"))

        assertEquals("auth_code_99", receivedCode)
        assertEquals("verifier-secret", receivedVerifier)
        assertEquals("muque_listener", connect.session?.user)
        assertEquals(true, connect.session?.isNewUser)
        assertNull(connect.error)

        // Fresh MuzoConnect reads the persisted session from the store
        val reloaded = MuzoConnect(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            store = store,
        )
        assertEquals("muzo_live_key", reloaded.session?.apiKey)
        assertEquals("muque_listener", reloaded.session?.user)
    }

    @Test
    fun disconnectClearsSessionAndIgnoresInFlightResult() {
        val store = InMemoryTokenStore()
        val gate = CompletableDeferred<MuzoSession>()
        val connect = MuzoConnect(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            store = store,
            pkceFactory = { MuzoPkceChallenge("s1", "v1", "c1") },
            tokenExchanger = { _, _ -> gate.await() },
            customTabLauncher = { _, _ -> },
        )
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        connect.startConnect(activity)
        connect.handle(Uri.parse("$MUZO_REDIRECT_URI?code=c1&state=s1"))
        assertTrue(connect.busy)

        connect.disconnect()
        assertFalse(connect.busy)
        assertNull(connect.session)
        assertNull(store.saved)

        gate.complete(MuzoSession("stale-key", "stale-user", false))
        assertNull(connect.session)
        assertNull(store.saved)
    }

    @Test
    fun parseMuzoTokenResponseHandlesStringAndObjectUser() {
        val strSession = parseMuzoTokenResponse(
            """{"apiKey":"k1","user":"alice","isNewUser":true}""",
        )
        assertEquals("k1", strSession.apiKey)
        assertEquals("alice", strSession.user)
        assertTrue(strSession.isNewUser)

        val objSession = parseMuzoTokenResponse(
            """{"apiKey":"k2","user":{"username":"bob","id":"42"},"isNewUser":false}""",
        )
        assertEquals("k2", objSession.apiKey)
        assertEquals("bob", objSession.user)
        assertFalse(objSession.isNewUser)

        val missingKey = runCatching {
            parseMuzoTokenResponse("""{"user":"alice","isNewUser":false}""")
        }
        assertTrue(missingKey.exceptionOrNull() is IOException)
    }
}
