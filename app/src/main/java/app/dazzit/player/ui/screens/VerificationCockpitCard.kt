package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.BuildConfig
import app.dazzit.player.core.usb.UsbFormat
import app.dazzit.player.data.CheckResult
import app.dazzit.player.data.LiveSignalState
import app.dazzit.player.data.VerificationCatalog
import app.dazzit.player.data.VerificationPhase
import app.dazzit.player.data.VerificationTelemetry
import app.dazzit.player.hardware.SigningFingerprintHelper
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.outlined.Key

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VerificationCockpitCard(
    uiState: DazzitUiState,
    oauthSignedIn: Boolean,
    onCycleCheck: (String) -> Unit,
    onResetChecklist: () -> Unit,
    buildVerificationReport: () -> String,
    onShowTransientStatus: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val stored = uiState.settings.verificationChecklist
    val expandedPhases = remember {
        mutableStateMapOf(
            VerificationPhase.P3_USB_PCM to false,
            VerificationPhase.P3_5_DSD to false,
            VerificationPhase.P4_1_STREAMING to true,
        )
    }

    val telemetry = remember(
        uiState.rustFidelityActive,
        uiState.rustCoreHello,
        uiState.usbDacName,
        uiState.usbDacInfo,
        uiState.usbSupportedRatesHz,
        uiState.opusReport,
        uiState.savedSongCount,
        oauthSignedIn,
    ) {
        val rawDsdAlt = uiState.usbDacInfo?.let { UsbFormat.selectDsdAlt(it, 2) } != null
        VerificationTelemetry(
            rustAuthorityActive = uiState.rustFidelityActive,
            rustHello = uiState.rustCoreHello,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidSdk = Build.VERSION.SDK_INT,
            usbDacName = uiState.usbDacName,
            usbSupportedRatesHz = uiState.usbSupportedRatesHz,
            usbHasRawDsdAlt = rawDsdAlt,
            usbHasHardwareVolume = uiState.usbDacInfo?.hasHardwareVolume == true,
            opusReport = uiState.opusReport,
            oauthSignedIn = oauthSignedIn,
            oauthModeLabel = "InnerTube Cookie",
            savedSongCount = uiState.savedSongCount,
        )
    }

    val totalPassed = VerificationCatalog.items.count {
        CheckResult.fromStoredName(stored[it.id]) == CheckResult.PASSED
    }
    val totalItems = VerificationCatalog.items.size

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("probe_verification_cockpit_card"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Rust Fidelity Authority Banner
            val authorityTint = if (uiState.rustFidelityActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.tertiary
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(authorityTint.copy(alpha = 0.12f))
                    .border(1.dp, authorityTint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("probe_rust_authority_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (uiState.rustFidelityActive) {
                        Icons.Outlined.VerifiedUser
                    } else {
                        Icons.Outlined.WarningAmber
                    },
                    contentDescription = if (uiState.rustFidelityActive) {
                        "Rust fidelity authority active"
                    } else {
                        "Fallback fidelity mode"
                    },
                    tint = authorityTint,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (uiState.rustFidelityActive) {
                            "RUST FIDELITY AUTHORITY ACTIVE"
                        } else {
                            "FALLBACK MODE, BIT-PERFECT DISABLED"
                        },
                        style = MonoSmStyle,
                        color = authorityTint,
                    )
                    Text(
                        text = if (uiState.rustFidelityActive) {
                            "Playback status is decided by the audio engine."
                        } else {
                            "Native audio engine is not included here. Lossless playback plays as Processing."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Header row with overall progress counter
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DEVICE VERIFICATION",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Readiness",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        text = "$totalPassed of $totalItems PASSED",
                        style = MonoSmStyle,
                        color = if (totalPassed == totalItems) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("probe_verification_progress_badge"),
                    )
                }
            }

            // Expandable phase groups
            VerificationPhase.entries.forEach { phase ->
                val phaseItems = VerificationCatalog.itemsFor(phase)
                val passedInPhase = phaseItems.count {
                    CheckResult.fromStoredName(stored[it.id]) == CheckResult.PASSED
                }
                val isExpanded = expandedPhases[phase] == true

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable { expandedPhases[phase] = !isExpanded }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("probe_verify_phase_${phase.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = phase.code,
                                style = MonoMdStyle,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = phase.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = phase.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "$passedInPhase of ${phaseItems.size}",
                            style = MonoSmStyle,
                            color = if (passedInPhase == phaseItems.size) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        Icon(
                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (isExpanded) "Collapse ${phase.title}" else "Expand ${phase.title}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    AnimatedVisibility(
                        visible = isExpanded,
                        enter = expandVertically(spring()) + fadeIn(),
                        exit = shrinkVertically(spring()) + fadeOut(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (phase == VerificationPhase.P4_1_STREAMING) {
                                HorizontalDivider(
                                    thickness = app.dazzit.player.ui.hig.higHairline(),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceContainer.cardVeil(0.55f))
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("probe_p41_readiness_strip"),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        ReadinessTag("Opus: ${uiState.opusReport}")
                                        ReadinessTag("Buffer: ${uiState.streaming.mode.name}")
                                        ReadinessTag("Prefer Local: ${if (uiState.streaming.preferLocal) "ON" else "OFF"}")
                                        ReadinessTag("Mixed Queue: ${if (uiState.streaming.mixed) "ON" else "OFF"}")
                                        ReadinessTag("Saved: ${uiState.savedSongCount}")
                                        val statusLabel = when (uiState.outputStatus) {
                                            app.dazzit.player.core.OutputStatus.BIT_PERFECT -> "Bit-Perfect"
                                            app.dazzit.player.core.OutputStatus.PROCESSING -> "Processing"
                                            app.dazzit.player.core.OutputStatus.LOSSY -> "Lossy"
                                            app.dazzit.player.core.OutputStatus.IDLE -> "Idle"
                                        }
                                        ReadinessTag("Status: $statusLabel")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val fp = SigningFingerprintHelper.readSigningFingerprint(context)
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Dazz It! OAuth SHA-1", fp.formattedClipboardText()))
                                            onShowTransientStatus("Copied OAuth SHA-1")
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("probe_copy_oauth_sha1_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Key,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text("Copy OAuth SHA-1")
                                    }
                                }
                            }
                            phaseItems.forEach { item ->
                                HorizontalDivider(
                                    thickness = app.dazzit.player.ui.hig.higHairline(),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                )
                                val result = CheckResult.fromStoredName(stored[item.id])
                                val live = VerificationCatalog.liveSignalFor(item.id, telemetry)
                                val resultTint = when (result) {
                                    CheckResult.PASSED -> MaterialTheme.colorScheme.primary
                                    CheckResult.FAILED -> MaterialTheme.colorScheme.error
                                    CheckResult.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .clickable { onCycleCheck(item.id) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("probe_verify_item_${item.id}"),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = when (result) {
                                            CheckResult.PASSED -> Icons.Filled.CheckCircle
                                            CheckResult.FAILED -> Icons.Filled.Error
                                            CheckResult.PENDING -> Icons.Outlined.RadioButtonUnchecked
                                        },
                                        contentDescription = "${item.title}: ${result.label}",
                                        tint = resultTint,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(20.dp),
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = result.label.uppercase(),
                                                style = MonoSmStyle,
                                                color = resultTint,
                                            )
                                        }
                                        Text(
                                            text = item.criteria,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (item.ownerBenchVerified) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f))
                                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = "TP65 VERIFIED",
                                                        style = MonoSmStyle,
                                                        color = MaterialTheme.colorScheme.secondary,
                                                    )
                                                }
                                            }
                                            if (live != null) {
                                                val liveTint = when (live.state) {
                                                    LiveSignalState.READY -> MaterialTheme.colorScheme.primary
                                                    LiveSignalState.AWAITING -> MaterialTheme.colorScheme.tertiary
                                                    LiveSignalState.BLOCKED -> MaterialTheme.colorScheme.error
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(liveTint.copy(alpha = 0.14f))
                                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                                ) {
                                                    Text(
                                                        text = "LIVE ${live.label}",
                                                        style = MonoSmStyle,
                                                        color = liveTint,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Export & Reset actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        val report = buildVerificationReport()
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Dazz It! verification report", report))
                        onShowTransientStatus("Verification report copied")
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("probe_copy_verification_report_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text("Copy Verification Report")
                }
                OutlinedButton(
                    onClick = onResetChecklist,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("probe_reset_verification_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "Reset checklist",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadinessTag(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Text(
            text = label,
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
