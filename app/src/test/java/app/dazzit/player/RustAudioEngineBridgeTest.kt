package app.dazzit.player

import android.net.Uri
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.EasyEqCompressorMode
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.ImpulseResponse
import app.dazzit.player.core.dsp.ImpulseWave
import app.dazzit.player.core.dsp.R2rTopology
import app.dazzit.player.core.dsp.TubeTopology
import app.dazzit.player.hardware.GaplessTrackCandidate
import app.dazzit.player.hardware.RustAudioEngineBridge
import app.dazzit.player.hardware.RustDspSnapshot
import app.dazzit.player.hardware.RustDspStage
import app.dazzit.player.hardware.RustGaplessQueue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import uniffi.dazzit_core.FilterKind as RustFilterKind

class RustAudioEngineBridgeTest {

    @Test
    fun isRustDecoderCodec_acceptsAllNonDsdCodecsAndRejectsDsd() {
        val supported = listOf(
            LocalCodec.FLAC,
            LocalCodec.WAV,
            LocalCodec.ALAC,
            LocalCodec.AAC,
            LocalCodec.MP3,
            LocalCodec.OGG,
            LocalCodec.OPUS,
        )
        for (codec in supported) {
            assertTrue("Expected $codec to use Rust decoder", RustAudioEngineBridge.isRustDecoderCodec(codec))
        }
        assertFalse(RustAudioEngineBridge.isRustDecoderCodec(LocalCodec.DSF))
        assertFalse(RustAudioEngineBridge.isRustDecoderCodec(LocalCodec.DFF))
    }

    @Test
    fun hintExtForCodec_mapsAllSupportedAndEmptyForDsd() {
        assertEquals("flac", RustAudioEngineBridge.hintExtForCodec(LocalCodec.FLAC))
        assertEquals("wav", RustAudioEngineBridge.hintExtForCodec(LocalCodec.WAV))
        assertEquals("m4a", RustAudioEngineBridge.hintExtForCodec(LocalCodec.ALAC))
        assertEquals("aac", RustAudioEngineBridge.hintExtForCodec(LocalCodec.AAC))
        assertEquals("mp3", RustAudioEngineBridge.hintExtForCodec(LocalCodec.MP3))
        assertEquals("ogg", RustAudioEngineBridge.hintExtForCodec(LocalCodec.OGG))
        assertEquals("opus", RustAudioEngineBridge.hintExtForCodec(LocalCodec.OPUS))
        assertEquals("", RustAudioEngineBridge.hintExtForCodec(LocalCodec.DSF))
        assertEquals("", RustAudioEngineBridge.hintExtForCodec(LocalCodec.DFF))
    }

    @Test
    fun toRustPeqPreset_returnsNullForNullAndFlat() {
        assertNull(RustAudioEngineBridge.toRustPeqPreset(null))
        assertNull(
            RustAudioEngineBridge.toRustPeqPreset(
                PeqPreset(
                    name = "Flat",
                    preampDb = 0f,
                    bands = listOf(
                        PeqBand(enabled = true, kind = FilterKind.PEAKING, freqHz = 1000f, gainDb = 0f, q = 1.4f),
                        PeqBand(enabled = false, kind = FilterKind.LOW_SHELF, freqHz = 80f, gainDb = 6f, q = 0.7f),
                    ),
                ),
            ),
        )
    }

    @Test
    fun toRustPeqPreset_convertsActiveBandsAndPreamp() {
        val preset = PeqPreset(
            name = "Warm",
            preampDb = -2.5f,
            bands = listOf(
                PeqBand(enabled = true, kind = FilterKind.LOW_SHELF, freqHz = 100f, gainDb = 3.0f, q = 0.7f),
                PeqBand(enabled = true, kind = FilterKind.PEAKING, freqHz = 3500f, gainDb = -1.5f, q = 2.0f),
            ),
        )
        val eq = RustAudioEngineBridge.toRustPeqPreset(preset)!!
        assertEquals(eq.left, eq.right)
        val rust = eq.left
        assertNotNull(rust)
        assertEquals("Warm", rust.name)
        assertEquals(-2.5f, rust.preampDb, 1e-4f)
        assertEquals(2, rust.bands.size)
        assertEquals(RustFilterKind.LOW_SHELF, rust.bands[0].kind)
        assertEquals(100f, rust.bands[0].freqHz, 1e-4f)
        assertEquals(3.0f, rust.bands[0].gainDb, 1e-4f)
        assertEquals(0.7f, rust.bands[0].q, 1e-4f)
        assertEquals(RustFilterKind.PEAKING, rust.bands[1].kind)
        assertEquals(-1.5f, rust.bands[1].gainDb, 1e-4f)
    }

