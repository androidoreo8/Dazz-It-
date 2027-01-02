package app.dazzit.player.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.core.AudioAnalysisEngine
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.Verification
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.dsp.CrossfeedLevel
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.ReplayGainMode
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.audible
import app.dazzit.player.ui.hig.rememberPopupCardSurface
import app.dazzit.player.ui.soundDialActive
import androidx.compose.runtime.collectAsState
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import java.util.Locale
import kotlin.math.roundToInt

data class AudioPipelineNodeUi(
    val id: String,
    val stageTitle: String,
    val stageDetail: String,
    val icon: ImageVector,
    val highlighted: Boolean,
    val secondaryDetail: String = "",
    val badgeText: String = "",
)

enum class PipelineStageTone {
    LOSSLESS_GREEN,
    PROCESSED_AMBER,
    IDLE_MUTED,
}

data class AudioPipelineFlowStage(
    val id: String,
    val label: String,
    val detailLine: String,
    val tone: PipelineStageTone,
)

/**
 * Pure telemetry mapper for real-time signal-path diagnostics.
 * Read-only: OutputStatus remains decided exclusively by rust-core/src/fidelity.rs.
 */
object XmbAudioPipelineTelemetry {
    // A pending mixer request names the desired DAC, not the live Android port.
    private fun DazzitUiState.routePending(): Boolean {
        val facts = outputFacts ?: return activeOutputDeviceType == OutputDeviceType.USB_DAC
        return when (facts.mixerBehaviorGranted) {
            MixerBehavior.EXCLUSIVE_DIRECT -> false
            MixerBehavior.BIT_PERFECT -> facts.verification != Verification.VERIFIED
            else -> facts.deviceId <= 0
        }
    }

    private fun DazzitUiState.pipelineDeviceName(): String {
        if (routePending()) return "Route unconfirmed"
        val type = outputFacts?.deviceType ?: activeOutputDeviceType
        if (type == OutputDeviceType.USB_DAC) return usbDacName ?: "USB DAC"
        if (type == activeOutputDeviceType) return activeOutputDeviceName
        return when (type) {
            OutputDeviceType.SPEAKER -> "Speaker"
            OutputDeviceType.HEADSET -> "Wired headphones"
            OutputDeviceType.BLUETOOTH -> "Bluetooth"
            else -> "Android output"
        }
    }

    private fun formatKhzCompact(sampleRateHz: Int): String {
        if (sampleRateHz <= 0) return "—"
        return if (sampleRateHz % 1000 == 0) {
            "${sampleRateHz / 1000}k"
        } else {
            String.format(Locale.US, "%.1fk", sampleRateHz / 1000f)
        }
    }

    private fun formatKhzSpaced(sampleRateHz: Int): String {
        if (sampleRateHz <= 0) return "—"
        return if (sampleRateHz % 1000 == 0) {
            "${sampleRateHz / 1000} kHz"
        } else {
            String.format(Locale.US, "%.1f kHz", sampleRateHz / 1000f)
        }
    }

    private fun channelLayoutLabel(channels: Int): String = when (channels) {
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "${channels}ch"
    }

