package app.dazzit.player

import app.dazzit.player.core.DazzUDelayMatcher
import app.dazzit.player.hardware.MediaStoreArtSource
import app.dazzit.player.hardware.isMatchingFolderArtFileName
import app.dazzit.player.hardware.removableVolumeRoot
import app.dazzit.player.hardware.resolveMediaStoreArtSource
import app.dazzit.player.ui.components.ArtMissTracker
import app.dazzit.player.ui.components.artFolderKey
import app.dazzit.player.ui.components.decodePercentEncoding
import app.dazzit.player.ui.components.siblingArtKey
import app.dazzit.player.ui.components.uriMatchesFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class ArtworkCacheAndDazzUDelayTest {

    @Test
    fun siblingArtKeysPreventIdenticalAlbumNameCollisionsAcrossFoldersAndVolumes() {
        val internalKey = siblingArtKey("/storage/emulated/0/Music/ArtistA/Greatest Hits", "Cover.JPG")
        val otherArtistKey = siblingArtKey("/storage/emulated/0/Music/ArtistB/Greatest Hits", "cover.jpg")
        val sdCardKey = siblingArtKey("/storage/ABCD-1234/Music/ArtistA/Greatest Hits", "cover.jpg")
        val sameFolderNormalized = siblingArtKey("file:///storage/emulated/0/Music/ArtistA/Greatest%20Hits/", "cover.jpg")

        assertNotEquals(internalKey, otherArtistKey)
        assertNotEquals(internalKey, sdCardKey)
        assertNotEquals(otherArtistKey, sdCardKey)
        assertEquals(internalKey, sameFolderNormalized)
    }

    @Test
    fun artFolderKeyScopesFileAndSafUrisAndReturnsNullForOpaqueMediaStoreIds() {
        val track1 = artFolderKey("file:///storage/ABCD-1234/Music/Artist/Greatest%20Hits/01.flac")
        val track2 = artFolderKey("file:///storage/ABCD-1234/Music/Artist/Greatest%20Hits/02.flac")
        val otherAlbum = artFolderKey("file:///storage/ABCD-1234/Music/Other/Greatest%20Hits/01.flac")

        assertEquals(track1, track2)
        assertNotEquals(track1, otherAlbum)

        val saf1 = artFolderKey("content://com.android.externalstorage.documents/tree/ABCD-1234%3AMusic/document/ABCD-1234%3AMusic%2FArtist%2FAlbum%2F01.flac")
        val saf2 = artFolderKey("content://com.android.externalstorage.documents/tree/ABCD-1234%3AMusic/document/ABCD-1234%3AMusic%2FArtist%2FAlbum%2F02.flac")
        val safOther = artFolderKey("content://com.android.externalstorage.documents/tree/ABCD-1234%3AMusic/document/ABCD-1234%3AMusic%2FArtist%2FAlbum%202%2F01.flac")

        assertEquals(saf1, saf2)
        assertNotEquals(saf1, safOther)

        assertNull(artFolderKey("content://media/external/audio/media/42"))
    }

    @Test
    fun decodePercentEncodingPreservesPlusSigns() {
        assertEquals("/storage/SD/Pop+Rock/01 Track.flac", decodePercentEncoding("/storage/SD/Pop+Rock/01%20Track.flac"))
    }

    @Test
    fun uriMatchesFolderUsesStrictPathBoundariesForFileAndSafUris() {
        assertTrue(uriMatchesFolder("file:///storage/ABCD-1234/Music/Pop/01.flac", "/storage/ABCD-1234/Music/Pop"))
        assertTrue(uriMatchesFolder("file:///storage/ABCD-1234/Music/Pop/Disc1/01.flac", "/storage/ABCD-1234/Music/Pop"))
        assertFalse(uriMatchesFolder("file:///storage/ABCD-1234/Music/Pop2/01.flac", "/storage/ABCD-1234/Music/Pop"))

        val safPop = "content://com.android.externalstorage.documents/tree/ABCD-1234%3AMusic/document/ABCD-1234%3AMusic%2FPop%2F01.flac"
        val safPop2 = "content://com.android.externalstorage.documents/tree/ABCD-1234%3AMusic/document/ABCD-1234%3AMusic%2FPop2%2F01.flac"
        assertTrue(uriMatchesFolder(safPop, "/storage/ABCD-1234/Music/Pop"))
        assertFalse(uriMatchesFolder(safPop2, "/storage/ABCD-1234/Music/Pop"))
        assertTrue(uriMatchesFolder(safPop, "ABCD-1234:Music/Pop"))
        assertFalse(uriMatchesFolder(safPop2, "ABCD-1234:Music/Pop"))
    }

    @Test
    fun missTrackerExpiresAfterTtlAndSupportsTargetedFolderInvalidation() {
        var now = 1_000L
        val tracker = ArtMissTracker(ttlMs = 15_000L, maxEntries = 4, nowMs = { now })

        val a1 = "file:///storage/SD1/Music/AlbumA/01.flac"
        val a2 = "file:///storage/SD1/Music/AlbumA/02.flac"
        val b1 = "file:///storage/SD1/Music/AlbumB/01.flac"

        tracker.recordMiss(a1)
        tracker.recordMiss(a2)
        tracker.recordMiss(b1)
        assertTrue(tracker.isFreshMiss(a1))

        // Targeted invalidation removes only AlbumA.
        val removed = tracker.removeMatching { uriMatchesFolder(it, "/storage/SD1/Music/AlbumA") }
        assertEquals(2, removed)
        assertFalse(tracker.isFreshMiss(a1))
        assertFalse(tracker.isFreshMiss(a2))
        assertTrue(tracker.isFreshMiss(b1))

        // Short TTL expires automatically after removable SD remount.
        now += 15_000L
        assertFalse(tracker.isFreshMiss(b1))
        assertEquals(0, tracker.size())

        // Bounded LRU cap evicts oldest entry.
        for (i in 1..5) tracker.recordMiss("k$i")
        assertEquals(4, tracker.size())
        assertFalse(tracker.isFreshMiss("k1"))
        assertTrue(tracker.isFreshMiss("k5"))

        // Explicit clear reports count.
        assertEquals(4, tracker.clear())
        assertEquals(0, tracker.size())
    }

    @Test
    fun removableVolumeAndMediaStorePriorityProtectUnmountedSdAndSiblingCovers() {
        assertEquals("/storage/ABCD-1234", removableVolumeRoot("/storage/ABCD-1234/Music/01.flac"))
        assertNull(removableVolumeRoot("/storage/emulated/0/Music/01.flac"))
        assertNull(removableVolumeRoot("/storage/self/primary/Music/01.flac"))
        assertNull(removableVolumeRoot(null))

        // Unmounted removable volume never falls back to colliding MediaStore albumId.
        assertEquals(
            MediaStoreArtSource.NONE,
            resolveMediaStoreArtSource("/storage/ABCD-1234/Music/01.flac", albumId = 99L, volumeAvailable = false, hasSiblingArt = false),
        )
        // Sibling cover always wins over MediaStore albumId.
        assertEquals(
            MediaStoreArtSource.SIBLING_FOLDER,
            resolveMediaStoreArtSource("/storage/ABCD-1234/Music/01.flac", albumId = 99L, volumeAvailable = true, hasSiblingArt = true),
        )
        // MediaStore albumId is used only when mounted and no sibling cover exists.
        assertEquals(
            MediaStoreArtSource.MEDIASTORE_ALBUM_ART,
            resolveMediaStoreArtSource("/storage/ABCD-1234/Music/01.flac", albumId = 99L, volumeAvailable = true, hasSiblingArt = false),
        )
        assertEquals(
            MediaStoreArtSource.NONE,
            resolveMediaStoreArtSource("/storage/ABCD-1234/Music/01.flac", albumId = -1L, volumeAvailable = true, hasSiblingArt = false),
        )

        assertTrue(isMatchingFolderArtFileName("Cover.JPG"))
        assertTrue(isMatchingFolderArtFileName("folder.png"))
        assertFalse(isMatchingFolderArtFileName("track01.jpg"))
    }

    @Test
    fun delayMatcherRecoversPositiveNegativeAndZeroShifts() {
        val sampleRate = 48_000
        val rng = Random(7)
        val base = FloatArray(4096) { (rng.nextFloat() * 2f - 1f) * 0.6f }

        // Zero delay.
        val zero = DazzUDelayMatcher.estimate(base, base.copyOf(), sampleRate)
        assertEquals(0, zero.shiftSamples)
        assertTrue(zero.isReliable)
        assertTrue(zero.confidence > 0.999)

        // B delayed by +137 samples.
        val posLag = 137
        val bLate = FloatArray(base.size + posLag) { i -> if (i >= posLag) base[i - posLag] else 0f }
        val posAligned = DazzUDelayMatcher.align(base, bLate, sampleRate)
        assertEquals(posLag, posAligned.match.shiftSamples)
        assertTrue(posAligned.match.isReliable)
        assertEquals(0, posAligned.match.startA)
        assertEquals(posLag, posAligned.match.startB)
        assertEquals(posAligned.a.size, posAligned.b.size)
        assertEquals(base[200], posAligned.a[200], 1e-6f)
        assertEquals(base[200], posAligned.b[200], 1e-6f)

        // B early by 92 samples (shiftSamples = -92).
        val negLag = 92
        val aLate = FloatArray(base.size + negLag) { i -> if (i >= negLag) base[i - negLag] else 0f }
        val negAligned = DazzUDelayMatcher.align(aLate, base, sampleRate)
        assertEquals(-negLag, negAligned.match.shiftSamples)
        assertTrue(negAligned.match.isReliable)
        assertEquals(negLag, negAligned.match.startA)
        assertEquals(0, negAligned.match.startB)
        assertEquals(base[200], negAligned.a[200], 1e-6f)
        assertEquals(base[200], negAligned.b[200], 1e-6f)

        assertTrue(abs(posAligned.match.delayMs(sampleRate) - (137.0 * 1000.0 / 48_000.0)) < 1e-6)
        assertEquals("+2.9 ms", DazzUDelayMatcher.formatOffsetMs(137, 48_000))
        assertEquals("-1.9 ms", DazzUDelayMatcher.formatOffsetMs(-92, 48_000))
        assertEquals("0.0 ms", DazzUDelayMatcher.formatOffsetMs(0, 48_000))
    }

    @Test
    fun delayMatcherRejectsUncorrelatedSilenceShortInputsAndNaN() {
        val silence = FloatArray(512)
        val constant = FloatArray(512) { 0.25f }
        assertFalse(DazzUDelayMatcher.estimate(silence, constant, 48_000).isReliable)
        assertFalse(DazzUDelayMatcher.estimate(FloatArray(32) { 1f }, FloatArray(32) { 1f }, 48_000).isReliable)
        assertFalse(DazzUDelayMatcher.estimate(FloatArray(512) { sin(2 * PI * it / 32).toFloat() }, FloatArray(512) { Float.NaN }, 48_000).isReliable)
        assertFalse(DazzUDelayMatcher.estimate(FloatArray(512) { 0.5f }, FloatArray(512) { 0.5f }, 0).isReliable)
    }

    @Test
    fun excerptWindowClampsAndFormatsCorrectly() {
        val mid = DazzUDelayMatcher.computeExcerptWindow(anchorMs = 42_000L, durationMs = 200_000L)
        assertEquals(42_000L, mid.startMs)
        assertEquals(50_000L, mid.endMs)
        assertEquals(8_000L, mid.durationMs)
        assertEquals("0:42–0:50", mid.formatRange())

        val nearEnd = DazzUDelayMatcher.computeExcerptWindow(anchorMs = 198_000L, durationMs = 200_000L)
        assertEquals(192_000L, nearEnd.startMs)
        assertEquals(200_000L, nearEnd.endMs)

        val shortTrack = DazzUDelayMatcher.computeExcerptWindow(anchorMs = 1_500L, durationMs = 5_000L)
        assertEquals(0L, shortTrack.startMs)
        assertEquals(5_000L, shortTrack.endMs)
        assertTrue(shortTrack.isValid)

        val invalid = DazzUDelayMatcher.computeExcerptWindow(anchorMs = 10_000L, durationMs = 0L)
        assertFalse(invalid.isValid)
        assertEquals(0L, invalid.durationMs)
    }
}
