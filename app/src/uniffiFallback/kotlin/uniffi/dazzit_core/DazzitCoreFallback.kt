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

data class YoutubeLikeWrite(val videoId: String, val liked: Boolean, val waitMs: Long)

@Suppress("UNUSED_PARAMETER")
class YoutubeLikeQueue(owner: String, saved: String) {
    init { missingNativeCore() }
    fun tap(trackId: String, videoId: String, liked: Boolean, nowMs: Long): Unit = missingNativeCore()
    fun reserve(nowMs: Long): YoutubeLikeWrite? = missingNativeCore()
    fun complete(videoId: String, retry: Boolean, authFailed: Boolean): Unit = missingNativeCore()
    fun paused(): Boolean = missingNativeCore()
    fun snapshot(): String = missingNativeCore()
}

data class StemRequest(
    var root: String, var key: String, var modelRate: UInt, var window: UInt, var overlap: UInt,
    var fft: UInt, var delay: UInt, var padding: UInt, var startMs: ULong, var endMs: ULong, var durationMs: ULong,
)

@Suppress("UNUSED_PARAMETER")
fun prepareStemGraph(source: String, destination: String?): Boolean = missingNativeCore()

@Suppress("UNUSED_PARAMETER")
class StemPreparation(inputFd: Int, request: StemRequest) : AutoCloseable {
    init { missingNativeCore() }
    fun reserve(limit: ULong, free: ULong, playing: String): Unit = missingNativeCore()
    fun progress(): UInt = missingNativeCore()
    fun aligned(): Boolean = missingNativeCore()
    fun input(): ByteArray = missingNativeCore()
    fun commit(output: ByteArray): Unit = missingNativeCore()
    fun commitStem(stem: UByte, output: ByteArray): Boolean = missingNativeCore()
    override fun close() = Unit
}

@Suppress("UNUSED_PARAMETER")
class StemPlayback(root: String, key: String) : AutoCloseable {
    init { missingNativeCore() }
    fun prefetch(): Unit = missingNativeCore()
    fun progress(): UInt = missingNativeCore()
    fun mix(pcm: ByteArray, ptsUs: Long, rate: UInt, channels: UByte, levels: List<Float>): ByteArray? =
        missingNativeCore()
    override fun close() = Unit
}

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
    fun setAutomixActive(active: Boolean): Unit = missingNativeCore()
    fun setDitherActive(active: Boolean): Unit = missingNativeCore()
    fun setDsdDecimating(active: Boolean): Unit = missingNativeCore()
    fun clearSource(): Unit = missingNativeCore()
    fun currentStatus(): OutputStatus = missingNativeCore()
    fun emitTestEvents(): Unit = missingNativeCore()
    override fun close() = Unit
}

data class UsbStreamStats(
    var urbsSubmitted: ULong,
    var urbsCompleted: ULong,
    var framesSent: ULong,
    var bytesSent: ULong,
    var packetErrors: ULong,
    var feedbackCount: ULong,
    var feedbackLast: UInt?,
    var maxGapUs: ULong,
    var lateCompletions: ULong,
    var underruns: UInt,
)

class UsbPcmStream internal constructor() : AutoCloseable {
    fun completedFrames(): ULong = 0uL
    fun pushPcmI32(interleavedMsbI32: List<Int>): UInt = missingNativeCore()
    fun markEof() = Unit
    fun stop() = Unit
    fun bufferedMs(): UInt = 0u
    fun underruns(): UInt = 0u
    fun finishStats(): UsbStreamStats = missingNativeCore()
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

data class UsbFeedStep(
    var frames: UInt,
    var ended: Boolean,
    var transitions: ULong,
    var positionMs: ULong,
    var durationMs: ULong,
)

class UsbDecodeFeed private constructor() : AutoCloseable {
    companion object {
        fun openFd(inputFd: Int, startMs: ULong, endMs: ULong, dacBits: UByte): UsbDecodeFeed = missingNativeCore()
    }

    fun format(): DecodedTrackFormat = missingNativeCore()
    fun queueNextFd(inputFd: Int, startMs: ULong, endMs: ULong): Boolean = missingNativeCore()
    fun dropNext(): Boolean = false
    fun pump(stream: UsbPcmStream, gain: Float?): UsbFeedStep = missingNativeCore()
    fun seekMs(stream: UsbPcmStream, positionMs: ULong): UsbFeedStep = missingNativeCore()
    fun rewind(): Unit = missingNativeCore()
    fun handbackMs(): ULong? = null
    fun pollMeterPcm(watching: Boolean): ByteArray = ByteArray(0)
    override fun close() = Unit
}

data class UsbPcmLevel(val range: VolumeRange, val currentRaw: Short, val fraction: Float, val muted: Boolean)
fun usbPcmLevel(fd: Int, raw: ByteArray, `interface`: UByte, alternate: UByte, fraction: Float, raiseFrom: Short?): UsbPcmLevel? = missingNativeCore()

fun reattachUsbDriver(fd: Int, interfaceNumber: UByte): Boolean = false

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
    var sampleRate: UInt,
    var bitDepth: UByte,
    var channels: UByte,
    var payloadBytes: UShort,
    var sequence: UInt,
)

