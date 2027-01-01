package app.dazzit.player

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.dazzit.player.core.AudioAnalysisEngine
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import androidx.compose.ui.graphics.Color
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.data.AlbumGrouping
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.CdPlayerConfig
import app.dazzit.player.data.CdTrayPlayerConfig
import app.dazzit.player.data.CoverFlowPlayerConfig
import app.dazzit.player.data.DefaultPlayerConfig
import app.dazzit.player.data.DeviceEqBinding
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.PlaylistCodec
import app.dazzit.player.data.PlaylistFormat
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.core.usb.PcmPacker
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.stream.Bpa1IncomingTrack
import app.dazzit.player.stream.Bpa1Protocol
import app.dazzit.player.stream.Bpa1ReceiverServer
import app.dazzit.player.stream.Bpa1TransportMode
import app.dazzit.player.stream.CookieValidationResult
import app.dazzit.player.stream.HomeRecommendationPage
import app.dazzit.player.stream.InnerTubeAccountProfile
import app.dazzit.player.stream.InnerTubeAuthInterceptor
import app.dazzit.player.stream.InnerTubeCookieParser
import app.dazzit.player.stream.InnerTubeLocaleContext
import app.dazzit.player.stream.InnerTubeSession
import app.dazzit.player.stream.InnerTubeSessionExpiredException
import app.dazzit.player.stream.InnerTubeSessionStore
import app.dazzit.player.stream.MusicLogin
import app.dazzit.player.stream.RecommendationEngine
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.ScrollChromeCollapseState
import app.dazzit.player.ui.components.XmbAudioPipelineTelemetry
import app.dazzit.player.ui.components.XmbWaveState
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.components.computeScrubTargetIndex
import app.dazzit.player.ui.components.computeTargetSplashWaveFactor
import app.dazzit.player.ui.components.computeVerticalScrubTargetIndex
import app.dazzit.player.ui.components.computeWrappedScrollFraction
import app.dazzit.player.ui.components.evaluateQuestLogoLoopMotion
import app.dazzit.player.ui.components.evaluateQuestLogoMotion
import app.dazzit.player.ui.components.evaluateSplashWavePulse
import app.dazzit.player.ui.components.resolveActiveScrollbarLetter
import app.dazzit.player.ui.components.resolveBatteryTierColor
import app.dazzit.player.ui.components.resolveCollapsedLeftNavTab
import app.dazzit.player.ui.components.sampleAlphabetLetters
import android.media.AudioAttributes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import app.dazzit.player.data.SettingsCategory
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.hardware.UiSoundEngine
import app.dazzit.player.ui.screens.CassetteNowPlayingScreen
import app.dazzit.player.ui.screens.CassetteSeekMode
import app.dazzit.player.ui.screens.CdPlayerNowPlayingScreen
import app.dazzit.player.ui.screens.CdTrayNowPlayingScreen
import app.dazzit.player.ui.screens.LibraryUiStudioScreen
import app.dazzit.player.ui.screens.MusicHomeFeedState
import app.dazzit.player.ui.screens.PlayerUiStudioScreen
import app.dazzit.player.ui.screens.SettingsScreen
import app.dazzit.player.ui.screens.VINYL_ARM_ANGLE_INNER
import app.dazzit.player.ui.screens.VINYL_ARM_ANGLE_OUTER
import app.dazzit.player.ui.screens.VINYL_ARM_ANGLE_PARKED
import app.dazzit.player.ui.screens.VINYL_ARM_PAUSE_THRESHOLD
import app.dazzit.player.ui.screens.VinylNowPlayingScreen
import app.dazzit.player.ui.screens.cassetteSeekModeFor
import app.dazzit.player.ui.screens.cassetteSpoolRadiiFraction
import app.dazzit.player.ui.screens.isVinylTonearmParkedAngle
import app.dazzit.player.ui.screens.vinylAngleFromPivotOffset
import app.dazzit.player.ui.screens.vinylGrooveProgressFromAngle
import app.dazzit.player.ui.screens.vinylStylusPositionOffset
import app.dazzit.player.ui.screens.vinylTonearmTargetAngleDeg
import app.dazzit.player.ui.theme.DazzitMotionConfig
import app.dazzit.player.ui.theme.DazzitTheme
import app.dazzit.player.ui.theme.ProvideDazzitAdaptive
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
    fun lyricsRomanizerHandlesJapaneseKoreanChineseAndSkipsLatin() = kotlinx.coroutines.runBlocking {
        LyricsRomanizer.clearCache()
        // Pure Latin / punctuation must remain untouched
        assertEquals("Hello world, 123!", LyricsRomanizer.romanizeLine("Hello world, 123!"))
        assertEquals("   ", LyricsRomanizer.romanizeLine("   "))

        // Korean Hangul
        val kr = LyricsRomanizer.romanizeLine("사랑해")
        assertTrue("Expected saranghae, got $kr", kr.contains("sarang", ignoreCase = true))

        // Japanese Hiragana + small tsu gemination
        val jp = LyricsRomanizer.romanizeLine("きっと さくら")
        assertTrue("Expected kitto sakura, got $jp", jp.contains("kitto", ignoreCase = true) && jp.contains("sakura", ignoreCase = true))

        // Japanese Katakana + prolonged sound mark ー
        val kata = LyricsRomanizer.romanizeLine("コーヒー")
        assertTrue("Expected kōhī/ko-, got $kata", kata.contains("kō", ignoreCase = true) || kata.contains("ko", ignoreCase = true))

        // Chinese CJK ideographs -> TinyPinyin
        val zh = LyricsRomanizer.romanizeLine("你好")
        assertTrue("Expected ni hao, got $zh", zh.contains("ni hao", ignoreCase = true))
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
        // A connected DAC, saved preference and even a previous lock do not prove the active route.
        assertEquals("Tier A Direct", nodes[2].stageDetail)
        assertEquals("EPZ TP65", nodes[3].stageDetail)
        val direct = XmbAudioPipelineTelemetry.buildNodes(uiState.copy(
            outputFacts = facts.copy(mixerBehaviorGranted = MixerBehavior.EXCLUSIVE_DIRECT),
        ))
        assertEquals("Tier B USB", direct[2].stageDetail)
        assertEquals("96k Lock", direct[3].stageDetail)
        val cd = uiState.copy(
            outputFacts = facts.copy(
                mixerBehaviorGranted = MixerBehavior.EXCLUSIVE_DIRECT,
                actualFormat = track.format.copy(sampleRate = 44_100),
            ),
            usbLockedRateHz = 44_100,
        )
        assertEquals("44.1k Lock", XmbAudioPipelineTelemetry.buildNodes(cd)[3].stageDetail)
        val stale = cd.copy(usbLockedRateHz = 96_000)
        assertEquals("EPZ TP65", XmbAudioPipelineTelemetry.buildNodes(stale)[3].stageDetail)
        assertTrue(XmbAudioPipelineTelemetry.buildFlowStages(stale, null)[3].detailLine.contains("44.1 kHz"))
        val speaker = XmbAudioPipelineTelemetry.buildNodes(uiState.copy(
            activeOutputDeviceName = "Speaker",
            outputFacts = facts.copy(deviceType = OutputDeviceType.SPEAKER, mixerBehaviorGranted = MixerBehavior.DEFAULT),
            outputStatus = OutputStatus.PROCESSING,
        ))
        assertEquals("Android output", speaker[2].stageDetail)
        assertEquals("Speaker", speaker[3].stageDetail)
        assertFalse(speaker[3].highlighted)
        assertTrue(nodes[2].highlighted)

        val pending = uiState.copy(
            activeOutputDeviceName = "EPZ TP65", activeOutputDeviceType = OutputDeviceType.USB_DAC,
            outputFacts = facts.copy(verification = Verification.ASSUMED),
            outputStatus = OutputStatus.PROCESSING,
        )
        val unknown = pending.copy(outputFacts = facts.copy(
            deviceId = -1, deviceType = OutputDeviceType.OTHER,
            mixerBehaviorGranted = MixerBehavior.DEFAULT, verification = Verification.ASSUMED,
        ))
        for (state in listOf(pending, unknown)) {
            val path = XmbAudioPipelineTelemetry.buildNodes(state)
            assertEquals("Route unconfirmed", path[2].stageDetail)
            assertFalse(path[3].highlighted)
            assertEquals("Route unconfirmed", XmbAudioPipelineTelemetry.buildFlowStages(state, null)[3].detailLine)
        }
        val rerouted = pending.copy(outputFacts = facts.copy(
            deviceId = 3, deviceType = OutputDeviceType.SPEAKER,
            mixerBehaviorGranted = MixerBehavior.DEFAULT, verification = Verification.ASSUMED,
        ))
        assertEquals("Speaker", XmbAudioPipelineTelemetry.buildNodes(rerouted)[3].stageDetail)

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
    fun legacyBookSpreadMigratesAndViewModelEqMutualExclusionHold() {
        assertEquals(LibraryTheme.DEFAULT, LibraryTheme.fromStoredName("PHYSICAL_BOOK"))

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        awaitViewModelStartup(vm)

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
        assertNull(InnerTubeCookieParser.extractPageIdFromDatasync("998877665544332211||"))
        assertNull(InnerTubeCookieParser.cleanPageId("998877665544332211", "998877665544332211||"))
        assertEquals("brand1", InnerTubeCookieParser.cleanPageId("brand1", "brand1||gaia2"))
        assertEquals("brand1", InnerTubeCookieParser.cleanPageId("brand1", null))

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
        val expectedRaw = "$ts $sap https://music.youtube.com"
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
        assertEquals("https://music.youtube.com", headers["Origin"])
        assertEquals("0", headers["X-Goog-AuthUser"])
        assertEquals("brand123", headers["X-Goog-PageId"])
        assertEquals(session.cookieHeader, headers["Cookie"])

        val fallbackRaw = "$ts $sap https://youtube.com"
        val fallbackDigest = MessageDigest.getInstance("SHA-1")
            .digest(fallbackRaw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val ytHeaders = InnerTubeAuthInterceptor.buildHeaders(
            session,
            timestampSeconds = ts,
            origin = InnerTubeAuthInterceptor.YOUTUBE_ORIGIN,
        )
        assertEquals("SAPISIDHASH ${ts}_$fallbackDigest", ytHeaders["Authorization"])
        assertEquals("https://youtube.com", ytHeaders["Origin"])

        val (hl, gl) = InnerTubeLocaleContext.resolve(Locale.JAPAN)
        assertEquals("ja", hl)
        assertEquals("JP", gl)
        val (fallbackHl, fallbackGl) = InnerTubeLocaleContext.resolve(Locale.ROOT)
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

    @Test
    fun playlistCodecRoundTripsAllSupportedFormatsAndCueOffsets() {
        val t1 = LibraryTrack(
            id = "p1",
            uri = Uri.parse("file:///Music/disc_image.flac"),
            title = "Opening Overture",
            artist = "Symphony A",
            album = "Concert Anthology",
            durationMs = 120_000L,
            bitrateKbps = 1411,
            format = AudioFormat(44_100, 16, 2),
            codec = LocalCodec.FLAC,
            cueStartMs = 0L,
            cueEndMs = 120_000L,
        )
        val t2 = t1.copy(
            id = "p2",
            title = "Second Movement",
            artist = "Symphony B",
            durationMs = 95_000L,
            cueStartMs = 120_000L,
            cueEndMs = 215_000L,
        )

        PlaylistFormat.entries.forEach { fmt ->
            val serialized = PlaylistCodec.export("Audiophile Mix", listOf(t1, t2), fmt)
            assertTrue("Expected non-empty serialization for $fmt", serialized.isNotBlank())
            val parsed = PlaylistCodec.parse(serialized, fileName = "mix.${fmt.extension}")
            assertEquals("Format mismatch for $fmt", fmt, parsed.format)
            assertEquals("Entry count mismatch for $fmt", 2, parsed.entries.size)
            assertEquals("Opening Overture", parsed.entries[0].title)
        }

        // Verify 75-fps CUE offset calculation: 02:30:37 -> 150,000 + (37 * 1000 / 75 = 493) = 150,493 ms
        assertEquals(150_493L, PlaylistCodec.parseCueTimeToMs("02:30:37"))
        val cueRaw = """
            PERFORMER "Compilation"
            TITLE "Live Set"
            FILE "live_set.flac" FLAC
              TRACK 01 AUDIO
                TITLE "Track One"
                PERFORMER "Artist X"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Track Two"
                PERFORMER "Artist Y"
                INDEX 01 03:15:00
        """.trimIndent()
        val parsedCue = PlaylistCodec.parse(cueRaw, fileName = "live.cue")
        assertEquals(PlaylistFormat.CUE, parsedCue.format)
        assertEquals(2, parsedCue.entries.size)
        assertEquals(0L, parsedCue.entries[0].cueStartMs)
        assertEquals(195_000L, parsedCue.entries[0].cueEndMs)
        assertEquals(195_000L, parsedCue.entries[1].cueStartMs)
    }

    @Test
    fun albumGroupingTagsCompilationsAsVariousArtists() {
        val comp1 = LibraryTrack(
            id = "c1",
            uri = Uri.parse("file:///Music/comp1.flac"),
            title = "Track A",
            artist = "Artist One",
            album = "Summer Sampler",
            durationMs = 180_000L,
            bitrateKbps = 900,
            format = AudioFormat(44_100, 16, 2),
            codec = LocalCodec.FLAC,
        )
        val comp2 = comp1.copy(id = "c2", title = "Track B", artist = "Artist Two")
        val explicitVa = comp1.copy(
            id = "c3",
            title = "Solo VA Track",
            artist = "Guest Soloist",
            album = "Winter Selection",
            albumArtist = "VA",
        )
        val solo = comp1.copy(id = "s1", title = "Solo Cut", artist = "Solo Band", album = "Solo LP")

        val grouped = AlbumGrouping.groupByAlbum(listOf(comp1, comp2, explicitVa, solo))
        val summer = grouped.first { it.albumTitle == "Summer Sampler" }
        val winter = grouped.first { it.albumTitle == "Winter Selection" }
        val soloAlbum = grouped.first { it.albumTitle == "Solo LP" }

        assertTrue(summer.isCompilation)
        assertEquals(AlbumGrouping.VARIOUS_ARTISTS, summer.displayArtist)
        assertEquals(2, summer.tracks.size)

        assertTrue(winter.isCompilation)
        assertEquals(AlbumGrouping.VARIOUS_ARTISTS, winter.displayArtist)

        assertFalse(soloAlbum.isCompilation)
        assertEquals("Solo Band", soloAlbum.displayArtist)
    }

    @Test
    fun recommendationEngineRespectsModesRewindSlotAndUnlimitedBatches() {
        val localPool = (1..12).map { i ->
            LibraryTrack(
                id = "loc_$i",
                uri = Uri.parse("file:///Music/track_$i.flac"),
                title = "Track $i",
                artist = "Artist ${(i % 4) + 1}",
                album = "Album ${(i % 3) + 1}",
                durationMs = 200_000L,
                bitrateKbps = 1000,
                format = AudioFormat(44_100, 16, 2),
                codec = LocalCodec.FLAC,
                addedAtMs = i * 1_000L,
            )
        }
        val batch0 = RecommendationEngine.buildLocalRecommendationPages(localPool, listOf("Artist 1"), batchIndex = 0, batchSize = 4)
        val batch5 = RecommendationEngine.buildLocalRecommendationPages(localPool, listOf("Artist 1"), batchIndex = 5, batchSize = 4)
        assertEquals(4, batch0.size)
        assertEquals(4, batch5.size)
        assertTrue(batch5.all { it.id.startsWith("local_infinite_5_") })

        val ytRewind = HomeRecommendationPage(
            id = "yt_rewind",
            title = "2026 Recap",
            sourceTag = "YouTube Rewind",
            tracks = listOf(localPool.first().copy(id = "yt_r1", uri = null, videoId = "abc")),
            isYouTubeRewind = true,
        )
        val ytPage = HomeRecommendationPage(
            id = "yt_picks",
            title = "Quick Picks",
            sourceTag = "YouTube Music",
            tracks = listOf(localPool.last().copy(id = "yt_p1", uri = null, videoId = "def")),
        )

        val mixedSlides = RecommendationEngine.assembleHomeRecommendationSlides(
            mode = HomeFeedMode.MIXED,
            youtubeRewind = ytRewind,
            youtubePages = listOf(ytPage),
            localPages = batch0,
            activeLocalTrack = localPool.first(),
        )
        assertTrue(mixedSlides[0].isYouTubeRewind)
        assertEquals("Dazz Wazzit!", mixedSlides[1].title)
        assertTrue(mixedSlides[1].isDazzWazzIt)
        assertEquals(1, mixedSlides.count { it.isYouTubeRewind })

        val mixedNoRewind = RecommendationEngine.assembleHomeRecommendationSlides(
            mode = HomeFeedMode.MIXED,
            youtubeRewind = null,
            youtubePages = listOf(ytPage),
            localPages = batch0,
            activeLocalTrack = localPool.first(),
        )
        assertEquals("Dazz Wazzit!", mixedNoRewind[0].title)
        assertTrue(mixedNoRewind[0].isDazzWazzIt)

        val localOnly = RecommendationEngine.assembleHomeRecommendationSlides(
            mode = HomeFeedMode.LOCAL,
            youtubeRewind = ytRewind,
            youtubePages = listOf(ytPage),
            localPages = batch0,
            activeLocalTrack = localPool.first(),
        )
        assertEquals("Dazz Wazzit!", localOnly[0].title)
        assertFalse(localOnly.any { it.isYouTubeRewind || it.id == "yt_picks" })

        val onlineOnly = RecommendationEngine.assembleHomeRecommendationSlides(
            mode = HomeFeedMode.ONLINE,
            youtubeRewind = ytRewind,
            youtubePages = listOf(ytPage),
            localPages = batch0,
            activeLocalTrack = localPool.first(),
        )
        assertEquals(3, onlineOnly.size)
        assertTrue(onlineOnly[0].isYouTubeRewind)
        assertTrue(onlineOnly[1].isDazzWazzIt)
        assertEquals("yt_picks", onlineOnly[2].id)
    }

    @Test
    fun batteryIndicatorColorTiersAndScrollChromeCollapseBehaveExactly() {
        assertEquals(Color.White, resolveBatteryTierColor(95))
        assertEquals(Color.White, resolveBatteryTierColor(81))
        assertEquals(Color(0xFF4CAF50), resolveBatteryTierColor(80))
        assertEquals(Color(0xFF4CAF50), resolveBatteryTierColor(21))
        assertEquals(Color(0xFFFFC107), resolveBatteryTierColor(20))
        assertEquals(Color(0xFFFFC107), resolveBatteryTierColor(11))
        assertEquals(Color(0xFFEF5350), resolveBatteryTierColor(10))
        assertEquals(Color(0xFFEF5350), resolveBatteryTierColor(1))

        val collapse = ScrollChromeCollapseState()
        assertFalse(collapse.isCollapsed)
        collapse.onScrollDeltaY(-10f)
        assertFalse(collapse.isCollapsed)
        collapse.onScrollDeltaY(-20f)
        assertTrue(collapse.isCollapsed)
        collapse.onScrollDeltaY(5f)
        assertTrue(collapse.isCollapsed)
        collapse.onScrollDeltaY(19f)
        assertFalse(collapse.isCollapsed)
    }

    @Test
    fun likedTabSitsBetweenSavedAndFoldersAndBuildsFilteredItems() {
        val labels = LibraryCategory.entries.map { it.label }
        val savedIdx = labels.indexOf("Saved")
        val likedIdx = labels.indexOf("Liked")
        val foldersIdx = labels.indexOf("Folders")
        assertTrue(savedIdx >= 0 && likedIdx == savedIdx + 1 && foldersIdx == likedIdx + 1)

        val t1 = LibraryTrack(
            id = "lk_1",
            uri = Uri.parse("file:///Music/velvet.flac"),
            title = "Velvet Morning",
            artist = "Portishead",
            album = "Third",
            durationMs = 210_000L,
            bitrateKbps = 1411,
            format = AudioFormat(44_100, 16, 2),
            codec = LocalCodec.FLAC,
        )
        val t2 = t1.copy(
            id = "lk_2",
            title = "Starlight",
            artist = "Muse",
            album = "Black Holes",
        )

        val (emptyHeader, emptyItems) = buildCategoryItems(
            queue = listOf(t1, t2),
            category = LibraryCategory.LIKED,
            sortDescending = false,
            likedTracks = emptyList(),
        )
        assertEquals("0 Liked", emptyHeader)
        assertTrue(emptyItems.isEmpty())

        val (header, items) = buildCategoryItems(
            queue = emptyList(),
            category = LibraryCategory.LIKED,
            sortDescending = false,
            likedTracks = listOf(t1, t2),
        )
        assertEquals("2 Liked", header)
        assertEquals(2, items.size)

        val (_, filtered) = buildCategoryItems(
            queue = emptyList(),
            category = LibraryCategory.LIKED,
            sortDescending = false,
            query = "muse",
            likedTracks = listOf(t1, t2),
        )
        assertEquals(1, filtered.size)
        assertEquals("Starlight", filtered.first().title)
    }

    @Test
    fun bottomAlphabetScrollbarSamplingAndScrubbingCoverFullSpan() {
        val alphabet = ('A'..'Z').toList() + '#'
        assertEquals(alphabet, sampleAlphabetLetters(alphabet, maxVisible = 30))

        // Mixed library with leading '#' and trailing non-English characters must NEVER push out 'A' or any English letter
        val mixed = listOf('#') + ('A'..'Z').toList() + listOf('あ', '漢', '가', '龍')
        assertEquals(('A'..'Z').toList(), sampleAlphabetLetters(mixed, maxVisible = 26))

        val compact = sampleAlphabetLetters(mixed, maxVisible = 10)
        assertEquals('A', compact.first())
        assertEquals('Z', compact.last())
        assertTrue(compact.all { it in 'A'..'Z' })
        assertTrue(compact.size in 2..10)

        // When trailing non-English items are outside visibleLetters, indicator must fall back to last visible letter ('Z')
        val itemLetters = listOf('#', 'A', 'M', 'Z', 'あ', '漢')
        val visible = sampleAlphabetLetters(mixed, maxVisible = 26)
        assertEquals('A', resolveActiveScrollbarLetter(itemLetters, activeIndex = 0, visibleLetters = visible))
        assertEquals('M', resolveActiveScrollbarLetter(itemLetters, activeIndex = 2, visibleLetters = visible))
        assertEquals('Z', resolveActiveScrollbarLetter(itemLetters, activeIndex = 4, visibleLetters = visible))
        assertEquals('Z', resolveActiveScrollbarLetter(itemLetters, activeIndex = 5, visibleLetters = visible))

        assertTrue(sampleAlphabetLetters(emptyList(), maxVisible = 10).isEmpty())
        assertEquals(listOf('A'), sampleAlphabetLetters(mixed, maxVisible = 1))

        assertEquals(0, computeScrubTargetIndex(xPx = -20f, widthPx = 200f, itemCount = 50))
        assertEquals(0, computeScrubTargetIndex(xPx = 0f, widthPx = 200f, itemCount = 50))
        assertEquals(49, computeScrubTargetIndex(xPx = 200f, widthPx = 200f, itemCount = 50))
        assertEquals(49, computeScrubTargetIndex(xPx = 250f, widthPx = 200f, itemCount = 50))
        assertEquals(25, computeScrubTargetIndex(xPx = 100f, widthPx = 200f, itemCount = 51))
        assertEquals(0, computeScrubTargetIndex(xPx = Float.NaN, widthPx = 200f, itemCount = 50))

        assertEquals(0, computeVerticalScrubTargetIndex(yPx = 0f, heightPx = 300f, itemLetters = itemLetters, visibleLetters = listOf('A', 'M', 'Z')))
        assertEquals(5, computeVerticalScrubTargetIndex(yPx = 299f, heightPx = 300f, itemLetters = itemLetters, visibleLetters = listOf('A', 'M', 'Z')))
    }

    @Test
    fun splashQuestLogoKeyframesMatchHtmlAnimation() {
        val start = evaluateQuestLogoMotion(0f)
        assertEquals(180f, start.dRotationDeg, 0.01f)
        assertEquals(0f, start.dTranslateY, 0.01f)
        assertEquals(0f, start.dotAlpha, 0.01f)
        assertEquals(0f, start.ringAlpha, 0.01f)

        val preDot = evaluateQuestLogoMotion(0.42f)
        assertEquals(140f, preDot.dotTranslateY, 0.01f)
        assertEquals(0f, preDot.dotAlpha, 0.01f)

        val dSettledSpin = evaluateQuestLogoMotion(0.45f)
        assertEquals(360f, dSettledSpin.dRotationDeg, 0.01f)
        assertEquals(0f, dSettledSpin.dTranslateY, 0.01f)

        val dRecoil = evaluateQuestLogoMotion(0.76f)
        assertEquals(-5f, dRecoil.dTranslateY, 0.01f)

        val peakRing = evaluateQuestLogoMotion(0.74f)
        assertEquals(1.0f, peakRing.ringScale, 0.01f)
        assertEquals(0.7f, peakRing.ringAlpha, 0.01f)
        assertEquals(-10f, peakRing.dotTranslateY, 0.01f)
        assertEquals(1.16f, peakRing.dotScale, 0.01f)

        val end = evaluateQuestLogoMotion(1f)
        assertEquals(360f, end.dRotationDeg, 0.01f)
        assertEquals(0f, end.dTranslateY, 0.01f)
        assertEquals(0f, end.dotTranslateY, 0.01f)
        assertEquals(1f, end.dotScale, 0.01f)
        assertEquals(1f, end.dotAlpha, 0.01f)
        assertEquals(2.2f, end.ringScale, 0.01f)
        assertEquals(0f, end.ringAlpha, 0.01f)
    }

    @Test
    fun loadingQuestLogoLoopKeyframesAndHomeModeSwitchStateBehaveCorrectly() {
        val start = evaluateQuestLogoLoopMotion(0f)
        assertEquals(180f, start.dRotationDeg, 0.01f)
        assertEquals(0f, start.dTranslateY, 0.01f)
        assertEquals(135f, start.dotTranslateY, 0.01f)
        assertEquals(0f, start.dotAlpha, 0.01f)
        assertEquals(0f, start.ringAlpha, 0.01f)

        val dSettled = evaluateQuestLogoLoopMotion(0.32f)
        assertEquals(360f, dSettled.dRotationDeg, 0.01f)
        assertEquals(0f, dSettled.dTranslateY, 0.01f)

        val dotImpact = evaluateQuestLogoLoopMotion(0.48f)
        assertEquals(-8f, dotImpact.dotTranslateY, 0.01f)
        assertEquals(1.12f, dotImpact.dotScale, 0.01f)
        assertEquals(1f, dotImpact.dotAlpha, 0.01f)

        val peakRing = evaluateQuestLogoLoopMotion(0.50f)
        assertEquals(1.0f, peakRing.ringScale, 0.01f)
        assertEquals(0.65f, peakRing.ringAlpha, 0.01f)

        val holdStart = evaluateQuestLogoLoopMotion(0.65f)
        assertEquals(360f, holdStart.dRotationDeg, 0.01f)
        assertEquals(0f, holdStart.dotTranslateY, 0.01f)
        assertEquals(1f, holdStart.dotAlpha, 0.01f)

        val end = evaluateQuestLogoLoopMotion(1f)
        assertEquals(540f, end.dRotationDeg, 0.01f)
        assertEquals(0f, end.dTranslateY, 0.01f)
        assertEquals(135f, end.dotTranslateY, 0.01f)
        assertEquals(0f, end.dotAlpha, 0.01f)
        assertEquals(2.1f, end.ringScale, 0.01f)
        assertEquals(0f, end.ringAlpha, 0.01f)

        val feedState = MusicHomeFeedState()
        assertFalse(feedState.shouldShowModeSwitchLoading(HomeFeedMode.LOCAL))
        assertTrue(feedState.shouldShowModeSwitchLoading(HomeFeedMode.MIXED))
        assertTrue(feedState.shouldShowModeSwitchLoading(HomeFeedMode.ONLINE))

        feedState.youtubeSettled = true
        feedState.busy = false
        assertFalse(feedState.shouldShowModeSwitchLoading(HomeFeedMode.MIXED))
        assertFalse(feedState.shouldShowModeSwitchLoading(HomeFeedMode.ONLINE))

        feedState.busy = true
        assertTrue(feedState.shouldShowModeSwitchLoading(HomeFeedMode.MIXED))
        assertFalse(feedState.shouldShowModeSwitchLoading(HomeFeedMode.LOCAL))
    }

    @Test
    fun collapsedNavLeftButtonShowsPreviousVisitedTabAndBookSlicesCurveSmoothly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        assertNull(vm.uiState.value.previousNavTab)

        vm.recordActiveNavTab(PrimaryNavTab.HOME)
        assertNull(vm.uiState.value.previousNavTab)
        assertEquals(PrimaryNavTab.LIBRARY, resolveCollapsedLeftNavTab(PrimaryNavTab.HOME, vm.uiState.value.previousNavTab))

        vm.recordActiveNavTab(PrimaryNavTab.LIBRARY)
        assertEquals(PrimaryNavTab.HOME, vm.uiState.value.previousNavTab)
        assertEquals(PrimaryNavTab.HOME, resolveCollapsedLeftNavTab(PrimaryNavTab.LIBRARY, vm.uiState.value.previousNavTab))

        vm.recordActiveNavTab(PrimaryNavTab.SETTINGS)
        assertEquals(PrimaryNavTab.LIBRARY, vm.uiState.value.previousNavTab)
        assertEquals(PrimaryNavTab.LIBRARY, resolveCollapsedLeftNavTab(PrimaryNavTab.SETTINGS, vm.uiState.value.previousNavTab))

        vm.recordActiveNavTab(PrimaryNavTab.LIBRARY)
        assertEquals(PrimaryNavTab.SETTINGS, vm.uiState.value.previousNavTab)
        assertEquals(PrimaryNavTab.SETTINGS, resolveCollapsedLeftNavTab(PrimaryNavTab.LIBRARY, vm.uiState.value.previousNavTab))

        val waveState = XmbWaveState()
        assertTrue(waveState.splashBoostActive)
        waveState.splashBoostActive = false
        assertFalse(waveState.splashBoostActive)
    }

    @Test
    fun splashWaveSyncAcceleratesWithPulseAndDeceleratesAfterSplash() {
        val earlyPulse = evaluateSplashWavePulse(0.10f)
        val midPulse = evaluateSplashWavePulse(0.50f)
        val launchPeak = evaluateSplashWavePulse(0.74f)
        val settledPulse = evaluateSplashWavePulse(1.0f)

        assertTrue("Splash wave pulse should surge toward dot launch", launchPeak > midPulse)
        assertTrue("Launch burst should exceed idle start", launchPeak > earlyPulse)
        assertTrue("End of splash sequence stays smoothly damped >= 0", settledPulse >= 0f)

        val idleFactor = computeTargetSplashWaveFactor(splashBoostActive = false, splashPulse = 1.0f)
        assertEquals(0f, idleFactor, 0.0001f)

        val holdFactorLow = computeTargetSplashWaveFactor(splashBoostActive = true, splashPulse = 0.25f)
        val holdFactorPeak = computeTargetSplashWaveFactor(splashBoostActive = true, splashPulse = 1.0f)
        assertTrue("Splash boost must accelerate background waves", holdFactorLow > 0.7f)
        assertTrue("Higher splash pulse must increase wave velocity", holdFactorPeak > holdFactorLow)
    }

    @Test
    fun eqAndAutoEqDefaultOffAcrossModelsAndViewModel() {
        val defaultSettings = UserSettings()
        assertFalse(defaultSettings.autoSwitchEqByDevice)
        assertFalse(defaultSettings.graphicEqEnabled)
        assertFalse(defaultSettings.toneEnabled)
        assertEquals(0f, defaultSettings.bassDb, 0.0001f)
        assertEquals(0f, defaultSettings.trebleDb, 0.0001f)
        assertTrue(defaultSettings.graphicEqBandsDb.all { it == 0f })

        val defaultBinding = DeviceEqBinding(presetName = "Test", apoText = "")
        assertFalse(defaultBinding.enabled)

        val defaultUi = DazzitUiState()
        assertFalse(defaultUi.eqEnabled)
        assertNull(
            DspChainComposer.composeEffectivePreset(
                peqEnabled = defaultUi.eqEnabled,
                peqPreset = defaultUi.eqPreset,
                extras = DspToneAndGraphicState(
                    graphicEqEnabled = defaultSettings.graphicEqEnabled,
                    graphicEqBandsDb = defaultSettings.graphicEqBandsDb,
                    toneEnabled = defaultSettings.toneEnabled,
                    bassDb = defaultSettings.bassDb,
                    trebleDb = defaultSettings.trebleDb,
                ),
            ),
        )

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        val st = vm.uiState.value
        assertFalse(st.eqEnabled)
        assertFalse(st.settings.autoSwitchEqByDevice)
        assertFalse(st.settings.graphicEqEnabled)
        assertFalse(st.settings.toneEnabled)
    }

    @Test
    fun scrollbarPrioritizesEnglishAtoZ() {
        // Scrollbar strictly prioritizes English A..Z even with many leading/trailing non-English chars
        val mixedLetters = listOf('#', 'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M', 'N', 'O', 'P', 'Q', 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z', 'あ', 'か', 'さ', 'た', '나', '다', 'Ω')
        val visible = sampleAlphabetLetters(mixedLetters, maxVisible = 26)
        assertEquals(26, visible.size)
        assertEquals('A', visible.first())
        assertTrue(('A'..'Z').all { it in visible })

        // Active trailing non-English character highlights the last scrollbar character instead of null
        val activeIdx = mixedLetters.lastIndex // 'Ω' (not in visible)
        assertEquals('Z', resolveActiveScrollbarLetter(mixedLetters, activeIdx, visible))
    }

    @Test
    fun peerTrackAnalysisXmbTelemetrySha256AndInsecureStorageNoticeWorkAccurately() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val peerTrack = LibraryTrack(
            id = "peer:SenderPhone:1",
            title = "Direct Peer PCM",
            artist = "Miles Davis",
            album = "Kind of Blue · Wi-Fi LAN",
            codec = LocalCodec.FLAC,
            format = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2),
            durationMs = 180_000L,
            bitrateKbps = 4608,
        )

        val report = AudioAnalysisEngine.analyzeFlacGenuineness(ctx, peerTrack)
        assertFalse(report.isGenuineFlac)
        assertEquals("Native PCM Peer Stream (BPA1)", report.verdict)
        assertEquals(4608, report.rawPcmKbps)

        val nodes = XmbAudioPipelineTelemetry.buildNodes(DazzitUiState(activeTrack = peerTrack))
        assertEquals("PCM 24/96k", nodes.first().stageDetail)
        assertTrue(nodes.first().secondaryDetail.contains("BPA1 Native PCM"))

        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
            MetadataAndArtResolver.sha256Hex("hello"),
        )

        val insecureStore = object : InnerTubeSessionStore {
            override val isSecureStorageAvailable: Boolean = false
            override fun loadSession(): InnerTubeSession? = null
            override fun saveSession(session: InnerTubeSession): Boolean = false
            override fun clearSession() = Unit
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val login = MusicLogin(
                scope = scope,
                store = insecureStore,
                profileFetcher = {
                    InnerTubeAccountProfile(accountName = "Test")
                },
            )
            assertTrue(login.completeCookieSignIn("SAPISID=abc123; SID=xyz987"))
            assertNotNull(login.error)
            assertTrue(login.error!!.contains("session only", ignoreCase = true))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun audioTagWriterStreamsFilePatchesAcrossFlacMp3AndWavCleanly() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val dir = java.io.File(ctx.cacheDir, "tag_stream_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            val lrc1 = "[00:01.00]Old lyric"
            val lrc2 = "[00:02.00]Updated lyric line"

            // 1. FLAC with existing SYNCEDLYRICS comment must cleanly replace synced lyrics without keeping stale tag
            val streamInfoPayload = ByteArray(34)
            val rawFlac = "fLaC".toByteArray(Charsets.ISO_8859_1) +
                byteArrayOf(0x80.toByte(), 0x00, 0x00, 34) +
                streamInfoPayload +
                byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x01, 0x02)
            val prePatchedFlac = AudioTagWriter.patchAudioBytesByHeader(
                original = rawFlac,
                title = "Initial",
                artist = "Artist",
                album = "Album",
                coverBytes = null,
                lyricsText = lrc1,
            )!!
            val flacFile = java.io.File(dir, "track.flac").apply { writeBytes(prePatchedFlac) }

            val flacRes = kotlinx.coroutines.runBlocking {
                AudioTagWriter.writeEmbeddedAttributes(
                    context = ctx,
                    audioUri = Uri.fromFile(flacFile),
                    title = "Updated",
                    lyricsText = lrc2,
                )
            }
            assertTrue(flacRes.succeeded)
            assertTrue(flacRes.writtenEmbedded)
            val flacLyrics = flacFile.inputStream().use {
                LyricsResolver.extractEmbeddedLyricsFromStream(it)
            }
            assertNotNull(flacLyrics)
            assertTrue(flacLyrics!!.isSynced)
            assertEquals("Updated lyric line", flacLyrics.lines.single().text)

            // 2. MP3 with ID3v2.4 header + Data Length Indicator flag + UTF-8 (0x03) TIT2 frame
            val tit2Utf8 = byteArrayOf(0x03) + "Old Title v2.4".toByteArray(Charsets.UTF_8)
            val dliAndPayload = byteArrayOf(0, 0, 0, tit2Utf8.size.toByte()) + tit2Utf8
            val frameHdr = "TIT2".toByteArray(Charsets.ISO_8859_1) +
                byteArrayOf(0, 0, 0, dliAndPayload.size.toByte(), 0x00, 0x01) // flags bit 0 = DLI
            val v24Size = frameHdr.size + dliAndPayload.size
            val id3v24Stub = "ID3".toByteArray(Charsets.ISO_8859_1) +
                byteArrayOf(4, 0, 0, ((v24Size ushr 21) and 0x7F).toByte(), ((v24Size ushr 14) and 0x7F).toByte(), ((v24Size ushr 7) and 0x7F).toByte(), (v24Size and 0x7F).toByte()) +
                frameHdr + dliAndPayload +
                byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00) + ByteArray(24)
            val mp3File = java.io.File(dir, "track.mp3").apply { writeBytes(id3v24Stub) }
            val mp3Res = kotlinx.coroutines.runBlocking {
                AudioTagWriter.writeEmbeddedAttributes(
                    context = ctx,
                    audioUri = Uri.fromFile(mp3File),
                    lyricsText = lrc2,
                )
            }
            assertTrue(mp3Res.succeeded)
            val mp3Bytes = mp3File.readBytes()
            val expectedUtf16 = "Old Title v2.4".toByteArray(Charsets.UTF_16LE)
            val hasUtf16Title = (0..(mp3Bytes.size - expectedUtf16.size)).any { off ->
                mp3Bytes.copyOfRange(off, off + expectedUtf16.size).contentEquals(expectedUtf16)
            }
            assertTrue("Normalized ID3v2.3 UTF-16LE TIT2 title should be preserved", hasUtf16Title)
            val mp3Lyrics = mp3File.inputStream().use {
                LyricsResolver.extractEmbeddedLyricsFromStream(it)
            }
            assertNotNull(mp3Lyrics)
            assertEquals("Updated lyric line", mp3Lyrics!!.lines.single().text)

            // 3. WAV streaming patch updates RIFF payload size accurately
            val fmtChunk = "fmt ".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(16, 0, 0, 0) + ByteArray(16)
            val waveBody = "WAVE".toByteArray(Charsets.ISO_8859_1) + fmtChunk
            val rawWav = "RIFF".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(waveBody.size.toByte(), 0, 0, 0) + waveBody
            val wavFile = java.io.File(dir, "track.wav").apply { writeBytes(rawWav) }
            val wavRes = kotlinx.coroutines.runBlocking {
                AudioTagWriter.writeEmbeddedAttributes(
                    context = ctx,
                    audioUri = Uri.fromFile(wavFile),
                    title = "Wav Title",
                    lyricsText = lrc2,
                )
            }
            assertTrue(wavRes.succeeded)
            val wavBytes = wavFile.readBytes()
            val declaredRiffPayload = java.nio.ByteBuffer.wrap(wavBytes, 4, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            assertEquals((wavBytes.size - 8).toLong(), declaredRiffPayload)
            val wavLyrics = wavFile.inputStream().use {
                LyricsResolver.extractEmbeddedLyricsFromStream(it)
            }
            assertNotNull(wavLyrics)
            assertEquals("Updated lyric line", wavLyrics!!.lines.single().text)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun usbAoaMultiplexedStreamHandlesBpSizedControlMessageAndTracksPcm() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val tracks = java.util.concurrent.CopyOnWriteArrayList<Bpa1IncomingTrack>()
        val disconnected = java.util.concurrent.CountDownLatch(1)
        val receivedTrackLatch = java.util.concurrent.CountDownLatch(1)
        val framesLatch = java.util.concurrent.CountDownLatch(1)

        val server = Bpa1ReceiverServer(
            context = ctx,
            deviceDisplayName = "AoaReceiver",
            listener = object : Bpa1ReceiverServer.Listener {
                override fun onTrackStart(
                    track: Bpa1IncomingTrack,
                    peerName: String,
                    transport: Bpa1TransportMode,
                ) {
                    tracks += track
                    receivedTrackLatch.countDown()
                }
                override fun onAudioFrame(
                    rawFrameBytes: ByteArray,
                    decoded: Bpa1Protocol.DecodedAudioFrame,
                ) {
                    framesLatch.countDown()
                }
                override fun onTrackEnd() = Unit
                override fun onPause() = Unit
                override fun onResume() = Unit
                override fun onFlush() = Unit
                override fun onStop() = Unit
                override fun onPeerDisconnected(reason: String?) {
                    disconnected.countDown()
                }
                override fun queryBufferReport(): Bpa1Protocol.ControlMessage.BufferReport? = null
            },
        )
        server.setPairingTokenForTesting("556677")
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { ss ->
            val client = java.net.Socket("127.0.0.1", ss.localPort)
            val peerSide = ss.accept()
            val worker = Thread {
                server.processMultiplexedStream(
                    input = peerSide.getInputStream(),
                    output = peerSide.getOutputStream(),
                    accessoryLabel = "Test USB Peer",
                    isActive = { !peerSide.isClosed },
                )
            }.apply {
                isDaemon = true
                start()
            }
            try {
                client.use { sock ->
                    sock.soTimeout = 3000
                    val out = sock.getOutputStream()
                    val inn = sock.getInputStream()
                    // Send Hello first
                    out.write(
                        Bpa1Protocol.ControlMessage.encode(
                            Bpa1Protocol.ControlMessage.Hello(
                                pairingToken = "556677",
                                peerName = "UsbSender",
                            ),
                        ),
                    )
                    out.flush()
                    val ack = Bpa1Protocol.ControlMessage.readFramed(inn) as Bpa1Protocol.ControlMessage.HelloAck
                    assertTrue(ack.accepted)

                    // Send a ControlMessage whose 2-byte big-endian bytes equal 'B','P' (len LE = 0x5042 = 20546 bytes).
                    // Payload starts with Error(typeId=0x0A), so bytes 2..3 are [0x0A, ...], NOT "A1".
                    val padLen = 0x5042 - 3 // typeId(1) + strLen(2) = 3
                    val errMsg = "E".repeat(padLen)
                    out.write(
                        Bpa1Protocol.ControlMessage.encode(
                            Bpa1Protocol.ControlMessage.Error(errMsg),
                        ),
                    )
                    // Immediately follow with TrackStart + BPA1 audio frame on the same multiplexed stream
                    out.write(
                        Bpa1Protocol.ControlMessage.encode(
                            Bpa1Protocol.ControlMessage.TrackStart(
                                format = AudioFormat(48_000, 16, 2),
                                durationMs = 10_000L,
                                startingSequence = 1u,
                                title = "AOA Track",
                                artist = "Sender",
                                album = "USB",
                            ),
                        ),
                    )
                    val samples = IntArray(8) { PcmPacker.justify(it * 100, 16) }
                    val payload = PcmPacker.pack(samples, 2)!!
                    out.write(Bpa1Protocol.Bpa1Header(48_000, 16, 2, payload.size, 1u).encode())
                    out.write(payload)
                    out.flush()

                    assertTrue(receivedTrackLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
                    assertTrue(framesLatch.await(3, java.util.concurrent.TimeUnit.SECONDS))
                }
                assertEquals("AOA Track", tracks.single().title)
                assertTrue(disconnected.await(3, java.util.concurrent.TimeUnit.SECONDS))
                worker.join(2000)
            } finally {
                runCatching { peerSide.close() }
                server.stop()
            }
        }
    }

    @Test
    fun dazzitViewModelInitializesOnMainThreadSafely() {
        val application = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = app.dazzit.player.ui.DazzitViewModel(application)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertNotNull(vm.uiState.value)
        assertNotNull(vm.musicLogin)
        assertNotNull(vm.muzoConnect)
    }

    @Test
    fun mainActivityLaunchesAndComposesWithoutCrash() {
        val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java)
            .create()
            .start()
            .resume()
        val activity = controller.get()
        assertNotNull(activity)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        controller.pause().stop().destroy()
    }

    @Test
    fun vinylTonearmGeometryAndRobolectricCompositionWorkAcrossPlayAndPause() {
        // 1. Target angles: parked right when paused, exact outer lead-in groove -> inner run-out groove when playing
        val midAngle = (VINYL_ARM_ANGLE_OUTER + VINYL_ARM_ANGLE_INNER) * 0.5f
        assertEquals(VINYL_ARM_ANGLE_PARKED, vinylTonearmTargetAngleDeg(isPlaying = false, progress = 0.6f), 0.01f)
        assertEquals(VINYL_ARM_ANGLE_OUTER, vinylTonearmTargetAngleDeg(isPlaying = true, progress = 0f), 0.01f)
        assertEquals(midAngle, vinylTonearmTargetAngleDeg(isPlaying = true, progress = 0.5f), 0.01f)
        assertEquals(VINYL_ARM_ANGLE_INNER, vinylTonearmTargetAngleDeg(isPlaying = true, progress = 1f), 0.01f)

        // 2. Progress mapping & park zone threshold
        assertEquals(0f, vinylGrooveProgressFromAngle(VINYL_ARM_ANGLE_OUTER), 0.001f)
        assertEquals(0.5f, vinylGrooveProgressFromAngle(midAngle), 0.001f)
        assertEquals(1f, vinylGrooveProgressFromAngle(VINYL_ARM_ANGLE_INNER), 0.001f)
        assertTrue(isVinylTonearmParkedAngle(VINYL_ARM_ANGLE_PARKED))
        assertFalse(isVinylTonearmParkedAngle(VINYL_ARM_PAUSE_THRESHOLD))
        assertFalse(isVinylTonearmParkedAngle(VINYL_ARM_ANGLE_OUTER))

        // 3. Pivot-to-stylus roundtrip: angle computed from stylus position matches original angle
        val pivot = androidx.compose.ui.geometry.Offset(90f, 524f)
        val platterRadius = 200f
        listOf(VINYL_ARM_ANGLE_PARKED, VINYL_ARM_ANGLE_OUTER, midAngle, VINYL_ARM_ANGLE_INNER).forEach { expectedDeg ->
            val tip = vinylStylusPositionOffset(pivot, platterRadius, expectedDeg)
            val measuredDeg = vinylAngleFromPivotOffset(tip.x - pivot.x, tip.y - pivot.y)
            assertEquals("Round-trip angle mismatch at $expectedDeg", expectedDeg, measuredDeg, 0.25f)
        }

        // 4. Stylus lands precisely on outer lead-in groove (183.5), inner run-out groove (90.0), and parks clear off platter (220.0)
        val platterCenter = androidx.compose.ui.geometry.Offset(
            x = pivot.x + 0.54f * platterRadius,
            y = pivot.y - 1.12f * platterRadius,
        )
        val outerTip = vinylStylusPositionOffset(pivot, platterRadius, VINYL_ARM_ANGLE_OUTER)
        val innerTip = vinylStylusPositionOffset(pivot, platterRadius, VINYL_ARM_ANGLE_INNER)
        val parkedTip = vinylStylusPositionOffset(pivot, platterRadius, VINYL_ARM_ANGLE_PARKED)
        val outerR = kotlin.math.hypot(outerTip.x - platterCenter.x, outerTip.y - platterCenter.y)
        val innerR = kotlin.math.hypot(innerTip.x - platterCenter.x, innerTip.y - platterCenter.y)
        val parkedR = kotlin.math.hypot(parkedTip.x - platterCenter.x, parkedTip.y - platterCenter.y)
        assertEquals("Outer stylus must land precisely on outer lead-in groove edge", 183.5f, outerR, 0.5f)
        assertEquals("Inner stylus must land precisely on inner run-out groove", 90.0f, innerR, 0.5f)
        assertEquals("Parked stylus must sit clear off the platter at 220", 220.0f, parkedR, 0.5f)

        // 5. Robolectric Compose composition test across both playing (dark) and paused (light) states
        val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = controller.get()
        val sampleTrack = LibraryTrack(
            id = "vinyl-test-1",
            title = "Midnight Frequency",
            artist = "Kensuke Ushio",
            album = "Resonant Signals",
            codec = LocalCodec.FLAC,
            format = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2),
            durationMs = 258_000L,
            bitrateKbps = 3352,
        )
        listOf(true to true, false to false).forEach { (dark, playing) ->
            val composeView = androidx.compose.ui.platform.ComposeView(activity)
            activity.setContentView(composeView)
            composeView.setContent {
                DazzitTheme(darkTheme = dark) {
                    ProvideDazzitAdaptive {
                        VinylNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = sampleTrack,
                                isPlaying = playing,
                                positionMs = 161_000L,
                                durationMs = 258_000L,
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                        )
                    }
                }
            }
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            assertNotNull(composeView.parent)
        }
        controller.pause().stop().destroy()
    }

    private fun awaitViewModelStartup(vm: DazzitViewModel, timeoutMs: Long = 3_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!vm.uiState.value.isStartupReady && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(16L, java.util.concurrent.TimeUnit.MILLISECONDS)
            Thread.sleep(10L)
        }
    }

    private fun allSemanticsNodes(composeView: ComposeView, advanceMs: Long = 48L): List<SemanticsNode> {
        val frameStep = (advanceMs / 2L).coerceAtLeast(24L)
        repeat(2) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            org.robolectric.shadows.ShadowLooper.idleMainLooper(frameStep, java.util.concurrent.TimeUnit.MILLISECONDS)
            composeView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(3200, android.view.View.MeasureSpec.EXACTLY),
            )
            composeView.layout(0, 0, 1080, 3200)
        }
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(24L, java.util.concurrent.TimeUnit.MILLISECONDS)
        val root = composeView.getChildAt(0) as? ViewRootForTest ?: return emptyList()
        val out = mutableListOf<SemanticsNode>()
        val queue = ArrayDeque<SemanticsNode>()
        queue.add(root.semanticsOwner.unmergedRootSemanticsNode)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            out.add(cur)
            queue.addAll(cur.children)
        }
        // Setting groups open on a sheet, which has a window of its own.
        org.robolectric.shadows.ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { dialog ->
            fun visit(view: android.view.View) {
                if (view is ViewRootForTest) queue.add(view.semanticsOwner.unmergedRootSemanticsNode)
                if (view is android.view.ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
            }
            dialog.window?.decorView?.let(::visit)
        }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            out.add(cur)
            queue.addAll(cur.children)
        }
        return out
    }

    private fun findByTag(composeView: ComposeView, tag: String, advanceMs: Long = 32L): SemanticsNode? {
        return allSemanticsNodes(composeView, advanceMs).firstOrNull {
            it.config.getOrNull(SemanticsProperties.TestTag) == tag
        }
    }

    /** Brings a list item below the fold into the composition. */
    private fun scrollListsTo(composeView: ComposeView, tag: String) {
        for (index in 0..8) {
            if (findByTag(composeView, tag) != null) return
            allSemanticsNodes(composeView).forEach { node ->
                val rows = node.config.getOrNull(SemanticsProperties.CollectionInfo)?.rowCount ?: return@forEach
                if (rows != 1) runCatching { node.config.getOrNull(SemanticsActions.ScrollToIndex)?.action?.invoke(index) }
            }
            org.robolectric.shadows.ShadowLooper.idleMainLooper(64L, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    private fun clickByTag(composeView: ComposeView, tag: String, afterAdvanceMs: Long = 32L): Boolean {
        val node = findByTag(composeView, tag) ?: return false
        val action = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: return false
        val invoked = action.invoke()
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(afterAdvanceMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        return invoked
    }

    private fun findLiveNodeByTag(composeView: ComposeView, tag: String): SemanticsNode? {
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        org.robolectric.shadows.ShadowLooper.idleMainLooper(32L, java.util.concurrent.TimeUnit.MILLISECONDS)
        val root = composeView.getChildAt(0) as? ViewRootForTest ?: return null
        val queue = ArrayDeque<SemanticsNode>()
        queue.add(root.semanticsOwner.unmergedRootSemanticsNode)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (cur.config.getOrNull(SemanticsProperties.TestTag) == tag) return cur
            queue.addAll(cur.children)
        }
        return null
    }

    @Test
    fun uiSoundChannelRoutingAndFourSettingsTogglesPersistAndUpdateViewModel() {
        val defaults = UserSettings()
        assertFalse(defaults.libraryUiSoundsEnabled)
        assertEquals(UiSoundOutputChannel.NOTIFICATION_SYSTEM, defaults.libraryUiSoundChannel)
        assertTrue(defaults.playerUiSoundsEnabled)
        assertEquals(UiSoundOutputChannel.MEDIA, defaults.playerUiSoundChannel)

        assertEquals(AudioAttributes.USAGE_MEDIA, UiSoundEngine.audioUsageForChannel(UiSoundOutputChannel.MEDIA))
        assertEquals(
            AudioAttributes.USAGE_NOTIFICATION,
            UiSoundEngine.audioUsageForChannel(UiSoundOutputChannel.NOTIFICATION_SYSTEM),
        )
        assertEquals(UiSoundOutputChannel.MEDIA, UiSoundOutputChannel.fromStoredName("unknown_or_blank"))
        assertEquals(
            UiSoundOutputChannel.NOTIFICATION_SYSTEM,
            UiSoundOutputChannel.fromLibraryStoredName("unknown_or_blank"),
        )

        // Library ticks obey both libraryUiSoundsEnabled and muteWhilePlaying
        assertTrue(UiSoundEngine.shouldPlayLibraryUiSound(enabled = true, isMusicPlaying = false, muteWhilePlaying = true))
        assertFalse(UiSoundEngine.shouldPlayLibraryUiSound(enabled = true, isMusicPlaying = true, muteWhilePlaying = true))
        assertTrue(UiSoundEngine.shouldPlayLibraryUiSound(enabled = true, isMusicPlaying = true, muteWhilePlaying = false))
        assertFalse(UiSoundEngine.shouldPlayLibraryUiSound(enabled = false, isMusicPlaying = false, muteWhilePlaying = false))

        // Player UI sounds obey playerUiSoundsEnabled independently even during playback
        assertTrue(UiSoundEngine.shouldPlayPlayerUiSound(enabled = true))
        assertFalse(UiSoundEngine.shouldPlayPlayerUiSound(enabled = false))

        // All 48 foley raw resources (Vinyl + Cassette + Open Reel + CD / CD Tray + seek-resist foley) must resolve cleanly
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals(48, PlayerUiSfx.entries.size)
        PlayerUiSfx.entries.forEach { sfx ->
            val typeName = app.resources.getResourceTypeName(sfx.rawResId)
            assertEquals("Expected raw resource for ${sfx.name}", "raw", typeName)
        }

        // ViewModel updates all four UI sound toggles independently and keeps legacy uiSoundsEnabled synced
        val vm = DazzitViewModel(app)
        awaitViewModelStartup(vm)
        vm.setLibraryUiSoundsEnabled(false)
        vm.setLibraryUiSoundChannel(UiSoundOutputChannel.MEDIA)
        vm.setPlayerUiSoundsEnabled(false)
        vm.setPlayerUiSoundChannel(UiSoundOutputChannel.NOTIFICATION_SYSTEM)
        val disabled = vm.uiState.value.settings
        assertFalse(disabled.libraryUiSoundsEnabled)
        assertFalse(disabled.uiSoundsEnabled)
        assertEquals(UiSoundOutputChannel.MEDIA, disabled.libraryUiSoundChannel)
        assertFalse(disabled.playerUiSoundsEnabled)
        assertEquals(UiSoundOutputChannel.NOTIFICATION_SYSTEM, disabled.playerUiSoundChannel)

        vm.setLibraryUiSoundsEnabled(true)
        vm.setLibraryUiSoundChannel(UiSoundOutputChannel.NOTIFICATION_SYSTEM)
        vm.setPlayerUiSoundsEnabled(true)
        vm.setPlayerUiSoundChannel(UiSoundOutputChannel.MEDIA)
        val restored = vm.uiState.value.settings
        assertTrue(restored.libraryUiSoundsEnabled)
        assertTrue(restored.uiSoundsEnabled)
        assertEquals(UiSoundOutputChannel.NOTIFICATION_SYSTEM, restored.libraryUiSoundChannel)
        assertTrue(restored.playerUiSoundsEnabled)
        assertEquals(UiSoundOutputChannel.MEDIA, restored.playerUiSoundChannel)
    }

    @Test
    fun settingsScreenRendersAndTogglesLibraryAndPlayerUiSoundControls() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()

        fun runSettingsPass(
            initialCategory: SettingsCategory,
            assertions: (ComposeView, () -> UserSettings) -> Unit,
        ) {
            var currentSettings by mutableStateOf(
                UserSettings(
                    lastSettingsCategory = initialCategory,
                    animationsEnabled = false,
                ),
            )
            val composeView = ComposeView(activity)
            activity.setContentView(composeView)
            composeView.setContent {
                DazzitTheme(
                    darkTheme = true,
                    motionConfig = DazzitMotionConfig(enabled = false),
                ) {
                    ProvideDazzitAdaptive {
                        SettingsScreen(
                            uiState = DazzitUiState(settings = currentSettings),
                            onNavigateTab = {},
                            onOpenNowPlaying = {},
                            onAddFiles = {},
                            onSelectLibraryTheme = {},
                            onSelectDefaultLibraryStyle = {},
                            onSelectSeekbarStyle = {},
                            onSelectPlaySwipeUp = {},
                            onSelectPlaySwipeDown = {},
                            onSelectModeSwipeLeft = {},
                            onSelectModeSwipeRight = {},
                            onSetControlsFadeSeconds = {},
                            onSetFadeSeekbar = {},
                            onSetFadeBottomButtons = {},
                            onSetFadeTopButtons = {},
                            onSetFadeActionDock = {},
                            onSetTextFadeSeconds = {},
                            onSetHudFadeSeconds = {},
                            onSetFadeGhostOpacity = {},
                            onSetShowRemainingTime = {},
                            onSetShowArtworkWaveOverlay = {},
                            onSetPlayerNavButtonTarget = {},
                            onSelectSettingsCategory = { cat ->
                                currentSettings = currentSettings.copy(lastSettingsCategory = cat)
                            },
                            onSetAnimationsEnabled = {},
                            onSetAnimationSpeed = {},
                            onSetHideStatusBar = {},
                            onSetLibraryScrollMode = {},
                            onSetAutoPlayOnLibrarySelect = {},
                            onSetRescanInterval = { _, _ -> },
                            onAddFolder = {},
                            onScanLibrary = {},
                            onScanAllStorage = {},
                            onRemoveFolder = {},
                            onSetSmartTransitions = {},
                            onSetSmartDjVoice = {},
                            onSetMergeListeningStats = {},
                            onToggleDarkTheme = {},
                            onSetUiSoundsEnabled = { enabled ->
                                currentSettings = currentSettings.copy(
                                    uiSoundsEnabled = enabled,
                                    libraryUiSoundsEnabled = enabled,
                                )
                            },
                            onSetInterfaceSoundsEnabled = { enabled ->
                                currentSettings = currentSettings.copy(interfaceSoundsEnabled = enabled)
                            },
                            onSetLibraryUiSoundChannel = { ch ->
                                currentSettings = currentSettings.copy(libraryUiSoundChannel = ch)
                            },
                            onSetPlayerUiSoundsEnabled = { enabled ->
                                currentSettings = currentSettings.copy(playerUiSoundsEnabled = enabled)
                            },
                            onSetPlayerUiSoundChannel = { ch ->
                                currentSettings = currentSettings.copy(playerUiSoundChannel = ch)
                            },
                            onToggleEq = {},
                            onOpenEq = {},
                            onOpenProbe = {},
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onShufflePlay = {},
                        )
                    }
                }
            }
            assertions(composeView) { currentSettings }
        }

        // 1. Library UI category: expand Library UI Sounds & verify toggle + channel chips
        runSettingsPass(SettingsCategory.LIBRARY_UI) { composeView, getSettings ->
            assertTrue(clickByTag(composeView, "settings_group_ui_sounds"))
            assertNotNull(findByTag(composeView, "settings_ui_sounds_toggle"))
            assertTrue(clickByTag(composeView, "settings_library_ui_sound_channel_media"))
            assertEquals(UiSoundOutputChannel.MEDIA, getSettings().libraryUiSoundChannel)
            assertFalse(getSettings().libraryUiSoundsEnabled)
            assertTrue(clickByTag(composeView, "settings_ui_sounds_toggle"))
            assertTrue(getSettings().libraryUiSoundsEnabled)
            assertTrue(clickByTag(composeView, "settings_ui_sounds_toggle"))
            assertFalse(getSettings().libraryUiSoundsEnabled)
            assertTrue(getSettings().playerUiSoundsEnabled)
            assertFalse(getSettings().interfaceSoundsEnabled)
        }

        // 2. Player UI category: expand Player UI Sounds & verify toggle + channel chips
        runSettingsPass(SettingsCategory.PLAYER_UI) { composeView, getSettings ->
            assertFalse(getSettings().interfaceSoundsEnabled)
            assertTrue(clickByTag(composeView, "settings_interface_sounds_toggle"))
            assertTrue(getSettings().interfaceSoundsEnabled)
            assertTrue(clickByTag(composeView, "settings_group_player_ui_sounds"))
            assertNotNull(findByTag(composeView, "settings_player_ui_sounds_toggle"))
            assertTrue(clickByTag(composeView, "settings_player_ui_sound_channel_notification_system"))
            assertEquals(UiSoundOutputChannel.NOTIFICATION_SYSTEM, getSettings().playerUiSoundChannel)
            assertTrue(clickByTag(composeView, "settings_player_ui_sounds_toggle"))
            assertFalse(getSettings().playerUiSoundsEnabled)
        }

        controller.pause().stop().destroy()
    }

    @Test
    fun cassetteMechanicalHelpersAndWalkmanUiEmitCorrectFoleySfx() {
        // 1. Pure mechanical helpers
        assertEquals(CassetteSeekMode.NONE, cassetteSeekModeFor(0, 10_000L, 100_000L))
        assertEquals(CassetteSeekMode.FF, cassetteSeekModeFor(1, 10_000L, 100_000L))
        assertEquals(CassetteSeekMode.REW, cassetteSeekModeFor(-1, 10_000L, 100_000L))
        assertEquals(CassetteSeekMode.STRAIN_FF, cassetteSeekModeFor(1, 100_000L, 100_000L))
        assertEquals(CassetteSeekMode.STRAIN_REW, cassetteSeekModeFor(-1, 0L, 100_000L))

        val (startSupply, startTakeUp) = cassetteSpoolRadiiFraction(0f)
        assertEquals(1f, startSupply, 0.001f)
        assertEquals(0f, startTakeUp, 0.001f)
        val (endSupply, endTakeUp) = cassetteSpoolRadiiFraction(1f)
        assertEquals(0f, endSupply, 0.001f)
        assertEquals(1f, endTakeUp, 0.001f)

        // 2. Robolectric Compose test for Cassette Walkman UI + foley SFX cues
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        val sampleTrack = LibraryTrack(
            id = "cassette-test-1",
            title = "Chrome Bias",
            artist = "Test Artist",
            album = "Type IV Metal",
            codec = LocalCodec.FLAC,
            format = AudioFormat(sampleRate = 48_000, bitDepth = 24, channels = 2),
            durationMs = 200_000L,
            bitrateKbps = 2304,
        )
        val emittedCassetteSfx = mutableListOf<PlayerUiSfx>()
        var toggleCount = 0

        val composeView = ComposeView(activity)
        activity.setContentView(composeView)
        composeView.setContent {
            DazzitTheme(
                darkTheme = true,
                motionConfig = DazzitMotionConfig(enabled = false),
                onPlayerUiSfx = { emittedCassetteSfx += it },
            ) {
                ProvideDazzitAdaptive {
                    CassetteNowPlayingScreen(
                        uiState = DazzitUiState(
                            activeTrack = sampleTrack,
                            isPlaying = false,
                            positionMs = 45_000L,
                            durationMs = 200_000L,
                            settings = UserSettings(animationsEnabled = false),
                        ),
                        onOpenAudioFile = {},
                        onMinimize = {},
                        onNavigateHome = {},
                        onNavigateLibrary = {},
                        onNavigateEq = {},
                        onNavigateProbe = {},
                        onNavigateSettings = {},
                        onTogglePlayPause = { toggleCount++ },
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onStopAndReset = {},
                        onRestartTrack = {},
                        onCyclePlaybackMode = {},
                        onSeekTo = {},
                        onVolumeChange = {},
                        onToggleLyrics = {},
                        onDockIndexChange = {},
                    )
                }
            }
        }

        assertNotNull(findByTag(composeView, "cassette_deck_stage"))
        assertNotNull(findByTag(composeView, "cassette_key_rew"))
        assertNotNull(findByTag(composeView, "cassette_key_play"))
        assertNotNull(findByTag(composeView, "cassette_key_ff"))
        assertNotNull(findByTag(composeView, "cassette_key_stop"))
        assertNotNull(findByTag(composeView, "cassette_key_eject"))
        assertNotNull(findByTag(composeView, "cassette_shell"))
        assertNotNull(findByTag(composeView, "cassette_door_cover"))
        assertNotNull(findByTag(composeView, "mode_flick_button"))

        // Press PLAY key -> emits CASSETTE_KEY_PLAY and invokes playback toggle
        assertTrue(clickByTag(composeView, "cassette_key_play"))
        assertTrue(emittedCassetteSfx.contains(PlayerUiSfx.CASSETTE_KEY_PLAY))
        assertEquals(1, toggleCount)

        // Press STOP key when idle -> emits CASSETTE_KEY_STOP
        emittedCassetteSfx.clear()
        assertTrue(clickByTag(composeView, "cassette_key_stop"))
        assertTrue(emittedCassetteSfx.contains(PlayerUiSfx.CASSETTE_KEY_STOP))

        // Press EJECT key -> emits CASSETTE_KEY_EJECT and unlatches door, then EJECT again latches door after 200ms close delay
        emittedCassetteSfx.clear()
        assertTrue(clickByTag(composeView, "cassette_key_eject"))
        assertTrue(emittedCassetteSfx.contains(PlayerUiSfx.CASSETTE_KEY_EJECT))
        assertTrue(emittedCassetteSfx.contains(PlayerUiSfx.CASSETTE_DOOR_UNLATCH))

        emittedCassetteSfx.clear()
        assertTrue(clickByTag(composeView, "cassette_key_eject"))
        assertTrue(emittedCassetteSfx.contains(PlayerUiSfx.CASSETTE_KEY_EJECT))
        assertTrue(emittedCassetteSfx.contains(PlayerUiSfx.CASSETTE_DOOR_LATCH))

        // 3. Also verify Vinyl turntable composes cleanly with LocalPlayerUiSfx wired
        val emittedVinylSfx = mutableListOf<PlayerUiSfx>()
        val vinylView = ComposeView(activity)
        activity.setContentView(vinylView)
        vinylView.setContent {
            DazzitTheme(
                darkTheme = true,
                motionConfig = DazzitMotionConfig(enabled = false),
                onPlayerUiSfx = { emittedVinylSfx += it },
            ) {
                ProvideDazzitAdaptive {
                    VinylNowPlayingScreen(
                        uiState = DazzitUiState(
                            activeTrack = sampleTrack,
                            isPlaying = false,
                            positionMs = 45_000L,
                            durationMs = 200_000L,
                            settings = UserSettings(animationsEnabled = false),
                        ),
                        onOpenAudioFile = {},
                        onMinimize = {},
                        onNavigateHome = {},
                        onNavigateLibrary = {},
                        onNavigateEq = {},
                        onNavigateProbe = {},
                        onNavigateSettings = {},
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onStopAndReset = {},
                        onRestartTrack = {},
                        onCyclePlaybackMode = {},
                        onSeekTo = {},
                        onVolumeChange = {},
                        onToggleLyrics = {},
                        onDockIndexChange = {},
                    )
                }
            }
        }
        assertNotNull(findByTag(vinylView, "vinyl_turntable_stage"))
        assertNotNull(findByTag(vinylView, "vinyl_disc_surface"))
        assertNotNull(findByTag(vinylView, "vinyl_tonearm_assembly"))

        controller.pause().stop().destroy()
    }

    @Test
    fun playerUiConfigsPerStyleSoundTogglesAndViewModelSyncWorkCleanly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = DazzitViewModel(app)
        val readyDeadline = System.currentTimeMillis() + 3_000L
        while (!vm.uiState.value.isStartupReady && System.currentTimeMillis() < readyDeadline) {
            Thread.sleep(15L)
        }

        // All 9 Player UI styles (incl. CD Tray, Vinyl Edge, dazu!, and dazhu)
        assertEquals(10, PlayerUiStyle.entries.size)
        assertEquals(PlayerUiStyle.CD_TRAY, PlayerUiStyle.fromStoredName("CD_TRAY"))

        // Config clamping
        assertEquals(45.0f, VinylPlayerConfig(platterRpm = 99f).clamped().platterRpm, 0.001f)
        assertEquals(1.00f, CassettePlayerConfig(windowArtOpacity = 5f).clamped().windowArtOpacity, 0.001f)
        assertEquals(1.6f, CdPlayerConfig(rainbowSheenIntensity = 9f).clamped().rainbowSheenIntensity, 0.001f)
        assertEquals(0.06f, CdTrayPlayerConfig(glassTintAlpha = 0.01f).clamped().glassTintAlpha, 0.001f)
        assertEquals(44f, DefaultPlayerConfig(artworkCornerDp = 99f).clamped().artworkCornerDp, 0.001f)
        assertEquals(360f, CoverFlowPlayerConfig(coverSizeDp = 999f).clamped().coverSizeDp, 0.001f)

        // Per-Player UI sound gating
        val base = UserSettings(playerUiSoundsEnabled = true, playerUiStyle = PlayerUiStyle.CD_TRAY)
        assertTrue(UiSoundEngine.shouldPlayPlayerUiSfxForStyle(base, PlayerUiSfx.CD_TRAY_OUT))
        val cdTrayMuted = base.copy(cdTrayPlayerConfig = CdTrayPlayerConfig(uiSoundsEnabled = false))
        assertFalse(UiSoundEngine.shouldPlayPlayerUiSfxForStyle(cdTrayMuted, PlayerUiSfx.CD_TRAY_OUT))
        val cdMuted = base.copy(
            playerUiStyle = PlayerUiStyle.CD_PLAYER,
            cdPlayerConfig = CdPlayerConfig(uiSoundsEnabled = false),
        )
        assertFalse(UiSoundEngine.shouldPlayPlayerUiSfxForStyle(cdMuted, PlayerUiSfx.CD_LID_OPEN))
        val vinylMuted = base.copy(
            playerUiStyle = PlayerUiStyle.VINYL,
            vinylPlayerConfig = VinylPlayerConfig(uiSoundsEnabled = false),
        )
        assertFalse(UiSoundEngine.shouldPlayPlayerUiSfxForStyle(vinylMuted, PlayerUiSfx.VINYL_ARM_DROP))
        val cassetteMuted = base.copy(
            playerUiStyle = PlayerUiStyle.CASSETTE,
            cassettePlayerConfig = CassettePlayerConfig(uiSoundsEnabled = false),
        )
        assertFalse(UiSoundEngine.shouldPlayPlayerUiSfxForStyle(cassetteMuted, PlayerUiSfx.CASSETTE_KEY_PLAY))
        val globalMuted = base.copy(playerUiSoundsEnabled = false)
        assertFalse(UiSoundEngine.shouldPlayPlayerUiSfxForStyle(globalMuted, PlayerUiSfx.CD_TRAY_OUT))

        // ViewModel synchronous setters and resetters for all 6 player configs
        vm.setPlayerUiStyle(PlayerUiStyle.CD_TRAY)
        assertEquals(PlayerUiStyle.CD_TRAY, vm.uiState.value.settings.playerUiStyle)

        vm.setVinylPlayerConfig(VinylPlayerConfig(fullDiscArtwork = true, disableTonearmSeekbar = true))
        assertTrue(vm.uiState.value.settings.vinylPlayerConfig.fullDiscArtwork)
        assertTrue(vm.uiState.value.settings.vinylPlayerConfig.disableTonearmSeekbar)
        vm.resetVinylPlayerConfig()
        assertFalse(vm.uiState.value.settings.vinylPlayerConfig.fullDiscArtwork)
        assertFalse(vm.uiState.value.settings.vinylPlayerConfig.disableTonearmSeekbar)

        vm.setCdPlayerConfig(CdPlayerConfig(fullDiscArtwork = true, uiSoundsEnabled = false))
        assertTrue(vm.uiState.value.settings.cdPlayerConfig.fullDiscArtwork)
        assertFalse(vm.uiState.value.settings.cdPlayerConfig.uiSoundsEnabled)
        vm.resetCdPlayerConfig()
        assertFalse(vm.uiState.value.settings.cdPlayerConfig.fullDiscArtwork)
        assertTrue(vm.uiState.value.settings.cdPlayerConfig.uiSoundsEnabled)

        vm.setCdTrayPlayerConfig(CdTrayPlayerConfig(fullDiscArtwork = true, autoPanOnTrayOpen = false))
        assertTrue(vm.uiState.value.settings.cdTrayPlayerConfig.fullDiscArtwork)
        assertFalse(vm.uiState.value.settings.cdTrayPlayerConfig.autoPanOnTrayOpen)
        vm.resetCdTrayPlayerConfig()
        assertFalse(vm.uiState.value.settings.cdTrayPlayerConfig.fullDiscArtwork)
        assertTrue(vm.uiState.value.settings.cdTrayPlayerConfig.autoPanOnTrayOpen)

        vm.setCassettePlayerConfig(CassettePlayerConfig(showMicroScrews = false, showVuMeter = false))
        assertFalse(vm.uiState.value.settings.cassettePlayerConfig.showMicroScrews)
        vm.resetCassettePlayerConfig()
        assertTrue(vm.uiState.value.settings.cassettePlayerConfig.showMicroScrews)

        vm.setDefaultPlayerConfig(DefaultPlayerConfig(showCodecBadge = false))
        assertFalse(vm.uiState.value.settings.defaultPlayerConfig.showCodecBadge)
        vm.resetDefaultPlayerConfig()
        assertTrue(vm.uiState.value.settings.defaultPlayerConfig.showCodecBadge)

        vm.setCoverFlowPlayerConfig(CoverFlowPlayerConfig(showReflection = false))
        assertFalse(vm.uiState.value.settings.coverFlowPlayerConfig.showReflection)
        vm.resetCoverFlowPlayerConfig()
        assertTrue(vm.uiState.value.settings.coverFlowPlayerConfig.showReflection)
    }

    @Test
    fun cdPlayerCdTrayVinylFullDiscAndStudioScreensRenderAndRespondToInteractions() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        val sampleTrack = LibraryTrack(
            id = "studio-test-1",
            title = "Optical Drive",
            artist = "Test Artist",
            album = "Red Book PCM",
            codec = LocalCodec.FLAC,
            format = AudioFormat(sampleRate = 44_100, bitDepth = 16, channels = 2),
            durationMs = 210_000L,
            bitrateKbps = 1411,
        )

        // 1. CD Player (Discman) UI + Full-Disc Artwork + CD SFX
        val cdSfx = mutableListOf<PlayerUiSfx>()
        val cdView = ComposeView(activity)
        activity.setContentView(cdView)
        cdView.setContent {
            DazzitTheme(
                darkTheme = true,
                motionConfig = DazzitMotionConfig(enabled = false),
                onPlayerUiSfx = { cdSfx += it },
            ) {
                ProvideDazzitAdaptive {
                    CdPlayerNowPlayingScreen(
                        uiState = DazzitUiState(
                            activeTrack = sampleTrack,
                            isPlaying = false,
                            positionMs = 30_000L,
                            durationMs = 210_000L,
                            settings = UserSettings(
                                animationsEnabled = false,
                                playerUiStyle = PlayerUiStyle.CD_PLAYER,
                                cdPlayerConfig = CdPlayerConfig(fullDiscArtwork = true),
                            ),
                        ),
                        onOpenAudioFile = {},
                        onMinimize = {},
                        onNavigateHome = {},
                        onNavigateLibrary = {},
                        onNavigateEq = {},
                        onNavigateProbe = {},
                        onNavigateSettings = {},
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onStopAndReset = {},
                        onRestartTrack = {},
                        onCyclePlaybackMode = {},
                        onSeekTo = {},
                        onVolumeChange = {},
                        onToggleLyrics = {},
                        onDockIndexChange = {},
                    )
                }
            }
        }
        assertNotNull(findByTag(cdView, "cd_discman_stage"))
        assertNotNull(findByTag(cdView, "cd_lid_cover"))
        assertNotNull(findByTag(cdView, "cd_full_disc_artwork"))
        assertTrue(clickByTag(cdView, "cd_key_play"))
        assertTrue(cdSfx.contains(PlayerUiSfx.CD_KEY_PLAY))
        cdSfx.clear()
        assertTrue(clickByTag(cdView, "cd_lid_cover"))
        assertTrue(cdSfx.contains(PlayerUiSfx.CD_LID_OPEN))

        // 2. CD Tray (Hi-Fi Deck) UI + Full-Disc Artwork + Tray Eject SFX
        val traySfx = mutableListOf<PlayerUiSfx>()
        val trayView = ComposeView(activity)
        activity.setContentView(trayView)
        trayView.setContent {
            DazzitTheme(
                darkTheme = true,
                motionConfig = DazzitMotionConfig(enabled = false),
                onPlayerUiSfx = { traySfx += it },
            ) {
                ProvideDazzitAdaptive {
                    CdTrayNowPlayingScreen(
                        uiState = DazzitUiState(
                            activeTrack = sampleTrack,
                            isPlaying = false,
                            positionMs = 30_000L,
                            durationMs = 210_000L,
                            settings = UserSettings(
                                animationsEnabled = false,
                                playerUiStyle = PlayerUiStyle.CD_TRAY,
                                cdTrayPlayerConfig = CdTrayPlayerConfig(fullDiscArtwork = true),
                            ),
                        ),
                        onOpenAudioFile = {},
                        onMinimize = {},
                        onNavigateHome = {},
                        onNavigateLibrary = {},
                        onNavigateEq = {},
                        onNavigateProbe = {},
                        onNavigateSettings = {},
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onStopAndReset = {},
                        onRestartTrack = {},
                        onCyclePlaybackMode = {},
                        onSeekTo = {},
                        onVolumeChange = {},
                        onToggleLyrics = {},
                        onDockIndexChange = {},
                    )
                }
            }
        }
        assertNotNull(findByTag(trayView, "cd_tray_deck_stage"))
        assertNotNull(findByTag(trayView, "cd_tray_carriage"))
        assertNotNull(findByTag(trayView, "cd_tray_full_disc_artwork"))
        assertTrue(clickByTag(trayView, "cd_tray_key_eject"))
        assertTrue(traySfx.contains(PlayerUiSfx.CD_TRAY_OUT))

        // 3. Vinyl Full-Disc Artwork & Disable Tonearm Seekbar
        val vinylView = ComposeView(activity)
        activity.setContentView(vinylView)
        vinylView.setContent {
            DazzitTheme(
                darkTheme = true,
                motionConfig = DazzitMotionConfig(enabled = false),
            ) {
                ProvideDazzitAdaptive {
                    VinylNowPlayingScreen(
                        uiState = DazzitUiState(
                            activeTrack = sampleTrack,
                            isPlaying = false,
                            positionMs = 40_000L,
                            durationMs = 210_000L,
                            settings = UserSettings(
                                animationsEnabled = false,
                                playerUiStyle = PlayerUiStyle.VINYL,
                                vinylPlayerConfig = VinylPlayerConfig(
                                    fullDiscArtwork = true,
                                    disableTonearmSeekbar = true,
                                ),
                            ),
                        ),
                        onOpenAudioFile = {},
                        onMinimize = {},
                        onNavigateHome = {},
                        onNavigateLibrary = {},
                        onNavigateEq = {},
                        onNavigateProbe = {},
                        onNavigateSettings = {},
                        onTogglePlayPause = {},
                        onSkipNext = {},
                        onSkipPrevious = {},
                        onStopAndReset = {},
                        onRestartTrack = {},
                        onCyclePlaybackMode = {},
                        onSeekTo = {},
                        onVolumeChange = {},
                        onToggleLyrics = {},
                        onDockIndexChange = {},
                    )
                }
            }
        }
        assertNotNull(findByTag(vinylView, "vinyl_full_disc_artwork"))
        assertNotNull(findByTag(vinylView, "vinyl_tonearm_assembly"))

        // 4. Player UI Studio Screen: live preview, style switching, Vinyl toggles
        var studioSettings by mutableStateOf(
            UserSettings(animationsEnabled = false, playerUiStyle = PlayerUiStyle.VINYL),
        )
        // Each call opens the screen afresh with whatever was chosen so far.
        fun openStudio() = ComposeView(activity).also { view ->
            activity.setContentView(view)
            view.setContent {
                DazzitTheme(
                    darkTheme = true,
                    motionConfig = DazzitMotionConfig(enabled = false),
                ) {
                    ProvideDazzitAdaptive {
                        PlayerUiStudioScreen(
                            uiState = DazzitUiState(activeTrack = sampleTrack, settings = studioSettings),
                            onBack = {},
                            onSelectPlayerUiStyle = { studioSettings = studioSettings.copy(playerUiStyle = it) },
                            onSelectSeekbarStyle = { studioSettings = studioSettings.copy(seekbarStyle = it) },
                            onSetPlayerUiSoundsEnabled = { studioSettings = studioSettings.copy(playerUiSoundsEnabled = it) },
                            onSetPlayerUiSoundChannel = { studioSettings = studioSettings.copy(playerUiSoundChannel = it) },
                            onUpdateDefaultPlayerConfig = { studioSettings = studioSettings.copy(defaultPlayerConfig = it) },
                            onResetDefaultPlayerConfig = { studioSettings = studioSettings.copy(defaultPlayerConfig = DefaultPlayerConfig()) },
                            onUpdateCoverFlowPlayerConfig = { studioSettings = studioSettings.copy(coverFlowPlayerConfig = it) },
                            onResetCoverFlowPlayerConfig = { studioSettings = studioSettings.copy(coverFlowPlayerConfig = CoverFlowPlayerConfig()) },
                            onUpdateCassettePlayerConfig = { studioSettings = studioSettings.copy(cassettePlayerConfig = it) },
                            onResetCassettePlayerConfig = { studioSettings = studioSettings.copy(cassettePlayerConfig = CassettePlayerConfig()) },
                            onUpdateVinylPlayerConfig = { studioSettings = studioSettings.copy(vinylPlayerConfig = it) },
                            onResetVinylPlayerConfig = { studioSettings = studioSettings.copy(vinylPlayerConfig = VinylPlayerConfig()) },
                            onUpdateCdPlayerConfig = { studioSettings = studioSettings.copy(cdPlayerConfig = it) },
                            onResetCdPlayerConfig = { studioSettings = studioSettings.copy(cdPlayerConfig = CdPlayerConfig()) },
                            onUpdateCdTrayPlayerConfig = { studioSettings = studioSettings.copy(cdTrayPlayerConfig = it) },
                            onResetCdTrayPlayerConfig = { studioSettings = studioSettings.copy(cdTrayPlayerConfig = CdTrayPlayerConfig()) },
                        )
                    }
                }
            }
        }
        var playerStudioView = openStudio()
        assertNotNull(findByTag(playerStudioView, "player_studio_preview"))
        assertTrue(clickByTag(playerStudioView, "vinyl_full_disc_artwork_toggle"))
        assertTrue(studioSettings.vinylPlayerConfig.fullDiscArtwork)
        assertTrue(clickByTag(playerStudioView, "vinyl_disable_tonearm_seekbar_toggle"))
        assertTrue(studioSettings.vinylPlayerConfig.disableTonearmSeekbar)
        // The tray is a variation inside CD Player, and CD Player comes back to it.
        assertNull(findByTag(playerStudioView, "player_studio_style_cd_tray"))
        assertTrue(clickByTag(playerStudioView, "player_studio_style_cd_player"))
        assertEquals(PlayerUiStyle.CD_PLAYER, studioSettings.playerUiStyle)
        playerStudioView = openStudio()
        scrollListsTo(playerStudioView, "cd_deck_variation_tray")
        assertTrue(clickByTag(playerStudioView, "cd_deck_variation_tray"))
        assertEquals(PlayerUiStyle.CD_TRAY, studioSettings.playerUiStyle)
        playerStudioView = openStudio()
        assertTrue(clickByTag(playerStudioView, "player_studio_style_vinyl"))
        assertTrue(clickByTag(playerStudioView, "player_studio_style_cd_player"))
        assertEquals(PlayerUiStyle.CD_TRAY, studioSettings.playerUiStyle)

        // 5. Library UI Studio Screen: live preview & theme switching
        var libStudioSettings by mutableStateOf(
            UserSettings(animationsEnabled = false, libraryTheme = LibraryTheme.DEFAULT),
        )
        val libStudioView = ComposeView(activity)
        activity.setContentView(libStudioView)
        libStudioView.setContent {
            DazzitTheme(
                darkTheme = true,
                motionConfig = DazzitMotionConfig(enabled = false),
            ) {
                ProvideDazzitAdaptive {
                    LibraryUiStudioScreen(
                        uiState = DazzitUiState(activeTrack = sampleTrack, settings = libStudioSettings),
                        onBack = {},
                        onSelectLibraryTheme = { libStudioSettings = libStudioSettings.copy(libraryTheme = it) },
                        onSelectDefaultLibraryStyle = { libStudioSettings = libStudioSettings.copy(defaultLibraryStyle = it) },
                        onUpdateArcConfig = { libStudioSettings = libStudioSettings.copy(arcConfig = it) },
                        onResetArcConfig = {},
                        onUpdateCardDeckConfig = { libStudioSettings = libStudioSettings.copy(cardDeckConfig = it) },
                        onResetCardDeckConfig = {},
                        onUpdateClusterConfig = { libStudioSettings = libStudioSettings.copy(clusterConfig = it) },
                        onResetClusterConfig = {},
                        onUpdateDoorFlipConfig = { libStudioSettings = libStudioSettings.copy(doorFlipConfig = it) },
                        onResetDoorFlipConfig = {},
                        onUpdateWall3DConfig = { libStudioSettings = libStudioSettings.copy(wall3DConfig = it) },
                        onResetWall3DConfig = {},
                        onUpdateCoverFlowConfig = { libStudioSettings = libStudioSettings.copy(coverFlowConfig = it) },
                        onResetCoverFlowConfig = {},
                        onSetLibraryUiSoundsEnabled = { libStudioSettings = libStudioSettings.copy(libraryUiSoundsEnabled = it) },
                        onSetLibraryUiSoundChannel = { libStudioSettings = libStudioSettings.copy(libraryUiSoundChannel = it) },
                        onSetUiSoundPreset = { libStudioSettings = libStudioSettings.copy(uiSoundPreset = it) },
                        onSetMuteUiSoundsWhilePlaying = { libStudioSettings = libStudioSettings.copy(muteUiSoundsWhilePlaying = it) },
                    )
                }
            }
        }
        assertNotNull(findByTag(libStudioView, "library_studio_preview"))
        assertTrue(clickByTag(libStudioView, "library_studio_theme_wall_3d"))
        assertEquals(LibraryTheme.WALL_3D, libStudioSettings.libraryTheme)

        // 6. SettingsScreen exposes Player UI Studio & Library UI Studio entry buttons
        var openedPlayerStudio = 0
        var openedLibraryStudio = 0
        fun verifySettingsButton(category: SettingsCategory, tag: String) {
            val sv = ComposeView(activity)
            activity.setContentView(sv)
            sv.setContent {
                DazzitTheme(darkTheme = true, motionConfig = DazzitMotionConfig(enabled = false)) {
                    ProvideDazzitAdaptive {
                        SettingsScreen(
                            uiState = DazzitUiState(settings = UserSettings(lastSettingsCategory = category, animationsEnabled = false)),
                            onNavigateTab = {},
                            onOpenNowPlaying = {},
                            onAddFiles = {},
                            onSelectLibraryTheme = {},
                            onSelectDefaultLibraryStyle = {},
                            onSelectSeekbarStyle = {},
                            onSelectPlaySwipeUp = {},
                            onSelectPlaySwipeDown = {},
                            onSelectModeSwipeLeft = {},
                            onSelectModeSwipeRight = {},
                            onSetControlsFadeSeconds = {},
                            onSetFadeSeekbar = {},
                            onSetFadeBottomButtons = {},
                            onSetFadeTopButtons = {},
                            onSetFadeActionDock = {},
                            onSetTextFadeSeconds = {},
                            onSetHudFadeSeconds = {},
                            onSetFadeGhostOpacity = {},
                            onSetShowRemainingTime = {},
                            onSetShowArtworkWaveOverlay = {},
                            onSetPlayerNavButtonTarget = {},
                            onSelectSettingsCategory = {},
                            onSetAnimationsEnabled = {},
                            onSetAnimationSpeed = {},
                            onSetHideStatusBar = {},
                            onSetLibraryScrollMode = {},
                            onSetAutoPlayOnLibrarySelect = {},
                            onSetRescanInterval = { _, _ -> },
                            onAddFolder = {},
                            onScanLibrary = {},
                            onScanAllStorage = {},
                            onRemoveFolder = {},
                            onSetSmartTransitions = {},
                            onSetSmartDjVoice = {},
                            onSetMergeListeningStats = {},
                            onToggleDarkTheme = {},
                            onToggleEq = {},
                            onOpenEq = {},
                            onOpenProbe = {},
                            onOpenPlayerUiStudio = { openedPlayerStudio++ },
                            onOpenLibraryUiStudio = { openedLibraryStudio++ },
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = {},
                            onShufflePlay = {},
                        )
                    }
                }
            }
            assertTrue(clickByTag(sv, tag))
        }
        verifySettingsButton(SettingsCategory.PLAYER_UI, "settings_open_player_ui_studio")
        assertEquals(1, openedPlayerStudio)
        verifySettingsButton(SettingsCategory.LIBRARY_UI, "settings_open_library_ui_studio")
        assertEquals(1, openedLibraryStudio)

        controller.pause().stop().destroy()
    }

    @Test
    @org.robolectric.annotation.Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun manualEjectAndHorizontalSwipeAcrossCassetteAndCdCompletesWithoutHanging() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        val activity = controller.get()
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val mainDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                mainHandler.post(block)
            }
        }
        val frameClock = androidx.compose.runtime.BroadcastFrameClock()
        val recomposerJob = SupervisorJob()
        val recomposerScope = CoroutineScope(recomposerJob + mainDispatcher + frameClock)
        val recomposer = androidx.compose.runtime.Recomposer(recomposerScope.coroutineContext)
        recomposerScope.launch {
            recomposer.runRecomposeAndApplyChanges()
        }

        var frameTimeNanos = 1_000_000_000L
        fun pumpCompose(frames: Int = 4, stepMs: Long = 16L) {
            repeat(frames) {
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                frameTimeNanos += stepMs * 1_000_000L
                frameClock.sendFrame(frameTimeNanos)
                org.robolectric.shadows.ShadowLooper.idleMainLooper(stepMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        }

        fun clickWithClock(composeView: ComposeView, tag: String): Boolean {
            pumpCompose()
            val node = findLiveNodeByTag(composeView, tag) ?: return false
            val action = node.config.getOrNull(SemanticsActions.OnClick)?.action ?: return false
            val invoked = action.invoke()
            pumpCompose(frames = 6)
            return invoked
        }

        fun dragWithClock(
            composeView: ComposeView,
            tag: String,
            deltaX: Float,
            steps: Int = 6,
            yFraction: Float = 0.5f,
        ): Boolean {
            pumpCompose()
            val node = findLiveNodeByTag(composeView, tag) ?: return false
            val bounds = node.boundsInRoot
            val startX = bounds.center.x
            val startY = bounds.top + bounds.height * yFraction
            val downTime = android.os.SystemClock.uptimeMillis()
            val targetView = composeView.getChildAt(0) ?: composeView

            fun dispatch(action: Int, x: Float, y: Float, eventTime: Long) {
                val props = arrayOf(
                    android.view.MotionEvent.PointerProperties().apply {
                        id = 0
                        toolType = android.view.MotionEvent.TOOL_TYPE_FINGER
                    },
                )
                val coords = arrayOf(
                    android.view.MotionEvent.PointerCoords().apply {
                        this.x = x
                        this.y = y
                        pressure = 1f
                        size = 1f
                    },
                )
                val ev = android.view.MotionEvent.obtain(
                    downTime,
                    eventTime,
                    action,
                    1,
                    props,
                    coords,
                    0,
                    0,
                    1f,
                    1f,
                    0,
                    0,
                    android.view.InputDevice.SOURCE_TOUCHSCREEN,
                    0,
                )
                targetView.dispatchTouchEvent(ev)
                ev.recycle()
                pumpCompose(frames = 2, stepMs = 16L)
            }

            dispatch(android.view.MotionEvent.ACTION_DOWN, startX, startY, downTime)
            for (i in 1..steps) {
                val frac = i.toFloat() / steps.toFloat()
                dispatch(
                    android.view.MotionEvent.ACTION_MOVE,
                    startX + deltaX * frac,
                    startY,
                    downTime + i * 16L,
                )
            }
            dispatch(
                android.view.MotionEvent.ACTION_UP,
                startX + deltaX,
                startY,
                downTime + (steps + 1) * 16L,
            )
            pumpCompose(frames = 8, stepMs = 50L)
            return true
        }

        val sampleTrack = LibraryTrack(
            id = "swipe_regression_1",
            title = "Chrome Type II",
            artist = "Analog Lab",
            album = "Walkman Sessions",
            codec = LocalCodec.FLAC,
            format = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2),
            durationMs = 240_000L,
            bitrateKbps = 2800,
        )

        try {
            // 1. Cassette: manually eject door, then swipe left (next) and right (previous) on cassette shell
            var cassetteNext = 0
            var cassettePrev = 0
            val cassetteSfx = mutableListOf<PlayerUiSfx>()
            val cassetteView = ComposeView(activity).apply {
                setParentCompositionContext(recomposer)
            }
            activity.setContentView(cassetteView)
            cassetteView.setContent {
                DazzitTheme(
                    darkTheme = true,
                    motionConfig = DazzitMotionConfig(enabled = false),
                    onPlayerUiSfx = { cassetteSfx += it },
                ) {
                    ProvideDazzitAdaptive {
                        CassetteNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = sampleTrack,
                                isPlaying = false,
                                positionMs = 30_000L,
                                durationMs = 240_000L,
                                settings = UserSettings(
                                    animationsEnabled = false,
                                    playerUiStyle = PlayerUiStyle.CASSETTE,
                                ),
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = {},
                            onSkipNext = { cassetteNext++ },
                            onSkipPrevious = { cassettePrev++ },
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                        )
                    }
                }
            }
            assertTrue(clickWithClock(cassetteView, "cassette_key_eject"))
            // Open hinged door foreshortens to bottom 56%; swipe upper exposed bay (top 44%) to swap tape
            assertTrue(dragWithClock(cassetteView, "cassette_shell", deltaX = -320f, yFraction = 0.22f))
            assertEquals(1, cassetteNext)
            assertTrue(dragWithClock(cassetteView, "cassette_shell", deltaX = 320f, yFraction = 0.22f))
            assertEquals(1, cassettePrev)
            assertTrue(cassetteSfx.contains(PlayerUiSfx.CASSETTE_TAPE_SLIDE))

            // 2. CD Player: open lid, then swipe left on disc surface
            var cdNext = 0
            val cdSfx = mutableListOf<PlayerUiSfx>()
            val cdView = ComposeView(activity).apply {
                setParentCompositionContext(recomposer)
            }
            activity.setContentView(cdView)
            cdView.setContent {
                DazzitTheme(
                    darkTheme = true,
                    motionConfig = DazzitMotionConfig(enabled = false),
                    onPlayerUiSfx = { cdSfx += it },
                ) {
                    ProvideDazzitAdaptive {
                        CdPlayerNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = sampleTrack,
                                isPlaying = false,
                                positionMs = 15_000L,
                                durationMs = 240_000L,
                                settings = UserSettings(
                                    animationsEnabled = false,
                                    playerUiStyle = PlayerUiStyle.CD_PLAYER,
                                ),
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = {},
                            onSkipNext = { cdNext++ },
                            onSkipPrevious = {},
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                        )
                    }
                }
            }
            assertTrue(clickWithClock(cdView, "cd_lid_cover"))
            assertTrue(dragWithClock(cdView, "cd_disc_surface", deltaX = -320f))
            assertEquals(1, cdNext)
            assertTrue(cdSfx.contains(PlayerUiSfx.CD_DISC_SLIDE))

            // 3. CD Tray: eject tray, then swipe right on disc surface
            var trayPrev = 0
            val traySfx = mutableListOf<PlayerUiSfx>()
            val trayView = ComposeView(activity).apply {
                setParentCompositionContext(recomposer)
            }
            activity.setContentView(trayView)
            trayView.setContent {
                DazzitTheme(
                    darkTheme = true,
                    motionConfig = DazzitMotionConfig(enabled = false),
                    onPlayerUiSfx = { traySfx += it },
                ) {
                    ProvideDazzitAdaptive {
                        CdTrayNowPlayingScreen(
                            uiState = DazzitUiState(
                                activeTrack = sampleTrack,
                                isPlaying = false,
                                positionMs = 20_000L,
                                durationMs = 240_000L,
                                settings = UserSettings(
                                    animationsEnabled = false,
                                    playerUiStyle = PlayerUiStyle.CD_TRAY,
                                ),
                            ),
                            onOpenAudioFile = {},
                            onMinimize = {},
                            onNavigateHome = {},
                            onNavigateLibrary = {},
                            onNavigateEq = {},
                            onNavigateProbe = {},
                            onNavigateSettings = {},
                            onTogglePlayPause = {},
                            onSkipNext = {},
                            onSkipPrevious = { trayPrev++ },
                            onStopAndReset = {},
                            onRestartTrack = {},
                            onCyclePlaybackMode = {},
                            onSeekTo = {},
                            onVolumeChange = {},
                            onToggleLyrics = {},
                            onDockIndexChange = {},
                        )
                    }
                }
            }
            assertTrue(clickWithClock(trayView, "cd_tray_key_eject"))
            assertTrue(dragWithClock(trayView, "cd_tray_disc_surface", deltaX = 320f))
            assertEquals(1, trayPrev)
            assertTrue(traySfx.contains(PlayerUiSfx.CD_DISC_SLIDE))
        } finally {
            recomposer.cancel()
            recomposerScope.cancel()
            controller.pause().stop().destroy()
        }
    }
}

