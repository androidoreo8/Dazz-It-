package app.dazzit.player.ui

import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.ReplayGainEngine
import app.dazzit.player.core.dsp.ReplayGainMode
import app.dazzit.player.core.dsp.ReplayGainSettings
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.PcmReceiverOutput

internal fun UserSettings.replayGainProfile() = ReplayGainSettings(
    mode = ReplayGainMode.fromStoredName(replayGainMode),
    preampDb = replayGainPreampDb,
    fallbackGainDb = replayGainFallbackDb,
    preventClipping = replayGainPreventClipping,
)

internal fun ReplayGainSettings.trackGain(track: LibraryTrack?, mode: PlaybackMode): Float? {
    if (!isActive()) return null
    return ReplayGainEngine.resolveGainDb(
        settings = this,
        trackGainDb = track?.replayGainTrackDb,
        trackPeak = track?.replayGainTrackPeak,
        albumGainDb = track?.replayGainAlbumDb,
        albumPeak = track?.replayGainAlbumPeak,
        isShuffled = mode == PlaybackMode.SHUFFLE || mode == PlaybackMode.SMART_SHUFFLE,
    )
}

/** One settings snapshot feeds local and receiver engines. PCM peers have no ReplayGain tags. */
internal class PlaybackDsp(
    private val corePlayer: DazzitCorePlayer,
    private val localEngine: LocalAudioEngine,
    private val pcmReceiverOutput: PcmReceiverOutput,
) {
    fun apply(st: DazzitUiState, settings: UserSettings, track: LibraryTrack?) {
        val local = st.dspExtras(settings)
        val extras = if (track?.id?.startsWith("peer:") == true)
            local.copy(replayGain = ReplayGainSettings()) else local
        val gain = extras.replayGain.trackGain(track, st.playbackMode)
        val balanceActive = kotlin.math.abs(settings.channelBalance) > 0.005f
        app.dazzit.player.core.dsp.PcmEffects.globalChannelBalance = settings.channelBalance.coerceIn(-1f, 1f)
        val composed = DspChainComposer.composeEffectivePreset(st.eqEnabled, st.eqPreset, extras)
        corePlayer.setEq(composed)
        corePlayer.setDitherActive(DspChainComposer.nonEqActive(extras) || balanceActive)
        localEngine.setEqPreset(composed)
        localEngine.setDitherSettings(settings.ditherSettings)
        localEngine.setTuning432(settings.tuning432)
        localEngine.setTubeAmp(settings.tubeAmp)
        localEngine.setR2rDac(settings.r2rDac)
        localEngine.setReplayGain(enabled = gain != null, gainDb = gain ?: 0f)
        localEngine.setGaplessEnabled(settings.gaplessPlaybackEnabled)
        pcmReceiverOutput.updateSettings(
            tierABitPerfectEnabled = settings.tierABitPerfectEnabled,
            tierBUsbExclusiveEnabled = settings.tierBUsbExclusiveEnabled,
            usbTakeoverEnabled = st.usbTakeoverEnabled,
            eqPreset = composed,
            ditherMode = settings.ditherMode,
            ditherSettings = settings.ditherSettings,
            tuning432 = settings.tuning432,
            tubeAmp = settings.tubeAmp,
            r2rDac = settings.r2rDac,
        )
    }
}
