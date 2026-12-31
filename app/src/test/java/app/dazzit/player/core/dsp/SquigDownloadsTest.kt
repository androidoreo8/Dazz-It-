package app.dazzit.player.core.dsp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SquigDownloadsTest {
    @get:Rule val temp = TemporaryFolder()
    private val site = SquigReviewerSite(
        "sample", "Reviewer · IEMs", "https://squig.link/lab/sample", origin = SquigSiteOrigin.OFFICIAL_INDEXED,
    )
    private val entry = SquigPhoneEntry(site, "Example", "Model 2", "Example Model 2", "Deep fit")
    private val points = listOf(FrPoint(20f, 3.75f), FrPoint(1000f, 0f), FrPoint(12_345.5f, -2.25f))
    private val curve = SquigFrCurve(entry.uniqueId, entry.displayLabel, site.host, points)

    @Test fun savedModelIsAvailableAfterRestartEvenWhenUsedAsTarget() {
        val directory = temp.newFolder()
        SquigDownloads(directory, targets = false).save(entry, curve.copy(isTarget = true))
        val reopened = SquigDownloads(directory, targets = false)
        assertEquals(listOf(entry), reopened.entries())
        assertEquals(curve, reopened.load(entry))
        assertNull(reopened.load(entry.copy(suffix = "Shallow")))
        assertTrue(reopened.remove(entry))
        assertFalse(reopened.remove(entry))
        assertTrue(reopened.entries().isEmpty())
        assertNull(reopened.load(entry))
    }

    @Test fun reviewerTargetIsSeparateFromAModelWithTheSameKey() {
        val directory = temp.newFolder()
        val models = SquigDownloads(directory, targets = false)
        val targets = SquigDownloads(directory, targets = true)
        val target = SquigFrCurve(entry.uniqueId, entry.model, site.host, points, true)
        models.save(entry, curve)
        targets.save(entry, target)
        assertEquals(target, targets.load(entry))
        assertTrue(targets.remove(entry))
        assertEquals(curve, models.load(entry))
    }

    @Test fun invalidReplacementPreservesGoodDownload() {
        val directory = temp.newFolder()
        val store = SquigDownloads(directory, targets = false)
        store.save(entry, curve)
        for (invalid in listOf(FrPoint(1000f, 3f), FrPoint(2000f, Float.NaN), FrPoint(40_001f, 2f))) {
            assertThrows(IllegalArgumentException::class.java) {
                store.save(entry, curve.copy(points = points.take(2) + invalid))
            }
        }
        val bad = entry.copy(site = site.copy(baseUrl = "https://squig.link.example.org"))
        assertThrows(IllegalArgumentException::class.java) {
            store.save(bad, curve.copy(id = bad.uniqueId))
        }
        assertEquals(curve, store.load(entry))
        assertEquals(1, directory.listFiles()!!.size)
    }

    @Test fun corruptDownloadDoesNotHideOtherGraphs() {
        val directory = temp.newFolder()
        val store = SquigDownloads(directory, targets = false)
        store.save(entry, curve)
        val file = directory.listFiles()!!.single()
        val bytes = file.readBytes()
        file.writeBytes(bytes.copyOf(bytes.size / 2))
        val other = entry.copy(suffix = "Shallow")
        store.save(other, curve.copy(id = other.uniqueId))
        assertNull(store.load(entry))
        assertEquals(listOf(other), store.entries())
    }
}
