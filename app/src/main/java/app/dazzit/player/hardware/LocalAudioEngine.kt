package app.dazzit.player.hardware

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat as AndroidFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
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
import app.dazzit.player.core.dsp.PcmDither
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.PcmEffects
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.ReplayGainProcessor
import app.dazzit.player.core.dsp.TpdfDitherState
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.usb.UsbDirectStreamSink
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
)

interface GaplessQueueBridge {
    fun claimStream(candidate: GaplessTrackCandidate): android.media.MediaDataSource? = null
    fun peekNextCandidate(currentTrackId: String): GaplessTrackCandidate?
    fun onGaplessTransitioned(trackId: String, durationMs: Long)
}

interface AutomixBridge {
    fun isEnabled(): Boolean
    fun onMixActive(active: Boolean) {}
    fun allowEarlyDeck(): Boolean = false
    fun strictNativeRelock(): Boolean = false
    fun getMixConfig(
        song1Id: String,
        song2Id: String,
        song1DurationMs: Long,
        song2DurationMs: Long,
    ): app.dazzit.player.data.DixxitMixConfig?
    fun getDeck2LoudnessGain(song1Id: String, song2Id: String): Float = 1f
    fun getKeyPairLabels(song1Id: String, song2Id: String): Pair<String?, String?> = null to null
    fun introCueMs(trackId: String): Long = 0L
    fun onStatus(status: app.dazzit.player.core.AutomixStatus)
}

/**
 * Real Android MediaExtractor + MediaCodec + AudioTrack playback engine
 * with live Parametric EQ DSP processing, TPDF dither, and true zero-gap
 * playback across consecutive tracks with identical audio format.
 */
