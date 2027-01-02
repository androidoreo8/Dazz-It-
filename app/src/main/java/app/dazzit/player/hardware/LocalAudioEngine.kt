package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat as AndroidFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DsdOutputMode
import app.dazzit.player.core.GaplessPolicy
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsd.DopPacker
import app.dazzit.player.core.dsd.DsdContainerParser
import app.dazzit.player.core.dsd.DsdFrameBlockReader
import uniffi.dazzit_core.DsdFilter
import app.dazzit.player.data.UsbPolicy
import app.dazzit.player.data.UsbRelease
import android.os.SystemClock
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.data.FlightRecorder.Pcm
import app.dazzit.player.data.FlightRecorder.PcmPath
import app.dazzit.player.data.flight
import app.dazzit.player.core.dsp.PcmDither
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PcmEffects
import app.dazzit.player.core.dsp.PcmFloatReader
import app.dazzit.player.core.dsp.PureModeGate
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.ReplayGainProcessor
import app.dazzit.player.core.dsp.TpdfDitherState
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.dsp.glideGain
import app.dazzit.player.core.dsp.rustReadFrames
import app.dazzit.player.core.dsp.writePcmBlock
import app.dazzit.player.core.usb.UsbDirectStreamSink
import uniffi.dazzit_core.UsbDecodeFeed
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class LoadedTrackInfo(
    val uri: Uri?,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String = "",
    val codec: LocalCodec,
    val format: AudioFormat,
    val durationMs: Long,
    val bitrateKbps: Int,
    val audioDetected: Boolean = false,
    val genre: String? = null,
    val releaseDate: String = "",
)

data class GaplessTrackCandidate(
    val trackId: String,
    val uri: Uri,
    val format: AudioFormat,
    val cueStartMs: Long = 0L,
    val cueEndMs: Long = 0L,
    val replayGainDb: Float? = null,
    val streamed: Boolean = false,
    val progressive: Boolean = false,
    val streamIntroMs: Long = 0L,
    val streamToken: Long = 0L,
    val durationMs: Long = 0L,
)

interface GaplessQueueBridge {
    fun claimStream(candidate: GaplessTrackCandidate): android.media.MediaDataSource? = null
    fun peekNextCandidate(currentTrackId: String): GaplessTrackCandidate?
    fun streamAllowed(token: Long): Boolean = false
    fun commitStream(candidate: GaplessTrackCandidate): Boolean = false
    fun acceptsHandoff(from: String, candidate: GaplessTrackCandidate, mixed: Boolean): Boolean =
        if (mixed && candidate.streamed) streamAllowed(candidate.streamToken) else peekNextCandidate(from) == candidate
    fun onGaplessTransitioned(candidate: GaplessTrackCandidate, durationMs: Long, positionMs: Long = 0L)
}

interface AutomixBridge {
    fun isEnabled(): Boolean
    fun onMixActive(active: Boolean) {}
    fun allowEarlyDeck(): Boolean = false
    fun strictNativeRelock(): Boolean = false
    fun getMixPlan(
        song1Id: String, song2Id: String, song1DurationMs: Long, song2DurationMs: Long,
    ): MixPlan?
    fun introCueMs(fromId: String, trackId: String): Long? = null
    fun readyStem(trackId: String): app.dazzit.player.core.VocalStemPreRenderer.CachedOutroStem? = null
    fun onStylePlayed(preset: app.dazzit.player.data.DixxitPreset) {}
    fun onStatus(status: app.dazzit.player.core.AutomixStatus)
}

/** A new playback thread owns each play request, including all its gapless handoffs. */
class PlaybackFailure(
    val trackId: String,
    val message: String,
    val decoder: Boolean,
    val outputLost: Boolean = false,
) {
    private val generation = Thread.currentThread()

    internal fun appliesTo(current: Thread?, activeId: String?, playing: Boolean) =
        generation === current && trackId == activeId && playing
}

private class UnreadableSource(message: String) : Exception(message)

private fun readSample(extractor: MediaExtractor, buffer: ByteBuffer): Int = try {
    extractor.readSampleData(buffer, 0)
} catch (e: Exception) {
    throw UnreadableSource(e.message ?: "Could not read the audio file.")
}

internal fun isDecoderFailure(error: Exception) =
    error is UnreadableSource || error is MediaCodec.CodecException

/**
 * Real Android MediaExtractor + MediaCodec + AudioTrack playback engine
 * with live Parametric EQ DSP processing, TPDF dither, and true zero-gap
 * playback across consecutive tracks with identical audio format.
 */
