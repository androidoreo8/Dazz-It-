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
import app.dazzit.player.core.smart.SmartAudioEngine
import app.dazzit.player.core.smart.SmartPlaylist
import app.dazzit.player.core.smart.SmartSessionMemory
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.ListeningStatsRepository
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.UserSettings
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.hardware.AudioProbe
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.SmartDjVoice
import app.dazzit.player.hardware.UsbProbe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime

enum class PlaybackMode(val label: String) {
    SMART_SHUFFLE("Smart Shuffle"),
    SMART_DJ("Smart DJ"),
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
    val homePlaylists: List<SmartPlaylist> = emptyList(),
    val playbackState: PlaybackState = PlaybackState.Stopped,
    val outputStatus: OutputStatus = OutputStatus.IDLE,
    val outputFacts: OutputFacts? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 0.68f,
    val playbackMode: PlaybackMode = PlaybackMode.SMART_SHUFFLE,
    val showLyrics: Boolean = false,
    val xmbDockIndex: Int = 2,
    val transientStatus: String? = null,
    val eqEnabled: Boolean = false,
    val eqPreset: PeqPreset = PeqEngine.builtInPresets.first(),
    val eqError: String? = null,
    val settings: UserSettings = UserSettings(),
    val isMiniplayerVisible: Boolean = true,
    val smartDjActive: Boolean = false,
    val smartDjChapterTitle: String? = null,
    val smartDjNote: String? = null,
    val smartDjUpcoming: List<LibraryTrack> = emptyList(),
    val dazzWazzItSummary: DazzWazzItSummary = DazzWazzItSummary(),
    val probeLog: String = "",
)

class DazzitViewModel(application: Application) : AndroidViewModel(application) {

    private val corePlayer = DazzitCorePlayer()
    private val audioManager = application.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val audioProbe = AudioProbe(audioManager)
    private val localEngine = LocalAudioEngine(application, audioManager)
    private val smartDjVoice = SmartDjVoice(application)
    private val settingsRepo = SettingsRepository(application)
    private val statsRepo = ListeningStatsRepository(application)
    private val statsPersistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val usbProbe = UsbProbe(application) { line ->
        appendProbeLog(line)
    }

    private var smartMemory = SmartSessionMemory()
    private val playHistory = mutableListOf<LibraryTrack>()
    private var smartDjMoodPivot = 0
    private var lastTrackedTrackId: String? = null
    private var lastTrackedPosMs: Long = 0L
    private var bufferedTrack: LibraryTrack? = null
    private var bufferedListenMs: Long = 0L

    private val initialQueue = listOf(
        LibraryTrack(
            id = "ref-tone-96",
            title = "1 kHz Reference Tone (-30 dBFS)",
            artist = "Reference Signal",
            album = "Hardware Verification Signal",
            codec = LocalCodec.FLAC,
            format = AudioFormat(sampleRate = 96_000, bitDepth = 24, channels = 2),
            durationMs = 3_200L,
            bitrateKbps = 4608,
            isReferenceTone = true,
        )
    )

