package app.dazzit.player

import app.dazzit.player.core.stems.*
import app.dazzit.player.data.isPortableSetting
import app.dazzit.player.ui.screens.SettingsSearchEngine
import org.junit.Assert.*
import org.junit.Test

class StemMixerTest {
    @Test fun noApprovedModelOrVisibleSearchResult() {
        assertTrue(approvedStemModels.isEmpty())
        assertFalse(SettingsSearchEngine.index.any { it.id == "stem_any_time" })
        assertTrue(isPortableSetting("stem_any_time"))
    }

    @Test fun policyNeverOverridesPlaybackHeatOrBatterySaver() {
        assertEquals(StemPause.Charge, stemPause(false, false, false, true, false, false))
        assertNull(stemPause(false, false, false, true, false, true))
        assertNull(stemPause(false, false, false, true, true, false))
        assertNull(stemPause(false, false, false, false, false, false))
        assertEquals(StemPause.Heat, stemPause(false, true, false, true, true, true))
        assertEquals(StemPause.Saver, stemPause(false, false, true, false, true, true))
        assertEquals(StemPause.Playback, stemPause(true, true, true, false, true, true))
    }

    @Test fun muteAndSoloRetainLevelsAndCorruptSettingsBypass() {
        val mix = StemLevels(listOf(12, 35, 73, 100), muted = 1, solo = 5)
        assertEquals(listOf(0f, 0f, 0.73f, 0f), mix.gains)
        assertEquals(mix, StemLevels.decode(mix.encode()))
        assertTrue(StemLevels.decode(null).bypass)
        assertTrue(StemLevels.decode("100,100,100,101,0,0").bypass)
    }

    @Test fun cacheDependsOnContentModelAndCue() {
        val model = StemModel(
            "fixture", "https://example.invalid/", 1, "a".repeat(64),
            listOf(1L, 44100L, 2L), 44100, 44100, 2205, 0, "Test only",
        ) { _, _, _, input -> input }
        val key = stemKey("one", 0, 0, model)
        assertEquals(64, key.length)
        assertNotEquals(key, stemKey("two", 0, 0, model))
        assertNotEquals(key, stemKey("one", 0, 1000, model))
        assertNotEquals(key, stemKey("one", 0, 0, model.copy(version = "next")))
        assertThrows(IllegalArgumentException::class.java) { model.copy(sha256 = "a") }
    }
}
