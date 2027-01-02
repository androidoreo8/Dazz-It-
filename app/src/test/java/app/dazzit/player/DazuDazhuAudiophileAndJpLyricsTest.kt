package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.ReplayGainEngine
import app.dazzit.player.core.dsp.ReplayGainMode
import app.dazzit.player.core.dsp.ReplayGainSettings
import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsBehaviorMode
import app.dazzit.player.data.LyricsProvidersConfig
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylRecordFinish
import app.dazzit.player.hardware.CueSheetParser
import app.dazzit.player.hardware.LyricsMatchExplanation
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.TagEncodingRepair
import app.dazzit.player.sandbox.ModuleNetworkInterceptor
import app.dazzit.player.sandbox.ModuleUrlGuard
import app.dazzit.player.sandbox.SandboxBlockCode
import app.dazzit.player.sandbox.SandboxPolicy
import app.dazzit.player.stream.NetworkShareClient
import app.dazzit.player.stream.SubsonicClient
import app.dazzit.player.stream.SubsonicServerConfig
import app.dazzit.player.stream.UpnpDlnaClient
import app.dazzit.player.stream.spotify.SpotifyAccessTokenResult
import app.dazzit.player.stream.spotify.SpotifyClientTokenResult
import app.dazzit.player.stream.spotify.SpotifyManager
import app.dazzit.player.stream.spotify.SpotifySession
import app.dazzit.player.stream.spotify.SpotifySessionStore
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.PipelineStageTone
import app.dazzit.player.ui.components.XmbAudioPipelineTelemetry
import app.dazzit.player.ui.screens.DazuBeatmapGenerator
import app.dazzit.player.ui.screens.DazuObjectKind
import app.dazzit.player.ui.screens.DazhuLevelGenerator
import app.dazzit.player.ui.screens.DazhuVehicleMode
import app.dazzit.player.ui.screens.cassetteSpoolRadiiFraction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.Charset
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DazuDazhuAudiophileAndJpLyricsTest {

    // 1. Vinyl 19 finishes, Walkman cassette variation, realistic leader tape spools & line-by-line lyrics default
    @Test
    fun vinylCustomizationsWalkmanTapePhysicsAndLineByLineLyricsDefaultsHold() {
        assertTrue("Expected at least 19 vinyl finishes", VinylRecordFinish.entries.size >= 19)
        assertTrue(CassetteDeckLayout.entries.contains(CassetteDeckLayout.PORTABLE_WALKMAN))
        assertTrue(PlayerUiStyle.entries.contains(PlayerUiStyle.DAZU_OSU))
        assertTrue(PlayerUiStyle.entries.contains(PlayerUiStyle.DAZHU_GD))

        // Near start (progress = 0): supply hub is full, take-up hub has only a thin leader-tape wrap
        val (leftStart, rightStart) = cassetteSpoolRadiiFraction(0.0f)
        assertTrue("Left spool should be near full at 0%", leftStart > 0.90f)
        assertTrue("Right spool should be down to a thin leader ring at 0%", rightStart < 0.08f)

        // Near end (progress = 1): supply hub is down to a thin leader wrap, take-up hub is full
        val (leftEnd, rightEnd) = cassetteSpoolRadiiFraction(1.0f)
        assertTrue("Left spool should be down to a thin leader ring at 100%", leftEnd < 0.08f)
        assertTrue("Right spool should be near full at 100%", rightEnd > 0.90f)

        // Line-by-line is the default lyrics animation mode (word-by-word OFF by default)
        val lyricsDefaults = LyricsBehaviorConfig()
        assertEquals(LyricsBehaviorMode.LINE_SCROLL, lyricsDefaults.mode)
        assertFalse("Word-by-word sweep must default OFF", lyricsDefaults.wordSweepEnabled)
        assertEquals(LyricsAnimationStyle.SPOTLIGHT, UserSettings().lyricsAnimationStyle)
    }

    // 2. dazu! (osu!) and dazhu (Geometry Dash) smart beatmap/level generators + auto song-start blur
    @Test
    fun dazuAndDazhuGeneratorsAndSongStartBlurWorkDeterministically() {
        val objects = DazuBeatmapGenerator.generate(
            seed = "track_osu_demo".hashCode(),
            durationMs = 180_000L,
            density = 1.0f,
        )
        assertTrue("Expected rich beatmap objects", objects.size > 40)
        assertTrue("Must contain circles", objects.any { it.kind == DazuObjectKind.CIRCLE })
        assertTrue("Must contain sliders", objects.any { it.kind == DazuObjectKind.SLIDER })
        assertTrue("Must contain at least one spinner", objects.any { it.kind == DazuObjectKind.SPINNER })

        // Objects strictly non-decreasing in time
        for (i in 1 until objects.size) {
            assertTrue(objects[i].hitTimeMs >= objects[i - 1].hitTimeMs)
        }

        // Slider evaluation stays in unit playfield bounds
        val slider = objects.first { it.kind == DazuObjectKind.SLIDER }
        val (sx, sy) = DazuBeatmapGenerator.evalSliderPoint(slider, 0.5f)
        assertTrue(sx in 0f..1f)
        assertTrue(sy in 0f..1f)

        // Song-start blur auto-detection
        assertFalse(DazuBeatmapGenerator.detectSongStarted(isPlaying = false, positionMs = 0L, audioEnergy = 0f))
        assertTrue(DazuBeatmapGenerator.detectSongStarted(isPlaying = true, positionMs = 4500L, audioEnergy = 0.35f))

        // Geometry Dash ("dazhu") procedural level generator
        val level = DazhuLevelGenerator.generate(
            seed = "track_gd_demo".hashCode(),
            durationMs = 150_000L,
            obstacleDensity = 1.0f,
            enableModePortals = true,
        )
        assertTrue("Expected Geometry Dash level obstacles/portals", level.size > 30)
        val elev = DazhuLevelGenerator.computeAutoPilotElevation(
            mode = DazhuVehicleMode.CUBE,
            timeMs = 12_000L,
            elements = level,
            audioEnergy = 0.5f,
        )
        assertTrue("Auto-pilot elevation must stay finite and bounded", elev.isFinite() && elev in 0f..1f)
    }

    // 3. ReplayGain + LUFS normalization & Bit-Perfect bypass rule
    @Test
    fun replayGainTagParsingLufsScanningAndBitPerfectBypassWork() {
        val tags = ReplayGainEngine.parseTags(
            mapOf(
                "REPLAYGAIN_TRACK_GAIN" to "-6.42 dB",
                "REPLAYGAIN_TRACK_PEAK" to "0.985",
                "REPLAYGAIN_ALBUM_GAIN" to "-5.10 dB",
                "REPLAYGAIN_ALBUM_PEAK" to "0.992",
            ),
        )
        assertEquals(-6.42f, tags.trackGainDb!!, 0.01f)
        assertEquals(-5.10f, tags.albumGainDb!!, 0.01f)

        val trackModeGain = ReplayGainEngine.resolveGainDb(
            settings = ReplayGainSettings(mode = ReplayGainMode.TRACK, preampDb = 0f, preventClipping = true),
            trackGainDb = tags.trackGainDb,
            trackPeak = tags.trackPeak,
            albumGainDb = tags.albumGainDb,
            albumPeak = tags.albumPeak,
        )
        assertEquals(-6.42f, trackModeGain, 0.02f)

        // ITU-R BS.1770 LUFS scan on a 1 kHz stereo sine wave (-12 dBFS amplitude)
        val sr = 48_000
        val frames = sr // 1 second
        val amp = 0.25f
        val pcm = FloatArray(frames * 2) { idx ->
            val f = idx / 2
            (amp * sin(2.0 * PI * 1000.0 * f / sr)).toFloat()
        }
        val scan = ReplayGainEngine.scanLufsInterleaved(pcm, sr, 2)
        assertTrue("LUFS must be finite negative loudness", scan.integratedLufs.isFinite() && scan.integratedLufs < 0f)
        assertTrue("Sample peak should approximate 0.25", scan.samplePeak in 0.20f..0.30f)

        // Active ReplayGain MUST mark DspChain as changing audio so fidelity.rs never emits Bit-Perfect
        assertFalse(
            DspChainComposer.changesAudio(
                peqEnabled = false,
                peqPreset = PeqPreset("Flat", 0f, emptyList()),
                extras = DspToneAndGraphicState(replayGain = ReplayGainSettings(mode = ReplayGainMode.OFF)),
            ),
        )
        assertTrue(
            DspChainComposer.changesAudio(
                peqEnabled = false,
                peqPreset = PeqPreset("Flat", 0f, emptyList()),
                extras = DspToneAndGraphicState(replayGain = ReplayGainSettings(mode = ReplayGainMode.TRACK)),
            ),
        )
    }

    // 4. CUE sheet (.cue) parsing
    @Test
    fun cueSheetParserSplitsSingleFlacImageIntoAccurateTracks() {
        val cue = """
            REM GENRE Jazz
            REM DATE 1959
            PERFORMER "Miles Davis"
            TITLE "Kind of Blue"
            FILE "Kind of Blue.flac" WAVE
              TRACK 01 AUDIO
                TITLE "So What"
                PERFORMER "Miles Davis"
                INDEX 01 00:00:00
              TRACK 02 AUDIO
                TITLE "Freddie Freeloader"
                PERFORMER "Miles Davis"
                INDEX 00 09:20:00
                INDEX 01 09:22:37
              TRACK 03 AUDIO
                TITLE "Blue in Green"
                INDEX 01 19:08:00
        """.trimIndent()

        assertEquals(562_493L, CueSheetParser.cueTimeToMs(9, 22, 37))
        val parsed = CueSheetParser.parse(cue, totalAudioDurationMs = 1_500_000L)
        assertNotNull(parsed)
        val sheet = parsed!!
        assertEquals("Kind of Blue", sheet.albumTitle)
        assertEquals("Miles Davis", sheet.albumPerformer)
        assertEquals(3, sheet.tracks.size)
        assertEquals("So What", sheet.tracks[0].title)
        assertEquals(0L, sheet.tracks[0].startMs)
        assertEquals(562_493L, sheet.tracks[1].startMs)
        assertEquals("Blue in Green", sheet.tracks[2].title)
        assertEquals("Miles Davis", sheet.tracks[2].performer)
        assertTrue((sheet.tracks[0].endMs ?: 0L) - sheet.tracks[0].startMs > 500_000L)
        assertTrue((sheet.tracks[2].endMs ?: 0L) - sheet.tracks[2].startMs > 300_000L)
    }

    // 5. Subsonic / Navidrome, UPnP / DLNA, and WebDAV NAS parsing
    @Test
    fun subsonicUpnpAndWebDavClientsParseResponsesCorrectly() {
        val token = SubsonicClient.computeAuthToken("sesame", "c19b2d")
        assertEquals(32, token.length)
        assertTrue(token.all { it in '0'..'9' || it in 'a'..'f' })

        val cfg = SubsonicServerConfig(
            id = "nav1",
            name = "Home Navidrome",
            baseUrl = "https://music.home.lan",
            username = "audiophile",
            password = "secret",
        )
        val streamUrl = SubsonicClient.buildStreamUrl(cfg, "song-42")
        assertTrue(streamUrl.contains("/rest/stream"))
        assertTrue(streamUrl.contains("id=song-42"))
        assertTrue(streamUrl.contains("format=raw"))

        val didl = """
            <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
              <item id="101" parentID="10">
                <dc:title>Take Five</dc:title>
                <upnp:artist>Dave Brubeck</upnp:artist>
                <upnp:album>Time Out</upnp:album>
                <res protocolInfo="http-get:*:audio/flac:*" duration="0:05:24" sampleFrequency="96000" bitsPerSample="24" nrAudioChannels="2">http://192.168.1.50:8200/MediaItems/101.flac</res>
              </item>
            </DIDL-Lite>
        """.trimIndent()
        val nodes = UpnpDlnaClient.parseDidlLite(didl)
        assertEquals(1, nodes.size)
        val libTrack = nodes[0].toLibraryTrack("MiniDLNA")
        assertNotNull(libTrack)
        assertEquals("Take Five", libTrack!!.title)
        assertEquals(LocalCodec.FLAC, libTrack.codec)
        assertEquals(96_000, libTrack.format.sampleRate)
        assertEquals(24, libTrack.format.bitDepth)

        val propfind = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:">
              <d:response>
                <d:href>/music/01%20Track.flac</d:href>
                <d:propstat><d:prop><d:displayname>01 Track.flac</d:displayname><d:getcontentlength>32450120</d:getcontentlength></d:prop></d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()
        val entries = NetworkShareClient.parseWebDavPropfind(propfind, "http://192.168.1.20:8080", "/music/")
        assertEquals(1, entries.size)
        assertEquals("01 Track.flac", entries[0].name)
        assertFalse(entries[0].isDirectory)
    }

    // 6. Spotify isolation (default OFF, nothing runs when OFF, zero token logging) & Web Module sandbox checks
    @Test
    fun spotifyIsolationAndWebModuleSandboxEnforceAllSecurityRules() {
        val defaults = UserSettings()
        assertFalse("Spotify must default OFF", defaults.spotifyUnofficialEnabled)
        assertFalse("Web Modules must default OFF", defaults.webModulesEnabled)

        // Redacted toString() never leaks access/client tokens
        val access = SpotifyAccessTokenResult("SECRET_ACCESS_TOKEN_XYZ", "cid", 9_999_999_999L, false)
        assertFalse(access.toString().contains("SECRET_ACCESS_TOKEN_XYZ"))
        val clientTok = SpotifyClientTokenResult("SECRET_CLIENT_TOKEN_ABC", 9_999_999_999L)
        assertFalse(clientTok.toString().contains("SECRET_CLIENT_TOKEN_ABC"))

        // When isEnabled() returns false, SpotifyManager refuses to hydrate or sign in
        var loadCalled = false
        val store = object : SpotifySessionStore {
            override val isSecureStorageAvailable: Boolean = true
            override fun loadSession(): SpotifySession? {
                loadCalled = true
                return SpotifySession(spDc = "AQValidStoredTokenValue1234567890")
            }
            override fun saveSession(session: SpotifySession): Boolean = true
            override fun clearSession() = Unit
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val disabledMgr = SpotifyManager(scope = scope, store = store, cacheFile = null, isEnabled = { false })
        assertFalse("Must not read stored session when Spotify toggle is OFF", loadCalled)
        assertFalse(disabledMgr.isSignedIn)
        assertFalse(disabledMgr.completeCookieSignIn("sp_dc=AQValidStoredTokenValue1234567890"))

        // Web Module Sandbox: blocks file:// & content://, strips stored token headers, enforces size limit & default-OFF killswitch
        val (manifest, originHost) = ModuleUrlGuard.parseAndValidateManifest(
            rawJson = """{"id":"test_mod","name":"Test","version":"1.0.0","domains":["api.example.com"]}""",
            originUrl = "https://api.example.com/manifest.json",
        ).getOrThrow()
        val policy = SandboxPolicy(
            moduleId = manifest.id,
            originHost = originHost,
            declaredDomains = manifest.domains,
        )

        val fileBlock = ModuleUrlGuard.evaluateUrl(policy = policy, targetUrl = "file:///etc/passwd")
        assertFalse(fileBlock.allowed)
        assertEquals(SandboxBlockCode.UNSUPPORTED_SCHEME, fileBlock.blockCode)

        val contentBlock = ModuleUrlGuard.evaluateUrl(policy = policy, targetUrl = "content://com.android.providers.media/audio")
        assertFalse(contentBlock.allowed)
        assertEquals(SandboxBlockCode.UNSUPPORTED_SCHEME, contentBlock.blockCode)

        // Sensitive auth/cookie/token headers are stripped
        assertTrue(ModuleUrlGuard.isSensitiveTokenHeader("Authorization"))
        assertTrue(ModuleUrlGuard.isSensitiveTokenHeader("Cookie"))
        assertTrue(ModuleUrlGuard.isSensitiveTokenHeader("client-token"))
        val safeHeaders = ModuleUrlGuard.stripSensitiveHeaders(listOf("Accept", "Authorization", "Cookie", "User-Agent"))
        assertEquals(listOf("Accept", "User-Agent"), safeHeaders)

        // Manifest exceeding 256 KiB size limit is rejected
        val hugeManifest = "{\"id\":\"big\",\"name\":\"Big\",\"version\":\"1.0.0\",\"declaredDomains\":[\"api.example.com\"],\"pad\":\"${"A".repeat(300_000)}\"}"
        assertTrue(
            ModuleUrlGuard.parseAndValidateManifest(
                rawJson = hugeManifest,
                originUrl = "https://api.example.com/manifest.json",
            ).isFailure,
        )

        // Interceptor blocks all network traffic with 403 MODULE_DISABLED when web modules toggle is OFF
        val offInterceptor = ModuleNetworkInterceptor(
            policyProvider = { policy },
            modulesEnabledProvider = { false },
        )
        val client = OkHttpClient.Builder().addInterceptor(offInterceptor).build()
        val response = client.newCall(Request.Builder().url("https://api.example.com/search").build()).execute()
        assertEquals(403, response.code)
        assertEquals(SandboxBlockCode.MODULE_DISABLED.name, response.header("X-Dazzit-Sandbox-Block"))
        response.close()
    }

    // 7. Japanese Lyrics Matching Rules 1-9 (ALL required test cases)
    @Test
    fun japaneseLyricsMatchingHandlesNormalizationRomajiAlbumDurationAndTagRepair() {
        // Rule 1: NFKC + lowercase + CJK punctuation strip + Katakana->Hiragana fold + space removal
        assertEquals(
            "あいねくらいね",
            LyricsResolver.normalizeJapaneseLyricsText("「アイネ・クライネ」　〜！"),
        )
        assertEquals(
            "kenshiyonezu",
            LyricsResolver.normalizeJapaneseLyricsText("ＫＥＮＳＨＩ　ＹＯＮＥＺＵ"),
        )

        // Rule 9a: Same title with a different artist MUST be rejected
        val diffArtist = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "Lemon",
            expectedArtist = "米津玄師",
            expectedDurationSec = 255,
            candidateTitle = "Lemon",
            candidateArtist = "U2",
            candidateDurationSec = 255,
        )
        assertFalse("Same title with different artist must be rejected", diffArtist.matched)

        // Rule 9b: Kanji, romaji, and full-width variants of the same artist MUST be accepted
        val kanjiVsRomaji = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "アイネクライネ",
            expectedArtist = "米津玄師",
            expectedDurationSec = 290,
            candidateTitle = "あいねくらいね",
            candidateArtist = "Kenshi Yonezu",
            candidateDurationSec = 290,
        )
        assertTrue("Kanji vs romaji artist must match (artistScore=${kanjiVsRomaji.artistScore})", kanjiVsRomaji.matched)

        val kanjiVsFullWidthRomaji = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "「アイネクライネ」",
            expectedArtist = "米津玄師",
            expectedDurationSec = 290,
            candidateTitle = "アイネクライネ",
            candidateArtist = "ＫＥＮＳＨＩ　ＹＯＮＥＺＵ",
            candidateDurationSec = 291,
        )
        assertTrue("Kanji vs full-width romaji artist must match", kanjiVsFullWidthRomaji.matched)

        val fullWidthVariant = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "紅蓮華",
            expectedArtist = "LiSA",
            expectedDurationSec = 237,
            candidateTitle = "紅蓮華",
            candidateArtist = "ＬｉＳＡ",
            candidateDurationSec = 238,
        )
        assertTrue("Full-width Latin artist variant must match", fullWidthVariant.matched)

        // Rule 2: Short titles (<= 3 chars) must be exact match
        val shortMismatch = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "愛唄",
            expectedArtist = "GReeeeN",
            expectedDurationSec = 236,
            candidateTitle = "愛歌",
            candidateArtist = "GReeeeN",
            candidateDurationSec = 236,
        )
        assertFalse("Titles <= 3 chars must require exact match", shortMismatch.matched)

        // Rule 3: Album strong signal bridges script difference between artists
        val albumBridge = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "夜に駆ける",
            expectedArtist = "ヨアソビ",
            expectedDurationSec = 261,
            candidateTitle = "夜に駆ける",
            candidateArtist = "SomeRomajiAlias",
            candidateDurationSec = 261,
            expectedAlbum = "THE BOOK",
            candidateAlbum = "ＴＨＥ　ＢＯＯＫ",
        )
        assertTrue("Matching album should bridge script-difference artist mismatch", albumBridge.matched)
        assertTrue(albumBridge.albumBridgedScriptDifference)

        // Rule 4 & 9c: Duration strict +/- 3 s by default; TV size vs full accepted ONLY with exact title & artist (>= 0.95)
        val tvSizeExact = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "アイドル",
            expectedArtist = "YOASOBI",
            expectedDurationSec = 89, // TV size
            candidateTitle = "アイドル",
            candidateArtist = "YOASOBI",
            candidateDurationSec = 213, // Full version
        )
        assertTrue("TV size vs full must be accepted when title & artist match >= 0.95", tvSizeExact.matched)

        val tvSizeFuzzyTitleRejected = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "アイネクライネ歌",
            expectedArtist = "YOASOBI",
            expectedDurationSec = 89,
            candidateTitle = "アイネクライネ",
            candidateArtist = "YOASOBI",
            candidateDurationSec = 213,
        )
        assertFalse("TV size vs full must be REJECTED when title is not >= 0.95", tvSizeFuzzyTitleRejected.matched)

        // Rule 5: NetEase alias/transNames + blank/Unknown artist rejection
        val unknownArtist = LyricsResolver.evaluateMetadataMatch(
            expectedTitle = "Lemon",
            expectedArtist = "Unknown Artist",
            expectedDurationSec = 255,
            candidateTitle = "Lemon",
            candidateArtist = "米津玄師",
            candidateDurationSec = 255,
        )
        assertFalse("Blank or Unknown artist must never match", unknownArtist.matched)

        val netEaseJson = """
            {
              "result": {
                "songs": [
                  {
                    "id": 123456,
                    "name": "Gurenge",
                    "alias": ["紅蓮華"],
                    "transNames": ["红莲华"],
                    "duration": 237000,
                    "artists": [{ "name": "LiSA", "alias": ["織部里沙"] }],
                    "album": { "name": "LEO-NiNE" }
                  }
                ]
              }
            }
        """.trimIndent()
        val parsedNetEase = LyricsResolver.parseNetEaseSearchMatches(
            searchBody = netEaseJson,
            expectedTitle = "紅蓮華",
            expectedArtist = "LiSA",
            expectedAlbum = "LEO-NiNE",
            expectedDurationSec = 237,
        )
        assertEquals(1, parsedNetEase.size)
        assertEquals(123456L, parsedNetEase[0].songId)
        assertEquals("LEO-NiNE", parsedNetEase[0].album)

        // Rule 6: Shift-JIS/CP932 and EUC-JP mojibake repair + unrepairable "Fix tags" flagging
        val sjisBytes = "米津玄師".toByteArray(Charset.forName("Windows-31J"))
        val mojibakeSjis = String(sjisBytes, Charsets.ISO_8859_1)
        val (repairedSjis, didRepairSjis) = TagEncodingRepair.tryRepairField(mojibakeSjis)
        assertTrue("Expected Shift-JIS mojibake to be repaired", didRepairSjis)
        assertEquals("米津玄師", repairedSjis)

        val eucBytes = "宇多田ヒカル".toByteArray(Charset.forName("EUC-JP"))
        val mojibakeEuc = String(eucBytes, Charsets.ISO_8859_1)
        val (repairedEuc, didRepairEuc) = TagEncodingRepair.tryRepairField(mojibakeEuc)
        assertTrue("Expected EUC-JP mojibake to be repaired", didRepairEuc)
        assertEquals("宇多田ヒカル", repairedEuc)

        val missingOutcome = TagEncodingRepair.repairTrackTags(
            title = "Track 01",
            artist = "Unknown Artist",
            album = "Unknown Album",
        )
        assertTrue("Missing/Unknown artist must flag needsTagFix", missingOutcome.needsTagFix)

        // Rule 7: Provider order checks word-synced sources before line-only fallbacks
        val order = LyricsProvidersConfig().normalized().providerOrder
        assertEquals(
            listOf("netease", "karalyr", "kugou", "qq_music", "lrclib", "lyrics_ovh"),
            order,
        )

        // Rule 8: "Why these lyrics?" explanation summary contains provider, title, artist, album, duration, score
        val explanation = LyricsMatchExplanation(
            provider = "LRCLIB",
            matchedTitle = "アイネクライネ",
            matchedArtist = "米津玄師",
            matchedAlbum = "YANKEE",
            matchedDurationMs = 290_000L,
            score = 0.98f,
        )
        val summary = explanation.formatSummary()
        assertTrue(summary.contains("LRCLIB"))
        assertTrue(summary.contains("アイネクライネ"))
        assertTrue(summary.contains("米津玄師"))
        assertTrue(summary.contains("YANKEE"))
        assertTrue(summary.contains("4:50"))
        assertTrue(summary.contains("98%"))
    }

    // 8. Clean 4-stage Audio Pipeline flow chart telemetry
    @Test
    fun audioPipelineFlowStagesReflectSourceDecoderProcessingAndOutputCleanly() {
        val track = LibraryTrack(
            id = "flac_cd",
            title = "Track 1",
            artist = "Artist",
            album = "Album",
            codec = LocalCodec.FLAC,
            format = AudioFormat(44_100, 16, 2),
            durationMs = 240_000L,
            bitrateKbps = 900,
        )
        val btState = DazzitUiState(
            activeTrack = track,
            outputStatus = OutputStatus.LOSSY,
            activeOutputDeviceName = "EarFun Air Pro 4+",
            activeOutputDeviceType = OutputDeviceType.BLUETOOTH,
            volume = 1.0f,
            settings = UserSettings(replayGainMode = "OFF", gaplessPlaybackEnabled = true),
        )
        val stages = XmbAudioPipelineTelemetry.buildFlowStages(btState)
        assertEquals(4, stages.size)
        assertEquals("Source", stages[0].label)
        assertEquals("FLAC, 16-bit, 44.1 kHz, Stereo", stages[0].detailLine)
        assertEquals(PipelineStageTone.LOSSLESS_GREEN, stages[0].tone)

        assertEquals("Decoder", stages[1].label)
        assertTrue(stages[1].detailLine.contains("PCM 16-bit, 44.1 kHz"))
        assertEquals(PipelineStageTone.LOSSLESS_GREEN, stages[1].tone)

        assertEquals("Processing", stages[2].label)
        assertTrue(stages[2].detailLine.contains("EQ Off"))
        assertTrue(stages[2].detailLine.contains("ReplayGain Off"))
        assertTrue(stages[2].detailLine.contains("Volume 100%"))
        assertEquals(PipelineStageTone.LOSSLESS_GREEN, stages[2].tone)

        assertEquals("Output", stages[3].label)
        assertTrue(stages[3].detailLine.contains("Bluetooth"))
        assertTrue(stages[3].detailLine.contains("lossy codec"))
        assertEquals(PipelineStageTone.PROCESSED_AMBER, stages[3].tone)

        // Enabling ReplayGain turns Processing stage amber
        val rgState = btState.copy(
            settings = btState.settings.copy(replayGainMode = "TRACK"),
            outputStatus = OutputStatus.PROCESSING,
        )
        val rgStages = XmbAudioPipelineTelemetry.buildFlowStages(rgState)
        assertTrue(rgStages[2].detailLine.contains("ReplayGain Track"))
        assertEquals(PipelineStageTone.PROCESSED_AMBER, rgStages[2].tone)

        // Bit-Perfect USB DAC turns Output green
        val usbState = btState.copy(
            outputStatus = OutputStatus.BIT_PERFECT,
            usbDacName = "EPZ TP65",
            usbLockedRateHz = 44_100,
            settings = btState.settings.copy(tierBUsbExclusiveEnabled = true),
            outputFacts = OutputFacts(
                deviceId = 7,
                deviceType = OutputDeviceType.USB_DAC,
                mixerBehaviorGranted = MixerBehavior.EXCLUSIVE_DIRECT,
                actualFormat = AudioFormat(44_100, 16, 2),
                effectsActive = false,
                volumeMode = VolumeMode.HARDWARE,
                verification = Verification.VERIFIED,
            ),
        )
        val usbStages = XmbAudioPipelineTelemetry.buildFlowStages(usbState)
        assertEquals(PipelineStageTone.LOSSLESS_GREEN, usbStages[3].tone)
        assertTrue(usbStages[3].detailLine.contains("bit-perfect"))
    }
}
