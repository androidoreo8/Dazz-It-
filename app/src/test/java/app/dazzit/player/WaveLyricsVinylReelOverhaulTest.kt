package app.dazzit.player

import app.dazzit.player.core.SmartLyricSyncCatalog
import app.dazzit.player.core.alignLinesToTimestamps
import app.dazzit.player.stream.spotify.SpotifyClient
import app.dazzit.player.ui.components.XmbRibbonMath
import app.dazzit.player.ui.screens.computeEdgeTonearmGeometry
import app.dazzit.player.ui.screens.edgeCanvasRotateDegForTip
import app.dazzit.player.ui.screens.shouldAllowOpenReelPlayback
import app.dazzit.player.ui.screens.solveEdgeTonearmAngleDeg
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

class WaveLyricsVinylReelOverhaulTest {

    @Test
    fun silkBandStaysNarrowAndFoldsOver() {
        assertEquals(XmbRibbonMath.MOTE_COUNT, XmbRibbonMath.motes.size)
        for ((w, h) in listOf(1080f to 2340f, 480f to 640f, 2340f to 1080f)) {
            val span = XmbRibbonMath.span(w, h)
            for (ribbon in XmbRibbonMath.ribbons) {
                var folded = false
                var open = false
                for (step in 0..60) {
                    val t = step * 0.5
                    for (i in 0..40) {
                        val x = w * i / 40f
                        val crest = XmbRibbonMath.crestOffset(ribbon, x, t, span)
                        val depth = XmbRibbonMath.sheetDepth(ribbon, x, t, span)
                        assertTrue("Band spreads too far on ${w}x$h", maxOf(kotlin.math.abs(crest), kotlin.math.abs(crest + depth)) < span * 0.30f)
                        if (depth < -1f) folded = true
                        if (depth > 1f) open = true
                    }
                }
                assertTrue("Every sheet must fold and open", folded && open)
            }
        }
    }

    @Test
    fun smartLyricSyncAlignerProducesMonotonicTimestampsWithinDuration() {
        val lines = listOf(
            "First verse starts softly",
            "Second line rises higher",
            "Chorus hits the lights",
            "Final line fades out",
        )
        val durationMs = 120_000L
        val envelope = FloatArray(64) { idx ->
            when {
                idx < 8 -> 0.02f // quiet intro
                idx > 54 -> 0.03f // quiet outro
                else -> 0.75f
            }
        }
        val aligned = SmartLyricSyncCatalog.alignLinesToTimestamps(lines, durationMs, envelope)
        assertEquals(lines.size, aligned.size)
        for (i in aligned.indices) {
            val ts = aligned[i].first
            assertTrue("Timestamp must be inside track duration", ts in 0L until durationMs)
            if (i > 0) {
                assertTrue("Timestamps must strictly increase", ts > aligned[i - 1].first)
            }
        }
        assertTrue("Aligned start should skip quiet intro", aligned.first().first >= 12_000L)
    }

    @Test
    fun smartLyricSyncHoldsIntroWithoutEnvelopeAndIgnoresSingleSpike() {
        val lines = listOf("Line one", "Line two", "Line three", "Line four")
        val noEnv = SmartLyricSyncCatalog.alignLinesToTimestamps(lines, 180_000L, energyEnvelope = null)
        assertEquals(4, noEnv.size)
        assertTrue("Envelope-less alignment must hold during opening melody", noEnv.first().first >= 12_000L)

        val spikyIntro = FloatArray(64) { idx ->
            when {
                idx == 2 -> 0.8f // single drum transient during intro
                idx < 10 -> 0.04f
                idx > 54 -> 0.04f
                else -> 0.8f
            }
        }
        val spikeAligned = SmartLyricSyncCatalog.alignLinesToTimestamps(lines, 128_000L, spikyIntro)
        assertTrue("Single intro transient must not trigger vocals early", spikeAligned.first().first >= 18_000L)

        val shortAligned = SmartLyricSyncCatalog.alignLinesToTimestamps(lines, 5_000L, null)
        assertEquals(4, shortAligned.size)
        assertTrue(shortAligned.all { it.first in 0L until 5_000L })
    }

