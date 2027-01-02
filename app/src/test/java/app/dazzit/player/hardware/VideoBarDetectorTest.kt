package app.dazzit.player.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VideoBarDetectorTest {
    private val size = VideoBarLimits.SAMPLE_SIZE

    private fun rgb(v: Int): Int = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    private fun frame(
        top: Int = 0,
        bottom: Int = 0,
        left: Int = 0,
        right: Int = 0,
        fill: (x: Int, y: Int) -> Int = { x, y -> rgb(if ((x + y) % 2 == 0) 110 else 150) },
        barValue: Int = 4,
    ): IntArray {
        val out = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val inBar = y < top || y >= size - bottom || x < left || x >= size - right
                out[y * size + x] = if (inBar) rgb(barValue) else fill(x, y)
            }
        }
        return out
    }

    private fun runFrames(frames: List<IntArray>): VideoBars? {
        val session = VideoBarSession()
        for (pixels in frames) {
            val decided = session.offer(measureVideoBars(pixels, size, size))
            if (decided != null) return decided
        }
        return session.result
    }

    @Test
    fun detectsSymmetricLetterboxAndZoomsToFill() {
        val letterbox = frame(top = 8, bottom = 8, barValue = 8)
        val result = checkNotNull(runFrames(listOf(letterbox, letterbox, letterbox)))
        assertEquals(0f, result.horizontal, 0.001f)
        assertEquals(8f / size, result.vertical, 0.001f)

        val zoom = videoBarZoom(w = 1000, h = 1000, vw = 1600, vh = 900, bars = result, fit = false, circle = false)
        assertTrue("Expected zoom > 1.3 for 12.5% letterbox in square viewport, got $zoom", abs(zoom - 4f / 3f) < 0.01f)
        assertEquals(1f, videoBarZoom(1000, 1000, 1600, 900, result, fit = true, circle = false), 0.0001f)
        assertEquals(1f, videoBarZoom(1000, 1000, 1600, 900, result, fit = false, circle = true), 0.0001f)
    }

    @Test
    fun detectsSymmetricPillarbox() {
        val pillarbox = frame(left = 8, right = 8)
        val result = checkNotNull(runFrames(listOf(pillarbox, pillarbox, pillarbox)))
        assertEquals(8f / size, result.horizontal, 0.001f)
        assertEquals(0f, result.vertical, 0.001f)

        val zoom = videoBarZoom(w = 1600, h = 900, vw = 1600, vh = 900, bars = result, fit = false, circle = false)
        assertEquals(4f / 3f, zoom, 0.01f)
    }

    @Test
    fun detectsBothLetterboxAndPillarbox() {
        val windowbox = frame(top = 7, bottom = 7, left = 9, right = 9)
        val result = checkNotNull(runFrames(listOf(windowbox, windowbox, windowbox)))
        assertEquals(9f / size, result.horizontal, 0.001f)
        assertEquals(7f / size, result.vertical, 0.001f)
    }

    @Test
    fun darkSceneAndNightShotNeverCrop() {
        val pitchBlack = frame(fill = { _, _ -> rgb(2) })
        val nightShot = frame(fill = { x, y -> if (x == 32 && y == 32) rgb(250) else rgb(14) })
        assertEquals(BarSampleKind.TOO_DARK, measureVideoBars(pitchBlack, size, size).kind)
        assertEquals(BarSampleKind.TOO_DARK, measureVideoBars(nightShot, size, size).kind)

        val result = checkNotNull(runFrames(List(VideoBarLimits.MAX_TRIES) { nightShot }))
        assertTrue(result.isEmpty)
    }

    @Test
    fun fadeInWaitsForBrightFramesThenDetectsBars() {
        val dark1 = frame(fill = { _, _ -> rgb(0) })
        val dark2 = frame(fill = { _, _ -> rgb(20) })
        val dim3 = frame(fill = { _, _ -> rgb(40) })
        val bright = frame(top = 8, bottom = 8)

        val session = VideoBarSession()
        assertNull(session.offer(measureVideoBars(dark1, size, size)))
        assertNull(session.offer(measureVideoBars(dark2, size, size)))
        assertNull(session.offer(measureVideoBars(dim3, size, size)))
        assertNull(session.offer(measureVideoBars(bright, size, size)))
        assertNull(session.offer(measureVideoBars(bright, size, size)))
        val decided = session.offer(measureVideoBars(bright, size, size))
        assertNotNull(decided)
        assertEquals(8f / size, decided!!.vertical, 0.001f)
        assertEquals(0f, decided.horizontal, 0.001f)
    }

    @Test
    fun rejectsAsymmetricSubtitleBar() {
        val solidBottomOnly = frame(top = 0, bottom = 10)
        val subtitleInBottomBar = frame(
            top = 8,
            bottom = 8,
            fill = { x, y -> rgb(if ((x + y) % 2 == 0) 110 else 150) },
        ).also { pixels ->
            for (y in 58..59) for (x in 20..44) pixels[y * size + x] = rgb(245)
        }
        assertEquals(VideoBars.NONE, measureVideoBars(solidBottomOnly, size, size).bars)
        assertEquals(VideoBars.NONE, measureVideoBars(subtitleInBottomBar, size, size).bars)
        assertEquals(VideoBars.NONE, runFrames(listOf(solidBottomOnly, solidBottomOnly, solidBottomOnly)))
    }

    @Test
    fun fullBrightFrameHasNoBars() {
        val full = frame()
        val result = checkNotNull(runFrames(listOf(full, full, full)))
        assertTrue(result.isEmpty)
        assertEquals(1f, videoBarZoom(1000, 1000, 1600, 900, result, fit = false, circle = false), 0.0001f)
    }

    @Test
    fun rejectsUnplausibleOrUnsteadyBars() {
        val hugeBars = frame(top = 22, bottom = 22)
        assertEquals(BarSampleKind.TOO_DARK, measureVideoBars(hugeBars, size, size).kind)

        val shifting = listOf(
            frame(top = 4, bottom = 4),
            frame(top = 9, bottom = 9),
            frame(top = 14, bottom = 14),
            frame(top = 19, bottom = 19),
            frame(top = 4, bottom = 4),
            frame(top = 14, bottom = 14),
            frame(top = 19, bottom = 19),
            frame(top = 9, bottom = 9),
        )
        assertEquals(VideoBars.NONE, runFrames(shifting))
    }

    @Test
    fun cacheRemembersAndEvictsOldest() {
        val cache = VideoBarCache(maxEntries = 2)
        val b1 = VideoBars(0f, 0.125f)
        val b2 = VideoBars(0.125f, 0f)
        val b3 = VideoBars(0.1f, 0.1f)
        cache.put("v1", b1)
        cache.put("v2", b2)
        assertEquals(b1, cache.get("v1"))
        cache.put("v3", b3)
        assertNull(cache.get("v2"))
        assertEquals(b1, cache.get("v1"))
        assertEquals(b3, cache.get("v3"))
    }
}
