package app.dazzit.player.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.OnnxRuntimePack
import app.dazzit.player.core.stems.*
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.localOnly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.StemPlayback
import kotlin.math.roundToInt

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun StemMixerMenu(vm: DazzitViewModel, state: DazzitUiState) {
    val track = state.activeTrack ?: return
    val uri = track.uri ?: return
    if (track.videoId != null || track.streamUnavailable || track.isReferenceTone || track.codec.isDsd() || track.format.bitDepth == 1 ||
        !stemLocal(track.id, uri) || vm.castActive || vm.dacItRx.get() != null || vm.outgoing.get() != null ||
        state.receiverSnapshot.listening || track.durationMs <= 0 || track.format.channels !in 1..2) return

    val song = StemSong(track.id, uri, track.cueStartMs, track.cueEndMs, track.durationMs)
    val promptOff = rememberPureModeOffPrompt()
    val pure = promptOff != null
    var open by remember(song) { mutableStateOf(false) }
    HigNavigationRow(
        "Mixxit+",
        { if (promptOff != null) promptOff() else open = true },
        modifier = Modifier.pureModeDim(pure),
        subtitle = if (pure) PAUSED_BY_PURE_MODE else "Stem Mixer",
    )
    if (!open) return
    HigSheet(onDismissRequest = { open = false }) {
        val scroll = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().dapScroll(scroll).verticalScroll(scroll).padding(HigSpacing.x2),
            verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            Text("Mixxit+", style = HigType.title2)
            Text(track.title, style = HigType.callout, maxLines = 2)
            val pack by StemPacks.state.collectAsStateWithLifecycle()
            val model = pack.model
            if (model == null) {
                ModelPicker(pack, state.localOnly)
            } else {
                key(model) { Preparation(vm, song, model, state) }
                ModelSettings(vm, model, state)
            }
            HigButton("Done", { open = false }, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
        }
    }
}

