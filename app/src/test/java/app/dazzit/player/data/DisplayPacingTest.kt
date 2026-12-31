package app.dazzit.player.data

import org.junit.Test

class DisplayPacingTest {
    @Test fun unsupportedPreferenceDoesNotSelectIdlePanelMode() {
        val modes = listOf(1 to 15f, 2 to 120f)
        check(preferredModeId(0, modes) == 0)
        check(preferredModeId(60, modes) == 0)
        check(preferredModeId(120, modes) == 2)
        check(preferredModeId(90, modes + (3 to 59.94f)) == 3)
        check(preferredModeId(30, modes + (4 to 29.97f)) == 4)
    }

    @Test fun measuredCadenceIsIndependentOfWorkDurationAndDisplayRate() {
        val t = PerformanceTelemetry
        t.reset()
        t.setEnabled(true)
        try {
            repeat(16) { i ->
                t.recordFrame("Settings", 12f, stamp = (i + 1) * 66_666_667L, hz = 120f)
            }
            t.breakCadence()
            t.recordFrame("Settings", 12f, stamp = 1_080_000_000, hz = 60f)
            t.recordFrame("Settings", 12f, stamp = 1_090_000_000, hz = 120f, deadline = 16_000_000, dropped = 2)
            t.refreshMemoryAndEmit()
            val snapshot = t.snapshot.value
            val stats = snapshot.locations.first { it.location == "Settings" }
            check(stats.slowFrames == 16 && stats.budgetCount == 18)
            check(stats.droppedReports == 2L && stats.fpsLabel == "15 fps est.")
            check("15 fps est." in t.formatReport(snapshot))
        } finally {
            t.reset()
            t.setEnabled(false)
        }
    }
}
