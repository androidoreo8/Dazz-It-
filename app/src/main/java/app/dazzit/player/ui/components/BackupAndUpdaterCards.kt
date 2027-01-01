package app.dazzit.player.ui.components

import app.dazzit.player.ui.screens.searchTarget

import app.dazzit.player.ui.hig.HigSlider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.BackupSection
import app.dazzit.player.core.CheckedUpdateResult
import app.dazzit.player.data.DisplayRefreshRateTarget

/**
 * Audio Quality card hosting Seamless Quality Upgrade and Direct Source Stream toggles.
 * Both default to OFF.
 */
@Composable
fun QualityUpgradeSettingsCard(
    seamlessUpgradeEnabled: Boolean,
    directSourceEnabled: Boolean,
    onToggleSeamlessUpgrade: (Boolean) -> Unit,
    onToggleDirectSource: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ContinuousRoundedShape(HigRadius.group),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Audio Quality",
                style = HigType.headline,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            AppleToggleRow(
                title = "Seamless Quality Upgrade",
                subtitle = "Automatically switch lossy or lower-res tracks to verified lossless or Hi-Res copies mid-song.",
                checked = seamlessUpgradeEnabled,
                onCheckedChange = onToggleSeamlessUpgrade,
                testTag = "seamless_quality_upgrade_toggle",
            )
            HorizontalDivider(
                thickness = app.dazzit.player.ui.hig.higHairline(),
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            )
            AppleToggleRow(
                title = "Direct Source Stream",
                subtitle = "Wait briefly before playback starts to resolve your highest-quality verified source first.",
                checked = directSourceEnabled,
                onCheckedChange = onToggleDirectSource,
                testTag = "direct_source_stream_toggle",
            )
        }
    }
}

@Composable
internal fun TransparencyRow(
    title: String,
    hint: String,
    value: Float,
    onChange: (Float) -> Unit,
    testTag: String,
    range: ClosedFloatingPointRange<Float> = 0f..app.dazzit.player.ui.hig.MAX_CARD_TRANSPARENCY,
) {
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, modifier = Modifier.weight(1f), style = HigType.callout, fontWeight = FontWeight.Medium)
        Text(
            text = "${(value * 100f).roundToInt()}%",
            style = HigType.footnote,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Text(hint, style = HigType.footnote, color = MaterialTheme.colorScheme.onSurfaceVariant)
    HigSlider(
        value = value.coerceIn(range),
        onValueChange = onChange,
        valueRange = range,
        modifier = Modifier.fillMaxWidth().searchTarget(testTag).testTag(testTag),
    )
}

/**
 * Deep Performance Mode & 30–185 Hz FPS selector card for smooth battery/low-end tuning.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PerformanceAndFpsSettingsCard(
    deepPerformanceMode: Boolean,
    refreshRateTarget: DisplayRefreshRateTarget,
    onToggleDeepPerformance: (Boolean) -> Unit,
    onSelectRefreshRate: (DisplayRefreshRateTarget) -> Unit,
    liquidGlassEnabled: Boolean = false,
    glassTransparency: Float = 0.7f,
    cardTransparency: Float = app.dazzit.player.ui.hig.DEFAULT_CARD_TRANSPARENCY,
    onCardTransparencyChange: (Float) -> Unit = {},
    onSelectFinish: (app.dazzit.player.data.SurfaceFinish) -> Unit = {},
    onSelectWoodSpecies: (app.dazzit.player.data.WoodSpecies) -> Unit = {},
    onSelectWoodGrain: (app.dazzit.player.data.WoodGrain) -> Unit = {},
    onSelectWoodTint: (app.dazzit.player.data.WoodTint) -> Unit = {},
    onToggleLiquidGlass: (Boolean) -> Unit = {},
    onGlassTransparencyChange: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ContinuousRoundedShape(HigRadius.group),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            AppleToggleRow(
                title = "Performance Mode",
                subtitle = "Freeze waves and background motion and pause non-essential polling for smoother playback.",
                checked = deepPerformanceMode,
                onCheckedChange = onToggleDeepPerformance,
                testTag = "deep_performance_mode_toggle",
            )
            HorizontalDivider(
                thickness = app.dazzit.player.ui.hig.higHairline(),
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            )
            AppleToggleRow(
                title = "Surface effects",
                subtitle = "Turn off for solid controls.",
                checked = liquidGlassEnabled,
                onCheckedChange = onToggleLiquidGlass,
                testTag = "liquid_glass_toggle",
            )
            if (liquidGlassEnabled) {
                val activeFinish = app.dazzit.player.ui.hig.LocalSurfaceFinish.current
                FinishPicker(
                    onSelectFinish = onSelectFinish,
                    onSelectWoodSpecies = onSelectWoodSpecies,
                    onSelectWoodGrain = onSelectWoodGrain,
                    onSelectWoodTint = onSelectWoodTint,
                )
                if (activeFinish.usesTransparencySlider) {
                    TransparencyRow(
                        title = "Bar transparency",
                        hint = "Navigation bar and miniplayer.",
                        value = 1f - glassTransparency.coerceIn(0.2f, 1.0f),
                        onChange = { onGlassTransparencyChange((1f - it).coerceIn(0.2f, 1.0f)) },
                        testTag = "glass_transparency_slider",
                    )
                }
            }
            TransparencyRow(
                title = "Card transparency",
                hint = "Lower it if text behind a card gets in the way.",
                value = cardTransparency,
                onChange = onCardTransparencyChange,
                testTag = "card_transparency_slider",
            )
            HorizontalDivider(
                thickness = app.dazzit.player.ui.hig.higHairline(),
                modifier = Modifier.padding(vertical = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
            )
            Text(
                text = "Display Refresh Rate",
                style = HigType.body,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DisplayRefreshRateTarget.entries.forEach { target ->
                    HigButton(
                        text = target.title,
                        style = if (refreshRateTarget == target) HigButtonStyle.Filled else HigButtonStyle.Gray,
                        onClick = { onSelectRefreshRate(target) },
                        modifier = Modifier.semantics { selected = refreshRateTarget == target }.testTag("fps_chip_${target.name.lowercase()}"),
                    )
                }
            }
        }
    }
}

/**
 * GitHub Releases API auto-updater configuration card.
 */
