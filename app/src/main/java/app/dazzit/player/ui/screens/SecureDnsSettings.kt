package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.DnsOverHttpsConfig
import app.dazzit.player.core.DnsOverHttpsPreset
import app.dazzit.player.net.SecureDns
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigSelectRow
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.localOnly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SecureDnsSettings(vm: DazzitViewModel) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(SecureDns.config) }
    var url by rememberSaveable { mutableStateOf(saved.customUrl) }
    var addresses by rememberSaveable { mutableStateOf(saved.customBootstrap) }
    var result by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    val custom = saved.preset == DnsOverHttpsPreset.CUSTOM
    val urlValid = !custom || DnsOverHttpsConfig.normalizedOrNull(url) != null
    fun store(next: DnsOverHttpsConfig) {
        saved = next
        result = null
        SecureDns.save(context, next)
    }
    fun draft() = saved.copy(customUrl = url.trim(), customBootstrap = addresses.trim())

    HigListSection(
        header = "Secure DNS",
        footer = "Sign-in pages, Google services and some players still use normal DNS.",
    ) {
        HigToggleRow(
            title = "Encrypt DNS lookups",
            subtitle = "No fallback to normal DNS if the server fails.",
            checked = saved.enabled,
            enabled = saved.enabled || urlValid,
            onCheckedChange = { store(draft().copy(enabled = it)) },
            modifier = Modifier.searchTarget("settings_secure_dns_toggle").testTag("settings_secure_dns_toggle"),
        )
        DnsOverHttpsPreset.entries.forEach { preset ->
            HigSelectRow(
                title = preset.displayName,
                selected = saved.preset == preset,
                onClick = {
                    // An unfinished custom address must not cut off a working connection.
                    val incomplete = preset == DnsOverHttpsPreset.CUSTOM &&
                        DnsOverHttpsConfig.normalizedOrNull(url) == null
                    store(draft().copy(preset = preset, enabled = saved.enabled && !incomplete))
                },
                modifier = Modifier.testTag("settings_secure_dns_${preset.name.lowercase()}"),
            )
        }
        if (custom) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        if (DnsOverHttpsConfig.normalizedOrNull(it) != null) store(draft())
                    },
                    label = { Text("Server address") },
                    placeholder = { Text("https://dns.example.com/dns-query") },
                    isError = url.isNotBlank() && !urlValid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("settings_secure_dns_url"),
                )
                OutlinedTextField(
                    value = addresses,
                    onValueChange = {
                        addresses = it
                        if (urlValid) store(draft())
                    },
                    label = { Text("Server IP (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("settings_secure_dns_ip"),
                )
            }
        }
        HigListRow(
            title = result ?: if (state.localOnly) "Test needs Mixed mode" else "Check this server",
            showDivider = false,
            trailing = {
                HigButton(
                    text = if (testing) "Testing…" else "Test",
                    style = HigButtonStyle.Plain,
                    enabled = !testing && urlValid && !state.localOnly,
                    onClick = {
                        testing = true
                        val candidate = draft()
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) { SecureDns.test(candidate) }
                            result = outcome.getOrElse { it.message ?: "Server not reachable" }
                            testing = false
                        }
                    },
                    modifier = Modifier.testTag("settings_secure_dns_test"),
                )
            },
        )
    }
}
