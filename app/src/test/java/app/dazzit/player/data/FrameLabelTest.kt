package app.dazzit.player.data

import org.junit.Test

class FrameLabelTest {
    @Test fun cheapSparseFramesDoNotProveSmoothScrolling() {
        val stats = LocationPerfStats("Home", 100, 0, 0, 4f, 4f, 4f, 0f, 0f, 15f, 0f, 100, 165f, 0)
        check(stats.statusLabel == "Within budget" && stats.fpsLabel == "15 fps est.")
        check(stats.copy(slowFrames = 1).statusLabel == "Few overruns")
    }
}