    @Test
    fun spotifyWebViewResolverKeepsAuthInWebViewAndBlocksExternalHosts() {
        val httpsLogin = SpotifyClient.resolveInWebViewLoginUrl("https://accounts.spotify.com/en/login")
        assertEquals("https://accounts.spotify.com/en/login", httpsLogin)

        val googleChallenge = SpotifyClient.resolveInWebViewLoginUrl("https://www.google.com/recaptcha/api2/anchor")
        assertNotNull(googleChallenge)

        val spotifyScheme = SpotifyClient.resolveInWebViewLoginUrl("spotify://home")
        assertEquals("https://open.spotify.com/", spotifyScheme)

        val intentFallback = SpotifyClient.resolveInWebViewLoginUrl(
            "intent://open.spotify.com/#Intent;scheme=spotify;S.browser_fallback_url=https%3A%2F%2Faccounts.spotify.com%2Fen%2Flogin;end",
        )
        assertEquals("https://accounts.spotify.com/en/login", intentFallback)

        assertNull(SpotifyClient.resolveInWebViewLoginUrl("https://evil.example.org/phish"))
    }

    @Test
    fun openReelPlaybackGateBlocksWheneverUnmountedOrUnthreaded() {
        assertFalse(shouldAllowOpenReelPlayback(leftMounted = false, rightMounted = false, tapeThreaded = false))
        assertFalse(shouldAllowOpenReelPlayback(leftMounted = true, rightMounted = false, tapeThreaded = true))
        assertFalse(shouldAllowOpenReelPlayback(leftMounted = false, rightMounted = true, tapeThreaded = true))
        assertFalse(shouldAllowOpenReelPlayback(leftMounted = true, rightMounted = true, tapeThreaded = false))
        assertTrue(shouldAllowOpenReelPlayback(leftMounted = true, rightMounted = true, tapeThreaded = true))
    }

    @Test
    fun vinylEdgeGeometryUsesInsetAndTonearmTipLandsOnGrooves() {
        val cases = listOf(1080f to 2400f, 2400f to 1080f)
        for ((w, h) in cases) {
            val g = computeEdgeTonearmGeometry(w, h)
            val isLandscape = w > h * 1.1f
            // Portrait framing follows the golden ratio, so the record runs off the top.
            val portraitRadius = minOf(h * 0.46f, w * 0.663f)
            val expectedTopInset = if (isLandscape) h * 0.05f else portraitRadius * -0.236f
            val expectedBottomRim = if (isLandscape) h * 0.93f else portraitRadius * 1.764f
            val expectedRightRim = if (isLandscape) g.discRadiusPx * 1.42f else w * 0.809f
            assertEquals("Top inset", expectedTopInset, g.discCenter.y - g.discRadiusPx, 0.5f)
            assertEquals("Bottom rim", expectedBottomRim, g.discCenter.y + g.discRadiusPx, 0.5f)
            assertEquals("Right rim", expectedRightRim, g.discCenter.x + g.discRadiusPx, 0.5f)

            val localTipX = 38f
            val localTipY = sqrt((g.effectiveArmLenPx * g.effectiveArmLenPx - localTipX * localTipX).coerceAtLeast(1f))

            for (p in listOf(0f, 0.5f, 1f)) {
                val expectedR = g.rOuterGroove + p * (g.rInnerGroove - g.rOuterGroove)
                val targetAngleDeg = solveEdgeTonearmAngleDeg(g.pivot, g.discCenter, g.effectiveArmLenPx, expectedR)
                assertNotNull("Angle must be solvable at p=$p for ${w}x$h", targetAngleDeg)
                val canvasRotRad = edgeCanvasRotateDegForTip(targetAngleDeg!!, localTipX, localTipY) * (PI / 180.0)
                // Transform localTip vector around pivot with Compose Canvas clockwise rotation
                val tipX = g.pivot.x + (localTipX * cos(canvasRotRad) - localTipY * sin(canvasRotRad)).toFloat()
                val tipY = g.pivot.y + (localTipX * sin(canvasRotRad) + localTipY * cos(canvasRotRad)).toFloat()
                val distFromCenter = hypot(tipX - g.discCenter.x, tipY - g.discCenter.y)
                assertEquals(
                    "Visible stylus tip must lie on exact groove radius at p=$p for ${w}x$h",
                    expectedR,
                    distFromCenter,
                    1.0f,
                )
                assertTrue("Stylus must stay on vinyl surface", distFromCenter in g.labelRadiusPx..g.discRadiusPx)
            }
        }
    }
}
