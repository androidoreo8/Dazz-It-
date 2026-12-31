package app.dazzit.player.ui.components

import org.junit.Test

class LyricAnchorTest {
    @Test fun wrappedLyricsStayInViewWithContentPadding() {
        // A 384 × 476 player with 200 px left for lyrics at unit density.
        check(lyricAnchor(-28, 172, 160, false, false) == 12)
        check(lyricAnchor(-28, 172, 48, false, false) == 56)
        check(lyricAnchor(-52, 148, 180, false, true) == -32)
        check(lyricAnchor(-52, 148, 240, false, false) == -52)
        check(lyricAnchor(-76, 124, 100, true, false) == -26)
    }

    @Test fun rowsFitAcrossViewportAndFontChanges() {
        for (height in listOf(96, 160, 200, 320, 476, 640)) {
            for (padding in listOf(0, 18, 28, 52)) {
                for (row in listOf(44, 88, 128, 160, 240, 512)) {
                    for (center in listOf(false, true)) for (hide in listOf(false, true)) {
                        val top = lyricAnchor(-padding, height - padding, row, center, hide) + padding
                        check(top in 0..(height - row).coerceAtLeast(0))
                    }
                }
            }
        }
    }
}
