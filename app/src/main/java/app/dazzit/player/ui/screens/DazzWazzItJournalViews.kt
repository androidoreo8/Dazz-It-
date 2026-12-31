package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.JournalRange
import app.dazzit.player.data.ListeningSessionEntry
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.buildCalendarHeatmap
import app.dazzit.player.data.buildDailyTrendBars
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.data.computeRangeSummary
import app.dazzit.player.data.formatWrappedDuration
import app.dazzit.player.data.groupTimelineByDate
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.ShareStatCardExporter
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.MonoSmStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun JournalRangeSelector(
    selected: JournalRange,
    onSelect: (JournalRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        JournalRange.entries.forEach { range ->
            val isSelected = range == selected
            Surface(
                modifier = Modifier
                    .defaultMinSize(minWidth = 56.dp, minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(range) }
                    .testTag("journal_range_${range.name.lowercase()}"),
                shape = CircleShape,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = if (isSelected) {
                    androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                } else null,
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = range.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun JournalTimelineView(
    stats: ListeningStatsData,
    queue: List<LibraryTrack>,
    onSelectTrack: (LibraryTrack) -> Unit,
) {
    val grouped = remember(stats.playLog) { groupTimelineByDate(stats.playLog) }
    val queueById = remember(queue) { queue.associateBy { it.id } }

    if (grouped.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = "Your listening log is empty",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Tracks you play in Dazz It! are logged chronologically here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("journal_timeline_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        grouped.forEach { (dateIso, entries) ->
            item(key = "hdr_$dateIso") {
                val totalDayMs = stats.dailyMs[dateIso] ?: entries.sumOf { it.durationMs }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatFriendlyDate(dateIso),
                        style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "${entries.size} ${if (entries.size == 1) "play" else "plays"} · ${formatWrappedDuration(totalDayMs)}",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(
                items = entries,
                key = { e -> "${e.id}_${e.startedAtMs}_${e.hourOfDay}" },
            ) { entry ->
                TimelineEntryRow(
                    entry = entry,
                    matchingTrack = queueById[entry.id],
                    onSelectTrack = onSelectTrack,
                )
            }
        }
    }
}

@Composable
private fun TimelineEntryRow(
    entry: ListeningSessionEntry,
    matchingTrack: LibraryTrack?,
    onSelectTrack: (LibraryTrack) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.88f))
            .clickable(enabled = matchingTrack != null) { matchingTrack?.let(onSelectTrack) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StitchTrackArtwork(
            uri = matchingTrack?.uri,
            contentDescription = "${entry.title} artwork",
            maxDimPx = 336,
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${entry.artist} · ${entry.codecName} · ${formatHourShort(entry.hourOfDay)}",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            if (entry.durationMs > 0L) {
                Text(
                    text = formatWrappedDuration(entry.durationMs),
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (matchingTrack != null) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play ${entry.title}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun JournalHeatmapView(
    stats: ListeningStatsData,
) {
    val summary = remember(stats) { computeDazzWazzItSummary(stats) }
    val cells = remember(stats) { buildCalendarHeatmap(stats, weeks = 12) }
    val primary = MaterialTheme.colorScheme.primary
    val baseCell = MaterialTheme.colorScheme.surfaceContainerHighest

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("journal_heatmap_view"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Streak metric row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.90f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocalFireDepartment,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("STREAK", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    text = "${summary.currentStreakDays} ${if (summary.currentStreakDays == 1) "day" else "days"}",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.90f))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("LONGEST", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    text = "${summary.longestStreakDays} ${if (summary.longestStreakDays == 1) "day" else "days"}",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        // 12-Week Calendar Heatmap
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.90f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "12-Week Activity",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${summary.activeDaysCount} active days",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val weeks = cells.chunked(7)
                weeks.forEach { week ->
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        week.forEach { cell ->
                            val color = when (cell.intensity) {
                                0 -> baseCell
                                1 -> primary.copy(alpha = 0.28f)
                                2 -> primary.copy(alpha = 0.50f)
                                3 -> primary.copy(alpha = 0.76f)
                                else -> primary
                            }
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(color),
                            )
                        }
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("Less", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf(baseCell, primary.copy(alpha = 0.28f), primary.copy(alpha = 0.50f), primary.copy(alpha = 0.76f), primary).forEach { c ->
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(c),
                    )
                }
                Text("More", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // 24-Hour Listening Rhythm
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.90f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "24-Hour Rhythm · ${summary.peakHourLabel}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp),
            ) {
                val buckets = summary.hourlyPlays
                val maxBucket = (buckets.maxOrNull() ?: 0).coerceAtLeast(1)
                val step = size.width / 24f
                val barW = (step * 0.62f).coerceAtLeast(3f)
                buckets.take(24).forEachIndexed { hr, count ->
                    val ratio = if (count == 0) 0.08f else (count.toFloat() / maxBucket.toFloat()).coerceIn(0.18f, 1f)
                    val bh = size.height * ratio
                    drawRoundRect(
                        color = if (summary.peakHour == hr && count > 0) primary else baseCell,
                        topLeft = Offset(hr * step + (step - barW) / 2f, size.height - bh),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("12A", "6A", "12P", "6P", "11P").forEach { label ->
                    Text(label, style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun JournalTrendsView(
    stats: ListeningStatsData,
    range: JournalRange,
    onSelectRange: (JournalRange) -> Unit,
) {
    val summary = remember(stats, range) { computeRangeSummary(stats, range) }
    val bars = remember(stats, range) { buildDailyTrendBars(stats, range) }
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.surfaceContainerHighest

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("journal_trends_view"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        JournalRangeSelector(selected = range, onSelect = onSelectRange)

        // Hero range stats
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.90f))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("LISTENING TREND (${range.label})", style = MonoSmStyle, color = primary)
                    Text(
                        text = summary.formattedDuration,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Icon(
                    imageVector = Icons.Outlined.AutoGraph,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
            ) {
                val maxVal = (bars.maxOfOrNull { it.listenMs } ?: 0L).coerceAtLeast(1L)
                val count = bars.size.coerceAtLeast(1)
                val step = size.width / count
                val barW = (step * 0.62f).coerceAtLeast(3f)
                bars.forEachIndexed { idx, bar ->
                    val ratio = if (bar.listenMs <= 0L) 0.06f else (bar.listenMs.toFloat() / maxVal.toFloat()).coerceIn(0.14f, 1f)
                    val bh = size.height * ratio
                    drawRoundRect(
                        color = if (bar.listenMs > 0L) primary else muted,
                        topLeft = Offset(idx * step + (step - barW) / 2f, size.height - bh),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(bars.firstOrNull()?.label.orEmpty(), style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${summary.totalPlays} plays · ${summary.losslessPercent}% lossless", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(bars.lastOrNull()?.label.orEmpty(), style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Top artists breakdown
        if (summary.topArtists.isNotEmpty()) {
            val maxMs = summary.topArtists.maxOfOrNull { it.listenMs.coerceAtLeast(1L) } ?: 1L
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.90f))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Top Artists", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                summary.topArtists.forEachIndexed { idx, artist ->
                    val ratio = (artist.listenMs.toFloat() / maxMs.toFloat()).coerceIn(0.08f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${idx + 1}. ${artist.artist}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${artist.plays}p · ${formatWrappedDuration(artist.listenMs)}",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(muted),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .background(primary),
                            )
                        }
                    }
                }
            }
        }

        // Top tracks breakdown
        if (summary.topTracks.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.cardVeil(0.90f))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Top Tracks", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                summary.topTracks.forEachIndexed { idx, t ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${idx + 1}. ${t.title}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = t.artist,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = formatWrappedDuration(t.listenMs),
                            style = MonoSmStyle,
                            color = primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun JournalStatCardView(
    totals: app.dazzit.player.share.PressingStats?,
    stats: ListeningStatsData,
    range: JournalRange,
    onSelectRange: (JournalRange) -> Unit,
    onFallbackShareText: () -> Unit,
    face: CardFace,
    onFace: (CardFace) -> Unit,
    pressing: ListeningPressing?,
    showNames: Boolean,
    onNames: (Boolean) -> Unit,
    onShareSide: () -> Unit,
) {
    val context = LocalContext.current
    val previewBitmap: Bitmap = remember(stats, range, face, pressing) {
        pressing?.render(face) ?: ShareStatCardExporter.renderCardBitmap(stats, range)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .testTag("journal_card_view"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        JournalRangeSelector(selected = range, onSelect = onSelectRange)

        Text("Listening Pressing", style = MaterialTheme.typography.titleMedium)
        app.dazzit.player.ui.hig.HigSegmentedControl(
            options = listOf("Card", "Front", "Back"),
            selectedIndex = face.ordinal,
            onSelect = { onFace(CardFace.entries[it]) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (pressing != null) {
            if (pressing.empty) Text("No listening history for this period.")
            if (face == CardFace.BACK && !pressing.empty) {
                app.dazzit.player.ui.hig.HigToggleRow(
                    title = "Include names",
                    subtitle = "Show track and artist names on the shared back cover.",
                    checked = showNames,
                    onCheckedChange = onNames,
                )
            }
        }
        Image(
            bitmap = previewBitmap.asImageBitmap(),
            contentDescription = when {
                pressing == null -> "Listening card for ${range.label}"
                face == CardFace.FRONT -> "Side A, ${pressing.edition}, ${pressing.duration}"
                else -> "Side B, tracks ${pressing.tracks.joinToString()}, artists ${pressing.artists.joinToString()}, top format ${pressing.format}"
            },
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(if (pressing == null) 1080f / 1350f else 1f)
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(20.dp)),
        )

        if (pressing != null) {
            app.dazzit.player.ui.hig.HigButton(
                text = if (face == CardFace.FRONT) "Share front" else "Share back",
                onClick = onShareSide,
                modifier = Modifier.fillMaxWidth().testTag("pressing_share"),
            )
            if (totals != null) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "Preview totals QR",
                    onClick = { app.dazzit.player.share.DazzMeHub.previewStats(totals) },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth().testTag("pressing_totals"),
                )
            }
        } else Button(
            onClick = {
                val ok = ShareStatCardExporter.exportAndShareCard(context, stats, range)
                if (!ok) onFallbackShareText()
            },
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .testTag("journal_share_png_button"),
        ) {
            Icon(
                imageVector = Icons.Outlined.Share,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text("Share PNG Card (${range.label})")
        }
    }
}

private fun formatFriendlyDate(dateIso: String): String {
    val parsed = runCatching { LocalDate.parse(dateIso.take(10)) }.getOrNull() ?: return dateIso
    val today = LocalDate.now()
    return when (parsed) {
        today -> "TODAY"
        today.minusDays(1) -> "YESTERDAY"
        else -> parsed.format(DateTimeFormatter.ofPattern("MMM d, yyyy")).uppercase()
    }
}

private fun formatHourShort(hour: Int): String {
    val h = hour.coerceIn(0, 23)
    val amPm = if (h < 12) "a" else "p"
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "$h12$amPm"
}
