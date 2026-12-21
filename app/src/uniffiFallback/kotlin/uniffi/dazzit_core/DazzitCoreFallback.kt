package uniffi.dazzit_core

/**
 * Compile-time fallback stubs used ONLY when UniFFI Kotlin bindings have not been
 * generated into `app/src/generated/kotlin` (for example in Android-only build
 * environments without a Rust/NDK toolchain).
 *
 * When `scripts/gen-bindings.sh` generates `app/src/generated/kotlin`, `app/build.gradle.kts`
 * excludes this source directory and compiles against the real UniFFI bindings instead.
 */
private fun missingNativeCore(): Nothing =
    throw UnsatisfiedLinkError(
        "Native Rust library libdazzit_core.so is not bundled in this build."
    )

data class AudioFormat(
    var sampleRate: UInt,
    var bitDepth: UShort,
    var channels: UByte,
)

enum class LocalCodec {
    FLAC,
    WAV,
    ALAC,
    DSF,
    DFF,
    MP3,
    AAC,
    OGG,
    OPUS,
}

sealed class TrackSource {
    data class LocalFile(val path: String, val codec: LocalCodec) : TrackSource()
    data class PeerStream(val peerId: String) : TrackSource()
    data class YouTubeMusic(val videoId: String) : TrackSource()
}

enum class OutputDeviceType {
    USB_DAC,
    BLUETOOTH,
    SPEAKER,
    HEADSET,
    OTHER,
}

enum class MixerBehavior {
    BIT_PERFECT,
    EXCLUSIVE_DIRECT,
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
    var deviceId: Int,
    var deviceType: OutputDeviceType,
    var mixerBehaviorGranted: MixerBehavior,
    var actualFormat: AudioFormat?,
    var effectsActive: Boolean,
    var volumeMode: VolumeMode,
    var verification: Verification,
)

enum class OutputStatus {
    BIT_PERFECT,
    PROCESSING,
    LOSSY,
    IDLE,
}

sealed class PlaybackState {
    data object Stopped : PlaybackState()
    data object Buffering : PlaybackState()
    data class RenegotiatingHardware(val targetFormat: AudioFormat) : PlaybackState()
    data class Playing(val positionMs: ULong, val durationMs: ULong) : PlaybackState()
    data class Paused(val positionMs: ULong) : PlaybackState()
}

enum class FilterKind {
    PEAKING,
    LOW_SHELF,
    HIGH_SHELF,
    LOW_PASS,
    HIGH_PASS,
    NOTCH,
    BAND_PASS,
}

data class PeqBand(
    var enabled: Boolean,
    var kind: FilterKind,
    var freqHz: Float,
    var gainDb: Float,
    var q: Float,
)

data class PeqPreset(
    var name: String,
    var preampDb: Float,
    var bands: List<PeqBand>,
)

interface PlaybackObserver {
    fun onStateChanged(state: PlaybackState)
    fun onTrackEnded()
    fun onOutputStatusChanged(status: OutputStatus)
    fun onStreamStats(bufferMs: UInt, underruns: UInt)
    fun onError(message: String)
}

fun helloFromRust(): String = missingNativeCore()

class Player() : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun setObserver(observer: PlaybackObserver): Unit = missingNativeCore()
    fun reportOutputFacts(facts: OutputFacts): Unit = missingNativeCore()
    fun loadSource(source: TrackSource, format: AudioFormat): Unit = missingNativeCore()
    fun setEq(preset: PeqPreset?): Unit = missingNativeCore()
    fun setDitherActive(active: Boolean): Unit = missingNativeCore()
    fun setDsdDecimating(active: Boolean): Unit = missingNativeCore()
    fun clearSource(): Unit = missingNativeCore()
    fun currentStatus(): OutputStatus = missingNativeCore()
    fun emitTestEvents(): Unit = missingNativeCore()
    override fun close() = Unit
}

