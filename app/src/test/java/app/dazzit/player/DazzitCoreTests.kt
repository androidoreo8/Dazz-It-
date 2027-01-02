package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.FidelityEngine
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.GaplessPolicy
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackObserver
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.RenegotiationStateMachine
import app.dazzit.player.core.TrackSource
import app.dazzit.player.core.TrackTransitionPlan
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.dsp.Biquad
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.PcmDither
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PeqProcessor
import app.dazzit.player.core.dsp.TpdfDitherState
import app.dazzit.player.core.usb.PacketSizer
import app.dazzit.player.core.usb.PcmPacker
import app.dazzit.player.core.usb.ToneGen
import app.dazzit.player.core.usb.Uac2Control
import app.dazzit.player.core.usb.UsbDescriptors
import app.dazzit.player.core.usb.UsbFormat
import app.dazzit.player.core.usb.UsbIsoCompletion
import app.dazzit.player.core.usb.UsbIsoTransport
import app.dazzit.player.core.usb.UsbPcmRingBufferSource
import app.dazzit.player.core.usb.UsbPcmStreamPlanner
import app.dazzit.player.core.usb.UsbPcmStreamSession
import app.dazzit.player.core.usb.UsbStreamParams
import app.dazzit.player.ui.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

    /** Real sample-rate GET_RANGE response captured from a USB DAC. */
    private const val UAC2_SAMPLE_RATES_HEX: String =
        "0a0044ac000044ac00000000000080bb000080bb000000000000885801008858010000000000" +
            "00770100007701000000000010b1020010b102000000000000ee020000ee020000000000" +
            "20620500206205000000000000dc050000dc05000000000040c40a0040c40a0000000000" +
            "00b80b0000b80b0000000000"

    /** Real descriptors captured from a USB DAC. */
    private const val UAC2_SAMPLE_DESCRIPTOR_HEX: String =
        "12010002ef020140023325430100010203010902570103010080320904000002" +
            "03000000092100010001224a000705860340000807050503400008080b010201" +
            "00200009040100000101200009240100020a40000008240a0107070000112402" +
            "03010100010203000000000000000c2403040203000a010000001224060a0300" +
            "0000000c0000000c000000000904020000010220000904020102010220001024" +
            "0103000101000000020300000000062402010210070507050803010825010000" +
            "0202000705831104000409040202020102200010240103000101000000020300" +
            "0000000624020103180705070508030108250100000202000705831104000409" +
            "0402030201022000102401030001010000000203000000000624020104200705" +
            "0705080301082501000002020007058311040004090402040201022000102401" +
            "0300010000008002000000000006240201042007050705080301082501000002" +
            "020007058311040004"

class DazzitCoreTests {
    @Test
    fun odoUsesOnlyThePlaybackClockAndSpeakerControls() {
        val path = "rust-core/src/usb/fixtures/odo.hex"
        val file = listOf(java.io.File(path), java.io.File("../$path")).first { it.isFile }
        val info = UsbDescriptors.parseHex(file.readText())
        assertEquals(6, info.clockSourceId)
        assertEquals(0x0600, Uac2Control.getCurrentRateRequest(info).index)
        assertEquals(7, info.featureUnitId)
        assertEquals(listOf(1, 2), info.volumeChannels)
        assertTrue(info.hasHardwareMute)
        assertEquals(listOf(196, 294, 392), info.altSettings.map { it.maxPacketSize })
        assertTrue(info.altSettings.all { it.endpointAddress == 4 && it.feedbackEndpoint == null })
    }

    @Test
    fun probeFollowsPlaybackTerminalPastCaptureClock() {
        val raw = UAC2_SAMPLE_DESCRIPTOR_HEX.replace(
            "08240a01", "08240a0901010000 1124020801020009010000000000000000 08240a01",
        )
        val info = UsbDescriptors.parseHex(raw)
        assertEquals(1, info.clockSourceId)
        assertTrue(info.clockRateWritable)
        assertEquals(0x0101, Uac2Control.getCurrentRateRequest(info).index)
        assertNull(UsbDescriptors.parseHex(raw.replace("0301010001", "030101007f")).clockSourceId)
    }

