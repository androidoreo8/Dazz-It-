package app.dazzit.player.ui.screens

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.LocalCheck

// Keep the session above the lazy list so scrolling never restarts playback.
@Composable
internal fun rememberDirectCheck(playing: Boolean): @Composable () -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<LocalCheck?>(null) }
    var report by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { session?.cancel() } }
    LaunchedEffect(playing) { if (playing) session?.cancel() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && session == null && !playing) {
            scope.launch {
                try {
                    val check = LocalCheck()
                    session = check
                    report = "Checking direct USB playback… Results appear when the track ends."
                    report = withContext(Dispatchers.IO) { check.runCheck(context, uri) }
                } catch (e: LinkageError) {
                    report = "Native USB library unavailable on this device."
                } catch (e: Exception) {
                    report = "Check incomplete · ${e.message ?: "USB playback failed"}"
                } finally {
                    session?.close()
                    session = null
                }
            }
        }
    }
    return {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Direct USB · sample integrity", style = MaterialTheme.typography.titleMedium)
                Text("Lower DAC volume first. This bypasses app volume and EQ. Use a short stereo FLAC, WAV or ALAC file.", style = MaterialTheme.typography.bodySmall)
                if (playing) Text("Pause normal playback first.")
                if (session == null) {
                    Button(enabled = !playing, onClick = { picker.launch(arrayOf("audio/*")) }) {
                        Text("Choose track and play")
                    }
                } else {
                    OutlinedButton(onClick = { session?.cancel() }) { Text("Stop check") }
                }
                if (report.isNotEmpty()) Text(report, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun LocalCheck.runCheck(context: Context, uri: Uri): String {
    val manager = context.getSystemService(UsbManager::class.java)
        ?: error("USB host unavailable")
    val devices = manager.deviceList.values.filter { device ->
        (0 until device.interfaceCount).any {
            device.getInterface(it).let { i ->
                i.interfaceClass == UsbConstants.USB_CLASS_AUDIO && i.interfaceSubclass == 2
            }
        }
    }
    val device = devices.singleOrNull() ?: error("Connect exactly one USB DAC.")
    check(manager.hasPermission(device)) { "Read USB descriptors below and grant permission first." }
    val file = context.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot read file")
    file.use {
        val conn = manager.openDevice(device) ?: error("Cannot open DAC")
        val claimed = mutableListOf<android.hardware.usb.UsbInterface>()
        try {
            val interfaces = (0 until device.interfaceCount).map { device.getInterface(it) }
                .filter { it.interfaceClass == UsbConstants.USB_CLASS_AUDIO && it.interfaceSubclass in 1..2 }
                .distinctBy { it.id }
            for (iface in interfaces) {
                check(conn.claimInterface(iface, true)) { "DAC interface busy" }
                claimed.add(iface)
            }
            return playFile("/proc/self/fd/${file.fd}", conn.fileDescriptor, conn.rawDescriptors)
        } finally {
            claimed.asReversed().forEach { runCatching { conn.releaseInterface(it) } }
            conn.close()
        }
    }
}
