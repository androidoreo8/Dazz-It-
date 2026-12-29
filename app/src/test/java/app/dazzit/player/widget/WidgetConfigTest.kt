package app.dazzit.player.widget

import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.DazzleArtworkStyle
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.WoodSpecies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetConfigTest {
    @Test
    fun everyKindSurvivesBeingSaved() {
        WidgetKind.entries.forEach { kind ->
            val config = WidgetConfigs.default(kind).copy(
                finish = SurfaceFinish.WOOD,
                woodSpecies = WoodSpecies.entries.last(),
                playlistId = "p1",
                playlistName = "Road \"trip\"",
                accentArgb = 0xFF112233L,
            )
            assertEquals(config, WidgetConfigs.decode(WidgetConfigs.encode(config)))
        }
    }

    @Test
    fun brokenOrNewerLooksFallBackInsteadOfFailing() {
        assertNull(WidgetConfigs.decode(null))
        assertNull(WidgetConfigs.decode(""))
        assertNull(WidgetConfigs.decode("not json"))
        val newer = WidgetConfigs.decode("""{"face":"HOLOGRAM","cornerDp":14,"somethingNew":true}""")
        assertNotNull(newer)
        assertEquals(WidgetConfig().face, newer!!.face)
        assertEquals(14, newer.cornerDp)
    }

    @Test
    fun valuesAreKeptInRange() {
        val wild = WidgetConfig(
            opacity = Float.NaN, cornerDp = 900, paddingDp = -3, textScale = 9f, buttonScale = 0f, artScale = 9f,
            accentArgb = 0x00123456L, buttons = listOf("play", "play", "gone", "next"),
        ).clamped()
        assertEquals(0.92f, wild.opacity)
        assertEquals(48, wild.cornerDp)
        assertEquals(4, wild.paddingDp)
        assertEquals(1.5f, wild.textScale)
        assertEquals(0.75f, wild.buttonScale)
        assertEquals(1.2f, wild.artScale)
        assertEquals(0xFF123456L, wild.accentArgb)
        assertEquals(listOf("play", "next"), wild.buttons)
        assertEquals(MAX_WIDGET_BUTTONS, WidgetConfig(buttons = WidgetButton.entries.map { it.id }).clamped().buttons.size)
    }

    @Test
    fun aVolumeWidgetFromAnOlderVersionStaysAVolumeWidget() {
        assertEquals(WidgetControls.VOLUME, WidgetConfigs.oldVolume.controls)
        assertEquals(WidgetControls.BUTTONS, WidgetConfigs.default(WidgetKind.CONTROLS).controls)
    }

    @Test
    fun presetsReplaceByNameAndOnlyShareStyleAcrossKinds() {
        val oak = WidgetPreset(" Oak ", WidgetKind.PLAYER, WidgetConfig(finish = SurfaceFinish.WOOD, cornerDp = 8, face = WidgetFace.CD))
        val saved = WidgetConfigs.withPreset(emptyList(), oak)
        assertEquals("Oak", saved.single().name)
        val again = WidgetConfigs.withPreset(saved, oak.copy(name = "oak", config = WidgetConfig(cornerDp = 20)))
        assertEquals(20, again.single().config.cornerDp)
        assertEquals(2, WidgetConfigs.withPreset(again, oak.copy(kind = WidgetKind.STATS)).size)
        assertEquals(again, WidgetConfigs.withPreset(again, oak.copy(name = "  ")))
        assertEquals(saved, WidgetConfigs.decodePresets(WidgetConfigs.encodePresets(saved)))
        assertTrue(WidgetConfigs.decodePresets("oops").isEmpty())

        val library = WidgetConfigs.default(WidgetKind.LIBRARY).copy(source = WidgetSource.ARTISTS)
        val styled = WidgetConfigs.applyPreset(saved.single(), WidgetKind.LIBRARY, library)
        assertEquals(SurfaceFinish.WOOD, styled.finish)
        assertEquals(8, styled.cornerDp)
        assertEquals(WidgetSource.ARTISTS, styled.source)
        assertEquals(library.face, styled.face)
        assertEquals(WidgetFace.CD, WidgetConfigs.applyPreset(saved.single(), WidgetKind.PLAYER, WidgetConfig()).face)
    }

    @Test
    fun matchingTheAppCopiesItsLook() {
        val settings = UserSettings(
            playerUiStyle = PlayerUiStyle.VINYL,
            surfaceFinish = SurfaceFinish.CARBON,
            seekbarStyle = SeekbarStyle.GROOVE,
            darkTheme = false,
        )
        val matched = WidgetConfigs.matchApp(WidgetConfig(face = WidgetFace.CD, cornerDp = 10), settings)
        assertEquals(WidgetFace.VINYL, matched.face)
        assertEquals(SurfaceFinish.CARBON, matched.finish)
        assertEquals(SeekbarStyle.GROOVE, matched.progress)
        assertEquals(WidgetAccent.APP_THEME, matched.accent)
        assertEquals(WidgetTone.LIGHT, matched.tone)
        assertEquals(10, matched.cornerDp)
    }

    @Test
    fun everyPlayerStyleHasAFace() {
        PlayerUiStyle.entries.forEach { style ->
            CassetteDeckLayout.entries.forEach { deck -> WidgetConfigs.faceFor(style, deck, DazzleArtworkStyle.entries.first()) }
        }
        assertEquals(
            WidgetFace.OPEN_REEL,
            WidgetConfigs.faceFor(PlayerUiStyle.CASSETTE, CassetteDeckLayout.OPEN_REEL, DazzleArtworkStyle.entries.first()),
        )
        assertEquals(
            WidgetFace.DAZZLE_FLOW,
            WidgetConfigs.faceFor(PlayerUiStyle.APPLE_MUSIC, CassetteDeckLayout.CLASSIC_DECK, DazzleArtworkStyle.FLOW),
        )
    }
}
