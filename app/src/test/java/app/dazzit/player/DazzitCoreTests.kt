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
}
