package app.dazzit.player

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.data.BookSpreadConfig
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.stream.CookieValidationResult
import app.dazzit.player.stream.InnerTubeAccountProfile
import app.dazzit.player.stream.InnerTubeAuthInterceptor
import app.dazzit.player.stream.InnerTubeCookieParser
import app.dazzit.player.stream.InnerTubeLocaleContext
import app.dazzit.player.stream.InnerTubeSession
import app.dazzit.player.stream.InnerTubeSessionExpiredException
import app.dazzit.player.stream.InnerTubeSessionStore
import app.dazzit.player.stream.MusicLogin
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.XmbAudioPipelineTelemetry
import app.dazzit.player.ui.components.computeWrappedScrollFraction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import java.security.MessageDigest
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExperienceOverhaulTests {

    @Test
    fun wrappedScrollFractionNeverDisappearsAcrossInfiniteBoundaries() {
        assertEquals(0f, computeWrappedScrollFraction(0f, 0), 0.0001f)
        assertEquals(0f, computeWrappedScrollFraction(3f, 1), 0.0001f)
        assertEquals(0f, computeWrappedScrollFraction(Float.NaN, 10), 0.0001f)

        // Exact indices 0..9 -> 0f..1f
        assertEquals(0f, computeWrappedScrollFraction(0f, 10), 0.0001f)
        assertEquals(5f / 9f, computeWrappedScrollFraction(5f, 10), 0.0001f)
        assertEquals(1f, computeWrappedScrollFraction(9f, 10), 0.0001f)

        // Negative wrap past top (index -0.5 wraps to 9.5 -> midpoint bridge between 1f and 0f = 0.5f)
        val negHalf = computeWrappedScrollFraction(-0.5f, 10)
        assertEquals(0.5f, negHalf, 0.0001f)

        // Scrolling past bottom (10.0 == wrapped index 0 -> 0f, 15.0 -> 5/9)
        assertEquals(0f, computeWrappedScrollFraction(10f, 10), 0.0001f)
        assertEquals(5f / 9f, computeWrappedScrollFraction(15f, 10), 0.0001f)

        // Scrolling far backward (-11f % 10 -> 9f -> 1f)
        assertEquals(1f, computeWrappedScrollFraction(-11f, 10), 0.0001f)
    }

    @Test
    fun lyricsRomanizerHandlesJapaneseKoreanCyrillicGreekAndSkipsLatin() {
        // Pure Latin / punctuation must return null (no redundant subtitle)
        assertNull(LyricsRomanizer.romanizeLine("Hello world, 123!"))
        assertNull(LyricsRomanizer.romanizeLine("   "))

        // Korean Hangul
        val kr = LyricsRomanizer.romanizeLine("사랑해")
        assertNotNull(kr)
        assertTrue("Expected saranghae, got $kr", kr!!.contains("sarang", ignoreCase = true))

        // Japanese Hiragana + small tsu gemination
        val jp = LyricsRomanizer.romanizeLine("きっと さくら")
        assertNotNull(jp)
        assertTrue("Expected kitto sakura, got $jp", jp!!.contains("kitto", ignoreCase = true) && jp.contains("sakura", ignoreCase = true))

        // Japanese Katakana + prolonged sound mark ー
        val kata = LyricsRomanizer.romanizeLine("コーヒー")
        assertNotNull(kata)
        assertTrue("Expected koohii/ko-, got $kata", kata!!.contains("ko", ignoreCase = true))

        // Cyrillic & Greek
        assertEquals("privet", LyricsRomanizer.romanizeLine("привет"))
        assertEquals("athina", LyricsRomanizer.romanizeLine("αθήνα"))
    }

    @Test
    fun xmbAudioPipelineTelemetryMapsStagesWithoutMutatingFidelity() {
        val track = LibraryTrack(
            id = "t1",
            uri = Uri.parse("content://media/external/audio/1"),
            title = "Test FLAC",
            artist = "Artist",
            album = "Album",
            durationMs = 120_000L,
            bitrateKbps = 2116,
            format = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2),
            codec = LocalCodec.FLAC,
        )
        val facts = OutputFacts(
            deviceId = 1,
            deviceType = OutputDeviceType.USB_DAC,
            mixerBehaviorGranted = MixerBehavior.BIT_PERFECT,
            actualFormat = track.format,
            effectsActive = false,
            volumeMode = VolumeMode.HARDWARE,
            verification = Verification.VERIFIED,
        )
        val uiState = DazzitUiState(
            activeTrack = track,
            eqEnabled = false,
            settings = UserSettings(
                graphicEqEnabled = false,
                tierBUsbExclusiveEnabled = true,
            ),
            outputFacts = facts,
            outputStatus = OutputStatus.BIT_PERFECT,
            usbDacName = "EPZ TP65",
            usbLockedRateHz = 96_000,
        )
        val nodes = XmbAudioPipelineTelemetry.buildNodes(uiState)
        assertEquals(4, nodes.size)
        assertEquals("FLAC 24/96k", nodes[0].stageDetail)
        assertEquals("32f Bypass", nodes[1].stageDetail)
        assertEquals("Tier B USB", nodes[2].stageDetail)
        assertEquals("96k Lock", nodes[3].stageDetail)
        assertTrue(nodes[2].highlighted)

        val geqState = uiState.copy(
            settings = uiState.settings.copy(
                graphicEqEnabled = true,
                graphicEqBandsDb = listOf(2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            ),
            outputStatus = OutputStatus.PROCESSING,
        )
        val geqNodes = XmbAudioPipelineTelemetry.buildNodes(geqState)
        assertEquals("10-GEQ 32f", geqNodes[1].stageDetail)
        assertTrue(geqNodes[1].highlighted)
        assertFalse(geqNodes[2].highlighted)
    }

    @Test
    fun bookSpreadConfigAndViewModelEqMutualExclusionHold() {
        val clamped = BookSpreadConfig(
            pageTurnSpeed = 3.0f,
            zoomDepth = 0.5f,
            showTrackNumber = false,
        ).clamped()
        assertEquals(1.45f, clamped.pageTurnSpeed, 0.001f)
        assertEquals(1.06f, clamped.zoomDepth, 0.001f)
        assertFalse(clamped.showTrackNumber)
        assertEquals("Book Spread", LibraryTheme.PHYSICAL_BOOK.title)
        assertEquals(LibraryTheme.PHYSICAL_BOOK, LibraryTheme.fromStoredName("PHYSICAL_BOOK"))

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)

        // Enabling 10-Band GEQ turns off PEQ
        vm.toggleEqEnabled(true)
        assertTrue(vm.uiState.value.eqEnabled)
        assertFalse(vm.uiState.value.settings.graphicEqEnabled)

        vm.setGraphicEqEnabled(true)
        assertTrue(vm.uiState.value.settings.graphicEqEnabled)
        assertFalse(vm.uiState.value.eqEnabled)

        // Enabling PEQ turns off 10-Band GEQ
        vm.toggleEqEnabled(true)
        assertTrue(vm.uiState.value.eqEnabled)
        assertFalse(vm.uiState.value.settings.graphicEqEnabled)

        // App update pill preview state toggles cleanly
        assertFalse(vm.uiState.value.appUpdate.updateAvailable)
        vm.setPreviewAppUpdateAvailable(true)
        assertTrue(vm.uiState.value.appUpdate.updateAvailable)
        assertEquals("Phase 8 Preview", vm.uiState.value.appUpdate.latestVersion)
        vm.setPreviewAppUpdateAvailable(false)
        assertFalse(vm.uiState.value.appUpdate.updateAvailable)
    }

    @Test
    fun innerTubeCookieParserHandlesFallbackBrandIdsAndValidation() {
        assertEquals(CookieValidationResult.MissingCookies, InnerTubeCookieParser.validate("   "))
        assertEquals(CookieValidationResult.MissingSapisid, InnerTubeCookieParser.validate("PREF=tz=UTC; SID=abc"))

        val merged = InnerTubeCookieParser.mergeCookieStrings(
            "SID=old; __Secure-3PAPISID=sec3p_val; PREF=f1=50000000",
            "SID=new; SAPISID=primary_sap=123",
        )
        assertEquals("primary_sap=123", InnerTubeCookieParser.extractSapisid(merged))
        assertEquals("sec3p_val", InnerTubeCookieParser.extractSapisid("__Secure-3PAPISID=sec3p_val; SID=1"))

        assertEquals(
            "102938475610293847561",
            InnerTubeCookieParser.extractPageIdFromDatasync("102938475610293847561||998877665544332211"),
        )
        assertNull(InnerTubeCookieParser.extractPageIdFromDatasync("||998877665544332211"))
        assertNull(InnerTubeCookieParser.extractPageIdFromDatasync("12345||12345"))

        val menuJson = JSONObject(
            """
            {
              "actions": [{
                "openPopupAction": {
                  "popup": {
                    "multiPageMenuRenderer": {
                      "header": {
                        "activeAccountHeaderRenderer": {
                          "accountName": {"runs": [{"text": "Audiophile Channel"}]},
                          "channelHandle": {"runs": [{"text": "@audiophile"}]},
                          "accountPhoto": {"thumbnails": [{"url": "https://yt3.ggpht.com/s48.jpg"}, {"url": "https://yt3.ggpht.com/s176.jpg"}]}
                        }
                      },
                      "sections": [{
                        "accountSectionListRenderer": {
                          "contents": [{
                            "accountItemSectionRenderer": {
                              "contents": [{
                                "accountItem": {
                                  "isSelected": true,
                                  "serviceEndpoint": {
                                    "selectActiveIdentityEndpoint": {
                                      "supportedTokens": [{"accountStateToken": {"datasyncId": "brand_page_99||gaia_11"}}]
                                    }
                                  }
                                }
                              }]
                            }
                          }]
                        }
                      }]
                    }
                  }
                }
              }]
            }
            """.trimIndent(),
        )
        val profile = InnerTubeCookieParser.extractAccountProfile(menuJson)
        assertEquals("Audiophile Channel", profile.accountName)
        assertEquals("@audiophile", profile.accountHandle)
        assertEquals("https://yt3.ggpht.com/s176.jpg", profile.avatarUrl)
        assertEquals("brand_page_99", profile.pageId)
    }

    @Test
    fun innerTubeAuthInterceptorSignsSapisidHashAndHandlesMissingSession() {
        assertTrue(InnerTubeAuthInterceptor.buildHeaders(null).isEmpty())
        assertTrue(
            InnerTubeAuthInterceptor.buildHeaders(
                InnerTubeSession(cookieHeader = "SID=1", sapisid = ""),
            ).isEmpty(),
        )

        val ts = 1_735_000_000L
        val sap = "MY_SAPISID_TOKEN"
        val expectedRaw = "$ts $sap https://youtube.com"
        val expectedDigest = MessageDigest.getInstance("SHA-1")
            .digest(expectedRaw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        val session = InnerTubeSession(
            cookieHeader = "SAPISID=$sap; SID=xyz",
            sapisid = sap,
            datasyncId = "brand123||gaia456",
            pageId = null,
            authUser = 0,
        )
        val headers = InnerTubeAuthInterceptor.buildHeaders(session, timestampSeconds = ts)
        assertEquals("SAPISIDHASH ${ts}_$expectedDigest", headers["Authorization"])
        assertEquals("https://youtube.com", headers["Origin"])
        assertEquals("0", headers["X-Goog-AuthUser"])
        assertEquals("brand123", headers["X-Goog-PageId"])
        assertEquals(session.cookieHeader, headers["Cookie"])

        val (hl, gl) = InnerTubeLocaleContext.resolve(Locale.JAPAN)
        assertEquals("ja", hl)
        assertEquals("JP", gl)
        val (fallbackHl, fallbackGl) = InnerTubeLocaleContext.resolve(Locale("", ""))
        assertEquals("en", fallbackHl)
        assertEquals("US", fallbackGl)
    }

    @Test
    fun musicLoginCookieSessionLifecycleAndExpiryReset() {
        val fakeStore = object : InnerTubeSessionStore {
            override val isSecureStorageAvailable: Boolean = true
            var saved: InnerTubeSession? = null
            override fun loadSession(): InnerTubeSession? = saved
            override fun saveSession(session: InnerTubeSession): Boolean {
                saved = session
                return true
            }
            override fun clearSession() {
                saved = null
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val login = MusicLogin(
                scope = scope,
                store = fakeStore,
                profileFetcher = {
                    InnerTubeAccountProfile(
                        accountName = "Test Listener",
                        avatarUrl = "https://yt3.ggpht.com/avatar.jpg",
                        pageId = "page_777",
                    )
                },
            )
            assertFalse(login.isSignedIn)
            assertFalse(login.completeCookieSignIn("PREF=tz=UTC"))
            assertNotNull(login.error)

            assertTrue(login.completeCookieSignIn("__Secure-3PAPISID=fallback_sap; SID=abc"))
            assertTrue(login.isSignedIn)
            assertEquals("fallback_sap", login.token)
            assertNotNull(fakeStore.saved)

            login.handleSessionExpired()
            assertFalse(login.isSignedIn)
            assertNull(fakeStore.saved)
            assertNotNull(login.error)

            assertTrue(login.completeCookieSignIn("SAPISID=fresh_sap; SID=def"))
            login.signOut(clearWebViewCookies = false)
            assertFalse(login.isSignedIn)
            assertNull(fakeStore.saved)
            assertNull(login.error)
        } finally {
            scope.cancel()
        }
    }
}
