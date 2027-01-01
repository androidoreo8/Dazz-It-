package app.dazzit.player.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dazzit.player.data.AppThemeStyle
import app.dazzit.player.data.ArcLibraryConfig
import app.dazzit.player.data.CardDeckConfig
import app.dazzit.player.data.ClusterConfig
import app.dazzit.player.data.CoverFlowConfig
import app.dazzit.player.data.DefaultLibraryStyle
import app.dazzit.player.data.DoorFlipConfig
import app.dazzit.player.data.HomeFeedMode
import app.dazzit.player.data.LibraryScrollMode
import app.dazzit.player.data.LibraryTheme
import app.dazzit.player.data.LyricsAnimationStyle
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.data.RescanIntervalUnit
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.Wall3DConfig
import kotlinx.coroutines.launch

/** Settings commands with no playback side effects. Shares the player's lifecycle. */
abstract class PlayerSettingsModel(application: Application) : AndroidViewModel(application) {
    protected val settingsRepo = SettingsRepository(application)

    fun setStemAnyTime(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setStemAnyTime(enabled) }
    }

    fun setAutoSwitchEqByDevice(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoSwitchEqByDevice(enabled) }
    }

    open fun setTierABitPerfectEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setTierABitPerfectEnabled(enabled) }
    }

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

    fun setQueueSwipeUpAction(action: app.dazzit.player.data.QueueSwipeAction) {
        viewModelScope.launch { settingsRepo.setQueueSwipeUpAction(action) }
    }

    fun setQueueSwipeDownAction(action: app.dazzit.player.data.QueueSwipeAction) {
        viewModelScope.launch { settingsRepo.setQueueSwipeDownAction(action) }
    }

    fun setQueueSwipeLeftAction(action: app.dazzit.player.data.QueueSwipeAction) {
        viewModelScope.launch { settingsRepo.setQueueSwipeLeftAction(action) }
    }

    fun setQueueSwipeRightAction(action: app.dazzit.player.data.QueueSwipeAction) {
        viewModelScope.launch { settingsRepo.setQueueSwipeRightAction(action) }
    }

    fun setShuffleTapAction(action: app.dazzit.player.data.TransportTapAction) {
        viewModelScope.launch { settingsRepo.setShuffleTapAction(action) }
    }

    fun setQueueTapAction(action: app.dazzit.player.data.TransportTapAction) {
        viewModelScope.launch { settingsRepo.setQueueTapAction(action) }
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

    fun setHintHighlights(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setHintHighlights(enabled) }
    }

    fun setFadeGhostOpacity(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFadeGhostOpacity(enabled) }
    }

    fun setShowPlaybackNotes(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShowPlaybackNotes(enabled) }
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

    fun setAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAnimationsEnabled(enabled) }
    }

    fun setAnimationSpeed(speed: Float) {
        viewModelScope.launch { settingsRepo.setAnimationSpeed(speed) }
    }

    fun setHideStatusBar(hidden: Boolean) {
        viewModelScope.launch { settingsRepo.setHideStatusBar(hidden) }
    }

    fun setBatteryBarIndicatorEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setBatteryBarIndicatorEnabled(enabled) }
    }

    fun setLocalRecentlyAddedLimit(limit: Int) {
        viewModelScope.launch { settingsRepo.setLocalRecentlyAddedLimit(limit) }
    }

    fun setStreamingRecentlyAddedLimit(limit: Int) {
        viewModelScope.launch { settingsRepo.setStreamingRecentlyAddedLimit(limit) }
    }

    fun setLibraryScrollMode(mode: LibraryScrollMode) {
        viewModelScope.launch { settingsRepo.setLibraryScrollMode(mode) }
    }

    fun setAutoPlayOnLibrarySelect(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setAutoPlayOnLibrarySelect(enabled) }
    }

    fun setFirstTapInstaPlay(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setFirstTapInstaPlay(enabled) }
    }

    open fun setHomeFeedMode(mode: HomeFeedMode) {
        viewModelScope.launch { settingsRepo.setHomeFeedMode(mode) }
    }

    fun setRescanInterval(value: Int, unit: RescanIntervalUnit) {
        viewModelScope.launch { settingsRepo.setRescanInterval(value, unit) }
    }

    fun setSmartTransitions(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSmartTransitions(enabled) }
    }

    fun setSmartDjVoice(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setSmartDjVoice(enabled) }
    }

    fun setDarkTheme(dark: Boolean) {
        viewModelScope.launch { settingsRepo.setDarkTheme(dark) }
    }

    fun setArcConfig(config: ArcLibraryConfig) {
        viewModelScope.launch { settingsRepo.setArcConfig(config) }
    }

    fun setCardDeckConfig(config: CardDeckConfig) {
        viewModelScope.launch { settingsRepo.setCardDeckConfig(config) }
    }

    fun setClusterConfig(config: ClusterConfig) {
        viewModelScope.launch { settingsRepo.setClusterConfig(config) }
    }

    fun setDoorFlipConfig(config: DoorFlipConfig) {
        viewModelScope.launch { settingsRepo.setDoorFlipConfig(config) }
    }

    fun setWall3DConfig(config: Wall3DConfig) {
        viewModelScope.launch { settingsRepo.setWall3DConfig(config) }
    }

    fun setCoverFlowConfig(config: CoverFlowConfig) {
        viewModelScope.launch { settingsRepo.setCoverFlowConfig(config) }
    }

    fun setUiSoundVolume(volume: Float) {
        viewModelScope.launch { settingsRepo.setUiSoundVolume(volume) }
    }

    fun setMuteUiSoundsWhilePlaying(muted: Boolean) {
        viewModelScope.launch { settingsRepo.setMuteUiSoundsWhilePlaying(muted) }
    }

    fun setShowBottomLyricsCaption(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setShowBottomLyricsCaption(enabled) }
    }

    fun setLyricsCanvasBackdrop(enabled: Boolean) {
        viewModelScope.launch { settingsRepo.setLyricsCanvasBackdrop(enabled) }
    }

    fun setAppThemeStyle(style: AppThemeStyle) {
        viewModelScope.launch { settingsRepo.setAppThemeStyle(style) }
    }

    fun setLyricsAnimationStyle(style: LyricsAnimationStyle) {
        viewModelScope.launch { settingsRepo.setLyricsAnimationStyle(style) }
    }

    fun setLyricsFontScale(scale: Float) {
        viewModelScope.launch { settingsRepo.setLyricsFontScale(scale) }
    }

    fun setLyricsCenterAligned(centered: Boolean) {
        viewModelScope.launch { settingsRepo.setLyricsCenterAligned(centered) }
    }
}
