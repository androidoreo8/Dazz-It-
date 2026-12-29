package app.dazzit.player

import app.dazzit.player.core.dsp.DspProjectBundle
import app.dazzit.player.core.dsp.decodeBundle
import app.dazzit.player.core.dsp.encodeBundle
import app.dazzit.player.core.dsp.estimateDspLatency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DspProjectBundleTest {

    @Test
    fun roundTripWithoutIr() {
        val original = DspProjectBundle(
            name = "Studio Warm",
            peqPresetText = "Preamp: -2.0 dB\nFilter 1: ON PK Fc 100 Hz Gain 2.0 dB Q 1.0",
            leftTrimDb = -0.5f,
            rightTrimDb = 0.5f,
            crossfeedLevel = "MEDIUM",
            iso226Enabled = true,
            iso226Strength = 0.7f,
            limiterEnabled = true,
            limiterCeilingDb = -1.5f,
            ditherEnabled = true,
            ditherShape = "NOISE_SHAPED",
            ditherBitDepth = 24,
            tubeEnabled = true,
            r2rEnabled = false,
        )
        val encoded = encodeBundle(original)
        val decoded = decodeBundle(encoded)
        assertNotNull(decoded)
        assertEquals(original, decoded)
    }

    @Test
    fun roundTripWithIr() {
        val original = DspProjectBundle(
            name = "Hall IR",
            irWavName = "concert_hall.wav",
            irWavBase64 = "UklGRiQAAABXQVZFZm10IBAAAAABAAEAQB8AAIA+AAACABAAZGF0YQAAAAA=",
        )
        val encoded = encodeBundle(original)
        val decoded = decodeBundle(encoded)
        assertNotNull(decoded)
        assertEquals("concert_hall.wav", decoded?.irWavName)
        assertEquals(original.irWavBase64, decoded?.irWavBase64)
    }

    @Test
    fun rejectsMalformedJsonAndWrongSchemaVersion() {
        assertNull(decodeBundle(""))
        assertNull(decodeBundle("{not valid json"))
        assertNull(decodeBundle("""{"schemaVersion": 99, "name": "Future"}"""))
    }

    @Test
    fun rejectsOversizedIrBlob() {
        val oversized = "A".repeat(DspProjectBundle.MAX_IR_BASE64_LENGTH + 1)
        val json = """{"schemaVersion":1,"name":"Big IR","irWavName":"huge.wav","irWavBase64":"$oversized"}"""
        assertNull(decodeBundle(json))
    }

    @Test
    fun clampsOutOfRangeNumericFields() {
        val json = """
            {
              "schemaVersion": 1,
              "name": "   Extreme   ",
              "leftTrimDb": 99.0,
              "rightTrimDb": -99.0,
              "iso226Strength": 5.0,
              "limiterCeilingDb": 10.0,
              "ditherBitDepth": 64
            }
        """.trimIndent()
        val decoded = decodeBundle(json)
        assertNotNull(decoded)
        assertEquals("Extreme", decoded!!.name)
        assertEquals(24f, decoded.leftTrimDb)
        assertEquals(-24f, decoded.rightTrimDb)
        assertEquals(1f, decoded.iso226Strength)
        assertEquals(0f, decoded.limiterCeilingDb)
        assertEquals(32, decoded.ditherBitDepth)
    }

    @Test
    fun latencyEstimatorReflectsActiveStagesAndWeakChipset() {
        val allOff = estimateDspLatency(
            sampleRateHz = 48_000,
            bufferFrames = 256,
            hasPeq = false,
            hasCrossfeed = false,
            hasIso226 = false,
            hasLimiter = false,
            limiterLookaheadMs = 5f,
            hasConvolver = false,
            irLengthFrames = 0,
            hasTexture = false,
            hasDither = false,
            weakChipset = false,
        )
        assertEquals(0, allOff.activeStageCount)
        assertEquals(0, allOff.estimatedLoadPercent)
        assertTrue(allOff.estimatedLatencyMs > 0f)

        val heavyNormal = estimateDspLatency(
            sampleRateHz = 48_000,
            bufferFrames = 256,
            hasPeq = true,
            hasCrossfeed = false,
            hasIso226 = false,
            hasLimiter = true,
            limiterLookaheadMs = 5f,
            hasConvolver = true,
            irLengthFrames = 4096,
            hasTexture = false,
            hasDither = false,
            weakChipset = false,
        )
        val heavyWeak = estimateDspLatency(
            sampleRateHz = 48_000,
            bufferFrames = 256,
            hasPeq = true,
            hasCrossfeed = false,
            hasIso226 = false,
            hasLimiter = true,
            limiterLookaheadMs = 5f,
            hasConvolver = true,
            irLengthFrames = 4096,
            hasTexture = false,
            hasDither = false,
            weakChipset = true,
        )
        assertEquals(3, heavyNormal.activeStageCount)
        assertTrue(heavyNormal.estimatedLatencyMs > allOff.estimatedLatencyMs + 5f)
        assertTrue(heavyWeak.estimatedLoadPercent > heavyNormal.estimatedLoadPercent)
    }
}
