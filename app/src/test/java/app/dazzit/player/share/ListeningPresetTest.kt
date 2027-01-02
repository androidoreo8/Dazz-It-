package app.dazzit.player.share

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.Dazzhhh
import app.dazzit.player.core.dsp.Dazzmosphere
import app.dazzit.player.core.dsp.EarProfile
import app.dazzit.player.core.dsp.HeadphoneRooms
import app.dazzit.player.core.dsp.TipSeal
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

    @Test fun oldV1FormatLoadsAndLeavesBothToolsUnchanged() {
        val v1 = requireNotNull(ListeningPreset.capture(settings, true, eq))
        val code = v1.encode()
        assertTrue(code.startsWith("dazzit-music://share/v1/settings/"))
        assertNull(ListeningPreset.parse(code + "?r=1,30.0,1.5,0.35"))
        val parsed = requireNotNull(ListeningPreset.parse(code))
        assertNull(parsed.dazzmosphere)
        assertNull(parsed.dazzhhh)
        val existing = HeadphoneRooms().withRoom(
            "buds",
            Dazzmosphere(
                enabled = true,
                angle = 25f,
                distance = 1.2f,
                room = 0.2f,
                ears = EarProfile(widthCm = 20.5f, shadow = 0.85f, seal = TipSeal.FOAM),
                compensation = Dazzhhh(enabled = true, strength = 0.5f),
            ),
        )
        val result = ListeningPreset.applyRoomPreset(
            current = existing,
            roomKey = "buds",
            isHeadphone = true,
            hasMicPermission = true,
            allowMic = true,
            presetRoom = parsed.dazzmosphere,
            presetDazzhhh = parsed.dazzhhh,
        )
        assertFalse(result.changed)
        assertEquals(existing, result.rooms)
        assertNull(result.notice)
    }

    @Test fun v2RoundTripExcludesPersonalEarFitAndIgnoresUnknownFields() {
        val preset = requireNotNull(
            ListeningPreset.capture(
                settings,
                true,
                eq,
                dazzmosphere = RoomPreset(enabled = true, angle = 35f, distance = 2.0f, room = 0.5f),
                dazzhhh = Dazzhhh(enabled = true, strength = 0.7f),
            ),
        )
        val code = preset.encode()
        assertTrue(code.startsWith("dazzit-music://share/v2/settings/"))
        assertTrue(code.length <= 1024)
        assertFalse(code.contains("width"))
        assertFalse(code.contains("shadow"))
        assertFalse(code.contains("seal"))
        assertFalse(code.contains("noise"))
        assertEquals(preset, ListeningPreset.parse(code))
        assertEquals(preset, ListeningPreset.parse(code + "&futureFlag=1&seal=FOAM&width=20.5"))
        assertNull(ListeningPreset.parse(code.replace("r=1,35.0,2.0,0.5", "r=1,NaN,2.0,0.5")))
        assertNull(ListeningPreset.parse(code.replace("r=1,35.0,2.0,0.5", "r=1,90.0,2.0,0.5")))
        assertNull(ListeningPreset.parse(code.replace("r=1,35.0,2.0,0.5", "r=1,35.0,0.1,0.5")))
        assertNull(ListeningPreset.parse(code.replace("r=1,35.0,2.0,0.5", "r=1,35.0,2.0,1.5")))
        assertNull(ListeningPreset.parse(code.replace("h=1,0.7", "h=1,1.5")))
        assertNull(ListeningPreset.parse(code.replace("h=1,0.7", "h=true,0.7")))
        assertNull(ListeningPreset.parse(code + "&r=0,30.0,1.5,0.35"))
    }

    @Test fun missingPermissionOrNoHeadphonesLeavesDazzhhhOffAndKeepsTheRest() {
        val personalFit = EarProfile(widthCm = 20.5f, shadow = 0.85f, seal = TipSeal.FOAM)
        val existing = HeadphoneRooms().withRoom(
            "buds",
            Dazzmosphere(enabled = false, ears = personalFit, compensation = Dazzhhh(enabled = true, strength = 0.4f)),
        )
        val room = RoomPreset(enabled = true, angle = 35f, distance = 2.0f, room = 0.5f)
        val noise = Dazzhhh(enabled = true, strength = 0.7f)

        val noPermission = ListeningPreset.applyRoomPreset(
            current = existing, roomKey = "buds", isHeadphone = true,
            hasMicPermission = false, allowMic = true, presetRoom = room, presetDazzhhh = noise,
        )
        assertTrue(noPermission.changed)
        assertTrue(noPermission.rooms["buds"].enabled)
        assertEquals(35f, noPermission.rooms["buds"].angle, 0f)
        assertEquals(2.0f, noPermission.rooms["buds"].distance, 0f)
        assertEquals(0.5f, noPermission.rooms["buds"].room, 0f)
        assertEquals(personalFit, noPermission.rooms["buds"].ears)
        assertFalse(noPermission.rooms["buds"].compensation.enabled)
        assertEquals(0.7f, noPermission.rooms["buds"].compensation.strength, 0f)
        assertNotNull(noPermission.notice)

        val notOptedIn = ListeningPreset.applyRoomPreset(
            current = existing, roomKey = "buds", isHeadphone = true,
            hasMicPermission = true, allowMic = false, presetRoom = room, presetDazzhhh = noise,
        )
        assertTrue(notOptedIn.rooms["buds"].enabled)
        assertFalse(notOptedIn.rooms["buds"].compensation.enabled)
        assertEquals(personalFit, notOptedIn.rooms["buds"].ears)
        assertNotNull(notOptedIn.notice)

        val optedIn = ListeningPreset.applyRoomPreset(
            current = existing, roomKey = "buds", isHeadphone = true,
            hasMicPermission = true, allowMic = true, presetRoom = room, presetDazzhhh = noise,
        )
        assertTrue(optedIn.rooms["buds"].compensation.enabled)
        assertEquals(0.7f, optedIn.rooms["buds"].compensation.strength, 0f)
        assertEquals(personalFit, optedIn.rooms["buds"].ears)
        assertNull(optedIn.notice)

        val speaker = ListeningPreset.applyRoomPreset(
            current = existing, roomKey = "SPEAKER", isHeadphone = false,
            hasMicPermission = true, allowMic = true, presetRoom = room, presetDazzhhh = noise,
        )
        assertFalse(speaker.changed)
        assertEquals(existing, speaker.rooms)
        assertNotNull(speaker.notice)
    }

    @Test fun savedPresetsBackupSanitizesNamesAndCodes() {
        val valid = requireNotNull(
            ListeningPreset.capture(
                settings,
                true,
                eq,
                dazzmosphere = RoomPreset(enabled = true, angle = 30f, distance = 1.5f, room = 0.35f),
                dazzhhh = Dazzhhh(enabled = false, strength = 0.6f),
            ),
        ).encode()
        val exported = ListeningPreset.exportSavedPresets(
            mapOf("Desk" to valid, "Broken" to "not-a-preset", "   " to valid, "Bad\nName" to valid, "Num" to 42),
        )
        assertEquals(mapOf("Desk" to valid), exported)
        assertEquals(
            mapOf("Desk" to valid),
            ListeningPreset.importSavedPresets(mapOf("Desk" to valid + "&future=1", "Broken" to "bad")),
        )
    }
}
