package app.dazzit.player.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutRulesTest {
    private val sizes = listOf(
        110 to 48, 110 to 110, 150 to 70, 155 to 92, 180 to 64, 250 to 64, 250 to 110, 320 to 70,
        250 to 180, 150 to 300, 320 to 320, 400 to 420,
    )
    private val many = listOf("previous", "play", "next", "mode", "like", "queue", "lyrics", "search").mapNotNull(WidgetButton::byId)

    @Test
    fun eachSizeGetsItsOwnComposition() {
        assertEquals(WidgetShape.MICRO, widgetShape(110, 48))
        assertEquals(WidgetShape.BAR, widgetShape(320, 70))
        assertEquals(WidgetShape.SQUARE, widgetShape(150, 150))
        assertEquals(WidgetShape.WIDE, widgetShape(300, 150))
        assertEquals(WidgetShape.TALL, widgetShape(150, 300))
    }

    @Test
    fun buttonsAreAlwaysBigEnoughAndNeverOverlap() {
        for ((w, h) in sizes) for (face in WidgetFace.entries) for (pad in listOf(4f, 12f, 28f)) {
            val plan = planPlayer(
                PlayerNeeds(w.toFloat(), h.toFloat(), pad, face, many, lines = 3, textScale = 1.5f, buttonScale = 1.35f, artScale = 1.2f),
            )
            val name = "$face ${w}x$h pad $pad"
            assertTrue(name, plan.buttons.any { it.button == WidgetButton.PLAY })
            plan.buttons.forEachIndexed { i, spot ->
                val f = spot.frame
                assertTrue(name, f.width >= 47.9f && f.height >= 47.9f)
                assertTrue(name, f.left >= -0.6f && f.right <= w + 0.6f && f.top >= -4.6f && f.bottom <= h + 4.6f)
                plan.buttons.drop(i + 1).forEach { assertFalse(name, overlaps(f, it.frame)) }
                plan.text?.let { assertFalse(name, overlaps(f, it)) }
                plan.progress?.let { assertFalse(name, overlaps(f, it)) }
            }
        }
    }

    private fun overlaps(a: Frame, b: Frame) =
        minOf(a.right, b.right) - maxOf(a.left, b.left) > 0.6f && minOf(a.bottom, b.bottom) - maxOf(a.top, b.top) > 0.6f

    @Test
    fun playIsTheLastButtonToGo() {
        assertEquals(listOf(WidgetButton.PLAY), fitButtons(many, 1))
        assertEquals(listOf(WidgetButton.PLAY, WidgetButton.NEXT), fitButtons(many, 2))
        assertEquals(many.take(3), fitButtons(many, 3))
        assertEquals(many, fitButtons(many, 20))
    }

    @Test
    fun coversStayInsideTheWidget() {
        for ((w, h) in sizes) for (look in WidgetLibraryLook.entries) {
            val plan = planShelf(w.toFloat(), h.toFloat(), 12f, look, titles = true, textScale = 1f)
            val name = "$look ${w}x$h"
            assertTrue(name, plan.tiles.size in 1..MAX_SHELF_TILES)
            plan.tiles.forEach {
                assertTrue(name, it.width > 0f && it.height > 0f)
                assertTrue(name, it.left >= -1f && it.top >= -1f && it.right <= w + 1f && it.bottom <= h + 1f)
            }
        }
    }

    @Test
    fun bitmapsStayWellUnderWhatAndroidAccepts() {
        // The small player: 480x640 with a widget as big as the screen, both ways up.
        val small = listOf(480 to 640, 640 to 480)
        val scale = widgetBitmapScale(small, 480, 640, weak = true)
        val bytes = small.sumOf { (w, h) -> (w * scale).toLong() * (h * scale).toLong() * 4L }
        assertTrue(bytes < 480L * 640L * 4L * 3L / 2L)
        assertEquals(1f, widgetBitmapScale(listOf(300 to 200), 1080, 2400, weak = false))
        val huge = List(4) { 1080 to 2000 }
        val hugeScale = widgetBitmapScale(huge, 1080, 2400, weak = false)
        assertTrue(huge.sumOf { (w, h) -> (w * hugeScale).toLong() * (h * hugeScale).toLong() } <= 3_000_000L)
    }

    @Test
    fun repeatedSizesAreDrawnOnce() {
        val a = WidgetSizeDp(100, 100)
        assertEquals(listOf(a), distinctSizes(listOf(a, a, WidgetSizeDp(0, 50))))
        val five = (1..5).map { WidgetSizeDp(it * 100, 100) }
        assertEquals(4, distinctSizes(five).size)
        assertTrue(distinctSizes(five).containsAll(listOf(five.first(), five.last())))
    }

    @Test
    fun deckMathsFollowTheSong() {
        assertEquals(0f, deckProgress(500L, 0L))
        assertEquals(0.5f, deckProgress(100L, 200L))
        assertEquals(1f, deckProgress(900L, 200L))
        assertEquals(0f, deckAngle(-5L, 33.3f))
        assertEquals(180f, deckAngle(30_000L, 1f), 0.01f)
        assertEquals(0f, deckAngle(60_000L, 2f), 0.01f)
        assertTrue(songBars(7, 40).contentEquals(songBars(7, 40)))
        assertTrue(songBars(7, 40).all { it in 0.22f..1f })
    }

    @Test
    fun onlyLooksThatMoveAreRedrawnWithTime() {
        val still = WidgetConfig(face = WidgetFace.CARD, showProgress = false, showTime = false)
        assertFalse(movesWithTime(WidgetKind.PLAYER, still))
        assertTrue(movesWithTime(WidgetKind.PLAYER, still.copy(face = WidgetFace.OPEN_REEL)))
        assertTrue(movesWithTime(WidgetKind.PLAYER, still.copy(showProgress = true)))
        assertFalse(movesWithTime(WidgetKind.LIBRARY, still.copy(showProgress = true)))
    }
}
