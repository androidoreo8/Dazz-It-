package app.dazzit.player

import app.dazzit.player.core.ImportedOsuStore
import app.dazzit.player.core.OsuBeatmapImporter
import app.dazzit.player.core.StoryboardOrigin
import app.dazzit.player.ui.screens.StoryboardBitmapCache
import app.dazzit.player.ui.screens.anchorFactors
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DazuStoryboardImporterTest {
    private val sampleOsu = """
        osu file format v14
        [Metadata]
        Title:Test Track
        Artist:Test Artist
        Version:Normal
        [Difficulty]
        ApproachRate:8
        CircleSize:4
        OverallDifficulty:7
        [Events]
        Sprite,Background,Centre,"sb/inline.png",320,240
         F,0,0,1000,0,1
        [HitObjects]
        256,192,1000,1,0,0:0:0:0:
    """.trimIndent()

    private val sampleOsb = """
        [Variables]
        ${'$'}bg=sb/main_bg.jpg
        [Events]
        Sprite,Background,Centre,"${'$'}bg",320,240
         F,0,0,1000,1,1
        Animation,Foreground,BottomCentre,"sb\\anim\\spark.png",320,240,2,100,LoopForever
         F,0,0,500,1,1
        Sprite,Overlay,TopLeft,"../evil.png",0,0
         F,0,0,100,1,1
    """.trimIndent()

    private fun buildZip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun normalizeSafeRelativePathRejectsTraversalAndNormalizesSlashes() {
        assertEquals("sb/bg.png", OsuBeatmapImporter.normalizeSafeRelativePath("sb\\bg.png"))
        assertEquals("sb/bg.png", OsuBeatmapImporter.normalizeSafeRelativePath("\"sb/./bg.png\""))
        assertNull(OsuBeatmapImporter.normalizeSafeRelativePath("../secret.png"))
        assertNull(OsuBeatmapImporter.normalizeSafeRelativePath("sb/../../secret.png"))
        assertNull(OsuBeatmapImporter.normalizeSafeRelativePath("/etc/passwd"))
        assertNull(OsuBeatmapImporter.normalizeSafeRelativePath("C:\\Windows\\system32\\a.png"))
        assertNull(OsuBeatmapImporter.normalizeSafeRelativePath("sb/bad\u0000.png"))
        assertNull(OsuBeatmapImporter.normalizeSafeRelativePath("   "))
    }

    @Test
    fun parseOszPackagePreservesOsbAndReferencedAssetsOnly() {
        val bgBytes = byteArrayOf(1, 2, 3, 4)
        val inlineBytes = byteArrayOf(5, 6, 7)
        val frame0Bytes = byteArrayOf(8, 9)
        val frame1Bytes = byteArrayOf(10, 11)
        val zipBytes = buildZip(
            listOf(
                // Deliberately put images before scripts to test order independence.
                "SB/Main_BG.JPG" to bgBytes,
                "sb/inline.png" to inlineBytes,
                "sb/anim/spark0.png" to frame0Bytes,
                "sb/anim/spark1.png" to frame1Bytes,
                "sb/unused.png" to byteArrayOf(99, 99),
                "audio.mp3" to byteArrayOf(7, 7, 7),
                "../evil.png" to byteArrayOf(13, 13),
                "map.osu" to sampleOsu.toByteArray(Charsets.UTF_8),
                "map.osb" to sampleOsb.toByteArray(Charsets.UTF_8),
            ),
        )

        val pkg = OsuBeatmapImporter.parseOszPackage(ByteArrayInputStream(zipBytes))
        assertEquals(1, pkg.maps.size)
        assertTrue(pkg.storyboardTexts.containsKey("map.osb"))
        assertTrue(pkg.storyboardTexts.containsKey("map.osu"))
        assertEquals(4, pkg.assets.size)
        assertArrayEquals(bgBytes, pkg.assets["SB/Main_BG.JPG"])
        assertArrayEquals(inlineBytes, pkg.assets["sb/inline.png"])
        assertArrayEquals(frame0Bytes, pkg.assets["sb/anim/spark0.png"])
        assertArrayEquals(frame1Bytes, pkg.assets["sb/anim/spark1.png"])
    }

    @Test
    fun importBeatmapFolderAndStoreRoundTripResolveSafely() {
        val srcDir = Files.createTempDirectory("dazu_sb_src").toFile()
        val storeDir = Files.createTempDirectory("dazu_sb_store").toFile()
        try {
            File(srcDir, "map.osu").writeText(sampleOsu)
            File(srcDir, "map.osb").writeText(sampleOsb)
            File(srcDir, "sb/anim").mkdirs()
            File(srcDir, "sb/Main_BG.jpg").writeBytes(byteArrayOf(1, 2, 3))
            File(srcDir, "sb/inline.png").writeBytes(byteArrayOf(4, 5))
            File(srcDir, "sb/anim/spark0.png").writeBytes(byteArrayOf(6))
            File(srcDir, "sb/anim/spark1.png").writeBytes(byteArrayOf(7))
            File(srcDir, "sb/extra.png").writeBytes(byteArrayOf(8, 8))

            val pkg = OsuBeatmapImporter.importBeatmapFolder(srcDir)
            assertEquals(1, pkg.maps.size)
            assertEquals(4, pkg.assets.size)

            val key = ImportedOsuStore.normalizeKey("Test Track", "Test Artist")
            ImportedOsuStore.saveStoryboardForKey(storeDir, key, pkg.storyboardTexts, pkg.assets)
            val loaded = ImportedOsuStore.loadStoryboardFromDir(File(storeDir, "${key}_sb"))
            assertNotNull(loaded)
            assertNotNull(loaded!!.resolveAsset("sb\\main_bg.jpg"))
            assertNotNull(loaded.resolveAsset("sb/inline"))
            assertNull(loaded.resolveAsset("../evil.png"))
        } finally {
            srcDir.deleteRecursively()
            storeDir.deleteRecursively()
        }
    }

    @Test
    fun anchorFactorsAndSampleSizeMatchContract() {
        assertEquals(0f to 0f, StoryboardOrigin.TopLeft.anchorFactors())
        assertEquals(0.5f to 0.5f, StoryboardOrigin.Centre.anchorFactors())
        assertEquals(0.5f to 1f, StoryboardOrigin.BottomCentre.anchorFactors())
        assertEquals(1f to 1f, StoryboardOrigin.BottomRight.anchorFactors())

        assertEquals(1, StoryboardBitmapCache.computeInSampleSize(800, 600, 960))
        assertEquals(2, StoryboardBitmapCache.computeInSampleSize(1920, 1080, 960))
        assertEquals(4, StoryboardBitmapCache.computeInSampleSize(3840, 2160, 960))
    }
}
