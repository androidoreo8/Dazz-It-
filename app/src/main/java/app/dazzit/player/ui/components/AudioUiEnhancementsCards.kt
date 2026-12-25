package app.dazzit.player.ui.components

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.core.HeadphoneJackOverride
import app.dazzit.player.stream.QobuzClient
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.launch

/**
 * Displays the active audio path clearly (Direct USB Exclusive / Android 14+ Bit-Perfect Mixer /
 * DAP Internal Direct / Shared Android Mixer) and greys out toggles that don't apply to it.
 */
@Composable
fun AudioPathStatusAndControlsCard(
    tierABitPerfectEnabled: Boolean,
    tierBUsbExclusiveEnabled: Boolean,
    usbDacConnected: Boolean,
    dapDirectEnabled: Boolean,
    playAlongsideOtherApps: Boolean,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val colors = rememberHigColors()
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsState()

    val isDirectUsbActive = tierBUsbExclusiveEnabled && usbDacConnected
    val isAndroid14BitPerfect = !isDirectUsbActive && tierABitPerfectEnabled && Build.VERSION.SDK_INT >= 34
    val isDapDirectActive = !isDirectUsbActive && !isAndroid14BitPerfect && dapDirectEnabled
    val pathTitle = when {
        isDirectUsbActive -> "Direct USB Exclusive (UAC)"
        isAndroid14BitPerfect -> "Android 14+ Bit-Perfect Mixer"
        isDapDirectActive -> "DAP Internal Direct Output"
        else -> "Shared Android Mixer"
    }
    val pathDetail = when {
        isDirectUsbActive -> "Bypasses Android mixer directly to connected USB DAC."
        isAndroid14BitPerfect -> "Requests OS bit-perfect mixer attributes (API 34+)."
        isDapDirectActive -> "Routes to internal wired output for vendor SRC-free DAP paths."
        else -> "Standard Android audio path (resampling/mixing may occur)."
    }

    val jackOverrideApplies = !isDirectUsbActive
    val mqaApplies = isDirectUsbActive || isDapDirectActive || isAndroid14BitPerfect

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("audio_path_status_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "ACTIVE PATH · $pathTitle",
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = pathDetail,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryLabel,
        )
        if (playAlongsideOtherApps && (isDirectUsbActive || isAndroid14BitPerfect)) {
            Text(
                text = "Play Alongside Other Apps does not apply while Bit-Perfect / Direct USB is active.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (jackOverrideApplies) 1f else 0.45f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (jackOverrideApplies) {
                    "Headphone Jack Route Override"
                } else {
                    "Headphone Jack Route Override (inactive on Direct USB)"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.label,
            )
            HigSegmentedControl(
                options = HeadphoneJackOverride.entries.map { it.label },
                selectedIndex = prefs.headphoneJackOverride.ordinal,
                onSelect = { idx ->
                    if (jackOverrideApplies) {
                        AudioUiEnhancementPrefs.update(ctx) {
                            it.copy(headphoneJackOverride = HeadphoneJackOverride.entries[idx])
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_headphone_jack_override"),
            )
        }

        HigToggleRow(
            title = if (mqaApplies) {
                "MQA Passthrough Reporting"
            } else {
                "MQA Passthrough Reporting (requires direct path)"
            },
            checked = prefs.mqaPassthroughReporting,
            onCheckedChange = { on ->
                if (mqaApplies) {
                    AudioUiEnhancementPrefs.update(ctx) { it.copy(mqaPassthroughReporting = on) }
                }
            },
            modifier = Modifier
                .alpha(if (mqaApplies) 1f else 0.45f)
                .testTag("settings_mqa_passthrough_toggle"),
        )
    }
}

@Composable
fun DisplayArtworkAndVolumeTogglesCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsState()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HigToggleRow(
            title = "Fit Artwork (No Crop)",
            subtitle = "Shows full track artwork using fit scaling instead of cropping.",
            checked = prefs.fitArtworkNoCrop,
            onCheckedChange = { on ->
                AudioUiEnhancementPrefs.update(ctx) { it.copy(fitArtworkNoCrop = on) }
            },
            modifier = Modifier.testTag("settings_fit_artwork_toggle"),
        )
        HigToggleRow(
            title = "Drag-Only Volume Sliders",
            subtitle = "Requires horizontal drag to change volume, ignoring stray taps.",
            checked = prefs.dragOnlyVolumeSliders,
            onCheckedChange = { on ->
                AudioUiEnhancementPrefs.update(ctx) { it.copy(dragOnlyVolumeSliders = on) }
            },
            modifier = Modifier.testTag("settings_drag_only_volume_toggle"),
        )
    }
}

@Composable
fun QobuzStreamingSettingsCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = rememberHigColors()
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsState()
    var tokenDraft by remember(prefs.qobuzAuthToken) { mutableStateOf(prefs.qobuzAuthToken) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_qobuz_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HigToggleRow(
            title = "Direct Qobuz Hi-Res",
            subtitle = "Stream lossless up to 24-bit/192 kHz with your Qobuz auth token.",
            checked = prefs.qobuzEnabled,
            onCheckedChange = { on ->
                AudioUiEnhancementPrefs.update(ctx) { it.copy(qobuzEnabled = on) }
            },
            modifier = Modifier.testTag("settings_qobuz_toggle"),
        )
        if (prefs.qobuzEnabled) {
            OutlinedTextField(
                value = tokenDraft,
                onValueChange = { tokenDraft = it },
                label = { Text("Qobuz Auth Token") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_qobuz_token_input"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HigButton(
                    text = if (checking) "Checking…" else "Save & Verify",
                    style = HigButtonStyle.Filled,
                    size = HigButtonSize.Small,
                    onClick = {
                        AudioUiEnhancementPrefs.update(ctx) { it.copy(qobuzAuthToken = tokenDraft.trim()) }
                        checking = true
                        scope.launch {
                            val res = QobuzClient.verifyAuthToken(tokenDraft)
                            checking = false
                            statusText = when {
                                res.valid -> "Signed in as ${res.displayName} (${res.subscriptionLabel})"
                                !res.regionNotice.isNullOrBlank() -> res.regionNotice
                                else -> res.error ?: "Verification failed."
                            }
                        }
                    },
                )
            }
            statusText?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel)
            }
        }
    }
}
