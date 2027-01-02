package app.dazzit.player.share

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.UserSettings
import org.junit.Assert.*
import org.junit.Test

class ListeningPresetTest {
    private val settings = UserSettings(defaultLibraryStyle = DefaultLibraryStyle.WHEEL, bassDb = 3.5f)
    private val band = PeqBand(true, FilterKind.PEAKING, 800f, -3f, 1f)
    private val eq = PeqPreset("Private", -2f, listOf(band))

    @Test fun localNamesAndPrivatePreferencesNeverTravel() {
        val snapshot = requireNotNull(ListeningPreset.capture(settings, true, eq))
        assertTrue(snapshot.layout.wheel)
        assertEquals(snapshot, ListeningPreset.capture(settings.copy(
            activeThemePackName = "Private", impulseName = "content://private",
            previousThemeSnapshotJson = "private",
            trackArtworkVideoEnabled = true, preferMusicVideo = true,
            artworkVideoOnMobileData = true, artworkVideoOnMeteredWifi = true,
            playerDockActionIds = listOf("video"),
        ), true, eq.copy(name = "Other")))
        assertEquals(snapshot, ListeningPreset.parse(snapshot.encode()))
        assertTrue(snapshot.encode().length <= 1024)
    }

    @Test fun rejectExtensionsInvalidLevelsAndOversizeFiles() {
        val code = requireNotNull(ListeningPreset.capture(settings, true, eq)).encode()
        assertNull(ListeningPreset.parse(code + "/false"))
        assertNull(ListeningPreset.parse(code.replace("/3.5/", "/NaN/")))
        assertNull(ListeningPreset.parse(code.replace("/3.5/", "/13.0/")))
        assertNull(ListeningPreset.read(code.padEnd(4097).byteInputStream()))
    }

    @Test fun largeStereoPresetUsesFileWithoutRelaxingQrRules() {
        val filters = List(64) { band }
        val stereo = eq.copy(dualChannel = true, bands = filters, rightBands = filters)
        val preset = requireNotNull(ListeningPreset.capture(settings, true, stereo))
        assertNull(EqShare.encode(stereo))
        assertTrue(preset.encode().length > 1024)
        assertEquals(preset, ListeningPreset.read(preset.encode().byteInputStream()))
    }
}
