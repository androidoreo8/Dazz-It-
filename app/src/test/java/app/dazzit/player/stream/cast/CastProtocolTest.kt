package app.dazzit.player.stream.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.URL

class CastProtocolTest {
    private val location = URL("http://192.168.1.20:49152/description.xml")

    private val description = """
        <?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0">
          <device>
            <deviceType>urn:schemas-upnp-org:device:Basic:1</deviceType>
            <friendlyName>Hub</friendlyName>
            <deviceList>
              <device>
                <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <friendlyName>Kitchen &amp; Den</friendlyName>
                <UDN>uuid:abc</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
                    <controlURL>/rc/control</controlURL>
                  </service>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:2</serviceType>
                    <controlURL>av/control</controlURL>
                  </service>
                </serviceList>
              </device>
            </deviceList>
          </device>
        </root>
    """.trimIndent()

    @Test
    fun readsSearchReplies() {
        val reply = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\n" +
            "Location:  http://192.168.1.20:49152/description.xml\r\nST: x\r\n\r\n"
        assertEquals(location.toString(), UpnpProtocol.ssdpLocation(reply))
        assertNull(UpnpProtocol.ssdpLocation("NOTIFY * HTTP/1.1\r\nLOCATION: http://a/b\r\n\r\n"))
        assertNull(UpnpProtocol.ssdpLocation("HTTP/1.1 200 OK\r\nLOCATION: file:///etc/passwd\r\n\r\n"))
        assertNull(UpnpProtocol.ssdpLocation("HTTP/1.1 200 OK\r\n\r\n"))
    }