data class Bpa1DecodedFrame(
    var header: Bpa1FrameHeader,
    var samplesMsbI32: List<Int>,
)

fun bpa1DecodeAudioFrame(frameBytes: ByteArray): Bpa1DecodedFrame = missingNativeCore()

data class ReceiverBufferStats(
    var bufferedMs: UInt,
    var targetMs: UInt,
    var underruns: UInt,
    var freeBytes: UInt,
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
    var search: String?,
    var stream: String?,
    var lyrics: String?,
    var metadata: String?,
)

data class WebModuleManifestParsed(
    var id: String,
    var name: String,
    var version: String,
    var originHost: String,
    var resources: WebModuleResourcesParsed,
    var hasDeclaredDomains: Boolean,
    var domains: List<String>,
)

data class ModuleSandboxPolicy(
    var originHost: String,
    var hasDeclaredDomains: Boolean,
    var declaredDomains: List<String>,
    var userApprovedHosts: List<String>,
    var allowLocalHttp: Boolean,
)

data class ModuleUrlDecision(
    var allowed: Boolean,
    var scheme: String,
    var host: String,
    var path: String,
    var effectivePort: UShort,
    var blockCode: ModuleBlockCode,
    var reason: String,
)

data class ModuleRedirectRequest(
    var policy: ModuleSandboxPolicy,
    var originalUrl: String,
    var statusCode: UShort,
    var locationHeader: String,
    var originalMethod: String,
    var hasRequestBody: Boolean,
    var headerNames: List<String>,
    var resolvedTargetIps: List<String>,
)

data class ModuleRedirectDecision(
    var allowed: Boolean,
    var resolvedUrl: String,
    var host: String,
    var path: String,
    var crossOrigin: Boolean,
    var nextMethod: String,
    var dropRequestBody: Boolean,
    var retainedHeaders: List<String>,
    var blockCode: ModuleBlockCode,
    var reason: String,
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
    var title: String,
    var artist: String,
    var album: String,
    var url: String,
)

data class SourceCatalog(
    var version: UInt,
    var name: String,
    var tracks: List<SourceTrack>,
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
    var x: Float,
    var y: Float,
)

data class AudioOnset(
    var timeMs: ULong,
    var subdivision: UByte,
    var subBassStrength: Float,
    var midStrength: Float,
    var highStrength: Float,
    var sustainMs: UInt,
    var energyNorm: Float,
)

data class AudioAnalysisProfile(
    var bpm: Float,
    var beatOffsetMs: ULong,
    var durationMs: ULong,
    var energyWindows: List<Float>,
    var onsets: List<AudioOnset>,
)

data class CompiledHitObject(
    var id: UInt,
    var kind: BeatmapObjectKind,
    var sliderKind: BeatmapSliderKind,
    var patternKind: BeatmapPatternKind,
    var timeMs: ULong,
    var endTimeMs: ULong,
    var x: Float,
    var y: Float,
    var endX: Float,
    var endY: Float,
    var repeats: UByte,
    var stackDepth: UByte,
    var comboNumber: UShort,
    var comboColorIndex: UByte,
    var newCombo: Boolean,
    var sliderPoints: List<BeatmapPoint>,
    var pixelLength: Float,
)

data class CursorKeyframe(
    var timeMs: ULong,
    var x: Float,
    var y: Float,
)

data class CompiledBeatmap(
    var seedHash: ULong,
    var bpm: Float,
    var approachRate: Float,
    var circleSize: Float,
    var circleRadiusPx: Float,
    var preemptMs: ULong,
    var fadeInMs: ULong,
    var durationMs: ULong,
    var objects: List<CompiledHitObject>,
    var cursorKeyframes: List<CursorKeyframe>,
)

data class VisibleHitObjectState(
    var id: UInt,
    var kind: BeatmapObjectKind,
    var patternKind: BeatmapPatternKind,
    var x: Float,
    var y: Float,
    var endX: Float,
    var endY: Float,
    var repeats: UByte,
    var comboNumber: UShort,
    var comboColorIndex: UByte,
    var approachProgress: Float,
    var opacity: Float,
    var hitProgress: Float,
    var sliderBall: BeatmapPoint?,
    var sliderActive: Boolean,
    var showReverseEnd: Boolean,
    var sliderPoints: List<BeatmapPoint>,
)

data class HitRippleState(
    var x: Float,
    var y: Float,
    var comboColorIndex: UByte,
    var age: Float,
)

