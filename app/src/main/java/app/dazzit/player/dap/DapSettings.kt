package app.dazzit.player.dap

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun Context.message(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

private fun Context.chooseHome() {
    runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        .recoverCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        .onFailure { message("Open Android settings to choose Home.") }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DapSettings(close: () -> Unit) {
    val context = LocalContext.current
    val pm = context.packageManager
    val alias = remember { ComponentName(context, "app.dazzit.player.DapHome") }
    var home by remember { mutableStateOf(pm.getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) }
    var apps by remember { mutableStateOf(false) }
    var mappings by remember { mutableStateOf(Button.entries.associateWith { context.mapping(it) }) }
    fun save(values: Map<Button, Action>) {
        val editor = context.dapPrefs().edit()
        values.forEach { (key, action) -> editor.putString(key.name, action.name) }
        editor.apply()
        mappings = mappings + values
    }
    if (apps) {
        DapApps { apps = false }
        return
    }
    app.dazzit.player.ui.hig.HigSheet(onDismissRequest = close) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("DAP controls", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Offer as Home app", Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(home, { enable ->
                    val current = pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                        PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
                    if (!enable && current?.packageName == context.packageName) {
                        context.message("Choose another Home app first.")
                        context.chooseHome()
                    } else {
                        runCatching {
                            pm.setComponentEnabledSetting(alias, if (enable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
                            home = enable
                            if (enable) context.chooseHome()
                        }.onFailure { context.message("Home option unavailable.") }
                    }
                })
            }
            if (home) TextButton(onClick = { context.chooseHome() }) { Text("Choose Home app") }
            TextButton(onClick = { apps = true }) { Text("Open apps") }
            Text("Remaps apply only inside the player.", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { save(mapOf(Button.UP to Action.UP, Button.DOWN to Action.DOWN,
                Button.CENTER to Action.SELECT, Button.PREVIOUS to Action.BACK,
                Button.NEXT to Action.APPS, Button.PLAY to Action.PLAY)) }) { Text("F20 navigation") }
            Button.entries.forEach { button ->
                var expanded by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(button.title, Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { expanded = true }) { Text(mappings.getValue(button).label) }
                        app.dazzit.player.ui.hig.HigPopoverMenu(expanded, { expanded = false }) {
                            Action.entries.forEach { action ->
                                DropdownMenuItem(text = { Text(action.label) }, onClick = {
                                    save(mapOf(button to action))
                                    expanded = false
                                })
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "Reset buttons",
                    onClick = { save(Button.entries.associateWith { Action.SYSTEM }) },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.weight(1f),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Done",
                    onClick = close,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DapApps(close: () -> Unit) {
    val context = LocalContext.current
    val launcher = remember { context.getSystemService(LauncherApps::class.java) }
    val user = android.os.Process.myUserHandle()
    val entries by produceState<List<Pair<ComponentName, String>>?>(null, launcher) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                launcher?.getActivityList(null, user).orEmpty()
                    .filterNot { it.componentName.packageName == context.packageName }
                    .map { it.componentName to it.label.toString() }.sortedBy { it.second.lowercase() }
            }.getOrDefault(emptyList())
        }
    }
    app.dazzit.player.ui.hig.HigSheet(onDismissRequest = close) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Apps", style = MaterialTheme.typography.titleMedium)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                item {
                    TextButton(onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                            .onFailure { context.message("Settings unavailable.") }
                    }) { Text("Android settings") }
                }
                items(entries.orEmpty()) { (name, label) ->
                    TextButton(onClick = {
                        runCatching { checkNotNull(launcher).startMainActivity(name, user, null, null) }
                            .onSuccess { close() }.onFailure { context.message("App unavailable.") }
                    }) { Text(label) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "Home settings",
                    onClick = { context.chooseHome() },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.weight(1f),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Player",
                    onClick = close,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