@Composable
private fun ModelPicker(pack: StemPackState, local: Boolean) {
    val context = LocalContext.current.applicationContext
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) StemPacks.install(context, uris)
    }
    pack.note?.let { Text(it, style = HigType.callout) }
    if (pack.busy) {
        if (!pack.removing) {
            HigButton("Cancel", StemPacks::cancel, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
        }
        return
    }
    val engineMissing = !OnnxRuntimePack.isInstalled(context)
    Text("Separate vocals, drums, bass and other sounds on this device.", style = HigType.callout)
    if (local && (!pack.cachedBasic || engineMissing)) Text("Leave Local mode to download.", style = HigType.footnote)
    if (engineMissing) {
        val mb = (OnnxRuntimePack.downloadBytes + 99_999) / 100_000
        Text("Both options need a ${mb / 10}.${mb % 10} MB engine download.", style = HigType.footnote)
    }
    HigButton(if (pack.cachedBasic) "Finish installing Basic" else "Download Basic (79 MB)",
        { StemPacks.install(context) }, Modifier.fillMaxWidth(), enabled = !local || (pack.cachedBasic && !engineMissing))
    Text("Choose one FP32 Spleeter ONNX file or all four labeled files from a trusted source.", style = HigType.footnote)
    HigButton("Import model", { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(),
        style = HigButtonStyle.Tinted, enabled = !local || !engineMissing)
}

@Composable
private fun ModelSettings(vm: DazzitViewModel, model: StemModel, state: DazzitUiState) {
    val context = LocalContext.current.applicationContext
    val progress by vm.stemWork.state.collectAsStateWithLifecycle()
    HigToggleRow("Prepare on battery", state.settings.stemAnyTime, vm::setStemAnyTime,
        Modifier.settingsRowSurface(nested = true),
        subtitle = "On slower devices this may slow other apps and drain the battery.")
    val label = if (model == basicStemModel) "Basic" else "imported model"
    var confirm by remember { mutableStateOf(false) }
    if (confirm) Text("Saved mixes stay on this device.", style = HigType.footnote)
    HigButton(if (confirm) "Confirm removal" else "Remove $label", {
        if (confirm) StemPacks.remove(context) else confirm = true
    }, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray, destructive = true, enabled = progress?.running != true)
}

private data class CachedMix(val key: String, val percent: Int, val levels: StemLevels)

@Composable
private fun Preparation(vm: DazzitViewModel, song: StemSong, model: StemModel, state: DazzitUiState) {
    val context = LocalContext.current.applicationContext
    val work = vm.stemWork
    val progress by work.state.collectAsStateWithLifecycle()
    val own = progress?.takeIf { it.id == song.id }
    var cached by remember { mutableStateOf<CachedMix?>(null) }
    var checking by remember { mutableStateOf(true) }
    val prepared = (own?.percent ?: 0) > 0
    LaunchedEffect(prepared, own?.running) {
        cached = withContext(Dispatchers.IO) {
            runCatching {
                val key = StemLibrary.lookup(context, song.id) ?: return@runCatching null
                if (song.key(context, model) != key) return@runCatching null
                val percent = StemPlayback(stemRoot(context).absolutePath, key).use { it.progress().toInt() }
                CachedMix(key, percent, StemLibrary.levelsFor(context, key))
            }.getOrNull()
        }
        checking = false
    }

    val percent = if (own?.running == true) own.percent else cached?.percent ?: 0
    when {
        own?.running == true -> {
            Text(own.pause?.label ?: "Preparing $percent%", style = HigType.callout)
            HigButton("Cancel", work::cancel, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
        }
        progress?.running == true -> {
            Text("Another song is being prepared.", style = HigType.callout)
            HigButton("Cancel preparation", work::cancel, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
        }
        checking -> Text("Checking saved parts", style = HigType.callout)
        percent < 100 -> {
            val size = state.activeTrack?.format?.sampleRate?.toLong()?.times(song.duration)?.times(12) ?: 0L
            own?.error?.let { Text(it, style = HigType.callout) }
            Text("About ${size / 1_000_000_000L + 1} MB on this device", style = HigType.footnote)
            HigButton(if (percent == 0) "Prepare song" else "Resume from $percent%", { work.start(song) },
                Modifier.fillMaxWidth())
        }
    }

    val saved = cached ?: return
    if (percent <= 0) return
    var levels by remember(saved.key) { mutableStateOf(saved.levels) }
    if (!levels.bypass && state.isPlaying) {
        val hearing = StemLibrary.hearingMix == saved.key && StemLibrary.original != saved.key
        Text(if (hearing) "Mixing" else "Playing original", style = HigType.footnote)
    }
    StemControls(saved.key, levels) { next ->
        val firstChange = levels.bypass && !next.bypass
        levels = next
        StemLibrary.remember(context, song.id, saved.key, next)
        // A native bypass session needs the PCM route on its first edit. Preserve pause and position.
        val live = vm.uiState.value
        val track = live.activeTrack
        if (firstChange && track != null && track.id == song.id && !vm.castActive &&
            vm.outgoing.get() == null && vm.dacItRx.get() == null && !vm.localEngine.hasStemSlot(saved.key)) {
            vm.restoredCheckpointPendingStartMs = live.positionMs
            if (live.isPlaying) vm.selectTrackAndPlay(track, recordInHistory = false, bypassMechanicalGate = true)
        }
    }
}

@Composable
private fun StemControls(key: String, levels: StemLevels, change: (StemLevels) -> Unit) {
    val colors = rememberHigColors()
    listOf("Vocals", "Drums", "Bass", "Other").forEachIndexed { index, name ->
        val bit = 1 shl index
        val level = levels.values[index]
        Text("$name  $level%", style = HigType.headline, color = colors.label)
        HigSlider(
            level.toFloat(),
            { value -> change(levels.copy(values = levels.values.toMutableList().apply { set(index, value.roundToInt()) })) },
            Modifier.semantics { contentDescription = name },
            valueRange = 0f..100f,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
            StemButton("Mute", name, levels.muted and bit != 0) { change(levels.copy(muted = levels.muted xor bit)) }
            StemButton("Solo", name, levels.solo and bit != 0) { change(levels.copy(solo = levels.solo xor bit)) }
        }
    }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    DisposableEffect(key, pressed) {
        if (pressed) StemLibrary.original = key
        onDispose { if (StemLibrary.original == key) StemLibrary.original = null }
    }
    Box(
        Modifier.fillMaxWidth().heightIn(min = HigSpacing.minTouch)
            .higPressable(onClick = {}, role = Role.Button, interactionSource = source)
            .background(if (pressed) colors.accent else colors.fill, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("Hold for original", style = HigType.headline,
            color = if (pressed) androidx.compose.material3.MaterialTheme.colorScheme.onPrimary else colors.label)
    }
    HigButton("Reset", { change(StemLevels()) }, Modifier.fillMaxWidth(), style = HigButtonStyle.Tinted)
}

@Composable
private fun RowScope.StemButton(label: String, name: String, active: Boolean, toggle: () -> Unit) {
    HigButton(label, toggle, Modifier.weight(1f).semantics {
        contentDescription = "$label $name"
        selected = active
    }, style = if (active) HigButtonStyle.Filled else HigButtonStyle.Gray)
}
