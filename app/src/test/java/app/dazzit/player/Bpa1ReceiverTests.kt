package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.ConservativeFallbackFidelityAuthority
import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.TrackSource
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.usb.PcmPacker
import app.dazzit.player.stream.Bpa1ConnectionState
import app.dazzit.player.stream.Bpa1IncomingTrack
import app.dazzit.player.stream.Bpa1Protocol
import app.dazzit.player.stream.Bpa1ReceiverServer
import app.dazzit.player.stream.Bpa1RingSession
import app.dazzit.player.stream.Bpa1TransportMode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class Bpa1ReceiverTests {

    @Test
    fun bpa1HeaderLayoutMatchesSpecAndRoundTrips() {
        val hdr = Bpa1Protocol.Bpa1Header(
            sampleRate = 192_000,
            bitDepth = 24,
            channels = 2,
            payloadBytes = 600,
            sequence = 0x11223344u,
        )
        val raw = hdr.encode()
        assertEquals(16, raw.size)
        // Magic bytes: "BPA1"
        assertEquals(0x42.toByte(), raw[0])
        assertEquals(0x50.toByte(), raw[1])
        assertEquals(0x41.toByte(), raw[2])
        assertEquals(0x31.toByte(), raw[3])
        // Little-endian sample rate 192_000 = 0x0002EE00
        assertEquals(0x00.toByte(), raw[4])
        assertEquals(0xEE.toByte(), raw[5])
        assertEquals(0x02.toByte(), raw[6])
        assertEquals(0x00.toByte(), raw[7])
        // Bit depth & channels
        assertEquals(24.toByte(), raw[8])
        assertEquals(2.toByte(), raw[9])

        val decoded = Bpa1Protocol.Bpa1Header.decode(raw)
        assertEquals(hdr, decoded)
    }

    @Test
    fun bpa1HeaderRejectsInvalidMagicDepthChannelsAndUnalignedPayload() {
        val badMagic = ByteArray(16).apply {
            this[0] = 'X'.code.toByte()
            this[8] = 16
            this[9] = 2
        }
        assertThrows(IllegalArgumentException::class.java) {
            Bpa1Protocol.Bpa1Header.decode(badMagic)
        }

        // 24-bit stereo = 6 bytes per frame; 7 payload bytes is unaligned
        assertThrows(IllegalArgumentException::class.java) {
            Bpa1Protocol.Bpa1Header(48_000, 24, 2, 7, 1u).encode()
        }

        // 12-bit is not allowed
        assertThrows(IllegalArgumentException::class.java) {
            Bpa1Protocol.Bpa1Header(48_000, 12, 2, 8, 1u).encode()
        }

        // 0 channels is not allowed
        assertThrows(IllegalArgumentException::class.java) {
            Bpa1Protocol.Bpa1Header(48_000, 16, 0, 4, 1u).encode()
        }
    }

    @Test
    fun bpa1AudioFrameUnpacks24BitAnd16BitSamplesBitExactly() {
        val samples24 = intArrayOf(
            PcmPacker.justify(123_456, 24),
            PcmPacker.justify(-654_321, 24),
            PcmPacker.justify(8_388_607, 24),
            PcmPacker.justify(-8_388_608, 24),
        )
        val payload24 = PcmPacker.pack(samples24, 3)!!
        val hdr24 = Bpa1Protocol.Bpa1Header(96_000, 24, 2, payload24.size, 7u)
        val frame24 = hdr24.encode() + payload24

        val decoded24 = Bpa1Protocol.decodeAudioFrame(frame24)
        assertEquals(hdr24, decoded24.header)
        assertArrayEquals(samples24, decoded24.samplesMsbI32)

        val samples16 = intArrayOf(
            PcmPacker.justify(12_345, 16),
            PcmPacker.justify(-23_456, 16),
        )
        val payload16 = PcmPacker.pack(samples16, 2)!!
        val hdr16 = Bpa1Protocol.Bpa1Header(44_100, 16, 2, payload16.size, 8u)
        val frame16 = hdr16.encode() + payload16

        val decoded16 = Bpa1Protocol.decodeAudioFrame(frame16)
        assertEquals(hdr16, decoded16.header)
        assertArrayEquals(samples16, decoded16.samplesMsbI32)
    }

    @Test
    fun bpa1ControlMessagesAndPairingUriRoundTrip() {
        val all = listOf(
            Bpa1Protocol.ControlMessage.Hello(
                version = 1,
                pairingToken = "482910",
                peerName = "Pixel 9 Pro",
                capabilities = 0x03,
            ),
            Bpa1Protocol.ControlMessage.HelloAck(
                version = 1,
                accepted = true,
                deviceName = "TB321FU",
                audioPort = 51432,
                capabilities = 0x03,
                reason = "",
            ),
            Bpa1Protocol.ControlMessage.TrackStart(
                format = AudioFormat(192_000, 24, 2),
                durationMs = 245_000L,
                startingSequence = 100u,
                title = "Giant Steps",
                artist = "John Coltrane",
                album = "Giant Steps",
            ),
            Bpa1Protocol.ControlMessage.Pause,
            Bpa1Protocol.ControlMessage.Resume,
            Bpa1Protocol.ControlMessage.Flush,
            Bpa1Protocol.ControlMessage.Stop,
            Bpa1Protocol.ControlMessage.TrackEnd,
            Bpa1Protocol.ControlMessage.BufferReport(
                bufferedMs = 180,
                targetMs = 240,
                underruns = 1,
                freeBytes = 122_880L,
            ),
            Bpa1Protocol.ControlMessage.Error("token mismatch"),
        )
        for (msg in all) {
            val encoded = Bpa1Protocol.ControlMessage.encode(msg)
            val decoded = Bpa1Protocol.ControlMessage.decodeFramed(encoded)
            assertEquals(msg, decoded)
        }

        val uri = Bpa1Protocol.buildPairingUri("192.168.1.42", 51400, "482910", "Lenovo Tablet")
        val parsed = Bpa1Protocol.parsePairingUri(uri)
        assertNotNull(parsed)
        assertEquals("192.168.1.42", parsed!!.host)
        assertEquals(51400, parsed.controlPort)
        assertEquals("482910", parsed.token)
        assertEquals("Lenovo Tablet", parsed.deviceName)
    }

    @Test
    fun bpa1RingSessionPrimesCountsGapsAndUnderruns() {
        val fmt = AudioFormat(48_000, 16, 2)
        val ring = Bpa1RingSession(format = fmt, targetMs = 100, capacityMs = 300)
        // 48kHz stereo 60 ms = 2880 frames = 5760 samples -> clears 50 ms start watermark
        val samples = IntArray(5760) { i -> PcmPacker.justify((i % 200) - 100, 16) }
        val payload = PcmPacker.pack(samples, 2)!!
        val frame0 = Bpa1Protocol.Bpa1Header(48_000, 16, 2, payload.size, 5u).encode() + payload

        assertEquals(5760, ring.pushFrameBytes(frame0))
        assertTrue(ring.isPrimed())
        assertEquals(0, ring.sequenceGaps())
        assertEquals(60, ring.bufferedMs())

        val drained = ring.drainSamples(5760)
        assertArrayEquals(samples, drained)
        assertEquals(0, ring.drainSamples(512).size)
        assertEquals(1, ring.underruns())
        assertFalse(ring.isPrimed())

        // Jump from expected 6 to 9 -> sequence gap increments
        val frameGap = Bpa1Protocol.Bpa1Header(48_000, 16, 2, payload.size, 9u).encode() + payload
        ring.pushFrameBytes(frameGap)
        assertEquals(1, ring.sequenceGaps())
        ring.close()
    }

    @Test
    fun loopbackTcpServerEnforcesTokenAuthStreamsExactPcmAndReportsBackpressure() {
        val receivedTracks = CopyOnWriteArrayList<Bpa1IncomingTrack>()
        val receivedSamples = ByteArrayOutputStream()
        val sampleLock = Any()
        val ringRef = AtomicReference<Bpa1RingSession?>(null)
        val trackStartedLatch = CountDownLatch(1)
        val framesLatch = CountDownLatch(1)
        val flushLatch = CountDownLatch(1)
        val stopLatch = CountDownLatch(1)

        val server = Bpa1ReceiverServer(
            context = null,
            deviceDisplayName = "TestReceiver",
            bindAddress = InetAddress.getByName("127.0.0.1"),
            listener = object : Bpa1ReceiverServer.Listener {
                override fun onTrackStart(
                    track: Bpa1IncomingTrack,
                    peerName: String,
                    transport: Bpa1TransportMode,
                ) {
                    receivedTracks.add(track)
                    val ring = Bpa1RingSession(track.format, targetMs = 120, capacityMs = 500)
                    ring.reset(track.startingSequence)
                    ringRef.getAndSet(ring)?.close()
                    trackStartedLatch.countDown()
                }

                override fun onAudioFrame(
                    rawFrameBytes: ByteArray,
                    decoded: Bpa1Protocol.DecodedAudioFrame,
                ) {
                    ringRef.get()?.pushFrameBytes(rawFrameBytes)
                    synchronized(sampleLock) {
                        receivedSamples.writeBytes(decoded.payloadBytesCopy)
                    }
                    if (synchronized(sampleLock) { receivedSamples.size() } >= 12_000) {
                        framesLatch.countDown()
                    }
                }

                override fun onTrackEnd() = Unit
                override fun onPause() = Unit
                override fun onResume() = Unit
                override fun onFlush() {
                    ringRef.get()?.reset(null)
                    flushLatch.countDown()
                }

                override fun onStop() {
                    ringRef.getAndSet(null)?.close()
                    stopLatch.countDown()
                }

                override fun onPeerDisconnected(reason: String?) {
                    ringRef.getAndSet(null)?.close()
                }

                override fun queryBufferReport(): Bpa1Protocol.ControlMessage.BufferReport? =
                    ringRef.get()?.bufferReport()
            },
        )
        server.setPairingTokenForTesting("739201")
        assertTrue(server.start(0, 0))
        val snap = server.snapshot.value
        assertTrue(snap.listening)
        assertTrue(snap.controlPort > 0)
        assertTrue(snap.audioPort > 0)

        try {
            // 1) Wrong pairing token must be rejected
            Socket("127.0.0.1", snap.controlPort).use { badSock ->
                badSock.soTimeout = 3000
                badSock.getOutputStream().write(
                    Bpa1Protocol.ControlMessage.encode(
                        Bpa1Protocol.ControlMessage.Hello(
                            pairingToken = "000000",
                            peerName = "Intruder",
                        ),
                    ),
                )
                badSock.getOutputStream().flush()
                val ack = Bpa1Protocol.ControlMessage.readFramed(badSock.getInputStream())
                assertTrue(ack is Bpa1Protocol.ControlMessage.HelloAck)
                assertFalse((ack as Bpa1Protocol.ControlMessage.HelloAck).accepted)
            }

            // 2) Valid token authenticates, receives audioPort, streams 24-bit 96kHz stereo PCM
            Socket("127.0.0.1", snap.controlPort).use { ctrlSock ->
                ctrlSock.soTimeout = 4000
                val ctrlIn = ctrlSock.getInputStream()
                val ctrlOut = ctrlSock.getOutputStream()

                ctrlOut.write(
                    Bpa1Protocol.ControlMessage.encode(
                        Bpa1Protocol.ControlMessage.Hello(
                            pairingToken = "739201",
                            peerName = "SenderPhone",
                        ),
                    ),
                )
                ctrlOut.flush()

                val ack = Bpa1Protocol.ControlMessage.readFramed(ctrlIn) as Bpa1Protocol.ControlMessage.HelloAck
                assertTrue(ack.accepted)
                assertEquals(snap.audioPort, ack.audioPort)

                val fmt = AudioFormat(96_000, 24, 2)
                ctrlOut.write(
                    Bpa1Protocol.ControlMessage.encode(
                        Bpa1Protocol.ControlMessage.TrackStart(
                            format = fmt,
                            durationMs = 180_000L,
                            startingSequence = 1u,
                            title = "Take Five",
                            artist = "Dave Brubeck",
                            album = "Time Out",
                        ),
                    ),
                )
                ctrlOut.flush()
                assertTrue(trackStartedLatch.await(3, TimeUnit.SECONDS))

                // Read at least one BufferReport emitted cleanly on control link
                val initialReport = Bpa1Protocol.ControlMessage.readFramed(ctrlIn)
                assertTrue(initialReport is Bpa1Protocol.ControlMessage.BufferReport)

                // Send 40 ms of 96 kHz 24-bit stereo (3840 frames = 7680 samples = 23040 payload bytes)
                val sentSamples = IntArray(7680) { idx ->
                    val v = ((idx * 97) % 1_000_000) - 500_000
                    PcmPacker.justify(v, 24)
                }
                val payloadAll = PcmPacker.pack(sentSamples, 3)!!
                val half = payloadAll.size / 2
                val part1 = payloadAll.copyOfRange(0, half)
                val part2 = payloadAll.copyOfRange(half, payloadAll.size)

                Socket("127.0.0.1", ack.audioPort).use { audSock ->
                    val audOut = audSock.getOutputStream()
                    audOut.write(Bpa1Protocol.Bpa1Header(96_000, 24, 2, part1.size, 1u).encode())
                    audOut.write(part1)
                    audOut.write(Bpa1Protocol.Bpa1Header(96_000, 24, 2, part2.size, 2u).encode())
                    audOut.write(part2)
                    audOut.flush()

                    assertTrue(framesLatch.await(3, TimeUnit.SECONDS))
                    // Wait slightly for final bytes of second frame
                    val deadline = System.currentTimeMillis() + 2000L
                    while (synchronized(sampleLock) { receivedSamples.size() } < payloadAll.size &&
                        System.currentTimeMillis() < deadline
                    ) {
                        Thread.sleep(15)
                    }
                    assertArrayEquals(payloadAll, synchronized(sampleLock) { receivedSamples.toByteArray() })
                }

                // Flush + Stop control round-trip
                ctrlOut.write(Bpa1Protocol.ControlMessage.encode(Bpa1Protocol.ControlMessage.Flush))
                ctrlOut.flush()
                assertTrue(flushLatch.await(3, TimeUnit.SECONDS))

                ctrlOut.write(Bpa1Protocol.ControlMessage.encode(Bpa1Protocol.ControlMessage.Stop))
                ctrlOut.flush()
                assertTrue(stopLatch.await(3, TimeUnit.SECONDS))
            }

            assertEquals(1, receivedTracks.size)
            assertEquals("Take Five", receivedTracks.first().title)
        } finally {
            server.stop()
            assertEquals(Bpa1ConnectionState.STOPPED, server.snapshot.value.connectionState)
        }
    }

    @Test
    fun peerStreamFidelityTruthFollowsRustAuthorityAndConservativeFallbackRules() {
        val fmt192 = AudioFormat(192_000, 24, 2)
        val usbDirectVerified = OutputFacts(
            deviceId = 11,
            deviceType = OutputDeviceType.USB_DAC,
            mixerBehaviorGranted = MixerBehavior.EXCLUSIVE_DIRECT,
            actualFormat = fmt192,
            effectsActive = false,
            volumeMode = VolumeMode.HARDWARE,
            verification = Verification.VERIFIED,
        )

        val simRust = DazzitCorePlayer(authority = SimulatedRustFidelityAuthority())
        simRust.loadSource(TrackSource.PeerStream("SenderPhone"), fmt192)
        simRust.reportOutputFacts(usbDirectVerified)
        assertEquals(OutputStatus.BIT_PERFECT, simRust.currentStatus())

        // Enabling PEQ immediately demotes PeerStream to Processing
        simRust.setEq(
            PeqPreset(
                name = "Boost",
                preampDb = -2f,
                bands = listOf(PeqBand(true, FilterKind.PEAKING, 1000f, 2f, 1.0f)),
            ),
        )
        assertEquals(OutputStatus.PROCESSING, simRust.currentStatus())
        simRust.setEq(null)
        assertEquals(OutputStatus.BIT_PERFECT, simRust.currentStatus())

        // Android AudioTrack Default mixer -> Processing
        simRust.reportOutputFacts(usbDirectVerified.copy(mixerBehaviorGranted = MixerBehavior.DEFAULT))
        assertEquals(OutputStatus.PROCESSING, simRust.currentStatus())

        // Conservative fallback (native library missing) never emits BitPerfect
        val fallbackPlayer = DazzitCorePlayer(authority = ConservativeFallbackFidelityAuthority())
        fallbackPlayer.loadSource(TrackSource.PeerStream("SenderPhone"), fmt192)
        fallbackPlayer.reportOutputFacts(usbDirectVerified)
        assertEquals(OutputStatus.PROCESSING, fallbackPlayer.currentStatus())
    }

    @Test
    fun slowUnauthenticatedControlSocketDoesNotBlockValidClient() {
        val server = Bpa1ReceiverServer(
            context = null,
            deviceDisplayName = "TestReceiver",
            bindAddress = InetAddress.getByName("127.0.0.1"),
            listener = object : Bpa1ReceiverServer.Listener {
                override fun onTrackStart(track: Bpa1IncomingTrack, peerName: String, transport: Bpa1TransportMode) = Unit
                override fun onAudioFrame(rawFrameBytes: ByteArray, decoded: Bpa1Protocol.DecodedAudioFrame) = Unit
                override fun onTrackEnd() = Unit
                override fun onPause() = Unit
                override fun onResume() = Unit
                override fun onFlush() = Unit
                override fun onStop() = Unit
                override fun onPeerDisconnected(reason: String?) = Unit
                override fun queryBufferReport(): Bpa1Protocol.ControlMessage.BufferReport? = null
            },
        )
        server.setPairingTokenForTesting("112233")
        assertTrue(server.start(0, 0))
        val snap = server.snapshot.value
        try {
            // Connect a stalled client that never sends Hello
            Socket("127.0.0.1", snap.controlPort).use { stalled ->
                stalled.soTimeout = 1000
                // While stalled socket sits open, a valid client must authenticate immediately without blocking
                Socket("127.0.0.1", snap.controlPort).use { valid ->
                    valid.soTimeout = 2000
                    valid.getOutputStream().write(
                        Bpa1Protocol.ControlMessage.encode(
                            Bpa1Protocol.ControlMessage.Hello(
                                pairingToken = "112233",
                                peerName = "FastClient",
                            ),
                        ),
                    )
                    valid.getOutputStream().flush()
                    val ack = Bpa1Protocol.ControlMessage.readFramed(valid.getInputStream()) as Bpa1Protocol.ControlMessage.HelloAck
                    assertTrue(ack.accepted)
                }
            }
        } finally {
            server.stop()
        }
    }
}
