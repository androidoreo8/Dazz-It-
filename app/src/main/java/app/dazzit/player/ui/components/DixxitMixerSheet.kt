package app.dazzit.player.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.allowsGradualIntro
import app.dazzit.player.data.DixxitBandMutes
import app.dazzit.player.data.DixxitFadeCurve
import app.dazzit.player.data.DixxitMixConfig
import app.dazzit.player.data.DixxitMixStore
import app.dazzit.player.data.DixxitPreset
import app.dazzit.player.data.DixxitTempoMode
import app.dazzit.player.data.generatePreviewWaveformBars
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.screens.LocalAudioTools
import app.dazzit.player.ui.screens.PAUSED_BY_PURE_MODE
import app.dazzit.player.ui.screens.pureModeDim
import app.dazzit.player.ui.screens.rememberPureModeOffPrompt
import app.dazzit.player.ui.withShownTrack
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DixxitMixerSheet(
    uiState: DazzitUiState,
    onDismiss: () -> Unit,
    onSaved: (DixxitMixConfig) -> Unit = {},
) {
    val vm = LocalAudioTools.current
    val state = uiState.withShownTrack()
    val song1 = state.activeTrack
    val song2 = remember(vm, song1, state.upNextQueue, state.smartDjUpcoming, state.smartDjActive,
        state.queue, state.playOrder, state.playbackMode, state.stopAfterTrackId, state.settings, state.streaming) {
        vm?.let { it.transitionPreview.mixTarget(state, it.smartMemory) }
    }
    val hasPair = song1 != null && song2 != null
    val context = LocalContext.current
    val store = remember(context) { DixxitMixStore.fromContext(context) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val s1Id = song1?.id ?: "song_1"
    val s2Id = song2?.id ?: "song_2"
    val s1Dur = (song1?.durationMs ?: 180_000L).coerceAtLeast(1_000L)
    val s2Dur = (song2?.durationMs ?: 180_000L).coerceAtLeast(1_000L)

    var config by remember(s1Id, s2Id, s1Dur, s2Dur) {
        mutableStateOf(
            store.getMix(s1Id, s2Id)?.copy(song1DurationMs = s1Dur, song2DurationMs = s2Dur)?.sanitized()
                ?: DixxitMixConfig.defaultForPair(
                    song1Id = s1Id,
                    song2Id = s2Id,
                    song1DurationMs = s1Dur,
                    song2DurationMs = s2Dur,
                    song1Bpm = 122f,
                    song2Bpm = 128f,
                ),
        )
    }
    var savedBanner by remember(s1Id, s2Id) { mutableStateOf<String?>(null) }
    var autoEnabled by remember(context) { mutableStateOf(DixxitMixStore.isAutoEnabled(context)) }
    var autoPickStyle by remember(context) { mutableStateOf(DixxitMixStore.isAutoPickStyle(context)) }
    var autoMatchLoudness by remember(context) { mutableStateOf(DixxitMixStore.isAutoMatchLoudness(context)) }
    var autoSmartQueue by remember(context) { mutableStateOf(DixxitMixStore.isAutoSmartQueue(context)) }
    var autoSkipSilence by remember(context) { mutableStateOf(DixxitMixStore.isAutoSkipSilence(context)) }
    val p1 = remember(song1?.uri) { app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(song1?.uri) }
    val p2 = remember(song2?.uri) { app.dazzit.player.core.AutomixBpmAnalyzer.getCachedProfile(song2?.uri) }

    val wave1 = remember(s1Id) { generatePreviewWaveformBars(s1Id, 80) }
    val wave2 = remember(s2Id) { generatePreviewWaveformBars(s2Id, 80) }

    LaunchedEffect(savedBanner) {
        if (savedBanner != null) {
            kotlinx.coroutines.delay(2400L)
            savedBanner = null
        }
    }

    app.dazzit.player.ui.hig.HigSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("dixxit_mixer_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GraphicEq,
                            contentDescription = "Dixxit custom automix",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = "MixxIt!",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Auto transitions & custom song-pair blends",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("dixxit_close_button"),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close MixxIt!")
                }
            }

            // MixxIt! live controls
            val promptPureOff = rememberPureModeOffPrompt()
            val purePaused = promptPureOff != null
            val pureDim = Modifier.pureModeDim(purePaused)
            app.dazzit.player.ui.hig.HigToggleRow(
                title = "Live MixxIt!",
                subtitle = if (purePaused) PAUSED_BY_PURE_MODE
                else "Blend queued tracks with bass swap, vocal ducking, and filter sweep.",
                checked = autoEnabled,
                onCheckedChange = { enabled ->
                    if (promptPureOff != null) {
                        promptPureOff()
                    } else {
                        autoEnabled = enabled
                        DixxitMixStore.setAutoEnabled(context, enabled)
                    }
                },
                modifier = pureDim,
            )
            if (autoEnabled) {
                app.dazzit.player.ui.hig.HigToggleRow(
                    title = "Strict native rate",
                    subtitle = if (purePaused) PAUSED_BY_PURE_MODE
                    else "Skip the blend when the DAC needs to change rates.",
                    checked = DixxitMixStore.strictNativeFlow.collectAsState().value,
                    onCheckedChange = {
                        if (promptPureOff != null) promptPureOff() else DixxitMixStore.setStrictNative(context, it)
                    },
                    modifier = pureDim,
                )
                app.dazzit.player.ui.hig.HigToggleRow(
                    title = "Auto transition style",
                    subtitle = if (purePaused) PAUSED_BY_PURE_MODE
                    else "Match the transition to each song’s rhythm, key, vocals and energy.",
                    checked = autoPickStyle,
                    onCheckedChange = { enabled ->
                        if (promptPureOff != null) {
                            promptPureOff()
                        } else {
                            autoPickStyle = enabled
                            DixxitMixStore.setAutoPickStyle(context, enabled)
                        }
                    },
                    modifier = pureDim,
                )
                app.dazzit.player.ui.hig.HigToggleRow(
                    title = "Loudness matching",
                    subtitle = if (purePaused) PAUSED_BY_PURE_MODE
                    else "Level-match incoming tracks within ±6 dB during overlap.",
                    checked = autoMatchLoudness,
                    onCheckedChange = { enabled ->
                        if (promptPureOff != null) {
                            promptPureOff()
                        } else {
                            autoMatchLoudness = enabled
                            DixxitMixStore.setAutoMatchLoudness(context, enabled)
                        }
                    },
                    modifier = pureDim,
                )
                app.dazzit.player.ui.hig.HigToggleRow(
                    title = "Skip silence",
                    subtitle = if (purePaused) PAUSED_BY_PURE_MODE
                    else "Skip silence while keeping the opening notes intact.",
                    checked = autoSkipSilence,
                    onCheckedChange = { enabled ->
                        if (promptPureOff != null) {
                            promptPureOff()
                        } else {
                            autoSkipSilence = enabled
                            DixxitMixStore.setAutoSkipSilence(context, enabled)
                        }
                    },
                    modifier = pureDim,
                )
                // Optional on-demand ML Vocal Separation pack (0 MB added to APK)
                val weakChip = remember(context) { app.dazzit.player.core.LowEndChipsetProfile.detect(context).isWeakChipset }
                if (!weakChip) remember(context) { app.dazzit.player.data.VocalStemPackStore.ensureLoaded(context) }
                val stemState by app.dazzit.player.data.VocalStemPackStore.state.collectAsState()
                var showStemUrlDialog by remember { mutableStateOf(false) }
                var stemUrlDraft by remember(stemState.modelUrl) { mutableStateOf(stemState.modelUrl) }
                app.dazzit.player.ui.hig.HigToggleRow(
                    title = "Vocal clearing",
                    subtitle = when {
                        purePaused -> PAUSED_BY_PURE_MODE
                        weakChip -> "This player uses lightweight vocal clearing."
                        else -> stemState.statusNote
                    },
                    enabled = !weakChip || purePaused,
                    checked = !weakChip && stemState.enabled,
                    onCheckedChange = { enabled ->
                        if (promptPureOff != null) {
                            promptPureOff()
                        } else if (!weakChip) {
                            app.dazzit.player.data.VocalStemPackStore.setEnabled(context, enabled)
                        }
                    },
                    modifier = pureDim,
                )
                if (!weakChip && stemState.enabled) {
                    val stage = stemState.stage
                    if (stage == app.dazzit.player.data.VocalPackStage.DOWNLOADING) {
                        app.dazzit.player.ui.hig.HigProgressBar(
                            progress = stemState.downloadProgress01,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when (stage) {
                            app.dazzit.player.data.VocalPackStage.DOWNLOADING -> OutlinedButton(
                                onClick = { app.dazzit.player.data.VocalStemPackStore.cancelDownload() },
                                modifier = Modifier.testTag("vocal_pack_cancel"),
                            ) {
                                Text("Cancel download", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            app.dazzit.player.data.VocalPackStage.NEEDS_ENGINE -> OutlinedButton(
                                onClick = { app.dazzit.player.data.VocalStemPackStore.downloadEngine(context) },
                                modifier = Modifier.testTag("vocal_pack_get_engine"),
                            ) {
                                Text("Finish download", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            else -> OutlinedButton(
                                onClick = { showStemUrlDialog = true },
                            ) {
                                Text(
                                    if (stemState.modelInstalled) "Update URL" else "Download Model",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (stemState.modelInstalled && !stemState.isDownloading) {
                            OutlinedButton(
                                onClick = { app.dazzit.player.data.VocalStemPackStore.removeModel(context) },
                            ) {
                                Text("Remove Pack", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (showStemUrlDialog) {
                        app.dazzit.player.ui.hig.HigAlertDialog(
                            onDismissRequest = { showStemUrlDialog = false },
                            title = {
                                Text(
                                    text = "Vocal Model Pack URL",
                                    style = app.dazzit.player.ui.hig.HigType.headline,
                                    color = app.dazzit.player.ui.hig.rememberHigColors().label,
                                )
                            },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    androidx.compose.material3.OutlinedTextField(
                                        value = stemUrlDraft,
                                        onValueChange = { stemUrlDraft = it },
                                        placeholder = { Text("https://.../vocal_sep.onnx") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    if (!stemState.engineInstalled) {
                                        Text(
                                            text = "Adds ${app.dazzit.player.data.VocalStemPackStore.engineSize()} from Maven Central, once.",
                                            style = app.dazzit.player.ui.hig.HigType.footnote,
                                            color = app.dazzit.player.ui.hig.rememberHigColors().secondaryLabel,
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                app.dazzit.player.ui.hig.HigButton(
                                    text = "Download",
                                    onClick = {
                                        val url = stemUrlDraft.trim()
                                        showStemUrlDialog = false
                                        app.dazzit.player.data.VocalStemPackStore.downloadModel(context, url)
                                    },
                                    style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                                    size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                                )
                            },
                            dismissButton = {
                                app.dazzit.player.ui.hig.HigButton(
                                    text = "Cancel",
                                    onClick = { showStemUrlDialog = false },
                                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                                    size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                                )
                            },
                        )
                    }
                }
                app.dazzit.player.ui.hig.HigToggleRow(
                    title = "Smart queue order",
                    subtitle = if (purePaused) PAUSED_BY_PURE_MODE
                    else "Match analyzed songs by tempo and key when enabled and at each song change.",
                    checked = autoSmartQueue,
                    onCheckedChange = { enabled ->
                        if (promptPureOff != null) {
                            promptPureOff()
                        } else {
                            autoSmartQueue = enabled
                            DixxitMixStore.setAutoSmartQueue(context, enabled)
                        }
                    },
                    modifier = pureDim,
                )
                if (p1 != null || p2 != null) {
                    val s1Info = p1?.let { "${it.bpm.roundToInt()} BPM${it.key?.let { k -> ", ${k.label}" } ?: ""}" } ?: "analyzing…"
                    val s2Info = p2?.let { "${it.bpm.roundToInt()} BPM${it.key?.let { k -> ", ${k.label}" } ?: ""}" } ?: "analyzing…"
                    Text(
                        text = "Detected: $s1Info  →  $s2Info",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            // Track pair header
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SONG OUT",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = song1?.title ?: "Select a track",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song1?.artist ?: "Current track",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "→",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "SONG IN",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        Text(
                            text = song2?.title ?: "No next track",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song2?.artist ?: "A mix needs two tracks",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            savedBanner?.let { FloatingStatusPill(text = it, icon = Icons.Outlined.Save) }

            // Dual draggable waveform timeline
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Transition Timeline",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${formatMsPrecise(config.mixDurationMs)} overlap",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = "Drag handles right to mix later or left to mix earlier.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    DixxitWaveformTimeline(
                        config = config,
                        wave1 = wave1,
                        wave2 = wave2,
                        onConfigChange = { next ->
                            config = next.sanitized()
                        },
                    )

                    // Wrap complete readouts on narrow screens or with larger type.
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TimingPill(
                            label = "Mix Start",
                            value = formatMsPrecise(config.mixStartMs),
                            accent = MaterialTheme.colorScheme.primary,
                        )
                        TimingPill(
                            label = "Song 2 In",
                            value = "+${formatMsPrecise(config.clampedEntryOffsetMs)}",
                            accent = MaterialTheme.colorScheme.tertiary,
                        )
                        TimingPill(
                            label = "Mix End",
                            value = formatMsPrecise(config.mixEndMs),
                            accent = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }

            // Presets
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Mix Preset",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DixxitPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = config.preset == preset,
                            onClick = {
                                val base = if (preset == DixxitPreset.CUSTOM || preset == config.preset) config
                                    else config.copy(song2EntryOffsetMs = 0L)
                                config = base.withPreset(preset, p2.allowsGradualIntro()).sanitized()
                            },
                            label = { Text(preset.label) },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dixxit_preset_${preset.name.lowercase()}"),
                        )
                    }
                }
                Text(
                    text = config.preset.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Editable fade curves
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Fade Curves",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Drag curve points vertically",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DixxitFadeCurveEditor(
                        curve = config.fadeCurve,
                        onCurveChange = { nextCurve ->
                            config = config.copy(
                                preset = DixxitPreset.CUSTOM,
                                fadeCurve = nextCurve,
                            )
                        },
                    )
                }
            }

            // Tempo mode selector
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = "Tempo mode",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "BPM Tempo Mixer",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DixxitTempoMode.entries.forEach { mode ->
                            FilterChip(
                                selected = config.tempoMode == mode,
                                onClick = { config = config.copy(tempoMode = mode) },
                                label = { Text(mode.label) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("dixxit_tempo_${mode.name.lowercase()}"),
                            )
                        }
                    }
                    Text(
                        text = config.tempoMode.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Overlap band mute toggles
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Mute Bands During Overlap",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Drop lows, mids, or highs while both songs overlap.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    BandMuteRow(
                        label = "Song 1",
                        accent = MaterialTheme.colorScheme.primary,
                        mutes = config.song1Mutes,
                        tagPrefix = "dixxit_s1_mute",
                        onChange = { m ->
                            config = config.copy(preset = DixxitPreset.CUSTOM, song1Mutes = m)
                        },
                    )
                    HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    BandMuteRow(
                        label = "Song 2",
                        accent = MaterialTheme.colorScheme.tertiary,
                        mutes = config.song2Mutes,
                        tagPrefix = "dixxit_s2_mute",
                        onChange = { m ->
                            config = config.copy(preset = DixxitPreset.CUSTOM, song2Mutes = m)
                        },
                    )
                }
            }

            // Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    enabled = hasPair,
                    onClick = {
                        store.deleteMix(s1Id, s2Id)
                        config = DixxitMixConfig.defaultForPair(
                            song1Id = s1Id,
                            song2Id = s2Id,
                            song1DurationMs = s1Dur,
                            song2DurationMs = s2Dur,
                        )
                        savedBanner = "Mix reset to default Smooth blend."
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("dixxit_reset_button"),
                ) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Reset")
                }
                Button(
                    enabled = hasPair,
                    onClick = {
                        val saved = store.saveMix(config)
                        config = saved
                        onSaved(saved)
                        savedBanner = "Saved mix for this pair (${formatMsPrecise(saved.mixDurationMs)})."
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .height(48.dp)
                        .testTag("dixxit_save_button"),
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Mix")
                }
            }
        }
    }
}

@Composable
private fun DixxitWaveformTimeline(
    config: DixxitMixConfig,
    wave1: FloatArray,
    wave2: FloatArray,
    onConfigChange: (DixxitMixConfig) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val secondary = MaterialTheme.colorScheme.secondary
    val bgColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val onSurface = MaterialTheme.colorScheme.onSurface

    // View window shows up to last 45s of Song 1 so dragging has comfortable ms precision
    val viewDurationMs = config.song1DurationMs.coerceAtMost(45_000L).coerceAtLeast(5_000L)
    val viewStartMs = (config.song1DurationMs - viewDurationMs).coerceAtLeast(0L)
    val activeDragHandle = remember { mutableIntStateOf(0) } // 1=start, 2=entry, 3=end

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .pointerInput(config.song1DurationMs, viewStartMs, viewDurationMs) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val sx = msToX(config.mixStartMs, viewStartMs, viewDurationMs, w)
                        val ex = msToX(config.mixEndMs, viewStartMs, viewDurationMs, w)
                        val s2x = msToX(config.mixStartMs + config.clampedEntryOffsetMs, viewStartMs, viewDurationMs, w)
                        val ds = abs(offset.x - sx)
                        val de = abs(offset.x - ex)
                        val d2 = abs(offset.x - s2x)
                        activeDragHandle.intValue = when {
                            d2 <= ds && d2 <= de && offset.y > size.height * 0.45f -> 2
                            ds <= de -> 1
                            else -> 3
                        }
                    },
                    onDragEnd = { activeDragHandle.intValue = 0 },
                    onDragCancel = { activeDragHandle.intValue = 0 },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val deltaMs = (dragAmount.x / w * viewDurationMs).roundToLong()
                        if (deltaMs == 0L) return@detectDragGestures
                        when (activeDragHandle.intValue) {
                            1 -> onConfigChange(config.copy(mixStartMs = config.mixStartMs + deltaMs))
                            2 -> onConfigChange(
                                config.copy(
                                    song2EntryOffsetMs = (config.clampedEntryOffsetMs + deltaMs)
                                        .coerceIn(0L, (config.mixDurationMs - 100L).coerceAtLeast(0L)),
                                ),
                            )
                            3 -> onConfigChange(config.copy(mixEndMs = config.mixEndMs + deltaMs))
                        }
                    },
                )
            }
            .testTag("dixxit_waveform_timeline"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val lane1Center = h * 0.30f
            val lane2Center = h * 0.72f
            val halfAmp = h * 0.19f

            val startX = msToX(config.mixStartMs, viewStartMs, viewDurationMs, w)
            val endX = msToX(config.mixEndMs, viewStartMs, viewDurationMs, w)
            val s2StartX = msToX(config.mixStartMs + config.clampedEntryOffsetMs, viewStartMs, viewDurationMs, w)

            // Shaded overlap region
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(primary.copy(alpha = 0.14f), tertiary.copy(alpha = 0.18f)),
                    startX = startX,
                    endX = endX.coerceAtLeast(startX + 4f),
                ),
                topLeft = Offset(startX, 0f),
                size = Size((endX - startX).coerceAtLeast(4f), h),
            )

            // Song 1 bars
            val barW1 = w / wave1.size.toFloat()
            wave1.forEachIndexed { idx, amp ->
                val bx = idx * barW1 + barW1 * 0.18f
                val bh = amp * halfAmp * 2f
                val mutedOut = bx > endX
                drawRoundRect(
                    color = primary.copy(alpha = if (mutedOut) 0.22f else 0.85f),
                    topLeft = Offset(bx, lane1Center - bh / 2f),
                    size = Size((barW1 * 0.64f).coerceAtLeast(2f), bh),
                    cornerRadius = CornerRadius(3f, 3f),
                )
            }

            // Song 2 bars starting at s2StartX
            val remainingW = (w - s2StartX).coerceAtLeast(1f)
            val barsToDraw = wave2.size
            val step2 = (w / barsToDraw.toFloat()).coerceAtLeast(4f)
            for (i in 0 until barsToDraw) {
                val bx = s2StartX + i * step2
                if (bx > w) break
                val bh = wave2[i] * halfAmp * 2f
                drawRoundRect(
                    color = tertiary.copy(alpha = 0.85f),
                    topLeft = Offset(bx, lane2Center - bh / 2f),
                    size = Size((step2 * 0.64f).coerceAtLeast(2f), bh.coerceAtMost(remainingW.coerceAtLeast(halfAmp * 2f))),
                    cornerRadius = CornerRadius(3f, 3f),
                )
            }

            // Vertical divider handles
            drawHandleLine(startX, h, primary, dashed = false)
            drawHandleLine(endX, h, secondary, dashed = false)
            drawHandleLine(s2StartX, h, tertiary, dashed = true)

            // Handle knobs
            drawCircle(color = primary, radius = 9f, center = Offset(startX, 14f))
            drawCircle(color = secondary, radius = 9f, center = Offset(endX, 14f))
            drawCircle(color = tertiary, radius = 9f, center = Offset(s2StartX, h - 14f))

            // Track divider
            drawLine(
                color = onSurface.copy(alpha = 0.14f),
                start = Offset(0f, h * 0.51f),
                end = Offset(w, h * 0.51f),
                strokeWidth = 1f,
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHandleLine(
    x: Float,
    h: Float,
    color: Color,
    dashed: Boolean,
) {
    drawLine(
        color = color,
        start = Offset(x, 0f),
        end = Offset(x, h),
        strokeWidth = 3f,
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f) else null,
    )
}

@Composable
private fun DixxitFadeCurveEditor(
    curve: DixxitFadeCurve,
    onCurveChange: (DixxitFadeCurve) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val bgColor = MaterialTheme.colorScheme.surfaceContainerHighest
    var draggingSong by remember { mutableIntStateOf(0) }
    var draggingIdx by remember { mutableIntStateOf(-1) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .pointerInput(curve) {
                detectTapGestures { pos ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val count = curve.song1Points.size.coerceAtLeast(2)
                    val idx = ((pos.x / w) * (count - 1)).roundToInt().coerceIn(0, count - 1)
                    val level = (1f - pos.y / h).coerceIn(0f, 1f)
                    val dist1 = abs(level - curve.song1Points[idx])
                    val dist2 = abs(level - curve.song2Points[idx])
                    if (dist1 <= dist2) {
                        val pts = curve.song1Points.toMutableList()
                        pts[idx] = level
                        onCurveChange(curve.copy(song1Points = pts))
                    } else {
                        val pts = curve.song2Points.toMutableList()
                        pts[idx] = level
                        onCurveChange(curve.copy(song2Points = pts))
                    }
                }
            }
            .pointerInput(curve) {
                detectDragGestures(
                    onDragStart = { pos ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val count = curve.song1Points.size.coerceAtLeast(2)
                        val idx = ((pos.x / w) * (count - 1)).roundToInt().coerceIn(0, count - 1)
                        val level = (1f - pos.y / h).coerceIn(0f, 1f)
                        val dist1 = abs(level - curve.song1Points[idx])
                        val dist2 = abs(level - curve.song2Points[idx])
                        draggingIdx = idx
                        draggingSong = if (dist1 <= dist2) 1 else 2
                    },
                    onDragEnd = {
                        draggingSong = 0
                        draggingIdx = -1
                    },
                    onDragCancel = {
                        draggingSong = 0
                        draggingIdx = -1
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        if (draggingIdx < 0 || draggingSong == 0) return@detectDragGestures
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val level = (1f - change.position.y / h).coerceIn(0f, 1f)
                        if (draggingSong == 1) {
                            val pts = curve.song1Points.toMutableList()
                            if (draggingIdx in pts.indices) pts[draggingIdx] = level
                            onCurveChange(curve.copy(song1Points = pts))
                        } else {
                            val pts = curve.song2Points.toMutableList()
                            if (draggingIdx in pts.indices) pts[draggingIdx] = level
                            onCurveChange(curve.copy(song2Points = pts))
                        }
                    },
                )
            }
            .testTag("dixxit_fade_curve_editor"),
    ) {
        val w = size.width
        val h = size.height
        val pad = 10f
        val innerH = (h - pad * 2).coerceAtLeast(1f)

        // Subtle horizontal guides
        listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
            val y = pad + innerH * frac
            drawLine(
                color = Color.White.copy(alpha = 0.08f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f,
            )
        }

        drawCurvePath(curve.song1Points, primary, w, pad, innerH)
        drawCurvePath(curve.song2Points, tertiary, w, pad, innerH)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCurvePath(
    points: List<Float>,
    color: Color,
    width: Float,
    pad: Float,
    innerH: Float,
) {
    if (points.size < 2) return
    val path = Path()
    points.forEachIndexed { idx, v ->
        val x = (idx.toFloat() / (points.size - 1).toFloat()) * width
        val y = pad + (1f - v.coerceIn(0f, 1f)) * innerH
        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path = path, color = color, style = Stroke(width = 4f, cap = StrokeCap.Round))
    points.forEachIndexed { idx, v ->
        val x = (idx.toFloat() / (points.size - 1).toFloat()) * width
        val y = pad + (1f - v.coerceIn(0f, 1f)) * innerH
        drawCircle(color = color, radius = 6.5f, center = Offset(x, y))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BandMuteRow(
    label: String,
    accent: Color,
    mutes: DixxitBandMutes,
    tagPrefix: String,
    onChange: (DixxitBandMutes) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = accent,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(
                selected = mutes.lows,
                onClick = { onChange(mutes.copy(lows = !mutes.lows)) },
                label = { Text(if (mutes.lows) "Lows OFF" else "Lows", maxLines = 1) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("${tagPrefix}_lows"),
            )
            FilterChip(
                selected = mutes.mids,
                onClick = { onChange(mutes.copy(mids = !mutes.mids)) },
                label = { Text(if (mutes.mids) "Mids OFF" else "Mids", maxLines = 1) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("${tagPrefix}_mids"),
            )
            FilterChip(
                selected = mutes.highs,
                onClick = { onChange(mutes.copy(highs = !mutes.highs)) },
                label = { Text(if (mutes.highs) "Highs OFF" else "Highs", maxLines = 1) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("${tagPrefix}_highs"),
            )
        }
    }
}

@Composable
private fun TimingPill(
    label: String,
    value: String,
    accent: Color,
) {
    CompactStatusPill(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        borderColor = accent.copy(alpha = 0.5f),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = label, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text = value, color = accent, style = CompactPillTextStyle.copy(fontFeatureSettings = "tnum"))
        }
    }
}

private fun msToX(ms: Long, viewStartMs: Long, viewDurationMs: Long, width: Float): Float =
    (((ms - viewStartMs).toFloat() / viewDurationMs.toFloat()).coerceIn(0f, 1f)) * width

private fun formatMsPrecise(ms: Long): String {
    val clamped = ms.coerceAtLeast(0L)
    val totalSec = clamped / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val millis = clamped % 1000L
    return String.format(Locale.US, "%d:%02d.%03d", mins, secs, millis)
}
