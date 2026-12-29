package app.dazzit.player.core

import uniffi.dazzit_core.AudioFormat as RustAudioFormat
import uniffi.dazzit_core.FilterKind as RustFilterKind
import uniffi.dazzit_core.LocalCodec as RustLocalCodec
import uniffi.dazzit_core.MixerBehavior as RustMixerBehavior
import uniffi.dazzit_core.OutputDeviceType as RustOutputDeviceType
import uniffi.dazzit_core.OutputFacts as RustOutputFacts
import uniffi.dazzit_core.OutputStatus as RustOutputStatus
import uniffi.dazzit_core.PeqBand as RustPeqBand
import uniffi.dazzit_core.PeqPreset as RustPeqPreset
import uniffi.dazzit_core.PlaybackObserver as RustPlaybackObserver
import uniffi.dazzit_core.PlaybackState as RustPlaybackState
import uniffi.dazzit_core.Player as RustPlayer
import uniffi.dazzit_core.TrackSource as RustTrackSource
import uniffi.dazzit_core.Verification as RustVerification
import uniffi.dazzit_core.VolumeMode as RustVolumeMode
import uniffi.dazzit_core.helloFromRust

/**
 * Abstraction over the authoritative fidelity decision engine.
 *
 * In real ARM64 Android builds, [UniffiRustFidelityAuthority] delegates every
 * fidelity calculation directly to `rust-core/src/fidelity.rs` via UniFFI.
 * If the native library is absent (e.g. Android-only preview or host JVM tests),
 * [ConservativeFallbackFidelityAuthority] degrades strictly and NEVER emits
 * [OutputStatus.BIT_PERFECT].
 */
interface FidelityAuthority : AutoCloseable {
    val isRustBacked: Boolean
    fun hello(): String
    fun setObserver(observer: PlaybackObserver)
    fun loadSource(source: TrackSource, format: AudioFormat)
    fun reportOutputFacts(facts: OutputFacts)
    fun setEq(preset: PeqPreset?)
    fun setDitherActive(active: Boolean)
    fun setDsdDecimating(active: Boolean)
    fun clearSource()
    fun setAutomixActive(active: Boolean) {}
    fun currentStatus(): OutputStatus
    fun emitTestEvents()
    override fun close() = Unit
}

object RustFidelityBridge {
    @Volatile
    private var nativeUnavailable = false

    fun createDefault(): FidelityAuthority {
        if (nativeUnavailable) return ConservativeFallbackFidelityAuthority()
        return try {
            UniffiRustFidelityAuthority(
                rustPlayer = RustPlayer(),
                rustHello = helloFromRust(),
            )
        } catch (t: Throwable) {
            if (t is VirtualMachineError) throw t
            nativeUnavailable = true
            ConservativeFallbackFidelityAuthority()
        }
    }

    internal fun AudioFormat.toRust(): RustAudioFormat = RustAudioFormat(
        sampleRate = sampleRate.coerceAtLeast(0).toUInt(),
        bitDepth = bitDepth.coerceIn(0, UShort.MAX_VALUE.toInt()).toUShort(),
        channels = channels.coerceIn(0, UByte.MAX_VALUE.toInt()).toUByte(),
    )

    internal fun RustAudioFormat.toDomain(): AudioFormat = AudioFormat(
        sampleRate = sampleRate.toInt(),
        bitDepth = bitDepth.toInt(),
        channels = channels.toInt(),
    )

    internal fun LocalCodec.toRust(): RustLocalCodec = when (this) {
        LocalCodec.FLAC -> RustLocalCodec.FLAC
        LocalCodec.WAV -> RustLocalCodec.WAV
        LocalCodec.ALAC -> RustLocalCodec.ALAC
        LocalCodec.DSF -> RustLocalCodec.DSF
        LocalCodec.DFF -> RustLocalCodec.DFF
        LocalCodec.MP3 -> RustLocalCodec.MP3
        LocalCodec.AAC -> RustLocalCodec.AAC
        LocalCodec.OGG -> RustLocalCodec.OGG
        LocalCodec.OPUS -> RustLocalCodec.OPUS
    }

    internal fun TrackSource.toRust(): RustTrackSource = when (this) {
        is TrackSource.LocalFile -> RustTrackSource.LocalFile(path = path, codec = codec.toRust())
        is TrackSource.PeerStream -> RustTrackSource.PeerStream(peerId = peerId)
        is TrackSource.YouTubeMusic -> RustTrackSource.YouTubeMusic(videoId = videoId)
    }

