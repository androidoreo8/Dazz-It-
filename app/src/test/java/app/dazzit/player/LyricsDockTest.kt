package app.dazzit.player

import app.dazzit.player.ui.components.lyricsFollowLabel
import app.dazzit.player.ui.components.showLyricsReturn
import app.dazzit.player.ui.components.stepLyricsOffset
import org.junit.Test

class LyricsDockTest {
    @Test fun offsetIsAbsoluteAndClampedWithoutRoundingExistingValues() {
        check(stepLyricsOffset(125, false) == 25)
        check(stepLyricsOffset(-125, true) == -25)
        check(stepLyricsOffset(100, false) == 0)
        check(stepLyricsOffset(-100, true) == 0)
        check(stepLyricsOffset(-4_950, false) == -5_000)
        check(stepLyricsOffset(4_950, true) == 5_000)
        check(stepLyricsOffset(5_000, true) == 5_000)
    }

    @Test fun returnOnlyAppearsForManualReadingOrLockWithLines() {
        val dummy = listOf("Line one", "Line two")
        check(!showLyricsReturn(false, false, true))
        check(!showLyricsReturn(dummy.isNotEmpty(), true, false))
        check(showLyricsReturn(dummy.isNotEmpty(), false, false))
        check(showLyricsReturn(dummy.isNotEmpty(), false, true))
        check(showLyricsReturn(dummy.isNotEmpty(), true, true))
    }

    @Test fun menuNamesTheActualFollowingModeAndAction() {
        check(lyricsFollowLabel(false, false) == "Stop Auto-Scroll")
        check(lyricsFollowLabel(false, true) == "Resume Auto-Scroll")
        check(lyricsFollowLabel(true, true) == "Resume Smart Sync")
        check(lyricsFollowLabel(true, false) == "Stop Smart Sync")
    }
}
