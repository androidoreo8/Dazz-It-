package app.dazzit.player.ui.screens

import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.data.LibraryTheme
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryWheelTest {
    @Test fun storedWheelIsOptIn() {
        assertEquals(LibraryTheme.DEFAULT, LibraryTheme.fromStoredName(null))
        assertEquals(LibraryTheme.DEFAULT, LibraryTheme.fromStoredName("unknown"))
        assertEquals(LibraryTheme.WHEEL, LibraryTheme.fromStoredName("WHEEL"))
    }

    @Test fun rotationInterpolatesOnBothSidesOfTheFlatCenter() {
        for ((distance, angle) in listOf(0f to 0f, 0.5f to 11f, 1f to 22f, 1.5f to 29.5f, 2f to 37f)) {
            assertEquals(angle, wheelTilt(distance), 0.001f)
            assertEquals(-angle, wheelTilt(-distance), 0.001f)
        }
    }

    @Test fun fiveRowsWrapAroundTheCenterWithoutRepeatingShortResults() {
        assertEquals(listOf(6, 7, 0, 1, 2), wheelSlots(0, 8).map { wheelIndex(it, 8) })
        assertEquals(listOf(0), wheelSlots(0, 1).toList())
        assertEquals(listOf(1, 2, 3), wheelSlots(3, 4).toList())
        assertEquals(0, wheelIndex(-1, 3))
        assertEquals(2, wheelIndex(3, 3))
    }

    @Test fun oneStepFlickSnapsAcrossTheSeam() {
        val slot = computeReleaseSlot(4, 4.8f, -1200f, -60f, 75f, LibraryScrollMode.ONE_STEP)
        assertEquals(0, wheelIndex(slot, 5))
        assertEquals(5f, shortestWrapTarget(4.8f, 0, 5), 0.001f)
    }
}
