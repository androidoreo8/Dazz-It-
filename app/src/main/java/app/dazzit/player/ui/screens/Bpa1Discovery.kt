package app.dazzit.player.ui.screens


import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.stream.Bpa1Protocol

/** Browse only while expanded. Resolve the chosen peer, never auto-send or advertise tokens. */
@Suppress("DEPRECATION")
@Composable
internal fun NearbyReceivers(select: (String) -> Unit) {
    val context = LocalContext.current
    val nsd = remember(context) { context.getSystemService(NsdManager::class.java) } ?: return
    val peers = remember { mutableStateMapOf<String, NsdServiceInfo>() }
    val main = remember { Handler(Looper.getMainLooper()) }
    var target by remember { mutableStateOf<NsdServiceInfo?>(null) }
    var token by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("Looking for receivers…") }
    val type = Bpa1Protocol.MDNS_SERVICE_TYPE
    DisposableEffect(nsd) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) = Unit
            override fun onDiscoveryStopped(t: String) = Unit
            override fun onStopDiscoveryFailed(t: String, code: Int) = Unit
            override fun onStartDiscoveryFailed(t: String, code: Int) {
                main.post { label = "Discovery unavailable. Paste a pairing link." }
            }
            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceType.trimEnd('.') == type.trimEnd('.')) main.post { peers[info.serviceName] = info }
            }
            override fun onServiceLost(info: NsdServiceInfo) {
                main.post {
                    peers.remove(info.serviceName)
                    if (target?.serviceName == info.serviceName) target = null
                }
            }
        }
        runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onFailure { label = "Paste a pairing link." }
        onDispose { runCatching { nsd.stopServiceDiscovery(listener) } }
    }
    val labels = app.dazzit.player.ui.dacPeerLabels(peers.keys.associateWith { it })
    Column {
        if (peers.isEmpty()) Text(label)
        peers.values.toList().forEach { peer ->
            OutlinedButton(onClick = {
                target = null
                token = ""
                runCatching {
                    nsd.resolveService(peer, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, code: Int) {
                            main.post { label = "Could not resolve receiver." }
                        }
                        override fun onServiceResolved(info: NsdServiceInfo) {
                            main.post { if (info.serviceName in peers.keys) target = info }
                        }
                    })
                }.onFailure { label = "Paste a pairing link." }
            }) { Text(labels.getValue(peer.serviceName)) }
        }
        target?.let { info ->
            val address = info.host?.hostAddress ?: return@let
            val name = labels[info.serviceName] ?: "Receiver"
            Text(name)
            OutlinedTextField(value = token, onValueChange = { token = it.trim() },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                label = { Text("Pairing code") }, singleLine = true)
            OutlinedButton(enabled = token.isNotBlank(), onClick = {
                select(Bpa1Protocol.buildPairingUri(address, info.port, token, info.serviceName))
            }) { Text("Send to $name") }
        }
    }
}
