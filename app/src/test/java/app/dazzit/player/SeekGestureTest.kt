package app.dazzit.player

import app.dazzit.player.ui.components.SeekAxis
import app.dazzit.player.ui.components.seekAxis
import app.dazzit.player.ui.components.seekDragTarget
import app.dazzit.player.ui.components.seekTapTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class SeekGestureTest {
    private fun axis(dx: Float, dy: Float, volume: Boolean = true) = seekAxis(dx, dy, 6f, 32f, volume)

    @Test fun slantedSwipesStillSeek() {
        assertEquals(SeekAxis.SEEK, axis(20f, 25f))
        assertEquals(SeekAxis.SEEK, axis(-8f, 14f))
        assertEquals(SeekAxis.UNDECIDED, axis(2f, 20f))
        assertEquals(SeekAxis.VOLUME, axis(4f, -40f))
        assertEquals(SeekAxis.UNDECIDED, axis(2f, 80f, volume = false))
        assertEquals(SeekAxis.SEEK, axis(8f, 80f, volume = false))
    }

    @Test fun grabbingTheThumbNeverMakesItJump() {
        val start = 0.5f
        assertEquals(0.5f, seekDragTarget(start, 520f, 520f, 1000f, 0f, false, true), 1e-4f)
        assertEquals(0.6f, seekDragTarget(start, 520f, 620f, 1000f, 0f, false, true), 1e-4f)
        assertEquals(0.62f, seekDragTarget(start, 100f, 620f, 1000f, 0f, false, false), 1e-4f)
        assertEquals(1f, seekDragTarget(start, 520f, 5000f, 1000f, 0f, false, true), 0f)
    }

    @Test fun theCentredWaveFollowsTheFinger() {
        assertEquals(0.4f, seekDragTarget(0.5f, 300f, 410f, 1000f, 0f, true, false), 1e-4f)
        assertEquals(0.6f, seekTapTarget(0.5f, 610f, 1000f, 0f, true), 1e-4f)
        assertEquals(0.25f, seekTapTarget(0.9f, 256f, 1012f, 6f, false), 1e-3f)
    }
}
