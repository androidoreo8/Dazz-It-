package app.dazzit.player.ui.screens

import androidx.compose.animation.core.animateFloatAsState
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
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.SuseFontFamily
import kotlinx.coroutines.launch

private enum class JournalTab(val label: String) {
    STORIES("Stories"),
    TIMELINE("Timeline"),
    HEATMAP("Heatmap"),
    TRENDS("Trends"),
    CARD("Card"),
}

@Composable
fun DazzWazzItScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onAddFiles: () -> Unit,
) {
    val summary = uiState.dazzWazzItSummary
    val statsData = uiState.listeningStatsData
    var activeTab by remember { mutableStateOf(JournalTab.STORIES) }
    var selectedRange by remember { mutableStateOf(JournalRange.DAYS_30) }
    val slideCount = 4
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { slideCount })
    val scope = rememberCoroutineScope()
    val motion = LocalDazzitMotion.current
    val activeTrack = uiState.activeTrack ?: uiState.queue.firstOrNull()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .testTag("dazz_wazz_it_screen"),
    ) {
        StitchTrackArtwork(
            uri = activeTrack?.uri,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        0.45f to MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        1.0f to MaterialTheme.colorScheme.surface,
                    ),
                ),
        )

        XmbSilkWaveBackdrop(
            modifier = Modifier.fillMaxSize(),
            alpha = 0.34f,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.Center)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top story bars + controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (activeTab == JournalTab.STORIES) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        repeat(slideCount) { idx ->
                            val fraction by animateFloatAsState(
                                targetValue = when {
                                    idx < pagerState.currentPage -> 1f
                                    idx == pagerState.currentPage -> 1f
                                    else -> 0.25f
                                },
                                animationSpec = motion.tweenSpec(260),
                                label = "storyBar_$idx",
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(3.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                    .clickable {
                                        scope.launch {
                                            if (motion.enabled) pagerState.animateScrollToPage(idx)
                                            else pagerState.scrollToPage(idx)
                                        }
                                    },
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fraction)
                                        .fillMaxHeight()
                                        .background(
                                            if (idx <= pagerState.currentPage) MaterialTheme.colorScheme.primary
                                            else Color.Transparent,
                                        ),
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("dazz_wazz_it_close"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close recap",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "Dazz Wazz It!",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                    CircleShape,
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = if (uiState.settings.mergeListeningStats) "MERGED" else "LOCAL",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(
                            onClick = onShare,
                            modifier = Modifier.testTag("dazz_wazz_it_share"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "Share recap",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                // Tempo-inspired journal mode switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    JournalTab.entries.forEach { tab ->
                        val isSelected = tab == activeTab
                        Surface(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(CircleShape)
                                .clickable { activeTab = tab }
                                .testTag("dazz_wazz_it_tab_${tab.name.lowercase()}"),
                            shape = CircleShape,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
                            },
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeTab) {
                    JournalTab.STORIES -> HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        flingBehavior = PagerDefaults.flingBehavior(
                            state = pagerState,
                            snapPositionalThreshold = 0.25f,
                            snapAnimationSpec = motion.springSpec(
                                dampingRatio = 0.88f,
                                baseStiffness = 380f,
                            ),
                        ),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("dazz_wazz_it_pager"),
                    ) { page ->
                        when (page) {
                            0 -> OverviewStoryCard(
                                summary = summary,
                                mergedEnabled = uiState.settings.mergeListeningStats,
                                onNextSlide = {
                                    scope.launch {
                                        if (motion.enabled) pagerState.animateScrollToPage(1)
                                        else pagerState.scrollToPage(1)
                                    }
                                },
                                onAddFiles = onAddFiles,
                            )
                            1 -> TopArtistsStoryCard(summary = summary)
                            2 -> TopTracksStoryCard(
                                summary = summary,
                                queue = uiState.queue,
                                onSelectTrack = onSelectTrack,
                            )
                            else -> AudioDnaStoryCard(summary = summary)
                        }
                    }
                    JournalTab.TIMELINE -> JournalTimelineView(
                        stats = statsData,
                        queue = uiState.queue,
                        onSelectTrack = onSelectTrack,
                    )
                    JournalTab.HEATMAP -> JournalHeatmapView(stats = statsData)
                    JournalTab.TRENDS -> JournalTrendsView(
                        stats = statsData,
                        range = selectedRange,
                        onSelectRange = { selectedRange = it },
                    )
                    JournalTab.CARD -> JournalStatCardView(
                        stats = statsData,
                        range = selectedRange,
                        onSelectRange = { selectedRange = it },
                        onFallbackShareText = onShare,
                    )
                }
            }

            // Bottom slide footer (only on Stories mode)
            if (activeTab == JournalTab.STORIES) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / $slideCount",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable {
                                if (pagerState.currentPage < slideCount - 1) {
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                } else {
                                    activeTab = JournalTab.CARD
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                            .testTag("dazz_wazz_it_next"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = if (pagerState.currentPage < slideCount - 1) "Next" else "Stat Card",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Icon(
                            imageVector = if (pagerState.currentPage < slideCount - 1) {
                                Icons.AutoMirrored.Outlined.ArrowForward
                            } else {
                                Icons.Outlined.Share
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewStoryCard(
    summary: DazzWazzItSummary,
    mergedEnabled: Boolean,
    onNextSlide: () -> Unit,
    onAddFiles: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            text = "26",
            fontFamily = SuseFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 112.sp,
            lineHeight = 92.sp,
            letterSpacing = (-3).sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = summary.listenerPersona.uppercase(),
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = if (summary.totalPlays > 0) summary.formattedDuration else "Ready to Listen",
                fontFamily = SuseFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 48.sp,
                lineHeight = 52.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (summary.totalPlays > 0) {
                    "Total listening time"
                } else {
                    "Play local tracks to start."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RecapMetricPill(
                label = "DAYS",
                value = "${summary.activeDaysCount}",
                modifier = Modifier.weight(1f),
            )
            RecapMetricPill(
                label = "TRACKS",
                value = "${summary.uniqueTracksCount}",
                modifier = Modifier.weight(1f),
            )
            RecapMetricPill(
                label = "ARTISTS",
                value = "${summary.uniqueArtistsCount}",
                modifier = Modifier.weight(1f),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f))
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    RoundedCornerShape(16.dp),
                )
                .padding(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (mergedEnabled) "Merged Recap Mode" else "Local Recap Mode",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = if (mergedEnabled) {
                        "Local and streamed"
                    } else {
                        "Local only"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (summary.totalPlays == 0) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = onAddFiles)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Open Audio Files",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Swipe for artists",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clickable(onClick = onNextSlide),
            )
        }
    }
}

@Composable
private fun TopArtistsStoryCard(summary: DazzWazzItSummary) {
    val maxMs = summary.topArtists.maxOfOrNull { it.listenMs.coerceAtLeast(1L) } ?: 1L
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("TOP ARTISTS", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            Text(
                text = summary.topArtists.firstOrNull()?.artist ?: "No Artist Plays Yet",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${summary.uniqueArtistsCount} unique ${if (summary.uniqueArtistsCount == 1) "artist" else "artists"} heard",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (summary.topArtists.isEmpty()) {
            EmptyStoryNotice("Play a few local tracks to rank your top artists.")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                summary.topArtists.forEachIndexed { idx, artist ->
                    val ratio = (artist.listenMs.toFloat() / maxMs.toFloat()).coerceIn(0.08f, 1f)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (idx == 0) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
                                else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                            )
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = "#${idx + 1}",
                                style = MonoMdStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = artist.artist,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = formatWrappedDuration(artist.listenMs),
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(ratio)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopTracksStoryCard(
    summary: DazzWazzItSummary,
    queue: List<LibraryTrack>,
    onSelectTrack: (LibraryTrack) -> Unit,
) {
    val lead = summary.topTracks.firstOrNull()
    val leadLibrary = lead?.let { t -> queue.firstOrNull { it.id == t.id } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("TOP TRACKS", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            Text(
                text = lead?.title ?: "No Track Plays Yet",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.topAlbum != null) {
                Text(
                    text = "Top album · ${summary.topAlbum}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (summary.topTracks.isEmpty()) {
            EmptyStoryNotice("Your most replayed local songs will appear here.")
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                summary.topTracks.forEachIndexed { idx, stat ->
                    val matchingTrack = if (idx == 0) leadLibrary else queue.firstOrNull { it.id == stat.id }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (idx == 0) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
                                else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f),
                            )
                            .clickable(enabled = matchingTrack != null) {
                                matchingTrack?.let(onSelectTrack)
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "${idx + 1}",
                            style = MonoMdStyle,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(18.dp),
                        )
                        StitchTrackArtwork(
                            uri = matchingTrack?.uri,
                            contentDescription = "${stat.title} artwork",
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stat.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${stat.artist} · ${formatWrappedDuration(stat.listenMs)}",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (matchingTrack != null) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "Play ${stat.title}",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioDnaStoryCard(summary: DazzWazzItSummary) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedBar = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("AUDIO DNA", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
            Text(
                text = "${summary.losslessPercent}% Lossless",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Peak format ${summary.peakFormatLabel}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RecapMetricPill(
                label = "TOP CODEC",
                value = summary.topCodec ?: "—",
                modifier = Modifier.weight(1f),
            )
            RecapMetricPill(
                label = "PEAK HOUR",
                value = summary.peakHourLabel.substringBefore(" · "),
                modifier = Modifier.weight(1f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f))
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
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Listening Clock · ${summary.peakHourLabel}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp),
            ) {
                val buckets = summary.hourlyPlays
                val maxBucket = (buckets.maxOrNull() ?: 0).coerceAtLeast(1)
                val barCount = 24
                val step = size.width / barCount
                val barW = (step * 0.62f).coerceAtLeast(3f)
                buckets.take(barCount).forEachIndexed { hr, count ->
                    val ratio = if (count == 0) 0.08f else (count.toFloat() / maxBucket.toFloat()).coerceIn(0.18f, 1f)
                    val h = size.height * ratio
                    val x = hr * step + (step - barW) / 2f
                    val y = size.height - h
                    drawRoundRect(
                        color = if (summary.peakHour == hr && count > 0) primaryColor else mutedBar,
                        topLeft = Offset(x, y),
                        size = Size(barW, h),
                        cornerRadius = CornerRadius(barW / 2f, barW / 2f),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("12A", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("6A", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("12P", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("6P", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("11P", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary.listenerPersona,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Formats and play times",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RecapMetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
            .border(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EmptyStoryNotice(message: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.85f))
            .padding(16.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
