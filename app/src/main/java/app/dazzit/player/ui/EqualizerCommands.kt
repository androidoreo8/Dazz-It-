package app.dazzit.player.ui

import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.DspToneAndGraphicState
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class EqualizerCommands(
    private val _uiState: MutableStateFlow<DazzitUiState>,
    private val viewModelScope: CoroutineScope,
    private val settingsRepo: SettingsRepository,
    private val syncDspChain: () -> Unit,
    private val syncMediaSession: (Boolean) -> Unit,
) {
    fun toggleEqEnabled(enabled: Boolean) {
        _uiState.update { st ->
            st.copy(
                eqEnabled = enabled,
                settings = if (enabled) st.settings.copy(graphicEqEnabled = false) else st.settings,
            )
        }
        if (enabled) {
            viewModelScope.launch { settingsRepo.setGraphicEqEnabled(false) }
        }
        syncDspChain()
        syncMediaSession(true)
    }

    fun selectEqPreset(preset: PeqPreset) {
        _uiState.update { it.copy(eqPreset = preset, eqError = null) }
        syncDspChain()
        syncMediaSession(true)
    }

    fun updatePreampDb(preampDb: Float) {
        val updated = _uiState.value.eqPreset.copy(preampDb = preampDb.coerceIn(-40f, 12f))
        applyEqEdit(updated)
    }

    fun applyRecommendedPreamp() {
        val st = _uiState.value
        val rate = st.activeTrack?.format?.sampleRate ?: 48_000
        val effective = DspChainComposer.composeEffectivePreset(
            peqEnabled = true,
            peqPreset = st.eqPreset.copy(preampDb = 0f),
            extras = st.dspExtras(),
        ) ?: st.eqPreset
        val rec = PeqEngine.recommendedPreampDb(effective, rate).coerceIn(-40f, 0f)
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

    fun activateProfile(preset: PeqPreset) {
        _uiState.update { it.copy(eqPreset = preset, eqError = null) }
        toggleEqEnabled(true)
    }

    fun exportCurrentPeqText(): String = PeqEngine.toText(_uiState.value.eqPreset)

    private fun applyEqEdit(updated: PeqPreset) {
        _uiState.update { it.copy(eqPreset = updated, eqError = null) }
        syncDspChain()
        syncMediaSession(false)
    }

    fun setGraphicEqEnabled(enabled: Boolean) {
        _uiState.update { st ->
            st.copy(
                eqEnabled = if (enabled) false else st.eqEnabled,
                settings = st.settings.copy(graphicEqEnabled = enabled),
            )
        }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setGraphicEqEnabled(enabled) }
    }

    fun updateGraphicEqBand(index: Int, gainDb: Float) {
        val current = _uiState.value.settings.graphicEqBandsDb.toMutableList()
        if (index !in current.indices) return
        current[index] = gainDb.coerceIn(-12.0f, 12.0f)
        _uiState.update { it.copy(settings = it.settings.copy(graphicEqBandsDb = current)) }
        syncDspChain()
        viewModelScope.launch { settingsRepo.setGraphicEqBandsDb(current) }
    }

    fun applyGraphicEqPreset(gainsDb: List<Float>) {
        val fixed = DspToneAndGraphicState.sanitize(gainsDb)
        _uiState.update { it.copy(settings = it.settings.copy(graphicEqBandsDb = fixed)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setGraphicEqBandsDb(fixed) }
    }

    fun setToneEnabled(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(toneEnabled = enabled)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setToneEnabled(enabled) }
    }

    fun setBassDb(bassDb: Float) {
        val clamped = bassDb.coerceIn(-12f, 12f)
        _uiState.update { it.copy(settings = it.settings.copy(bassDb = clamped)) }
        syncDspChain()
        viewModelScope.launch { settingsRepo.setBassDb(clamped) }
    }

    fun setTrebleDb(trebleDb: Float) {
        val clamped = trebleDb.coerceIn(-12f, 12f)
        _uiState.update { it.copy(settings = it.settings.copy(trebleDb = clamped)) }
        syncDspChain()
        viewModelScope.launch { settingsRepo.setTrebleDb(clamped) }
    }

    fun setDitherMode(mode: DitherMode) {
        val currentShape = _uiState.value.settings.ditherSettings.shape
        val nextDitherSettings = DitherSettings.fromLegacyMode(mode, shape = currentShape)
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    ditherMode = mode,
                    ditherSettings = nextDitherSettings,
                ),
            )
        }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setDitherSettings(nextDitherSettings) }
    }

    fun setDitherSettings(dither: DitherSettings) {
        val legacyMode = dither.toLegacyMode()
        _uiState.update {
            it.copy(
                settings = it.settings.copy(
                    ditherSettings = dither,
                    ditherMode = legacyMode,
                ),
            )
        }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setDitherSettings(dither) }
    }

    fun setTuning432(value: Tuning432Settings) {
        val tuning = value.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(tuning432 = tuning)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setTuning432(tuning) }
    }

    fun setTubeAmp(tubeAmp: TubeAmpSettings) {
        val clamped = tubeAmp.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(tubeAmp = clamped)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setTubeAmp(clamped) }
    }

    fun setR2rDac(r2rDac: app.dazzit.player.core.dsp.R2rDacSettings) {
        val clamped = r2rDac.clamped()
        _uiState.update { it.copy(settings = it.settings.copy(r2rDac = clamped)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setR2rDac(clamped) }
    }

    fun setPureMode(enabled: Boolean) {
        _uiState.update { it.copy(settings = it.settings.copy(pureMode = enabled)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setPureMode(enabled) }
    }

    fun setCrossfeed(level: app.dazzit.player.core.dsp.CrossfeedLevel) {
        _uiState.update { it.copy(settings = it.settings.copy(crossfeed = level)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setCrossfeed(level) }
    }

    fun setImpulse(enabled: Boolean, name: String) {
        val on = enabled && name.isNotEmpty()
        _uiState.update { it.copy(settings = it.settings.copy(impulseEnabled = on, impulseName = name)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setImpulse(on, name) }
    }

    fun setChannelBalance(balance: Float) {
        val clamped = balance.coerceIn(-1.0f, 1.0f)
        _uiState.update { it.copy(settings = it.settings.copy(channelBalance = clamped)) }
        syncDspChain()
        syncMediaSession(true)
        viewModelScope.launch { settingsRepo.setChannelBalance(clamped) }
    }
}

internal fun DazzitUiState.prepareProfile(name: String, text: String): PeqPreset {
    val profile = app.dazzit.player.core.dsp.PeqProfiles.parse(name, text)
    val effective = DspChainComposer.composeEffectivePreset(
        peqEnabled = true,
        peqPreset = profile,
        extras = dspExtras().copy(graphicEqEnabled = false),
    ) ?: profile
    val preamp = app.dazzit.player.core.dsp.PeqProfiles.safePreamp(
        effective, activeTrack?.format?.sampleRate ?: 48_000,
    )
    require(preamp >= -PeqEngine.MAX_ABS_GAIN_DB) { "Reduce filter boosts before importing." }
    return profile.copy(preampDb = preamp)
}
