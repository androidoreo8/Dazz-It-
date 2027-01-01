package app.dazzit.player.hardware

import android.media.AudioFormat as AndroidFormat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbRustFeedTest {
    private val hiRes = AudioFormat(96_000, 24, 2)

    private fun route(
        codec: LocalCodec = LocalCodec.FLAC,
        scheme: String? = "content",
        streamed: Boolean = false,
        remote: Boolean = false,
        processing: Boolean = false,
        source: AudioFormat = hiRes,
        clockHz: Int = 96_000,
        channels: Int = 2,
        bits: Int = 24,
    ) = canFeedUsbFromRust(codec, scheme, streamed, remote, processing, source, clockHz, channels, bits)

    @Test
    fun localLosslessPcmGoesThroughRust() {
        assertTrue(route())
        assertTrue(route(codec = LocalCodec.WAV, scheme = "file", bits = 32))
        assertTrue(route(codec = LocalCodec.ALAC, source = AudioFormat(96_000, 16, 2), bits = 16))
    }

    @Test
    fun everythingElseKeepsTheAndroidDecoder() {
        assertFalse(route(codec = LocalCodec.MP3))
        assertFalse(route(codec = LocalCodec.DSF))
        assertFalse(route(scheme = "https"))
        assertFalse(route(streamed = true))
        assertFalse(route(remote = true))
        assertFalse(route(processing = true))
        assertFalse(route(bits = 16))
        assertFalse(route(clockHz = 48_000))
        assertFalse(route(channels = 1))
        assertFalse(route(source = AudioFormat(96_000, 32, 2), bits = 32))
    }

    @Test
    fun floatCarriesEvery24BitValue() {
        for (value in intArrayOf(-8_388_608, -1, 0, 1, 123_457, 8_388_607)) {
            assertEquals(value shl 8, floatToMsbI32(value / 8_388_608f))
        }
        assertEquals(Int.MAX_VALUE, floatToMsbI32(1f))
        assertEquals(0, floatToMsbI32(Float.NaN))
        assertEquals(24, usbRawBits(AndroidFormat.ENCODING_PCM_FLOAT, 24))
        assertEquals(0, usbRawBits(AndroidFormat.ENCODING_PCM_FLOAT, 16))
    }
}
