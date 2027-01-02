package app.dazzit.player.ui.screens

import androidx.compose.ui.unit.dp
import app.dazzit.player.data.SettingsCategory
import org.junit.Assert.assertEquals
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

    @Test fun headerHeightPlacesFirstCardAtHalfWindowHeight() {
        // Portrait phone (390x844, Daxx/Obby): 0 + 88 + 12 + 308 + 14 = 422 (50%)
        val phone = settingsCategoryHeaderHeight(
            windowHeight = 844.dp, paneHeight = 844.dp, paneTop = 0.dp,
            headerChromeHeight = 88.dp, listTopPadding = 12.dp, listItemSpacing = 14.dp,
            isLandscape = false, isTinyScreen = false,
        )
        assertEquals(308f, phone.value, 0.01f)
        assertEquals(422f, (0.dp + 88.dp + 12.dp + phone + 14.dp).value, 0.01f)

        // Portrait phone in Pixel shell (pane starts below window bar): 60 + 52 + 12 + 284 + 14 = 422 (50%)
        val pixel = settingsCategoryHeaderHeight(
            windowHeight = 844.dp, paneHeight = 784.dp, paneTop = 60.dp,
            headerChromeHeight = 52.dp, listTopPadding = 12.dp, listItemSpacing = 14.dp,
            isLandscape = false, isTinyScreen = false,
        )
        assertEquals(284f, pixel.value, 0.01f)
        assertEquals(422f, (60.dp + 52.dp + 12.dp + pixel + 14.dp).value, 0.01f)

        // Legion Y700 tablet portrait (1600x2560 px @ 320 dpi = 800x1280 dp)
        val tablet = settingsCategoryHeaderHeight(
            windowHeight = 1280.dp, paneHeight = 1280.dp, paneTop = 0.dp,
            headerChromeHeight = 82.dp, listTopPadding = 12.dp, listItemSpacing = 14.dp,
            isLandscape = false, isTinyScreen = false,
        )
        assertEquals(532f, tablet.value, 0.01f)
        assertEquals(640f, (0.dp + 82.dp + 12.dp + tablet + 14.dp).value, 0.01f)

        // Tablet landscape (1280x800 dp) still starts at 50%
        val tabletLand = settingsCategoryHeaderHeight(
            windowHeight = 800.dp, paneHeight = 800.dp, paneTop = 0.dp,
            headerChromeHeight = 82.dp, listTopPadding = 12.dp, listItemSpacing = 14.dp,
            isLandscape = true, isTinyScreen = false,
        )
        assertEquals(292f, tabletLand.value, 0.01f)
        assertEquals(400f, (0.dp + 82.dp + 12.dp + tabletLand + 14.dp).value, 0.01f)

        // Surfans 480x640 (at 160 dpi = 480x640 dp)
        val surfans = settingsCategoryHeaderHeight(
            windowHeight = 640.dp, paneHeight = 640.dp, paneTop = 0.dp,
            headerChromeHeight = 80.dp, listTopPadding = 12.dp, listItemSpacing = 14.dp,
            isLandscape = false, isTinyScreen = false,
        )
        assertEquals(214f, surfans.value, 0.01f)
        assertEquals(320f, (0.dp + 80.dp + 12.dp + surfans + 14.dp).value, 0.01f)

        // Short landscape clamp (paneHeight < 420.dp) and tiny pane (< 280.dp)
        val shortLand = settingsCategoryHeaderHeight(
            windowHeight = 400.dp, paneHeight = 380.dp, paneTop = 0.dp,
            headerChromeHeight = 64.dp, listTopPadding = 12.dp, listItemSpacing = 14.dp,
            isLandscape = true, isTinyScreen = false,
        )
        assertEquals(76f, shortLand.value, 0.01f)

        val tinySplit = settingsCategoryHeaderHeight(
            windowHeight = 640.dp, paneHeight = 200.dp, paneTop = 0.dp,
            headerChromeHeight = 64.dp, listTopPadding = 12.dp, listItemSpacing = 14.dp,
            isLandscape = false, isTinyScreen = true,
        )
        assertEquals(48f, tinySplit.value, 0.01f)
    }
}