@Composable
fun GitHubUpdaterSettingsCard(
    repoSlug: String,
    currentVersion: String,
    isChecking: Boolean,
    statusMessage: String?,
    onSaveRepoSlug: (String) -> Unit,
    onCheckNow: () -> Unit,
    modifier: Modifier = Modifier,
    selectedChannel: app.dazzit.player.core.UpdateChannel = app.dazzit.player.core.UpdateChannel.STABLE,
    onSelectChannel: (app.dazzit.player.core.UpdateChannel) -> Unit = {},
) {

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ContinuousRoundedShape(HigRadius.group),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdateAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "App Updates",
                    modifier = Modifier.weight(1f),
                    style = HigType.headline,
                    fontWeight = FontWeight.SemiBold,
                )
                MorphingPill(
                    label = "v$currentVersion",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Update Channel",
                style = HigType.footnote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            app.dazzit.player.ui.hig.HigSegmentedControl(
                options = app.dazzit.player.core.UpdateChannel.entries.map { it.label },
                selectedIndex = app.dazzit.player.core.UpdateChannel.entries.indexOf(selectedChannel).coerceAtLeast(0),
                onSelect = { idx ->
                    app.dazzit.player.core.UpdateChannel.entries.getOrNull(idx)?.let(onSelectChannel)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("updater_channel_segmented"),
            )
            if (!statusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = statusMessage,
                    style = HigType.footnote,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            HigButton(
                text = if (isChecking) "Checking…" else "Check Updates",
                onClick = onCheckNow,
                enabled = !isChecking,
                modifier = Modifier.testTag("updater_check_now_button"),
            )
        }
    }
}

/**
 * Release changelog prompt with Never Remind, Later, and Update buttons.
 */
