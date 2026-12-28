package app.dazzit.player.widget

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLogicTest {
    private val song = WidgetPlayerState(title = "Song", artist = "Artist", uri = "content://1", durationMs = 200_000L)

    @Test
    fun playerLayoutFollowsTheReportedSize() {
        assertEquals(PlayerWidgetSize.SMALL, playerWidgetSize(180, 64))
        assertEquals(PlayerWidgetSize.SMALL, playerWidgetSize(400, 109))
        assertEquals(PlayerWidgetSize.SMALL, playerWidgetSize(120, 300))
        assertEquals(PlayerWidgetSize.MEDIUM, playerWidgetSize(250, 110))
        assertEquals(PlayerWidgetSize.MEDIUM, playerWidgetSize(190, 300))
        assertEquals(PlayerWidgetSize.MEDIUM, playerWidgetSize(320, 209))
        assertEquals(PlayerWidgetSize.LARGE, playerWidgetSize(250, 210))
        assertEquals(PlayerWidgetSize.LARGE, playerWidgetSize(400, 500))
    }

    @Test
    fun narrowOneRowWidgetsDropControlsBeforePlay() {
        assertEquals(SmallPlayerParts(artwork = true, previous = false, next = false), smallPlayerParts(180))
        assertEquals(SmallPlayerParts(artwork = true, previous = false, next = true), smallPlayerParts(250))
        assertEquals(SmallPlayerParts(artwork = true, previous = true, next = true), smallPlayerParts(360))
    }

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
        assertTrue(shouldPushWidgets(playing, playing.copy(positionMs = 11_000L), 10_000L))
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
    fun yesterdaysListeningTimeIsNotShownAsToday() {
        val today = LocalDate.of(2026, 3, 10)
        val cached = WazzItFigures("1h 5m", "Today · 12 plays", "4d streak")
        assertEquals(cached, wazzItFiguresFor("2026-03-10", today, cached))
        assertEquals(cached, wazzItFiguresFor(null, today, cached))
        assertEquals(WazzItFigures("0m", "Today · 0 plays", "4d streak"), wazzItFiguresFor("2026-03-09", today, cached))
        assertEquals("0d streak", wazzItFiguresFor("2026-03-01", today, cached).streak)
    }
}
