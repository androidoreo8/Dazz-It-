package app.dazzit.player

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntRect
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.ui.components.moduleShift
import java.io.File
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
    @Test fun bothDecksHaveTheSamePlayerInputs() {
        val root = listOf(File("src/main/java/app/dazzit/player"), File("app/src/main/java/app/dazzit/player"))
            .first { it.isDirectory }
        fun source(path: String) = root.resolve("$path.kt").readText()
        val main = source("MainActivity")
        val lock = source("ui/LockscreenPlayerActivity")
        val window = source("PlayerWindow")
        val surroundings = source("ui/components/PlayerSurroundings")
        for (host in listOf(main, lock)) {
            assertTrue(host.indexOf("PlayerWindow(") in 0 until host.indexOf("NowPlayingDeckHost("))
            assertTrue(host.contains("statusBarScrim()"))
        }
        for (part in listOf("DazzitTheme", "ProvidePlayerSurroundings", "ProvideDazzitAdaptive",
            "AppUiShellHost", "StatusBarScrim", "BindDapWindow")) {
            assertTrue(part, Regex("""\b$part\s*[(\{]""").containsMatchIn(window))
        }
        fun providers(source: String) = Regex("""(Local\w+)\s+provides\b""")
            .findAll(source).map { it.groupValues[1] }.toSet()
        // Navigation, app-only Draw, the obscured page and the mini-player transition stay behind.
        val appOnly = setOf("LocalWheelHost", "LocalClusterLaunch", "LocalDockCollapse", "LocalPlayerCovers",
            "LocalDazzDraw", "LocalNavPill", "LocalSharedPlayerTransition")
        assertEquals(emptySet<String>(), providers(main) - appOnly - providers(lock))
        assertTrue(providers(surroundings).containsAll(listOf("LocalPopupHost", "LocalCoverTint",
            "LocalSongPosition", "LocalPlayerDockScale", "LocalDeepPerformanceMode", "LocalLiquidGlassEnabled")))
        assertTrue(lock.contains("LocalUnlockFirst provides leave"))
        assertTrue(lock.contains("VolumeHudHost()"))
    }

    @Test fun reorderingKeepsGapsAndLeavesLandscapeCoverAlone() {
        val slots = mapOf(
            FreeformModuleId.STAGE to IntRect(0, 0, 200, 300),
            FreeformModuleId.TITLE to IntRect(200, 20, 400, 80),
            FreeformModuleId.PROGRESS to IntRect(210, 88, 390, 108),
            FreeformModuleId.CONTROLS to IntRect(210, 120, 390, 170),
        )
        val order = FreeformModuleId.entries.reversed()
        assertEquals(0, moduleShift(FreeformModuleId.STAGE, slots, order))
        assertEquals(-100, moduleShift(FreeformModuleId.CONTROLS, slots, order))
        assertEquals(-10, moduleShift(FreeformModuleId.PROGRESS, slots, order))
        assertEquals(90, moduleShift(FreeformModuleId.TITLE, slots, order))
    }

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
