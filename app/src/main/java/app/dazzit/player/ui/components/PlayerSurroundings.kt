package app.dazzit.player.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import app.dazzit.player.data.WoodFinishConfig
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.LocalCardTransparency
import app.dazzit.player.ui.hig.LocalGlassTransparency
import app.dazzit.player.ui.hig.LocalLiquidGlassEnabled
import app.dazzit.player.ui.hig.LocalSurfaceFinish
import app.dazzit.player.ui.hig.LocalWoodFinish
import app.dazzit.player.ui.screens.LocalAudioTools

/** Everything a player reads from its surroundings. The app and the lock screen both use this. */
@Composable
internal fun ProvidePlayerSurroundings(
    uiState: DazzitUiState,
    vm: DazzitViewModel,
    content: @Composable () -> Unit,
) {
    val settings = uiState.settings
    CompositionLocalProvider(
        LocalLyricTranslation provides rememberLyricTranslation(
            uiState.activeLyrics,
            settings.translateLyrics && (uiState.showLyrics || settings.showBottomLyricsCaption),
            settings.lyricLanguage,
        ),
        LocalTranslationOnTop provides (settings.translateLyrics && settings.translationOnTop),
        app.dazzit.player.ui.screens.LocalPlayerDockScale provides settings.playerDockButtonScale,
        LocalAudioTools provides vm,
        LocalVideoLight provides remember { VideoLight() },
        LocalRatingWindow provides rememberRatingWindow(uiState.activeTrack, vm),
        LocalInterfaceSound provides remember(vm) { vm::playInterfaceSound },
        LocalDeepPerformanceMode provides settings.deepPerformanceMode,
        LocalSurfaceFinish provides settings.surfaceFinish,
        LocalWoodFinish provides WoodFinishConfig(
            species = settings.woodSpecies,
            grain = settings.woodGrain,
            tint = settings.woodTint,
        ),
        LocalLiquidGlassEnabled provides settings.liquidGlassEnabled,
        LocalGlassTransparency provides settings.glassTransparency,
        LocalWaveStrength provides if (settings.showArtworkWaveOverlay) settings.waveStrength else 0f,
        LocalWavesFollowMusic provides (settings.wavesFollowMusic && uiState.isPlaying),
        LocalCardTransparency provides settings.cardTransparency,
        LocalQualityUpgradeStatus provides uiState.qualityUpgradeStatus,
        LocalPidazzItTrigger provides vm::triggerPidazzIt,
        content = content,
    )
}
