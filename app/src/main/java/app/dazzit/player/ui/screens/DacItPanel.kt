package app.dazzit.player.ui.screens

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.stream.Bpa1UsbHost
import app.dazzit.player.stream.dacit.*
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.*

@Composable
internal fun DacItPanel(
    state: DazzitUiState,
    send: (LibraryTrack, DacItOptions) -> Boolean,
    receive: (DacItOptions) -> Boolean,
    command: (Int) -> Unit,
    seek: (Long) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recent = remember(context) { context.getSharedPreferences("dacit_peers", 0) }
    var expanded by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf(DacLink.TCP) }
    var address by remember(link) { mutableStateOf(recent.getString(link.name, "").orEmpty()) }
    var peers by remember(link) { mutableStateOf(emptyMap<String, String>()) }
    var queue by remember { mutableStateOf(true) }
    var hint by remember(link) { mutableStateOf("") }
    var local by remember { mutableStateOf("") }
    var legacy by remember { mutableStateOf(false) }
    var exclusive by remember { mutableStateOf(false) }
    val options = DacItOptions(link, address.trim(), queue = queue, enhanced = !legacy,
        exclusive = exclusive && !legacy)
    val status = state.dacItStatus
    fun paired() {
        peers = runCatching { DacItPlatform.paired(context) }.getOrDefault(emptyMap())
        hint = if (peers.isEmpty()) "Pair a device in Android settings." else ""
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it && link == DacLink.BLUETOOTH) paired()
    }
    fun startSend(config: DacItOptions) {
        val track = state.activeTrack
        hint = if (track?.uri != null && send(track, config)) {
            recent.edit().putString(link.name, config.address).apply()
            ""
        } else "Select a local FLAC, ALAC or WAV."
    }
    fun startReceive() {
        if (!receive(options)) hint = "Disconnect the current session first."
        else recent.edit().putString(link.name, options.address).apply()
    }
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text(if (state.dacItSending) "Sending" else "DACIt", Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                if (status != null || state.dacItSending) {
                    OutlinedButton(onClick = { command(0) }) { Text("Stop") }
                } else if (state.sendingTrack == null) {
                    FilledTonalButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Close" else "Open") }
                } else state.dacItRtt?.let { Text("Round trip · $it ms") }
            }
            if (status != null || state.dacItSending) {
                Text(status ?: if (state.senderIdle) state.sendingTrack.orEmpty() else state.dacItRtt?.let { "Round trip · $it ms" } ?: "Connecting…")
                if (state.dacItSending || state.activeTrack?.id?.startsWith("peer:") == true) {
                    Text(state.activeTrack?.title.orEmpty(), maxLines = 1)
                    if (state.durationMs > 0) {
                        var scrub by remember(state.activeTrack?.id) { mutableStateOf<Float?>(null) }
                        Slider(value = scrub ?: (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f),
                            onValueChange = { scrub = it },
                            onValueChangeFinished = {
                                scrub?.let { seek((it * state.durationMs).toLong()) }
                                scrub = null
                            })
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("Prev" to CMD_PREV, "−5 s" to CMD_SEEK_BACK,
                        (if (state.isPlaying) "Pause" else "Play") to (if (state.isPlaying) CMD_PAUSE else CMD_PLAY),
                        "+5 s" to CMD_SEEK_FWD, "Next" to CMD_NEXT,
                        "Vol −" to CMD_VOL_DOWN, "Vol +" to CMD_VOL_UP).forEach { (label, code) ->
                        TextButton(onClick = { command(code) }) { Text(label) }
                    }
                }
            } else if (expanded && state.sendingTrack == null) {
                if (state.receiverSnapshot.listening) {
                    Text("Turn off BPA1 first.")
                    return@Column
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DacLink.values().forEach { mode ->
                        FilterChip(selected = link == mode, onClick = { link = mode },
                            label = { Text(if (mode == DacLink.BLUETOOTH) "Bluetooth" else mode.name) })
                    }
                }
                if (link != DacLink.UDP) {
                    Row {
                        Text("Original DACIt compatibility", Modifier.weight(1f))
                        Switch(legacy, { legacy = it })
                    }
                }
                if (options.session && link != DacLink.BLUETOOTH) {
                    Row {
                        Text("Receive via direct USB only", Modifier.weight(1f))
                        Switch(exclusive, { exclusive = it })
                    }
                }
                if (options.network || options.session) {
                    Row {
                        Text("Continue queue", Modifier.weight(1f))
                        Switch(queue, { queue = it })
                    }
                }
                if (options.network) {
                    LaunchedEffect(link) {
                        local = withContext(Dispatchers.IO) { runCatching { DacItPlatform.localAddresses().joinToString() }.getOrDefault("") }
                    }
                    Text("Trusted LAN only · Unencrypted · $local")
                    OutlinedTextField(address, { address = it }, singleLine = true,
                        label = { Text("Peer IP · separate receivers with commas") })
                    TextButton(onClick = {
                        val requested = link
                        scope.launch {
                            val found = withContext(Dispatchers.IO) { runCatching { DacItPlatform.discover() }.getOrDefault(emptyMap()) }
                            if (requested == link) {
                                peers = found
                                hint = if (found.isEmpty()) "No receivers found." else ""
                            }
                        }
                    }) { Text("Find receivers") }
                } else {
                    Text(when {
                        legacy -> "Single track · 16/24-bit PCM"
                        link == DacLink.BLUETOOTH -> "Dazz It · Lossy ADPCM"
                        else -> "Dazz It · 16/24-bit PCM"
                    })
                    if (link == DacLink.BLUETOOTH) {
                        TextButton(onClick = {
                            val name = "android.permission.BLUETOOTH_CONNECT"
                            if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(name) != PackageManager.PERMISSION_GRANTED)
                                permission.launch(name) else paired()
                        }) { Text("Paired devices") }
                    }
                }
                peers.forEach { (ip, name) ->
                    TextButton(onClick = { address = ip }) { Text("$name · $ip") }
                }
                if (link == DacLink.USB) {
                    val usb = context.getSystemService(UsbManager::class.java)
                    val grant = remember(context) { PendingIntent.getBroadcast(context, 405,
                        Intent("app.dazzit.player.DACIT_USB").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE) }
                    var version by remember { mutableStateOf(0) }
                    TextButton(onClick = { version++ }) { Text("Refresh USB") }
                    key(version) {
                        if (usb != null) {
                            usb.accessoryList?.singleOrNull()?.let { accessory ->
                                Button(onClick = {
                                    if (usb.hasPermission(accessory)) startReceive()
                                    else { usb.requestPermission(accessory, grant); hint = "Allow access, then tap again." }
                                }) { Text("Receive USB") }
                            }
                            usb.deviceList.values.filter { d -> Bpa1UsbHost.isAccessory(d) ||
                                (0 until d.interfaceCount).none { d.getInterface(it).interfaceClass == 1 }
                            }.forEach { device ->
                                val ready = Bpa1UsbHost.isAccessory(device)
                                OutlinedButton(onClick = {
                                    if (!usb.hasPermission(device)) {
                                        usb.requestPermission(device, grant)
                                        hint = "Allow access, then tap again."
                                    } else if (ready) startSend(options.copy(device = device))
                                    else scope.launch {
                                        hint = withContext(Dispatchers.IO) {
                                            runCatching { Bpa1UsbHost.enterAccessoryMode(usb, device, dacIt = true) }
                                                .fold({ "Refresh USB on both devices." }, { "Accessory setup failed." })
                                        }
                                    }
                                }) { Text((if (ready) "Send to " else "Set up ") + device.deviceName) }
                            }
                        }
                    }
                } else {
                    val valid = if (options.network) runCatching {
                        address.split(',').map(::trustedPeer).size in 1..4
                    }.getOrDefault(false) else address in peers
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = valid && ',' !in address, onClick = { startReceive() }) { Text("Receive") }
                        Button(enabled = valid, onClick = { startSend(options) }) { Text("Send") }
                    }
                }
                if (hint.isNotEmpty()) Text(hint)
            }
        }
    }
}