    @Test
    fun searchRequestNamesTheTarget() {
        val request = UpnpProtocol.searchRequest(UpnpProtocol.RENDERER_DEVICE)
        assertTrue(request.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue("MAN: \"ssdp:discover\"\r\n" in request)
        assertTrue("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" in request)
        assertTrue(request.endsWith("\r\n\r\n"))
    }

    @Test
    fun findsAnEmbeddedRendererAndResolvesControlAddresses() {
        val renderer = UpnpProtocol.parseDescription(description, location)!!
        assertEquals("Kitchen & Den", renderer.name)
        assertEquals("uuid:abc", renderer.udn)
        assertEquals("urn:schemas-upnp-org:service:AVTransport:2", renderer.transportType)
        assertEquals("http://192.168.1.20:49152/av/control", renderer.transportUrl.toString())
        assertEquals("http://192.168.1.20:49152/rc/control", renderer.renderingUrl.toString())
    }

    @Test
    fun rejectsDevicesWithoutTransportAndUnsafeXml() {
        assertNull(UpnpProtocol.parseDescription("<root><device/></root>", location))
        assertNull(UpnpProtocol.parseDescription("not xml", location))
        val doctype = "<!DOCTYPE root [<!ENTITY a \"b\">]>" + description.substringAfter("?>")
        assertNull(UpnpProtocol.parseDescription(doctype, location))
    }

    @Test
    fun soapArgumentsAreEscaped() {
        val body = UpnpProtocol.soapEnvelope(
            "urn:schemas-upnp-org:service:AVTransport:1",
            "SetAVTransportURI",
            listOf("InstanceID" to "0", "CurrentURI" to "http://a/b?x=1&y=<2>\"'"),
        )
        assertTrue("<u:SetAVTransportURI xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">" in body)
        assertTrue("<CurrentURI>http://a/b?x=1&amp;y=&lt;2&gt;&quot;&apos;</CurrentURI>" in body)
        assertEquals("http://a/b?x=1&y=<2>\"'", UpnpProtocol.soapValue(body, "CurrentURI"))
    }

    @Test
    fun illegalCharactersAreDropped() {
        assertEquals("ab\tc", UpnpProtocol.escapeXml("a\u0000b\tc\u000B"))
        assertEquals("ab", UpnpProtocol.escapeXml("a\uD800b"))
        assertEquals("\uD83C\uDFB5", UpnpProtocol.escapeXml("\uD83C\uDFB5"))
    }

    @Test
    fun didlDescribesTheTrack() {
        val didl = UpnpProtocol.didlLite(
            "http://192.168.1.5:5000/token/track.flac",
            CastMetadata("A <Song>", "B & C", "D", "audio/flac", 1234, 3_723_045),
        )
        assertTrue("<dc:title>A &lt;Song&gt;</dc:title>" in didl)
        assertTrue("<upnp:artist>B &amp; C</upnp:artist>" in didl)
        assertTrue("object.item.audioItem.musicTrack" in didl)
        assertTrue("protocolInfo=\"http-get:*:audio/flac:DLNA.ORG_OP=01;DLNA.ORG_CI=0;" in didl)
        assertTrue("size=\"1234\" duration=\"1:02:03.045\"" in didl)
        assertTrue(">http://192.168.1.5:5000/token/track.flac</res>" in didl)
        assertFalse("albumArtURI" in didl)
        assertEquals("A <Song>", UpnpProtocol.soapValue(didl, "title"))
    }

    @Test
    fun didlEscapesAlbumArtUriAndOmitsNonWebUrls() {
        val art = "http://192.168.1.5:5000/token/cover.jpg?a=1&b=<2>"
        val withArt = UpnpProtocol.didlLite(
            "http://192.168.1.5:5000/token/track.flac",
            CastMetadata("Song", "Artist", "Album", "audio/flac", 1234, 60_000, artUrl = art),
        )
        assertTrue("<upnp:albumArtURI>http://192.168.1.5:5000/token/cover.jpg?a=1&amp;b=&lt;2&gt;</upnp:albumArtURI>" in withArt)
        assertEquals(art, UpnpProtocol.soapValue(withArt, "albumArtURI"))
        for (bad in listOf("", "file:///storage/cover.jpg", "content://media/external/audio/albumart/1")) {
            val didl = UpnpProtocol.didlLite(
                "http://192.168.1.5:5000/token/track.flac",
                CastMetadata("Song", "Artist", "Album", "audio/flac", 1234, 60_000, artUrl = bad),
            )
            assertFalse(bad, "albumArtURI" in didl)
        }
    }

    @Test
    fun timesRoundTrip() {
        assertEquals("0:00:00", UpnpProtocol.formatTime(-5))
        assertEquals("0:04:05", UpnpProtocol.formatTime(245_900))
        assertEquals(245_000L, UpnpProtocol.parseTime("0:04:05"))
        assertEquals(245_500L, UpnpProtocol.parseTime("00:04:05.500"))
        assertNull(UpnpProtocol.parseTime("NOT_IMPLEMENTED"))
        assertNull(UpnpProtocol.parseTime("0:99:00"))
        assertNull(UpnpProtocol.parseTime(null))
    }

    @Test
    fun mimeTypesFollowTheFileName() {
        assertEquals("audio/flac", UpnpProtocol.mimeType("A.FLAC", null))
        assertEquals("audio/mpeg", UpnpProtocol.mimeType("a.mp3", "video/mp4"))
        assertEquals("audio/ogg", UpnpProtocol.mimeType("stream", "audio/ogg; charset=x"))
        assertEquals("application/octet-stream", UpnpProtocol.mimeType("stream", "text/html"))
    }

    @Test
    fun controlSendsSoapAndReadsTheAnswer() {
        val sent = mutableListOf<Pair<Map<String, String>, String>>()
        var answer = LanHttp.Reply(200, "<r><CurrentTransportState>PAUSED_PLAYBACK</CurrentTransportState></r>")
        val renderer = UpnpProtocol.parseDescription(description, location)!!
        val control = RendererControl(renderer) { _, headers, body ->
            sent += headers to body.toString(Charsets.UTF_8)
            answer
        }
        assertEquals(TransportState.PAUSED, control.state())
        control.seek(61_000)
        assertEquals(
            "\"urn:schemas-upnp-org:service:AVTransport:2#Seek\"",
            sent.last().first["SOAPACTION"],
        )
        assertTrue("<Unit>REL_TIME</Unit><Target>0:01:01</Target>" in sent.last().second)
        control.setVolume(400)
        assertTrue("<DesiredVolume>100</DesiredVolume>" in sent.last().second)

        answer = LanHttp.Reply(500, "<r><errorCode>701</errorCode></r>")
        val refused = assertThrows(RendererRefused::class.java) { control.play() }
        assertTrue("701" in refused.message!!)
    }

    @Test
    fun readsChunkedAndLengthReplies() {
        fun read(text: String) = LanHttp.readReply(ByteArrayInputStream(text.toByteArray()))
        assertEquals("hello", read("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello").body)
        assertEquals(
            "hello",
            read("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nhel\r\n2\r\nlo\r\n0\r\n\r\n").body,
        )
        assertThrows(IOException::class.java) { read("HTTP/1.1 200 OK\r\nContent-Length: 9999999\r\n\r\n") }
    }

    @Test
    fun speakerClientStaysOnTheLocalNetwork() {
        assertTrue(LanHttp.isLocalAddress(InetAddress.getByName("192.168.1.1")))
        assertTrue(LanHttp.isLocalAddress(InetAddress.getByName("10.0.0.1")))
        assertTrue(LanHttp.isLocalAddress(InetAddress.getByName("fd00::1")))
        assertThrows(IOException::class.java) { LanHttp.get(URL("http://8.8.8.8/x")) }
        assertThrows(IOException::class.java) { LanHttp.get(URL("https://192.168.1.1/x")) }
    }

    @Test
    fun choosesHowEachTrackReachesTheSpeaker() {
        fun route(
            id: String = "a",
            scheme: String? = "content",
            host: String? = null,
            videoId: String? = null,
            cue: Long = 0,
            localOnly: Boolean = false,
        ) = CastSources.route(id, scheme, host, videoId, cue, 0, localOnly)

        assertEquals(CastRoute.CONTENT, route())
        assertEquals(CastRoute.FILE, route(scheme = "file"))
        assertEquals(CastRoute.CONTENT, route(videoId = "downloaded"))
        assertEquals(CastRoute.HANDOVER, route("upnp:1", "http", "192.168.1.9"))
        assertEquals(CastRoute.PROXY, route("subsonic:1:2", "http", "192.168.1.9"))
        assertEquals(CastRoute.PROXY, route("jellyfin:1:2", "https", "music.example.com"))
        assertEquals(CastRoute.NONE, route("yt:x", "https", "example.com", videoId = "x"))
        assertEquals(CastRoute.NONE, route("byos:1", "https", "example.com"))
        assertEquals(CastRoute.NONE, route("peer:1"))
        assertEquals(CastRoute.NONE, route("spotify:1", "https", "example.com"))
        assertEquals(CastRoute.NONE, route("subsonic:1:2", "https", "example.com", localOnly = true))
        assertEquals(CastRoute.NONE, route(cue = 5_000))
        assertEquals(CastRoute.NONE, route("nas:1", "smb", "nas"))
    }

    @Test
    fun sizesCoversWithinLimitWithoutUpscaling() {
        assertEquals(720 to 360, CastSources.fitCoverSize(1440, 720))
        assertEquals(360 to 720, CastSources.fitCoverSize(720, 1440))
        assertEquals(720 to 720, CastSources.fitCoverSize(1000, 1000))
        assertEquals(500 to 500, CastSources.fitCoverSize(500, 500))
        assertEquals(720 to 1, CastSources.fitCoverSize(4000, 1))
        assertNull(CastSources.fitCoverSize(0, 500))
    }

    @Test
    fun allowsOnlyCleanPublicYouTubeCoverUrls() {
        val allowed = listOf(
            "https://lh3.googleusercontent.com/abc123=w1200-h1200-l90-rj",
            "https://yt3.ggpht.com/abc123=w544-h544-l90-rj",
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
        )
        for (url in allowed) assertEquals(url, url, CastSources.publicYouTubeCoverUrl(url))
        val rejected = listOf(
            "",
            "http://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg?sqp=-oaymwEc&rs=AOn4CL",
            "https://lh3.googleusercontent.com/abc123?token=secret",
            "https://lh3.googleusercontent.com/abc123?",
            "https://lh3.googleusercontent.com/abc123#frag",
            "https://user:pass@lh3.googleusercontent.com/abc123",
            "https://lh3.googleusercontent.com:8443/abc123",
            "https://lh3.googleusercontent.com/",
            "https://192.168.1.9/Items/1/Images/Primary",
            "https://evil-ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
            "https://ytimg.com.evil.org/vi/dQw4w9WgXcQ/maxresdefault.jpg",
            "file:///storage/emulated/0/cover.jpg",
            "content://media/external/audio/albumart/1",
            "https://i.ytimg.com/vi/abc/maxresdefault.jpg\r\nX-Inject: 1",
        )
        for (url in rejected) assertNull(url, CastSources.publicYouTubeCoverUrl(url))
    }
}
