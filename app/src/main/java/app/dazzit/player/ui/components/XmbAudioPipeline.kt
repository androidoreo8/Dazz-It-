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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.South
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AudioAnalysisEngine
import app.dazzit.player.core.MixerBehavior
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.core.VolumeMode
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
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

/**
 * Pure telemetry mapper inspired by Auris lossless-first signal-path diagnostics.
 * Read-only: OutputStatus remains decided exclusively by rust-core/src/fidelity.rs.
 */
object XmbAudioPipelineTelemetry {
    fun buildNodes(uiState: DazzitUiState): List<AudioPipelineNodeUi> {
        val track = uiState.activeTrack
        val isPeer = track?.id?.startsWith("peer:") == true
        val srcDetail = if (track == null) {
            "Idle"
        } else {
            val khz = if (track.format.sampleRate % 1000 == 0) {
                "${track.format.sampleRate / 1000}k"
            } else {
                String.format(Locale.US, "%.1fk", track.format.sampleRate / 1000f)
            }
            val codecLabel = if (isPeer) "PCM" else track.codec.name
            "$codecLabel ${track.format.bitDepth}/$khz"
        }
        val srcSecondary = if (track == null) {
            "No active source loaded"
        } else {
            val decoder = when {
                isPeer -> "BPA1 Native PCM"
                track.videoId != null -> "InnerTube / NewPipe (${track.codec.name})"
                track.codec.isDsd() -> "Direct DSD / DsdFilter"
                uiState.usbDacName != null && uiState.settings.tierBUsbExclusiveEnabled -> "Rust Symphonia / Native"
                else -> "MediaCodec / Symphonia"
            }
            val kbpsText = if (track.bitrateKbps > 0) "${track.bitrateKbps} kbps" else "Variable"
            val bufText = if (uiState.streamBufferMs > 0) " · ${uiState.streamBufferMs}ms buf" else ""
            "$decoder · $kbpsText$bufText"
        }

        val extras = uiState.dspExtras()
        val dspActive = DspChainComposer.changesAudio(
            peqEnabled = uiState.eqEnabled,
            peqPreset = uiState.eqPreset,
            extras = extras,
        )
        val dspDetail = when {
            uiState.settings.graphicEqEnabled && dspActive -> "10-GEQ 32f"
            uiState.eqEnabled && dspActive -> "PEQ 32f"
            uiState.settings.tuning432.enabled && dspActive -> "432Hz 32f"
            uiState.settings.tubeAmp.enabled && dspActive -> "Tube 32f"
            uiState.settings.toneEnabled && dspActive -> "Tone 32f"
            uiState.settings.ditherSettings.enabled && dspActive -> "Dither"
            else -> "32f Bypass"
        }
        val dspSecondary = buildString {
            append(
                when {
                    uiState.settings.graphicEqEnabled -> "10-Band GEQ Active"
                    uiState.eqEnabled -> "PEQ: ${uiState.eqPreset.name} (${String.format(Locale.US, "%+.1f", uiState.eqPreset.preampDb)} dB)"
                    else -> "EQ Flat / Bypassed"
                },
            )
            if (uiState.settings.toneEnabled) {
                append(" · Bass ${String.format(Locale.US, "%+.1f", uiState.settings.bassDb)} / Treble ${String.format(Locale.US, "%+.1f", uiState.settings.trebleDb)}")
            }
            if (uiState.settings.tuning432.enabled) {
                append(if (uiState.settings.tuning432.speedChangeEnabled) " · 432Hz Varispeed" else " · 432Hz Pitch")
            }
            if (uiState.settings.tubeAmp.enabled) {
                append(" · ${uiState.settings.tubeAmp.topology.title}")
            }
            val ditherLabel = if (uiState.settings.ditherSettings.enabled) {
                "${uiState.settings.ditherSettings.shape.title} ${uiState.settings.ditherSettings.bitDepth.title}"
            } else {
                "Off"
            }
            append(" · Dither $ditherLabel")
        }

        val facts = uiState.outputFacts
        val routeDetail = when {
            uiState.usbDacName != null && uiState.settings.tierBUsbExclusiveEnabled -> "Tier B USB"
            facts?.mixerBehaviorGranted == MixerBehavior.BIT_PERFECT -> "Tier A Direct"
            uiState.usbDacName != null -> "USB AudioTrack"
            else -> "AudioTrack"
        }
        val routeSecondary = when {
            uiState.usbDacName != null && uiState.settings.tierBUsbExclusiveEnabled ->
                "Exclusive USBDEVFS Isochronous · ${uiState.usbSelectedAltSummary ?: "Direct PCM/DSD"}"
            facts?.mixerBehaviorGranted == MixerBehavior.BIT_PERFECT ->
                "Android 14+ Bit-Perfect Mixer Attributes"
            facts != null ->
                "Managed Mixer (${facts.mixerBehaviorGranted.name}) · Effects: ${if (facts.effectsActive) "On" else "Off"}"
            else -> "Android Managed AudioTrack"
        }

        val dacDetail = when {
            uiState.usbLockedRateHz != null -> "${uiState.usbLockedRateHz / 1000}k Lock"
            uiState.usbDacName != null -> uiState.usbDacName
            else -> uiState.activeOutputDeviceName
        }
        val volSummary = when {
            facts?.volumeMode == VolumeMode.HARDWARE && uiState.usbHardwareVolumeRange != null ->
                "UAC2 Hardware ${String.format(Locale.US, "%+.1f", uiState.usbHardwareVolumeDb)} dB" +
                    if (uiState.usbHardwareMuted) " (Muted)" else ""
            else -> "Gain ${(uiState.volume * 100f).roundToInt()}% (${facts?.volumeMode?.name ?: "SYSTEM"})"
        }
        val dacSecondary = buildString {
            append(uiState.usbDacName ?: uiState.activeOutputDeviceName)
            append(" · ")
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
                highlighted = uiState.usbDacName != null,
                secondaryDetail = dacSecondary,
                badgeText = if (uiState.usbDacName != null) "USB" else "DEVICE",
            ),
        )
    }
}

