package app.dazzit.player.ui.screens

import app.dazzit.player.ui.dacLabel

import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.components.FloatingStatusPill
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.components.NumericReadout
import app.dazzit.player.ui.components.rememberSliderDetent
import app.dazzit.player.ui.components.formatDurationMs

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dazzit.player.stream.Bpa1UsbHost
import app.dazzit.player.stream.dacit.*
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.*

@Composable
internal fun DacItPanel(
    state: DazzitUiState,
    send: (LibraryTrack?, DacItOptions) -> Boolean,
    receive: (DacItOptions) -> Boolean,
    command: (Int) -> Unit,
    seek: (Long) -> Unit,
    startPaired: () -> Unit,
    pairedSender: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recent = remember(context) { context.getSharedPreferences("dacit_peers", 0) }
    var advanced by remember { mutableStateOf(recent.getBoolean("advanced", false)) }
    var sending by remember { mutableStateOf(false) }
    var pairedMode by remember { mutableStateOf(recent.getBoolean("paired", false)) }
    var link by remember { mutableStateOf(DacLink.entries.firstOrNull { it.name == recent.getString("page", null) } ?: DacLink.TCP) }
    var legacy by remember { mutableStateOf(recent.getBoolean("legacy", false)) }

    var peers by remember(link, legacy, pairedMode) { mutableStateOf(emptyMap<String, String>()) }
    val labels = remember(peers) { app.dazzit.player.ui.dacPeerLabels(peers) }
    var queue by remember { mutableStateOf(recent.getBoolean("queue", true)) }
    var hint by remember(link, legacy, pairedMode) { mutableStateOf("") }
    var pc by remember { mutableStateOf(recent.getBoolean("pc", false)) }
    var address by remember(link, pc) { mutableStateOf(if (pc) "" else recent.getString(link.name, "").orEmpty()) }
    var prefs by remember { mutableStateOf(LinkPreferences.load(context)) }
    val options = DacItOptions(link, address.trim(), queue = queue, enhanced = !legacy,
        pc = pc, preferences = prefs, exclusive = prefs.path == ReceiverPath.USB)
    val quick = options.session && link == DacLink.TCP
    var group by remember(sending, quick, state.dacItStatus != null) { mutableStateOf(false) }
    var selected by remember(sending, quick, state.dacItStatus != null) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(link, advanced, pc, pairedMode, legacy, queue) {
        recent.edit().putString("page", link.name).putBoolean("pc", pc).putBoolean("paired", pairedMode)
            .putBoolean("advanced", advanced).putBoolean("legacy", legacy).putBoolean("queue", queue).apply()
    }
    val status = state.dacItStatus
    val busy = status != null || state.sendingTrack != null
    var pairing by remember(busy, state.reconnectStatus) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(sending, link, legacy, pc, pairedMode, busy, lifecycle, pairing) {
        if (pairing || busy || !sending || pairedMode || !options.network) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                peers = withContext(Dispatchers.IO) {
                    runCatching {
                        if (quick) QuickLan.search().entries.associate { it.key.hostAddress.orEmpty() to it.value.first }
                        else DacItPlatform.discover()
                    }.getOrDefault(emptyMap())
                }
                delay(2200)
            }
        }
    }
    fun paired() {
        peers = runCatching { DacItPlatform.paired(context) }.getOrDefault(emptyMap())
        hint = if (peers.isEmpty()) "Pair a device in Android settings." else ""
    }
    var bluetoothDenied by remember(link) { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        bluetoothDenied = !granted && link == DacLink.BLUETOOTH
        if (granted && link == DacLink.BLUETOOTH) paired()
    }
    fun startSend(config: DacItOptions) {
        val track = state.activeTrack
        hint = if (send(track, config)) {
            if (!pc) recent.edit().putString(link.name, config.address).apply()
            ""
        } else if (config.session) "Disconnect the current stream first." else "Select a local file."
    }
    fun startReceive() {
        if (!receive(if (quick) options.copy(address = "") else options)) hint = "Disconnect the current session first."
        else if (!quick && !pc) recent.edit().putString(link.name, options.address).apply()
    }
    if (state.sendingTrack != null && !state.dacItSending) {
        pairedSender()
        return
    }
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            state.reconnectStatus?.let { label ->
                FloatingStatusPill(text = label, icon = Icons.Outlined.Refresh) {
                    HigButton("Cancel", { command(0) }, style = HigButtonStyle.Plain)
                }
                if (!busy) return@Column
            }
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (state.dacItSending) "Sending" else "Receiving", Modifier.weight(1f))
                    OutlinedButton(onClick = { command(0) }) { Text("Stop") }
                }
                Text(status ?: if (state.senderIdle) state.sendingTrack.orEmpty() else state.dacItRtt?.let { "Round trip $it ms" } ?: "Connecting…")
                if (state.dacItSending) state.wireFormat?.let { Text(it) }
                if ((state.dacItSending && !state.senderIdle) || (status != null && !status.startsWith("Visible") && !status.endsWith("Connected") && state.activeTrack?.id?.startsWith("peer:") == true)) {
                    Text(state.activeTrack?.title.orEmpty(), maxLines = 1)
                    if (state.durationMs > 0) {
                        val live = (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                        val scrub = app.dazzit.player.ui.components.rememberSeekScrub(live, state.durationMs)
                        val halfway = rememberSliderDetent(0.5f, minOf(0.01f, 500f / state.durationMs))
                        val elapsed = scrub.target?.let { (it * state.durationMs).toLong() } ?: state.positionMs
                        val seconds = elapsed.coerceIn(0L, state.durationMs) / 1000L
                        NumericReadout(
                            text = remember(seconds, state.durationMs) {
                                "${formatDurationMs(seconds * 1000L)} of ${formatDurationMs(state.durationMs)}"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HigSlider(value = scrub.shown(live),
                            onValueChange = {
                                scrub.held = true
                                scrub.target = halfway.snap(it)
                            },
                            onValueChangeFinished = {
                                halfway.release()
                                scrub.target?.let { seek((it * state.durationMs).toLong()) }
                                scrub.held = false
                            })
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                    listOf("Previous track" to CMD_PREV, "Back 5 seconds" to CMD_SEEK_BACK,
                        (if (state.isPlaying) "Pause" else "Play") to (if (state.isPlaying) CMD_PAUSE else CMD_PLAY),
                        "Forward 5 seconds" to CMD_SEEK_FWD, "Next track" to CMD_NEXT,
                        "Volume down" to CMD_VOL_DOWN, "Volume up" to CMD_VOL_UP).forEach { (label, code) ->
                        IconButton(onClick = { command(code) }) {
                            val icon = when (code) {
                                CMD_PREV -> Icons.Outlined.SkipPrevious
                                CMD_NEXT -> Icons.Outlined.SkipNext
                                CMD_PAUSE -> Icons.Outlined.Pause
                                CMD_PLAY -> Icons.Outlined.PlayArrow
                                CMD_VOL_DOWN -> Icons.Outlined.VolumeDown
                                CMD_VOL_UP -> Icons.Outlined.VolumeUp
                                CMD_SEEK_BACK -> Icons.Outlined.Replay5
                                else -> Icons.Outlined.Forward5
                            }
                            Icon(icon, label)
                        }
                    }
                }
                }
                if (status != null && state.streamBufferMs > 0) {
                    Text("Buffer ${state.streamBufferMs} ms, Underruns ${state.streamUnderruns}",
                        style = MaterialTheme.typography.bodySmall)
                }
                return@Column
            }

            if (pairing && Build.VERSION.SDK_INT >= 33) {
                DevicePairPanel { pairing = false }
                return@Column
            }
            val method = when {
                pc -> "PC or OBS"
                pairedMode -> "BPA1"
                link == DacLink.BLUETOOTH -> "Bluetooth"
                quick -> "Wi-Fi"
                legacy -> "DACIt ${link.name}"
                else -> link.name
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(method, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                IconButton(onClick = { advanced = !advanced }) { Icon(Icons.Outlined.Tune, "Connection settings") }
            }
            if (advanced) {
                if (Build.VERSION.SDK_INT >= 33) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Verify a device", onClick = { pairing = true },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    )
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = pc, onClick = {
                        pc = true; link = DacLink.TCP; legacy = false; pairedMode = false; sending = false
                    }, label = { Text("PC or OBS") })
                    (DacLink.values().toList() + listOf(null)).forEach { choice ->
                        FilterChip(selected = !pc && (if (pairedMode) choice == null else choice == link),
                            onClick = {
                                sending = false
                                pc = false
                                pairedMode = choice == null
                                link = choice ?: DacLink.TCP
                                legacy = false
                            }, label = { Text(when (choice) {
                                null -> "BPA1"
                                DacLink.TCP -> "Wi-Fi"
                                DacLink.BLUETOOTH -> "Bluetooth"
                                else -> choice.name
                            }) })
                    }
                }
                if (!pairedMode) {
                    if (!pc && link != DacLink.UDP) Option("Original DACIt", legacy) { legacy = it }
                    if (pc) {
                        Text("Connect over Wi-Fi or USB tethering.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            prefs = prefs.copy(sampleRate = 48000, buffer = BufferMode.LOW, codec = StreamCodec.PCM)
                            prefs.save(context)
                        }) { Text("OBS preset, 48 kHz") }
                    }
                    LinkSettings(options) { prefs = it; it.save(context) }
                    if (options.session || options.network) Option("Continue queue", queue) { queue = it }
                    ConnectionAutomation(recent)
                    if (link != DacLink.USB && !pairedMode && !pc && address.isNotBlank()) {
                        TextButton(onClick = {
                            val edit = recent.edit().remove(link.name)
                                .remove("address.$link.true").remove("address.$link.false")
                            if (recent.getString("lastLink", null) == link.name) {
                                edit.remove("lastLink").remove("lastAddress")
                            }
                            edit.apply()
                            address = ""
                            selected = emptySet()
                            hint = "Saved connection forgotten."
                        }) { Text("Forget saved ${if (link == DacLink.BLUETOOTH) "Bluetooth" else "Wi-Fi"} connection") }
                    }
                }
            }
            if (pairedMode || options.network || link == DacLink.BLUETOOTH) {
                if (!pairedMode && link == DacLink.BLUETOOTH) {
                    TextButton(onClick = {
                        val name = "android.permission.BLUETOOTH_CONNECT"
                        if (Build.VERSION.SDK_INT >= 31 && context.checkSelfPermission(name) != PackageManager.PERMISSION_GRANTED) {
                            permission.launch(name)
                        } else {
                            bluetoothDenied = false
                            paired()
                        }
                    }) { Text("Paired devices") }
                    if (bluetoothDenied) {
                        Text(
                            "Allow Nearby devices in Settings to see paired Bluetooth devices.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Open Settings",
                            onClick = {
                                context.startActivity(
                                    Intent(
                                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:${context.packageName}"),
                                    ),
                                )
                            },
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                            size = app.dazzit.player.ui.hig.HigButtonSize.Small,
                        )
                    }
                    labels.forEach { (ip, name) ->
                        FilterChip(selected = address == ip, onClick = { address = ip }, label = { Text(name) })
                    }
                }
                if (!pairedMode && options.network && (advanced || !quick)) {
                    var editing by remember(link, pc) { mutableStateOf(false) }
                    TextButton(onClick = { editing = !editing }) {
                        Text(if (editing) "Hide manual entry" else if (address.isBlank()) "Manual connection" else "Edit address")
                    }
                    if (editing) OutlinedTextField(address, { address = it }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        label = { Text(if (pc) "PC address (optional)" else if (quick) "Receiver addresses" else "Peer address") })
                }
                val valid = if (options.network) runCatching {
                    address.split(',').map(::trustedPeer).size in 1..4
                }.getOrDefault(false) else address in peers
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        hint = ""
                        if (!pairedMode && link == DacLink.BLUETOOTH) startSend(options)
                        else sending = !sending
                    }, enabled = pairedMode || options.network || valid,
                        modifier = Modifier.weight(1f).testTag("stream_send_toggle")) {
                        Text(if (sending) "Cancel" else "Send")
                    }
                    OutlinedButton(onClick = {
                        sending = false
                        if (pairedMode) startPaired() else startReceive()
                    }, enabled = (pc && address.isBlank()) || pairedMode || quick || (valid && ',' !in address),
                        modifier = Modifier.weight(1f).testTag("stream_receiver_toggle")) { Text("Receive") }
                }
                if (pairedMode) {
                    Text(
                        "Not encrypted, so only use it on Wi-Fi you trust.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (sending) pairedSender()
                } else if (options.network) {
                    if (!sending && quick) Text("Use Receive on the device that plays the sound.",
                        style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Not encrypted, so only use it on Wi-Fi you trust.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (sending) {
                        if (quick) FilterChip(group, { group = !group }, { Text("Multiple receivers") })
                Text(when {
                    peers.isEmpty() -> "Searching for receivers…"
                    group -> "Choose up to four receivers"
                    else -> "Choose a receiver"
                })
                        labels.forEach { (ip, name) ->
                            if (group) FilterChip(ip in selected, {
                        selected = if (ip in selected) selected - ip else selected.intersect(peers.keys) + ip
                    }, { Text(name) }, enabled = ip in selected || selected.intersect(peers.keys).size < 4)
                    else OutlinedButton(onClick = { startSend(options.copy(address = ip)) },
                                modifier = Modifier.fillMaxWidth()) { Text(name) }
                        }
                        if (group) {
                    val members = selected.intersect(peers.keys)
                    Button({ startSend(options.copy(address = members.joinToString(","))) },
                        enabled = members.isNotEmpty()) { Text("Connect (${members.size})") }
                } else if ((advanced || !quick) && valid) {
                            TextButton(onClick = { startSend(options) }) { Text("Connect manually") }
                        }
                    }
                }
            } else {
                    val usb = context.getSystemService(UsbManager::class.java)
                    val grant = remember(context) { PendingIntent.getBroadcast(context, 405,
                        Intent("app.dazzit.player.DACIT_USB").setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE) }
                    var version by remember { mutableStateOf(0) }
                    TextButton(onClick = { version++ }) { Text("Refresh USB") }
                    key(version) {
                        if (usb != null) {
                    usb.deviceList.values.forEach { Text(usbLabel(it), style = MaterialTheme.typography.labelMedium) }
                    if (usb.accessoryList?.any { it.manufacturer == "DapDac" && it.model == "DAC" } == true) Text("Android USB host")
                            usb.accessoryList?.singleOrNull()?.let { accessory ->
                                Button(onClick = {
                                    if (usb.hasPermission(accessory)) startReceive()
                                    else { usb.requestPermission(accessory, grant); hint = "Allow access and tap again." }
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
                                }) { Text((if (ready) "Send to " else "Set up ") + dacLabel(device.productName.orEmpty(), "USB device")) }
                            }
                        }
                    }
            }
            if (hint.isNotEmpty()) Text(hint)
        }
    }
}

