package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.MusicSource
import app.dazzit.player.ui.SourceResult
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.test
import kotlinx.coroutines.Job

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceStatusRow(vm: DazzitViewModel) {
    var open by remember { mutableStateOf(false) }
    HigListRow(
        "Source status",
        subtitle = "See which music sources are working",
        showChevron = true,
        showDivider = false,
        onClick = { open = true },
        modifier = Modifier.searchTarget("source_status").testTag("source_status"),
    )
    if (open) {
        HigSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            SourceStatusList(vm)
        }
    }
}

@Composable
private fun SourceStatusList(vm: DazzitViewModel) {
    val context = LocalContext.current
    val colors = rememberHigColors()
    val state by vm.uiState.collectAsStateWithLifecycle()
    remember(context) { AudioUiEnhancementPrefs.ensureLoaded(context) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsState()
    val sources = remember(state.settings, prefs) { vm.musicSources(prefs) }
    val results = remember { mutableStateMapOf<String, SourceResult>() }
    val running = remember { mutableStateMapOf<String, Job>() }
    DisposableEffect(Unit) { onDispose { running.values.toList().forEach(Job::cancel) } }

    fun check(source: MusicSource) {
        if (source.check == null || source.id in running) return
        results.remove(source.id)
        val job = vm.launchServerRequest { results[source.id] = source.test() }
        running[source.id] = job
        job.invokeOnCompletion { running.remove(source.id) }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(vertical = HigSpacing.x2).testTag("source_status_sheet"),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x2),
    ) {
        Text("Source status", style = HigType.title2, color = colors.label, modifier = Modifier.padding(horizontal = HigSpacing.x2))
        HigButton(
            if (running.isEmpty()) "Test all" else "Testing…",
            onClick = { sources.forEach(::check) },
            enabled = running.isEmpty(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = HigSpacing.x2).testTag("source_status_test_all"),
        )
        HigListSection {
            sources.forEachIndexed { index, source ->
                val result = results[source.id]
                HigListRow(
                    source.name,
                    subtitle = when {
                        source.id in running -> "Testing…"
                        result == null -> source.status
                        result.ok -> "✓ ${result.text}"
                        else -> "✕ ${result.text}"
                    },
                    showDivider = index < sources.lastIndex,
                    trailing = if (source.check == null) null else {
                        {
                            HigButton(
                                "Test", onClick = { check(source) }, style = HigButtonStyle.Tinted, size = HigButtonSize.Small,
                                enabled = source.id !in running, modifier = Modifier.testTag("test_${source.id}"),
                            )
                        }
                    },
                )
            }
        }
    }
}
