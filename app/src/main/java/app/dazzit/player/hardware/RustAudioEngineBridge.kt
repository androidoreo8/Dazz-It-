package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioFormat as AndroidFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.EasyEqCompressorMode
import app.dazzit.player.core.GaplessPolicy
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.PlaybackPause
import app.dazzit.player.core.dsp.ImpulseResponse
import app.dazzit.player.core.dsp.DazzhhhLive
import app.dazzit.player.core.dsp.Dazzmosphere
import app.dazzit.player.core.dsp.PcmEffects
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.ReplayGainProcessor
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.playbackEq
import app.dazzit.player.data.FlightRecorder.Pcm
import app.dazzit.player.data.FlightRecorder.PcmPath
import app.dazzit.player.data.flight
import uniffi.dazzit_core.PlaybackEq
import uniffi.dazzit_core.RustPlaybackEngine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

internal fun streamPcm(encoding: Int): Pcm = when (encoding) {
    AndroidFormat.ENCODING_PCM_FLOAT -> Pcm.F32
    AndroidFormat.ENCODING_PCM_16BIT -> Pcm.I16
    AndroidFormat.ENCODING_PCM_24BIT_PACKED -> Pcm.I24
    AndroidFormat.ENCODING_PCM_32BIT -> Pcm.I32
    else -> Pcm.UNKNOWN
}

internal fun nativePcmEncoding(isFloat: Boolean, bits: Int): Int = when {
    isFloat && bits == 32 -> AndroidFormat.ENCODING_PCM_FLOAT
    !isFloat && bits == 16 -> AndroidFormat.ENCODING_PCM_16BIT
    else -> AndroidFormat.ENCODING_INVALID
}

internal data class RustDspSnapshot(
    val peqPreset: PeqPreset? = null,
    val crossfeedLevel: Int = 0,
    val loudnessEnabled: Boolean = false,
    val loudnessVolumeDb: Float = 0f,
    val loudnessStrength: Float = 0f,
    val limiterEnabled: Boolean = false,
    val limiterCeilingDb: Float = -1f,
    val replayGainEnabled: Boolean = false,
    val replayGainDb: Float = 0f,
    val tubeAmp: TubeAmpSettings = TubeAmpSettings(),
    val r2rDac: R2rDacSettings = R2rDacSettings(),
    val compressorMode: EasyEqCompressorMode = EasyEqCompressorMode.OFF,
    val softLimiter: Boolean = false,
    val channelBalance: Float = 0f,
    val impulse: ImpulseResponse? = null,
    val loudnessReferenceDb: Float = 80f,
    val limiterLookaheadMs: Float = 3f,
    val limiterReleaseMs: Float = 80f,
    val replayGainGlide: Boolean = false,
    val dazzmosphere: Dazzmosphere = Dazzmosphere.Off,
    val dazzhhh: DazzhhhLive? = null,
) {
    companion object {
        fun current(
            peqPreset: PeqPreset?,
            tubeAmp: TubeAmpSettings,
            r2rDac: R2rDacSettings,
            gain: ReplayGainProcessor.Target,
        ): RustDspSnapshot {
            if (!app.dazzit.player.core.dsp.PureModeGate.allowsProcessing) return RustDspSnapshot()
            val iso = PcmEffects.globalIso226Loudness
            val limiter = PcmEffects.globalLookaheadLimiter
            return RustDspSnapshot(
                peqPreset = peqPreset,
                crossfeedLevel = PcmEffects.globalCrossfeed.ordinal,
                dazzmosphere = PcmEffects.globalDazzmosphere,
                dazzhhh = PcmEffects.globalDazzhhh,
                loudnessEnabled = iso.enabled,
                loudnessVolumeDb = iso.attenuationDb,
                loudnessStrength = iso.strength,
                limiterEnabled = limiter.enabled,
                limiterCeilingDb = limiter.ceilingDb,
                loudnessReferenceDb = iso.referenceDb,
                limiterLookaheadMs = limiter.lookaheadMs,
                limiterReleaseMs = limiter.releaseMs,
                replayGainEnabled = gain.enabled,
                replayGainDb = gain.db,
                replayGainGlide = gain.glide,
                tubeAmp = tubeAmp,
                r2rDac = r2rDac,
                compressorMode = PcmEffects.globalCompressorMode,
                softLimiter = PcmEffects.globalOutputLimiter,
                channelBalance = PcmEffects.globalChannelBalance,
                impulse = PcmEffects.globalImpulse,
            )
        }
    }
}

