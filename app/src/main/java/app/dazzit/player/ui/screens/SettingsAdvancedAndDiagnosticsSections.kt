package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.BuildConfig
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigCheckmark
import app.dazzit.player.ui.hig.HigRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoAwesome
import kotlinx.coroutines.launch
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Save
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.theme.XmbColorTheme
import app.dazzit.player.ui.theme.XmbGradientVariant
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.data.PerformanceTelemetry
import app.dazzit.player.data.TelemetrySnapshot
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.FidelityStatusPill
import androidx.compose.foundation.lazy.LazyListScope

internal fun LazyListScope.settingsAdvancedSection(
    uiState: DazzitUiState,
    settings: app.dazzit.player.data.UserSettings,
    expandedSubmenuId: String?,
    onToggleSubmenu: (String) -> Unit,
    clipboardManager: androidx.compose.ui.platform.ClipboardManager,
    backups: app.dazzit.player.ui.BackupActions?,
    backupStatus: app.dazzit.player.ui.BackupStatus,
    onSelectAppUiShell: (AppUiShell) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectXmbColorTheme: (XmbColorTheme) -> Unit,
    onSetCoverColoursEnabled: (Boolean) -> Unit,
    onSelectXmbGradientVariant: (XmbGradientVariant) -> Unit,
    onSetSurfaceFinish: (app.dazzit.player.data.SurfaceFinish) -> Unit,
    onSetWoodSpecies: (app.dazzit.player.data.WoodSpecies) -> Unit,
    onSetWoodGrain: (app.dazzit.player.data.WoodGrain) -> Unit,
    onSetWoodTint: (app.dazzit.player.data.WoodTint) -> Unit,
    onSetLiquidGlassEnabled: (Boolean) -> Unit,
    onSetGlassTransparency: (Float) -> Unit,
    onSetCardTransparency: (Float) -> Unit,
    onImportThemePackJson: (String) -> Boolean,
    onOpenHigGallery: () -> Unit,
    onSetDeepPerformanceMode: (Boolean) -> Unit,
    onSetDisplayRefreshRateTarget: (app.dazzit.player.data.DisplayRefreshRateTarget) -> Unit,
    onSetGithubUpdaterRepoSlug: (String) -> Unit,
    onNeverRemindUpdate: (String) -> Unit,
    onSnoozeUpdateLater: () -> Unit,
    onSetAllowLocalHttpForModules: (Boolean) -> Unit,
    onSetPerformanceTelemetryEnabled: (Boolean) -> Unit,
    onOpenLicencesSheet: () -> Unit,
    onShowTransientStatus: (String) -> Unit,
) {
    item(key = "g_look") {
        SettingsGroup("Appearance") {
            SettingsSubmenuGroupCard(
                title = "Theme & Status",
                valueBadge = "${settings.xmbColorTheme.title} · ${if (settings.darkTheme) "Dark" else "Light"}",
                icon = Icons.Outlined.DarkMode,
                expanded = expandedSubmenuId == "appearance_status",
                tag = "settings_group_appearance_status",
                onClick = { onToggleSubmenu("appearance_status") },
            ) {
                SettingsSwitchRow(
                    icon = Icons.Outlined.DarkMode,
                    title = "Dark Surface",
                    checked = settings.darkTheme,
                    tag = "settings_dark_theme_toggle",
                    onToggle = onToggleDarkTheme,
                )

                SettingsSwitchRow(
                    icon = Icons.Outlined.DarkMode,
                    title = "Cover Colours",
                    subtitle = "Tint the bars with the album cover",
                    checked = settings.coverColoursEnabled,
                    tag = "settings_cover_colours_toggle",
                    onToggle = onSetCoverColoursEnabled,
                )

                // Theme palette
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(HigRadius.group))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Theme Colors",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = settings.xmbColorTheme.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        text = settings.xmbColorTheme.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        XmbColorTheme.entries.forEach { colorTheme ->
                            val isSelected = settings.xmbColorTheme == colorTheme
                            Row(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f)
                                        },
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                    )
                                    .clickable { onSelectXmbColorTheme(colorTheme) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp)
                                    .testTag("xmb_color_swatch_${colorTheme.name.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(colorTheme.swatchColor)
                                        .border(
                                            width = 1.dp,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                                            shape = CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = "${colorTheme.title} selected",
                                            tint = app.dazzit.player.ui.theme.contrastingInk(colorTheme.swatchColor),
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = colorTheme.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                // Daxx background gradients
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(HigRadius.group))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Daxx Background",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    XmbGradientVariant.entries.forEach { variant ->
                        val isSelected = settings.xmbGradientVariant == variant
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.55f)
                                    },
                                )
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable { onSelectXmbGradientVariant(variant) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("xmb_gradient_${variant.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            HigCheckmark(
                                visible = isSelected,
                                size = 16.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = variant.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = variant.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Modular App UI Shell Switcher
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(HigRadius.group))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "App UI Shell",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    AppUiShell.entries.forEach { shell ->
                        val isSelected = settings.appUiShell == shell
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f)
                                    },
                                )
                                .clickable(enabled = shell.isAvailable) {
                                    onSelectAppUiShell(shell)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("app_ui_shell_${shell.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Apps,
                                contentDescription = null,
                                tint = if (shell.isAvailable) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = shell.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (shell.isAvailable) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                Text(
                                    text = shell.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = if (isSelected) "Active" else if (shell.isAvailable) "Select" else "Ready",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(HigRadius.group))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Output Status",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FidelityStatusPill(status = uiState.outputStatus)
                }
            }
            run {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val themeLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) {
                        val text = runCatching {
                            ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                                it.readText()
                            }
                        }.getOrNull().orEmpty()
                        if (text.isNotBlank()) onImportThemePackJson(text)
                    }
                }
                SettingsNavRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Import Custom Theme",
                    value = settings.activeThemePackName ?: "JSON",
                    onClick = { themeLauncher.launch(arrayOf("application/json", "text/plain")) },
                    tag = "settings_import_custom_theme",
                )
            }
            SettingsSubmenuGroupCard(
                title = "Surfaces and performance",
                valueBadge = settings.displayRefreshRateTarget.title,
                icon = Icons.Outlined.Speed,
                expanded = expandedSubmenuId == "perf_and_fps",
                tag = "settings_group_perf_and_fps",
                onClick = { onToggleSubmenu("perf_and_fps") },
            ) {
                app.dazzit.player.ui.components.PerformanceAndFpsSettingsCard(
                    deepPerformanceMode = settings.deepPerformanceMode,
                    liquidGlassEnabled = settings.liquidGlassEnabled,
                    glassTransparency = settings.glassTransparency,
                    cardTransparency = settings.cardTransparency,
                    onCardTransparencyChange = onSetCardTransparency,
                    refreshRateTarget = settings.displayRefreshRateTarget,
                    onToggleDeepPerformance = onSetDeepPerformanceMode,
                    onSelectFinish = onSetSurfaceFinish,
                    onSelectWoodSpecies = onSetWoodSpecies,
                    onSelectWoodGrain = onSetWoodGrain,
                    onSelectWoodTint = onSetWoodTint,
                    onToggleLiquidGlass = onSetLiquidGlassEnabled,
                    onGlassTransparencyChange = onSetGlassTransparency,
                    onSelectRefreshRate = onSetDisplayRefreshRateTarget,
                )
            }
        }
    }
    item(key = "content_and_background") {
        ContentAndBackgroundSettings()
    }
    item(key = "g_app") {
        SettingsGroup("App") {
            SettingsSubmenuGroupCard(
                title = "Updates",
                valueBadge = app.dazzit.player.BuildConfig.VERSION_NAME,
                icon = Icons.Outlined.SystemUpdateAlt,
                expanded = expandedSubmenuId == "updates",
                tag = "settings_group_updates",
                onClick = { onToggleSubmenu("updates") },
            ) {
                val updaterScope = androidx.compose.runtime.rememberCoroutineScope()
                val updaterCtx = androidx.compose.ui.platform.LocalContext.current
                var updateChannel by remember {
                    mutableStateOf(app.dazzit.player.core.GitHubReleaseUpdater.loadChannel(updaterCtx))
                }
                var checkingUpdate by remember { mutableStateOf(false) }
                var updateMsg by remember { mutableStateOf<String?>(null) }
                var pendingRelease by remember { mutableStateOf<app.dazzit.player.core.CheckedUpdateResult?>(null) }
                val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                app.dazzit.player.ui.components.GitHubUpdaterSettingsCard(
                    repoSlug = settings.githubUpdaterRepoSlug,
                    currentVersion = app.dazzit.player.BuildConfig.VERSION_NAME,
                    isChecking = checkingUpdate,
                    statusMessage = updateMsg,
                    selectedChannel = updateChannel,
                    onSelectChannel = { ch ->
                        updateChannel = ch
                        app.dazzit.player.core.GitHubReleaseUpdater.saveChannel(updaterCtx, ch)
                        updateMsg = "Channel set to ${ch.label}"
                    },
                    onSaveRepoSlug = onSetGithubUpdaterRepoSlug,
                    onCheckNow = {
                        val slug = settings.githubUpdaterRepoSlug
                        checkingUpdate = true
                        updateMsg = "Checking ${updateChannel.label} releases…"
                        updaterScope.launch {
                            val res = app.dazzit.player.core.GitHubReleaseUpdater.checkLatestRelease(
                                repoSlug = slug,
                                currentVersion = app.dazzit.player.BuildConfig.VERSION_NAME,
                                neverRemindVersion = settings.updaterNeverRemindVersion,
                                snoozedUntilMs = settings.updaterSnoozedUntilMs,
                                channel = updateChannel,
                            )
                            checkingUpdate = false
                            res.onSuccess { checked ->
                                if (checked.updateAvailable) {
                                    updateMsg = "Update ${checked.latestVersion} available"
                                    pendingRelease = checked
                                } else {
                                    updateMsg = "You're up to date (${checked.latestVersion})"
                                }
                            }.onFailure { err ->
                                updateMsg = err.message ?: "Update check failed"
                            }
                        }
                    },
                )
                pendingRelease?.let { rel ->
                    var settingsDlProgress by remember(rel.latestVersion) { mutableStateOf<Int?>(null) }
                    var settingsDlStatus by remember(rel.latestVersion) { mutableStateOf<String?>(null) }
                    app.dazzit.player.ui.components.GitHubUpdateChangelogDialog(
                        result = rel,
                        downloadProgress = settingsDlProgress,
                        downloadStatus = settingsDlStatus,
                        onUpdate = {
                            val url = rel.releasePageUrl
                            if (url.endsWith(".apk", ignoreCase = true)) {
                                if (!app.dazzit.player.core.InAppApkInstaller.canInstallPackages(updaterCtx)) {
                                    updateMsg = "Allow \"Install unknown apps\" then tap Update again"
                                    settingsDlStatus = updateMsg
                                    app.dazzit.player.core.InAppApkInstaller.openInstallPermissionSettings(updaterCtx)
                                } else {
                                    checkingUpdate = true
                                    settingsDlProgress = 0
                                    settingsDlStatus = "Starting download…"
                                    updateMsg = "Downloading ${rel.latestVersion}… 0%"
                                    updaterScope.launch {
                                        val dl = app.dazzit.player.core.InAppApkInstaller.downloadApk(
                                            context = updaterCtx,
                                            apkUrl = url,
                                            versionTag = rel.latestVersion,
                                            sha256 = rel.apkSha256,
                                            onProgress = { pct ->
                                                settingsDlProgress = pct
                                                settingsDlStatus = "$pct% downloaded"
                                                updateMsg = "Downloading ${rel.latestVersion}… $pct%"
                                            },
                                        )
                                        checkingUpdate = false
                                        dl.onSuccess { apkFile ->
                                            if (app.dazzit.player.core.InAppApkInstaller.launchInstaller(updaterCtx, apkFile)) {
                                                pendingRelease = null
                                                updateMsg = "Installer opened"
                                            } else {
                                                settingsDlProgress = null
                                                settingsDlStatus = "Installer unavailable. Download the APK from GitHub."
                                                updateMsg = settingsDlStatus
                                            }
                                        }.onFailure { err ->
                                            settingsDlProgress = null
                                            settingsDlStatus = err.message ?: "Download failed"
                                            updateMsg = settingsDlStatus
                                        }
                                    }
                                }
                            } else if (url.isNotBlank()) {
                                pendingRelease = null
                                uriHandler.openUri(url)
                            }
                        },
                        onLater = {
                            pendingRelease = null
                            if (settingsDlProgress == null) onSnoozeUpdateLater()
                        },
                        onNeverRemind = {
                            pendingRelease = null
                            onNeverRemindUpdate(rel.latestVersion)
                        },
                    )
                }
            }
            SettingsSubmenuGroupCard(
                title = "Backup and restore",
                valueBadge = "Settings, playlists, history",
                icon = Icons.Outlined.Save,
                expanded = expandedSubmenuId == "backup",
                tag = "settings_group_backup",
                onClick = { onToggleSubmenu("backup") },
            ) {
                var selectedSections by rememberSaveable {
                    mutableStateOf(app.dazzit.player.core.BackupSection.entries.toSet())
                }
                val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                    contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
                ) { uri ->
                    if (uri != null) backups?.export(uri, selectedSections)
                }
                val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                    contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                ) { uri ->
                    if (uri != null) backups?.restore(uri, selectedSections)
                }
                app.dazzit.player.ui.components.SelectableBackupSettingsCard(
                    selectedSections = selectedSections,
                    statusMessage = backupStatus.message,
                    enabled = backups != null && !backupStatus.busy,
                    onToggleSection = { section, checked ->
                        selectedSections = if (checked) {
                            selectedSections + section
                        } else {
                            selectedSections - section
                        }
                    },
                    onExportBackup = { exportLauncher.launch("dazzit-backup.json") },
                    onImportBackup = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                )
            }
            SettingsSubmenuGroupCard(
                title = "Security & Privacy",
                valueBadge = if (settings.allowLocalHttpForModules) "Local HTTP On" else "HTTPS Only",
                icon = Icons.Outlined.Security,
                expanded = expandedSubmenuId == "security_privacy",
                tag = "settings_group_security_privacy",
                onClick = { onToggleSubmenu("security_privacy") },
            ) {
                SettingsSwitchRow(
                    icon = Icons.Outlined.Security,
                    title = "Allow HTTP for local servers",
                    checked = settings.allowLocalHttpForModules,
                    tag = "settings_allow_local_http_toggle",
                    onToggle = onSetAllowLocalHttpForModules,
                )
                FactLine(
                    "Module Sandbox",
                    if (settings.allowLocalHttpForModules) {
                        "Local RFC1918/loopback HTTP permitted; public hosts still enforce HTTPS"
                    } else {
                        "Strict HTTPS only · loopback/RFC1918/link-local blocked"
                    },
                )
                val legalUriHandler = androidx.compose.ui.platform.LocalUriHandler.current
                FactLine(
                    "About",
                    "Dazz It! v${BuildConfig.VERSION_NAME} · Maintainer: androidoreo8 (jjjbal123@gmail.com)",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = {
                            runCatching {
                                legalUriHandler.openUri("https://github.com/androidoreo8/Dazz-It-/blob/main/PRIVACY.md")
                            }
                        },
                    ) { Text("Privacy Policy") }
                    TextButton(
                        onClick = {
                            runCatching {
                                legalUriHandler.openUri("https://github.com/androidoreo8/Dazz-It-/blob/main/TERMS.md")
                            }
                        },
                    ) { Text("Terms") }
                    TextButton(
                        onClick = {
                            runCatching {
                                legalUriHandler.openUri("https://github.com/androidoreo8/Dazz-It-/issues")
                            }
                        },
                    ) { Text("Report Issue") }
                }
                SettingsNavRow(
                    icon = Icons.Outlined.MenuBook,
                    title = "Open-source licences",
                    value = "",
                    onClick = { onOpenLicencesSheet() },
                    tag = "settings_open_source_licences",
                )
            }
            DiagnosticsSubmenu(
                expanded = expandedSubmenuId == "diagnostics",
                onClick = { onToggleSubmenu("diagnostics") },
            ) { telemetry ->
                FlightControls(onShowTransientStatus)
                SettingsSwitchRow(
                    icon = Icons.Outlined.Analytics,
                    title = "Telemetry",
                    checked = settings.performanceTelemetryEnabled,
                    tag = "settings_telemetry_toggle",
                    onToggle = onSetPerformanceTelemetryEnabled,
                )
                DiagnosticsActionRow(
                    onCopyReport = {
                        val report = PerformanceTelemetry.formatReport(telemetry)
                        clipboardManager.setText(AnnotatedString(report))
                        onShowTransientStatus("Diagnostics copied")
                    },
                    onResetStats = {
                        PerformanceTelemetry.reset()
                        onShowTransientStatus("Diagnostics reset")
                    },
                )
                if (BuildConfig.DEBUG) {
                    SettingsNavRow(
                        icon = Icons.Outlined.AutoAwesome,
                        title = "Component Gallery (Debug)",
                        value = "Preview",
                        onClick = onOpenHigGallery,
                        tag = "settings_diagnostics_hig_gallery",
                    )
                }
                DiagnosticsOverviewCard(telemetry = telemetry)
                val diagContext = androidx.compose.ui.platform.LocalContext.current
                var playbackDiagRefresh by remember { mutableIntStateOf(0) }
                val playbackDiagText = remember(playbackDiagRefresh) {
                    app.dazzit.player.hardware.PlaybackDiagnosticsLog.readAll(diagContext)
                }
                val clipboardManager = LocalClipboardManager.current
                Surface(
                    shape = ContinuousRoundedShape(HigRadius.group),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Playback & Crash Log",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    clipboardManager.setText(AnnotatedString(playbackDiagText))
                                    onShowTransientStatus("Playback log copied")
                                }) { Text("Copy") }
                                TextButton(onClick = {
                                    app.dazzit.player.hardware.PlaybackDiagnosticsLog.clear(diagContext)
                                    playbackDiagRefresh += 1
                                }) { Text("Clear") }
                            }
                        }
                        Text(
                            text = playbackDiagText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (telemetry.locations.isNotEmpty()) {
                    SectionHeader("Slowest Locations", modifier = Modifier.padding(top = 4.dp))
                    telemetry.locations.forEach { loc ->
                        DiagnosticsLocationCard(stat = loc)
                    }
                }
                if (telemetry.operations.isNotEmpty()) {
                    SectionHeader("Operations", modifier = Modifier.padding(top = 4.dp))
                    DiagnosticsOperationsCard(ops = telemetry.operations)
                }
            }
        }
    }
}

