package app.dazzit.player.core

import kotlin.math.roundToInt

data class AudioFormat(
    val sampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
) {
    fun formatted(): String = when {
        bitDepth == 1 && sampleRate >= 2_822_400 -> {
            val mult = when (sampleRate) {
                2_822_400 -> "DSD64"
                5_644_800 -> "DSD128"
                11_289_600 -> "DSD256"
                22_579_200 -> "DSD512"
                else -> String.format(java.util.Locale.US, "%.2f MHz DSD", sampleRate / 1_000_000.0)
            }
            "$mult · 1-bit / ${channels}ch"
        }
        sampleRate % 1000 == 0 -> "${sampleRate / 1000} kHz / $bitDepth-bit / ${channels}ch"
        else -> {
            val khz = sampleRate / 1000.0
            String.format(java.util.Locale.US, "%.1f kHz / %d-bit / %dch", khz, bitDepth, channels)
        }
    }
}

enum class LocalCodec {
    FLAC,
    WAV,
    ALAC,
    DSF,
    DFF,
    MP3,
    AAC,
    OGG,
    OPUS;

    fun isLossless(): Boolean =
        this == FLAC || this == WAV || this == ALAC || this == DSF || this == DFF

    fun isDsd(): Boolean = this == DSF || this == DFF

    companion object {
        fun fromMimeOrExtension(mimeType: String?, fileName: String?): LocalCodec {
            val mime = mimeType?.lowercase().orEmpty()
            val name = fileName?.lowercase().orEmpty()
            return when {
                mime.contains("dsf") || name.endsWith(".dsf") -> DSF
                mime.contains("dsdiff") || mime.contains("dff") || name.endsWith(".dff") -> DFF
                mime.contains("flac") || name.endsWith(".flac") -> FLAC
                mime.contains("wav") || mime.contains("x-wav") || name.endsWith(".wav") -> WAV
                mime.contains("alac") || name.endsWith(".alac") -> ALAC
                mime.contains("opus") || name.endsWith(".opus") -> OPUS
                mime.contains("ogg") || mime.contains("vorbis") || name.endsWith(".ogg") -> OGG
                mime.contains("aac") || mime.contains("mp4a") || name.endsWith(".m4a") || name.endsWith(".aac") -> AAC
                else -> MP3
            }
        }
    }
}

enum class DsdOutputMode(
    val title: String,
    val subtitle: String,
    val badge: String? = null,
) {
    AUTO_DOP(
        title = "DoP",
        subtitle = "Send DSD over PCM.",
    ),
    NATIVE_RAW(
        title = "Native DSD",
        subtitle = "Use exclusive USB direct output.",
    ),
    AUTOMATIC(
        title = "Automatic",
        subtitle = "Allow DoP and PCM fallback.",
    ),
    PCM_DECIMATE(
        title = "PCM Decimation",
        subtitle = "Convert to PCM for EQ.",
    ),
    ;

    companion object {
        fun fromStoredName(raw: String?): DsdOutputMode =
            entries.firstOrNull { it.name == raw } ?: PCM_DECIMATE
    }
}

sealed interface TrackSource {
    data class LocalFile(val path: String, val codec: LocalCodec) : TrackSource
    data class PeerStream(val peerId: String) : TrackSource
    data class YouTubeMusic(val videoId: String) : TrackSource
}

enum class OutputDeviceType {
    USB_DAC,
    BLUETOOTH,
    SPEAKER,
    HEADSET,
    OTHER,
}

enum class MixerBehavior {
    /** Android 14+ system bit-perfect mixer behavior (Tier A). */
    BIT_PERFECT,
    /** Direct USB device access bypassing Android mixer (Tier B). */
    EXCLUSIVE_DIRECT,
    /** Normal Android managed mixer (Tier C). */
    DEFAULT,
    UNSPECIFIED,
}

enum class VolumeMode {
    HARDWARE,
    SOFTWARE,
    UNKNOWN,
}

enum class Verification {
    VERIFIED,
    ASSUMED,
}

data class OutputFacts(
    val deviceId: Int,
    val deviceType: OutputDeviceType,
    val mixerBehaviorGranted: MixerBehavior,
    val actualFormat: AudioFormat?,
    val effectsActive: Boolean,
    val volumeMode: VolumeMode,
    val verification: Verification,
)

/**
 * The fidelity label shown in the UI. Computed in `rust-core/src/fidelity.rs`
 * (via [RustFidelityBridge] and [DazzitCorePlayer]); [FidelityEngine] is a
 * conservative fallback used only when `libdazzit_core.so` is unavailable.
 */
enum class OutputStatus {
    BIT_PERFECT,
    PROCESSING,
    LOSSY,
    IDLE,
}

sealed interface PlaybackState {
    data object Stopped : PlaybackState
    data object Buffering : PlaybackState
    data class RenegotiatingHardware(val targetFormat: AudioFormat) : PlaybackState
    data class Playing(val positionMs: Long, val durationMs: Long) : PlaybackState
    data class Paused(val positionMs: Long) : PlaybackState

