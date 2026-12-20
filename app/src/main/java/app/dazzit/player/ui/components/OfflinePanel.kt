package app.dazzit.player.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.stream.dacit.*
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun OfflinePanel(state: DazzitUiState, vm: DazzitViewModel) {
    val context = LocalContext.current
    var hosting by rememberSaveable { mutableStateOf(true) }
    val code = rememberSaveable { (100000 + java.security.SecureRandom().nextInt(900000)).toString() }
    var entry by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var guests by remember { mutableStateOf(emptyMap<String, String>()) }
    var muted by remember { mutableStateOf(false) }
    var allow by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val active = state.offlineRoom != null
    val busy = state.dacItStatus != null || state.sendingTrack != null || state.receiverSnapshot.listening
    LaunchedEffect(hosting, busy, active) {
        if (hosting && !busy && !active) while (true) {
            guests = withContext(Dispatchers.IO) {
                runCatching { QuickLan.search(room = code).entries.associate {
                    it.key.hostAddress.orEmpty() to it.value.first
                } }.getOrDefault(emptyMap())
            }
            delay(2500)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (busy && !active) {
            Text("Disconnect Stream first.")
            return@Column
        }
        if (!active) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(hosting, { hosting = true }, { Text("Host") })
            FilterChip(!hosting, { hosting = false }, { Text("Join") })
        }
        if (active) {
            Text(state.dacItStatus ?: state.wireFormat ?: state.sendingTrack.orEmpty())
        } else if (hosting) {
            Text("Room $code", style = MaterialTheme.typography.titleLarge)
            if (guests.isEmpty()) Text("Enter this code on guests using the same Wi-Fi.")
            guests.forEach { (ip, name) ->
                FilterChip(ip in selected, {
                    selected = if (ip in selected) selected - ip else (selected.intersect(guests.keys) + ip)
                }, { Text("$name · $ip") }, enabled = ip in selected || selected.intersect(guests.keys).size < 4)
            }
        } else {
            OutlinedTextField(entry, { entry = it.filter { c -> c in '0'..'9' }.take(6) },
                singleLine = true, label = { Text("Room code") })
        }
        if (if (active) state.dacItSending else hosting) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Mute host")
                Switch(if (active) state.muteHost else muted, {
                    if (active) vm.setOfflineControls(it, state.guestControl) else muted = it
                })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Allow guest control")
                Switch(if (active) state.guestControl else allow, {
                    if (active) vm.setOfflineControls(state.muteHost, it) else allow = it
                })
            }
        }
        val members = selected.intersect(guests.keys)
        if (active) {
            OutlinedButton({ vm.controlDacIt(0) }) { Text(if (state.dacItSending) "End room" else "Leave") }
        } else Button(enabled = if (hosting) members.isNotEmpty() else entry.length == 6, onClick = {
            val prefs = LinkPreferences.load(context).copy(codec = StreamCodec.PCM, buffer = BufferMode.AUTO)
            error = if (hosting) !vm.sendDacIt(state.activeTrack, DacItOptions(DacLink.TCP,
                members.joinToString(","), room = code, muteHost = muted, guestControl = allow, preferences = prefs))
            else !vm.receiveDacIt(DacItOptions(DacLink.TCP, "", room = entry, preferences = prefs))
        }) { Text(if (hosting) "Start room" else "Join") }
        if (error && !active) Text("Room unavailable.")
    }
}