data class BeatmapFrameState(
    var effectiveTimeMs: Long,
    var circleRadiusPx: Float,
    var cursorX: Float,
    var cursorY: Float,
    var cursorTrail: List<BeatmapPoint>,
    var visibleObjects: List<VisibleHitObjectState>,
    var ripples: List<HitRippleState>,
    var comboCount: UInt,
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
    var timeMs: Long,
    var endMs: Long,
    var periodMs: Long,
    var phrase: UInt,
    var energy: Float,
    var kind: UByte,
    var repeats: UByte,
    var combo: UInt,
    var color: UByte,
    var points: List<Float>,
    var accents: List<Float>,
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


data class MixEdges(
    var trimStartMs: ULong,
    var trimEndMs: ULong,
    var introImmediate: Boolean,
    var introSilenceVerified: Boolean,
    var introAttackSharpness: Float,
    var introBassRatio: Float,
    var outroBassRatio: Float,
    var introVocalDensity: Float,
    var outroVocalDensity: Float,
    var introRhythmDensity: Float,
    var outroRhythmDensity: Float,
    var introBrightness: Float,
    var outroBrightness: Float,
    var outroFadeSlope: Float,
    var introRmsDb: Float,
    var outroRmsDb: Float,
    var introSustained: Boolean,
)

fun analyzeMixEdges(fd: Int): MixEdges? = missingNativeCore()
fun analyzeStreamIntro(bytes: ByteArray): ULong? = missingNativeCore()

enum class AutoMixRateMismatchPolicy { SEAMLESS_RESAMPLE, STRICT_NATIVE_RELOCK }
enum class AutoMixPhase {
    SOLO_BIT_PERFECT, BUFFERING_MIX, PRE_CUEING, CROSSFADING, POST_MIX_HANDOFF, MIX_SKIPPED_NATIVE_RATE,
}

data class MixRateDecision(
    var allowCrossfade: Boolean, var needsResample: Boolean, var skipForNativeRate: Boolean,
    var forceProcessing: Boolean, var phase: AutoMixPhase,
)

fun automixDecideRatePolicy(
    policy: AutoMixRateMismatchPolicy, deckA: AudioFormat, deckB: AudioFormat, exclusiveHardwareSink: Boolean,
): MixRateDecision = missingNativeCore()

fun automixSnapToPhraseMs(
    targetMs: ULong, durationMs: ULong, bpm: Float, firstBeatOffsetMs: ULong, phraseBars: UByte,
): ULong = missingNativeCore()

data class MixEnvelope(
    var progress: Float, var endProgress: Float, var gainA: Float, var gainB: Float,
    var endGainA: Float, var endGainB: Float, var equalPower: Boolean, var matchGain: Float,
)

data class MixDeckFxParams(
    var lpCutoffHz: Float,
    var hpCutoffHz: Float,
    var lowShelfDb: Float,
    var midDb: Float,
    var highShelfDb: Float,
    var muteLows: Boolean,
    var muteMids: Boolean,
    var muteHighs: Boolean,
    var wet: Float,
)

class MixTransition(source: AudioFormat, output: AudioFormat, light: Boolean) : AutoCloseable {
    fun offer(pcm: ByteArray): Boolean = missingNativeCore()
    fun queuedFrames(): UInt = missingNativeCore()
    fun incoming(frames: UInt, tempo: Float): ByteArray = missingNativeCore()
    fun blend(outgoing: ByteArray, incoming: ByteArray, envelope: MixEnvelope): ByteArray = missingNativeCore()
    fun blendWithFx(
        outgoing: ByteArray,
        incoming: ByteArray,
        envelope: MixEnvelope,
        fxA: MixDeckFxParams,
        fxB: MixDeckFxParams,
        vocalDuck: Float,
        echoBpm: Float,
        echoWet: Float,
    ): ByteArray = missingNativeCore()
    fun phase(): AutoMixPhase = missingNativeCore()
    fun playedFrames(): ULong = missingNativeCore()
    fun handoff(): ByteArray = missingNativeCore()
    override fun close() = Unit
}

class MixUsbConverter(source: AudioFormat, output: AudioFormat) : AutoCloseable {
    fun convert(pcm: ByteArray, finish: Boolean): ByteArray = missingNativeCore()
    override fun close() = Unit
}

class AutomixWsola(sampleRate: UInt, channels: UByte) : AutoCloseable {
    fun pushAndStretch(input: ByteArray, outputFrames: UInt, tempoRatio: Float): ByteArray = missingNativeCore()
    fun recommendedInputFrames(outputFrames: UInt, tempoRatio: Float): UInt = missingNativeCore()
    fun consumedSourceFrames(): ULong = missingNativeCore()
    fun reset(): Unit = missingNativeCore()
    override fun close() = Unit
}

class AutomixDualDeck(sampleRate: UInt, channels: UByte) : AutoCloseable {
    fun phase(): AutoMixPhase = missingNativeCore()
    fun setPhase(phase: AutoMixPhase): Unit = missingNativeCore()
    fun isForcingProcessing(): Boolean = missingNativeCore()
    fun mixBlock(deckA: List<Float>, deckB: List<Float>, progress: Float, bassSwap: Boolean): List<Float> = missingNativeCore()
    fun reset(): Unit = missingNativeCore()
    override fun close() = Unit
}

enum class DsdOutputMode { AUTO_DOP, NATIVE_RAW, PCM_DECIMATED }

enum class LyricBackendKind { WHISPER_GGML, ONNX_INT8, SILERO_VAD }

enum class LyricLanguagePack { MULTILINGUAL, ENGLISH, JAPANESE, KOREAN, MANDARIN }

enum class LyricModelTier { FASTEST, BALANCED, BEST }

enum class OutputMode { BIT_PERFECT_EXCLUSIVE, MANAGED_MIXER }

enum class UsbSyncType { ASYNC, ADAPTIVE, SYNCHRONOUS, NONE }

sealed class PeerInfo {
    object UsbAoa : PeerInfo()
    data class Network(val addr: String) : PeerInfo()
    object WifiDirect : PeerInfo()
}

sealed class PlayerException(message: String) : Exception(message) {
    class Decode(val msg: String) : PlayerException(msg)
    class Output(val msg: String) : PlayerException(msg)
    class UsbHardware(val msg: String) : PlayerException(msg)
    class Network(val msg: String) : PlayerException(msg)
    class Auth(val msg: String) : PlayerException(msg)
    class Extractor(val msg: String) : PlayerException(msg)
    class Io(val msg: String) : PlayerException(msg)
    class InvalidPreset(val msg: String) : PlayerException(msg)
}

data class AlignmentVerification(
    var verified: Boolean,
    var sampleOffset: Long,
    var offsetMs: Double,
    var confidence: Float,
    var peakMargin: Float,
    var loudnessGainDb: Float,
    var referenceRmsDbfs: Float,
    var candidateRmsDbfs: Float,
    var reason: String,
)

data class DecodedTrackFormat(
    var sampleRate: UInt,
    var channels: UByte,
    var bitDepth: UShort,
    var durationMs: ULong,
)

data class EstimatedWord(
    var text: String,
    var startMs: Long,
    var endMs: Long,
)

data class FitOptions(
    var advanced: Boolean,
    var shelves: Boolean,
    var bands: UInt,
    var lowHz: Float,
    var highHz: Float,
    var minQ: Float,
    var maxQ: Float,
    var cutDb: Float,
    var boostDb: Float,
    var strength: Float,
)

data class FitResult(
    var preset: PeqPreset,
    var beforeDb: Float,
    var afterDb: Float,
)

data class LineEstimate(
    var index: Int,
    var startMs: Long,
    var endMs: Long,
    var confidence: Float,
    var words: List<EstimatedWord>,
    var wordConfidence: Float,
)

data class LyricLine(
    var ms: ULong,
    var text: String,
)

data class LyricModelSpec(
    var modelId: String,
    var filename: String,
    var approxSizeMb: UInt,
    var backend: LyricBackendKind,
    var supportsDtw: Boolean,
    var sharedAcrossPacks: Boolean,
)

data class RateRange(
    var minHz: UInt,
    var maxHz: UInt,
    var stepHz: UInt,
)

data class RouteDecision(
    var languagePack: LyricLanguagePack,
    var modelId: String,
    var reason: String,
)

data class SongTiming(
    var candidate: Int,
    var lines: List<LineEstimate>,
    var offsetMs: Int,
    var driftPpm: Int,
    var suggestOnly: Boolean,
    var wrongVersion: Boolean,
)

data class SyncedLyricLine(
    var timestampMs: ULong,
    var text: String,
    var languagePack: LyricLanguagePack,
    var modelId: String,
)

data class TagEdit(
    var title: String,
    var artist: String,
    var album: String,
    var cover: ByteArray?,
)

data class TimingSource(
    var lines: List<TimingSourceLine>,
    var online: Boolean,
)

data class TimingSourceLine(
    var text: String,
    var startMs: Long?,
    var endMs: Long?,
    var wordStarts: List<Long>,
)

data class MqaSource(
    var originalSampleRate: UInt?,
)

data class TrackTags(
    var lyrics: String,
    var title: String,
    var artist: String,
    var album: String,
    var seconds: ULong,
    var sampleRate: UInt,
    var bits: UByte,
    var mqa: MqaSource?,
)

data class UsbAudioAltSetting(
    var interfaceNumber: UByte,
    var altSetting: UByte,
    var channels: UByte,
    var subslotBytes: UByte,
    var bitResolution: UByte,
    var isPcm: Boolean,
    var isRawDsd: Boolean,
    var endpointAddress: UByte,
    var maxPacketSize: UShort,
    var interval: UByte,
    var sync: UsbSyncType,
    var feedbackEndpoint: UByte?,
    var feedbackMaxPacket: UShort,
)

data class UsbControlRequest(
    var requestType: UByte,
    var request: UByte,
    var value: UShort,
    var index: UShort,
    var length: UShort,
)

data class UsbDacInfo(
    var vendorId: UShort,
    var productId: UShort,
    var uacVersion: UByte,
    var audioControlInterface: UByte,
    var clockSourceId: UByte?,
    var clockRateWritable: Boolean,
    var featureUnitId: UByte?,
    var hasHardwareVolume: Boolean,
    var volumeChannels: ByteArray,
    var hasHardwareMute: Boolean,
    var altSettings: List<UsbAudioAltSetting>,
)

data class VocalSegment(
    var startMs: ULong,
    var endMs: ULong,
    var peakRms: Float,
)

data class VolumeRange(
    var minRaw: Short,
    var maxRaw: Short,
    var stepRaw: UShort,
    var minDb: Float,
    var maxDb: Float,
    var stepDb: Float,
)

interface LyricProgressCallback {
    fun onProgress(timestampMs: ULong, lrcLine: String, progressFraction: Float)
}

interface TimingBudget {
    fun canContinue(): Boolean
}

fun lyricClipPcm(inputFd: Int, startMs: ULong, durationMs: ULong, fadeOutMs: ULong): ByteArray =
    missingNativeCore()

class RustDecoder private constructor() : AutoCloseable {
    companion object {
        fun openFd(inputFd: Int, hintExt: String): RustDecoder = missingNativeCore()
    }

    fun format(): DecodedTrackFormat = missingNativeCore()
    fun isEof(): Boolean = missingNativeCore()
    fun positionMs(): ULong = missingNativeCore()
    fun readF32Bytes(maxFrames: UInt): ByteArray = missingNativeCore()
    fun seekMs(positionMs: ULong): ULong = missingNativeCore()
    override fun close() = Unit
}

class LyricPcmScan(sources: List<TimingSource>) : AutoCloseable {
    fun pushPcm(pcm: ByteArray): Boolean = missingNativeCore()
    fun finish(budget: TimingBudget): SongTiming? = missingNativeCore()
    override fun close() = Unit
}

fun analyzeLyricTiming(fd: Int, sources: List<TimingSource>, budget: TimingBudget): SongTiming? = missingNativeCore()

fun eqBandLimit(): UInt = missingNativeCore()

fun eqPreview(preset: PeqPreset): List<Float> = missingNativeCore()

fun exportPeqText(preset: PeqPreset): String = missingNativeCore()

fun fitEqualizer(measured: List<Float>, target: List<Float>, options: FitOptions): FitResult = missingNativeCore()

fun graphicEq(gains: List<Float>): PeqPreset = missingNativeCore()

fun inspectMusic(fd: Int): TrackTags? = missingNativeCore()

fun measurementCurve(text: String): List<Float> = missingNativeCore()

fun parseLrc(text: String): List<LyricLine> = missingNativeCore()

fun parsePeqText(name: String, text: String): PeqPreset = missingNativeCore()

fun parseUsbDescriptors(raw: ByteArray): UsbDacInfo = missingNativeCore()

fun peqRecommendedPreampDb(preset: PeqPreset, sampleRate: UInt): Float = missingNativeCore()

fun peqResponseDb(preset: PeqPreset, sampleRate: UInt, freqHz: Float): Float = missingNativeCore()

fun smartLyricAlignPlainLyrics(
    plainLines: List<String>,
    pcm16kMono: List<Float>,
    installedModelIds: List<String>,
    callback: LyricProgressCallback,
): List<SyncedLyricLine> = missingNativeCore()

fun smartLyricBackendsStatus(): String = missingNativeCore()

fun smartLyricFormatTimestamp(ms: ULong): String = missingNativeCore()

fun smartLyricModelCatalog(): List<LyricModelSpec> = missingNativeCore()

fun smartLyricRequiredModels(selectedModelIds: List<String>): List<String> = missingNativeCore()

fun smartLyricRouteLine(line: String, installedModelIds: List<String>): RouteDecision = missingNativeCore()

fun smartLyricSegmentVocals(pcm16kMono: List<Float>): List<VocalSegment> = missingNativeCore()

fun standardRatesIn(ranges: List<RateRange>): List<UInt> = missingNativeCore()

fun tagCopy(path: String, edit: TagEdit): Unit = missingNativeCore()

fun uac2DbToRawQ8(gainDb: Float): Short = missingNativeCore()

fun uac2GetCurrentRateRequest(info: UsbDacInfo): UsbControlRequest = missingNativeCore()

fun uac2GetRateRangeRequest(info: UsbDacInfo, length: UShort): UsbControlRequest = missingNativeCore()

fun uac2GetVolumeRangeRequest(info: UsbDacInfo, channel: UByte, length: UShort): UsbControlRequest = missingNativeCore()

fun uac2GetVolumeRequest(info: UsbDacInfo, channel: UByte): UsbControlRequest = missingNativeCore()

fun uac2ParseCurrentRate(bytes: ByteArray): UInt = missingNativeCore()

fun uac2ParseRateRanges(bytes: ByteArray): List<RateRange> = missingNativeCore()

fun uac2ParseVolumeDb(bytes: ByteArray): Float = missingNativeCore()

fun uac2ParseVolumeRanges(bytes: ByteArray): List<VolumeRange> = missingNativeCore()

fun uac2RangeResponseLength(firstBytes: ByteArray): UShort = missingNativeCore()

fun uac2VolumeRangeResponseLength(firstBytes: ByteArray): UShort = missingNativeCore()

fun usbPlayTestTone(
    fd: Int,
    rawDescriptors: ByteArray,
    sampleRate: UInt,
    bitDepth: UByte,
    seconds: UByte,
    useFeedback: Boolean,
): String = missingNativeCore()

fun usbSetHardwareMute(fd: Int, rawDescriptors: ByteArray, muted: Boolean): Unit = missingNativeCore()

fun usbSetHardwareVolume(fd: Int, rawDescriptors: ByteArray, gainDb: Float): Unit = missingNativeCore()

fun verifyQualityUpgradeAlignment(
    referenceMono: List<Float>,
    candidateMono: List<Float>,
    sampleRate: UInt,
    maxLagSamples: UInt,
    minConfidence: Float,
): AlignmentVerification = missingNativeCore()

data class NativeOutputFacts(
    var sampleRate: UInt,
    var channels: UByte,
    var bitDepth: UShort,
    var isFloat: Boolean,
    var isExclusive: Boolean,
    var sharingMode: Int,
    var deviceId: Int,
    var framesPerBurst: UInt,
    var bufferSizeFrames: UInt,
    var isAaudio: Boolean,
)

data class PlaybackEq(
    val left: PeqPreset,
    val right: PeqPreset,
    val leftTrimDb: Float,
    val rightTrimDb: Float,
)

class RustPlaybackEngine private constructor() : AutoCloseable {
    companion object {
        fun newNative(weakDevice: Boolean, deviceId: Int?): RustPlaybackEngine = missingNativeCore()
    }

    fun openFd(inputFd: Int, hintExt: String, startMs: ULong, endMs: ULong): DecodedTrackFormat =
        missingNativeCore()

    fun queueNextFd(inputFd: Int, hintExt: String, startMs: ULong, endMs: ULong): Boolean =
        missingNativeCore()

    fun play(): Unit = missingNativeCore()
    fun pause(): Unit = missingNativeCore()
    fun resume(): Unit = missingNativeCore()
    fun stop(): Unit = missingNativeCore()
    fun seekMs(positionMs: ULong): ULong = missingNativeCore()
    fun setDspPeq(preset: PlaybackEq?): Unit = missingNativeCore()
    fun setDspDazzhhh(session: DazzhhhSession?): Unit = missingNativeCore()
    fun setDspDazzmosphere(
        enabled: Boolean, angle: Float, distance: Float, room: Float, head: Float, shadow: Float,
    ): Unit = missingNativeCore()
    fun setDspCrossfeed(level: UByte): Unit = missingNativeCore()
    fun setDspLoudness(enabled: Boolean, volumeDb: Float, strength: Float, referenceDb: Float): Unit = missingNativeCore()
    fun setDspLimiter(enabled: Boolean, ceilingDb: Float, lookaheadMs: Float, releaseMs: Float): Unit = missingNativeCore()
    fun setDspReplayGain(enabled: Boolean, gainDb: Float, glide: Boolean): Unit = missingNativeCore()
    fun setDspTubeAmp(enabled: Boolean, topology: UByte, drive: Float, biasAsymmetry: Float, transformerWarmth: Float, wetMix: Float): Unit = missingNativeCore()
    fun setDspR2rDac(enabled: Boolean, topology: UByte, ladderTexture: Float, nosRolloff: Float, analogWarmth: Float, wetMix: Float): Unit = missingNativeCore()
    fun setDspDynamics(compressorMode: UByte, softLimiter: Boolean, channelBalance: Float): Unit = missingNativeCore()
    fun setDspImpulsePcm(enabled: Boolean, sampleRate: UInt, channels: UByte, pcmLeBytes: ByteArray): Unit = missingNativeCore()
    fun gaplessTransitionCount(): ULong = missingNativeCore()
    fun pollMeterPcm(watching: Boolean): ByteArray = missingNativeCore()
    fun setVolumeLinear(gain: Float): Unit = missingNativeCore()
    fun positionMs(): ULong = missingNativeCore()
    fun durationMs(): ULong = missingNativeCore()
    fun isPlaying(): Boolean = missingNativeCore()
    fun isEof(): Boolean = missingNativeCore()
    fun isDspActive(): Boolean = missingNativeCore()
    fun underrunCount(): UInt = missingNativeCore()
    fun grantedOutputFacts(): NativeOutputFacts? = missingNativeCore()
    override fun close() = Unit
}

class RustSnippetPlayer() : AutoCloseable {
    init { missingNativeCore() }
    fun prepareFile(path: String, searchStartMs: ULong, maxWindowMs: ULong, skipLeadingSilence: Boolean): String = missingNativeCore()
    fun playSlice(startMs: ULong, endMs: ULong): Unit = missingNativeCore()
    fun stop(): Unit = missingNativeCore()
    fun clear(): Unit = missingNativeCore()
    fun statusJson(): String = missingNativeCore()
    fun slicePcm16Bytes(startMs: ULong, endMs: ULong): ByteArray = missingNativeCore()
    override fun close() = Unit
}

class RustCuePreviewEngine() : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun load(
        path: String,
        mainKind: String,
        mainDeviceId: Int,
        mainUsbBus: UByte,
        mainUsbAddr: UByte,
        cueKind: String,
        cueDeviceId: Int,
        cueUsbBus: UByte,
        cueUsbAddr: UByte,
        cueUsbDescriptors: ByteArray,
    ): String = missingNativeCore()

    fun play(): Unit = missingNativeCore()
    fun pause(): Unit = missingNativeCore()
    fun seekMs(positionMs: ULong): ULong = missingNativeCore()
    fun setVolume(volume: Float): Unit = missingNativeCore()
    fun stop(): Unit = missingNativeCore()
    fun statusJson(): String = missingNativeCore()
    override fun close() = Unit
}

