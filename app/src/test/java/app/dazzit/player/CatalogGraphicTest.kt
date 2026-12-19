package app.dazzit.player

import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CatalogGraphicTest {
    @Test fun legacyAndDenseGraphicEq() {
        val old = DspToneAndGraphicState()
        assertEquals(10, old.graphicEqBandsDb.size)
        for (n in 1..64) {
            val hz = DspToneAndGraphicState.frequencies(n)
            assertEquals(n, hz.size)
            assertTrue(hz.zipWithNext().all { (a, b) -> a < b })
            val gains = DspToneAndGraphicState.resize(List(10) { -3f }, n)
            val preset = DspChainComposer.composeEffectivePreset(
                false, PeqPreset("Test", 0f, emptyList()),
                old.copy(graphicEqEnabled = true, graphicEqBandsDb = gains)
            )!!
            assertEquals(hz, preset.bands.map { it.freqHz })
            assertTrue(preset.bands.all { it.gainDb == -3f && it.q.isFinite() })
        }
    }

    @Test fun directoryAndCommunity() {
        val sites = SquigLinkCrawler.directorySites(
            """[{"username":"a","urlType":"subdomain","dbs":[{"folder":"iem"}]},
                {"username":"b","urlType":"labFolder"},{"username":"bad.net","urlType":"subdomain"}]"""
        )
        assertEquals(listOf("https://a.squig.link/iem", "https://squig.link/lab/b"), sites.map { it.baseUrl })
        assertTrue(SquigLinkCrawler.unindexedCommunitySites.any { it.subdomain == "dart" })
    }

    @Test fun targetsOnlyFromDeclaredFiles() {
        val config = """const targets = [
            { type:"Reference", files:["A","B","A"] },
            // {files:["Hidden"]}
            {files:['C']}
        ]; const other = [{files:["D"]}];"""
        assertEquals(listOf("A", "B", "C"), SquigLinkCrawler.targetNames(config))
    }
}
