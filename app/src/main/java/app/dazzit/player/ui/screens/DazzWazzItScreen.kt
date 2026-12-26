package app.dazzit.player.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import app.dazzit.player.ui.hig.pageDepth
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
    LEADERBOARD("Ranking"),
}

@Composable
fun DazzWazzItScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onAddFiles: () -> Unit,
) {
    val statsData = uiState.listeningStatsData
    val leaderboardContext = LocalContext.current
    var competitors by remember {
        mutableStateOf(RecapLeaderboardStore.loadCompetitors(leaderboardContext))
    }
    var leaderboardMetric by remember { mutableStateOf(LeaderboardMetric.MINUTES) }
    val visibleTabs = remember(competitors.size) {
        if (competitors.isNotEmpty()) JournalTab.entries
        else JournalTab.entries.filter { it != JournalTab.LEADERBOARD }
    }
    var activeTab by remember { mutableStateOf(JournalTab.STORIES) }
    if (activeTab == JournalTab.LEADERBOARD && competitors.isEmpty()) {
        activeTab = JournalTab.STORIES
    }
    var selectedRange by remember { mutableStateOf(JournalRange.DAYS_30) }
    var compareAllTime by remember { mutableStateOf(true) }
    val summary = remember(uiState.dazzWazzItSummary, statsData, compareAllTime) {
        if (compareAllTime) uiState.dazzWazzItSummary
        else computeRangeSummary(statsData, JournalRange.DAYS_30)
    }
    val slideCount = 10
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { slideCount })
    val scope = rememberCoroutineScope()
    val motion = LocalDazzitMotion.current
    val context = LocalContext.current
    val rootView = LocalView.current
    val isObbyShell = LocalAppUiShell.current == AppUiShell.OBBY
    val baseBg = if (isObbyShell) Color.Black else MaterialTheme.colorScheme.surface
    val topTrackStat = summary.topTracks.firstOrNull()
    val correlatedTopTrack = remember(topTrackStat, uiState.queue) {
        if (topTrackStat == null) null
        else uiState.queue.firstOrNull { it.id == topTrackStat.id }
            ?: uiState.queue.firstOrNull {
                it.title.equals(topTrackStat.title, ignoreCase = true) &&
                    it.artist.equals(topTrackStat.artist, ignoreCase = true)
            }
    }
    // Always correlate the animated hero cover to the track featured on the active slide
    val activeTrack = when {
        activeTab == JournalTab.STORIES && pagerState.currentPage in listOf(2, 7) -> correlatedTopTrack
        else -> uiState.activeTrack ?: correlatedTopTrack ?: uiState.queue.firstOrNull()
    }
    val localCanvasUri = remember(activeTrack?.id, uiState.settings.trackArtworkVideoEnabled) {
        if (uiState.settings.trackArtworkVideoEnabled && activeTrack != null) {
            AnimatedArtworkResolver.getLocalCanvasUri(context, activeTrack.id)?.toString()
        } else null
    }
    val heroVideoUrl = localCanvasUri ?: if (uiState.settings.trackArtworkVideoEnabled) uiState.activeSpotifyCanvasUrl else null

    // Track-responsive ambient hero animation (slow breathing scale + gentle diagonal drift)
    val heroTransition = rememberInfiniteTransition(label = "dazzWazzHero")
    val heroScale by if (motion.enabled) {
        heroTransition.animateFloat(
            initialValue = 1.02f,
            targetValue = 1.11f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 9000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dazzWazzHeroScale",
        )
    } else {
        remember { mutableStateOf(1.02f) }
    }
    val heroPanX by if (motion.enabled) {
        heroTransition.animateFloat(
            initialValue = -14f,
            targetValue = 14f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 12000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dazzWazzHeroPanX",
        )
    } else {
        remember { mutableStateOf(0f) }
    }
    val heroPanY by if (motion.enabled) {
        heroTransition.animateFloat(
            initialValue = -10f,
            targetValue = 10f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 10500, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dazzWazzHeroPanY",
        )
    } else {
        remember { mutableStateOf(0f) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBg)
            .testTag("dazz_wazz_it_screen"),
    ) {
        StitchTrackArtwork(
            uri = activeTrack?.uri,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = heroScale
                    scaleY = heroScale
                    translationX = heroPanX
                    translationY = heroPanY
                },
        )

        if (uiState.settings.trackArtworkVideoEnabled && heroVideoUrl != null) {
            SpotifyCanvasBackdrop(
                canvasUrl = heroVideoUrl,
                isPlaying = uiState.isPlaying,
                opacity = uiState.settings.spotifyCanvasOpacity,
                enabled = true,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to baseBg.copy(alpha = if (isObbyShell) 0.62f else 0.72f),
                        0.45f to baseBg.copy(alpha = if (isObbyShell) 0.84f else 0.88f),
                        1.0f to baseBg,
                    ),
                ),
        )

        if (!isObbyShell) {
            XmbSilkWaveBackdrop(
                modifier = Modifier.fillMaxSize(),
                alpha = 0.34f,
            )
        }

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
                            text = "Dazz Wazzit!",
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
                            onClick = {
                                runCatching {
                                    val bmp = rootView.drawToBitmap()
                                    val ok = ShareStatCardExporter.savePageBitmapToGallery(
                                        context,
                                        bmp,
                                        "${activeTab.name}_${pagerState.currentPage + 1}",
                                    )
                                    Toast.makeText(
                                        context,
                                        if (ok) "Saved to Pictures/DazzIt" else "Could not save image",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.testTag("dazz_wazz_it_save_image"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = "Save page image",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        IconButton(
                            onClick = {
                                runCatching {
                                    val bmp = rootView.drawToBitmap()
                                    ShareStatCardExporter.sharePageBitmap(
                                        context,
                                        bmp,
                                        "${activeTab.name}_${pagerState.currentPage + 1}",
                                    )
                                }.onFailure { onShare() }
                            },
                            modifier = Modifier.testTag("dazz_wazz_it_share"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "Share page screenshot",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                // Apple-style draggable segmented mode switcher
                HigSegmentedControl(
                    options = visibleTabs.map { it.label },
                    selectedIndex = visibleTabs.indexOf(activeTab).coerceAtLeast(0),
                    onSelect = { idx -> activeTab = visibleTabs[idx.coerceIn(visibleTabs.indices)] },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dazz_wazz_it_tab_control"),
                )
                if (activeTab == JournalTab.STORIES) {
                    HigSegmentedControl(
                        options = listOf("All-Time", "Last 30 Days"),
                        selectedIndex = if (compareAllTime) 0 else 1,
                        onSelect = { idx -> compareAllTime = idx == 0 },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("dazz_wazz_it_range_compare"),
                    )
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
                        androidx.compose.foundation.layout.Box(Modifier.pageDepth(pagerState, page)) {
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
                                3 -> AudioDnaStoryCard(summary = summary)
                                4 -> DiscoveryLoyaltyStoryCard(summary = summary)
                                5 -> ListeningRhythmStoryCard(summary = summary)
                                6 -> TasteEraStoryCard(summary = summary, queue = uiState.queue)
                                7 -> TopGenresStoryCard(queue = uiState.queue)
                                8 -> MonthlyArtistSprintStoryCard(summary = summary)
                                else -> CollectorsCardStorySlide(
                                    summary = summary,
                                    topTrackStat = topTrackStat,
                                    topTrack = correlatedTopTrack,
                                    onShare = onShare,
                                )
                            }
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
                    JournalTab.LEADERBOARD -> {
                        val selfEntry = remember(summary, leaderboardContext) {
                            RecapLeaderboardEntry(
                                handle = RecapLeaderboardStore.loadSelfHandle(leaderboardContext),
                                totalMinutes = summary.totalMinutes,
                                streakDays = summary.currentStreakDays,
                                losslessPct = summary.losslessPercent,
                                topArtist = summary.topArtists.firstOrNull()?.artist ?: "—",
                                topTrack = summary.topTracks.firstOrNull()?.title ?: "—",
                                isSelf = true,
                            )
                        }
                        DazzWazzitLeaderboardTab(
                            selfEntry = selfEntry,
                            competitors = competitors,
                            metric = leaderboardMetric,
                            onSelectMetric = { leaderboardMetric = it },
                            onRemoveCompetitor = { handle ->
                                RecapLeaderboardStore.removeCompetitor(leaderboardContext, handle)
                                competitors = RecapLeaderboardStore.loadCompetitors(leaderboardContext)
                            },
                            onShareSelfCode = {
                                val code = RecapLeaderboardCode.encode(selfEntry)
                                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_SUBJECT, "Dazz It! Friend Ranking Code")
                                    putExtra(android.content.Intent.EXTRA_TEXT, code)
                                }
                                leaderboardContext.startActivity(
                                    android.content.Intent.createChooser(intent, "Share Dazz Ranking Code"),
                                )
                            },
                        )
                    }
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

/**
 * Slide 5 (Apple Music Replay inspired): Discovery vs Loyalty balance.
 */
@Composable
private fun DiscoveryLoyaltyStoryCard(summary: DazzWazzItSummary) {
    val totalPlays = summary.totalPlays.coerceAtLeast(1)
    val discoveryRatio = (summary.uniqueTracksCount.toFloat() / totalPlays.toFloat()).coerceIn(0f, 1f)
    val loyaltyRatio = (1f - discoveryRatio).coerceIn(0f, 1f)
    val archetype = when {
        discoveryRatio >= 0.72f -> "Deep Explorer"
        discoveryRatio >= 0.42f -> "Balanced Curator"
        else -> "True Loyalist"
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("DISCOVERY VS LOYALTY", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
        Text(
            text = archetype,
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "${summary.uniqueArtistsCount} artists and ${summary.uniqueTracksCount} unique tracks across ${summary.totalPlays} plays.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Discovery", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text("${(discoveryRatio * 100).toInt()}%", style = MonoMdStyle, color = MaterialTheme.colorScheme.primary)
                }
                HigProgressBar(progress = discoveryRatio, height = 8.dp, tone = HigProgressTone.Accent)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Repeat Loyalty", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text("${(loyaltyRatio * 100).toInt()}%", style = MonoMdStyle, color = Color(0xFF30D158))
                }
                HigProgressBar(progress = loyaltyRatio, height = 8.dp, tone = HigProgressTone.Success)
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RecapMetricPill(label = "ARTISTS", value = "${summary.uniqueArtistsCount}", modifier = Modifier.weight(1f))
            RecapMetricPill(label = "ACTIVE DAYS", value = "${summary.activeDaysCount}", modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Slide 6 (Spotify Wrapped inspired): 24-hour rhythm, persona & streak card.
 */
@Composable
private fun ListeningRhythmStoryCard(summary: DazzWazzItSummary) {
    val peak = (summary.hourlyPlays.maxOrNull() ?: 1).coerceAtLeast(1)
    val badge = when (summary.peakHour) {
        in 0..5 -> "Midnight Audiophile"
        in 6..11 -> "Morning Ritualist"
        in 12..17 -> "Daytime Focuser"
        in 18..23 -> "Evening Listener"
        else -> summary.listenerPersona
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("LISTENING RHYTHM", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
        Text(
            text = badge,
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Peak window: ${summary.peakHourLabel}. Keep the momentum going.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // 24-hour mini capsule histogram
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            summary.hourlyPlays.forEachIndexed { hour, count ->
                val frac = (count.toFloat() / peak.toFloat()).coerceIn(0.08f, 1f)
                val isPeak = summary.peakHour == hour
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(frac)
                        .clip(CircleShape)
                        .background(
                            if (isPeak) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        ),
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RecapMetricPill(label = "STREAK", value = "${summary.currentStreakDays}d", modifier = Modifier.weight(1f))
            RecapMetricPill(label = "BEST STREAK", value = "${summary.longestStreakDays}d", modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Slide 7 (Spotify Wrapped Listening Age inspired): Catalog breadth & era snapshot.
 */
@Composable
private fun TasteEraStoryCard(summary: DazzWazzItSummary, queue: List<LibraryTrack>) {
    val hiResCount = queue.count { it.format.sampleRate >= 88200 || it.format.bitDepth > 16 }
    val hiResShare = if (queue.isNotEmpty()) ((hiResCount * 100f) / queue.size).toInt() else 0
    val persona = summary.listenerPersona.ifBlank { "Studio Explorer" }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("SONIC ARCHETYPE", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
        Text(
            text = persona,
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Peak chain format: ${summary.peakFormatLabel} • Top codec: ${summary.topCodec ?: "—"}.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Lossless Purity", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                Text("${summary.losslessPercent}%", style = MonoMdStyle, color = Color(0xFF30D158))
            }
            HigProgressBar(
                progress = (summary.losslessPercent / 100f).coerceIn(0f, 1f),
                height = 8.dp,
                tone = when {
                    summary.losslessPercent >= 75 -> HigProgressTone.Success
                    summary.losslessPercent >= 35 -> HigProgressTone.Warning
                    else -> HigProgressTone.Critical
                },
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Hi-Res Library Share", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                Text("$hiResShare%", style = MonoMdStyle, color = MaterialTheme.colorScheme.primary)
            }
            HigProgressBar(
                progress = (hiResShare / 100f).coerceIn(0f, 1f),
                height = 8.dp,
                tone = HigProgressTone.Accent,
            )
        }
    }
}

/**
 * Slide 8: Top Genres breakdown with animated capsule bars.
 */
@Composable
private fun TopGenresStoryCard(queue: List<LibraryTrack>) {
    val genreCounts = remember(queue) {
        queue.map { track -> track.codec.name }
            .groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
            .take(6)
    }
    val maxCount = (genreCounts.firstOrNull()?.value ?: 1).coerceAtLeast(1)
    val tones = listOf(
        HigProgressTone.Accent,
        HigProgressTone.Success,
        HigProgressTone.Warning,
        HigProgressTone.Accent,
        HigProgressTone.Success,
        HigProgressTone.Warning,
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("TOP FORMATS", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
        Text(
            text = genreCounts.firstOrNull()?.key ?: "Build your library",
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (genreCounts.isEmpty()) {
            EmptyStoryNotice("Add tracks to your library to unlock your format breakdown.")
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                genreCounts.forEachIndexed { idx, (genre, count) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(genre, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text("$count tracks", style = MonoSmStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HigProgressBar(
                            progress = (count.toFloat() / maxCount.toFloat()).coerceIn(0.08f, 1f),
                            height = 7.dp,
                            tone = tones[idx % tones.size],
                        )
                    }
                }
            }
        }
    }
}

/**
 * Slide 9 (Spotify Wrapped inspired): Top Artist Sprint ranking bars.
 */
@Composable
private fun MonthlyArtistSprintStoryCard(summary: DazzWazzItSummary) {
    val artists = summary.topArtists.take(5)
    val maxPlays = (artists.firstOrNull()?.plays ?: 1).coerceAtLeast(1)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("ARTIST SPRINT", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
        Text(
            text = artists.firstOrNull()?.artist ?: "No plays yet",
            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "How your top artists stacked up across this window.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (artists.isEmpty()) {
            EmptyStoryNotice("Play a few tracks to see your artist leaderboard.")
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                artists.forEachIndexed { idx, entry ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = "#${idx + 1}  ${entry.artist}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text("${entry.plays} plays", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
                        }
                        HigProgressBar(
                            progress = (entry.plays.toFloat() / maxPlays.toFloat()).coerceIn(0.08f, 1f),
                            height = 7.dp,
                            tone = if (idx == 0) HigProgressTone.Success else HigProgressTone.Accent,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Slide 10: Collector's dark obsidian recap card ready to share.
 */
@Composable
private fun CollectorsCardStorySlide(
    summary: DazzWazzItSummary,
    topTrackStat: app.dazzit.player.data.TrackStatSummary?,
    topTrack: LibraryTrack?,
    onShare: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("COLLECTOR'S RECAP CARD", style = MonoSmStyle, color = MaterialTheme.colorScheme.primary)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF141418),
                            Color(0xFF0A0A0D),
                        ),
                    ),
                )
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(26.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StitchTrackArtwork(
                    uri = topTrack?.uri,
                    contentDescription = "Top track artwork",
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(16.dp)),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "TOP PLAYED TRACK",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = topTrackStat?.title ?: topTrack?.title ?: "No plays yet",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Always pair title and artist from the exact same track record
                    Text(
                        text = topTrackStat?.artist ?: topTrack?.artist ?: "Start listening",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RecapMetricPill(label = "TIME", value = summary.formattedDuration, modifier = Modifier.weight(1f))
                RecapMetricPill(label = "LOSSLESS", value = "${summary.losslessPercent}%", modifier = Modifier.weight(1f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RecapMetricPill(label = "PLAYS", value = "${summary.totalPlays}", modifier = Modifier.weight(1f))
                RecapMetricPill(label = "PEAK", value = summary.peakFormatLabel, modifier = Modifier.weight(1f))
            }
        }
        Surface(
            onClick = onShare,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .fillMaxWidth(),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 12.dp)) {
                Text(
                    text = "Share Recap Card",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}
