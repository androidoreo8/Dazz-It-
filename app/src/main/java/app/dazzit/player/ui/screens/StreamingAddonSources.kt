package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import app.dazzit.player.ui.hig.HigAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.AddonSourcesConfig
import app.dazzit.player.hardware.AddonSourceManager
import app.dazzit.player.stream.CacheMode
import app.dazzit.player.stream.MAX_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.MIN_STREAM_BUFFER_SECONDS
import app.dazzit.player.stream.MuzoConnect
import app.dazzit.player.stream.Resolver
import app.dazzit.player.stream.StreamSettings
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.localOnly
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.roundToInt

@Composable
internal fun StreamingSettings(
    options: StreamSettings,
    report: String,
    onOpenSpotifyLogin: () -> Unit = {},
    onOpenModuleDetails: (String) -> Unit = {},
) {
    val vm = playerModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    if (uiState.localOnly) {
        StorageAndDownloadsSettingsCard(vm = vm, options = options)
        return
    }
    val clampedBufSec = options.clampedBufferSeconds()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SpotifyConnectCard(
            vm = vm,
            onOpenSpotifyLogin = onOpenSpotifyLogin,
        )
        YoutubeMusicPlaylistSyncCard(vm = vm)
        StorageAndDownloadsSettingsCard(
            vm = vm,
            options = options,
        )
        ScrobblingCard(vm = vm)
        DiscordRichPresenceCard(vm = vm)
        AudiophileNetworkServersCard(vm = vm)
        YoutubeAddOnRow(uiState.settings.githubUpdaterRepoSlug)
        SourceStatusRow(vm)
        AddonSourcesCard(
            vm = vm,
            muzo = vm.muzoConnect,
            onOpenModuleDetails = onOpenModuleDetails,
        )
        Text("Playback Buffer", style = MaterialTheme.typography.titleMedium)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Buffer Window", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "${clampedBufSec}s",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("streaming_buffer_seconds_value"),
                )
            }
            HigSlider(
                value = clampedBufSec.toFloat(),
                onValueChange = { v ->
                    val sec = v.roundToInt().coerceIn(MIN_STREAM_BUFFER_SECONDS, MAX_STREAM_BUFFER_SECONDS)
                    vm.streamOptions(options.copy(bufferSeconds = sec))
                },
                valueRange = MIN_STREAM_BUFFER_SECONDS.toFloat()..MAX_STREAM_BUFFER_SECONDS.toFloat(),
                steps = (MAX_STREAM_BUFFER_SECONDS - MIN_STREAM_BUFFER_SECONDS) / 5 - 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("streaming_buffer_seconds_slider"),
            )
        }
        CacheMode.entries.forEach { mode ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { vm.streamOptions(options.copy(mode = mode)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                app.dazzit.player.ui.hig.HigCheckmark(visible = options.mode == mode, size = 18.dp)
                Column(Modifier.padding(12.dp)) {
                    Text(mode.label)
                    Text(
                        mode.hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Text("Stream Resolver", style = MaterialTheme.typography.titleMedium)
        Resolver.CHOICES.forEach { resolver ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { vm.streamOptions(options.copy(preferred = resolver)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                app.dazzit.player.ui.hig.HigCheckmark(visible = options.preferred == resolver, size = 18.dp)
                Column(Modifier.padding(12.dp)) {
                    Text(resolver.name)
                    Text(
                        if (resolver == Resolver.InnerTube) "Uses your YouTube Music session when available"
                        else "Guest only · Does not use your YouTube Music account",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        @Composable
        fun setting(label: String, enabled: Boolean, change: (Boolean) -> StreamSettings) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f))
                app.dazzit.player.ui.hig.HigSwitch(enabled, { vm.streamOptions(change(it)) })
            }
        }
        setting("Auto Fallback", options.fallback) { options.copy(fallback = it) }
        setting("Mixed Queue", options.mixed) { options.copy(mixed = it) }
        setting("Prefer Local", options.preferLocal) { options.copy(preferLocal = it) }
        Text("Opus · $report")
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AddonSourcesCard(
    vm: DazzitViewModel,
    muzo: MuzoConnect,
    onOpenModuleDetails: (String) -> Unit = {},
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val addonConfig = remember(uiState.settings.addonSources) {
        uiState.settings.addonSources.normalized()
    }
    val sources = addonConfig.sources
    val enabledCount = sources.count { it.enabled }
    val webModulesEnabled = uiState.settings.webModulesEnabled
    var urlDraft by rememberSaveable { mutableStateOf("") }
    var urlError by remember { mutableStateOf<String?>(null) }
    var isInstalling by remember { mutableStateOf(false) }
    var pendingInstallUrl by remember { mutableStateOf<String?>(null) }
    val probeStatusMap = remember { mutableStateMapOf<String, String>() }

    fun requestInstallPermission() {
        if (isInstalling) return
        if (!webModulesEnabled) {
            urlError = "Enable Web Modules above before installing"
            return
        }
        val candidate = urlDraft.trim()
        if (candidate.isBlank()) {
            urlError = "Enter a valid HTTPS manifest.json or catalog URL"
            return
        }
        urlError = null
        pendingInstallUrl = candidate
    }

    fun executeConfirmedInstall(candidate: String) {
        if (isInstalling) return
        isInstalling = true
        urlError = null
        vm.installWebModuleByUrl(candidate, permissionConfirmed = true) { res ->
            isInstalling = false
            res.onSuccess {
                urlDraft = ""
                urlError = null
            }.onFailure { err ->
                urlError = err.message ?: "Blocked by sandbox or unreachable"
            }
        }
    }

    OutlinedCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_addon_sources_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Extension,
                    contentDescription = "Web Modules",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Web Modules",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Off by default · Sandboxed (no local files/tokens · 8 MiB / 12 s limit)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = webModulesEnabled,
                    onCheckedChange = vm::setWebModulesEnabled,
                    modifier = Modifier.testTag("web_modules_master_toggle"),
                )
            }

            if (!webModulesEnabled) {
                Text(
                    text = "Web Modules are disabled. Turn on above to review or install sandboxed catalog modules.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("web_modules_disabled_notice"),
                )
            } else {

            // Source Packs: portable share code export & bulk import
            var showSourcePackDialog by remember { mutableStateOf(false) }
            var packInput by remember { mutableStateOf("") }
            val packClipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            val packCtx = androidx.compose.ui.platform.LocalContext.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val code = AddonSourceManager.encodeSourcePack(sources.map { it.url })
                        packClipboard.setText(androidx.compose.ui.text.AnnotatedString(code))
                        android.widget.Toast.makeText(packCtx, "Source Pack code copied (${sources.size} sources)", android.widget.Toast.LENGTH_SHORT).show()
                    },
                    enabled = sources.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Copy Source Pack")
                }
                OutlinedButton(
                    onClick = {
                        packInput = ""
                        showSourcePackDialog = true
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Import Pack")
                }
            }
            if (showSourcePackDialog) {
                HigAlertDialog(
                    onDismissRequest = { showSourcePackDialog = false },
                    title = { Text("Import Source Pack") },
                    text = {
                        OutlinedTextField(
                            value = packInput,
                            onValueChange = { packInput = it },
                            placeholder = { Text("Paste dazzit-pack:// code or URLs (one per line)") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 6,
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            val urls = AddonSourceManager.decodeSourcePack(packInput)
                            urls.forEach { u ->
                                vm.installWebModuleByUrl(u, permissionConfirmed = true) {}
                            }
                            android.widget.Toast.makeText(packCtx, "Queued ${urls.size} source(s) from Source Pack", android.widget.Toast.LENGTH_SHORT).show()
                            showSourcePackDialog = false
                        }) { Text("Import") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showSourcePackDialog = false }) { Text("Cancel") }
                    },
                )
            }

            app.dazzit.player.ui.hig.HigReorderColumn(
                items = sources,
                keyOf = { it.id },
                labelOf = { it.name },
                onMove = { from, to -> vm.moveAddonSource(sources[from].id, to - from) },
            ) { index, entry, handle ->
                val securityState = uiState.moduleSecurity.modules[entry.id]
                val hasDeclared = securityState?.hasDeclaredDomains ?: (entry.declaredDomains != null)
                val securityBadge = when {
                    hasDeclared -> "Declared Allowlist"
                    securityState?.userApprovedHosts?.isNotEmpty() == true ->
                        "${securityState.userApprovedHosts.size} Fallback Hosts"
                    else -> "Origin-Only"
                }
                val cardBg = if (entry.enabled) {
                    MaterialTheme.colorScheme.surfaceContainerLow
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(cardBg)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(
                                alpha = if (entry.enabled) 0.55f else 0.25f,
                            ),
                            shape = RoundedCornerShape(14.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("addon_source_row_${entry.id}"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "#${index + 1}",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "${entry.kind.label} · $securityBadge",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = entry.url,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (entry.description.isNotBlank()) {
                                Text(
                                    text = entry.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        app.dazzit.player.ui.hig.HigSwitch(
                            checked = entry.enabled,
                            onCheckedChange = { vm.toggleAddonSource(entry.id, it) },
                            modifier = Modifier.testTag("addon_source_toggle_${entry.id}"),
                        )
                        app.dazzit.player.ui.hig.HigDragHandle(handle.testTag("addon_source_drag_${entry.id}"))
                    }

                    val probeMsg = probeStatusMap[entry.id]
                    if (!probeMsg.isNullOrBlank()) {
                        Text(
                            text = probeMsg,
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = { onOpenModuleDetails(entry.id) },
                            modifier = Modifier.testTag("web_module_details_${entry.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Shield,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Module Details")
                        }
                        OutlinedButton(
                            onClick = {
                                probeStatusMap[entry.id] = "Checking endpoint…"
                                vm.probeAddonSource(entry) { status ->
                                    probeStatusMap[entry.id] = status
                                }
                            },
                            modifier = Modifier.testTag("addon_source_probe_${entry.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Public,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Check")
                        }
                        if (!entry.builtIn) {
                            IconButton(
                                onClick = { vm.removeAddonSource(entry.id) },
                                modifier = Modifier.testTag("addon_source_remove_${entry.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Remove ${entry.name}",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    if (entry.id == AddonSourcesConfig.ID_MUZO_DATA && entry.enabled) {
                        MuzoConnectCard(muzo)
                    }
                }
            }

            HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = "Local HTTP policy",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Allow HTTP for local servers",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Permit RFC1918/loopback HTTP only; public hosts always require HTTPS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = uiState.settings.allowLocalHttpForModules,
                    onCheckedChange = vm::setAllowLocalHttpForModules,
                    modifier = Modifier.testTag("streaming_allow_local_http_toggle"),
                )
            }

            Text(
                text = "Add Web Module by URL",
                style = MaterialTheme.typography.titleSmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = {
                        urlDraft = it
                        urlError = null
                    },
                    placeholder = {
                        Text(
                            text = "https://example.com/manifest.json or catalog URL",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    singleLine = true,
                    isError = urlError != null,
                    supportingText = urlError?.let { msg ->
                        { Text(msg, color = MaterialTheme.colorScheme.error) }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { requestInstallPermission() }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("addon_source_url_input"),
                )
                Button(
                    onClick = ::requestInstallPermission,
                    enabled = !isInstalling,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .testTag("addon_source_add_button"),
                ) {
                    if (isInstalling) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }
            }
        }
    }

    pendingInstallUrl?.let { candidateUrl ->
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { pendingInstallUrl = null },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Allow Web Module Install?", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Install sandboxed Web Module from:\n$candidateUrl",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Sandbox protections enforced:\n• Cannot read local files or stored tokens/cookies\n• Restricted to declared HTTPS domains only\n• 256 KiB manifest / 8 MiB payload cap & 12 s timeout",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Deny",
                        onClick = { pendingInstallUrl = null },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                        modifier = Modifier.weight(1f).testTag("web_module_install_cancel_button"),
                    )
                    app.dazzit.player.ui.hig.HigButton(
                        text = "Allow & Install",
                        onClick = {
                            val url = candidateUrl
                            pendingInstallUrl = null
                            executeConfirmedInstall(url)
                        },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                        modifier = Modifier.weight(1f).testTag("web_module_install_confirm_button"),
                    )
                }
            }
        }
    }
}
