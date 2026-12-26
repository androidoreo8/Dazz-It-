package app.dazzit.player

import app.dazzit.player.stream.SubsonicClient
import app.dazzit.player.stream.SubsonicServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicClientTest {
    private val sampleConfig = SubsonicServerConfig(
        id = "srv1",
        name = "Navidrome",
        baseUrl = "https://Music.Example.com:443/navidrome/rest///",
        username = "alice",
        password = "sesame-secret-password",
    )

    @Test
    fun normalizesValidBaseUrlsAndAllowsHttpOnlyForOptInOrLocalhost() {
        assertEquals(
            "https://music.example.com/navidrome",
            SubsonicClient.normalizeBaseUrl("  https://MUSIC.Example.COM:443/navidrome/rest///  "),
        )
        assertEquals(
            "https://music.example.com",
            SubsonicClient.normalizeBaseUrl("https://music.example.com/rest"),
        )
        assertEquals(
            "https://music.example.com/interest",
            SubsonicClient.normalizeBaseUrl("https://music.example.com/interest/"),
        )
        assertEquals(
            "http://localhost:4533",
            SubsonicClient.normalizeBaseUrl("http://localhost:4533/"),
        )
        assertEquals(
            "http://127.0.0.1/navidrome",
            SubsonicClient.normalizeBaseUrl("http://127.0.0.1:80/navidrome/rest/"),
        )
        assertEquals(
            "http://[::1]:4533",
            SubsonicClient.normalizeBaseUrl("http://[::1]:4533/"),
        )
        assertEquals(
            "http://192.168.1.25:4533",
            SubsonicClient.normalizeBaseUrl("http://192.168.1.25:4533/", allowInsecureHttp = true),
        )
    }

    @Test
    fun rejectsUnsafeOrMalformedBaseUrls() {
        val rejected = listOf(
            "",
            "   ",
            "music.example.com",
            "ftp://music.example.com",
            "http://music.example.com",
            "http://192.168.1.25:4533",
            "http://localhost.evil.com:4533",
            "https://user:pass@music.example.com",
            "https://music.example.com?token=1",
            "https://music.example.com#section",
            "https://",
        )
        for (url in rejected) {
            assertThrowsIllegalArg("Expected rejection for '$url'") {
                SubsonicClient.normalizeBaseUrl(url, allowInsecureHttp = false)
            }
        }
    }

    @Test
    fun computesSubsonicSpecMd5TokenAndNeverLeaksPassword() {
        // Official Subsonic API v1.16.1 example: md5("sesame" + "c19b2d")
        assertEquals("26719a1196d2a940705a59634eb18eab", SubsonicClient.computeAuthToken("sesame", "c19b2d"))
        assertFalse(sampleConfig.toString().contains(sampleConfig.password))

        val salt = SubsonicClient.generateSalt()
        assertTrue(salt.length >= 12)
        assertTrue(salt.all { it in 'a'..'z' || it in '0'..'9' })

        val url = SubsonicClient.buildPingUrl(sampleConfig, saltOverride = "c19b2d")
        assertFalse(url.contains(sampleConfig.password))
        assertFalse(url.contains("&p="))
        assertTrue(url.contains("t=${SubsonicClient.computeAuthToken(sampleConfig.password, "c19b2d")}"))
        assertTrue(url.contains("s=c19b2d"))

        assertThrowsIllegalArg("Legacy raw-password auth must be rejected") {
            SubsonicClient.buildPingUrl(sampleConfig.copy(useLegacyAuth = true), saltOverride = "c19b2d")
        }
        assertThrowsIllegalArg("Overriding p param must be rejected") {
            SubsonicClient.buildEndpointUrl(sampleConfig, "ping.view", mapOf("p" to "secret"), saltOverride = "c19b2d")
        }
        assertThrowsIllegalArg("Path traversal endpoint must be rejected") {
            SubsonicClient.buildEndpointUrl(sampleConfig, "../other", saltOverride = "c19b2d")
        }
    }

    @Test
    fun buildsAllSevenSpecEndpointUrls() {
        val salt = "salt123"
        val base = "https://music.example.com/navidrome/rest/"
        val expectedToken = SubsonicClient.computeAuthToken(sampleConfig.password, salt)

        fun assertCommon(url: String, endpoint: String) {
            assertTrue("Expected $base$endpoint? in $url", url.startsWith("$base$endpoint?"))
            assertTrue(url.contains("u=alice"))
            assertTrue(url.contains("t=$expectedToken"))
            assertTrue(url.contains("s=$salt"))
            assertTrue(url.contains("v=1.16.1"))
            assertTrue(url.contains("c=Dazzit"))
            assertTrue(url.contains("f=json"))
            assertFalse(url.contains(sampleConfig.password))
        }

        assertCommon(SubsonicClient.buildPingUrl(sampleConfig, salt), "ping.view")

        val listUrl = SubsonicClient.buildAlbumList2Url(sampleConfig, type = "newest", size = 999, offset = -5, saltOverride = salt)
        assertCommon(listUrl, "getAlbumList2.view")
        assertTrue(listUrl.contains("type=newest"))
        assertTrue(listUrl.contains("size=500"))
        assertTrue(listUrl.contains("offset=0"))

        val albumUrl = SubsonicClient.buildAlbumUrl(sampleConfig, "alb-7", salt)
        assertCommon(albumUrl, "getAlbum.view")
        assertTrue(albumUrl.contains("id=alb-7"))

        val songUrl = SubsonicClient.buildSongUrl(sampleConfig, "trk-9", salt)
        assertCommon(songUrl, "getSong.view")
        assertTrue(songUrl.contains("id=trk-9"))

        val streamUrl = SubsonicClient.buildStreamUrl(sampleConfig, "trk-9", salt)
        assertCommon(streamUrl, "stream.view")
        assertTrue(streamUrl.contains("id=trk-9"))
        assertTrue(streamUrl.contains("format=raw"))

        val coverUrl = SubsonicClient.buildCoverArtUrl(sampleConfig, "al-cov-1", sizePx = 640, saltOverride = salt)
        assertCommon(coverUrl, "getCoverArt.view")
        assertTrue(coverUrl.contains("id=al-cov-1"))
        assertTrue(coverUrl.contains("size=640"))

        val searchUrl = SubsonicClient.buildSearch3Url(sampleConfig, "Miles Davis", songCount = 20, albumCount = 5, artistCount = 2, saltOverride = salt)
        assertCommon(searchUrl, "search3.view")
        assertTrue(searchUrl.contains("query=Miles+Davis"))
        assertTrue(searchUrl.contains("songCount=20"))
        assertTrue(searchUrl.contains("albumCount=5"))
        assertTrue(searchUrl.contains("artistCount=2"))
    }

    @Test
    fun parsesPingStatusSuccessAndFailure() {
        val okJson = """
            {
              "subsonic-response": {
                "status": "ok",
                "version": "1.16.1",
                "type": "navidrome",
                "serverVersion": "0.53.3",
                "openSubsonic": true
              }
            }
        """.trimIndent()
        val ok = SubsonicClient.parsePingResponse(okJson)
        assertTrue(ok.ok)
        assertEquals("navidrome", ok.serverType)
        assertEquals("0.53.3", ok.version)
        assertTrue(ok.openSubsonic)
        assertEquals("navidrome 0.53.3", ok.label())
        assertNull(ok.errorCode)

        val failJson = """
            {
              "subsonic-response": {
                "status": "failed",
                "version": "1.16.1",
                "error": { "code": 40, "message": "Wrong username or password." }
              }
            }
        """.trimIndent()
        val fail = SubsonicClient.parsePingResponse(failJson)
        assertFalse(fail.ok)
        assertEquals(40, fail.errorCode)
        assertEquals("Wrong username or password.", fail.errorMessage)
    }

    @Test
    fun parsesAlbumsSongsAndSearchResults() {
        val albumsJson = """
            {
              "subsonic-response": {
                "status": "ok",
                "albumList2": {
                  "album": [
                    { "id": "a1", "name": "Kind of Blue", "artist": "Miles Davis", "songCount": 5, "coverArt": "al-1", "year": 1959 },
                    { "id": "", "name": "Skip Me" },
                    { "id": "a2", "title": "Fallback Title", "year": 0 }
                  ]
                }
              }
            }
        """.trimIndent()
        val albums = SubsonicClient.parseAlbumList2Response(albumsJson)
        assertEquals(2, albums.size)
        assertEquals("a1", albums[0].id)
        assertEquals("Kind of Blue", albums[0].title)
        assertEquals("Miles Davis", albums[0].artist)
        assertEquals(5, albums[0].songCount)
        assertEquals("al-1", albums[0].coverArtId)
        assertEquals(1959, albums[0].year)
        assertEquals("Fallback Title", albums[1].title)
        assertEquals("Unknown Artist", albums[1].artist)
        assertNull(albums[1].year)

        val albumJson = """
            {
              "subsonic-response": {
                "status": "ok",
                "album": {
                  "id": "a1",
                  "song": [
                    {
                      "id": "s1",
                      "title": "So What",
                      "artist": "Miles Davis",
                      "album": "Kind of Blue",
                      "duration": 562,
                      "bitRate": 2822,
                      "samplingRate": 192000,
                      "bitDepth": 24,
                      "channelCount": 2,
                      "suffix": "flac",
                      "contentType": "audio/flac",
                      "coverArt": "al-1",
                      "replayGain": { "trackGain": -4.2, "albumGain": 0.0 }
                    },
                    { "id": "", "title": "Missing Id" }
                  ]
                }
              }
            }
        """.trimIndent()
        val songs = SubsonicClient.parseAlbumSongsResponse(albumJson)
        assertEquals(1, songs.size)
        assertEquals("So What", songs[0].title)
        assertEquals(192_000, songs[0].sampleRateHz)
        assertEquals(24, songs[0].bitDepth)
        assertEquals(2, songs[0].channels)
        assertEquals(-4.2f, songs[0].replayGainTrackDb!!, 0.001f)
        assertEquals(0.0f, songs[0].replayGainAlbumDb!!, 0.001f)

        val songJson = """
            {
              "subsonic-response": {
                "status": "ok",
                "song": { "id": "s2", "title": "Blue in Green", "samplingRate": 0, "bitDepth": 0 }
              }
            }
        """.trimIndent()
        val single = SubsonicClient.parseSongResponse(songJson)!!
        assertEquals("s2", single.id)
        assertEquals(44_100, single.sampleRateHz)
        assertEquals(16, single.bitDepth)
        assertEquals(2, single.channels)

        val searchJson = """
            {
              "subsonic-response": {
                "status": "ok",
                "searchResult3": {
                  "song": [{ "id": "s3", "title": "Freddie Freeloader", "suffix": "wav", "contentType": "audio/wav" }]
                }
              }
            }
        """.trimIndent()
        val found = SubsonicClient.parseSearch3SongsResponse(searchJson)
        assertEquals(1, found.size)
        assertEquals("wav", found[0].suffix)

        val errJson = """
            { "subsonic-response": { "status": "failed", "error": { "code": 70, "message": "Data not found." } } }
        """.trimIndent()
        assertThrowsIllegalArg("Error status must throw on list parser") {
            SubsonicClient.parseAlbumList2Response(errJson)
        }
        assertThrowsIllegalArg("Malformed JSON must throw") {
            SubsonicClient.parsePingResponse("not-json")
        }
    }

    private fun assertThrowsIllegalArg(message: String, block: () -> Unit) {
        try {
            block()
            throw AssertionError(message)
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
