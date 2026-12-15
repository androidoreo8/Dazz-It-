package app.dazzit.player

import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.ConservativeFallbackFidelityAuthority
import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.FidelityAuthority
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.PlaybackObserver
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.RustFidelityBridge
import app.dazzit.player.core.TrackSource
import app.dazzit.player.core.Verification
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.data.CheckResult
import app.dazzit.player.data.LiveSignalState
import app.dazzit.player.data.VerificationCatalog
import app.dazzit.player.data.VerificationPhase
import app.dazzit.player.data.VerificationTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.dazzit_core.AudioFormat as RustAudioFormat
import uniffi.dazzit_core.OutputStatus as RustOutputStatus
import uniffi.dazzit_core.PlaybackState as RustPlaybackState

/**
 * Test-only double simulating `rust-core/src/fidelity.rs` rules for JVM unit tests
 * when native `libdazzit_core.so` is not loaded on the host JVM.
 */
internal class SimulatedRustFidelityAuthority : FidelityAuthority {
    private var observer: PlaybackObserver? = null
    private var source: TrackSource? = null
    private var format: AudioFormat? = null
    private var facts: OutputFacts? = null
    private var eq: PeqPreset? = null
    private var dither = false
    private var dsdDecim = false
    private var lastStatus: OutputStatus? = null

    override val isRustBacked: Boolean = true
    override fun hello(): String = "Hello from Rust! dazzit-core test"
    override fun setObserver(observer: PlaybackObserver) { this.observer = observer }

    override fun loadSource(source: TrackSource, format: AudioFormat) {
        this.source = source
        this.format = format
        recompute()
    }

    override fun reportOutputFacts(facts: OutputFacts) {
        this.facts = facts
        recompute()
    }

    override fun setEq(preset: PeqPreset?) {
        this.eq = preset
        recompute()
    }

    override fun setDitherActive(active: Boolean) {
        this.dither = active
        recompute()
    }

    override fun setDsdDecimating(active: Boolean) {
        this.dsdDecim = active
        recompute()
    }

    override fun clearSource() {
        this.source = null
        this.format = null
        this.dsdDecim = false
        recompute()
    }

    override fun currentStatus(): OutputStatus = compute()

    override fun emitTestEvents() {
        observer?.onStateChanged(PlaybackState.Stopped)
        observer?.onOutputStatusChanged(OutputStatus.IDLE)
    }

    private fun recompute() {
        val status = compute()
        if (lastStatus != status) {
            lastStatus = status
            observer?.onOutputStatusChanged(status)
        }
    }

    private fun compute(): OutputStatus {
        val s = source ?: return OutputStatus.IDLE
        when (s) {
            is TrackSource.YouTubeMusic -> return OutputStatus.LOSSY
            is TrackSource.LocalFile -> if (!s.codec.isLossless()) return OutputStatus.LOSSY
            is TrackSource.PeerStream -> Unit
        }
        val dsp = dither || dsdDecim || (eq?.let { PeqEngine.changesAudio(it) } == true)
        if (dsp) return OutputStatus.PROCESSING
        val f = facts ?: return OutputStatus.PROCESSING
        if (f.verification != Verification.VERIFIED) return OutputStatus.PROCESSING
        if (f.effectsActive || f.volumeMode != VolumeMode.HARDWARE) return OutputStatus.PROCESSING
        if (f.deviceType == OutputDeviceType.BLUETOOTH) return OutputStatus.PROCESSING
        if (f.mixerBehaviorGranted != MixerBehavior.BIT_PERFECT &&
            f.mixerBehaviorGranted != MixerBehavior.EXCLUSIVE_DIRECT
        ) return OutputStatus.PROCESSING
        val src = format ?: return OutputStatus.PROCESSING
        val act = f.actualFormat ?: return OutputStatus.PROCESSING
        if (src == act) return OutputStatus.BIT_PERFECT
        if (s is TrackSource.LocalFile && s.codec.isDsd() && src.bitDepth == 1 && src.sampleRate % 16 == 0) {
            val dopRate = src.sampleRate / 16
            if (act.channels == src.channels && act.sampleRate == dopRate && (act.bitDepth == 24 || act.bitDepth == 32)) {
                return OutputStatus.BIT_PERFECT
            }
        }
        return OutputStatus.PROCESSING
    }
}

class RustFidelityBridgeTest {

    private fun fmt96() = AudioFormat(96_000, 24, 2)

    private fun goodFacts() = OutputFacts(
        deviceId = 7,
        deviceType = OutputDeviceType.USB_DAC,
        mixerBehaviorGranted = MixerBehavior.EXCLUSIVE_DIRECT,
        actualFormat = fmt96(),
        effectsActive = false,
        volumeMode = VolumeMode.HARDWARE,
        verification = Verification.VERIFIED,
    )

    @Test
    fun conservativeFallbackNeverClaimsBitPerfectEvenWithVerifiedFacts() {
        val observed = mutableListOf<OutputStatus>()
        val player = DazzitCorePlayer(authority = ConservativeFallbackFidelityAuthority())
        assertFalse(player.isRustFidelityActive)
        player.setObserver(object : PlaybackObserver {
            override fun onStateChanged(state: PlaybackState) = Unit
            override fun onTrackEnded() = Unit
            override fun onOutputStatusChanged(status: OutputStatus) { observed += status }
            override fun onStreamStats(bufferMs: Int, underruns: Int) = Unit
            override fun onError(message: String) = Unit
        })

        assertEquals(OutputStatus.IDLE, player.currentStatus())

        player.loadSource(TrackSource.LocalFile("/music/a.flac", LocalCodec.FLAC), fmt96())
        player.reportOutputFacts(goodFacts())
        assertEquals(OutputStatus.PROCESSING, player.currentStatus())

        player.loadSource(TrackSource.YouTubeMusic("vid123"), fmt96())
        assertEquals(OutputStatus.LOSSY, player.currentStatus())

        player.loadSource(TrackSource.LocalFile("/music/a.opus", LocalCodec.OPUS), fmt96())
        assertEquals(OutputStatus.LOSSY, player.currentStatus())

        player.clearSource()
        assertEquals(OutputStatus.IDLE, player.currentStatus())
        assertFalse(observed.contains(OutputStatus.BIT_PERFECT))
    }

