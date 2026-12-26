package app.dazzit.player

import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.dsp.PeqProfiles
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.prepareProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class PeqProfilesTest {
    @Test
    fun apoExportsPreserveSaferPreampAndSkipUnusedSlots() {
        val preset = PeqProfiles.parse(
            "Desk",
            "\uFEFFPreamp: -9,5dB\r\nFilter 1: ON PK Fc 876Hz Gain +4dB Q 1.0\r\nFilter 2: OFF None",
        )
        assertEquals(1, preset.bands.size)
        assertEquals(-9.5f, PeqProfiles.safePreamp(preset, 48_000), 0f)
    }

    @Test
    fun jsonRoundTripKeepsNameDisabledBandsAndFractionalValues() {
        val preset = PeqProfiles.parse(
            "",
            """{"name":"Desk","parametric_eq":{"preamp_db":-2.25,"filters":[
                {"type":"LOW_SHELF","fc":105.5,"gain":2.35,"q":0.707},
                {"type":"HSC","fc":8100,"gain":-3,"q":1.2,"enabled":false}
            ]}}""",
        )
        assertEquals("Desk", preset.name)
        assertEquals(FilterKind.LOW_SHELF, preset.bands.first().kind)
        assertFalse(preset.bands.last().enabled)
        assertEquals(preset, PeqProfiles.parse("", PeqProfiles.toJson(preset)))
    }

    @Test
    fun headroomCombinesCoincidentNarrowPeaksAndIgnoresDisabledFilters() {
        val preset = PeqProfiles.parse(
            "Peaks",
            """{"bands":[
                {"kind":"PEAKING","freqHz":1223,"gainDb":4,"q":80},
                {"type":"PK","Fc":1223,"Gain":3,"Q":80},
                {"type":"PK","Fc":1223,"Gain":9,"Q":80,"enabled":"off"}
            ]}""",
        )
        assertEquals(-7f, PeqProfiles.safePreamp(preset, 48_000), 0.001f)
    }

    @Test
    fun invalidProfilesFailInsteadOfApplyingPartialOrUnsafeBands() {
        for (input in listOf(
            """{"bands":[]}""",
            """[{"fc":1000,"gain":"NaN"}]""",
            """[{"fc":1,"gain":3,"type":"unknown"}]""",
            """[{"fc":1000,"gain":3},{"fc":500,"gain":2,"q":0}]""",
            """[{"fc":300,"gain":3,"enabled":"maybe"}]""",
            """{"filters":""",
            "Filter 1: ON PK Fc 1000 Hz Gain 80 dB Q 1",
            List(65) { """{"fc":500,"gain":1}""" }.joinToString(",", "[", "]"),
        )) {
            assertThrows(DazzitException.InvalidPreset::class.java) { PeqProfiles.parse("Bad", input) }
        }
    }

    @Test
    fun previewIncludesToneButExcludesGraphicEqThatWillBeDisabled() {
        val state = DazzitUiState()
        val profile = "Filter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1"
        val boosted = state.copy(settings = state.settings.copy(
            graphicEqEnabled = true, graphicEqBandsDb = List(10) { 10f },
            toneEnabled = true, bassDb = 6f,
        ))
        val toneOnly = boosted.copy(settings = boosted.settings.copy(graphicEqEnabled = false))
        val preview = boosted.prepareProfile("Desk", profile)
        assertEquals(toneOnly.prepareProfile("Desk", profile), preview)
        org.junit.Assert.assertTrue(preview.preampDb <= -5.9f)
    }

    @Test
    fun extremeHeadroomIsRejectedRatherThanSilentlyClamped() {
        val text = (1..2).joinToString("\n") { "Filter $it: ON PK Fc 1000 Hz Gain 25 dB Q 1" }
        assertThrows(IllegalArgumentException::class.java) { DazzitUiState().prepareProfile("Hot", text) }
    }
}
