package app.dazzit.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.stream.InnerTubeAuthInterceptor
import app.dazzit.player.stream.InnerTubeSession
import app.dazzit.player.stream.YoutubeArtistResult
import app.dazzit.player.stream.parsePrimaryArtist
import app.dazzit.player.ui.ExploreSearchSessionController
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.ScrollChromeCollapseState
import app.dazzit.player.ui.components.computeExternalCommonTangent
import app.dazzit.player.ui.components.computeRealisticTapePackState
import app.dazzit.player.ui.screens.OsuBeatmapEngine
import app.dazzit.player.ui.screens.OsuObjectKind
import app.dazzit.player.ui.screens.OsuPatternKind
import app.dazzit.player.ui.screens.SongVibeEngine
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
import kotlin.math.abs
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PolishAndYoutubeFixesTest {

    @Test
    fun innerTubeAuthDefaultsToMusicOriginAndSupportsOverride() {
        val session = InnerTubeSession(
            cookieHeader = "SAPISID=abc123; SID=xyz",
            sapisid = "abc123",
            authUser = 0,
        )
        val musicHeaders = InnerTubeAuthInterceptor.buildHeaders(session, timestampSeconds = 1_700_000_000L)
        val ytHeaders = InnerTubeAuthInterceptor.buildHeaders(
            session,
            timestampSeconds = 1_700_000_000L,
            origin = InnerTubeAuthInterceptor.YOUTUBE_ORIGIN,
        )

        assertEquals(InnerTubeAuthInterceptor.MUSIC_ORIGIN, musicHeaders["Origin"])
        assertEquals("${InnerTubeAuthInterceptor.MUSIC_ORIGIN}/", musicHeaders["Referer"])
        assertEquals(InnerTubeAuthInterceptor.MUSIC_ORIGIN, musicHeaders["X-Origin"])
        assertEquals(
            InnerTubeAuthInterceptor.buildSapisidHash("abc123", 1_700_000_000L, InnerTubeAuthInterceptor.MUSIC_ORIGIN),
            musicHeaders["Authorization"],
        )
        assertEquals(InnerTubeAuthInterceptor.YOUTUBE_ORIGIN, ytHeaders["Origin"])
        assertTrue(musicHeaders["Authorization"] != ytHeaders["Authorization"])
    }

    @Test
    fun parsePrimaryArtistRanksExactMatchFirst() {
        val payload = JSONObject().put(
            "contents",
            JSONArray()
                .put(
                    JSONObject().put(
                        "musicResponsiveListItemRenderer",
                        JSONObject()
                            .put(
                                "navigationEndpoint",
                                JSONObject().put(
                                    "browseEndpoint",
                                    JSONObject()
                                        .put("browseId", "UCpartial001")
                                        .put(
                                            "browseEndpointContextSupportedConfigs",
                                            JSONObject().put(
                                                "browseEndpointContextMusicConfig",
                                                JSONObject().put("pageType", "MUSIC_PAGE_TYPE_ARTIST"),
                                            ),
                                        ),
                                ),
                            )
                            .put(
                                "flexColumns",
                                JSONArray()
                                    .put(
                                        JSONObject().put(
                                            "musicResponsiveListItemFlexColumnRenderer",
                                            JSONObject().put(
                                                "text",
                                                JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Daft Punk Tribute"))),
                                            ),
                                        ),
                                    ),
                            ),
                    ),
                )
                .put(
                    JSONObject().put(
                        "musicCardShelfRenderer",
                        JSONObject()
                            .put(
                                "title",
                                JSONObject().put(
                                    "runs",
                                    JSONArray().put(
                                        JSONObject()
                                            .put("text", "Daft Punk")
                                            .put(
                                                "navigationEndpoint",
                                                JSONObject().put(
                                                    "browseEndpoint",
                                                    JSONObject()
                                                        .put("browseId", "UCexact001")
                                                        .put(
                                                            "browseEndpointContextSupportedConfigs",
                                                            JSONObject().put(
                                                                "browseEndpointContextMusicConfig",
                                                                JSONObject().put("pageType", "MUSIC_PAGE_TYPE_ARTIST"),
                                                            ),
                                                        ),
                                                ),
                                            ),
                                    ),
                                ),
                            )
                            .put(
                                "subtitle",
                                JSONObject().put("runs", JSONArray().put(JSONObject().put("text", "Artist • 12M monthly listeners"))),
                            ),
                    ),
                ),
        )

        val artist = parsePrimaryArtist("Daft Punk", payload)
        assertNotNull(artist)
        assertEquals("UCexact001", artist?.browseId)
        assertEquals("Daft Punk", artist?.name)
    }

    @Test
    fun exploreSearchDoesNotCacheEmptyResultsAndPreservesArtist() {
        val controller = ExploreSearchSessionController()
        controller.submitQuery("daft punk")
        controller.recordRemoteResults("daft punk", emptyList(), primaryArtist = null)
        assertFalse(controller.state.value.resultCache.containsKey("daft punk"))
        assertNull(controller.state.value.primaryArtist)

        val artist = YoutubeArtistResult(browseId = "UCdaft", name = "Daft Punk", subtitle = "Artist", avatarUrl = "")
        val sampleTrack = LibraryTrack(
            id = "yt_1",
            title = "Instant Crush",
            artist = "Daft Punk",
            album = "RAM",
            codec = LocalCodec.OPUS,
            format = AudioFormat(48_000, 16, 2),
            durationMs = 337_000L,
            bitrateKbps = 160,
            isReferenceTone = false,
            videoId = "abc",
        )
        controller.recordRemoteResults("daft punk", listOf(sampleTrack), primaryArtist = artist)
        assertTrue(controller.state.value.resultCache.containsKey("daft punk"))
        assertEquals("UCdaft", controller.state.value.primaryArtist?.browseId)
    }

    @Test
    fun cassetteCommonTangentAndLeaderSpliceBlendAreContinuous() {
        val c1 = Offset(100f, 120f)
        val c2 = Offset(320f, 120f)
        val r1 = 58f
        val r2 = 28f
        val (t1, t2) = computeExternalCommonTangent(c1, r1, c2, r2, bottomSide = true)
        assertEquals(r1, hypot(t1.x - c1.x, t1.y - c1.y), 0.05f)
        assertEquals(r2, hypot(t2.x - c2.x, t2.y - c2.y), 0.05f)

        val start = computeRealisticTapePackState(0.0f)
        val midSplice = computeRealisticTapePackState(0.05f)
        val normal = computeRealisticTapePackState(0.50f)
        val end = computeRealisticTapePackState(1.0f)

        assertEquals(1f, start.takeUpLeaderBlend, 0.001f)
        assertTrue(midSplice.takeUpLeaderBlend > 0f && midSplice.takeUpLeaderBlend < 1f)
        assertEquals(0f, normal.takeUpLeaderBlend, 0.001f)
        assertEquals(0f, normal.supplyLeaderBlend, 0.001f)
        assertEquals(1f, end.supplyLeaderBlend, 0.001f)
    }

    @Test
    fun scrollChromeReactsOnlyToConsumedScrollAndManualModeBlocksAutoScroll() {
        val state = ScrollChromeCollapseState()
        // Unconsumed drag at scroll boundary must NOT collapse miniplayer
        state.nestedScrollConnection.onPostScroll(
            consumed = Offset.Zero,
            available = Offset(0f, -120f),
            source = NestedScrollSource.UserInput,
        )
        assertFalse(state.isCollapsed)

        // Real consumed forward scroll collapses miniplayer
        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, -40f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput,
        )
        assertTrue(state.isCollapsed)

        // Small reverse jitter must NOT prematurely expand miniplayer (20px hysteresis)
        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, 12f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput,
        )
        assertTrue(state.isCollapsed)

        // Real consumed reverse scroll past 20px expands miniplayer
        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, 12f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput,
        )
        assertFalse(state.isCollapsed)

        // Manual mode ignores scroll deltas but allows toggle()
        state.setManualMode(true)
        state.nestedScrollConnection.onPostScroll(
            consumed = Offset(0f, -80f),
            available = Offset.Zero,
            source = NestedScrollSource.UserInput,
        )
        assertFalse(state.isCollapsed)
        state.toggle()
        assertTrue(state.isCollapsed)
        state.toggle()
        assertFalse(state.isCollapsed)
    }

    @Test
    fun dazuBalancedDecisionLayerContrastsMelodicCalmVsPercussiveFast() {
        val calmVibe = SongVibeEngine.analyzeTrack(
            title = "Quiet Piano Nocturne",
            artist = "Solo Piano",
            durationMs = 150_000L,
            liveBpm = 72f,
            energyLevel = 0.34f,
            onsetConfidence = 0.35f,
        )
        val fastVibe = SongVibeEngine.analyzeTrack(
            title = "Hyper Drumline Rush",
            artist = "Breakbeat",
            durationMs = 150_000L,
            liveBpm = 154f,
            energyLevel = 0.90f,
            onsetConfidence = 0.92f,
        )

        val calmMap = OsuBeatmapEngine.generateBeatmap(
            trackKey = "calm-test",
            analysis = OsuBeatmapEngine.buildAnalysisFromVibe(calmVibe, 150_000L),
        )
        val fastMap = OsuBeatmapEngine.generateBeatmap(
            trackKey = "fast-test",
            analysis = OsuBeatmapEngine.buildAnalysisFromVibe(fastVibe, 150_000L),
        )

        val calmSliderRatio = calmMap.objects.count { it.kind == OsuObjectKind.SLIDER }.toFloat() / calmMap.objects.size
        val fastSliderRatio = fastMap.objects.count { it.kind == OsuObjectKind.SLIDER }.toFloat() / fastMap.objects.size
        val calmJumpCount = calmMap.objects.count { it.patternKind == OsuPatternKind.JUMP }
        val fastActionCount = fastMap.objects.count {
            it.patternKind == OsuPatternKind.JUMP ||
                it.patternKind == OsuPatternKind.BURST ||
                it.patternKind == OsuPatternKind.STREAM
        }

        assertTrue("Expected calm slider ratio ($calmSliderRatio) > fast ($fastSliderRatio)", calmSliderRatio > fastSliderRatio)
        assertEquals(0, calmJumpCount)
        assertTrue("Expected calm melodic map to allow serene spinner", calmMap.objects.any { it.kind == OsuObjectKind.SPINNER })
        assertTrue("Expected fast percussive map to feature jumps/bursts/streams", fastActionCount > 5)
        assertEquals(calmVibe.bpmEstimate, calmMap.bpm, 0.01f)
    }
}
