package app.dazzit.player.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationEndReason
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.core.LeaderboardMetric
import app.dazzit.player.core.RecapLeaderboardCode
import app.dazzit.player.core.RecapLeaderboardEntry
import app.dazzit.player.core.RecapLeaderboardStore
import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.JournalRange
import app.dazzit.player.data.ListeningStatsData
import app.dazzit.player.data.computeDazzWazzItSummary
import app.dazzit.player.data.computeRangeSummary
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.RecapStoryAudioState
import app.dazzit.player.ui.ShareStatCardExporter
import app.dazzit.player.ui.components.AppUiShell
import app.dazzit.player.ui.components.LocalAppUiShell
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigMenuSectionDivider
import app.dazzit.player.ui.hig.HigPopoverMenu
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.pageDepth
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import java.time.LocalDate
import kotlinx.coroutines.launch

private const val STORY_CHAPTER_COUNT = 6
private val STORY_DURATIONS_MS = intArrayOf(5_800, 6_500, 6_500, 6_200, 6_200, 0)
private val STORY_LABELS = arrayOf("Intro", "Artists", "Tracks", "Rhythm", "Sound", "Finale")

private enum class JournalTab(val label: String) {
    STORIES("Stories"),
    TIMELINE("Timeline"),
    HEATMAP("Heatmap"),
    TRENDS("Trends"),
    CARD("Card"),
    LEADERBOARD("Ranking"),
}

private fun JournalRange.periodLabel(): String = when (this) {
    JournalRange.DAYS_7 -> "Last 7 Days"
    JournalRange.DAYS_30 -> "Last 30 Days"
    JournalRange.YEAR -> LocalDate.now().year.toString()
    JournalRange.ALL -> "All-Time"
}

private fun computeAccurateRangeSummary(
    data: ListeningStatsData,
    allTimeSummary: DazzWazzItSummary,
    range: JournalRange,
    todayIso: String = LocalDate.now().toString(),
): DazzWazzItSummary {
    if (range == JournalRange.ALL) return allTimeSummary
    return computeRangeSummary(data, range, todayIso)
}