data class UsbStreamStats(
    val urbsSubmitted: ULong = 0uL,
    val urbsCompleted: ULong = 0uL,
    val framesSent: ULong = 0uL,
    val bytesSent: ULong = 0uL,
    val packetErrors: ULong = 0uL,
    val feedbackCount: ULong = 0uL,
    val feedbackLast: UInt? = null,
    val maxGapUs: ULong = 0uL,
    val lateCompletions: ULong = 0uL,
    val underruns: UInt = 0u,
)

class UsbPcmStream internal constructor() : AutoCloseable {
    fun pushPcmI32(interleavedMsbI32: List<Int>): UInt = missingNativeCore()
    fun markEof() = Unit
    fun stop() = Unit
    fun bufferedMs(): UInt = 0u
    fun underruns(): UInt = 0u
    fun finishStats(): UsbStreamStats = UsbStreamStats()
    override fun close() = Unit
}

fun startUsbPcmStream(
    fd: Int,
    rawDescriptors: ByteArray,
    sampleRate: UInt,
    bitDepth: UByte,
    channels: UByte,
    useFeedback: Boolean,
): UsbPcmStream = missingNativeCore()

class DirectDsd internal constructor() : AutoCloseable {
    fun nativeMode(): Boolean = false
    fun bits(): UByte = 0u
    fun clockHz(): UInt = 0u
    fun bufferedMs(): UInt = 0u
    fun writeBlock(left: ByteArray, right: ByteArray): Unit = missingNativeCore()
    fun finish(drain: Boolean): String = missingNativeCore()
    override fun close() = Unit
}

fun openDirectDsd(
    fd: Int,
    descriptors: ByteArray,
    dsdHz: UInt,
    native: Boolean,
    dop: Boolean,
): DirectDsd = missingNativeCore()

class DsdFilter(hz: UInt, channels: UByte) : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun outputRate(): UInt = 0u
    fun reset() = Unit
    fun convert(planes: List<ByteArray>): ByteArray = missingNativeCore()
    override fun close() = Unit
}

class LocalCheck() : AutoCloseable {
    fun cancel() = Unit
    fun playFile(inputFd: Int, fd: Int, descriptors: ByteArray): String = missingNativeCore()
    override fun close() = Unit
}

data class Bpa1FrameHeader(
    val sampleRate: UInt,
    val bitDepth: UByte,
    val channels: UByte,
    val payloadBytes: UShort,
    val sequence: UInt,
)

data class Bpa1DecodedFrame(
    val header: Bpa1FrameHeader,
    val samplesMsbI32: List<Int>,
)

fun bpa1DecodeAudioFrame(frameBytes: ByteArray): Bpa1DecodedFrame = missingNativeCore()

data class ReceiverBufferStats(
    val bufferedMs: UInt,
    val targetMs: UInt,
    val underruns: UInt,
    val freeBytes: UInt,
)

class Bpa1FileSource(inputFd: Int) : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun format(): AudioFormat = missingNativeCore()
    fun skipFrames(frames: ULong): ULong = missingNativeCore()
    fun nextPacket(maxBytes: UInt): ByteArray? = missingNativeCore()
    override fun close() = Unit
}

class Bpa1StreamSession(
    format: AudioFormat,
    targetMs: UInt,
    capacityMs: UInt,
) : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun pushFrameBytes(frameBytes: ByteArray): UInt = missingNativeCore()
    fun finishInput() = Unit
    fun drainPcmBytes(maxSamples: UInt): ByteArray = ByteArray(0)
    fun drainSamples(maxSamples: UInt): List<Int> = emptyList()
    fun bufferedMs(): UInt = 0u
    fun targetMs(): UInt = 0u
    fun bufferStats(): ReceiverBufferStats = ReceiverBufferStats(0u, 0u, 0u, 0u)
    fun freeBytes(): UInt = 0u
    fun underruns(): UInt = 0u
    fun sequenceGaps(): UInt = 0u
    fun isPrimed(): Boolean = false
    fun reset(startingSequence: UInt?) = Unit
    override fun close() = Unit
}

enum class ModuleBlockCode {
    NONE,
    INVALID_URL,
    UNSUPPORTED_SCHEME,
    HTTPS_REQUIRED,
    HTTPS_DOWNGRADE,
    SSRF_BLOCKED,
    HOST_NOT_ALLOWLISTED,
    CROSS_ORIGIN_BODY_REFUSED,
}

