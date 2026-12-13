package app.dazzit.player.hardware

import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.EqChannel
import app.dazzit.player.core.TextureMode
import app.dazzit.player.core.dsp.AdvancedDsp
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PeqProcessor
import org.junit.Assert.*
import org.junit.Test

class PlaybackBridgeTest {
    private val band = "Filter 1: ON PK Fc 1000 Hz Gain -6 dB Q 1"

    @Test fun stereoPresetRoundTrip() {
        val p = PeqEngine.parseText("Studio.txt",
            "# DazzIt: 432\n# DazzIt: VINYL 25 4\nChannel: L\n$band\nChannel: R\n" +
                band.replace("-6", "4") + "\nChannel: ALL\n$band")
        assertEquals("Studio", p.name)
        assertTrue(p.tuned432)
        assertEquals(TextureMode.VINYL, p.texture.mode)
        assertEquals(4, p.texture.grain)
        assertEquals(listOf(-6f,-6f), AdvancedDsp.channel(p, EqChannel.L).map { it.gainDb })
        assertEquals(listOf(4f,-6f), AdvancedDsp.channel(p, EqChannel.R).map { it.gainDb })
        assertEquals(p, PeqEngine.parseText(p.name, PeqEngine.toText(p)))
    }

    @Test fun stereoFallbackDoesNotLeak() {
        val p = PeqEngine.parseText("Left", "Channel: L\n$band")
        val samples = floatArrayOf(1f, 1f, 0f, 0f)
        PeqProcessor(p, 48000, 2).processInterleaved(samples)
        assertTrue(samples[0] < samples[1])
        assertEquals(0f, samples[3], 0f)
    }

    @Test fun protectedPreampUsesLouderChannel() {
        val p = PeqEngine.parseText("Stereo", "Channel: L\n$band\nChannel: R\n" + band.replace("-6", "6"))
        assertEquals(-6f, PeqEngine.guarded(p, 48000).preampDb, .05f)
        assertEquals(-9f, PeqEngine.guarded(p.copy(preampDb = -9f), 48000).preampDb, 0f)
    }

    @Test fun limitAndInvalidInputs() {
        val full = List(64) { band }.joinToString("\n")
        assertEquals(64, PeqEngine.parseText("Full", full).bands.size)
        listOf("$full\n$band", "# DazzIt: TUBE 101 0", "Channel: Rear",
            "# DazzIt: GRAPHIC NaN").forEach {
            assertThrows(DazzitException.InvalidPreset::class.java) { PeqEngine.parseText("Bad", "$it\n$band") }
        }
    }
}