    internal fun OutputDeviceType.toRust(): RustOutputDeviceType = when (this) {
        OutputDeviceType.USB_DAC -> RustOutputDeviceType.USB_DAC
        OutputDeviceType.BLUETOOTH -> RustOutputDeviceType.BLUETOOTH
        OutputDeviceType.SPEAKER -> RustOutputDeviceType.SPEAKER
        OutputDeviceType.HEADSET -> RustOutputDeviceType.HEADSET
        OutputDeviceType.OTHER -> RustOutputDeviceType.OTHER
    }

    internal fun MixerBehavior.toRust(): RustMixerBehavior = when (this) {
        MixerBehavior.BIT_PERFECT -> RustMixerBehavior.BIT_PERFECT
        MixerBehavior.EXCLUSIVE_DIRECT -> RustMixerBehavior.EXCLUSIVE_DIRECT
        MixerBehavior.DEFAULT -> RustMixerBehavior.DEFAULT
        MixerBehavior.UNSPECIFIED -> RustMixerBehavior.UNSPECIFIED
    }

    internal fun VolumeMode.toRust(): RustVolumeMode = when (this) {
        VolumeMode.HARDWARE -> RustVolumeMode.HARDWARE
        VolumeMode.SOFTWARE -> RustVolumeMode.SOFTWARE
        VolumeMode.UNKNOWN -> RustVolumeMode.UNKNOWN
    }

    internal fun Verification.toRust(): RustVerification = when (this) {
        Verification.VERIFIED -> RustVerification.VERIFIED
        Verification.ASSUMED -> RustVerification.ASSUMED
    }

    internal fun OutputFacts.toRust(): RustOutputFacts = RustOutputFacts(
        deviceId = deviceId,
        deviceType = deviceType.toRust(),
        mixerBehaviorGranted = mixerBehaviorGranted.toRust(),
        actualFormat = actualFormat?.toRust(),
        effectsActive = effectsActive,
        volumeMode = volumeMode.toRust(),
        verification = verification.toRust(),
    )

    internal fun RustOutputStatus.toDomain(): OutputStatus = when (this) {
        RustOutputStatus.BIT_PERFECT -> OutputStatus.BIT_PERFECT
        RustOutputStatus.PROCESSING -> OutputStatus.PROCESSING
        RustOutputStatus.LOSSY -> OutputStatus.LOSSY
        RustOutputStatus.IDLE -> OutputStatus.IDLE
    }

    internal fun RustPlaybackState.toDomain(): PlaybackState = when (this) {
        is RustPlaybackState.Stopped -> PlaybackState.Stopped
        is RustPlaybackState.Buffering -> PlaybackState.Buffering
        is RustPlaybackState.RenegotiatingHardware ->
            PlaybackState.RenegotiatingHardware(targetFormat.toDomain())
        is RustPlaybackState.Playing ->
            PlaybackState.Playing(positionMs.toLong(), durationMs.toLong())
        is RustPlaybackState.Paused ->
            PlaybackState.Paused(positionMs.toLong())
    }

    internal fun FilterKind.toRust(): RustFilterKind = when (this) {
        FilterKind.PEAKING -> RustFilterKind.PEAKING
        FilterKind.LOW_SHELF -> RustFilterKind.LOW_SHELF
        FilterKind.HIGH_SHELF -> RustFilterKind.HIGH_SHELF
        FilterKind.LOW_PASS -> RustFilterKind.LOW_PASS
        FilterKind.HIGH_PASS -> RustFilterKind.HIGH_PASS
        FilterKind.NOTCH -> RustFilterKind.NOTCH
        FilterKind.BAND_PASS -> RustFilterKind.BAND_PASS
    }

    // Rust setEq uses this record only to check for processing. Report every active
    // filter and one nonzero gain stage, even if other stages cancel that gain.
    internal fun PeqPreset.toRust(): RustPeqPreset = RustPeqPreset(
        name = name,
        preampDb = when {
            preampDb != 0f -> preampDb
            trimForChannel(0) != 0f -> trimForChannel(0)
            else -> trimForChannel(1)
        },
        bands = (if (dualChannel) bands + rightBands else bands).map { b ->
            RustPeqBand(
                enabled = b.enabled,
                kind = b.kind.toRust(),
                freqHz = b.freqHz,
                gainDb = b.gainDb,
                q = b.q,
            )
        },
    )
}

