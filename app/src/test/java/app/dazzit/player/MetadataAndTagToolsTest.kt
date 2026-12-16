package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.data.LyricsSaveDestination
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.AudioTagWriter
import app.dazzit.player.hardware.DuplicateMatchReason
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.MetadataAndArtResolver
import app.dazzit.player.hardware.OnlineMetadataCandidate
import app.dazzit.player.hardware.TrackFileFacts
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class MetadataAndTagToolsTest {

    private fun track(
        id: String,
        title: String,
        artist: String,
        album: String,
        codec: LocalCodec = LocalCodec.FLAC,
        sampleRate: Int = 44_100,
        bitDepth: Int = 16,
        bitrateKbps: Int = 900,
        durationMs: Long = 200_000L,
    ) = LibraryTrack(
        id = id,
        title = title,
        artist = artist,
        album = album,
        codec = codec,
        format = AudioFormat(sampleRate = sampleRate, bitDepth = bitDepth, channels = 2),
        durationMs = durationMs,
        bitrateKbps = bitrateKbps,
    )

    @Test
    fun settingsDefaultsEnableOnlineMetadataAndArtAndSeparateLrc() {
        val defaults = UserSettings()
        assertTrue(defaults.onlineMetadataAndArtEnabled)
        assertEquals(LyricsSaveDestination.SEPARATE_LRC, defaults.lyricsSaveDestination)
        assertEquals(
            LyricsSaveDestination.EMBEDDED_TAG,
            LyricsSaveDestination.fromStoredName("EMBEDDED_TAG"),
        )
        assertEquals(
            LyricsSaveDestination.SEPARATE_LRC,
            LyricsSaveDestination.fromStoredName("UNKNOWN_VALUE"),
        )
    }

    @Test
    fun evaluateDiffNeverAutoReplacesExistingTagsOrEmbeddedArtAndFlagsConflicts() {
        val candidate = OnlineMetadataCandidate(
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            artworkUrl = "https://example.com/art.jpg",
            durationMs = 243_000L,
            sourceProvider = "iTunes",
        )

        // 1. Untagged/placeholder file -> fills missing metadata and missing cover, zero conflict
        val untagged = track("t1", "01 - track_01", "Unknown Artist", "Local Storage")
        val untaggedFacts = TrackFileFacts(
            trackId = "t1",
            fileName = "01 - track_01.mp3",
            fileSizeBytes = 3_000_000L,
            hasEmbeddedArtwork = false,
            embeddedArtworkSha256 = null,
            hasSiblingFolderArt = false,
            hasOverrideArtwork = false,
            existingTitleTag = null,
            existingArtistTag = null,
            existingAlbumTag = null,
        )
        val fillEval = MetadataAndArtResolver.evaluateDiff(untagged, untaggedFacts, candidate)
        assertEquals("Midnight City", fillEval.fillTitle)
        assertEquals("M83", fillEval.fillArtist)
        assertEquals("Hurry Up, We're Dreaming", fillEval.fillAlbum)
        assertEquals("https://example.com/art.jpg", fillEval.fillCoverUrl)
        assertNull(fillEval.conflict)

        // 2. Tagged file with existing cover differing from online match -> zero auto-fill, surfaces conflict
        val tagged = track("t2", "Midnight City (Live)", "M83 Band", "Single Cut")
        val taggedFacts = TrackFileFacts(
            trackId = "t2",
            fileName = "midnight.flac",
            fileSizeBytes = 24_000_000L,
            hasEmbeddedArtwork = true,
            embeddedArtworkSha256 = "abc123coverhash",
            hasSiblingFolderArt = false,
            hasOverrideArtwork = false,
            existingTitleTag = "Midnight City (Live)",
            existingArtistTag = "M83 Band",
            existingAlbumTag = "Single Cut",
        )
        val conflictEval = MetadataAndArtResolver.evaluateDiff(tagged, taggedFacts, candidate)
        assertNull(conflictEval.fillTitle)
        assertNull(conflictEval.fillArtist)
        assertNull(conflictEval.fillAlbum)
        assertNull(conflictEval.fillCoverUrl)
        assertNotNull(conflictEval.conflict)
        assertTrue(conflictEval.conflict!!.metadataDiffers)
        assertTrue(conflictEval.conflict!!.coverDiffers)

        // 3. Tagged file matching online candidate -> zero conflict, zero overwrite
        val exact = track("t3", "Midnight City", "M83", "Hurry Up, We're Dreaming")
        val exactFacts = taggedFacts.copy(
            trackId = "t3",
            existingTitleTag = "Midnight City",
            existingArtistTag = "M83",
            existingAlbumTag = "Hurry Up, We're Dreaming",
        )
        val exactEval = MetadataAndArtResolver.evaluateDiff(exact, exactFacts, candidate)
        assertNull(exactEval.fillCoverUrl)
        assertNull(exactEval.conflict)
    }

    @Test
    fun detectPotentialDuplicatesCatchesMetadataFilenameAndCoverWithoutAlbumFalsePositives() {
        val flacCopy = track("id_flac", "Daft Punk - Harder Better", "Daft Punk", "Discovery", LocalCodec.FLAC, 96_000, 24, 2_800, 224_000L)
        val mp3Copy = track("id_mp3", "Daft Punk - Harder Better", "Daft Punk", "Discovery", LocalCodec.MP3, 44_100, 16, 320, 224_500L)
        val stemCopy = track("id_stem", "01 - Track Copy", "Unknown Artist", "Downloads", LocalCodec.MP3, 44_100, 16, 192, 180_000L)
        val stemCopy2 = track("id_stem2", "Track Copy", "Unknown Artist", "Downloads", LocalCodec.AAC, 44_100, 16, 256, 180_200L)

        // Two distinct tracks on the same album sharing identical album cover art must NOT be flagged as duplicates
        val albumTrack1 = track("alb1", "Aerodynamic", "Daft Punk", "Discovery", LocalCodec.FLAC, 44_100, 16, 950, 207_000L)
        val albumTrack2 = track("alb2", "Digital Love", "Daft Punk", "Discovery", LocalCodec.FLAC, 44_100, 16, 940, 298_000L)

        val facts = mapOf(
            "id_flac" to TrackFileFacts("id_flac", "02 - Harder Better.flac", 32_000_000L, true, "same_cover_a", false, false, "Harder Better", "Daft Punk", "Discovery"),
            "id_mp3" to TrackFileFacts("id_mp3", "Harder Better (1).mp3", 8_000_000L, true, "same_cover_a", false, false, "Harder Better", "Daft Punk", "Discovery"),
            "id_stem" to TrackFileFacts("id_stem", "01 - Demo Song (1).mp3", 4_000_000L, false, null, false, false, null, null, null),
            "id_stem2" to TrackFileFacts("id_stem2", "Demo Song.m4a", 5_000_000L, false, null, false, false, null, null, null),
            "alb1" to TrackFileFacts("alb1", "02 - Aerodynamic.flac", 25_000_000L, true, "album_cover_hash", false, false, "Aerodynamic", "Daft Punk", "Discovery"),
            "alb2" to TrackFileFacts("alb2", "03 - Digital Love.flac", 35_000_000L, true, "album_cover_hash", false, false, "Digital Love", "Daft Punk", "Discovery"),
        )

        val groups = MetadataAndArtResolver.detectPotentialDuplicates(
            tracks = listOf(flacCopy, mp3Copy, stemCopy, stemCopy2, albumTrack1, albumTrack2),
            factsByTrackId = facts,
        )

        assertEquals(2, groups.size)
        val metaGroup = groups.first { it.entries.any { e -> e.track.id == "id_flac" } }
        assertEquals("id_flac", metaGroup.recommendedKeepTrackId)
        assertTrue(DuplicateMatchReason.METADATA in metaGroup.reasons)
        assertTrue(DuplicateMatchReason.COVER_ART in metaGroup.reasons)

        val fileGroup = groups.first { it.entries.any { e -> e.track.id == "id_stem" } }
        assertTrue(DuplicateMatchReason.FILENAME in fileGroup.reasons)

        assertFalse(groups.any { g -> g.entries.any { it.track.id == "alb1" || it.track.id == "alb2" } })

        // Dismissed group signature filters cleanly
        val filtered = MetadataAndArtResolver.detectPotentialDuplicates(
            tracks = listOf(flacCopy, mp3Copy),
            factsByTrackId = facts,
            dismissedSignatures = setOf(metaGroup.signature),
        )
        assertTrue(filtered.isEmpty())
    }

    @Test
    fun audioTagWriterRoundTripsSyncedLyricsAcrossMp3FlacAndWav() {
        val sampleLrc = "[00:01.00]First line\n[00:05.50]Second line"
        val dummyJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)

        // 1. Minimal MPEG-synced MP3 stub (0xFF 0xFB)
        val rawMp3 = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00) + ByteArray(32)
        val patchedMp3 = AudioTagWriter.patchAudioBytesByHeader(
            original = rawMp3,
            title = "Patched Song",
            artist = "Test Artist",
            album = "Test Album",
            coverBytes = dummyJpeg,
            lyricsText = sampleLrc,
        )
        assertNotNull(patchedMp3)
        val parsedMp3Lyrics = LyricsResolver.extractEmbeddedLyricsFromStream(ByteArrayInputStream(patchedMp3!!))
        assertNotNull(parsedMp3Lyrics)
        assertTrue(parsedMp3Lyrics!!.isSynced)
        assertEquals("First line", parsedMp3Lyrics.lines[0].text)
        assertEquals("Second line", parsedMp3Lyrics.lines[1].text)

        // 2. Minimal FLAC container (fLaC + STREAMINFO last-block)
        val streamInfoPayload = ByteArray(34)
        val rawFlac = "fLaC".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0x80.toByte(), 0x00, 0x00, 34) +
            streamInfoPayload +
            byteArrayOf(0xFF.toByte(), 0xF8.toByte(), 0x01, 0x02)
        val patchedFlac = AudioTagWriter.patchAudioBytesByHeader(
            original = rawFlac,
            title = "Flac Song",
            artist = "Flac Artist",
            album = "Flac Album",
            coverBytes = dummyJpeg,
            lyricsText = sampleLrc,
        )
        assertNotNull(patchedFlac)
        val parsedFlacLyrics = LyricsResolver.extractEmbeddedLyricsFromStream(ByteArrayInputStream(patchedFlac!!))
        assertNotNull(parsedFlacLyrics)
        assertTrue(parsedFlacLyrics!!.isSynced)
        assertEquals("Second line", parsedFlacLyrics.lines[1].text)

        // 3. Minimal WAV container (RIFF....WAVE + fmt  chunk)
        val fmtChunk = "fmt ".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(16, 0, 0, 0) +
            ByteArray(16)
        val waveBody = "WAVE".toByteArray(Charsets.ISO_8859_1) + fmtChunk
        val rawWav = "RIFF".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(waveBody.size.toByte(), 0, 0, 0) +
            waveBody
        val patchedWav = AudioTagWriter.patchAudioBytesByHeader(
            original = rawWav,
            title = "Wav Song",
            artist = "Wav Artist",
            album = "Wav Album",
            coverBytes = dummyJpeg,
            lyricsText = sampleLrc,
        )
        assertNotNull(patchedWav)
        val parsedWavLyrics = LyricsResolver.extractEmbeddedLyricsFromStream(ByteArrayInputStream(patchedWav!!))
        assertNotNull(parsedWavLyrics)
        assertTrue(parsedWavLyrics!!.isSynced)
        assertEquals("First line", parsedWavLyrics.lines[0].text)
    }

    @Test
    fun metadataResolverSha256HexProducesRealSha256Digest() {
        val digest = MetadataAndArtResolver.sha256Hex("abc")
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            digest,
        )
    }
}