@Composable
internal fun Option(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        app.dazzit.player.ui.hig.HigSwitch(checked, change)
    }
}

@Composable
private fun ConnectionAutomation(prefs: android.content.SharedPreferences) {
    var retry by remember { mutableStateOf(prefs.getBoolean("retry", false)) }
    var start by remember { mutableStateOf(prefs.getBoolean("start", false)) }
    var attach by remember { mutableStateOf(prefs.getBoolean("attachAndroid", false)) }
    var role by remember { mutableStateOf(prefs.getString("attachRole", "Last")) }
    var mode by remember { mutableStateOf(prefs.getString("attachMode", "Last")) }
    HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline())
    Text("Automatic USB streaming", style = MaterialTheme.typography.titleSmall)
    Text("Wireless streams require manual connection. Saved addresses cannot verify a device.",
        style = MaterialTheme.typography.bodySmall)
    Option("Reconnect USB after a drop", retry) { retry = it; prefs.edit().putBoolean("retry", it).apply() }
    Option("Restore last USB connection at launch", start) { start = it; prefs.edit().putBoolean("start", it).apply() }
    Option("Connect on Android USB attach", attach) { attach = it; prefs.edit().putBoolean("attachAndroid", it).apply() }
    if (attach) {
        Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Role", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Last", "Send", "Receive").forEach { name ->
                    FilterChip(role == name, { role = name; prefs.edit().putString("attachRole", name).apply() },
                        { Text(name) })
                }
            }
            Text("Mode", style = MaterialTheme.typography.labelMedium)
            if (mode != "Last" && mode != "USB") Text("Saved wireless mode paused. Select USB to reconnect automatically.")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Last", "USB").forEach { name ->
                    FilterChip(mode == name, { mode = name; prefs.edit().putString("attachMode", name).apply() },
                        { Text(if (name == "Last") "Last (USB only)" else name) })
                }
            }
        }
    }
}
