package app.dazzit.player.ui

import android.net.Uri
import app.dazzit.player.data.effectForSelection
import androidx.lifecycle.viewModelScope
import app.dazzit.player.data.LyricsBehaviorConfig
import app.dazzit.player.data.LyricsProvidersConfig
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.data.PerTrackLyricOffsetStore
import app.dazzit.player.data.UiSoundOutputChannel
import app.dazzit.player.data.UiSoundPreset
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.hardware.UiSoundEngine
import app.dazzit.player.sound.InterfaceSound
import app.dazzit.player.sound.blocksUiSounds
import app.dazzit.player.sound.interfaceSoundAllowed
import app.dazzit.player.sound.interfaceSoundsBlockedByOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DazzitViewModel.setTranslationOnTopImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(translationOnTop = enabled)) }
    viewModelScope.launch { settingsStore.setTranslationOnTop(enabled) }
}

internal fun DazzitViewModel.setLyricTranslationImpl(enabled: Boolean, language: String) {
    _uiState.update { it.copy(settings = it.settings.copy(translateLyrics = enabled, lyricLanguage = language)) }
    viewModelScope.launch { settingsStore.setLyricTranslation(enabled, language) }
}

internal fun DazzitViewModel.setAutoRomanizeLyricsImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(autoRomanizeLyrics = enabled)) }
    viewModelScope.launch { settingsStore.setAutoRomanizeLyrics(enabled) }
}

internal fun DazzitViewModel.uiSoundsBlocked(state: DazzitUiState = _uiState.value) = interfaceSoundsBlockedByOutput(
    state = state,
    casting = castDelegate.isInitialized() && (cast.active || cast.state.value.blocksUiSounds()),
    peerSession = outgoing.get() != null || dacItRx.get() != null ||
        (widditDelegate.isInitialized() && widditController.state.value.room != null),
    dapDirect = app.dazzit.player.hardware.DapDirectOutput.loadConfig(getApplication()).enabled,
    usbConnected = connectedDac != null || approvedDac != null,
)

internal fun DazzitViewModel.setInterfaceSoundsEnabledImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(interfaceSoundsEnabled = enabled)) }
    viewModelScope.launch { settingsStore.setInterfaceSoundsEnabled(enabled) }
}

internal fun DazzitViewModel.interfaceSoundSettings(): app.dazzit.player.data.UserSettings? {
    val state = _uiState.value
    if (state.settings.uiSoundVolume <= 0f || !interfaceSoundAllowed(state) { uiSoundsBlocked(state) }) return null
    if (!interfaceSoundLimiter.tryAcquire(android.os.SystemClock.elapsedRealtime())) return null
    return state.settings
}

/** Dazz Draw has its own switch, like the music game. It still stays silent on an exact or exclusive output. */
internal fun DazzitViewModel.drawSoundVolume(): Float? {
    val state = _uiState.value
    if (uiSoundsBlocked(state)) return null
    val volume = state.settings.uiSoundVolume.coerceIn(0f, 1f)
    return if (state.isPlaying) volume * .7f else volume
}

internal fun DazzitViewModel.playInterfaceSoundImpl(sound: InterfaceSound) {
    val settings = interfaceSoundSettings() ?: return
    UiSoundEngine.playPlayerSfx(
        context = getApplication(),
        sfx = PlayerUiSfx.UI_TICK,
        enabled = true,
        channel = settings.libraryUiSoundChannel,
        volume = settings.uiSoundVolume * 0.25f,
        rate = sound.rate,
    )
}

internal fun DazzitViewModel.playUiNavigationTickImpl() {
    val s = _uiState.value.settings
    if (!s.libraryUiSoundsEnabled || uiSoundsBlocked()) return
    UiSoundEngine.playScrollTick(
        context = getApplication(),
        enabled = s.libraryUiSoundsEnabled,
        preset = s.uiSoundPreset,
        volume = s.uiSoundVolume,
        isMusicPlaying = _uiState.value.isPlaying,
        muteWhilePlaying = s.muteUiSoundsWhilePlaying,
        channel = s.libraryUiSoundChannel,
    )
}

internal fun DazzitViewModel.playPlayerUiSfxImpl(sfx: PlayerUiSfx) {
    val s = _uiState.value.settings
    if (!s.playerUiSoundsEnabled || uiSoundsBlocked()) return
    UiSoundEngine.playPlayerSfx(
        context = getApplication(),
        sfx = sfx,
        enabled = UiSoundEngine.shouldPlayPlayerUiSfxForStyle(s, sfx),
        channel = s.playerUiSoundChannel,
        volume = s.uiSoundVolume,
    )
}

