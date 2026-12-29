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
import app.dazzit.player.core.dsp.PcmFloatReader
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.ReplayGainProcessor
import app.dazzit.player.core.dsp.TpdfDitherState
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.core.dsp.glideGain
import app.dazzit.player.core.dsp.rustReadFrames
import app.dazzit.player.core.dsp.writePcmBlock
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
    fun onGaplessTransitioned(candidate: GaplessTrackCandidate, durationMs: Long, positionMs: Long = 0L)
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

/** A new playback thread owns each play request, including all its gapless handoffs. */
class PlaybackFailure(
    val trackId: String,
    val message: String,
    val decoder: Boolean,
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
    private val activeRequest = AtomicReference<PlayRequest?>(null)
    private val isPausedFlag = app.dazzit.player.core.PlaybackPause()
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

    @Volatile internal var playbackThread: Thread? = null
        private set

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
        var releaseDate = ""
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
                    releaseDate = readReleaseDate(mmr)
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
                releaseDate = readReleaseDate(mmr)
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
            releaseDate = releaseDate,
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
        if (PcmEffects.anyGlobalActive()) return true
        return eqPresetRef.get()?.let { PeqEngine.changesAudio(it) } == true
    }

    fun setReplayGain(enabled: Boolean, gainDb: Float, glide: Boolean = false) {
        replayGainEnabledRef.set(enabled)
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

    /** The level a DAC without its own volume control should get. */
    fun softwareGain(): Float = playbackGain(volumeRef.get(), duckGainTargetRef.get(), appliesSystemVolume = false)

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
    }

    fun stop() {
        activeRequest.getAndSet(null)?.stopRequested?.set(true)
        manualMix.clear()
        isPausedFlag.set(false)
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
        val introMs: Long,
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

    private fun prepareDeck(
        candidate: GaplessTrackCandidate,
        source: android.media.MediaDataSource?,
        introMs: Long,
    ): PreloadedSource? {
        val opened = openDecoderForUri(candidate.uri, source)
        if (opened == null) {
            source?.close()
            return null
        }
        val (ext, codec, fmt) = opened
        return try {
            val duration = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L
            val start = candidate.cueStartMs
            val length = when {
                candidate.cueEndMs > start -> candidate.cueEndMs - start
                duration > start -> duration - start
                else -> candidate.durationMs
            }
            val intro = introMs.coerceIn(0L, (length - 2_000L).coerceAtLeast(0L))
            if (start + intro > 0L) ext.seekTo((start + intro) * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            require(sr >= 8000 && ch in 1..2)
            val enc = if (fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) fmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                else AndroidFormat.ENCODING_PCM_16BIT
            PreloadedSource(candidate, source, ext, codec, length, intro, sr, ch, enc)
        } catch (_: Exception) {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { ext.release() }
            runCatching { source?.close() }
            null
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

    /**
     * One play call. The playback loop reads these from here on purpose: passed one by one they push it past 256
     * registers, where R8 mixed up its null checks and dropped the next deck on every buffer.
     */
    private class PlayRequest(
        val uri: Uri,
        val trackId: String,
        val sourceCodec: LocalCodec,
        val sourceFormat: AudioFormat,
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
        val startPositionMs: Long,
        val endPositionMs: Long,
        val startPaused: Boolean,
        val onOpusDecoded: (Int) -> Unit,
        val onStreamStats: (bufferMs: Int, underruns: Int) -> Unit,
        val onPosition: (positionMs: Long, durationMs: Long) -> Unit,
        val onCompleted: () -> Unit,
        val onError: (PlaybackFailure) -> Unit,
    ) {
        // A blocked decoder can outlive stop's bounded join. Starting another song must never
        // clear the old stop flag or let the old decoder consume the new song's seek.
        val stopRequested = AtomicBoolean(false)
        val seekRequestMs = AtomicReference<Long?>(null)
        val pcmReader = PcmFloatReader()
        val mixRates = MixRateMemo()
        var activeTrackId = trackId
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
                activeRequest.compareAndSet(request, null)
            }
        }
        playbackThread = thread
        thread.start()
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
        try {
            usbRoute.start(sourceFormat)
            val effFadeInMs = if (usbRoute.active) 0L else fadeInMs
            // P1b Tier C unified Rust Symphonia decoding path for local lossless FLAC/WAV/ALAC.
            // Tier B direct USB, streams, remote PCM, and CUE sub-ranges stay on their specialized paths.
            val tierABitPerfectConfigured = tierABitPerfectEncoding != null
            val gaplessPreloadActive = gaplessEnabledRef.get() &&
                gaplessBridge?.peekNextCandidate(trackId)?.let {
                    GaplessPolicy.canStreamGaplessly(sourceFormat, it.format)
                } == true
            val singleDeckEligible = usbRoute.sink == null &&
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
                    return
                }
            }
            val opened = mixSource ?: openDecoderForUri(uri, streamSource)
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
                if (targetBits == 24 && takesPacked24(sr, chMask)) return AndroidFormat.ENCODING_PCM_24BIT_PACKED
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
            var mixDeck2SkippedLeadingFrames = 0L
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
                if (candidate.streamed && (!automixAllowed || (strictRelock && exclusiveSink))) return
                if (!automixAllowed && !GaplessPolicy.canStreamGaplessly(activeSourceFormat, candidate.format)) return
                // Adjacent CUE slices already have a live decoder on this file.
                if (activeCueEnd > 0 && candidate.uri == activeUri &&
                    kotlin.math.abs(candidate.cueStartMs - activeCueEnd) <= 250L) return
                if (candidate.format.bitDepth == 1 || activeSourceFormat.bitDepth == 1) return
                val claimed = if (candidate.progressive) gaplessBridge.claimStream(candidate) ?: return else null
                val introMs = if (automixAllowed && !(strictRelock && exclusiveSink) && candidate.cueStartMs == 0L &&
                    app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(context)
                ) candidate.streamIntroMs.takeIf { it > 0L } ?: automixBridge?.introCueMs(candidate.trackId) ?: 0L else 0L
                // Opening a decoder or reading a stream can outlast the output's buffer. Never block A on it.
                val job = java.util.concurrent.CompletableFuture<PreloadedSource?>()
                opening = job
                openingFile = !candidate.streamed
                Thread({
                    val ready = prepareDeck(candidate, claimed, introMs)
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
            var mixDeck2InputEos = false
            var mixDeck2OutputEos = false
            val mixDeck = AtomicReference<MixDeck?>()
            val mixFailed = AtomicBoolean()
            var pendingDeck2Local = FloatArray(0)
            var pendingDeck2ReadPos = 0
            var pendingDeck2WriteLen = 0
            var pendingDeck2FramesPos = 0L
            val mixInfo = MediaCodec.BufferInfo()
            val mixFilter1 = app.dazzit.player.core.AutomixDeckFilter()
            val mixFilter2 = app.dazzit.player.core.AutomixDeckFilter()
            val mixVocalDucker = app.dazzit.player.core.AutomixVocalDucker()
            val mixEchoTail = app.dazzit.player.core.AutomixEchoTail()
            val isLightDapTier = app.dazzit.player.core.LowEndChipsetProfile.detect(context).isWeakChipset
            var mixEarlyTailTriggered = false
            val mixProducerStop = AtomicBoolean(false)
            var mixProducerThread: Thread? = null
            var mixUnderrunBaseline = -1
            var mixShedHeavyFx = isLightDapTier
            var mixQuietAccumMs = 0f
            var mixCachedStemAttempted = false
            var mixCachedStem: app.dazzit.player.core.VocalStemPreRenderer.CachedOutroStem? = null
            var mixSkippedNativeRateReported = false
            var mixHandedOver = false
            var currentSmoothedGain = if (effFadeInMs > 0L) 0.05f else managedGain()
            // Only the song that was started by hand fades in. The next one is already playing.
            var fadingIn = effFadeInMs > 0L
            var playedFrames = 0L
            var seekHeadBaseFrames = 0L

            var cleanupPending = false
            fun stopMixProducer(): Boolean {
                mixProducerStop.set(true)
                val t = mixProducerThread ?: return true
                java.util.concurrent.locks.LockSupport.unpark(t)
                runCatching { t.join(250L) }
                if (t.isAlive) runCatching { t.join(250L) }
                val stopped = !t.isAlive
                if (stopped) {
                    mixProducerThread = null
                } else {
                    // A blocked network read still owns its codec. Let it unwind before releasing.
                    cleanupPending = true
                    val abandoned = preloaded
                    mixProducerThread = null
                    preloaded = null
                    abandoned?.source?.close()
                    Thread({
                        t.join()
                        abandoned?.releaseQuietly()
                        mixDeck.getAndSet(null)?.close()
                    }, "dazzit-mix-cleanup").apply { isDaemon = true; start() }
                }
                return stopped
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
                if (stopMixProducer() && !cleanupPending) mixDeck.getAndSet(null)?.close()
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
                if (!stopMixProducer()) return
                mixDeck.getAndSet(null)?.close()
                mixFailed.set(false)
                activeMixConfig = null
                reportMix(false)
                mixDeck2Started = false
                mixDeck2InputEos = false
                mixDeck2OutputEos = false
                mixDeck2SkippedLeadingFrames = 0L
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
                val startSr = ready.sampleRate
                val startCh = ready.channels
                val outputSr = sampleRate
                val outputCh = channels
                val light = isLightDapTier || automixBridge?.allowEarlyDeck() != true
                if (startCh !in 1..2 || outputCh !in 1..2) return
                mixProducerStop.set(false)
                val skipLeadingSilence = app.dazzit.player.data.DixxitMixStore.isAutoSkipSilence(context)
                mixProducerThread = Thread({
                    val info = MediaCodec.BufferInfo()
                    val reader = PcmFloatReader()
                    val absoluteCueUs = (ready.candidate.cueStartMs + ready.introMs) * 1000L
                    var passedLeadingSilence = !skipLeadingSilence || ready.introMs > 0L || ready.candidate.cueStartMs > 0L
                    var skippedLeadingSamples = 0L
                    val maxSkipSamples = startSr.toLong() * startCh.coerceAtLeast(1) * 6L
                    try {
                        while (!mixProducerStop.get() && !stopRequested.get() && !mixDeck2OutputEos) {
                            if (!mixDeck2InputEos) {
                                val inIdx = ready.codec.dequeueInputBuffer(4_000)
                                if (inIdx >= 0) {
                                    val inBuf = checkNotNull(ready.codec.getInputBuffer(inIdx))
                                    val n = ready.extractor.readSampleData(inBuf, 0)
                                    if (n < 0) {
                                        ready.codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        mixDeck2InputEos = true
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
                                    if (ch !in 1..2 || sr < 8000 || (mixDeck.get() != null && (sr != ready.sampleRate || ch != ready.channels))) {
                                        mixFailed.set(true)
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
                                    var off = trimFrames.toInt() * curCh
                                    if (!passedLeadingSilence) {
                                        off = leadingQuietSamples(decoded2, curCh, maxSkipSamples - skippedLeadingSamples)
                                        skippedLeadingSamples += off
                                        passedLeadingSilence = off < decoded2.size || skippedLeadingSamples >= maxSkipSamples
                                    }
                                    if (off < decoded2.size) {
                                        if (mixDeck.get() == null) {
                                            val ptsUs = (info.presentationTimeUs - ready.candidate.cueStartMs * 1000L).coerceAtLeast(0L)
                                            mixDeck2SkippedLeadingFrames = ptsUs * ready.sampleRate / 1_000_000L + off / curCh
                                        }
                                        val deck = mixDeck.get() ?: MixDeck(ready.sampleRate, curCh, outputSr, outputCh, light).also { mixDeck.set(it) }
                                        deck.offer(decoded2, off, mixProducerStop)
                                    }
                                }
                                ready.codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    mixDeck2OutputEos = true
                                }
                            }
                        }
                    } catch (_: Exception) {
                        mixFailed.set(true)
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
                            shape = ditherSettingsRef.get().shape,
                        )
                        outTrack.writeAll(ditherByteBuf, writtenBytes)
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
                            shape = ditherSettingsRef.get().shape,
                        )
                        outTrack.writeAll(ditherByteBuf, writtenBytes)
                    }
                    else -> {
                        outTrack.writeAll(outSamples)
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

                val dspOrGainActive = effectsActive || gainActive || replayGainEnabledRef.get()
                val hold = mixHold?.takeIf { it.fits(sampleRate, channels) }
                val outRate = hold?.outputRate ?: sampleRate
                val outEnc = hold?.encoding ?: resolveDitherOutputEncoding(
                    sr = sampleRate,
                    ch = channels,
                    decodedEnc = pcmEncoding,
                    dspOrGainActive = dspOrGainActive,
                )
                val outSamples = hold?.convert(floatSamples) ?: floatSamples
                if (outSamples.isEmpty()) return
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
                // Start Android at the current level, never above it.
                currentSmoothedGain = managedGain()
                activeBitPerfectReported = null
                if (!stopRequested.get()) onUsbFallback(reason)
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

            while (!stopRequested.get()) {
                if (activeStreamToken != 0L && gaplessBridge?.streamAllowed(activeStreamToken) != true) break
                val job = opening
                if (job != null && openingFile && sawOutputEos && !hasPendingDeck2()) {
                    // A song's last buffers can beat a decoder that was only just asked for.
                    val giveUp = SystemClock.elapsedRealtime() + 600L
                    while (!job.isDone && !stopRequested.get() && !isPausedFlag.get() && seekRequestMs.get() == null &&
                        SystemClock.elapsedRealtime() < giveUp) Thread.sleep(10L)
                    if (stopRequested.get()) break
                }
                if (job != null && job.isDone) {
                    opening = null
                    val ready = job.getNow(null)
                    val mixing = automixBridge?.isEnabled() == true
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
                    if (ready != null && (gaplessEnabledRef.get() || automixBridge?.isEnabled() == true) &&
                        gaplessBridge?.peekNextCandidate(activeTrackId) == ready.candidate) {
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
                        val handedKey = automixBridge?.getKeyPairLabels(activeTrackId, ready.candidate.trackId)?.second
                        if (!stopMixProducer() || mixFailed.get()) break
                        if (stopRequested.get()) break
                        if (seekRequestMs.get() != null) continue

                        if (gaplessBridge?.peekNextCandidate(activeTrackId) != ready.candidate) break
                        val newCueStart = ready.candidate.cueStartMs.coerceAtLeast(0L)
                        val skippedFrames = if (wasMixing) mixDeck2SkippedLeadingFrames else 0L
                        val carriedFrames = if (wasMixing) mixDeck.get()?.playedFrames ?: 0L else 0L
                        val carriedPosMs = if (carriedFrames > 0L && ready.sampleRate > 0) {
                            ((carriedFrames + skippedFrames) * 1000L) / ready.sampleRate
                        } else 0L
                        val nextInputEos: Boolean
                        val nextOutputEos: Boolean
                        if (wasMixing) {
                            // Hand unread Deck 2 float PCM through the normal output path so
                            // PCM16/24 dither and rate/channel changes never drop or mis-write tail audio.
                            pendingDeck2Local = mixDeck.get()?.handoff() ?: FloatArray(0)
                            pendingDeck2ReadPos = 0
                            pendingDeck2WriteLen = pendingDeck2Local.size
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
                        activeTrackId = ready.candidate.trackId
                        activeUri = ready.candidate.uri
                        setReplayGain(ready.candidate.replayGainDb != null, ready.candidate.replayGainDb ?: 0f, glide = wasMixing)
                        activeSourceFormat = ready.candidate.format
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
                    isPausedFlag.awaitResume { stopRequested.get() }
                    continue
                }

                val ext = activeExtractor ?: break
                val mc = activeCodec ?: break

                val seekTo = seekRequestMs.getAndSet(null)
                if (seekTo != null) {
                    if (!stopMixProducer()) break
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
                        if (mixHold == null) out.play()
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
                        currentSmoothedGain = managedGain()
                        activeBitPerfectReported = null
                        onUsbFallback("Direct USB unavailable. Using Android output.")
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
                        val live = mixDeck.get()
                        if (live != null && (sampleRate != live.outputRate || channels != live.outputChannels)) {
                            mixFailed.set(true)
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
                            val allowExclusiveSolo = !automixEnabledNow || (strictRelockNow && !mixDeck2Started && !hasPendingDeck2())

                            val usbInteger = usbRoute.active &&
                                usbRoute.sink?.clockLockedRateHz == sampleRate &&
                                integerPcmBits(pcmEncoding) != 0 &&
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
                                (!allowExclusiveSolo || usbRoute.heldRate != 0)
                            if (!wroteUsbDirect && !keepUsb) {
                                dropUsb("Direct USB unavailable for this format. Using Android output.")
                            }

                            val useTierA = !wroteUsbDirect &&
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
                                outBuf.position(bufferInfo.offset)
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
                                trackFrames += (bufferInfo.size / (bytesPerSample * channels.coerceAtLeast(1)))
                                outTrack.writeAll(outBuf, bufferInfo.size)
                            } else {
                                val floatSamples = pcmReader.read(outBuf, bufferInfo.size, pcmEncoding)
                                val currentTuning = tuning432Ref.get()
                                val effectsActive = effects.update(sampleRate, channels, eqPresetRef.get(),
                                    tubeAmpRef.get(), r2rDacRef.get(), currentTuning)
                                effects.process(floatSamples, replayGainProcessor)

                                // Dixxit! live dual-deck Automix (bass swap + swept filter + equal-power blend)
                                val mixPosMs = ((bufferInfo.presentationTimeUs / 1000L) - activeCueStart).coerceAtLeast(0L)
                                val activeAutomix = automixBridge
                                val canPrimeEarly = !isLightDapTier && activeAutomix?.allowEarlyDeck() == true &&
                                    !strictRelockNow && usbRoute.sink == null && tierABitPerfectEncoding == null
                                val pending = preloaded
                                val revoked = pending?.candidate?.let {
                                    it.progressive && gaplessBridge?.streamAllowed(it.streamToken) != true
                                } == true
                                val checkQueue = pending != null && mixPosMs >= nextQueueCheck
                                if (checkQueue) nextQueueCheck = mixPosMs + 500L
                                val stale = checkQueue && gaplessBridge?.peekNextCandidate(activeTrackId) != pending?.candidate
                                if (revoked || stale || mixFailed.get() || (mixProducerThread != null && !automixEnabledNow) ||
                                    (earlyAttempt && !mixDeck2Started && !canPrimeEarly)) {
                                    val failed = mixFailed.get()
                                    if (!stopMixProducer()) break
                                    resetAutomixState()
                                    preloaded?.releaseQuietly()
                                    preloaded = null
                                    preloadAttempted = false
                                    deckRetry.dropped(mixPosMs, failed)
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
                                            deckRetry.dropped(mixPosMs, failed = false)
                                            activeMixConfig = null
                                            cfg = null
                                        }
                                    }
                                    if (cfg != null && !mixDeck2Started && mixProducerThread != null) {
                                        val buffered = (mixDeck.get()?.queuedFrames ?: 0) >= mixReady.sampleRate / 5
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
                                        val deck2Queued = mixDeck.get()?.queuedFrames ?: 0
                                        val isBufferingMix = mixProducerThread != null && deck2Queued < mixReady.sampleRate / 5
                                        val (k1Label, k2Label) = activeAutomix.getKeyPairLabels(activeTrackId, mixReady.candidate.trackId)
                                        activeAutomix.onStatus(
                                            app.dazzit.player.core.AutomixStatus(
                                                enabled = true,
                                                inMix = false,
                                                ready = deck2Queued >= mixReady.sampleRate / 5,
                                                startsInSec = if (secsLeft <= 12) secsLeft else null,
                                                bpmFrom = cfg.song1Bpm,
                                                bpmTo = cfg.song2Bpm,
                                                keyFrom = k1Label,
                                                keyTo = k2Label,
                                                preset = cfg.preset,
                                                outroCueMs = cfg.mixStartMs,
                                                nextSpeed = cfg.nextStartSpeed,
                                                mixLengthMs = cfg.mixDurationMs,
                                                buffering = isBufferingMix,
                                            )
                                        )
                                    }
                                    if (cfg != null && mixPosMs >= cfg.mixStartMs) {
                                        val sample = cfg.evaluateAtSong1Ms(mixPosMs)
                                        val deck = mixDeck.get()
                                        val tempo = if (mixShedHeavyFx) 1f else sample.song2TempoRatio.coerceIn(0.75f, 1.35f)
                                        val incoming = if (sample.inMix && sample.song2Active && deck != null &&
                                            deck.outputRate == sampleRate && deck.outputChannels == channels
                                        ) deck.incoming(floatSamples.size / channels, tempo) else null
                                        if (deck != null && incoming != null) {
                                            reportMix(true)
                                            val p = sample.progress
                                            // Live underrun circuit-breaker: shed heavy FX if AudioTrack underruns mid-mix
                                            val currentUnderruns = track?.underrunCount ?: usbRoute.sink?.health()?.underruns ?: 0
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
                                            mixDeck2Started = true
                                            val loudGain2 = activeAutomix.getDeck2LoudnessGain(activeTrackId, mixReady.candidate.trackId)
                                            val blockEnd = cfg.evaluateAtSong1Ms(
                                                mixPosMs + incoming.size / channels * 1000L / sampleRate,
                                            ).progress
                                            val dry = if (blockEnd > 0.9f) incoming.copyOf() else null
                                            mixFilter2.process(incoming, incoming.size, channels, sampleRate, sample.song2Mutes, lp2Hz, lpQ)
                                            if (dry != null) releaseDeckFilter(incoming, dry, channels, p, blockEnd)
                                            deck.blend(floatSamples, incoming, cfg, mixPosMs, loudGain2)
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
                                                        nextSpeed = cfg.nextStartSpeed,
                                                        mixLengthMs = cfg.mixDurationMs,
                                                        buffering = false,
                                                    )
                                                )
                                            }
                                            if (deck.handedOver) {
                                                mixHandedOver = true
                                            }
                                        } else if (mixDeck2Started && mixPosMs >= cfg.mixEndMs) {
                                            mixHandedOver = true
                                        }
                                    }
                                }

                                // Outside the overlap the original integers go to the DAC untouched.
                                if (usbInteger && !mixDeck2Started && !effectsActive && usbRoute.active && writeUsbRaw()) {
                                    LiveAudioTelemetryBus.pushInterleavedFloat(floatSamples, floatSamples.size, sampleRate, channels)
                                    playedFrames += floatSamples.size / channels.coerceAtLeast(1)
                                } else {
                                    writeFloats(floatSamples, effectsActive, currentTuning)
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
                                if (nextCandidate != null &&
                                    nextCandidate.uri == activeUri &&
                                    kotlin.math.abs(nextCandidate.cueStartMs - activeCueEnd) <= 250L &&
                                    GaplessPolicy.canStreamGaplessly(activeSourceFormat, nextCandidate.format)
                                ) {
                                    if (!stopMixProducer()) break
                                    resetAutomixState()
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
                    effects.takeTail(replayGainProcessor)?.let { writeFloats(it, true, tuning432Ref.get()) }
                }
                if (sawOutputEos) endHold()
                track?.let { letFinish(it, trackFrames) }
                if (isPausedFlag.get()) {
                    // Paused in the last moment: the next song waits for Play.
                    isPausedFlag.awaitResume { stopRequested.get() }
                    track?.let { letFinish(it, trackFrames) }
                }
                // The next play request may claim the same interface immediately.
                // Drain, join and release the old clock before posting completion.
                usbRoute.finish()
                usbRoute.close()
                if (!stopRequested.get()) onCompleted()
            }
        } catch (e: Exception) {
            if (!stopRequested.get()) {
                fail(e.message ?: "Playback error", isDecoderFailure(e))
            }
        } finally {
            stopDeckOnExit?.invoke()
            mixHold?.close()
            if (automixBridge != null) {
                automixBridge.onStatus(app.dazzit.player.core.AutomixStatus(enabled = automixBridge.isEnabled()))
            }
            activeStream?.close()
            usbRoute.close()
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

    private fun PlayRequest.tryPlayViaRustDecoder(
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
                    outTrack.play()
                    onPosition(landed, durationMs)
                    lastPosEmitMs = SystemClock.elapsedRealtime()
                    continue
                }
                if (outTrack.playState != AudioTrack.PLAYSTATE_PLAYING) outTrack.play()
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
                    effects.takeTail(replayGainProcessor)?.let { tail ->
                        for (i in tail.indices) tail[i] *= currentSmoothedGain
                        outTrack.writeAll(tail)
                        playedFrames += tail.size / channels
                    }
                    draining = true
                    continue
                }

                val floatSamples = pcmReader.read(
                    ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN), chunk.size, AndroidFormat.ENCODING_PCM_FLOAT,
                )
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

                outTrack.writeAll(floatSamples)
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
                onError("Unsupported or corrupted DSF/DFF DSD stream (DST compression is not supported).", true)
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
            val effects = PcmEffects()
            var dsdLastVarispeedRate: Int? = null
            var ditherStates = PcmDither.buildChannelStates(channels)
            var outByteBuf = ByteArray(0)
            var dopOddMarker = false
            var lastPosReport = -1L
            var lastStatsReport = 0L
            var activeModeIsDop: Boolean? = null
            var currentSmoothedGain = if (fadeInMs > 0L) 0.05f else managedGain()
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
                    effects.afterSeek()
                    track?.let { out ->
                        out.pause()
                        out.flush()
                        out.play()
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
                            outTrack.writeAll(outByteBuf, written)
                        } else {
                            val needed = dopSampleCount * 4
                            if (outByteBuf.size < needed) outByteBuf = ByteArray(needed)
                            val written = DopPacker.writeDopI32As32Le(dopPacked.samplesMsbI32, dopSampleCount, outByteBuf)
                            outTrack.writeAll(outByteBuf, written)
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
                    val targetGain = managedGain() * fadeInEnv
                    if (currentSmoothedGain < 0.999f || targetGain < 0.999f) {
                        currentSmoothedGain = glideGain(floatSamples, currentSmoothedGain, targetGain)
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
                            outTrack.writeAll(outByteBuf, written)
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
                            outTrack.writeAll(outByteBuf, written)
                        }
                        else -> {
                            outTrack.writeAll(floatSamples)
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
                onError(msg, false)
            }
        } catch (e: Exception) {
            if (!stopRequested.get()) {
                onDsdReport(e.message ?: "DSD playback error")
                onError(e.message ?: "DSD playback error", false)
            }
        } finally {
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

    private fun queryFileName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    /** Full tag date when present, else the year. MP4 reports dates as `yyyymmddT…`. */
    private fun readReleaseDate(mmr: MediaMetadataRetriever): String {
        val date = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE).orEmpty().trim()
        val compact = Regex("""^(\d{4})(\d{2})(\d{2})""").find(date)?.destructured
        val parsed = compact?.let { (y, m, d) -> "$y-$m-$d" } ?: date.take(10)
        // Android fills unknown MP4 dates with the 1904 container epoch.
        if (app.dazzit.player.core.ReleaseDateSort.parseSortKey(parsed) != null && !parsed.startsWith("1904")) return parsed
        return mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR).orEmpty().trim()
    }
}
