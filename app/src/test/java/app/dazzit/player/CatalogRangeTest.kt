package app.dazzit.player

import app.dazzit.player.hardware.AddonSourceManager
import app.dazzit.player.stream.CatalogAudio
import org.junit.Assert.*
import org.junit.Test

class CatalogRangeTest {
    @Test fun validatesRangeAndShortLastBlock() {
        assertEquals(100L, CatalogAudio.checkedLength("bytes 64-99/100",64,127))
        for (bad in listOf(null, "bytes 0-99/100", "bytes 64-98/100", "bytes 64-99/*")) {
            assertTrue(runCatching { CatalogAudio.checkedLength(bad,64,127) }.isFailure)
        }
    }

    @Test fun distinguishesManifestAndCatalog() {
        assertTrue(AddonSourceManager.isStaticCatalog("https://example.org/dazzit-source.json"))
        assertTrue(AddonSourceManager.isStaticCatalog("https://example.org/mix.m3u"))
        assertFalse(AddonSourceManager.isStaticCatalog("https://example.org/manifest.json"))
    }
}
