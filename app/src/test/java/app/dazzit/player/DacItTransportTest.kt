package app.dazzit.player

import app.dazzit.player.stream.*
import app.dazzit.player.stream.dacit.*
import java.io.*
import java.net.DatagramPacket
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DacItTransportTest {
    @Test fun privatePeersOnly() {
        assertEquals("192.168.4.1", trustedPeer("192.168.4.1").hostAddress)
        for (host in listOf("example.com", "127.0.0.1", "8.8.8.8", "10.0.0.256", "10.0.0", "::1"))
            assertTrue(runCatching { trustedPeer(host) }.isFailure)
    }

    @Test fun fragmentedMetadataAndSeek() {
        var title = ""
        var command = 0
        val parser = ControlStreamParser({ command = it }, { kind, bytes ->
            assertEquals(EXT_META, kind)
            title = requireNotNull(ControlEnvelope.decodeMeta(bytes)).title
        })
        ControlEnvelope.encodeMeta("Test", "", "", "", 1200, 0, true, "").forEach { parser.feed(it.toInt()) }
        parser.feed(encodeSeekStepCmd(false, 500))
        assertEquals("Test", title)
        assertEquals(false to 60, decodeSeekStepCmd(command))
        assertThrows(IOException::class.java) { parser.feedBytes(byteArrayOf(-16, 1, 0, 4, 0, 1)) }
    }

    @Test fun udpReorderingDuplicatesAndExpiry() {
        val seq = mutableListOf<Int>()
        val window = UdpWindow { seq.add(it.seq) }
        fun send(index: Int) {
            val bytes = ByteBuffer.allocate(24).putInt(MAGIC_UDP).putInt(101).putInt(index)
                .putInt(96000).put(2).put(ENC_PCM_24.toByte()).array()
            window.offer(DatagramAudio.parse(DatagramPacket(bytes, bytes.size)), 1L)
        }
        listOf(1, 0, 1, 3).forEach(::send)
        assertEquals(listOf(0, 1), seq)
        window.flush(40_000_000L)
        assertEquals(listOf(0, 1, 3), seq)
        assertEquals(1L, window.lost)
    }

    @Test fun framedSilentPcmAndStop() {
        val bytes = ByteArrayOutputStream()
        val mux = FramedTransportMux(bytes)
        mux.audioOut.write(ByteBuffer.allocate(16).putInt(MAGIC_FRAMED).putInt(48000).putInt(2).putInt(ENC_PCM_16).array())
        mux.cmdOut.write(CMD_STATE_PAUSED)
        mux.cmdOut.write(CMD_STATE_PLAYING)
        mux.audioOut.write(ByteArray(960))
        mux.cmdOut.write(CMD_SHUTDOWN)
        val events = mutableListOf<String>()
        val listener = object : Bpa1ReceiverServer.Listener {
            override fun onTrackStart(track: Bpa1IncomingTrack, peerName: String, transport: Bpa1TransportMode) { events.add("start") }
            override fun onPacket(bytes: ByteArray, header: Bpa1Protocol.Bpa1Header) {
                assertEquals(header, Bpa1Protocol.Bpa1Header.decode(bytes))
                assertArrayEquals(ByteArray(960), bytes.copyOfRange(16, bytes.size))
                events.add("pcm")
            }
            override fun onPause() { events.add("pause") }
            override fun onResume() { events.add("resume") }
            override fun onTrackEnd() { events.add("end") }
            override fun onStop() { events.add("stop") }
            override fun onFlush() = Unit
            override fun onPeerDisconnected(reason: String?) = Unit
            override fun queryBufferReport() = Bpa1Protocol.ControlMessage.BufferReport(0, 480, 0, 64000L)
        }
        DacItReceiver(listener, {}, {}).use { it.framed(bytes.toByteArray().inputStream(), ByteArrayOutputStream(), "USB") }
        assertEquals(listOf("start", "pause", "resume", "pcm", "end", "stop"), events)
    }
}