@Composable
fun DazzWazzItScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onAddFiles: () -> Unit,
    isPlayerOverlayOpen: Boolean = false,
    openLeaderboardInitially: Boolean = false,
    recapAudioState: RecapStoryAudioState = RecapStoryAudioState.Idle,
    onSyncRecapAudio: (topStatId: String?, muted: Boolean, paused: Boolean) -> Unit = { _, _, _ -> },
    onExitRecapAudio: (allowResume: Boolean) -> Unit = {},
) {
    val statsData = uiState.listeningStatsData
    val context = LocalContext.current
    val rootView = LocalView.current
    val haptic = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val adaptive = LocalDazzitAdaptive.current
    val isObbyShell = LocalAppUiShell.current == AppUiShell.OBBY
    val higColors = rememberHigColors()
    val baseBg = if (isObbyShell) higColors.groupedBackground else MaterialTheme.colorScheme.surface
    val primaryInk = if (isObbyShell) higColors.label else MaterialTheme.colorScheme.onSurface
    val secondaryInk = if (isObbyShell) higColors.secondaryLabel else MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    val chipBg = if (isObbyShell) higColors.secondaryGroupedBackground else MaterialTheme.colorScheme.surfaceContainerHigh
    val hairlineColor = if (isObbyShell) higColors.separator else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val hairline = higHairline()

    var competitors by remember {
        mutableStateOf(RecapLeaderboardStore.loadCompetitors(context))
    }
    var leaderboardMetric by remember { mutableStateOf(LeaderboardMetric.MINUTES) }
    val visibleTabs = remember { JournalTab.entries }
    var activeTab by remember(openLeaderboardInitially) {
        mutableStateOf(if (openLeaderboardInitially) JournalTab.LEADERBOARD else JournalTab.STORIES)
    }

    var selectedRange by remember { mutableStateOf(JournalRange.ALL) }
    var lastRange by remember { mutableStateOf(selectedRange) }
    val summary = remember(uiState.dazzWazzItSummary, statsData, selectedRange) {
        computeAccurateRangeSummary(statsData, uiState.dazzWazzItSummary, selectedRange)
    }
    val periodLabel = selectedRange.periodLabel()
    val hasPlays = summary.totalPlays > 0

    val topTrackStat = summary.topTracks.firstOrNull()
    val correlatedTopTrack = remember(topTrackStat, uiState.queue) {
        if (topTrackStat == null) null
        else uiState.queue.firstOrNull { it.id == topTrackStat.id }
            ?: uiState.queue.firstOrNull {
                it.title.equals(topTrackStat.title, ignoreCase = true) &&
                    it.artist.equals(topTrackStat.artist, ignoreCase = true)
            }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { STORY_CHAPTER_COUNT })
    val scope = rememberCoroutineScope()
    val segmentProgress = remember { Animatable(0f) }

    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var isUserPaused by remember { mutableStateOf(false) }
    var isHolding by remember { mutableStateOf(false) }
    var isPreviewMuted by remember { mutableStateOf(false) }
    var showPeriodMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var restartEpoch by remember { mutableIntStateOf(0) }

    val latestPlayerOverlayOpen by rememberUpdatedState(isPlayerOverlayOpen)
    val latestOnExitRecapAudio by rememberUpdatedState(onExitRecapAudio)
    val inTopTrackStory = activeTab == JournalTab.STORIES &&
        hasPlays &&
        pagerState.currentPage == 2
    val previewPaused = isUserPaused || !isResumed || isPlayerOverlayOpen

    DisposableEffect(Unit) {
        onDispose { latestOnExitRecapAudio(!latestPlayerOverlayOpen) }
    }

    val canAnimate = motion.enabled && !deepPerf
    val isFinale = pagerState.currentPage >= STORY_CHAPTER_COUNT - 1
    val motionAllowsAutoAdvance = canAnimate
    val shouldAdvance = motionAllowsAutoAdvance &&
        activeTab == JournalTab.STORIES &&
        hasPlays &&
        isResumed &&
        !isUserPaused &&
        !isHolding &&
        !pagerState.isScrollInProgress &&
        !showPeriodMenu &&
        !showMoreMenu &&
        !isFinale

    val goToPage: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, STORY_CHAPTER_COUNT - 1)
        scope.launch {
            if (canAnimate) {
                pagerState.animateScrollToPage(
                    page = clamped,
                    animationSpec = motion.springSpec(dampingRatio = 0.88f, baseStiffness = 380f),
                )
            } else {
                pagerState.scrollToPage(clamped)
            }
        }
    }

    val restartStories: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        isUserPaused = false
        showPeriodMenu = false
        showMoreMenu = false
        restartEpoch++
        scope.launch {
            segmentProgress.snapTo(0f)
            if (canAnimate && pagerState.currentPage != 0) {
                pagerState.animateScrollToPage(
                    page = 0,
                    animationSpec = motion.springSpec(dampingRatio = 0.88f, baseStiffness = 380f),
                )
            } else {
                pagerState.scrollToPage(0)
            }
        }
    }

    val (cardFace, setCardFace) = remember(activeTab) { mutableStateOf(CardFace.CARD) }
    var showNames by remember(activeTab, selectedRange, cardFace) { mutableStateOf(false) }
    val pressing = if (activeTab == JournalTab.CARD && cardFace != CardFace.CARD) {
        remember(summary, periodLabel, showNames) {
            listeningPressing(summary, periodLabel, LocalDate.now(), showNames)
        }
    } else null
    val posterAccent = MaterialTheme.colorScheme.primary.toArgb()
    fun captureRecap(): android.graphics.Bitmap =
        if (pressing != null) {
            pressing.render(cardFace)
        } else if (activeTab == JournalTab.STORIES && isFinale) {
            ShareStatCardExporter.renderStoryPoster(summary, periodLabel, posterAccent)
        } else rootView.drawToBitmap()

    val shareCurrentRecapImage: () -> Unit = {
        val label = "${activeTab.name}_${selectedRange.name.lowercase()}_${pagerState.currentPage + 1}"
        runCatching {
            val bmp = captureRecap()
            ShareStatCardExporter.sharePageBitmap(context, bmp, label)
        }.onFailure {
            if (pressing != null) {
                Toast.makeText(context, "Could not share this side", Toast.LENGTH_SHORT).show()
            } else if (!ShareStatCardExporter.exportAndShareCard(context, statsData, selectedRange)) {
                onShare()
            }
        }
    }

    val saveCurrentRecapImage: () -> Unit = {
        val label = "${activeTab.name}_${selectedRange.name.lowercase()}_${pagerState.currentPage + 1}"
        runCatching {
            val bmp = captureRecap()
            val ok = ShareStatCardExporter.savePageBitmapToGallery(context, bmp, label)
            Toast.makeText(
                context,
                if (ok) "Saved to Pictures/DazzIt" else "Could not save image",
                Toast.LENGTH_SHORT,
            ).show()
        }.onFailure {
            Toast.makeText(context, "Could not save image", Toast.LENGTH_SHORT).show()
        }
    }

    // Reset story chapter & progress whenever the selected date range changes.
    LaunchedEffect(selectedRange) {
        if (selectedRange != lastRange) {
            onExitRecapAudio(!isPlayerOverlayOpen)
            lastRange = selectedRange
            isUserPaused = false
            segmentProgress.snapTo(0f)
            pagerState.scrollToPage(0)
            restartEpoch++
        }
    }

    LaunchedEffect(inTopTrackStory, selectedRange, lastRange, topTrackStat?.id, isPreviewMuted, previewPaused) {
        if (inTopTrackStory && selectedRange == lastRange) {
            onSyncRecapAudio(topTrackStat?.id, isPreviewMuted, previewPaused)
        } else {
            onExitRecapAudio(!isPlayerOverlayOpen)
        }
    }

    // Reset active segment bar on chapter change, range switch, or replay.
    LaunchedEffect(pagerState.currentPage, selectedRange, restartEpoch) {
        segmentProgress.snapTo(if (isFinale || !motionAllowsAutoAdvance) 1f else 0f)
    }

    // Pause timed advance seamlessly outside Stories, while keeping live segment progress frozen.
    LaunchedEffect(motionAllowsAutoAdvance, isFinale) {
        if (!motionAllowsAutoAdvance || isFinale) {
            segmentProgress.snapTo(1f)
        }
    }

    // Lifecycle-, interaction-, and mode-aware timed auto-advance.
    LaunchedEffect(shouldAdvance, pagerState.currentPage, selectedRange, restartEpoch) {
        if (!shouldAdvance) return@LaunchedEffect
        val page = pagerState.currentPage
        val durationMs = STORY_DURATIONS_MS.getOrElse(page) { 0 }
        if (durationMs <= 0) return@LaunchedEffect
        val remainingMs = ((1f - segmentProgress.value).coerceIn(0f, 1f) * durationMs).toInt()
        if (remainingMs <= 0) {
            if (page < STORY_CHAPTER_COUNT - 1) goToPage(page + 1)
            return@LaunchedEffect
        }
        val result = segmentProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing),
        )
        if (result.endReason == AnimationEndReason.Finished && page < STORY_CHAPTER_COUNT - 1) {
            goToPage(page + 1)
        }
    }

    val ambientAlpha = if (higColors.isDark) 0.14f else 0.08f
    val onStart: () -> Unit = { goToPage(1) }
    val onShareCard: () -> Unit = { shareCurrentRecapImage() }
    val onReplay: () -> Unit = { restartStories() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBg)
            .testTag("dazz_wazz_it_screen"),
    ) {
        // Subtle static ambient wash keyed to the active theme accent (no competing video/overlays).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = ambientAlpha), Color.Transparent),
                        center = Offset(x = 900f, y = 260f),
                        radius = 1200f,
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = adaptive.contentMaxWidth)
                .align(Alignment.Center)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            if (activeTab == JournalTab.STORIES) {
                StoryHeader(
                    pageCount = STORY_CHAPTER_COUNT,
                    currentPage = pagerState.currentPage,
                    activeProgress = { segmentProgress.value },
                    periodLabel = periodLabel,
                    selectedRange = selectedRange,
                    showPeriodMenu = showPeriodMenu,
                    onTogglePeriodMenu = { showPeriodMenu = it },
                    onSelectRange = { range ->
                        showPeriodMenu = false
                        selectedRange = range
                    },
                    showMoreMenu = showMoreMenu,
                    onToggleMoreMenu = { showMoreMenu = it },
                    visibleTabs = visibleTabs,
                    activeTab = activeTab,
                    onSelectTab = { tab ->
                        showMoreMenu = false
                        activeTab = tab
                    },
                    mergedStats = uiState.settings.mergeListeningStats,
                    hasPlays = hasPlays,
                    isFinale = isFinale,
                    autoAdvanceAllowed = motionAllowsAutoAdvance,
                    isPaused = isUserPaused,
                    onTogglePause = {
                        if (isFinale) {
                            restartStories()
                        } else {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            isUserPaused = !isUserPaused
                        }
                    },
                    onSaveImage = {
                        showMoreMenu = false
                        saveCurrentRecapImage()
                    },
                    onShareImage = {
                        showMoreMenu = false
                        shareCurrentRecapImage()
                    },
                    onJumpToPage = goToPage,
                    onClose = {
                        onExitRecapAudio(!isPlayerOverlayOpen)
                        onBack()
                    },
                    primaryInk = primaryInk,
                    secondaryInk = secondaryInk,
                    accent = accent,
                    chipBg = chipBg,
                    hairlineColor = hairlineColor,
                    isTinyScreen = adaptive.isTinyScreen,
                    horizontalPadding = adaptive.horizontalPadding,
                )
            } else {
                JournalHeader(
                    visibleTabs = visibleTabs,
                    activeTab = activeTab,
                    onSelectTab = { activeTab = it },
                    mergedStats = uiState.settings.mergeListeningStats,
                    onClose = {
                        onExitRecapAudio(!isPlayerOverlayOpen)
                        onBack()
                    },
                    onSaveImage = saveCurrentRecapImage,
                    onShareImage = shareCurrentRecapImage,
                    primaryInk = primaryInk,
                    secondaryInk = secondaryInk,
                    accent = accent,
                    chipBg = chipBg,
                    hairlineColor = hairlineColor,
                    isTinyScreen = adaptive.isTinyScreen,
                    horizontalPadding = adaptive.horizontalPadding,
                )
            }

            AnimatedVisibility(
                visible = inTopTrackStory && recapAudioState != RecapStoryAudioState.Idle,
                enter = if (canAnimate) fadeIn(tween(180)) else fadeIn(snap()),
                exit = if (canAnimate) fadeOut(tween(140)) else fadeOut(snap()),
            ) {
                RecapPreviewAudioPill(
                    state = recapAudioState,
                    isTinyScreen = adaptive.isTinyScreen,
                    horizontalPadding = adaptive.horizontalPadding,
                    primaryInk = primaryInk,
                    secondaryInk = secondaryInk,
                    accent = accent,
                    chipBg = chipBg,
                    hairlineColor = hairlineColor,
                    onToggleMute = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isPreviewMuted = !isPreviewMuted
                    },
                    onReplayPreview = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isPreviewMuted = false
                        isUserPaused = false
                        onSyncRecapAudio(topTrackStat?.id, false, false)
                    },
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(
                    targetState = activeTab,
                    transitionSpec = {
                        if (canAnimate) {
                            fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                        } else {
                            fadeIn(snap()) togetherWith fadeOut(snap())
                        }
                    },
                    label = "dazzWazzItMode",
                ) { tab ->
                    when (tab) {
                        JournalTab.STORIES -> {
                            if (!hasPlays) {
                                EmptyRecapState(
                                    periodLabel = periodLabel,
                                    hasHistoryOutsideRange = selectedRange != JournalRange.ALL && statsData.totalPlays > 0,
                                    onShowAllTime = { selectedRange = JournalRange.ALL },
                                    onAddFiles = onAddFiles,
                                    primaryInk = primaryInk,
                                    secondaryInk = secondaryInk,
                                    accent = accent,
                                    chipBg = chipBg,
                                    isTinyScreen = adaptive.isTinyScreen,
                                    horizontalPadding = adaptive.horizontalPadding,
                                )
                            } else {
                                HorizontalPager(
                                    state = pagerState,
                                    beyondViewportPageCount = 1,
                                    userScrollEnabled = true,
                                    flingBehavior = PagerDefaults.flingBehavior(
                                        state = pagerState,
                                        snapPositionalThreshold = 0.25f,
                                        snapAnimationSpec = if (canAnimate) {
                                            motion.springSpec(dampingRatio = 0.88f, baseStiffness = 380f)
                                        } else {
                                            snap()
                                        },
                                    ),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {
                                            awaitEachGesture {
                                                awaitFirstDown(
                                                    requireUnconsumed = false,
                                                    pass = PointerEventPass.Initial,
                                                )
                                                isHolding = true
                                                try {
                                                    waitForUpOrCancellation(pass = PointerEventPass.Initial)
                                                } finally {
                                                    isHolding = false
                                                }
                                            }
                                        }
                                        .testTag("dazz_wazz_it_pager"),
                                ) { page ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(if (canAnimate) Modifier.pageDepth(pagerState, page) else Modifier),
                                    ) {
                                        when (page) {
                                            0 -> RecapHero(summary, correlatedTopTrack, periodLabel, onStart)
                                            1 -> RecapArtists(summary, uiState.queue)
                                            2 -> RecapTracks(summary, uiState.queue, onSelectTrack)
                                            3 -> RecapRhythm(summary)
                                            4 -> RecapSound(summary)
                                            else -> RecapFinale(summary, correlatedTopTrack, periodLabel, onShareCard, onReplay)
                                        }
                                    }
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
                            totals = app.dazzit.player.share.PressingStats.from(
                                selectedRange, summary.totalPlays, summary.totalListeningMs,
                            ),
                            stats = statsData,
                            range = selectedRange,
                            onSelectRange = { selectedRange = it },
                            onFallbackShareText = onShare,
                            face = cardFace,
                            onFace = setCardFace,
                            pressing = pressing,
                            showNames = showNames,
                            onNames = { showNames = it },
                            onShareSide = shareCurrentRecapImage,
                        )
                        JournalTab.LEADERBOARD -> {
                            val selfEntry = remember(summary, context) {
                                RecapLeaderboardEntry(
                                    handle = RecapLeaderboardStore.loadSelfHandle(context),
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
                                    RecapLeaderboardStore.removeCompetitor(context, handle)
                                    competitors = RecapLeaderboardStore.loadCompetitors(context)
                                },
                                onShareSelfCode = {
                                    val code = RecapLeaderboardCode.encode(selfEntry)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "Dazz It! Friend Ranking Code")
                                        putExtra(Intent.EXTRA_TEXT, code)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(intent, "Share Dazz Ranking Code"),
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (activeTab == JournalTab.STORIES && hasPlays) {
                StoryFooter(
                    currentPage = pagerState.currentPage,
                    pageCount = STORY_CHAPTER_COUNT,
                    onBack = { goToPage(pagerState.currentPage - 1) },
                    onNext = { goToPage(pagerState.currentPage + 1) },
                    onReplay = restartStories,
                    primaryInk = primaryInk,
                    secondaryInk = secondaryInk,
                    accent = accent,
                    chipBg = chipBg,
                    hairlineColor = hairlineColor,
                    isTinyScreen = adaptive.isTinyScreen,
                    horizontalPadding = adaptive.horizontalPadding,
                )
            }
        }
    }
}

@Composable
private fun StoryHeader(
    pageCount: Int,
    currentPage: Int,
    activeProgress: () -> Float,
    periodLabel: String,
    selectedRange: JournalRange,
    showPeriodMenu: Boolean,
    onTogglePeriodMenu: (Boolean) -> Unit,
    onSelectRange: (JournalRange) -> Unit,
    showMoreMenu: Boolean,
    onToggleMoreMenu: (Boolean) -> Unit,
    visibleTabs: List<JournalTab>,
    activeTab: JournalTab,
    onSelectTab: (JournalTab) -> Unit,
    mergedStats: Boolean,
    hasPlays: Boolean,
    isFinale: Boolean,
    autoAdvanceAllowed: Boolean,
    isPaused: Boolean,
    onTogglePause: () -> Unit,
    onSaveImage: () -> Unit,
    onShareImage: () -> Unit,
    onJumpToPage: (Int) -> Unit,
    onClose: () -> Unit,
    primaryInk: Color,
    secondaryInk: Color,
    accent: Color,
    chipBg: Color,
    hairlineColor: Color,
    isTinyScreen: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    val hairline = higHairline()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = horizontalPadding,
                end = horizontalPadding,
                top = if (isTinyScreen) HigSpacing.half else HigSpacing.x1,
                bottom = if (isTinyScreen) HigSpacing.half else HigSpacing.x1,
            ),
        verticalArrangement = Arrangement.spacedBy(if (isTinyScreen) HigSpacing.half else HigSpacing.x1),
    ) {
        // Thin segmented progress bar (tappable chapters)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
        ) {
            repeat(pageCount) { idx ->
                val isCompleted = idx < currentPage
                val isActive = idx == currentPage
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            enabled = hasPlays,
                            role = Role.Button,
                        ) { onJumpToPage(idx) }
                        .padding(vertical = 6.dp)
                        .semantics { contentDescription = "Chapter ${idx + 1}: ${STORY_LABELS[idx]}" },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                            .clip(CircleShape)
                            .background(secondaryInk.copy(alpha = 0.28f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    scaleX = when {
                                        isCompleted -> 1f
                                        isActive -> activeProgress().coerceIn(0f, 1f)
                                        else -> 0f
                                    }
                                }
                                .background(if (isCompleted || isActive) primaryInk else Color.Transparent),
                        )
                    }
                }
            }
        }

        // Single minimal story control row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = HigSpacing.minTouch),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                    .testTag("dazz_wazz_it_close"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close recap",
                    tint = primaryInk,
                    modifier = Modifier.size(if (isTinyScreen) 20.dp else 22.dp),
                )
            }

            Box {
                Row(
                    modifier = Modifier
                        .heightIn(min = HigSpacing.minTouch)
                        .clip(CircleShape)
                        .background(chipBg.copy(alpha = 0.88f))
                        .border(hairline, hairlineColor, CircleShape)
                        .higPressable(
                            onClick = { onTogglePeriodMenu(!showPeriodMenu) },
                            role = Role.DropdownList,
                        )
                        .padding(horizontal = if (isTinyScreen) 10.dp else 12.dp, vertical = 6.dp)
                        .testTag("dazz_wazz_it_range_compare"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = periodLabel,
                        style = (if (isTinyScreen) HigType.caption1 else HigType.footnote)
                            .copy(fontWeight = FontWeight.SemiBold),
                        color = primaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = "Change recap period",
                        tint = secondaryInk,
                        modifier = Modifier.size(16.dp),
                    )
                }

                HigPopoverMenu(
                    expanded = showPeriodMenu,
                    onDismissRequest = { onTogglePeriodMenu(false) },
                ) {
                    JournalRange.entries.forEachIndexed { idx, range ->
                        HigMenuItem(
                            title = range.periodLabel(),
                            checked = range == selectedRange,
                            showDivider = idx < JournalRange.entries.lastIndex,
                            onClick = { onSelectRange(range) },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            if (hasPlays && (autoAdvanceAllowed || isFinale)) {
                IconButton(
                    onClick = onTogglePause,
                    modifier = Modifier
                        .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                        .testTag("dazz_wazz_it_autoplay_toggle"),
                ) {
                    Icon(
                        imageVector = when {
                            isFinale -> Icons.Outlined.RestartAlt
                            isPaused -> Icons.Filled.PlayArrow
                            else -> Icons.Filled.Pause
                        },
                        contentDescription = when {
                            isFinale -> "Replay recap"
                            isPaused -> "Resume auto-advance"
                            else -> "Pause auto-advance"
                        },
                        tint = if (isPaused && !isFinale) accent else primaryInk,
                        modifier = Modifier.size(if (isTinyScreen) 20.dp else 22.dp),
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { onToggleMoreMenu(!showMoreMenu) },
                    modifier = Modifier
                        .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                        .testTag("dazz_wazz_it_menu"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MoreHoriz,
                        contentDescription = "More recap options",
                        tint = primaryInk,
                        modifier = Modifier.size(if (isTinyScreen) 20.dp else 22.dp),
                    )
                }

                HigPopoverMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { onToggleMoreMenu(false) },
                ) {
                    visibleTabs.forEachIndexed { idx, tab ->
                        HigMenuItem(
                            title = tab.label,
                            checked = tab == activeTab,
                            showDivider = idx < visibleTabs.lastIndex,
                            onClick = { onSelectTab(tab) },
                        )
                    }
                    HigMenuSectionDivider()
                    HigMenuItem(
                        title = "Share Image",
                        icon = Icons.Outlined.Share,
                        onClick = onShareImage,
                    )
                    HigMenuItem(
                        title = "Save Image",
                        icon = Icons.Outlined.Download,
                        showDivider = false,
                        onClick = onSaveImage,
                    )
                    HigMenuSectionDivider()
                    Text(
                        text = if (mergedStats) "Source: Merged stats" else "Source: Local only",
                        style = MonoSmStyle,
                        color = secondaryInk,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryFooter(
    currentPage: Int,
    pageCount: Int,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onReplay: () -> Unit,
    primaryInk: Color,
    secondaryInk: Color,
    accent: Color,
    chipBg: Color,
    hairlineColor: Color,
    isTinyScreen: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    val canGoBack = currentPage > 0
    val isHero = currentPage == 0
    val isFinale = currentPage >= pageCount - 1
    val hairline = higHairline()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = horizontalPadding,
                vertical = if (isTinyScreen) HigSpacing.half else HigSpacing.x1,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(
            onClick = onBack,
            enabled = canGoBack,
            modifier = Modifier
                .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                .graphicsLayer { alpha = if (canGoBack) 1f else 0.32f }
                .testTag("dazz_wazz_it_back"),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Previous chapter",
                tint = primaryInk,
                modifier = Modifier.size(20.dp),
            )
        }

        Text(
            text = if (isTinyScreen) {
                "${currentPage + 1} / $pageCount"
            } else {
                "${currentPage + 1} / $pageCount · ${STORY_LABELS[currentPage]}"
            },
            style = MonoSmStyle,
            color = secondaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        val useTonal = isHero || isFinale
        Row(
            modifier = Modifier
                .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                .clip(CircleShape)
                .background(if (useTonal) chipBg.copy(alpha = 0.9f) else accent)
                .then(
                    if (useTonal) Modifier.border(hairline, hairlineColor, CircleShape)
                    else Modifier,
                )
                .higPressable(
                    onClick = if (isFinale) onReplay else onNext,
                    role = Role.Button,
                )
                .padding(horizontal = if (isTinyScreen) 12.dp else 16.dp, vertical = 10.dp)
                .testTag("dazz_wazz_it_next"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
        ) {
            if (!isTinyScreen || isFinale) {
                Text(
                    text = if (isFinale) "Replay" else "Next",
                    style = HigType.footnote.copy(fontWeight = FontWeight.SemiBold),
                    color = if (useTonal) primaryInk else MaterialTheme.colorScheme.onPrimary,
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = if (isFinale) Icons.Outlined.RestartAlt else Icons.AutoMirrored.Outlined.ArrowForward,
                contentDescription = if (isFinale) "Replay recap" else "Next chapter",
                tint = if (useTonal) primaryInk else MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun JournalHeader(
    visibleTabs: List<JournalTab>,
    activeTab: JournalTab,
    onSelectTab: (JournalTab) -> Unit,
    mergedStats: Boolean,
    onClose: () -> Unit,
    onSaveImage: () -> Unit,
    onShareImage: () -> Unit,
    primaryInk: Color,
    secondaryInk: Color,
    accent: Color,
    chipBg: Color,
    hairlineColor: Color,
    isTinyScreen: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    val hairline = higHairline()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = horizontalPadding,
                vertical = if (isTinyScreen) HigSpacing.x1 else 12.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                modifier = Modifier.weight(1f),
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                        .testTag("dazz_wazz_it_close"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close recap",
                        tint = primaryInk,
                    )
                }
                Text(
                    text = "Dazz Wazzit!",
                    style = if (isTinyScreen) HigType.headline else HigType.title3,
                    color = primaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                if (!isTinyScreen) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(chipBg)
                            .border(hairline, hairlineColor, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = if (mergedStats) "MERGED" else "LOCAL",
                            style = MonoSmStyle,
                            color = accent,
                        )
                    }
                }
                IconButton(
                    onClick = onSaveImage,
                    modifier = Modifier
                        .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                        .testTag("dazz_wazz_it_save_image"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Download,
                        contentDescription = "Save page image",
                        tint = primaryInk,
                    )
                }
                IconButton(
                    onClick = onShareImage,
                    modifier = Modifier
                        .defaultMinSize(minWidth = HigSpacing.minTouch, minHeight = HigSpacing.minTouch)
                        .testTag("dazz_wazz_it_share"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Share page screenshot",
                        tint = primaryInk,
                    )
                }
            }
        }

        if (isTinyScreen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag("dazz_wazz_it_tab_control"),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                visibleTabs.forEach { tab ->
                    val selected = tab == activeTab
                    Box(
                        modifier = Modifier
                            .heightIn(min = HigSpacing.minTouch)
                            .clip(CircleShape)
                            .background(if (selected) accent else chipBg)
                            .border(hairline, if (selected) accent else hairlineColor, CircleShape)
                            .higPressable(
                                onClick = { onSelectTab(tab) },
                                role = Role.Tab,
                            )
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tab.label,
                            style = HigType.footnote.copy(fontWeight = FontWeight.SemiBold),
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else secondaryInk,
                            maxLines = 1,
                        )
                    }
                }
            }
        } else {
            HigSegmentedControl(
                options = visibleTabs.map { it.label },
                selectedIndex = visibleTabs.indexOf(activeTab).coerceAtLeast(0),
                onSelect = { idx -> onSelectTab(visibleTabs[idx.coerceIn(visibleTabs.indices)]) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("dazz_wazz_it_tab_control"),
            )
        }
    }
}

@Composable
private fun EmptyRecapState(
    periodLabel: String,
    hasHistoryOutsideRange: Boolean,
    onShowAllTime: () -> Unit,
    onAddFiles: () -> Unit,
    primaryInk: Color,
    secondaryInk: Color,
    accent: Color,
    chipBg: Color,
    isTinyScreen: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = horizontalPadding,
                vertical = if (isTinyScreen) HigSpacing.x2 else HigSpacing.x4,
            ),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = periodLabel.uppercase(),
            style = MonoSmStyle,
            color = accent,
        )
        Spacer(modifier = Modifier.height(HigSpacing.x1))
        Text(
            text = if (hasHistoryOutsideRange) "No plays in $periodLabel" else "Nothing logged yet",
            style = if (isTinyScreen) HigType.title2 else HigType.title1,
            color = primaryInk,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(HigSpacing.x1))
        Text(
            text = if (hasHistoryOutsideRange) {
                "Pick a wider period or play music to fill this recap."
            } else {
                "Play tracks in Dazz It! to build your personal recap."
            },
            style = if (isTinyScreen) HigType.subheadline else HigType.body,
            color = secondaryInk,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(HigSpacing.x3))

        if (hasHistoryOutsideRange) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = HigSpacing.x6)
                    .clip(CircleShape)
                    .background(accent)
                    .higPressable(onClick = onShowAllTime, role = Role.Button)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Show All-Time",
                    style = HigType.headline,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
            Spacer(modifier = Modifier.height(HigSpacing.x1))
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = HigSpacing.minTouch)
                    .clip(CircleShape)
                    .background(chipBg)
                    .higPressable(onClick = onAddFiles, role = Role.Button)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Open Audio Files",
                    style = HigType.subheadline.copy(fontWeight = FontWeight.SemiBold),
                    color = primaryInk,
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = HigSpacing.x6)
                    .clip(CircleShape)
                    .background(accent)
                    .higPressable(onClick = onAddFiles, role = Role.Button)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Open Audio Files",
                    style = HigType.headline,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

@Composable
private fun RecapPreviewAudioPill(
    state: RecapStoryAudioState,
    isTinyScreen: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    primaryInk: Color,
    secondaryInk: Color,
    accent: Color,
    chipBg: Color,
    hairlineColor: Color,
    onToggleMute: () -> Unit,
    onReplayPreview: () -> Unit,
) {
    val hairline = higHairline()
    val isMuted = state is RecapStoryAudioState.Muted
    val isFinished = state is RecapStoryAudioState.Finished
    val isUnavailable = state is RecapStoryAudioState.Unavailable
    val label = when (state) {
        is RecapStoryAudioState.Playing -> if (isTinyScreen) "Mute #1" else "#1 preview · Mute"
        is RecapStoryAudioState.Paused -> if (isTinyScreen) "Paused" else "Preview paused"
        is RecapStoryAudioState.Muted -> if (isTinyScreen) "Unmute #1" else "Preview muted · Unmute"
        is RecapStoryAudioState.Finished -> if (isTinyScreen) "Replay #1" else "Preview ended · Replay"
        is RecapStoryAudioState.Unavailable -> state.reason
        RecapStoryAudioState.Idle -> ""
    }
    val icon = when {
        isMuted || isUnavailable -> Icons.Outlined.VolumeOff
        isFinished -> Icons.Outlined.RestartAlt
        else -> Icons.AutoMirrored.Outlined.VolumeUp
    }
    val tint = when {
        state is RecapStoryAudioState.Playing -> accent
        isUnavailable -> secondaryInk
        else -> primaryInk
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = HigSpacing.minTouch)
                .then(
                    when {
                        isUnavailable -> Modifier
                        isFinished -> Modifier.higPressable(onClick = onReplayPreview, role = Role.Button)
                        else -> Modifier.higPressable(onClick = onToggleMute, role = Role.Button)
                    },
                )
                .semantics {
                    contentDescription = when {
                        isUnavailable -> label
                        isFinished -> "Replay #1 track preview"
                        isMuted -> "Unmute #1 track preview"
                        else -> "Mute #1 track preview"
                    }
                }
                .testTag("dazz_wazz_it_preview_audio"),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(chipBg.copy(alpha = 0.88f))
                    .border(hairline, hairlineColor, CircleShape)
                    .padding(horizontal = HigSpacing.x1 + HigSpacing.half, vertical = HigSpacing.half + 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.half),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    style = HigType.caption1.copy(fontWeight = FontWeight.Medium),
                    color = if (isUnavailable) secondaryInk else primaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
