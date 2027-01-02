package app.dazzit.player.stream.cast

import com.google.android.gms.cast.MediaStatus
import java.io.IOException
import java.net.InetAddress
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CastHandoffTest {
    private val tv = CastTarget("route", "TV", InetAddress.getByName("192.168.1.61"), "stable")
    private val renderer = MediaRenderer("speaker", "TV", "AVTransport", URL("http://192.168.1.61/av"),
        null, null, tv.address)

    private class Router {
        var route: CastTarget? = null
        var notify: (() -> Unit)? = null
        var selected: CastTarget? = null

        suspend fun connect(wanted: CastTarget, timeout: Long = 10_000) = withCastRoute(
            listen = { callback ->
                notify = callback
                { notify = null }
            },
            find = { route?.takeIf { wanted.matches(it) } },
            timeoutMs = timeout,
        ) {
            check(notify != null)
            selected = it
        }
    }

    @Test fun theRouteCanReturnWithANewIdAfterSearchEnds() = runBlocking {
        val router = Router()
        val result = async { router.connect(tv) }
        yield()
        router.route = tv.copy(deviceId = "other", udn = "other")
        router.notify!!.invoke()
        assertFalse(result.isCompleted)
        router.route = tv.copy(udn = "new")
        router.notify!!.invoke()
        result.await()
        assertEquals("new", router.selected?.udn)
        assertNull(router.notify)
    }

    @Test fun cancelledOrTimedOutSearchAlwaysRemovesTheListener() = runBlocking {
        val router = Router()
        val job = async { router.connect(tv) }
        yield()
        assertTrue(router.notify != null)
        job.cancelAndJoin()
        assertNull(router.notify)
        assertTrue(runCatching { router.connect(tv, 1L) }.exceptionOrNull() is IllegalStateException)
        assertNull(router.notify)
        assertNull(router.selected)
    }

    @Test fun lateAnonymousFinishCannotSkipTheNewLoad() {
        fun finish(started: Boolean) = googlePlayback("new", null, MediaStatus.PLAYER_STATE_IDLE,
            MediaStatus.IDLE_REASON_FINISHED, started)
        assertEquals(GooglePlayback.BUFFERING, finish(false))
        assertEquals(GooglePlayback.FINISHED, finish(true))
    }

    @Test fun nameScreenMirroringSeparatelyFromCastingMusic() {
        assertEquals("Mirror screen", MIRROR_SCREEN_LABEL)
        assertEquals("Press play to cast to TV", CastUiState(target = tv, waitingForPlay = true).speakerStatus)
        assertEquals("Casting to TV", CastUiState(target = tv).speakerStatus)
    }

    @Test fun preferGoogleByAddressOnlyAndShowDlnaAfterFailure() {
        val other = renderer.copy(udn = "other", address = InetAddress.getByName("192.168.1.62"))
        val state = CastUiState(renderers = listOf(renderer, other), googleDevices = listOf(tv.copy(name = "Den")))
        assertEquals(listOf(other), state.visibleRenderers)
        assertEquals(state.renderers, state.copy(googleFailures = setOf(tv.identity)).visibleRenderers)
        assertEquals(state.renderers, state.copy(googleUnavailable = true).visibleRenderers)
        assertEquals(state.renderers, state.copy(googleDevices = listOf(tv.copy(address = null))).visibleRenderers)
        val xml = """<root><device><friendlyName>TV(192.168.1.61)</friendlyName><serviceList><service>
            <serviceType>${UpnpProtocol.TRANSPORT_PREFIX}1</serviceType><controlURL>/av</controlURL>
            </service></serviceList></device></root>"""
        assertEquals("TV", UpnpProtocol.parseDescription(xml, renderer.transportUrl)?.name)
        assertEquals("TV(Den)", UpnpProtocol.parseDescription(xml.replace("192.168.1.61", "Den"), renderer.transportUrl)?.name)
    }

    @Test fun onlyARefusalNeedsStopAndRetry() {
        val actions = mutableListOf<String>()
        var refusals = 0
        val control = RendererControl(renderer) { _, headers, _ ->
            val action = headers.getValue("SOAPACTION").substringAfter('#').trimEnd('"')
            actions += action
            val denied = action == "SetAVTransportURI" && refusals-- > 0
            LanHttp.Reply(if (denied) 500 else 200, "<r/>")
        }
        val metadata = CastMetadata("Test", "", "", "audio/mpeg", 100, 5_000)
        fun replace() = control.replaceUri("http://192.168.1.10/token", metadata) {}
        replace()
        assertEquals(listOf("SetAVTransportURI"), actions)
        for (count in 1..2) {
            actions.clear()
            refusals = count
            if (count == 1) replace() else assertThrows(RendererRefused::class.java) { replace() }
            assertEquals(listOf("SetAVTransportURI", "Stop", "SetAVTransportURI"), actions)
        }
        actions.clear()
        refusals = 1
        assertThrows(CancellationException::class.java) {
            control.replaceUri("unused", metadata) { if (actions.isNotEmpty()) throw CancellationException() }
        }
        assertEquals(listOf("SetAVTransportURI"), actions)
    }

    @Test fun resolveOnceAndOnlyTransferToThePhonesAutomaticChoice() = runBlocking {
        val preload = CastPreload<String, String>()
        var attempts = 0
        val prep = CastPreparation(this) { "audio" }
        fun tick(ms: Long) = preload.update(ms, { CastPreview("next") { true } }) { attempts++; prep }
        tick(25_001)
        assertEquals(0, attempts)
        repeat(5) { tick(20_000) }
        assertEquals(1, attempts)
        preload.finish {
            assertSame(prep, preload.begin("next"))
            assertNull(preload.begin("next"))
        }
        assertEquals("audio", prep.await())
        prep.signal.cancel()
    }

    @Test fun editsSkipsSeeksAndStopsDiscardEvenAMatchingChoice() = runBlocking {
        for (case in listOf("edited", "skipped", "seek", "stop", "changed")) {
            val preload = CastPreload<String, String>()
            var valid = true
            val prep = CastPreparation(this) { "audio" }
            preload.update(1_000, { CastPreview("next") { valid } }) { prep }
            when (case) {
                "edited" -> valid = false
                "skipped" -> assertNull(preload.begin("next"))
                "seek" -> preload.discard()
            }
            preload.finish {
                if (case != "stop") assertNull(preload.begin(if (case == "changed") "different" else "next"))
            }
            assertFalse(prep.signal.isActive)
        }
    }

    @Test fun anEditWhilePausedCancelsPreparationBeforeTheEnd() = runBlocking {
        val preload = CastPreload<String, String>()
        var valid = true
        val prep = CastPreparation(this) { "audio" }
        preload.update(10_000, { CastPreview("next") { valid } }) { prep }
        valid = false
        preload.validate()
        assertFalse(prep.signal.isActive)
        assertNull(preload.update(1_000, { error("must not resolve twice") }) { error("must not prepare twice") })
    }

    @Test fun failureIsKeptWithoutRetryingGuestResolution() = runBlocking {
        val preload = CastPreload<String, String>()
        var attempts = 0
        repeat(3) {
            preload.update(500, { CastPreview("next") { true } }) {
                attempts++
                CastPreparation(this) { throw IOException("private") }
            }
        }
        lateinit var taken: CastPreparation<String>
        preload.finish { taken = checkNotNull(preload.begin("next")) }
        assertNull(taken.await())
        assertEquals(1, attempts)
        taken.signal.cancel()
    }

    @Test fun preloadedNextSongKeepsItsOwnCover() = runBlocking {
        val preload = CastPreload<String, CastItem>()
        val nextCover = CastCover(byteArrayOf(1, 2, 3), 720, 720)
        val nextArt = "https://lh3.googleusercontent.com/next=w1200-h1200-l90-rj"
        val nextItem = CastItem(null, null, CastMetadata("Next", "", "", "audio/flac", 10, 5_000, artUrl = nextArt), nextCover)
        preload.update(5_000, { CastPreview("next") { true } }) { CastPreparation(this) { nextItem } }
        lateinit var taken: CastPreparation<CastItem>
        preload.finish { taken = checkNotNull(preload.begin("next")) }
        val item = checkNotNull(taken.await())
        assertSame(nextCover, item.cover)
        assertEquals(nextArt, item.metadata.artUrl)
        taken.signal.cancel()
    }
}