/**
 * Auris-inspired Sony XMB Audio Pipeline Modal Sheet triggered from the swiping XMB dock.
 * Displays real-time Source -> Float DSP -> Mixer/USB Route -> Hardware Sink telemetry
 * with read-only OutputStatus verified by rust-core/src/fidelity.rs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XmbAudioPipelineSheet(
    uiState: DazzitUiState,
    onDismiss: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenProbe: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val motion = LocalDazzitMotion.current
    val nodes = remember(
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
        uiState.outputFacts,
        uiState.outputStatus,
        uiState.usbDacName,
        uiState.usbLockedRateHz,
        uiState.usbSelectedAltSummary,
        uiState.usbHardwareVolumeDb,
        uiState.usbHardwareMuted,
        uiState.volume,
        uiState.streamBufferMs,
        uiState.settings.tierBUsbExclusiveEnabled,
        uiState.activeOutputDeviceName,
    ) {
        XmbAudioPipelineTelemetry.buildNodes(uiState)
    }

    val fidelityScore = remember(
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
        uiState.volume,
        uiState.settings.tierBUsbExclusiveEnabled,
        uiState.directDsdPath,
        uiState.streamUnderruns,
    ) {
        val dspChanged = DspChainComposer.changesAudio(
            peqEnabled = uiState.eqEnabled,
            peqPreset = uiState.eqPreset,
            extras = uiState.dspExtras(),
        )
        AudioAnalysisEngine.computeFidelityScore(
            status = uiState.outputStatus,
            facts = uiState.outputFacts,
            track = uiState.activeTrack,
            dspActive = dspChanged,
            appVolume = uiState.volume,
            usbTakeoverEnabled = uiState.settings.tierBUsbExclusiveEnabled,
            directDsdPath = uiState.directDsdPath,
            streamUnderruns = uiState.streamUnderruns,
        )
    }

    val pulseTransition = rememberInfiniteTransition(label = "xmbPipelineSheetPulse")
    val pulsePos by pulseTransition.animateFloat(
        initialValue = -0.2f,
        targetValue = 1.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (uiState.isPlaying) 2200 else 4400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pipelineSheetPulsePos",
    )

    val accent = when (uiState.outputStatus) {
        OutputStatus.BIT_PERFECT -> MaterialTheme.colorScheme.primary
        OutputStatus.PROCESSING -> MaterialTheme.colorScheme.tertiary
        OutputStatus.LOSSY -> MaterialTheme.colorScheme.secondary
        OutputStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = null,
        modifier = Modifier.testTag("xmb_audio_pipeline_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        color = accent,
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

            // Animated Sony XMB pulse signal track
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp),
            ) {
                val w = size.width
                val y = size.height * 0.5f
                drawLine(
                    color = accent.copy(alpha = 0.22f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 3f,
                )
                if (motion.enabled && uiState.isPlaying) {
                    val centerPx = w * pulsePos
                    val span = w * 0.28f
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, accent.copy(alpha = 0.95f), Color.Transparent),
                            startX = centerPx - span,
                            endX = centerPx + span,
                        ),
                        start = Offset((centerPx - span).coerceAtLeast(0f), y),
                        end = Offset((centerPx + span).coerceAtMost(w), y),
                        strokeWidth = 4f,
                    )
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

            // Audio Fidelity Score (1 lowest to 10 highest)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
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
                                color = accent,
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
                                color = accent,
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

                    LinearProgressIndicator(
                        progress = { (fidelityScore.score / 10f).coerceIn(0.1f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = accent,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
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
                                    text = "• $point",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            nodes.forEachIndexed { index, node ->
                val nodeTint = if (node.highlighted) accent else MaterialTheme.colorScheme.onSurfaceVariant
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (node.highlighted) accent.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            RoundedCornerShape(16.dp),
                        )
                        .testTag("pipeline_stage_card_${node.id}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(nodeTint.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = node.icon,
                                contentDescription = node.stageTitle,
                                tint = nodeTint,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = node.stageTitle,
                                    style = MonoSmStyle,
                                    color = nodeTint,
                                )
                                if (node.badgeText.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(nodeTint.copy(alpha = 0.14f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = node.badgeText,
                                            style = MonoSmStyle,
                                            color = nodeTint,
                                        )
                                    }
                                }
                            }
                            Text(
                                text = node.stageDetail,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = node.secondaryDetail,
                                style = MonoMdStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (index < nodes.lastIndex) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.South,
                            contentDescription = null,
                            tint = accent.copy(alpha = 0.55f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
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
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
}
