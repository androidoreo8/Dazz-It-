package app.dazzit.player.stream

import app.dazzit.player.ui.screens.extractYoutubeCookiesFromManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The signed-in session itself: which account, which cookies, and what the user is told. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class YoutubeSessionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    @After fun stop() = scope.cancel()

    private class Store : InnerTubeSessionStore {
        override val isSecureStorageAvailable = true
        var saved: InnerTubeSession? = null
        var savedCookies: String? = null
        var writes = 0
        override fun loadSession(): InnerTubeSession? = saved
        override fun saveSession(session: InnerTubeSession): Boolean {
            saved = session
            savedCookies = session.requestCookieHeader
            writes++
            return true
        }
        override fun clearSession() {
            saved = null
            savedCookies = null
        }
    }

    private fun login(
        store: Store,
        profile: InnerTubeAccountProfile? = null,
        gate: CompletableDeferred<Unit> = CompletableDeferred(),
        // No profile: the lookup fails, so nothing else replaces or saves the session mid-test.
    ) = MusicLogin(scope, store, { profile ?: throw IOException("offline") }, { gate.await() })

    private class Reply(
        private val code: Int,
        private val setCookies: List<String> = emptyList(),
    ) : (String) -> HttpURLConnection {
        var followed: Boolean? = null
        override fun invoke(address: String) = object : HttpURLConnection(URL(address)) {
            override fun getResponseCode(): Int {
                followed = instanceFollowRedirects
                return code
            }
            override fun getHeaderFields(): Map<String, List<String>> = mapOf("Set-Cookie" to setCookies)
            override fun getOutputStream() = ByteArrayOutputStream()
            override fun getInputStream() = "{}".byteInputStream()
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun disconnect() = Unit
        }
    }

    private val cookies = "SAPISID=fake-sapisid; SID=fake-sid; __Secure-1PSIDTS=old"

    private fun refresh(session: InnerTubeSession, vararg setCookies: String, code: Int = 200) {
        runCatching { request("browse", JSONObject(), session, Reply(code, setCookies.toList())) }
    }

    private fun cookie(header: String?, name: String) =
        InnerTubeCookieParser.parseCookieMap(header.orEmpty())[name]

    @Test fun likeSyncStartsOffAndEachOptInBelongsToOneLogin() {
        val store = Store()
        val login = login(store)
        assertTrue(login.completeCookieSignIn(cookies))
        assertNull(login.session?.likeSyncId)
        val owners = mutableListOf<String?>()
        login.onLikeSyncChanged = { owners += login.session?.likeSyncId }
        login.setLikeSync(true)
        val first = requireNotNull(store.saved?.likeSyncId)
        login.setLikeSync(false)
        assertNull(store.saved?.likeSyncId)
        login.setLikeSync(true)
        val second = requireNotNull(store.saved?.likeSyncId)
        assertNotEquals(first, second)
        login.signOut(clearWebViewCookies = false)
        assertEquals(listOf(first, null, second, null), owners)
        assertNull(store.saved)
        assertTrue(login.completeCookieSignIn(cookies))
        assertNull(login.session?.likeSyncId)
    }

    @Test fun likesUseOneSignedInRequestAndNeverTryGuest() {
        val session = InnerTubeSession(cookies, "fake-sapisid")
        val enabled = session.copy(likeSyncId = "test")
        val id = "abc-123_DEF"
        val paths = mutableListOf<String>()
        val bodies = mutableListOf<ByteArrayOutputStream>()
        val open: StreamConnection = { address ->
            paths += URL(address).path
            object : HttpURLConnection(URL(address)) {
                override fun getResponseCode(): Int {
                    assertFalse(instanceFollowRedirects)
                    assertNotNull(getRequestProperty("Authorization"))
                    return 200
                }
                override fun getOutputStream() = ByteArrayOutputStream().also { bodies += it }
                override fun getInputStream() = "{}".byteInputStream()
                override fun connect() = Unit
                override fun usingProxy() = false
                override fun disconnect() = Unit
            }
        }
        sendYoutubeLike(session, id, true, open)
        sendYoutubeLike(enabled, "bad", true, open)
        assertTrue(paths.isEmpty())
        for (liked in listOf(true, false)) {
            assertEquals(LikeResult.DONE, sendYoutubeLike(enabled, id, liked, open))
            assertEquals(id, JSONObject(bodies.last().toString()).getJSONObject("target").getString("videoId"))
        }
        assertEquals(listOf("/youtubei/v1/like/like", "/youtubei/v1/like/removelike"), paths)
        for ((code, result) in listOf(401 to LikeResult.AUTH, 403 to LikeResult.AUTH, 503 to LikeResult.RETRY)) {
            var calls = 0
            assertEquals(result, sendYoutubeLike(enabled, id, true) { calls++; Reply(code)(it) })
            assertEquals(1, calls)
        }
    }

    @Test fun theSelectedAccountNumberIsSent() {
        val login = login(Store())
        assertTrue(login.completeCookieSignIn(cookies, "fake-gaia||", authUserHint = "2"))
        assertEquals("2", InnerTubeAuthInterceptor.buildHeaders(login.session)["X-Goog-AuthUser"])
        for (bad in listOf(null, "", "x", "-1", "1000")) assertEquals(0, InnerTubeCookieParser.parseSessionIndex(bad))
    }

    @Test fun onlyTheApiHostsCookiesAreRead() {
        val asked = mutableListOf<String>()
        extractYoutubeCookiesFromManager { asked += it; cookies }
        assertEquals(listOf("https://music.youtube.com"), asked)
        val old = "$cookies; LSID=fake; __Host-GAPS=fake; NID=fake; ACCOUNT_CHOOSER=fake"
        assertEquals(cookies, InnerTubeCookieParser.youtubeCookiesOnly(old))
    }

    @Test fun signedInRequestsDoNotFollowRedirects() {
        val reply = Reply(302)
        val session = InnerTubeSession(cookies, "fake-sapisid")
        assertThrows(IOException::class.java) { request("browse", JSONObject(), session, reply) }
        assertEquals(false, reply.followed)
    }

    @Test fun rotatedCookiesAreSavedOnceWithoutChangingThePlaybackSession() {
        val store = Store()
        val gate = CompletableDeferred<Unit>()
        val login = login(store, gate = gate)
        login.completeCookieSignIn(cookies, "fake-gaia||")
        val session = requireNotNull(login.session)
        val attempt = login.playbackGeneration
        val writes = store.writes
        refresh(session, "__Secure-1PSIDTS=new; Domain=.youtube.com; Secure", "SIDCC=first; Path=/")
        refresh(session, "SIDCC=second; Domain=.youtube.com")
        assertEquals(writes, store.writes)
        gate.complete(Unit)
        assertEquals(writes + 1, store.writes)
        assertEquals("new", cookie(store.savedCookies, "__Secure-1PSIDTS"))
        assertEquals("second", cookie(store.savedCookies, "SIDCC"))
        assertSame(session, login.session)
        assertSame(attempt, login.playbackGeneration)
    }

    @Test fun repliesCannotChangeTheAccountDeleteCookiesOrUseAnotherDomain() {
        val session = InnerTubeSession(cookies, "fake-sapisid")
        refresh(session, "SAPISID=other", "SID=other", "LOGIN_INFO=other",
            "SIDCC=x; Domain=.google.com", "__Secure-1PSIDTS=; Max-Age=0", "__Secure-1PSIDTS=gone; Max-Age=0")
        assertEquals(cookies, session.requestCookieHeader)
        refresh(session, "SIDCC=refused", code = 403)
        assertEquals(cookies, session.requestCookieHeader)
    }

    @Test fun signOutDropsAPendingSaveAndIgnoresLateReplies() {
        val store = Store()
        val gate = CompletableDeferred<Unit>()
        val login = login(store, gate = gate)
        login.completeCookieSignIn(cookies)
        val old = requireNotNull(login.session)
        refresh(old, "SIDCC=pending")
        login.signOut(clearWebViewCookies = false)
        gate.complete(Unit)
        refresh(old, "SIDCC=late")
        assertNull(store.saved)
        assertNull(login.session)
    }

    @Test fun anotherAccountNeverReceivesTheOldAccountsCookies() {
        val store = Store()
        val gate = CompletableDeferred<Unit>()
        val login = login(store, gate = gate)
        login.completeCookieSignIn(cookies)
        val old = requireNotNull(login.session)
        refresh(old, "SIDCC=old-account")
        login.completeCookieSignIn("SAPISID=other-sapisid; SID=other-sid", authUserHint = "1")
        gate.complete(Unit)
        refresh(old, "SIDCC=old-account-late")
        assertEquals("SAPISID=other-sapisid; SID=other-sid", store.savedCookies)
    }

    @Test fun anAccountThatWasNotSelectedIsNeverUsed() {
        val menu = JSONObject(
            """{"accounts":[
               {"accountItem":{"isSelected":false,"pageId":"fake-other",
                 "serviceEndpoint":{"tokens":[{"datasyncId":"fake-other||fake-gaia"}]}}},
               {"accountItem":{"isSelected":true}}]}""",
        )
        val profile = InnerTubeCookieParser.extractAccountProfile(menu)
        assertNull(profile.pageId)
        assertNull(profile.datasyncId)
    }

    @Test fun theSignedInPagesIdentityWinsOverTheMenu() {
        val menu = InnerTubeAccountProfile(accountName = "Fixture", pageId = "fake-other",
            datasyncId = "fake-other||fake-gaia")
        val personal = login(Store(), menu)
        personal.completeCookieSignIn(cookies, "fake-gaia||")
        await { personal.session?.accountName == "Fixture" }
        assertNull(personal.session?.pageId)
        assertEquals("fake-gaia||", personal.session?.datasyncId)
    }

    private fun await(done: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (!done() && System.nanoTime() < deadline) Thread.sleep(10L)
        assertTrue(done())
    }

    @Test fun aSignedInUserIsNotToldToSignInForAGuestRefusal() {
        val session = InnerTubeSession(cookies, "fake-sapisid")
        val refusal = PlayerRefusal("YouTube player: LOGIN_REQUIRED Please sign in", usedSavedSession = false)
        val signedIn = playbackRefusalMessage(refusal, session, session)
        assertTrue(signedIn.contains("without your account"))
        assertFalse(signedIn.contains("sign-in needed"))
        assertTrue(playbackRefusalMessage(refusal, null, null).contains("sign-in needed"))
    }
}
