package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DecodedWindows
import app.dazzit.player.core.DetailedAudioAnalyzer
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.SpectrogramChannelMode
import app.dazzit.player.data.DixxitBandMutes
import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitMixStore
import app.dazzit.player.data.DixxitPreset
import app.dazzit.player.data.DixxitTempoMode
import app.dazzit.player.hardware.DuplicateDownloadGuard
import app.dazzit.player.hardware.LibraryScanner
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.magmaSpectrogramColor
import app.dazzit.player.ui.screens.OsuBeatmapEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.dazzit_core.SampledChannel
import uniffi.dazzit_core.SampledReport
import uniffi.dazzit_core.TrackSpectrum

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DixxitAndInstantScanTest {

    private fun track(
        id: String,
        title: String,
        artist: String,
        videoId: String? = null,
        durationMs: Long = 180_000L,
    ) = LibraryTrack(
        id = id,
        title = title,
        artist = artist,
        album = "Test Album",
        codec = LocalCodec.FLAC,
        format = AudioFormat(44_100, 16, 2),
        durationMs = durationMs,
        bitrateKbps = 900,
        videoId = videoId,
    )

    @Test
    fun safTreeMappingAndFolderDeduplicationWorkCleanly() {
        val primary = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AMusic%2FJapan")
        val extRoot = android.os.Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
        assertEquals("$extRoot/Music/Japan", LibraryScanner.resolveSafTreeToPath(primary))

        val sd = Uri.parse("content://com.android.externalstorage.documents/tree/ABCD-1234%3AAudio")
        assertEquals("/storage/ABCD-1234/Audio", LibraryScanner.resolveSafTreeToPath(sd))

        val deduped = LibraryScanner.deduplicateFolderPaths(
            listOf(
                "/storage/emulated/0/Music",
                "/storage/emulated/0/Music/OST",
                "/storage/emulated/0/Music/OST/Game",
                "/storage/ABCD-1234/Lossless",
            ),
        )
        assertEquals(
            listOf("/storage/emulated/0/Music", "/storage/ABCD-1234/Lossless"),
            deduped,
        )
    }

    @Test
    fun duplicateDownloadGuardBlocksByVideoIdAndNormalizedMetadata() {
        val downloaded = listOf(
            track(id = "dl1", title = "Night Drive (Official Audio)", artist = "Aimer", videoId = "vid_123"),
        )
        val library = listOf(
            track(id = "lib1", title = "Moonlight", artist = "Yorushika"),
        )

        val sameVideo = DuplicateDownloadGuard.findDuplicate(
            candidate = track(id = "c1", title = "Something Else", artist = "Other", videoId = "vid_123"),
            downloadedTracks = downloaded,
            libraryTracks = library,
        )
        assertNotNull(sameVideo)

        val sameMeta = DuplicateDownloadGuard.findDuplicate(
            candidate = track(id = "c2", title = "Moonlight (Remastered)", artist = "Yorushika", videoId = "vid_999"),
            downloadedTracks = downloaded,
            libraryTracks = library,
        )
        assertNotNull(sameMeta)

        val unique = DuplicateDownloadGuard.findDuplicate(
            candidate = track(id = "c3", title = "Brand New Song", artist = "Fresh Artist", videoId = "vid_new"),
            downloadedTracks = downloaded,
            libraryTracks = library,
        )
        assertNull(unique)
    }

    @Test
    fun dixxitMixStorePersistsPairsEvaluatesEntryOffsetTempoAndBandMutes() {
        val store = DixxitMixStore.inMemory()
        val cfg = DixxitMixConfig.defaultForPair(
            song1Id = "s1",
            song2Id = "s2",
            song1DurationMs = 180_000L,
            song2DurationMs = 200_000L,
            song1Bpm = 100f,
            song2Bpm = 140f,
        ).copy(
            mixStartMs = 160_000L,
            mixEndMs = 180_000L,
            song2EntryOffsetMs = 5_000L,
            tempoMode = DixxitTempoMode.BLEND_BOTH,
            song1Mutes = DixxitBandMutes(lows = true),
        ).withPreset(DixxitPreset.CLUB_BASS_SWAP, allowGradual = true)

        val saved = store.saveMix(cfg)
        val reloaded = store.getMix("s1", "s2")
        assertNotNull(reloaded)
        assertEquals(saved.mixStartMs, reloaded!!.mixStartMs)
        assertEquals(saved.song2EntryOffsetMs, reloaded.song2EntryOffsetMs)
        assertNull(store.getMix("s2", "s1"))

        // Before Song 2 entry offset, Song 2 stays inactive
        val beforeEntry = reloaded.evaluateAtSong1Ms(162_000L)
        assertTrue(beforeEntry.inMix)
        assertTrue(!beforeEntry.song2Active)
        assertEquals(0f, beforeEntry.song2Gain, 0.001f)
        assertTrue(!beforeEntry.song2Mutes.lows)

        // Explicit mutes survive the preset. The bass trade itself never sets a mute.
        val afterMid = reloaded.evaluateAtSong1Ms(172_000L)
        assertTrue(afterMid.song2Active)
        assertTrue(afterMid.song1Mutes.lows)
        assertTrue(!afterMid.song2Mutes.lows)
        assertTrue(afterMid.song1TempoRatio > 1.0f)
        assertTrue(afterMid.song2TempoRatio < 1.0f)

        val (lock1A, lock1B) = DixxitMixConfig.computeTempoRatios(100f, 125f, DixxitTempoMode.LOCK_SONG_1, 0.5f)
        assertEquals(1.0f, lock1A, 0.001f)
        assertEquals(0.8f, lock1B, 0.001f)

        val (origA, origB) = DixxitMixConfig.computeTempoRatios(100f, 125f, DixxitTempoMode.ORIGINAL, 0.5f)
        assertEquals(1.0f, origA, 0.001f)
        assertEquals(1.0f, origB, 0.001f)
    }

    @Test
    fun missingAudioCannotCreateOrCacheAReport() = kotlinx.coroutines.runBlocking {
        val missing = track("no-audio", "Fixture", "Test")
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        assertNull(DetailedAudioAnalyzer.analyzeTrack(context, missing))
        assertNull(DetailedAudioAnalyzer.getCached(missing.id))
    }

    @Test
    fun sampledReportMapsChannelMatricesLabelsAndMagmaColors() {
        // JVM builds don't load the native library. Exercise the actual UI
        // mapping here. The signal assertions live with the Rust scanner.
        fun matrix(db: Float) = java.nio.ByteBuffer.allocate(768 * 384 * 4)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN).putFloat(db).array()
        val report = SampledReport(
            spectrum = TrackSpectrum(matrix(-12f), null),
            leftMatrix = matrix(-9f), rightMatrix = matrix(-15f),
            left = SampledChannel(-6f, -9f, 3f, 1), right = SampledChannel(-12f, -15f, 3f, 1),
            gaps = emptyList(), leadingSec = 0f, trailingSec = 0f, stereoCorrelation = 0f,
            balanceDb = -6f, sideMidDb = 0f, subsonicDb = -60f, bassDb = -50f, midDb = -20f,
            trebleDb = -30f, peakDb = -6f, peakAtMs = 0L, truePeakDbtp = -6f, truePeakAtMs = 0L,
            dcOffsetPct = 0f, rmsDb = -11f, dynamicRange = 1, integratedLufs = -9f,
            loudnessRangeLu = 1f, plrDb = 3f, maxMomentaryLufs = -9f, maxMomentaryAtMs = 0L,
            suggestedTrackGainDb = -9f, headroomDb = 5f, afterSuggestedGainDbtp = -15f,
            afterTagGainDbtp = null, clippingEvents = 0,
        )
        val analysis = DetailedAudioAnalyzer.buildReport(
            track("t_test", "Test", "Artist"), "/music/test.flac", 3_600_000L,
            DecodedWindows(44_100, 2, android.media.AudioFormat.ENCODING_PCM_16BIT, 18_000L),
            report,
        )
        assertEquals(-12f, analysis.getDb(SpectrogramChannelMode.ALL, 0, 0), 0f)
        assertEquals(-9f, analysis.getDb(SpectrogramChannelMode.LEFT, 0, 0), 0f)
        assertEquals(-15f, analysis.getDb(SpectrogramChannelMode.RIGHT, 0, 0), 0f)
        assertEquals("Unknown", analysis.copy(spectralCutoffHz = null).spectralCutoffLabel)
        assertEquals("~22.0 kHz", analysis.copy(spectralCutoffHz = 22_000f).spectralCutoffLabel)
        assertEquals(22_050f, analysis.nyquistHz, 1f)
        assertEquals(768 * 384, analysis.matrixFor(SpectrogramChannelMode.ALL).size)
        assertEquals(768 * 384, analysis.matrixFor(SpectrogramChannelMode.LEFT).size)
        assertEquals(768 * 384, analysis.matrixFor(SpectrogramChannelMode.RIGHT).size)
        assertTrue(analysis.leftChannel.rmsDb > analysis.rightChannel.rmsDb)
        assertEquals(0, analysis.clippingEvents)

        val dark = magmaSpectrogramColor(0f)
        val bright = magmaSpectrogramColor(1f)
        assertTrue(bright.red > dark.red)
        assertTrue(bright.green > dark.green)
    }

    @Test
    fun osuBeatmapEnginePromotesHalfTimeOctaveOnlyForEnergeticTracks() {
        val promoted = OsuBeatmapEngine.resolveEffectiveBpm(rawBpm = 64f, energyLevel = 0.72f)
        assertEquals(128f, promoted, 0.01f)

        val keptSlow = OsuBeatmapEngine.resolveEffectiveBpm(rawBpm = 64f, energyLevel = 0.25f)
        assertEquals(64f, keptSlow, 0.01f)

        val densityPromoted = OsuBeatmapEngine.resolveEffectiveBpm(
            rawBpm = 70f,
            energyLevel = 0.35f,
            onsetDensityHz = 2.1f,
        )
        assertEquals(140f, densityPromoted, 0.01f)
    }
}
