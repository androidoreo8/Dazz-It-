package app.dazzit.player.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.OutputDeviceType
import app.dazzit.player.core.dsp.CrossfeedLevel
import app.dazzit.player.ui.hig.HigAlertDialog
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType

private const val PURE_MODE_NOTE = "Turns off everything that changes the sound. Your settings come back when you turn it off."
internal const val PAUSED_BY_PURE_MODE = "Paused by Pure Mode"

internal fun Modifier.pureModeDim(paused: Boolean): Modifier =
    if (paused) graphicsLayer { alpha = 0.55f } else this

/** When Pure Mode is on, returns a lambda that asks to turn it off; null otherwise. */
@Composable
internal fun rememberPureModeOffPrompt(): (() -> Unit)? {
    val vm = LocalAudioTools.current ?: return null
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    if (!state.settings.pureMode) return null
    var show by remember { mutableStateOf(false) }
    if (show) {
        HigAlertDialog(
            onDismissRequest = { show = false },
            title = { Text("Pure Mode is on") },
            text = { Text("Turn off Pure Mode to use this setting?") },
            confirmButton = {
                HigButton(
                    text = "Turn off",
                    onClick = {
                        show = false
                        vm.setPureMode(false)
                    },
                    style = HigButtonStyle.Filled,
                )
            },
            dismissButton = {
                HigButton(
                    text = "Keep on",
                    onClick = { show = false },
                    style = HigButtonStyle.Gray,
                )
            },
        )
    }
    return { show = true }
}

@Composable
internal fun PureModeRow() {
    val vm = LocalAudioTools.current ?: return
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    if (LocalGroupedRows.current) {
        SettingsSwitchRow(Icons.Outlined.Spa, "Pure Mode", state.settings.pureMode, "pure_mode_toggle", onToggle = vm::setPureMode)
        return
    }
    HigToggleRow(
        "Pure Mode",
        state.settings.pureMode,
        vm::setPureMode,
        modifier = Modifier.testTag("pure_mode_toggle"),
        subtitle = PURE_MODE_NOTE,
    )
}

@Composable
internal fun CrossfeedRow() {
    val vm = LocalAudioTools.current ?: return
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    val settings = state.settings
    val replaced = state.dspExtras().dazzmosphere.enabled
    val promptOff = rememberPureModeOffPrompt()
    val pure = promptOff != null
    val detail = when {
        pure -> PAUSED_BY_PURE_MODE
        replaced && settings.crossfeed != CrossfeedLevel.OFF -> "Paused"
        else -> settings.crossfeed.title
    }
    AudioToolRow("Crossfeed", detail, Icons.Outlined.Headphones) {
        HigSegmentedControl(
            options = CrossfeedLevel.entries.map { it.title },
            selectedIndex = settings.crossfeed.ordinal,
            onSelect = { if (promptOff != null) promptOff() else vm.setCrossfeed(CrossfeedLevel.entries[it]) },
            modifier = Modifier.fillMaxWidth().pureModeDim(pure).testTag("crossfeed_level"),
        )
        Text(
            when {
                pure -> PAUSED_BY_PURE_MODE
                replaced -> "Dazzmosphere takes over while it is on."
                state.activeOutputDeviceType == OutputDeviceType.SPEAKER && settings.crossfeed != CrossfeedLevel.OFF ->
                    "Starts when you connect headphones."
                else -> "Lets each ear hear a little of the other side, like speakers do."
            },
            style = HigType.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ImpulseRow() {
    val vm = LocalAudioTools.current ?: return
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    val settings = state.settings
    val promptOff = rememberPureModeOffPrompt()
    val pure = promptOff != null
    AudioToolRow("Correction file", if (pure) PAUSED_BY_PURE_MODE else if (settings.impulseEnabled) settings.impulseName else "Off", Icons.Outlined.Tune) {
        val names by vm.impulseNames.collectAsStateWithLifecycle()
        var message by remember { mutableStateOf<String?>(null) }
        var loading by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { vm.refreshImpulses() }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                loading = true
                message = null
                vm.importImpulse(uri) { problem ->
                    loading = false
                    message = problem
                }
            }
        }
        Text(
            "Load an impulse response (WAV) made for your headphones or room.",
            style = HigType.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (settings.impulseName.isNotEmpty()) {
            HigToggleRow(
                "Use correction",
                settings.impulseEnabled,
                { if (promptOff != null) promptOff() else vm.setImpulse(it) },
                modifier = Modifier.pureModeDim(pure).testTag("impulse_toggle"),
                subtitle = if (pure) PAUSED_BY_PURE_MODE else null,
            )
        }
        if (names.isNotEmpty()) HigListSection {
            names.forEach { name ->
                HigListRow(
                    name,
                    trailing = {
                        if (settings.impulseName == name) HigCheckmark(visible = true)
                        else IconButton(onClick = { vm.deleteImpulse(name) }) {
                            Icon(Icons.Outlined.DeleteOutline, "Delete $name")
                        }
                    },
                    onClick = { vm.setImpulse(true, name) },
                )
            }
        }
        message?.let { Text(it, style = HigType.footnote, color = MaterialTheme.colorScheme.error) }
        HigButton(
            if (loading) "Checking..." else "Add WAV file",
            { pick.launch(arrayOf("audio/*", "application/octet-stream")) },
            Modifier.fillMaxWidth().testTag("impulse_add"),
            style = HigButtonStyle.Tinted,
            enabled = !loading,
        )
    }
}

/** The effects that belong together wherever sound settings are shown. */
@Composable
internal fun ListeningEffects() {
    Column(Modifier.fillMaxWidth()) {
        SettingsGroup("Listening") {
            PureModeRow()
            CrossfeedRow()
            DazzmosphereRow()
            DazzhhhRow()
            ImpulseRow()
        }
        Text(
            "Pure Mode " + PURE_MODE_NOTE.replaceFirstChar { it.lowercase() },
            Modifier.padding(start = 12.dp, top = HigSpacing.half, end = 12.dp),
            style = HigType.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
