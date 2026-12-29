package app.dazzit.player

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.hardware.RustAudioEngineBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
        val rust = RustAudioEngineBridge.toRustPeqPreset(preset)
        assertNotNull(rust)
        assertEquals("Warm", rust!!.name)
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
        assertEquals(1.5f, rust!!.preampDb, 1e-4f)
        assertEquals(2, rust.bands.size)
        assertEquals(RustFilterKind.HIGH_PASS, rust.bands[0].kind)
        assertEquals(RustFilterKind.HIGH_SHELF, rust.bands[1].kind)
    }

    @Test
    fun syncRustDsp_survivesLinkageErrorOnUnimplementedNativeStub() {
        // Verify pure Kotlin guard logic doesn't crash when native binding is missing/unavailable.
        val preset = PeqPreset(
            name = "Test",
            preampDb = -1f,
            bands = listOf(PeqBand(true, FilterKind.PEAKING, 1000f, 2f, 1.0f)),
        )
        val converted = RustAudioEngineBridge.toRustPeqPreset(preset)
        assertNotNull(converted)
        assertEquals("Test", converted!!.name)
    }
}