data class WebModuleResourcesParsed(
    val search: String?,
    val stream: String?,
    val lyrics: String?,
    val metadata: String?,
)

data class WebModuleManifestParsed(
    val id: String,
    val name: String,
    val version: String,
    val originHost: String,
    val resources: WebModuleResourcesParsed,
    val hasDeclaredDomains: Boolean,
    val domains: List<String>,
)

data class ModuleSandboxPolicy(
    val originHost: String,
    val hasDeclaredDomains: Boolean,
    val declaredDomains: List<String>,
    val userApprovedHosts: List<String>,
    val allowLocalHttp: Boolean,
)

data class ModuleUrlDecision(
    val allowed: Boolean,
    val scheme: String,
    val host: String,
    val path: String,
    val effectivePort: UShort,
    val blockCode: ModuleBlockCode,
    val reason: String,
)

data class ModuleRedirectRequest(
    val policy: ModuleSandboxPolicy,
    val originalUrl: String,
    val statusCode: UShort,
    val locationHeader: String,
    val originalMethod: String,
    val hasRequestBody: Boolean,
    val headerNames: List<String>,
    val resolvedTargetIps: List<String>,
)

data class ModuleRedirectDecision(
    val allowed: Boolean,
    val resolvedUrl: String,
    val host: String,
    val path: String,
    val crossOrigin: Boolean,
    val nextMethod: String,
    val dropRequestBody: Boolean,
    val retainedHeaders: List<String>,
    val blockCode: ModuleBlockCode,
    val reason: String,
)

fun validateModuleDeclaredDomain(domain: String): String = missingNativeCore()

fun parseWebModuleManifest(manifestJson: String, originUrl: String): WebModuleManifestParsed =
    missingNativeCore()

fun evaluateModuleUrlGuard(
    policy: ModuleSandboxPolicy,
    targetUrl: String,
    resolvedIps: List<String>,
    isRedirectFromHttps: Boolean,
): ModuleUrlDecision = missingNativeCore()

fun evaluateModuleRedirectGuard(req: ModuleRedirectRequest): ModuleRedirectDecision =
    missingNativeCore()

data class SourceTrack(
    val title: String,
    val artist: String,
    val album: String,
    val url: String,
)

data class SourceCatalog(
    val version: UInt,
    val name: String,
    val tracks: List<SourceTrack>,
)

fun parseSourceCatalog(text: String): SourceCatalog = missingNativeCore()

fun btPack(pcm: ByteArray, bits: UShort, divisor: UByte): ByteArray = missingNativeCore()

fun btUnpack(block: ByteArray): ByteArray = missingNativeCore()

fun playerStereo(pcm: ByteArray, width: UByte, channels: UByte): ByteArray = missingNativeCore()

class LinkEncoder(
    input: UInt,
    bits: UShort,
    output: UInt,
    kbps: UInt,
) : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun push(bytes: ByteArray, end: Boolean): List<ByteArray> = missingNativeCore()
    override fun close() = Unit
}

class LinkDecoder() : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun decode(packet: ByteArray): ByteArray = missingNativeCore()
    override fun close() = Unit
}

enum class BeatmapObjectKind {
    CIRCLE,
    SLIDER,
    SPINNER,
}

enum class BeatmapSliderKind {
    LINEAR,
    PERFECT_CIRCLE,
    BEZIER,
}

enum class BeatmapPatternKind {
    FLOW,
    JUMP,
    BURST,
    STREAM,
    KICKSLIDER,
    SUSTAIN_SLIDER,
    STACK,
    SPINNER,
}

data class BeatmapPoint(
    val x: Float,
    val y: Float,
)

data class AudioOnset(
    val timeMs: ULong,
    val subdivision: UByte,
    val subBassStrength: Float,
    val midStrength: Float,
    val highStrength: Float,
    val sustainMs: UInt,
    val energyNorm: Float,
)

