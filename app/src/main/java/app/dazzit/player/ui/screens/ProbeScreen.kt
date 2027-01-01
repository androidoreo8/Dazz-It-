package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.RenegotiationStatusPill
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProbeScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onPingCore: () -> Unit,
    onScanOutputs: () -> Unit,
    onTryBitPerfect: (Int?) -> Unit,
    onClearBitPerfect: () -> Unit,
    onReadUsbDescriptors: (Boolean) -> Unit,
    onPlayUsbTestTone: (Int, Int, Boolean) -> Unit,
    onAllowDopFallback: (Boolean) -> Unit = {},
    onSetUsbTakeoverEnabled: (Boolean) -> Unit = {},
    onReadUsbHardwareVolume: () -> Unit = {},
    onSetUsbHardwareVolumeDb: (Float) -> Unit = {},
    onSetUsbHardwareMute: (Boolean) -> Unit = {},
    oauthSignedIn: Boolean = false,
    onCycleVerificationCheck: (String) -> Unit = {},
    onResetVerificationChecklist: () -> Unit = {},
    buildVerificationReport: () -> String = { uiState.probeLog },
    onShowTransientStatus: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val directCheck = rememberDirectCheck(uiState.isPlaying)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("probe_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text("USB DAC Probe", style = MaterialTheme.typography.headlineSmall)
                },
                actions = {
                    RenegotiationStatusPill(
                        playbackState = uiState.playbackState,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                    FidelityStatusPill(
                        status = uiState.outputStatus,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Dazz It! report", uiState.probeLog))
                            onShowTransientStatus("Copied report")
                        },
                        modifier = Modifier.testTag("probe_copy_report_button"),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy report")
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    VerificationCockpitCard(
                        uiState = uiState,
                        oauthSignedIn = oauthSignedIn,
                        onCycleCheck = onCycleVerificationCheck,
                        onResetChecklist = onResetVerificationChecklist,
                        buildVerificationReport = buildVerificationReport,
                        onShowTransientStatus = onShowTransientStatus,
                    )
                }
                item {
                    directCheck()
                }
                item {
                    Text("ANDROID AUDIO", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(onClick = onPingCore, modifier = Modifier.weight(1f)) {
                            Text("Ping Core")
                        }
                        Button(onClick = onScanOutputs, modifier = Modifier.weight(1f)) {
                            Text("Scan Outputs")
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { onTryBitPerfect(null) }, modifier = Modifier.weight(1f)) {
                            Text("BP: Highest")
                        }
                        OutlinedButton(onClick = { onTryBitPerfect(44_100) }, modifier = Modifier.weight(1f)) {
                            Text("BP: 44.1k")
                        }
                        OutlinedButton(onClick = { onTryBitPerfect(96_000) }, modifier = Modifier.weight(1f)) {
                            Text("BP: 96k")
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = onClearBitPerfect, modifier = Modifier.fillMaxWidth()) {
                        Text("Clear Bit-Perfect Request")
                    }
                }

                item {
                    Text(
                        "USB AUDIO",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { onReadUsbDescriptors(false) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("probe_usb_read_safe_button"),
                        ) {
                            Text("Read USB Descriptors")
                        }
                        FilledTonalButton(
                            onClick = { onReadUsbDescriptors(true) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("probe_usb_takeover_button"),
                        ) {
                            Text("Claim DAC")
                        }
                    }
                }

                item {
                    val volRange = uiState.usbHardwareVolumeRange
                    val minDb = volRange?.minDb ?: -60f
                    val maxDb = minOf(0f, volRange?.maxDb ?: 0f).coerceAtLeast(minDb + 0.001f)
                    var draftDb by remember(uiState.usbHardwareVolumeDb, minDb, maxDb) {
                        mutableFloatStateOf(uiState.usbHardwareVolumeDb.coerceIn(minDb, maxDb))
                    }
                    val dacInfo = uiState.usbDacInfo
                    val hasRealUsbConnected = uiState.usbDacName != null

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Usb,
                                        contentDescription = "USB DAC",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column {
                                        Text(
                                            text = "DAC VOLUME",
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = uiState.usbDacName ?: "No DAC connected",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = onReadUsbHardwareVolume,
                                    modifier = Modifier.testTag("probe_usb_read_vol_button"),
                                ) {
                                    Text("Read HW Vol")
                                }
                            }

                            if (dacInfo != null) {
                                val chDesc = if (dacInfo.volumeChannels.isEmpty()) "Master (ch 0)"
                                else "ch ${dacInfo.volumeChannels.joinToString(", ")}"
                                Text(
                                    text = "UAC ${dacInfo.uacVersion}.0, FU ${dacInfo.featureUnitId ?: "-"}, $chDesc, " +
                                        "hardware volume ${if (dacInfo.hasHardwareVolume) "yes" else "no"}, mute ${if (dacInfo.hasHardwareMute) "yes" else "no"}",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val rawDsdAlt = app.dazzit.player.core.usb.UsbFormat.selectDsdAlt(dacInfo, 2)
                                val dopReady = 176_400 in uiState.usbSupportedRatesHz &&
                                    app.dazzit.player.core.usb.UsbFormat.selectPcmAlt(dacInfo, 24, 2) != null
                                val dsdCapLabel = buildString {
                                    if (rawDsdAlt != null) {
                                        append("Native DSD: alt ${rawDsdAlt.altSetting} (${rawDsdAlt.subslotBytes}B)")
                                    } else {
                                        append("Native DSD: none")
                                    }
                                    append(", ")
                                    append(if (dopReady) "DoP carrier available" else "DoP unconfirmed")
                                }
                                Text(
                                    text = dsdCapLabel,
                                    style = MonoSmStyle,
                                    color = if (rawDsdAlt != null || dopReady) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.testTag("probe_usb_dsd_capabilities"),
                                )
                            }

                            if (uiState.usbLockedRateHz != null || uiState.usbSelectedAltSummary != null || uiState.streamBufferMs > 0 || uiState.streamUnderruns > 0) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("probe_stream_telemetry_card"),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = buildString {
                                            append("Buffer ${uiState.streamBufferMs} ms, ${uiState.streamUnderruns} underruns")
                                            uiState.usbSelectedAltSummary?.let { append(", $it") }
                                            uiState.usbLockedRateHz?.let { append(", ${it / 1000.0} kHz") }
                                        },
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            if (uiState.usbSupportedRatesHz.isNotEmpty()) {
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("probe_usb_rates_row"),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    uiState.usbSupportedRatesHz.forEach { rateHz ->
                                        val isLocked = uiState.usbLockedRateHz == rateHz
                                        val label = if (rateHz % 1000 == 0) "${rateHz / 1000}k"
                                        else String.format(Locale.US, "%.1fk", rateHz / 1000.0)
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isLocked) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerLow
                                            },
                                        ) {
                                            Text(
                                                text = label,
                                                style = MonoSmStyle,
                                                color = if (isLocked) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            if (hasRealUsbConnected && uiState.usbTakeoverEnabled) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Allow DoP fallback")
                                        Text("DAC must support DoP.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    app.dazzit.player.ui.hig.HigSwitch(checked = uiState.allowDopFallback, onCheckedChange = onAllowDopFallback)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Force USB Takeover",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = "Lower DAC volume before enabling.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                app.dazzit.player.ui.hig.HigSwitch(
                                    checked = uiState.usbTakeoverEnabled,
                                    onCheckedChange = onSetUsbTakeoverEnabled,
                                    modifier = Modifier.testTag("probe_usb_takeover_switch"),
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = if (uiState.usbHardwareMuted) {
                                            Icons.AutoMirrored.Outlined.VolumeOff
                                        } else {
                                            Icons.AutoMirrored.Outlined.VolumeUp
                                        },
                                        contentDescription = if (uiState.usbHardwareMuted) "Muted" else "Volume",
                                        tint = if (uiState.usbHardwareMuted) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = String.format(Locale.US, "HW Gain: %+.2f dB", draftDb),
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("Mute", style = MaterialTheme.typography.bodyMedium)
                                    app.dazzit.player.ui.hig.HigSwitch(
                                        checked = uiState.usbHardwareMuted,
                                        onCheckedChange = onSetUsbHardwareMute,
                                        enabled = hasRealUsbConnected && dacInfo?.hasHardwareMute == true && uiState.usbLockedRateHz == null,
                                        modifier = Modifier.testTag("probe_usb_mute_switch"),
                                    )
                                }
                            }

                            HigSlider(
                                value = draftDb,
                                onValueChange = { draftDb = it },
                                onValueChangeFinished = { onSetUsbHardwareVolumeDb(draftDb) },
                                valueRange = minDb..maxDb,
                                enabled = hasRealUsbConnected && volRange != null && dacInfo?.hasHardwareVolume == true && uiState.usbLockedRateHz == null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("probe_usb_vol_slider"),
                            )
                            Text(
                                text = if (volRange != null) {
                                    String.format(
                                        Locale.US,
                                        "Range: %.2f dB to %.2f dB (step %.3f dB)",
                                        volRange.minDb,
                                        volRange.maxDb,
                                        volRange.stepDb,
                                    )
                                } else {
                                    "Connect DAC to read."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item {
                    var feedbackPacing by remember { mutableStateOf(true) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(
                                    "1 kHz Tone",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    "Feedback Pacing",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            app.dazzit.player.ui.hig.HigSwitch(
                                checked = feedbackPacing,
                                onCheckedChange = { feedbackPacing = it },
                                modifier = Modifier.testTag("probe_tone_feedback_switch"),
                            )
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                Triple("44.1k/16", 44_100, 16),
                                Triple("96k/24", 96_000, 24),
                                Triple("192k/24", 192_000, 24),
                                Triple("384k/32", 384_000, 32),
                                Triple("768k/32", 768_000, 32),
                            ).forEach { (label, rate, bits) ->
                                OutlinedButton(
                                    onClick = { onPlayUsbTestTone(rate, bits, feedbackPacing) },
                                    modifier = Modifier.testTag("probe_tone_${rate}_${bits}"),
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        "DIAGNOSTIC LOG",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                            .padding(14.dp)
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        SelectionContainer {
                            Text(
                                text = uiState.probeLog,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}
