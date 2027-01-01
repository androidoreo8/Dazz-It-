package app.dazzit.player

import androidx.compose.ui.geometry.Offset
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.FrPoint
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.R2rDacProcessor
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.R2rTopology
import app.dazzit.player.core.dsp.SquigAutoEq
import app.dazzit.player.core.dsp.SquigAutoEqParams
import app.dazzit.player.core.dsp.SquigFrCurve
import app.dazzit.player.core.dsp.SquigLinkCrawler
import app.dazzit.player.core.dsp.SquigSiteOrigin
import app.dazzit.player.data.LibrarySortBy
import app.dazzit.player.data.PlayerDockAction
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.VinylEdgeDiscMaterial
import app.dazzit.player.data.VinylPlayerConfig
import app.dazzit.player.integrations.widdit.WidditProtocol
import app.dazzit.player.integrations.widdit.WidditQueueItem
import app.dazzit.player.integrations.widdit.WidditRoom
import app.dazzit.player.integrations.widdit.widditRelayRequest
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.buildCategoryItems
import app.dazzit.player.ui.screens.EDGE_ARM_INNER_DEG
import app.dazzit.player.ui.screens.EDGE_ARM_OUTER_DEG
import app.dazzit.player.ui.screens.EDGE_ARM_PARKED_DEG
import app.dazzit.player.ui.screens.computeEdgeTonearmGeometry
import app.dazzit.player.ui.screens.edgeSeekProgressFromTouchX
import app.dazzit.player.ui.screens.edgeStylusTipOffset
import app.dazzit.player.ui.screens.edgeTonearmTargetAngleDeg
import app.dazzit.player.ui.screens.isPointInEdgeInvisibleSeekBar
import app.dazzit.player.ui.screens.solveEdgeTonearmAngleDeg
import app.dazzit.player.ui.theme.XmbBackdropResolver
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.XmbGradientVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VinylEdgeWidditR2rSquigTest {

    // 1. Output dock default & Widdit protocol invariants
    @Test
    fun outputDockActionIsIncludedInDefaults() {
        assertTrue(PlayerDockAction.DEFAULT_IDS.contains(PlayerDockAction.OUTPUT.id))
    }

    @Test
    fun malformedRelayAddressesDoNotReachTheWebSocket() {
        assertTrue(widditRelayRequest("ws://") == null)
        assertTrue(widditRelayRequest("wss://bad host/room") == null)
        assertTrue(widditRelayRequest("https://example.org") == null)
        assertTrue(widditRelayRequest(" wss://example.org/room ") != null)
    }

    @Test
    fun widditProtocolRoomCodesDriftAndPermissionsWork() {
        val code = WidditProtocol.generateRoomCode()
        assertEquals(6, code.length)
        assertTrue(WidditProtocol.isValidRoomCode(code))
        assertEquals("AB12CD", WidditProtocol.normalizeRoomCode(" ab-12 cd!! "))
        assertFalse(WidditProtocol.isValidRoomCode("123"))

        // Drift compensation
        val expectedPlaying = WidditProtocol.computeExpectedPositionMs(
            basePositionMs = 10_000L,
            playbackEpochMs = 1_000L,
            playing = true,
            durationMs = 120_000L,
            nowEpochMs = 4_000L,
        )
        assertEquals(13_000L, expectedPlaying)

        val expectedPaused = WidditProtocol.computeExpectedPositionMs(
            basePositionMs = 10_000L,
            playbackEpochMs = 1_000L,
            playing = false,
            durationMs = 120_000L,
            nowEpochMs = 4_000L,
        )
        assertEquals(10_000L, expectedPaused)
        assertFalse(WidditProtocol.shouldResyncPosition(10_500L, 11_000L))
        assertTrue(WidditProtocol.shouldResyncPosition(10_000L, 12_500L))

        // Host vs Guest control permission
        val hostOnlyRoom = WidditRoom(
            roomCode = code,
            hostUid = "host-1",
            roomStatus = "active",
            allowGuestControl = false,
            memberUids = listOf("host-1", "guest-2"),
        )
        assertTrue(hostOnlyRoom.canUserControl("host-1"))
        assertFalse(hostOnlyRoom.canUserControl("guest-2"))

        val guestAllowedRoom = hostOnlyRoom.copy(allowGuestControl = true)
        assertTrue(guestAllowedRoom.canUserControl("guest-2"))
        assertFalse(guestAllowedRoom.canUserControl("outsider-3"))

        // Queue cap
        val oversized = (1..80).map { WidditQueueItem(id = "t$it", title = "Track $it") }
        assertEquals(WidditProtocol.MAX_SHARED_QUEUE, WidditProtocol.sanitizeQueueForFirestore(oversized).size)
    }

    // 2. R2R DAC Simulator DSP & Bit-Perfect Fidelity honesty
    @Test
    fun r2rDacProcessorBypassesCleanlyAndShapesWhenEnabledWithoutNan() {
        val sampleRate = 48_000
        val frames = 1024
        val input = FloatArray(frames * 2) { idx ->
            val frame = idx / 2
            (0.55 * sin(2.0 * PI * 1000.0 * frame / sampleRate)).toFloat()
        }

        // Bypass leaves samples bit-identical
        val bypassBuf = input.copyOf()
        val bypassProc = R2rDacProcessor(sampleRate = sampleRate, channels = 2, settings = R2rDacSettings(enabled = false))
        bypassProc.processInterleaved(bypassBuf)
        for (i in input.indices) {
            assertEquals(input[i], bypassBuf[i], 0.0f)
        }

        // Active NOS/OS modes alter signal smoothly with zero NaN/Inf
        for (topology in R2rTopology.entries) {
            val activeBuf = input.copyOf()
            val proc = R2rDacProcessor(
                sampleRate = sampleRate,
                channels = 2,
                settings = R2rDacSettings(
                    enabled = true,
                    topology = topology,
                    ladderTexture = 0.65f,
                    nosRolloff = 0.60f,
                    analogWarmth = 0.50f,
                    wetMix = 1.0f,
                ),
            )
            proc.processInterleaved(activeBuf)
            var maxDelta = 0f
            for (i in activeBuf.indices) {
                assertTrue("Sample must be finite for $topology", activeBuf[i].isFinite())
                assertTrue("Sample bounded for $topology", abs(activeBuf[i]) <= 1.25f)
                maxDelta = maxOf(maxDelta, abs(activeBuf[i] - input[i]))
            }
            assertTrue("R2R $topology should audibly shape signal", maxDelta > 1e-4f)
        }

        // Enabling R2R MUST mark DspChain as modifying audio so Rust never claims Bit-Perfect
        assertFalse(
            DspChainComposer.changesAudio(
                peqEnabled = false,
                peqPreset = PeqPreset("Flat", 0f, emptyList()),
                extras = DspToneAndGraphicState(r2rDac = R2rDacSettings(enabled = false)),
            ),
        )
        assertTrue(
            DspChainComposer.changesAudio(
                peqEnabled = false,
                peqPreset = PeqPreset("Flat", 0f, emptyList()),
                extras = DspToneAndGraphicState(r2rDac = R2rDacSettings(enabled = true)),
            ),
        )
    }

    // 3. Vinyl Edge Deck geometry & Frosted Clear / Gloss Black toggle
    @Test
    fun vinylEdgeDeckGeometryAndInvisibleSeekBarMapCorrectly() {
        assertEquals(VinylEdgeDiscMaterial.FROSTED_CLEAR, VinylPlayerConfig().edgeDiscMaterial)
        assertEquals(PlayerUiStyle.VINYL, PlayerUiStyle.fromStoredName("VINYL_EDGE"))
        assertTrue(app.dazzit.player.data.VinylDeckVariation.entries.contains(app.dazzit.player.data.VinylDeckVariation.EDGE_ZOOMED))

        assertEquals(EDGE_ARM_PARKED_DEG, edgeTonearmTargetAngleDeg(isPlaying = false, progress = 0.5f), 0.01f)
        assertEquals(EDGE_ARM_OUTER_DEG, edgeTonearmTargetAngleDeg(isPlaying = true, progress = 0f), 0.01f)
        assertEquals(EDGE_ARM_INNER_DEG, edgeTonearmTargetAngleDeg(isPlaying = true, progress = 1f), 0.01f)

        // Right edge of invisible seek bar = 0% (outer groove), left edge (1 radius left) = 100% (inner groove)
        val radius = 300f
        val barRight = 360f
        assertEquals(0f, edgeSeekProgressFromTouchX(360f, barRight, radius), 0.001f)
        assertEquals(0.5f, edgeSeekProgressFromTouchX(210f, barRight, radius), 0.001f)
        assertEquals(1f, edgeSeekProgressFromTouchX(60f, barRight, radius), 0.001f)

        assertTrue(isPointInEdgeInvisibleSeekBar(Offset(200f, 310f), 60f, 360f, 260f, 360f))
        assertFalse(isPointInEdgeInvisibleSeekBar(Offset(200f, 120f), 60f, 360f, 260f, 360f))
    }

    @Test
    fun vinylEdgePortraitAndLandscapeGeometryKeepStylusOnGrooves() {
        val ref = computeEdgeTonearmGeometry(widthPx = 1428f, heightPx = 2000f)
        assertEquals(-0.236f, (ref.discCenter.y - ref.discRadiusPx) / ref.discRadiusPx, 0.001f)
        assertEquals(0.811f, (ref.discCenter.y + ref.discRadiusPx) / 2000f, 0.01f)
        assertEquals(0.809f, (ref.discCenter.x + ref.discRadiusPx) / 1428f, 0.005f)
        for ((w, h) in listOf(360f to 780f, 320f to 640f, 384f to 512f)) {
            val g = app.dazzit.player.ui.screens.computeEdgeTonearmGeometry(w, h)
            val plateLeft = g.pivot.x - 23f * app.dazzit.player.ui.screens.edgeArmScale(g.discRadiusPx)
            val room = app.dazzit.player.ui.screens.edgeTitleSideRoomDp(w, h)
            assertTrue("Title clears the arm base on ${w}x$h", w - room < plateLeft)
            assertTrue("Title keeps enough width on ${w}x$h", w - 2 * room >= w * 0.4f)
        }
        val refLeftCrop = -(ref.discCenter.x - ref.discRadiusPx) / (ref.discRadiusPx * 2f)
        assertEquals(0.38f, refLeftCrop, 0.02f)

        val viewports = listOf(
            1428f to 2000f, // reference portrait
            1600f to 2560f, // Legion Y700 portrait
            1080f to 2400f, // tall phone portrait
            480f to 640f,   // compact DAP portrait
            489f to 390f,   // split-landscape stage on 844x390
            844f to 390f,   // wide landscape
        )
        for ((w, h) in viewports) {
            val g = computeEdgeTonearmGeometry(widthPx = w, heightPx = h)
            assertEquals(0.96f, g.rOuterGroove / g.discRadiusPx, 0.001f)
            assertTrue(g.effectiveArmLenPx >= 1.25f * g.discRadiusPx)
            assertTrue(g.pivot.y <= h * 0.82f && g.pivot.y >= g.discCenter.y + 0.7f * g.discRadiusPx)
            val isLand = w > h * 1.1f
            if (!isLand) {
                assertEquals("Runs off the top on ${w}x$h", -0.236f, (g.discCenter.y - g.discRadiusPx) / g.discRadiusPx, 0.01f)
                assertEquals("Right rim on ${w}x$h", 0.809f, (g.discCenter.x + g.discRadiusPx) / w, 0.005f)
                assertTrue("Spindle stays on-screen on ${w}x$h", g.discCenter.x > 0f)
                assertTrue("Pivot stays right of vinyl rim on ${w}x$h", g.pivot.x > g.discCenter.x + g.discRadiusPx)
            }
            for (progress in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                val targetR = g.rOuterGroove + progress * (g.rInnerGroove - g.rOuterGroove)
                val solvedDeg = solveEdgeTonearmAngleDeg(g.pivot, g.discCenter, g.effectiveArmLenPx, targetR)
                assertNotNull("Groove angle solvable at p=$progress on ${w}x$h", solvedDeg)
                val tip = edgeStylusTipOffset(g.pivot, g.effectiveArmLenPx, solvedDeg!!)
                assertTrue("Visible stylus at $progress on ${w}x$h", tip.x in 0f..w && tip.y in 0f..h)
                val actualR = kotlin.math.hypot(tip.x - g.discCenter.x, tip.y - g.discCenter.y)
                assertEquals("Stylus lands on groove at p=$progress on ${w}x$h", targetR, actualR, 1.5f)
            }
            val parkedTip = edgeStylusTipOffset(g.pivot, g.effectiveArmLenPx, g.parkedAngleDeg)
            val parkedDist = kotlin.math.hypot(parkedTip.x - g.discCenter.x, parkedTip.y - g.discCenter.y)
            assertTrue("Parked stylus clears disc rim on ${w}x$h", parkedDist > g.discRadiusPx)
            val besideTube = g.discRadiusPx * 14f / 165f
            val upright = app.dazzit.player.ui.screens.edgeCanvasRotateDegForTip(g.parkedAngleDeg, besideTube, g.effectiveArmLenPx)
            assertEquals("Parked arm stands upright on ${w}x$h", 180f, upright, 0.05f)
        }
    }

    // 4. Full Sony PS3 XMB 14-color palette & 5 canonical gradients
    @Test
    fun sonyPs3Xmb14ColorsAnd5GradientsResolveProperly() {
        assertEquals(14, XmbColorTheme.entries.size)
        assertEquals(5, XmbGradientVariant.entries.size)

        // Soft Pearl White must NOT be blinding pure 0xFFFFFFFF and must provide crisp wave contrast
        val softWhite = XmbBackdropResolver.resolve(
            colorTheme = XmbColorTheme.SOFT_WHITE,
            variant = XmbGradientVariant.PS3_SILK_HORIZON,
            darkTheme = true,
        )
        assertTrue(softWhite.isSoftWhiteMode)
        assertTrue("Soft white must stay below blinding pure white", softWhite.cornerBottomRight.red < 0.92f)
        assertTrue("Wave core must contrast clearly against soft white", softWhite.ribbonCore.red < 0.45f)

        // PS3 Original Calendar varies across months
        val jan = XmbBackdropResolver.resolve(
            colorTheme = XmbColorTheme.DEFAULT,
            variant = XmbGradientVariant.PS3_ORIGINAL_DYNAMIC,
            darkTheme = true,
            monthIndex0To11 = 0,
            hourOfDay0To23 = 14,
        )
        val dec = XmbBackdropResolver.resolve(
            colorTheme = XmbColorTheme.DEFAULT,
            variant = XmbGradientVariant.PS3_ORIGINAL_DYNAMIC,
            darkTheme = true,
            monthIndex0To11 = 11,
            hourOfDay0To23 = 14,
        )
        assertTrue("Jan and Dec Sony calendar themes should differ", jan.midSweep != dec.midSweep)
    }

    // 5. Squig.link crawler, FR parser, 64-band 1Hz-28kHz PEQ, and Squig defaults
    @Test
    fun squigLinkCrawlerAutoEqAndWideRangePeqWork() {
        assertTrue(SquigLinkCrawler.officialIndexedSeedSites.size >= 20)
        assertTrue(SquigLinkCrawler.unindexedCommunitySites.size >= 15)

        val custom = SquigLinkCrawler.buildCustomSubdomainSite("https://MyCustomIem.squig.link/path")
        assertNotNull(custom)
        assertEquals("mycustomiem", custom!!.subdomain)
        assertEquals("https://mycustomiem.squig.link", custom.baseUrl)
        assertEquals(SquigSiteOrigin.CUSTOM_SUBDOMAIN, custom.origin)
        assertNull(SquigLinkCrawler.buildCustomSubdomainSite("invalid host with spaces!!"))

        val samplePhoneBook = """
            [
              {
                "name": "Moondrop",
                "phones": [
                  { "name": "Blessing 3", "file": "Moondrop Blessing 3" },
                  { "name": "Dusk", "file": ["Dusk Analog", "Dusk DSP"], "suffix": ["Analog", "DSP"] }
                ]
              }
            ]
        """.trimIndent()
        val parsedPhones = SquigLinkCrawler.parsePhoneBookJson(custom, samplePhoneBook)
        assertEquals(3, parsedPhones.size)
        assertEquals("Moondrop Blessing 3", parsedPhones[0].displayLabel)

        val rawFr = """
            * Measurement exported
            20 84.2
            100 83.0
            1000 80.0
            3000 88.5
            10000 76.0
        """.trimIndent()
        val frPoints = SquigLinkCrawler.parseFrText(rawFr)
        assertEquals(5, frPoints.size)
        // Normalized around 1 kHz (0 dB at 1 kHz)
        val normalizedFr = SquigLinkCrawler.normalizeCurveAt1kHz(frPoints)
        val at1k = normalizedFr.first { abs(it.freqHz - 1000f) < 1f }
        assertEquals(0f, at1k.db, 0.05f)

        // Squig.link default AutoEQ parameters
        val defaults = SquigAutoEqParams.squigDefaults()
        assertEquals(10, defaults.bandCount)
        assertEquals(20f, defaults.minFreqHz, 0.01f)
        assertEquals(10_000f, defaults.maxFreqHz, 0.01f)
        assertEquals(-12f, defaults.minGainDb, 0.01f)
        assertEquals(12f, defaults.maxGainDb, 0.01f)
        assertEquals(0.5f, defaults.minQ, 0.01f)
        assertEquals(5.0f, defaults.maxQ, 0.01f)

        // Wide PEQ bounds (64 bands, 1Hz-28kHz, ±30 dB, Q 0.05-40)
        assertEquals(64, PeqEngine.MAX_BANDS)
        assertEquals(1f, PeqEngine.MIN_FREQ_HZ, 0.01f)
        assertEquals(28_000f, PeqEngine.MAX_FREQ_HZ, 0.01f)
        assertEquals(0.05f, PeqEngine.MIN_Q, 0.001f)
        assertEquals(40f, PeqEngine.MAX_Q, 0.01f)
        assertEquals(30f, PeqEngine.MAX_UI_GAIN_DB, 0.01f)

        // AutoEQ solves a 64-band preset cleanly and produces finite biquad responses even at 1 Hz and 28 kHz
        val target = SquigLinkCrawler.builtInTargets.first()
        val measurement = SquigFrCurve("m1", "Test IEM", "Test", frPoints)
        val solved = SquigAutoEq.solveAutoEq(measurement, target, defaults.copy(bandCount = 64))
        assertTrue(solved.bands.isNotEmpty())
        assertTrue(solved.bands.size <= PeqEngine.MAX_BANDS)

        val extremeBand = PeqBand(true, FilterKind.PEAKING, 28_000f, 6f, 1.41f)
        val magAt48k = PeqEngine.responseDb(PeqPreset("Extreme", 0f, listOf(extremeBand)), 48_000, 1000f)
        assertTrue("28 kHz band on 48 kHz stream must clamp below Nyquist without NaN", magAt48k.isFinite())
    }

    // 6. Library long-press Sort-By options, Split Canvas toggles default OFF, & Modular App UI Shell
    @Test
    fun librarySortBySplitCanvasDefaultsAndAppUiShellWork() {
        val defaults = UserSettings()
        assertFalse("Canvas on Now Playing Poster defaults OFF", defaults.canvasOnNowPlayingPoster)
        assertFalse("Canvas on Home Hero defaults OFF", defaults.canvasOnHomeHero)
        assertEquals(AppUiShell.XROSS_MEDIA_BAR, defaults.appUiShell)
        assertEquals(AppUiShell.XROSS_MEDIA_BAR, AppUiShell.fromStoredName("ALTERNATIVE_PREVIEW"))
        assertEquals(LibrarySortBy.TITLE, defaults.librarySortBy)

        val tracks = listOf(
            LibraryTrack(
                id = "a", title = "Zebra", artist = "Beta", album = "First",
                codec = LocalCodec.MP3, format = AudioFormat(44_100, 16, 2),
                durationMs = 120_000L, bitrateKbps = 320, addedAtMs = 100L,
            ),
            LibraryTrack(
                id = "b", title = "Alpha", artist = "Alpha Artist", album = "Second",
                codec = LocalCodec.FLAC, format = AudioFormat(192_000, 24, 2),
                durationMs = 300_000L, bitrateKbps = 4600, addedAtMs = 500L,
            ),
        )
        val byTitle = buildCategoryItems(queue = tracks, category = LibraryCategory.SONGS, sortDescending = false, sortBy = LibrarySortBy.TITLE).second
        assertEquals("Alpha", byTitle.first().title)

        val bySampleRateDesc = buildCategoryItems(queue = tracks, category = LibraryCategory.SONGS, sortDescending = false, sortBy = LibrarySortBy.SAMPLE_RATE).second
        assertEquals("Alpha", bySampleRateDesc.first().title)

        val byDurationAsc = buildCategoryItems(queue = tracks, category = LibraryCategory.SONGS, sortDescending = false, sortBy = LibrarySortBy.DURATION).second
        assertEquals("Zebra", byDurationAsc.first().title)
    }
}