    private val _uiState = MutableStateFlow(
        DazzitUiState(
            queue = initialQueue,
            homePlaylists = SmartAudioEngine.generateHomePlaylists(initialQueue),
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
        viewModelScope.launch {
            statsRepo.statsFlow.collect { stats ->
                _uiState.update { it.copy(dazzWazzItSummary = computeDazzWazzItSummary(stats)) }
            }
        }
    }

    override fun onCleared() {
        flushListeningBuffer()
        smartDjVoice.release()
        localEngine.stop()
        usbProbe.stop()
        super.onCleared()
    }

    // ---- Now Playing & Transport ----

    fun selectTrackAndPlay(track: LibraryTrack, recordInHistory: Boolean = true) {
        flushListeningBuffer()
        val prevState = _uiState.value
        val prevTrack = prevState.activeTrack
        if (prevTrack != null && prevTrack.id != track.id && recordInHistory) {
            playHistory.add(prevTrack)
            if (playHistory.size > 32) playHistory.removeAt(0)
        }

        localEngine.stop()
        val source = if (track.isReferenceTone) {
            TrackSource.LocalFile(path = "reference_tone_1khz.flac", codec = track.codec)
        } else {
            TrackSource.LocalFile(path = track.uri?.toString() ?: track.title, codec = track.codec)
        }
        val observedFacts = audioProbe.observeActiveOutputFacts(track.format)
        corePlayer.loadSource(source, track.format)
        corePlayer.reportOutputFacts(observedFacts)

        smartMemory = smartMemory.recordPlay(track)
        lastTrackedTrackId = track.id
        lastTrackedPosMs = 0L
        bufferedTrack = track
        bufferedListenMs = 0L
        val playHour = LocalTime.now().hour
        val playDate = LocalDate.now().toString()
        statsPersistScope.launch {
            statsRepo.recordPlayStart(track, playHour, playDate)
        }

        _uiState.update {
            it.copy(
                activeTrack = track,
                durationMs = track.durationMs,
                positionMs = 0L,
                outputFacts = observedFacts,
                outputStatus = corePlayer.currentStatus(),
                isMiniplayerVisible = true,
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
            statsPersistScope.launch {
                statsRepo.recordListeningDuration(track, track.durationMs, playDate)
            }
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
            val fadeIn = if (_uiState.value.settings.smartTransitions) 650L else 0L
            localEngine.playUri(
                uri = track.uri,
                fadeInMs = fadeIn,
                onPosition = { pos, dur ->
                    if (lastTrackedTrackId == track.id) {
                        val delta = pos - lastTrackedPosMs
                        lastTrackedPosMs = pos
                        if (delta in 1L..2_500L) {
                            bufferedListenMs += delta
                            if (bufferedListenMs >= 5_000L) {
                                flushListeningBuffer()
                            }
                        }
                    }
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
            state.copy(
                queue = updated,
                homePlaylists = SmartAudioEngine.generateHomePlaylists(updated),
            )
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
            val updated = added + state.queue.filterNot { it.id in existingIds }
            state.copy(
                queue = updated,
                homePlaylists = SmartAudioEngine.generateHomePlaylists(updated),
            )
        }
        if (_uiState.value.activeTrack == null && added.isNotEmpty()) {
            selectTrackAndPlay(added.first())
        }
    }

    fun playPlaylist(playlist: SmartPlaylist) {
        val first = playlist.tracks.firstOrNull() ?: return
        val remaining = playlist.tracks.drop(1)
        _uiState.update {
            it.copy(
                smartDjActive = false,
                smartDjChapterTitle = playlist.title,
                smartDjNote = playlist.subtitle,
                smartDjUpcoming = remaining,
                transientStatus = playlist.title,
            )
        }
        selectTrackAndPlay(first)
    }

    fun startSmartDj(seedTracks: List<LibraryTrack>? = null, moodPivotDelta: Int = 0) {
        val state = _uiState.value
        val pool = (seedTracks ?: state.queue).ifEmpty { state.queue }
        if (pool.isEmpty()) return

        smartDjMoodPivot += moodPivotDelta
        val djSet = SmartAudioEngine.buildSmartDjSet(
            pool = pool,
            currentTrack = state.activeTrack,
            memory = smartMemory,
            moodPivot = smartDjMoodPivot,
        )
        val lead = djSet.queue.firstOrNull() ?: return
        val upcoming = djSet.queue.drop(1)

        _uiState.update {
            it.copy(
                playbackMode = PlaybackMode.SMART_DJ,
                smartDjActive = true,
                smartDjChapterTitle = djSet.chapterTitle,
                smartDjNote = djSet.curatorNote,
                smartDjUpcoming = upcoming,
                transientStatus = "Smart DJ · ${djSet.chapterTitle}",
            )
        }

        selectTrackAndPlay(lead)
        maybeSpeakDjTransition(djSet.spokenCue)
    }

    fun pivotSmartDj() {
        startSmartDj(seedTracks = _uiState.value.queue, moodPivotDelta = 1)
    }

    fun togglePlayPause() {
        val state = _uiState.value
        val track = state.activeTrack
        if (track == null) {
            state.queue.firstOrNull()?.let { selectTrackAndPlay(it) }
            return
        }
        if (state.isPlaying) {
            flushListeningBuffer()
            localEngine.pause()
            smartDjVoice.stopSpeaking()
            localEngine.setDuckGain(1.0f)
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
                selectTrackAndPlay(track, recordInHistory = false)
            }
        }
    }

    fun skipNext() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return

        // Live skip learning: if skipped early in a non-reference track, penalize similar acoustic profiles
        val active = state.activeTrack
        if (active != null && state.durationMs > 25_000L && state.positionMs in 1_000L..18_000L) {
            smartMemory = smartMemory.recordEarlySkip(active, SmartAudioEngine.profileOf(active))
        }

        when (state.playbackMode) {
            PlaybackMode.SMART_DJ -> advanceSmartDj()
            PlaybackMode.SMART_SHUFFLE -> {
                val chosen = SmartAudioEngine.pickNextSmartShuffle(
                    queue = state.queue,
                    currentTrack = active,
                    memory = smartMemory,
                ) ?: return
                selectTrackAndPlay(chosen)
            }
            PlaybackMode.SHUFFLE -> {
                val chosen = SmartAudioEngine.pickNextSmartShuffle(
                    queue = state.queue,
                    currentTrack = active,
                    memory = smartMemory,
                    temperature = 0.65f,
                ) ?: return
                selectTrackAndPlay(chosen)
            }
            else -> {
                val upcoming = state.smartDjUpcoming
                if (upcoming.isNotEmpty() && !state.smartDjActive) {
                    val next = upcoming.first()
                    _uiState.update { it.copy(smartDjUpcoming = upcoming.drop(1)) }
                    selectTrackAndPlay(next)
                } else {
                    val currentIdx = state.queue.indexOfFirst { it.id == active?.id }
                    val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % state.queue.size
                    selectTrackAndPlay(state.queue[nextIdx])
                }
            }
        }
    }

    fun skipPrevious() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        if (state.positionMs > 3000L) {
            seekTo(0L)
            return
        }
        val prevFromHistory = playHistory.removeLastOrNull()
        if (prevFromHistory != null) {
            selectTrackAndPlay(prevFromHistory, recordInHistory = false)
            return
        }
        val currentIdx = state.queue.indexOfFirst { it.id == state.activeTrack?.id }
        val prevIdx = if (currentIdx <= 0) state.queue.lastIndex else currentIdx - 1
        selectTrackAndPlay(state.queue[prevIdx], recordInHistory = false)
    }

    fun shufflePlay() {
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        val chosen = SmartAudioEngine.pickNextSmartShuffle(
            queue = state.queue,
            currentTrack = state.activeTrack,
            memory = smartMemory,
        ) ?: return
        _uiState.update {
            it.copy(
                playbackMode = PlaybackMode.SMART_SHUFFLE,
                smartDjActive = false,
                transientStatus = "Smart Shuffle · ${chosen.title}",
            )
        }
        selectTrackAndPlay(chosen)
    }

    fun setTransientStatus(message: String?) {
        _uiState.update { it.copy(transientStatus = message) }
    }

    fun clearTransientStatus() {
        _uiState.update { it.copy(transientStatus = null) }
    }

    fun dismissMiniplayer() {
        _uiState.update { it.copy(isMiniplayerVisible = false) }
    }

    fun showMiniplayer() {
        _uiState.update { it.copy(isMiniplayerVisible = true) }
    }

    fun seekTo(positionMs: Long) {
        flushListeningBuffer()
        val clamped = positionMs.coerceIn(0L, _uiState.value.durationMs.coerceAtLeast(1L))
        lastTrackedPosMs = clamped
        localEngine.seekTo(clamped)
        _uiState.update { it.copy(positionMs = clamped) }
    }

    fun stopAndReset() {
        flushListeningBuffer()
        smartDjVoice.stopSpeaking()
        localEngine.setDuckGain(1.0f)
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
        val next = modes[(cur + direction + modes.size) % modes.size]
        if (next == PlaybackMode.SMART_DJ) {
            startSmartDj()
        } else {
            smartDjVoice.stopSpeaking()
            localEngine.setDuckGain(1.0f)
            _uiState.update {
                it.copy(
                    playbackMode = next,
                    smartDjActive = false,
                    transientStatus = "Mode: ${next.label}",
                )
            }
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

    fun setXmbDockIndex(index: Int) {
        _uiState.update { it.copy(xmbDockIndex = index) }
    }

    private fun advanceSmartDj() {
        val state = _uiState.value
        val remaining = state.smartDjUpcoming
        if (remaining.isNotEmpty()) {
            val nextTrack = remaining.first()
            _uiState.update {
                it.copy(
                    smartDjUpcoming = remaining.drop(1),
                    smartDjNote = "${state.smartDjChapterTitle ?: "Smart DJ"} · Playing ${nextTrack.title}",
                )
            }
            selectTrackAndPlay(nextTrack)
        } else {
            // Chapter finished -> spin up next curated Smart DJ chapter automatically!
            startSmartDj(seedTracks = state.queue, moodPivotDelta = 1)
        }
    }

    private fun maybeSpeakDjTransition(cue: String) {
        if (!_uiState.value.settings.smartDjVoice) return
        smartDjVoice.speakTransition(
            text = cue,
            onSpeechStart = { localEngine.setDuckGain(0.28f) },
            onSpeechDone = { localEngine.setDuckGain(1.0f) },
        )
    }

    private fun onTrackFinished() {
        flushListeningBuffer()
        val state = _uiState.value
        when (state.playbackMode) {
            PlaybackMode.REPEAT_ONE -> state.activeTrack?.let { selectTrackAndPlay(it, recordInHistory = false) }
            PlaybackMode.SMART_DJ -> advanceSmartDj()
            PlaybackMode.SMART_SHUFFLE -> {
                if (state.queue.size > 1) {
                    val chosen = SmartAudioEngine.pickNextSmartShuffle(
                        queue = state.queue,
                        currentTrack = state.activeTrack,
                        memory = smartMemory,
                    )
                    if (chosen != null) selectTrackAndPlay(chosen)
                } else {
                    _uiState.update { it.copy(isPlaying = false, playbackState = PlaybackState.Stopped) }
                }
            }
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
        viewModelScope.launch { settingsRepo.setLibraryTheme(theme) }
    }

    fun setDefaultLibraryStyle(style: DefaultLibraryStyle) {
        viewModelScope.launch { settingsRepo.setDefaultLibraryStyle(style) }
    }

    fun setSeekbarStyle(style: SeekbarStyle) {
        viewModelScope.launch { settingsRepo.setSeekbarStyle(style) }
    }

    fun setPlaySwipeUpAction(action: PlaySwipeAction) {
        viewModelScope.launch { settingsRepo.setPlaySwipeUpAction(action) }
    }

    fun setPlaySwipeDownAction(action: PlaySwipeAction) {
        viewModelScope.launch { settingsRepo.setPlaySwipeDownAction(action) }
    }

    fun setModeSwipeLeftAction(action: ModeSwipeAction) {
        viewModelScope.launch { settingsRepo.setModeSwipeLeftAction(action) }
    }

    fun setModeSwipeRightAction(action: ModeSwipeAction) {
        viewModelScope.launch { settingsRepo.setModeSwipeRightAction(action) }
    }

    fun setControlsFadeSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepo.setControlsFadeSeconds(seconds) }
    }

    fun setFadeSeekbar(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeSeekbar(enabled) }
    }

    fun setFadeBottomButtons(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeBottomButtons(enabled) }
    }