@Composable
internal fun DiagnosticsSubmenu(
    expanded: Boolean,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.(TelemetrySnapshot) -> Unit,
) {
    val telemetry by PerformanceTelemetry.snapshot.collectAsStateWithLifecycle()
    SettingsSubmenuGroupCard(
        title = "Diagnostics",
        valueBadge = "${telemetry.totalFramesRecorded} frames",
        icon = Icons.Outlined.Analytics,
        expanded = expanded,
        tag = "settings_group_diagnostics",
        onClick = onClick,
    ) {
        content(telemetry)
    }
}


@Composable
internal fun PlayerBadgeSettings() {
    val diagContext = androidx.compose.ui.platform.LocalContext.current
    remember(diagContext) { app.dazzit.player.core.DazzerPointsState.ensureLoaded(diagContext) }
    val dazzerMode by app.dazzit.player.core.DazzerPointsState.displayMode.collectAsStateWithLifecycle()
    val showPlayCountPill by app.dazzit.player.core.DazzerPointsState.showPlayCountPill.collectAsStateWithLifecycle()
    Surface(
        shape = ContinuousRoundedShape(HigRadius.group),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Dazzer Points Badge", style = MaterialTheme.typography.bodyMedium)
                TextButton(
                    onClick = { app.dazzit.player.core.DazzerPointsState.cycle(diagContext) },
                    modifier = Modifier.searchTarget("settings_dazzer_points_mode_btn").testTag("settings_dazzer_points_mode_btn"),
                ) {
                    Text(dazzerMode.title)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Play counts", style = MaterialTheme.typography.bodyMedium)
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = showPlayCountPill,
                    onCheckedChange = { app.dazzit.player.core.DazzerPointsState.setShowPlayCountPill(it, diagContext) },
                    modifier = Modifier.searchTarget("settings_play_counts_pill_switch").testTag("settings_play_counts_pill_switch"),
                )
            }
        }
    }
}

