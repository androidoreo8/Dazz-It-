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
    @Test fun retryIsOptInCancellableAndExcludesRooms() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = ctx.getSharedPreferences("dacit_peers", 0)
        prefs.edit().clear().commit()
        val route = RouteChoice(DacItOptions(DacLink.TCP, "192.168.1.20"), true)
        var attempts = 0
        var label: String? = null
        kotlinx.coroutines.runBlocking {
            val policy = DacItReconnect(ctx, this, { true }, { attempts++; true }, { label = it }, {}, {})
            policy.confirmed(route)
            assertEquals("TCP", prefs.getString("lastLink", null))
            assertTrue(prefs.getBoolean("lastSend", false))
            policy.lost(route, true)
            kotlinx.coroutines.yield()
            assertNull(label)
            prefs.edit().putBoolean("retry", true).commit()
            policy.lost(route.copy(options = route.options.copy(room = "123456")), true)
            kotlinx.coroutines.yield()
            assertNull(label)
            policy.lost(route, true)
            kotlinx.coroutines.yield()
            assertNull(label) // Saved wireless endpoints must not start a retry job.
            policy.lost(route.copy(options = route.options.copy(link = DacLink.USB)), true)
            kotlinx.coroutines.yield()
            assertNotNull(label)
            policy.cancel()
            assertNull(label)
            policy.close()
        }
        assertEquals(0, attempts)
        assertEquals(30000L, retryDelay(50))
        assertEquals("USB DAC", usbType(false, true, false))
        assertEquals("Android, USB accessory", usbType(true, true, false))
        assertEquals("USB device", usbType(false, false, false))
    }

    @Test fun accessoryPreservesBulkTransfersAcrossParserReads() {
        val source = ByteArray(33000) { it.toByte() }
        val wire = object : ByteArrayInputStream(source) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                assertEquals(16384, len)
                return super.read(b, off, len)
            }
        }
        val input = AccessoryInput(wire)
        assertEquals(0, input.read())
        assertEquals(16383, input.available())
        val rest = ByteArray(source.size - 1)
        DataInputStream(input).readFully(rest)
        assertArrayEquals(source.copyOfRange(1, source.size), rest)
        assertEquals(-1, input.read())
    }

    @Test fun guestClockDoesNotAccumulateFractionalFrameLoss() {
        val fmt = app.dazzit.player.core.AudioFormat(44100, 24, 2)
        val info = Bpa1Protocol.ControlMessage.TrackStart(fmt, 601000, 0u, "Title", "Artist", "")
        val ready = java.util.concurrent.CountDownLatch(1)
        val item = Bpa1Sender.Item(info) { limit -> ByteArray(16 + limit.toInt()) }
        val copy = app.dazzit.player.ui.WidditReplica(1, 1000) { _, _ ->
            ready.countDown()
            app.dazzit.player.ui.WidditReplica.Source(item, "Local") {}
        }
        copy.use {
            assertTrue(ready.await(3, java.util.concurrent.TimeUnit.SECONDS))
            val end = System.nanoTime() + 2_000_000_000L
            while (copy.source() == null && System.nanoTime() < end) Thread.sleep(1)
            assertNotNull(copy.source())
            var frames = 0L
            val jitter = longArrayOf(41, 57, 39, 43, 121, 201, 51)
            var elapsed = 0L
            var i = 0
            while (elapsed < 600000L) {
                elapsed = minOf(600000L, elapsed + jitter[i++ % jitter.size])
                copy.render(1000L + elapsed) { frames += it.size / 6 }
                assertEquals(elapsed * 44100L / 1000L, frames)
            }
            assertEquals(26460000L, frames)
        }
    }

    @Test fun foregroundNotificationUsesAnActiveMediaSession() {
        val controller = org.robolectric.Robolectric.buildService(app.dazzit.player.hardware.PlaybackService::class.java).create()
        val service = controller.get()
        val calls = mutableListOf<String>()
        service.commandTarget = {
            object : app.dazzit.player.hardware.PlaybackSessionTransport {
                override fun onPlayFromSession() { calls.add("play") }
                override fun onPauseFromSession() { calls.add("pause") }
                override fun onSkipNextFromSession() { calls.add("next") }
                override fun onSkipPreviousFromSession() { calls.add("previous") }
                override fun onSeekToFromSession(positionMs: Long) { calls.add("seek $positionMs") }
                override fun onStopFromSession() { calls.add("stop") }
                override fun onAudioFocusDuck(duck: Boolean) {}
                override fun onBecomingNoisy() {}
            }
        }
        try {
            val song = app.dazzit.player.ui.LibraryTrack("test", "One", "Artist", "Album",
                app.dazzit.player.core.LocalCodec.FLAC, app.dazzit.player.core.AudioFormat(44100, 16, 2), 12345, 0)
            service.applySnapshot(app.dazzit.player.hardware.MediaSessionSnapshot(song, true, false, 1000, 12345,
                app.dazzit.player.core.OutputStatus.PROCESSING))
            val notification = requireNotNull(org.robolectric.Shadows.shadowOf(service as android.app.Service).lastForegroundNotification)
            assertTrue(notification.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
            assertEquals(android.app.Notification.CATEGORY_TRANSPORT, notification.category)
            assertTrue(notification.extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION))
            assertEquals(3, notification.actions.take(3).size)
            val callback = service.systemControls
            callback.onPause()
            callback.onPlay()
            callback.onSkipToNext()
            callback.onSkipToPrevious()
            callback.onSeekTo(1234)
            val event = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
            callback.onMediaButtonEvent(android.content.Intent(android.content.Intent.ACTION_MEDIA_BUTTON)
                .putExtra(android.content.Intent.EXTRA_KEY_EVENT, event))
            service.onStartCommand(android.content.Intent(app.dazzit.player.hardware.PlaybackService.ACTION_NEXT), 0, 2)
            assertEquals(listOf("pause", "play", "next", "previous", "seek 1234", "pause", "next"), calls)
        } finally { controller.destroy() }
    }

    @Test fun roomAdmissionsAreIndependent() {
        val tickets = JoinTickets()
        val a = trustedPeer("192.168.2.4")
        val b = trustedPeer("192.168.2.5")
        val first = tickets.issue(a, 0)
        val second = tickets.issue(b, 1)
        assertTrue(tickets.consume(a, first, 2))
        assertTrue(tickets.consume(b, second, 3))
        assertFalse(tickets.consume(a, first, 4))
        assertFalse(hostProbe("123456").contentEquals(roomProbe("123456")))
        assertFalse(roomProof("one", first).contentEquals(roomProof("two", first)))
        assertArrayEquals(roomProof("", second), ByteArray(32))
        val roster = RoomRoster()
        val left = roster.ask(RoomPerson(1, "Guest"))
        val right = roster.ask(RoomPerson(2, "Guest"))
        roster.decide(2, true)
        assertTrue(right.get())
        assertFalse(left.isDone)
        roster.clear()
        assertFalse(left.get())
    }

    @Test fun lyricsWaitForTheirTimestamp() {
        val resolver = app.dazzit.player.hardware.LyricsResolver
        val lyrics = requireNotNull(resolver.parseLyricsText("[00:01.00]One\n[00:02.00]Two\n[00:03.00]Three", "Test"))
        assertEquals(0, resolver.activeLineIndex(lyrics, 1999))
        assertEquals(1, resolver.activeLineIndex(lyrics, 2000))
    }

    @Test fun targetsDoNotReplaceMeasurements() {
        val state = app.dazzit.player.ui.screens.SquigComparison()
        val iem = app.dazzit.player.core.dsp.SquigFrCurve("a", "IEM", "reviewer", emptyList(), false)
        val target = iem.copy(id = "b", isTarget = true)
        val local = target.copy(id = "c")
        state.add(iem)
        state.add(target)
        state.add(local)
        state.activate(local)
        assertEquals(iem, state.measurement)
        assertEquals(3, state.curves.size)
        state.remove(local)
        assertEquals(target, state.target)
        state.remove(iem)
        assertNull(state.measurement)
        assertEquals(listOf(target), state.curves)
    }

    @Test fun foregroundRouteDoesNotRequireTrackOrPlayback() {
        val idle = app.dazzit.player.hardware.MediaSessionSnapshot(null, false, false, 0L, 0L,
            app.dazzit.player.core.OutputStatus.IDLE)
        assertFalse(idle.needsForeground)
        assertTrue(idle.copy(route = "Sending").needsForeground)
        assertTrue(idle.copy(route = "Receiving").needsForeground)
    }

    @Test fun connectionPrecedesSelectionWithoutSendingDummyAudio() {
        val output = ByteArrayOutputStream()
        val input = PipedInputStream()
        PipedOutputStream(input).use {
            Bpa1Sender().use { sender ->
                var ready = false
                val tx = DacItSender(sender, {}, {}, ready = { ready = true })
                sender.advance = {
                    assertTrue(ready)
                    assertEquals(4, output.size())
                    assertEquals(SESSION, ByteBuffer.wrap(output.toByteArray()).int)
                    null
                }
                assertEquals(0L, tx.session(listOf(input to output), null, false))
                assertTrue(ready)
            }
        }
    }

    @Test fun discoveryBindsOneJoinToOneAddress() {
        val a = trustedPeer("192.168.1.2")
        val b = trustedPeer("192.168.1.3")
        val tickets = JoinTickets()
        val first = tickets.issue(a, 0L)
        assertFalse(tickets.consume(b, first, 1L))
        assertFalse(tickets.consume(a, first, 16_000_000_000L))
        val fresh = tickets.issue(a, 17_000_000_000L)
        assertTrue(tickets.consume(a, fresh, 17_000_000_001L))
        assertFalse(tickets.consume(a, fresh, 17_000_000_002L))
    }

    @Test fun windowIgnoresStaleAndImpossibleAcknowledgements() {
        val window = PlaybackWindow()
        val rate = 192000
        window.reserve(32000, rate) { false }
        assertEquals(0L, window.available(rate))
        window.acknowledge(33000)
        assertEquals(0L, window.available(rate))
        window.acknowledge(20000)
        window.acknowledge(1000)
        assertEquals(20000L, window.available(rate))
        window.reserve(20000, rate) { false }
        assertThrows(IOException::class.java) { window.reserve(1000, rate) { true } }
        window.acknowledge(52000)
        assertEquals(32000L, window.available(rate))
    }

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

    @Test fun framedSenderKeepsPcmAndMetadataSeparate() {
        val format = pcmFormat(44100, 2, ENC_PCM_24)
        val start = Bpa1Protocol.ControlMessage.TrackStart(format, 1, 0u, "Silent", "", "")
        val packet = Bpa1Protocol.Bpa1Header(44100, 24, 2, 264, 0u).encode().copyOf(280)
        val bytes = ByteArrayOutputStream()
        var read = false
        Bpa1Sender().use { sender ->
            val item = Bpa1Sender.Item(start) { if (read) null else packet.also { read = true } }
            val tx = DacItSender(sender, {}, {})
            assertEquals(264L, tx.framed(ByteArray(0).inputStream(), bytes, item))
        }
        val input = DataInputStream(bytes.toByteArray().inputStream())
        assertEquals(format, readHeader(input, true))
        var audio = 0
        var title = ""
        var ended = false
        val parser = ControlStreamParser({ if (it == CMD_SHUTDOWN) ended = true }, { type, body ->
            if (type == EXT_META) title = requireNotNull(ControlEnvelope.decodeMeta(body)).title
        })
        while (input.available() > 0) {
            val kind = input.read()
            val payload = ByteArray(input.readInt())
            input.readFully(payload)
            if (kind == PKT_CMD) parser.feedBytes(payload)
            else {
                assertEquals(PKT_AUDIO, kind)
                assertArrayEquals(ByteArray(264), payload)
                audio++
            }
        }
        assertEquals("Silent", title)
        assertEquals(1, audio)
        assertTrue(ended)
    }

    @Test fun sessionSwitchesFormatsWithoutReconnectingAndAcceptsReverseControls() {
        val bytes = ByteArrayOutputStream()
        val events = mutableListOf<String>()
        fun item(rate: Int, bits: Int): Bpa1Sender.Item {
            val format = app.dazzit.player.core.AudioFormat(rate, bits, 2)
            val start = Bpa1Protocol.ControlMessage.TrackStart(format, 100, 0u, "Test $bits", "", "")
            val packet = Bpa1Protocol.Bpa1Header(rate, bits, 2, 960, 0u).encode().copyOf(976)
            var emitted = false
            return Bpa1Sender.Item(start) { limit ->
                assertEquals(0, limit.toInt() % (bits / 4))
                assertTrue(limit.toInt() <= 16384 - 5)
                if (emitted) null else packet.also { emitted = true }
            }
        }
        val commands = java.util.concurrent.LinkedBlockingQueue<Long>()
        val reverse = byteArrayOf(CMD_PAUSE.toByte(), CMD_PLAY.toByte(), CMD_NEXT.toByte(), CMD_PREV.toByte()) + absoluteSeek(154321L)
        Bpa1Sender().use { sender ->
            var next: Bpa1Sender.Item? = item(192000, 24)
            sender.advance = { next.also { next = null } }
            val tx = DacItSender(sender, { commands.add(it.toLong()) }, {}, { commands.add(it) })
            assertEquals(1920L, tx.session(listOf(reverse.inputStream() to bytes), item(44100, 16), false))
            for (value in listOf(2L, 1L, 3L, 4L, 154321L)) {
                assertEquals(value, requireNotNull(commands.poll(3, java.util.concurrent.TimeUnit.SECONDS)))
            }
        }
        val listener = object : Bpa1ReceiverServer.Listener {
            override fun onTrackStart(track: Bpa1IncomingTrack, peerName: String, transport: Bpa1TransportMode) {
                events.add(track.title)
            }
            override fun onPacket(bytes: ByteArray, header: Bpa1Protocol.Bpa1Header) {
                assertEquals(0u, header.sequence)
                assertArrayEquals(ByteArray(960), bytes.copyOfRange(16, bytes.size))
                events.add(header.sampleRate.toString())
            }
            override fun onPause() = Unit
            override fun onResume() = Unit
            override fun onTrackEnd() { events.add("end") }
            override fun onStop() = Unit
            override fun onFlush() = Unit
            override fun onPeerDisconnected(reason: String?) = Unit
            override fun queryBufferReport() = Bpa1Protocol.ControlMessage.BufferReport(0, 480, 0, 64000L)
        }
        DacItReceiver(listener, {}, {}).use { it.framed(bytes.toByteArray().inputStream(), ByteArrayOutputStream(), "USB") }
        assertEquals(listOf("Test 16", "44100", "end", "Test 24", "192000", "end"), events)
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

    @Test fun orderedSessionRejectsAudioDuringPauseEvenWithFreeSpace() {
        val bytes = ByteArrayOutputStream()
        val stream = DataOutputStream(bytes)
        fun frame(type: Int, payload: ByteArray) {
            stream.writeByte(type)
            stream.writeInt(payload.size)
            stream.write(payload)
        }
        stream.writeInt(SESSION)
        val fmt = ByteBuffer.allocate(16).putInt(MAGIC).putInt(48000).putInt(2).putInt(ENC_PCM_16).array()
        frame(PKT_CMD, ControlEnvelope.buildFrame(TRACK_EXT, fmt))
        frame(PKT_AUDIO, ByteArray(960))
        frame(PKT_CMD, byteArrayOf(CMD_STATE_PAUSED.toByte()))
        frame(PKT_AUDIO, ByteArray(960))
        val events = mutableListOf<String>()
        val listener = object : Bpa1ReceiverServer.Listener {
            override fun onTrackStart(track: Bpa1IncomingTrack, peerName: String, transport: Bpa1TransportMode) { events.add("start") }
            override fun onPacket(bytes: ByteArray, header: Bpa1Protocol.Bpa1Header) { events.add("pcm") }
            override fun onPause() { events.add("pause") }
            override fun onResume() { events.add("resume") }
            override fun onTrackEnd() { events.add("end") }
            override fun onStop() { events.add("stop") }
            override fun onFlush() = Unit
            override fun onPeerDisconnected(reason: String?) = Unit
            override fun queryBufferReport() = Bpa1Protocol.ControlMessage.BufferReport(0, 480, 0, 64000L)
        }
        val error = runCatching {
            DacItReceiver(listener, {}, {}).use {
                it.framed(bytes.toByteArray().inputStream(), ByteArrayOutputStream(), "USB")
            }
        }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals("Unexpected audio while paused", error?.message)
        assertEquals(listOf("start", "pcm", "pause", "stop"), events)
    }

    @Test fun rateNegotiationAndAdaptiveBuffer() {
        val rates = listOf(listOf(44100, 48000, 96000), listOf(48000, 96000))
        assertEquals(96000, chooseRate(192000, 0, rates))
        assertEquals(48000, chooseRate(48000, 0, rates))
        assertEquals(96000, chooseRate(48000, -1, rates))
        assertTrue(runCatching { chooseRate(192000, -2, rates) }.isFailure)
        val lead = AdaptiveLead(BufferMode.AUTO)
        val first = lead.observe(1L, 0)
        assertTrue(lead.observe(150000000L, 0) > first)
        assertEquals(100, AdaptiveLead(BufferMode.LOW).observe(300000000L, 4))
    }

    @Test fun autoLeadDistinguishesPausesBackpressureAndStarvation() {
        val auto = AdaptiveLead(BufferMode.AUTO)
        val base = auto.observe(0, 0)
        assertEquals(base, auto.observe(200_000_000, 0, 600))
        auto.resume()
        assertEquals(base, auto.observe(40_000_000_000, 0, 0))
        val raised = auto.observe(40_200_000_000, 0, 32)
        assertTrue(raised > base)
        val afterError = auto.observe(40_210_000_000, 1, 650)
        assertTrue(afterError > raised)
        assertTrue(auto.observe(56_210_000_000, 1, 700) < afterError)
        repeat(40) { assertTrue(auto.observe(57_000_000_000L + it, it + 2) < BufferMode.AUTO.capacity) }
        assertEquals(960, AdaptiveLead(BufferMode.STABLE).observe(0, 10))
    }

    @Test fun pausePreservesLearnedLeadAndRestartsCleanInterval() {
        val lead = AdaptiveLead(BufferMode.AUTO)
        val base = lead.observe(0L, 0, 480)
        val raised = lead.observe(110_000_000L, 0, 32)
        assertEquals(base + 160, raised)
        lead.resume()
        lead.resume()
        val resumeAt = 90_000_000_000L
        assertEquals(raised, lead.observe(resumeAt, 0, 0))
        for (i in 1..150) {
            assertEquals(raised, lead.observe(resumeAt + i * 100_000_000L, 0, 480))
        }
        assertEquals(raised - 40, lead.observe(resumeAt + 15_020_000_000L, 0, 520))
        lead.resume()
        assertEquals(raised + 120, lead.observe(120_000_000_000L, 1, 540))
    }

    @Test fun jitterRequiresBothLateArrivalAndLowQueue() {
        val lead = AdaptiveLead(BufferMode.AUTO)
        val target = BufferMode.AUTO.target
        val base = lead.observe(0L, 0, target)
        assertEquals(base, lead.observe(100_000_000L, 0, 0))
        assertEquals(base, lead.observe(201_000_000L, 0, target))
        assertEquals(base, lead.observe(402_000_000L, 0, target + 1))
        assertEquals(base + 160, lead.observe(502_000_001L, 0, target - 1))
        // A single late packet reporting an underrun should add one step, not two.
        assertEquals(base + 320, lead.observe(703_000_000L, 1, 0))
        assertEquals(base + 320, lead.observe(723_000_000L, 1, 0))
    }

    @Test fun prolongedStarvationIsBoundedAndStableTrafficRecoversToFloor() {
        val lead = AdaptiveLead(BufferMode.AUTO)
        val floor = lead.observe(0L, 0, 480)
        var time = 0L
        var margin = floor
        for (i in 1..80) {
            time += 200_000_000L
            val next = lead.observe(time, i, 0)
            assertTrue(next >= margin && next < BufferMode.AUTO.capacity)
            margin = next
        }
        assertEquals(1240, margin)
        repeat(14_000) {
            time += 20_000_000L
            val next = lead.observe(time, 80, 500)
            assertTrue(next in floor..margin)
            margin = next
        }
        assertEquals(floor, margin)
        for (mode in listOf(BufferMode.LOW, BufferMode.STABLE)) {
            val fixed = AdaptiveLead(mode)
            assertEquals(mode.target, fixed.observe(0L, 0, 0))
            fixed.resume()
            assertEquals(mode.target, fixed.observe(time, 80, 0))
        }
    }

    @Test fun roomsAreSeparateFromStandardDiscovery() {
        assertArrayEquals(QUERY.toByteArray(), roomProbe(null))
        assertFalse(roomProbe("123456").contentEquals(roomProbe("123457")))
        assertFalse(roomProbe("123456").contentEquals(roomProbe(null)))
        assertTrue(runCatching { roomProbe("x") }.isFailure)
        assertFalse(DacItOptions(DacLink.TCP, "", room = "123456").guestControl)
    }

    @Test fun smallHeapArtworkBudgetAndOneLargeFrame() {
        assertEquals(8 shl 20, app.dazzit.player.ui.components.artBudget(64L shl 20))
        assertEquals(64 shl 20, app.dazzit.player.ui.components.artBudget(512L shl 20))
        val window = PlaybackWindow()
        window.reserve(12288, 48000) { false }
        assertEquals(0L, window.available(48000))
        window.acknowledge(12288)
        assertEquals(8000L, window.available(48000))
    }

    @Test fun windowReserveWakesOnAcknowledge() {
        val window = PlaybackWindow()
        val rate = 192000
        window.reserve(32000, rate) { false }
        val acker = kotlin.concurrent.thread {
            Thread.sleep(20)
            window.acknowledge(32000)
        }
        val startMs = System.nanoTime() / 1_000_000L
        window.reserve(1000, rate) { false }
        val elapsedMs = System.nanoTime() / 1_000_000L - startMs
        acker.join(1000)
        assertTrue("Expected reserve to wake promptly after acknowledge, took ${elapsedMs}ms", elapsedMs < 500L)
        assertEquals(31000L, window.available(rate))
    }

    @Test fun pcApprovalAllowsSameHostSessionOnlyAndRejectsSecondHost() {
        val a = trustedPeer("192.168.1.10")
        val b = trustedPeer("192.168.1.11")
        val pub = java.net.InetAddress.getByName("8.8.8.8")
        val loop = java.net.InetAddress.getByName("127.0.0.1")
        val events = java.util.concurrent.CopyOnWriteArrayList<PcApprovalRequest?>()
        val shown = java.util.concurrent.CountDownLatch(1)
        val named = java.util.concurrent.CountDownLatch(1)
        val gate = PcPeerGate(
            trusted = null,
            timeoutMs = 2_000L,
            onApprovalChanged = { req ->
                events.add(req)
                if (req != null) {
                    shown.countDown()
                    if (req.name == "Studio PC") named.countDown()
                }
            },
            resolveName = { "Studio PC\n\u202E" },
        )
        assertFalse(gate.isApproved(a))
        assertTrue(gate.canDiscover(a))
        assertFalse(gate.canDiscover(pub))
        assertFalse(gate.canDiscover(loop))
        assertFalse(gate.authorize(pub))
        assertFalse(gate.authorize(loop))

        val r1 = java.util.concurrent.atomic.AtomicBoolean(false)
        val r2 = java.util.concurrent.atomic.AtomicBoolean(false)
        val t1 = kotlin.concurrent.thread { r1.set(gate.authorize(a)) }
        assertTrue(shown.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(named.await(2, java.util.concurrent.TimeUnit.SECONDS))
        val t2 = kotlin.concurrent.thread { r2.set(gate.authorize(a)) }
        Thread.sleep(20)

        val request = events.filterNotNull().last()
        assertEquals(1, events.filterNotNull().map { it.id }.distinct().size)
        assertEquals("192.168.1.10", request.address)
        assertEquals("Studio PC", request.name)
        assertFalse(gate.authorize(b))
        assertEquals(1, events.filterNotNull().map { it.id }.distinct().size)
        gate.decide(request.id + 99L, true)
        assertFalse(gate.isApproved(a))

        gate.decide(request.id, true)
        t1.join(2_000)
        t2.join(2_000)
        assertFalse(t1.isAlive)
        assertFalse(t2.isAlive)
        assertTrue(r1.get())
        assertTrue(r2.get())
        assertTrue(gate.isApproved(a))
        assertFalse(gate.isApproved(b))
        assertTrue(gate.canDiscover(a))
        assertFalse(gate.canDiscover(b))
        assertTrue(gate.authorize(a))
        assertFalse(gate.authorize(b))

        gate.close()
        assertFalse(gate.isApproved(a))
        assertFalse(gate.authorize(a))
    }

    @Test fun pcApprovalDenyTimeoutAndCloseDoNotApprove() {
        val a = trustedPeer("192.168.1.10")
        val events = java.util.concurrent.CopyOnWriteArrayList<PcApprovalRequest?>()
        val shown = java.util.concurrent.CountDownLatch(1)
        val dnsStarted = java.util.concurrent.CountDownLatch(1)
        val dnsRelease = java.util.concurrent.CountDownLatch(1)
        val dnsReturned = java.util.concurrent.CountDownLatch(1)
        val denyGate = PcPeerGate(
            trusted = null,
            timeoutMs = 2_000L,
            onApprovalChanged = { req ->
                events.add(req)
                if (req != null) shown.countDown()
            },
            resolveName = {
                dnsStarted.countDown()
                dnsRelease.await(2, java.util.concurrent.TimeUnit.SECONDS)
                dnsReturned.countDown()
                "Late PC"
            },
        )
        val deniedResult = java.util.concurrent.atomic.AtomicBoolean(true)
        val denyThread = kotlin.concurrent.thread { deniedResult.set(denyGate.authorize(a)) }
        assertTrue(shown.await(2, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(dnsStarted.await(2, java.util.concurrent.TimeUnit.SECONDS))
        denyGate.decide(events.filterNotNull().first().id, false)
        denyThread.join(2_000)
        assertFalse(denyThread.isAlive)
        assertFalse(deniedResult.get())
        assertFalse(denyGate.isApproved(a))
        dnsRelease.countDown()
        assertTrue(dnsReturned.await(2, java.util.concurrent.TimeUnit.SECONDS))
        Thread.sleep(30)
        assertNull(events.lastOrNull())

        val timeoutEvents = java.util.concurrent.CopyOnWriteArrayList<PcApprovalRequest?>()
        val timeoutGate = PcPeerGate(trusted = null, timeoutMs = 80L, onApprovalChanged = { timeoutEvents.add(it) }, resolveName = { "Desk" })
        assertFalse(timeoutGate.authorize(a))
        assertFalse(timeoutGate.isApproved(a))
        assertNull(timeoutEvents.lastOrNull())

        val closeShown = java.util.concurrent.CountDownLatch(1)
        val closeReq = java.util.concurrent.atomic.AtomicReference<PcApprovalRequest?>(null)
        val closeGate = PcPeerGate(
            trusted = null,
            timeoutMs = 5_000L,
            onApprovalChanged = { req ->
                if (req != null) {
                    closeReq.set(req)
                    closeShown.countDown()
                }
            },
            resolveName = { "Desk" },
        )
        val closeResult = java.util.concurrent.atomic.AtomicBoolean(true)
        val closeThread = kotlin.concurrent.thread { closeResult.set(closeGate.authorize(a)) }
        assertTrue(closeShown.await(2, java.util.concurrent.TimeUnit.SECONDS))
        closeGate.close()
        closeThread.join(2_000)
        assertFalse(closeThread.isAlive)
        assertFalse(closeResult.get())
        closeGate.decide(requireNotNull(closeReq.get()).id, true)
        assertFalse(closeGate.isApproved(a))
    }

    @Test fun pcTypedAddressAndNameSanitization() {
        val trusted = trustedPeer("192.168.1.20")
        val other = trustedPeer("192.168.1.21")
        var prompts = 0
        val gate = PcPeerGate(trusted = trusted, onApprovalChanged = { prompts++ })
        assertTrue(gate.isApproved(trusted))
        assertFalse(gate.isApproved(other))
        assertTrue(gate.canDiscover(trusted))
        assertFalse(gate.canDiscover(other))
        assertTrue(gate.authorize(trusted))
        assertFalse(gate.authorize(other))
        assertEquals(0, prompts)
        assertEquals("Computer", sanitizePeerName(null, "192.168.1.20"))
        assertEquals("Computer", sanitizePeerName("192.168.1.20", "192.168.1.20"))
        assertEquals("Computer", sanitizePeerName(" \n\t ", "192.168.1.20"))
        assertEquals("Studio-PC", sanitizePeerName("  Studio-PC\r\n\u202E ", "192.168.1.20"))
    }

    @Test fun listenAddressPrefersActiveLanWithoutBreakingHotspotOrTether() {
        val wifi = trustedPeer("192.168.1.42") as java.net.Inet4Address
        val eth = trustedPeer("192.168.1.50") as java.net.Inet4Address
        val ap = trustedPeer("192.168.43.1") as java.net.Inet4Address
        val usb = trustedPeer("192.168.42.129") as java.net.Inet4Address
        val cell = trustedPeer("10.1.2.3") as java.net.Inet4Address
        val vpn = trustedPeer("10.8.0.2") as java.net.Inet4Address
        val linkLocal = java.net.InetAddress.getByName("169.254.1.5") as java.net.Inet4Address

        assertEquals(wifi, selectListenAddress(wifi, listOf("wlan0" to wifi, "rmnet_data0" to cell, "tun0" to vpn)))
        assertEquals(eth, selectListenAddress(eth, listOf("eth0" to eth)))
        assertNull(selectListenAddress(null, listOf("ap0" to ap)))
        assertNull(selectListenAddress(wifi, listOf("wlan0" to wifi, "ap0" to ap)))
        assertNull(selectListenAddress(wifi, listOf("wlan0" to wifi, "rndis0" to usb)))
        assertNull(selectListenAddress(wifi, listOf("wlan0" to wifi, "ncm0" to usb)))
        assertNull(selectListenAddress(wifi, listOf("wlan0" to wifi, "eth0" to eth)))
        assertNull(selectListenAddress(linkLocal, listOf("wlan0" to linkLocal)))
        for (name in listOf("wlan0", "ap0", "swlan0", "eth0", "rndis0", "ncm0")) {
            assertTrue(isLocalLanInterface(name))
        }
        for (name in listOf("rmnet_data0", "tun0", "lo")) {
            assertFalse(isLocalLanInterface(name))
        }
    }
}