    fun setFadeTopButtons(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeTopButtons(enabled) }
    }

    fun setFadeActionDock(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeActionDock(enabled) }
    }

    fun setTextFadeSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepo.setTextFadeSeconds(seconds) }
    }

    fun setHudFadeSeconds(seconds: Int) {
        viewModelScope.launch { settingsRepo.setHudFadeSeconds(seconds) }
    }

    fun setFadeGhostOpacity(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeGhostOpacity(enabled) }
    }

    fun setShowRemainingTime(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShowRemainingTime(enabled) }
    }

    fun setShowArtworkWaveOverlay(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShowArtworkWaveOverlay(enabled) }
    }

    fun setPlayerNavButtonTarget(target: PlayerNavButtonTarget) {
        viewModelScope.launch { settingsRepo.setPlayerNavButtonTarget(target) }
    }

    fun setSmartTransitions(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSmartTransitions(enabled) }
    }

    fun setSmartDjVoice(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSmartDjVoice(enabled) }
    }

    fun setMergeListeningStats(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setMergeListeningStats(enabled) }
        _uiState.update {
            it.copy(transientStatus = if (enabled) "Merged Recap On" else "Recap Cards Split")
        }
    }

    fun setDarkTheme(dark: Boolean) {
        viewModelScope.launch { settingsRepo.setDarkTheme(dark) }
    }

    private fun flushListeningBuffer() {
        val track = bufferedTrack ?: return
        val delta = bufferedListenMs
        bufferedListenMs = 0L
        if (delta <= 0L) return
        val dateIso = LocalDate.now().toString()
        statsPersistScope.launch {
            statsRepo.recordListeningDuration(track, delta, dateIso)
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