    /**
     * Clean 4-stage minimalist signal path matching the reference pipeline flow:
     * Source -> Decoder -> Processing -> Output.
     */
    fun buildFlowStages(
        uiState: DazzitUiState,
        es9018HwVol: Int? = app.dazzit.player.hardware.DapDirectOutput.readEs9018HardwareVolume(),
    ): List<AudioPipelineFlowStage> {
        @Suppress("NAME_SHADOWING")
        val uiState = uiState.audible()
        val track = uiState.activeTrack
        val facts = uiState.outputFacts
        val isPeer = track?.id?.startsWith("peer:") == true
        val extras = uiState.dspExtras()
        val dialActive = uiState.soundDialActive()
        val dspActive = dialActive || DspChainComposer.changesAudio(
            peqEnabled = uiState.eqEnabled,
            peqPreset = uiState.eqPreset,
            extras = extras,
        )

        // 1. Source
        val sourceLine = if (track == null) {
            "No active source loaded"
        } else {
            val codecName = if (isPeer) "PCM" else track.codec.name
            val bitLabel = if (track.codec.isDsd()) "1-bit DSD" else "${track.format.bitDepth}-bit"
            val rateLabel = formatKhzSpaced(track.format.sampleRate)
            val chLabel = channelLayoutLabel(track.format.channels)
            "$codecName, $bitLabel, $rateLabel, $chLabel"
        }
        val sourceTone = when {
            track == null -> PipelineStageTone.IDLE_MUTED
            track.videoId != null || (!isPeer && !track.codec.isLossless()) -> PipelineStageTone.PROCESSED_AMBER
            else -> PipelineStageTone.LOSSLESS_GREEN
        }

        // 2. Decoder
        val decoderLine = if (track == null) {
            "Standby"
        } else {
            val isDirectDsd = track.codec.isDsd() && uiState.directDsdPath != null
            val outBits = if (isDirectDsd) {
                "DSD Native"
            } else {
                val bits = facts?.actualFormat?.bitDepth ?: track.format.bitDepth
                "PCM $bits-bit"
            }
            val rateHz = facts?.actualFormat?.sampleRate ?: track.format.sampleRate
            val rateLabel = formatKhzSpaced(rateHz)
            val engineTag = when {
                isPeer -> "BPA1 Native"
                isDirectDsd -> "Direct DSD"
                facts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT -> "USB PCM"
                else -> null
            }
            if (engineTag != null) "$outBits, $rateLabel, $engineTag" else "$outBits, $rateLabel"
        }
        val decoderTone = when {
            track == null -> PipelineStageTone.IDLE_MUTED
            facts?.actualFormat != null && track.format.sampleRate != facts.actualFormat.sampleRate -> PipelineStageTone.PROCESSED_AMBER
            sourceTone == PipelineStageTone.PROCESSED_AMBER -> PipelineStageTone.PROCESSED_AMBER
            else -> PipelineStageTone.LOSSLESS_GREEN
        }

        // 3. Processing
        val eqSummary = when {
            dialActive -> "EasyEQ On"
            uiState.settings.graphicEqEnabled && dspActive -> "10-GEQ On"
            uiState.eqEnabled && dspActive -> "PEQ On"
            else -> "EQ Off"
        }
        val rgMode = ReplayGainMode.fromStoredName(uiState.settings.replayGainMode)
        val replayGainSummary = when (rgMode) {
            ReplayGainMode.OFF -> "ReplayGain Off"
            ReplayGainMode.TRACK -> "ReplayGain Track"
            ReplayGainMode.ALBUM -> "ReplayGain Album"
            ReplayGainMode.AUTO -> "ReplayGain Auto"
        }
        val crossfadeSummary = when {
            uiState.automixStatus.enabled -> "Automix On"
            uiState.settings.gaplessPlaybackEnabled -> "Crossfade Off"
            else -> "Gapless Off"
        }
        val pitchAndEffects = buildList {
            if (uiState.settings.tuning432.enabled) {
                add(uiState.settings.tuning432.summaryLabel)
            } else {
                add("No pitch DSP")
            }
            if (uiState.settings.toneEnabled) add("Tone On")
            if (uiState.settings.tubeAmp.enabled) add("Tube On")
            if (uiState.settings.r2rDac.enabled) add("R2R On")
            if (uiState.settings.ditherSettings.enabled) add("Dither On")
            if (extras.dazzmosphere.enabled) add("Dazzmosphere")
            if (extras.dazzhhh != null) add("Dazzhhh")
            if (extras.crossfeed != CrossfeedLevel.OFF) add("Crossfeed ${extras.crossfeed.title}")
            if (extras.impulseActive) add("Correction On")
        }.joinToString(", ")
        val besLoudnessOn = es9018HwVol != null && app.dazzit.player.hardware.DapDirectOutput.isBesLoudnessEnabled()
        val hasHardwareVol = facts?.volumeMode == VolumeMode.HARDWARE || es9018HwVol != null
        val volPct = (uiState.volume * 100f).roundToInt().coerceIn(0, 100)
        val volumeSummary = when {
            facts?.volumeMode == VolumeMode.HARDWARE && uiState.usbHardwareVolumeRange != null ->
                "HW Vol ${String.format(Locale.US, "%+.1f", uiState.usbHardwareVolumeDb)} dB" +
                    if (uiState.usbHardwareMuted) " (Muted)" else ""
            // The DAC chip's own number uses the maker's scale, so the volume you set always comes first.
            es9018HwVol != null ->
                "Volume $volPct%, ES9018 $es9018HwVol" + if (besLoudnessOn) ", BesLoudness ON" else ""
            else ->
                "Volume $volPct%"
        }
        val processingLine = listOf(
            eqSummary,
            replayGainSummary,
            crossfadeSummary,
            pitchAndEffects,
            volumeSummary,
        ).joinToString(", ")

        val unityVolume = hasHardwareVol || volPct >= 100
        val processingTone = when {
            track == null -> PipelineStageTone.IDLE_MUTED
            dspActive || rgMode != ReplayGainMode.OFF || !unityVolume -> PipelineStageTone.PROCESSED_AMBER
            else -> PipelineStageTone.LOSSLESS_GREEN
        }

        // 4. Output
        val routedType = facts?.deviceType ?: uiState.activeOutputDeviceType
        val usb = !uiState.routePending() && routedType == OutputDeviceType.USB_DAC
        val deviceName = uiState.pipelineDeviceName()
        val isBluetooth = routedType == OutputDeviceType.BLUETOOTH
        val isDirectActive = facts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT
        val transportLabel = when {
            isDirectActive -> "USB Direct"
            usb -> "USB Audio"
            isBluetooth -> "Bluetooth"
            else -> "Device"
        }
        val outRateHz = facts?.actualFormat?.sampleRate
            ?: track?.format?.sampleRate
            ?: 0
        val outRateLabel = formatKhzSpaced(outRateHz)
        val swVolumeAttenuating = track != null &&
            facts != null &&
            !hasHardwareVol &&
            uiState.volume < 0.99f
        val outQualification = when {
            track == null -> "standby"
            es9018HwVol != null && facts?.volumeMode != app.dazzit.player.core.VolumeMode.HARDWARE ->
                "hardware volume $volPct%"
            swVolumeAttenuating -> "SW vol ${(uiState.volume * 100f).toInt()}% (not bit-perfect)"
            uiState.outputStatus == OutputStatus.BIT_PERFECT -> "bit-perfect"
            uiState.outputStatus == OutputStatus.LOSSY || isBluetooth -> "lossy codec"
            facts?.mixerBehaviorGranted == MixerBehavior.BIT_PERFECT -> "direct PCM"
            isDirectActive -> "direct PCM"
            else -> "system mixer"
        }
        val outputLine = if (uiState.routePending()) {
            deviceName
        } else if (track == null) {
            "$transportLabel, $deviceName, standby"
        } else {
            "$transportLabel, $deviceName, $outRateLabel, $outQualification"
        }
        val outputTone = when {
            track == null -> PipelineStageTone.IDLE_MUTED
            uiState.outputStatus == OutputStatus.BIT_PERFECT -> PipelineStageTone.LOSSLESS_GREEN
            else -> PipelineStageTone.PROCESSED_AMBER
        }

        return listOf(
            AudioPipelineFlowStage(
                id = "source",
                label = "Source",
                detailLine = sourceLine,
                tone = sourceTone,
            ),
            AudioPipelineFlowStage(
                id = "decoder",
                label = "Decoder",
                detailLine = decoderLine,
                tone = decoderTone,
            ),
            AudioPipelineFlowStage(
                id = "processing",
                label = "Processing",
                detailLine = processingLine,
                tone = processingTone,
            ),
            AudioPipelineFlowStage(
                id = "output",
                label = "Output",
                detailLine = outputLine,
                tone = outputTone,
            ),
        )
    }

