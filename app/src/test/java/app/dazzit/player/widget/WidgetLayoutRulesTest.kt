package app.dazzit.player.widget

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutRulesTest {
    private val sizes = listOf(
        60 to 48, 110 to 48, 110 to 110, 150 to 70, 155 to 92, 180 to 64, 250 to 64, 250 to 110, 320 to 70,
        250 to 180, 150 to 300, 320 to 320, 400 to 420,
    )
    private val many = listOf("previous", "play", "next", "mode", "like", "queue", "lyrics", "search").mapNotNull(WidgetButton::byId)

    @Test
    fun eachSizeGetsItsOwnComposition() {
        assertEquals(WidgetShape.MICRO, widgetShape(60, 48))
        assertEquals(WidgetShape.MICRO, widgetShape(110, 48))
        assertEquals(WidgetShape.BAR, widgetShape(320, 70))
        assertEquals(WidgetShape.SQUARE, widgetShape(150, 150))
        assertEquals(WidgetShape.WIDE, widgetShape(250, 180))
        assertEquals(WidgetShape.WIDE, widgetShape(300, 150))
        assertEquals(WidgetShape.TALL, widgetShape(150, 300))
    }

    @Test
    fun buttonsAreAlwaysBigEnoughAndNeverOverlap() {
        for ((w, h) in sizes) for (face in WidgetFace.entries) for (pad in listOf(4f, 12f, 28f)) {
            val buttonOnly = w < 96 && h < 72
            val plan = planPlayer(
                PlayerNeeds(
                    w.toFloat(), h.toFloat(), pad, face, many, lines = 3,
                    textScale = 1.5f, buttonScale = 1.35f, artScale = 1.2f, buttonOnly = buttonOnly,
                ),
            )
            val (padX, padY) = effectivePadding(w.toFloat(), h.toFloat(), pad)
            val name = "$face ${w}x$h pad $pad"
            assertTrue(name, plan.buttons.any { it.button == WidgetButton.PLAY })
            plan.buttons.forEachIndexed { i, spot ->
                val f = spot.frame
                assertTrue(name, f.width >= 43.9f && f.height >= 43.9f)
                assertTrue(name, f.left >= padX - 0.6f && f.right <= w - padX + 0.6f && f.top >= padY - 0.6f && f.bottom <= h - padY + 0.6f)
                plan.buttons.drop(i + 1).forEach { assertFalse(name, overlaps(f, it.frame)) }
                plan.text?.let { assertFalse(name, overlaps(f, it)) }
                plan.progress?.let { assertFalse(name, overlaps(f, it)) }
            }
            val deck = plan.deck
            if (deck != null && !(face.isBleed && widgetShape(w, h) != WidgetShape.MICRO)) {
                assertTrue(name, deck.left >= padX - 0.6f && deck.right <= w - padX + 0.6f && deck.top >= padY - 0.6f && deck.bottom <= h - padY + 0.6f)
                plan.text?.let { assertFalse(name, overlaps(deck, it)) }
                plan.progress?.let { assertFalse(name, overlaps(deck, it)) }
                plan.buttons.forEach { assertFalse(name, overlaps(deck, it.frame)) }
            }
            if (plan.text != null && plan.progress != null) {
                assertFalse(name, overlaps(plan.text!!, plan.progress!!))
            }
        }
    }

    @Test
    fun keySizesHaveBalancedLayouts() {
        val trio = listOf(WidgetButton.PREVIOUS, WidgetButton.PLAY, WidgetButton.NEXT)

        // 250x180 non-bleed deck: deck left, title + artist right, aligned full-width progress bar below.
        val wide = planPlayer(PlayerNeeds(250f, 180f, 12f, WidgetFace.CASSETTE, trio, lines = 2, progress = true))
        assertNotNull(wide.deck)
        assertNotNull(wide.text)
        assertNotNull(wide.progress)
        assertTrue(wide.lines >= 1)
        assertTrue(wide.deck!!.right <= wide.text!!.left)
        assertEquals(wide.progress!!.left, 12f, 0.5f)
        assertEquals(wide.progress!!.right, 238f, 0.5f)

        // 110x110: hero deck + smaller visual play button with >= 44 dp touch area.
        val smallSquare = planPlayer(PlayerNeeds(110f, 110f, 12f, WidgetFace.DAZZLE, trio, lines = 1, progress = false))
        assertNotNull(smallSquare.deck)
        assertTrue(smallSquare.deck!!.height >= 54f)
        assertEquals(1, smallSquare.buttons.size)
        assertEquals(WidgetButton.PLAY, smallSquare.buttons.single().button)
        assertTrue(smallSquare.buttons.single().frame.height >= 44f)
        assertTrue((smallSquare.buttons.single().visualDp ?: 42f) <= 34f)

        // 150x300: all 3 transport buttons stay on one row instead of wrapping 2+1.
        val tall = planPlayer(PlayerNeeds(150f, 300f, 12f, WidgetFace.CASSETTE, trio, lines = 2, progress = true))
        assertEquals(3, tall.buttons.size)
        assertEquals(1, tall.buttons.map { it.frame.top }.distinct().size)

        // 320x320 & 250x180 CONTROLS: Play large in middle of top row flanked by Prev/Next, rest below.
        val controlSet = listOf(WidgetButton.PREVIOUS, WidgetButton.PLAY, WidgetButton.NEXT, WidgetButton.MODE, WidgetButton.LIKE)
        for ((w, h) in listOf(320f to 320f, 250f to 180f)) {
            val spots = planControls(w, h, 12f, controlSet)
            assertEquals(5, spots.size)
            val prev = spots.first { it.button == WidgetButton.PREVIOUS }
            val play = spots.first { it.button == WidgetButton.PLAY }
            val next = spots.first { it.button == WidgetButton.NEXT }
            val mode = spots.first { it.button == WidgetButton.MODE }
            val like = spots.first { it.button == WidgetButton.LIKE }
            assertEquals(prev.frame.top, play.frame.top, 0.5f)
            assertEquals(play.frame.top, next.frame.top, 0.5f)
            assertTrue(prev.frame.left < play.frame.left && play.frame.left < next.frame.left)
            assertTrue((play.visualDp ?: 0f) > (prev.visualDp ?: 0f))
            assertEquals(mode.frame.top, like.frame.top, 0.5f)
            assertTrue(mode.frame.top >= play.frame.bottom - 0.5f)
        }

        // Library GRID at 250x64 fills width instead of drawing one lonely cover.
        val barGrid = planShelf(250f, 64f, 12f, WidgetLibraryLook.GRID, titles = true, textScale = 1f)
        assertTrue(barGrid.tiles.size >= 4)

        // Library ARC reserves center caption area at 250x180 and 320x320.
        for ((w, h) in listOf(250f to 180f, 320f to 320f)) {
            val arc = planShelf(w, h, 12f, WidgetLibraryLook.ARC, titles = true, textScale = 1f)
            assertNotNull(arc.centerCaption)
            arc.tiles.forEach { assertFalse(overlaps(it, arc.centerCaption!!)) }
        }
    }

    @Test
    fun ellipsizeTextAlwaysFitsMeasuredWidth() {
        val measure: (String) -> Float = { it.length * 10f }
        assertEquals("Short", ellipsizeText("Short", 60f, measure))
        val cut = ellipsizeText("Evening Light", 80f, measure)
        assertTrue(cut.endsWith("\u2026"))
        assertTrue(measure(cut) <= 80f)
        assertFalse(cut.endsWith(" \u2026"))
        assertEquals("", ellipsizeText("Hello", 5f, measure))
        assertEquals("", ellipsizeText("", 100f, measure))
        val emoji = "\uD83C\uDFB5\uD83C\uDFB5\uD83C\uDFB5\uD83C\uDFB5"
        val cutEmoji = ellipsizeText(emoji, 30f) { s -> s.codePointCount(0, s.length) * 10f }
        assertEquals("\uD83C\uDFB5\uD83C\uDFB5\u2026", cutEmoji)
    }

    @Test
    fun adaptiveScrimMeetsContrastOnExtremeCovers() {
        val darkInk = Color(0xFFE6E6EA)
        val whiteAlpha = requiredScrimAlpha(Color.White, darkInk, Color.Black, baseAlpha = 0.42f)
        assertTrue(contrastRatio(lerp(Color.White, Color.Black, whiteAlpha).luminance(), darkInk.luminance()) >= 4.5f)
        val softInk = Color(darkInk.red, darkInk.green, darkInk.blue, 0.84f)
        val bg = lerp(Color.White, Color.Black, whiteAlpha)
        val compositedSoft = lerp(bg, darkInk, softInk.alpha)
        assertTrue(contrastRatio(bg.luminance(), compositedSoft.luminance()) >= 4.5f)

        val lightInk = Color(0xFF1A1C1E)
        val blackAlpha = requiredScrimAlpha(Color.Black, lightInk, Color.White, baseAlpha = 0.54f)
        assertTrue(contrastRatio(lerp(Color.Black, Color.White, blackAlpha).luminance(), lightInk.luminance()) >= 4.5f)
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
