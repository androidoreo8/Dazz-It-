package app.dazzit.player

import androidx.compose.ui.geometry.Offset
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.CdPlayerConfig
import app.dazzit.player.data.CdTrayPlayerConfig
import app.dazzit.player.data.CoverFlowPlayerConfig
import app.dazzit.player.data.DefaultPlayerConfig
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.stream.spotify.SpotifyCookieParser
import app.dazzit.player.stream.spotify.SpotifyCookieValidationResult
import app.dazzit.player.stream.spotify.SpotifyManager
import app.dazzit.player.stream.spotify.SpotifySession
import app.dazzit.player.stream.spotify.SpotifySessionStore
import app.dazzit.player.stream.spotify.SpotifyTrackItem
import app.dazzit.player.ui.screens.CassetteSeekMode
import app.dazzit.player.ui.screens.CdSeekMode
import app.dazzit.player.ui.screens.VINYL_ARM_ANGLE_INNER
import app.dazzit.player.ui.screens.VINYL_ARM_ANGLE_OUTER
import app.dazzit.player.ui.screens.VINYL_ARM_ANGLE_PARKED
import app.dazzit.player.ui.screens.VINYL_INNER_GROOVE_RADIUS_REF
import app.dazzit.player.ui.screens.VINYL_OUTER_GROOVE_RADIUS_REF
import app.dazzit.player.ui.screens.VINYL_PARKED_RADIUS_REF
import app.dazzit.player.ui.screens.cassetteSeekModeFor
import app.dazzit.player.ui.screens.cdSeekModeFor
import app.dazzit.player.ui.screens.vinylStylusPositionOffset
import app.dazzit.player.ui.screens.vinylTonearmTargetAngleDeg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerPrecisionAndSpotifyTest {

    @Test
    fun seekBoundaryResistanceTriggersStrainAtStartAndEndForCassetteAndCd() {
        // Cassette boundary strain
        assertEquals(CassetteSeekMode.NONE, cassetteSeekModeFor(0, 0L, 180_000L))
        assertEquals(CassetteSeekMode.STRAIN_REW, cassetteSeekModeFor(-1, 0L, 180_000L))
        assertEquals(CassetteSeekMode.STRAIN_REW, cassetteSeekModeFor(-1, 30L, 180_000L))
        assertEquals(CassetteSeekMode.REW, cassetteSeekModeFor(-1, 12_000L, 180_000L))
        assertEquals(CassetteSeekMode.FF, cassetteSeekModeFor(1, 12_000L, 180_000L))
        assertEquals(CassetteSeekMode.STRAIN_FF, cassetteSeekModeFor(1, 180_000L, 180_000L))
        assertEquals(CassetteSeekMode.STRAIN_FF, cassetteSeekModeFor(1, 179_960L, 180_000L))

        // CD Player & CD Tray boundary strain
        assertEquals(CdSeekMode.NONE, cdSeekModeFor(0, 0L, 240_000L))
        assertEquals(CdSeekMode.STRAIN_REW, cdSeekModeFor(-1, 0L, 240_000L))
        assertEquals(CdSeekMode.STRAIN_REW, cdSeekModeFor(-1, 40L, 240_000L))
        assertEquals(CdSeekMode.REW, cdSeekModeFor(-1, 45_000L, 240_000L))
        assertEquals(CdSeekMode.FF, cdSeekModeFor(1, 45_000L, 240_000L))
        assertEquals(CdSeekMode.STRAIN_FF, cdSeekModeFor(1, 240_000L, 240_000L))
        assertEquals(CdSeekMode.STRAIN_FF, cdSeekModeFor(1, 239_970L, 240_000L))

        // Dedicated CC0 foley SFX enum entries exist
        assertTrue(PlayerUiSfx.entries.contains(PlayerUiSfx.CASSETTE_SEEK_RESIST))
        assertTrue(PlayerUiSfx.entries.contains(PlayerUiSfx.CD_SEEK_RESIST))
    }

    @Test
    fun vinylTonearmStylusTracksExactLeadInToRunOutGrooveMonotonically() {
        val platterRadius = 200f
        val platterCenter = Offset(300f, 300f)
        val pivot = Offset(
            x = platterCenter.x - 0.54f * platterRadius,
            y = platterCenter.y + 1.12f * platterRadius,
        )

        val outerTip = vinylStylusPositionOffset(pivot, platterRadius, VINYL_ARM_ANGLE_OUTER)
        val innerTip = vinylStylusPositionOffset(pivot, platterRadius, VINYL_ARM_ANGLE_INNER)
        val parkedTip = vinylStylusPositionOffset(pivot, platterRadius, VINYL_ARM_ANGLE_PARKED)

        assertEquals(
            VINYL_OUTER_GROOVE_RADIUS_REF,
            hypot(outerTip.x - platterCenter.x, outerTip.y - platterCenter.y),
            0.25f,
        )
        assertEquals(
            VINYL_INNER_GROOVE_RADIUS_REF,
            hypot(innerTip.x - platterCenter.x, innerTip.y - platterCenter.y),
            0.25f,
        )
        assertEquals(
            VINYL_PARKED_RADIUS_REF,
            hypot(parkedTip.x - platterCenter.x, parkedTip.y - platterCenter.y),
            0.25f,
        )

        // Radius decreases strictly monotonically as track progress sweeps 0 -> 1
        var prevRadius = Float.MAX_VALUE
        for (step in 0..10) {
            val p = step / 10f
            val angle = vinylTonearmTargetAngleDeg(isPlaying = true, progress = p)
            val tip = vinylStylusPositionOffset(pivot, platterRadius, angle)
            val r = hypot(tip.x - platterCenter.x, tip.y - platterCenter.y)
            assertTrue("Expected groove radius to decrease monotonically at step $step ($r vs $prevRadius)", r < prevRadius)
            prevRadius = r
        }
    }

    @Test
    fun allSixPlayerConfigsSupportStageOnlyUiSizeAndUiScaleDefaults() {
        assertEquals(0.75f, DefaultPlayerConfig().uiSize, 0.001f)
        assertEquals(1.0f, DefaultPlayerConfig().uiScale, 0.001f)
        assertEquals(0.75f, CoverFlowPlayerConfig().uiSize, 0.001f)
        assertEquals(1.0f, CoverFlowPlayerConfig().uiScale, 0.001f)
        assertEquals(0.75f, CassettePlayerConfig().uiSize, 0.001f)
        assertEquals(1.0f, CassettePlayerConfig().uiScale, 0.001f)
        assertEquals(0.75f, VinylPlayerConfig().uiSize, 0.001f)
        assertEquals(1.0f, VinylPlayerConfig().uiScale, 0.001f)
        assertEquals(0.75f, CdPlayerConfig().uiSize, 0.001f)
        assertEquals(1.0f, CdPlayerConfig().uiScale, 0.001f)
        assertEquals(0.75f, CdTrayPlayerConfig().uiSize, 0.001f)
        assertEquals(1.0f, CdTrayPlayerConfig().uiScale, 0.001f)
    }

    @Test
    fun spotifyCookieParserValidatesAndRejectsMalformedOrInjectedCookies() {
        val validToken = "AQD9x8y7z6w5v4u3t2s1r0q9p8o7n6m5l4k3j2i1h0"
        val fromHeader = SpotifyCookieParser.extractSpDc("sp_t=abc123; sp_dc=$validToken; sp_key=xyz")
        assertEquals(SpotifyCookieValidationResult.Valid(validToken), fromHeader)

        val fromPair = SpotifyCookieParser.extractSpDc("sp_dc=$validToken")
        assertEquals(SpotifyCookieValidationResult.Valid(validToken), fromPair)

        val fromBare = SpotifyCookieParser.extractSpDc(validToken)
        assertEquals(SpotifyCookieValidationResult.Valid(validToken), fromBare)

        assertEquals(SpotifyCookieValidationResult.MissingSpDc, SpotifyCookieParser.extractSpDc(""))
        assertEquals(SpotifyCookieValidationResult.MissingSpDc, SpotifyCookieParser.extractSpDc("sp_t=abc123"))
        assertEquals(SpotifyCookieValidationResult.InvalidFormat, SpotifyCookieParser.extractSpDc("short"))
        assertEquals(
            SpotifyCookieValidationResult.InvalidFormat,
            SpotifyCookieParser.extractSpDc("sp_dc=AQ1234567890123456\r\nX-Injected: evil"),
        )
    }

    @Test
    fun spotifyUrlAllowlistsEnforceHttpsAndTrustedHostsOnly() {
        assertTrue(SpotifyClient.isAllowedSpotifyApiUrl("https://open.spotify.com/get_access_token"))
        assertTrue(SpotifyClient.isAllowedSpotifyApiUrl("https://clienttoken.spotify.com/v1/clienttoken"))
        assertTrue(SpotifyClient.isAllowedSpotifyApiUrl("https://api-partner.spotify.com/pathfinder/v1/query"))
        assertTrue(SpotifyClient.isAllowedSpotifyApiUrl("https://spclient.wg.spotify.com/canvaz-cache/v0/canvases"))
        assertFalse(SpotifyClient.isAllowedSpotifyApiUrl("http://open.spotify.com/get_access_token"))
        assertFalse(SpotifyClient.isAllowedSpotifyApiUrl("https://evil.example.com/get_access_token"))

        assertTrue(SpotifyClient.isAllowedSpotifyCanvasUrl("https://canvaz.scdn.co/upload/artist/clip.mp4"))
        assertTrue(SpotifyClient.isAllowedSpotifyCanvasUrl("https://canvaz.spotifycdn.com/clip.mp4"))
        assertFalse(SpotifyClient.isAllowedSpotifyCanvasUrl("http://canvaz.scdn.co/clip.mp4"))
        assertFalse(SpotifyClient.isAllowedSpotifyCanvasUrl("https://attacker.net/clip.mp4"))
        assertFalse(SpotifyClient.isAllowedSpotifyCanvasUrl("file:///etc/passwd"))
    }

    @Test
    fun spotifyTotpAndJsonAndCanvazProtobufParsersWorkEndToEnd() {
        // RFC 6238 deterministic 6-digit TOTP
        val code1 = SpotifyClient.generateTotp("12345678901234567890".toByteArray(), 1_700_000_000L)
        val code2 = SpotifyClient.generateTotp("12345678901234567890".toByteArray(), 1_700_000_000L)
        assertEquals(6, code1.length)
        assertTrue(code1.all { it.isDigit() })
        assertEquals(code1, code2)

        // Access token parser
        val accessParsed = SpotifyClient.parseAccessTokenJson(
            JSONObject()
                .put("accessToken", "BQA_test_token")
                .put("clientId", "client123")
                .put("accessTokenExpirationTimestampMs", 2_000_000_000_000L)
                .put("isAnonymous", false),
        )
        assertNotNull(accessParsed)
        assertEquals("BQA_test_token", accessParsed!!.accessToken)
        assertEquals("client123", accessParsed.clientId)
        assertFalse(accessParsed.isAnonymous)

        // Client token parser
        val clientParsed = SpotifyClient.parseClientTokenJson(
            JSONObject().put(
                "granted_token",
                JSONObject()
                    .put("token", "AAC_client_token")
                    .put("expires_after_seconds", 3600),
            ),
        )
        assertNotNull(clientParsed)
        assertEquals("AAC_client_token", clientParsed!!.clientToken)

        // Pathfinder library playlists parser
        val pfLibraryJson = JSONObject().put(
            "data",
            JSONObject().put(
                "me",
                JSONObject().put(
                    "libraryV3",
                    JSONObject().put(
                        "items",
                        JSONArray().put(
                            JSONObject().put(
                                "item",
                                JSONObject()
                                    .put("_uri", "spotify:playlist:37i9dQZF1DXcBWIGoYBM5M")
                                    .put(
                                        "data",
                                        JSONObject()
                                            .put("name", "Today's Top Hits")
                                            .put("ownerV2", JSONObject().put("data", JSONObject().put("name", "Spotify"))),
                                    ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val pfPlaylists = SpotifyClient.parsePathfinderLibraryPlaylistsJson(pfLibraryJson)
        assertEquals(1, pfPlaylists.size)
        assertEquals("37i9dQZF1DXcBWIGoYBM5M", pfPlaylists[0].id)
        assertEquals("Today's Top Hits", pfPlaylists[0].name)

        // Pathfinder playlist tracks parser
        val pfTracksJson = JSONObject().put(
            "data",
            JSONObject().put(
                "playlistV2",
                JSONObject().put(
                    "content",
                    JSONObject().put(
                        "items",
                        JSONArray().put(
                            JSONObject().put(
                                "itemV2",
                                JSONObject().put(
                                    "data",
                                    JSONObject()
                                        .put("uri", "spotify:track:4cOdK2wGLETKBW3PvgPWqT")
                                        .put("name", "Never Gonna Give You Up")
                                        .put(
                                            "artists",
                                            JSONObject().put(
                                                "items",
                                                JSONArray().put(
                                                    JSONObject().put("profile", JSONObject().put("name", "Rick Astley")),
                                                ),
                                            ),
                                        )
                                        .put("albumOfTrack", JSONObject().put("name", "Whenever You Need Somebody"))
                                        .put("trackDuration", JSONObject().put("totalMilliseconds", 213_573L)),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val pfTracks = SpotifyClient.parsePathfinderPlaylistTracksJson(pfTracksJson)
        assertEquals(1, pfTracks.size)
        assertEquals("4cOdK2wGLETKBW3PvgPWqT", pfTracks[0].spotifyId)
        assertEquals("Rick Astley", pfTracks[0].artist)
        assertEquals(213_573L, pfTracks[0].durationMs)

        // Spotify synced LibraryTrack is never marked lossless
        val libTrack = pfTracks[0].toLibraryTrack()
        assertEquals("spotify:4cOdK2wGLETKBW3PvgPWqT", libTrack.id)
        assertEquals(LocalCodec.OGG, libTrack.codec)
        assertFalse(libTrack.codec.isLossless())
        assertNull(libTrack.uri)

        // Canvaz Protobuf encode + decode roundtrip & host enforcement
        val encodedReq = SpotifyClient.encodeEntityCanvazRequest("spotify:track:4cOdK2wGLETKBW3PvgPWqT")
        assertTrue(encodedReq.isNotEmpty())
        assertTrue(String(encodedReq, Charsets.UTF_8).contains("spotify:track:4cOdK2wGLETKBW3PvgPWqT"))

        val validCanvasProto = buildCanvazResponseProto(
            canvasId = "cv123",
            canvasUrl = "https://canvaz.scdn.co/upload/artist/test_canvas.mp4",
            entityUri = "spotify:track:4cOdK2wGLETKBW3PvgPWqT",
        )
        val decoded = SpotifyClient.decodeEntityCanvazResponse(validCanvasProto)
        assertEquals(1, decoded.size)
        assertEquals("https://canvaz.scdn.co/upload/artist/test_canvas.mp4", decoded[0].canvasUrl)
        assertEquals("spotify:track:4cOdK2wGLETKBW3PvgPWqT", decoded[0].entityUri)

        val evilCanvasProto = buildCanvazResponseProto(
            canvasId = "bad",
            canvasUrl = "https://evil.example.com/malicious.mp4",
            entityUri = "spotify:track:4cOdK2wGLETKBW3PvgPWqT",
        )
        assertTrue(SpotifyClient.decodeEntityCanvazResponse(evilCanvasProto).isEmpty())
    }

    @Test
    fun spotifyManagerPersistsSignInAndClearsOnSignOut() {
        val fakeStore = object : SpotifySessionStore {
            override val isSecureStorageAvailable: Boolean = true
            var stored: SpotifySession? = null
            override fun loadSession(): SpotifySession? = stored
            override fun saveSession(session: SpotifySession): Boolean {
                stored = session
                return true
            }
            override fun clearSession() {
                stored = null
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val manager = SpotifyManager(scope = scope, store = fakeStore, cacheFile = null)
        assertFalse(manager.isSignedIn)

        val ok = manager.completeCookieSignIn("sp_dc=AQTestValidCookieValue1234567890")
        assertTrue(ok)
        assertTrue(manager.isSignedIn)
        assertEquals("AQTestValidCookieValue1234567890", fakeStore.stored?.spDc)

        manager.signOut(clearWebViewCookies = false)
        assertFalse(manager.isSignedIn)
        assertNull(fakeStore.stored)
        assertTrue(manager.playlists.isEmpty())
        assertEquals(0, manager.canvasCacheCount)
    }

    private fun buildCanvazResponseProto(
        canvasId: String,
        canvasUrl: String,
        entityUri: String,
    ): ByteArray {
        fun writeFieldString(out: ByteArrayOutputStream, fieldNum: Int, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            out.write((fieldNum shl 3) or 2)
            out.write(bytes.size)
            out.write(bytes)
        }
        val inner = ByteArrayOutputStream()
        writeFieldString(inner, 1, canvasId)
        writeFieldString(inner, 2, canvasUrl)
        writeFieldString(inner, 5, entityUri)
        val innerBytes = inner.toByteArray()

        val outer = ByteArrayOutputStream()
        outer.write((1 shl 3) or 2)
        outer.write(innerBytes.size)
        outer.write(innerBytes)
        return outer.toByteArray()
    }
}
