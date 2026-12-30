package app.dazzit.player

import app.dazzit.player.ui.screens.DspSectionTab
import app.dazzit.player.ui.screens.eqEntryIndex
import app.dazzit.player.ui.screens.eqEntryTab
import app.dazzit.player.ui.screens.easyEqSummary
import app.dazzit.player.core.EasyEqRouteProfile
import app.dazzit.player.core.dsp.SoundDial
import org.junit.Test

class EqEntryTest {
    @Test fun shortWindowOpensAtDialAndTabletKeepsOverview() {
        check(eqEntryIndex(null, true) == 4 && eqEntryTab(null) == DspSectionTab.EASY_EQ)
        check(eqEntryIndex(null, false) == 0)
        for (id in listOf("tone", "geq", "peq", "dazzu", "easyeq")) {
            check(eqEntryIndex(id, false) == 4 && eqEntryIndex(id, true) == 4)
        }
        check(eqEntryTab("tone") == DspSectionTab.TONE_DITHER)
        check(eqEntryTab("geq") == DspSectionTab.GRAPHIC_10)
        check(eqEntryTab("peq") == DspSectionTab.PARAMETRIC)
        check(eqEntryTab("dazzu") == DspSectionTab.EASY_EQ)
        check(eqEntryTab("easyeq") == DspSectionTab.EASY_EQ)
    }

    @Test fun settingsReflectsTheActiveDialOrCopy() {
        val profile = EasyEqRouteProfile(strength = 35)
        check(easyEqSummary(EasyEqRouteProfile()) == null)
        check(easyEqSummary(profile) == "Fuller 35%")
        check(easyEqSummary(profile.copy(baseline = true)) == "Baseline")
        for (geq in listOf(true, false)) {
            val copy = SoundDial.convert(profile, 48000, geq).copy
            val saved = profile.copy(converted = copy)
            check(easyEqSummary(saved) == "Fuller 35%")
            check(easyEqSummary(saved.copy(useCopy = true)) == if (geq) "GEQ copy" else "PEQ copy")
        }
    }
}
