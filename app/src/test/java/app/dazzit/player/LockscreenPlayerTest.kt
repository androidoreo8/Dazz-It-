package app.dazzit.player

import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.*
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.screens.TransportLayout
import app.dazzit.player.ui.theme.DazzitAdaptiveMetrics
import app.dazzit.player.ui.theme.classifyScreenSize
import org.junit.Assert.*
import org.junit.Test

class LockscreenPlayerTest {
    @Test fun performanceKeepsCustomDeckAndTrack() {
        val track = LibraryTrack("fixture", "Test", "Artist", "Album", LocalCodec.FLAC,
            AudioFormat(48000, 16, 2), 1000L, 500)
        for (shell in listOf(AppUiShell.XROSS_MEDIA_BAR, AppUiShell.OBBY, AppUiShell.PIXEL)) {
            val settings = UserSettings(
                appUiShell = shell,
                playerUiStyle = PlayerUiStyle.fromStoredName("VINYL_EDGE"),
                vinylPlayerConfig = VinylPlayerConfig(uiSize = 0.8f, deckVariation = VinylDeckVariation.EDGE_ZOOMED),
                playerDockActionIds = listOf("lyrics", "queue", "like"),
                playerNavButtonTarget = PlayerNavButtonTarget.LIBRARY,
                displayRefreshRateTarget = DisplayRefreshRateTarget.HZ_60,
                animationsEnabled = true, lyricsCanvasBackdrop = true, showArtworkWaveOverlay = true,
            )
            val live = DazzitUiState(settings = settings, activeTrack = track)
            assertSame(live, live.withPerformance(false))
            val locked = live.withPerformance(true)
            assertSame(track, locked.activeTrack)
            assertEquals(PlayerUiStyle.VINYL, locked.settings.playerUiStyle)
            assertEquals(settings.copy(animationsEnabled = false, lyricsCanvasBackdrop = false,
                showArtworkWaveOverlay = false), locked.settings)
        }
    }

    @Test fun surfansKeepsNavigationBesidePlaybackControls() {
        val width = (480 / 1.25f).dp
        val height = (640 / 1.25f).dp
        val screen = DazzitAdaptiveMetrics(width, height, classifyScreenSize(width, height), (45 / 1.25f).dp)
        assertEquals(476.dp, screen.usableHeight)
        assertTrue(screen.isCompactVertical)
        val available = width - screen.horizontalPadding * 2 - 4.dp
        for (anchor in 0..2) {
            val layout = TransportLayout(available, false, anchor, 64.dp, 56.dp,
                screen.transportButtonSize, screen.playButtonSize, 3, true)
            assertTrue(layout.showNav)
            assertTrue(layout.group + layout.button + layout.spacing + layout.gap + 56.dp <= available)
        }
    }
}
