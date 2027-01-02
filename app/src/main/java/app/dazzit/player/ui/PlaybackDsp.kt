package app.dazzit.player.ui

import app.dazzit.player.core.DazzitCorePlayer
import app.dazzit.player.core.EasyEqCompressorMode
import app.dazzit.player.core.EasyEqPrefs
import app.dazzit.player.core.EasyEqRouteProfile
import app.dazzit.player.core.dsp.SoundDial
import app.dazzit.player.core.dsp.sourceBands
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.SPEAKER_OCTAVE_BANDS_HZ
import app.dazzit.player.core.SpeakerAutoEqEngine
import app.dazzit.player.core.dsp.CrossfeedLevel
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.ImpulseLibrary
import app.dazzit.player.core.dsp.Iso226LoudnessSettings
import app.dazzit.player.core.dsp.LookaheadLimiterSettings
import app.dazzit.player.core.dsp.PcmEffects
import app.dazzit.player.core.dsp.PureModeGate
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.ReplayGainEngine
import app.dazzit.player.core.dsp.ReplayGainMode
import app.dazzit.player.core.dsp.ReplayGainSettings
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.data.Iso226LoudnessPrefs
import app.dazzit.player.data.LookaheadLimiterPrefs
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.LocalAudioEngine
import app.dazzit.player.hardware.PcmReceiverOutput
import kotlin.math.abs
import kotlin.math.log10

/** What should be heard now. Pure Mode silences every effect here and leaves the saved settings alone. */
internal fun UserSettings.audible(): UserSettings = if (pureMode) withoutEffects() else this

internal fun UserSettings.withoutEffects(): UserSettings = copy(
    graphicEqEnabled = false,
    toneEnabled = false,
    channelBalance = 0f,
    ditherMode = DitherMode.OFF,
    ditherSettings = DitherSettings(),
    tuning432 = Tuning432Settings(),
    tubeAmp = TubeAmpSettings(),
    r2rDac = R2rDacSettings(),
    replayGainMode = ReplayGainMode.OFF.name,
    crossfeed = CrossfeedLevel.OFF,
    headphoneRooms = app.dazzit.player.core.dsp.HeadphoneRooms(),
    impulseEnabled = false,
)

internal fun DazzitUiState.audible(): DazzitUiState = when {
    eqAudition != null -> copy(eqEnabled = true, eqPreset = eqAudition, settings = settings.withoutEffects())
    settings.pureMode -> copy(eqEnabled = false, settings = settings.audible())
    else -> this
}

