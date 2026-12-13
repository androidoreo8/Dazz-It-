package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.DazzitException
import app.dazzit.player.core.FidelityEngine
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PlaybackObserver
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.RenegotiationStateMachine
import app.dazzit.player.core.TrackSource
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.dsp.Biquad
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PeqProcessor
import app.dazzit.player.core.usb.PacketSizer
import app.dazzit.player.core.usb.PcmPacker
import app.dazzit.player.core.usb.ToneGen
import app.dazzit.player.core.usb.Uac2Control
import app.dazzit.player.core.usb.UsbDescriptors
import app.dazzit.player.core.usb.UsbFormat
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

class DazzitCoreTests {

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

    @Test
    fun fidelityEngineRulesMatchTruthModel() {
        assertEquals(OutputStatus.IDLE, FidelityEngine.compute(null, null, goodFacts(), false))
        assertEquals(OutputStatus.BIT_PERFECT, FidelityEngine.compute(flac(), fmt96(), goodFacts(), false))
        assertEquals(
            OutputStatus.LOSSY,
            FidelityEngine.compute(TrackSource.YouTubeMusic("x"), fmt96(), goodFacts(), false),
        )
        assertEquals(
            OutputStatus.LOSSY,
            FidelityEngine.compute(TrackSource.LocalFile("a.mp3", LocalCodec.MP3), fmt96(), goodFacts(), false),
        )
        assertEquals(OutputStatus.PROCESSING, FidelityEngine.compute(flac(), fmt96(), goodFacts(), true))
        assertEquals(
            OutputStatus.PROCESSING,
            FidelityEngine.compute(flac(), fmt96(), goodFacts().copy(verification = Verification.ASSUMED), false),
        )
        assertEquals(
            OutputStatus.PROCESSING,
            FidelityEngine.compute(flac(), fmt96(), goodFacts().copy(deviceType = OutputDeviceType.BLUETOOTH), false),
        )
    }

    @Test
    fun enablingEqDemotesBitPerfectAndFlatEqPreservesIt() {
        val log = mutableListOf<OutputStatus>()
        val player = DazzitCorePlayer()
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
    fun tp65DescriptorsAndRatesParseAccurately() {
        val info = UsbDescriptors.parseHex(UsbDescriptors.TP65_DESCRIPTOR_HEX)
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

        val rateBytes = UsbDescriptors.hexToBytes(Uac2Control.TP65_RATES_HEX)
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
        assertEquals("Default", app.dazzit.player.data.LibraryScrollMode.EXPONENTIAL.badge)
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
        assertEquals("Dazz It! Engine v1.0.0", DazzitCorePlayer().helloFromCore())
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
        assertEquals("24-bit / 96 kHz", summary.peakFormatLabel)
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
        assertTrue(defaults.performanceTelemetryEnabled)
        assertEquals(app.dazzit.player.data.ArcLibraryConfig(), defaults.arcConfig)
        assertEquals(app.dazzit.player.data.Wall3DConfig(), defaults.wall3DConfig)
        assertEquals(app.dazzit.player.data.CoverFlowConfig(), defaults.coverFlowConfig)
        assertTrue(defaults.doorFlipConfig.cameraShake)
        assertFalse(defaults.wall3DConfig.cameraShake)
        assertTrue(defaults.wall3DConfig.showDetailsPanel)
        assertTrue(defaults.wall3DConfig.showFloorReflection)
        assertEquals(3, defaults.wall3DConfig.rows)
        assertEquals(6, defaults.wall3DConfig.columns)
        assertEquals(36, defaults.wall3DConfig.trackCount)
        assertEquals(1.32f, defaults.wall3DConfig.tileSpacing, 0.001f)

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
        ).clamped()
        assertEquals(2.2f, clampedArc.curvature, 0.001f)
        assertEquals(-80f, clampedArc.offsetXDp, 0.001f)
        assertEquals(80f, clampedArc.offsetYDp, 0.001f)
        assertEquals(0.45f, clampedArc.horizontalReach, 0.001f)
        assertEquals(1.75f, clampedArc.verticalSpacing, 0.001f)
        assertEquals(0.65f, clampedArc.cardScale, 0.001f)
        assertEquals(360f, clampedArc.cardWidthDp, 0.001f)
        assertEquals(80f, clampedArc.cardLengthDp, 0.001f)
        assertEquals(1.45f, clampedArc.focusScale, 0.001f)
        assertEquals(0f, clampedArc.focusDepthDp, 0.001f)

        val clampedDeck = app.dazzit.player.data.CardDeckConfig(
            stackLayers = 99,
            throwSensitivity = 0.01f,
        ).clamped()
        assertEquals(14, clampedDeck.stackLayers)
        assertEquals(0.5f, clampedDeck.throwSensitivity, 0.001f)

        val clampedCluster = app.dazzit.player.data.ClusterConfig(
            clusterCount = 500,
            minZoom = 2.0f,
            maxZoom = 0.5f,
        ).clamped()
        assertEquals(61, clampedCluster.clusterCount)
        assertTrue(clampedCluster.minZoom < clampedCluster.maxZoom)
        assertEquals(1.0f, clampedCluster.minZoom, 0.001f)
        assertTrue(clampedCluster.maxZoom >= clampedCluster.minZoom + 0.15f)

        val clampedDoor = app.dazzit.player.data.DoorFlipConfig(
            hallwayDepth = 12,
            doorWeight = 9f,
            shakeIntensity = 0f,
        ).clamped()
        assertEquals(7, clampedDoor.hallwayDepth)
        assertEquals(2.0f, clampedDoor.doorWeight, 0.001f)
        assertEquals(0.2f, clampedDoor.shakeIntensity, 0.001f)

        val clampedWall = app.dazzit.player.data.Wall3DConfig(
            trackCount = 999,
            rows = 99,
            columns = 1,
            tileSpacing = 5.0f,
            minZoom = 3.0f,
            maxZoom = 0.4f,
        ).clamped()
        assertEquals(144, clampedWall.trackCount)
        assertEquals(8, clampedWall.rows)
        assertEquals(2, clampedWall.columns)
        assertEquals(1.85f, clampedWall.tileSpacing, 0.001f)
        assertTrue(clampedWall.minZoom < clampedWall.maxZoom)
        assertEquals(1.0f, clampedWall.minZoom, 0.001f)
        assertTrue(clampedWall.maxZoom >= clampedWall.minZoom + 0.15f)

        val clampedCoverFlow = app.dazzit.player.data.CoverFlowConfig(
            coverSizeDp = 999f,
            sideTiltDeg = 5f,
            sideSpacing = 3.0f,
            reflectionAlpha = 2.0f,
        ).clamped()
        assertEquals(320f, clampedCoverFlow.coverSizeDp, 0.001f)
        assertEquals(20f, clampedCoverFlow.sideTiltDeg, 0.001f)
        assertEquals(1.55f, clampedCoverFlow.sideSpacing, 0.001f)
        assertEquals(0.70f, clampedCoverFlow.reflectionAlpha, 0.001f)
    }

