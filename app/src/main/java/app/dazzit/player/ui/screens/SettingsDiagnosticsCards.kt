package app.dazzit.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.FeatureOpStats
import app.dazzit.player.data.LocationPerfStats
import app.dazzit.player.data.TelemetrySnapshot
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import java.util.Locale

@Composable
internal fun DiagnosticsActionRow(
    onCopyReport: () -> Unit,
    onResetStats: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .applePressScale(0.97f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                .clickable(onClick = onCopyReport)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("diagnostics_copy_report"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Copy Report",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp)
                .applePressScale(0.97f)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                .clickable(onClick = onResetStats)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("diagnostics_reset_stats"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = Icons.Outlined.RestartAlt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = "Reset",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun DiagnosticsOverviewCard(telemetry: TelemetrySnapshot) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("diagnostics_overview_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FactLine("Screen Profile", telemetry.screenProfileLabel)
        FactLine("Active Location", telemetry.currentLocation)
        FactLine(
            "Memory Heap",
            String.format(Locale.US, "%.1f of %.0f MB", telemetry.heapUsedMb, telemetry.heapMaxMb),
        )
        FactLine(
            "Art Cache",
            "${telemetry.artHitRatePercent}% (${telemetry.artCacheHits} hits, ${telemetry.artCacheMisses} miss)",
        )
        FactLine("Total Frames", "${telemetry.totalFramesRecorded}")

        telemetry.worstLocation?.let { worst ->
            val highlightColor = when {
                worst.lagginessScore >= 45f -> MaterialTheme.colorScheme.error
                worst.lagginessScore >= 20f -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(highlightColor.copy(alpha = 0.14f))
                    .border(1.dp, highlightColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Top frame overrun score",
                        style = MonoSmStyle,
                        color = highlightColor,
                    )
                    Text(
                        text = worst.location,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "%.1f ms\n%s",
                        worst.avgFrameMs,
                        worst.budgetLabel,
                    ),
                    style = MonoSmStyle,
                    color = highlightColor,
                )
            }
        } ?: Text(
            text = "Browse to record frame timings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun DiagnosticsLocationCard(stat: LocationPerfStats) {
    val statusColor = when {
        stat.frameCount < 10 -> MaterialTheme.colorScheme.onSurfaceVariant
        stat.lagginessScore >= 45f -> MaterialTheme.colorScheme.error
        stat.lagginessScore >= 20f -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                width = 1.dp,
                color = statusColor.copy(alpha = 0.30f),
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag("diagnostics_loc_${stat.location.lowercase().replace(' ', '_')}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stat.location,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stat.statusLabel.uppercase(),
                style = MonoSmStyle,
                color = statusColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = String.format(
                    Locale.US,
                    "Avg %.1f ms, Max %.1f ms",
                    stat.avgFrameMs,
                    stat.maxFrameMs,
                ),
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = String.format(
                    Locale.US,
                    "%s, %s",
                    stat.fpsLabel,
                    stat.budgetLabel,
                ),
                style = MonoSmStyle,
                color = statusColor,
            )
        }
        Text(
            text = String.format(
                Locale.US,
                "Layout %.2f ms, Draw %.2f ms, %d frames (%d over budget, %d over 2×)",
                stat.avgLayoutMs,
                stat.avgDrawMs,
                stat.frameCount,
                stat.slowFrames,
                stat.jankFrames,
            ),
            style = MonoSmStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun DiagnosticsOperationsCard(ops: List<FeatureOpStats>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp)
            .testTag("diagnostics_ops_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ops.forEach { op ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${op.feature} (${op.callCount}×)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = String.format(Locale.US, "%.1f ms avg, %.1f max", op.avgMs, op.maxMs),
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