internal fun UserSettings.replayGainProfile() = ReplayGainSettings(
    mode = if (pureMode) ReplayGainMode.OFF else ReplayGainMode.fromStoredName(replayGainMode),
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
    private val impulses: ImpulseLibrary,
) {
    fun apply(state: DazzitUiState, saved: UserSettings, track: LibraryTrack?) {
        // A listening test compares two EQs, so nothing else may change the sound.
        PureModeGate.setActive(saved.pureMode && state.eqAudition == null)
        val pure = saved.pureMode || state.eqAudition != null
        val settings = if (pure) saved.withoutEffects() else saved
        val st = when {
            state.eqAudition != null -> state.copy(eqEnabled = true, eqPreset = state.eqAudition)
            pure -> state.copy(eqEnabled = false)
            else -> state
        }
        val easy = EasyEqPrefs.state.value.activeProfile.let { if (pure) EasyEqRouteProfile() else it }
        val speaker = SpeakerAutoEqEngine.state.value.let { if (pure) it.copy(speakerProfileEnabled = false) else it }
        val vol01 = st.volume.coerceIn(0f, 1f)
        val attenuationDb = when {
            vol01 >= 0.995f -> 0f
            vol01 <= 0.001f -> -48f
            else -> (20.0 * log10(vol01.toDouble())).toFloat().coerceAtLeast(-48f)
        }
        val isoLoudness = if (pure) Iso226LoudnessSettings() else Iso226LoudnessPrefs.state.value.copy(attenuationDb = attenuationDb)
        val limiter = if (pure) LookaheadLimiterSettings() else LookaheadLimiterPrefs.state.value
        val local = st.dspExtras(settings, track).copy(
            iso226Loudness = isoLoudness,
            lookaheadLimiter = limiter,
        )
        val extras = if (track?.id?.startsWith("peer:") == true)
            local.copy(replayGain = ReplayGainSettings()) else local
        val gain = extras.replayGain.trackGain(track, st.playbackMode)
        PcmEffects.globalChannelBalance = settings.channelBalance.coerceIn(-1f, 1f)
        PcmEffects.globalCompressorMode = if (easy.enabled) easy.compressorMode else EasyEqCompressorMode.OFF
        PcmEffects.globalOutputLimiter = (easy.enabled && easy.outputLimiter) || speaker.speakerProfileEnabled
        PcmEffects.globalDazzmosphere = extras.dazzmosphere
        PcmEffects.globalDazzhhh = extras.dazzhhh
        PcmEffects.globalCrossfeed = extras.crossfeed
        PcmEffects.globalImpulse = if (extras.impulseActive) impulses.find(settings.impulseName) else null
        PcmEffects.globalIso226Loudness = isoLoudness
        PcmEffects.globalLookaheadLimiter = limiter
        val baseComposed = DspChainComposer.composeEffectivePreset(st.eqEnabled, st.eqPreset, extras)
        val composed = composeOutputEq(baseComposed, easy, speaker, SoundDial.rate(track?.format?.sampleRate))
        corePlayer.setEq(composed)
        corePlayer.setDitherActive(DspChainComposer.nonEqActive(extras) || PcmEffects.anyGlobalActive())
        localEngine.setEqPreset(composed)
        localEngine.setDitherSettings(settings.ditherSettings)
        localEngine.setTuning432(extras.tuning432)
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
            tuning432 = extras.tuning432,
            tubeAmp = settings.tubeAmp,
            r2rDac = settings.r2rDac,
        )
    }
}

internal fun DazzitUiState.soundDialActive() = !settings.pureMode && eqAudition == null &&
    EasyEqPrefs.state.value.activeProfile.dialActive

internal fun composeOutputEq(
    baseComposed: app.dazzit.player.core.PeqPreset?,
    easy: EasyEqRouteProfile,
    speaker: app.dazzit.player.core.SpeakerEqProfileState,
    rate: Int,
): app.dazzit.player.core.PeqPreset? {
    val overlayBands = buildList<PeqBand> {
        if (speaker.speakerProfileEnabled) {
            speaker.speakerPeqBands.forEach { b ->
                if (abs(b.gainDb) >= 0.05f) {
                    add(PeqBand(true, FilterKind.PEAKING, b.freqHz, b.gainDb, b.q))
                }
            }
            speaker.speakerGeqBands.forEachIndexed { idx, gain ->
                val freq = SPEAKER_OCTAVE_BANDS_HZ.getOrNull(idx) ?: return@forEachIndexed
                if (abs(gain) >= 0.05f) {
                    add(PeqBand(true, FilterKind.PEAKING, freq, gain, 1.414f))
                }
            }
        }
    }
    val legacy = easy.sourceBands(rate)
    val limiterOn = easy.outputLimiter || speaker.speakerProfileEnabled
    val bed = DspChainComposer.mergeOverlayBands(
        base = baseComposed,
        extraBands = overlayBands + legacy,
        applyLimiterHeadroom = limiterOn,
        label = if (speaker.speakerProfileEnabled) "Speaker EQ" else "EasyEQ",
    )
    val shared = if (bed?.dualChannel == true && legacy.isNotEmpty()) bed.copy(easyEqTail = legacy.size) else bed
    return SoundDial.apply(shared, easy, rate)
}