    fun buildNodes(uiState: DazzitUiState): List<AudioPipelineNodeUi> {
        @Suppress("NAME_SHADOWING")
        val uiState = uiState.audible()
        val track = uiState.activeTrack
        val isPeer = track?.id?.startsWith("peer:") == true
        val srcDetail = if (track == null) {
            "Idle"
        } else {
            val khz = formatKhzCompact(track.format.sampleRate)
            val codecLabel = if (isPeer) "PCM" else track.codec.name
            "$codecLabel ${track.format.bitDepth}/$khz"
        }
        val srcSecondary = if (track == null) {
            "No active source loaded"
        } else {
            val decoder = when {
                isPeer -> "BPA1 Native PCM"
                track.videoId != null -> "InnerTube (${track.codec.name})"
                track.codec.isDsd() -> "Direct DSD"
                uiState.outputFacts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT -> "Direct PCM"
                else -> "Decoder"
            }
            val kbpsText = if (track.bitrateKbps > 0) "${track.bitrateKbps} kbps" else "Variable"
            val bufText = if (uiState.streamBufferMs > 0) ", ${uiState.streamBufferMs}ms buf" else ""
            "$decoder, $kbpsText$bufText"
        }

        val extras = uiState.dspExtras()
        val dialActive = uiState.soundDialActive()
        val dspActive = dialActive || DspChainComposer.changesAudio(
            peqEnabled = uiState.eqEnabled,
            peqPreset = uiState.eqPreset,
            extras = extras,
        )
        val dspDetail = when {
            dialActive -> "EasyEQ"
            uiState.settings.graphicEqEnabled && dspActive -> "10-GEQ 32f"
            uiState.eqEnabled && dspActive -> "PEQ 32f"
            uiState.settings.tuning432.enabled && dspActive -> "${uiState.settings.tuning432.referenceLabel} 32f"
            uiState.settings.tubeAmp.enabled && dspActive -> "Tube 32f"
            uiState.settings.r2rDac.enabled && dspActive -> "R2R 32f"
            uiState.settings.toneEnabled && dspActive -> "Tone 32f"
            uiState.settings.ditherSettings.enabled && dspActive -> "Dither"
            extras.impulseActive -> "Correction 32f"
            extras.dazzmosphere.enabled -> "Dazzmosphere 32f"
            extras.dazzhhh != null -> "Dazzhhh 32f"
            extras.crossfeed != CrossfeedLevel.OFF -> "Crossfeed 32f"
            ReplayGainMode.fromStoredName(uiState.settings.replayGainMode) != ReplayGainMode.OFF && dspActive -> "RG 32f"
            else -> "32f Bypass"
        }
        val dspSecondary = buildString {
            append(
                when {
                    uiState.settings.graphicEqEnabled -> "10-Band GEQ Active"
                    uiState.eqEnabled -> "PEQ: ${uiState.eqPreset.name} (${String.format(Locale.US, "%+.1f", uiState.eqPreset.preampDb)} dB)"
                    dialActive -> "EasyEQ active"
                    dspActive -> "EQ Off (Other DSP active)"
                    else -> "EQ flat"
                },
            )
            val rgMode = ReplayGainMode.fromStoredName(uiState.settings.replayGainMode)
            if (rgMode != ReplayGainMode.OFF) {
                append(", ReplayGain ${rgMode.name}")
            }
            if (uiState.settings.toneEnabled) {
                append(", Bass ${String.format(Locale.US, "%+.1f", uiState.settings.bassDb)}, Treble ${String.format(Locale.US, "%+.1f", uiState.settings.trebleDb)}")
            }
            if (uiState.settings.tuning432.enabled) {
                append(", ${uiState.settings.tuning432.summaryLabel}")
            }
            if (uiState.settings.tubeAmp.enabled) {
                append(", ${uiState.settings.tubeAmp.topology.title}")
            }
            if (uiState.settings.r2rDac.enabled) {
                append(", R2R ${uiState.settings.r2rDac.topology.title}")
            }
            val ditherLabel = if (uiState.settings.ditherSettings.enabled) {
                "${uiState.settings.ditherSettings.shape.title} ${uiState.settings.ditherSettings.bitDepth.title}"
            } else {
                "Off"
            }
            append(", Dither $ditherLabel")
            if (extras.dazzmosphere.enabled) append(", Dazzmosphere")
            if (extras.dazzhhh != null) append(", Dazzhhh")
            if (extras.crossfeed != CrossfeedLevel.OFF) append(", Crossfeed ${extras.crossfeed.title}")
            if (extras.impulseActive) append(", ${uiState.settings.impulseName}")
        }

        val facts = uiState.outputFacts
        val usb = !uiState.routePending() && (facts?.deviceType ?: uiState.activeOutputDeviceType) == OutputDeviceType.USB_DAC
        val deviceName = uiState.pipelineDeviceName()
        val routeDetail = when {
            uiState.routePending() -> "Route unconfirmed"
            facts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT -> "Tier B USB"
            facts?.mixerBehaviorGranted == MixerBehavior.BIT_PERFECT -> "Tier A Direct"
            usb -> "USB Audio"
            else -> "Android output"
        }
        val routeSecondary = when {
            uiState.routePending() -> "Waiting for a single active output"
            facts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT ->
                "Exclusive USBDEVFS Isochronous, ${uiState.usbSelectedAltSummary ?: "Direct PCM or DSD"}"
            facts?.mixerBehaviorGranted == MixerBehavior.BIT_PERFECT ->
                "Android 14+ Bit-Perfect Mixer Attributes"
            facts != null ->
                "Managed Mixer (${facts.mixerBehaviorGranted.name}), Effects: ${if (facts.effectsActive) "On" else "Off"}"
            else -> "Android Managed AudioTrack"
        }

        val dacDetail = when {
            facts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT &&
                facts.deviceType == OutputDeviceType.USB_DAC &&
                uiState.usbLockedRateHz != null && uiState.usbLockedRateHz > 0 &&
                uiState.usbLockedRateHz == facts.actualFormat?.sampleRate ->
                "${formatKhzCompact(uiState.usbLockedRateHz)} Lock"
            else -> deviceName
        }
        val volSummary = when {
            facts?.volumeMode == VolumeMode.HARDWARE && uiState.usbHardwareVolumeRange != null ->
                "UAC2 Hardware ${String.format(Locale.US, "%+.1f", uiState.usbHardwareVolumeDb)} dB" +
                    if (uiState.usbHardwareMuted) " (Muted)" else ""
            else -> "Gain ${(uiState.volume * 100f).roundToInt()}% (${facts?.volumeMode?.name ?: "SYSTEM"})"
        }
        val dacSecondary = buildString {
            append(deviceName)
            append(", ")
            append(volSummary)
        }

        return listOf(
            AudioPipelineNodeUi(
                id = "source",
                stageTitle = "SOURCE",
                stageDetail = srcDetail,
                icon = Icons.Outlined.AudioFile,
                highlighted = track != null,
                secondaryDetail = srcSecondary,
                badgeText = if (track?.codec?.isLossless() == true) "LOSSLESS" else if (track != null) "STREAM" else "IDLE",
            ),
            AudioPipelineNodeUi(
                id = "dsp",
                stageTitle = "FLOAT DSP",
                stageDetail = dspDetail,
                icon = Icons.Outlined.GraphicEq,
                highlighted = dspActive,
                secondaryDetail = dspSecondary,
                badgeText = if (dspActive) "ACTIVE" else "BYPASS",
            ),
            AudioPipelineNodeUi(
                id = "route",
                stageTitle = "PIPELINE",
                stageDetail = routeDetail,
                icon = Icons.Outlined.Memory,
                highlighted = uiState.outputStatus == OutputStatus.BIT_PERFECT,
                secondaryDetail = routeSecondary,
                badgeText = uiState.outputStatus.name,
            ),
            AudioPipelineNodeUi(
                id = "dac",
                stageTitle = "DAC SINK",
                stageDetail = dacDetail,
                icon = Icons.Outlined.Usb,
                highlighted = usb,
                secondaryDetail = dacSecondary,
                badgeText = if (usb) "USB" else "DEVICE",
            ),
        )
    }
}

