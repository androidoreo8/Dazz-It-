package app.dazzit.player.ui

import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.Uac2VolumeRange
import app.dazzit.player.hardware.UsbDirectPcmSink
import kotlinx.coroutines.flow.update
import uniffi.dazzit_core.UsbPcmLevel

internal fun DazzitViewModel.postUsbLevel(sink: UsbDirectPcmSink, requested: Float, read: UsbPcmLevel?) {
    mainHandler.post {
        if (directMain?.get() !== sink || !sink.isNativeTransportActive) return@post
        val range = read?.range?.let {
            Uac2VolumeRange(it.minRaw.toInt(), it.maxRaw.toInt(), it.stepRaw.toInt(), it.minDb, it.maxDb, it.stepDb)
        }
        // Keep sub-step gestures accumulating, but follow a quieter physical knob.
        val heldLower = read != null && range != null &&
            requested > read.fraction * Math.pow(10.0, range.stepDb / 60.0) + 0.000001
        _uiState.update { state ->
            if (state.volume != requested) state else state.copy(
                usbHardwareVolumeRange = range,
                usbHardwareVolumeDb = read?.currentRaw?.toInt()?.div(256f) ?: 0f,
                usbHardwareMuted = read?.muted == true,
                statusEvent = when {
                    read?.muted == true -> StatusEvent("DAC reports mute. Check its controls.")
                    heldLower -> StatusEvent("DAC kept a lower volume.")
                    else -> state.statusEvent
                },
                volume = if (heldLower && read != null) read.fraction else requested,
            )
        }
        localEngine.setVolume(_uiState.value.volume)
    }
}

internal fun DazzitViewModel.postUsbClosed(sink: UsbDirectPcmSink) {
    mainHandler.post {
        if (directMain?.get() !== sink) return@post
        directMain = null
        clearDirectFacts()
    }
}

internal fun DazzitViewModel.clearDirectFacts() {
    val state = _uiState.value
    if (state.outputFacts?.mixerBehaviorGranted !in setOf(MixerBehavior.EXCLUSIVE_DIRECT, MixerBehavior.BIT_PERFECT)) return
    val facts = audioProbe.observeActiveOutputFacts(state.activeTrack?.format, routedPorts = androidMainPorts())
    corePlayer.reportOutputFacts(facts)
    _uiState.update { it.copy(
        usbHardwareVolumeRange = null, usbHardwareMuted = false, usbHardwareVolumeDb = 0f,
        streamBufferMs = 0, streamUnderruns = 0,
        usbSelectedAltSummary = null, usbLockedRateHz = null,
        outputFacts = facts, outputStatus = corePlayer.currentStatus(),
    ) }
}