    fun describe(): String = when (this) {
        is Stopped -> "Stopped"
        is Buffering -> "Buffering"
        is RenegotiatingHardware ->
            "Renegotiating to ${targetFormat.sampleRate} Hz / ${targetFormat.bitDepth} bit"
        is Playing -> "Playing ${clock(positionMs)} / ${clock(durationMs)}"
        is Paused -> "Paused at ${clock(positionMs)}"
    }
}

private fun clock(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

enum class FilterKind(val code: String, val displayName: String) {
    PEAKING("PK", "Peaking"),
    LOW_SHELF("LSC", "Low Shelf"),
    HIGH_SHELF("HSC", "High Shelf"),
    LOW_PASS("LPQ", "Low Pass"),
    HIGH_PASS("HPQ", "High Pass"),
    NOTCH("NO", "Notch"),
    BAND_PASS("BP", "Band Pass"),
}

data class PeqBand(
    val enabled: Boolean,
    val kind: FilterKind,
    val freqHz: Float,
    val gainDb: Float,
    val q: Float,
)

data class PeqPreset(
    val name: String,
    val preampDb: Float,
    val bands: List<PeqBand>,
    val dualChannel: Boolean = false,
    val rightBands: List<PeqBand> = emptyList(),
    val leftTrimDb: Float = 0f,
    val rightTrimDb: Float = 0f,
    // Runtime only. EasyEQ appends the same tail to each fallback channel.
    internal val easyEqTail: Int = 0,
) {
    internal fun nativeBands(): List<PeqBand> {
        if (!dualChannel) return bands
        // The fidelity summary has one cascade. Keep independent manual filters,
        // including deliberately identical ones, but send the shared tail once.
        return bands.dropLast(easyEqTail) + rightBands
    }

    fun copyLeftToRight() = copy(rightBands = bands.toList(), rightTrimDb = leftTrimDb)
    fun copyRightToLeft() = copy(bands = rightBands.toList(), leftTrimDb = rightTrimDb)
    fun resetChannelTrims() = copy(leftTrimDb = 0f, rightTrimDb = 0f)

    fun bandsForChannel(channel: Int) = if (dualChannel && channel == 1) rightBands else bands

    fun trimForChannel(channel: Int) = when (channel) {
        0 -> trimDb(leftTrimDb)
        1 -> trimDb(rightTrimDb)
        else -> 0f
    }

    fun isFlat(): Boolean {
        fun active(band: PeqBand) = band.enabled && when (band.kind) {
            FilterKind.PEAKING, FilterKind.LOW_SHELF, FilterKind.HIGH_SHELF -> band.gainDb != 0f
            else -> true
        }
        return preampDb == 0f && trimForChannel(0) == 0f && trimForChannel(1) == 0f &&
            bands.none(::active) && (!dualChannel || rightBands.none(::active))
    }

    companion object {
        fun trimDb(value: Float): Float =
            if (value.isFinite()) (value.coerceIn(-6f, 6f) * 10f).roundToInt() / 10f else 0f
    }
}

enum class UsbSyncType {
    ASYNC,
    ADAPTIVE,
    SYNCHRONOUS,
    NONE,
}

data class UsbAudioAltSetting(
    val interfaceNumber: Int,
    val altSetting: Int,
    val channels: Int,
    val subslotBytes: Int,
    val bitResolution: Int,
    val isPcm: Boolean,
    val isRawDsd: Boolean,
    val endpointAddress: Int,
    val maxPacketSize: Int,
    val interval: Int,
    val sync: UsbSyncType,
    val feedbackEndpoint: Int?,
    val feedbackMaxPacket: Int,
)

data class UsbDacInfo(
    val vendorId: Int,
    val productId: Int,
    val uacVersion: Int,
    val audioControlInterface: Int,
    val clockSourceId: Int?,
    val clockRateWritable: Boolean,
    val featureUnitId: Int?,
    val hasHardwareVolume: Boolean,
    val volumeChannels: List<Int>,
    val hasHardwareMute: Boolean,
    val altSettings: List<UsbAudioAltSetting>,
)

data class UsbControlRequest(
    val requestType: Int,
    val request: Int,
    val value: Int,
    val index: Int,
    val length: Int,
)

data class RateRange(
    val minHz: Long,
    val maxHz: Long,
    val stepHz: Long,
)

data class Uac2VolumeRange(
    val minRaw: Int,
    val maxRaw: Int,
    val stepRaw: Int,
    val minDb: Float,
    val maxDb: Float,
    val stepDb: Float,
)

sealed class DazzitException(override val message: String) : Exception(message) {
    class Decode(msg: String) : DazzitException("decode error: $msg")
    class Output(msg: String) : DazzitException("output error: $msg")
    class UsbHardware(msg: String) : DazzitException("usb hardware error: $msg")
    class Network(msg: String) : DazzitException("network error: $msg")
    class Auth(msg: String) : DazzitException("auth error: $msg")
    class Extractor(msg: String) : DazzitException("extractor error: $msg")
    class Io(msg: String) : DazzitException("io error: $msg")
    class InvalidPreset(msg: String) : DazzitException("invalid preset: $msg")
}

interface PlaybackObserver {
    fun onStateChanged(state: PlaybackState)
    fun onTrackEnded()
    fun onOutputStatusChanged(status: OutputStatus)
    fun onStreamStats(bufferMs: Int, underruns: Int)
    fun onError(message: String)
}
