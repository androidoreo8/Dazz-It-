package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioFormat as AndroidFormat
import android.net.Uri
import android.os.SystemClock
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.PlaybackPause
import app.dazzit.player.core.RustFidelityBridge
import uniffi.dazzit_core.PeqPreset as RustPeqPreset
import uniffi.dazzit_core.RustPlaybackEngine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * Thin Kotlin bridge to `uniffi.dazzit_core.RustPlaybackEngine` (native Rust AAudio output).
 *
 * Always reports Tier C (never Bit-Perfect) and returns `false` on any initialization,
 * codec, or AAudio open error. Once playing, output loss must pause Main instead of
 * starting a fallback from the beginning of the track.
 */
internal object RustAudioEngineBridge {

    fun isRustDecoderCodec(codec: LocalCodec): Boolean = when (codec) {
        LocalCodec.FLAC,
        LocalCodec.WAV,
        LocalCodec.ALAC,
        LocalCodec.AAC,
        LocalCodec.MP3,
        LocalCodec.OGG,
        LocalCodec.OPUS,
        -> true
        LocalCodec.DSF,
        LocalCodec.DFF,
        -> false
    }

    fun hintExtForCodec(codec: LocalCodec): String = when (codec) {
        LocalCodec.FLAC -> "flac"
        LocalCodec.WAV -> "wav"
        LocalCodec.ALAC -> "m4a"
        LocalCodec.AAC -> "aac"
        LocalCodec.MP3 -> "mp3"
        LocalCodec.OGG -> "ogg"
        LocalCodec.OPUS -> "opus"
        else -> ""
    }

    fun toRustPeqPreset(preset: PeqPreset?): RustPeqPreset? {
        if (preset == null || preset.isFlat()) return null
        return with(RustFidelityBridge) { preset.toRust() }
    }

    fun syncRustDsp(
        engine: RustPlaybackEngine,
        peqPreset: PeqPreset?,
        crossfeedLevel: Int = 0,
        loudnessEnabled: Boolean = false,
        loudnessVolumeDb: Float = 0f,
        loudnessStrength: Float = 0f,
        limiterEnabled: Boolean = false,
        limiterCeilingDb: Float = -1f,
        replayGainEnabled: Boolean = false,
        replayGainDb: Float = 0f,
    ) {
        try {
            engine.setDspPeq(toRustPeqPreset(peqPreset))
            engine.setDspCrossfeed(crossfeedLevel.coerceIn(0, 3).toUByte())
            engine.setDspLoudness(loudnessEnabled, loudnessVolumeDb, loudnessStrength)
            engine.setDspLimiter(limiterEnabled, limiterCeilingDb)
            engine.setDspReplayGain(replayGainEnabled, replayGainDb)
        } catch (_: LinkageError) {
        } catch (_: Exception) {
        }
    }