@Composable
fun GitHubUpdateChangelogDialog(
    result: CheckedUpdateResult,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    onNeverRemind: () -> Unit,
    downloadProgress: Int? = null,
    downloadStatus: String? = null,
) {
    val isDownloading = downloadProgress != null
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    var browserError by remember(result.manualDownloadUrl) { mutableStateOf(false) }
    val colors = app.dazzit.player.ui.hig.rememberHigColors()
    app.dazzit.player.ui.hig.HigAlertDialog(
        onDismissRequest = { if (!isDownloading) onLater() },
        title = {
            Text(
                text = if (isDownloading) "Downloading ${result.latestVersion}" else "Update ${result.latestVersion}",
                style = app.dazzit.player.ui.hig.HigType.headline,
                color = colors.label,
            )
        },
        text = {
            val maxChangelogHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.42f)
                .dp
                .coerceIn(120.dp, 320.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxChangelogHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isDownloading && downloadStatus != null) {
                    Text(downloadStatus, style = app.dazzit.player.ui.hig.HigType.callout, color = colors.label)
                    if (browserError) {
                        Text(result.manualDownloadUrl, style = app.dazzit.player.ui.hig.HigType.footnote, color = colors.label)
                    }
                }
                if (isDownloading) {
                    val pct = (downloadProgress ?: 0).coerceIn(0, 100)
                    Text(
                        text = downloadStatus ?: "$pct% downloaded",
                        style = app.dazzit.player.ui.hig.HigType.subheadline,
                        color = colors.secondaryLabel,
                    )
                    app.dazzit.player.ui.hig.HigProgressBar(
                        progress = pct / 100f,
                        height = 8.dp,
                        modifier = Modifier.testTag("update_dialog_progress_bar"),
                    )
                } else {
                    if (result.publishedAt.isNotBlank()) {
                        Text(
                            text = result.publishedAt,
                            style = HigType.footnote,
                            color = colors.secondaryLabel,
                        )
                    }
                    Text(
                        text = result.changelogMarkdown,
                        style = app.dazzit.player.ui.hig.HigType.footnote,
                        color = colors.label,
                    )
                }
            }
        },
        confirmButton = {
            if (!isDownloading) {
                app.dazzit.player.ui.hig.HigButton(
                    text = if (downloadStatus == null) "Update" else "Retry",
                    onClick = onUpdate,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                    size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                    modifier = Modifier.testTag("update_dialog_update_button"),
                )
            }
        },
        dismissButton = {
            if (isDownloading) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "Hide",
                    onClick = onLater,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                )
            } else {
                if (downloadStatus != null && result.manualDownloadUrl.isNotBlank()) {
                    app.dazzit.player.ui.hig.HigButton(
                        text = "GitHub",
                        onClick = { browserError = runCatching { uriHandler.openUri(result.manualDownloadUrl) }.isFailure },
                        style = app.dazzit.player.ui.hig.HigButtonStyle.Plain,
                        size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                    )
                } else app.dazzit.player.ui.hig.HigButton(
                    text = "Skip",
                    onClick = onNeverRemind,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Plain,
                    size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                    modifier = Modifier.testTag("update_dialog_never_remind_button"),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Later",
                    onClick = onLater,
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    size = app.dazzit.player.ui.hig.HigButtonSize.Medium,
                    modifier = Modifier.testTag("update_dialog_later_button"),
                )
            }
        },
    )
}

/**
 * Selectable single-file JSON Backup Import/Export card using Android SAF pickers.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectableBackupSettingsCard(
    selectedSections: Set<BackupSection>,
    statusMessage: String?,
    enabled: Boolean,
    onToggleSection: (BackupSection, Boolean) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ContinuousRoundedShape(HigRadius.group),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Backup & Restore",
                style = HigType.headline,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Backups exclude sign-in details and audio files.",
                style = HigType.footnote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            BackupSection.entries.forEach { section ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    app.dazzit.player.ui.hig.HigCheckbox(
                        checked = section in selectedSections,
                        enabled = enabled,
                        onCheckedChange = { onToggleSection(section, it) },
                        modifier = Modifier.semantics { contentDescription = section.label }.testTag("backup_cb_${section.name.lowercase()}"),
                    )
                    Text(
                        text = section.label,
                        style = HigType.callout,
                    )
                }
            }
            if (!statusMessage.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = statusMessage,
                    style = HigType.footnote,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(app.dazzit.player.ui.hig.HigSpacing.x1)) {
                HigButton(
                    text = "Export",
                    leadingIcon = Icons.Rounded.FileUpload,
                    style = HigButtonStyle.Filled,
                    onClick = onExportBackup,
                    enabled = enabled && selectedSections.isNotEmpty(),
                    modifier = Modifier.testTag("backup_export_button"),
                )
                HigButton(
                    text = "Import",
                    leadingIcon = Icons.Rounded.FileDownload,
                    style = HigButtonStyle.Tinted,
                    onClick = onImportBackup,
                    enabled = enabled && selectedSections.isNotEmpty(),
                    modifier = Modifier.testTag("backup_import_button"),
                )
            }
        }
    }
}

@Composable
private fun AppleToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = HigType.body,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = HigType.footnote,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        app.dazzit.player.ui.hig.HigSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.searchTarget(testTag).testTag(testTag),
        )
    }
}
