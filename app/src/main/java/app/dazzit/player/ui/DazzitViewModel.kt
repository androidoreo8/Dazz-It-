package app.dazzit.player.ui

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.PlaybackObserver
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.core.TrackSource
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.AudioProbe
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.UsbProbe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PlaybackMode(val label: String) {
    SHUFFLE("Shuffle"),
    REPEAT_ALL("Repeat All"),
    REPEAT_ONE("Repeat One"),
    SEQUENTIAL("Sequential"),
}

data class LibraryTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val codec: LocalCodec,
    val format: AudioFormat,
    val durationMs: Long,
    val bitrateKbps: Int,
    val uri: Uri? = null,
    val isReferenceTone: Boolean = false,
)

data class DazzitUiState(
    val activeTrack: LibraryTrack? = null,
    val queue: List<LibraryTrack> = emptyList(),
    val playbackState: PlaybackState = PlaybackState.Stopped,
    val outputStatus: OutputStatus = OutputStatus.IDLE,
    val outputFacts: OutputFacts? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 0.68f,
    val playbackMode: PlaybackMode = PlaybackMode.SHUFFLE,
    val showLyrics: Boolean = false,
    val xmbDockIndex: Int = 2,
    val transientStatus: String? = null,
    val eqEnabled: Boolean = false,
    val eqPreset: PeqPreset = PeqEngine.builtInPresets.first(),
    val eqError: String? = null,
    val settings: UserSettings = UserSettings(),
    val probeLog: String = "",
)

class DazzitViewModel(application: Application) : AndroidViewModel(application) {

    private val corePlayer = DazzitCorePlayer()
    private val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val audioProbe = AudioProbe(audioManager)
    private val localEngine = LocalAudioEngine(application, audioManager)
    private val settingsRepo = SettingsRepository(application)
    private val usbProbe = UsbProbe(application) { line ->
        appendProbeLog(line)
    }