internal enum class RustDspStage { PEQ, CROSSFEED, DAZZMOSPHERE, DAZZHHH, LOUDNESS, LIMITER, REPLAY_GAIN, TUBE, R2R, DYNAMICS, IMPULSE }

private inline fun <T> nativeOrNull(block: () -> T): T? = try {
    block()
} catch (_: LinkageError) {
    null
} catch (_: Exception) {
    null
}

// Rust takes ownership immediately on entry, including on decode failure. If the
// native symbol is missing it never runs and Kotlin must reclaim the descriptor.
internal inline fun <T> ParcelFileDescriptor.transferToRust(open: (Int) -> T): T {
    val fd = detachFd()
    return try {
        open(fd)
    } catch (error: UnsatisfiedLinkError) {
        ParcelFileDescriptor.adoptFd(fd).close()
        throw error
    }
}

/** Rust has one pending slot. Only the audible boundary commits it to the UI. */
internal class RustGaplessQueue(
    private var activeTrackId: String,
    private var activeFormat: AudioFormat,
    private val peek: (String, AudioFormat) -> GaplessTrackCandidate?,
    private val enqueue: (GaplessTrackCandidate) -> Boolean,
) {
    private var lastCount = 0uL
    private var queued: GaplessTrackCandidate? = null
    private var failed: GaplessTrackCandidate? = null
    val hasQueuedTrack: Boolean get() = queued != null

    fun preload(positionMs: Long, durationMs: Long) {
        // There is no native unqueue operation. Keep the queue editable until near EOF.
        if (queued != null || durationMs - positionMs > 2_000L) return
        val next = nativeOrNull { peek(activeTrackId, activeFormat) } ?: return
        if (next == failed || next.streamed || next.progressive ||
            !GaplessPolicy.canStreamGaplessly(activeFormat, next.format) ||
            !RustAudioEngineBridge.validRange(next.cueStartMs, next.cueEndMs)
        ) return
        val scheme = next.uri.scheme
        if (scheme != "content" && scheme != "file" && scheme != "android.resource") return
        if (nativeOrNull { enqueue(next) } == true) queued = next else failed = next
    }

    fun isStale(): Boolean = queued != null && nativeOrNull { peek(activeTrackId, activeFormat) } != queued

    fun onSeek(countAfterSeek: ULong): GaplessTrackCandidate? {
        // Rust may have crossed the audible boundary while the seek was in flight.
        // Commit that track before discarding any successor flushed by the seek.
        val crossed = transition(countAfterSeek)
        queued = null
        failed = null
        return crossed
    }

    fun transition(count: ULong): GaplessTrackCandidate? {
        if (count <= lastCount) return null
        lastCount = count
        val next = queued ?: return null
        queued = null
        failed = null
        activeTrackId = next.trackId
        activeFormat = next.format
        return next
    }
}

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

    fun toRustPeqPreset(preset: PeqPreset?): PlaybackEq? = preset.playbackEq()

    internal inline fun syncRustDspDiff(
        next: RustDspSnapshot,
        previous: RustDspSnapshot?,
        push: (RustDspStage) -> Unit,
    ) {
        if (previous == next) return
        if (previous == null || previous.peqPreset != next.peqPreset) push(RustDspStage.PEQ)
        if (previous == null || previous.crossfeedLevel != next.crossfeedLevel) push(RustDspStage.CROSSFEED)
        if (previous?.dazzmosphere != next.dazzmosphere) push(RustDspStage.DAZZMOSPHERE)
        if (previous == null || previous.dazzhhh !== next.dazzhhh) push(RustDspStage.DAZZHHH)
        if (previous == null || previous.loudnessEnabled != next.loudnessEnabled ||
            previous.loudnessReferenceDb != next.loudnessReferenceDb ||
            previous.loudnessVolumeDb != next.loudnessVolumeDb || previous.loudnessStrength != next.loudnessStrength
        ) push(RustDspStage.LOUDNESS)
        if (previous == null || previous.limiterEnabled != next.limiterEnabled ||
            previous.limiterLookaheadMs != next.limiterLookaheadMs || previous.limiterReleaseMs != next.limiterReleaseMs ||
            previous.limiterCeilingDb != next.limiterCeilingDb
        ) push(RustDspStage.LIMITER)
        if (previous == null || previous.replayGainEnabled != next.replayGainEnabled ||
            previous.replayGainGlide != next.replayGainGlide ||
            previous.replayGainDb != next.replayGainDb
        ) push(RustDspStage.REPLAY_GAIN)
        if (previous?.tubeAmp != next.tubeAmp) push(RustDspStage.TUBE)
        if (previous?.r2rDac != next.r2rDac) push(RustDspStage.R2R)
        if (previous == null || previous.compressorMode != next.compressorMode ||
            previous.softLimiter != next.softLimiter || previous.channelBalance != next.channelBalance
        ) push(RustDspStage.DYNAMICS)
        if (previous == null || previous.impulse !== next.impulse) push(RustDspStage.IMPULSE)
    }

    fun syncRustDspDiff(engine: RustPlaybackEngine, next: RustDspSnapshot, previous: RustDspSnapshot?) {
        syncRustDspDiff(next, previous) { stage ->
            // An unavailable setter must not prevent the remaining stages from updating.
            nativeOrNull {
                when (stage) {
                    RustDspStage.PEQ -> engine.setDspPeq(toRustPeqPreset(next.peqPreset))
                    RustDspStage.CROSSFEED -> engine.setDspCrossfeed(next.crossfeedLevel.coerceIn(0, 3).toUByte())
                    RustDspStage.DAZZMOSPHERE -> with(next.dazzmosphere) {
                        engine.setDspDazzmosphere(enabled, angle, distance, room, ears.widthCm, ears.shadow)
                    }
                    RustDspStage.DAZZHHH -> next.dazzhhh?.attach(engine::setDspDazzhhh) ?: engine.setDspDazzhhh(null)
                    RustDspStage.LOUDNESS -> engine.setDspLoudness(
                        next.loudnessEnabled, next.loudnessVolumeDb, next.loudnessStrength, next.loudnessReferenceDb,
                    )
                    RustDspStage.LIMITER -> engine.setDspLimiter(
                        next.limiterEnabled, next.limiterCeilingDb, next.limiterLookaheadMs, next.limiterReleaseMs,
                    )
                    RustDspStage.REPLAY_GAIN -> engine.setDspReplayGain(
                        next.replayGainEnabled, next.replayGainDb, next.replayGainGlide,
                    )
                    RustDspStage.TUBE -> with(next.tubeAmp) {
                        engine.setDspTubeAmp(
                            enabled, topology.ordinal.toUByte(), drive, biasAsymmetry, transformerWarmth, wetMix,
                        )
                    }
                    RustDspStage.R2R -> with(next.r2rDac) {
                        engine.setDspR2rDac(
                            enabled, topology.ordinal.toUByte(), ladderTexture, nosRolloff, analogWarmth, wetMix,
                        )
                    }
                    RustDspStage.DYNAMICS -> engine.setDspDynamics(
                        next.compressorMode.ordinal.toUByte(), next.softLimiter, next.channelBalance,
                    )
                    RustDspStage.IMPULSE -> {
                        val ir = next.impulse
                        val pcm = nativeOrNull { ir?.toPlanarPcmLeBytes() }
                        if (ir == null || pcm == null) {
                            engine.setDspImpulsePcm(false, 0u, 0u, byteArrayOf())
                        } else {
                            engine.setDspImpulsePcm(true, ir.sampleRateHz.toUInt(), ir.channelCount.toUByte(), pcm)
                        }
                    }
                }
            }
        }
    }

    fun validRange(startPositionMs: Long, endPositionMs: Long): Boolean =
        endPositionMs <= 0L || endPositionMs > startPositionMs.coerceAtLeast(0L)

    private fun queueNext(context: Context, engine: RustPlaybackEngine, next: GaplessTrackCandidate): Boolean {
        // Content URIs often have no extension. An empty hint lets Symphonia probe the file.
        val hint = next.uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val start = next.cueStartMs.coerceAtLeast(0L).toULong()
        val end = next.cueEndMs.coerceAtLeast(0L).toULong()
        return context.contentResolver.openFileDescriptor(next.uri, "r")?.use { pfd ->
            pfd.transferToRust { engine.queueNextFd(it, hint, start, end) }
        } == true
    }

    fun tryPlayNativeAaudio(
        context: Context,
        uri: Uri,
        sourceCodec: LocalCodec,
        startPositionMs: Long,
        weakDevice: Boolean,
        onRoute: ((() -> Int?)?) -> Unit,
        deviceId: Int? = null,
        trackId: String,
        sourceFormat: AudioFormat,
        endPositionMs: Long = 0L,
        dspProvider: (() -> RustDspSnapshot)? = null,
        gaplessNextProvider: ((activeTrackId: String, activeFormat: AudioFormat) -> GaplessTrackCandidate?)? = null,
        onGaplessTransition: ((GaplessTrackCandidate) -> Unit)? = null,
        stopRequested: AtomicBoolean,
        isPausedFlag: PlaybackPause,
        seekRequestMs: AtomicReference<Long?>,
        volumeProvider: () -> Float,
        onTierChanged: (isBitPerfect: Boolean, androidEncoding: Int, sampleRate: Int, channels: Int) -> Unit,
        onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        onCompleted: () -> Unit,
        onOutputLost: () -> Unit,
    ): Boolean {
        if (!validRange(startPositionMs, endPositionMs)) {
            // Never turn an empty or reversed CUE range into open-ended playback.
            if (!stopRequested.get()) onCompleted()
            return true
        }
        val engine = nativeOrNull { RustPlaybackEngine.newNative(weakDevice = weakDevice, deviceId = deviceId) }
            ?: return false
        var started = false
        try {
            val hint = hintExtForCodec(sourceCodec)
            val fmt = context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                pfd.transferToRust { fd ->
                    engine.openFd(
                        inputFd = fd,
                        hintExt = hint,
                        startMs = startPositionMs.coerceAtLeast(0L).toULong(),
                        endMs = endPositionMs.coerceAtLeast(0L).toULong(),
                    )
                }
            } ?: return false
            val sampleRate = fmt.sampleRate.toInt()
            val channels = fmt.channels.toInt()
            if (sampleRate !in 8_000..768_000 || channels !in 1..2) return false
            if (isPausedFlag.get()) isPausedFlag.awaitResume { stopRequested.get() }
            if (stopRequested.get()) return true
            val initialDsp = dspProvider?.invoke()
            if (initialDsp != null) syncRustDspDiff(engine, initialDsp, previous = null)
            val initialGain = volumeProvider()
            nativeOrNull { engine.setVolumeLinear(initialGain) }
            val gapless = if (gaplessNextProvider != null && onGaplessTransition != null) {
                RustGaplessQueue(trackId, sourceFormat, gaplessNextProvider) { queueNext(context, engine, it) }
            } else null
            if (stopRequested.get()) return true
            engine.play()
            started = true
            // Rust refreshes the mailbox even while paused. Read on demand, including
            // device callbacks, and treat a concurrent close as an unknown route.
            onRoute { runCatching { engine.grantedOutputFacts()?.deviceId }.getOrNull() }
            // Tier C managed output: NEVER report bit-perfect.
            val granted = nativeOrNull { engine.grantedOutputFacts() }
            val encoding = granted?.let { nativePcmEncoding(it.isFloat, it.bitDepth.toInt()) }
                ?: AndroidFormat.ENCODING_INVALID
            val rate = granted?.sampleRate?.toInt() ?: sampleRate
            val count = granted?.channels?.toInt() ?: channels
            onTierChanged(false, encoding, rate, count)
            if (granted != null && flight.enabled.value) {
                flight.pcmOpen(PcmPath.RUST_AAUDIO, rate, count, Pcm.F32, streamPcm(encoding))
            }
            runPollLoop(
                engine = engine,
                sampleRate = sampleRate,
                channels = channels,
                initialGain = initialGain,
                initialDsp = initialDsp,
                dspProvider = dspProvider,
                gapless = gapless,
                onGaplessTransition = onGaplessTransition,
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
        sampleRate: Int,
        channels: Int,
        initialGain: Float,
        initialDsp: RustDspSnapshot?,
        dspProvider: (() -> RustDspSnapshot)?,
        gapless: RustGaplessQueue?,
        onGaplessTransition: ((GaplessTrackCandidate) -> Unit)?,
        stopRequested: AtomicBoolean,
        isPausedFlag: PlaybackPause,
        seekRequestMs: AtomicReference<Long?>,
        volumeProvider: () -> Float,
        onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        onCompleted: () -> Unit,
        onOutputLost: () -> Unit,
    ) {
        var durationMs = engine.durationMs().toLong()
        var lastDsp = initialDsp
        var lastGain = initialGain
        var lastPosEmitMs = 0L
        var watching = false
        fun pollMeters(requested: Boolean) {
            if (!requested && !watching) return
            watching = requested
            nativeOrNull {
                val bytes = engine.pollMeterPcm(requested)
                if (requested && !stopRequested.get() && !isPausedFlag.get()) {
                    LiveAudioTelemetryBus.pushNativePcm(bytes, sampleRate, channels)
                }
            }
        }
        fun publishTransition(next: GaplessTrackCandidate) {
            durationMs = engine.durationMs().toLong().takeIf { it > 0L } ?: next.durationMs
            if (stopRequested.get()) return
            onGaplessTransition?.invoke(next.copy(durationMs = durationMs))
            // Let Main consume Up Next before peeking again.
            lastPosEmitMs = SystemClock.elapsedRealtime()
        }
        while (!stopRequested.get()) {
            // A missing mailbox entry means the producer retired its sink.
            // An unknown port on a live sink still has a facts record.
            if (engine.grantedOutputFacts() == null) {
                if (!stopRequested.get()) onOutputLost()
                return
            }
            if (isPausedFlag.get()) {
                pollMeters(false)
                engine.pause()
                isPausedFlag.awaitResume { stopRequested.get() }
                if (!stopRequested.get()) engine.resume()
                continue
            }
            val eof = engine.isEof()
            val next = if (gapless?.hasQueuedTrack == true) {
                gapless.transition(engine.gaplessTransitionCount())
            } else null
            if (next != null) {
                publishTransition(next)
                if (stopRequested.get()) return
            }
            val gain = volumeProvider()
            if (abs(gain - lastGain) > 0.001f) {
                if (nativeOrNull { engine.setVolumeLinear(gain) } != null) lastGain = gain
            }
            dspProvider?.invoke()?.let { current ->
                syncRustDspDiff(engine, current, lastDsp)
                lastDsp = current
            }
            // Seeking flushes any buffered successor and invalidates Rust's pending slot.
            val pendingSeek = seekRequestMs.getAndSet(null)
                ?: if (!eof && gapless?.isStale() == true) engine.positionMs().toLong() else null
            if (pendingSeek != null) {
                pollMeters(false)
                // Rust clamps against the audible CUE range, which can change during this call.
                val seek = runCatching { engine.seekMs(pendingSeek.coerceAtLeast(0L).toULong()).toLong() }
                if (stopRequested.get()) return
                if (gapless != null) {
                    val count = engine.gaplessTransitionCount()
                    val crossed = if (seek.isSuccess) gapless.onSeek(count) else gapless.transition(count)
                    if (crossed != null) publishTransition(crossed)
                }
                if (stopRequested.get()) return
                val landed = seek.getOrElse { engine.positionMs().toLong() }
                onPosition(landed, durationMs)
                lastPosEmitMs = SystemClock.elapsedRealtime()
                continue
            }
            if (eof) {
                if (!stopRequested.get()) onCompleted()
                return
            }
            pollMeters(LiveAudioTelemetryBus.hasReaders())
            val now = SystemClock.elapsedRealtime()
            if (now - lastPosEmitMs >= 160L) {
                lastPosEmitMs = now
                val position = engine.positionMs().toLong()
                onPosition(position, durationMs)
                if (!stopRequested.get()) gapless?.preload(position, durationMs)
            }
            try {
                Thread.sleep(40L)
            } catch (_: InterruptedException) {
                if (stopRequested.get()) return
            }
        }
    }
}
