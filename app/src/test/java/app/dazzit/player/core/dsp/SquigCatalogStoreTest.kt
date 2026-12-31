package app.dazzit.player.core.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SquigCatalogStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val reviewer = SquigReviewerSite(
        "lab", "Lab · IEMs", "https://squig.link/lab/lab", "data", SquigSiteOrigin.OFFICIAL_INDEXED,
    )
    private val other = SquigReviewerSite(
        "another", "Another", "https://another.squig.link/headphones", "data/phones", SquigSiteOrigin.CUSTOM_SUBDOMAIN,
    )
    private val first = SquigPhoneEntry(reviewer, "ブランド", "Space Travel 2 Ultra", "Space Travel 2 Ultra A", "ANC on")
    private val second = first.copy(site = other, fileKey = "B", suffix = "ANC off")

    @Test fun refreshReplacesOnlyOneDatabaseAndKeepsVariantsAcrossRestarts() {
        val dir = temp.newFolder()
        val store = SquigCatalogStore(dir)
        store.save(reviewer, listOf(first.copy(model = "Older")))
        store.save(other, listOf(second))
        val variant = first.copy(fileKey = "C", suffix = "Deep fit")
        store.save(reviewer, listOf(first, variant))
        val restored = SquigCatalogStore(dir).read()
        assertEquals(setOf(first, variant, second), restored.toSet())
        assertEquals(3, restored.size)
        assertEquals(2, dir.listFiles()!!.size)
    }

    @Test fun badRefreshDoesNotOverwriteTheLastGoodBook() {
        val dir = temp.newFolder()
        val store = SquigCatalogStore(dir)
        store.save(reviewer, listOf(first))
        store.save(reviewer, emptyList())
        store.save(reviewer, listOf(first, second))
        store.save(reviewer, listOf(first.copy(model = "x".repeat(513))))
        assertEquals(listOf(first), store.read())
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test fun truncatedBookAndUnfinishedWriteLeaveOtherResultsUsable() {
        val dir = temp.newFolder()
        val store = SquigCatalogStore(dir)
        store.save(reviewer, listOf(first))
        val broken = dir.listFiles()!!.single()
        broken.writeBytes(broken.readBytes().dropLast(4).toByteArray())
        dir.resolve("squig.tmp").writeText("partial")
        store.save(other, listOf(second))
        assertEquals(listOf(second), store.read())
    }

    @Test fun onlyTrustedSquigPathsAreCached() {
        val dir = temp.newFolder()
        val store = SquigCatalogStore(dir)
        for (site in listOf(
            reviewer.copy(baseUrl = "https://squig.link.example.org"),
            reviewer.copy(baseUrl = "https://squig.link@other.example"),
            reviewer.copy(baseUrl = "http://squig.link"),
            reviewer.copy(baseUrl = "https://squig.link/../private"),
            reviewer.copy(dataPath = "../other"),
            reviewer.copy(dataPath = "/unsafe?query"),
        )) store.save(site, listOf(first.copy(site = site)))
        assertTrue(dir.listFiles()!!.isEmpty())
        assertTrue(store.read().isEmpty())
    }
}
