package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.dap.dapScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import app.dazzit.player.ui.prepareProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.FilterKind
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.DitherMode
import app.dazzit.player.core.dsp.DitherSettings
import app.dazzit.player.core.dsp.DspChainComposer
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.core.dsp.R2rDacSettings
import app.dazzit.player.core.dsp.TubeAmpSettings
import app.dazzit.player.core.dsp.Tuning432Settings
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.audible
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.NumericReadout
import app.dazzit.player.ui.components.rememberSliderDetent
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeqScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onSelectPreset: (PeqPreset) -> Unit,
    onPreampChange: (Float) -> Unit,
    onAutoPreamp: () -> Unit,
    onUpdateBand: (Int, PeqBand) -> Unit,
    onAddBand: () -> Unit,
    onRemoveBand: (Int) -> Unit,
    onImportText: (String, String) -> Boolean,
    onExportText: () -> String,
    onToggleAutoSwitchDeviceEq: (Boolean) -> Unit = {},
    onPinEqToDevice: () -> Unit = {},
    onUnpinEqForDevice: () -> Unit = {},
    onToggleGraphicEq: (Boolean) -> Unit = {},
    onUpdateGraphicEqBand: (Int, Float) -> Unit = { _, _ -> },
    onApplyGraphicEqPreset: (List<Float>) -> Unit = {},
    onToggleToneControls: (Boolean) -> Unit = {},
    onBassChange: (Float) -> Unit = {},
    onTrebleChange: (Float) -> Unit = {},
    onSelectDitherMode: (DitherMode) -> Unit = {},
    onUpdateDitherSettings: (DitherSettings) -> Unit = {},
    onUpdateTuning432: (Tuning432Settings) -> Unit = {},
    onUpdateTubeAmp: (TubeAmpSettings) -> Unit = {},
    onUpdateR2rDac: (R2rDacSettings) -> Unit = {},
    onChannelBalanceChange: (Float) -> Unit = {},
    onOpenEarmagination: () -> Unit = {},
) {
    val context = LocalContext.current
    var showImportDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showFullscreenCurve by remember { mutableStateOf(false) }
    val search = LocalSearchRow.current
    val short = LocalDazzitAdaptive.current.isShortWindow
    // SearchLanding clears its highlight after 4.5 s. Keep the chosen tab.
    var activeTab by remember { mutableStateOf(eqEntryTab(search)) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(eqEntryIndex(search, short))
    var importNameDraft by remember { mutableStateOf("") }
    var importTextDraft by remember { mutableStateOf("") }
    var readError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pickApoFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            readError = null
            importTextDraft = ""
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = context.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }?.substringBeforeLast('.').orEmpty()
                    val text = checkNotNull(resolver.openInputStream(uri)).bufferedReader().use { reader ->
                        val buffer = CharArray(4096)
                        buildString {
                            while (true) {
                                val count = reader.read(buffer)
                                if (count < 0) break
                                require(length + count <= 512 * 1024) { "Profile exceeds 512 KiB." }
                                append(buffer, 0, count)
                            }
                        }
                    }
                    require(text.isNotBlank()) { "The file is empty." }
                    name to text
                }
            }
            result.onSuccess { (name, text) ->
                importNameDraft = name
                importTextDraft = text
            }.onFailure { readError = it.message ?: "Could not read this file." }
            loading = false
        }
    }
    val sampleRate = app.dazzit.player.core.dsp.SoundDial.rate(uiState.activeTrack?.format?.sampleRate)
    var selectedChannel by remember { mutableStateOf(0) }
    val dualEnabled = uiState.eqPreset.dualChannel
    androidx.compose.runtime.LaunchedEffect(dualEnabled) {
        if (!dualEnabled) selectedChannel = 0
    }
    val editChannel = if (dualEnabled) selectedChannel.coerceIn(0, 1) else 0
    val activeBands = if (editChannel == 1) uiState.eqPreset.rightBands else uiState.eqPreset.bands
    val updateChannelBand: (Int, PeqBand) -> Unit = { idx, band ->
        if (editChannel == 1) {
            val next = uiState.eqPreset.rightBands.toMutableList()
            if (idx in next.indices) {
                next[idx] = band
                onSelectPreset(uiState.eqPreset.copy(rightBands = next))
            }
        } else {
            onUpdateBand(idx, band)
        }
    }
    val addChannelBand: () -> Unit = {
        if (editChannel == 1) {
            val current = uiState.eqPreset.rightBands
            if (current.size < PeqEngine.MAX_BANDS) {
                val newBand = PeqBand(enabled = true, kind = FilterKind.PEAKING, freqHz = 1000f, gainDb = 0f, q = 1.41f)
                onSelectPreset(uiState.eqPreset.copy(rightBands = current + newBand))
            }
        } else {
            onAddBand()
        }
    }
    val removeChannelBand: (Int) -> Unit = { idx ->
        if (editChannel == 1) {
            val next = uiState.eqPreset.rightBands.toMutableList()
            if (next.size > 1 && idx in next.indices) {
                next.removeAt(idx)
                onSelectPreset(uiState.eqPreset.copy(rightBands = next))
            }
        } else {
            onRemoveBand(idx)
        }
    }
    val linkedProfile = LocalAudioTools.current?.peqLibrary?.assigned?.collectAsState()?.value
    val pinnedForDevice = uiState.settings.deviceEqBindings[uiState.activeOutputDeviceType.name]
    val dspExtras = uiState.dspExtras()
    val heard = uiState.audible()
    val easyState by app.dazzit.player.core.EasyEqPrefs.state.collectAsState()
    val speaker by app.dazzit.player.core.SpeakerAutoEqEngine.state.collectAsState()
    val bypass = uiState.settings.pureMode || uiState.eqAudition != null
    val effectiveCurvePreset = remember(heard.eqEnabled, heard.eqPreset, dspExtras, easyState, speaker, sampleRate, bypass) {
        val base = DspChainComposer.composeEffectivePreset(heard.eqEnabled, heard.eqPreset, dspExtras)
        val output = if (bypass) base else app.dazzit.player.ui.composeOutputEq(
            base, easyState.activeProfile, speaker, sampleRate,
        )
        output ?: PeqPreset("Flat", 0f, emptyList())
    }
    val anyDspChangesAudio = !effectiveCurvePreset.isFlat() || DspChainComposer.nonEqActive(dspExtras)

    val peqActive = heard.eqEnabled && PeqEngine.changesAudio(heard.eqPreset)
    val geqActive = heard.settings.graphicEqEnabled && uiState.settings.graphicEqBandsDb.any { kotlin.math.abs(it) > 0.01f }
    val toneActive = heard.settings.toneEnabled && (kotlin.math.abs(uiState.settings.bassDb) > 0.01f || kotlin.math.abs(uiState.settings.trebleDb) > 0.01f)
    val eqActiveInChain = !effectiveCurvePreset.isFlat()
    val otherDspModules = buildList {
        if (!bypass && easyState.activeProfile.dialActive && eqActiveInChain) add("EasyEQ")
        if (dspExtras.tuning432.enabled) add(dspExtras.tuning432.summaryLabel)
        if (dspExtras.tubeAmp.isAudiblyChanging()) add("Tube Amp")
        if (dspExtras.r2rDac.isAudiblyChanging()) add("R2R DAC")
        if (dspExtras.ditherSettings.enabled) add("Dither")
        if (dspExtras.dazzmosphere.enabled) add("Dazzmosphere")
        if (dspExtras.dazzhhh != null) add("Dazzhhh")
        if (dspExtras.crossfeed != app.dazzit.player.core.dsp.CrossfeedLevel.OFF) add("Crossfeed")
        if (dspExtras.impulseActive) add("Correction")
    }
    val allActiveDspModules = buildList {
        if (peqActive) add("PEQ")
        if (geqActive) add("GEQ")
        if (toneActive) add("Tone")
        addAll(otherDspModules)
    }
    val otherDspSummary = otherDspModules.joinToString(", ")
    val topBarSubtitle = if (allActiveDspModules.isNotEmpty()) {
        "${allActiveDspModules.joinToString(" + ")}"
    } else if (uiState.settings.pureMode) {
        "Pure Mode"
    } else {
        "${uiState.eqPreset.name}, off"
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("eq_back_button")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(
                            "DSP & Equalizer",
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = topBarSubtitle,
                            style = MonoSmStyle,
                            color = if (allActiveDspModules.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    FidelityStatusPill(
                        status = uiState.outputStatus,
                        modifier = Modifier.padding(end = 12.dp),
                    )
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
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .align(Alignment.TopCenter)
                    .dapScroll(listState),
                contentPadding = PaddingValues(horizontal = if (short) 12.dp else 20.dp, vertical = if (short) 6.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 14.dp),
            ) {
                item {
                    // Output Device Auto-EQ pinning
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-EQ for ${uiState.activeOutputDeviceName}",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = if (linkedProfile != null) {
                                        "Linked to $linkedProfile"
                                    } else if (pinnedForDevice != null) {
                                        "${pinnedForDevice.presetName} (${if (pinnedForDevice.enabled) "ON" else "OFF"})"
                                    } else {
                                        "None pinned"
                                    },
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            app.dazzit.player.ui.hig.HigSwitch(
                                checked = uiState.settings.autoSwitchEqByDevice,
                                onCheckedChange = onToggleAutoSwitchDeviceEq,
                                modifier = Modifier.testTag("eq_autoswitch_switch"),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onPinEqToDevice,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("eq_pin_device_button"),
                            ) {
                                val deviceLabel = when (uiState.activeOutputDeviceType) {
                                    app.dazzit.player.core.OutputDeviceType.USB_DAC -> "USB DAC"
                                    app.dazzit.player.core.OutputDeviceType.BLUETOOTH -> "Bluetooth"
                                    app.dazzit.player.core.OutputDeviceType.SPEAKER -> "Speaker"
                                    app.dazzit.player.core.OutputDeviceType.HEADSET -> "Headphones"
                                    app.dazzit.player.core.OutputDeviceType.OTHER -> "this output"
                                }
                                Text(
                                    text = if (linkedProfile != null) "Pin default" else "Pin to $deviceLabel",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (pinnedForDevice != null) {
                                TextButton(
                                    onClick = onUnpinEqForDevice,
                                    modifier = Modifier.testTag("eq_unpin_device_button"),
                                ) {
                                    Text("Clear Pin")
                                }
                            }
                        }
                    }
                }

                item(key = "listening_effects") { ListeningEffects() }

                item(key = "earmagination_entry") {
                    val earmag = uiState.earmagination
                    val earmagSubtitle = if (earmag.enabled && earmag.targetModel != null) {
                        "${earmag.targetModel.displayLabel}"
                    } else {
                        "Make your IEM or headphone sound like another"
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsGroup("Profiles") {
                            SettingsNavRow(Icons.Outlined.FileDownload, "Import PEQ", "AutoEQ, Peace or Squiglink",
                                { showImportDialog = true }, "eq_import_button")
                            SettingsNavRow(Icons.Outlined.Headphones, "Earmagination", earmagSubtitle,
                                onOpenEarmagination, "eq_earmagination_button")
                            SavedProfiles()
                        }
                        app.dazzit.player.ui.components.EarmaginationPill(
                            state = earmag,
                            onClick = onOpenEarmagination,
                        )
                    }
                }
                item {
                    // Unified Frequency response curve (gesture-locked inline; edit in Fullscreen)
                    PeqResponseCurve(
                        preset = effectiveCurvePreset,
                        sampleRate = sampleRate,
                        enabled = anyDspChangesAudio,
                        onOpenFullscreen = { showFullscreenCurve = true },
                    )
                }

                item {
                    val tabScroll = rememberScrollState()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .dapScroll(tabScroll, horizontal = true)
                            .horizontalScroll(tabScroll),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DspSectionTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .selectable(selected, role = Role.Tab) { activeTab = tab }
                                    .defaultMinSize(minHeight = 44.dp)
                                    .searchTarget(when (tab) {
                                        DspSectionTab.PARAMETRIC -> "peq"
                                        DspSectionTab.GRAPHIC_10 -> "geq"
                                        DspSectionTab.TONE_DITHER -> "tone"
                                        DspSectionTab.EASY_EQ -> "easyeq"
                                        DspSectionTab.SPEAKER_EQ -> "speaker_eq"
                                    })
                                    .testTag("dsp_tab_${tab.name.lowercase(Locale.US)}"),
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.wrapContentSize().padding(horizontal = if (short) 12.dp else 16.dp, vertical = 12.dp),
                                )
                            }
                        }
                    }
                }

                if (activeTab == DspSectionTab.EASY_EQ) {
                    item(key = "easy_eq_tab") {
                        app.dazzit.player.ui.components.EasyEqTab(
                            sampleRate = sampleRate, bypass = bypass,
                            onApplyDazzuApo = { name, apoText -> onImportText(name, apoText) },
                        )
                    }
                }
                if (activeTab == DspSectionTab.PARAMETRIC) {
                    item {
                        SquigLinkStudioCard(
                            currentPreset = uiState.eqPreset,
                            eqEnabled = uiState.eqEnabled,
                            sampleRate = sampleRate,
                            onApplyPreset = { solved ->
                                onSelectPreset(solved)
                                if (!uiState.eqEnabled) onToggleEq(true)
                            },
                        )
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val peqPromptOff = rememberPureModeOffPrompt()
                            val peqPure = peqPromptOff != null
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Enable PEQ", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = when {
                                        peqPure -> PAUSED_BY_PURE_MODE
                                        peqActive && dualEnabled -> "L ${uiState.eqPreset.bands.size}, R ${uiState.eqPreset.rightBands.size} bands"
                                        peqActive -> "${uiState.eqPreset.bands.size} of ${PeqEngine.MAX_BANDS} bands"
                                        otherDspSummary.isNotBlank() -> "PEQ off, other effects on: $otherDspSummary"
                                        else -> "Off"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (!peqPure && (peqActive || otherDspSummary.isNotBlank())) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            app.dazzit.player.ui.hig.HigSwitch(
                                checked = uiState.eqEnabled,
                                onCheckedChange = { if (peqPromptOff != null) peqPromptOff() else onToggleEq(it) },
                                modifier = Modifier.pureModeDim(peqPure).testTag("eq_enable_switch"),
                            )
                        }
                    }

                    item(key = "peq_dual_channel_card") {
                        DualChannelPeqCard(
                            preset = uiState.eqPreset,
                            selectedChannel = editChannel,
                            onSelectChannel = { selectedChannel = it },
                            onToggleDual = { enabled ->
                                if (enabled) {
                                    val seeded = if (uiState.eqPreset.rightBands.isEmpty()) {
                                        uiState.eqPreset.bands.toList()
                                    } else {
                                        uiState.eqPreset.rightBands
                                    }
                                    onSelectPreset(uiState.eqPreset.copy(dualChannel = true, rightBands = seeded))
                                } else {
                                    selectedChannel = 0
                                    onSelectPreset(uiState.eqPreset.copy(dualChannel = false))
                                }
                            },
                            onCopyLeftToRight = { onSelectPreset(uiState.eqPreset.copyLeftToRight()) },
                            onCopyRightToLeft = { onSelectPreset(uiState.eqPreset.copyRightToLeft()) },
                            onLeftTrimChange = { db -> onSelectPreset(uiState.eqPreset.copy(leftTrimDb = PeqPreset.trimDb(db))) },
                            onRightTrimChange = { db -> onSelectPreset(uiState.eqPreset.copy(rightTrimDb = PeqPreset.trimDb(db))) },
                            onResetTrims = { onSelectPreset(uiState.eqPreset.resetChannelTrims()) },
                        )
                    }

                    item {
                        // Custom EQ action bar (no pre-bundled presets)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (dualEnabled) {
                                    if (editChannel == 1) "Right, ${activeBands.size} of ${PeqEngine.MAX_BANDS}" else "Left, ${activeBands.size} of ${PeqEngine.MAX_BANDS}"
                                } else {
                                    "${activeBands.size} of ${PeqEngine.MAX_BANDS} bands"
                                },
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            TextButton(
                                onClick = {
                                    selectedChannel = 0
                                    onSelectPreset(PeqEngine.flatDefault())
                                },
                                modifier = Modifier.testTag("eq_reset_flat_button"),
                            ) {
                                Text("Reset Flat")
                            }
                        }
                    }

                    item {
                        // Preamp & Import/Export controls
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                PeqNumericField(
                                    label = "Preamp (dB)",
                                    valueText = String.format(Locale.US, "%.1f", uiState.eqPreset.preampDb),
                                    allowNegative = true,
                                    onCommit = { v -> onPreampChange(v.coerceIn(-40f, 12f)) },
                                    modifier = Modifier.weight(1f).widthIn(max = 140.dp).testTag("peq_preamp_input"),
                                )
                                TextButton(onClick = onAutoPreamp) {
                                    Text("Auto Headroom", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { showExportDialog = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("eq_export_button"),
                                ) {
                                    Text("Export APO")
                                }
                                Button(
                                    onClick = addChannelBand,
                                    enabled = activeBands.size < PeqEngine.MAX_BANDS,
                                    modifier = Modifier.testTag("eq_add_band_button"),
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = "Add Band")
                                }
                            }
                        }
                    }

                    itemsIndexed(
                        items = activeBands,
                        key = { index, _ -> "${if (editChannel == 1) "R" else "L"}_$index" },
                    ) { index, band ->
                        PeqBandCard(
                            index = index,
                            band = band,
                            canDelete = activeBands.size > 1,
                            onUpdate = { updateChannelBand(index, it) },
                            onRemove = { removeChannelBand(index) },
                        )
                    }
                }

                if (activeTab == DspSectionTab.GRAPHIC_10) {
                    item {
                        GraphicEqDeckCard(
                            enabled = uiState.settings.graphicEqEnabled,
                            bandsDb = uiState.settings.graphicEqBandsDb,
                            onToggle = onToggleGraphicEq,
                            onUpdateBand = onUpdateGraphicEqBand,
                            onApplyPreset = onApplyGraphicEqPreset,
                            otherDspActiveSummary = buildList {
                                if (peqActive) add("PEQ")
                                if (toneActive) add("Tone")
                                addAll(otherDspModules)
                            }.joinToString(", "),
                        )
                    }
                }

                if (activeTab == DspSectionTab.TONE_DITHER) {
                    item {
                        val balPromptOff = rememberPureModeOffPrompt()
                        val balPure = balPromptOff != null
                        val bal = uiState.settings.channelBalance.coerceIn(-1f, 1f)
                        val balLabel = when {
                            balPure -> PAUSED_BY_PURE_MODE
                            kotlin.math.abs(bal) <= 0.005f -> "Center"
                            bal < 0f -> "L ${(kotlin.math.abs(bal) * 100).toInt()}%"
                            else -> "R ${(bal * 100).toInt()}%"
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).pureModeDim(balPure),
                        ) {
                            val balCenter = rememberSliderDetent(0f, 0.06f)
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Balance", style = MaterialTheme.typography.titleSmall)
                                    if (kotlin.math.abs(bal) > 0.005f) {
                                        TextButton(
                                            onClick = { if (balPromptOff != null) balPromptOff() else onChannelBalanceChange(0f) },
                                            modifier = Modifier.testTag("eq_lr_balance_reset"),
                                        ) { Text("Center") }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    HigSlider(
                                        value = bal,
                                        onValueChange = { raw ->
                                            if (balPromptOff != null) {
                                                balPromptOff()
                                            } else {
                                                val snapped = (balCenter.snap(raw) * 100f).roundToInt() / 100f
                                                onChannelBalanceChange(snapped.coerceIn(-1f, 1f))
                                            }
                                        },
                                        onValueChangeFinished = balCenter::release,
                                        valueRange = -1f..1f,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("eq_lr_balance_slider"),
                                    )
                                    Box(
                                        modifier = Modifier.widthIn(min = 60.dp),
                                        contentAlignment = Alignment.CenterEnd,
                                    ) {
                                        NumericReadout(
                                            text = balLabel,
                                            style = MonoMdStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.testTag("eq_lr_balance_value"),
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(end = 72.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("L", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("Center", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("R", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    item {
                        ToneAndDitherCard(
                            toneEnabled = uiState.settings.toneEnabled,
                            bassDb = uiState.settings.bassDb,
                            trebleDb = uiState.settings.trebleDb,
                            ditherMode = uiState.settings.ditherMode,
                            ditherSettings = uiState.settings.ditherSettings,
                            tuning432 = uiState.settings.tuning432,
                            tubeAmp = uiState.settings.tubeAmp,
                            r2rDac = uiState.settings.r2rDac,
                            onToggleTone = onToggleToneControls,
                            onBassChange = onBassChange,
                            onTrebleChange = onTrebleChange,
                            onSelectDitherMode = onSelectDitherMode,
                            onUpdateDitherSettings = onUpdateDitherSettings,
                            onUpdateTuning432 = onUpdateTuning432,
                            onUpdateTubeAmp = onUpdateTubeAmp,
                            onUpdateR2rDac = onUpdateR2rDac,
                            eqActiveInChain = eqActiveInChain,
                        )
                    }
                }
                if (activeTab == DspSectionTab.SPEAKER_EQ) {
                    item(key = "speaker_autoeq_tab") {
                        app.dazzit.player.ui.components.SpeakerAutoEqCard()
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        val tools = LocalAudioTools.current
        val library = tools?.peqLibrary
        val saved = library?.profiles?.collectAsState()?.value.orEmpty()
        val preview by produceState<Result<PeqPreset>?>(null, importTextDraft, importNameDraft, sampleRate, dspExtras) {
            value = null
            if (importTextDraft.isNotBlank()) {
                kotlinx.coroutines.delay(150)
                value = withContext(Dispatchers.Default) {
                    runCatching { uiState.prepareProfile(importNameDraft, importTextDraft) }
                }
            }
        }
        val candidate = preview?.getOrNull()
        val replaces = saved.any { it.name == candidate?.name }
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showImportDialog = false },
        ) {
            val importScroll = rememberScrollState()
            Column(
                modifier = Modifier.fillMaxWidth().dapScroll(importScroll).verticalScroll(importScroll)
                    .padding(if (short) 12.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Import PEQ", style = MaterialTheme.typography.titleMedium)
                app.dazzit.player.ui.hig.HigButton(
                    text = if (loading) "Reading..." else "Choose TXT or JSON",
                    enabled = !loading,
                    onClick = { pickApoFileLauncher.launch(arrayOf("text/*", "*/*")) },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.fillMaxWidth().testTag("eq_pick_file_button"),
                )
                OutlinedTextField(
                    value = importNameDraft,
                    onValueChange = { importNameDraft = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = importTextDraft,
                    onValueChange = { readError = null; importTextDraft = it.take(512 * 1024) },
                    label = { Text("Paste filters or JSON") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                candidate?.let { preset ->
                    Text("${preset.bands.count { it.enabled }} active filters, Preamp ${preset.preampDb} dB")
                    PeqResponseCurve(preset, sampleRate, true, null)
                }
                (readError ?: preview?.exceptionOrNull()?.message)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Cancel",
                        onClick = { showImportDialog = false },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = if (replaces) "Replace & apply" else "Save & apply",
                        enabled = candidate != null && !loading,
                        onClick = {
                            if (candidate != null && (tools?.saveAndActivate(candidate) ?: onImportText(importNameDraft, importTextDraft))) {
                                showImportDialog = false
                                activeTab = DspSectionTab.PARAMETRIC
                                importTextDraft = ""
                                importNameDraft = ""
                            } else readError = "Could not save this profile."
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (showExportDialog) {
        val exported = remember(uiState.eqPreset) { onExportText() }
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showExportDialog = false },
        ) {
            val exportScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .dapScroll(exportScroll)
                    .verticalScroll(exportScroll)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Equalizer APO Export", style = MaterialTheme.typography.titleMedium)
                Text(text = exported, style = MonoSmStyle)
                app.dazzit.player.ui.hig.HigButton(
                    text = "Done",
                    onClick = { showExportDialog = false },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showFullscreenCurve) {
        app.dazzit.player.ui.components.FullscreenPeqCurveDialog(
            bands = activeBands,
            preampDb = uiState.eqPreset.preampDb,
            onUpdateBand = { idx, freqHz, gainDb, q ->
                val prev = activeBands.getOrNull(idx) ?: return@FullscreenPeqCurveDialog
                updateChannelBand(idx, prev.copy(freqHz = freqHz, gainDb = gainDb, q = q))
            },
            onResetFlat = {
                selectedChannel = 0
                onSelectPreset(PeqEngine.flatDefault())
            },
            onDismiss = { showFullscreenCurve = false },
        )
    }
}

@Composable
private fun DualChannelPeqCard(
    preset: PeqPreset,
    selectedChannel: Int,
    onSelectChannel: (Int) -> Unit,
    onToggleDual: (Boolean) -> Unit,
    onCopyLeftToRight: () -> Unit,
    onCopyRightToLeft: () -> Unit,
    onLeftTrimChange: (Float) -> Unit,
    onRightTrimChange: (Float) -> Unit,
    onResetTrims: () -> Unit,
) {
    val higColors = app.dazzit.player.ui.hig.rememberHigColors()
    val cardShape = remember { app.dazzit.player.ui.hig.ContinuousRoundedShape(app.dazzit.player.ui.hig.HigRadius.group) }
    val leftTrim = preset.trimForChannel(0)
    val rightTrim = preset.trimForChannel(1)
    val hasTrim = leftTrim != 0f || rightTrim != 0f
    val leftDetent = rememberSliderDetent(0f, 0.25f)
    val rightDetent = rememberSliderDetent(0f, 0.25f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(higColors.secondaryGroupedBackground, cardShape)
            .animateContentSize(LocalDazzitMotion.current.springSpec(0.88f, 380f))
            .padding(app.dazzit.player.ui.hig.HigSpacing.x2),
        verticalArrangement = Arrangement.spacedBy(app.dazzit.player.ui.hig.HigSpacing.x1),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Independent L/R", style = app.dazzit.player.ui.hig.HigType.headline, color = higColors.label)
                Text(
                    text = if (preset.dualChannel) "Separate filters for each channel" else "Shared filters across L and R",
                    style = app.dazzit.player.ui.hig.HigType.footnote,
                    color = higColors.secondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            app.dazzit.player.ui.hig.HigSwitch(
                checked = preset.dualChannel,
                onCheckedChange = onToggleDual,
                modifier = Modifier.testTag("peq_dual_channel_switch"),
            )
        }

        if (preset.dualChannel) {
            app.dazzit.player.ui.hig.HigSegmentedControl(
                options = listOf("Left (L)", "Right (R)"),
                selectedIndex = selectedChannel.coerceIn(0, 1),
                onSelect = onSelectChannel,
                modifier = Modifier.testTag("peq_channel_segment"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(app.dazzit.player.ui.hig.HigSpacing.x1),
            ) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "Copy L → R",
                    onClick = onCopyLeftToRight,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.weight(1f).testTag("peq_copy_l_to_r"),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Copy R → L",
                    onClick = onCopyRightToLeft,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.weight(1f).testTag("peq_copy_r_to_l"),
                )
            }
        }

        androidx.compose.material3.HorizontalDivider(
            thickness = app.dazzit.player.ui.hig.higHairline(),
            color = higColors.separator,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Channel Trim (±6 dB)", style = app.dazzit.player.ui.hig.HigType.subheadline, color = higColors.label)
            if (hasTrim) {
                TextButton(
                    onClick = onResetTrims,
                    modifier = Modifier.testTag("peq_reset_trims_button"),
                ) {
                    Text("Reset")
                }
            }
        }

        ChannelTrimSliderRow(
            label = "L",
            value = leftTrim,
            onValueChange = { raw -> onLeftTrimChange(PeqPreset.trimDb(leftDetent.snap(raw))) },
            onValueChangeFinished = leftDetent::release,
            sliderTag = "peq_left_trim_slider",
            valueTag = "peq_left_trim_value",
        )
        ChannelTrimSliderRow(
            label = "R",
            value = rightTrim,
            onValueChange = { raw -> onRightTrimChange(PeqPreset.trimDb(rightDetent.snap(raw))) },
            onValueChangeFinished = rightDetent::release,
            sliderTag = "peq_right_trim_slider",
            valueTag = "peq_right_trim_value",
        )
    }
}

@Composable
private fun ChannelTrimSliderRow(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    sliderTag: String,
    valueTag: String,
) {
    val higColors = app.dazzit.player.ui.hig.rememberHigColors()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(app.dazzit.player.ui.hig.HigSpacing.x1),
    ) {
        Text(
            text = label,
            style = MonoSmStyle,
            color = higColors.secondaryLabel,
            modifier = Modifier.width(18.dp),
        )
        HigSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = -6f..6f,
            modifier = Modifier.weight(1f).testTag(sliderTag),
        )
        Box(
            modifier = Modifier.widthIn(min = 58.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            NumericReadout(
                text = String.format(Locale.US, "%+.1f dB", value),
                style = MonoSmStyle,
                color = if (value != 0f) higColors.accent else higColors.secondaryLabel,
                modifier = Modifier.testTag(valueTag),
            )
        }
    }
}

@Composable
private fun PeqResponseCurve(
    preset: PeqPreset,
    sampleRate: Int,
    enabled: Boolean,
    onOpenFullscreen: (() -> Unit)?,
) {
    val motion = LocalDazzitMotion.current
    val higColors = app.dazzit.player.ui.hig.rememberHigColors()
    val primary = MaterialTheme.colorScheme.primary
    val curveTopHz = minOf(20_000, (sampleRate * .48).toInt())
    val showDual = preset.dualChannel || preset.trimForChannel(0) != preset.trimForChannel(1)
    val altCurve = remember(higColors.isDark, primary) {
        val cyan = if (higColors.isDark) {
            androidx.compose.ui.graphics.Color(0xFF64D2FF)
        } else {
            androidx.compose.ui.graphics.Color(0xFF0071A4)
        }
        val dist = kotlin.math.abs(primary.red - cyan.red) +
            kotlin.math.abs(primary.green - cyan.green) +
            kotlin.math.abs(primary.blue - cyan.blue)
        if (dist < 0.35f) higColors.systemGreen else cyan
    }
    val lineColor by animateColorAsState(
        targetValue = if (enabled) primary else MaterialTheme.colorScheme.outline,
        animationSpec = motion.tweenSpec(260),
        label = "peqCurveColor",
    )
    val rightColor by animateColorAsState(
        targetValue = if (enabled) altCurve else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
        animationSpec = motion.tweenSpec(260),
        label = "peqRightCurveColor",
    )
    val response = remember(preset, sampleRate) { PeqEngine.Response(preset, sampleRate) }
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "20–$curveTopHz Hz",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 6.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (showDual) {
                    Text("L", style = MonoSmStyle, color = lineColor)
                    Text("R", style = MonoSmStyle, color = rightColor)
                }
                Text("±18 dB", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline)
                if (onOpenFullscreen != null) TextButton(
                    onClick = onOpenFullscreen,
                    modifier = Modifier.testTag("peq_open_fullscreen_button"),
                ) {
                    Text("Edit PEQ", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (LocalDazzitAdaptive.current.isShortWindow) 96.dp else 140.dp),
        ) {
            val w = size.width
            val h = size.height
            val midY = h * 0.5f

            // Zero dB line + +/- 9 dB guides
            drawLine(gridColor, Offset(0f, midY), Offset(w, midY), strokeWidth = 1.5f)
            drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 1f)
            drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, h * 0.75f), Offset(w, h * 0.75f), strokeWidth = 1f)

            val steps = 120
            val leftPath = Path()
            val rightPath = if (showDual) Path() else null
            for (i in 0..steps) {
                val t = i.toFloat() / steps.toFloat()
                val freq = (20.0 * (curveTopHz / 20.0).pow(t.toDouble())).toFloat()
                val x = t * w
                val leftDb = response.responseDbForChannel(0, freq).coerceIn(-18f, 18f)
                val leftY = midY - (leftDb / 18f) * (h * 0.46f)
                if (i == 0) leftPath.moveTo(x, leftY) else leftPath.lineTo(x, leftY)
                if (rightPath != null) {
                    val rightDb = response.responseDbForChannel(1, freq).coerceIn(-18f, 18f)
                    val rightY = midY - (rightDb / 18f) * (h * 0.46f)
                    if (i == 0) rightPath.moveTo(x, rightY) else rightPath.lineTo(x, rightY)
                }
            }
            if (rightPath != null) {
                drawPath(
                    path = rightPath,
                    color = rightColor,
                    style = Stroke(width = 3.0f, cap = StrokeCap.Round),
                )
            }
            drawPath(
                path = leftPath,
                color = lineColor,
                style = Stroke(width = 3.5f, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun PeqBandCard(
    index: Int,
    band: PeqBand,
    canDelete: Boolean,
    onUpdate: (PeqBand) -> Unit,
    onRemove: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val supportsGain = band.kind == FilterKind.PEAKING ||
        band.kind == FilterKind.LOW_SHELF ||
        band.kind == FilterKind.HIGH_SHELF
    val logRatio = remember { ln(PeqEngine.MAX_FREQ_HZ / PeqEngine.MIN_FREQ_HZ) }
    val freqSliderPos = (ln(band.freqHz.coerceIn(PeqEngine.MIN_FREQ_HZ, PeqEngine.MAX_FREQ_HZ) / PeqEngine.MIN_FREQ_HZ) / logRatio).coerceIn(0f, 1f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(motion.springSpec(0.88f, 380f))
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = String.format(
                    Locale.US,
                    "Band %d, %s, %d Hz, %+.1f dB, Q %.2f",
                    index + 1,
                    band.kind.code,
                    band.freqHz.toInt(),
                    band.gainDb,
                    band.q,
                ),
                style = MonoSmStyle,
                color = if (band.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = band.enabled,
                    onCheckedChange = { onUpdate(band.copy(enabled = it)) },
                    modifier = Modifier.testTag("peq_band_${index}_enable"),
                )
                if (canDelete) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.testTag("peq_band_${index}_remove"),
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove band")
                    }
                }
            }
        }

        // Filter kind chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterKind.entries.forEach { kind ->
                val selected = band.kind == kind
                val chipBg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                    animationSpec = motion.tweenSpec(200),
                    label = "peqChipBg_${kind.code}",
                )
                val chipFg by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = motion.tweenSpec(200),
                    label = "peqChipFg_${kind.code}",
                )
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .applePressScale(0.95f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onUpdate(band.copy(kind = kind)) }
                        .testTag("peq_band_${index}_kind_${kind.code}"),
                    color = chipBg,
                ) {
                    Text(
                        text = kind.code,
                        style = MonoSmStyle,
                        color = chipFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.wrapContentSize().padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }

        if (supportsGain) {
            PeqNumericField(
                label = "Gain (dB, ±${PeqEngine.MAX_UI_GAIN_DB.toInt()})",
                valueText = String.format(Locale.US, "%.1f", band.gainDb),
                allowNegative = true,
                onCommit = { v -> onUpdate(band.copy(gainDb = v.coerceIn(-PeqEngine.MAX_UI_GAIN_DB, PeqEngine.MAX_UI_GAIN_DB))) },
                modifier = Modifier.fillMaxWidth().testTag("peq_band_${index}_gain"),
            )
        }

        PeqNumericField(
            label = "Frequency (Hz, 1 – 28000)",
            valueText = if (band.freqHz < 10f) String.format(Locale.US, "%.1f", band.freqHz) else "${band.freqHz.toInt()}",
            allowNegative = false,
            onCommit = { v -> onUpdate(band.copy(freqHz = v.coerceIn(PeqEngine.MIN_FREQ_HZ, PeqEngine.MAX_FREQ_HZ))) },
            modifier = Modifier.fillMaxWidth().testTag("peq_band_${index}_freq"),
        )

        PeqNumericField(
            label = "Q Factor (0.05 – 40.0)",
            valueText = String.format(Locale.US, "%.2f", band.q),
            allowNegative = false,
            onCommit = { v -> onUpdate(band.copy(q = v.coerceIn(PeqEngine.MIN_Q, PeqEngine.MAX_Q))) },
            modifier = Modifier.fillMaxWidth().testTag("peq_band_${index}_q"),
        )
    }
}

@Composable
internal fun PeqNumericField(
    label: String,
    valueText: String,
    allowNegative: Boolean,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    step: Float = if (label.contains("Freq", ignoreCase = true)) 10f else if (label.contains("Q", ignoreCase = true)) 0.05f else 0.1f,
) {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    var draft by remember { mutableStateOf(valueText) }
    var focused by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(valueText, focused) {
        if (!focused && draft != valueText) draft = valueText
    }

    fun applyDelta(delta: Float) {
        val current = draft.trim().replace(',', '.').toFloatOrNull()
            ?: valueText.trim().replace(',', '.').toFloatOrNull()
            ?: 0f
        onCommit(current + delta)
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TextButton(
            onClick = { applyDelta(-step) },
            modifier = Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 40.dp),
        ) {
            Text("−", style = MonoMdStyle)
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { next ->
                draft = next.filter { ch ->
                    ch.isDigit() || ch == '.' || ch == ',' || (allowNegative && ch == '-')
                }
            },
            label = { Text(label) },
            singleLine = true,
            textStyle = MonoSmStyle.copy(color = MaterialTheme.colorScheme.primary),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = if (allowNegative) {
                    androidx.compose.ui.text.input.KeyboardType.Text
                } else {
                    androidx.compose.ui.text.input.KeyboardType.Decimal
                },
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onDone = {
                    draft.trim().replace(',', '.').toFloatOrNull()?.let(onCommit) ?: run { draft = valueText }
                    focusManager.clearFocus()
                },
            ),
            modifier = Modifier
                .weight(1f)
                .pointerInput(valueText, step) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        if (!focused) {
                            val sensitivity = if (kotlin.math.abs(dragAmount) < 4f) 0.35f else 1f
                            applyDelta((dragAmount * 0.25f) * step * sensitivity)
                        }
                    }
                }
                .onFocusChanged { state ->
                    if (focused && !state.isFocused) {
                        draft.trim().replace(',', '.').toFloatOrNull()?.let(onCommit) ?: run { draft = valueText }
                    }
                    focused = state.isFocused
                },
        )
        TextButton(
            onClick = { applyDelta(step) },
            modifier = Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 40.dp),
        ) {
            Text("+", style = MonoMdStyle)
        }
    }
}
