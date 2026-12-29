package app.dazzit.player

import app.dazzit.player.stream.AuthLockoutTracker
import app.dazzit.player.stream.Bpa1IncomingTrack
import app.dazzit.player.stream.Bpa1Protocol
import app.dazzit.player.stream.Bpa1ReceiverServer
import app.dazzit.player.stream.Bpa1TransportMode
import app.dazzit.player.stream.NetworkShareClient
import app.dazzit.player.stream.OAuthStateGuard
import app.dazzit.player.stream.UpnpDlnaClient
import app.dazzit.player.stream.cast.LanHttp
import app.dazzit.player.stream.cast.UpnpProtocol
import app.dazzit.player.stream.constantTimeEquals
import app.dazzit.player.stream.containsForbiddenXmlDecl
import app.dazzit.player.stream.isAllowedSsdpLocation
import app.dazzit.player.stream.isSameOriginUrl
import app.dazzit.player.stream.readUtf8Capped
import app.dazzit.player.stream.resolveSameOriginUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.URL

class LanSafetyTest {

    @Test
    fun constantTimeEqualsMatchesExactUtf8Content() {
        assertTrue(constantTimeEquals("123456", "123456"))
        assertTrue(constantTimeEquals("", ""))
        assertFalse(constantTimeEquals("123456", "123457"))
        assertFalse(constantTimeEquals("123456", "12345"))
        assertFalse(constantTimeEquals("123456", ""))
    }

    @Test
    fun oauthStateGuardIsOneTimeAndRejectsMismatchOrReplay() {
        val guard = OAuthStateGuard()
        val first = guard.issue()
        val second = guard.issue()
        assertNotEquals(first, second)
        assertTrue(first.length >= 32)
        // Issuing a new state replaces the previous pending state.
        assertFalse(guard.consume(first))
        // Previous failed consume cleared pending state.
        assertFalse(guard.consume(second))

        val third = guard.issue()
        assertFalse(guard.consume(null))
        val fourth = guard.issue()
        assertFalse(guard.consume(""))
        val fifth = guard.issue()
        assertTrue(guard.consume(fifth))
        // Replay of the exact same valid state must fail.
        assertFalse(guard.consume(fifth))
        assertFalse(guard.consume(fourth))
        assertFalse(guard.consume(third))

        guard.record("custom-state")
        assertTrue(guard.consume("custom-state"))
        assertFalse(guard.consume("custom-state"))
    }

    @Test
    fun authLockoutTrackerEnforcesThresholdCooldownAndReset() {
        val tracker = AuthLockoutTracker(
            maxFailures = 5,
            cooldownNanos = 30_000_000_000L,
            maxTrackedKeys = 4,
        )
        val a = "192.168.1.10"
        val b = "192.168.1.11"
        repeat(4) { i ->
            assertFalse(tracker.recordFailure(a, i * 1_000_000L))
            assertFalse(tracker.isLockedOut(a, i * 1_000_000L))
        }
        assertTrue(tracker.recordFailure(a, 5_000_000L))
        assertTrue(tracker.isLockedOut(a, 10_000_000_000L))
        // Another address is unaffected.
        assertFalse(tracker.isLockedOut(b, 10_000_000_000L))
        // Still locked right before cooldown expiry.
        assertTrue(tracker.isLockedOut(a, 30_004_999_999L))
        // Unlocks after cooldown expires.
        assertFalse(tracker.isLockedOut(a, 30_005_000_000L))

        // Success clears failure history.
        repeat(4) { tracker.recordFailure(b, 100L) }
        tracker.recordSuccess(b)
        assertFalse(tracker.recordFailure(b, 200L))
        assertFalse(tracker.isLockedOut(b, 300L))

        // Eviction keeps tracker working beyond maxTrackedKeys.
        listOf("10.0.0.1", "10.0.0.2", "10.0.0.3", "10.0.0.4", "10.0.0.5").forEach { key ->
            tracker.recordFailure(key, 1000L)
        }
        assertFalse(tracker.isLockedOut("10.0.0.5", 1001L))
    }

