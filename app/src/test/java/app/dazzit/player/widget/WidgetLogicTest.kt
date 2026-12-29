package app.dazzit.player.widget

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLogicTest {
    private val song = WidgetPlayerState(title = "Song", artist = "Artist", uri = "content://1", durationMs = 200_000L)

    @Test
    fun eachOrientationGetsItsOwnSize() {
        val (portrait, landscape) = widgetOrientationSizes(180, 320, 64, 180, WidgetSizeDp(250, 110))
        assertEquals(WidgetSizeDp(180, 180), portrait)
        assertEquals(WidgetSizeDp(320, 64), landscape)
        val (unknownPortrait, unknownLandscape) = widgetOrientationSizes(0, 0, 0, 0, WidgetSizeDp(250, 110))
        assertEquals(WidgetSizeDp(250, 110), unknownPortrait)
        assertEquals(WidgetSizeDp(250, 110), unknownLandscape)
    }

    @Test
    fun aDeadProcessShowsTheLastTrackAsPaused() {
        val saved = song.copy(isPlaying = true, route = "Sending", positionMs = 5_000L)
        val shown = resolveWidgetState(live = null, saved = saved, masked = false)
        assertEquals("Song", shown.title)
        assertFalse(shown.isPlaying)
        assertEquals("", shown.route)
        assertEquals(5_000L, shown.positionMs)
        assertFalse(resolveWidgetState(live = null, saved = null, masked = false).hasTrack)
    }

    @Test
    fun livePlaybackWinsButAnEmptyStartupDoesNotEraseTheTrack() {
        val playing = song.copy(title = "New", isPlaying = true)
        assertEquals(playing, resolveWidgetState(playing, song, masked = false))
        assertEquals("Song", resolveWidgetState(WidgetPlayerState(), song, masked = false).title)
        assertEquals("", resolveWidgetState(WidgetPlayerState(), song, masked = true).title)
    }

    @Test
    fun widgetsRedrawOnChangesButNotEveryTick() {
        val playing = song.copy(isPlaying = true, positionMs = 1_000L)
        assertTrue(shouldPushWidgets(null, playing, 0L))
        assertTrue(shouldPushWidgets(playing, playing.copy(isPlaying = false), 100L))
        assertTrue(shouldPushWidgets(playing, playing.copy(title = "Next"), 100L))
        assertFalse(shouldPushWidgets(playing, playing.copy(positionMs = 1_900L), 900L))
        assertFalse(shouldPushWidgets(playing, playing.copy(positionMs = 11_000L), 10_000L))
        assertTrue(shouldPushWidgets(playing, playing.copy(positionMs = 31_000L), 30_000L))
        assertFalse(shouldPushWidgets(playing, playing.copy(positionMs = 31_000L), 30_000L, everyMs = 60_000L))
        assertTrue(shouldPushWidgets(playing, playing.copy(liked = true), 100L))
        assertTrue(shouldPushWidgets(playing, playing.copy(mode = "SHUFFLE"), 100L))
        assertTrue(shouldPushWidgets(playing, playing.copy(positionMs = 90_000L), 900L))
        val paused = song.copy(positionMs = 1_000L)
        assertFalse(shouldPushWidgets(paused, paused, 60_000L))
        assertTrue(shouldPushWidgets(paused, paused.copy(positionMs = 40_000L), 2_000L))
    }

    @Test
    fun progressStaysInRange() {
        assertEquals(0, song.copy(durationMs = 0L, positionMs = 10L).progressPercent)
        assertEquals(50, song.copy(positionMs = 100_000L).progressPercent)
        assertEquals(100, song.copy(positionMs = 900_000L).progressPercent)
    }

    @Test
    fun theListeningWeekMovesOnWithTheDays() {
        val saved = WidgetStatsState("2026-03-09", 60_000L, 4, listOf(1L, 2L, 3L, 4L, 5L, 6L, 60_000L), 4, "Artist", "Song")
        assertEquals(saved, statsForToday(saved, LocalDate.of(2026, 3, 9)))
        val next = statsForToday(saved, LocalDate.of(2026, 3, 10))
        assertEquals(0L, next.todayMs)
        assertEquals(0, next.todayPlays)
        assertEquals(listOf(2L, 3L, 4L, 5L, 6L, 60_000L, 0L), next.week)
        assertEquals(4, next.streak)
        assertEquals("Artist", next.topArtist)
        val later = statsForToday(saved, LocalDate.of(2026, 5, 1))
        assertEquals(List(7) { 0L }, later.week)
        assertEquals(0, later.streak)
        assertEquals(WidgetStatsState(), statsForToday(WidgetStatsState(), LocalDate.of(2026, 3, 10)))
    }

    @Test
    fun listeningOnlyRedrawsInVisibleSteps() {
        val shown = WidgetStatsState("2026-03-09", todayMs = 600_000L, week = List(6) { 0L } + 600_000L)
        assertTrue(statsWorthDrawing(null, shown))
        assertFalse(statsWorthDrawing(shown, shown.copy(todayMs = 630_000L, week = List(6) { 0L } + 630_000L)))
        assertTrue(statsWorthDrawing(shown, shown.copy(todayMs = 900_000L, week = List(6) { 0L } + 900_000L)))
        assertTrue(statsWorthDrawing(shown, shown.copy(todayPlays = 1)))
        assertTrue(statsWorthDrawing(shown, shown.copy(date = "2026-03-10")))
    }

    @Test
    fun timeLeftIsInMinutes() {
        assertEquals("", timeLeft(0L, 0L))
        assertEquals("Under a minute left", timeLeft(199_000L, 200_000L))
        assertEquals("3 min left", timeLeft(20_000L, 200_000L))
        assertEquals("1 h 5 min left", timeLeft(0L, 65 * 60_000L))
    }

    @Test
    fun buttonsKeepTheirBroadcastNames() {
        assertEquals("app.dazzit.player.widget.PLAY", WidgetCommand.PLAY.action)
        assertEquals("app.dazzit.player.widget.VOL_UP", WidgetCommand.VOL_UP.action)
        assertEquals("app.dazzit.player.widget.VOL_DOWN", WidgetCommand.VOL_DOWN.action)
        assertEquals("app.dazzit.player.widget.VOL_MUTE", WidgetCommand.VOL_MUTE.action)
        WidgetCommand.entries.forEach { assertEquals(it, WidgetCommand.of(it.action)) }
        assertEquals(null, WidgetCommand.of("android.appwidget.action.APPWIDGET_UPDATE"))
    }
}
