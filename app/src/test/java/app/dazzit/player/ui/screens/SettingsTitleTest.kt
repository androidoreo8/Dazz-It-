package app.dazzit.player.ui.screens

import app.dazzit.player.data.SettingsCategory
import org.junit.Test

class SettingsTitleTest {
    @Test fun onlyMajorCategoryAfterLastHeaderPixelInBothDirections() {
        for (category in SettingsCategory.entries) {
            val positions = listOf(140, -11, -12, -13, -12, -11, 140)
            val titles = positions.map { settingsTitle(category, false, false, true, 0, it, -12) }
            check(titles == listOf("Settings", "Settings", category.label, category.label,
                category.label, "Settings", "Settings"))
            check(settingsTitle(category, false, false, true, 7, 300, -12) == category.label)
        }
    }

    @Test fun compactSearchAndUnmeasuredPages() {
        val c = SettingsCategory.STREAMING
        check(settingsTitle(c, false, true, false, 0, 100, -4) == "Settings")
        check(settingsTitle(c, false, true, true, 0, 99, -4) == "Streaming")
        check(settingsTitle(c, true, true, true, 1, 99, -4) == "Settings")
        check(settingsTitle(c, false, false, true, null, 0, 0) == "Settings")
    }
}