    @Test
    fun toRustPeqPreset_handlesDualChannelAndTrimPreamp() {
        val preset = PeqPreset(
            name = "Dual",
            preampDb = 0f,
            bands = listOf(PeqBand(true, FilterKind.HIGH_PASS, 40f, 0f, 0.7f)),
            dualChannel = true,
            rightBands = listOf(PeqBand(true, FilterKind.HIGH_SHELF, 8000f, 2.0f, 0.7f)),
            leftTrimDb = 1.5f,
            rightTrimDb = -0.5f,
        )
        val rust = RustAudioEngineBridge.toRustPeqPreset(preset)
        assertNotNull(rust)
        assertEquals(1.5f, rust!!.leftTrimDb, 1e-4f)
        assertEquals(-0.5f, rust.rightTrimDb, 1e-4f)
        assertEquals(0f, rust.left.preampDb, 1e-4f)
        assertEquals(0f, rust.right.preampDb, 1e-4f)
        assertEquals(RustFilterKind.HIGH_PASS, rust.left.bands.single().kind)
        assertEquals(RustFilterKind.HIGH_SHELF, rust.right.bands.single().kind)
    }

    @Test
    fun peqConversion_doesNotRequireNativeLibrary() {
        val preset = PeqPreset(
            name = "Test",
            preampDb = -1f,
            bands = listOf(PeqBand(true, FilterKind.PEAKING, 1000f, 2f, 1.0f)),
        )
        val converted = RustAudioEngineBridge.toRustPeqPreset(preset)
        assertNotNull(converted)
        assertEquals("Test", converted!!.left.name)
    }

    @Test
    fun impulsePcm_isLittleEndianPlanarAndCached() {
        for (count in listOf(1, 2, 4)) {
            var reads = 0
            val channels = List(count) { floatArrayOf(it + 1f, -0.5f - it) }
            val response = ImpulseResponse("IR") {
                reads++
                ImpulseWave(48_000, channels)
            }
            assertEquals(0, reads)
            val bytes = response.toPlanarPcmLeBytes()
            assertEquals(48_000, response.sampleRateHz)
            assertEquals(count, response.channelCount)
            assertSame(bytes, response.toPlanarPcmLeBytes())
            assertEquals(1, reads)
            val expected = channels.flatMap { channel ->
                channel.flatMap { sample -> List(4) { (sample.toRawBits() ushr (8 * it)).toByte() } }
            }
            assertArrayEquals(expected.toByteArray(), bytes)
        }
    }

    @Test
    fun dspOrdinals_matchRust() {
        assertEquals(listOf("TRIODE_300B", "PENTODE_EL34", "PUSH_PULL_KT88", "PREAMP_12AX7"),
            TubeTopology.entries.map { it.name })
        assertEquals(listOf("NOS_CLASSIC", "NOS_DISCRETE", "OS_PRECISION"), R2rTopology.entries.map { it.name })
        assertEquals(listOf("OFF", "LIGHT", "NIGHT"), EasyEqCompressorMode.entries.map { it.name })
    }

    @Test
    fun syncRustDspDiff_pushesOnlyChangedStagesIncludingImpulseReplacementAndClear() {
        fun changes(next: RustDspSnapshot, previous: RustDspSnapshot?) = buildList {
            RustAudioEngineBridge.syncRustDspDiff(next, previous) { add(it) }
        }
        fun impulse() = ImpulseResponse("IR") { error("Comparing snapshots must not load PCM") }
        val initial = RustDspSnapshot(impulse = impulse())
        assertEquals(RustDspStage.entries, changes(initial, null))
        val room = app.dazzit.player.core.dsp.Dazzmosphere(enabled = true)
        assertEquals(listOf(RustDspStage.DAZZMOSPHERE), changes(initial.copy(dazzmosphere = room), initial))
        assertEquals(emptyList<RustDspStage>(), changes(initial.copy(), initial))
        val adjusted = initial.copy(
            tubeAmp = initial.tubeAmp.copy(drive = 0.6f),
            r2rDac = initial.r2rDac.copy(enabled = true),
            softLimiter = true,
        )
        assertEquals(listOf(RustDspStage.TUBE, RustDspStage.R2R, RustDspStage.DYNAMICS), changes(adjusted, initial))
        assertEquals(listOf(RustDspStage.DYNAMICS), changes(initial.copy(channelBalance = -0.1f), initial))
        assertEquals(listOf(RustDspStage.DYNAMICS), changes(initial.copy(compressorMode = EasyEqCompressorMode.LIGHT), initial))
        assertEquals(listOf(RustDspStage.REPLAY_GAIN), changes(initial.copy(replayGainDb = -3f), initial))
        assertEquals(listOf(RustDspStage.LOUDNESS), changes(initial.copy(loudnessReferenceDb = 74f), initial))
        assertEquals(listOf(RustDspStage.LIMITER), changes(initial.copy(limiterLookaheadMs = 1f), initial))
        assertEquals(listOf(RustDspStage.LIMITER), changes(initial.copy(limiterReleaseMs = 110f), initial))
        assertEquals(listOf(RustDspStage.IMPULSE), changes(initial.copy(impulse = impulse()), initial))
        assertEquals(listOf(RustDspStage.IMPULSE), changes(initial.copy(impulse = null), initial))
        assertEquals(listOf(RustDspStage.IMPULSE), changes(initial, initial.copy(impulse = null)))
        val filters = initial.copy(
            peqPreset = PeqPreset("Test", -1f, emptyList()),
            crossfeedLevel = 1, loudnessStrength = 0.7f, limiterCeilingDb = -2f,
        )
        assertEquals(
            listOf(RustDspStage.PEQ, RustDspStage.CROSSFEED, RustDspStage.LOUDNESS, RustDspStage.LIMITER),
            changes(filters, initial),
        )
    }