internal class UniffiRustFidelityAuthority(
    private val rustPlayer: RustPlayer,
    private val rustHello: String,
) : FidelityAuthority {

    override val isRustBacked: Boolean = true

    override fun hello(): String = "$rustHello · Rust fidelity authority active"

    override fun setObserver(observer: PlaybackObserver) {
        rustPlayer.setObserver(object : RustPlaybackObserver {
            override fun onStateChanged(state: RustPlaybackState) {
                observer.onStateChanged(with(RustFidelityBridge) { state.toDomain() })
            }

            override fun onTrackEnded() {
                observer.onTrackEnded()
            }

            override fun onOutputStatusChanged(status: RustOutputStatus) {
                observer.onOutputStatusChanged(with(RustFidelityBridge) { status.toDomain() })
            }

            override fun onStreamStats(bufferMs: UInt, underruns: UInt) {
                observer.onStreamStats(bufferMs.toInt(), underruns.toInt())
            }

            override fun onError(message: String) {
                observer.onError(message)
            }
        })
    }

    override fun loadSource(source: TrackSource, format: AudioFormat) {
        with(RustFidelityBridge) {
            rustPlayer.loadSource(source.toRust(), format.toRust())
        }
    }

    override fun reportOutputFacts(facts: OutputFacts) {
        with(RustFidelityBridge) {
            rustPlayer.reportOutputFacts(facts.toRust())
        }
    }

    override fun setEq(preset: PeqPreset?) {
        with(RustFidelityBridge) {
            rustPlayer.setEq(preset?.toRust())
        }
    }

    override fun setDitherActive(active: Boolean) {
        rustPlayer.setDitherActive(active)
    }

    override fun setDsdDecimating(active: Boolean) {
        rustPlayer.setDsdDecimating(active)
    }

    override fun clearSource() {
        rustPlayer.clearSource()
    }

    override fun setAutomixActive(active: Boolean) = rustPlayer.setAutomixActive(active)

    override fun currentStatus(): OutputStatus =
        with(RustFidelityBridge) { rustPlayer.currentStatus().toDomain() }

    override fun emitTestEvents() {
        rustPlayer.emitTestEvents()
    }

    override fun close() {
        runCatching { rustPlayer.close() }
    }
}

/**
 * Strictly conservative fallback used only when `libdazzit_core.so` is unavailable.
 * Never returns [OutputStatus.BIT_PERFECT].
 */
class ConservativeFallbackFidelityAuthority : FidelityAuthority {
    private val lock = Any()
    private var observer: PlaybackObserver? = null
    private var source: TrackSource? = null
    private var lastStatus: OutputStatus? = null

    override val isRustBacked: Boolean = false

    override fun hello(): String =
        "Dazz It! Fallback Core (Rust native library unavailable — Bit-Perfect disabled)"

    override fun setObserver(observer: PlaybackObserver) {
        synchronized(lock) { this.observer = observer }
    }

    override fun loadSource(source: TrackSource, format: AudioFormat) {
        synchronized(lock) {
            this.source = source
            recomputeLocked()
        }
    }

    override fun reportOutputFacts(facts: OutputFacts) {
        synchronized(lock) { recomputeLocked() }
    }

    override fun setEq(preset: PeqPreset?) {
        synchronized(lock) { recomputeLocked() }
    }

    override fun setDitherActive(active: Boolean) {
        synchronized(lock) { recomputeLocked() }
    }

    override fun setDsdDecimating(active: Boolean) {
        synchronized(lock) { recomputeLocked() }
    }

    override fun clearSource() {
        synchronized(lock) {
            this.source = null
            recomputeLocked()
        }
    }

    override fun currentStatus(): OutputStatus = synchronized(lock) {
        FidelityEngine.computeConservativeFallback(source)
    }

    override fun emitTestEvents() {
        val obs = synchronized(lock) { observer }
        obs?.onStateChanged(PlaybackState.Stopped)
        obs?.onOutputStatusChanged(OutputStatus.IDLE)
    }

    private fun recomputeLocked() {
        val status = FidelityEngine.computeConservativeFallback(source)
        if (lastStatus != status) {
            lastStatus = status
            observer?.onOutputStatusChanged(status)
        }
    }
}
