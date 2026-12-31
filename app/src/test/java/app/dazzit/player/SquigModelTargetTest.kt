package app.dazzit.player

import app.dazzit.player.core.dsp.FrPoint
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.SquigAutoEq
import app.dazzit.player.core.dsp.SquigFrCurve
import app.dazzit.player.core.dsp.SquigLinkCrawler
import app.dazzit.player.ui.screens.SquigComparison
import app.dazzit.player.ui.screens.aligned
import app.dazzit.player.ui.screens.localCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SquigModelTargetTest {
    private val flat = SquigFrCurve(
        "a", "Flat IEM", "Lab",
        listOf(FrPoint(20f, 0f), FrPoint(1000f, 0f), FrPoint(20000f, 0f)),
    )
    private val bass = SquigFrCurve(
        "b", "Bass IEM", "Lab",
        listOf(FrPoint(20f, 6f), FrPoint(100f, 6f), FrPoint(300f, 0f), FrPoint(20000f, 0f)),
    )

    @Test fun promotedGraphStaysUniqueAndDoesNotChangeTheOriginalMeasurement() {
        val state = SquigComparison()
        state.add(flat)
        state.add(bass)
        state.selectModel(bass, asTarget = true)
        state.selectModel(bass, asTarget = true)
        state.add(bass)
        assertEquals(flat, state.measurement)
        assertEquals(bass.copy(isTarget = true), state.target)
        assertTrue(requireNotNull(state.target).isModel)
        assertFalse(bass.isTarget)
        assertEquals(2, state.curves.size)
        assertEquals(state.target, state.curves.single { it.id == bass.id })

        // The same cached measurement cannot be used to match an IEM to itself.
        state.selectModel(flat.copy(), asTarget = true)
        assertEquals(flat, state.measurement)
        assertEquals(bass.id, state.target?.id)
        state.selectModel(requireNotNull(state.target), asTarget = false)
        assertEquals(bass, state.measurement)
        assertNull(state.target)
        assertEquals(listOf(flat, bass), state.curves)
    }

    @Test fun delayedLegendTapsCannotSelectAnObsoleteRoleOrRestoreARemovedCurve() {
        val state = SquigComparison()
        state.add(flat)
        state.add(bass)
        state.selectModel(bass, asTarget = true)
        val promoted = requireNotNull(state.target)
        state.activate(bass)
        assertEquals(flat, state.measurement)
        assertEquals(promoted, state.target)
        state.remove(promoted)
        state.activate(promoted)
        assertNull(state.target)
        assertEquals(listOf(flat), state.curves)
    }

    @Test fun pickingTargetFirstAndClearingItKeepsTheSourceIndependent() {
        val state = SquigComparison()
        state.selectModel(bass, asTarget = true)
        assertNull(state.measurement)
        state.add(flat)
        state.remove(requireNotNull(state.target))
        assertNull(state.target)
        assertEquals(flat, state.measurement)
        assertEquals(listOf(flat), state.curves)
    }

    @Test fun identicallyNamedMeasurementsFromDifferentReviewersStayDistinct() {
        val state = SquigComparison()
        val other = flat.copy(id = "other/a", sourceLabel = "Other lab")
        state.add(flat)
        state.selectModel(other, asTarget = true)
        assertEquals(flat, state.measurement)
        assertEquals(other.sourceLabel, state.target?.sourceLabel)
        state.remove(flat)
        assertNull(state.measurement)
        assertEquals(other.id, state.target?.id)
    }

    @Test fun builtInAndImportedTargetsSurviveModelSelectionAndCannotBecomeSources() {
        val state = SquigComparison()
        val builtIn = SquigLinkCrawler.builtInTargets.first()
        val local = localCurve("Reference.txt", "20 5\n1000 0\n20000 -2", target = true)
        state.add(flat)
        state.add(builtIn)
        state.add(local)
        state.selectModel(bass, asTarget = true)
        assertEquals(bass.id, state.target?.id)
        state.selectModel(builtIn, asTarget = false)
        state.selectModel(local, asTarget = false)
        assertEquals(flat, state.measurement)
        state.remove(requireNotNull(state.target))
        assertEquals(builtIn, state.target)
        state.remove(builtIn)
        assertEquals(local, state.target)
        state.remove(local)
        assertNull(state.target)
        assertEquals(listOf(flat), state.curves)
    }

    @Test fun autoEqFollowsTheSelectedDirectionWhenTheTwoIemsTradeRoles() {
        val state = SquigComparison()
        fun relativeBassDb(): Float {
            val source = requireNotNull(state.measurement).aligned(1000f)
            val goal = requireNotNull(state.target).aligned(1000f)
            val preset = SquigAutoEq.solveAutoEq(source, goal, sampleRate = 48000)
            assertEquals("${source.name} → ${goal.name}", preset.name)
            // Subtract the midrange response so automatic preamp headroom cancels out.
            return PeqEngine.responseDb(preset, 48000, 60f) - PeqEngine.responseDb(preset, 48000, 1000f)
        }
        state.add(flat)
        state.selectModel(bass, asTarget = true)
        assertTrue(relativeBassDb() > 2f)
        state.selectModel(requireNotNull(state.target), asTarget = false)
        state.selectModel(flat, asTarget = true)
        assertTrue(relativeBassDb() < -2f)
    }
}