class RustDspImpulse(rate: UInt, channels: UByte, pcm: ByteArray, outputRate: UInt) : AutoCloseable {
    init {
        missingNativeCore()
    }
    override fun close() = Unit
}

data class DazzhhhReading(val noiseDb: List<Float>, val helpDb: List<Float>, val leakage: Boolean)

class DazzhhhSession : AutoCloseable {
    init { missingNativeCore() }
    fun playing(): Boolean = missingNativeCore()
    fun listen(pcm: ByteArray, strength: Float, isolationDb: Float, shadow: Float, volume: Float): DazzhhhReading =
        missingNativeCore()
    fun stop(): Unit = missingNativeCore()
    override fun close() = Unit
}

class RustDspChainHandle(sampleRate: UInt, channels: UByte) : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun setPeq(preset: PlaybackEq?): Unit = missingNativeCore()
    fun setDazzhhh(session: DazzhhhSession?): Unit = missingNativeCore()
    fun setDazzmosphere(
        enabled: Boolean, angle: Float, distance: Float, room: Float, head: Float, shadow: Float,
    ): Unit = missingNativeCore()
    fun setCrossfeed(level: UByte): Unit = missingNativeCore()
    fun setLoudness(enabled: Boolean, volumeDb: Float, strength: Float, referenceDb: Float): Unit = missingNativeCore()
    fun setLimiter(enabled: Boolean, ceilingDb: Float, lookaheadMs: Float, releaseMs: Float): Unit = missingNativeCore()
    fun setReplayGain(enabled: Boolean, gainDb: Float, glide: Boolean): Unit = missingNativeCore()
    fun setTubeAmp(enabled: Boolean, topology: UByte, drive: Float, bias: Float, warmth: Float, wet: Float): Unit = missingNativeCore()
    fun setR2rDac(enabled: Boolean, topology: UByte, texture: Float, rolloff: Float, warmth: Float, wet: Float): Unit = missingNativeCore()
    fun setDynamics(mode: UByte, softLimiter: Boolean, balance: Float): Unit = missingNativeCore()
    fun setImpulse(impulse: RustDspImpulse?): Unit = missingNativeCore()
    fun isActive(): Boolean = missingNativeCore()
    fun blockAddress(): ULong = missingNativeCore()
    fun blockSamples(): UInt = missingNativeCore()
    fun processBlock(count: UInt): Boolean = missingNativeCore()
    fun resetDazzmosphere(): Unit = missingNativeCore()
    fun drainBlock(): UInt = missingNativeCore()
    fun reset(): Unit = missingNativeCore()
    override fun close() = Unit
}