    @Test
    fun ssdpLocationRequiresMatchingLocalHostAndHttpScheme() {
        val nas = InetAddress.getByName("192.168.1.40")
        val otherLan = InetAddress.getByName("192.168.1.99")
        val publicIp = InetAddress.getByName("8.8.8.8")
        val resolver: (String) -> InetAddress? = { host ->
            when (host) {
                "192.168.1.40", "nas.local" -> nas
                "192.168.1.99" -> otherLan
                "8.8.8.8", "evil.example" -> publicIp
                else -> null
            }
        }

        assertTrue(isAllowedSsdpLocation("http://192.168.1.40:8200/rootDesc.xml", nas, resolver))
        assertTrue(isAllowedSsdpLocation("http://nas.local:8200/rootDesc.xml", nas, resolver))
        assertFalse(isAllowedSsdpLocation("http://192.168.1.99:8200/rootDesc.xml", nas, resolver))
        assertFalse(isAllowedSsdpLocation("http://evil.example/rootDesc.xml", nas, resolver))
        assertFalse(isAllowedSsdpLocation("https://192.168.1.40:8200/rootDesc.xml", nas, resolver))
        assertFalse(isAllowedSsdpLocation("http://8.8.8.8:8200/rootDesc.xml", publicIp, resolver))
        assertFalse(isAllowedSsdpLocation("not-a-url", nas, resolver))
    }

    @Test
    fun sameOriginAndHrefResolutionBlockCrossOriginAndTricks() {
        val origin = URL("http://192.168.1.50:5005")
        assertTrue(isSameOriginUrl(origin, URL("http://192.168.1.50:5005/music/a.flac")))
        assertFalse(isSameOriginUrl(origin, URL("https://192.168.1.50:5005/music/a.flac")))
        assertFalse(isSameOriginUrl(origin, URL("http://192.168.1.50:8080/music/a.flac")))
        assertFalse(isSameOriginUrl(origin, URL("http://192.168.1.51:5005/music/a.flac")))
        assertFalse(isSameOriginUrl(origin, URL("http://user@192.168.1.50:5005/music/a.flac")))

        val originStr = "http://192.168.1.50:5005"
        assertEquals(
            "http://192.168.1.50:5005/music/track.flac",
            resolveSameOriginUrl(originStr, "/music/", "/music/track.flac"),
        )
        assertEquals(
            "http://192.168.1.50:5005/music/httpfile.flac",
            resolveSameOriginUrl(originStr, "/music/", "httpfile.flac"),
        )
        assertEquals(
            "http://192.168.1.50:5005/music/track.flac",
            resolveSameOriginUrl(originStr, "/music/", "http://192.168.1.50:5005/music/track.flac"),
        )
        assertNull(resolveSameOriginUrl(originStr, "/music/", "http://evil.example/track.flac"))
        assertNull(resolveSameOriginUrl(originStr, "/music/", "//evil.example/track.flac"))
        assertNull(resolveSameOriginUrl(originStr, "/music/", "http://192.168.1.50:9000/track.flac"))
        assertNull(resolveSameOriginUrl(originStr, "/music/", "https://192.168.1.50:5005/track.flac"))
        assertNull(resolveSameOriginUrl(originStr, "/music/", "/music/a\r\nb.flac"))
    }

    @Test
    fun readUtf8CappedAndXmlDoctypeChecksWork() {
        val ok = readUtf8Capped(ByteArrayInputStream("hello".toByteArray(Charsets.UTF_8)), 5)
        assertEquals("hello", ok)
        assertThrows(IOException::class.java) {
            readUtf8Capped(ByteArrayInputStream("hello!".toByteArray(Charsets.UTF_8)), 5)
        }
        assertTrue(containsForbiddenXmlDecl("<!doctype html>"))
        assertTrue(containsForbiddenXmlDecl("<?xml version=\"1.0\"?><!DOCTYPE foo []><foo/>"))
        assertFalse(containsForbiddenXmlDecl("<root><item/></root>"))
    }