@Composable
internal fun LibraryReviewActions(
    uiState: DazzitUiState,
    onScanMetadataConflicts: () -> Unit,
    onOpenConflictsSheet: () -> Unit,
    onScanPotentialDuplicates: () -> Unit,
    onOpenDuplicatesSheet: () -> Unit,
    onOpenBatchEnrichSheet: () -> Unit,
) {
    SettingsNavRow(
        icon = Icons.Outlined.ManageSearch,
        title = "Conflicting tags and covers",
        value = if (uiState.isScanningConflicts) {
            "Scanning..."
        } else {
            "${uiState.metadataConflicts.size} flagged"
        },
        onClick = {
            onOpenConflictsSheet()
            if (uiState.metadataConflicts.isEmpty() && !uiState.isScanningConflicts) {
                onScanMetadataConflicts()
            }
        },
        tag = "settings_diagnostics_conflicts",
    )
    SettingsNavRow(
        icon = Icons.Outlined.ContentCopy,
        title = "Review duplicate groups",
        value = if (uiState.isScanningDuplicates) {
            "Scanning..."
        } else {
            "${uiState.potentialDuplicates.size} groups"
        },
        onClick = {
            onOpenDuplicatesSheet()
            if (uiState.potentialDuplicates.isEmpty() && !uiState.isScanningDuplicates) {
                onScanPotentialDuplicates()
            }
        },
        tag = "settings_diagnostics_duplicates",
    )
    SettingsNavRow(
        icon = Icons.Outlined.AutoAwesome,
        title = "Add lyrics, covers and tags",
        value = uiState.batchEnrichProgress?.let { prog ->
            if (prog.isRunning) "${prog.processed}/${prog.total}" else "Done"
        } ?: "Batch",
        onClick = { onOpenBatchEnrichSheet() },
        tag = "settings_diagnostics_batch_enrich",
    )
}