class RustDsdModulator(
    inputRate: UInt,
    dsdMultiplier: UShort,
    dopMode: Boolean,
) : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun processF32ToI32Words(pcmF32Bytes: ByteArray): List<Int> = missingNativeCore()
    fun reset(): Unit = missingNativeCore()
    override fun close() = Unit
}

class RustTelemetryBus() : AutoCloseable {
    init {
        missingNativeCore()
    }

    fun pushF32Bytes(pcm: ByteArray, sampleRate: UInt, channels: UByte): Unit = missingNativeCore()
    fun snapshotJson(binCount: UInt): String = missingNativeCore()
    fun reset(): Unit = missingNativeCore()
    override fun close() = Unit
}

fun rustChooseMixStyleJson(
    profileAJson: String,
    profileBJson: String,
    historyJson: String,
): String = missingNativeCore()

// Offline analysis
data class MixEstimate(
    val bpm: Float, val firstBeatOffsetMs: Long, val bpmConfidence: Float,
    val camelotKey: String?, val keyConfidence: Float, val rmsDb: Float,
)

data class TrackSpectrum(val matrix: ByteArray, val cutoffHz: Float?)

data class SampledChannel(val peakDb: Float, val rmsDb: Float, val crestDb: Float, val dynamicRange: Int)

data class SampledGap(val startMs: Long, val endMs: Long)

