package app.dazzit.player.ui

import androidx.lifecycle.viewModelScope
import app.dazzit.player.stream.server.ServerLinks
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun DazzitViewModel.pingCoreImpl() {
    appendProbeLog("${corePlayer.helloFromCore()}\nAuthority: ${corePlayer.fidelityAuthorityLabel()}")
    corePlayer.emitTestEvents()
}

internal fun DazzitViewModel.cycleVerificationCheckImpl(itemId: String) {
    val current = app.dazzit.player.data.CheckResult.fromStoredName(
        _uiState.value.settings.verificationChecklist[itemId]
    )
    val next = current.next()
    viewModelScope.launch {
        settingsStore.setVerificationCheckResult(itemId, next)
    }
}

internal fun DazzitViewModel.resetVerificationChecklistImpl() {
    viewModelScope.launch {
        settingsStore.resetVerificationChecklist()
        _uiState.update { it.copy(statusEvent = statusMessage("Verification checklist reset")) }
    }
}

internal fun DazzitViewModel.buildVerificationReportImpl(): String {
    val st = _uiState.value
    val rawDsdAlt = st.usbDacInfo?.let { app.dazzit.player.core.usb.UsbFormat.selectDsdAlt(it, 2) } != null
    val telemetry = app.dazzit.player.data.VerificationTelemetry(
        rustAuthorityActive = st.rustFidelityActive,
        rustHello = st.rustCoreHello,
        deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim(),
        androidSdk = android.os.Build.VERSION.SDK_INT,
        usbDacName = st.usbDacName,
        usbSupportedRatesHz = st.usbSupportedRatesHz,
        usbHasRawDsdAlt = rawDsdAlt,
        usbHasHardwareVolume = st.usbDacInfo?.hasHardwareVolume == true,
        opusReport = st.opusReport,
        oauthSignedIn = musicLogin.isSignedIn,
        oauthModeLabel = "InnerTube Cookie",
        savedSongCount = st.savedSongCount,
    )
    return app.dazzit.player.data.VerificationCatalog.formatMarkdownReport(
        storedResults = st.settings.verificationChecklist,
        telemetry = telemetry,
    )
}

internal fun DazzitViewModel.scanOutputsImpl() {
    appendProbeLog(audioProbe.scan())
}

internal fun DazzitViewModel.tryBitPerfectImpl(rate: Int?) {
    // A preference probe has no playing source or routed AudioTrack.
    appendProbeLog(audioProbe.tryBitPerfect(rate).report)
}

internal fun DazzitViewModel.clearBitPerfectImpl() {
    appendProbeLog(audioProbe.clear())
}

internal fun DazzitViewModel.readUsbDescriptorsImpl(takeover: Boolean) {
    if (directUsbId() != null) return setTransientStatus("Release USB before probing")
    usbProbe.start(takeover = takeover)
}

internal fun DazzitViewModel.playUsbTestToneImpl(rate: Int, bits: Int, useFeedback: Boolean) {
    if (directUsbId() != null) return setTransientStatus("Release USB before probing")
    usbProbe.start(takeover = false, toneRate = rate, toneBits = bits, useFeedback = useFeedback)
}

internal fun DazzitViewModel.setAllowDopFallbackImpl(enabled: Boolean) {
    _uiState.update { it.copy(allowDopFallback = enabled) }
}

internal fun DazzitViewModel.setUsbTakeoverEnabledImpl(enabled: Boolean) {
    _uiState.update { it.copy(usbTakeoverEnabled = enabled) }
}

internal fun DazzitViewModel.readUsbHardwareVolumeImpl() {
    if (directUsbId() != null) return setTransientStatus("Release USB before probing")
    val takeover = _uiState.value.usbTakeoverEnabled
    usbProbe.readHardwareVolume(takeover = takeover) { snapshot, report ->
        mainHandler.post {
            appendProbeLog(report)
            if (snapshot != null) {
                _uiState.update { st ->
                    st.copy(
                        usbDacInfo = snapshot.dacInfo,
                        usbDacName = snapshot.deviceName,
                        usbHardwareVolumeRange = snapshot.range?.takeIf { snapshot.currentDb?.isFinite() == true && it.minDb.isFinite() && it.stepRaw > 0 },
                        usbHardwareVolumeDb = snapshot.currentDb ?: st.usbHardwareVolumeDb,
                        usbHardwareMuted = snapshot.muted,
                    )
                }
            }
        }
    }
}

internal fun DazzitViewModel.setUsbHardwareVolumeDbImpl(gainDb: Float) {
    if (directUsbId() != null) return setTransientStatus("Release USB before probing")
    val st = _uiState.value
    val range = st.usbHardwareVolumeRange ?: return setTransientStatus("Read the DAC volume first")
    if (!gainDb.isFinite() || gainDb !in range.minDb..minOf(0f, range.maxDb)) return
    usbProbe.setHardwareVolumeDb(
        gainDb = gainDb,
        range = range,
        takeover = st.usbTakeoverEnabled,
    ) { appliedDb, report ->
        mainHandler.post {
            appendProbeLog(report)
            if (appliedDb != null) {
                _uiState.update { cur -> cur.copy(usbHardwareVolumeDb = appliedDb) }
            }
        }
    }
}

internal fun DazzitViewModel.setUsbHardwareMuteImpl(muted: Boolean) {
    if (directUsbId() != null) return setTransientStatus("Release USB before probing")
    val takeover = _uiState.value.usbTakeoverEnabled
    usbProbe.setHardwareMute(muted = muted, takeover = takeover) { appliedMuted, report ->
        mainHandler.post {
            appendProbeLog(report)
            if (appliedMuted != null) {
                _uiState.update { cur -> cur.copy(usbHardwareMuted = appliedMuted) }
            }
        }
    }
}

internal fun DazzitViewModel.appendProbeLog(line: String) {
    _uiState.update { state ->
        val prefix = if (state.probeLog.isBlank()) "" else state.probeLog + "\n\n"
        state.copy(probeLog = prefix + ServerLinks.redact(line.trimEnd()))
    }
}
