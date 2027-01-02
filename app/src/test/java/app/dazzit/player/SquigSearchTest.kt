package app.dazzit.player

import app.dazzit.player.core.dsp.SquigPhoneEntry
import app.dazzit.player.core.dsp.SquigReviewerSite
import app.dazzit.player.core.dsp.SquigSearch
import app.dazzit.player.core.dsp.SquigSiteOrigin
import app.dazzit.player.core.dsp.squigMatcher
import org.junit.Assert.assertEquals
import org.junit.Test

class SquigSearchTest {
    private val site = SquigReviewerSite(
        "sample", "Sample · IEMs", "https://sample.squig.link", origin = SquigSiteOrigin.OFFICIAL_INDEXED,
    )

    private fun travel(model: String, suffix: String = "") =
        SquigPhoneEntry(site, "Moondrop", model, "Moondrop $model", suffix)

    @Test fun generationAndEditionMustComeFromTheModel() {
        val ultra = travel("Space Travel 2 Ultra")
        val fitting = ultra.copy(suffix = "Deep")
        val entries = listOf(
            travel("Space Travel"),
            travel("Space Travel 2"),
            travel("Space Travel Ultra", "Fit 2"),
            travel("Space Travel 20 Ultra"),
            travel("Space Travel 12 Ultra"),
            travel("Space Travel").copy(site = site.copy(displayName = "Ultra 2 · IEMs")),
            travel("Space Travel 2").copy(site = site.copy(subdomain = "ultra")),
            fitting, ultra,
        )
        val index = SquigSearch(entries)
        for (query in listOf("Moondrop Space Travel 2 Ultra", "space-travel 2ULTRA", "  ultra   2 travel  ")) {
            assertEquals(listOf(ultra, fitting), index.search(query))
            assertEquals(setOf(ultra, fitting), entries.filter(squigMatcher(query)).toSet())
        }
        assertEquals(listOf(fitting), index.search("Space Travel 2 Ultra deep"))
    }

    @Test fun exactModelsRankFirstWithoutDroppingReviewersAndVariants() {
        val six = SquigPhoneEntry(site, "Sennheiser", "HD600", "hd600")
        val plus = six.copy(model = "HD-600 Plus", fileKey = "hd600plus")
        val other = travel("Space Travel 2")
        val index = SquigSearch(listOf(plus, other, six))
        assertEquals(listOf(six, plus), index.search("Sennheiser HD 600"))
        assertEquals(listOf(six, plus), index.search("hd600"))
        assertEquals(listOf(other, six, plus), index.search("sample"))
        assertEquals(emptyList<SquigPhoneEntry>(), index.search("HD60"))
    }

    @Test fun catalogAndSearchReturnEveryMatchingMeasurement() {
        val rows = (0..149).map { travel("Sample $it") }
        val index = SquigSearch(rows)
        assertEquals(rows.toSet(), index.search("").toSet())
        assertEquals(rows.toSet(), index.search("Moondrop").toSet())
    }
}