data class SampledReport(
    val spectrum: TrackSpectrum, val leftMatrix: ByteArray, val rightMatrix: ByteArray,
    val left: SampledChannel, val right: SampledChannel, val gaps: List<SampledGap>,
    val leadingSec: Float, val trailingSec: Float, val stereoCorrelation: Float,
    val balanceDb: Float, val sideMidDb: Float, val subsonicDb: Float, val bassDb: Float,
    val midDb: Float, val trebleDb: Float, val peakDb: Float, val peakAtMs: Long,
    val truePeakDbtp: Float, val truePeakAtMs: Long, val dcOffsetPct: Float,
    val rmsDb: Float, val dynamicRange: Int, val integratedLufs: Float,
    val loudnessRangeLu: Float, val plrDb: Float, val maxMomentaryLufs: Float,
    val maxMomentaryAtMs: Long, val suggestedTrackGainDb: Float, val headroomDb: Float,
    val afterSuggestedGainDbtp: Float, val afterTagGainDbtp: Float?, val clippingEvents: Int,
)

class MixPcmScan(startMs: Long) : AutoCloseable {
    init { missingNativeCore() }
    fun push(pcm: ByteArray, frames: Int, rate: Int, channels: Int): Boolean = missingNativeCore()
    fun finish(cleanEnd: Boolean): MixEstimate? = missingNativeCore()
    override fun close() = Unit
}

