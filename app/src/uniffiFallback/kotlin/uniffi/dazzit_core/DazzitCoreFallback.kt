package uniffi.dazzit_core

import app.dazzit.player.core.FilterKind as CoreFilterKind
import app.dazzit.player.core.dsp.Biquad
import app.dazzit.player.core.dsp.PeqEngine
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh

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
    var beforeDb: Float,
    var afterDb: Float,
    var preset: PeqPreset,
)

data class SourceTrack(
    var title: String,
    var url: String,
    var artist: String,
    var album: String,
)

data class SourceCatalog(
    var version: UInt,
    var name: String,
    var tracks: List<SourceTrack>,
)

interface PlaybackObserver {
    fun onStateChanged(state: PlaybackState)
    fun onTrackEnded()
    fun onOutputStatusChanged(status: OutputStatus)
    fun onStreamStats(bufferMs: UInt, underruns: UInt)
    fun onError(message: String)
}

fun helloFromRust(): String = missingNativeCore()

fun parsePeqText(name: String, text: String): PeqPreset {
    val parsed = PeqEngine.parseText(name, text)
    return PeqPreset(
        name = parsed.name,
        preampDb = parsed.preampDb,
        bands = parsed.bands.map { b ->
            PeqBand(
                enabled = b.enabled,
                kind = FilterKind.valueOf(b.kind.name),
                freqHz = b.freqHz,
                gainDb = b.gainDb,
                q = b.q,
            )
        },
    )
}

fun eqBandLimit(): UInt = PeqEngine.MAX_BANDS.toUInt()

fun graphicEq(gains: List<Float>): PeqPreset {
    val count = gains.size.coerceIn(1, PeqEngine.MAX_BANDS)
    val q = if (count <= 1) {
        1.0f
    } else {
        val bwOctaves = 9.0 / (count - 1).toDouble()
        val half = ln(2.0) * 0.5 * bwOctaves
        (1.0 / (2.0 * sinh(half))).coerceIn(0.5, 20.0).toFloat()
    }
    val bands = List(count) { i ->
        val freqHz = if (count == 1) {
            1000.0f
        } else {
            (31.25 * (16_000.0 / 31.25).pow(i.toDouble() / (count - 1).toDouble())).toFloat()
        }
        val raw = gains.getOrNull(i) ?: 0.0f
        val gainDb = if (raw.isFinite()) raw.coerceIn(-40.0f, 40.0f) else 0.0f
        PeqBand(
            enabled = true,
            kind = FilterKind.PEAKING,
            freqHz = freqHz,
            gainDb = gainDb,
            q = q,
        )
    }
    return PeqPreset(name = "Graphic $count-band", preampDb = 0.0f, bands = bands)
}

fun eqPreview(preset: PeqPreset): List<Float> {
    val fs = 48_000.0
    val filters = preset.bands
        .filter { it.enabled }
        .mapNotNull { b ->
            Biquad.design(
                kind = CoreFilterKind.valueOf(b.kind.name),
                fs = fs,
                f0 = b.freqHz.toDouble(),
                gainDb = b.gainDb.toDouble(),
                q = b.q.toDouble(),
            )
        }
    val raw = DoubleArray(121)
    var peak = 0.0
    for (i in 0..120) {
        val f = minOf(20.0 * 10.0.pow(i.toDouble() / 40.0), 20_000.0)
        var sum = 0.0
        for (b in filters) {
            sum += b.responseDb(fs, f)
        }
        if (sum > peak) peak = sum
        raw[i] = sum
    }
    val guard = minOf(preset.preampDb.toDouble(), -peak)
    val out = ArrayList<Float>(122)
    out.add(guard.toFloat())
    for (v in raw) {
        out.add((v + guard).toFloat())
    }
    return out
}

fun measurementCurve(text: String): List<Float> {
    fun invalid(): Nothing =
        throw IllegalArgumentException("Expected ascending frequency and dB columns spanning 1 kHz")
    val rows = ArrayList<Pair<Float, Float>>()
    for (rawLine in text.lines()) {
        val line = rawLine.trim().trimStart('\uFEFF')
        if (line.isEmpty() || line.startsWith('#') || line.startsWith('*') || line.startsWith(';')) {
            continue
        }
        val cells = line.split(' ', '\t', ',', ';').filter { it.isNotEmpty() }
        val hz = cells.getOrNull(0)?.toFloatOrNull() ?: continue
        if (hz == 0f) continue
        val db = cells.getOrNull(1)?.toFloatOrNull() ?: invalid()
        if (!hz.isFinite() || hz < 0f || !db.isFinite() || abs(db) > 300f) {
            invalid()
        }
        val last = rows.lastOrNull()
        if (last != null && last.first >= hz) {
            invalid()
        }
        rows.add(hz to db)
    }
    if (rows.size < 3 || rows.first().first >= 1000f || rows.last().first <= 1000f) {
        invalid()
    }
    fun at(hz: Float): Float {
        if (hz < rows.first().first || hz > rows.last().first) return Float.NaN
        var lo = 0
        var hi = rows.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (rows[mid].first < hz) lo = mid + 1 else hi = mid
        }
        val idx = lo.coerceAtLeast(1)
        val (x, a) = rows[idx - 1]
        val (y, b) = rows[idx]
        return a + (b - a) * (ln(hz / x) / ln(y / x))
    }
    val base = at(1000f)
    return List(121) { i ->
        val freq = minOf(20f * 10f.pow(i / 40f), 20_000f)
        at(freq) - base
    }
}

fun fitEqualizer(measured: List<Float>, target: List<Float>, options: FitOptions): FitResult =
    missingNativeCore()

fun parseSourceCatalog(body: String): SourceCatalog = missingNativeCore()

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