internal fun DazzitViewModel.setUiSoundsEnabledImpl(enabled: Boolean) {
    setLibraryUiSoundsEnabled(enabled)
}

internal fun DazzitViewModel.setLibraryUiSoundsEnabledImpl(enabled: Boolean) {
    _uiState.update {
        it.copy(
            settings = it.settings.copy(
                uiSoundsEnabled = enabled,
                libraryUiSoundsEnabled = enabled,
            ),
        )
    }
    viewModelScope.launch { settingsStore.setLibraryUiSoundsEnabled(enabled) }
}

internal fun DazzitViewModel.setLibraryUiSoundChannelImpl(channel: UiSoundOutputChannel) {
    _uiState.update {
        it.copy(settings = it.settings.copy(libraryUiSoundChannel = channel))
    }
    viewModelScope.launch { settingsStore.setLibraryUiSoundChannel(channel) }
    if (uiSoundsBlocked()) return
    UiSoundEngine.previewPreset(
        context = getApplication(),
        preset = _uiState.value.settings.uiSoundPreset,
        volume = _uiState.value.settings.uiSoundVolume,
        channel = channel,
    )
}

internal fun DazzitViewModel.setPlayerUiSoundsEnabledImpl(enabled: Boolean) {
    _uiState.update {
        it.copy(settings = it.settings.copy(playerUiSoundsEnabled = enabled))
    }
    viewModelScope.launch { settingsStore.setPlayerUiSoundsEnabled(enabled) }
    if (enabled && !uiSoundsBlocked()) {
        UiSoundEngine.playPlayerSfx(
            context = getApplication(),
            sfx = PlayerUiSfx.UI_TICK,
            enabled = true,
            channel = _uiState.value.settings.playerUiSoundChannel,
            volume = _uiState.value.settings.uiSoundVolume,
        )
    }
}

internal fun DazzitViewModel.setPlayerUiSoundChannelImpl(channel: UiSoundOutputChannel) {
    _uiState.update {
        it.copy(settings = it.settings.copy(playerUiSoundChannel = channel))
    }
    viewModelScope.launch { settingsStore.setPlayerUiSoundChannel(channel) }
    if (uiSoundsBlocked()) return
    UiSoundEngine.playPlayerSfx(
        context = getApplication(),
        sfx = PlayerUiSfx.UI_TICK,
        enabled = _uiState.value.settings.playerUiSoundsEnabled,
        channel = channel,
        volume = _uiState.value.settings.uiSoundVolume,
    )
}

internal fun DazzitViewModel.setUiSoundPresetImpl(preset: UiSoundPreset) {
    viewModelScope.launch { settingsStore.setUiSoundPreset(preset) }
    if (uiSoundsBlocked()) return
    UiSoundEngine.previewPreset(
        context = getApplication(),
        preset = preset,
        volume = _uiState.value.settings.uiSoundVolume,
        channel = _uiState.value.settings.libraryUiSoundChannel,
    )
}

internal fun DazzitViewModel.importCustomUiSoundImpl(uri: Uri) {
    takePersistablePermission(uri)
    viewModelScope.launch {
        val label = UiSoundEngine.importCustomSound(getApplication(), uri)
        if (label != null) {
            settingsStore.setCustomUiSoundName(label)
            settingsStore.setUiSoundPreset(UiSoundPreset.CUSTOM)
            settingsStore.setLibraryUiSoundsEnabled(true)
            if (!uiSoundsBlocked()) UiSoundEngine.previewPreset(
                context = getApplication(),
                preset = UiSoundPreset.CUSTOM,
                volume = _uiState.value.settings.uiSoundVolume,
                channel = _uiState.value.settings.libraryUiSoundChannel,
            )
            _uiState.update { it.copy(statusEvent = statusMessage("Loaded: $label")) }
        } else {
            _uiState.update { it.copy(statusEvent = statusMessage("Could not load sound")) }
        }
    }
}

internal fun DazzitViewModel.setOnlineLyricsEnabledImpl(enabled: Boolean) {
    viewModelScope.launch {
        settingsStore.setOnlineLyricsEnabled(enabled)
        _uiState.value.activeTrack?.let { resolveLyricsForTrack(it) }
    }
}