    fun tryPlayNativeAaudio(
        context: Context,
        uri: Uri,
        sourceCodec: LocalCodec,
        startPositionMs: Long,
        weakDevice: Boolean,
        onRoute: ((() -> Int?)?) -> Unit,
        deviceId: Int? = null,
        peqPreset: PeqPreset? = null,
        crossfeedLevel: Int = 0,
        loudnessEnabled: Boolean = false,
        loudnessVolumeDb: Float = 0f,
        loudnessStrength: Float = 0f,
        limiterEnabled: Boolean = false,
        limiterCeilingDb: Float = -1f,
        replayGainEnabled: Boolean = false,
        replayGainDb: Float = 0f,
        stopRequested: AtomicBoolean,
        isPausedFlag: PlaybackPause,
        seekRequestMs: AtomicReference<Long?>,
        volumeProvider: () -> Float,
        onTierChanged: (isBitPerfect: Boolean, androidEncoding: Int, sampleRate: Int, channels: Int) -> Unit,
        onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        onCompleted: () -> Unit,
        onOutputLost: () -> Unit,
    ): Boolean {
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            ?: return false
        val engine = try {
            RustPlaybackEngine.newNative(weakDevice = weakDevice, deviceId = deviceId)
        } catch (_: LinkageError) {
            runCatching { pfd.close() }
            return false
        } catch (_: Exception) {
            runCatching { pfd.close() }
            return false
        }
        var started = false
        val fd = pfd.detachFd()
        try {
            val fmt = engine.openFd(
                inputFd = fd,
                hintExt = hintExtForCodec(sourceCodec),
                startMs = startPositionMs.coerceAtLeast(0L).toULong(),
                endMs = 0uL,
            )
            val sampleRate = fmt.sampleRate.toInt()
            val channels = fmt.channels.toInt()
            if (sampleRate <= 0 || channels !in 1..2) return false
            syncRustDsp(
                engine = engine,
                peqPreset = peqPreset,
                crossfeedLevel = crossfeedLevel,
                loudnessEnabled = loudnessEnabled,
                loudnessVolumeDb = loudnessVolumeDb,
                loudnessStrength = loudnessStrength,
                limiterEnabled = limiterEnabled,
                limiterCeilingDb = limiterCeilingDb,
                replayGainEnabled = replayGainEnabled,
                replayGainDb = replayGainDb,
            )
            val initialGain = volumeProvider()
            runCatching { engine.setVolumeLinear(initialGain) }
            if (isPausedFlag.get()) isPausedFlag.awaitResume { stopRequested.get() }
            if (stopRequested.get()) return true
            engine.play()
            started = true
            // Rust refreshes the mailbox even while paused. Read on demand, including
            // device callbacks, and treat a concurrent close as an unknown route.
            onRoute { runCatching { engine.grantedOutputFacts()?.deviceId }.getOrNull() }
            // Tier C managed output: NEVER report bit-perfect.
            onTierChanged(false, AndroidFormat.ENCODING_PCM_FLOAT, sampleRate, channels)
            runPollLoop(
                engine = engine,
                initialGain = initialGain,
                stopRequested = stopRequested,
                isPausedFlag = isPausedFlag,
                seekRequestMs = seekRequestMs,
                volumeProvider = volumeProvider,
                onPosition = onPosition,
                onCompleted = onCompleted,
                onOutputLost = onOutputLost,
            )
            return true
        } catch (_: LinkageError) {
            if (started && !stopRequested.get()) onOutputLost()
            return started
        } catch (_: Exception) {
            if (started && !stopRequested.get()) onOutputLost()
            return started
        } finally {
            onRoute(null)
            runCatching { engine.stop() }
            runCatching { engine.close() }
        }
    }

    private fun runPollLoop(
        engine: RustPlaybackEngine,
        initialGain: Float,
        stopRequested: AtomicBoolean,
        isPausedFlag: PlaybackPause,
        seekRequestMs: AtomicReference<Long?>,
        volumeProvider: () -> Float,
        onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        onCompleted: () -> Unit,
        onOutputLost: () -> Unit,
    ) {
        val durationMs = runCatching { engine.durationMs().toLong() }.getOrDefault(0L)
        var lastGain = initialGain
        var lastPosEmitMs = 0L
        while (!stopRequested.get()) {
            // A missing mailbox entry means the producer retired its sink.
            // An unknown port on a live sink still has a facts record.
            if (engine.grantedOutputFacts() == null) {
                if (!stopRequested.get()) onOutputLost()
                return
            }
            if (isPausedFlag.get()) {
                engine.pause()
                isPausedFlag.awaitResume { stopRequested.get() }
                if (!stopRequested.get()) engine.resume()
                continue
            }
            val pendingSeek = seekRequestMs.getAndSet(null)
            if (pendingSeek != null) {
                val target = pendingSeek.coerceAtLeast(0L)
                val landed = runCatching { engine.seekMs(target.toULong()).toLong() }.getOrDefault(target)
                onPosition(landed, durationMs)
                lastPosEmitMs = SystemClock.elapsedRealtime()
                continue
            }
            val gain = volumeProvider()
            if (abs(gain - lastGain) > 0.001f) {
                runCatching { engine.setVolumeLinear(gain) }
                lastGain = gain
            }
            if (runCatching { engine.isEof() }.getOrDefault(false)) {
                if (!stopRequested.get()) onCompleted()
                return
            }
            val now = SystemClock.elapsedRealtime()
            if (now - lastPosEmitMs >= 160L) {
                lastPosEmitMs = now
                onPosition(runCatching { engine.positionMs().toLong() }.getOrDefault(0L), durationMs)
            }
            try {
                Thread.sleep(40L)
            } catch (_: InterruptedException) {
                if (stopRequested.get()) return
            }
        }
    }
}
