package app.dazzit.player.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.theme.MonoSmStyle

@OptIn(ExperimentalMaterial3Api::class)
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
    onParseTp65Fixture: () -> Unit,
) {
    val context = LocalContext.current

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
                    Text("Hardware & DAC Probe", style = MaterialTheme.typography.headlineSmall)
                },
                actions = {
                    FidelityStatusPill(
                        status = uiState.outputStatus,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Dazz It! report", uiState.probeLog))
                            Toast.makeText(context, "Copied report", Toast.LENGTH_SHORT).show()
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
                    Text("ANDROID AUDIO & TIER A", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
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
                        "USB AUDIO CLASS 2.0 (TIER B)",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { onReadUsbDescriptors(false) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("USB: Read DAC Descriptors (Safe)")
                        }
                        FilledTonalButton(
                            onClick = { onReadUsbDescriptors(true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("USB: Take Over DAC & Read Rates")
                        }
                        OutlinedButton(
                            onClick = onParseTp65Fixture,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Parse Bundled EPZ TP65 Capture Fixture")
                        }
                    }
                }

                item {
                    Text(
                        "REFERENCE TEST TONES (-30 dBFS / 1 kHz)",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onPlayUsbTestTone(44_100, 16, true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Test Tone: 44.1 kHz / 16-bit")
                        }
                        OutlinedButton(
                            onClick = { onPlayUsbTestTone(96_000, 24, true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Test Tone: 96 kHz / 24-bit (Feedback ON)")
                        }
                        OutlinedButton(
                            onClick = { onPlayUsbTestTone(96_000, 24, false) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Test Tone: 96 kHz / 24-bit (Feedback OFF)")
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
