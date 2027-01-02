package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import app.dazzit.player.core.AnimatedArtworkResolver
import android.widget.Toast
import androidx.compose.material.icons.outlined.Download
import androidx.compose.ui.platform.LocalView
import androidx.core.view.drawToBitmap
import app.dazzit.player.data.computeRangeSummary
import app.dazzit.player.ui.ShareStatCardExporter
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.components.SpotifyCanvasBackdrop
import app.dazzit.player.core.LeaderboardMetric
import app.dazzit.player.core.RecapLeaderboardCode
import app.dazzit.player.core.RecapLeaderboardEntry
import app.dazzit.player.core.RecapLeaderboardStore
import app.dazzit.player.ui.hig.HigArmAndConfirmButton
import app.dazzit.player.ui.hig.HigProgressArc
import app.dazzit.player.ui.hig.HigProgressBar
import app.dazzit.player.ui.hig.HigProgressTone
import app.dazzit.player.ui.hig.HigSegmentedControl
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.dazzit.player.data.JournalRange
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.formatWrappedDuration
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun DazzWazzitLeaderboardTab(
    selfEntry: RecapLeaderboardEntry,
    competitors: List<RecapLeaderboardEntry>,
    metric: LeaderboardMetric,
    onSelectMetric: (LeaderboardMetric) -> Unit,
    onRemoveCompetitor: (String) -> Unit,
    onShareSelfCode: () -> Unit,
) {
    val ranked = remember(selfEntry, competitors, metric) {
        RecapLeaderboardStore.ranked(selfEntry, competitors, metric)
    }
    val topPct = remember(selfEntry, competitors, metric) {
        RecapLeaderboardStore.topPercentile(selfEntry, competitors, metric)
    }
    val topPctLabel = remember(topPct) {
        RecapLeaderboardStore.formatTopPercentileLabel(topPct)
    }
    val arcProgress = (1f - (topPct / 100f)).coerceIn(0.08f, 1f)
    val selfRank = (ranked.indexOfFirst { it.isSelf }.takeIf { it >= 0 } ?: 0) + 1

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("dazz_wazzit_leaderboard_tab"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Wrapped-style Top XX.X% Listener hero card
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.85f),
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(84.dp)) {
                    HigProgressArc(
                        progress = arcProgress,
                        size = 84.dp,
                        strokeWidth = 7.dp,
                        tone = HigProgressTone.Accent,
                    )
                    Text(
                        text = "#$selfRank",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = topPctLabel,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Out of ${ranked.size} listeners by ${metric.label.lowercase()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "You: ${RecapLeaderboardStore.formatMetricValue(selfEntry, metric)}",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        HigSegmentedControl(
            options = LeaderboardMetric.entries.map { it.label },
            selectedIndex = metric.ordinal,
            onSelect = { idx -> onSelectMetric(LeaderboardMetric.entries[idx]) },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dazz_wazzit_leaderboard_metric"),
        )

        var showFullTop50 by remember { mutableStateOf(false) }
        HigSegmentedControl(
            options = listOf("Top 10", "Top 50"),
            selectedIndex = if (showFullTop50) 1 else 0,
            onSelect = { showFullTop50 = it == 1 },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("dazz_wazzit_leaderboard_scope"),
        )

        val visibleRanked = remember(ranked, showFullTop50) {
            val cap = if (showFullTop50) 50 else 10
            val top = ranked.take(cap)
            val selfEntryInRanked = ranked.firstOrNull { it.isSelf }
            if (selfEntryInRanked != null && top.none { it.isSelf }) top + selfEntryInRanked else top
        }

        visibleRanked.forEach { entry ->
            val rank = (ranked.indexOf(entry).takeIf { it >= 0 } ?: 0) + 1
            val isSelf = entry.isSelf
            val maxVal = RecapLeaderboardStore.metricValue(ranked.first(), metric).coerceAtLeast(1)
            val fillFrac = (RecapLeaderboardStore.metricValue(entry, metric).toFloat() / maxVal.toFloat()).coerceIn(0.05f, 1f)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isSelf) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.85f)
                },
                border = if (isSelf) {
                    androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "#$rank",
                            style = MonoMdStyle.copy(fontWeight = FontWeight.Bold),
                            color = if (rank == 1) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = entry.handle,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isSelf) {
                                    val lbCtx = LocalContext.current
                                    val myIzGrade = remember(lbCtx) {
                                        lbCtx.getSharedPreferences("iz_dazz_it_prefs", android.content.Context.MODE_PRIVATE)
                                            .getString("best_grade", "—") ?: "—"
                                    }
                                    Text(
                                        text = "YOU",
                                        style = MonoSmStyle.copy(fontSize = 10.sp),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    if (myIzGrade != "—") {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = Color(0xFFFFD166).copy(alpha = 0.16f),
                                        ) {
                                            Text(
                                                text = "IZ $myIzGrade",
                                                style = MonoSmStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                                color = Color(0xFFFFD166),
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "${entry.topArtist}, ${entry.topTrack}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = RecapLeaderboardStore.formatMetricValue(entry, metric),
                            style = MonoSmStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    HigProgressBar(
                        progress = fillFrac,
                        height = 5.dp,
                        tone = HigProgressTone.Accent,
                        fillColor = if (isSelf) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!isSelf) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            HigArmAndConfirmButton(
                                idleLabel = "Remove",
                                armedLabel = "Tap again to remove",
                                onConfirm = { onRemoveCompetitor(entry.handle) },
                                modifier = Modifier.testTag("leaderboard_remove_${entry.handle.lowercase().replace(' ', '_')}"),
                            )
                        }
                    }
                }
            }
        }

        val packCtx = LocalContext.current
        var showImportPackDialog by remember { mutableStateOf(false) }
        var importPackText by remember { mutableStateOf("") }
        if (showImportPackDialog) {
            app.dazzit.player.ui.hig.HigSheet(
                onDismissRequest = { showImportPackDialog = false },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Import Group Pack", style = MaterialTheme.typography.titleMedium)
                    androidx.compose.material3.OutlinedTextField(
                        value = importPackText,
                        onValueChange = { importPackText = it },
                        label = { Text("Paste friend pack code") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Noddit",
                            onClick = { showImportPackDialog = false },
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                            modifier = Modifier.weight(1f),
                        )
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Merge",
                            onClick = {
                                val decoded = app.dazzit.player.core.LeaderboardPackCodec.decode(importPackText)
                                decoded.forEach { e ->
                                    val code = app.dazzit.player.core.RecapLeaderboardCode.encode(
                                        app.dazzit.player.core.RecapLeaderboardEntry(
                                            handle = e.handle,
                                            totalMinutes = e.totalMinutes,
                                            streakDays = e.streakDays,
                                            losslessPct = e.losslessPct,
                                            topArtist = "—",
                                            topTrack = "—",
                                        ),
                                    )
                                    RecapLeaderboardStore.addCode(packCtx, code)
                                    if (e.abxBestPct > 0) {
                                        RecapLeaderboardStore.recordAbxScore(packCtx, e.handle, e.abxBestPct)
                                    }
                                }
                                Toast.makeText(
                                    packCtx,
                                    if (decoded.isNotEmpty()) "Merged ${decoded.size} friend(s)!" else "Invalid friend pack code",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                importPackText = ""
                                showImportPackDialog = false
                            },
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        var showCloudflareDialog by remember { mutableStateOf(false) }
        var cfUrlInput by remember {
            mutableStateOf(app.dazzit.player.core.CloudflareLeaderboardClient.getEndpointUrl(packCtx))
        }
        if (showCloudflareDialog) {
            app.dazzit.player.ui.hig.HigSheet(
                onDismissRequest = { showCloudflareDialog = false },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .imePadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Global Leaderboard Server", style = MaterialTheme.typography.titleMedium)
                    androidx.compose.material3.OutlinedTextField(
                        value = cfUrlInput,
                        onValueChange = { cfUrlInput = it.trim() },
                        label = { Text("Cloudflare Worker URL") },
                        placeholder = { Text("https://dazzit-leaderboards.jjjbal123-323.workers.dev") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Cancel",
                            onClick = { showCloudflareDialog = false },
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                            modifier = Modifier.weight(1f),
                        )
                        app.dazzit.player.ui.hig.HigButton(
                            text = "Save",
                            onClick = {
                                app.dazzit.player.core.CloudflareLeaderboardClient.setEndpointUrl(packCtx, cfUrlInput)
                                showCloudflareDialog = false
                            },
                            style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        Surface(
            onClick = { showCloudflareDialog = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .defaultMinSize(minHeight = 44.dp)
                .fillMaxWidth()
                .testTag("leaderboard_cloudflare_server"),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                Text(
                    text = if (cfUrlInput.isBlank()) "Configure Global Server (Cloudflare)" else "Global Server Configured",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Surface(
            onClick = { showImportPackDialog = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .fillMaxWidth()
                .testTag("leaderboard_import_group_pack"),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 12.dp)) {
                Text(
                    text = "Import group pack",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Surface(
            onClick = {
                val packEntries = ranked.map {
                    app.dazzit.player.core.LeaderboardPackEntry(
                        handle = it.handle,
                        totalMinutes = it.totalMinutes,
                        streakDays = it.streakDays,
                        losslessPct = it.losslessPct,
                        abxBestPct = RecapLeaderboardStore.loadAbxBestPct(it.handle),
                    )
                }
                val code = app.dazzit.player.core.LeaderboardPackCodec.encodeCompactQr(packEntries)
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, "Dazz It! Group Leaderboard Pack (DAZZC1)")
                    putExtra(android.content.Intent.EXTRA_TEXT, code)
                }
                packCtx.startActivity(android.content.Intent.createChooser(intent, "Share Group Leaderboard"))
            },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .fillMaxWidth()
                .testTag("leaderboard_share_group_pack"),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 12.dp)) {
                Text(
                    text = "Share Group Leaderboard",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        Surface(
            onClick = onShareSelfCode,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .fillMaxWidth(),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 12.dp)) {
                Text(
                    text = "Share My Ranking Code",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}
