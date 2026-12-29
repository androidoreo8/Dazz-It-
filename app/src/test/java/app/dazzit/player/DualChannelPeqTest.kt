package app.dazzit.player

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PeqProcessor
import app.dazzit.player.core.dsp.PeqProfiles
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DualChannelPeqTest {
    private val leftBoost = PeqBand(true, FilterKind.PEAKING, 1_000f, 6.0f, 1.41f)
    private val rightCut = PeqBand(true, FilterKind.PEAKING, 1_000f, -6.0f, 1.41f)

    @Test
    fun copyLeftAndRightAndResetTrimsWorkIndependently() {
        val base = PeqPreset(
            name = "Dual",
            preampDb = -2.0f,
            bands = listOf(leftBoost),
            dualChannel = true,
            rightBands = listOf(rightCut),
            leftTrimDb = 1.5f,
            rightTrimDb = -2.5f,
        )
        val lr = base.copyLeftToRight()
        assertEquals(listOf(leftBoost), lr.rightBands)
        assertEquals(1.5f, lr.rightTrimDb, 0.0f)

        val rl = base.copyRightToLeft()
        assertEquals(listOf(rightCut), rl.bands)
        assertEquals(-2.5f, rl.leftTrimDb, 0.0f)

        val reset = base.resetChannelTrims()
        assertEquals(0.0f, reset.leftTrimDb, 0.0f)
        assertEquals(0.0f, reset.rightTrimDb, 0.0f)
    }

    @Test
    fun trimDbClampsRoundsAndHandlesNonFinite() {
        assertEquals(6.0f, PeqPreset.trimDb(9.0f), 0.0f)
        assertEquals(-6.0f, PeqPreset.trimDb(-12.0f), 0.0f)
        assertEquals(1.2f, PeqPreset.trimDb(1.24f), 0.0f)
        assertEquals(0.0f, PeqPreset.trimDb(Float.NaN), 0.0f)
        assertEquals(0.0f, PeqPreset.trimDb(Float.POSITIVE_INFINITY), 0.0f)
        assertEquals(0.0f, PeqPreset.trimDb(0.02f), 0.0f)
    }

    @Test
    fun isFlatTreatsTrimsAndDualChannelFiltersAsNonFlat() {
        assertTrue(PeqPreset("Flat", 0f, emptyList()).isFlat())
        assertTrue(PeqPreset("TinyTrim", 0f, emptyList(), leftTrimDb = 0.02f, rightTrimDb = Float.NaN).isFlat())
        assertFalse(PeqPreset("Trim", 0f, emptyList(), leftTrimDb = 0.5f).isFlat())
        assertFalse(PeqPreset("R", 0f, emptyList(), dualChannel = true, rightBands = listOf(rightCut)).isFlat())
        assertTrue(PeqPreset("InactiveR", 0f, emptyList(), dualChannel = false, rightBands = listOf(rightCut)).isFlat())
    }

    @Test
    fun dualChannelResponseAndProcessorProcessChannelsIndependently() {
        val preset = PeqPreset(
            name = "Stereo",
            preampDb = -6.0f,
            bands = listOf(leftBoost),
            dualChannel = true,
            rightBands = listOf(rightCut),
            leftTrimDb = 1.0f,
            rightTrimDb = -1.0f,
        )
        assertEquals(1.0f, PeqEngine.responseDbForChannel(preset, 48_000, 0, 1_000f), 0.05f)
        assertEquals(-13.0f, PeqEngine.responseDbForChannel(preset, 48_000, 1, 1_000f), 0.05f)

        val frames = 9_600
        val pcm = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = (0.25 * sin(2.0 * PI * 1_000.0 * i / 48_000.0)).toFloat()
            pcm[2 * i] = s
            pcm[2 * i + 1] = s
        }
        PeqProcessor(preset, 48_000, 2).processInterleaved(pcm)

        fun channelRmsDb(ch: Int): Double {
            var sumSq = 0.0
            val count = frames / 2
            for (i in frames / 2 until frames) {
                val x = pcm[2 * i + ch].toDouble()
                sumSq += x * x
            }
            return 20.0 * log10(sqrt(sumSq / count))
        }
        val diffDb = channelRmsDb(0) - channelRmsDb(1)
        assertEquals(14.0, diffDb, 0.25)
    }

    @Test
    fun recommendedPreampAccountsForBothChannelsAndTrims() {
        val dual = PeqPreset(
            name = "HotRight",
            preampDb = 0f,
            bands = emptyList(),
            dualChannel = true,
            rightBands = listOf(PeqBand(true, FilterKind.PEAKING, 2_000f, 5.0f, 1.41f)),
            leftTrimDb = 0f,
            rightTrimDb = 2.0f,
        )
        assertEquals(-7.0f, PeqEngine.recommendedPreampDb(dual, 48_000), 0.1f)

        val sharedWithTrim = PeqPreset(
            name = "TrimOnly",
            preampDb = 0f,
            bands = emptyList(),
            dualChannel = false,
            leftTrimDb = 0f,
            rightTrimDb = 3.5f,
        )
        assertEquals(-3.5f, PeqEngine.recommendedPreampDb(sharedWithTrim, 48_000), 0.05f)
    }

    @Test
    fun jsonRoundTripPreservesDualChannelAndTrims() {
        val preset = PeqPreset(
            name = "Room",
            preampDb = -3.0f,
            bands = listOf(leftBoost),
            dualChannel = true,
            rightBands = listOf(rightCut),
            leftTrimDb = -0.8f,
            rightTrimDb = 2.3f,
        )
        val json = PeqProfiles.toJson(preset)
        val parsed = PeqProfiles.parse("", json)
        assertEquals(preset, parsed)

        val trimOnly = PeqProfiles.parse("", """{"name":"Trim","filters":[],"leftTrimDb":1.5,"rightTrimDb":-1.0}""")
        assertEquals(1.5f, trimOnly.leftTrimDb, 0.0f)
        assertEquals(-1.0f, trimOnly.rightTrimDb, 0.0f)
    }

    @Test
    fun dspChainComposerPreservesDualChannelAndAppendsSharedStagesToBothEars() {
        val preset = PeqPreset(
            name = "DualChain",
            preampDb = -1.0f,
            bands = listOf(leftBoost),
            dualChannel = true,
            rightBands = listOf(rightCut),
            leftTrimDb = 0.5f,
            rightTrimDb = -0.5f,
        )
        val extras = DspToneAndGraphicState(toneEnabled = true, bassDb = 3.0f)
        val composed = DspChainComposer.composeEffectivePreset(true, preset, extras)
        assertNotNull(composed)
        assertTrue(composed!!.dualChannel)
        assertEquals(2, composed.bands.size)
        assertEquals(2, composed.rightBands.size)
        assertEquals(FilterKind.LOW_SHELF, composed.bands.last().kind)
        assertEquals(FilterKind.LOW_SHELF, composed.rightBands.last().kind)
        assertEquals(0.5f, composed.leftTrimDb, 0.0f)
        assertEquals(-0.5f, composed.rightTrimDb, 0.0f)
        assertTrue(DspChainComposer.changesAudio(true, preset, extras))
    }
}