class LocalAudioEngine(
    private val context: Context,
    private val audioManager: AudioManager,
) {
    private val isPlayingFlag = AtomicBoolean(false)
    private val isPausedFlag = app.dazzit.player.core.PlaybackPause()
    private val stopRequested = AtomicBoolean(false)
    private val eqPresetRef = AtomicReference<PeqPreset?>(null)
    private val ditherModeRef = AtomicReference(DitherMode.OFF)
    private val ditherSettingsRef = AtomicReference(DitherSettings())
    private val tuning432Ref = AtomicReference(Tuning432Settings())
    private val tubeAmpRef = AtomicReference(TubeAmpSettings())
    private val r2rDacRef = AtomicReference(R2rDacSettings())
    private val replayGainEnabledRef = AtomicBoolean(false)
    private val replayGainProcessor = ReplayGainProcessor()
    private val gaplessEnabledRef = AtomicBoolean(true)
    private val volumeRef = AtomicReference(0.68f)
    private val duckGainTargetRef = AtomicReference(1.0f)
    private val manualMix = ManualMixGate()
    internal fun requestManualMix(from: String, to: String) = manualMix.request(from, to)

    private val seekRequestMs = AtomicReference<Long?>(null)
    private var playbackThread: Thread? = null

    // Hold only an idle claim. Never close an fd while native URBs are in flight.
    private val idleUsb = AtomicReference<DirectDsdOutput.Lease?>(null)
    @Volatile var usbPolicy = UsbPolicy()
    @Volatile var backgroundSince: Long? = null
    @Volatile var focusLost = false
    @Volatile private var pausedAt = 0L
    @Volatile private var releaseRequested = false

    fun releaseIdleUsb() {
        releaseRequested = true
        idleUsb.getAndSet(null)?.close()
    }

    private fun parkUsb(lease: DirectDsdOutput.Lease) {
        idleUsb.getAndSet(lease)?.close()
        if (releaseRequested) releaseIdleUsb()
    }

    fun inspectUri(
        uri: Uri,
        knownDisplayName: String? = null,
        knownMimeType: String? = null,
    ): LoadedTrackInfo {
        val fileName = knownDisplayName?.takeIf { it.isNotBlank() } ?: queryFileName(uri)
        val mime = knownMimeType?.takeIf { it.isNotBlank() } ?: runCatching {
            context.contentResolver.getType(uri)
        }.getOrNull()

        var title = fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Local Track"
        var artist = "Unknown Artist"
        var album = "Local Storage"
        var albumArtist = ""
        var genre: String? = null
        var durationMs = 0L
        var bitrateKbps = 0
        var audioDetected = false
        var codec = LocalCodec.fromMimeOrExtension(mime, fileName)
        var sampleRate = 44100
        var channels = 2
        var bitDepth = 16

        if (codec.isDsd()) {
            val dsd = runCatching {
                DsdContainerParser.inspectStream { context.contentResolver.openInputStream(uri) }
            }.getOrNull()
            if (dsd != null) {
                return LoadedTrackInfo(
                    uri = uri,
                    title = dsd.title?.takeIf { it.isNotBlank() } ?: title,
                    artist = dsd.artist?.takeIf { it.isNotBlank() } ?: artist,
                    album = dsd.album?.takeIf { it.isNotBlank() } ?: album,
                    albumArtist = albumArtist,
                    codec = dsd.codec,
                    format = dsd.toAudioFormat(),
                    durationMs = dsd.durationMs,
                    bitrateKbps = dsd.bitrateKbps,
                    audioDetected = true,
                )
            }
        }

        // Fast path: parse binary container headers directly in pure Kotlin (avoids MediaMetadataRetriever/MediaExtractor IPC).
        val fastHeader = runCatching {
            AudioHeaderReader.read(
                context = context,
                uri = uri,
                displayNameHint = fileName,
            )
        }.getOrNull()
        if (fastHeader != null && fastHeader.sampleRate > 0 && fastHeader.durationMs > 0L) {
            return LoadedTrackInfo(
                uri = uri,
                title = fastHeader.title?.takeIf { it.isNotBlank() } ?: title,
                artist = fastHeader.artist?.takeIf { it.isNotBlank() } ?: artist,
                album = fastHeader.album?.takeIf { it.isNotBlank() } ?: album,
                albumArtist = fastHeader.albumArtist?.takeIf { it.isNotBlank() } ?: albumArtist,
                codec = fastHeader.codec,
                format = AudioFormat(fastHeader.sampleRate, fastHeader.bitDepth, fastHeader.channels),
                durationMs = fastHeader.durationMs,
                bitrateKbps = fastHeader.bitrateKbps,
                audioDetected = true,
            )
        }

        val lowerExt = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val isLosslessHiResCandidate = codec == LocalCodec.FLAC ||
            codec == LocalCodec.WAV ||
            codec == LocalCodec.ALAC ||
            lowerExt == "aif" ||
            lowerExt == "aiff" ||
            lowerExt == "wv"

        // Open underlying ParcelFileDescriptor ONCE and reuse for both MMR and MediaExtractor.
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (pfd != null) {
            pfd.use { descriptor ->
                val fd = descriptor.fileDescriptor
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(fd)
                    audioDetected = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
                    mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.takeIf { it.isNotBlank() }?.let { albumArtist = it }
                    genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                    durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    bitrateKbps = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
                } catch (_: Exception) {
                } finally {
                    try {
                        mmr.release()
                    } catch (_: Exception) {
                    }
                }

                // Skip MediaExtractor completely for lossy formats when MMR already succeeded.
                val needsExtractor = isLosslessHiResCandidate || !audioDetected || durationMs <= 0L
                if (needsExtractor) {
                    val extractor = MediaExtractor()
                    try {
                        extractor.setDataSource(fd)
                        for (i in 0 until extractor.trackCount) {
                            val fmt = extractor.getTrackFormat(i)
                            val trackMime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                            if (trackMime.startsWith("audio/")) {
                                audioDetected = true
                                codec = LocalCodec.fromMimeOrExtension(trackMime, fileName)
                                if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                    sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                }
                                if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                    channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                                }
                                if (Build.VERSION.SDK_INT >= 30 && fmt.containsKey("bits-per-sample")) {
                                    bitDepth = fmt.getInteger("bits-per-sample")
                                } else if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                    bitDepth = when (fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                                        AndroidFormat.ENCODING_PCM_FLOAT, AndroidFormat.ENCODING_PCM_32BIT -> 32
                                        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 24
                                        else -> 16
                                    }
                                } else if (codec == LocalCodec.FLAC && sampleRate >= 88200) {
                                    bitDepth = 24
                                }
                                if (durationMs <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                                    durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                                }
                                break
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        extractor.release()
                    }
                }
            }
        } else {
            // Fallback for virtual document providers that do not expose a raw FileDescriptor
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                audioDetected = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.takeIf { it.isNotBlank() }?.let { albumArtist = it }
                genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                bitrateKbps = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
            } catch (_: Exception) {
            } finally {
                try {
                    mmr.release()
                } catch (_: Exception) {
                }
            }
        }

        val finalInfo = LoadedTrackInfo(
            genre = genre,
            uri = uri,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            codec = codec,
            format = AudioFormat(sampleRate = sampleRate, bitDepth = bitDepth, channels = channels),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            audioDetected = audioDetected,
        )
        // Fallback header inspection if extension was hidden behind a SAF document provider URI
        if (durationMs <= 0L && bitDepth == 16 && sampleRate == 44100) {
            val probeDsd = runCatching {
                DsdContainerParser.inspectStream { context.contentResolver.openInputStream(uri) }
            }.getOrNull()
            if (probeDsd != null) {
                return finalInfo.copy(
                    title = probeDsd.title?.takeIf { it.isNotBlank() } ?: title,
                    artist = probeDsd.artist?.takeIf { it.isNotBlank() } ?: artist,
                    album = probeDsd.album?.takeIf { it.isNotBlank() } ?: album,
                    codec = probeDsd.codec,
                    format = probeDsd.toAudioFormat(),
                    durationMs = probeDsd.durationMs,
                    bitrateKbps = probeDsd.bitrateKbps,
                    audioDetected = true,
                )
            }
        }
        return finalInfo
    }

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

    private fun isAnyAudiophileDspActive(): Boolean {
        val ds = ditherSettingsRef.get()
        if (PcmDither.isAudiblyChanging(ds) || PcmDither.isAudiblyChanging(ditherModeRef.get())) return true
        if (tuning432Ref.get().enabled) return true
        if (tubeAmpRef.get().isAudiblyChanging()) return true
        if (r2rDacRef.get().isAudiblyChanging()) return true
        if (replayGainEnabledRef.get()) return true
        return eqPresetRef.get()?.let { PeqEngine.changesAudio(it) } == true
    }

    fun setReplayGain(enabled: Boolean, gainDb: Float) {
        replayGainEnabledRef.set(enabled)
        replayGainProcessor.configure(enabled = enabled, gainDb = gainDb)
    }

    fun setGaplessEnabled(enabled: Boolean) {
        gaplessEnabledRef.set(enabled)
    }

    fun setVolume(volume01: Float) {
        volumeRef.set(volume01.coerceIn(0f, 1f))
    }

    fun setDuckGain(gain01: Float) {
        duckGainTargetRef.set(gain01.coerceIn(0.15f, 1.0f))
    }

    fun seekTo(positionMs: Long) {
        seekRequestMs.set(positionMs.coerceAtLeast(0L))
    }

    fun pause() {
        pausedAt = SystemClock.elapsedRealtime()
        isPausedFlag.set(true)
        LiveAudioTelemetryBus.markIdle()
    }

    fun resume() {
        focusLost = false
        isPausedFlag.set(false)
    }

    fun stop() {
        stopRequested.set(true)
        manualMix.clear()
        seekRequestMs.set(null)
        isPausedFlag.set(false)
        isPlayingFlag.set(false)
        LiveAudioTelemetryBus.markIdle()
        playbackThread?.join(500)
        playbackThread = null
    }

    private data class PreloadedSource(
        val candidate: GaplessTrackCandidate,
        val source: android.media.MediaDataSource?,
        val extractor: MediaExtractor,
        val codec: MediaCodec,
        val durationMs: Long,
        @Volatile var sampleRate: Int,
        @Volatile var channels: Int,
        @Volatile var pcmEncoding: Int,
    ) {
        fun releaseQuietly() {
            runCatching { source?.close() }
            runCatching {
                codec.stop()
                codec.release()
            }
            runCatching {
                extractor.release()
            }
        }
    }

    private fun openDecoderForUri(targetUri: Uri, source: android.media.MediaDataSource? = null): Triple<MediaExtractor, MediaCodec, MediaFormat>? {
        val ext = MediaExtractor()
        var mc: MediaCodec? = null
        return try {
            if (source == null) ext.setDataSource(context, targetUri, null) else ext.setDataSource(source)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val fmt = ext.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                ext.release()
                return null
            }
            ext.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            mc = MediaCodec.createDecoderByType(mime)
            mc.configure(inputFormat, null, null, 0)
            mc.start()
            Triple(ext, mc, inputFormat)
        } catch (_: Exception) {
            runCatching { mc?.stop(); mc?.release() }
            runCatching { ext.release() }
            null
        }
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
        usbDirectOpener: (() -> UsbDirectStreamSink?)? = null,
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
        onError: (String) -> Unit,
    ) {
        stop()
        if (!directDsd || !sourceCodec.isDsd()) releaseIdleUsb()
        releaseRequested = false
        focusLost = false
        stopRequested.set(false)
        pausedAt = if (startPaused) SystemClock.elapsedRealtime() else 0L
        isPausedFlag.set(startPaused)
        isPlayingFlag.set(true)

        playbackThread = Thread {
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
                    onError = onError,
                )
                return@Thread
            }
            var activeExtractor: MediaExtractor? = null
            var activeCodec: MediaCodec? = null
            var preloaded: PreloadedSource? = null
            var activeStream = streamSource
            var stopDeckOnExit: (() -> Unit)? = null
            var track: AudioTrack? = null
            var resolvedUsbSink: UsbDirectStreamSink? = usbDirectSink
            try {
                if (resolvedUsbSink == null && usbDirectOpener != null) {
                    resolvedUsbSink = usbDirectOpener.invoke()
                }
                val effFadeInMs = if (resolvedUsbSink?.isNativeTransportActive == true) 0L else fadeInMs
                // P1b Tier C unified Rust Symphonia decoding path for local lossless FLAC/WAV/ALAC.
                // Tier B direct USB, streams, remote PCM, and CUE sub-ranges stay on their specialized paths.
                val tierABitPerfectConfigured = tierABitPerfectEncoding != null
                val gaplessPreloadActive = gaplessEnabledRef.get() &&
                    gaplessBridge?.peekNextCandidate(trackId)?.let {
                        GaplessPolicy.canStreamGaplessly(sourceFormat, it.format)
                    } == true
                val singleDeckEligible = resolvedUsbSink == null &&
                    streamSource == null &&
                    remotePcm == null &&
                    endPositionMs <= 0L &&
                    !tierABitPerfectConfigured &&
                    !gaplessPreloadActive &&
                    (sourceCodec == LocalCodec.FLAC || sourceCodec == LocalCodec.WAV || sourceCodec == LocalCodec.ALAC)
                // Single-track playback returns before the transition loop. Prefer the existing
                // two-deck path for Mixxit, retaining Rust playback if the platform lacks a codec.
                val mixSource = if (singleDeckEligible && automixBridge?.isEnabled() == true) {
                    openDecoderForUri(uri)
                } else null
                if (singleDeckEligible && mixSource == null) {
                    if (tryPlayViaRustDecoder(
                            uri = uri,
                            sourceCodec = sourceCodec,
                            startPositionMs = startPositionMs,
                            fadeInMs = effFadeInMs,
                            onTierChanged = onTierChanged,
                            onPosition = onPosition,
                            onCompleted = onCompleted,
                        )
                    ) {
                        return@Thread
                    }
                }
                val opened = mixSource ?: openDecoderForUri(uri, streamSource)
                if (opened == null) {
                    onError("No audio stream found in selected file.")
                    return@Thread
                }
                activeExtractor = opened.first
                activeCodec = opened.second
                val inputFormat = opened.third

                var verifyOpus = inputFormat.getString(MediaFormat.KEY_MIME) == "audio/opus"
                var activeTrackId = trackId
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

                val effects = PcmEffects()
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
                        settings = ditherSettingsRef.get(),
                        sourceBitDepth = srcBits,
                        dspActive = dspOrGainActive,
                    ) ?: return AndroidFormat.ENCODING_PCM_FLOAT
                    val chMask = if (ch == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO
                    if (targetBits == 24 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val min24 = AudioTrack.getMinBufferSize(sr, chMask, AndroidFormat.ENCODING_PCM_24BIT_PACKED)
                        if (min24 > 0) return AndroidFormat.ENCODING_PCM_24BIT_PACKED
                    }
                    return if (targetBits == 16) {
                        AndroidFormat.ENCODING_PCM_16BIT
                    } else {
                        AndroidFormat.ENCODING_PCM_FLOAT
                    }
                }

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
                        .setBufferSizeInBytes(minBuf * 2)
                        .build()
                    val usbOut = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        .firstOrNull {
                            it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE ||
                                it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                        }
                    if (usbOut != null) created.preferredDevice = usbOut
                    DapDirectOutput.configureAudioTrack(context, audioManager, created, usbOut != null)
                    created.play()
                    track = created
                    lastAppliedVarispeedRate = sr
                    if (activeBitPerfectReported != bitPerfectMode) {
                        activeBitPerfectReported = bitPerfectMode
                        onTierChanged(bitPerfectMode, outEnc, sr, ch)
                    }
                    return created
                }

                var mixDeck2SkippedLeadingFrames = 0L
                fun maybePreloadNext() {
                    val automixAllowed = automixBridge?.isEnabled() == true
                    val strictRelock = automixAllowed && automixBridge?.strictNativeRelock() == true
                    if (!gaplessEnabledRef.get() && !automixAllowed) return
                    val candidate = gaplessBridge?.peekNextCandidate(activeTrackId) ?: return
                    val exclusiveSink = resolvedUsbSink?.isNativeTransportActive == true || tierABitPerfectEncoding != null
                    if (strictRelock && exclusiveSink) {
                        val decision = app.dazzit.player.core.decideMixRatePolicy(
                            policy = app.dazzit.player.core.AutoMixRateMismatchPolicy.STRICT_NATIVE_RELOCK,
                            deckA = activeSourceFormat,
                            deckB = candidate.format,
                            exclusiveHardwareSink = true,
                        )
                        if (decision.skipForNativeRate) {
                            val skipCfg = automixBridge?.getMixConfig(
                                song1Id = activeTrackId,
                                song2Id = candidate.trackId,
                                song1DurationMs = durationMs,
                                song2DurationMs = 180_000L,
                            )
                            val (k1Label, k2Label) = automixBridge?.getKeyPairLabels(activeTrackId, candidate.trackId) ?: (null to null)
                            automixBridge?.onStatus(
                                app.dazzit.player.core.AutomixStatus(
                                    enabled = true,
                                    inMix = false,
                                    ready = false,
                                    phaseLabel = "Mix Skipped (Native Rate)",
                                    bpmFrom = skipCfg?.song1Bpm,
                                    bpmTo = skipCfg?.song2Bpm,
                                    keyFrom = k1Label,
                                    keyTo = k2Label,
                                    preset = skipCfg?.preset ?: app.dazzit.player.data.DixxitPreset.CLUB_BASS_SWAP,
                                    outroCueMs = skipCfg?.mixStartMs,
                                    buffering = false,
                                )
                            )
                            return
                        }
                    }
                    if (candidate.streamed && !automixAllowed) return
                    if (!automixAllowed && !GaplessPolicy.canStreamGaplessly(activeSourceFormat, candidate.format)) return
                    // Adjacent CUE slices already have a live decoder on this file.
                    if (activeCueEnd > 0 && candidate.uri == activeUri &&
                        kotlin.math.abs(candidate.cueStartMs - activeCueEnd) <= 250L) return
                    val claimedStream = if (candidate.progressive) gaplessBridge.claimStream(candidate) else null
                    if (candidate.progressive && claimedStream == null) return
                    val nextOpened = openDecoderForUri(candidate.uri, claimedStream)
                    if (nextOpened == null) {
                        claimedStream?.close()
                        return
                    }
                    val (nextExt, nextCodec, nextFmt) = nextOpened
                    if (candidate.cueStartMs > 0L) {
                        nextExt.seekTo(candidate.cueStartMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    }
                    val nextSr = if (nextFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        nextFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    } else sampleRate
                    val nextCh = if (nextFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        nextFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else channels
                    val nextEnc = if (nextFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        nextFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else AndroidFormat.ENCODING_PCM_16BIT

                    if (!automixAllowed && (nextSr != sampleRate || nextCh != channels || nextEnc != pcmEncoding)) {
                        runCatching { nextCodec.stop(); nextCodec.release() }
                        runCatching { nextExt.release() }
                        claimedStream?.close()
                        return
                    }
                    val rawNextDur = if (nextFmt.containsKey(MediaFormat.KEY_DURATION)) {
                        nextFmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    } else 0L
                    if (automixAllowed && candidate.cueStartMs == 0L &&
                        app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(context)
                    ) {
                        val rawIntro = candidate.streamIntroMs.takeIf { it > 0L } ?: runCatching { automixBridge?.introCueMs(candidate.trackId) ?: 0L }.getOrDefault(0L)
                        val maxSafeIntro = (rawNextDur - 2_000L).coerceAtLeast(0L)
                        val introSkipMs = rawIntro.coerceIn(0L, maxSafeIntro)
                        if (introSkipMs > 0L) {
                            nextExt.seekTo(introSkipMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                            mixDeck2SkippedLeadingFrames = (introSkipMs * nextSr) / 1000L
                        }
                    }
                    val nextDur = when {
                        candidate.cueEndMs > candidate.cueStartMs -> candidate.cueEndMs - candidate.cueStartMs
                        candidate.cueStartMs > 0L && rawNextDur > candidate.cueStartMs -> rawNextDur - candidate.cueStartMs
                        else -> rawNextDur
                    }
                    preloaded = PreloadedSource(
                        candidate = candidate,
                        source = claimedStream,
                        extractor = nextExt,
                        codec = nextCodec,
                        durationMs = nextDur,
                        sampleRate = nextSr,
                        channels = nextCh,
                        pcmEncoding = nextEnc,
                    )
                }

                val bufferInfo = MediaCodec.BufferInfo()
                var sawInputEos = false
                var sawOutputEos = false
                var preloadAttempted = false
                var earlyAttempt = false
                var nextQueueCheck = 0L
                var nextStreamCheck = 0L
                var lastPosReport = 0L
                val decoderTiming = DecoderTiming()
                var lastStatsReport = 0L
                var lastAutomixReport = 0L
                var activeMixConfig: app.dazzit.player.data.DixxitMixConfig? = null
                var mixDeck2Started = false
                var mixDeck2InputEos = false
                var mixDeck2OutputEos = false
                var mixDeck2FramesPlayed = 0L
                var mixDeck2Buf = FloatArray(0)
                var mixDeck2ReadPos = 0
                var mixDeck2WriteLen = 0
                var pendingDeck2Local = FloatArray(0)
                var pendingDeck2ReadPos = 0
                var pendingDeck2WriteLen = 0
                var pendingDeck2Ring: app.dazzit.player.core.AutomixRingBuffer? = null
                var pendingDeck2FramesPos = 0L
                val mixInfo = MediaCodec.BufferInfo()
                val mixFilter1 = app.dazzit.player.core.AutomixDeckFilter()
                val mixFilter2 = app.dazzit.player.core.AutomixDeckFilter()
                val mixVocalDucker = app.dazzit.player.core.AutomixVocalDucker()
                val mixEchoTail = app.dazzit.player.core.AutomixEchoTail()
                val isLightDapTier = app.dazzit.player.core.LowEndChipsetProfile.detect(context).isWeakChipset
                val mixFormatLock = Object()
                var mixDstSr = sampleRate
                var mixDstCh = channels
                var mixDeck2FramesOffset = 0L
                var mixEarlyTailTriggered = false
                var mixRingBuf: app.dazzit.player.core.AutomixRingBuffer? = null
                var mixResampler: app.dazzit.player.core.AutomixResampler? = null
                var mixProducerStop = AtomicBoolean(false)
                var mixProducerThread: Thread? = null
                var mixUnderrunBaseline = -1
                var mixShedHeavyFx = isLightDapTier
                var mixQuietAccumMs = 0f
                var mixCachedStemAttempted = false
                var mixCachedStem: app.dazzit.player.core.VocalStemPreRenderer.CachedOutroStem? = null
                var mixWsola: uniffi.dazzit_core.AutomixWsola? = null
                var mixWsolaSr = 0
                var mixWsolaCh = 0
                var mixSkippedNativeRateReported = false
                var mixHandedOver = false
                var currentSmoothedGain = if (effFadeInMs > 0L) 0.05f else volumeRef.get() * duckGainTargetRef.get()
                var playedFrames = 0L
                var seekHeadBaseFrames = 0L

                fun stopMixProducer(): Boolean {
                    mixProducerStop.set(true)
                    val t = mixProducerThread ?: return true
                    t.interrupt()
                    runCatching { t.join(250L) }
                    if (t.isAlive) runCatching { t.join(250L) }
                    val stopped = !t.isAlive
                    if (stopped) mixProducerThread = null
                    return stopped
                }

                var processingMix = false
                fun reportMix(active: Boolean) {
                    if (processingMix == active) return
                    processingMix = active
                    automixBridge?.onMixActive(active)
                }
                stopDeckOnExit = {
                    manualMix.clear()
                    earlyAttempt = false
                    nextQueueCheck = 0L
                    nextStreamCheck = 0L
                    stopMixProducer()
                    mixWsola?.close()
                    reportMix(false)
                }

                fun clearPendingDeck2() {
                    pendingDeck2Local = FloatArray(0)
                    pendingDeck2ReadPos = 0
                    pendingDeck2WriteLen = 0
                    pendingDeck2Ring?.clear()
                    pendingDeck2Ring = null
                    pendingDeck2FramesPos = 0L
                }

                fun hasPendingDeck2(): Boolean =
                    (pendingDeck2WriteLen - pendingDeck2ReadPos) > 0 || (pendingDeck2Ring?.available() ?: 0) > 0

                fun takePendingDeck2Chunk(ch: Int): FloatArray? {
                    val ring = pendingDeck2Ring
                    val localAvail = (pendingDeck2WriteLen - pendingDeck2ReadPos).coerceAtLeast(0)
                    val ringAvail = ring?.available() ?: 0
                    val aligned = (minOf(localAvail + ringAvail, 4096 * ch) / ch) * ch
                    if (aligned <= 0) {
                        clearPendingDeck2()
                        return null
                    }
                    val out = FloatArray(aligned)
                    val fromLocal = minOf(localAvail, aligned)
                    if (fromLocal > 0) {
                        System.arraycopy(pendingDeck2Local, pendingDeck2ReadPos, out, 0, fromLocal)
                        pendingDeck2ReadPos += fromLocal
                    }
                    val needFromRing = aligned - fromLocal
                    if (needFromRing > 0 && ring != null) {
                        val n = ring.read(out, fromLocal, needFromRing)
                        if (n < needFromRing) {
                            val safe = ((fromLocal + n) / ch) * ch
                            clearPendingDeck2()
                            return if (safe > 0) out.copyOf(safe) else null
                        }
                    }
                    if (pendingDeck2ReadPos >= pendingDeck2WriteLen) {
                        pendingDeck2Local = FloatArray(0)
                        pendingDeck2ReadPos = 0
                        pendingDeck2WriteLen = 0
                    }
                    if (ring != null && ring.available() <= 0) pendingDeck2Ring = null
                    return out
                }

                fun resetAutomixState() {
                    manualMix.clear()
                    earlyAttempt = false
                    nextQueueCheck = 0L
                    nextStreamCheck = 0L
                    stopMixProducer()
                    activeMixConfig = null
                    reportMix(false)
                    mixDeck2Started = false
                    mixDeck2InputEos = false
                    mixDeck2OutputEos = false
                    mixDeck2FramesPlayed = 0L
                    mixDeck2SkippedLeadingFrames = 0L
                    mixDeck2ReadPos = 0
                    mixDeck2WriteLen = 0
                    mixRingBuf?.clear()
                    mixRingBuf = null
                    synchronized(mixFormatLock) {
                        mixResampler = null
                        mixDeck2FramesOffset = 0L
                    }
                    mixEarlyTailTriggered = false
                    mixUnderrunBaseline = -1
                    mixShedHeavyFx = isLightDapTier
                    mixQuietAccumMs = 0f
                    mixCachedStemAttempted = false
                    mixCachedStem = null
                    lastAutomixReport = -1L
                    mixFilter1.reset()
                    mixFilter2.reset()
                    mixVocalDucker.reset()
                    mixEchoTail.reset()
                    mixWsola?.reset()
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
                    val ringCap = (ready.sampleRate.coerceAtLeast(16_000) * ready.channels.coerceAtLeast(1) * 45 / 100)
                        .coerceIn(32_768, 262_144)
                    val ring = app.dazzit.player.core.AutomixRingBuffer(ringCap)
                    mixRingBuf = ring
                    val (startSr, startCh) = synchronized(mixFormatLock) {
                        mixDstSr = sampleRate
                        mixDstCh = channels
                        mixDeck2FramesOffset = 0L
                        mixResampler = app.dazzit.player.core.AutomixResampler(
                            srcSr = ready.sampleRate,
                            dstSr = sampleRate,
                            srcCh = ready.channels,
                            dstCh = channels,
                            cubic = !isLightDapTier,
                        )
                        ready.sampleRate to ready.channels
                    }
                    mixProducerStop.set(false)
                    val skipLeadingSilence = app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(context)
                    mixProducerThread = Thread({
                        val info = MediaCodec.BufferInfo()
                        var passedLeadingSilence = !skipLeadingSilence
                        var skippedLeadingSamples = 0L
                        val maxSkipSamples = startSr.toLong() * startCh.coerceAtLeast(1) * 6L
                        while (!mixProducerStop.get() && !stopRequested.get() && !mixDeck2OutputEos) {
                            if (ring.freeSpace() < 8_192) {
                                try { Thread.sleep(6L) } catch (_: InterruptedException) { break }
                                continue
                            }
                            if (!mixDeck2InputEos) {
                                val inIdx = runCatching { ready.codec.dequeueInputBuffer(4_000) }.getOrDefault(-1)
                                if (inIdx >= 0) {
                                    val inBuf = runCatching { ready.codec.getInputBuffer(inIdx) }.getOrNull()
                                    val n = if (inBuf != null) runCatching { ready.extractor.readSampleData(inBuf, 0) }.getOrDefault(-1) else -1
                                    if (n < 0) {
                                        runCatching { ready.codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
                                        mixDeck2InputEos = true
                                    } else {
                                        runCatching {
                                            ready.codec.queueInputBuffer(inIdx, 0, n, ready.extractor.sampleTime, 0)
                                            ready.extractor.advance()
                                        }
                                    }
                                }
                            }
                            val outIdx = runCatching { ready.codec.dequeueOutputBuffer(info, 4_000) }.getOrDefault(-1)
                            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                                val fmt = runCatching { ready.codec.outputFormat }.getOrNull()
                                if (fmt != null) {
                                    synchronized(mixFormatLock) {
                                        val sr = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) else ready.sampleRate
                                        val ch = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else ready.channels
                                        val enc = if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) else ready.pcmEncoding
                                        if (sr != ready.sampleRate || ch != ready.channels || enc != ready.pcmEncoding) {
                                            ready.sampleRate = sr
                                            ready.channels = ch
                                            ready.pcmEncoding = enc
                                            mixDeck2FramesOffset += (mixResampler?.totalConsumedSourceFrames() ?: 0L)
                                            mixResampler = app.dazzit.player.core.AutomixResampler(
                                                srcSr = sr,
                                                dstSr = mixDstSr,
                                                srcCh = ch,
                                                dstCh = mixDstCh,
                                                cubic = !isLightDapTier,
                                            )
                                        }
                                    }
                                }
                            } else if (outIdx >= 0) {
                                val ob = runCatching { ready.codec.getOutputBuffer(outIdx) }.getOrNull()
                                if (ob != null && info.size > 0) {
                                    ob.position(info.offset)
                                    ob.limit(info.offset + info.size)
                                    ob.order(ByteOrder.LITTLE_ENDIAN)
                                    val (curCh, curEnc) = synchronized(mixFormatLock) { ready.channels to ready.pcmEncoding }
                                    val decoded2 = toFloatSamples(ob, info.size, curEnc)
                                    var off = 0
                                    if (!passedLeadingSilence) {
                                        off = leadingQuietSamples(decoded2, curCh, maxSkipSamples - skippedLeadingSamples)
                                        skippedLeadingSamples += off
                                        mixDeck2SkippedLeadingFrames += (off / curCh.coerceAtLeast(1))
                                        passedLeadingSilence = off < decoded2.size || skippedLeadingSamples >= maxSkipSamples
                                    }
                                    while (off < decoded2.size && !mixProducerStop.get() && !stopRequested.get()) {
                                        val wrote = ring.write(decoded2, off, decoded2.size - off)
                                        off += wrote
                                        if (wrote == 0) {
                                            try { ring.awaitSpace() } catch (_: InterruptedException) { break }
                                        }
                                    }
                                }
                                runCatching { ready.codec.releaseOutputBuffer(outIdx, false) }
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    mixDeck2OutputEos = true
                                }
                            }
                        }
                        ring.finished = true
                    }, "dazzit-automix-deck2").apply {
                        isDaemon = true
                        priority = Thread.NORM_PRIORITY - 1
                        start()
                    }
                }

                fun readMixDeck2Samples(ready: PreloadedSource, needed: Int): FloatArray {
                    ensureMixProducerStarted(ready)
                    val ring = mixRingBuf ?: return FloatArray(needed)
                    val srcSr = synchronized(mixFormatLock) {
                        if (mixResampler == null) return FloatArray(needed)
                        ready.sampleRate
                    }
                    val srcNeed = ((needed * srcSr.toLong()) / sampleRate.coerceAtLeast(1) + 64).toInt()
                        .coerceAtLeast(needed)
                    if (mixDeck2Buf.size < srcNeed * 2) {
                        val grown = FloatArray(maxOf(srcNeed * 2, 16_384))
                        val avail = (mixDeck2WriteLen - mixDeck2ReadPos).coerceAtLeast(0)
                        if (avail > 0) System.arraycopy(mixDeck2Buf, mixDeck2ReadPos, grown, 0, avail)
                        mixDeck2Buf = grown
                        mixDeck2ReadPos = 0
                        mixDeck2WriteLen = avail
                    }
                    var avail = (mixDeck2WriteLen - mixDeck2ReadPos).coerceAtLeast(0)
                    if (avail < srcNeed && mixDeck2ReadPos > 0) {
                        if (avail > 0) System.arraycopy(mixDeck2Buf, mixDeck2ReadPos, mixDeck2Buf, 0, avail)
                        mixDeck2ReadPos = 0
                        mixDeck2WriteLen = avail
                    }
                    val read = ring.read(mixDeck2Buf, mixDeck2WriteLen, (mixDeck2Buf.size - mixDeck2WriteLen).coerceAtLeast(0))
                    if (read > 0) {
                        mixDeck2WriteLen += read
                        avail = mixDeck2WriteLen - mixDeck2ReadPos
                    }
                    val out = FloatArray(needed)
                    if (avail > 0) {
                        if (mixDeck2ReadPos > 0) {
                            System.arraycopy(mixDeck2Buf, mixDeck2ReadPos, mixDeck2Buf, 0, avail)
                            mixDeck2ReadPos = 0
                            mixDeck2WriteLen = avail
                        }
                        synchronized(mixFormatLock) {
                            val resampler = mixResampler ?: return FloatArray(needed)
                            val (_, consumedSrc) = resampler.process(mixDeck2Buf, avail, out, needed)
                            mixDeck2ReadPos = consumedSrc.coerceIn(0, avail)
                            mixDeck2FramesPlayed = mixDeck2FramesOffset + resampler.totalConsumedSourceFrames()
                        }
                    }
                    return out
                }

                fun writeProcessedFloats(
                    floatSamples: FloatArray,
                    effectsActive: Boolean,
                    currentTuning: Tuning432Settings,
                ) {
                    val fadeInFrames = ((effFadeInMs / 1000.0) * sampleRate).toLong().coerceAtLeast(1L)
                    val fadeInEnv = if (effFadeInMs > 0L && playedFrames < fadeInFrames) {
                        (playedFrames.toFloat() / fadeInFrames.toFloat()).coerceIn(0.05f, 1f)
                    } else {
                        1f
                    }
                    val targetGain = volumeRef.get() * duckGainTargetRef.get() * fadeInEnv
                    val gainActive = currentSmoothedGain < 0.999f || targetGain < 0.999f
                    if (gainActive) {
                        for (i in floatSamples.indices) {
                            currentSmoothedGain += (targetGain - currentSmoothedGain) * 0.0025f
                            floatSamples[i] *= currentSmoothedGain
                        }
                    }

                    LiveAudioTelemetryBus.pushInterleavedFloat(
                        samples = floatSamples,
                        sampleCount = floatSamples.size,
                        sampleRateHz = sampleRate,
                        channels = channels,
                    )

                    val currentDither = ditherSettingsRef.get()
                    val dspOrGainActive = effectsActive || gainActive || replayGainEnabledRef.get()
                    val outEnc = resolveDitherOutputEncoding(
                        sr = sampleRate,
                        ch = channels,
                        decodedEnc = pcmEncoding,
                        dspOrGainActive = dspOrGainActive,
                    )
                    val outTrack = ensureAudioTrack(
                        sampleRate,
                        channels,
                        outEnc,
                        bitPerfectMode = false,
                    )
                    val desiredVarispeedRate = currentTuning.playbackRateHz(sampleRate)
                    if (lastAppliedVarispeedRate != desiredVarispeedRate) {
                        check(outTrack.setPlaybackRate(desiredVarispeedRate) == AudioTrack.SUCCESS) { "Playback speed unsupported" }
                        lastAppliedVarispeedRate = desiredVarispeedRate
                    }
                    playedFrames += (floatSamples.size / channels.coerceAtLeast(1))
                    when (outEnc) {
                        AndroidFormat.ENCODING_PCM_16BIT -> {
                            val needed = floatSamples.size * 2
                            if (ditherByteBuf.size < needed) ditherByteBuf = ByteArray(needed)
                            val writtenBytes = PcmDither.floatToPcm16LeWithTpdf(
                                samples = floatSamples,
                                sampleCount = floatSamples.size,
                                channels = channels,
                                channelStates = ditherStates,
                                outBytes = ditherByteBuf,
                                shape = currentDither.shape,
                            )
                            outTrack.write(ditherByteBuf, 0, writtenBytes, AudioTrack.WRITE_BLOCKING)
                        }
                        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
                            val needed = floatSamples.size * 3
                            if (ditherByteBuf.size < needed) ditherByteBuf = ByteArray(needed)
                            val writtenBytes = PcmDither.floatToPcm24PackedLeWithTpdf(
                                samples = floatSamples,
                                sampleCount = floatSamples.size,
                                channels = channels,
                                channelStates = ditherStates,
                                outBytes = ditherByteBuf,
                                shape = currentDither.shape,
                            )
                            outTrack.write(ditherByteBuf, 0, writtenBytes, AudioTrack.WRITE_BLOCKING)
                        }
                        else -> {
                            outTrack.write(floatSamples, 0, floatSamples.size, AudioTrack.WRITE_BLOCKING)
                        }
                    }
                }

                while (!stopRequested.get()) {
                    if (sawOutputEos && !hasPendingDeck2()) {
                        val ready = preloaded
                        // Queue edits and gain changes during preload invalidate the old candidate.
                        if (ready != null && (gaplessEnabledRef.get() || automixBridge?.isEnabled() == true) &&
                            gaplessBridge?.peekNextCandidate(activeTrackId) == ready.candidate) {
                            val wasMixing = mixDeck2Started
                            val producerWasStarted = mixProducerThread != null
                            val handedBpm = activeMixConfig?.song2Bpm
                            val handedKey = automixBridge?.getKeyPairLabels(activeTrackId, ready.candidate.trackId)?.second
                            if (!stopMixProducer()) {
                                // Producer thread did not exit in time; do not race its codec/extractor.
                                resetAutomixState()
                                break
                            }

                            val newCueStart = ready.candidate.cueStartMs.coerceAtLeast(0L)
                            val skippedFrames = if (wasMixing) mixDeck2SkippedLeadingFrames else 0L
                            val carriedFrames = if (wasMixing) mixDeck2FramesPlayed else 0L
                            val carriedPosMs = if (carriedFrames > 0L && ready.sampleRate > 0) {
                                ((carriedFrames + skippedFrames) * 1000L) / ready.sampleRate
                            } else 0L
                            val nextInputEos: Boolean
                            val nextOutputEos: Boolean
                            if (wasMixing) {
                                // Hand unread Deck 2 float PCM through the normal output path so
                                // PCM16/24 dither and rate/channel changes never drop or mis-write tail audio.
                                pendingDeck2Local = if (mixDeck2WriteLen > mixDeck2ReadPos) {
                                    mixDeck2Buf.copyOfRange(mixDeck2ReadPos, mixDeck2WriteLen)
                                } else FloatArray(0)
                                pendingDeck2ReadPos = 0
                                pendingDeck2WriteLen = pendingDeck2Local.size
                                pendingDeck2Ring = mixRingBuf
                                mixRingBuf = null
                                pendingDeck2FramesPos = carriedFrames + skippedFrames
                                nextInputEos = mixDeck2InputEos
                                nextOutputEos = mixDeck2OutputEos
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

                            preloaded = null
                            runCatching {
                                activeCodec?.stop()
                                activeCodec?.release()
                            }
                            runCatching { activeExtractor?.release() }
                            activeStream?.close()
                            activeStream = ready.source
                            activeExtractor = ready.extractor
                            activeCodec = ready.codec
                            activeTrackId = ready.candidate.trackId
                            activeUri = ready.candidate.uri
                            setReplayGain(ready.candidate.replayGainDb != null, ready.candidate.replayGainDb ?: 0f)
                            activeSourceFormat = ready.candidate.format
                            activeCueStart = newCueStart
                            decoderTiming.reset()
                            activeCueEnd = if (ready.candidate.cueEndMs > activeCueStart) ready.candidate.cueEndMs else 0L
                            durationMs = ready.durationMs
                            sampleRate = ready.sampleRate
                            channels = ready.channels
                            pcmEncoding = ready.pcmEncoding
                            ditherStates = PcmDither.buildChannelStates(channels)
                            sawInputEos = nextInputEos
                            sawOutputEos = nextOutputEos
                            preloadAttempted = false
                            seekHeadBaseFrames = track?.let { it.playbackHeadPosition.toLong() and 0xFFFFFFFFL } ?: 0L
                            playedFrames = carriedFrames
                            lastPosReport = -1L
                            resetAutomixState()
                            if (wasMixing && automixBridge != null) {
                                automixBridge.onStatus(
                                    app.dazzit.player.core.AutomixStatus(
                                        enabled = automixBridge.isEnabled(),
                                        handedOver = true,
                                        bpmFrom = handedBpm,
                                        keyFrom = handedKey,
                                    )
                                )
                            }
                            gaplessBridge?.onGaplessTransitioned(activeTrackId, durationMs)
                            onPosition(carriedPosMs, durationMs)
                        } else {
                            resetAutomixState()
                            break
                        }
                    }

                    if (isPausedFlag.get()) {
                        isPausedFlag.awaitResume { stopRequested.get() }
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
                        val targetAbsMs = (activeCueStart + seekTo).coerceAtLeast(activeCueStart)
                        ext.seekTo(targetAbsMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        decoderTiming.reset()
                        mc.flush()
                        seekHeadBaseFrames = track?.let { it.playbackHeadPosition.toLong() and 0xFFFFFFFFL } ?: 0L
                        playedFrames = 0L
                        sawInputEos = false
                        sawOutputEos = false
                    }

                    if (hasPendingDeck2()) {
                        val ch = channels.coerceAtLeast(1)
                        val chunk = takePendingDeck2Chunk(ch) ?: continue
                        val currentTuning = tuning432Ref.get()
                        val effectsActive = effects.update(
                            sampleRate,
                            channels,
                            eqPresetRef.get(),
                            tubeAmpRef.get(),
                            r2rDacRef.get(),
                            currentTuning,
                        )
                        effects.process(chunk, replayGainProcessor)
                        writeProcessedFloats(chunk, effectsActive, currentTuning)
                        val rawPosMs = (pendingDeck2FramesPos * 1000L) / sampleRate.coerceAtLeast(1)
                        pendingDeck2FramesPos += (chunk.size / ch)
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
                            val sampleSize = ext.readSampleData(inBuf, 0)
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
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = mc.outputFormat
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            pcmEncoding = if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            } else AndroidFormat.ENCODING_PCM_16BIT
                            ditherStates = PcmDither.buildChannelStates(channels)
                            synchronized(mixFormatLock) {
                                mixDstSr = sampleRate
                                mixDstCh = channels
                                val src = preloaded
                                if (mixResampler != null && src != null) {
                                    mixDeck2FramesOffset += (mixResampler?.totalConsumedSourceFrames() ?: 0L)
                                    mixResampler = app.dazzit.player.core.AutomixResampler(
                                        srcSr = src.sampleRate,
                                        dstSr = sampleRate,
                                        srcCh = src.channels,
                                        dstCh = channels,
                                        cubic = !isLightDapTier,
                                    )
                                }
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
                                val nextCandForPolicy = if (strictRelockNow) gaplessBridge?.peekNextCandidate(activeTrackId) else null
                                val strictMismatchOnSink = strictRelockNow && nextCandForPolicy != null &&
                                    app.dazzit.player.core.decideMixRatePolicy(
                                        policy = app.dazzit.player.core.AutoMixRateMismatchPolicy.STRICT_NATIVE_RELOCK,
                                        deckA = activeSourceFormat,
                                        deckB = nextCandForPolicy.format,
                                        exclusiveHardwareSink = true,
                                    ).skipForNativeRate
                                val allowExclusiveSolo = !automixEnabledNow || (strictMismatchOnSink && !mixDeck2Started)

                                val canBypassDspForUsb = resolvedUsbSink != null &&
                                    allowExclusiveSolo &&
                                    resolvedUsbSink.isNativeTransportActive &&
                                    resolvedUsbSink.clockLockedRateHz == sampleRate &&
                                    pcmEncoding != AndroidFormat.ENCODING_PCM_FLOAT &&
                                    !isAnyAudiophileDspActive() &&
                                    effFadeInMs <= 0L
                                val wroteUsbDirect = if (canBypassDspForUsb) {
                                    resolvedUsbSink!!.writeDecodedPcm(outBuf, bufferInfo.size, pcmEncoding)
                                } else {
                                    if (resolvedUsbSink != null && resolvedUsbSink.isNativeTransportActive) {
                                        resolvedUsbSink.closeQuietly()
                                        // Smoothly reset AudioTrack gain on Direct USB -> Android handoff to avoid volume jumps
                                        currentSmoothedGain = volumeRef.get() * duckGainTargetRef.get()
                                        onUsbFallback("Direct USB unavailable for decoded format — using AudioTrack")
                                        activeBitPerfectReported = null
                                    }
                                    false
                                }

                                val useTierA = !wroteUsbDirect &&
                                    allowExclusiveSolo &&
                                    canUseTierABitPerfect(sampleRate, channels, pcmEncoding) &&
                                    (pcmEncoding == tierABitPerfectEncoding)
                                if (remotePcm != null) {
                                    val width = when (pcmEncoding) {
                                        AndroidFormat.ENCODING_PCM_16BIT -> 2
                                        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                        AndroidFormat.ENCODING_PCM_32BIT -> 4
                                        AndroidFormat.ENCODING_PCM_FLOAT -> 0
                                        else -> error("Unsupported decoder PCM")
                                    }
                                    remotePcm(sampleRate, channels, width, ByteArray(bufferInfo.size).also { outBuf.get(it) })
                                } else if (wroteUsbDirect) {
                                    LiveAudioTelemetryBus.pushPcmByteBuffer(
                                        buffer = outBuf,
                                        offset = bufferInfo.offset,
                                        byteCount = bufferInfo.size,
                                        pcmEncoding = pcmEncoding,
                                        sampleRateHz = sampleRate,
                                        channels = channels,
                                    )
                                    val bytesPerSample = when (pcmEncoding) {
                                        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                        AndroidFormat.ENCODING_PCM_32BIT -> 4
                                        else -> 2
                                    }
                                    playedFrames += (bufferInfo.size / (bytesPerSample * channels.coerceAtLeast(1)))
                                } else if (useTierA && tierABitPerfectEncoding != null) {
                                    LiveAudioTelemetryBus.pushPcmByteBuffer(
                                        buffer = outBuf,
                                        offset = bufferInfo.offset,
                                        byteCount = bufferInfo.size,
                                        pcmEncoding = pcmEncoding,
                                        sampleRateHz = sampleRate,
                                        channels = channels,
                                    )
                                    val outTrack = ensureAudioTrack(sampleRate, channels, tierABitPerfectEncoding, bitPerfectMode = true)
                                    val bytesPerSample = when (pcmEncoding) {
                                        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> 3
                                        AndroidFormat.ENCODING_PCM_32BIT -> 4
                                        else -> 2
                                    }
                                    playedFrames += (bufferInfo.size / (bytesPerSample * channels.coerceAtLeast(1)))
                                    outTrack.write(outBuf, bufferInfo.size, AudioTrack.WRITE_BLOCKING)
                                } else {
                                    val floatSamples = toFloatSamples(outBuf, bufferInfo.size, pcmEncoding)
                                    val currentTuning = tuning432Ref.get()
                                    val effectsActive = effects.update(sampleRate, channels, eqPresetRef.get(),
                                        tubeAmpRef.get(), r2rDacRef.get(), currentTuning)
                                    effects.process(floatSamples, replayGainProcessor)

                                    // Dixxit! live dual-deck Automix (bass swap + swept filter + equal-power blend)
                                    val mixPosMs = ((bufferInfo.presentationTimeUs / 1000L) - activeCueStart).coerceAtLeast(0L)
                                    val activeAutomix = automixBridge
                                    val canPrimeEarly = !isLightDapTier && activeAutomix?.allowEarlyDeck() == true &&
                                        !strictRelockNow && resolvedUsbSink == null && tierABitPerfectEncoding == null
                                    val pending = preloaded
                                    val checkQueue = pending != null && !mixDeck2Started && mixPosMs >= nextQueueCheck
                                    if (checkQueue) nextQueueCheck = mixPosMs + 500L
                                    val stale = checkQueue && gaplessBridge?.peekNextCandidate(activeTrackId) != pending?.candidate
                                    if (stale || (mixProducerThread != null && !automixEnabledNow) ||
                                        (earlyAttempt && !mixDeck2Started && !canPrimeEarly)) {
                                        if (!stopMixProducer()) break
                                        resetAutomixState()
                                        preloaded?.releaseQuietly()
                                        preloaded = null
                                        preloadAttempted = false
                                    }
                                    val mixReady = preloaded
                                    // Trailing silence skip must work even when a second decoder can't open (e.g. single-codec DAPs).
                                    if (activeAutomix != null && activeAutomix.isEnabled() && mixReady == null &&
                                        durationMs > 4_000L &&
                                        mixPosMs >= (durationMs - 20_000L).coerceAtLeast(2_000L) &&
                                        app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(context)
                                    ) {
                                        val chunkMs = (floatSamples.size.toFloat() / (channels.coerceAtLeast(1) * sampleRate.coerceAtLeast(1))) * 1000f
                                        if (isQuietTail(floatSamples)) mixQuietAccumMs += chunkMs else mixQuietAccumMs = 0f
                                        if (mixQuietAccumMs >= 650f) {
                                            mixHandedOver = true
                                            mixQuietAccumMs = 0f
                                        }
                                    }
                                    if (activeAutomix != null && activeAutomix.isEnabled() && mixReady != null && durationMs > 4_000L) {
                                        var cfg = activeMixConfig ?: activeAutomix.getMixConfig(
                                            song1Id = activeTrackId,
                                            song2Id = mixReady.candidate.trackId,
                                            song1DurationMs = durationMs,
                                            song2DurationMs = mixReady.durationMs,
                                        )?.also { rawCfg ->
                                            activeMixConfig = rawCfg
                                        }
                                        // Honor STRICT_NATIVE_RELOCK if an exclusive hardware sink has mismatched format.
                                        val isExclusiveSinkNow = resolvedUsbSink?.isNativeTransportActive == true ||
                                            tierABitPerfectEncoding != null
                                        val rateDecision = app.dazzit.player.core.decideMixRatePolicy(
                                            policy = if (activeAutomix.strictNativeRelock()) {
                                                app.dazzit.player.core.AutoMixRateMismatchPolicy.STRICT_NATIVE_RELOCK
                                            } else {
                                                app.dazzit.player.core.AutoMixRateMismatchPolicy.SEAMLESS_RESAMPLE
                                            },
                                            deckA = activeSourceFormat,
                                            deckB = mixReady.candidate.format,
                                            exclusiveHardwareSink = isExclusiveSinkNow,
                                        )
                                        if (rateDecision.skipForNativeRate) {
                                            if (!mixSkippedNativeRateReported) {
                                                mixSkippedNativeRateReported = true
                                                val (k1Label, k2Label) = activeAutomix.getKeyPairLabels(activeTrackId, mixReady.candidate.trackId)
                                                activeAutomix.onStatus(
                                                    app.dazzit.player.core.AutomixStatus(
                                                        enabled = true,
                                                        inMix = false,
                                                        ready = false,
                                                        phaseLabel = "Mix Skipped (Native Rate)",
                                                        bpmFrom = cfg?.song1Bpm,
                                                        bpmTo = cfg?.song2Bpm,
                                                        keyFrom = k1Label,
                                                        keyTo = k2Label,
                                                        preset = cfg?.preset ?: app.dazzit.player.data.DixxitPreset.CLUB_BASS_SWAP,
                                                        outroCueMs = cfg?.mixStartMs,
                                                        buffering = false,
                                                    )
                                                )
                                            }
                                            cfg = null
                                        }
                                        var earlyTailPromptStart = mixEarlyTailTriggered
                                        // Trailing silence / fade-out detector: trigger Mixxit! early instead of waiting through dead air
                                        if (cfg != null && mixPosMs < cfg.mixStartMs &&
                                            mixPosMs >= (durationMs - 28_000L).coerceAtLeast(2_000L) &&
                                            app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(context)
                                        ) {
                                            val chunkMs = (floatSamples.size.toFloat() / (channels.coerceAtLeast(1) * sampleRate.coerceAtLeast(1))) * 1000f
                                            if (isQuietTail(floatSamples)) {
                                                mixQuietAccumMs += chunkMs
                                            } else {
                                                mixQuietAccumMs = 0f
                                            }
                                            if (mixQuietAccumMs >= 120f) {
                                                earlyTailPromptStart = true
                                            }
                                            if (mixQuietAccumMs >= 380f) {
                                                val earlyEnd = minOf(durationMs, mixPosMs + 650L)
                                                cfg = cfg.copy(mixStartMs = mixPosMs, mixEndMs = earlyEnd, song2EntryOffsetMs = 0L).sanitized()
                                                activeMixConfig = cfg
                                                mixEarlyTailTriggered = true
                                                mixQuietAccumMs = 0f
                                            }
                                        }
                                        // Normal devices can offer a manual blend as soon as the local deck is primed.
                                        val primeLead = if (canPrimeEarly) durationMs else 1_500L
                                        if (cfg != null && (mixPosMs >= cfg.mixStartMs - primeLead || earlyTailPromptStart) && mixProducerThread == null) {
                                            if (gaplessBridge?.peekNextCandidate(activeTrackId) == mixReady.candidate) {
                                                ensureMixProducerStarted(mixReady)
                                            } else {
                                                mixReady.releaseQuietly()
                                                preloaded = null
                                                preloadAttempted = false
                                                activeMixConfig = null
                                                cfg = null
                                            }
                                        }
                                        if (cfg != null && !mixDeck2Started && mixProducerThread != null) {
                                            val buffered = (mixRingBuf?.available() ?: 0) >=
                                                mixReady.sampleRate * mixReady.channels / 10
                                            val manual = manualMix.update(cfg, mixPosMs, buffered)
                                            if (manual != null && gaplessBridge?.peekNextCandidate(activeTrackId) == mixReady.candidate) {
                                                activeMixConfig = manual
                                                cfg = manual
                                                lastAutomixReport = 0L
                                            }
                                        } else manualMix.clear()
                                        if (cfg != null && mixPosMs < cfg.mixStartMs &&
                                            mixPosMs - lastAutomixReport >= 500L
                                        ) {
                                            lastAutomixReport = mixPosMs
                                            val secsLeft = (((cfg.mixStartMs - mixPosMs) + 500L) / 1000L).toInt().coerceAtLeast(1)
                                            val deck2Queued = (mixRingBuf?.available() ?: 0) + mixDeck2WriteLen - mixDeck2ReadPos
                                            val isBufferingMix = mixProducerThread != null && deck2Queued <= 0
                                            val (k1Label, k2Label) = activeAutomix.getKeyPairLabels(activeTrackId, mixReady.candidate.trackId)
                                            activeAutomix.onStatus(
                                                app.dazzit.player.core.AutomixStatus(
                                                    enabled = true,
                                                    inMix = false,
                                                    ready = deck2Queued > 0,
                                                    startsInSec = if (secsLeft <= 12) secsLeft else null,
                                                    bpmFrom = cfg.song1Bpm,
                                                    bpmTo = cfg.song2Bpm,
                                                    keyFrom = k1Label,
                                                    keyTo = k2Label,
                                                    preset = cfg.preset,
                                                    outroCueMs = cfg.mixStartMs,
                                                    buffering = isBufferingMix,
                                                )
                                            )
                                        }
                                        if (cfg != null && mixPosMs >= cfg.mixStartMs) {
                                            val sample = cfg.evaluateAtSong1Ms(mixPosMs)
                                            val deck2Buffered = (mixRingBuf?.available() ?: 0) + mixDeck2WriteLen - mixDeck2ReadPos
                                            if (sample.inMix && deck2Buffered > 0) {
                                                reportMix(true)
                                                val p = sample.progress
                                                // Live underrun circuit-breaker: shed heavy FX if AudioTrack underruns mid-mix
                                                val currentUnderruns = track?.underrunCount ?: 0
                                                if (mixUnderrunBaseline < 0) {
                                                    mixUnderrunBaseline = currentUnderruns
                                                } else if (currentUnderruns > mixUnderrunBaseline) {
                                                    mixShedHeavyFx = true
                                                }
                                                val lpQ = if (mixShedHeavyFx) 0.7071f else 1.85f
                                                val lp1Hz = when (cfg.preset) {
                                                    app.dazzit.player.data.DixxitPreset.FILTER_RIDE,
                                                    app.dazzit.player.data.DixxitPreset.CLUB_BASS_SWAP,
                                                    -> 17_500f * (1f - p * 0.90f)
                                                    else -> 18_000f
                                                }
                                                val lp2Hz = when (cfg.preset) {
                                                    app.dazzit.player.data.DixxitPreset.FILTER_RIDE,
                                                    app.dazzit.player.data.DixxitPreset.CLUB_BASS_SWAP,
                                                    -> 520f + (17_500f - 520f) * p
                                                    else -> 18_000f
                                                }
                                                val vocalDuckAmt = if (p in 0.18f..0.85f) {
                                                    kotlin.math.sin(((p - 0.18f) / 0.67f) * kotlin.math.PI).toFloat() * 0.56f
                                                } else 0f
                                                if (!mixCachedStemAttempted) {
                                                    mixCachedStemAttempted = true
                                                    if (app.dazzit.player.data.VocalStemPackStore.ensureLoaded(context).enabled) {
                                                        mixCachedStem = app.dazzit.player.core.VocalStemPreRenderer.readCachedOutroStem(context, activeUri)
                                                    }
                                                }
                                                val activeStem = mixCachedStem
                                                if (activeStem != null && channels == 2 && activeStem.sampleRate == sampleRate && vocalDuckAmt > 0.01f) {
                                                    val stemStartMs = (durationMs - (activeStem.frames * 1000L / activeStem.sampleRate)).coerceAtLeast(0L)
                                                    val frameOffset = (((mixPosMs - stemStartMs).coerceAtLeast(0L)) * activeStem.sampleRate / 1000L).toInt()
                                                    val blend = vocalDuckAmt.coerceIn(0f, 1f)
                                                    val maxSamples = activeStem.samples.size
                                                    var i = 0
                                                    while (i + 1 < floatSamples.size) {
                                                        val sIdx = (frameOffset + (i / 2)) * 2
                                                        if (sIdx + 1 >= maxSamples) break
                                                        floatSamples[i] = floatSamples[i] * (1f - blend) + activeStem.samples[sIdx] * blend
                                                        floatSamples[i + 1] = floatSamples[i + 1] * (1f - blend) + activeStem.samples[sIdx + 1] * blend
                                                        i += 2
                                                    }
                                                } else {
                                                    mixVocalDucker.process(floatSamples, floatSamples.size, channels, sampleRate, vocalDuckAmt)
                                                }
                                                mixFilter1.process(floatSamples, floatSamples.size, channels, sampleRate, sample.song1Mutes, lp1Hz, lpQ)
                                                if (!mixShedHeavyFx && cfg.preset == app.dazzit.player.data.DixxitPreset.ECHO_DROP) {
                                                    val echoWet = (p * 0.58f).coerceIn(0f, 0.58f)
                                                    mixEchoTail.process(floatSamples, floatSamples.size, channels, sampleRate, cfg.song1Bpm, echoWet)
                                                }
                                                if (sample.song2Active) {
                                                    mixDeck2Started = true
                                                    val ratio2 = sample.song2TempoRatio.coerceIn(0.75f, 1.35f)
                                                    val useWsola = !mixShedHeavyFx && !isLightDapTier &&
                                                        kotlin.math.abs(ratio2 - 1f) >= 0.015f
                                                    val deck2 = if (useWsola) {
                                                        val chCount = channels.coerceAtLeast(1)
                                                        if (mixWsola == null || mixWsolaSr != sampleRate || mixWsolaCh != chCount) {
                                                            mixWsola?.close()
                                                            mixWsola = uniffi.dazzit_core.AutomixWsola(sampleRate.toUInt(), chCount.toUByte())
                                                            mixWsolaSr = sampleRate
                                                            mixWsolaCh = chCount
                                                        }
                                                        val outFrames = floatSamples.size / chCount
                                                        val inFrames = mixWsola!!.recommendedInputFrames(outFrames.toUInt(), ratio2).toInt()
                                                            .coerceAtLeast(1)
                                                        val rawDeck2 = readMixDeck2Samples(mixReady, inFrames * chCount)
                                                        val pcm = java.nio.ByteBuffer.allocate(rawDeck2.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                                                        pcm.asFloatBuffer().put(rawDeck2)
                                                        val stretched = mixWsola!!.pushAndStretch(pcm.array(), outFrames.toUInt(), ratio2)
                                                        FloatArray(stretched.size / 4).also {
                                                            java.nio.ByteBuffer.wrap(stretched).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it)
                                                        }
                                                    } else {
                                                        mixWsola?.reset()
                                                        readMixDeck2Samples(mixReady, floatSamples.size)
                                                    }
                                                    val loudGain2 = activeAutomix.getDeck2LoudnessGain(activeTrackId, mixReady.candidate.trackId)
                                                    mixFilter2.process(deck2, deck2.size, channels, sampleRate, sample.song2Mutes, lp2Hz, lpQ)
                                                    app.dazzit.player.core.mixAutomixBuffers(
                                                        deck1 = floatSamples,
                                                        deck2 = deck2,
                                                        sampleCount = floatSamples.size,
                                                        gain1 = sample.song1Gain,
                                                        gain2 = sample.song2Gain * loudGain2,
                                                    )
                                                }
                                                if (mixDeck2Started && (mixPosMs - lastAutomixReport >= 120L || mixPosMs < lastAutomixReport)) {
                                                    lastAutomixReport = mixPosMs
                                                    val (k1Label, k2Label) = activeAutomix.getKeyPairLabels(activeTrackId, mixReady.candidate.trackId)
                                                    activeAutomix.onStatus(
                                                        app.dazzit.player.core.AutomixStatus(
                                                            enabled = true,
                                                            inMix = true,
                                                            phaseLabel = app.dazzit.player.core.resolveAutomixPhaseLabel(cfg.preset, p),
                                                            bpmFrom = cfg.song1Bpm,
                                                            bpmTo = cfg.song2Bpm,
                                                            keyFrom = k1Label,
                                                            keyTo = k2Label,
                                                            progress = p,
                                                            preset = cfg.preset,
                                                            outroCueMs = cfg.mixStartMs,
                                                            buffering = false,
                                                        )
                                                    )
                                                }
                                                if (p >= 0.995f && mixDeck2Started) {
                                                    mixHandedOver = true
                                                }
                                            } else if (mixDeck2Started && mixPosMs >= cfg.mixEndMs) {
                                                mixHandedOver = true
                                            }
                                        }
                                    }

                                    writeProcessedFloats(floatSamples, effectsActive, currentTuning)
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
                                automixBridge.strictNativeRelock().not() && resolvedUsbSink == null && tierABitPerfectEncoding == null
                            val normalAt = localPreloadAtMs(durationMs, automixOn, false)
                            // A progressive source may become available after the initial queue peek.
                            if (automixOn && preloaded == null && preloadAttempted &&
                                rawRelPosMs >= nextStreamCheck && durationMs - rawRelPosMs in 1_500L..35_000L) {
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
                            if (!preloadAttempted && (gaplessEnabledRef.get() || automixOn) && durationMs > 6_000L &&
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
                                val activeUsb = resolvedUsbSink?.takeIf { it.isNativeTransportActive }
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
                                    if (nextCandidate != null &&
                                        nextCandidate.uri == activeUri &&
                                        kotlin.math.abs(nextCandidate.cueStartMs - activeCueEnd) <= 250L &&
                                        GaplessPolicy.canStreamGaplessly(activeSourceFormat, nextCandidate.format)
                                    ) {
                                        preloaded?.releaseQuietly()
                                        preloaded = null
                                        setReplayGain(nextCandidate.replayGainDb != null, nextCandidate.replayGainDb ?: 0f)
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
                                        lastPosReport = -1L
                                        gaplessBridge.onGaplessTransitioned(activeTrackId, durationMs)
                                        onPosition(0L, durationMs)
                                        continue
                                    }
                                }
                                sawOutputEos = true
                            }
                        }
                    }
                }
                resolvedUsbSink?.markEndOfStream()
                if (!stopRequested.get()) {
                    onCompleted()
                }
            } catch (e: Exception) {
                if (!stopRequested.get()) {
                    onError(e.message ?: "Playback error")
                }
            } finally {
                stopDeckOnExit?.invoke()
                if (automixBridge != null) {
                    automixBridge.onStatus(app.dazzit.player.core.AutomixStatus(enabled = automixBridge.isEnabled()))
                }
                activeStream?.close()
                isPlayingFlag.set(false)
                resolvedUsbSink?.closeQuietly()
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
        }.apply { start() }
    }

    private fun tryPlayViaRustDecoder(
        uri: Uri,
        sourceCodec: LocalCodec,
        startPositionMs: Long,
        fadeInMs: Long,
        onTierChanged: (isBitPerfect: Boolean, androidEncoding: Int, sampleRate: Int, channels: Int) -> Unit,
        onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        onCompleted: () -> Unit,
    ): Boolean {
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull() ?: return false
        val hintExt = when (sourceCodec) {
            LocalCodec.FLAC -> "flac"
            LocalCodec.WAV -> "wav"
            LocalCodec.ALAC -> "m4a"
            else -> ""
        }
        val fd = pfd.detachFd()
        val decoder = runCatching { uniffi.dazzit_core.RustDecoder.openFd(fd, hintExt) }.getOrNull() ?: return false
        var outTrack: AudioTrack? = null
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

            val usbOut = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE ||
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                }
            if (usbOut != null) outTrack.preferredDevice = usbOut
            DapDirectOutput.configureAudioTrack(context, audioManager, outTrack, hasUsbPreferred = usbOut != null)
            // Tier C managed mixer: NEVER report bit-perfect.
            onTierChanged(false, AndroidFormat.ENCODING_PCM_FLOAT, sampleRate, channels)
            if (startPositionMs > 0L) {
                runCatching { decoder.seekMs(startPositionMs.toULong()) }
            }
            outTrack.play()

            val effects = PcmEffects()
            var lastRate = sampleRate
            var playedFrames = 0L
            var currentSmoothedGain = if (fadeInMs > 0L) 0.05f else volumeRef.get() * duckGainTargetRef.get()
            var lastPosEmitMs = 0L
            val fadeInFrames = ((fadeInMs / 1000.0) * sampleRate).toLong().coerceAtLeast(1L)

            while (!stopRequested.get()) {
                if (isPausedFlag.get()) {
                    if (outTrack.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        outTrack.pause()
                    }
                    Thread.sleep(20L)
                    continue
                } else if (outTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    outTrack.play()
                }

                val pendingSeek = seekRequestMs.getAndSet(null)
                if (pendingSeek != null) {
                    outTrack.pause()
                    outTrack.flush()
                    val landed = runCatching { decoder.seekMs(pendingSeek.coerceAtLeast(0L).toULong()).toLong() }
                        .getOrDefault(pendingSeek.coerceAtLeast(0L))
                    playedFrames = 0L
                    outTrack.play()
                    onPosition(landed, durationMs)
                    lastPosEmitMs = SystemClock.elapsedRealtime()
                    continue
                }

                val chunk = runCatching { decoder.readF32(1024u) }.getOrNull() ?: return false
                if (chunk.isEmpty()) break

                val floatSamples = FloatArray(chunk.size) { chunk[it] }
                val tuning = tuning432Ref.get()
                val desiredRate = tuning.playbackRateHz(sampleRate)
                if (desiredRate != lastRate) {
                    check(outTrack.setPlaybackRate(desiredRate) == AudioTrack.SUCCESS) { "Playback speed unsupported" }
                    lastRate = desiredRate
                }
                effects.update(
                    sampleRate,
                    channels,
                    eqPresetRef.get(),
                    tubeAmpRef.get(),
                    r2rDacRef.get(),
                    tuning,
                )
                effects.process(floatSamples, replayGainProcessor)

                val fadeInEnv = if (fadeInMs > 0L && playedFrames < fadeInFrames) {
                    (playedFrames.toFloat() / fadeInFrames.toFloat()).coerceIn(0.05f, 1f)
                } else {
                    1f
                }
                val targetGain = volumeRef.get() * duckGainTargetRef.get() * fadeInEnv
                if (currentSmoothedGain < 0.999f || targetGain < 0.999f) {
                    for (i in floatSamples.indices) {
                        currentSmoothedGain += (targetGain - currentSmoothedGain) * 0.0025f
                        floatSamples[i] *= currentSmoothedGain
                    }
                }

                LiveAudioTelemetryBus.pushInterleavedFloat(
                    samples = floatSamples,
                    sampleCount = floatSamples.size,
                    sampleRateHz = sampleRate,
                    channels = channels,
                )

                outTrack.write(floatSamples, 0, floatSamples.size, AudioTrack.WRITE_BLOCKING)
                playedFrames += (floatSamples.size / channels)

                val now = SystemClock.elapsedRealtime()
                if (now - lastPosEmitMs >= 80L) {
                    lastPosEmitMs = now
                    onPosition(decoder.positionMs().toLong(), durationMs)
                }
            }

            if (!stopRequested.get()) {
                onCompleted()
            }
            return true
        } finally {
            runCatching { outTrack?.stop() }
            runCatching { outTrack?.release() }
            runCatching { decoder.close() }
        }
    }

    private fun playDsdStream(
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
        onError: (String) -> Unit,
    ) {
        var stream: java.io.InputStream? = null
        var track: AudioTrack? = null
        var filter: DsdFilter? = null
        var direct: DirectDsdOutput? = null
        fun releaseDirect(drain: Boolean, retain: Boolean = false) {
            val active = direct ?: return
            direct = null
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
                onError("Unsupported or corrupted DSF/DFF DSD stream (DST compression is not supported).")
                return
            }
            stream = context.contentResolver.openInputStream(uri)
            if (stream == null) {
                onError("Could not open DSD stream.")
                return
            }
            var reader = DsdFrameBlockReader(dsd, stream)
            if (remotePcm != null && remoteStartMs > 0) reader.seekToMs(remoteStartMs)
            val dopRate = dsd.dopPcmSampleRateHz
            val channels = dsd.channels.coerceAtLeast(1)
            val pcmRate = if (dsd.sampleRateHz % 44_100 == 0) 88_200 else 96_000
            fun ensureDecimator(): DsdFilter =
                filter ?: DsdFilter(dsd.sampleRateHz.toUInt(), channels.toUByte()).also { filter = it }
            val effects = PcmEffects()
            var dsdLastVarispeedRate: Int? = null
            var ditherStates = PcmDither.buildChannelStates(channels)
            var outByteBuf = ByteArray(0)
            var dopOddMarker = false
            var lastPosReport = -1L
            var lastStatsReport = 0L
            var activeModeIsDop: Boolean? = null
            var currentSmoothedGain = if (fadeInMs > 0L) 0.05f else volumeRef.get() * duckGainTargetRef.get()
            var playedDecimFrames = 0L

            fun buildTrack(sr: Int, enc: Int): AudioTrack {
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
                    .setBufferSizeInBytes(minBuf * 2)
                    .build()
                val usbOut = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .firstOrNull {
                        it.type == android.media.AudioDeviceInfo.TYPE_USB_DEVICE ||
                            it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                    }
                if (usbOut != null) {
                    created.preferredDevice = usbOut
                }
                DapDirectOutput.configureAudioTrack(context, audioManager, created, usbOut != null)
                created.play()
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

            while (!stopRequested.get()) {
                if (isPausedFlag.get()) {
                    releaseDirect(true, retain = true)
                    val now = SystemClock.elapsedRealtime()
                    if (usbPolicy.releasePaused(now - pausedAt, backgroundSince?.let { now - it }, focusLost)) {
                        idleUsb.getAndSet(null)?.close()
                    }
                    // Keep checking the DAC deadline only while a direct USB claim is parked.
                    if (idleUsb.get() != null) Thread.sleep(40)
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
                    dopOddMarker = false
                    lastPosReport = -1L
                }

                val (chBytes, bytesPerCh) = reader.readNextMsbBlock() ?: break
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
                    tryDirect = direct != null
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
                            buildTrack(dopRate, dopEnc).also { track = it }
                        }
                        if (dopEnc == AndroidFormat.ENCODING_PCM_24BIT_PACKED) {
                            val needed = dopSampleCount * 3
                            if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                            val written = DopPacker.writeDopI32AsPacked24Le(dopPacked.samplesMsbI32, dopSampleCount, outByteBuf)
                            outTrack.write(outByteBuf, 0, written, AudioTrack.WRITE_BLOCKING)
                        } else {
                            val needed = dopSampleCount * 4
                            if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                            val written = DopPacker.writeDopI32As32Le(dopPacked.samplesMsbI32, dopSampleCount, outByteBuf)
                            outTrack.write(outByteBuf, 0, written, AudioTrack.WRITE_BLOCKING)
                        }
                    }
                } else {
                    val decimator = ensureDecimator()
                    val decoded = decimator.convert(chBytes.asList())
                    if (remotePcm != null) {
                        if (decoded.isNotEmpty()) remotePcm(decimator.outputRate().toInt(), channels, 0, decoded)
                        continue
                    }
                    val pcm = ByteBuffer.wrap(decoded)
                        .order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                    val floatSamples = FloatArray(pcm.remaining())
                    pcm.get(floatSamples)
                    if (floatSamples.isEmpty()) continue
                    val outRate = decimator.outputRate().toInt()
                    val curTuning = tuning432Ref.get()
                    effects.update(outRate, channels, eqPresetRef.get(), tubeAmpRef.get(), r2rDacRef.get(), curTuning)
                    effects.process(floatSamples, replayGainProcessor)

                    val fadeInFrames = ((fadeInMs / 1000.0) * outRate).toLong().coerceAtLeast(1L)
                    val fadeInEnv = if (fadeInMs > 0L && playedDecimFrames < fadeInFrames) {
                        (playedDecimFrames.toFloat() / fadeInFrames.toFloat()).coerceIn(0.05f, 1f)
                    } else 1f
                    val targetGain = volumeRef.get() * duckGainTargetRef.get() * fadeInEnv
                    if (currentSmoothedGain < 0.999f || targetGain < 0.999f) {
                        for (i in floatSamples.indices) {
                            currentSmoothedGain += (targetGain - currentSmoothedGain) * 0.0025f
                            floatSamples[i] *= currentSmoothedGain
                        }
                    }
                    playedDecimFrames += (floatSamples.size / channels)

                    val curDither = ditherSettingsRef.get()
                    val targetBits = PcmDither.resolveTargetBitDepth(
                        settings = curDither,
                        sourceBitDepth = 24,
                        dspActive = true,
                    )
                    val outEnc = when {
                        targetBits == 16 -> AndroidFormat.ENCODING_PCM_16BIT
                        targetBits == 24 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            AudioTrack.getMinBufferSize(
                                outRate,
                                if (channels == 1) AndroidFormat.CHANNEL_OUT_MONO else AndroidFormat.CHANNEL_OUT_STEREO,
                                AndroidFormat.ENCODING_PCM_24BIT_PACKED,
                            ) > 0 -> AndroidFormat.ENCODING_PCM_24BIT_PACKED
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
                        buildTrack(outRate, outEnc).also { track = it }
                    }
                    val desiredDsdRate = curTuning.playbackRateHz(outRate)
                    if (dsdLastVarispeedRate != desiredDsdRate) {
                        check(outTrack.setPlaybackRate(desiredDsdRate) == AudioTrack.SUCCESS) { "Playback speed unsupported" }
                        dsdLastVarispeedRate = desiredDsdRate
                    }
                    when (outEnc) {
                        AndroidFormat.ENCODING_PCM_16BIT -> {
                            val needed = floatSamples.size * 2
                            if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                            val written = PcmDither.floatToPcm16LeWithTpdf(
                                samples = floatSamples,
                                sampleCount = floatSamples.size,
                                channels = channels,
                                channelStates = ditherStates,
                                outBytes = outByteBuf,
                                shape = curDither.shape,
                            )
                            outTrack.write(outByteBuf, 0, written, AudioTrack.WRITE_BLOCKING)
                        }
                        AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
                            val needed = floatSamples.size * 3
                            if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                            val written = PcmDither.floatToPcm24PackedLeWithTpdf(
                                samples = floatSamples,
                                sampleCount = floatSamples.size,
                                channels = channels,
                                channelStates = ditherStates,
                                outBytes = outByteBuf,
                                shape = curDither.shape,
                            )
                            outTrack.write(outByteBuf, 0, written, AudioTrack.WRITE_BLOCKING)
                        }
                        else -> {
                            outTrack.write(floatSamples, 0, floatSamples.size, AudioTrack.WRITE_BLOCKING)
                        }
                    }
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
            releaseDirect(!stopRequested.get(), retain = usbPolicy.release == UsbRelease.NEVER)
            usbDirectSink?.markEndOfStream()
            if (!stopRequested.get()) {
                onCompleted()
            }
        } catch (e: LinkageError) {
            if (!stopRequested.get()) {
                val msg = e.message ?: "Native Rust audio library unavailable in this build."
                onDsdReport(msg)
                onError(msg)
            }
        } catch (e: Exception) {
            if (!stopRequested.get()) {
                onDsdReport(e.message ?: "DSD playback error")
                onError(e.message ?: "DSD playback error")
            }
        } finally {
            filter?.close()
            runCatching { releaseDirect(false) }
            if (usbPolicy.release != UsbRelease.NEVER || releaseRequested) idleUsb.getAndSet(null)?.close()
            isPlayingFlag.set(false)
            usbDirectSink?.closeQuietly()
            runCatching { stream?.close() }
            runCatching {
                track?.stop()
                track?.release()
            }
        }
    }

    private fun toFloatSamples(buf: java.nio.ByteBuffer, byteCount: Int, encoding: Int): FloatArray {
        return when (encoding) {
            AndroidFormat.ENCODING_PCM_FLOAT -> {
                val count = byteCount / 4
                FloatArray(count).also { buf.asFloatBuffer().get(it) }
            }
            AndroidFormat.ENCODING_PCM_32BIT -> {
                val count = byteCount / 4
                val ints = IntArray(count)
                buf.asIntBuffer().get(ints)
                FloatArray(count) { ints[it] / Int.MAX_VALUE.toFloat() }
            }
            AndroidFormat.ENCODING_PCM_24BIT_PACKED -> {
                val count = byteCount / 3
                val out = FloatArray(count)
                val startPos = buf.position()
                for (i in 0 until count) {
                    val idx = startPos + i * 3
                    val b0 = buf.get(idx).toInt() and 0xFF
                    val b1 = buf.get(idx + 1).toInt() and 0xFF
                    val b2 = buf.get(idx + 2).toInt()
                    val sample24 = (b2 shl 16) or (b1 shl 8) or b0
                    out[i] = sample24 / 8388608.0f
                }
                out
            }
            else -> {
                val count = byteCount / 2
                val shorts = ShortArray(count)
                buf.asShortBuffer().get(shorts)
                FloatArray(count) { shorts[it] / 32768.0f }
            }
        }
    }

    private fun queryFileName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }
}
