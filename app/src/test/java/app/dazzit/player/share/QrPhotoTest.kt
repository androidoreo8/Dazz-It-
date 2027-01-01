package app.dazzit.player.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QrPhotoTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun sampleSizeBringsPicturesWithinTheReader() {
        assertEquals(1, qrSampleSize(1024, 768, 8192))
        assertEquals(2, qrSampleSize(1025, 768, 8192))
        assertEquals(4, qrSampleSize(3024, 4032, 16384))
        assertEquals(16, qrSampleSize(16320, 12240, 16384))
    }

    @Test
    fun picturesOutsideTheLimitAreRefused() {
        assertTrue(runCatching { qrSampleSize(8193, 100, 8192) }.isFailure)
        assertTrue(runCatching { qrSampleSize(100, 16385, 16384) }.isFailure)
        // BitmapFactory reports -1 for a file it cannot size.
        assertTrue(runCatching { qrSampleSize(-1, -1, 16384) }.isFailure)
    }

    @Test
    fun onlyAnUnawaitedPhotoIsCleared() {
        val photo = scanPhotoFile(folder.root)
        photo.parentFile!!.mkdirs()
        photo.writeText("photo")

        clearLeftoverScan(folder.root, pending = true)
        assertTrue(photo.exists())

        clearLeftoverScan(folder.root, pending = false)
        assertFalse(photo.exists())
    }
}