class SpectrumScan(columns: Int, bins: Int, detailed: Boolean) : AutoCloseable {
    init { missingNativeCore() }
    fun push(pcm: ByteArray, frames: Int, rate: Int, channels: Int): Boolean = missingNativeCore()
    fun finishSpectrum(): TrackSpectrum? = missingNativeCore()
    fun step(durationMs: Long): Boolean = missingNativeCore()
    fun finishReport(durationMs: Long, tagGainDb: Float?): SampledReport? = missingNativeCore()
    override fun close() = Unit
}

fun rustSolveGeqToPeq(gainsDb: List<Float>): PeqPreset = missingNativeCore()

fun rustParsePlaylistText(formatHint: String, text: String): String = missingNativeCore()

fun rustExportRecapCode(payloadJson: String): String = missingNativeCore()

fun rustDecodeRecapCode(code: String): String = missingNativeCore()

fun rustYtBuildPlayerRequest(videoId: String, client: String, visitorData: String?): String = missingNativeCore()

fun rustYtBuildVisitorRequest(): String = missingNativeCore()

fun rustYtParseVisitor(responseJson: String): String? = missingNativeCore()

class PersonalSongPreview : AutoCloseable {
    fun handle(): UInt? = null
    fun accept(liveHandle: UInt): UInt? = null
    fun acceptOnline(liveHandle: UInt): UInt? = null
    fun cancel() = Unit
    override fun close() = Unit
}

