package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.stream.*
import app.dazzit.player.stream.Bpa1Protocol.ControlMessage
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import kotlin.concurrent.thread

class Bpa1SenderTests {
    private val format = AudioFormat(48000, 24, 2)
    private val start = ControlMessage.TrackStart(format, 1L, UInt.MAX_VALUE, "Test", "", "")
    private val expected = listOf(UInt.MAX_VALUE, 0u, 1u)
    private val listener = object : Bpa1ReceiverServer.Listener {
        val sequences = java.util.concurrent.CopyOnWriteArrayList<UInt>()
        val ring = Bpa1RingSession(format)
        @Volatile var finished = false
        var stops = 0
        var starts = 0
        override fun onTrackStart(track: Bpa1IncomingTrack, peerName: String, transport: Bpa1TransportMode) {
            starts++
            sequences.clear()
            ring.reset(track.startingSequence)
        }
        override fun onAudioFrame(rawFrameBytes: ByteArray, decoded: Bpa1Protocol.DecodedAudioFrame) {
            check(ring.pushFrameBytes(rawFrameBytes) == 2)
            sequences.add(decoded.header.sequence)
        }
        override fun onTrackEnd() {
            check(sequences == expected)
            check(!ring.isPrimed())
            ring.finishInput()
            check(ring.drainSamples(100).size == 6)
            finished = true
        }
        override fun onPause() = Unit
        override fun onResume() = Unit
        override fun onFlush() = Unit
        override fun onStop() { stops++ }
        override fun onPeerDisconnected(reason: String?) = Unit
        override fun queryBufferReport() = ring.bufferReport()
    }

    private fun server() = Bpa1ReceiverServer(null, listener, "Test", InetAddress.getByName("127.0.0.1"))
    private var index = 0
    private fun packet(credit: UInt): ByteArray? {
        if (index == expected.size) return null
        check(credit >= 6u)
        return Bpa1Protocol.Bpa1Header(48000, 24, 2, 6, expected[index++]).encode() + ByteArray(6)
    }

    @Test fun lanAuthAndEndBarrier() {
        val server = server()
        server.setPairingTokenForTesting("123456")
        assertTrue(server.start())
        try {
            val peer = Bpa1Protocol.PairingEndpoint("127.0.0.1", server.snapshot.value.controlPort, "123456", "Test")
            assertThrows(IOException::class.java) {
                Bpa1Sender().sendLan(peer.copy(token = "wrong"), start, ::packet)
            }
            assertEquals(0, index)
            assertEquals(18L, Bpa1Sender().sendLan(peer, start, ::packet))
            assertTrue(listener.finished)
        } finally {
            server.stop()
        }
    }

    @Test fun queueSkipsAndAdvancesOnSameConnection() {
        val server = server()
        server.setPairingTokenForTesting("123456")
        assertTrue(server.start())
        try {
            val peer = Bpa1Protocol.PairingEndpoint("127.0.0.1", server.snapshot.value.controlPort, "123456", "Test")
            val sender = Bpa1Sender()
            sender.next()
            var remaining = 2
            sender.advance = {
                index = 0
                if (remaining-- > 0) Bpa1Sender.Item(start, ::packet) else null
            }
            assertEquals(36L, sender.sendLan(peer, start, ::packet))
            assertEquals(3, listener.starts)
            assertEquals(3, listener.stops) // skipped track and two drained tracks
        } finally {
            server.stop()
        }
    }

    @Test(timeout = 8000) fun lanCanPipelineBeforeFirstPacketReportAndDrainsBeforeEnd() {
        val loopback = InetAddress.getByName("127.0.0.1")
        java.net.ServerSocket(0, 1, loopback).use { control ->
            java.net.ServerSocket(0, 1, loopback).use { data ->
                val receiver = java.util.concurrent.FutureTask {
                    control.accept().use { sock ->
                        val input = sock.getInputStream()
                        fun send(msg: ControlMessage) = sock.getOutputStream().write(ControlMessage.encode(msg))
                        val hello = ControlMessage.readFramed(input) as ControlMessage.Hello
                        assertTrue(hello.capabilities and Bpa1Protocol.CAPABILITY_WINDOW != 0)
                        send(ControlMessage.HelloAck(accepted = true, deviceName = "slow", audioPort = data.localPort,
                            capabilities = hello.capabilities))
                        assertEquals(start, ControlMessage.readFramed(input))
                        val credit = ControlMessage.BufferReport(0, 480, 0, 18L)
                        send(credit)
                        data.accept().use { stream ->
                            stream.soTimeout = 3000
                            val reader = java.io.DataInputStream(stream.getInputStream())
                            // All three must arrive without waiting for a network round trip per frame.
                            expected.forEach { seq ->
                                val frame = ByteArray(22)
                                reader.readFully(frame)
                                assertEquals(seq, Bpa1Protocol.Bpa1Header.decode(frame).sequence)
                            }
                            repeat(3) { send(credit) }
                            assertEquals(ControlMessage.TrackEnd, ControlMessage.readFramed(input))
                            send(ControlMessage.TrackEnd)
                        }
                    }
                }
                thread(isDaemon = true) { receiver.run() }
                val peer = Bpa1Protocol.PairingEndpoint("127.0.0.1", control.localPort, "token", "Test")
                assertEquals(18L, Bpa1Sender().sendLan(peer, start, ::packet))
                receiver.get()
            }
        }
    }

    @Test fun dacItV6PcmHeader() {
        val sender = Bpa1Sender()
        assertArrayEquals(byteArrayOf(68, 65, 67, 49, 0, 0, -69, -128, 0, 0, 0, 2, 0, 0, 0, 2),
            sender.dacHeader(format))
        assertThrows(IllegalArgumentException::class.java) { sender.dacHeader(format.copy(bitDepth = 32)) }
    }

    @Test(timeout = 10000) fun usbMultiplexAndEndBarrier() {
        val server = server()
        server.setPairingTokenForTesting("123456")
        val fromHost = PipedInputStream(8192)
        val toDevice = PipedOutputStream(fromHost)
        val fromDevice = PipedInputStream(8192)
        val toHost = PipedOutputStream(fromDevice)
        val receiver = thread(isDaemon = true) {
            toHost.use { server.processMultiplexedStream(fromHost, it, "USB") }
        }
        assertEquals(18L, Bpa1Sender().sendUsb(fromDevice, toDevice, "123456", start, ::packet))
        receiver.join(2000)
        assertFalse(receiver.isAlive)
        assertTrue(listener.finished)
    }
}