private val PipelineCanvasBg = Color(0xFF121318)
private val PipelineCanvasBorder = Color(0xFF232631)
private val PipelineGreenDot = Color(0xFF5EE38A)
private val PipelineAmberDot = Color(0xFFF2994A)
private val PipelineMutedDot = Color(0xFF6B7085)
private val PipelineRailBase = Color(0xFF2B2F3D)
private val PipelineLabelMuted = Color(0xFF7B8094)
private val PipelineTextPrimary = Color(0xFFF3F5FA)

/**
 * Clean minimalist Audio Pipeline flow chart modal sheet with animated signal-flow connector lines.
 * Displays real-time Source -> Decoder -> Processing -> Output telemetry with read-only OutputStatus
 * verified exclusively by rust-core/src/fidelity.rs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XmbAudioPipelineSheet(
    uiState: DazzitUiState,
    onDismiss: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenProbe: () -> Unit,
) {
    if (app.dazzit.player.core.AbCompareSessionBus.maskSpoilers) {
        app.dazzit.player.ui.hig.HigSheet(onDismissRequest = onDismiss) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "PIPELINE HIDDEN",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = app.dazzit.player.core.BlindSpoilerMessages.pick(
                        app.dazzit.player.core.AbCompareSessionBus.spoilerSeed,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Back to listening",
                    onClick = onDismiss,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                )
            }
        }
        return
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val motion = LocalDazzitMotion.current
    var showFullAnalysis by remember { mutableStateOf(false) }
    // The DAC chip changes its own volume without telling Android, so keep checking while this is open.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val es9018Volume by androidx.compose.runtime.produceState(
        initialValue = app.dazzit.player.hardware.DapDirectOutput.readEs9018HardwareVolume(),
        key1 = lifecycle,
    ) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (value != null) {
                kotlinx.coroutines.delay(400)
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    app.dazzit.player.hardware.DapDirectOutput.readEs9018HardwareVolume()
                }
            }
        }
    }
    val easy by app.dazzit.player.core.EasyEqPrefs.state.collectAsState()
    val stages = remember(
        easy, uiState.eqAudition,
        uiState.activeTrack?.id,
        uiState.eqEnabled,
        uiState.eqPreset,
        uiState.settings.graphicEqEnabled,
        uiState.settings.graphicEqBandsDb,
        uiState.settings.toneEnabled,
        uiState.settings.bassDb,
        uiState.settings.trebleDb,
        uiState.settings.ditherMode,
        uiState.settings.ditherSettings,
        uiState.settings.tuning432,
        uiState.settings.tubeAmp,
        uiState.settings.r2rDac,
        uiState.settings.replayGainMode,
        uiState.settings.replayGainPreampDb,
        uiState.settings.replayGainFallbackDb,
        uiState.settings.pureMode,
        uiState.settings.crossfeed,
        uiState.settings.headphoneRooms, uiState.roomKey, uiState.roomPreview, uiState.noiseSession, uiState.casting,
        uiState.settings.impulseEnabled,
        uiState.settings.gaplessPlaybackEnabled,
        uiState.outputFacts,
        uiState.outputStatus,
        uiState.usbDacName,
        uiState.usbLockedRateHz,
        uiState.usbHardwareVolumeDb,
        uiState.usbHardwareMuted,
        uiState.volume,
        uiState.directDsdPath,
        uiState.settings.tierBUsbExclusiveEnabled,
        uiState.activeOutputDeviceName,
        uiState.activeOutputDeviceType,
        es9018Volume,
    ) {
        XmbAudioPipelineTelemetry.buildFlowStages(uiState, es9018Volume)
    }

    val fidelityScore = remember(
        easy, uiState.eqAudition,
        uiState.outputStatus,
        uiState.outputFacts,
        uiState.activeTrack?.id,
        uiState.eqEnabled,
        uiState.eqPreset,
        uiState.settings.graphicEqEnabled,
        uiState.settings.graphicEqBandsDb,
        uiState.settings.toneEnabled,
        uiState.settings.bassDb,
        uiState.settings.trebleDb,
        uiState.settings.ditherSettings,
        uiState.settings.tuning432,
        uiState.settings.tubeAmp,
        uiState.settings.r2rDac,
        uiState.settings.replayGainMode,
        uiState.settings.pureMode,
        uiState.settings.crossfeed,
        uiState.settings.headphoneRooms, uiState.roomKey, uiState.roomPreview, uiState.noiseSession, uiState.casting,
        uiState.settings.impulseEnabled,
        uiState.activeOutputDeviceType,
        uiState.volume,
        uiState.settings.tierBUsbExclusiveEnabled,
        uiState.directDsdPath,
        uiState.streamUnderruns,
    ) {
        val dspChanged = uiState.soundDialActive() || DspChainComposer.changesAudio(
            peqEnabled = uiState.audible().eqEnabled,
            peqPreset = uiState.eqPreset,
            extras = uiState.dspExtras(),
        )
        AudioAnalysisEngine.computeFidelityScore(
            status = uiState.outputStatus,
            facts = uiState.outputFacts,
            track = uiState.activeTrack,
            dspActive = dspChanged,
            appVolume = uiState.volume,
            usbTakeoverEnabled = uiState.outputFacts?.mixerBehaviorGranted == MixerBehavior.EXCLUSIVE_DIRECT,
            directDsdPath = uiState.directDsdPath,
            streamUnderruns = uiState.streamUnderruns,
        )
    }

    val perfMode = LocalDeepPerformanceMode.current
    val audibleVolume = when {
        uiState.usbHardwareMuted -> 0f
        uiState.outputFacts?.volumeMode == VolumeMode.HARDWARE -> hardwareVolumeFraction(
            uiState.usbHardwareVolumeDb, uiState.usbHardwareVolumeRange, uiState.volume,
        )
        else -> uiState.volume.coerceIn(0f, 1f)
    }
    val pulseStrength = androidx.compose.animation.core.animateFloatAsState(
        targetValue = audibleVolume,
        animationSpec = motion.smoothSpringSpec(),
        label = "pipelinePulseVolume",
    )
    val shouldAnimateFlow = motion.enabled && !perfMode && uiState.isPlaying && audibleVolume > 0.001f
    val flowPhase = if (shouldAnimateFlow) {
        val flowTransition = rememberInfiniteTransition(label = "pipelineSignalFlow")
        flowTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 2400,
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "pipelineSignalFlowPhase",
        )
    } else null

    val accent = when (uiState.outputStatus) {
        OutputStatus.BIT_PERFECT -> PipelineGreenDot
        OutputStatus.PROCESSING -> PipelineAmberDot
        OutputStatus.LOSSY -> PipelineAmberDot
        OutputStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val onDark = app.dazzit.player.ui.hig.rememberHigColors().isDark
    val seeThrough = app.dazzit.player.ui.hig.LocalCardTransparency.current
    val accentText = remember(accent, onDark, seeThrough) {
        app.dazzit.player.ui.hig.popupReadable(accent, onDark, seeThrough)
    }

    app.dazzit.player.ui.hig.HigSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("xmb_audio_pipeline_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Audio Pipeline",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (uiState.rustFidelityActive) {
                            "Rust Fidelity Authority Active"
                        } else {
                            "Conservative Fallback (Native Core Unloaded)"
                        },
                        style = MonoSmStyle,
                        color = accentText,
                    )
                }
                FidelityStatusPill(status = uiState.outputStatus)
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("pipeline_sheet_close_btn"),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close pipeline")
                }
            }

            // Clean minimalist Reference-style Signal Flow Chart with subtle animated flow lines
            val inPopupGlass = app.dazzit.player.ui.hig.LocalInPopupGlass.current && !perfMode
            val isDarkSurface = app.dazzit.player.ui.hig.rememberHigColors().isDark
            val flowChartBg = if (inPopupGlass) {
                Color(0xFF0E1016).copy(alpha = if (isDarkSurface) 0.54f else 0.78f)
            } else {
                PipelineCanvasBg
            }
            val flowChartBorder = if (inPopupGlass) {
                Color.White.copy(alpha = if (isDarkSurface) 0.12f else 0.18f)
            } else {
                PipelineCanvasBorder
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = flowChartBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, flowChartBorder, RoundedCornerShape(18.dp))
                    .testTag("pipeline_flow_chart"),
            ) {
                val lastHeight = remember { mutableIntStateOf(0) }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp).drawWithContent {
                        drawContent()
                        val phase = flowPhase?.value ?: return@drawWithContent
                        val distance = size.height - lastHeight.intValue
                        if (lastHeight.intValue <= 0 || distance <= 0f) return@drawWithContent
                        val radius = 16.dp.toPx()
                        val y = app.dazzit.player.ui.pipelinePulseY(phase, distance, radius)
                        val x = 9.dp.toPx()
                        val start = 9.dp.toPx()
                        val strength = pulseStrength.value.coerceIn(0f, 1f)
                        val fade = ((radius + minOf(y, distance - y)) / radius).coerceIn(0f, 1f)
                        val color = androidx.compose.ui.graphics.lerp(
                            stages.first().railColor(), stages.last().railColor(),
                            (y / distance).coerceIn(0f, 1f),
                        )
                        val center = start + y
                        val brush = Brush.verticalGradient(
                            listOf(Color.Transparent, color, Color.Transparent),
                            startY = center - radius, endY = center + radius,
                        )
                        val from = Offset(x, maxOf(start, center - radius))
                        val to = Offset(x, minOf(start + distance, center + radius))
                        val alpha = fade * (0.15f + 0.85f * strength)
                        drawLine(brush, from, to, (2f + 9f * strength).dp.toPx(), alpha = alpha * 0.32f)
                        drawLine(brush, from, to, (1f + 2.6f * strength).dp.toPx(), alpha = alpha)
                    },
                ) {
                    stages.forEachIndexed { index, stage ->
                        val nextStage = stages.getOrNull(index + 1)
                        PipelineFlowStageRow(
                            stage = stage,
                            nextStage = nextStage,
                            animated = flowPhase != null,
                            modifier = if (nextStage == null) Modifier.onSizeChanged { lastHeight.intValue = it.height } else Modifier,
                        )
                    }
                }
            }

            // Real-time Stereo dBFS Level Meter + 160-Band Thermal Live Spectrograph + Static Track Spectrogram
            AudioPipelineLiveVisualizers(
                track = uiState.activeTrack,
                positionMs = uiState.positionMs,
                durationMs = uiState.durationMs,
                isPlaying = uiState.isPlaying,
                accent = accent,
            )

            val (scoreCardBg, _) = rememberPopupCardSurface(fallback = MaterialTheme.colorScheme.surfaceContainer)
            val (actionBg, _) = rememberPopupCardSurface(fallback = MaterialTheme.colorScheme.surfaceContainerHigh)
            // Audio Fidelity Score (1 lowest to 10 highest)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = scoreCardBg,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                    .testTag("pipeline_fidelity_score_card"),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "AUDIO FIDELITY SCORE",
                                style = MonoSmStyle,
                                color = accentText,
                            )
                            Text(
                                text = fidelityScore.tierLabel,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.16f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "${fidelityScore.score}",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = accentText,
                                modifier = Modifier.testTag("pipeline_fidelity_score_value"),
                            )
                            Text(
                                text = "/10",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }

                    val fidelityTone = when {
                        fidelityScore.score >= 8 -> app.dazzit.player.ui.hig.HigProgressTone.Success
                        fidelityScore.score >= 5 -> app.dazzit.player.ui.hig.HigProgressTone.Warning
                        else -> app.dazzit.player.ui.hig.HigProgressTone.Critical
                    }
                    app.dazzit.player.ui.hig.HigProgressBar(
                        progress = (fidelityScore.score / 10f).coerceIn(0.1f, 1f),
                        height = 6.dp,
                        tone = fidelityTone,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = fidelityScore.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (fidelityScore.breakdown.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            fidelityScore.breakdown.take(4).forEach { point ->
                                Text(
                                    text = point,
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accent.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .applePressScale(0.97f)
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { showFullAnalysis = true }
                    .testTag("pipeline_open_full_analysis_btn"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GraphicEq,
                        contentDescription = null,
                        tint = accentText,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "Full Audio Analysis",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = actionBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .applePressScale(0.95f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            onDismiss()
                            onOpenEq()
                        }
                        .testTag("pipeline_open_eq_btn"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "Equalizer",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = actionBg,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .applePressScale(0.95f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable {
                            onDismiss()
                            onOpenProbe()
                        }
                        .testTag("pipeline_open_probe_btn"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Usb,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "Hardware Probe",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }

    if (showFullAnalysis) {
        AudioAnalysisSheet(
            track = uiState.activeTrack,
            positionMs = uiState.positionMs,
            durationMs = uiState.durationMs,
            onDismiss = { showFullAnalysis = false },
        )
    }
}

/** Where a DAC's own volume sits in its range. Falls back to the app volume when the DAC reports no range. */
internal fun hardwareVolumeFraction(db: Float, range: app.dazzit.player.core.Uac2VolumeRange?, fallback: Float): Float {
    if (range == null || range.maxDb <= range.minDb) return fallback.coerceIn(0f, 1f)
    return ((db - range.minDb) / (range.maxDb - range.minDb)).coerceIn(0f, 1f)
}

