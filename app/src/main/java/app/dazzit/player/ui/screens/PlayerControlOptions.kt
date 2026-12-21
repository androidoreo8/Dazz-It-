package app.dazzit.player.ui.screens

import android.content.Context
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.PlayerDockAction
import kotlinx.coroutines.flow.MutableStateFlow

internal object PlayerControls {
    fun prefs(context: Context) = context.getSharedPreferences("player_controls", Context.MODE_PRIVATE)
    private var fast: MutableState<Boolean>? = null
    fun performance(context: Context): MutableState<Boolean> =
        fast ?: mutableStateOf(prefs(context).getBoolean("performance", false)).also { fast = it }

    val pending = MutableStateFlow<String?>(null)
    fun actions(context: Context) = (0..1).mapNotNull {
        PlayerDockAction.byId(prefs(context).getString("slot$it", "").orEmpty())
    }.distinct()
}

internal fun Modifier.wakeOnly(faded: Boolean) = composed {
    val hidden = rememberUpdatedState(faded)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(false, pass = PointerEventPass.Initial)
            if (hidden.value) {
                down.consume()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }
}

@Composable internal fun HandleDockCommand(action: (String) -> Unit) {
    val current by rememberUpdatedState(action)
    LaunchedEffect(Unit) {
        PlayerControls.pending.collect { id ->
            if (id != null && PlayerControls.pending.compareAndSet(id, null)) current(id)
        }
    }
}

@Composable internal fun PlayerControlOptions() {
    val prefs = PlayerControls.prefs(LocalContext.current)
    var side by remember { mutableIntStateOf(prefs.getInt("anchor", 2)) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Swipe buttons", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Left", "Middle", "Right").forEachIndexed { i, name ->
                FilterChip(side == i, { side = i; prefs.edit().putInt("anchor", i).apply() }, { Text(name) })
            }
        }
        for (key in listOf("bottom", "edge")) {
            if (key == "edge" && side == 1) continue
            var margin by remember(key) { mutableIntStateOf(prefs.getInt(key, 0)) }
            Text("${if (key == "edge") "Side" else "Bottom"} · $margin dp")
            Slider(margin.toFloat(), { margin = it.toInt(); prefs.edit().putInt(key, margin).apply() }, valueRange = 0f..80f)
        }
        for ((key, title) in listOf("collapse" to "Minimize", "shortcut" to "Navigation")) {
            var sideIndex by remember(key) { mutableIntStateOf(prefs.getInt(key, if (key == "collapse") 0 else 1)) }
            Text(title, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Left", "Middle", "Right").forEachIndexed { i, label ->
                    FilterChip(sideIndex == i, { sideIndex = i; prefs.edit().putInt(key, i).apply() }, { Text(label) })
                }
            }
            for (axis in listOf("Bottom", "Side")) {
                if (sideIndex == 1 && axis == "Side") continue
                var dp by remember(key, axis) { mutableIntStateOf(prefs.getInt(key + axis, 12)) }
                Text("$axis · $dp dp")
                Slider(dp.toFloat(), { dp = it.toInt(); prefs.edit().putInt(key + axis, dp).apply() }, valueRange = 0f..120f)
            }
        }
        Text("Notification shortcuts", style = MaterialTheme.typography.titleMedium)
        repeat(2) { i ->
            var expanded by remember { mutableStateOf(false) }
            var id by remember { mutableStateOf(prefs.getString("slot$i", "").orEmpty()) }
            Box {
                OutlinedButton({ expanded = true }) { Text("${i+1} · ${PlayerDockAction.byId(id)?.label ?: "None"}") }
                DropdownMenu(expanded, { expanded = false }) {
                    (listOf(null) + PlayerDockAction.entries).forEach { item ->
                        DropdownMenuItem(text = { Text(item?.label ?: "None") }, onClick = {
                            id = item?.id.orEmpty()
                            prefs.edit().putString("slot$i", id).apply()
                            expanded = false
                        })
                    }
                }
            }
        }
    }
}
