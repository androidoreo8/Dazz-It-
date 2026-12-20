package app.dazzit.player.ui.screens

import android.app.PendingIntent
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.dazzit.player.stream.Bpa1UsbHost
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.stream.Bpa1ConnectionState
import app.dazzit.player.stream.Bpa1TransportMode
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.RenegotiationStatusPill
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamReceiverScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onStartReceiver: () -> Unit,
    onStopReceiver: () -> Unit,
    onRotatePairingToken: () -> Unit,
    onDisconnectPeer: () -> Unit,
    onRefreshNetworkAndUsb: () -> Unit,
    onAttachUsbAccessory: () -> Unit,
    onShowTransientStatus: (String) -> Unit,
    onSendLan: (LibraryTrack, String, Boolean) -> Boolean = { _, _, _ -> false },
    onSendUsb: (LibraryTrack, UsbDevice, String, Boolean) -> Boolean = { _, _, _, _ -> false },
    onStopSending: () -> Unit = {},
    onSenderPause: () -> Unit = {},
    onSenderNext: () -> Unit = {},
    onDacIt: (LibraryTrack, String) -> Boolean = { _, _ -> false },
) {
    val context = LocalContext.current
    val motion = LocalDazzitMotion.current
    val snap = uiState.receiverSnapshot
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("stream_receiver_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text("Stream Receiver", style = MaterialTheme.typography.headlineSmall)
                },
                actions = {
                    RenegotiationStatusPill(
                        playbackState = uiState.playbackState,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                    FidelityStatusPill(
                        status = uiState.outputStatus,
                        modifier = Modifier.padding(end = 4.dp),
                    )
                    IconButton(
                        onClick = onRefreshNetworkAndUsb,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("stream_receiver_refresh_button"),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh network and USB")
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .align(Alignment.TopCenter),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                RoundedCornerShape(24.dp),
                            ),
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(18.dp)
                                .animateContentSize(motion.microSpringSpec()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (snap.listening) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.WifiTethering,
                                            contentDescription = "BPA1 Receiver Status",
                                            tint = if (snap.listening) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "BPA1 v1 Receiver",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${snap.connectionState.label} · ${if (snap.mdnsRegistered) "mDNS active" else "mDNS idle"}",
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = snap.listening,
                                    enabled = uiState.sendingTrack == null,
                                    onCheckedChange = { enable ->
                                        if (enable) onStartReceiver() else onStopReceiver()
                                    },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("stream_receiver_toggle"),
                                )
                            }

                            Text(
                                text = "Receiver clock-master pacing feeds native PCM straight to USB DAC / AudioTrack without receiver volume or resampling. Rust fidelity.rs remains the sole Bit-Perfect authority.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                item(key = "sender") {
                    StreamSendCard(uiState, onSendLan, onSendUsb, onStopSending, onSenderPause, onSenderNext, onDacIt, onShowTransientStatus)
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "PAIRING & ENDPOINTS",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(
                                        text = "Pairing Token",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = snap.pairingToken.ifBlank { "------" },
                                        style = MonoMdStyle.copy(
                                            fontSize = MaterialTheme.typography.headlineMedium.fontSize,
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = onRotatePairingToken,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("stream_receiver_rotate_token_button"),
                                    ) {
                                        Text("Rotate")
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            val text = snap.pairingUri.ifBlank { snap.pairingToken }
                                            clipboard.setPrimaryClip(ClipData.newPlainText("BPA1 pairing", text))
                                            onShowTransientStatus("Copied BPA1 pairing endpoint")
                                        },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("stream_receiver_copy_uri_button"),
                                    ) {
                                        Icon(
                                            Icons.Outlined.ContentCopy,
                                            contentDescription = "Copy pairing link",
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text("Copy Link")
                                    }
                                }
                            }

                            if (snap.listening) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "LAN Hosts: ${snap.localAddresses.joinToString(", ").ifEmpty { "None" }}",
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "TCP Ports: Control :${snap.controlPort}  ·  Audio :${snap.audioPort}",
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (snap.pairingUri.isNotBlank()) {
                                        Text(
                                            text = snap.pairingUri,
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        Icons.Outlined.Usb,
                                        contentDescription = "USB AOA",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Column {
                                        Text(
                                            text = "USB Accessory (AOA)",
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            text = snap.usbAccessoryLabel ?: "No USB audio peer attached",
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Button(
                                    onClick = onAttachUsbAccessory,
                                    enabled = snap.usbAccessoryAttached,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("stream_receiver_attach_aoa_button"),
                                ) {
                                    Text("Attach")
                                }
                            }
                        }
                    }
                }

                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "PEER STREAM & TELEMETRY",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )

                            val peerName = snap.connectedPeerName
                            if (peerName == null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Sensors,
                                        contentDescription = "Waiting for peer",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(32.dp),
                                    )
                                    Text(
                                        text = if (snap.listening) {
                                            "Waiting for a BPA1 sender on LAN or USB AOA"
                                        } else {
                                            "Turn on BPA1 Receiver to accept peer PCM streams"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = peerName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${snap.transportMode.label} · ${snap.connectionState.label}",
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onDisconnectPeer,
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("stream_receiver_disconnect_button"),
                                    ) {
                                        Icon(
                                            Icons.Outlined.LinkOff,
                                            contentDescription = "Disconnect peer",
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text("Disconnect")
                                    }
                                }

                                snap.incomingTrack?.let { incoming ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = incoming.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${incoming.artist} · ${incoming.album}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                Icons.Outlined.GraphicEq,
                                                contentDescription = "Format",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = incoming.format.formatted(),
                                                style = MonoMdStyle,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }

                                val targetMs = uiState.streamTargetBufferMs.coerceAtLeast(1)
                                val bufferProgress = (uiState.streamBufferMs.toFloat() / targetMs.toFloat()).coerceIn(0f, 1f)
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "Ring Buffer",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                        Text(
                                            text = "${uiState.streamBufferMs} / $targetMs ms",
                                            style = MonoSmStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { bufferProgress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(999.dp)),
                                    )
                                }

                                val receivedKb = String.format(Locale.US, "%.1f KB", snap.bytesReceived / 1024.0)
                                Text(
                                    text = "Frames ${snap.framesReceived} ($receivedKb) · Gaps ${uiState.streamSequenceGaps}\nBuffer underruns ${uiState.streamUnderruns - uiState.outputUnderruns} · Output ${uiState.outputUnderruns}\nLongest packet interval ${uiState.longestPacketGapMs} ms",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )

                                uiState.outputFacts?.let { facts ->
                                    Text(
                                        text = "Output: ${facts.deviceType.name} · ${facts.mixerBehaviorGranted.name} · ${facts.verification.name}" +
                                            (uiState.usbSelectedAltSummary?.let { " ($it)" } ?: ""),
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            snap.lastError?.let { err ->
                                Text(
                                    text = err,
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamSendCard(
    state: DazzitUiState,
    sendLan: (LibraryTrack, String, Boolean) -> Boolean,
    sendUsb: (LibraryTrack, UsbDevice, String, Boolean) -> Boolean,
    stop: () -> Unit,
    pause: () -> Unit,
    next: () -> Unit,
    dacIt: (LibraryTrack, String) -> Boolean,
    status: (String) -> Unit,
) {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(UsbManager::class.java) }
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var usb by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(true) }
    var legacy by remember { mutableStateOf(false) }
    var ip by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var devices by remember { mutableStateOf(emptyList<UsbDevice>()) }
    var switching by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    val track = state.activeTrack
    val sending = state.sendingTrack
    val ready = track?.uri != null && !state.receiverSnapshot.listening
    fun refresh() {
        devices = manager?.deviceList?.values.orEmpty().filter { device ->
            Bpa1UsbHost.isAccessory(device) || (0 until device.interfaceCount).none {
                device.getInterface(it).interfaceClass == android.hardware.usb.UsbConstants.USB_CLASS_AUDIO
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp).animateContentSize(LocalDazzitMotion.current.microSpringSpec()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(if (sending == null) "SEND TRACK" else if (state.senderIdle) "DAC · IDLE" else "SENDING", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
                    Text(sending ?: track?.title ?: "Select a local track", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = { if (sending != null) stop() else expanded = !expanded },
                    modifier = Modifier.testTag("stream_send_toggle"),
                ) { Text(if (sending != null) "Disconnect" else if (expanded) "Close" else "Send") }
            }
            if (sending != null && !state.senderIdle) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = pause) { Text(if (state.senderPaused) "Resume" else "Pause") }
                    if (state.senderHasNext) OutlinedButton(onClick = next) { Text("Next") }
                }
            }
            if (expanded && sending == null) {
                if (!ready || track == null) {
                    Text(when {
                        state.receiverSnapshot.listening -> "Turn off Receiver on this device."
                        track?.uri == null -> "Select a local FLAC, ALAC or WAV."
                        else -> "Select a local track."
                    })
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { usb = false }) {
                            Icon(Icons.Outlined.WifiTethering, null, Modifier.size(16.dp))
                            Text("  Wi-Fi")
                        }
                        OutlinedButton(onClick = { usb = true; refresh() }) {
                            Icon(Icons.Outlined.Usb, null, Modifier.size(16.dp))
                            Text("  USB")
                        }
                    }
                    if (!usb) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("DACIt v6", Modifier.weight(1f))
                            Switch(checked = legacy, onCheckedChange = { legacy = it })
                        }
                    }
                    if (usb || !legacy) {
                        Text("Play on the receiver until you disconnect.", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Continue queue", Modifier.weight(1f))
                            Switch(checked = queue, onCheckedChange = { queue = it })
                        }
                    }
                    if (!usb && legacy) {
                        Text("Single track · 16/24-bit · trusted LAN only", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = ip, onValueChange = { ip = it }, singleLine = true,
                            label = { Text("DACIt receiver IP") })
                        Button(enabled = ip.isNotBlank(), onClick = {
                            if (!dacIt(track, ip)) status("Choose a local file.")
                        }) { Text("Send to DACIt") }
                    } else if (!usb) {
                        NearbyReceivers { uri ->
                            if (!sendLan(track, uri, queue)) status("Check receiver and local file.")
                        }
                        OutlinedTextField(
                            value = link, onValueChange = { link = it }, singleLine = true,
                            label = { Text("Receiver pairing link") }, modifier = Modifier.fillMaxWidth(),
                        )
                        Button(enabled = link.isNotBlank(), onClick = {
                            if (!sendLan(track, link, queue)) status("Check the pairing link and local file.")
                        }) { Text("Send over Wi-Fi") }
                    } else if (manager != null) {
                        Text("Choose the receiving phone or tablet.", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = token, onValueChange = { token = it.trim() }, singleLine = true,
                            label = { Text("Receiver token") }, modifier = Modifier.fillMaxWidth(),
                        )
                        devices.forEach { device ->
                            val accessory = Bpa1UsbHost.isAccessory(device)
                            val action = if (accessory) "Send" else "Set up"
                            OutlinedButton(enabled = !switching, onClick = {
                                when {
                                    !manager.hasPermission(device) -> {
                                        val pi = PendingIntent.getBroadcast(context, 402,
                                            Intent("app.dazzit.player.SENDER_PERMISSION").setPackage(context.packageName),
                                            PendingIntent.FLAG_IMMUTABLE)
                                        hint = runCatching {
                                            manager.requestPermission(device, pi)
                                            "Allow access, then tap again."
                                        }.getOrDefault("USB permission unavailable.")
                                    }
                                    !accessory -> scope.launch {
                                        switching = true
                                        hint = withContext(Dispatchers.IO) {
                                            runCatching {
                                                Bpa1UsbHost.enterAccessoryMode(manager, device)
                                                "Refresh here and tap Attach on the receiver."
                                            }.getOrDefault("Could not start accessory mode.")
                                        }
                                        switching = false
                                    }
                                    token.isBlank() -> hint = "Enter the receiver token."
                                    !sendUsb(track, device, token, queue) -> hint = "Check the local file."
                                    else -> hint = ""
                                }
                            }) { Text("$action · ${device.productName ?: device.deviceName}") }
                        }
                        if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall)
                        FilledTonalButton(onClick = { refresh() }) { Text("Refresh USB") }
                    }
                }
            }
        }
    }
}
