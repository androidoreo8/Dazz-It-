package app.dazzit.player.core

data class AudioFormat(
    val sampleRate: Int,
    val bitDepth: Int,
    val channels: Int,
) {
    fun formatted(): String =
        if (sampleRate % 1000 == 0) {
            "${sampleRate / 1000} kHz / $bitDepth-bit / ${channels}ch"
        } else {
            val khz = sampleRate / 1000.0
            String.format(java.util.Locale.US, "%.1f kHz / %d-bit / %dch", khz, bitDepth, channels)
        }
}

enum class LocalCodec {
    FLAC,
    WAV,
    ALAC,
    MP3,
    AAC,
    OGG,
    OPUS;

    fun isLossless(): Boolean = this == FLAC || this == WAV || this == ALAC

    companion object {
        fun fromMimeOrExtension(mimeType: String?, fileName: String?): LocalCodec {
            val mime = mimeType?.lowercase().orEmpty()
            val name = fileName?.lowercase().orEmpty()
            return when {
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
 * The fidelity label shown in the UI. Computed ONLY in [FidelityEngine].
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
        is Playing -> "Playing $positionMs/$durationMs ms"
        is Paused -> "Paused at $positionMs ms"
    }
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

enum class EqChannel { ALL, L, R }
enum class TextureMode { OFF, TUBE, VINYL }

data class Texture(val mode: TextureMode = TextureMode.OFF, val tone: Int = 0, val grain: Int = 0) {
    init { require(tone in 0..100 && grain in 0..100) }
}

data class PeqBand(
    val enabled: Boolean,
    val kind: FilterKind,
    val freqHz: Float,
    val gainDb: Float,
    val q: Float,
    val channel: EqChannel = EqChannel.ALL,
)

data class PeqPreset(
    val name: String,
    val preampDb: Float,
    val bands: List<PeqBand>,
    val texture: Texture = Texture(),
    val tuned432: Boolean = false,
)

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
