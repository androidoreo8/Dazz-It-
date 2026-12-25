package app.dazzit.player.ui

import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.EasyEqPrefs
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.SPEAKER_OCTAVE_BANDS_HZ
import app.dazzit.player.core.SpeakerAutoEqEngine
import app.dazzit.player.core.dsp.DspChainComposer
import kotlin.math.abs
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
        val baseComposed = DspChainComposer.composeEffectivePreset(st.eqEnabled, st.eqPreset, extras)
        val overlayBands = buildList<PeqBand> {
            val easy = EasyEqPrefs.state.value.activeProfile
            if (easy.enabled) {
                if (abs(easy.bassDepth) > 0.01f) {
                    add(PeqBand(true, FilterKind.LOW_SHELF, 90f, easy.bassDepth * 7.5f, 0.707f))
                }
                if (abs(easy.clarityAir) > 0.01f) {
                    add(PeqBand(true, FilterKind.PEAKING, 2800f, easy.clarityAir * 4.5f, 1.0f))
                    add(PeqBand(true, FilterKind.HIGH_SHELF, 9500f, easy.clarityAir * 3.5f, 0.707f))
                }
                if (abs(easy.roomWidth) > 0.01f) {
                    add(PeqBand(true, FilterKind.PEAKING, 420f, -1.2f * easy.roomWidth, 1.1f))
                    add(PeqBand(true, FilterKind.HIGH_SHELF, 11000f, 2.5f * easy.roomWidth, 0.707f))
                }
                if (abs(easy.loudnessComfort) > 0.01f) {
                    add(PeqBand(true, FilterKind.LOW_SHELF, 70f, 3.5f * easy.loudnessComfort, 0.707f))
                    add(PeqBand(true, FilterKind.HIGH_SHELF, 10000f, 2.0f * easy.loudnessComfort, 0.707f))
                }
                if (easy.loudnessLevelingAgc) {
                    // Gentle loudness-leveling vocal presence & peak-taming contour.
                    add(PeqBand(true, FilterKind.PEAKING, 1800f, 1.5f, 0.9f))
                    add(PeqBand(true, FilterKind.HIGH_SHELF, 12000f, -1.0f, 0.707f))
                }
                when (easy.compressorMode) {
                    app.dazzit.player.core.EasyEqCompressorMode.OFF -> Unit
                    app.dazzit.player.core.EasyEqCompressorMode.LIGHT -> {
                        add(PeqBand(true, FilterKind.LOW_SHELF, 110f, 1.8f, 0.707f))
                        add(PeqBand(true, FilterKind.HIGH_SHELF, 9000f, -0.8f, 0.707f))
                    }
                    app.dazzit.player.core.EasyEqCompressorMode.NIGHT -> {
                        add(PeqBand(true, FilterKind.LOW_SHELF, 85f, -2.5f, 0.707f))
                        add(PeqBand(true, FilterKind.PEAKING, 2400f, 2.5f, 0.9f))
                        add(PeqBand(true, FilterKind.HIGH_SHELF, 8000f, -2.0f, 0.707f))
                    }
                }
            }
            val spk = SpeakerAutoEqEngine.state.value
            if (spk.speakerProfileEnabled) {
                spk.speakerPeqBands.forEach { b ->
                    if (abs(b.gainDb) >= 0.05f) {
                        add(PeqBand(true, FilterKind.PEAKING, b.freqHz, b.gainDb, b.q))
                    }
                }
                spk.speakerGeqBands.forEachIndexed { idx, gain ->
                    val freq = SPEAKER_OCTAVE_BANDS_HZ.getOrNull(idx) ?: return@forEachIndexed
                    if (abs(gain) >= 0.05f) {
                        add(PeqBand(true, FilterKind.PEAKING, freq, gain, 1.414f))
                    }
                }
            }
        }
        val limiterOn = EasyEqPrefs.state.value.activeProfile.outputLimiter ||
            SpeakerAutoEqEngine.state.value.speakerProfileEnabled
        val composed = DspChainComposer.mergeOverlayBands(
            base = baseComposed,
            extraBands = overlayBands,
            applyLimiterHeadroom = limiterOn,
            label = if (SpeakerAutoEqEngine.state.value.speakerProfileEnabled) "Speaker EQ" else "EasyEQ",
        )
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
