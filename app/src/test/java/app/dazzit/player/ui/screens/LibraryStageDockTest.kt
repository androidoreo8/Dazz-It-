package app.dazzit.player.ui.screens

import app.dazzit.player.data.LibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryStageDockTest {
    @Test fun portraitWheelCentersAboveTheMeasuredDockForEitherFinish() {
        for (translucent in listOf(true, false)) {
            val underlap = libraryStageUnderlapsDock(LibraryTheme.DEFAULT, landscape = false, translucent = translucent)
            assertFalse(underlap)
            assertFalse(libraryStageUnderlapsDock(LibraryTheme.WHEEL, landscape = false, translucent = translucent))
            // 1248 × 1996 portrait example, with the stage starting below the filters.
            val top = 270
            val bottom = if (underlap) 1996 else 1574
            assertEquals(922, (top + bottom) / 2)
        }
    }

    @Test fun landscapeAndOtherCoverStagesKeepTheirFloatingBehavior() {
        for (theme in LibraryTheme.entries) {
            assertTrue(libraryStageUnderlapsDock(theme, landscape = true, translucent = false))
            assertTrue(libraryStageUnderlapsDock(theme, landscape = true, translucent = true))
            assertFalse(libraryStageUnderlapsDock(theme, landscape = false, translucent = false))
            if (theme != LibraryTheme.DEFAULT && theme != LibraryTheme.WHEEL) {
                assertTrue(libraryStageUnderlapsDock(theme, landscape = false, translucent = true))
            }
        }
    }
}