fun revealPersonalSong(eligible: List<UInt>, position: UInt): PersonalSongPreview? = null

fun revealDrawSong(origins: ByteArray, onlineFirst: Boolean, slot: UInt, random: UInt): PersonalSongPreview? = null

fun rustYtCastStream(
    responseJson: String,
    videoId: String,
    allowWebm: Boolean,
    requiredItag: UInt,
    maxBitrateBps: UInt,
    nowEpochS: ULong,
): String? = missingNativeCore()

fun rustYtParsePlayerStreams(
    responseJson: String,
    preferOpus: Boolean,
    maxBitrateBps: UInt,
): String = missingNativeCore()

fun rustParseOsuBeatmapJson(rawOsu: String): String = missingNativeCore()

enum class RemoteSignal { PAUSE, RESUME, PLAYING, PAUSED, IDLE }

@Suppress("UNUSED_PARAMETER")
class RemotePolicy(controller: Boolean, localNonce: ByteArray, peerNonce: ByteArray, nowMs: ULong) : AutoCloseable {
    fun encode(signal: RemoteSignal, nowMs: ULong): ByteArray? = null
    fun accept(frame: ByteArray, nowMs: ULong): RemoteSignal? = null
    fun revoke() = Unit
    override fun close() = Unit
}

enum class DualDazzResult { CHECKING, UNAVAILABLE, UNSTABLE, SILENT_PROGRESS }

@Suppress("UNUSED_PARAMETER")
class DualDazzProbe(wiredId: Int, bluetoothId: Int) : AutoCloseable {
    fun sample(): DualDazzResult = DualDazzResult.UNAVAILABLE
    override fun close() = Unit
}

fun syncHistory(profile: String): String? = null
fun syncUndo(previous: String, current: String, writer: String): String? = null
fun syncMerge(local: String, incoming: String): String? = null
data class SyncUpdate(var profile: String, var links: Map<String, String>)
fun syncUpdate(
    profile: String, device: String, base: String?, facts: String, links: Map<String, String>,
): SyncUpdate? = null
fun syncCollapse(profile: String, device: String, links: Map<String, String>): SyncUpdate? = null
fun syncView(profile: String, library: String): String? = null

fun syncIdentity(): ByteArray? = null
fun syncListen(identity: ByteArray, local: String, peer: ByteArray?): ProfileLink? = null
fun syncConnect(
    identity: ByteArray,
    local: String,
    address: String,
    port: UShort,
    peer: ByteArray?,
    invitation: String?,
): ProfileLink? = null

class ProfileLink private constructor() : AutoCloseable {
    fun port(): UShort = 0u
    fun invitation(): String? = null
    fun authenticate(): String? = null
    fun confirm(): ByteArray? = null
    fun exchange(profile: String): String? = null
    fun cancel() = Unit
    override fun close() = Unit
}

fun syncPortableSetting(key: String, value: String): Boolean = false
