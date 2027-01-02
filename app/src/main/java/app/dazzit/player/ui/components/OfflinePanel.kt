package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.stream.dacit.*
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel

@Composable
internal fun OfflinePanel(state: DazzitUiState, vm: DazzitViewModel) {
    val context = LocalContext.current
    var hosting by rememberSaveable { mutableStateOf(true) }
    val code = rememberSaveable { (100000 + java.security.SecureRandom().nextInt(900000)).toString() }
    var entry by rememberSaveable { mutableStateOf("") }
    val roomPrefs = remember { context.getSharedPreferences("widdit_room", 0) }
    var light by remember { mutableStateOf(roomPrefs.getBoolean("light", false)) }
    var password by remember { mutableStateOf("") }
    var muted by remember { mutableStateOf(false) }
    var allow by remember { mutableStateOf(false) }
    var approve by remember { mutableStateOf(false) }
    val members by vm.roster.members.collectAsState()
    val active = state.offlineRoom != null
    val busy = state.dacItStatus != null || state.sendingTrack != null || state.receiverSnapshot.listening
    val host = if (active) state.dacItSending else hosting
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!active && !busy) state.transientStatus?.takeIf {
            it.contains("room", true) || it.contains("request", true) || it.contains("password", true)
        }?.let { message ->
            FloatingStatusPill(text = message)
        }
        if (!active && busy) {
            Text(state.dacItStatus ?: "Disconnect Stream first.")
            if (!hosting && state.dacItStatus != null) TextButton({ vm.controlDacIt(0) }) { Text("Cancel") }
            return@Column
        }
        if (!active) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(hosting, { hosting = true }, { Text("Host") })
            FilterChip(!hosting, { hosting = false }, { Text("Join") })
        }
        if (active || host) Text("Room ${state.offlineRoom ?: code}", style = MaterialTheme.typography.titleLarge)
        if (active) {
            Text(state.dacItStatus ?: state.wireFormat ?: state.sendingTrack.orEmpty())
            if (host) members.forEach { person ->
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(app.dazzit.player.ui.dacLabel(person.name, "Guest"), Modifier.weight(1f))
                    TextButton({ vm.kickGuest(person.id) }) { Text("Remove") }
                }
            }
        } else {
            if (!host) OutlinedTextField(entry, { entry = it.filter { c -> c in '0'..'9' }.take(6) },
                singleLine = true, label = { Text("Room code") })
            OutlinedTextField(password, { password = it.take(64) }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                label = { Text("Password (optional)") })
            if (!host) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Low-bandwidth audio")
                    app.dazzit.player.ui.hig.HigSwitch(light, { light = it; roomPrefs.edit().putBoolean("light", it).apply() })
                }
                if (light) Text("Host audio uses 96 kbps Opus to reduce network delays.", style = MaterialTheme.typography.bodySmall)
            }
            if (host) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Approve requests")
                app.dazzit.player.ui.hig.HigSwitch(approve, { approve = it })
            }
        }
        if (host || (active && state.guestControl)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Mute host")
            app.dazzit.player.ui.hig.HigSwitch(if (active) state.muteHost else muted, {
                if (!active) muted = it else if (host) vm.setOfflineControls(it, state.guestControl) else vm.guestMute(it)
            })
        }
        if (host) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Allow guest control")
            app.dazzit.player.ui.hig.HigSwitch(if (active) state.guestControl else allow, {
                if (active) vm.setOfflineControls(state.muteHost, it) else allow = it
            })
        }
        if (host && !active) {
            Text(
                "Not encrypted, so only use it on Wi-Fi you trust.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (active) OutlinedButton({ vm.controlDacIt(0) }) { Text(if (host) "End room" else "Leave") }
        else Button(enabled = host || entry.length == 6, onClick = {
            val prefs = LinkPreferences.load(context).copy(codec = StreamCodec.PCM, buffer = BufferMode.LOW)
            val options = DacItOptions(DacLink.TCP, "", room = if (host) code else entry, password = password,
                lightGuest = !host && light, approve = approve, muteHost = muted, guestControl = allow, preferences = prefs)
            val ok = if (host) vm.sendDacIt(state.activeTrack, options) else vm.receiveDacIt(options)
            if (!ok) vm.setTransientStatus("Room unavailable")
        }) { Text(if (host) "Start room" else "Join") }
    }
}
