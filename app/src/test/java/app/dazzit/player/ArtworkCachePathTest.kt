package app.dazzit.player

import app.dazzit.player.hardware.ArtworkLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ArtworkCachePathTest {
    @Test
    fun resolvesPublishedCoverAfterTempDirectoryRename() {
        val cacheDir = Files.createTempDirectory("dazzit_cache_test").toFile()
        try {
            val id = "dQw4w9WgXcQ"
            val songsDir = File(cacheDir, "songs").apply { mkdirs() }
            val tempDir = Files.createTempDirectory(songsDir.toPath(), ".part-$id.").toFile()
            val tempAudio = File(tempDir, "audio").apply { writeText("stub") }
            val tempCover = File(tempDir, "cover").apply { writeText("img") }

            // Before publish: resolves temp cover directly
            assertEquals(tempCover, ArtworkLoader.resolveSongCacheCoverFile(cacheDir, tempAudio.path))

            // Atomic publish renames .part-<id>.xxx -> <id>
            val publishedDir = File(songsDir, id)
            check(tempDir.renameTo(publishedDir))
            val publishedCover = File(publishedDir, "cover")

            // Stale temp URI still resolves the published cover cleanly
            assertEquals(publishedCover, ArtworkLoader.resolveSongCacheCoverFile(cacheDir, tempAudio.path))
            assertNull(ArtworkLoader.resolveSongCacheCoverFile(cacheDir, File(songsDir, ".part-unknown1234.1/audio").path))
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}