    @Test
    fun uniffiTypeMappersConvertAllFidelityModelsAccurately() {
        with(RustFidelityBridge) {
            val rustFmt = fmt96().toRust()
            assertEquals(96_000u, rustFmt.sampleRate)
            assertEquals(24u.toUShort(), rustFmt.bitDepth)
            assertEquals(2u.toUByte(), rustFmt.channels)
            assertEquals(fmt96(), rustFmt.toDomain())

            val rustFacts = goodFacts().toRust()
            assertEquals(7, rustFacts.deviceId)
            assertEquals(uniffi.dazzit_core.MixerBehavior.EXCLUSIVE_DIRECT, rustFacts.mixerBehaviorGranted)
            assertEquals(uniffi.dazzit_core.Verification.VERIFIED, rustFacts.verification)
            assertEquals(uniffi.dazzit_core.VolumeMode.HARDWARE, rustFacts.volumeMode)

            val preset = PeqPreset(
                name = "Warm",
                preampDb = -2.5f,
                bands = listOf(PeqBand(true, FilterKind.LOW_SHELF, 105f, 3.0f, 0.71f)),
            )
            val rustPreset = preset.toRust()
            assertEquals("Warm", rustPreset.name)
            assertEquals(-2.5f, rustPreset.preampDb, 0.001f)
            assertEquals(1, rustPreset.bands.size)
            assertEquals(uniffi.dazzit_core.FilterKind.LOW_SHELF, rustPreset.bands.first().kind)

            assertEquals(OutputStatus.BIT_PERFECT, RustOutputStatus.BIT_PERFECT.toDomain())
            assertEquals(OutputStatus.PROCESSING, RustOutputStatus.PROCESSING.toDomain())
            assertEquals(OutputStatus.LOSSY, RustOutputStatus.LOSSY.toDomain())
            assertEquals(OutputStatus.IDLE, RustOutputStatus.IDLE.toDomain())

            assertEquals(
                PlaybackState.RenegotiatingHardware(fmt96()),
                RustPlaybackState.RenegotiatingHardware(RustAudioFormat(96_000u, 24u, 2u)).toDomain(),
            )
            assertEquals(
                PlaybackState.Playing(1200L, 240_000L),
                RustPlaybackState.Playing(1200uL, 240_000uL).toDomain(),
            )
        }
    }

    @Test
    fun verificationCatalogSignalsCycleAndMarkdownReportWork() {
        assertEquals(CheckResult.PASSED, CheckResult.PENDING.next())
        assertEquals(CheckResult.FAILED, CheckResult.PASSED.next())
        assertEquals(CheckResult.PENDING, CheckResult.FAILED.next())
        assertTrue(VerificationCatalog.itemsFor(VerificationPhase.P3_USB_PCM).isNotEmpty())
        assertTrue(VerificationCatalog.itemsFor(VerificationPhase.P3_5_DSD).isNotEmpty())
        assertTrue(VerificationCatalog.itemsFor(VerificationPhase.P4_1_STREAMING).isNotEmpty())

        val telemetry = VerificationTelemetry(
            rustAuthorityActive = true,
            rustHello = "Hello from Rust! dazzit-core v0.1.0",
            deviceModel = "Lenovo TB321FU",
            androidSdk = 35,
            usbDacName = "UAC2 DAC",
            usbSupportedRatesHz = listOf(44_100, 96_000, 176_400, 384_000),
            usbHasRawDsdAlt = true,
            usbHasHardwareVolume = true,
            opusReport = "Decoded · 48000 Hz",
            oauthSignedIn = false,
            oauthModeLabel = "Play Services",
            savedSongCount = 3,
        )

        assertEquals(
            LiveSignalState.READY,
            VerificationCatalog.liveSignalFor("p3_live_pcm_playback", telemetry)?.state,
        )
        assertEquals(
            LiveSignalState.READY,
            VerificationCatalog.liveSignalFor("p35_native_dsd64", telemetry)?.state,
        )
        assertEquals(
            LiveSignalState.READY,
            VerificationCatalog.liveSignalFor("p41_opus_decode", telemetry)?.state,
        )
        assertEquals(
            LiveSignalState.AWAITING,
            VerificationCatalog.liveSignalFor("p41_oauth_liked", telemetry)?.state,
        )

        val fallbackTelemetry = telemetry.copy(rustAuthorityActive = false)
        assertEquals(
            LiveSignalState.BLOCKED,
            VerificationCatalog.liveSignalFor("p3_live_pcm_playback", fallbackTelemetry)?.state,
        )

        val report = VerificationCatalog.formatMarkdownReport(
            storedResults = mapOf(
                "p41_opus_decode" to CheckResult.PASSED.name,
                "p35_native_dsd64" to CheckResult.FAILED.name,
            ),
            telemetry = telemetry,
        )
        assertTrue(report.contains("Lenovo TB321FU"))
        assertTrue(report.contains("Rust `fidelity.rs`"))
        assertTrue(report.contains("1 passed · 1 failed"))
        assertTrue(report.contains("[x] **Opus PCM decode verification** (Passed)"))
        assertTrue(report.contains("[!] **Physical Native DSD64 playback** (Failed)"))
    }
}
