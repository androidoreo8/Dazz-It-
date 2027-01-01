package app.dazzit.player.ui.screens

import app.dazzit.player.data.LibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryStageDockTest {
    @Test fun portraitWheelCentersAboveTheMeasuredDock() {
        val underlap = libraryStageUnderlapsDock(LibraryTheme.DEFAULT, landscape = false)
        assertFalse(underlap)
        assertFalse(libraryStageUnderlapsDock(LibraryTheme.WHEEL, landscape = false))
        // 1248 × 1996 portrait example, with the stage starting below the filters.
        val top = 270
        val bottom = if (underlap) 1996 else 1574
        assertEquals(922, (top + bottom) / 2)
    }

    @Test fun onlyViewsThatFillTheScreenRunBehindTheButtons() {
        val behind = LibraryTheme.entries.filter { libraryStageUnderlapsDock(it, landscape = false) }.toSet()
        assertEquals(setOf(LibraryTheme.CLUSTER, LibraryTheme.DOOR_FLIP, LibraryTheme.WALL_3D), behind)
    }

    @Test fun landscapeAndOtherCoverStagesKeepTheirFloatingBehavior() {
        for (theme in LibraryTheme.entries) {
            assertTrue(libraryStageUnderlapsDock(theme, landscape = true))
        }
    }
}