    @Test
    fun spatialLayoutsAreFiniteAndProduceUniqueSlots() {
        val hexCoords = app.dazzit.player.ui.screens.buildHexSpiralCoords(37)
        assertEquals(37, hexCoords.size)
        assertEquals(0 to 0, hexCoords.first())
        assertEquals(37, hexCoords.toSet().size)

        val largeHexCoords = app.dazzit.player.ui.screens.buildHexSpiralCoords(61)
        assertEquals(61, largeHexCoords.size)
        assertEquals(61, largeHexCoords.toSet().size)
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
            configuredRows = 3,
            configuredColumns = 6,
            trackLimit = 36,
        )
        assertEquals(18, wallGrid.visibleCount)
        assertEquals(3, wallGrid.rows)
        assertEquals(6, wallGrid.columns)

        val sparseWall = app.dazzit.player.ui.screens.computeWall3DGrid(
            totalItems = 5,
            configuredRows = 3,
            configuredColumns = 6,
            trackLimit = 36,
        )
        assertEquals(5, sparseWall.visibleCount)
        assertEquals(3, sparseWall.rows)
        assertEquals(2, sparseWall.columns)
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
        assertTrue(report.contains("Primary Bottleneck: Library: 3D Wall"))
        assertTrue(report.contains("Tablet (1200×750dp)"))
        telemetry.reset()
    }

    @Test
    fun wall3DSkewDefaultsAndClampingHonorBounds() {
        val def = app.dazzit.player.data.Wall3DConfig()
        assertEquals(12f, def.restingSkewDeg, 0.001f)
        assertEquals(1.15f, def.skewIntensity, 0.001f)

        val clamped = app.dazzit.player.data.Wall3DConfig(
            restingSkewDeg = 55f,
            skewIntensity = 4.2f,
        ).clamped()
        assertEquals(32f, clamped.restingSkewDeg, 0.001f)
        assertEquals(1.8f, clamped.skewIntensity, 0.001f)
    }

    @Test
    fun lyricsAndUiSoundSettingsDefaultsAndLookupsAreConsistent() {
        val settings = app.dazzit.player.data.UserSettings()
        assertTrue(settings.darkTheme)
        assertTrue(settings.uiSoundsEnabled)
        assertEquals(app.dazzit.player.data.UiSoundPreset.DECK_CLICK, settings.uiSoundPreset)
        assertTrue(settings.showBottomLyricsCaption)
        assertTrue(settings.lyricsCanvasBackdrop)
        assertTrue(settings.onlineLyricsEnabled)
        assertEquals(
            app.dazzit.player.data.LyricsAnimationStyle.APPLE_WORD_GLOW,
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
            app.dazzit.player.data.LyricsAnimationStyle.CINETYPE_FLOAT,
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
        assertTrue(defaults.autoSwitchEqByDevice)
        assertTrue(defaults.tierABitPerfectEnabled)
        assertTrue(defaults.deviceEqBindings.isEmpty())

        assertEquals(
            OutputStatus.PROCESSING,
            FidelityEngine.compute(
                flac(),
                fmt96(),
                goodFacts().copy(volumeMode = VolumeMode.SOFTWARE),
                softwareDsp = false,
            ),
        )
        assertEquals(
            OutputStatus.BIT_PERFECT,
            FidelityEngine.compute(
                flac(),
                fmt96(),
                goodFacts(),
                softwareDsp = false,
            ),
        )
    }
}