    private fun fmt96() = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2)

    private fun flac() = TrackSource.LocalFile("/music/a.flac", LocalCodec.FLAC)

    private fun goodFacts() = OutputFacts(
        deviceId = 7,
        deviceType = OutputDeviceType.USB_DAC,
        mixerBehaviorGranted = MixerBehavior.BIT_PERFECT,
        actualFormat = fmt96(),
        effectsActive = false,
        volumeMode = VolumeMode.HARDWARE,
        verification = Verification.VERIFIED,
    )

    private fun testRustAuthority(): app.dazzit.player.core.FidelityAuthority =
        SimulatedRustFidelityAuthority()

    @Test
    fun fidelityEngineRulesMatchTruthModel() {
        // Kotlin fallback MUST NEVER claim BIT_PERFECT (only rust-core/src/fidelity.rs may)
        assertEquals(OutputStatus.IDLE, FidelityEngine.computeConservativeFallback(null))
        assertEquals(OutputStatus.PROCESSING, FidelityEngine.computeConservativeFallback(flac()))
        assertEquals(
            OutputStatus.LOSSY,
            FidelityEngine.computeConservativeFallback(TrackSource.YouTubeMusic("x")),
        )
        assertEquals(
            OutputStatus.LOSSY,
            FidelityEngine.computeConservativeFallback(TrackSource.LocalFile("a.mp3", LocalCodec.MP3)),
        )
        assertEquals(
            OutputStatus.PROCESSING,
            FidelityEngine.computeConservativeFallback(TrackSource.PeerStream("peer-1")),
        )
    }

    @Test
    fun enablingEqDemotesBitPerfectAndFlatEqPreservesIt() {
        val log = mutableListOf<OutputStatus>()
        val player = DazzitCorePlayer(authority = testRustAuthority())
        player.setObserver(object : PlaybackObserver {
            override fun onStateChanged(state: PlaybackState) {}
            override fun onTrackEnded() {}
            override fun onOutputStatusChanged(status: OutputStatus) {
                log.add(status)
            }
            override fun onStreamStats(bufferMs: Int, underruns: Int) {}
            override fun onError(message: String) {}
        })

        player.loadSource(flac(), fmt96())
        player.reportOutputFacts(goodFacts())
        assertEquals(OutputStatus.BIT_PERFECT, player.currentStatus())

        val boost = PeqEngine.parseText("t", "Filter 1: ON PK Fc 1000 Hz Gain 3 dB Q 1")
        player.setEq(boost)
        assertEquals(OutputStatus.PROCESSING, player.currentStatus())

        val flat = PeqEngine.parseText("t", "Filter 1: ON PK Fc 1000 Hz Gain 0 dB Q 1")
        player.setEq(flat)
        assertEquals(OutputStatus.BIT_PERFECT, player.currentStatus())
        assertEquals(
            listOf(OutputStatus.PROCESSING, OutputStatus.BIT_PERFECT, OutputStatus.PROCESSING, OutputStatus.BIT_PERFECT),
            log,
        )
    }

    @Test
    fun biquadAndPeqParseRoundTrip() {
        val preset = PeqEngine.parseText(
            "Test",
            "Preamp: -6.2 dB\nFilter 1: ON LSC Fc 105 Hz Gain 5.0 dB Q 0.70\nFilter 2: ON PK Fc 1000 Hz Gain 6.0 dB Q 1.00\n",
        )
        val roundTrip = PeqEngine.parseText("Test", PeqEngine.toText(preset))
        assertEquals(preset.preampDb, roundTrip.preampDb, 0.01f)
        assertEquals(preset.bands.size, roundTrip.bands.size)

        val f = Biquad.design(FilterKind.PEAKING, 48_000.0, 1000.0, 6.0, 1.0)!!
        assertTrue(abs(f.responseDb(48_000.0, 1000.0) - 6.0) < 0.02)

        val proc = PeqProcessor(PeqEngine.parseText("t", "Filter 1: ON PK Fc 1000 Hz Gain 6 dB Q 1"), 48_000, 1)
        val samples = FloatArray(48_000) { n ->
            (sin(2.0 * PI * 1000.0 * n / 48_000.0) * 0.25).toFloat()
        }
        proc.processInterleaved(samples)
        var peak = 0f
        for (i in 24_000 until 48_000) peak = maxOf(peak, abs(samples[i]))
        val gainDb = 20.0 * log10((peak / 0.25f).toDouble())
        assertTrue("measured $gainDb", abs(gainDb - 6.0) < 0.1)
    }

    @Test(expected = DazzitException.InvalidPreset::class)
    fun peqRejectsGarbage() {
        PeqEngine.parseText("bad", "nothing valid here")
    }

    @Test
    fun renegotiationStateMachineTransitions() {
        val playing = PlaybackState.Playing(1000L, 200_000L)
        val t1 = RenegotiationStateMachine.transition(playing, RenegotiationStateMachine.Event.FormatChange(fmt96()))
        assertTrue(t1.next is PlaybackState.RenegotiatingHardware)
        val t2 = RenegotiationStateMachine.transition(t1.next, RenegotiationStateMachine.Event.HardwareLocked)
        assertTrue(t2.next is PlaybackState.Playing)
    }

    @Test
    fun uac2DescriptorsAndRatesParseAccurately() {
        val info = UsbDescriptors.parseHex(UAC2_SAMPLE_DESCRIPTOR_HEX)
        assertEquals(0x3302, info.vendorId)
        assertEquals(0x4325, info.productId)
        assertEquals(2, info.uacVersion)
        assertTrue(info.clockRateWritable)
        assertTrue(info.hasHardwareVolume)
        assertEquals(listOf(1, 2), info.volumeChannels)
        assertEquals(4, info.altSettings.size)
        assertEquals(2, UsbFormat.selectPcmAlt(info, 24, 2)?.altSetting)
        assertEquals(4, UsbFormat.selectDsdAlt(info, 2)?.altSetting)
        assertNull(UsbFormat.selectPcmAlt(info, 33, 2))

        val rateBytes = UsbDescriptors.hexToBytes(UAC2_SAMPLE_RATES_HEX)
        val ranges = Uac2Control.parseRateRanges(rateBytes)
        val rates = Uac2Control.standardRatesIn(ranges)
        assertEquals(Uac2Control.STANDARD_RATES, rates)
    }

    @Test
    fun pcmPackerAndPacketSizerAreBitExact() {
        val s24 = PcmPacker.justify(0x123456, 24)
        val packed3 = PcmPacker.pack(intArrayOf(s24), 3)!!
        assertEquals(listOf(0x56.toByte(), 0x34.toByte(), 0x12.toByte()), packed3.toList())
        assertEquals(s24, PcmPacker.unpack(packed3, 3)!![0])

        val sizer = PacketSizer(44_100)
        val total = (0 until 8000).sumOf { sizer.nextFrames() }
        assertEquals(44_100, total)
        assertFalse(PacketSizer.maxPacketBytes(768_000, 2, 4) > 776)

        val tone = ToneGen(48_000, 24, 1)
        assertEquals(48_000L + 9_600L, tone.totalFrames())
        assertNotNull(tone.nextFrame())
    }

    @Test
    fun librarySettingsDefaultsAndMigrationMatchSpec() {
        assertEquals("Default", app.dazzit.player.data.LibraryTheme.DEFAULT.title)
        assertEquals(
            app.dazzit.player.data.LibraryTheme.DEFAULT,
            app.dazzit.player.data.LibraryTheme.fromStoredName(null),
        )
        assertEquals(
            app.dazzit.player.data.LibraryTheme.DEFAULT,
            app.dazzit.player.data.LibraryTheme.fromStoredName("FLICK_XMB"),
        )
        assertEquals(
            app.dazzit.player.data.LibraryTheme.CLUSTER,
            app.dazzit.player.data.LibraryTheme.fromStoredName("WATCH_GRID"),
        )
        assertEquals(
            app.dazzit.player.data.LibraryTheme.WALL_3D,
            app.dazzit.player.data.LibraryTheme.fromStoredName("JRIVER_DPAD"),
        )
        assertEquals(
            app.dazzit.player.data.DefaultLibraryStyle.RIGHT_ARC,
            app.dazzit.player.data.DefaultLibraryStyle.fromStoredName(null),
        )
        assertEquals(
            app.dazzit.player.data.DefaultLibraryStyle.RIGHT_ARC,
            app.dazzit.player.data.DefaultLibraryStyle.entries.first(),
        )
        assertEquals("Default", app.dazzit.player.data.DefaultLibraryStyle.RIGHT_ARC.title)
        assertEquals(
            app.dazzit.player.data.DefaultLibraryStyle.POV_HORIZONTAL,
            app.dazzit.player.data.DefaultLibraryStyle.fromStoredName("POV_HORIZONTAL"),
        )
        app.dazzit.player.data.LibraryTheme.entries.forEach {
            assertFalse(it.title.contains("Orbit", ignoreCase = true))
            assertFalse(it.title.contains("JRiver", ignoreCase = true))
            assertFalse(it.subtitle.contains("JRiver", ignoreCase = true))
            assertFalse(it.name.contains("JRIVER", ignoreCase = true))
        }
        app.dazzit.player.data.DefaultLibraryStyle.entries.forEach {
            assertFalse(it.title.contains("Orbit", ignoreCase = true))
        }
    }

    @Test
    fun playerUiFadeDefaultsAndNeverRule() {
        val defaults = app.dazzit.player.data.UserSettings()
        assertEquals(5, defaults.controlsFadeSeconds)
        assertEquals(5, defaults.textFadeSeconds)
        assertEquals(2, defaults.hudFadeSeconds)
        assertTrue(defaults.fadeSeekbar)
        assertTrue(defaults.fadeBottomButtons)
        assertTrue(defaults.fadeTopButtons)
        assertTrue(defaults.fadeActionDock)
        assertEquals("Never", app.dazzit.player.data.formatFadeSeconds(0))
        assertEquals("Never", app.dazzit.player.data.formatFadeSeconds(-3))
        assertEquals("5s", app.dazzit.player.data.formatFadeSeconds(5))
    }

    @Test
    fun playerNavButtonTargetDefaultsToHomeAndRestoresLibrary() {
        val defaults = app.dazzit.player.data.UserSettings()
        assertEquals(app.dazzit.player.data.PlayerNavButtonTarget.HOME, defaults.playerNavButtonTarget)
        assertTrue(defaults.smartTransitions)
        assertTrue(defaults.smartDjVoice)
        assertEquals(
            app.dazzit.player.data.PlayerNavButtonTarget.HOME,
            app.dazzit.player.data.PlayerNavButtonTarget.fromStoredName(null),
        )
        assertEquals(
            app.dazzit.player.data.PlayerNavButtonTarget.LIBRARY,
            app.dazzit.player.data.PlayerNavButtonTarget.fromStoredName("LIBRARY"),
        )
    }

    @Test
    fun libraryBehaviorAndDisplayDefaultsMatchSpec() {
        val defaults = app.dazzit.player.data.UserSettings()
        assertEquals(app.dazzit.player.data.LibraryScrollMode.EXPONENTIAL, defaults.libraryScrollMode)
        assertFalse(defaults.autoPlayOnLibrarySelect)
        assertFalse(defaults.hideStatusBar)

        assertEquals(
            app.dazzit.player.data.LibraryScrollMode.EXPONENTIAL,
            app.dazzit.player.data.LibraryScrollMode.fromStoredName(null),
        )
        assertEquals(
            app.dazzit.player.data.LibraryScrollMode.EXPONENTIAL,
            app.dazzit.player.data.LibraryScrollMode.fromStoredName("UNKNOWN"),
        )
        assertEquals(
            app.dazzit.player.data.LibraryScrollMode.FIXED,
            app.dazzit.player.data.LibraryScrollMode.fromStoredName("FIXED"),
        )
        assertEquals(
            app.dazzit.player.data.LibraryScrollMode.ONE_STEP,
            app.dazzit.player.data.LibraryScrollMode.fromStoredName("ONE_STEP"),
        )
        assertEquals(
            app.dazzit.player.data.LibraryScrollMode.LINEAR,
            app.dazzit.player.data.LibraryScrollMode.fromStoredName("LINEAR"),
        )
        assertNull(app.dazzit.player.data.LibraryScrollMode.EXPONENTIAL.badge)
    }

    @Test
    fun indexingAndAudioScannerRulesMatchSpec() {
        val defaults = app.dazzit.player.data.UserSettings()
        assertEquals(1, defaults.rescanIntervalValue)
        assertEquals(app.dazzit.player.data.RescanIntervalUnit.DAYS, defaults.rescanIntervalUnit)
        assertEquals(
            "Every 1 day",
            app.dazzit.player.data.formatRescanInterval(defaults.rescanIntervalValue, defaults.rescanIntervalUnit),
        )
        assertEquals(
            "Manual only",
            app.dazzit.player.data.formatRescanInterval(0, app.dazzit.player.data.RescanIntervalUnit.HOURS),
        )
        assertEquals(
            "Every 6 hours",
            app.dazzit.player.data.formatRescanInterval(6, app.dazzit.player.data.RescanIntervalUnit.HOURS),
        )
        assertEquals(
            "Every 2 weeks",
            app.dazzit.player.data.formatRescanInterval(2, app.dazzit.player.data.RescanIntervalUnit.WEEKS),
        )
        assertEquals(
            86_400_000L,
            app.dazzit.player.data.rescanIntervalMillis(1, app.dazzit.player.data.RescanIntervalUnit.DAYS),
        )
        assertEquals(
            0L,
            app.dazzit.player.data.rescanIntervalMillis(0, app.dazzit.player.data.RescanIntervalUnit.WEEKS),
        )

        assertTrue(app.dazzit.player.hardware.LibraryScanner.isAudioFile("audio/flac", "track.flac"))
        assertTrue(app.dazzit.player.hardware.LibraryScanner.isAudioFile("application/octet-stream", "album.dsf"))
        assertTrue(app.dazzit.player.hardware.LibraryScanner.isAudioFile(null, "master.wav"))
        assertFalse(app.dazzit.player.hardware.LibraryScanner.isAudioFile("image/jpeg", "cover.jpg"))
        assertFalse(app.dazzit.player.hardware.LibraryScanner.isAudioFile("text/plain", "notes.txt"))
    }

    @Test
    fun smartAudioEngineCapsHomePlaylistsAtThreeAndUsesSmartNaming() {
        val tracks = (1..8).map { i ->
            app.dazzit.player.ui.LibraryTrack(
                id = "track_$i",
                title = if (i % 2 == 0) "Midnight Velvet $i" else "Electric Pulse $i",
                artist = "Artist ${(i % 4) + 1}",
                album = "Album ${(i % 3) + 1}",
                codec = if (i <= 5) LocalCodec.FLAC else LocalCodec.MP3,
                format = AudioFormat(if (i <= 3) 96_000 else 44_100, if (i <= 3) 24 else 16, 2),
                durationMs = 180_000L + i * 20_000L,
                bitrateKbps = if (i <= 5) 2400 else 320,
            )
        }

        val playlists = app.dazzit.player.core.smart.SmartAudioEngine.generateHomePlaylists(tracks)
        assertTrue(playlists.size in 1..3)
        assertEquals(3, playlists.size)

        playlists.forEach { pl ->
            assertFalse(pl.title.contains(Regex("\\bAI\\b")))
            assertFalse(pl.subtitle.contains(Regex("\\bAI\\b")))
            assertTrue(pl.tracks.isNotEmpty())
        }

        val singlePlaylist = app.dazzit.player.core.smart.SmartAudioEngine.generateHomePlaylists(tracks.take(1))
        assertEquals(1, singlePlaylist.size)

        val current = tracks.first()
        val memory = app.dazzit.player.core.smart.SmartSessionMemory().recordPlay(current)
        val picked = app.dazzit.player.core.smart.SmartAudioEngine.pickNextSmartShuffle(
            queue = tracks,
            currentTrack = current,
            memory = memory,
            random = kotlin.random.Random(42),
        )
        assertNotNull(picked)
        assertTrue(picked!!.id != current.id)

        val djSet = app.dazzit.player.core.smart.SmartAudioEngine.buildSmartDjSet(
            pool = tracks,
            currentTrack = current,
            memory = memory,
        )
        assertTrue(djSet.queue.size in 1..4)
        assertFalse(djSet.chapterTitle.contains(Regex("\\bAI\\b")))
        assertFalse(djSet.spokenCue.contains(Regex("\\bAI\\b")))
    }

    @Test
    fun dazzWazzItStatsAndMergeDefaultAreAccurate() {
        assertTrue(DazzitCorePlayer().helloFromCore().contains("Dazz It!"))
        assertTrue(app.dazzit.player.data.UserSettings().mergeListeningStats)

        val flacTrack = app.dazzit.player.ui.LibraryTrack(
            id = "t1",
            title = "Velvet Echoes",
            artist = "Nils Frahm",
            album = "All Melody",
            codec = LocalCodec.FLAC,
            format = AudioFormat(96_000, 24, 2),
            durationMs = 240_000L,
            bitrateKbps = 3100,
        )
        val mp3Track = app.dazzit.player.ui.LibraryTrack(
            id = "t2",
            title = "Night Drive",
            artist = "Kavinsky",
            album = "OutRun",
            codec = LocalCodec.MP3,
            format = AudioFormat(44_100, 16, 2),
            durationMs = 180_000L,
            bitrateKbps = 320,
        )

        var stats = app.dazzit.player.data.ListeningStatsData()
        stats = app.dazzit.player.data.recordPlayStartInStats(stats, flacTrack, 23, "2026-04-01")
        stats = app.dazzit.player.data.recordListeningDurationInStats(stats, flacTrack, 180_000L, "2026-04-01")
        stats = app.dazzit.player.data.recordPlayStartInStats(stats, flacTrack, 23, "2026-04-02")
        stats = app.dazzit.player.data.recordListeningDurationInStats(stats, flacTrack, 120_000L, "2026-04-02")
        stats = app.dazzit.player.data.recordPlayStartInStats(stats, mp3Track, 14, "2026-04-02")
        stats = app.dazzit.player.data.recordListeningDurationInStats(stats, mp3Track, 60_000L, "2026-04-02")

        val summary = app.dazzit.player.data.computeDazzWazzItSummary(stats)
        assertEquals(360_000L, summary.totalListeningMs)
        assertEquals(6, summary.totalMinutes)
        assertEquals("6m", summary.formattedDuration)
        assertEquals(3, summary.totalPlays)
        assertEquals(2, summary.uniqueArtistsCount)
        assertEquals(2, summary.uniqueTracksCount)
        assertEquals(2, summary.activeDaysCount)
        assertEquals(83, summary.losslessPercent)
        assertEquals("Nils Frahm", summary.topArtists.first().artist)
        assertEquals("Velvet Echoes", summary.topTracks.first().title)
        assertEquals("All Melody", summary.topAlbum)
        assertEquals("FLAC", summary.topCodec)
        assertEquals("24-bit, 96 kHz", summary.peakFormatLabel)
        assertEquals(23, summary.peakHour)
        assertEquals("Night Owl", summary.listenerPersona)
    }

    @Test
    fun musicTabRenameSearchAndCustomPlaylistsWorkInCategoryBuilder() {
        assertEquals("Music", app.dazzit.player.ui.components.LibraryCategory.SONGS.label)

        val tracks = listOf(
            app.dazzit.player.ui.LibraryTrack(
                id = "t1",
                title = "Midnight City",
                artist = "M83",
                album = "Hurry Up",
                codec = LocalCodec.FLAC,
                format = AudioFormat(96_000, 24, 2),
                durationMs = 244_000L,
                bitrateKbps = 2900,
            ),
            app.dazzit.player.ui.LibraryTrack(
                id = "t2",
                title = "Dawn Chorus",
                artist = "Thom Yorke",
                album = "Anima",
                codec = LocalCodec.MP3,
                format = AudioFormat(44_100, 16, 2),
                durationMs = 323_000L,
                bitrateKbps = 320,
            ),
        )
        val playlists = listOf(
            app.dazzit.player.data.CustomPlaylist(
                id = "pl_1",
                name = "Late Night Vinyl",
                trackIds = listOf("t2", "t1"),
            ),
        )

        val (_, filteredSongs) = app.dazzit.player.ui.components.buildCategoryItems(
            queue = tracks,
            category = app.dazzit.player.ui.components.LibraryCategory.SONGS,
            sortDescending = false,
            customPlaylists = playlists,
            query = "midnight",
        )
        assertEquals(1, filteredSongs.size)
        assertEquals("Midnight City", filteredSongs.first().title)

        val (_, albumItems) = app.dazzit.player.ui.components.buildCategoryItems(
            queue = tracks,
            category = app.dazzit.player.ui.components.LibraryCategory.ALBUMS,
            sortDescending = false,
            customPlaylists = playlists,
        )
        assertEquals(2, albumItems.size)
        assertEquals(1, albumItems.first().tracks.size)

        val (_, playlistItems) = app.dazzit.player.ui.components.buildCategoryItems(
            queue = tracks,
            category = app.dazzit.player.ui.components.LibraryCategory.PLAYLISTS,
            sortDescending = false,
            customPlaylists = playlists,
            query = "vinyl",
        )
        assertEquals(1, playlistItems.size)
        assertEquals("pl_1", playlistItems.first().customPlaylistId)
        assertEquals(listOf("t2", "t1"), playlistItems.first().tracks.map { it.id })

        // A local folder playlist must survive every Home mode, including Online.
        for (mode in app.dazzit.player.data.HomeFeedMode.entries) {
            for (source in app.dazzit.player.data.LibrarySourceFilter.entries) {
                val saved = app.dazzit.player.ui.components.buildCategoryItems(
                    queue = tracks,
                    category = app.dazzit.player.ui.components.LibraryCategory.PLAYLISTS,
                    sortDescending = false,
                    customPlaylists = playlists,
                    homeFeedMode = mode,
                    sourceFilter = source,
                ).second.filter { it.customPlaylistId == "pl_1" }
                val visible = source == app.dazzit.player.data.LibrarySourceFilter.LOCAL ||
                    source == app.dazzit.player.data.LibrarySourceFilter.ALL
                assertEquals("$mode / $source", if (visible) 1 else 0, saved.size)
                if (visible) assertEquals(listOf("t2", "t1"), saved.single().tracks.map { it.id })
            }
        }
    }

    @Test
    fun lyricsResolverParsesSyncedMultiTagAndPlainLyrics() {
        val rawSynced = """
            [ar:Test Artist]
            [offset:500]
            [00:05.00][00:15.50]Chorus line
            [00:10.000]Second verse
        """.trimIndent()
        val parsed = app.dazzit.player.hardware.LyricsResolver.parseLyricsText(rawSynced, "LRC")
        assertNotNull(parsed)
        assertTrue(parsed!!.isSynced)
        assertEquals("LRC", parsed.sourceLabel)
        assertEquals(3, parsed.lines.size)
        assertEquals(4_500L, parsed.lines[0].timeMs)
        assertEquals(9_500L, parsed.lines[1].timeMs)
        assertEquals(15_000L, parsed.lines[2].timeMs)
        assertEquals(0, app.dazzit.player.hardware.LyricsResolver.activeLineIndex(parsed, 5_000L))
        assertEquals(1, app.dazzit.player.hardware.LyricsResolver.activeLineIndex(parsed, 9_500L))
        assertEquals(2, app.dazzit.player.hardware.LyricsResolver.activeLineIndex(parsed, 16_000L))

        val plain = app.dazzit.player.hardware.LyricsResolver.parseLyricsText("Line one\nLine two", "Embedded")
        assertNotNull(plain)
        assertFalse(plain!!.isSynced)
        assertEquals(-1, app.dazzit.player.hardware.LyricsResolver.activeLineIndex(plain, 1_000L))
    }

    @Test
    fun peqSupportsNonPeakingFilterKindsWithQFactor() {
        val notch = Biquad.design(FilterKind.NOTCH, 48_000.0, 1000.0, 0.0, 4.0)
        assertNotNull(notch)
        assertTrue(notch!!.responseDb(48_000.0, 1000.0) < -30.0)

        val lpq = Biquad.design(FilterKind.LOW_PASS, 48_000.0, 2000.0, 0.0, 0.707)
        assertNotNull(lpq)
        assertTrue(lpq!!.responseDb(48_000.0, 10_000.0) < -20.0)
    }

    @Test
    fun animationSettingsAndMotionConfigRules() {
        val defaults = app.dazzit.player.data.UserSettings()
        assertTrue(defaults.animationsEnabled)
        assertEquals(1.0f, defaults.animationSpeed, 0.001f)

        val normal = app.dazzit.player.ui.theme.DazzitMotionConfig(enabled = true, speed = 1.0f)
        assertEquals(300, normal.duration(300))
        assertEquals("1.0×", app.dazzit.player.ui.theme.formatAnimationSpeed(true, 1.0f))
        assertEquals("1.25×", app.dazzit.player.ui.theme.formatAnimationSpeed(true, 1.25f))

        val fast = app.dazzit.player.ui.theme.DazzitMotionConfig(enabled = true, speed = 2.0f)
        assertEquals(150, fast.duration(300))

        val slow = app.dazzit.player.ui.theme.DazzitMotionConfig(enabled = true, speed = 0.5f)
        assertEquals(600, slow.duration(300))

        val clamped = app.dazzit.player.ui.theme.DazzitMotionConfig(enabled = true, speed = 9.0f)
        assertEquals(2.0f, clamped.clampedSpeed, 0.001f)

        val disabled = app.dazzit.player.ui.theme.DazzitMotionConfig(enabled = false, speed = 1.5f)
        assertEquals(0, disabled.duration(300))
        assertEquals("Off", app.dazzit.player.ui.theme.formatAnimationSpeed(false, 1.5f))
        assertEquals(androidx.compose.animation.EnterTransition.None, disabled.tabEnter())
        assertEquals(androidx.compose.animation.ExitTransition.None, disabled.tabExit())
        assertEquals(androidx.compose.animation.EnterTransition.None, disabled.pushEnter())
        assertEquals(androidx.compose.animation.ExitTransition.None, disabled.sheetDownExit())
    }

    @Test
    fun libraryUiConfigsDefaultsAndClampingMaintainValidBounds() {
        val defaults = app.dazzit.player.data.UserSettings()
        assertEquals(app.dazzit.player.data.DefaultLibraryStyle.RIGHT_ARC, defaults.defaultLibraryStyle)
        assertEquals(app.dazzit.player.data.PlayerUiStyle.DEFAULT, defaults.playerUiStyle)
        assertFalse(defaults.firstTapInstaPlay)
        assertFalse(defaults.performanceTelemetryEnabled)
        assertEquals(app.dazzit.player.data.ArcLibraryConfig(), defaults.arcConfig)
        assertEquals(app.dazzit.player.data.Wall3DConfig(), defaults.wall3DConfig)
        assertEquals(app.dazzit.player.data.CoverFlowConfig(), defaults.coverFlowConfig)
        assertTrue(defaults.doorFlipConfig.cameraShake)
        assertTrue(defaults.doorFlipConfig.continuousScroll)
        assertFalse(defaults.wall3DConfig.cameraShake)
        assertTrue(defaults.wall3DConfig.showDetailsPanel)
        assertTrue(defaults.wall3DConfig.showFloorReflection)
        assertEquals(3, defaults.wall3DConfig.rows)
        assertEquals(6, defaults.wall3DConfig.columns)
        assertEquals(1.28f, defaults.wall3DConfig.tileSpacing, 0.001f)
        assertEquals(0.68f, defaults.arcConfig.swipeSensitivity, 0.001f)
        assertEquals(0.68f, defaults.cardDeckConfig.throwSensitivity, 0.001f)
        assertEquals(0.68f, defaults.clusterConfig.swipeSensitivity, 0.001f)
        assertEquals(0.68f, defaults.doorFlipConfig.swipeSensitivity, 0.001f)
        assertEquals(0.68f, defaults.wall3DConfig.swipeSensitivity, 0.001f)
        assertEquals(0.68f, defaults.coverFlowConfig.swipeSensitivity, 0.001f)
        assertTrue(defaults.clusterConfig.zoomEnabled)

        val clampedArc = app.dazzit.player.data.ArcLibraryConfig(
            curvature = 10f,
            offsetXDp = -200f,
            offsetYDp = 200f,
            horizontalReach = 0.05f,
            verticalSpacing = 5.0f,
            cardScale = 0.1f,
            cardWidthDp = 999f,
            cardLengthDp = 12f,
            focusScale = 5.0f,
            focusDepthDp = -5f,
            swipeSensitivity = 9.0f,
        ).clamped()
        assertEquals(2.2f, clampedArc.curvature, 0.001f)
        assertEquals(-80f, clampedArc.offsetXDp, 0.001f)
        assertEquals(80f, clampedArc.offsetYDp, 0.001f)
        assertEquals(0.45f, clampedArc.horizontalReach, 0.001f)
        assertEquals(1.75f, clampedArc.verticalSpacing, 0.001f)
        assertEquals(0.65f, clampedArc.cardScale, 0.001f)
        assertEquals(380f, clampedArc.cardWidthDp, 0.001f)
        assertEquals(80f, clampedArc.cardLengthDp, 0.001f)
        assertEquals(1.45f, clampedArc.focusScale, 0.001f)
        assertEquals(0f, clampedArc.focusDepthDp, 0.001f)
        assertEquals(1.80f, clampedArc.swipeSensitivity, 0.001f)

        val clampedDeck = app.dazzit.player.data.CardDeckConfig(
            stackLayers = 99,
            throwSensitivity = 0.01f,
        ).clamped()
        assertEquals(14, clampedDeck.stackLayers)
        assertEquals(0.25f, clampedDeck.throwSensitivity, 0.001f)

        val clampedCluster = app.dazzit.player.data.ClusterConfig(
            zoomEnabled = false,
            minZoom = 2.0f,
            maxZoom = 0.5f,
            swipeSensitivity = 0.01f,
        ).clamped()
        assertFalse(clampedCluster.zoomEnabled)
        assertTrue(clampedCluster.minZoom < clampedCluster.maxZoom)
        assertEquals(1.0f, clampedCluster.minZoom, 0.001f)
        assertTrue(clampedCluster.maxZoom >= clampedCluster.minZoom + 0.15f)
        assertEquals(0.25f, clampedCluster.swipeSensitivity, 0.001f)

        val clampedDoor = app.dazzit.player.data.DoorFlipConfig(
            hallwayDepth = 12,
            doorWeight = 9f,
            shakeIntensity = 0f,
            continuousScroll = false,
            swipeSensitivity = 4.0f,
        ).clamped()
        assertEquals(7, clampedDoor.hallwayDepth)
        assertEquals(2.0f, clampedDoor.doorWeight, 0.001f)
        assertEquals(0.2f, clampedDoor.shakeIntensity, 0.001f)
        assertFalse(clampedDoor.continuousScroll)
        assertEquals(1.80f, clampedDoor.swipeSensitivity, 0.001f)

        val clampedWall = app.dazzit.player.data.Wall3DConfig(
            rows = 99,
            columns = 1,
            tileSpacing = 5.0f,
            minZoom = 3.0f,
            maxZoom = 0.4f,
            swipeSensitivity = 0.1f,
        ).clamped()
        assertEquals(8, clampedWall.rows)
        assertEquals(2, clampedWall.columns)
        assertEquals(1.85f, clampedWall.tileSpacing, 0.001f)
        assertTrue(clampedWall.minZoom < clampedWall.maxZoom)
        assertEquals(1.0f, clampedWall.minZoom, 0.001f)
        assertTrue(clampedWall.maxZoom >= clampedWall.minZoom + 0.15f)
        assertEquals(0.25f, clampedWall.swipeSensitivity, 0.001f)

        val clampedCoverFlow = app.dazzit.player.data.CoverFlowConfig(
            coverSizeDp = 999f,
            sideTiltDeg = 5f,
            sideSpacing = 3.0f,
            reflectionAlpha = 2.0f,
            swipeSensitivity = 3.0f,
        ).clamped()
        assertEquals(340f, clampedCoverFlow.coverSizeDp, 0.001f)
        assertEquals(20f, clampedCoverFlow.sideTiltDeg, 0.001f)
        assertEquals(1.55f, clampedCoverFlow.sideSpacing, 0.001f)
        assertEquals(0.70f, clampedCoverFlow.reflectionAlpha, 0.001f)
        assertEquals(1.80f, clampedCoverFlow.swipeSensitivity, 0.001f)
    }

    @Test
    fun spatialLayoutsAreFiniteAndProduceUniqueSlots() {
        val hexCoords = app.dazzit.player.ui.screens.buildHexSpiralCoords(37)
        assertEquals(37, hexCoords.size)
        assertEquals(0 to 0, hexCoords.first())
        assertEquals(37, hexCoords.toSet().size)

        val largeHexCoords = app.dazzit.player.ui.screens.buildHexSpiralCoords(350)
        assertEquals(350, largeHexCoords.size)
        assertEquals(350, largeHexCoords.toSet().size)
        assertTrue(app.dazzit.player.ui.screens.buildHexSpiralCoords(0).isEmpty())

        val (cols, rows) = app.dazzit.player.ui.screens.computeFiniteGridDimensions(totalItems = 25, columns = 8)
        assertEquals(8, cols)
        assertEquals(4, rows)
        assertTrue(cols * rows >= 25)

        val (clampedCols, clampedRows) = app.dazzit.player.ui.screens.computeFiniteGridDimensions(totalItems = 5, columns = 10)
        assertEquals(5, clampedCols)
        assertEquals(1, clampedRows)

        val wallGrid = app.dazzit.player.ui.screens.computeWall3DGrid(
            totalItems = 20,
            configuredColumns = 6,
        )
        assertEquals(20, wallGrid.visibleCount)
        assertEquals(4, wallGrid.rows)
        assertEquals(6, wallGrid.columns)

        val sparseWall = app.dazzit.player.ui.screens.computeWall3DGrid(
            totalItems = 5,
            configuredColumns = 6,
        )
        assertEquals(5, sparseWall.visibleCount)
        assertEquals(1, sparseWall.rows)
        assertEquals(5, sparseWall.columns)
    }

    @Test
    fun adaptiveScreenClassificationCoversMiniDapLandscapeAndTablets() {
        assertEquals(
            app.dazzit.player.ui.theme.DazzitScreenClass.MICRO_COMPACT,
            app.dazzit.player.ui.theme.classifyScreenSize(
                androidx.compose.ui.unit.Dp(320f),
                androidx.compose.ui.unit.Dp(240f),
            ),
        )
        assertEquals(
            app.dazzit.player.ui.theme.DazzitScreenClass.COMPACT_PORTRAIT,
            app.dazzit.player.ui.theme.classifyScreenSize(
                androidx.compose.ui.unit.Dp(390f),
                androidx.compose.ui.unit.Dp(844f),
            ),
        )
        assertEquals(
            app.dazzit.player.ui.theme.DazzitScreenClass.COMPACT_LANDSCAPE,
            app.dazzit.player.ui.theme.classifyScreenSize(
                androidx.compose.ui.unit.Dp(780f),
                androidx.compose.ui.unit.Dp(360f),
            ),
        )
        assertEquals(
            app.dazzit.player.ui.theme.DazzitScreenClass.EXPANDED_TABLET,
            app.dazzit.player.ui.theme.classifyScreenSize(
                androidx.compose.ui.unit.Dp(1200f),
                androidx.compose.ui.unit.Dp(750f),
            ),
        )
    }

    @Test
    fun performanceTelemetryRanksLaggiestLocationsFirstAndFormatsReport() {
        val telemetry = app.dazzit.player.data.PerformanceTelemetry
        telemetry.reset()
        telemetry.setEnabled(true)
        telemetry.setScreenProfile("Tablet (1200×750dp)")
        telemetry.setActiveLocation("Library: 3D Wall")
        repeat(15) {
            telemetry.recordFrame(location = "Library: 3D Wall", totalMs = 28.5f, layoutMs = 6.2f, drawMs = 15.1f)
            telemetry.recordFrame(location = "Library: Cover Flow", totalMs = 9.2f, layoutMs = 1.4f, drawMs = 3.8f)
        }
        telemetry.recordOperation("Library Scan", 42.5f)
        telemetry.refreshMemoryAndEmit()

        val snap = telemetry.snapshot.value
        assertEquals(2, snap.locations.size)
        assertEquals("Library: 3D Wall", snap.locations.first().location)
        assertEquals("Library: Cover Flow", snap.locations.last().location)
        assertEquals("Library: 3D Wall", snap.worstLocation?.location)
        assertTrue(snap.operations.any { it.feature == "Library Scan" })
        val report = telemetry.formatReport(snap)
        assertTrue(report.contains("Top frame overrun score: Library: 3D Wall"))
        assertFalse(report.contains("Primary Bottleneck"))
        assertTrue(report.contains("Tablet (1200×750dp)"))
        telemetry.reset()
    }

    @Test
    fun wall3DSkewDefaultsAndClampingHonorBounds() {
        val def = app.dazzit.player.data.Wall3DConfig()
        assertEquals(0f, def.restingSkewDeg, 0.001f)
        assertEquals(1.15f, def.skewIntensity, 0.001f)

        val clamped = app.dazzit.player.data.Wall3DConfig(
            restingSkewDeg = 55f,
            skewIntensity = 4.2f,
        ).clamped()
        assertEquals(32f, clamped.restingSkewDeg, 0.001f)
        assertEquals(1.8f, clamped.skewIntensity, 0.001f)
    }

    @Test
    fun startupPageAndPersistenceSettingsDefaultsAreValid() {
        val defaults = app.dazzit.player.data.UserSettings()
        assertEquals(app.dazzit.player.data.StartupPageMode.LAST_OPENED, defaults.startupPageMode)
        assertEquals("HOME", defaults.lastNavTab)
        assertEquals(
            app.dazzit.player.data.SettingsCategory.PLAYER_UI,
            defaults.lastSettingsCategory,
        )
        assertEquals(
            app.dazzit.player.data.StartupPageMode.LIBRARY,
            app.dazzit.player.data.StartupPageMode.fromStoredName("LIBRARY"),
        )
        assertEquals(
            app.dazzit.player.data.StartupPageMode.LAST_OPENED,
            app.dazzit.player.data.StartupPageMode.fromStoredName("INVALID"),
        )
    }

    @Test
    fun lyricsAndUiSoundSettingsDefaultsAndLookupsAreConsistent() {
        val settings = app.dazzit.player.data.UserSettings()
        assertTrue(settings.darkTheme)
        assertFalse(settings.uiSoundsEnabled)
        assertEquals(app.dazzit.player.data.UiSoundPreset.DECK_CLICK, settings.uiSoundPreset)
        assertTrue(settings.showBottomLyricsCaption)
        assertTrue(settings.lyricsCanvasBackdrop)
        assertTrue(settings.onlineLyricsEnabled)
        assertEquals(
            app.dazzit.player.data.LyricsAnimationStyle.SPOTLIGHT,
            settings.lyricsAnimationStyle,
        )

        assertEquals(
            app.dazzit.player.data.UiSoundPreset.ROTARY_CLICK,
            app.dazzit.player.data.UiSoundPreset.fromStoredName("ROTARY_CLICK"),
        )
        assertEquals(
            app.dazzit.player.data.UiSoundPreset.DECK_CLICK,
            app.dazzit.player.data.UiSoundPreset.fromStoredName("UNKNOWN"),
        )
        assertEquals(
            app.dazzit.player.data.LyricsAnimationStyle.SPOTLIGHT,
            app.dazzit.player.data.LyricsAnimationStyle.fromStoredName("CINETYPE_FLOAT"),
        )
    }

    @Test
    fun lyricsResolverParsesElrcSrtTtmlYrcAndComputesProgress() {
        val resolver = app.dazzit.player.hardware.LyricsResolver

        // Enhanced LRC (ELRC) word tags + offset
        val elrc = """
            [ti:Neon Skyline]
            [offset:500]
            [00:10.50]<00:10.50>Silver <00:11.00>lights <00:11.60>glow
            [00:14.50]Second line
        """.trimIndent()
        val parsedElrc = resolver.parseLyricsText(elrc, "ELRC")
        assertNotNull(parsedElrc)
        assertTrue(parsedElrc!!.isSynced)
        assertTrue(parsedElrc.isWordSynced)
        assertEquals(10_000L, parsedElrc.lines[0].timeMs)
        assertEquals("Silver lights glow", parsedElrc.lines[0].text)
        assertEquals(3, parsedElrc.lines[0].words.size)
        assertEquals(10_000L, parsedElrc.lines[0].words[0].timeMs)
        assertEquals(10_500L, parsedElrc.lines[0].words[1].timeMs)
        assertEquals(0, resolver.activeLineIndex(parsedElrc, 10_800L))
        assertEquals(0.5f, resolver.lineProgressFraction(parsedElrc.lines[0], 14_000L, 12_000L), 0.01f)

        // SRT
        val srt = """
            1
            00:00:02,500 --> 00:00:05,000
            <i>Opening verse</i>
        """.trimIndent()
        val parsedSrt = resolver.parseLyricsText(srt, "SRT")
        assertNotNull(parsedSrt)
        assertTrue(parsedSrt!!.isSynced)
        assertEquals(2_500L, parsedSrt.lines.first().timeMs)
        assertEquals(5_000L, parsedSrt.lines.first().endMs)
        assertEquals("Opening verse", parsedSrt.lines.first().text)

        // TTML
        val ttml = """
            <tt><body><div>
              <p begin="0:03.5" end="7.2s">Crystal &amp; rain</p>
            </div></body></tt>
        """.trimIndent()
        val parsedTtml = resolver.parseLyricsText(ttml, "TTML")
        assertNotNull(parsedTtml)
        assertTrue(parsedTtml!!.isSynced)
        assertEquals(3_500L, parsedTtml.lines.first().timeMs)
        assertEquals(7_200L, parsedTtml.lines.first().endMs)
        assertEquals("Crystal & rain", parsedTtml.lines.first().text)

        // NetEase YRC
        val yrc = "[1200,1500](1200,500,0)Hello (1700,800,0)world"
        val parsedYrc = resolver.parseLyricsText(yrc, "NetEase")
        assertNotNull(parsedYrc)
        assertTrue(parsedYrc!!.isSynced)
        assertTrue(parsedYrc.isWordSynced)
        assertEquals(2, parsedYrc.lines.first().words.size)
        assertEquals("Hello world", parsedYrc.lines.first().text)
    }

    @Test
    fun peqSoftLimiterProtectsAboveZeroDbfsWhilePreservingBelowKnee() {
        assertEquals(0.5f, PeqProcessor.softLimitSample(0.5f), 0.0001f)
        assertEquals(-0.98f, PeqProcessor.softLimitSample(-0.98f), 0.0001f)
        val hotPos = PeqProcessor.softLimitSample(2.5f)
        val hotNeg = PeqProcessor.softLimitSample(-3.2f)
        assertTrue("Expected positive peak bounded < 1.0f, got $hotPos", hotPos in 0.98f..0.9999f)
        assertTrue("Expected negative peak bounded > -1.0f, got $hotNeg", hotNeg in -0.9999f..-0.98f)
        assertEquals(0f, PeqProcessor.softLimitSample(Float.NaN), 0.0001f)
    }

    @Test
    fun tierAFidelityAndDeviceEqDefaultsAreAccurate() {
        val defaults = app.dazzit.player.data.UserSettings()
        assertFalse(defaults.autoSwitchEqByDevice)
        assertFalse(defaults.graphicEqEnabled)
        assertFalse(defaults.toneEnabled)
        assertTrue(defaults.tierABitPerfectEnabled)
        assertTrue(defaults.deviceEqBindings.isEmpty())

        val core = DazzitCorePlayer(authority = testRustAuthority())
        core.loadSource(flac(), fmt96())
        core.reportOutputFacts(goodFacts().copy(volumeMode = VolumeMode.SOFTWARE))
        assertEquals(OutputStatus.PROCESSING, core.currentStatus())
        core.reportOutputFacts(goodFacts())
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())
    }

    @Test
    fun tpdfDitherQuantizes16And24BitWithZeroDcBiasAndBoundedAmplitude() {
        val dither = TpdfDitherState()
        var sum = 0.0
        val samples = 4096
        for (i in 0 until samples) {
            val n = dither.nextTriangularLsb()
            assertTrue("Expected TPDF sample in (-1, 1), got $n", n > -1.0f && n < 1.0f)
            sum += n
        }
        val mean = (sum / samples).toFloat()
        assertTrue("Expected near-zero DC bias, got $mean", abs(mean) < 0.05f)

        val silence = FloatArray(128) { 0.0f }
        val states16 = PcmDither.buildChannelStates(2)
        val bytes16 = ByteArray(silence.size * 2)
        val written16 = PcmDither.floatToPcm16LeWithTpdf(silence, silence.size, 2, states16, bytes16)
        assertEquals(silence.size * 2, written16)
        for (i in 0 until silence.size) {
            val lo = bytes16[i * 2].toInt() and 0xFF
            val hi = bytes16[i * 2 + 1].toInt()
            val s = (hi shl 8) or lo
            assertTrue("Silent 16-bit dithered sample out of [-1, 1]: $s", s in -1..1)
        }

        val fullScale = floatArrayOf(1.0f, -1.0f, 0.0f, 0.5f)
        val states24 = PcmDither.buildChannelStates(2)
        val bytes24 = ByteArray(fullScale.size * 3)
        val written24 = PcmDither.floatToPcm24PackedLeWithTpdf(fullScale, fullScale.size, 2, states24, bytes24)
        assertEquals(fullScale.size * 3, written24)

        assertNull(PcmDither.resolveTargetBitDepth(DitherMode.AUTO, 24, dspActive = false))
        assertEquals(16, PcmDither.resolveTargetBitDepth(DitherMode.AUTO, 16, dspActive = true))
        assertEquals(24, PcmDither.resolveTargetBitDepth(DitherMode.AUTO, 24, dspActive = true))
        assertEquals(16, PcmDither.resolveTargetBitDepth(DitherMode.TPDF_16BIT, 24, dspActive = false))
        assertEquals(24, PcmDither.resolveTargetBitDepth(DitherMode.TPDF_24BIT, 16, dspActive = false))
    }

    @Test
    fun dspChainComposerCombinesPeqGraphicEqAndToneAndPreservesFidelityTruth() {
        assertTrue(PeqEngine.builtInPresets.isEmpty())
        assertTrue(DspToneAndGraphicState.GRAPHIC_PRESETS.isEmpty())
        val flatPeq = PeqEngine.flatDefault()
        val offExtras = DspToneAndGraphicState(
            graphicEqEnabled = false,
            toneEnabled = false,
            ditherMode = DitherMode.OFF,
        )
        assertFalse(DspChainComposer.changesAudio(false, flatPeq, offExtras))
        assertNull(DspChainComposer.composeEffectivePreset(false, flatPeq, offExtras))

        val graphicBands = MutableList(10) { 0f }.apply { this[5] = 4.0f } // 1 kHz +4 dB
        val graphicOn = offExtras.copy(graphicEqEnabled = true, graphicEqBandsDb = graphicBands)
        assertTrue(DspChainComposer.changesAudio(false, flatPeq, graphicOn))
        val composedGraphic = DspChainComposer.composeEffectivePreset(false, flatPeq, graphicOn)
        assertNotNull(composedGraphic)
        val db1k = PeqEngine.responseDb(composedGraphic!!, 48_000, 1000f)
        assertEquals(4.0f, db1k, 0.35f)

        val toneOn = offExtras.copy(toneEnabled = true, bassDb = 3.5f, trebleDb = -2.5f)
        assertTrue(DspChainComposer.changesAudio(false, flatPeq, toneOn))
        val composedTone = DspChainComposer.composeEffectivePreset(false, flatPeq, toneOn)!!
        assertTrue(PeqEngine.responseDb(composedTone, 48_000, 35f) > 2.0f)
        assertTrue(PeqEngine.responseDb(composedTone, 48_000, 16_000f) < -1.5f)

        val core = DazzitCorePlayer(authority = testRustAuthority())
        core.loadSource(flac(), fmt96())
        core.reportOutputFacts(goodFacts())
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())
        core.setDitherActive(true)
        assertEquals(OutputStatus.PROCESSING, core.currentStatus())
        core.setDitherActive(false)
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())
    }

    @Test
    fun peqParserHandlesGluedUnitsAndPowerampStyleApoText() {
        val apo = """
            Preamp: -3.5dB
            Filter 1: ON PK Fc 1000Hz Gain 2.5dB Q 1.41
            Filter 2: ON LSC Fc 105Hz Gain 3.0dB Q 0.71
        """.trimIndent()
        val parsed = PeqEngine.parseText("GluedUnits", apo)
        assertEquals(-3.5f, parsed.preampDb, 0.01f)
        assertEquals(2, parsed.bands.size)
        assertEquals(1000f, parsed.bands[0].freqHz, 0.01f)
        assertEquals(2.5f, parsed.bands[0].gainDb, 0.01f)
        assertEquals(FilterKind.LOW_SHELF, parsed.bands[1].kind)
    }

    @Test
    fun uac2HardwareVolumeAndMuteRequestsMatchSampleDacFeatureUnitAndSpec() {
        val info = UsbDescriptors.parseHex(UAC2_SAMPLE_DESCRIPTOR_HEX)
        assertTrue(info.hasHardwareVolume)
        assertFalse(info.hasHardwareMute)
        assertNotNull(info.featureUnitId)
        assertEquals(listOf(1, 2), Uac2Control.effectiveVolumeChannels(info))

        val fu = info.featureUnitId!!
        val expectedIndex = (fu shl 8) or info.audioControlInterface
        val rangeReq = Uac2Control.getVolumeRangeRequest(info, channel = 1, length = 2)
        assertEquals(0xA1, rangeReq.requestType)
        assertEquals(0x02, rangeReq.request)
        assertEquals((0x02 shl 8) or 1, rangeReq.value)
        assertEquals(expectedIndex, rangeReq.index)

        // 1 subrange: min=-32512 (-127.0 dB), max=0 (0.0 dB), res=128 (0.5 dB)
        val rangeHeader = byteArrayOf(0x01, 0x00)
        assertEquals(8, Uac2Control.volumeRangeResponseLength(rangeHeader))
        val rangeBytes = byteArrayOf(
            0x01, 0x00,
            0x00, 0x81.toByte(),
            0x00, 0x00,
            0x80.toByte(), 0x00,
        )
        val parsedRanges = Uac2Control.parseVolumeRanges(rangeBytes)
        assertEquals(1, parsedRanges.size)
        val range = parsedRanges.first()
        assertEquals(-127.0f, range.minDb, 0.01f)
        assertEquals(0.0f, range.maxDb, 0.01f)
        assertEquals(0.5f, range.stepDb, 0.001f)

        val setVols = Uac2Control.setVolumeDbRequests(info, gainDb = -12.3f, range = range)
        assertEquals(2, setVols.size)
        assertEquals((0x02 shl 8) or 1, setVols[0].first.value)
        assertEquals((0x02 shl 8) or 2, setVols[1].first.value)
        // -12.3 dB snaps to -12.5 dB (-3200 in Q8.8 = 0xF380)
        assertEquals(-12.5f, Uac2Control.parseVolumeDb(setVols[0].second), 0.01f)

        val muteCapable = info.copy(hasHardwareMute = true)
        val setMutes = Uac2Control.setMuteRequests(muteCapable, muted = true)
        assertEquals(1, setMutes.size)
        assertEquals(0x21, setMutes[0].first.requestType)
        assertEquals(0x01 shl 8, setMutes[0].first.value)
        assertEquals(1, setMutes[0].second[0].toInt())
    }

    @Test
    fun usbPcmStreamPlannerStreamsRingBufferWithFeedbackPacingAndClamping() {
        val ring = UsbPcmRingBufferSource(channels = 2)
        val totalFrames = 2_000
        val interleaved = IntArray(totalFrames * 2) { idx ->
            if (idx % 2 == 0) 0x12345600 else -0x12345600
        }
        ring.pushInterleaved(interleaved)
        ring.markEof()

        val params = UsbStreamParams(
            rate = 96_000,
            channels = 2,
            slotBytes = 3,
            slots = 2,
            packetsPerUrb = 8,
            maxPacket = 84, // 14 frames/packet max (6 bytes/frame)
        )

        var maxObservedPacketBytes = 0
        val pendingSlots = ArrayDeque<Int>()
        var reapTicks = 0
        val transport = object : UsbIsoTransport {
            override fun submit(slot: Int, packetLengths: IntArray, data: ByteArray) {
                for (len in packetLengths) {
                    if (len > maxObservedPacketBytes) maxObservedPacketBytes = len
                    assertTrue("Packet exceeded maxPacket: $len > ${params.maxPacket}", len <= params.maxPacket)
                }
                pendingSlots.addLast(slot)
            }

            override fun reap(): UsbIsoCompletion {
                reapTicks++
                if (reapTicks == 2) {
                    // Feedback above nominal (e.g. 98 kHz -> 12.25 frames/microframe in Q16.16)
                    return UsbIsoCompletion.Feedback(q16 = (12L shl 16) + (1L shl 14))
                }
                if (reapTicks == 4) {
                    // Extreme feedback requesting > maxFrames: planner must clamp safely
                    return UsbIsoCompletion.Feedback(q16 = 30L shl 16)
                }
                val slot = pendingSlots.removeFirst()
                return UsbIsoCompletion.Data(slot = slot, packetErrors = 0)
            }
        }

        val stats = UsbPcmStreamPlanner.runStream(transport, params, ring)
        assertEquals(totalFrames.toLong(), stats.framesSent)
        assertEquals(totalFrames.toLong() * 2L * 3L, stats.bytesSent)
        assertEquals(0L, stats.packetErrors)
        assertEquals(2L, stats.feedbackCount)
        assertTrue(stats.urbsSubmitted > 0)
        assertEquals(stats.urbsSubmitted, stats.urbsCompleted)
        assertTrue(maxObservedPacketBytes in 6..params.maxPacket)
    }

    @Test
    fun gaplessPolicyAndCorePlayerRenegotiationFollowBriefTransitionRules() {
        val f44 = AudioFormat(44_100, 16, 2)
        val f96 = AudioFormat(96_000, 24, 2)
        val f96Mono = AudioFormat(96_000, 24, 1)

        assertEquals(TrackTransitionPlan.GAPLESS_SAME_FORMAT, GaplessPolicy.planTransition(f44, AudioFormat(44_100, 16, 2)))
        assertEquals(TrackTransitionPlan.RENEGOTIATE_FORMAT, GaplessPolicy.planTransition(f44, f96))
        assertEquals(TrackTransitionPlan.RENEGOTIATE_FORMAT, GaplessPolicy.planTransition(f96, f96Mono))
        assertEquals(TrackTransitionPlan.STOP, GaplessPolicy.planTransition(f44, null))
        assertTrue(GaplessPolicy.canStreamGaplessly(f96, AudioFormat(96_000, 24, 2)))
        assertFalse(GaplessPolicy.canStreamGaplessly(f44, f96))

        val events = mutableListOf<PlaybackState>()
        val statuses = mutableListOf<OutputStatus>()
        val core = DazzitCorePlayer(authority = testRustAuthority())
        core.setObserver(object : PlaybackObserver {
            override fun onStateChanged(state: PlaybackState) { events += state }
            override fun onTrackEnded() = Unit
            override fun onOutputStatusChanged(status: OutputStatus) { statuses += status }
            override fun onStreamStats(bufferMs: Int, underruns: Int) = Unit
            override fun onError(message: String) = Unit
        })

        core.loadSource(flac(), f44)
        core.reportOutputFacts(goodFacts().copy(actualFormat = f44))
        core.updatePlaybackState(PlaybackState.Playing(1000L, 5000L))
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())

        val begin = core.beginFormatRenegotiation(f96)
        assertEquals(PlaybackState.RenegotiatingHardware(f96), begin.next)
        assertTrue(core.currentPlaybackState() is PlaybackState.RenegotiatingHardware)

        core.loadSource(flac(), f96)
        val lock = core.completeHardwareLock(goodFacts().copy(actualFormat = f96))
        assertTrue(lock.next is PlaybackState.Playing)
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())

        // Simulate fallback when hardware lock fails for 192kHz
        val f192 = AudioFormat(192_000, 24, 2)
        core.beginFormatRenegotiation(f192)
        core.loadSource(flac(), f192)
        val fallbackFacts = goodFacts().copy(
            mixerBehaviorGranted = MixerBehavior.DEFAULT,
            volumeMode = VolumeMode.SOFTWARE,
            actualFormat = f96,
        )
        val failed = core.failHardwareRenegotiation(fallbackAvailable = true, fallbackFacts = fallbackFacts)
        assertTrue(failed.next is PlaybackState.Playing)
        assertEquals(OutputStatus.PROCESSING, core.currentStatus())

        // Simulate abort during renegotiation
        core.beginFormatRenegotiation(f44)
        val aborted = core.abortRenegotiation()
        assertEquals(PlaybackState.Stopped, aborted.next)
        assertEquals(OutputStatus.IDLE, core.currentStatus())
        assertTrue(events.any { it is PlaybackState.RenegotiatingHardware })
    }

    @Test
    fun usbPcmStreamSessionConvertsLePcmBitExactlyAndReportsStreamStats() {
        val uac2 = UsbDescriptors.parseHex(UAC2_SAMPLE_DESCRIPTOR_HEX)
        val fmt24 = AudioFormat(96_000, 24, 2)
        val session = UsbPcmStreamSession.createForDac(uac2, fmt24)!!
        assertEquals(3, session.altSetting.subslotBytes)

        // Two stereo 24-bit packed LE frames (L0=0x123456, R0=-1=0xFFFFFF, L1=0x000102, R1=0x7FFFFF)
        val raw24 = byteArrayOf(
            0x56, 0x34, 0x12,
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0x02, 0x01, 0x00,
            0xFF.toByte(), 0xFF.toByte(), 0x7F,
        )
        val accepted = session.pushLePcmBuffer(
            java.nio.ByteBuffer.wrap(raw24),
            raw24.size,
            android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED,
        )
        assertEquals(4, accepted)
        assertEquals(2, session.snapshotHealth().queuedFrames)

        // Also test 16-bit LE zero-extension into 32-bit MSB-justified frame
        val session16 = UsbPcmStreamSession.createForDac(uac2, AudioFormat(44_100, 16, 2))!!
        val raw16 = byteArrayOf(0x34, 0x12, 0x00, 0x80.toByte())
        session16.pushLePcmBuffer(
            java.nio.ByteBuffer.wrap(raw16),
            raw16.size,
            android.media.AudioFormat.ENCODING_PCM_16BIT,
        )
        val out16 = mutableListOf<Int>()
        session16.readInterleavedFrames(1, 2, out16)
        assertEquals(0x12340000, out16[0])
        assertEquals(Int.MIN_VALUE, out16[1])

        // Trigger an underrun when reading from empty buffer before EOF
        val emptyOut = mutableListOf<Int>()
        val padded = session16.readInterleavedFrames(8, 2, emptyOut)
        assertEquals(8, padded)
        assertEquals(1, session16.snapshotHealth().underruns)

        // Drain 24-bit session cleanly through UsbPcmStreamPlanner
        session.markEof()
        val pendingSlots = ArrayDeque<Int>()
        val packedOut = mutableListOf<Byte>()
        val transport = object : UsbIsoTransport {
            override fun submit(slot: Int, packetLengths: IntArray, data: ByteArray) {
                for (b in data) packedOut.add(b)
                pendingSlots.addLast(slot)
            }

            override fun reap(): UsbIsoCompletion =
                UsbIsoCompletion.Data(slot = pendingSlots.removeFirst(), packetErrors = 0)
        }
        val params = UsbStreamParams(
            rate = 96_000,
            channels = 2,
            slotBytes = session.altSetting.subslotBytes,
            slots = 4,
            packetsPerUrb = 8,
            maxPacket = session.altSetting.maxPacketSize,
        )
        val stats = UsbPcmStreamPlanner.runStream(transport, params, session)
        assertEquals(2L, stats.framesSent)
        assertEquals(12, packedOut.size)
        assertEquals(raw24.toList(), packedOut)

        // Verify DazzitCorePlayer forwards stream telemetry to observer
        val received = mutableListOf<Pair<Int, Int>>()
        val core = DazzitCorePlayer()
        core.setObserver(object : PlaybackObserver {
            override fun onStateChanged(state: PlaybackState) = Unit
            override fun onTrackEnded() = Unit
            override fun onOutputStatusChanged(status: OutputStatus) = Unit
            override fun onStreamStats(bufferMs: Int, underruns: Int) {
                received += bufferMs to underruns
            }
            override fun onError(message: String) = Unit
        })
        core.reportStreamStats(48, 2)
        assertEquals(listOf(48 to 2), received)
    }

    @Test
    fun dsdContainerParserHandlesDsfWithId3AndDffAndRejectsDst() {
        fun le32(v: Int): ByteArray = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 24) and 0xFF).toByte(),
        )

        fun le64(v: Long): ByteArray = ByteArray(8) { i -> ((v ushr (8 * i)) and 0xFFL).toByte() }
        fun be32(v: Int): ByteArray = byteArrayOf(
            ((v ushr 24) and 0xFF).toByte(),
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            (v and 0xFF).toByte(),
        )

        fun be64(v: Long): ByteArray = ByteArray(8) { i -> ((v ushr (8 * (7 - i))) and 0xFFL).toByte() }

        // Build synthetic DSF: 28B 'DSD ' + 52B 'fmt ' + (12B + 16B) 'data' + ID3v2.3 tag
        val titleBody = byteArrayOf(0x03) + "Moonlight DSD".toByteArray(Charsets.UTF_8)
        val tit2Frame = "TIT2".toByteArray(Charsets.US_ASCII) + be32(titleBody.size) + byteArrayOf(0, 0) + titleBody
        val id3Len = tit2Frame.size
        val id3Tag = "ID3".toByteArray(Charsets.US_ASCII) + byteArrayOf(
            3, 0, 0,
            ((id3Len ushr 21) and 0x7F).toByte(),
            ((id3Len ushr 14) and 0x7F).toByte(),
            ((id3Len ushr 7) and 0x7F).toByte(),
            (id3Len and 0x7F).toByte(),
        ) + tit2Frame

        val dsfDataOffset = 28L + 52L
        val dsfPayloadSize = 8L
        val id3Offset = dsfDataOffset + 12L + dsfPayloadSize

        val dsfBytes = "DSD ".toByteArray(Charsets.US_ASCII) +
            le64(28L) +
            le64(id3Offset + id3Tag.size) +
            le64(id3Offset) +
            "fmt ".toByteArray(Charsets.US_ASCII) +
            le64(52L) +
            le32(1) + // format version
            le32(0) + // DSD raw format id
            le32(2) + // stereo
            le32(2) + // channels
            le32(2_822_400) + // DSD64
            le32(1) + // 1-bit LSB first
            le64(2_822_400L * 2L) + // 2 seconds
            le32(4) + // blockSizePerChannel = 4 bytes
            le32(0) + // reserved
            "data".toByteArray(Charsets.US_ASCII) +
            le64(12L + dsfPayloadSize) +
            byteArrayOf(
                0x80.toByte(), 0x55, 0xAA.toByte(), 0x01, // Ch0 block (4B)
                0x0F, 0xF0.toByte(), 0x12, 0x34,         // Ch1 block (4B)
            ) + id3Tag

        val parsedDsf = app.dazzit.player.core.dsd.DsdContainerParser.inspectStream {
            java.io.ByteArrayInputStream(dsfBytes)
        }
        assertNotNull(parsedDsf)
        assertEquals(LocalCodec.DSF, parsedDsf!!.codec)
        assertEquals(2_822_400, parsedDsf.sampleRateHz)
        assertEquals(176_400, parsedDsf.dopPcmSampleRateHz)
        assertEquals(2, parsedDsf.channels)
        assertEquals(2_000L, parsedDsf.durationMs)
        assertEquals("Moonlight DSD", parsedDsf.title)
        assertTrue(parsedDsf.lsbFirst)

        // Build synthetic DFF (DSDIFF) with PROP/SND + DIIN/DITI + DSD
        val fsChunk = "FS  ".toByteArray(Charsets.US_ASCII) + be64(4L) + be32(5_644_800) // DSD128
        val chnlChunk = "CHNL".toByteArray(Charsets.US_ASCII) + be64(6L) + byteArrayOf(0, 2) + "SLFTSRGT".substring(0, 4).toByteArray(Charsets.US_ASCII)
        val cmprChunk = "CMPR".toByteArray(Charsets.US_ASCII) + be64(4L) + "DSD ".toByteArray(Charsets.US_ASCII)
        val sndBody = "SND ".toByteArray(Charsets.US_ASCII) + fsChunk + chnlChunk + cmprChunk
        val propChunk = "PROP".toByteArray(Charsets.US_ASCII) + be64(sndBody.size.toLong()) + sndBody
        val ditiBytes = "Blue Note DSD".toByteArray(Charsets.UTF_8)
        val ditiSub = "DITI".toByteArray(Charsets.US_ASCII) +
            be64((4 + ditiBytes.size).toLong()) +
            be32(ditiBytes.size) + ditiBytes +
            if (ditiBytes.size % 2 == 1) byteArrayOf(0) else byteArrayOf()
        val diinChunk = "DIIN".toByteArray(Charsets.US_ASCII) + be64(ditiSub.size.toLong()) + ditiSub
        val dsdPayload = ByteArray(16) { 0x55 } // byte-interleaved 8 frames stereo
        val dsdChunk = "DSD ".toByteArray(Charsets.US_ASCII) + be64(dsdPayload.size.toLong()) + dsdPayload
        val formBody = "DSD ".toByteArray(Charsets.US_ASCII) + propChunk + diinChunk + dsdChunk
        val dffBytes = "FRM8".toByteArray(Charsets.US_ASCII) + be64(formBody.size.toLong()) + formBody

        val parsedDff = app.dazzit.player.core.dsd.DsdContainerParser.parseFromHeaderBytes(dffBytes)
        assertNotNull(parsedDff)
        assertEquals(LocalCodec.DFF, parsedDff!!.codec)
        assertEquals(5_644_800, parsedDff.sampleRateHz)
        assertEquals(352_800, parsedDff.dopPcmSampleRateHz)
        assertEquals(2, parsedDff.channels)
        assertEquals("Blue Note DSD", parsedDff.title)
        assertFalse(parsedDff.lsbFirst)

        // DST-compressed DFF must be rejected cleanly
        val dstDffBytes = String(dffBytes, Charsets.ISO_8859_1)
            .replace("CMPR\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0004DSD ", "CMPR\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0004DST ")
            .toByteArray(Charsets.ISO_8859_1)
        assertNull(app.dazzit.player.core.dsd.DsdContainerParser.parseFromHeaderBytes(dstDffBytes))
    }

    @Test
    fun dopPackingAndDsfBitOrder() {
        // Bit reversal LUT checks: DSF LSB-first byte 0x80 -> MSB-first 0x01; 0xB1 (10110001) -> 0x8D (10001101)
        assertEquals(0x01, app.dazzit.player.core.dsd.DopPacker.BIT_REVERSE_LUT[0x80].toInt() and 0xFF)
        assertEquals(0x8D, app.dazzit.player.core.dsd.DopPacker.BIT_REVERSE_LUT[0xB1].toInt() and 0xFF)

        val ch0 = byteArrayOf(0x12, 0x34, 0x56, 0x78)
        val ch1 = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte())
        val packed = app.dazzit.player.core.dsd.DopPacker.packMsbChannelsToDopI32(
            channelBytesMsb = arrayOf(ch0, ch1),
            bytesPerChannel = 4,
            startOddMarker = false,
        )
        assertEquals(2, packed.dopFrames)
        assertFalse(packed.nextOddMarker)
        assertEquals(4, packed.samplesMsbI32.size)
        // Frame 0: marker 0x05; Frame 1: marker 0xFA
        assertEquals(0x05123400, packed.samplesMsbI32[0])
        assertEquals(0x05AABB00, packed.samplesMsbI32[1])
        assertEquals(0xFA567800.toInt(), packed.samplesMsbI32[2])
        assertEquals(0xFACCDD00.toInt(), packed.samplesMsbI32[3])

        val out24 = ByteArray(4 * 3)
        val written = app.dazzit.player.core.dsd.DopPacker.writeDopI32AsPacked24Le(packed.samplesMsbI32, 4, out24)
        assertEquals(12, written)
        // Little-endian 24-bit of 0x051234: [0x34, 0x12, 0x05]
        assertEquals(listOf(0x34.toByte(), 0x12.toByte(), 0x05.toByte()), out24.take(3))
        // Frame 1 Ch0 marker byte (offset 6 + 2) must be 0xFA
        assertEquals(0xFA.toByte(), out24[8])

        // Conversion and spectral tests run in Rust against the real filter.
        for (byte in 0..255) {
            val reversed = app.dazzit.player.core.dsd.DopPacker.BIT_REVERSE_LUT[byte]
            assertEquals(Integer.reverse(byte) ushr 24, reversed.toInt() and 255)
        }
    }

    @Test
    fun dsdFidelityRulesSettingsAndFormattingMatchTruthModel() {
        val dsd64Fmt = AudioFormat(sampleRate = 2_822_400, bitDepth = 1, channels = 2)
        assertEquals("DSD64, 1-bit, 2ch", dsd64Fmt.formatted())
        assertEquals("DSD128, 1-bit, 2ch", AudioFormat(5_644_800, 1, 2).formatted())
        assertEquals("DSD256, 1-bit, 2ch", AudioFormat(11_289_600, 1, 2).formatted())

        val defaults = app.dazzit.player.data.UserSettings()
        assertEquals(false, defaults.tierBUsbExclusiveEnabled)
        assertEquals(app.dazzit.player.core.DsdOutputMode.PCM_DECIMATE, defaults.dsdOutputMode)
        assertEquals(defaults.dsdOutputMode, app.dazzit.player.core.DsdOutputMode.fromStoredName(null))
        assertEquals(app.dazzit.player.core.DsdOutputMode.AUTO_DOP, app.dazzit.player.core.DsdOutputMode.fromStoredName("AUTO_DOP"))
        assertEquals(LocalCodec.DSF, LocalCodec.fromMimeOrExtension(null, "master.dsf"))
        assertEquals(LocalCodec.DFF, LocalCodec.fromMimeOrExtension(null, "master.dff"))
        assertTrue(LocalCodec.DSF.isLossless())
        assertTrue(LocalCodec.DSF.isDsd())
        assertTrue(LocalCodec.DFF.isDsd())

        val dsfSource = TrackSource.LocalFile("/music/test.dsf", LocalCodec.DSF)
        val dop24Facts = goodFacts().copy(actualFormat = AudioFormat(176_400, 24, 2))
        val dop32Facts = goodFacts().copy(actualFormat = AudioFormat(176_400, 32, 2))
        val dop16Facts = goodFacts().copy(actualFormat = AudioFormat(176_400, 16, 2))
        val decimFacts = goodFacts().copy(actualFormat = AudioFormat(88_200, 24, 2))

        // DoP (24/32-bit at rate/16) or native DSD on verified Tier A/B = BIT_PERFECT via Rust authority
        val core = DazzitCorePlayer(authority = testRustAuthority())
        core.loadSource(dsfSource, dsd64Fmt)
        core.reportOutputFacts(dop24Facts)
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())
        core.reportOutputFacts(dop32Facts)
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())
        core.reportOutputFacts(goodFacts().copy(actualFormat = dsd64Fmt))
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())

        // 16-bit DoP or PCM decimation = PROCESSING
        core.reportOutputFacts(dop16Facts)
        assertEquals(OutputStatus.PROCESSING, core.currentStatus())
        core.reportOutputFacts(decimFacts)
        assertEquals(OutputStatus.PROCESSING, core.currentStatus())

        // DazzitCorePlayer must drop to PROCESSING when setDsdDecimating(true) is set
        core.reportOutputFacts(dop24Facts)
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())
        core.setDsdDecimating(true)
        assertEquals(OutputStatus.PROCESSING, core.currentStatus())
        core.setDsdDecimating(false)
        assertEquals(OutputStatus.BIT_PERFECT, core.currentStatus())
    }

    @Test
    fun wall3DHorizontalDefaultAndClusterSizeDefaultsAreConfigured() {
        val wallDef = app.dazzit.player.data.Wall3DConfig()
        assertEquals(app.dazzit.player.data.Wall3DOrientation.HORIZONTAL, wallDef.orientation)

        val horizGrid = app.dazzit.player.ui.screens.computeWall3DGrid(
            totalItems = 20,
            configuredRows = 3,
            configuredColumns = 6,
            orientation = app.dazzit.player.data.Wall3DOrientation.HORIZONTAL,
        )
        assertEquals(20, horizGrid.visibleCount)
        assertEquals(3, horizGrid.rows)
        assertEquals(7, horizGrid.columns)

        val vertGrid = app.dazzit.player.ui.screens.computeWall3DGrid(
            totalItems = 20,
            configuredRows = 3,
            configuredColumns = 6,
            orientation = app.dazzit.player.data.Wall3DOrientation.VERTICAL,
        )
        assertEquals(20, vertGrid.visibleCount)
        assertEquals(4, vertGrid.rows)
        assertEquals(6, vertGrid.columns)

        val clusterDef = app.dazzit.player.data.ClusterConfig()
        assertEquals(132f, clusterDef.nodeSizeDp, 0.001f)
        assertEquals(190f, clusterDef.copy(nodeSizeDp = 260f).clamped().nodeSizeDp, 0.001f)
        assertEquals(72f, clusterDef.copy(nodeSizeDp = 20f).clamped().nodeSizeDp, 0.001f)
    }

    @Test
    fun lyricsRomanizerDistinguishesJapaneseKanjiChineseAndKorean() = kotlinx.coroutines.runBlocking {
        val romanizer = app.dazzit.player.hardware.LyricsRomanizer
        romanizer.clearCache()

        // Japanese line (contains Hiragana -> whole line tokenized via Kuromoji IPADIC + Hepburn Romaji)
        val jaRomaji = romanizer.romanizeLine("夜空の星を見上げて")
        assertTrue("Expected yozora in '$jaRomaji'", jaRomaji.contains("yozora", ignoreCase = true))
        assertTrue("Expected hoshi in '$jaRomaji'", jaRomaji.contains("hoshi", ignoreCase = true))
        assertFalse("Should not leave raw Kanji in '$jaRomaji'", jaRomaji.any { it in '\u4E00'..'\u9FFF' })

        // Chinese line (CJK ideographs without Hiragana/Katakana -> TinyPinyin)
        val zhPinyin = romanizer.romanizeLine("这首歌给你听")
        assertTrue("Expected zhe in '$zhPinyin'", zhPinyin.contains("zhe", ignoreCase = true))
        assertFalse("Should not leave raw Hanzi in '$zhPinyin'", zhPinyin.any { it in '\u4E00'..'\u9FFF' })

        // Korean Hangul -> KoreanRomanizer
        val koRomaji = romanizer.romanizeLine("사랑해")
        assertTrue("Expected saranghae in '$koRomaji'", koRomaji.contains("sarang", ignoreCase = true))
        assertFalse("Should not leave raw Hangul in '$koRomaji'", koRomaji.any { it in '\uAC00'..'\uD7AF' })
    }

    @Test
    fun audioAnalysisEngineComputesFidelityScoreFlacDsdAndMastering() {
        val engine = app.dazzit.player.core.AudioAnalysisEngine
        val hiResTrack = LibraryTrack(
            id = "1",
            title = "Studio Master",
            artist = "Bench Artist",
            album = "Reference",
            codec = LocalCodec.FLAC,
            format = AudioFormat(192_000, 24, 2),
            durationMs = 180_000L,
            bitrateKbps = 5200,
        )
        val bitPerfectScore = engine.computeFidelityScore(
            status = OutputStatus.BIT_PERFECT,
            facts = goodFacts().copy(
                mixerBehaviorGranted = MixerBehavior.EXCLUSIVE_DIRECT,
                volumeMode = VolumeMode.HARDWARE,
            ),
            track = hiResTrack,
            dspActive = false,
            appVolume = 1.0f,
            usbTakeoverEnabled = true,
            directDsdPath = null,
            streamUnderruns = 0,
        )
        val processingScore = engine.computeFidelityScore(
            status = OutputStatus.PROCESSING,
            facts = goodFacts().copy(
                mixerBehaviorGranted = MixerBehavior.DEFAULT,
                volumeMode = VolumeMode.SOFTWARE,
                effectsActive = true,
            ),
            track = hiResTrack,
            dspActive = true,
            appVolume = 0.7f,
            usbTakeoverEnabled = false,
            directDsdPath = null,
            streamUnderruns = 2,
        )
        val lossyScore = engine.computeFidelityScore(
            status = OutputStatus.LOSSY,
            facts = goodFacts().copy(deviceType = OutputDeviceType.BLUETOOTH),
            track = hiResTrack.copy(codec = LocalCodec.OPUS, format = AudioFormat(48_000, 16, 2), bitrateKbps = 128),
            dspActive = false,
            appVolume = 1.0f,
            usbTakeoverEnabled = false,
            directDsdPath = null,
            streamUnderruns = 0,
        )
        assertEquals(10, bitPerfectScore.score)
        assertTrue(processingScore.score in 1..9)
        assertTrue(lossyScore.score in 1..5)
        assertTrue(bitPerfectScore.score > processingScore.score)
        assertTrue(processingScore.score > lossyScore.score)

        // Synthetic genuine FLAC STREAMINFO header: 44.1kHz, 16-bit, 2ch, non-zero MD5
        val flacHeader = ByteArray(42)
        flacHeader[0] = 'f'.code.toByte()
        flacHeader[1] = 'L'.code.toByte()
        flacHeader[2] = 'a'.code.toByte()
        flacHeader[3] = 'C'.code.toByte()
        flacHeader[4] = 0x00 // STREAMINFO
        flacHeader[8] = 0x10; flacHeader[9] = 0x00 // minBlock = 4096
        flacHeader[10] = 0x10; flacHeader[11] = 0x00 // maxBlock = 4096
        // 44100 (0x0AC44) -> 20 bits; 2ch -> ch-1 = 1; 16-bit -> bps-1 = 15
        flacHeader[18] = 0x0A
        flacHeader[19] = 0xC4.toByte()
        flacHeader[20] = 0x42
        flacHeader[21] = 0xF0.toByte()
        flacHeader[26] = 0x12 // non-zero MD5 marker byte
        val flacReport = engine.analyzeFlacHeaderBytes(
            headerBytes = flacHeader,
            fileSizeBytes = 20_000_000L,
            reportedBitrateKbps = 900,
            reportedDurationMs = 180_000L,
            reportedFormat = AudioFormat(44_100, 16, 2),
        )
        assertTrue(flacReport.isGenuineFlac)
        assertEquals(true, flacReport.md5Verified)
        assertEquals(44_100, flacReport.headerSampleRateHz)
        assertEquals(16, flacReport.headerBitsPerSample)

        // Synthetic DSF header: 2.8224 MHz 1-bit DSD64
        val dsfHeader = ByteArray(64)
        "DSD ".toByteArray().copyInto(dsfHeader, 0)
        "fmt ".toByteArray().copyInto(dsfHeader, 28)
        val sr = 2_822_400
        dsfHeader[52] = (sr and 0xFF).toByte()
        dsfHeader[53] = ((sr ushr 8) and 0xFF).toByte()
        dsfHeader[54] = ((sr ushr 16) and 0xFF).toByte()
        dsfHeader[55] = ((sr ushr 24) and 0xFF).toByte()
        dsfHeader[56] = 1 // 1-bit
        val dsfReport = engine.analyzeDsdHeaderBytes(
            headerBytes = dsfHeader,
            track = hiResTrack.copy(codec = LocalCodec.DSF, format = AudioFormat(2_822_400, 1, 2)),
            directDsdPath = "Direct USB Native DSD",
            dsdReport = null,
        )
        assertTrue(dsfReport.isGenuineDsd)
        assertTrue(dsfReport.rateTier.startsWith("DSD64"))

        val mastering = engine.analyzeMastering(
            track = hiResTrack,
            uiState = app.dazzit.player.ui.DazzitUiState(outputStatus = OutputStatus.BIT_PERFECT),
        )
        assertTrue(mastering.nyquistKhz > 90f)
        assertTrue(mastering.dynamicFloorDb < -140f)
    }

    @Test
    fun batteryIndicatorColorTiersMatchThresholdSpec() {
        assertEquals(
            androidx.compose.ui.graphics.Color.White,
            app.dazzit.player.ui.components.resolveBatteryTierColor(81),
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF4CAF50),
            app.dazzit.player.ui.components.resolveBatteryTierColor(80),
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF4CAF50),
            app.dazzit.player.ui.components.resolveBatteryTierColor(21),
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFFFFC107),
            app.dazzit.player.ui.components.resolveBatteryTierColor(20),
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFFFFC107),
            app.dazzit.player.ui.components.resolveBatteryTierColor(11),
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFFEF5350),
            app.dazzit.player.ui.components.resolveBatteryTierColor(10),
        )
    }
}
