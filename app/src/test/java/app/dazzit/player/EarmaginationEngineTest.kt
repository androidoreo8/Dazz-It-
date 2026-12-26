package app.dazzit.player

import app.dazzit.player.core.EarmaginationEngine
import app.dazzit.player.core.EarmaginationState
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.dsp.FrPoint
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.SquigAutoEq
import app.dazzit.player.core.dsp.SquigFrCurve
import app.dazzit.player.core.dsp.SquigPhoneEntry
import app.dazzit.player.core.dsp.SquigReviewerSite
import app.dazzit.player.core.dsp.SquigSiteOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarmaginationEngineTest {

    private val crinacle = SquigReviewerSite(
        subdomain = "crinacle",
        displayName = "Crinacle",
        baseUrl = "https://crinacle.squig.link",
        dataPath = "data",
        origin = SquigSiteOrigin.OFFICIAL_INDEXED,
    )
    private val crinacleHeadphones = SquigReviewerSite(
        subdomain = "crinacle",
        displayName = "Crinacle Headphones",
        baseUrl = "https://crinacle.squig.link/headphones",
        dataPath = "data",
        origin = SquigSiteOrigin.OFFICIAL_INDEXED,
    )
    private val hbb = SquigReviewerSite(
        subdomain = "hbb",
        displayName = "HBB",
        baseUrl = "https://hbb.squig.link",
        dataPath = "data",
        origin = SquigSiteOrigin.OFFICIAL_INDEXED,
    )
    private val akros = SquigReviewerSite(
        subdomain = "akros",
        displayName = "akros",
        baseUrl = "https://akros.squig.link",
        dataPath = "data",
        origin = SquigSiteOrigin.OFFICIAL_INDEXED,
    )

    private val sourceCrin = SquigPhoneEntry(crinacle, "Moondrop", "Blessing 3", "Moondrop Blessing 3")
    private val targetCrin = SquigPhoneEntry(crinacle, "Sennheiser", "IE 600", "Sennheiser IE 600")
    private val hpCrin = SquigPhoneEntry(crinacleHeadphones, "Sennheiser", "HD 600", "Sennheiser HD 600")
    private val targetHbb = SquigPhoneEntry(hbb, "Sennheiser", "IE 600", "Sennheiser IE 600")

    private fun curve(id: String, name: String, vararg points: Pair<Float, Float>): SquigFrCurve =
        SquigFrCurve(
            id = id,
            name = name,
            sourceLabel = "test",
            points = points.map { FrPoint(it.first, it.second) },
        )

    @Test
    fun sortsReviewersAlphabeticallyCaseInsensitivelyAndDeduplicatesDatabaseKey() {
        val duplicateCrinacle = crinacle.copy(baseUrl = "HTTPS://CRINACLE.SQUIG.LINK/")
        val sorted = EarmaginationEngine.sortReviewersAlphabetically(
            listOf(hbb, crinacle, duplicateCrinacle, akros, crinacleHeadphones),
        )
        assertEquals(
            listOf("akros", "Crinacle", "Crinacle Headphones", "HBB"),
            sorted.map { it.displayName },
        )
    }

    @Test
    fun filtersModelsToLockedDatabaseAndRejectsMismatchedPairs() {
        val allEntries = listOf(targetCrin, targetHbb, hpCrin, sourceCrin)

        val lockedToCrin = EarmaginationEngine.filterModelsForDatabase(crinacle, allEntries)
        assertEquals(
            listOf("Moondrop Blessing 3", "Sennheiser IE 600"),
            lockedToCrin.map { it.displayLabel },
        )

        val filteredByQuery = EarmaginationEngine.filterModelsForDatabase(crinacle, allEntries, query = "blessing")
        assertEquals(listOf(sourceCrin), filteredByQuery)

        assertTrue(EarmaginationEngine.isCompatiblePair(sourceCrin, targetCrin))
        assertFalse(EarmaginationEngine.isCompatiblePair(sourceCrin, targetHbb))
        assertFalse(EarmaginationEngine.isCompatiblePair(sourceCrin, hpCrin))

        val selected = EarmaginationEngine.selectSourceModel(EarmaginationState(), sourceCrin)
        assertEquals(crinacle, selected.reviewerDatabase)

        val crossDbRejected = runCatching { EarmaginationEngine.selectTargetModel(selected, targetHbb) }
        assertTrue(crossDbRejected.isFailure)

        val sameReviewerOtherRigRejected = runCatching { EarmaginationEngine.selectTargetModel(selected, hpCrin) }
        assertTrue(sameReviewerOtherRigRejected.isFailure)

        val computeMismatchRejected = runCatching {
            EarmaginationEngine.computeFromCurves(
                sourceModel = sourceCrin,
                targetModel = targetHbb,
                sourceCurve = curve("s", "Source", 20f to 0f, 1000f to 0f, 20000f to 0f),
                targetCurve = curve("t", "Target", 20f to 0f, 1000f to 0f, 20000f to 0f),
            )
        }
        assertTrue(computeMismatchRejected.isFailure)

        val switchedDb = EarmaginationEngine.selectDatabase(selected, hbb)
        assertEquals(hbb, switchedDb.reviewerDatabase)
        assertNull(switchedDb.sourceModel)
        assertNull(switchedDb.targetModel)
        assertTrue(switchedDb.bands.isEmpty())
        assertTrue(switchedDb.deltaCurve.isEmpty())
        assertEquals(0f, switchedDb.preampDb, 0.001f)
    }

    @Test
    fun computesTargetMinusSourceDeltaCurveAndSafeAutoPreampWithManualAdjustment() {
        val sourceCurve = curve(
            "s",
            "Source",
            20f to 0f,
            100f to 2f,
            1000f to 0f,
            3000f to -2f,
            20000f to 0f,
        )
        val targetCurve = curve(
            "t",
            "Target",
            20f to 6f,
            100f to 4f,
            1000f to 0f,
            3000f to 4f,
            20000f to -3f,
        )

        val delta = EarmaginationEngine.computeDeltaCurve(sourceCurve, targetCurve, steps = 128)
        assertEquals(129, delta.size)
        for (pt in delta) {
            val expected = SquigAutoEq.interpolateDb(targetCurve.points, pt.freqHz) -
                SquigAutoEq.interpolateDb(sourceCurve.points, pt.freqHz)
            assertEquals(expected, pt.db, 0.001f)
        }
        assertEquals(6f, SquigAutoEq.interpolateDb(delta, 20f), 0.01f)
        assertEquals(2f, SquigAutoEq.interpolateDb(delta, 100f), 0.15f)
        assertEquals(0f, SquigAutoEq.interpolateDb(delta, 1000f), 0.15f)
        assertEquals(6f, SquigAutoEq.interpolateDb(delta, 3000f), 0.25f)
        assertEquals(-3f, SquigAutoEq.interpolateDb(delta, 20000f), 0.01f)

        val state = EarmaginationEngine.computeFromCurves(
            sourceModel = sourceCrin,
            targetModel = targetCrin,
            sourceCurve = sourceCurve,
            targetCurve = targetCurve,
            sampleRate = 48_000,
            enabled = true,
        )
        assertTrue(state.bands.isNotEmpty())
        assertTrue(state.preampDb <= 0f)
        val rawRecommended = PeqEngine.recommendedPreampDb(state.toPeqPreset().copy(preampDb = 0f), 48_000)
        assertTrue(
            "Auto preamp (${state.preampDb}) must be <= raw recommended ($rawRecommended) for clipping safety",
            state.preampDb <= rawRecommended + 0.001f,
        )
        assertTrue(state.requiresBitPerfectWarning)

        val adjusted = EarmaginationEngine.withPreamp(state, -1.5f)
        assertEquals(-1.5f, adjusted.preampDb, 0.001f)
        val clampedHigh = EarmaginationEngine.withPreamp(state, 99f)
        assertEquals(PeqEngine.MAX_UI_GAIN_DB, clampedHigh.preampDb, 0.001f)

        val restored = EarmaginationEngine.resetAutoPreamp(adjusted, sampleRate = 48_000)
        assertEquals(state.preampDb, restored.preampDb, 0.001f)
    }

    @Test
    fun triggersBitPerfectWarningOnlyWhenEnabledAndAudioChanges() {
        val flatBands = listOf(PeqBand(true, FilterKind.PEAKING, 1000f, 0f, 1.41f))
        val boostedBands = listOf(PeqBand(true, FilterKind.PEAKING, 1000f, 3.0f, 1.41f))

        assertFalse(EarmaginationEngine.requiresBitPerfectWarning(enabled = false, preampDb = -3f, bands = boostedBands))
        assertFalse(EarmaginationEngine.requiresBitPerfectWarning(enabled = true, preampDb = 0f, bands = flatBands))
        assertTrue(EarmaginationEngine.requiresBitPerfectWarning(enabled = true, preampDb = -1f, bands = flatBands))
        assertTrue(EarmaginationEngine.requiresBitPerfectWarning(enabled = true, preampDb = 0f, bands = boostedBands))

        val identicalCurve = curve("same", "Same", 20f to 1f, 1000f to 0f, 20000f to -1f)
        val flatState = EarmaginationEngine.computeFromCurves(
            sourceModel = sourceCrin,
            targetModel = targetCrin,
            sourceCurve = identicalCurve,
            targetCurve = identicalCurve,
            enabled = true,
        )
        assertEquals(0f, flatState.preampDb, 0.001f)
        assertFalse(flatState.requiresBitPerfectWarning)

        val disabledBoost = EarmaginationEngine.setEnabled(
            flatState.copy(bands = boostedBands, preampDb = -3f, requiresBitPerfectWarning = true),
            enabled = false,
        )
        assertFalse(disabledBoost.requiresBitPerfectWarning)
        assertTrue(EarmaginationEngine.setEnabled(disabledBoost, enabled = true).requiresBitPerfectWarning)
    }
}