class LocalAudioEngine(
    private val context: Context,
    private val audioManager: AudioManager,
) {
    // Keep route observations scoped to this request, even if an older worker
    // takes longer to close than stop() waits for.
    internal val nativeRouteId: Int?
        get() = activeRequest.get()?.nativeRoute?.let { it() ?: 0 }
    // A paused native stream can die without an Android removal callback.
    internal fun hasStemSlot(key: String) = activeRequest.get()?.stems?.hasSlot(key) == true

    internal fun tryResume(trackId: String): Boolean {
        val request = activeRequest.get() ?: return false
        if (!canResumeRequest(trackId, request.activeTrackId, request.stopRequested.get(), request.nativeRoute)) return false
        // A native facts call may overlap teardown.
        if (activeRequest.get() !== request || request.stopRequested.get()) return false
        resume()
        return true
    }
    internal val directDsdDeviceId: Int?
        get() = activeRequest.get()?.dsdDeviceId
    internal val mainRoutes: MainRouteHistory?
        get() = activeRequest.get()?.mainRoutes
    private val activeRequest = AtomicReference<PlayRequest?>(null)
    private val isPausedFlag = app.dazzit.player.core.PlaybackPause()
    private val eqPresetRef = AtomicReference<PeqPreset?>(null)
    private val ditherModeRef = AtomicReference(DitherMode.OFF)
    private val ditherSettingsRef = AtomicReference(DitherSettings())
    private val tuning432Ref = AtomicReference(Tuning432Settings())
    private val tubeAmpRef = AtomicReference(TubeAmpSettings())
    private val r2rDacRef = AtomicReference(R2rDacSettings())
    private val replayGainProcessor = ReplayGainProcessor()
    private val gaplessEnabledRef = AtomicBoolean(true)
    private val volumeRef = AtomicReference(0.68f)
    private val duckGainTargetRef = AtomicReference(1.0f)
    private val manualMix = ManualMixGate()
    internal fun requestManualMix(from: String, to: String) =
        PureModeGate.allowsProcessing && manualMix.request(from, to)

    @Volatile internal var playbackThread: Thread? = null
        private set

    // Hold only an idle claim. Never close an fd while native URBs are in flight.
    private val idleUsb = AtomicReference<DirectDsdOutput.Lease?>(null)
    private val idlePcm = AtomicReference<AutoCloseable?>(null)
    private val usbPause = Object()
    private fun wakeUsbPause() = synchronized(usbPause) { usbPause.notifyAll() }

    @Volatile var usbPolicy = UsbPolicy()
        set(value) {
            field = value
            wakeUsbPause()
        }
    @Volatile var backgroundSince: Long? = null
        set(value) {
            field = value
            wakeUsbPause()
        }
    @Volatile var focusLost = false
        set(value) {
            field = value
            wakeUsbPause()
        }
    @Volatile private var pausedAt = 0L
    @Volatile private var releaseRequested = false

    private fun PlayRequest.awaitPausedUsb(pcm: Boolean = false) {
        synchronized(usbPause) {
            if (!isPausedFlag.get() || stopRequested.get() || (if (pcm) idlePcm.get() else idleUsb.get()) == null) return
            val policy = usbPolicy
            val now = SystemClock.elapsedRealtime()
            val background = backgroundSince
            if (policy.releasePaused(now - pausedAt, background?.let { now - it }, focusLost)) {
                if (pcm) idlePcm.getAndSet(null) else idleUsb.getAndSet(null)
            } else {
                val start = when (policy.release) {
                    UsbRelease.PAUSE -> pausedAt
                    UsbRelease.BACKGROUND -> background?.let { maxOf(it, pausedAt) }
                    else -> null
                }
                val remaining = start?.let { (it + policy.delaySeconds * 1000L - now).coerceAtLeast(1L) }
                usbPause.wait(remaining ?: 0L)
                null
            }
        }?.close()
    }

    private fun PlayRequest.parkPcm(route: UsbMixRoute) {
        val lease = (route.sink as? UsbDirectPcmSink)?.retire() ?: return
        route.close()
        idlePcm.getAndSet(lease)?.close()
        if (releaseRequested || playbackThread !== Thread.currentThread()) {
            if (idlePcm.compareAndSet(lease, null)) lease.close()
        }
    }

    private fun PlayRequest.pauseUsbPcm(route: UsbMixRoute, format: AudioFormat) {
        if (!route.active) {
            isPausedFlag.awaitResume { stopRequested.get() }
            return
        }
        parkPcm(route)
        while (isPausedFlag.get() && !stopRequested.get()) {
            if (idlePcm.get() != null) awaitPausedUsb(pcm = true)
            else isPausedFlag.awaitResume { stopRequested.get() }
        }
        if (stopRequested.get()) return
        idlePcm.getAndSet(null)?.close()
        route.start(format)
        check(route.active) { "USB unavailable. Check the output before resuming." }
    }

    fun releaseIdleUsb() {
        releaseRequested = true
        idlePcm.getAndSet(null)?.close()
        idleUsb.getAndSet(null)?.close()
        wakeUsbPause()
    }

    private fun parkUsb(lease: DirectDsdOutput.Lease) {
        idleUsb.getAndSet(lease)?.close()
        if (releaseRequested) releaseIdleUsb()
    }

    fun inspectUri(
        uri: Uri,
        knownDisplayName: String? = null,
        knownMimeType: String? = null,
    ): LoadedTrackInfo = inspectLocalTrack(context, uri, knownDisplayName, knownMimeType)

    fun setEqPreset(preset: PeqPreset?) {
        eqPresetRef.set(preset)
    }

    fun setDitherMode(mode: DitherMode) {
        ditherModeRef.set(mode)
        ditherSettingsRef.set(DitherSettings.fromLegacyMode(mode, shape = ditherSettingsRef.get().shape))
    }

    fun setDitherSettings(settings: DitherSettings) {
        ditherSettingsRef.set(settings)
        ditherModeRef.set(settings.toLegacyMode())
    }

    fun setTuning432(settings: Tuning432Settings) {
        tuning432Ref.set(settings)
    }

    fun setTubeAmp(settings: TubeAmpSettings) {
        tubeAmpRef.set(settings.clamped())
    }

    fun setR2rDac(settings: R2rDacSettings) {
        r2rDacRef.set(settings.clamped())
    }

    private fun activeEqPreset(): PeqPreset? = PureModeGate.gate(eqPresetRef.get(), null)
    private fun activeDitherMode(): DitherMode = PureModeGate.gate(ditherModeRef.get(), DitherMode.OFF)
    private fun activeDitherSettings(): DitherSettings = PureModeGate.gate(ditherSettingsRef.get(), DitherSettings())
    private fun activeTuning(): Tuning432Settings = PureModeGate.gate(tuning432Ref.get(), Tuning432Settings())
    private fun activeTubeAmp(): TubeAmpSettings = PureModeGate.gate(tubeAmpRef.get(), TubeAmpSettings())
    private fun activeR2rDac(): R2rDacSettings = PureModeGate.gate(r2rDacRef.get(), R2rDacSettings())

    private fun isAnyAudiophileDspActive(): Boolean {
        if (!PureModeGate.allowsProcessing) return false
        val ds = activeDitherSettings()
        if (PcmDither.isAudiblyChanging(ds) || PcmDither.isAudiblyChanging(activeDitherMode())) return true
        if (activeTuning().enabled) return true
        if (activeTubeAmp().isAudiblyChanging()) return true
        if (activeR2rDac().isAudiblyChanging()) return true
        if (replayGainProcessor.isActive()) return true
        if (PcmEffects.anyGlobalActive()) return true
        return activeEqPreset()?.let { PeqEngine.changesAudio(it) } == true
    }

    fun setReplayGain(enabled: Boolean, gainDb: Float, glide: Boolean = false) {
        replayGainProcessor.configure(enabled = enabled, gainDb = gainDb, glide = glide)
    }

    // Keep the retry loops out of the large playback methods.
    private fun AudioTrack.writeAll(samples: FloatArray) =
        writePcmBlock(samples.size) { at, n -> write(samples, at, n, AudioTrack.WRITE_BLOCKING) }

    private fun AudioTrack.writeAll(bytes: ByteArray, count: Int) =
        writePcmBlock(count) { at, n -> write(bytes, at, n, AudioTrack.WRITE_BLOCKING) }

    // AudioTrack advances the ByteBuffer's position itself.
    private fun AudioTrack.writeAll(buffer: ByteBuffer, count: Int) =
        writePcmBlock(count) { _, n -> write(buffer, n, AudioTrack.WRITE_BLOCKING) }

    /** Lets sound that was already written be heard before its output closes. */
    private fun PlayRequest.letFinish(out: AudioTrack, writtenFrames: Long) {
        if (out.playState != AudioTrack.PLAYSTATE_PLAYING) return
        val rate = out.playbackRate.coerceAtLeast(1)
        fun left() = writtenFrames - (out.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
        val deadline = SystemClock.elapsedRealtime() + (left().coerceAtLeast(0L) * 1000L / rate).coerceAtMost(2_000L) + 60L
        while (!stopRequested.get() && !isPausedFlag.get() && seekRequestMs.get() == null) {
            val frames = left()
            if (frames <= 0L || SystemClock.elapsedRealtime() >= deadline) return
            Thread.sleep((frames * 1000L / rate).coerceIn(2L, 20L))
        }
    }

    fun setGaplessEnabled(enabled: Boolean) {
        gaplessEnabledRef.set(enabled)
    }

    fun setVolume(volume01: Float) {
        volumeRef.set(volume01.coerceIn(0f, 1f))
    }

    fun usbDuckGain(): Float = duckGainTargetRef.get()

    // Query once, outside the render loop. Fixed-volume devices need the in-app level.
    private val systemControlsLevel = !audioManager.isVolumeFixed
    private fun managedGain() = playbackGain(volumeRef.get(), duckGainTargetRef.get(), systemControlsLevel)

    fun setDuckGain(gain01: Float) {
        duckGainTargetRef.set(gain01.coerceIn(0.15f, 1.0f))
    }

    fun seekTo(positionMs: Long) {
        activeRequest.get()?.seekRequestMs?.set(positionMs.coerceAtLeast(0L))
    }

    fun pause() {
        pausedAt = SystemClock.elapsedRealtime()
        isPausedFlag.set(true)
        LiveAudioTelemetryBus.markIdle()
    }

    fun resume() {
        focusLost = false
        isPausedFlag.set(false)
        wakeUsbPause()
    }

    // Retire a disconnected sink immediately. The next play/stop still joins
    // the worker, but a device callback need not wait for USB cleanup.
    internal fun invalidateOutput() {
        activeRequest.getAndSet(null)?.stopRequested?.set(true)
        manualMix.clear()
        isPausedFlag.set(false)
        wakeUsbPause()
        LiveAudioTelemetryBus.markIdle()
    }

    fun stop() {
        invalidateOutput()
        playbackThread?.join(500)
        playbackThread = null
    }

    private fun outputBufferBytes(rate: Int, channels: Int, encoding: Int, minimum: Int, managed: Boolean): Int {
        if (!managed || !app.dazzit.player.core.LowEndChipsetProfile.detect(context).isWeakChipset) {
            return minimum * 2
        }
        val width = when (encoding) {
            AndroidFormat.ENCODING_PCM_16BIT -> 2
            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
            else -> 4
        }
        return managedBufferBytes(rate, channels, width, minimum)
    }

    private fun prepareDeck(
        candidate: GaplessTrackCandidate,
        source: android.media.MediaDataSource?,
        introMs: Long?,
        highRes: Boolean,
    ) = prepareDeck(context, candidate, source, introMs, highRes)

    // Tier A and the PCM sender keep asking for what they did before.
    private fun PlayRequest.wantsHighRes(bits: Int) =
        bits > 16 && tierABitPerfectEncoding == null && remotePcm == null

    private fun PlayRequest.openSongDecoder() =
        openDecoderForUri(context, uri, streamSource, wantsHighRes(sourceFormat.bitDepth))

    /**
     * One play call. The playback loop reads these from here on purpose: passed one by one they push it past 256
     * registers, where R8 mixed up its null checks and dropped the next deck on every buffer.
     */
    private class PlayRequest(
        // The song and its range move on when the Rust USB feed hands over to the decoder below.
        var uri: Uri,
        val trackId: String,
        val sourceCodec: LocalCodec,
        var sourceFormat: AudioFormat,
        val approvedDac: Int?,
        val directDsd: Boolean,
        val allowDop: Boolean,
        val onDsdReport: (String) -> Unit,
        val onUsbDsd: (String, Int, Int) -> Unit,
        val dsdOutputMode: DsdOutputMode,
        val fadeInMs: Long,
        val tierABitPerfectEncoding: Int?,
        val tierASampleRate: Int,
        val tierAChannels: Int,
        val usbDirectSink: UsbDirectStreamSink?,
        val usbDirectOpener: ((AudioFormat) -> UsbDirectStreamSink?)?,
        val onUsbOutput: (trackId: String, facts: app.dazzit.player.core.OutputFacts) -> Unit,
        val onUsbFallback: (String) -> Unit,
        val gaplessBridge: GaplessQueueBridge?,
        val automixBridge: AutomixBridge?,
        val onTierChanged: (isBitPerfect: Boolean, androidEncoding: Int, sampleRate: Int, channels: Int) -> Unit,
        val onDsdPathSelected: (decimatingToPcm: Boolean, transportFormat: AudioFormat) -> Unit,
        val streamSource: android.media.MediaDataSource?,
        val remotePcm: ((Int, Int, Int, ByteArray) -> Unit)?,
        var startPositionMs: Long,
        var endPositionMs: Long,
        val startPaused: Boolean,
        val onOpusDecoded: (Int) -> Unit,
        val onStreamStats: (bufferMs: Int, underruns: Int) -> Unit,
        val onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        val onCompleted: () -> Unit,
        val onError: (PlaybackFailure) -> Unit,
    ) {
        // A blocked decoder can outlive stop's bounded join. Starting another song must never
        // clear the old stop flag or let the old decoder consume the new song's seek.
        val mainRoutes = MainRouteHistory()
        @Volatile var nativeRoute: (() -> Int?)? = null
        @Volatile var dsdDeviceId: Int? = null
        val stopRequested = AtomicBoolean(false)
        val seekRequestMs = AtomicReference<Long?>(null)
        @Volatile var stems: StemDecks? = null
        val pcmReader = PcmFloatReader()
        val mixRates = MixRateMemo()
        @Volatile var activeTrackId = trackId
        fun fail(message: String, decoder: Boolean) = onError(PlaybackFailure(activeTrackId, message, decoder))
    }

    fun playUri(
        uri: Uri,
        trackId: String = uri.toString(),
        sourceCodec: LocalCodec = LocalCodec.FLAC,
        sourceFormat: AudioFormat = AudioFormat(44_100, 16, 2),
        approvedDac: Int? = null,
        directDsd: Boolean = false,
        allowDop: Boolean = false,
        onDsdReport: (String) -> Unit = {},
        onUsbDsd: (String, Int, Int) -> Unit = { _, _, _ -> },
        dsdOutputMode: DsdOutputMode = DsdOutputMode.PCM_DECIMATE,
        fadeInMs: Long = 0L,
        tierABitPerfectEncoding: Int? = null,
        tierASampleRate: Int = 0,
        tierAChannels: Int = 0,
        usbDirectSink: UsbDirectStreamSink? = null,
        usbDirectOpener: ((AudioFormat) -> UsbDirectStreamSink?)? = null,
        onUsbOutput: (trackId: String, facts: app.dazzit.player.core.OutputFacts) -> Unit = { _, _ -> },
        onUsbFallback: (String) -> Unit = {},
        gaplessBridge: GaplessQueueBridge? = null,
        automixBridge: AutomixBridge? = null,
        onTierChanged: (isBitPerfect: Boolean, androidEncoding: Int, sampleRate: Int, channels: Int) -> Unit = { _, _, _, _ -> },
        onDsdPathSelected: (decimatingToPcm: Boolean, transportFormat: AudioFormat) -> Unit = { _, _ -> },
        streamSource: android.media.MediaDataSource? = null,
        remotePcm: ((Int, Int, Int, ByteArray) -> Unit)? = null,
        startPositionMs: Long = 0L,
        endPositionMs: Long = 0L,
        startPaused: Boolean = false,
        onOpusDecoded: (Int) -> Unit = {},
        onStreamStats: (bufferMs: Int, underruns: Int) -> Unit = { _, _ -> },
        onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        onCompleted: () -> Unit,
        onError: (PlaybackFailure) -> Unit,
    ) {
        stop()
        idlePcm.getAndSet(null)?.close()
        if (!directDsd || !sourceCodec.isDsd()) releaseIdleUsb()
        releaseRequested = false
        focusLost = false
        pausedAt = if (startPaused) SystemClock.elapsedRealtime() else 0L
        isPausedFlag.set(startPaused)

        val request = PlayRequest(
            uri = uri,
            trackId = trackId,
            sourceCodec = sourceCodec,
            sourceFormat = sourceFormat,
            approvedDac = approvedDac,
            directDsd = directDsd,
            allowDop = allowDop,
            onDsdReport = onDsdReport,
            onUsbDsd = onUsbDsd,
            dsdOutputMode = dsdOutputMode,
            fadeInMs = fadeInMs,
            tierABitPerfectEncoding = tierABitPerfectEncoding,
            tierASampleRate = tierASampleRate,
            tierAChannels = tierAChannels,
            usbDirectSink = usbDirectSink,
            usbDirectOpener = usbDirectOpener,
            onUsbOutput = onUsbOutput,
            onUsbFallback = onUsbFallback,
            gaplessBridge = gaplessBridge,
            automixBridge = automixBridge,
            onTierChanged = onTierChanged,
            onDsdPathSelected = onDsdPathSelected,
            streamSource = streamSource,
            remotePcm = remotePcm,
            startPositionMs = startPositionMs,
            endPositionMs = endPositionMs,
            startPaused = startPaused,
            onOpusDecoded = onOpusDecoded,
            onStreamStats = onStreamStats,
            onPosition = onPosition,
            onCompleted = onCompleted,
            onError = onError,
        )
        activeRequest.set(request)
        val thread = Thread {
            try {
                request.play()
            } finally {
                request.stems?.close()
                activeRequest.compareAndSet(request, null)
            }
        }
        playbackThread = thread
        thread.start()
    }

    // Opening, seeking and closing a USB device can span a pause or stop.
    private fun PlayRequest.canWriteAndroid(): Boolean {
        if (isPausedFlag.get()) isPausedFlag.awaitResume { stopRequested.get() }
        return !stopRequested.get()
    }

    private fun PlayRequest.play() {
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO) }
                .onFailure { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }
        } else {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
        }
        if (sourceCodec.isDsd() || sourceFormat.bitDepth == 1) {
            playDsdStream(
                remotePcm = remotePcm,
                remoteStartMs = startPositionMs,
                uri = uri,
                approvedDac = approvedDac,
                directDsd = directDsd,
                allowDop = allowDop,
                onUsbDsd = onUsbDsd,
                onDsdReport = onDsdReport,
                dsdOutputMode = dsdOutputMode,
                fadeInMs = fadeInMs,
                tierABitPerfectEncoding = tierABitPerfectEncoding,
                tierASampleRate = tierASampleRate,
                tierAChannels = tierAChannels,
                usbDirectSink = usbDirectSink,
                onTierChanged = onTierChanged,
                onDsdPathSelected = onDsdPathSelected,
                onStreamStats = onStreamStats,
                onPosition = onPosition,
                onCompleted = onCompleted,
                onError = this::fail,
            )
            return
        }
        var activeExtractor: MediaExtractor? = null
        var activeCodec: MediaCodec? = null
        var preloaded: PreloadedSource? = null
        var activeStream = streamSource
        var stopDeckOnExit: (() -> Unit)? = null
        var track: AudioTrack? = null
        var trackFrames = 0L
        var mixHold: MixOutputHold? = null
        val usbRoute = UsbMixRoute(usbDirectSink, usbDirectOpener, onUsbOutput)
        val effects = PcmEffects(replayGainProcessor)
        try {
            if (usbDirectOpener != null && isPausedFlag.get()) isPausedFlag.awaitResume { stopRequested.get() }
            if (stopRequested.get()) return
            usbRoute.start(sourceFormat)
            val effFadeInMs = if (usbRoute.active) 0L else fadeInMs
            // Keep native playback setup outside this register-sensitive loop.
            stems = StemDecks.open(context, remotePcm != null)
            if (usbRoute.sink == null && tryPlayViaRustDecoder()) return
            if (usbRoute.sink != null && playUsbFromRust(usbRoute)) return
            if (streamSource == null) stems?.start(activeTrackId, uri, startPositionMs, endPositionMs)
            val opened = openSongDecoder()
            if (opened == null) {
                fail("No audio stream found in selected file.", decoder = true)
                return
            }
            activeExtractor = opened.first
            activeCodec = opened.second
            val inputFormat = opened.third

            var verifyOpus = inputFormat.getString(MediaFormat.KEY_MIME) == "audio/opus"
            var activeStreamToken = 0L
            var activeUri = uri
            var activeSourceFormat = sourceFormat
            var activeCueStart = startPositionMs.coerceAtLeast(0L)
            var activeCueEnd = if (endPositionMs > activeCueStart) endPositionMs else 0L
            if (activeCueStart > 0L) {
                activeExtractor.seekTo(activeCueStart * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
            val fileDurationMs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION) / 1000L
            } else 0L
            var durationMs = when {
                activeCueEnd > activeCueStart -> activeCueEnd - activeCueStart
                activeCueStart > 0L && fileDurationMs > activeCueStart -> fileDurationMs - activeCueStart
                else -> fileDurationMs
            }

            var sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = if (inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AndroidFormat.ENCODING_PCM_16BIT

            var lastAppliedVarispeedRate: Int? = null
            var activeBitPerfectReported: Boolean? = null
            var ditherStates: Array<TpdfDitherState> = PcmDither.buildChannelStates(channels)
            var ditherByteBuf = ByteArray(0)

            fun canUseTierABitPerfect(sr: Int, ch: Int, decodedEnc: Int): Boolean {
                tierABitPerfectEncoding ?: return false
                if (sr != tierASampleRate || ch != tierAChannels) return false
                if (decodedEnc == AndroidFormat.ENCODING_PCM_FLOAT) return false
                if (isAnyAudiophileDspActive()) return false
                val volBypassed = volumeRef.get() >= 0.995f && duckGainTargetRef.get() >= 0.995f
                if (!volBypassed) return false
                return fadeInMs <= 0L
            }

            fun resolveDitherOutputEncoding(sr: Int, ch: Int, decodedEnc: Int, dspOrGainActive: Boolean): Int {
                val srcBits = when (decodedEnc) {
                    AndroidFormat.ENCODING_PCM_FLOAT,
                    AndroidFormat.ENCODING_PCM_32BIT,
                    AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 24
                    else -> 16
                }
                val targetBits = PcmDither.resolveTargetBitDepth(
                    settings = activeDitherSettings(),
                    sourceBitDepth = srcBits,
                    dspActive = dspOrGainActive,
                ) ?: return AndroidFormat.ENCODING_PCM_FLOAT
                val chMask = if (ch == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO
                if (targetBits == 24 && takesPacked24(sr, chMask)) return AndroidFormat.ENCODING_PCM_24BIT_PACKED
                return if (targetBits == 16) {
                    AndroidFormat.ENCODING_PCM_16BIT
                } else {
                    AndroidFormat.ENCODING_PCM_FLOAT
                }
            }

            val isLightDapTier = app.dazzit.player.core.LowEndChipsetProfile.detect(context).isWeakChipset
            fun ensureAudioTrack(sr: Int, ch: Int, outEnc: Int, bitPerfectMode: Boolean): AudioTrack {
                track?.let {
                    // A managed track running off nominal speed cannot become a direct track.
                    val rateMatches = !bitPerfectMode || lastAppliedVarispeedRate == null || lastAppliedVarispeedRate == sr
                    if (rateMatches && it.sampleRate == sr && it.channelCount == ch && it.audioFormat == outEnc) {
                        if (activeBitPerfectReported != bitPerfectMode) {
                            activeBitPerfectReported = bitPerfectMode
                            onTierChanged(bitPerfectMode, outEnc, sr, ch)
                        }
                        return it
                    }
                    letFinish(it, trackFrames)
                    it.stop()
                    it.release()
                }
                val chMask = if (ch == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO
                val minBuf = AudioTrack.getMinBufferSize(sr, chMask, outEnc).coerceAtLeast(16384)
                val created = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AndroidFormat.Builder()
                            .setSampleRate(sr)
                            .setChannelMask(chMask)
                            .setEncoding(outEnc)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(outputBufferBytes(sr, ch, outEnc, minBuf, !bitPerfectMode))
                    .build()
                val usbOut = if (shouldPreferUsbOutput(bitPerfectMode)) {
                    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        .firstOrNull {
                            it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE ||
                                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                        }
                } else null
                if (usbOut != null) created.preferredDevice = usbOut
                DapDirectOutput.configureAudioTrack(context, audioManager, created, usbOut != null)
                if (canWriteAndroid()) created.play()
                if (flight.enabled.value) {
                    flight.pcmOpen(PcmPath.MEDIACODEC_AUDIOTRACK, created.sampleRate, created.channelCount,
                        streamPcm(pcmEncoding), streamPcm(created.audioFormat))
                }
                track = created
                trackFrames = 0L
                lastAppliedVarispeedRate = sr
                if (activeBitPerfectReported != bitPerfectMode) {
                    activeBitPerfectReported = bitPerfectMode
                    onTierChanged(bitPerfectMode, outEnc, sr, ch)
                }
                return created
            }

            var opening: java.util.concurrent.CompletableFuture<PreloadedSource?>? = null
            var openingFile = false
            fun cancelOpening() {
                val job = opening ?: return
                opening = null
                if (!job.complete(null)) job.getNow(null)?.releaseQuietly()
            }
            fun maybePreloadNext() {
                if (opening != null || preloaded != null) return
                val automixAllowed = automixBridge?.isEnabled() == true
                val strictRelock = automixAllowed && automixBridge?.strictNativeRelock() == true
                if (!gaplessEnabledRef.get() && !automixAllowed) return
                val candidate = gaplessBridge?.peekNextCandidate(activeTrackId) ?: return
                val exclusiveSink = usbRoute.active || tierABitPerfectEncoding != null
                if (strictRelock && exclusiveSink) {
                    val decision = app.dazzit.player.core.decideMixRatePolicy(
                        policy = app.dazzit.player.core.AutoMixRateMismatchPolicy.STRICT_NATIVE_RELOCK,
                        deckA = activeSourceFormat,
                        deckB = candidate.format,
                        exclusiveHardwareSink = true,
                    )
                    if (decision.skipForNativeRate) {
                        val skipped = automixBridge?.getMixPlan(
                            song1Id = activeTrackId,
                            song2Id = candidate.trackId,
                            song1DurationMs = durationMs,
                            song2DurationMs = 180_000L,
                        )
                        val skipCfg = skipped?.config
                        automixBridge?.onStatus(
                            app.dazzit.player.core.AutomixStatus(
                                enabled = true,
                                inMix = false,
                                ready = false,
                                phaseLabel = "Mix Skipped (Native Rate)",
                                bpmFrom = skipCfg?.song1Bpm,
                                bpmTo = skipCfg?.song2Bpm,
                                keyFrom = skipped?.keyFrom,
                                keyTo = skipped?.keyTo,
                                preset = skipCfg?.preset ?: app.dazzit.player.data.DixxitPreset.CLUB_BASS_SWAP,
                                outroCueMs = skipCfg?.mixStartMs,
                                buffering = false,
                            )
                        )
                        return
                    }
                }
                if (candidate.streamed && (!automixAllowed || (strictRelock && exclusiveSink))) return
                if (!automixAllowed && !GaplessPolicy.canStreamGaplessly(activeSourceFormat, candidate.format)) return
                stems?.prepare(candidate)
                // Adjacent CUE slices already have a live decoder on this file.
                if (activeCueEnd > 0 && candidate.uri == activeUri &&
                    kotlin.math.abs(candidate.cueStartMs - activeCueEnd) <= 250L) return
                if (candidate.format.bitDepth == 1 || activeSourceFormat.bitDepth == 1) return
                val claimed = if (candidate.progressive) gaplessBridge.claimStream(candidate) ?: return else null
                val introMs = if (automixAllowed && !(strictRelock && exclusiveSink) && candidate.cueStartMs == 0L && candidate.cueEndMs == 0L &&
                    app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(context)
                ) {
                    val cue = automixBridge?.introCueMs(activeTrackId, candidate.trackId)
                    // A streamed zero can be an immediate start. Never strip it a second time.
                    cue ?: if (candidate.streamed) candidate.streamIntroMs else null
                } else 0L
                // Opening a decoder or reading a stream can outlast the output's buffer. Never block A on it.
                val job = java.util.concurrent.CompletableFuture<PreloadedSource?>()
                opening = job
                openingFile = !candidate.streamed
                Thread({
                    val ready = prepareDeck(candidate, claimed, introMs, wantsHighRes(candidate.format.bitDepth))
                    if (!job.complete(ready)) ready?.releaseQuietly()
                }, "dazzit-mix-open").apply { isDaemon = true; start() }
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var preloadAttempted = false
            var earlyAttempt = false
            val deckRetry = DeckRetry()
            var nextQueueCheck = 0L
            var nextStreamCheck = 0L
            var lastPosReport = 0L
            val decoderTiming = DecoderTiming()
            var lastStatsReport = 0L
            var lastAutomixReport = 0L
            var activeMixConfig: app.dazzit.player.data.DixxitMixConfig? = null
            var mixDeck2Started = false
            var producer = MixProducerState()
            var liveMix: MixLiveProcessor? = null
            var pendingDeck2Local = FloatArray(0)
            var pendingDeck2ReadPos = 0
            var pendingDeck2WriteLen = 0
            var pendingDeck2FramesPos = 0L
            var mixProducerThread: Thread? = null
            var mixQuietAccumMs = 0f
            var mixSkippedNativeRateReported = false
            var mixHandedOver = false
            var currentSmoothedGain = if (effFadeInMs > 0L) 0.05f else managedGain()
            // Only the song that was started by hand fades in. The next one is already playing.
            var fadingIn = effFadeInMs > 0L
            var playedFrames = 0L
            var seekHeadBaseFrames = 0L

            fun stopMixProducer(): Boolean {
                val t = mixProducerThread ?: return true
                val owner = producer
                owner.requestStop(t)
                mixProducerThread = null
                if (owner.finished) return true

                // Detach the entire producer generation, including its stop flag and native queue.
                // A slow blocked read must never publish into or close a replacement deck.
                val abandoned = preloaded
                preloaded = null
                producer = MixProducerState()
                MixTransitionLog.record(MixTransitionLog.Event.HANDOFF_DELAYED)
                Thread({
                    runCatching { abandoned?.source?.close() }
                    t.join()
                    abandoned?.releaseQuietly(closeSource = false)
                    owner.deck.getAndSet(null)?.close()
                }, "dazzit-mix-cleanup").apply { isDaemon = true; start() }
                return false
            }

            var processingMix = false
            fun reportMix(active: Boolean) {
                if (processingMix == active) return
                processingMix = active
                automixBridge?.onMixActive(active)
            }
            stopDeckOnExit = {
                cancelOpening()
                manualMix.clear()
                earlyAttempt = false
                nextQueueCheck = 0L
                nextStreamCheck = 0L
                stopMixProducer()
                producer.deck.getAndSet(null)?.close()
                reportMix(false)
            }

            fun clearPendingDeck2() {
                pendingDeck2Local = FloatArray(0)
                pendingDeck2ReadPos = 0
                pendingDeck2WriteLen = 0
                pendingDeck2FramesPos = 0L
            }

            fun hasPendingDeck2(): Boolean = pendingDeck2WriteLen > pendingDeck2ReadPos

            fun takePendingDeck2Chunk(ch: Int): FloatArray {
                val start = pendingDeck2ReadPos
                pendingDeck2ReadPos = minOf(start + 4096 * ch, pendingDeck2WriteLen)
                return pendingDeck2Local.copyOfRange(start, pendingDeck2ReadPos)
            }

            fun resetAutomixState() {
                cancelOpening()
                manualMix.clear()
                earlyAttempt = false
                nextQueueCheck = 0L
                nextStreamCheck = 0L
                stopMixProducer()
                producer.deck.getAndSet(null)?.close()
                producer = MixProducerState()
                activeMixConfig = null
                liveMix = null
                reportMix(false)
                mixDeck2Started = false
                mixQuietAccumMs = 0f
                lastAutomixReport = -1L
                mixSkippedNativeRateReported = false
                mixHandedOver = false
                if (automixBridge != null) {
                    automixBridge.onStatus(
                        app.dazzit.player.core.AutomixStatus(enabled = automixBridge.isEnabled())
                    )
                }
            }

            fun ensureMixProducerStarted(ready: PreloadedSource) {
                if (mixProducerThread != null) return
                val startCh = ready.channels
                val outputSr = sampleRate
                val outputCh = channels
                val light = liveMix?.plan?.light ?: true
                if (startCh !in 1..2 || outputCh !in 1..2) return
                val owner = producer
                mixProducerThread = Thread({
                    val info = MediaCodec.BufferInfo()
                    val reader = PcmFloatReader()
                    val absoluteCueUs = (ready.candidate.cueStartMs + (ready.introMs ?: 0L)) * 1000L
                    var guard: IntroGuard? = null
                    try {
                        while (!owner.stop.get() && !stopRequested.get() && !owner.outputEos) {
                            if (!owner.inputEos) {
                                val inIdx = ready.codec.dequeueInputBuffer(4_000)
                                if (inIdx >= 0) {
                                    val inBuf = checkNotNull(ready.codec.getInputBuffer(inIdx))
                                    val n = ready.extractor.readSampleData(inBuf, 0)
                                    if (n < 0) {
                                        ready.codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        owner.inputEos = true
                                    } else {
                                        ready.codec.queueInputBuffer(inIdx, 0, n, ready.extractor.sampleTime, 0)
                                        ready.extractor.advance()
                                    }
                                }
                            }
                            val outIdx = ready.codec.dequeueOutputBuffer(info, 4_000)
                            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                val fmt = runCatching { ready.codec.outputFormat }.getOrNull()
                                if (fmt != null) {
                                    val sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else ready.sampleRate
                                    val ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else ready.channels
                                    if (ch !in 1..2 || sr < 8000 || (owner.deck.get() != null && (sr != ready.sampleRate || ch != ready.channels))) {
                                        owner.failed.set(true)
                                        break
                                    }
                                    ready.sampleRate = sr
                                    ready.channels = ch
                                    if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) ready.pcmEncoding = fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                                }
                            } else if (outIdx >= 0) {
                                val ob = runCatching { ready.codec.getOutputBuffer(outIdx) }.getOrNull()
                                if (ob != null && info.size > 0) {
                                    ob.position(info.offset)
                                    ob.limit(info.offset + info.size)
                                    ob.order(ByteOrder.LITTLE_ENDIAN)
                                    val curCh = ready.channels
                                    val curEnc = ready.pcmEncoding
                                    val decoded2 = reader.read(ob, info.size, curEnc)
                                    val trimFrames = ((absoluteCueUs - info.presentationTimeUs).coerceAtLeast(0L) *
                                        ready.sampleRate / 1_000_000L).coerceAtMost((decoded2.size / curCh).toLong())
                                    val off = trimFrames.toInt() * curCh
                                    if (off < decoded2.size) {
                                        val pts = (info.presentationTimeUs - ready.candidate.cueStartMs * 1000L) *
                                            ready.sampleRate / 1_000_000L + trimFrames
                                        if (owner.deck.get() == null && guard == null) {
                                            owner.skipped = pts.coerceAtLeast(0L)
                                            if (ready.introMs == null) guard = IntroGuard(ready.sampleRate, curCh)
                                        }
                                        val checking = guard
                                        val pcm = if (checking != null) checking.accept(decoded2, off) else decoded2
                                        if (pcm != null) {
                                            if (checking != null) owner.skipped += checking.skippedFrames
                                            guard = null
                                            val deck = owner.deck.get() ?: MixDeck(
                                                ready.sampleRate, curCh, outputSr, outputCh, light,
                                            ).also { owner.deck.set(it) }
                                            stems?.second(ready.candidate, pcm,
                                                if (checking == null) info.presentationTimeUs else
                                                    ready.candidate.cueStartMs * 1000L + owner.skipped * 1_000_000L / ready.sampleRate,
                                                ready.sampleRate, curCh)
                                            deck.offer(pcm, if (checking == null) off else 0, owner.stop)
                                        }
                                    }
                                }
                                ready.codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    owner.outputEos = true
                                }
                            }
                        }
                    } catch (_: Exception) {
                        owner.failed.set(true)
                    } finally {
                        // Publish all PCM, codec state and the outstanding block as one handoff.
                        owner.finished = true
                    }
                }, "dazzit-automix-deck2").apply {
                    isDaemon = true
                    priority = Thread.NORM_PRIORITY - 1
                    start()
                }
            }

            /** Writes float samples in the output's own encoding. */
            fun writeEncoded(outTrack: AudioTrack, outSamples: FloatArray, outEnc: Int) {
                trackFrames += (outSamples.size / channels.coerceAtLeast(1))
                when (outEnc) {
                    AndroidFormat.ENCODING_PCM_16BIT -> {
                        val needed = outSamples.size * 2
                        if (ditherByteBuf.size < needed) ditherByteBuf = ByteArray(needed)
                        val writtenBytes = PcmDither.floatToPcm16LeWithTpdf(
                            samples = outSamples,
                            sampleCount = outSamples.size,
                            channels = channels,
                            channelStates = ditherStates,
                            outBytes = ditherByteBuf,
                            shape = activeDitherSettings().shape,
                        )
                        if (canWriteAndroid()) outTrack.writeAll(ditherByteBuf, writtenBytes)
                    }
                    AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
                        val needed = outSamples.size * 3
                        if (ditherByteBuf.size < needed) ditherByteBuf = ByteArray(needed)
                        val writtenBytes = PcmDither.floatToPcm24PackedLeWithTpdf(
                            samples = outSamples,
                            sampleCount = outSamples.size,
                            channels = channels,
                            channelStates = ditherStates,
                            outBytes = ditherByteBuf,
                            shape = activeDitherSettings().shape,
                        )
                        if (canWriteAndroid()) outTrack.writeAll(ditherByteBuf, writtenBytes)
                    }
                    else -> {
                        if (canWriteAndroid()) outTrack.writeAll(outSamples)
                    }
                }
            }

            fun writeProcessedFloats(
                floatSamples: FloatArray,
                effectsActive: Boolean,
                currentTuning: Tuning432Settings,
            ) {
                val fadeInFrames = ((effFadeInMs / 1000.0) * sampleRate).toLong().coerceAtLeast(1L)
                val fadeInEnv = if (fadingIn && playedFrames < fadeInFrames) {
                    (playedFrames.toFloat() / fadeInFrames.toFloat()).coerceIn(0.05f, 1f)
                } else {
                    1f
                }
                val targetGain = managedGain() * fadeInEnv
                val gainActive = currentSmoothedGain < 0.999f || targetGain < 0.999f
                if (gainActive) {
                    currentSmoothedGain = glideGain(floatSamples, currentSmoothedGain, targetGain)
                }

                LiveAudioTelemetryBus.pushInterleavedFloat(
                    samples = floatSamples,
                    sampleCount = floatSamples.size,
                    sampleRateHz = sampleRate,
                    channels = channels,
                )

                val dspOrGainActive = effectsActive || gainActive || replayGainProcessor.isActive()
                val hold = mixHold?.takeIf { it.fits(sampleRate, channels) }
                val outRate = hold?.outputRate ?: sampleRate
                val outEnc = hold?.encoding ?: resolveDitherOutputEncoding(
                    sr = sampleRate,
                    ch = channels,
                    decodedEnc = pcmEncoding,
                    dspOrGainActive = dspOrGainActive,
                )
                val outSamples = hold?.convert(floatSamples) ?: floatSamples
                if (outSamples.isEmpty() || !canWriteAndroid()) return
                val outTrack = ensureAudioTrack(
                    outRate,
                    channels,
                    outEnc,
                    bitPerfectMode = false,
                )
                val desiredVarispeedRate = currentTuning.playbackRateHz(outRate)
                if (lastAppliedVarispeedRate != desiredVarispeedRate) {
                    check(outTrack.setPlaybackRate(desiredVarispeedRate) == AudioTrack.SUCCESS) { "Playback speed unsupported" }
                    lastAppliedVarispeedRate = desiredVarispeedRate
                }
                playedFrames += (outSamples.size / channels.coerceAtLeast(1))
                writeEncoded(outTrack, outSamples, outEnc)
            }

            /** Plays what the held output still owes, then lets the next song open its own. */
            fun endHold() {
                val held = mixHold ?: return
                mixHold = null
                val rest = runCatching { held.finish() }.getOrNull()
                if (rest != null && rest.isNotEmpty()) track?.let { writeEncoded(it, rest, held.encoding) }
                held.close()
                activeBitPerfectReported = null
            }

            fun dropUsb(reason: String) {
                if (usbRoute.sink == null) return
                usbRoute.close()
                // Android's media level can be much higher, even when USB was muted.
                if (!stopRequested.get()) error(reason.substringBefore(". Using") + ". Check output and press Play.")
            }

            /** Mixed, processed or held-clock PCM. The sink owns gain and mute on USB. */
            fun writeFloats(samples: FloatArray, effectsActive: Boolean, tuning: Tuning432Settings) {
                if (usbRoute.sink != null) {
                    if (tuning.playbackRateHz(sampleRate) == sampleRate &&
                        usbRoute.writeMix(activeTrackId, activeSourceFormat, sampleRate, channels, samples)
                    ) {
                        LiveAudioTelemetryBus.pushInterleavedFloat(samples, samples.size, sampleRate, channels)
                        playedFrames += samples.size / channels.coerceAtLeast(1)
                        return
                    }
                    if (stopRequested.get()) return
                    dropUsb("Direct USB stopped. Using Android output.")
                }
                writeProcessedFloats(samples, effectsActive, tuning)
            }

            fun processMixBlock(floatSamples: FloatArray, automixEnabledNow: Boolean, strictRelockNow: Boolean) {
                // Dixxit! live dual-deck Automix (bass swap + swept filter + equal-power blend)
                val mixPosMs = ((bufferInfo.presentationTimeUs / 1000L) - activeCueStart).coerceAtLeast(0L)
                val activeAutomix = automixBridge
                val canPrimeEarly = !isLightDapTier && activeAutomix?.allowEarlyDeck() == true &&
                    !strictRelockNow && usbRoute.sink == null && tierABitPerfectEncoding == null
                val pending = preloaded
                val revoked = pending?.candidate?.let {
                    it.streamed && gaplessBridge?.streamAllowed(it.streamToken) != true
                } == true
                val checkQueue = pending != null && !(mixDeck2Started && pending.candidate.streamed) && mixPosMs >= nextQueueCheck
                if (checkQueue) nextQueueCheck = mixPosMs + 500L
                val stale = checkQueue && gaplessBridge?.peekNextCandidate(activeTrackId) != pending?.candidate
                if (revoked || stale || producer.failed.get() ||
                    (mixProducerThread != null && !PureModeGate.shouldKeepMixRunning(automixEnabledNow, mixDeck2Started || processingMix)) ||
                    (earlyAttempt && !mixDeck2Started && !canPrimeEarly)) {
                    val failed = producer.failed.get()
                    resetAutomixState()
                    preloaded?.releaseQuietly()
                    preloaded = null
                    preloadAttempted = false
                    deckRetry.dropped(mixPosMs, failed)
                }
                val mixReady = preloaded
                val autoTail = automixEnabledNow && activeCueStart == 0L && activeCueEnd == 0L &&
                    durationMs > 4000L && mixPosMs >= maxOf(2000L, durationMs - 24_000L) &&
                    app.dazzit.player.data.DixxitMixStore.autoSkipSilenceFlow.value
                if (activeAutomix != null && PureModeGate.shouldKeepMixRunning(automixEnabledNow, mixDeck2Started || processingMix) &&
                    mixReady != null && durationMs > 4000L) {
                    if (liveMix == null) {
                        val plan = activeAutomix.getMixPlan(
                            activeTrackId, mixReady.candidate.trackId, durationMs, mixReady.durationMs,
                        )
                        liveMix = plan?.let { MixLiveProcessor(it) {
                            !mixReady.candidate.streamed || gaplessBridge?.commitStream(mixReady.candidate) == true
                        } }
                        activeMixConfig = plan?.config
                    }
                    val processor = liveMix
                    var cfg = activeMixConfig
                    // Honor STRICT_NATIVE_RELOCK if an exclusive hardware sink has mismatched format.
                    val isExclusiveSinkNow = usbRoute.active ||
                        tierABitPerfectEncoding != null
                    val rateDecision = mixRates.decide(
                        policy = if (activeAutomix.strictNativeRelock()) {
                            app.dazzit.player.core.AutoMixRateMismatchPolicy.STRICT_NATIVE_RELOCK
                        } else {
                            app.dazzit.player.core.AutoMixRateMismatchPolicy.SEAMLESS_RESAMPLE
                        },
                        deckA = activeSourceFormat,
                        deckB = mixReady.candidate.format,
                        exclusiveHardwareSink = isExclusiveSinkNow,
                    )
                    // The DAC can't change its channel count partway through a stream.
                    if (!rateDecision.allowCrossfade || (usbRoute.active && !mixDeck2Started && mixReady.channels != channels)) {
                        if (!mixSkippedNativeRateReported) {
                            mixSkippedNativeRateReported = true
                            activeAutomix.onStatus(
                                app.dazzit.player.core.AutomixStatus(
                                    enabled = true,
                                    inMix = false,
                                    ready = false,
                                    phaseLabel = "Mix Skipped (Native Rate)",
                                    bpmFrom = cfg?.song1Bpm,
                                    bpmTo = cfg?.song2Bpm,
                                    keyFrom = processor?.plan?.keyFrom,
                                    keyTo = processor?.plan?.keyTo,
                                    preset = cfg?.preset ?: app.dazzit.player.data.DixxitPreset.CLUB_BASS_SWAP,
                                    outroCueMs = cfg?.mixStartMs,
                                    buffering = false,
                                )
                            )
                        }
                        cfg = null
                    }
                    if (autoTail && cfg != null && cfg.updatedAtMs == 0L &&
                        cfg.preset != app.dazzit.player.data.DixxitPreset.CUSTOM &&
                        processor?.plan?.verifiedEnd != true && mixPosMs < cfg.mixStartMs
                    ) {
                        mixQuietAccumMs = if (stems?.originalQuiet ?: isQuietTail(floatSamples))
                            mixQuietAccumMs + floatSamples.size * 1000f / (channels * sampleRate) else 0f
                        if (quietTailReady(durationMs - mixPosMs, mixQuietAccumMs)) {
                            MixTransitionLog.record(MixTransitionLog.Event.QUIET_TAIL_TRIGGER)
                            cfg = cfg.copy(mixEndMs = minOf(durationMs, mixPosMs + 350L),
                                tempoMode = app.dazzit.player.data.DixxitTempoMode.ORIGINAL)
                                .withPreset(app.dazzit.player.data.DixxitPreset.CLEAN_HANDOFF)
                            activeMixConfig = cfg
                            mixQuietAccumMs = 0f
                        }
                    }
                    // Normal devices can offer a manual blend as soon as the local deck is primed.
                    val primeLead = if (canPrimeEarly) durationMs else 1_500L
                    if (automixEnabledNow && cfg != null && mixPosMs >= cfg.mixStartMs - primeLead && mixProducerThread == null) {
                        if (gaplessBridge?.peekNextCandidate(activeTrackId) == mixReady.candidate) {
                            ensureMixProducerStarted(mixReady)
                        } else {
                            mixReady.releaseQuietly()
                            preloaded = null
                            preloadAttempted = false
                            deckRetry.dropped(mixPosMs, failed = false)
                            activeMixConfig = null
                            liveMix = null
                            cfg = null
                        }
                    }
                    if (automixEnabledNow && cfg != null && !mixDeck2Started && mixProducerThread != null) {
                        val buffered = (producer.deck.get()?.queuedFrames ?: 0) >= mixReady.sampleRate / 5
                        val manual = manualMix.update(cfg, mixPosMs, buffered)
                        if (manual != null && gaplessBridge?.peekNextCandidate(activeTrackId) == mixReady.candidate) {
                            cfg = manual.withPreset(app.dazzit.player.data.DixxitPreset.SMOOTH_BLEND)
                            activeMixConfig = cfg
                            lastAutomixReport = 0L
                        }
                    } else manualMix.clear()
                    if (automixEnabledNow && cfg != null && mixPosMs < cfg.mixStartMs &&
                        mixPosMs - lastAutomixReport >= 500L
                    ) {
                        lastAutomixReport = mixPosMs
                        val secsLeft = (((cfg.mixStartMs - mixPosMs) + 500L) / 1000L).toInt().coerceAtLeast(1)
                        val deck2Queued = producer.deck.get()?.queuedFrames ?: 0
                        val isBufferingMix = mixProducerThread != null && deck2Queued < mixReady.sampleRate / 5
                        activeAutomix.onStatus(
                            app.dazzit.player.core.AutomixStatus(
                                enabled = true,
                                inMix = false,
                                ready = deck2Queued >= mixReady.sampleRate / 5,
                                startsInSec = if (secsLeft <= 12) secsLeft else null,
                                bpmFrom = cfg.song1Bpm,
                                bpmTo = cfg.song2Bpm,
                                keyFrom = processor?.plan?.keyFrom,
                                keyTo = processor?.plan?.keyTo,
                                preset = cfg.preset,
                                outroCueMs = cfg.mixStartMs,
                                nextSpeed = processor?.speed(cfg),
                                mixLengthMs = cfg.mixDurationMs,
                                buffering = isBufferingMix,
                            )
                        )
                    }
                    if (cfg != null && processor != null && mixPosMs >= cfg.mixStartMs) {
                        val deck = producer.deck.get()
                        if (deck != null && deck.outputRate == sampleRate && deck.outputChannels == channels) {
                            val underruns = track?.underrunCount ?: usbRoute.sink?.health()?.underruns ?: 0
                            mixHandedOver = processor.process(floatSamples, deck, cfg, mixPosMs, underruns, activeAutomix, stems?.mixed == true)
                            if (processor.started) reportMix(true)
                            mixDeck2Started = processor.consumed
                            if (mixDeck2Started) producer.prepareHandoff(
                                mixProducerThread, cfg.mixEndMs - mixPosMs, mixHandedOver,
                            )
                        }
                    }
                }
            }

            while (!stopRequested.get()) {
                if (activeStreamToken != 0L && gaplessBridge?.streamAllowed(activeStreamToken) != true)
                    error("Stream stopped")
                val job = opening
                if (job != null && openingFile && sawOutputEos && !hasPendingDeck2()) {
                    // A song's last buffers can beat a decoder that was only just asked for.
                    val bufferedMs = track?.let {
                        (trackFrames - (it.playbackHeadPosition.toLong() and 0xffffffffL)).coerceAtLeast(0L) *
                            1000L / it.playbackRate.coerceAtLeast(1)
                    } ?: 0L
                    val giveUp = SystemClock.elapsedRealtime() + minOf(bufferedMs, if (isLightDapTier) 160L else 240L)
                    if (!job.isDone) MixTransitionLog.record(MixTransitionLog.Event.HANDOFF_DELAYED)
                    while (!job.isDone && !stopRequested.get() && !isPausedFlag.get() && seekRequestMs.get() == null) {
                        val left = giveUp - SystemClock.elapsedRealtime()
                        if (left <= 0L) break
                        try {
                            job.get(minOf(left, 8L), java.util.concurrent.TimeUnit.MILLISECONDS)
                        } catch (_: java.util.concurrent.TimeoutException) {
                            // Recheck transport requests before waiting again.
                        }
                    }
                    if (stopRequested.get()) break
                }
                if (job != null && job.isDone) {
                    opening = null
                    val ready = job.getNow(null)
                    val mixing = PureModeGate.shouldKeepMixRunning(automixBridge?.isEnabled() == true, mixDeck2Started || processingMix)
                    val seamlessOnly = !mixing || (automixBridge?.strictNativeRelock() == true &&
                        (usbRoute.active || tierABitPerfectEncoding != null))
                    val usable = ready != null && if (seamlessOnly) {
                        (mixing || gaplessEnabledRef.get()) && !ready.candidate.streamed &&
                            ready.sampleRate == sampleRate && ready.channels == channels && ready.pcmEncoding == pcmEncoding
                    } else true
                    val wanted = ready != null && gaplessBridge?.peekNextCandidate(activeTrackId) == ready.candidate
                    if (usable && wanted) preloaded = ready else ready?.releaseQuietly()
                    if (ready != null && !wanted) {
                        // The queue changed while this one opened. The new next song still needs a deck.
                        if (sawOutputEos) {
                            maybePreloadNext()
                            if (opening != null && openingFile) continue
                        } else {
                            preloadAttempted = false
                            deckRetry.dropped(lastPosReport, failed = false)
                        }
                    }
                }
                // A seek or pause made at the very end belongs to this song, not the next one.
                if (sawOutputEos && !hasPendingDeck2() && seekRequestMs.get() == null && !isPausedFlag.get()) {
                    val ready = preloaded
                    // Queue edits and gain changes during preload invalidate the old candidate.
                    if (ready != null && PureModeGate.mixHandoffAllowed(gaplessEnabledRef.get(), automixBridge?.isEnabled() == true, mixDeck2Started) &&
                        gaplessBridge?.acceptsHandoff(activeTrackId, ready.candidate, mixDeck2Started) == true) {
                        // Recheck at commit: policy, decoder format and queue can change after preload.
                        val strictSink = automixBridge?.strictNativeRelock() == true &&
                            (usbRoute.active || tierABitPerfectEncoding != null)
                        if (strictSink && (!GaplessPolicy.canStreamGaplessly(activeSourceFormat, ready.candidate.format) ||
                            ready.sampleRate != sampleRate || ready.channels != channels || ready.pcmEncoding != pcmEncoding ||
                            ready.candidate.streamed || mixDeck2Started)) break
                        val wasMixing = mixDeck2Started
                        // Without an overlap there is nothing to hold the old clock for.
                        // Ending here reopens the DAC at the next song's own rate.
                        if (!usbRoute.handoff(ready.sampleRate, ready.channels, wasMixing,
                                automixBridge?.strictNativeRelock() == true)) {
                            if (!wasMixing) break
                            dropUsb("Direct USB can't continue this mix. Using Android output.")
                        }
                        val producerWasStarted = mixProducerThread != null
                        val handedBpm = activeMixConfig?.song2Bpm
                        val handedKey = liveMix?.plan?.keyTo
                        if (!stopMixProducer() || producer.failed.get()) break
                        if (stopRequested.get()) break
                        if (seekRequestMs.get() != null) continue

                        if (gaplessBridge?.acceptsHandoff(activeTrackId, ready.candidate, wasMixing) != true) break
                        val newCueStart = ready.candidate.cueStartMs.coerceAtLeast(0L)
                        val skippedFrames = if (wasMixing) producer.skipped else 0L
                        val carriedFrames = if (wasMixing) producer.deck.get()?.playedFrames ?: 0L else 0L
                        val carriedPosMs = if (carriedFrames > 0L && ready.sampleRate > 0) {
                            ((carriedFrames + skippedFrames) * 1000L) / ready.sampleRate
                        } else 0L
                        val nextInputEos: Boolean
                        val nextOutputEos: Boolean
                        if (wasMixing) {
                            // Hand unread Deck 2 float PCM through the normal output path so
                            // PCM16/24 dither and rate/channel changes never drop or mis-write tail audio.
                            pendingDeck2Local = producer.deck.get()?.handoff() ?: FloatArray(0)
                            pendingDeck2ReadPos = 0
                            pendingDeck2WriteLen = pendingDeck2Local.size
                            pendingDeck2FramesPos = carriedFrames + skippedFrames
                            nextInputEos = producer.inputEos
                            nextOutputEos = producer.outputEos
                        } else {
                            clearPendingDeck2()
                            if (producerWasStarted) {
                                // Pre-roll advanced Deck 2 before EOS arrived without mixing;
                                // discard buffered audio and rewind safely to cue start.
                                val rewound = runCatching {
                                    ready.extractor.seekTo(newCueStart * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                                    ready.codec.flush()
                                }.isSuccess
                                if (!rewound) {
                                    ready.releaseQuietly()
                                    preloaded = null
                                    resetAutomixState()
                                    break
                                }
                            }
                            nextInputEos = false
                            nextOutputEos = false
                        }

                        if (!wasMixing && ready.candidate.streamed && gaplessBridge?.commitStream(ready.candidate) != true) break
                        if (!wasMixing || ready.channels != channels) endHold()
                        preloaded = null
                        // Closing a decoder can take longer than the output's buffer lasts.
                        val doneCodec = activeCodec
                        val doneExtractor = activeExtractor
                        val doneStream = activeStream
                        Thread({
                            runCatching {
                                doneCodec?.stop()
                                doneCodec?.release()
                            }
                            runCatching { doneExtractor?.release() }
                            runCatching { doneStream?.close() }
                        }, "dazzit-song-release").apply { isDaemon = true; start() }
                        activeStream = ready.source
                        activeStreamToken = if (ready.candidate.progressive) ready.candidate.streamToken else 0L
                        activeExtractor = ready.extractor
                        activeCodec = ready.codec
                        if (!wasMixing) effects.resetRoom()
                        stems?.promote(ready.candidate)
                        activeTrackId = ready.candidate.trackId
                        activeUri = ready.candidate.uri
                        setReplayGain(ready.candidate.replayGainDb != null, ready.candidate.replayGainDb ?: 0f, glide = wasMixing)
                        activeSourceFormat = ready.candidate.format
                        usbRoute.ensureDepth(activeSourceFormat, ready.sampleRate, ready.channels)
                        activeCueStart = newCueStart
                        decoderTiming.reset()
                        activeCueEnd = if (ready.candidate.cueEndMs > activeCueStart) ready.candidate.cueEndMs else 0L
                        durationMs = ready.durationMs
                        sampleRate = ready.sampleRate
                        channels = ready.channels
                        pcmEncoding = ready.pcmEncoding
                        fadingIn = false
                        val heldOutput = mixHold
                        val openOutput = track
                        if (wasMixing && usbRoute.sink == null && openOutput != null && openOutput.channelCount == channels) {
                            mixHold = MixOutputHold(
                                openOutput.audioFormat, openOutput.sampleRate, sampleRate, channels,
                                heldOutput?.finish() ?: FloatArray(0),
                            )
                            heldOutput?.close()
                        } else if (heldOutput != null) {
                            mixHold = null
                            heldOutput.close()
                        }
                        ditherStates = PcmDither.buildChannelStates(channels)
                        sawInputEos = nextInputEos
                        sawOutputEos = nextOutputEos
                        preloadAttempted = false
                        deckRetry.reset()
                        seekHeadBaseFrames = track?.let { it.playbackHeadPosition.toLong() and 0xFFFFFFFFL } ?: 0L
                        playedFrames = 0L
                        lastPosReport = carriedPosMs
                        resetAutomixState()
                        if (wasMixing && automixBridge != null) {
                            MixTransitionLog.record(MixTransitionLog.Event.HANDOFF_COMPLETE)
                            automixBridge.onStatus(
                                app.dazzit.player.core.AutomixStatus(
                                    enabled = automixBridge.isEnabled(),
                                    handedOver = true,
                                    bpmFrom = handedBpm,
                                    keyFrom = handedKey,
                                )
                            )
                        }
                        gaplessBridge?.onGaplessTransitioned(ready.candidate, durationMs, carriedPosMs)
                        continue
                    } else {
                        resetAutomixState()
                        break
                    }
                }

                if (isPausedFlag.get()) {
                    pauseUsbPcm(usbRoute, activeSourceFormat)
                    continue
                }

                val ext = activeExtractor ?: break
                val mc = activeCodec ?: break

                val seekTo = seekRequestMs.getAndSet(null)
                if (seekTo != null) {
                    // CRITICAL: Stop Deck 2 producer thread BEFORE releasing preloaded codec,
                    // otherwise scrubbing breaks MixxIt! permanently for the rest of the track.
                    resetAutomixState()
                    clearPendingDeck2()
                    preloaded?.releaseQuietly()
                    preloaded = null
                    preloadAttempted = false
                    deckRetry.reset()
                    val targetAbsMs = (activeCueStart + seekTo).coerceAtLeast(activeCueStart)
                    ext.seekTo(targetAbsMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    decoderTiming.reset()
                    mc.flush()
                    effects.afterSeek()
                    // The codec flush doesn't discard samples already queued in AudioTrack.
                    track?.let { out ->
                        out.pause()
                        out.flush()
                        trackFrames = 0L
                        if (mixHold == null && canWriteAndroid()) out.play()
                    }
                    mixHold?.let { held ->
                        // A jump is the moment to go back to the song's own rate.
                        mixHold = null
                        held.close()
                        activeBitPerfectReported = null
                        track?.release()
                        track = null
                    }
                    if (!usbRoute.seek(activeSourceFormat)) {
                        error("USB unavailable. Check output and press Play.")
                    }
                    seekHeadBaseFrames = track?.let { it.playbackHeadPosition.toLong() and 0xFFFFFFFFL } ?: 0L
                    playedFrames = 0L
                    sawInputEos = false
                    sawOutputEos = false
                }

                if (hasPendingDeck2()) {
                    val ch = channels.coerceAtLeast(1)
                    val chunk = takePendingDeck2Chunk(ch)
                    val chunkPosition = pendingDeck2FramesPos
                    val currentTuning = activeTuning()
                    val effectsActive = effects.update(
                        sampleRate,
                        channels,
                        activeEqPreset(),
                        activeTubeAmp(),
                        activeR2rDac(),
                        currentTuning,
                    )
                    effects.process(chunk)
                    writeFloats(chunk, effectsActive, currentTuning)
                    val rawPosMs = (chunkPosition * 1000L) / sampleRate.coerceAtLeast(1)
                    pendingDeck2FramesPos += (chunk.size / ch)
                    if (!hasPendingDeck2()) clearPendingDeck2()
                    val latencyMs = track?.let { outTrack ->
                        val headFrames = outTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        val consumedSinceBase = (headFrames - seekHeadBaseFrames).coerceAtLeast(0L)
                        val queuedFrames = (playedFrames - consumedSinceBase).coerceAtLeast(0L)
                        val rate = outTrack.sampleRate.coerceAtLeast(1).toLong()
                        ((queuedFrames * 1000L) / rate).coerceIn(0L, 1_500L)
                    } ?: 0L
                    val relPosMs = (rawPosMs - latencyMs).coerceAtLeast(0L)
                    if (relPosMs - lastPosReport >= 160L || relPosMs < lastPosReport) {
                        lastPosReport = relPosMs
                        onPosition(relPosMs, durationMs)
                    }
                    continue
                }

                if (!sawInputEos) {
                    val inIdx = mc.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = mc.getInputBuffer(inIdx)!!
                        val sampleSize = readSample(ext, inBuf)
                        if (sampleSize < 0) {
                            mc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sawInputEos = true
                            if (!preloadAttempted) {
                                preloadAttempted = true
                                maybePreloadNext()
                            }
                        } else {
                            mc.queueInputBuffer(inIdx, 0, sampleSize, ext.sampleTime, 0)
                            ext.advance()
                        }
                    }
                }

                val outIdx = mc.dequeueOutputBuffer(bufferInfo, 10_000)
                if (stopRequested.get()) break
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = mc.outputFormat
                        sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        pcmEncoding = if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else AndroidFormat.ENCODING_PCM_16BIT
                        ditherStates = PcmDither.buildChannelStates(channels)
                        val live = producer.deck.get()
                        if (live != null && (sampleRate != live.outputRate || channels != live.outputChannels)) {
                            producer.failed.set(true)
                        }
                    }

                    outIdx >= 0 -> {
                        val outBuf = mc.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            if (verifyOpus) {
                                onOpusDecoded(sampleRate)
                                verifyOpus = false
                            }
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)

                            val automixEnabledNow = automixBridge?.isEnabled() == true
                            val strictRelockNow = automixEnabledNow && automixBridge?.strictNativeRelock() == true
                            // Preserve the existing exclusive route even while queue metadata is unavailable.
                            // Strict mode only reuses identical PCM. Other formats must reopen via normal play.
                            val allowExclusiveSolo = !automixEnabledNow || (strictRelockNow && !processingMix && !hasPendingDeck2())

                            val stemActive = stems?.beginBlock() == true
                            val usbInteger = usbRoute.active && !stemActive &&
                                usbRoute.sink?.clockLockedRateHz == sampleRate &&
                                usbRoute.sink?.activeAltSetting?.channels == channels &&
                                usbRawBits(pcmEncoding, activeSourceFormat.bitDepth) != 0 &&
                                !isAnyAudiophileDspActive() &&
                                effFadeInMs <= 0L
                            fun writeUsbRaw(): Boolean {
                                outBuf.position(bufferInfo.offset)
                                return usbRoute.writeRaw(activeTrackId, activeSourceFormat, outBuf, bufferInfo.size, pcmEncoding)
                            }
                            val wroteUsbDirect = usbInteger && allowExclusiveSolo && writeUsbRaw()
                            // Seamless mixing stays on the DAC. A song already resampled to a held
                            // clock also stays there until a seek or its natural end.
                            val keepUsb = usbRoute.supports(sampleRate, channels) &&
                                (!allowExclusiveSolo || !usbInteger || usbRoute.heldRate != 0)
                            if (!wroteUsbDirect && !keepUsb) {
                                dropUsb("Direct USB unavailable for this format. Using Android output.")
                            }

                            val useTierA = !stemActive && !usbRoute.active && !wroteUsbDirect &&
                                allowExclusiveSolo &&
                                mixHold == null &&
                                canUseTierABitPerfect(sampleRate, channels, pcmEncoding) &&
                                (pcmEncoding == tierABitPerfectEncoding)
                            if (remotePcm != null) {
                                val width = when (pcmEncoding) {
                                    AndroidFormat.ENCODING_PCM_16BIT -> 2
                                    AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                    AndroidFormat.ENCODING_PCM_32BIT -> 4
                                    AndroidFormat.ENCODING_PCM_FLOAT -> 0
                                    else -> throw UnreadableSource("Unsupported decoder PCM")
                                }
                                remotePcm(sampleRate, channels, width, ByteArray(bufferInfo.size).also { outBuf.get(it) })
                            } else if (wroteUsbDirect) {
                                effects.close()
                                outBuf.position(bufferInfo.offset)
                                LiveAudioTelemetryBus.pushPcmByteBuffer(
                                    buffer = outBuf,
                                    offset = bufferInfo.offset,
                                    byteCount = bufferInfo.size,
                                    pcmEncoding = pcmEncoding,
                                    sampleRateHz = sampleRate,
                                    channels = channels,
                                )
                                val bytesPerSample = pcmBytes(pcmEncoding)
                                playedFrames += (bufferInfo.size / (bytesPerSample * channels.coerceAtLeast(1)))
                            } else if (useTierA && tierABitPerfectEncoding != null) {
                                effects.close()
                                LiveAudioTelemetryBus.pushPcmByteBuffer(
                                    buffer = outBuf,
                                    offset = bufferInfo.offset,
                                    byteCount = bufferInfo.size,
                                    pcmEncoding = pcmEncoding,
                                    sampleRateHz = sampleRate,
                                    channels = channels,
                                )
                                if (!canWriteAndroid()) {
                                    mc.releaseOutputBuffer(outIdx, false)
                                    break
                                }
                                val outTrack = ensureAudioTrack(sampleRate, channels, tierABitPerfectEncoding, bitPerfectMode = true)
                                val bytesPerSample = pcmBytes(pcmEncoding)
                                playedFrames += (bufferInfo.size / (bytesPerSample * channels.coerceAtLeast(1)))
                                trackFrames += (bufferInfo.size / (bytesPerSample * channels.coerceAtLeast(1)))
                                if (canWriteAndroid()) outTrack.writeAll(outBuf, bufferInfo.size)
                            } else {
                                val floatSamples = pcmReader.read(outBuf, bufferInfo.size, pcmEncoding)
                                val currentTuning = activeTuning()
                                val effectsActive = effects.update(sampleRate, channels, activeEqPreset(),
                                    activeTubeAmp(), activeR2rDac(), currentTuning)
                                // Stem levels belong to each deck. A single room and peak guard
                                // must hear both decks throughout the overlap.
                                val stemsFirst = stems?.afterMix == true
                                val effectsLast = stemsFirst || effects.roomActive
                                if (stemsFirst) {
                                    stems?.process(floatSamples, bufferInfo.presentationTimeUs, sampleRate, channels, automixEnabledNow)
                                }
                                if (!effectsLast) effects.process(floatSamples)
                                processMixBlock(floatSamples, automixEnabledNow, strictRelockNow)
                                if (effectsLast) effects.process(floatSamples)

                                // Outside the overlap the original integers go to the DAC untouched.
                                if (usbInteger && !processingMix && !effectsActive && usbRoute.active && writeUsbRaw()) {
                                    LiveAudioTelemetryBus.pushInterleavedFloat(floatSamples, floatSamples.size, sampleRate, channels)
                                    playedFrames += floatSamples.size / channels.coerceAtLeast(1)
                                } else {
                                    writeFloats(floatSamples, effectsActive || stemActive, currentTuning)
                                }
                            }
                        }
                        mc.releaseOutputBuffer(outIdx, false)

                        val absPosMs = bufferInfo.presentationTimeUs / 1000L
                        decoderTiming.observe(absPosMs)
                        val rawRelPosMs = (absPosMs - activeCueStart).coerceAtLeast(0L)
                        val latencyMs = track?.let { outTrack ->
                            val headFrames = outTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                            val consumedSinceBase = (headFrames - seekHeadBaseFrames).coerceAtLeast(0L)
                            val queuedFrames = (playedFrames - consumedSinceBase).coerceAtLeast(0L)
                            val rate = outTrack.sampleRate.coerceAtLeast(1).toLong()
                            ((queuedFrames * 1000L) / rate).coerceIn(0L, 1_500L)
                        } ?: 0L
                        val relPosMs = (rawRelPosMs - latencyMs).coerceAtLeast(0L)
                        // Early gapless / Mixxit! pre-buffer (28s early when Mixxit! is enabled so fade-outs can be trimmed)
                        val automixOn = automixBridge?.isEnabled() == true
                        val early = automixOn && !isLightDapTier && automixBridge?.allowEarlyDeck() == true &&
                            automixBridge.strictNativeRelock().not() && usbRoute.sink == null && tierABitPerfectEncoding == null
                        val normalAt = localPreloadAtMs(durationMs, automixOn, false)
                        // A progressive source may become available after the initial queue peek.
                        if (automixOn && preloaded == null && opening == null && preloadAttempted &&
                            rawRelPosMs >= nextStreamCheck && durationMs - rawRelPosMs >= 1_500L &&
                            app.dazzit.player.stream.streamCueDue(rawRelPosMs, durationMs)) {
                            nextStreamCheck = rawRelPosMs + 500L
                            if (gaplessBridge?.peekNextCandidate(activeTrackId)?.streamed == true) {
                                preloadAttempted = false
                            }
                        }
                        // Give a failed speculative open one normal retry near the outro.
                        if (earlyAttempt && preloaded == null && rawRelPosMs >= normalAt) {
                            earlyAttempt = false
                            preloadAttempted = false
                        }
                        if (!preloadAttempted && deckRetry.due(rawRelPosMs) &&
                            (gaplessEnabledRef.get() || automixOn) && durationMs > 6_000L &&
                            rawRelPosMs >= localPreloadAtMs(durationMs, automixOn, early)) {
                            earlyAttempt = rawRelPosMs < normalAt
                            preloadAttempted = true
                            maybePreloadNext()
                        }
                        if (mixHandedOver) {
                            sawOutputEos = true
                        }
                        if (relPosMs - lastPosReport >= 160L || relPosMs < lastPosReport) {
                            lastPosReport = relPosMs
                            onPosition(relPosMs, durationMs)
                        }
                        if (relPosMs - lastStatsReport >= 800L || relPosMs < lastStatsReport) {
                            lastStatsReport = relPosMs
                            val activeUsb = usbRoute.sink?.takeIf { it.isNativeTransportActive }
                            if (activeUsb != null) {
                                val health = activeUsb.health()
                                onStreamStats(health.bufferMs, health.underruns)
                            } else {
                                track?.let { t ->
                                    val bufMs = ((t.bufferSizeInFrames.toLong() * 1000L) /
                                        t.sampleRate.coerceAtLeast(1)).toInt()
                                    onStreamStats(bufMs, t.underrunCount)
                                }
                            }
                        }

                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 ||
                            (activeCueEnd > 0L && absPosMs >= activeCueEnd)
                        ) {
                            // Seamless single-file CUE transition without reopening USB DAC or AudioTrack
                            if (activeCueEnd > 0L && gaplessEnabledRef.get()) {
                                val nextCandidate = gaplessBridge?.peekNextCandidate(activeTrackId)
                                if (nextCandidate != null && !nextCandidate.streamed &&
                                    nextCandidate.uri == activeUri &&
                                    kotlin.math.abs(nextCandidate.cueStartMs - activeCueEnd) <= 250L &&
                                    GaplessPolicy.canStreamGaplessly(activeSourceFormat, nextCandidate.format)
                                ) {
                                    resetAutomixState()
                                    preloaded?.releaseQuietly()
                                    preloaded = null
                                    setReplayGain(nextCandidate.replayGainDb != null, nextCandidate.replayGainDb ?: 0f)
                                    stems?.promote(nextCandidate)
                                    activeTrackId = nextCandidate.trackId
                                    activeSourceFormat = nextCandidate.format
                                    activeCueStart = nextCandidate.cueStartMs
                                    activeCueEnd = if (nextCandidate.cueEndMs > activeCueStart) nextCandidate.cueEndMs else 0L
                                    durationMs = when {
                                        activeCueEnd > activeCueStart -> activeCueEnd - activeCueStart
                                        fileDurationMs > activeCueStart -> fileDurationMs - activeCueStart
                                        else -> durationMs
                                    }
                                    preloadAttempted = false
                                    deckRetry.reset()
                                    lastPosReport = -1L
                                    gaplessBridge.onGaplessTransitioned(nextCandidate, durationMs)
                                    onPosition(0L, durationMs)
                                    continue
                                }
                            }
                            sawOutputEos = true
                        }
                    }
                }
            }
            if (!stopRequested.get()) {
                if (sawOutputEos && remotePcm == null) {
                    while (!stopRequested.get() && seekRequestMs.get() == null) {
                        writeFloats(effects.takeTail() ?: break, true, tuning432Ref.get())
                    }
                }
                if (sawOutputEos) endHold()
                track?.let { letFinish(it, trackFrames) }
                if (isPausedFlag.get()) {
                    // Paused in the last moment: the next song waits for Play.
                    usbRoute.finish()
                    if (usbRoute.active) parkPcm(usbRoute)
                    while (isPausedFlag.get() && !stopRequested.get()) {
                        if (idlePcm.get() != null) awaitPausedUsb(pcm = true) else isPausedFlag.awaitResume { stopRequested.get() }
                    }
                    track?.let { letFinish(it, trackFrames) }
                }
                // The next play request may claim the same interface immediately.
                // Drain, join and release the old clock before posting completion.
                usbRoute.finish()
                if (usbPolicy.release == UsbRelease.NEVER) parkPcm(usbRoute)
                usbRoute.close()
                if (!stopRequested.get()) onCompleted()
            }
        } catch (e: Exception) {
            if (!stopRequested.get()) {
                fail(e.message ?: "Playback error", isDecoderFailure(e))
            }
        } finally {
            effects.close()
            stopDeckOnExit?.invoke()
            mixHold?.close()
            if (automixBridge != null) {
                automixBridge.onStatus(app.dazzit.player.core.AutomixStatus(enabled = automixBridge.isEnabled()))
            }
            if (stopRequested.get() && usbPolicy.release == UsbRelease.NEVER && !releaseRequested) parkPcm(usbRoute)
            usbRoute.close()
            if (usbPolicy.release != UsbRelease.NEVER || releaseRequested) idlePcm.getAndSet(null)?.close()
            activeStream?.close()
            preloaded?.releaseQuietly()
            try {
                track?.stop()
                track?.release()
            } catch (_: Exception) {
            }
            try {
                activeCodec?.stop()
                activeCodec?.release()
            } catch (_: Exception) {
            }
            try {
                activeExtractor?.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Lossless local PCM on USB Direct, decoded and delivered inside Rust. False leaves the DAC open and
     * untouched (or still playing what is queued) for the Android decoder to carry on with.
     */
    private fun PlayRequest.playUsbFromRust(route: UsbMixRoute): Boolean {
        val sink = route.sink as? UsbDirectPcmSink ?: return false
        val alt = sink.activeAltSetting ?: return false
        if (!canFeedUsbFromRust(
                sourceCodec, uri.scheme, streamed = streamSource != null, remote = remotePcm != null,
                processing = needsPcmProcessing() || stemRoute(), source = sourceFormat,
                clockHz = sink.clockLockedRateHz, altChannels = alt.channels, altBits = alt.bitResolution,
            )
        ) return false
        val feed = openUsbFeed(context, uri, startPositionMs, endPositionMs, alt.bitResolution, sourceFormat)
            ?: return false
        return feed.use { runUsbFeed(route, it) }
    }

    private fun PlayRequest.stemRoute(): Boolean {
        val decks = stems ?: return false
        if (decks.requiresPcm(activeTrackId)) return true
        if (!gaplessEnabledRef.get()) return false
        val next = gaplessBridge?.peekNextCandidate(activeTrackId) ?: return false
        return !next.streamed && decks.requiresPcm(next.trackId)
    }

    private fun PlayRequest.needsPcmProcessing() =
        isAnyAudiophileDspActive() || automixBridge?.isEnabled() == true

    private fun PlayRequest.runUsbFeed(route: UsbMixRoute, feed: UsbDecodeFeed): Boolean {
        var song = uri
        var format = sourceFormat
        var cueStart = startPositionMs.coerceAtLeast(0L)
        var cueEnd = if (endPositionMs > cueStart) endPositionMs else 0L
        var refused: GaplessTrackCandidate? = null
        val queue = gaplessBridge?.let { bridge ->
            RustGaplessQueue(
                activeTrackId, format,
                { id, _ -> if (gaplessEnabledRef.get()) bridge.peekNextCandidate(id) else null },
            ) { next ->
                (stems?.requiresPcm(next.trackId) != true && queueUsbFeed(context, feed, next))
                    .also { if (!it) refused = next }
            }
        }
        fun moveTo(next: GaplessTrackCandidate, durationMs: Long) {
            song = next.uri
            format = next.format
            cueStart = next.cueStartMs.coerceAtLeast(0L)
            cueEnd = if (next.cueEndMs > cueStart) next.cueEndMs else 0L
            refused = null
            activeTrackId = next.trackId
            setReplayGain(next.replayGainDb != null, next.replayGainDb ?: 0f)
            gaplessBridge?.onGaplessTransitioned(next, durationMs)
        }
        // The Android decoder path reads these and carries on with the same DAC stream.
        fun handOver(): Boolean {
            uri = song
            sourceFormat = format
            startPositionMs = cueStart
            endPositionMs = cueEnd
            return false
        }

        var transitions = 0uL
        var durationMs = feed.format().durationMs.toLong()
        var stalls = 0
        var lastMeter = 0L
        var lastPosition = 0L
        var lastStats = 0L
        while (!stopRequested.get()) {
            if (isPausedFlag.get()) {
                pauseUsbPcm(route, format)
                if (stopRequested.get()) break
                // The paused stream was released with its queued audio.
                feed.rewind()
                queue?.onSeek(transitions)
                stalls = 0
                continue
            }
            val sink = route.sink as? UsbDirectPcmSink ?: error("Direct USB stopped. Check output and press Play.")
            val seek = seekRequestMs.getAndSet(null)
            if (seek != null) {
                val step = sink.seek(feed, seek)
                transitions = step.transitions
                durationMs = step.durationMs.toLong()
                queue?.onSeek(transitions)?.let { moveTo(it, durationMs) }
                if (!route.seek(format)) error("USB unavailable. Check output and press Play.")
                onPosition(step.positionMs.toLong(), durationMs)
                continue
            }
            if (needsPcmProcessing()) {
                val at = feed.handbackMs()
                if (at != null) {
                    seekRequestMs.compareAndSet(null, at.toLong())
                    return handOver()
                }
            }
            val step = sink.pump(feed)
            transitions = step.transitions
            durationMs = step.durationMs.toLong()
            queue?.transition(transitions)?.let { moveTo(it, durationMs) }
            val now = SystemClock.elapsedRealtime()
            if (now - lastMeter >= 40L) {
                lastMeter = now
                val meter = feed.pollMeterPcm(LiveAudioTelemetryBus.hasReaders())
                LiveAudioTelemetryBus.pushNativePcm(meter, format.sampleRate, format.channels)
            }
            if (now - lastPosition >= 160L) {
                lastPosition = now
                onPosition(step.positionMs.toLong(), durationMs)
                queue?.preload(step.positionMs.toLong(), durationMs)
                if (queue?.isStale() == true && feed.dropNext()) queue.onSeek(transitions)
            }
            if (now - lastStats >= 800L) {
                lastStats = now
                val health = sink.health()
                onStreamStats(health.bufferMs, health.underruns)
            }
            if (step.frames > 0u) {
                route.reportNative(activeTrackId, format, step.frames.toInt())
                stalls = 0
                continue
            }
            if (step.ended && feed.handbackMs() != null) {
                // A next song Rust can't carry still follows on this stream.
                val next = refused
                if (next != null && gaplessEnabledRef.get() &&
                    gaplessBridge?.acceptsHandoff(activeTrackId, next, false) == true
                ) {
                    moveTo(next, next.durationMs)
                    return handOver()
                }
                route.finish()
                if (usbPolicy.release == UsbRelease.NEVER) parkPcm(route)
                route.close()
                if (!stopRequested.get()) onCompleted()
                return true
            }
            // The ring is full, or a finished song's tail is still playing.
            if (++stalls > 600) error("Direct USB stopped. Check output and press Play.")
            try {
                Thread.sleep(2L)
            } catch (_: InterruptedException) {
                break
            }
        }
        return true
    }

    private fun PlayRequest.tryPlayViaRustDecoder(): Boolean {
        if (streamSource != null || remotePcm != null || tierABitPerfectEncoding != null ||
            activeTuning().enabled || automixBridge?.isEnabled() == true ||
            !RustAudioEngineBridge.isRustDecoderCodec(sourceCodec) || stemRoute()
        ) return false
        if (RustAudioEngineBridge.tryPlayNativeAaudio(
                context = context,
                uri = uri,
                trackId = trackId,
                sourceFormat = sourceFormat,
                sourceCodec = sourceCodec,
                startPositionMs = startPositionMs,
                endPositionMs = endPositionMs,
                onRoute = { nativeRoute = it },
                weakDevice = app.dazzit.player.core.AppPowerPolicy.state.value.weakChipset,
                dspProvider = {
                    RustDspSnapshot.current(
                        activeEqPreset(), activeTubeAmp(), activeR2rDac(),
                        replayGainProcessor.target,
                    )
                },
                gaplessNextProvider = gaplessBridge?.let { bridge ->
                    { id, _ ->
                        if (gaplessEnabledRef.get()) bridge.peekNextCandidate(id)?.takeUnless {
                            stems?.requiresPcm(it.trackId) == true
                        } else null
                    }
                },
                onGaplessTransition = { next ->
                    activeTrackId = next.trackId
                    setReplayGain(next.replayGainDb != null, next.replayGainDb ?: 0f)
                    gaplessBridge?.onGaplessTransitioned(next, next.durationMs)
                },
                stopRequested = stopRequested,
                isPausedFlag = isPausedFlag,
                seekRequestMs = seekRequestMs,
                volumeProvider = { managedGain() },
                onTierChanged = onTierChanged,
                onPosition = onPosition,
                onCompleted = onCompleted,
                onOutputLost = {
                    onError(PlaybackFailure(activeTrackId, "Output disconnected", decoder = false, outputLost = true))
                },
            )
        ) {
            return true
        }
        // The single-track RustDecoder/AudioTrack fallback cannot enforce a CUE end or hand off a queue.
        if (endPositionMs > 0L) return false
        if (gaplessEnabledRef.get() &&
            GaplessPolicy.canStreamGaplessly(sourceFormat, gaplessBridge?.peekNextCandidate(trackId)?.format)
        ) return false
        if (!canWriteAndroid()) return true
        val hintExt = RustAudioEngineBridge.hintExtForCodec(sourceCodec)
        val decoder = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                pfd.transferToRust { uniffi.dazzit_core.RustDecoder.openFd(it, hintExt) }
            }
        }.getOrNull() ?: return false
        var outTrack: AudioTrack? = null
        val effects = PcmEffects(replayGainProcessor)
        try {
            val fmt = decoder.format()
            val sampleRate = fmt.sampleRate.toInt()
            val channels = fmt.channels.toInt()
            if (sampleRate <= 0 || channels !in 1..2) return false
            val durationMs = fmt.durationMs.toLong()
            val channelMask = if (channels == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelMask, AndroidFormat.ENCODING_PCM_FLOAT)
                .coerceAtLeast(sampleRate / 10 * channels * 4)
            outTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AndroidFormat.Builder()
                        .setEncoding(AndroidFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelMask)
                        .build(),
                )
                .setBufferSizeInBytes((minBuf * 2).coerceAtLeast(minBuf))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            // Tier C managed fallback respects HeadphoneJackOverride and Android's system output switcher.
            DapDirectOutput.configureAudioTrack(context, audioManager, outTrack, hasUsbPreferred = false)
            if (flight.enabled.value) {
                flight.pcmOpen(PcmPath.RUST_AUDIOTRACK, outTrack.sampleRate, outTrack.channelCount,
                    Pcm.F32, streamPcm(outTrack.audioFormat))
            }
            // Tier C managed mixer: NEVER report bit-perfect.
            onTierChanged(false, AndroidFormat.ENCODING_PCM_FLOAT, sampleRate, channels)
            if (startPositionMs > 0L) {
                runCatching { decoder.seekMs(startPositionMs.toULong()) }
            }
            if (!canWriteAndroid()) return true
            outTrack.play()

            val pcmReader = PcmFloatReader()
            var lastRate = sampleRate
            var playedFrames = 0L
            var currentSmoothedGain = if (fadeInMs > 0L) 0.05f else managedGain()
            var lastPosEmitMs = 0L
            var started = false
            var draining = false
            val fadeInFrames = ((fadeInMs / 1000.0) * sampleRate).toLong().coerceAtLeast(1L)

            while (!stopRequested.get()) {
                if (isPausedFlag.get()) {
                    if (outTrack.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        outTrack.pause()
                    }
                    isPausedFlag.awaitResume { stopRequested.get() }
                    continue
                }

                val pendingSeek = seekRequestMs.getAndSet(null)
                if (pendingSeek != null) {
                    outTrack.pause()
                    outTrack.flush()
                    val landed = runCatching { decoder.seekMs(pendingSeek.coerceAtLeast(0L).toULong()).toLong() }
                        .getOrDefault(pendingSeek.coerceAtLeast(0L))
                    playedFrames = 0L
                    draining = false
                    effects.afterSeek()
                    if (!canWriteAndroid()) break
                    outTrack.play()
                    onPosition(landed, durationMs)
                    lastPosEmitMs = SystemClock.elapsedRealtime()
                    continue
                }
                if (outTrack.playState != AudioTrack.PLAYSTATE_PLAYING && canWriteAndroid()) outTrack.play()
                if (draining) {
                    // A late pause or seek interrupts the drain. Handle it without queuing the tail again.
                    letFinish(outTrack, playedFrames)
                    if (isPausedFlag.get() || seekRequestMs.get() != null) continue
                    break
                }

                val wanted = rustReadFrames(sampleRate, fadingIn = fadeInMs > 0L && playedFrames < fadeInFrames)
                val chunk = runCatching { decoder.readF32Bytes(wanted.toUInt()) }.getOrElse {
                    // Falling back opens the original URI at the beginning, replaying everything heard so far.
                    if (!started) return false
                    throw UnreadableSource("Could not read the audio file.")
                }
                if (stopRequested.get()) break
                if (seekRequestMs.get() != null) continue
                if (chunk.isEmpty()) {
                    while (seekRequestMs.get() == null && canWriteAndroid()) {
                        val tail = effects.takeTail() ?: break
                        for (i in tail.indices) tail[i] *= currentSmoothedGain
                        if (canWriteAndroid()) outTrack.writeAll(tail)
                        playedFrames += tail.size / channels
                    }
                    draining = true
                    continue
                }

                val floatSamples = pcmReader.read(
                    ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN), chunk.size, AndroidFormat.ENCODING_PCM_FLOAT,
                )
                val tuning = activeTuning()
                val desiredRate = tuning.playbackRateHz(sampleRate)
                if (desiredRate != lastRate) {
                    check(outTrack.setPlaybackRate(desiredRate) == AudioTrack.SUCCESS) { "Playback speed unsupported" }
                    lastRate = desiredRate
                }
                effects.update(
                    sampleRate,
                    channels,
                    activeEqPreset(),
                    activeTubeAmp(),
                    activeR2rDac(),
                    tuning,
                )
                effects.process(floatSamples)

                val fadeInEnv = if (fadeInMs > 0L && playedFrames < fadeInFrames) {
                    (playedFrames.toFloat() / fadeInFrames.toFloat()).coerceIn(0.05f, 1f)
                } else {
                    1f
                }
                val targetGain = managedGain() * fadeInEnv
                if (currentSmoothedGain < 0.999f || targetGain < 0.999f) {
                    currentSmoothedGain = glideGain(floatSamples, currentSmoothedGain, targetGain)
                }

                LiveAudioTelemetryBus.pushInterleavedFloat(
                    samples = floatSamples,
                    sampleCount = floatSamples.size,
                    sampleRateHz = sampleRate,
                    channels = channels,
                )

                if (canWriteAndroid()) outTrack.writeAll(floatSamples)
                started = true
                playedFrames += (floatSamples.size / channels)

                val now = SystemClock.elapsedRealtime()
                if (now - lastPosEmitMs >= 160L) {
                    lastPosEmitMs = now
                    onPosition(decoder.positionMs().toLong(), durationMs)
                }
            }

            if (!stopRequested.get()) {
                onCompleted()
            }
            return true
        } finally {
            effects.close()
            runCatching { outTrack?.stop() }
            runCatching { outTrack?.release() }
            runCatching { decoder.close() }
        }
    }

    private fun PlayRequest.playDsdStream(
        remotePcm: ((Int, Int, Int, ByteArray) -> Unit)?,
        remoteStartMs: Long,
        uri: Uri,
        approvedDac: Int?,
        directDsd: Boolean,
        allowDop: Boolean,
        onDsdReport: (String) -> Unit,
        onUsbDsd: (String, Int, Int) -> Unit,
        dsdOutputMode: DsdOutputMode,
        fadeInMs: Long,
        tierABitPerfectEncoding: Int?,
        tierASampleRate: Int,
        tierAChannels: Int,
        usbDirectSink: UsbDirectStreamSink?,
        onTierChanged: (isBitPerfect: Boolean, androidEncoding: Int, sampleRate: Int, channels: Int) -> Unit,
        onDsdPathSelected: (decimatingToPcm: Boolean, transportFormat: AudioFormat) -> Unit,
        onStreamStats: (bufferMs: Int, underruns: Int) -> Unit,
        onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        onCompleted: () -> Unit,
        onError: (String, Boolean) -> Unit,
    ) {
        var stream: java.io.InputStream? = null
        var track: AudioTrack? = null
        var filter: DsdFilter? = null
        val effects = PcmEffects(replayGainProcessor, allowRoom = false)
        var direct: DirectDsdOutput? = null
        fun releaseDirect(drain: Boolean, retain: Boolean = false) {
            val active = direct ?: return
            direct = null
            dsdDeviceId = null
            var success = false
            try {
                onDsdReport(active.finish(drain))
                success = true
            } finally {
                if (retain && success) parkUsb(active.lease) else active.lease.close()
            }
        }
        try {
            val dsd = DsdContainerParser.inspectStream { context.contentResolver.openInputStream(uri) }
            if (dsd == null) {
                onError("Unsupported or corrupted DSF or DFF DSD stream (DST compression is not supported).", true)
                return
            }
            stream = context.contentResolver.openInputStream(uri)
            if (stream == null) {
                onError("Could not open DSD stream.", true)
                return
            }
            var reader = DsdFrameBlockReader(dsd, stream)
            if (remotePcm != null && remoteStartMs > 0) reader.seekToMs(remoteStartMs)
            val dopRate = dsd.dopPcmSampleRateHz
            val channels = dsd.channels.coerceAtLeast(1)
            val pcmRate = if (dsd.sampleRateHz % 44_100 == 0) 88_200 else 96_000
            fun ensureDecimator(): DsdFilter =
                filter ?: DsdFilter(dsd.sampleRateHz.toUInt(), channels.toUByte()).also { filter = it }
            var dsdLastVarispeedRate: Int? = null
            val pcmReader = PcmFloatReader()
            var ditherStates = PcmDither.buildChannelStates(channels)
            var outByteBuf = ByteArray(0)
            var dopOddMarker = false
            var lastPosReport = -1L
            var lastStatsReport = 0L
            var activeModeIsDop: Boolean? = null
            var currentSmoothedGain = if (fadeInMs > 0L) 0.05f else managedGain()
            var playedDecimFrames = 0L

            fun buildTrack(sr: Int, enc: Int, managed: Boolean): AudioTrack {
                val chMask = if (channels == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO
                val minBuf = AudioTrack.getMinBufferSize(sr, chMask, enc).coerceAtLeast(16384)
                val created = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AndroidFormat.Builder()
                            .setSampleRate(sr)
                            .setChannelMask(chMask)
                            .setEncoding(enc)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(outputBufferBytes(sr, channels, enc, minBuf, managed))
                    .build()
                val usbOut = if (shouldPreferUsbOutput(!managed)) {
                    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        .firstOrNull {
                            it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE ||
                                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                        }
                } else null
                if (usbOut != null) {
                    created.preferredDevice = usbOut
                }
                DapDirectOutput.configureAudioTrack(context, audioManager, created, usbOut != null)
                if (canWriteAndroid()) created.play()
                return created
            }

            val strict = dsdOutputMode == DsdOutputMode.NATIVE_RAW
            val preferNative = strict || dsdOutputMode == DsdOutputMode.AUTOMATIC
            val dopConfirmed = !strict && (allowDop || dsdOutputMode == DsdOutputMode.AUTO_DOP)
            if (strict) {
                check(directDsd && approvedDac != null) { "Exclusive USB access required." }
                check(channels == 2) { "Native DSD requires stereo." }
            }
            var tryDirect = directDsd && channels == 2 && dsdOutputMode != DsdOutputMode.PCM_DECIMATE
            fun unchanged() = volumeRef.get() == 1f && duckGainTargetRef.get() == 1f && !isAnyAudiophileDspActive()

            fun dopPathAvailableNow(): Pair<Boolean, Int> {
                if (!dopConfirmed || dsdOutputMode == DsdOutputMode.PCM_DECIMATE) return false to 0
                if (isAnyAudiophileDspActive()) return false to 0
                val usbOk = usbDirectSink != null &&
                    usbDirectSink.isNativeTransportActive &&
                    usbDirectSink.clockLockedRateHz == dopRate
                if (usbOk) return true to AndroidFormat.ENCODING_PCM_32BIT
                val tierAEnc = tierABitPerfectEncoding
                val tierAValid = tierAEnc != null &&
                    (tierAEnc == AndroidFormat.ENCODING_PCM_24BIT_PACKED || tierAEnc == AndroidFormat.ENCODING_PCM_32BIT) &&
                    tierASampleRate == dopRate &&
                    tierAChannels == channels &&
                    volumeRef.get() >= 0.995f &&
                    duckGainTargetRef.get() >= 0.995f &&
                    fadeInMs <= 0L
                return if (tierAValid) true to tierAEnc!! else false to 0
            }

            fun writeDecimated(outTrack: AudioTrack, samples: FloatArray, dither: DitherSettings) {
                if (outTrack.audioFormat == AndroidFormat.ENCODING_PCM_FLOAT) {
                    if (canWriteAndroid()) outTrack.writeAll(samples)
                    return
                }
                val needed = samples.size * 3
                if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                val written = when (outTrack.audioFormat) {
                    AndroidFormat.ENCODING_PCM_16BIT -> PcmDither.floatToPcm16LeWithTpdf(
                        samples, samples.size, channels, ditherStates, outByteBuf, dither.shape,
                    )
                    AndroidFormat.ENCODING_PCM_24BIT_PACKED -> PcmDither.floatToPcm24PackedLeWithTpdf(
                        samples, samples.size, channels, ditherStates, outByteBuf, dither.shape,
                    )
                    else -> error("Unsupported decimated PCM format")
                }
                if (canWriteAndroid()) outTrack.writeAll(outByteBuf, written)
            }

            while (!stopRequested.get()) {
                if (isPausedFlag.get()) {
                    releaseDirect(true, retain = true)
                    if (idleUsb.get() != null) awaitPausedUsb()
                    else isPausedFlag.awaitResume { stopRequested.get() }
                    continue
                }

                val seekTo = seekRequestMs.getAndSet(null)
                if (seekTo != null) {
                    releaseDirect(false)
                    runCatching { stream?.close() }
                    stream = context.contentResolver.openInputStream(uri)
                    if (stream == null) break
                    reader = DsdFrameBlockReader(dsd, stream)
                    reader.seekToMs(seekTo)
                    filter?.reset()
                    effects.afterSeek()
                    track?.let { out ->
                        out.pause()
                        out.flush()
                        if (canWriteAndroid()) out.play()
                    }
                    dopOddMarker = false
                    lastPosReport = -1L
                }

                val (chBytes, bytesPerCh) = reader.readNextMsbBlock() ?: break
                if (stopRequested.get()) break
                if (strict) {
                    check(duckGainTargetRef.get() == 1f) { "Native DSD interrupted by audio focus." }
                } else if (tryDirect && !unchanged()) {
                    releaseDirect(false)
                    idleUsb.getAndSet(null)?.close()
                    tryDirect = false
                }
                if (tryDirect && direct == null) {
                    direct = try {
                        DirectDsdOutput.open(context, dsd.sampleRateHz, preferNative, dopConfirmed, approvedDac, idleUsb.getAndSet(null))
                    } catch (e: Exception) {
                        if (strict) throw e
                        null
                    } catch (_: LinkageError) {
                        if (strict) error("Native library unavailable.")
                        null
                    }
                    if (strict) check(direct?.stream?.nativeMode() == true) { "Native DSD unavailable." }
                    if (stopRequested.get()) break
                    tryDirect = direct != null
                    dsdDeviceId = direct?.lease?.deviceId
                    dsdDeviceId?.let(mainRoutes::onDirectUsb)
                    direct?.stream?.let { usb ->
                        onUsbDsd(if (usb.nativeMode()) "Native DSD" else "DoP", usb.clockHz().toInt(), usb.bits().toInt())
                    }
                }
                val nativeStream = direct?.stream
                if (nativeStream != null) {
                    nativeStream.writeBlock(chBytes[0], chBytes[1])
                    val now = reader.currentPositionMs
                    if (lastPosReport < 0 || now - lastPosReport >= 200L) {
                        onPosition(now, dsd.durationMs)
                        onStreamStats(nativeStream.bufferedMs().toInt(), 0)
                        lastPosReport = now
                    }
                    continue
                }
                check(!strict) { "Native USB disconnected." }
                val (canUseDop, dopEnc) = dopPathAvailableNow()

                if (canUseDop) {
                    effects.close()
                    val dopPacked = DopPacker.packMsbChannelsToDopI32(chBytes, bytesPerCh, dopOddMarker)
                    dopOddMarker = dopPacked.nextOddMarker
                    val dopSampleCount = dopPacked.samplesMsbI32.size

                    val usbSink = usbDirectSink?.takeIf {
                        it.isNativeTransportActive && it.clockLockedRateHz == dopRate
                    }
                    if (activeModeIsDop != true) {
                        activeModeIsDop = true
                        val transportFmt = AudioFormat(
                            sampleRate = dopRate,
                            bitDepth = if (dopEnc == AndroidFormat.ENCODING_PCM_32BIT) 32 else 24,
                            channels = channels,
                        )
                        onDsdPathSelected(false, transportFmt)
                        onTierChanged(true, dopEnc, dopRate, channels)
                    }
                    if (usbSink != null) {
                        val needed = dopSampleCount * 4
                        if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                        val written = DopPacker.writeDopI32As32Le(dopPacked.samplesMsbI32, dopSampleCount, outByteBuf)
                        val bb = ByteBuffer.wrap(outByteBuf, 0, written).order(ByteOrder.LITTLE_ENDIAN)
                        usbSink.writeDecodedPcm(bb, written, AndroidFormat.ENCODING_PCM_32BIT)
                    } else {
                        val outTrack = track?.takeIf {
                            it.sampleRate == dopRate && it.audioFormat == dopEnc && it.channelCount == channels
                        } ?: run {
                            track?.stop()
                            track?.release()
                            buildTrack(dopRate, dopEnc, managed = false).also { track = it }
                        }
                        if (dopEnc == AndroidFormat.ENCODING_PCM_24BIT_PACKED) {
                            val needed = dopSampleCount * 3
                            if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                            val written = DopPacker.writeDopI32AsPacked24Le(dopPacked.samplesMsbI32, dopSampleCount, outByteBuf)
                            if (canWriteAndroid()) outTrack.writeAll(outByteBuf, written)
                        } else {
                            val needed = dopSampleCount * 4
                            if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                            val written = DopPacker.writeDopI32As32Le(dopPacked.samplesMsbI32, dopSampleCount, outByteBuf)
                            if (canWriteAndroid()) outTrack.writeAll(outByteBuf, written)
                        }
                    }
                } else {
                    val decimator = ensureDecimator()
                    val decoded = decimator.convert(chBytes.asList())
                    if (remotePcm != null) {
                        if (decoded.isNotEmpty()) remotePcm(decimator.outputRate().toInt(), channels, 0, decoded)
                        continue
                    }
                    val floatSamples = pcmReader.read(
                        ByteBuffer.wrap(decoded).order(ByteOrder.LITTLE_ENDIAN),
                        decoded.size, AndroidFormat.ENCODING_PCM_FLOAT,
                    )
                    if (floatSamples.isEmpty()) continue
                    val outRate = decimator.outputRate().toInt()
                    val curTuning = activeTuning()
                    effects.update(outRate, channels, activeEqPreset(), activeTubeAmp(), activeR2rDac(), curTuning)
                    effects.process(floatSamples)

                    val fadeInFrames = ((fadeInMs / 1000.0) * outRate).toLong().coerceAtLeast(1L)
                    val fadeInEnv = if (fadeInMs > 0L && playedDecimFrames < fadeInFrames) {
                        (playedDecimFrames.toFloat() / fadeInFrames.toFloat()).coerceIn(0.05f, 1f)
                    } else 1f
                    val targetGain = managedGain() * fadeInEnv
                    if (currentSmoothedGain < 0.999f || targetGain < 0.999f) {
                        currentSmoothedGain = glideGain(floatSamples, currentSmoothedGain, targetGain)
                    }
                    playedDecimFrames += (floatSamples.size / channels)

                    val curDither = activeDitherSettings()
                    val targetBits = PcmDither.resolveTargetBitDepth(
                        settings = curDither,
                        sourceBitDepth = 24,
                        dspActive = true,
                    )
                    val outEnc = when {
                        targetBits == 16 -> AndroidFormat.ENCODING_PCM_16BIT
                        targetBits == 24 && takesPacked24(
                            outRate,
                            if (channels == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO,
                        ) -> AndroidFormat.ENCODING_PCM_24BIT_PACKED
                        else -> AndroidFormat.ENCODING_PCM_FLOAT
                    }
                    if (activeModeIsDop != false) {
                        activeModeIsDop = false
                        val bitDepthOut = when (outEnc) {
                            AndroidFormat.ENCODING_PCM_16BIT -> 16
                            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 24
                            else -> 32
                        }
                        onDsdPathSelected(true, AudioFormat(outRate, bitDepthOut, channels))
                        onTierChanged(false, outEnc, outRate, channels)
                    }
                    val outTrack = track?.takeIf {
                        it.sampleRate == outRate && it.audioFormat == outEnc && it.channelCount == channels
                    } ?: run {
                        track?.stop()
                        track?.release()
                        dsdLastVarispeedRate = outRate
                        buildTrack(outRate, outEnc, managed = true).also { track = it }
                    }
                    val desiredDsdRate = curTuning.playbackRateHz(outRate)
                    if (dsdLastVarispeedRate != desiredDsdRate) {
                        check(outTrack.setPlaybackRate(desiredDsdRate) == AudioTrack.SUCCESS) { "Playback speed unsupported" }
                        dsdLastVarispeedRate = desiredDsdRate
                    }
                    writeDecimated(outTrack, floatSamples, curDither)
                }

                val posMs = reader.currentPositionMs
                if (posMs - lastPosReport >= 200L || posMs < lastPosReport) {
                    lastPosReport = posMs
                    onPosition(posMs, dsd.durationMs)
                }
                if (posMs - lastStatsReport >= 800L || posMs < lastStatsReport) {
                    lastStatsReport = posMs
                    val activeUsb = usbDirectSink?.takeIf { it.isNativeTransportActive }
                    if (activeUsb != null) {
                        val health = activeUsb.health()
                        onStreamStats(health.bufferMs, health.underruns)
                    } else {
                        track?.let { t ->
                            val bufMs = ((t.bufferSizeInFrames.toLong() * 1000L) /
                                t.sampleRate.coerceAtLeast(1)).toInt()
                            onStreamStats(bufMs, t.underrunCount)
                        }
                    }
                }
            }
            val lastTrack = track
            if (activeModeIsDop == false && lastTrack != null && remotePcm == null) {
                while (!stopRequested.get() && seekRequestMs.get() == null) {
                    val tail = effects.takeTail() ?: break
                    for (i in tail.indices) tail[i] *= currentSmoothedGain
                    writeDecimated(lastTrack, tail, activeDitherSettings())
                }
            }
            releaseDirect(!stopRequested.get(), retain = usbPolicy.release == UsbRelease.NEVER)
            usbDirectSink?.markEndOfStream()
            if (!stopRequested.get()) {
                onCompleted()
            }
        } catch (e: LinkageError) {
            if (!stopRequested.get()) {
                val msg = e.message ?: "Native Rust audio library unavailable in this build."
                onDsdReport(msg)
                onError(msg, false)
            }
        } catch (e: Exception) {
            if (!stopRequested.get()) {
                onDsdReport(e.message ?: "DSD playback error")
                onError(e.message ?: "DSD playback error", false)
            }
        } finally {
            effects.close()
            filter?.close()
            runCatching { releaseDirect(false) }
            if (usbPolicy.release != UsbRelease.NEVER || releaseRequested) idleUsb.getAndSet(null)?.close()
            usbDirectSink?.closeQuietly()
            runCatching { stream?.close() }
            runCatching {
                track?.stop()
                track?.release()
            }
        }
    }

    // Asking Android how much a 24-bit output needs is a round trip to the audio service. The dithered output is
    // chosen again for every block, so the last format that worked is remembered.
    @Volatile private var packed24Key = 0
    private fun takesPacked24(sampleRate: Int, channelMask: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        val key = sampleRate * 16 + channelMask
        if (key == packed24Key) return true
        val works = AudioTrack.getMinBufferSize(sampleRate, channelMask, AndroidFormat.ENCODING_PCM_24BIT_PACKED) > 0
        if (works) packed24Key = key
        return works
    }

}
