package app.dazzit.player.ui.screens

import app.dazzit.player.core.QuickAddOutcome
import app.dazzit.player.dap.dapScroll
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.PeqProfiles
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.components.SpeedPitchPanel
import app.dazzit.player.ui.hig.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

internal val LocalAudioTools = staticCompositionLocalOf<DazzitViewModel?> { null }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun AudioToolRow(title: String, detail: String, icon: ImageVector? = null, panel: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (icon != null && LocalGroupedRows.current) {
        SettingsNavRow(icon, title, detail, { open = true }, title.lowercase(Locale.US).replace(' ', '_') + "_row")
    } else {
        HigNavigationRow(title = title, subtitle = detail, onClick = { open = true })
    }
    if (open) HigSheet(onDismissRequest = { open = false }) {
        val scroll = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().dapScroll(scroll).verticalScroll(scroll).padding(HigSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            if (title != "Speed & Pitch") Text(title, style = HigType.title2)
            panel()
            HigButton("Done", { open = false }, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
        }
    }
}

@Composable
internal fun PlayerAudioTools(activeDockIds: List<String>, openEditor: () -> Unit) {
    val vm = LocalAudioTools.current ?: return
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    val promptOff = rememberPureModeOffPrompt()
    val pure = promptOff != null
    PureModeRow()
    StemMixerMenu(vm, state)
    if ("equalizer" !in activeDockIds) AudioToolRow("Equalizer", if (pure) PAUSED_BY_PURE_MODE else if (state.eqEnabled) state.eqPreset.name else "Off") {
        HigNavigationRow("Open equalizer", openEditor)
        HigToggleRow(
            "Parametric EQ",
            state.eqEnabled,
            { if (promptOff != null) promptOff() else vm.toggleEqEnabled(it) },
            modifier = Modifier.pureModeDim(pure),
            subtitle = if (pure) PAUSED_BY_PURE_MODE else null,
        )
        ProfilePicker(vm, state.eqPreset, state.eqEnabled, quick = true)
    }
    if ("speed_pitch" !in activeDockIds) AudioToolRow("Speed & Pitch", if (pure) PAUSED_BY_PURE_MODE else state.settings.tuning432.summaryLabel) {
        SpeedPitchPanel(state.settings.tuning432, vm::setTuning432)
    }
    CrossfeedRow()
    DazzmosphereRow()
    DazzhhhRow()
}

@Composable
internal fun SavedProfiles() {
    val vm = LocalAudioTools.current ?: return
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    val profiles by vm.peqLibrary.profiles.collectAsStateWithLifecycle()
    AudioToolRow("Saved profiles", "${profiles.size} saved", Icons.Outlined.LibraryMusic) {
        ProfilePicker(vm, state.eqPreset, state.eqEnabled, quick = false)
    }
}

@Composable
private fun ProfilePicker(vm: DazzitViewModel, current: PeqPreset, enabled: Boolean, quick: Boolean) {
    val library = vm.peqLibrary
    val profiles by library.profiles.collectAsStateWithLifecycle()
    val device by library.device.collectAsStateWithLifecycle()
    val assigned by library.assigned.collectAsStateWithLifecycle()
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    var expanded by remember { mutableStateOf<String?>(null) }
    var draft by remember(current.name) { mutableStateOf(current.name) }
    var message by remember { mutableStateOf<String?>(null) }
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var export by remember { mutableStateOf<String?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val json = export
        export = null
        if (uri != null && json != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { checkNotNull(resolver.openOutputStream(uri)).bufferedWriter().use { it.write(json) } }.isSuccess
            }
            message = if (ok) "Exported" else "Could not write the profile."
        }
    }
    if (!quick) {
        OutlinedTextField(draft, { draft = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Profile name") })
        val exists = profiles.any { it.name == draft.trim() }
        HigButton(if (exists) "Replace saved profile" else "Save current EQ", {
            message = if (library.save(current.copy(name = draft.trim()))) "Saved" else "Choose a profile name."
        }, Modifier.fillMaxWidth(), enabled = draft.isNotBlank())
        HigToggleRow("Switch with device", state.settings.autoSwitchEqByDevice, vm::setAutoSwitchEqByDevice,
            subtitle = device ?: "Connect a DAC, wired headset or Bluetooth device.")
        assigned?.let { name ->
            HigButton("Unlink $name", { library.assign(null) }, style = HigButtonStyle.Gray)
        }
    }
    message?.let { Text(it, style = HigType.footnote) }
    if (profiles.isEmpty()) Text("Save or import a profile in Settings \u2192 Audio \u2192 Equalizer.", style = HigType.body)
    profiles.forEach { profile ->
        key(profile.name) {
            val name = profile.name
            val active = enabled && current == profile
            var rename by remember { mutableStateOf(name) }
            var confirm by remember { mutableStateOf(false) }
            HigListSection {
                HigNavigationRow(name, {
                    if (quick) vm.activateProfile(profile)
                    else expanded = if (expanded == name) null else name
                }, subtitle = buildList {
                    if (active) add("Active")
                    if (assigned == name) add("Linked")
                    add("${profile.bands.count { it.enabled }} filters")
                    add("${profile.preampDb} dB")
                }.joinToString(", "))
                if (!quick && expanded == name) {
                    Column(Modifier.padding(HigSpacing.x1), verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        HigButton("Apply", { vm.activateProfile(profile) }, Modifier.fillMaxWidth())
                        if (device != null && assigned != name) {
                            HigButton("Link to $device", {
                                if (library.assign(name)) {
                                    if (!state.settings.autoSwitchEqByDevice) vm.setAutoSwitchEqByDevice(true)
                                }
                                else message = "Output changed. Try again."
                            }, Modifier.fillMaxWidth(), style = HigButtonStyle.Tinted)
                        }
                        OutlinedTextField(rename, { rename = it.take(100) }, Modifier.fillMaxWidth(),
                            label = { Text("New name") }, singleLine = true)
                        HigButton("Rename", {
                            if (library.rename(name, rename)) {
                                if (current == profile) vm.selectEqPreset(profile.copy(name = rename.trim()))
                                expanded = rename.trim()
                                message = null
                            } else message = "Choose a different name."
                        }, style = HigButtonStyle.Gray, enabled = rename.isNotBlank() && rename.trim() != name)
                        HigButton("Duplicate", { library.duplicate(name) }, style = HigButtonStyle.Gray)
                        HigButton("Export JSON", {
                            export = PeqProfiles.toJson(profile)
                            create.launch("$name.json")
                        }, style = HigButtonStyle.Gray)
                        HigButton(if (confirm) "Confirm deletion" else "Delete", {
                            if (confirm) { library.delete(name); expanded = null } else confirm = true
                        }, style = HigButtonStyle.Plain, destructive = true)
                    }
                }
            }
        }
    }
}

/** Both the dock and the overflow menus dispatch against the playing track. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun playerToolHandler(
    state: app.dazzit.player.ui.DazzitUiState,
    actions: PlayerExtraActions,
): (String) -> Unit {
    val unlock = app.dazzit.player.ui.hig.LocalUnlockFirst.current
    if (unlock != null) return { unlock() }
    val vm = LocalAudioTools.current
    var sheet by remember { mutableStateOf<String?>(null) }
    val dismiss = { sheet = null }
    if (vm != null) when (sheet) {
        "mixxit" -> app.dazzit.player.ui.components.DixxitMixerSheet(
            uiState = state,
            onDismiss = dismiss,
        )
        "video" -> app.dazzit.player.ui.components.ArtworkVideoPicker(state.settings, vm, dismiss)
        "sound_profile", "lyrics_style" -> HigSheet(onDismissRequest = dismiss) {
            val scroll = rememberScrollState()
            Column(
                Modifier.fillMaxWidth().dapScroll(scroll).verticalScroll(scroll).padding(HigSpacing.x2),
                verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                if (sheet == "sound_profile") {
                    Text("Saved profiles", style = HigType.title2)
                    ProfilePicker(vm, state.eqPreset, state.eqEnabled, quick = false)
                } else {
                    LyricsStyleControls(state.settings, "dock_", vm::setLyricsWindowStyle,
                        vm::setLyricsAnimationStyle, vm::setLyricsBehavior)
                }
                HigButton("Done", dismiss, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
            }
        }
        else -> Unit
    }
    return { id ->
        when {
            id == "dac_it" -> actions.onOpenDacIt()
            vm == null -> Unit
            id == "quick_add" -> vm.setTransientStatus(when (val result = vm.quickAddActiveTrack()) {
                is QuickAddOutcome.Add -> "Added to ${result.playlistName}"
                is QuickAddOutcome.Duplicate -> "Already in ${result.playlistName}"
                QuickAddOutcome.NoTarget -> "Choose a Quick Add playlist first."
                QuickAddOutcome.NoTrack -> "Nothing is playing"
                QuickAddOutcome.NotReady -> "Still loading. Try again."
            })
            id == "metadata_editor" -> state.activeTrack?.let { actions.onEditTags(listOf(it)) }
                ?: vm.setTransientStatus("Nothing is playing")
            id == "sound_profile" || id == "lyrics_style" || id == "mixxit" || id == "video" -> sheet = id
        }
    }
}
