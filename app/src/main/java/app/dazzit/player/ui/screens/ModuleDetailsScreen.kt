package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.GppBad
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.AddonSourceEntry
import app.dazzit.player.sandbox.AuditVerdict
import app.dazzit.player.sandbox.ModuleAuditLogEntry
import app.dazzit.player.sandbox.WebModuleSecurityState
import app.dazzit.player.ui.theme.MonoSmStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ModuleDetailsScreen(
    moduleId: String,
    entry: AddonSourceEntry?,
    securityState: WebModuleSecurityState?,
    auditLogs: List<ModuleAuditLogEntry>,
    allowLocalHttp: Boolean,
    onBack: () -> Unit,
    onToggleHostAllowed: (hostname: String, allowed: Boolean) -> Unit,
    onClearAuditLog: () -> Unit,
    onProbeEndpoint: () -> Unit,
) {
    val displayName = securityState?.manifest?.name
        ?: entry?.name
        ?: moduleId
    val originHost = securityState?.originHost?.takeIf { it.isNotBlank() }
        ?: entry?.originHost
        ?: "(unresolved)"
    val declaredDomains = securityState?.manifest?.domains ?: entry?.declaredDomains
    val hasDeclaredDomains = declaredDomains != null
    val fallbackCandidates = remember(securityState, originHost) {
        val observed = securityState?.observedBlockedHosts.orEmpty()
        val approved = securityState?.userApprovedHosts.orEmpty()
        (observed + approved)
            .map { it.trim().lowercase(Locale.US) }
            .filter { it.isNotBlank() && it != originHost.lowercase(Locale.US) }
            .distinct()
            .sorted()
    }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("module_details_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Module Details & Network Sandbox",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = onProbeEndpoint,
                    modifier = Modifier.testTag("module_details_probe_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Public,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp)
                    .align(Alignment.CenterHorizontally),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "manifest_summary") {
                    OutlinedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("module_manifest_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Extension,
                                    contentDescription = "Module Manifest",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Manifest & Policy",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                AssistChip(
                                    onClick = {},
                                    label = {
                                        Text(
                                            text = if (hasDeclaredDomains) "Manifest Allowlist" else "Origin-Only",
                                            style = MonoSmStyle,
                                        )
                                    },
                                )
                            }

                            ModuleKeyValueRow("Module ID", moduleId)
                            ModuleKeyValueRow(
                                "Version",
                                securityState?.manifest?.version ?: entry?.manifestVersion ?: "Endpoint",
                            )
                            ModuleKeyValueRow("Origin Host", originHost)
                            if (entry != null) {
                                ModuleKeyValueRow("Endpoint", entry.url)
                            }
                            if (allowLocalHttp) {
                                ModuleKeyValueRow("Local HTTP", "Allowed for private/loopback servers")
                            }

                            val resources = securityState?.manifest?.resources
                            val searchEp = resources?.search ?: entry?.searchEndpoint
                            val streamEp = resources?.stream ?: entry?.streamEndpoint
                            val lyricsEp = resources?.lyrics ?: entry?.lyricsEndpoint
                            val metaEp = resources?.metadata ?: entry?.metadataEndpoint
                            if (searchEp != null || streamEp != null || lyricsEp != null || metaEp != null) {
                                HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                Text(
                                    text = "Declared Resources",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                searchEp?.let { ModuleKeyValueRow("search", it) }
                                streamEp?.let { ModuleKeyValueRow("stream", it) }
                                lyricsEp?.let { ModuleKeyValueRow("lyrics", it) }
                                metaEp?.let { ModuleKeyValueRow("metadata", it) }
                            }
                        }
                    }
                }

                item(key = "allowed_websites") {
                    OutlinedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("module_allowed_websites_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (hasDeclaredDomains) Icons.Outlined.Lock else Icons.Outlined.Shield,
                                    contentDescription = "Allowed Websites",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Allowed Websites",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        text = if (hasDeclaredDomains) {
                                            "Declared in manifest.json (read-only)"
                                        } else {
                                            "Manage per-host HTTPS fallback access"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            // Origin host is always implicitly allowlisted
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Language,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = originHost,
                                    style = MonoSmStyle,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "Origin · Allowed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            if (hasDeclaredDomains) {
                                val extraDeclared = declaredDomains.orEmpty()
                                    .filterNot { it.equals(originHost, ignoreCase = true) }
                                if (extraDeclared.isEmpty()) {
                                    Text(
                                        text = "This manifest declares an empty extra domain list — only the origin host is permitted.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("module_declared_domains_locked_note"),
                                    )
                                } else {
                                    extraDeclared.forEach { domain ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                                .testTag("module_declared_host_$domain"),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Lock,
                                                contentDescription = "Locked manifest domain",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = domain,
                                                style = MonoSmStyle,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = "Declared",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Explicit manifest allowlist is active; runtime host toggles are locked.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("module_declared_domains_locked_note"),
                                    )
                                }
                            } else {
                                if (fallbackCandidates.isEmpty()) {
                                    Text(
                                        text = "No unlisted external hosts encountered yet. Only $originHost is permitted by default.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    val approved = securityState?.userApprovedHosts.orEmpty()
                                    fallbackCandidates.forEach { host ->
                                        val isAllowed = host in approved
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                                .padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = host,
                                                    style = MonoSmStyle,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = if (isAllowed) "Allowed (HTTPS exact match)" else "Blocked external host",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (isAllowed) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.error
                                                    },
                                                )
                                            }
                                            app.dazzit.player.ui.hig.HigSwitch(
                                                checked = isAllowed,
                                                onCheckedChange = { checked ->
                                                    onToggleHostAllowed(host, checked)
                                                },
                                                modifier = Modifier.testTag("module_host_toggle_$host"),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "audit_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = "Recent Network Activity",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "${auditLogs.size} / 100 events logged",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (auditLogs.isNotEmpty()) {
                            TextButton(
                                onClick = onClearAuditLog,
                                modifier = Modifier.testTag("module_clear_audit_log_btn"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteSweep,
                                    contentDescription = "Clear Log",
                                    modifier = Modifier.size(18.dp),
                                )
                                Text("Clear", modifier = Modifier.padding(start = 4.dp))
                            }
                        }
                    }
                }

                if (auditLogs.isEmpty()) {
                    item(key = "audit_empty") {
                        OutlinedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("module_network_activity_card"),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "No network requests recorded for this module yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    items(
                        items = auditLogs,
                        key = { it.id },
                    ) { entryLog ->
                        val isBlocked = entryLog.verdict == AuditVerdict.BLOCKED
                        val borderColor = if (isBlocked) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        }
                        val formattedTime = remember(entryLog.timestampMs) {
                            timeFormatter.format(Date(entryLog.timestampMs))
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                                .padding(12.dp)
                                .testTag("module_audit_entry_${entryLog.id}"),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (isBlocked) Icons.Outlined.GppBad else Icons.Outlined.CheckCircle,
                                    contentDescription = entryLog.verdict.name,
                                    modifier = Modifier.size(16.dp),
                                    tint = if (isBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = if (isBlocked) "BLOCKED" else "ALLOWED",
                                    style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                                    color = if (isBlocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                )
                                entryLog.httpStatus?.let { code ->
                                    Text(
                                        text = "HTTP $code",
                                        style = MonoSmStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = formattedTime,
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "${entryLog.hostname}${entryLog.path}",
                                style = MonoSmStyle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = entryLog.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isBlocked) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModuleKeyValueRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MonoSmStyle,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