private fun AudioPipelineFlowStage.railColor() = when (tone) {
    PipelineStageTone.LOSSLESS_GREEN -> PipelineGreenDot
    PipelineStageTone.PROCESSED_AMBER -> PipelineAmberDot
    PipelineStageTone.IDLE_MUTED -> PipelineMutedDot
}

@Composable
private fun PipelineFlowStageRow(
    stage: AudioPipelineFlowStage,
    nextStage: AudioPipelineFlowStage?,
    animated: Boolean,
    modifier: Modifier,
) {
    val dotColor = stage.railColor()
    val hasConnectorBelow = nextStage != null
    val density = LocalDensity.current
    val dotGlow = remember(dotColor, animated, density) {
        Brush.radialGradient(
            listOf(dotColor.copy(alpha = if (animated) 0.32f else 0.18f), Color.Transparent),
            center = with(density) { Offset(9.dp.toPx(), 9.dp.toPx()) },
            radius = with(density) { 4.6.dp.toPx() * 2.4f },
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .testTag("pipeline_stage_card_${stage.id}"),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Left vertical timeline rail: glowing dot + subtle animated flowing connector line
        Canvas(
            modifier = Modifier
                .width(18.dp)
                .fillMaxHeight()
                .graphicsLayer(),
        ) {
            val centerX = size.width * 0.5f
            val dotRadius = 4.6.dp.toPx()
            val dotCenterY = 9.dp.toPx()

            // Connector line leading down to the next stage dot
            if (hasConnectorBelow) {
                val lineStartY = dotCenterY
                val lineEndY = size.height + dotCenterY
                if (lineEndY > lineStartY) {
                    drawLine(
                        color = PipelineRailBase,
                        start = Offset(centerX, lineStartY),
                        end = Offset(centerX, lineEndY),
                        strokeWidth = 1.25.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }

            // Soft glow halo behind the status dot
            drawCircle(
                brush = dotGlow,
                radius = dotRadius * 2.4f,
                center = Offset(centerX, dotCenterY),
            )
            // Crisp filled circular node
            drawCircle(
                color = dotColor,
                radius = dotRadius,
                center = Offset(centerX, dotCenterY),
            )
        }

        // Right text column: muted stage label + crisp white monospaced details
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (hasConnectorBelow) 20.dp else 2.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = stage.label,
                color = PipelineLabelMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Normal,
            )
            Text(
                text = stage.detailLine,
                color = PipelineTextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}
