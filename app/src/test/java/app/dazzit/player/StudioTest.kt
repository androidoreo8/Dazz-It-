package app.dazzit.player

import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PeqProcessor
import org.junit.Assert.*
import org.junit.Test

class StudioTest {
    private val band = "Filter 1: ON PK Fc 1000 Hz Gain -6 dB Q 1"

    @Test fun leftFilterNeverTouchesRight() {
        val preset = PeqEngine.parseText("Side", "Channel: L\n$band")
        val frames = floatArrayOf(.5f, .5f, 0f, 0f)
        PeqProcessor(preset, 48000, 2).processInterleaved(frames)
        assertTrue(frames[0] < frames[1])
        assertEquals(.5f, frames[1], 0f)
        assertEquals(0f, frames[3], 0f)
    }

    @Test fun stereoExportAndSharedHeadroom() {
        val p = PeqEngine.parseText("LR", "Channel: L\n$band\nChannel: R\n" + band.replace("-6","6"))
        assertEquals(p, PeqEngine.parseText("LR", PeqEngine.toText(p)))
        assertEquals(-6f, PeqEngine.recommendedPreampDb(p, 48000), .08f)
    }

    @Test fun limitsApplyIndependently() {
        val full = List(64) { band }.joinToString("\n")
        val stereo = "Channel: L\n$full\nChannel: R\n$full"
        assertEquals(128, PeqEngine.parseText("LR", stereo).bands.size)
        assertTrue(runCatching { PeqEngine.parseText("LR", "$stereo\nChannel: ALL\n$band") }.isFailure)
    }
}
