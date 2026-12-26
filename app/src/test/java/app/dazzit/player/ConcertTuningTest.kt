package app.dazzit.player

import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.Tuning432Processor
import app.dazzit.player.core.dsp.Tuning432Settings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class ConcertTuningTest {
    @Test
    fun legacyJsonKeeps432AndNewSettingsRoundTrip() {
        val legacy = Json.decodeFromString<Tuning432Settings>("""{"enabled":true,"speedChangeEnabled":true}""")
        assertEquals(43_298, legacy.playbackRateHz(44_100))
        assertEquals(1.0, legacy.shiftRatio, 0.0)
        val custom = legacy.copy(referenceHz = 437.5, speedChangeEnabled = false, tempo = 0.94f)
        assertEquals(custom, Json.decodeFromString<Tuning432Settings>(Json.encodeToString(custom)))
        val disabled = custom.copy(enabled = false)
        assertEquals(48_000, disabled.playbackRateHz(48_000))
        assertEquals(1.0, disabled.shiftRatio, 0.0)
    }

    @Test
    fun c5ReferenceIsDistinctFromA444AndTempoCanBeIndependent() {
        val c5 = Tuning432Settings(enabled = true, referenceHz = Tuning432Settings.C5_528_AS_A4)
        assertEquals(528.0, 440 * 2.0.pow(3.0 / 12) * c5.shiftRatio, 1e-9)
        assertTrue(c5.referenceHz < 444.0)
        assertEquals(48_000, c5.playbackRateHz(48_000))
        assertTrue(DspChainComposer.nonEqActive(DspToneAndGraphicState(tuning432 = c5)))
        val slow = c5.copy(tempo = 0.75f)
        assertEquals(36_000, slow.playbackRateHz(48_000))
        assertEquals(c5.pitchRatio, slow.playbackRatio * slow.shiftRatio, 1e-9)
        val linked = slow.copy(speedChangeEnabled = true)
        assertTrue(DspChainComposer.nonEqActive(DspToneAndGraphicState(tuning432 = linked)))
        assertEquals(1.0, linked.shiftRatio, 0.0)
        assertEquals(c5.pitchRatio, linked.playbackRatio, 0.0)
    }

    @Test
    fun livePitchShiftsInBothDirectionsWithoutChangingFrameCount() {
        val processor = Tuning432Processor(48_000, 1)
        for (hz in listOf(415.0, 432.0, Tuning432Settings.C5_528_AS_A4, 480.0)) {
            // 500 Hz spans exactly 24 cycles per delay window, avoiding phase cancellation.
            val samples = FloatArray(96_000) { (0.25 * sin(it * 2 * PI * 500 / 48_000)).toFloat() }
            processor.setShiftRatio(hz / 440.0)
            processor.processPitchShiftInPlace(samples)
            assertTrue(samples.all { it.isFinite() })
            val cycles = (48_000 until samples.size).count { samples[it - 1] <= 0f && samples[it] > 0f }
            assertEquals(500 * hz / 440.0, cycles.toDouble(), 1.0)
        }
    }

    @Test
    fun corruptValuesAreBounded() {
        val settings = Tuning432Settings(true, referenceHz = Double.NaN, tempo = Float.POSITIVE_INFINITY).clamped()
        assertEquals(440.0, settings.referenceHz, 0.0)
        assertEquals(1f, settings.tempo, 0f)
        assertEquals(480.0, settings.copy(referenceHz = 999.0).clamped().referenceHz, 0.0)
        assertEquals(0.75f, settings.copy(tempo = 0f).clamped().tempo, 0f)
    }
}
