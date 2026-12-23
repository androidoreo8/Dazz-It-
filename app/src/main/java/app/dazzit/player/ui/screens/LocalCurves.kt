package app.dazzit.player.ui.screens

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.dsp.SquigFrCurve
import app.dazzit.player.core.dsp.SquigLinkCrawler
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

internal fun localCurve(name: String, raw: String, target: Boolean): SquigFrCurve {
    val rows = raw.lineSequence().flatMap { row ->
        val line = row.trim().removePrefix("\uFEFF").trim()
        if (line.startsWith("GraphicEQ:", true)) line.substringAfter(':').splitToSequence(';')
        else sequenceOf(line)
    }.joinToString("\n")
    val points = SquigLinkCrawler.parseFrText(rows)
    require(points.size in 2..50000)
    val title = name.trim().replace(Regex("(?i)\\.(txt|csv|frd)$"), "")
        .replace(Regex("[\\p{Cntrl}/\\\\]"), " ").trim().take(80).ifBlank { "Local curve" }
    val key = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        .take(16).joinToString("") { "%02x".format(it) }
    return SquigFrCurve((if (target) "T" else "M") + key, title, "Local",
        SquigLinkCrawler.normalizeCurveAt1kHz(points), target)
}

private fun InputStream.readCurve(): String = bufferedReader().use { reader ->
    val data = StringBuilder()
    val buffer = CharArray(8192)
    while (true) {
        val n = reader.read(buffer)
        if (n < 0) break
        require(data.length + n <= 1048576)
        data.append(buffer, 0, n)
    }
    data.toString()
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun LocalCurves(onSelect: (SquigFrCurve) -> Unit, onRemove: (String) -> Unit) {
    val context = LocalContext.current
    val dir = remember { File(context.filesDir, "squig-local") }
    val scope = rememberCoroutineScope()
    var importingTarget by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<List<File>?>(null) }
    fun work(action: () -> SquigFrCurve?) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }?.let(onSelect)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error = true
            } finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work {
            val resolver = context.contentResolver
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "Local curve"
            val raw = requireNotNull(resolver.openInputStream(uri)).use { it.readCurve() }
            val curve = localCurve(name, raw, importingTarget)
            dir.mkdirs()
            val tmp = File.createTempFile("curve", ".tmp", dir)
            try {
                tmp.writeText(raw)
                check(tmp.renameTo(File(dir, curve.id + "-" + curve.name + ".fr")))
            } finally { tmp.delete() }
            curve
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(enabled = !busy, onClick = {
            importingTarget = false
            picker.launch(arrayOf("*/*"))
        }) { Text("+ Graph") }
        TextButton(enabled = !busy, onClick = {
            importingTarget = true
            picker.launch(arrayOf("*/*"))
        }) { Text("+ Target") }
        TextButton(enabled = !busy, onClick = {
            scope.launch {
                saved = withContext(Dispatchers.IO) {
                    dir.listFiles()?.filter { it.extension == "fr" }?.sortedBy { it.name } ?: emptyList()
                }
            }
        }) { Text("Saved") }
    }
    if (error) Text("Use Hz and dB pairs or GraphicEQ text up to 1 MiB.", color = MaterialTheme.colorScheme.error)
    saved?.let { files ->
        app.dazzit.player.ui.hig.HigSheet(onDismissRequest = { saved = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Saved curves", style = MaterialTheme.typography.titleMedium)
                if (files.isEmpty()) Text("No saved curves")
                files.forEach { file ->
                    val target = file.name.startsWith("T")
                    val title = file.nameWithoutExtension.substringAfter('-')
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        TextButton(modifier = Modifier.weight(1f), onClick = {
                            saved = null
                            work { localCurve(title, file.inputStream().use { it.readCurve() }, target) }
                        }) { Text((if (target) "Target · " else "Graph · ") + title) }
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Delete",
                            onClick = {
                                scope.launch {
                                    if (withContext(Dispatchers.IO) { file.delete() }) {
                                        saved = saved?.minus(file)
                                        onRemove(file.name.substringBefore('-'))
                                    }
                                }
                            },
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                            size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                        )
                    }
                }
                app.dazzit.player.ui.hig.HigButton(
                    text = "Close",
                    onClick = { saved = null },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
