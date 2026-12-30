package app.dazzit.player

import app.dazzit.player.ui.components.artworkDragDismisses
import app.dazzit.player.ui.components.artworkFadeMillis
import app.dazzit.player.ui.components.artworkTapReveals
import org.junit.Test

class ArtworkControlsTest {
    @Test fun timeoutHonorsPauseKeyboardFocusAndDisabledFade() {
        check(artworkFadeMillis(5, true, false, false) == 5000L)
        check(artworkFadeMillis(0, true, false, false) == null)
        check(artworkFadeMillis(5, false, false, false) == null)
        check(artworkFadeMillis(5, true, true, false) == null)
        check(artworkFadeMillis(5, true, false, true) == null)
    }

    @Test fun revealRequiresOneFingerWithinSlop() {
        check(artworkTapReveals(8f, 8f, 1))
        check(!artworkTapReveals(9f, 8f, 1))
        check(!artworkTapReveals(0f, 8f, 2))
    }

    @Test fun standaloneHeaderRequiresFarDownwardDrag() {
        for (height in listOf(720f, 1600f)) {
            check(!artworkDragDismisses(-height, height))
            check(!artworkDragDismisses(height * .23f, height))
            check(artworkDragDismisses(height * .25f, height))
        }
        check(!artworkDragDismisses(100f, 0f))
    }
}
