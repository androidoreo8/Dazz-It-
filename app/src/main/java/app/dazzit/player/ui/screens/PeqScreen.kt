package app.dazzit.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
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
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.PeqBand
import app.dazzit.player.core.PeqPreset
import app.dazzit.player.core.dsp.PeqEngine
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.pow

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
) {
    var showImportDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    val sampleRate = uiState.activeTrack?.format?.sampleRate ?: 48_000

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
                        Text("Parametric EQ", style = MaterialTheme.typography.headlineSmall)
                        Text(uiState.eqPreset.name, style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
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
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    // Enable toggle + Import/Export row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Parametric EQ", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (uiState.eqEnabled && PeqEngine.changesAudio(uiState.eqPreset)) {
                                    "Active DSP · Fidelity label reads Processing"
                                } else {
                                    "Flat or bypassed · Preserves Bit-Perfect"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = uiState.eqEnabled,
                            onCheckedChange = onToggleEq,
                            modifier = Modifier.testTag("eq_enable_switch"),
                        )
                    }
                }

                item {
                    // Frequency response curve
                    PeqResponseCurve(
                        preset = uiState.eqPreset,
                        sampleRate = sampleRate,
                        enabled = uiState.eqEnabled,
                    )
                }

                item {
                    // Preset pills
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PeqEngine.builtInPresets.forEach { preset ->
                            val selected = preset.name == uiState.eqPreset.name
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onSelectPreset(preset) },
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = preset.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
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
                            Text(
                                text = String.format(Locale.US, "Preamp: %.1f dB", uiState.eqPreset.preampDb),
                                style = MonoMdStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            TextButton(onClick = onAutoPreamp) {
                                Text("Auto Headroom")
                            }
                        }
                        Slider(
                            value = uiState.eqPreset.preampDb,
                            onValueChange = onPreampChange,
                            valueRange = -24f..12f,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { showImportDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("eq_import_button"),
                            ) {
                                Icon(Icons.Outlined.UploadFile, contentDescription = null)
                                Spacer(modifier = Modifier.padding(4.dp))
                                Text("Import AutoEq")
                            }
                            OutlinedButton(
                                onClick = { showExportDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("eq_export_button"),
                            ) {
                                Text("Export APO")
                            }
                            Button(
                                onClick = onAddBand,
                                modifier = Modifier.testTag("eq_add_band_button"),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Add Band")
                            }
                        }
                    }
                }

                itemsIndexed(uiState.eqPreset.bands) { index, band ->
                    PeqBandCard(
                        index = index,
                        band = band,
                        canDelete = uiState.eqPreset.bands.size > 1,
                        onUpdate = { onUpdateBand(index, it) },
                        onRemove = { onRemoveBand(index) },
                    )
                }
            }
        }
    }

    if (showImportDialog) {
        var name by remember { mutableStateOf("Custom AutoEq") }
        var text by remember {
            mutableStateOf("Preamp: -4.0 dB\nFilter 1: ON PK Fc 1000 Hz Gain 4.0 dB Q 1.41")
        }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import AutoEq / Equalizer APO") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Preset name") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("APO text") },
                        minLines = 5,
                        maxLines = 10,
                    )
                    uiState.eqError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (onImportText(name, text)) showImportDialog = false
                }) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showExportDialog) {
        val exported = remember(uiState.eqPreset) { onExportText() }
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Equalizer APO Export") },
            text = {
                Text(text = exported, style = MonoSmStyle)
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) { Text("Done") }
            },
        )
    }
}

@Composable
private fun PeqResponseCurve(
    preset: PeqPreset,
    sampleRate: Int,
    enabled: Boolean,
) {
    val lineColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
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
        ) {
            Text("20 Hz — 20 kHz RESPONSE", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("±18 dB", style = MonoSmStyle, color = MaterialTheme.colorScheme.outline)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
        ) {
            val w = size.width
            val h = size.height
            val midY = h * 0.5f

            // Zero dB line + +/- 9 dB guides
            drawLine(gridColor, Offset(0f, midY), Offset(w, midY), strokeWidth = 1.5f)
            drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 1f)
            drawLine(gridColor.copy(alpha = 0.25f), Offset(0f, h * 0.75f), Offset(w, h * 0.75f), strokeWidth = 1f)

            val path = Path()
            val steps = 120
            for (i in 0..steps) {
                val t = i.toFloat() / steps.toFloat()
                val freq = (20.0 * (1000.0).pow(t.toDouble())).toFloat()
                val db = PeqEngine.responseDb(preset, sampleRate, freq).coerceIn(-18f, 18f)
                val x = t * w
                val y = midY - (db / 18f) * (h * 0.46f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = String.format(
                    Locale.US,
                    "Band %d · %s · %d Hz · %+.1f dB · Q %.2f",
                    index + 1,
                    band.kind.code,
                    band.freqHz.toInt(),
                    band.gainDb,
                    band.q,
                ),
                style = MonoSmStyle,
                color = if (band.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = band.enabled,
                    onCheckedChange = { onUpdate(band.copy(enabled = it)) },
                )
                if (canDelete) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove band")
                    }
                }
            }
        }
        Text("Gain", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = band.gainDb,
            onValueChange = { onUpdate(band.copy(gainDb = it)) },
            valueRange = -15f..15f,
        )
        Text("Frequency (Hz)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Slider(
            value = band.freqHz,
            onValueChange = { onUpdate(band.copy(freqHz = it)) },
            valueRange = 20f..18_000f,
        )
    }
}
