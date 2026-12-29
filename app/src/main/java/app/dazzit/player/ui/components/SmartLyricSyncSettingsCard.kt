package app.dazzit.player.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.UploadFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.SmartLyricDownloadState
import app.dazzit.player.core.SmartLyricLanguage
import app.dazzit.player.core.SmartLyricModelInfo
import app.dazzit.player.core.SmartLyricSyncCatalog
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigListRow
import app.dazzit.player.ui.hig.HigToggleRow
import java.util.Locale

/**
 * Apple-inspired expandable Smart Lyric Sync settings card.
 * Master toggle defaults OFF. Any combination of language packs & tiers may be enabled.
 * Silero VAD (`ggml-silero-v5.1.2.bin`, ~2 MB) is strictly automatic — NO user toggle.
 */
@Composable
fun SmartLyricSyncSettingsCard(
    enabled: Boolean,
    selectedModelIds: Set<String>,
    downloadStates: Map<String, SmartLyricDownloadState>,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleModel: (SmartLyricModelInfo, Boolean) -> Unit,
    onDownloadModel: (SmartLyricModelInfo) -> Unit = {},
    onImportLocalModel: (SmartLyricModelInfo, android.net.Uri) -> Unit = { _, _ -> },
    onDeleteModel: (SmartLyricModelInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE) {
        val installedStates = remember(downloadStates) {
            downloadStates.values.filter { it.installed }
        }
        val installedTotalBytes = remember(installedStates) {
            installedStates.sumOf { it.sizeBytes }
        }
        val catalogById = remember {
            (SmartLyricSyncCatalog.entries + SmartLyricSyncCatalog.sileroVadInfo())
                .distinctBy { it.modelId }
                .associateBy { it.modelId }
        }
        val installedModels = remember(installedStates) {
            installedStates.mapNotNull { catalogById[it.modelId] }
        }
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HigToggleRow(
                    title = "Smart Sync",
                    subtitle = "Estimates line timing for lyrics that have none.",
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    showDivider = installedModels.isNotEmpty(),
                    modifier = Modifier.testTag("smart_lyric_sync_master_toggle"),
                )
                if (installedModels.isNotEmpty()) {
                    HigListRow(
                        title = "Saved files",
                        subtitle = formatDownloadedSize(installedTotalBytes),
                        showDivider = false,
                        trailing = {
                            HigButton(
                                text = "Delete",
                                style = HigButtonStyle.Tinted,
                                size = HigButtonSize.Small,
                                destructive = true,
                                onClick = { installedModels.forEach { onDeleteModel(it) } },
                                modifier = Modifier.testTag("smart_lyric_delete_saved"),
                            )
                        },
                    )
                }
            }
        }
        return
    }

    val expanded = remember { mutableStateMapOf<SmartLyricLanguage, Boolean>() }
    var pendingImportModel by remember { mutableStateOf<SmartLyricModelInfo?>(null) }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val model = pendingImportModel
        pendingImportModel = null
        if (uri != null && model != null) {
            onImportLocalModel(model, uri)
        }
    }
    val perfMode = LocalDeepPerformanceMode.current
    val requiredCount = remember(selectedModelIds) {
        SmartLyricSyncCatalog.resolveRequiredModelIds(selectedModelIds).size
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Smart Lyric Sync",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Use saved audio to estimate lines and words or check online timing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("smart_lyric_sync_master_toggle"),
                )
            }

            val showBody = SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE && (enabled || selectedModelIds.isNotEmpty())
            AnimatedVisibility(
                visible = showBody,
                enter = if (perfMode) fadeIn() else fadeIn() + expandVertically(),
                exit = if (perfMode) fadeOut() else fadeOut() + shrinkVertically(),
            ) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Spacer(Modifier.height(8.dp))

                    val autoLyricsCtx = androidx.compose.ui.platform.LocalContext.current
                    val autoLyricsPrefs = remember(autoLyricsCtx) {
                        autoLyricsCtx.getSharedPreferences("dazzit_smart_lyric_sync", android.content.Context.MODE_PRIVATE)
                    }
                    var autoLyricsEnabled by remember(autoLyricsPrefs) {
                        mutableStateOf(autoLyricsPrefs.getBoolean("auto_lyrics_last_fallback", false))
                    }
                    app.dazzit.player.ui.hig.HigToggleRow(
                        title = "Auto-Lyrics (Last-Resort Fallback)",
                        subtitle = "Runs only after local .lrc, embedded tags, and all online lyric sources fail. Uses the downloaded model above (+ vocal stem pack if installed) via the shared ONNX Runtime. Tags output with [by:DazzIt-AutoLyrics-v1].",
                        checked = autoLyricsEnabled,
                        onCheckedChange = { on ->
                            autoLyricsEnabled = on
                            autoLyricsPrefs.edit().putBoolean("auto_lyrics_last_fallback", on).apply()
                        },
                        modifier = Modifier.testTag("smart_lyric_auto_lyrics_toggle"),
                    )
                    Spacer(Modifier.height(6.dp))

                    val grouped = remember { SmartLyricSyncCatalog.entries.groupBy { it.language } }
                    SmartLyricLanguage.entries.forEach { lang ->
                        val isOpen = expanded[lang] == true
                        val models = grouped[lang].orEmpty()
                        val checkedCount = models.count { it.modelId in selectedModelIds }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { expanded[lang] = !isOpen }
                                .padding(vertical = 10.dp)
                                .testTag("smart_lyric_lang_${lang.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = lang.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            if (checkedCount > 0) {
                                MorphingPill(
                                    label = "$checkedCount active",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(end = 6.dp),
                                )
                            }
                            Icon(
                                imageVector = if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (isOpen) "Collapse ${lang.label}" else "Expand ${lang.label}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        AnimatedVisibility(visible = isOpen) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 4.dp, bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                models.forEach { info ->
                                    val checked = info.modelId in selectedModelIds
                                    val dl = downloadStates[info.modelId]
                                    SmartLyricModelRow(
                                        info = info,
                                        checked = checked,
                                        state = dl,
                                        onCheckedChange = { onToggleModel(info, it) },
                                        onDownload = { onDownloadModel(info) },
                                        onImportLocal = {
                                            pendingImportModel = info
                                            importLauncher.launch(arrayOf("*/*"))
                                        },
                                        onDelete = { onDeleteModel(info) },
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = app.dazzit.player.ui.hig.higHairline(), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
                    }

                    Spacer(Modifier.height(8.dp))
                    val vadState = downloadStates[SmartLyricSyncCatalog.SILERO_VAD_MODEL_ID]
                    Text(
                        text = if (requiredCount > 0) {
                            val vadLabel = if (vadState?.installed == true) "installed" else if (vadState?.downloading == true) "downloading" else "auto-fetched on download"
                            "Voice activity detection (Silero VAD, ~2 MB) is managed automatically ($vadLabel). Local alignment inference requires the optional Rust ai-whisper/ai-onnx build."
                        } else {
                            "Select any language tier to download or import local .bin/.onnx model files."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun formatDownloadedSize(bytes: Long): String = when {
    bytes >= 1_048_576L -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1_024L -> "${(bytes + 512L) / 1_024L} KB"
    else -> "$bytes B"
}

@Composable
private fun SmartLyricModelRow(
    info: SmartLyricModelInfo,
    checked: Boolean,
    state: SmartLyricDownloadState?,
    onCheckedChange: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onImportLocal: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                app.dazzit.player.ui.hig.HigCheckbox(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    modifier = Modifier.testTag("smart_lyric_cb_${info.language.name.lowercase()}_${info.tier.name.lowercase()}"),
                )
                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${info.tier.label} · ${info.sizeMb} MB",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (state?.installed == true && state.verifiedSha256) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Verified",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        text = info.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!info.sharedNote.isNullOrBlank()) {
                        Text(
                            text = info.sharedNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (!state?.statusText.isNullOrBlank()) {
                        Text(
                            text = state.statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onImportLocal,
                    enabled = state?.downloading != true,
                    modifier = Modifier.testTag("smart_lyric_import_${info.language.name.lowercase()}_${info.tier.name.lowercase()}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.UploadFile,
                        contentDescription = "Import local file for ${info.displayName}",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state?.installed == true) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("smart_lyric_delete_${info.language.name.lowercase()}_${info.tier.name.lowercase()}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete ${info.displayName}",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    IconButton(
                        onClick = onDownload,
                        enabled = state?.downloading != true,
                        modifier = Modifier.testTag("smart_lyric_download_${info.language.name.lowercase()}_${info.tier.name.lowercase()}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Download ${info.displayName}",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            if (state?.downloading == true) {
                app.dazzit.player.ui.hig.HigProgressBar(
                    progress = state.progress.coerceIn(0f, 1f),
                    height = 5.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
    }
}