data class AudioAnalysisProfile(
    val bpm: Float,
    val beatOffsetMs: ULong,
    val durationMs: ULong,
    val energyWindows: List<Float>,
    val onsets: List<AudioOnset>,
)

data class CompiledHitObject(
    val id: UInt,
    val kind: BeatmapObjectKind,
    val sliderKind: BeatmapSliderKind,
    val patternKind: BeatmapPatternKind,
    val timeMs: ULong,
    val endTimeMs: ULong,
    val x: Float,
    val y: Float,
    val endX: Float,
    val endY: Float,
    val repeats: UByte,
    val stackDepth: UByte,
    val comboNumber: UShort,
    val comboColorIndex: UByte,
    val newCombo: Boolean,
    val sliderPoints: List<BeatmapPoint>,
    val pixelLength: Float,
)

data class CursorKeyframe(
    val timeMs: ULong,
    val x: Float,
    val y: Float,
)

data class CompiledBeatmap(
    val seedHash: ULong,
    val bpm: Float,
    val approachRate: Float,
    val circleSize: Float,
    val circleRadiusPx: Float,
    val preemptMs: ULong,
    val fadeInMs: ULong,
    val durationMs: ULong,
    val objects: List<CompiledHitObject>,
    val cursorKeyframes: List<CursorKeyframe>,
)

data class VisibleHitObjectState(
    val id: UInt,
    val kind: BeatmapObjectKind,
    val patternKind: BeatmapPatternKind,
    val x: Float,
    val y: Float,
    val endX: Float,
    val endY: Float,
    val repeats: UByte,
    val comboNumber: UShort,
    val comboColorIndex: UByte,
    val approachProgress: Float,
    val opacity: Float,
    val hitProgress: Float,
    val sliderBall: BeatmapPoint?,
    val sliderActive: Boolean,
    val showReverseEnd: Boolean,
    val sliderPoints: List<BeatmapPoint>,
)

data class HitRippleState(
    val x: Float,
    val y: Float,
    val comboColorIndex: UByte,
    val age: Float,
)

data class BeatmapFrameState(
    val effectiveTimeMs: Long,
    val circleRadiusPx: Float,
    val cursorX: Float,
    val cursorY: Float,
    val cursorTrail: List<BeatmapPoint>,
    val visibleObjects: List<VisibleHitObjectState>,
    val ripples: List<HitRippleState>,
    val comboCount: UInt,
)

class BeatmapEngine private constructor() : AutoCloseable {
    companion object {
        fun fromPcm(
            trackKey: String,
            samplesMono: List<Float>,
            sampleRate: UInt,
            fallbackBpm: Float,
            durationMs: ULong,
            approachRate: Float,
            circleSize: Float,
            densityScale: Float,
        ): BeatmapEngine = missingNativeCore()
    }

    fun compiled(): CompiledBeatmap = missingNativeCore()
    fun frameState(playbackPositionMs: ULong, visualOffsetMs: Int): BeatmapFrameState = missingNativeCore()
    override fun close() = Unit
}

fun analyzeBeatmapAudio(
    samplesMono: List<Float>,
    sampleRate: UInt,
    fallbackBpm: Float,
    durationMs: ULong,
): AudioAnalysisProfile = missingNativeCore()

fun generateCompiledBeatmap(
    trackKey: String,
    analysis: AudioAnalysisProfile,
    audioFingerprint: ULong,
    approachRate: Float,
    circleSize: Float,
    densityScale: Float,
): CompiledBeatmap = missingNativeCore()

data class VisualNote(
    val timeMs: Long,
    val endMs: Long,
    val periodMs: Long,
    val phrase: UInt,
    val energy: Float,
    val kind: UByte,
    val repeats: UByte,
    val combo: UInt,
    val color: UByte,
    val points: List<Float>,
)

class VisualScan(inputFd: Int) : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun scanBatch(): Boolean = missingNativeCore()
    fun compileScore(density: Float): List<VisualNote> = emptyList()
    override fun close() = Unit
}

fun liveVisualScore(samples: List<Float>, density: Float): List<VisualNote> = emptyList()