    @Test
    fun cueRange_acceptsBoundedAndOpenEndedTracksButRejectsEmptyOrReversedRanges() {
        assertTrue(RustAudioEngineBridge.validRange(0L, 1_500L))
        assertTrue(RustAudioEngineBridge.validRange(1_500L, 3_000L))
        assertTrue(RustAudioEngineBridge.validRange(1_500L, 0L))
        assertTrue(RustAudioEngineBridge.validRange(-1L, -1L))
        assertFalse(RustAudioEngineBridge.validRange(1_500L, 1_500L))
        assertFalse(RustAudioEngineBridge.validRange(1_500L, 1_000L))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RustGaplessQueueTest {
    private val format = AudioFormat(44_100, 16, 2)
    private fun track(id: String) = GaplessTrackCandidate(id, Uri.parse("content://music/$id"), format)

    @Test
    fun rollover_commitsOncePerAudibleBoundaryAndPeeksFromNewTrack() {
        val second = track("b").copy(replayGainDb = -2f)
        val third = track("c").copy(cueStartMs = 1_000L, cueEndMs = 4_000L)
        val attempts = mutableListOf<String>()
        val queue = RustGaplessQueue("a", format, { id, activeFormat ->
            assertEquals(format, activeFormat)
            when (id) {
                "a" -> second
                "b" -> third
                "c" -> track("d").copy(cueStartMs = 4_000L, cueEndMs = 6_000L)
                else -> null
            }
        }) { attempts.add(it.trackId) }
        queue.preload(0L, 60_000L)
        assertTrue(attempts.isEmpty())
        repeat(3) { queue.preload(59_000L, 60_000L) }
        assertEquals(listOf("b"), attempts)
        assertNull(queue.transition(0uL))
        assertSame(second, queue.transition(1uL))
        queue.preload(0L, 1_000L)
        assertEquals(listOf("b", "c"), attempts)
        assertNull(queue.transition(1uL))
        assertSame(third, queue.transition(2uL))
        queue.preload(2_500L, 3_000L)
        assertNull(queue.transition(2uL))
        assertEquals("d", queue.transition(3uL)?.trackId)
    }

    @Test
    fun seekAcrossAudibleBoundaryCommitsSuccessorBeforeClearingPreload() {
        val second = track("b").copy(cueStartMs = 1_000L, cueEndMs = 4_000L)
        val third = track("c")
        val queue = RustGaplessQueue("a", format, { id, _ -> if (id == "a") second else third }) { true }
        queue.preload(9_500L, 10_000L)
        assertNull(queue.transition(0uL))
        assertSame(second, queue.onSeek(1uL))
        queue.preload(2_500L, 3_000L)
        assertNull(queue.transition(1uL))
        assertSame(third, queue.transition(2uL))
    }

    @Test
    fun seekingDropsStalePreloadAndAllowsReplacement() {
        var next = track("b")
        val queue = RustGaplessQueue("a", format, { _, _ -> next }) { true }
        queue.preload(9_000L, 10_000L)
        assertFalse(queue.isStale())
        next = track("c")
        assertTrue(queue.isStale())
        assertNull(queue.onSeek(0uL))
        assertFalse(queue.hasQueuedTrack)
        queue.preload(9_000L, 10_000L)
        assertSame(next, queue.transition(1uL))
    }

    @Test
    fun preload_rejectsRemoteMismatchedAndInvalidCandidatesAndDoesNotRetryFailedOpens() {
        var next = track("b")
        val attempts = mutableListOf<String>()
        val queue = RustGaplessQueue("a", format, { _, _ -> next }) {
            attempts.add(it.trackId)
            when (it.trackId) {
                "b" -> false
                "c" -> throw java.io.IOException("Permission revoked")
                else -> true
            }
        }
        for (candidate in listOf(
            next.copy(streamed = true), next.copy(progressive = true),
            next.copy(uri = Uri.parse("https://example.com/song")),
            next.copy(format = format.copy(bitDepth = 24)),
            next.copy(format = format.copy(sampleRate = 48_000)),
            next.copy(format = format.copy(channels = 1)),
            next.copy(cueStartMs = 2_000L, cueEndMs = 1_000L),
        )) {
            next = candidate
            queue.preload(0L, 1_000L)
        }
        assertTrue(attempts.isEmpty())
        for (id in listOf("b", "c", "d")) {
            next = track(id)
            repeat(4) { queue.preload(0L, 1_000L) }
        }
        assertEquals(listOf("b", "c", "d"), attempts)
        assertSame(next, queue.transition(1uL))
    }
}