internal fun DazzitViewModel.setLyricsProvidersImpl(config: LyricsProvidersConfig) {
    val norm = config.normalized()
    _uiState.update { it.copy(settings = it.settings.copy(lyricsProviders = norm)) }
    viewModelScope.launch {
        settingsStore.setLyricsProviders(norm)
    }
}

internal fun DazzitViewModel.moveLyricProviderImpl(id: String, delta: Int) {
    setLyricsProviders(_uiState.value.settings.lyricsProviders.moveProvider(id, delta))
}

internal fun DazzitViewModel.toggleLyricProviderImpl(id: String, enabled: Boolean) {
    setLyricsProviders(_uiState.value.settings.lyricsProviders.withProviderEnabled(id, enabled))
}

internal fun DazzitViewModel.addCustomLyricProviderImpl(name: String, rawUrl: String) : Boolean {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("https://", ignoreCase = true) && !trimmed.startsWith("http://", ignoreCase = true)) {
        return false
    }
    val next = _uiState.value.settings.lyricsProviders.addCustomProvider(name, trimmed)
    setLyricsProviders(next)
    setTransientStatus("Added lyric provider")
    return true
}

internal fun DazzitViewModel.removeCustomLyricProviderImpl(id: String) {
    setLyricsProviders(_uiState.value.settings.lyricsProviders.removeCustomProvider(id))
}

internal fun DazzitViewModel.setLyricsWindowStyleImpl(style: LyricsWindowStyle) {
    // An explicit layout choice must supersede a previously selected standalone stage.
    val settings = _uiState.value.settings
    val effect = style.effectForSelection(settings.lyricsAnimationStyle)
    val behavior = settings.lyricsBehavior.copy(
        singleLineOnly = false, wordSweepEnabled = false,
        mode = if (settings.lyricsBehavior.mode == app.dazzit.player.data.LyricsBehaviorMode.WORD_SWEEP)
            app.dazzit.player.data.LyricsBehaviorMode.LINE_SCROLL else settings.lyricsBehavior.mode,
    )
    _uiState.update { it.copy(settings = it.settings.copy(
        lyricsWindowStyle = style, lyricsAnimationStyle = effect, lyricsBehavior = behavior,
    )) }
    viewModelScope.launch {
        settingsStore.setLyricsWindowStyle(style, effect, behavior)
    }
}

internal fun DazzitViewModel.setLyricsBehaviorImpl(behavior: LyricsBehaviorConfig) {
    _uiState.update { it.copy(settings = it.settings.copy(lyricsBehavior = behavior)) }
    viewModelScope.launch { settingsStore.setLyricsBehavior(behavior) }
}

internal fun DazzitViewModel.setLyricsOffsetMsImpl(offsetMs: Int) {
    val clamped = offsetMs.coerceIn(-5_000, 5_000)
    _uiState.update { it.copy(settings = it.settings.copy(lyricsOffsetMs = clamped)) }
    viewModelScope.launch { settingsStore.setLyricsOffsetMs(clamped) }
}

internal fun DazzitViewModel.setLockscreenPlayerImpl(enabled: Boolean) {
    _uiState.update { it.copy(settings = it.settings.copy(lockscreenPlayer = enabled)) }
    viewModelScope.launch { settingsStore.setLockscreenPlayer(enabled) }
}

internal fun DazzitViewModel.setActiveTrackLyricsOffsetMsImpl(offsetMs: Int) {
    val track = _uiState.value.activeTrack ?: return
    val uri = track.uri?.toString()
    val next = if (offsetMs == 0) {
        perTrackLyricOffsets.reset(track.id, uri)
        0
    } else {
        perTrackLyricOffsets.setOffsetMs(track.id, uri, offsetMs)
    }
    val key = PerTrackLyricOffsetStore.trackKey(track.id, uri)
    if (key.isNotEmpty()) {
        lyricOffsetPrefs.edit().apply { if (next == 0) remove(key) else putInt(key, next) }.apply()
    }
    _uiState.update { it.copy(activeTrackLyricsOffsetMs = next) }
}

internal fun DazzitViewModel.clearLyricsCacheImpl() {
    viewModelScope.launch(Dispatchers.IO) {
        LyricsResolver.clearOnlineCache(getApplication())
        _uiState.update { it.copy(statusEvent = statusMessage("Lyrics cache cleared")) }
    }
}
