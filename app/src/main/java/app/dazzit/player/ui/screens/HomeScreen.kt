package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ManageSearch
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.core.smart.SmartPlaylist
import app.dazzit.player.data.LibraryScanDepth
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchMiniplayerCard
import app.dazzit.player.ui.components.StitchMiniplayerReopenPill
import app.dazzit.player.ui.components.StitchPrimaryNavBar
import app.dazzit.player.ui.components.StitchPrimaryNavRail
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.TrackActionsSheet
import app.dazzit.player.ui.components.XmbSilkWaveBackdrop
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.SuseFontFamily
import app.dazzit.player.ui.theme.applePressScale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    uiState: DazzitUiState,
    onOpenNowPlaying: () -> Unit,
    onOpenDazzWazzIt: () -> Unit,
    onNavigateTab: (PrimaryNavTab) -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onAddFiles: () -> Unit,
    onAddFolder: (LibraryScanDepth) -> Unit = {},
    onScanLibrary: (LibraryScanDepth) -> Unit = {},
    onScanAllStorage: (LibraryScanDepth) -> Unit = {},
    onRemoveFolder: (String) -> Unit = {},
    onShareDazzWazzIt: () -> Unit,
    onEnableMergeStats: () -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayPlaylist: (SmartPlaylist) -> Unit = {},
    onStartSmartDj: (List<LibraryTrack>) -> Unit = {},
    onDismissMiniplayer: () -> Unit = {},
    onRestoreMiniplayer: () -> Unit = {},
    onPlayNext: (LibraryTrack) -> Unit = {},
    onEnqueueTrack: (LibraryTrack) -> Unit = {},
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit = { _, _ -> },
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit = { _, _ -> },
    onRemoveTrackFromLibrary: (LibraryTrack) -> Unit = {},
    onNavigateEq: () -> Unit = {},
    onNavigateProbe: () -> Unit = {},
) {
    val activeOrFirst = uiState.activeTrack ?: uiState.queue.firstOrNull()
    val losslessCount = uiState.queue.count { it.codec.isLossless() }
    val totalDurationMs = uiState.queue.sumOf { it.durationMs }
    val summary = uiState.dazzWazzItSummary
    val mergeStats = uiState.settings.mergeListeningStats
    val playlists = uiState.homePlaylists.take(3)
    val separatedYtCard = !mergeStats
    val playlistStartPage = if (separatedYtCard) 2 else 1
    val pageCount = playlistStartPage + playlists.size
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
    val motion = LocalDazzitMotion.current
    val adaptive = LocalDazzitAdaptive.current
    val hPad = adaptive.horizontalPadding
    val heroMinHeight = adaptive.homeHeroMinHeight
    val recentSize = adaptive.homeRecentCardSize
    var showYtInfoDialog by remember { mutableStateOf(false) }
    var showImportSheet by remember { mutableStateOf(false) }
    var actionTargetTrack by remember { mutableStateOf<LibraryTrack?>(null) }
    var showInfoForTrack by remember { mutableStateOf<LibraryTrack?>(null) }

    val statsByTrackId = remember(summary.topTracks) {
        summary.topTracks.associateBy { it.id }
    }
    val mostPlayedTracks = remember(uiState.queue, statsByTrackId) {
        uiState.queue
            .sortedByDescending { track ->
                val stat = statsByTrackId[track.id]
                (stat?.listenMs ?: 0L) * 1000L + (stat?.plays ?: 0)
            }
            .take(5)
    }

    val heroPagerBlock: @Composable (Modifier) -> Unit = { boxMod ->
        Box(modifier = boxMod) {
            HorizontalPager(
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
                    .fillMaxWidth()
                    .testTag("home_hero_pager"),
            ) { page ->
                val pageOffset = abs(
                    (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                ).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            if (motion.enabled) {
                                val s = 1f - pageOffset * 0.045f
                                scaleX = s
                                scaleY = s
                                alpha = 1f - pageOffset * 0.25f
                            }
                        },
                ) {
                    when {
                        page == 0 -> {
                            val heroSubtitle = if (summary.totalPlays > 0) {
                                val scopeLabel = if (mergeStats) "Merged" else "Local"
                                "$scopeLabel · ${summary.formattedDuration} · ${summary.totalPlays} plays · ${summary.losslessPercent}% lossless"
                            } else {
                                "$losslessCount lossless ${if (losslessCount == 1) "track" else "tracks"} · ${formatDurationMs(totalDurationMs)} queued"
                            }
                            SeamlessHeroCard(
                                artworkUri = activeOrFirst?.uri,
                                artworkContentDescription = "Dazz Wazz It! artwork",
                                watermark = "26",
                                title = "Dazz Wazz It!",
                                subtitle = heroSubtitle,
                                primaryLabel = "View",
                                primaryIcon = Icons.AutoMirrored.Outlined.ArrowForward,
                                primaryTag = "home_view_button",
                                onPrimaryClick = onOpenDazzWazzIt,
                                secondaryLabel = "Share",
                                secondaryIcon = null,
                                secondaryTag = "home_share_button",
                                onSecondaryClick = onShareDazzWazzIt,
                                minHeight = heroMinHeight,
                                horizontalPad = hPad,
                                compact = adaptive.isTinyScreen || adaptive.useSplitLandscapeLayout,
                            )
                        }
                        separatedYtCard && page == 1 -> {
                            SeamlessHeroCard(
                                artworkUri = null,
                                artworkContentDescription = "YouTube Music Recap card",
                                watermark = "YT",
                                title = "YouTube Music Recap",
                                subtitle = "Untouched stream · Not provided by public YouTube API",
                                primaryLabel = "Merge Stats",
                                primaryIcon = Icons.AutoMirrored.Outlined.CompareArrows,
                                primaryTag = "home_yt_merge_button",
                                onPrimaryClick = onEnableMergeStats,
                                secondaryLabel = "Details",
                                secondaryIcon = Icons.Outlined.Info,
                                secondaryTag = "home_yt_details_button",
                                onSecondaryClick = { showYtInfoDialog = true },
                                minHeight = heroMinHeight,
                                horizontalPad = hPad,
                                compact = adaptive.isTinyScreen || adaptive.useSplitLandscapeLayout,
                            )
                        }
                        else -> {
                            val playlist = playlists[page - playlistStartPage]
                            SeamlessHeroCard(
                                artworkUri = playlist.tracks.firstOrNull()?.uri,
                                artworkContentDescription = "${playlist.title} cover artwork",
                                watermark = playlist.watermark,
                                title = playlist.title,
                                subtitle = playlist.subtitle,
                                primaryLabel = "Play",
                                primaryIcon = Icons.Filled.PlayArrow,
                                primaryTag = "home_playlist_play_${playlist.id}",
                                onPrimaryClick = { onPlayPlaylist(playlist) },
                                secondaryLabel = "Smart DJ",
                                secondaryIcon = Icons.Outlined.AutoAwesome,
                                secondaryTag = "home_playlist_smart_dj_${playlist.id}",
                                onSecondaryClick = { onStartSmartDj(playlist.tracks) },
                                minHeight = heroMinHeight,
                                horizontalPad = hPad,
                                compact = adaptive.isTinyScreen || adaptive.useSplitLandscapeLayout,
                            )
                        }
                    }
                }
            }

            if (pageCount > 1) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = hPad, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(pageCount) { idx ->
                        val isCurrent = pagerState.currentPage == idx
                        val dotWidth by animateDpAsState(
                            targetValue = if (isCurrent) 16.dp else 5.dp,
                            animationSpec = motion.tweenSpec(260),
                            label = "heroDotWidth",
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (isCurrent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                            },
                            animationSpec = motion.tweenSpec(220),
                            label = "heroDotColor",
                        )
                        Box(
                            modifier = Modifier
                                .width(dotWidth)
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                    }
                }
            }
        }
    }

    val listsColumnBlock: @Composable (Modifier) -> Unit = { colMod ->
        Column(
            modifier = colMod,
            verticalArrangement = Arrangement.spacedBy(if (adaptive.isTinyScreen) 10.dp else 14.dp),
        ) {
            // SECTION 1: Recently Played (Horizontal large borderless covers)
            if (uiState.queue.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = hPad)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onNavigateTab(PrimaryNavTab.LIBRARY) }
                        .padding(vertical = 4.dp)
                        .testTag("home_recently_played_header"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Recently Played",
                        style = if (adaptive.isTinyScreen) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = "Open Library",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = hPad),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(uiState.queue, key = { _, track -> track.id }) { idx, track ->
                        val isActive = track.id == uiState.activeTrack?.id || (uiState.activeTrack == null && idx == 0)
                        Column(
                            modifier = Modifier
                                .width(recentSize)
                                .animateItem(
                                    fadeInSpec = motion.tweenSpec(220),
                                    placementSpec = motion.springSpec(),
                                )
                                .applePressScale(0.96f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectTrack(track) }
                                .testTag("home_recent_${track.id}"),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(recentSize)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer),
                            ) {
                                HomeArtwork(
                                    track = track,
                                    contentDescription = "${track.album} cover",
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (isActive) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PlayArrow,
                                            contentDescription = "Play ${track.title}",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (track.videoId == null) track.album else track.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // SECTION 2: Most Played (Seamless Borderless Ranked List)
            Column(
                modifier = Modifier.padding(horizontal = hPad),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (mostPlayedTracks.isNotEmpty()) Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onNavigateTab(PrimaryNavTab.LIBRARY) }
                        .padding(vertical = 4.dp)
                        .testTag("home_most_played_header"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Most Played",
                        style = if (adaptive.isTinyScreen) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = "Open Library",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val rankedRow: @Composable (Int, LibraryTrack) -> Unit = { idx, track ->
                    val trackedStat = statsByTrackId[track.id]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .applePressScale(0.985f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectTrack(track) }
                            .padding(vertical = 6.dp)
                            .testTag("home_ranked_${track.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "${idx + 1}",
                            style = MonoMdStyle,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(20.dp),
                        )
                        HomeArtwork(
                            track = track,
                            contentDescription = "${track.title} artwork",
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(4.dp)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val playsSuffix = if (trackedStat != null && trackedStat.plays > 0) {
                                " · ${trackedStat.plays}×"
                            } else {
                                ""
                            }
                            Text(
                                text = if (track.videoId != null) listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · ") else "${track.artist} · ${track.codec.name} ${track.format.formatted()}$playsSuffix",
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { actionTargetTrack = track },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("home_ranked_more_${track.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreHoriz,
                                contentDescription = "Track actions for ${track.title}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                mostPlayedTracks.forEachIndexed { index, track -> rankedRow(index, track) }

                if (uiState.queue.size <= 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showImportSheet = true }
                            .padding(vertical = 8.dp)
                            .testTag("home_add_files_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ManageSearch,
                            contentDescription = "Add and Scan",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Add and Scan",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                MusicHome(rankedRow)

            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
    ) {
        if (adaptive.useNavigationRail) {
            StitchPrimaryNavRail(
                activeTab = PrimaryNavTab.HOME,
                onSelectTab = onNavigateTab,
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .background(Color.Transparent),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = adaptive.contentMaxWidth)
                    .align(Alignment.Center),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                if (adaptive.useSplitLandscapeLayout) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        heroPagerBlock(
                            Modifier
                                .weight(0.95f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState()),
                        )
                        listsColumnBlock(
                            Modifier
                                .weight(1.05f)
                                .fillMaxHeight()
                                .statusBarsPadding()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 8.dp),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(if (adaptive.isTinyScreen) 10.dp else 14.dp),
                    ) {
                        heroPagerBlock(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = heroMinHeight),
                        )
                        listsColumnBlock(Modifier.fillMaxWidth())
                    }
                }

                // Fixed Footer: Miniplayer (or Reopen Pill) + Primary Nav (Home active)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.86f))
                        .padding(horizontal = hPad)
                        .padding(
                            top = if (adaptive.isTinyScreen) 4.dp else 6.dp,
                            bottom = adaptive.footerBottomPadding,
                        )
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(adaptive.footerSpacing),
                ) {
                    AnimatedVisibility(
                        visible = uiState.isMiniplayerVisible,
                        enter = motion.expandVerticalEnter(),
                        exit = motion.shrinkVerticalExit() +
                            if (motion.enabled) slideOutVertically(motion.tweenSpec(220)) { -it / 2 } else androidx.compose.animation.ExitTransition.None,
                    ) {
                        StitchMiniplayerCard(
                            track = activeOrFirst,
                            isPlaying = uiState.isPlaying,
                            onOpenNowPlaying = onOpenNowPlaying,
                            onSkipNext = onSkipNext,
                            onSkipPrevious = onSkipPrevious,
                            onShufflePlay = onShufflePlay,
                            onTogglePlayPause = onTogglePlayPause,
                            onDismissMiniplayer = onDismissMiniplayer,
                        )
                    }

                    AnimatedVisibility(
                        visible = !uiState.isMiniplayerVisible,
                        enter = motion.expandVerticalEnter(),
                        exit = motion.shrinkVerticalExit(),
                    ) {
                        StitchMiniplayerReopenPill(
                            track = activeOrFirst,
                            isPlaying = uiState.isPlaying,
                            onRestoreMiniplayer = onRestoreMiniplayer,
                            onOpenNowPlaying = onOpenNowPlaying,
                        )
                    }

                    if (!adaptive.useNavigationRail) {
                        StitchPrimaryNavBar(
                            activeTab = PrimaryNavTab.HOME,
                            onSelectTab = onNavigateTab,
                        )
                    }
                }
            }
        }
    }


    if (showImportSheet) {
        LibraryImportSheet(
            folders = uiState.libraryFolders,
            includeAllStorage = uiState.includeAllStorageInIndex,
            trackCount = uiState.queue.count { !it.isReferenceTone },
            lastScanEpochMs = uiState.lastScanEpochMs,
            onAddFiles = onAddFiles,
            onAddFolder = onAddFolder,
            onScanLibrary = onScanLibrary,
            onScanAllStorage = onScanAllStorage,
            onRemoveFolder = onRemoveFolder,
            onDismiss = { showImportSheet = false },
        )
    }

    val targetTrack = actionTargetTrack
    if (targetTrack != null) {
        TrackActionsSheet(
            track = targetTrack,
            customPlaylists = uiState.customPlaylists,
            onPlayNow = { onSelectTrack(targetTrack) },
            onPlayNext = { onPlayNext(targetTrack) },
            onAddToQueue = { onEnqueueTrack(targetTrack) },
            onAddToPlaylist = { plId -> onAddTrackToPlaylist(plId, targetTrack) },
            onCreatePlaylistWithTrack = { name -> onCreatePlaylist(name, listOf(targetTrack)) },
            onRemoveFromLibrary = { onRemoveTrackFromLibrary(targetTrack) },
            onShowFileInfo = { showInfoForTrack = targetTrack },
            onDismiss = { actionTargetTrack = null },
        )
    }

    val infoTrack = showInfoForTrack
    if (infoTrack != null) {
        ModalBottomSheet(
            onDismissRequest = { showInfoForTrack = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            FileInfoSheet(
                uiState = uiState.copy(activeTrack = infoTrack),
                onOpenProbe = {
                    showInfoForTrack = null
                    onNavigateProbe()
                },
                onOpenEq = {
                    showInfoForTrack = null
                    onNavigateEq()
                },
            )
        }
    }

    if (showYtInfoDialog) {
        AlertDialog(
            onDismissRequest = { showYtInfoDialog = false },
            title = { Text("YouTube Music Recap") },
            text = {
                Text(
                    "YouTube Music Recap lives inside the official YouTube Music app and is not provided through the public YouTube Data API v3. When YouTube Music integration is connected, Dazz It! keeps that recap untouched on this card while Merge Listening Stats is off."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showYtInfoDialog = false
                        onEnableMergeStats()
                    },
                ) {
                    Text("Merge Stats")
                }
            },
            dismissButton = {
                TextButton(onClick = { showYtInfoDialog = false }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun SeamlessHeroCard(
    artworkUri: android.net.Uri?,
    artworkContentDescription: String,
    watermark: String,
    title: String,
    subtitle: String,
    primaryLabel: String,
    primaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    primaryTag: String,
    onPrimaryClick: () -> Unit,
    secondaryLabel: String,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    secondaryTag: String,
    onSecondaryClick: () -> Unit,
    minHeight: androidx.compose.ui.unit.Dp = 384.dp,
    horizontalPad: androidx.compose.ui.unit.Dp = 20.dp,
    compact: Boolean = false,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight),
    ) {
        StitchTrackArtwork(
            uri = artworkUri,
            contentDescription = artworkContentDescription,
            modifier = Modifier.matchParentSize(),
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.5f to MaterialTheme.colorScheme.surface.copy(alpha = 0.42f),
                        1.0f to MaterialTheme.colorScheme.surface,
                    ),
                ),
        )

        XmbSilkWaveBackdrop(
            modifier = Modifier.matchParentSize(),
            alpha = 0.35f,
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = horizontalPad)
                .padding(top = if (compact) 36.dp else 120.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
        ) {
            Text(
                text = watermark,
                fontFamily = SuseFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 68.sp else 112.sp,
                lineHeight = if (compact) 56.sp else 90.sp,
                letterSpacing = (-3).sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .applePressScale(0.95f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(onClick = onPrimaryClick)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag(primaryTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = primaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Icon(
                        imageVector = primaryIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 44.dp)
                        .applePressScale(0.95f)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onSecondaryClick)
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                        .testTag(secondaryTag),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (secondaryIcon != null) {
                        Icon(
                            imageVector = secondaryIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = secondaryLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