    private val _uiState = MutableStateFlow(
        DazzitUiState(
            queue = listOf(
                LibraryTrack(
                    id = "ref-tone-96",
                    title = "1 kHz Reference Tone (-30 dBFS)",
                    artist = "Dazzit Audio Core",
                    album = "Hardware Verification Signal",
                    codec = LocalCodec.FLAC,
                    format = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2),
                    durationMs = 3_200L,
                    bitrateKbps = 4608,
                    isReferenceTone = true,
                )
            ),
            probeLog = corePlayer.helloFromCore() + "\nReady. Open a local audio file or run a hardware probe.",
        )
    )
    val uiState: StateFlow<DazzitUiState> = _uiState.asStateFlow()

    private val observer = object : PlaybackObserver {
        override fun onStateChanged(state: PlaybackState) {
            _uiState.update { it.copy(playbackState = state) }
            appendProbeLog("Core state: ${state.describe()}")
        }

        override fun onTrackEnded() {
            appendProbeLog("Core: track ended")
            _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
        }

        override fun onOutputStatusChanged(status: OutputStatus) {
            _uiState.update { it.copy(outputStatus = status) }
            appendProbeLog("Fidelity label: $status")
        }

        override fun onStreamStats(bufferMs: Int, underruns: Int) {
            appendProbeLog("Stream stats: buffer=${bufferMs}ms underruns=$underruns")
        }

        override fun onError(message: String) {
            appendProbeLog("ERROR: $message")
            _uiState.update { it.copy(transientStatus = message) }
        }
    }

    init {
        corePlayer.setObserver(observer)
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
    }

    override fun onCleared() {
        localEngine.stop()
        usbProbe.stop()
        super.onCleared()
    }

    // ---- Now Playing & Transport ----

    fun selectTrackAndPlay(track: LibraryTrack) {
        localEngine.stop()
        val source = if (track.isReferenceTone) {
            TrackSource.LocalFile(path = "reference_tone_1khz.flac", codec = track.codec)
        } else {
            TrackSource.LocalFile(path = track.uri?.toString() ?: track.title, codec = track.codec)
        }
        val observedFacts = audioProbe.observeActiveOutputFacts(track.format)
        corePlayer.loadSource(source, track.format)
        corePlayer.reportOutputFacts(observedFacts)

        _uiState.update {
            it.copy(
                activeTrack = track,
                durationMs = track.durationMs,
                positionMs = 0L,
                outputFacts = observedFacts,
                outputStatus = corePlayer.currentStatus(),
                transientStatus = "${track.codec.name} · ${track.format.formatted()}",
            )
        }

        if (track.isReferenceTone) {
            _uiState.update {
                it.copy(
                    isPlaying = true,
                    playbackState = PlaybackState.Playing(0L, track.durationMs),
                )
            }
            usbProbe.playTestToneFallback(
                rate = track.format.sampleRate,
                bits = track.format.bitDepth,
                useFeedback = true,
            )
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackState = PlaybackState.Stopped,
                )
            }
        } else if (track.uri != null) {
            _uiState.update {
                it.copy(
                    isPlaying = true,
                    playbackState = PlaybackState.Playing(0L, track.durationMs),
                )
            }
            localEngine.playUri(
                uri = track.uri,
                onPosition = { pos, dur ->
                    val effectiveDur = if (dur > 0) dur else track.durationMs
                    _uiState.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = effectiveDur,
                            playbackState = PlaybackState.Playing(pos, effectiveDur),
                        )
                    }
                },
                onCompleted = { onTrackFinished() },
                onError = { msg ->
                    appendProbeLog("Playback error: $msg")
                    _uiState.update {
                        it.copy(
                            isPlaying = false,
                            playbackState = PlaybackState.Stopped,
                            transientStatus = msg,
                        )
                    }
                },
            )
        }
    }

    fun addAndPlayUri(uri: Uri) {
        val info = localEngine.inspectUri(uri)
        val track = LibraryTrack(
            id = uri.toString(),
            title = info.title,
            artist = info.artist,
            album = info.album,
            codec = info.codec,
            format = info.format,
            durationMs = info.durationMs,
            bitrateKbps = info.bitrateKbps,
            uri = uri,
        )
        _uiState.update { state ->
            val updated = (listOf(track) + state.queue.filterNot { it.id == track.id })
            state.copy(queue = updated)
        }
        selectTrackAndPlay(track)
    }

    fun addUrisToLibrary(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val added = uris.map { uri ->
            val info = localEngine.inspectUri(uri)
            LibraryTrack(
                id = uri.toString(),
                title = info.title,
                artist = info.artist,
                album = info.album,
                codec = info.codec,
                format = info.format,
                durationMs = info.durationMs,
                bitrateKbps = info.bitrateKbps,
                uri = uri,
            )
        }
        _uiState.update { state ->
            val existingIds = added.map { it.id }.toSet()
            state.copy(queue = added + state.queue.filterNot { it.id in existingIds })
        }
        if (_uiState.value.activeTrack == null && added.isNotEmpty()) {
            selectTrackAndPlay(added.first())
        }
    }

    fun togglePlayPause() {
        val state = _uiState.value
        val track = state.activeTrack
        if (track == null) {
            state.queue.firstOrNull()?.let { selectTrackAndPlay(it) }
            return
        }
        if (state.isPlaying) {
            localEngine.pause()
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    playbackState = PlaybackState.Paused(it.positionMs),
                )
            }
        } else {
            if (state.playbackState is PlaybackState.Paused && !track.isReferenceTone) {
                localEngine.resume()
                _uiState.update {
                    it.copy(
                        isPlaying = true,
                        playbackState = PlaybackState.Playing(it.positionMs, it.durationMs),
                    )
                }
            } else {
                selectTrackAndPlay(track)
            }
        }
    }

    fun skipNext() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val currentIdx = state.queue.indexOfFirst { it.id == state.activeTrack?.id }
        val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % state.queue.size
        selectTrackAndPlay(state.queue[nextIdx])
    }

    fun skipPrevious() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        if (state.positionMs > 3000L) {
            seekTo(0L)
            return
        }
        val currentIdx = state.queue.indexOfFirst { it.id == state.activeTrack?.id }
        val prevIdx = if (currentIdx <= 0) state.queue.lastIndex else currentIdx - 1
        selectTrackAndPlay(state.queue[prevIdx])
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, _uiState.value.durationMs.coerceAtLeast(1L))
        localEngine.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun stopAndReset() {
        localEngine.stop()
        _uiState.update {
            it.copy(
                isPlaying = false,
                positionMs = 0L,
                playbackState = PlaybackState.Stopped,
                transientStatus = "Stopped",
            )
        }
    }

    fun restartTrack() {
        seekTo(0L)
        _uiState.update { it.copy(transientStatus = "Restarted") }
    }

    fun setVolume(volume01: Float) {
        val clamped = volume01.coerceIn(0f, 1f)
        localEngine.setVolume(clamped)
        _uiState.update { it.copy(volume = clamped) }
    }

    fun cyclePlaybackMode(direction: Int = 1) {
        val modes = PlaybackMode.entries
        val cur = _uiState.value.playbackMode.ordinal
        val next = (cur + direction + modes.size) % modes.size
        _uiState.update {
            it.copy(
                playbackMode = modes[next],
                transientStatus = "Mode: ${modes[next].label}",
            )
        }
    }

    fun toggleLyrics() {
        _uiState.update {
            val next = !it.showLyrics
            it.copy(
                showLyrics = next,
                transientStatus = if (next) "Synced Lyrics" else "Artwork View",
            )
        }
    }

    fun setXmbDockIndex(index: Int, statusMessage: String? = null) {
        _uiState.update {
            it.copy(
                xmbDockIndex = index,
                transientStatus = statusMessage ?: it.transientStatus,
            )
        }
    }

    private fun onTrackFinished() {
        val state = _uiState.value
        when (state.playbackMode) {
            PlaybackMode.REPEAT_ONE -> state.activeTrack?.let { selectTrackAndPlay(it) }
            PlaybackMode.REPEAT_ALL, PlaybackMode.SHUFFLE -> {
                if (state.queue.size > 1) skipNext()
                else _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
            }
            PlaybackMode.SEQUENTIAL -> {
                val idx = state.queue.indexOfFirst { it.id == state.activeTrack?.id }
                if (idx in 0 until state.queue.lastIndex) {
                    selectTrackAndPlay(state.queue[idx + 1])
                } else {
                    _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
                }
            }
        }
    }

    // ---- Parametric EQ ----

    fun toggleEqEnabled(enabled: Boolean) {
        val preset = _uiState.value.eqPreset
        val applied = if (enabled) preset else null
        corePlayer.setEq(applied)
        localEngine.setEqPreset(applied)
        _uiState.update {
            it.copy(
                eqEnabled = enabled,
                outputStatus = corePlayer.currentStatus(),
            )
        }
    }

    fun selectEqPreset(preset: PeqPreset) {
        val enabled = _uiState.value.eqEnabled
        val applied = if (enabled) preset else null
        corePlayer.setEq(applied)
        localEngine.setEqPreset(applied)
        _uiState.update {
            it.copy(
                eqPreset = preset,
                eqError = null,
                outputStatus = corePlayer.currentStatus(),
            )
        }
    }

    fun updatePreampDb(preampDb: Float) {
        val updated = _uiState.value.eqPreset.copy(preampDb = preampDb.coerceIn(-24f, 12f))
        applyEqEdit(updated)
    }

    fun applyRecommendedPreamp() {
        val rate = _uiState.value.activeTrack?.format?.sampleRate ?: 48_000
        val rec = PeqEngine.recommendedPreampDb(_uiState.value.eqPreset, rate)
        updatePreampDb(rec)
    }

    fun updateBand(index: Int, band: PeqBand) {
        val bands = _uiState.value.eqPreset.bands.toMutableList()
        if (index !in bands.indices) return
        bands[index] = band
        applyEqEdit(_uiState.value.eqPreset.copy(bands = bands))
    }

    fun addBand() {
        val current = _uiState.value.eqPreset.bands
        if (current.size >= PeqEngine.MAX_BANDS) return
        val newBand = PeqBand(enabled = true, kind = FilterKind.PEAKING, freqHz = 1000f, gainDb = 0f, q = 1.41f)
        applyEqEdit(_uiState.value.eqPreset.copy(bands = current + newBand))
    }

    fun removeBand(index: Int) {
        val bands = _uiState.value.eqPreset.bands.toMutableList()
        if (bands.size <= 1 || index !in bands.indices) return
        bands.removeAt(index)
        applyEqEdit(_uiState.value.eqPreset.copy(bands = bands))
    }

    fun importPeqText(name: String, text: String): Boolean {
        return try {
            val parsed = PeqEngine.parseText(name.ifBlank { "Imported AutoEq" }, text)
            selectEqPreset(parsed)
            true
        } catch (e: Exception) {
            _uiState.update { it.copy(eqError = e.message ?: "Invalid AutoEq preset") }
            false
        }
    }

    fun exportCurrentPeqText(): String = PeqEngine.toText(_uiState.value.eqPreset)

    private fun applyEqEdit(updated: PeqPreset) {
        val enabled = _uiState.value.eqEnabled
        val applied = if (enabled) updated else null
        corePlayer.setEq(applied)
        localEngine.setEqPreset(applied)
        _uiState.update {
            it.copy(
                eqPreset = updated,
                eqError = null,
                outputStatus = corePlayer.currentStatus(),
            )
        }
    }

    // ---- Settings ----

    fun setLibraryTheme(theme: LibraryTheme) {
        viewModelScope.launch {
            settingsRepo.setLibraryTheme(theme)
        }
    }

    fun setSeekbarStyle(style: SeekbarStyle) {
        viewModelScope.launch {
            settingsRepo.setSeekbarStyle(style)
        }
    }

    fun setPlaySwipeUpAction(action: PlaySwipeAction) {
        viewModelScope.launch {
            settingsRepo.setPlaySwipeUpAction(action)
        }
    }

    fun setPlaySwipeDownAction(action: PlaySwipeAction) {
        viewModelScope.launch {
            settingsRepo.setPlaySwipeDownAction(action)
        }
    }

    fun setModeSwipeLeftAction(action: ModeSwipeAction) {
        viewModelScope.launch {
            settingsRepo.setModeSwipeLeftAction(action)
        }
    }

    fun setModeSwipeRightAction(action: ModeSwipeAction) {
        viewModelScope.launch {
            settingsRepo.setModeSwipeRightAction(action)
        }
    }

    fun setDarkTheme(dark: Boolean) {
        viewModelScope.launch {
            settingsRepo.setDarkTheme(dark)
        }
    }

    // ---- Hardware & USB DAC Probe ----

    fun pingCore() {
        corePlayer.emitTestEvents()
    }

    fun scanOutputs() {
        appendProbeLog(audioProbe.scan())
    }

    fun tryBitPerfect(rate: Int?) {
        val result = audioProbe.tryBitPerfect(rate)
        appendProbeLog(result.report)
        val facts = result.facts ?: return
        val fmt = facts.actualFormat ?: AudioFormat(44_100, 16, 2)
        corePlayer.loadSource(TrackSource.LocalFile("probe.flac", LocalCodec.FLAC), fmt)
        corePlayer.reportOutputFacts(facts)
        _uiState.update {
            it.copy(
                outputFacts = facts,
                outputStatus = corePlayer.currentStatus(),
            )
        }
        appendProbeLog("Label now: ${corePlayer.currentStatus()}")
    }

    fun clearBitPerfect() {
        appendProbeLog(audioProbe.clear())
    }

    fun readUsbDescriptors(takeover: Boolean) {
        usbProbe.start(takeover = takeover)
    }

    fun playUsbTestTone(rate: Int, bits: Int, useFeedback: Boolean) {
        usbProbe.start(takeover = false, toneRate = rate, toneBits = bits, useFeedback = useFeedback)
    }

    fun parseBundledTp65Fixture() {
        appendProbeLog(usbProbe.parseBundledTp65Fixture())
    }

    private fun appendProbeLog(line: String) {
        _uiState.update { state ->
            val prefix = if (state.probeLog.isBlank()) "" else state.probeLog + "\n\n"
            state.copy(probeLog = prefix + line.trimEnd())
        }
    }
}