@Composable
private fun FlightControls(status: (String) -> Unit) {
    val recorder = app.dazzit.player.data.flight
    val enabled by recorder.enabled.collectAsStateWithLifecycle()
    var revision by remember { mutableIntStateOf(0) }
    val summary by androidx.compose.runtime.produceState("", enabled, revision) {
        value = if (enabled) "" else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            recorder.report().lineSequence().take(4).joinToString("\n")
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val export = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) scope.launch {
            val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val report = recorder.report()
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                        it.write(report)
                    }
                }.isSuccess
            }
            status(if (saved) "Recording saved" else "Could not save recording")
        }
    }
    SettingsSwitchRow(
        icon = Icons.Outlined.Analytics,
        title = "Flight recorder",
        checked = enabled,
        tag = "settings_flight",
        onToggle = { on ->
            app.dazzit.player.data.recorderConsent.choose(on) {
                context.getSharedPreferences("dazzit_recorder", 0).edit().putBoolean("consent_v1", it).apply()
            }
        },
    )
    Text(
        "Stays on until you stop it. Up to 256 events and 60 timing summaries stay in memory only. Stop to freeze, start to replace.",
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
    if (!enabled && summary.isNotEmpty()) {
        Text(summary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
    }
    androidx.compose.foundation.layout.Column {
        TextButton(onClick = {
            scope.launch {
                val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { recorder.report() }
                clipboard.setText(AnnotatedString(report))
                status("Recording copied")
            }
        }) { Text("Copy recording") }
        TextButton(onClick = { export.launch("DazzIt-timing.txt") }) { Text("Export recording") }
        TextButton(onClick = {
            recorder.clear()
            revision++
            status("Recording cleared")
        }) { Text("Clear recording") }
    }
}
