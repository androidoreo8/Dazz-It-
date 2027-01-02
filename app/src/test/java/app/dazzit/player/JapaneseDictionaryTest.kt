package app.dazzit.player

import app.dazzit.player.hardware.JapaneseDictionary
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.hardware.VideoNetwork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class JapaneseDictionaryTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun downloadRequiresConsentEvenOnWifiAndNeverRunsInLocalMode() {
        assertFalse(JapaneseDictionary.mayDownload(true, VideoNetwork.WIFI, userAsked = false))
        assertTrue(JapaneseDictionary.mayDownload(true, VideoNetwork.WIFI, userAsked = true))
        assertFalse(JapaneseDictionary.mayDownload(true, VideoNetwork.METERED_WIFI, userAsked = false))
        assertFalse(JapaneseDictionary.mayDownload(true, VideoNetwork.MOBILE, userAsked = false))
        assertTrue(JapaneseDictionary.mayDownload(true, VideoNetwork.MOBILE, userAsked = true))
        assertFalse(JapaneseDictionary.mayDownload(true, VideoNetwork.NONE, userAsked = true))
        assertFalse(JapaneseDictionary.mayDownload(false, VideoNetwork.WIFI, userAsked = true))
    }

    @Test
    fun onlyMissingOrFailedDataNeedsAPrompt() {
        assertTrue(JapaneseDictionary.needsDownload(JapaneseDictionary.State.Missing))
        assertTrue(JapaneseDictionary.needsDownload(JapaneseDictionary.State.Failed("Offline")))
        assertFalse(JapaneseDictionary.needsDownload(JapaneseDictionary.State.Checking))
        assertFalse(JapaneseDictionary.needsDownload(JapaneseDictionary.State.Downloading(25)))
        assertFalse(JapaneseDictionary.needsDownload(JapaneseDictionary.State.Ready))
    }

    @Test
    fun unpackKeepsOnlyCompleteDictionaries() {
        val jar = temp.newFile("dictionary.jar")
        ZipOutputStream(jar.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(JapaneseDictionary.ENTRY_PREFIX + "a.bin"))
            zip.write(byteArrayOf(1, 2, 3))
            zip.closeEntry()
        }
        val good = File(temp.root, "good")
        JapaneseDictionary.unpack(jar, good, mapOf("a.bin" to 3L))
        assertTrue(JapaneseDictionary.isComplete(good, mapOf("a.bin" to 3L)))

        for (wrong in listOf(mapOf("a.bin" to 4L), mapOf("b.bin" to 3L))) {
            val bad = File(temp.root, "bad")
            val failed = try {
                JapaneseDictionary.unpack(jar, bad, wrong)
                false
            } catch (_: IOException) {
                true
            }
            assertTrue(failed)
            assertFalse(bad.exists())
            assertFalse(File(bad.path + ".part").exists())
        }
    }

    @Test
    fun hashIsLowercaseHex() {
        assertEquals("000fff", JapaneseDictionary.hex(byteArrayOf(0, 15, -1)))
        assertEquals(64, JapaneseDictionary.JAR_SHA256.length)
    }

    @Test
    fun withoutDictionaryOnlyLinesWithoutKanjiAreRomanized() {
        assertEquals("sakura", LyricsRomanizer.romanizeWithoutDictionary("さくら"))
        assertEquals("rokku", LyricsRomanizer.romanizeWithoutDictionary("ロック"))
        assertEquals("夜空の星", LyricsRomanizer.romanizeWithoutDictionary("夜空の星"))
    }
}
