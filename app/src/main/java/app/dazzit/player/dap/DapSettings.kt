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
    val activity = androidx.activity.compose.LocalActivity.current as? app.dazzit.player.MainActivity
    val pm = context.packageManager
    val alias = remember { ComponentName(context, "app.dazzit.player.DapHome") }
    var home by remember { mutableStateOf(pm.getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) }
    var f20 by remember { mutableStateOf(context.dapPrefs().getBoolean(F20, false)) }
    var reverse by remember { mutableStateOf(context.dapPrefs().getBoolean(REVERSE_WHEEL, false)) }
    var layout by remember {
        mutableStateOf(WheelLayout.entries.firstOrNull { it.name == context.dapPrefs().getString(WHEEL_LAYOUT, null) }
            ?: WheelLayout.AUTO)
    }
    var mappings by remember { mutableStateOf(Button.entries.associateWith { context.mapping(it) }) }
    fun save(values: Map<Button, Action>) {
        val editor = context.dapPrefs().edit()
        values.forEach { (key, action) -> editor.putString(key.name, action.name) }
        editor.apply()
        mappings = mappings + values
    }
    app.dazzit.player.ui.hig.HigSheet(onDismissRequest = close) {
        val scroll = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp).dapScroll(scroll).verticalScroll(scroll),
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
                            if (enable) {
                                if (!f20) context.enableF20()
                                f20 = true
                                context.chooseHome()
                            }
                        }.onFailure { context.message("Home option unavailable.") }
                    }
                })
            }
            if (home) TextButton(onClick = { context.chooseHome() }) { Text("Choose Home app") }
            TextButton(onClick = { activity?.openDapApps() }) { Text("Open apps") }
            Text("Wheel layout")
            app.dazzit.player.ui.hig.HigSegmentedControl(WheelLayout.entries.map { it.label }, layout.ordinal, { at ->
                val choice = WheelLayout.entries[at]
                layout = choice
                // Asking for the layout asks for its keys too.
                if (choice == WheelLayout.ON && !f20) {
                    context.enableF20()
                    f20 = true
                }
                context.dapPrefs().edit().putString(WHEEL_LAYOUT, choice.name).apply()
            })
            Text("A one-list layout for small wheel players.", style = MaterialTheme.typography.bodySmall)
            val sizeVm = app.dazzit.player.ui.screens.playerModel()
            val adaptive = app.dazzit.player.ui.theme.LocalDazzitAdaptive.current
            val uiSize = app.dazzit.player.ui.theme.resolveUiSizeMode(
                app.dazzit.player.ui.theme.LocalUiSizeMode.current,
                adaptive.widthDp.value.toInt(),
                adaptive.heightDp.value.toInt(),
            )
            Text("Size")
            app.dazzit.player.ui.hig.HigSegmentedControl(
                options = app.dazzit.player.ui.theme.UiSizeMode.entries.map { it.label },
                selectedIndex = uiSize.ordinal,
                onSelect = { sizeVm.setUiSizeMode(app.dazzit.player.ui.theme.UiSizeMode.entries[it]) },
            )
            var help by remember { mutableStateOf(false) }
            app.dazzit.player.ui.hig.HigNavigationRow("Wheel buttons", { help = !help })
            if (help) WHEEL_HELP.forEach { (key, what) ->
                // Rows take a press so the wheel can walk down them.
                app.dazzit.player.ui.hig.HigListRow(title = key, subtitle = what, onClick = {})
            }
            Text("Remaps apply only inside the player.", style = MaterialTheme.typography.bodySmall)
            app.dazzit.player.ui.hig.HigToggleRow(
                title = "F20 navigation",
                checked = f20,
                onCheckedChange = { enabled ->
                    f20 = enabled
                    if (enabled) context.enableF20()
                    else {
                        context.dapPrefs().edit().putBoolean(F20, false).apply()
                        activity?.dapKeys?.value = false
                        activity?.dapPocketLocked?.value = false
                    }
                },
            )
            if (f20) {
                if (activity != null) {
                    app.dazzit.player.ui.hig.HigToggleRow(
                        title = "Pocket lock",
                        checked = activity.dapPocketLocked.value,
                        onCheckedChange = { locked ->
                            activity.dapControls.clear()
                            activity.dapPocketLocked.value = locked
                        },
                    )
                    Text("Hold Center for one second to unlock the keys.", style = MaterialTheme.typography.bodySmall)
                }
                Text("Standard layout: hold Play to switch modes or Center for the quick menu.",
                    style = MaterialTheme.typography.bodySmall)
                Text("In Nav, hold Reverse for Player or Home and Forward for apps.",
                    style = MaterialTheme.typography.bodySmall)
                app.dazzit.player.ui.hig.HigToggleRow(
                    title = "Reverse navigation wheel",
                    checked = reverse,
                    onCheckedChange = {
                        reverse = it
                        context.dapPrefs().edit().putBoolean(REVERSE_WHEEL, it).apply()
                    },
                )
            }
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
                    onClick = { save(Button.entries.associateWith { Action.MODE }) },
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
    var search by remember { mutableStateOf("") }
    val filtered = remember(entries, search) { entries.orEmpty().filter { it.second.contains(search, ignoreCase = true) } }
    CompositionLocalProvider(LocalDapMenu provides true) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = close,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DapLauncherStatusStrip()
                val list = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).dapScroll(list), state = list) {
                    item {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            singleLine = true,
                            label = { Text("Search apps") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        TextButton(modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                                .onFailure { context.message("Settings unavailable.") }
                        }) { Text("Android settings") }
                    }
                    items(filtered, key = { it.first.flattenToString() }) { (name, label) ->
                        TextButton(modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp), onClick = {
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
}