    @Test
    fun webDavAndUpnpRejectDoctypeAndCrossOriginHrefs() {
        val webDavXml = """
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/music/good.flac</d:href>
              </d:response>
              <d:response>
                <d:href>http://evil.example/steal.flac</d:href>
              </d:response>
              <d:response>
                <d:href>//evil.example/proto.flac</d:href>
              </d:response>
            </d:multistatus>
        """.trimIndent()
        val entries = NetworkShareClient.parseWebDavPropfind(webDavXml, "http://192.168.1.50:5005", "/music")
        assertEquals(1, entries.size)
        assertEquals("good.flac", entries[0].name)
        assertEquals("http://192.168.1.50:5005/music/good.flac", entries[0].streamUrl)

        val badWebDav = "<!DOCTYPE foo><d:multistatus><d:response><d:href>/music/a.flac</d:href></d:response></d:multistatus>"
        assertTrue(NetworkShareClient.parseWebDavPropfind(badWebDav, "http://192.168.1.50:5005", "/music").isEmpty())

        val badDidl = "<!DOCTYPE DIDL-Lite><DIDL-Lite></DIDL-Lite>"
        assertTrue(UpnpDlnaClient.parseDidlLite(badDidl).isEmpty())

        val descXml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Home NAS</friendlyName>
                <manufacturer>Acme</manufacturer>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                    <controlURL>/ctl/ContentDir</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        val parsed = UpnpProtocol.parseMediaServerDescription(descXml, URL("http://192.168.1.40:8200/rootDesc.xml"))
        assertNotNull(parsed)
        assertEquals("Home NAS", parsed!!.friendlyName)
        assertEquals("http://192.168.1.40:8200/ctl/ContentDir", parsed.controlUrl.toString())

        val doctypeDesc = "<!DOCTYPE root>$descXml"
        assertNull(UpnpProtocol.parseMediaServerDescription(doctypeDesc, URL("http://192.168.1.40:8200/rootDesc.xml")))
    }

    @Test
    fun lanHttpRespectsCustomMaxBodyLimit() {
        val raw = "HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\n0123456789".toByteArray(Charsets.ISO_8859_1)
        val ok = LanHttp.readReply(ByteArrayInputStream(raw), maxBody = 10)
        assertEquals(200, ok.status)
        assertEquals("0123456789", ok.body)
        assertThrows(IOException::class.java) {
            LanHttp.readReply(ByteArrayInputStream(raw), maxBody = 9)
        }
    }

    @Test
    fun bpa1ServerLocksOutRepeatedBadTokensWithoutDroppingActiveSession() {
        val server = Bpa1ReceiverServer(
            context = null,
            deviceDisplayName = "LockoutTest",
            bindAddress = InetAddress.getByName("127.0.0.1"),
            listener = object : Bpa1ReceiverServer.Listener {
                override fun onTrackStart(track: Bpa1IncomingTrack, peerName: String, transport: Bpa1TransportMode) = Unit
                override fun onAudioFrame(rawFrameBytes: ByteArray, decoded: Bpa1Protocol.DecodedAudioFrame) = Unit
                override fun onTrackEnd() = Unit
                override fun onPause() = Unit
                override fun onResume() = Unit
                override fun onFlush() = Unit
                override fun onStop() = Unit
                override fun onPeerDisconnected(reason: String?) = Unit
                override fun queryBufferReport(): Bpa1Protocol.ControlMessage.BufferReport? = null
            },
        )
        server.setPairingTokenForTesting("654321")
        assertTrue(server.start(0, 0))
        val port = server.snapshot.value.controlPort
        try {
            repeat(5) {
                Socket("127.0.0.1", port).use { sock ->
                    sock.soTimeout = 2000
                    sock.getOutputStream().write(
                        Bpa1Protocol.ControlMessage.encode(
                            Bpa1Protocol.ControlMessage.Hello(pairingToken = "000000", peerName = "Bad"),
                        ),
                    )
                    sock.getOutputStream().flush()
                    val ack = Bpa1Protocol.ControlMessage.readFramed(sock.getInputStream()) as Bpa1Protocol.ControlMessage.HelloAck
                    assertFalse(ack.accepted)
                }
            }
            // 6th attempt even with valid token is rejected during cooldown.
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 2000
                sock.getOutputStream().write(
                    Bpa1Protocol.ControlMessage.encode(
                        Bpa1Protocol.ControlMessage.Hello(pairingToken = "654321", peerName = "TooLate"),
                    ),
                )
                sock.getOutputStream().flush()
                val ack = Bpa1Protocol.ControlMessage.readFramed(sock.getInputStream()) as Bpa1Protocol.ControlMessage.HelloAck
                assertFalse(ack.accepted)
                assertEquals("Too many failed attempts", ack.reason)
            }
            // Rotating token clears lockout so a valid sender can pair right away.
            val rotated = server.rotatePairingToken()
            Socket("127.0.0.1", port).use { sock ->
                sock.soTimeout = 2000
                sock.getOutputStream().write(
                    Bpa1Protocol.ControlMessage.encode(
                        Bpa1Protocol.ControlMessage.Hello(pairingToken = rotated, peerName = "Good"),
                    ),
                )
                sock.getOutputStream().flush()
                val ack = Bpa1Protocol.ControlMessage.readFramed(sock.getInputStream()) as Bpa1Protocol.ControlMessage.HelloAck
                assertTrue(ack.accepted)
            }
        } finally {
            server.stop()
        }
    }
}
