package app.dazzit.player.hardware

import android.media.AudioFormat as AndroidFormat
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.UsbAudioAltSetting
import app.dazzit.player.core.UsbSyncType
import app.dazzit.player.core.usb.UsbDirectStreamSink
import app.dazzit.player.core.usb.UsbStreamHealth
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class UsbMixRouteTest {
    private class FakeDac(override val clockLockedRateHz: Int, bits: Int = 32) : UsbDirectStreamSink {
        override val activeAltSetting = UsbAudioAltSetting(
            interfaceNumber = 1, altSetting = 1, channels = 2, subslotBytes = 4, bitResolution = bits,
            isPcm = true, isRawDsd = false, endpointAddress = 1, maxPacketSize = 512, interval = 1,
            sync = UsbSyncType.ASYNC, feedbackEndpoint = null, feedbackMaxPacket = 0,
        )
        val written = mutableListOf<ByteArray>()
        var closed = false
        override val isNativeTransportActive get() = !closed
        override fun writeDecodedPcm(buffer: ByteBuffer, byteCount: Int, pcmEncoding: Int): Boolean {
            assertEquals(AndroidFormat.ENCODING_PCM_16BIT, pcmEncoding)
            written += ByteArray(byteCount).also { buffer.duplicate().get(it) }
            return true
        }
        override fun health() = UsbStreamHealth(0, 0, 0, 0L)
        override fun markEndOfStream() = Unit
        override fun closeQuietly() { closed = true }
    }

    private val cd = AudioFormat(44_100, 16, 2)

    @Test
    fun clockReportDistinguishesRefusalFromSuccess() {
        val alt = FakeDac(192000, 24).activeAltSetting.copy(
            interfaceNumber = 2, altSetting = 2, subslotBytes = 3,
            sync = UsbSyncType.SYNCHRONOUS, maxPacketSize = 294,
        )
        assertEquals(
            "USB PCM requested=192000 readback=384000 clock=7 interface=2 alt=2 slot=3 " +
                "sync=SYNCHRONOUS maxPacket=294 ready=false",
            usbClockReport(192000, 384000, 7, alt, false),
        )
    }

    @Test
    fun completionsMustReachTheCurrentTrackAndPassProcessedAudio() {
        val frames = UsbFrameDelivery()
        frames.accepted("a", 4, false)
        assertTrue(frames.delivered(2))
        frames.accepted("b", 2, false)
        assertFalse(frames.delivered(2))
        assertFalse(frames.delivered(4))
        assertTrue(frames.delivered(5))
        frames.accepted("b", 2, true)
        frames.accepted(null, 2, true) // converter tail
        frames.accepted("b", 4, false)
        assertTrue(frames.processing(10))
        assertFalse(frames.delivered(10))
        assertFalse(frames.processing(11))
        assertTrue(frames.delivered(11))
        frames.discontinuity()
        frames.accepted("b", 2, false)
        assertFalse(frames.delivered(14))
        assertTrue(frames.delivered(15))
        assertFalse(frames.delivered(17))
    }

    @Test
    fun onlyAnOverlapMayHoldAnotherClock() {
        assertTrue(keepUsbClock(44_100, 44_100, mixed = false, strict = true))
        assertTrue(keepUsbClock(44_100, 96_000, mixed = true, strict = false))
        assertFalse(keepUsbClock(44_100, 96_000, mixed = false, strict = false))
        assertFalse(keepUsbClock(44_100, 96_000, mixed = true, strict = true))
        assertFalse(keepUsbClock(44_100, 0, mixed = true, strict = false))
    }

    @Test
    fun cleanAudioReachesTheDacUnchanged() {
        val dac = FakeDac(44_100)
        val route = UsbMixRoute(dac, null) { _, _ -> }
        val pcm = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        assertTrue(route.writeRaw("a", cd, ByteBuffer.wrap(pcm), pcm.size, AndroidFormat.ENCODING_PCM_16BIT))
        assertArrayEquals(pcm, dac.written.single())
        assertFalse(route.writeRaw("a", cd, ByteBuffer.wrap(pcm), pcm.size, AndroidFormat.ENCODING_PCM_FLOAT))
    }

    @Test
    fun aMixKeepsTheSameConnectionAndSeekingRestoresTheNativeRate() {
        val first = FakeDac(44_100)
        val second = FakeDac(96_000)
        val opened = mutableListOf<AudioFormat>()
        val route = UsbMixRoute(first, { opened += it; second }) { _, _ -> }

        assertFalse(route.handoff(96_000, 2, mixed = false, strict = false))
        assertFalse(route.handoff(96_000, 1, mixed = true, strict = false))
        assertFalse(route.supports(96_000, 2))
        assertTrue(route.handoff(96_000, 2, mixed = true, strict = false))
        assertSame(first, route.sink)
        assertFalse(first.closed)
        assertEquals(96_000, route.heldRate)
        assertTrue(route.supports(96_000, 2))

        val hiRes = AudioFormat(96_000, 24, 2)
        assertTrue(route.seek(hiRes))
        assertTrue(first.closed)
        assertSame(second, route.sink)
        assertEquals(listOf(hiRes), opened)
        assertEquals(0, route.heldRate)

        // Once on its own clock, seeking leaves the connection alone.
        assertTrue(route.seek(hiRes))
        assertFalse(second.closed)
    }

    @Test
    fun widerSongReopensAtTheBoundaryEvenWithTheSameClock() {
        val first = FakeDac(44_100, 16)
        val second = FakeDac(44_100, 24)
        val opened = mutableListOf<AudioFormat>()
        val route = UsbMixRoute(first, { opened += it; second }) { _, _ -> }
        assertTrue(route.handoff(44_100, 2, mixed = true, strict = false))
        val wide = cd.copy(bitDepth = 24)
        route.ensureDepth(wide, 44_100, 2)
        assertTrue(first.closed)
        assertSame(second, route.sink)
        assertEquals(24, route.sink?.activeAltSetting?.bitResolution)
        route.ensureDepth(cd, 44_100, 2)
        assertEquals(listOf(wide), opened)
        assertFalse(second.closed)
    }

    @Test(expected = IllegalStateException::class)
    fun narrowReplacementCannotSilentlyTruncateTheNextSong() {
        val route = UsbMixRoute(FakeDac(44_100, 16), { FakeDac(44_100, 16) }) { _, _ -> }
        route.ensureDepth(cd.copy(bitDepth = 24), 44_100, 2)
    }

    @Test
    fun seekReportsADacThatDidNotReopen() {
        val route = UsbMixRoute(FakeDac(44_100), { null }) { _, _ -> }
        assertTrue(route.handoff(48_000, 2, mixed = true, strict = false))
        assertFalse(route.seek(AudioFormat(48_000, 16, 2)))
        assertFalse(route.active)
    }
}
