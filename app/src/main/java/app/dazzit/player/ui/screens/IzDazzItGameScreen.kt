package app.dazzit.player.ui.screens

import android.content.Intent
import app.dazzit.player.share.MatchStart
import app.dazzit.player.share.SongChallenge
import app.dazzit.player.share.SongChallengeRecap
import app.dazzit.player.share.SongChallengeStart
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun IzDazzItGameScreen(
    vm: IzDazzItViewModel,
    localTracks: List<LibraryTrack>,
    customPlaylists: List<CustomPlaylist>,
    onlineFallbackTracks: List<LibraryTrack>,
    localOnly: Boolean,
    onPlayLibraryTrack: (LibraryTrack) -> Unit,
    onSeekLibraryTrack: ((Long) -> Unit)?,
    onStopLibraryPlayback: () -> Unit,
    isLibraryTrackPlaying: (String) -> Boolean,
    onClose: () -> Unit,
    innerTubeSession: app.dazzit.player.stream.InnerTubeSession? = null,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val adaptive = LocalDazzitAdaptive.current
    val isTiny = adaptive.isTinyScreen
    val isLandscape = adaptive.isLandscape
    val animate = motion.enabled && !deepPerf
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnStopLibraryPlayback by rememberUpdatedState(onStopLibraryPlayback)
    val currentOnClose by rememberUpdatedState(onClose)

    val localById = remember(localTracks) {
        localTracks.filter { it.isLocalSource() }.distinctBy { it.id }.associateBy { it.id }
    }

    val shakeOffsetX = remember { Animatable(0f) }
    val wrongFlashAlpha = remember { Animatable(0f) }

    LaunchedEffect(vm.wrongShakeToken, animate) {
        if (vm.wrongShakeToken > 0 && animate) {
            wrongFlashAlpha.snapTo(0.85f)
            shakeOffsetX.snapTo(0f)
            shakeOffsetX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 340
                    (-14f) at 50
                    14f at 105
                    (-10f) at 165
                    10f at 225
                    (-4f) at 280
                    0f at 340
                },
            )
            wrongFlashAlpha.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
        } else {
            shakeOffsetX.snapTo(0f)
            wrongFlashAlpha.snapTo(0f)
        }
    }

    // Pause main player once on entering the game, and refresh Daily anti-cheat state.
    LaunchedEffect(Unit) {
        currentOnStopLibraryPlayback()
        if (vm.selectedMode == null) {
            vm.refreshDailyState(LocalDate.now().toString())
        }
    }

    LaunchedEffect(localOnly) {
        vm.handleLocalOnlyEnforced(localOnly, currentOnStopLibraryPlayback)
    }

    val currentTrack = vm.currentTrack

    // Guard media notification & pause snippet on background without forfeiting or exiting on rotation.
    DisposableEffect(Unit) {
        IzDazzItNotificationGuard.active = true
        onDispose {
            IzDazzItNotificationGuard.active = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                vm.stopSnippet(currentOnStopLibraryPlayback)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun triggerExitOrBack() {
        val wasLobby = vm.selectedMode == null
        val armedNow = vm.handleExitOrBackTrigger(currentOnStopLibraryPlayback)
        if (armedNow) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        } else {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (wasLobby && !vm.showGame) {
                currentOnClose()
            }
        }
    }

    BackHandler {
        triggerExitOrBack()
    }

    fun handleSubmitGuess() {
        vm.submitGuess(
            onStopLibrary = currentOnStopLibraryPlayback,
            onWin = { tier ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.sfx.playWin(tier)
            },
            onWrong = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.sfx.playWrong()
            },
        )
    }

    fun handleSkipOrAdvance() {
        vm.skipStepOrRound(
            localOnly = localOnly,
            onPlayLibraryTrack = onPlayLibraryTrack,
            onSeekLibraryTrack = onSeekLibraryTrack,
            onStopLibrary = currentOnStopLibraryPlayback,
            isLibraryTrackPlaying = isLibraryTrackPlaying,
            onRecap = { descriptor ->
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.sfx.playRecap(descriptor.tier)
            },
            onSkip = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.sfx.playSkip()
            },
        )
    }

    val gameScroll = rememberScrollState()
    LaunchedEffect(vm.selectedMode, vm.roundIndex, vm.sessionComplete, vm.isLoadingPool, isLandscape) {
        gameScroll.scrollTo(0)
    }

    val selectedMode = vm.selectedMode
    val stageAccent = if (vm.isDailyMode || selectedMode == null) colors.accent else selectedMode.accent
    val topBackdrop = lerp(colors.groupedBackground, stageAccent, if (colors.isDark) 0.12f else 0.06f)
    val modeLabel = if (vm.isDailyMode) "Daily Challenge" else selectedMode?.title.orEmpty()
    val dailyDateDisplay = remember(vm.activeDayKey) { formatDailyDate(vm.activeDayKey) }
    val currentGrade = vm.currentGrade

    val hudBestLabel = if (vm.isDailyMode) {
        if (vm.dailyIsScoredRun) "TODAY" else "MODE"
    } else {
        "BEST"
    }
    val hudBestValue = if (vm.isDailyMode) {
        if (vm.dailyIsScoredRun) (vm.dailyBest?.let { "${it.score}" } ?: "—") else "PRAC"
    } else {
        vm.bestGrade
    }
    val hudBestColor = if (vm.isDailyMode) {
        when {
            !vm.dailyIsScoredRun -> colors.secondaryLabel
            vm.dailyBest != null -> colors.accent
            else -> colors.secondaryLabel
        }
    } else {
        izGradeColor(vm.bestGrade, colors)
    }

    val armedExitLabel = if (vm.isDailyMode && vm.dailyIsScoredRun) "Forfeit?" else "Tap to exit"

    val autocompleteMatches = remember(vm.guessText, vm.suggestionPool, vm.pool, vm.revealed) {
        val q = vm.guessText.trim().lowercase(Locale.US)
        if (vm.revealed || q.length < 2) emptyList()
        else vm.suggestionPool.ifEmpty { vm.pool }.asSequence()
            .filter {
                it.title.lowercase(Locale.US).contains(q) ||
                    it.artist.lowercase(Locale.US).contains(q)
            }
            .distinctBy { "${it.title.lowercase(Locale.US)}|${it.artist.lowercase(Locale.US)}" }
            .take(if (isLandscape) 3 else 4).toList()
    }

    @Composable
    fun timelineBlock(target: QuizTrack) {
        IzProgressiveTimeline(
            stepsMs = IZ_SNIPPET_STEPS_MS,
            stepLabels = IZ_SNIPPET_LABELS,
            shortLabels = IZ_SNIPPET_SHORT_LABELS,
            stepIndex = vm.stepIndex,
            skipPulseToken = vm.skipPulseToken,
            revealed = vm.revealed,
            won = vm.lastRoundWon,
            activePlaybackMs = vm.activePlaybackMs,
            activeClipProgress = vm.activeClipProgress,
            isPreparing = vm.isPreparingRound,
            isAudioReady = vm.isRoundAudioReady,
            isBuffering = vm.isBuffering,
            isPlayingSnippet = vm.isPlayingSnippet,
            showStartToggle = target.previewUrl.isNullOrBlank() && vm.rival == null,
            previewClipMode = vm.previewClipMode,
            accent = stageAccent,
            isTiny = isTiny,
            colors = colors,
            animate = animate,
            onToggleStartMode = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                vm.sfx.playTap()
                vm.togglePreviewClipMode(currentOnStopLibraryPlayback)
            },
            onPlayStop = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (vm.isPlayingSnippet || vm.isBuffering) {
                    vm.stopSnippet(currentOnStopLibraryPlayback)
                } else {
                    val endMs = if (vm.revealed) IZ_SNIPPET_STEPS_MS.last() else IZ_SNIPPET_STEPS_MS[vm.stepIndex]
                    vm.playCurrentSnippet(
                        startMs = 0L,
                        endMs = endMs,
                        localOnly = localOnly,
                        onPlayLibraryTrack = onPlayLibraryTrack,
                        onSeekLibraryTrack = onSeekLibraryTrack,
                        onStopLibrary = currentOnStopLibraryPlayback,
                        isLibraryTrackPlaying = isLibraryTrackPlaying,
                    )
                }
            },
            onPlaySegment = { segIdx ->
                if (segIdx <= vm.stepIndex || vm.revealed) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val segStart = if (segIdx == 0) 0L else IZ_SNIPPET_STEPS_MS[segIdx - 1]
                    val segEnd = IZ_SNIPPET_STEPS_MS[segIdx]
                    vm.playCurrentSnippet(
                        startMs = segStart,
                        endMs = segEnd,
                        localOnly = localOnly,
                        onPlayLibraryTrack = onPlayLibraryTrack,
                        onSeekLibraryTrack = onSeekLibraryTrack,
                        onStopLibrary = currentOnStopLibraryPlayback,
                        isLibraryTrackPlaying = isLibraryTrackPlaying,
                    )
                }
            },
        )
    }

    @Composable
    fun revealCardBlock(target: QuizTrack) {
        // A new round drops the old card at once. Fading it out would show the next answer.
        key(vm.roundIndex, target.title, target.artist) {
            AnimatedVisibility(
                visible = vm.revealed,
                enter = if (animate) {
                    fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = higSnappySpring())
                } else {
                    fadeIn(snap())
                },
                exit = if (animate) fadeOut(tween(120)) else fadeOut(snap()),
            ) {
                IzRevealFeedbackCard(
                    title = target.title,
                    artist = target.artist,
                    album = target.album,
                    artworkUrl = target.artworkUrl,
                    localUri = target.libraryTrack?.uri,
                    won = vm.lastRoundWon,
                    stepLabel = IZ_SNIPPET_LABELS[vm.stepIndex],
                    pointsDelta = vm.lastRoundPoints,
                    currentStreak = vm.session.streak,
                    roundIndex = vm.roundIndex,
                    totalRounds = vm.pool.size,
                    colors = colors,
                    isTiny = isTiny,
                )
            }
        }
    }

    // Suggestions grow above the answer and push it down, so follow it while typing.
    val answer = remember { BringIntoViewRequester() }
    var answering by remember { mutableStateOf(false) }
    val below = with(LocalDensity.current) { (if (isLandscape) 56.dp else 128.dp).toPx() }
    LaunchedEffect(answering, below) {
        if (answering) snapshotFlow { gameScroll.maxValue to gameScroll.viewportSize }
            .collectLatest { answer.bringIntoView(Rect(0f, 0f, 1f, below)) }
    }

    @Composable
    fun guessControlsBlock() {
        Column(verticalArrangement = Arrangement.spacedBy(if (isTiny || isLandscape) 6.dp else 10.dp)) {
            AnimatedVisibility(
                visible = autocompleteMatches.isNotEmpty(),
                enter = if (animate) expandVertically(higSmoothSpring()) + fadeIn(tween(140)) else fadeIn(snap()),
                exit = if (animate) shrinkVertically(higSmoothSpring()) + fadeOut(tween(100)) else fadeOut(snap()),
            ) {
                val menuShape = ContinuousRoundedShape(HigRadius.group)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(menuShape)
                        .background(colors.secondaryGroupedBackground, menuShape)
                        .border(higHairline(), colors.separator.copy(alpha = 0.50f), menuShape),
                ) {
                    autocompleteMatches.forEachIndexed { idx, match ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = HigSpacing.minTouch)
                                .higPressable(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        vm.sfx.playTap()
                                        vm.guessText = match.title
                                    },
                                    role = Role.Button,
                                    pressedScale = 0.99f,
                                )
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .semantics(mergeDescendants = true) {},
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = match.title,
                                style = HigType.subheadline.copy(fontWeight = FontWeight.Medium),
                                color = colors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (match.artist.isNotBlank()) {
                                Text(
                                    text = match.artist,
                                    style = HigType.caption1,
                                    color = colors.secondaryLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (idx < autocompleteMatches.lastIndex) {
                            HorizontalDivider(thickness = higHairline(), color = colors.separator.copy(alpha = 0.35f))
                        }
                    }
                }
            }

            OutlinedTextField(
                value = vm.guessText,
                onValueChange = { vm.guessText = it },
                placeholder = {
                    Text(
                        text = "Song title or artist…",
                        style = HigType.subheadline,
                        color = colors.secondaryLabel,
                    )
                },
                singleLine = true,
                enabled = !vm.revealed,
                shape = ContinuousRoundedShape(HigRadius.control),
                textStyle = HigType.subheadline.copy(color = colors.label),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = stageAccent,
                    unfocusedBorderColor = colors.separator.copy(alpha = 0.55f),
                    disabledBorderColor = colors.separator.copy(alpha = 0.25f),
                    focusedTextColor = colors.label,
                    unfocusedTextColor = colors.label,
                    disabledTextColor = colors.tertiaryLabel,
                    cursorColor = stageAccent,
                    focusedContainerColor = colors.secondaryGroupedBackground,
                    unfocusedContainerColor = colors.secondaryGroupedBackground,
                    disabledContainerColor = colors.secondaryGroupedBackground.copy(alpha = 0.5f),
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { handleSubmitGuess() }),
                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(answer)
                    .onFocusChanged { answering = it.isFocused },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1),
            ) {
                if (vm.revealed) {
                    IzActionButton(
                        text = if (vm.roundIndex < vm.pool.lastIndex) "Next Song" else "View Recap",
                        leadingIcon = Icons.Outlined.SkipNext,
                        onClick = { handleSkipOrAdvance() },
                        accent = stageAccent,
                        isTiny = isTiny,
                        isFilled = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    IzActionButton(
                        text = if (vm.stepIndex < IZ_SNIPPET_STEPS_MS.lastIndex) "Skip" else "Reveal",
                        leadingIcon = Icons.Outlined.SkipNext,
                        onClick = { handleSkipOrAdvance() },
                        accent = stageAccent,
                        isTiny = isTiny,
                        isFilled = false,
                        isTinted = false,
                        modifier = Modifier.weight(1f),
                    )
                    IzActionButton(
                        text = "Submit",
                        onClick = { handleSubmitGuess() },
                        accent = stageAccent,
                        enabled = vm.guessText.isNotBlank() && !vm.roundScored,
                        isTiny = isTiny,
                        isFilled = true,
                        modifier = Modifier.weight(1.35f),
                    )
                }
            }

            if (!vm.feedback.isNullOrBlank()) {
                Text(
                    text = vm.feedback.orEmpty(),
                    style = HigType.footnote,
                    color = if (vm.revealed && vm.lastRoundWon) {
                        izReadableColor(colors.systemGreen, colors.groupedBackground)
                    } else {
                        colors.secondaryLabel
                    },
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(900f)
            .background(
                Brush.verticalGradient(
                    listOf(topBackdrop, colors.groupedBackground, colors.groupedBackground),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        if (!deepPerf) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            stageAccent.copy(alpha = if (colors.isDark) 0.14f else 0.09f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.22f),
                        radius = size.width * 0.80f,
                    ),
                    radius = size.width * 0.80f,
                    center = Offset(size.width * 0.5f, size.height * 0.22f),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (isLandscape) 1_120.dp else adaptive.contentMaxWidth)
                .verticalScroll(gameScroll)
                .padding(
                    horizontal = adaptive.horizontalPadding,
                    vertical = if (isTiny || isLandscape) HigSpacing.x1 else 14.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (isTiny || isLandscape) HigSpacing.x1 else 12.dp),
        ) {
            // Wayfinding header: title + concise subtitle + SFX mute toggle + 5s red shake confirm exit
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedMode == null) "Iz Dazz It?" else modeLabel,
                        style = (if (isTiny || isLandscape) HigType.title2 else HigType.title1).copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                        ),
                        color = colors.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when {
                            selectedMode == null -> "Guess tracks from 9 clip tiers (0.01s–30s)"
                            vm.sessionComplete -> if (vm.isDailyMode) dailyDateDisplay else "Round summary"
                            vm.pool.isNotEmpty() -> {
                                val base = "Round ${vm.roundIndex + 1} of ${vm.pool.size}"
                                if (vm.isDailyMode) {
                                    val tag = if (vm.dailyIsScoredRun) dailyDateDisplay else "Practice"
                                    "$tag, $base"
                                } else base
                            }
                            else -> "Preparing tracks…"
                        },
                        style = if (isTiny || isLandscape) HigType.caption1 else HigType.footnote,
                        color = colors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.toggleSfxMuted()
                    },
                    modifier = Modifier
                        .size(HigSpacing.minTouch)
                        .clip(CircleShape)
                        .background(colors.fill),
                ) {
                    Icon(
                        imageVector = if (vm.sfxMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                        contentDescription = if (vm.sfxMuted) "Unmute game sound effects" else "Mute game sound effects",
                        tint = if (vm.sfxMuted) colors.secondaryLabel else colors.label,
                        modifier = Modifier.size(20.dp),
                    )
                }

                IzConfirmExitButton(
                    armed = vm.exitArmed,
                    isActiveGame = selectedMode != null,
                    armedLabel = armedExitLabel,
                    colors = colors,
                    animate = animate,
                    onClick = { triggerExitOrBack() },
                )
            }

            if (selectedMode == null) {
                val dailyHero: @Composable () -> Unit = {
                    IzDailyHeroCard(
                        formattedDate = dailyDateDisplay,
                        availableCount = minOf(localById.size, IZ_ROUNDS_PER_GAME),
                        stepCount = IZ_SNIPPET_STEPS_MS.size,
                        dailyBest = vm.dailyBest,
                        dailyAttemptState = vm.dailyAttemptState,
                        dailyNotice = vm.dailyNotice,
                        isTiny = isTiny,
                        colors = colors,
                        onPlayDaily = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.sfx.playTap()
                            vm.startDailyChallenge(localById, currentOnStopLibraryPlayback)
                        },
                    )
                }
                val modesList: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "MODES",
                                style = HigType.caption2.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 1.0.sp,
                                ),
                                color = izTertiaryInk(colors, topBackdrop),
                            )
                            if (vm.bestGrade != "—") {
                                Text(
                                    text = "Best grade ${vm.bestGrade}",
                                    style = HigType.caption2.copy(fontWeight = FontWeight.SemiBold),
                                    color = izGradeColor(vm.bestGrade, colors),
                                )
                            }
                        }
                        SongChallengeStart(localTracks) { challenge, songs ->
                            vm.startMode(
                                mode = IzDazzItMode.LOCAL,
                                localTracks = localTracks,
                                customPlaylists = emptyList(),
                                onlineFallbackTracks = emptyList(),
                                localOnly = true,
                                innerTubeSession = null,
                                onStopLibrary = currentOnStopLibraryPlayback,
                                challenge = challenge,
                                challengeSongs = songs,
                            )
                        }
                        MatchStart { hook ->
                            vm.startMode(
                                mode = IzDazzItMode.LOCAL,
                                localTracks = localTracks,
                                customPlaylists = emptyList(),
                                onlineFallbackTracks = emptyList(),
                                localOnly = true,
                                innerTubeSession = null,
                                onStopLibrary = currentOnStopLibraryPlayback,
                                localChallengeHook = hook,
                            )
                        }
                        IzModeListSection(
                            modes = availableQuizModes(localOnly),
                            isTiny = isTiny,
                            colors = colors,
                            onSelectMode = { mode ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.sfx.playTap()
                                vm.startMode(
                                    mode = mode,
                                    localTracks = localTracks,
                                    customPlaylists = customPlaylists,
                                    onlineFallbackTracks = onlineFallbackTracks,
                                    localOnly = localOnly,
                                    innerTubeSession = innerTubeSession,
                                    onStopLibrary = currentOnStopLibraryPlayback,
                                )
                            },
                        )
                    }
                }
                if (isLandscape) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(modifier = Modifier.weight(0.50f)) { dailyHero() }
                        Box(modifier = Modifier.weight(0.50f)) { modesList() }
                    }
                } else {
                    dailyHero()
                    modesList()
                }
            } else if (vm.isLoadingPool) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(220.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(color = stageAccent)
                        Text(
                            text = "Loading tracks…",
                            style = HigType.subheadline,
                            color = colors.secondaryLabel,
                        )
                    }
                }
            } else if (vm.sessionComplete) {
                val shareLabel = if (vm.isDailyMode) "Daily Challenge (${vm.activeDayKey})" else modeLabel
                val unscoredTag = when {
                    vm.isDailyMode && !vm.dailyIsScoredRun && vm.dailyAttemptState == IzDailyAttemptState.FORFEITED ->
                        "Practice after forfeit"
                    vm.isDailyMode && !vm.dailyIsScoredRun ->
                        "Unscored Practice"
                    else -> null
                }
                val recapDescriptor = remember(vm.session) { classifyIzRecap(vm.session) }
                val shareText = remember(shareLabel, vm.session, currentGrade, unscoredTag) {
                    izBuildSpoilerFreeShare(
                        modeLabel = shareLabel,
                        session = vm.session,
                        grade = currentGrade,
                        stepLabels = IZ_SNIPPET_LABELS,
                        stepCount = IZ_SNIPPET_STEPS_MS.size,
                        unscoredTag = unscoredTag,
                    )
                }
                IzRecapCard(
                    modeLabel = modeLabel,
                    dateLabel = if (vm.isDailyMode) dailyDateDisplay else null,
                    session = vm.session,
                    grade = currentGrade,
                    descriptor = recapDescriptor,
                    isDaily = vm.isDailyMode,
                    dailyIsScoredRun = vm.dailyIsScoredRun,
                    dailyAttemptState = vm.dailyAttemptState,
                    dailyBest = vm.dailyBest,
                    isNewDailyBest = vm.isNewDailyBest,
                    stepCount = IZ_SNIPPET_STEPS_MS.size,
                    sharePreview = shareText,
                    recapRevealToken = vm.recapRevealToken,
                    colors = colors,
                    isTiny = isTiny,
                    isLandscape = isLandscape,
                    animate = animate,
                    onShare = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.sfx.playTap()
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Iz Dazz It? $shareLabel")
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(intent, "Share recap"))
                        }.onFailure {
                            vm.feedback = "No share app available on this device."
                        }
                    },
                    onReplay = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.sfx.playTap()
                        if (vm.isDailyMode) {
                            vm.startDailyChallenge(localById, currentOnStopLibraryPlayback)
                        } else {
                            vm.startMode(
                                mode = selectedMode,
                                localTracks = localTracks,
                                customPlaylists = customPlaylists,
                                onlineFallbackTracks = onlineFallbackTracks,
                                localOnly = localOnly,
                                innerTubeSession = innerTubeSession,
                                localChallengeHook = vm.challengeHook,
                                onStopLibrary = currentOnStopLibraryPlayback,
                            )
                        }
                    },
                    onBackToModes = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.sfx.playTap()
                        vm.exitToLobby(currentOnStopLibraryPlayback)
                    },
                )
                if (!vm.isDailyMode && selectedMode == IzDazzItMode.LOCAL) {
                    SongChallengeRecap(vm.rival, remember(vm.pool, vm.session, vm.previewClipMode) {
                        SongChallenge.from(vm.previewClipMode, vm.pool.map { it.title to it.artist }, vm.session.history)
                    })
                }
                if (!vm.feedback.isNullOrBlank()) {
                    Text(
                        text = vm.feedback.orEmpty(),
                        style = HigType.footnote,
                        color = colors.secondaryLabel,
                    )
                }
            } else if (currentTrack == null) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = HigSpacing.x3),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = vm.feedback ?: "No tracks available for this mode.",
                        style = HigType.subheadline,
                        color = colors.secondaryLabel,
                    )
                    IzActionButton(
                        text = "Back to Modes",
                        onClick = { vm.exitToLobby(currentOnStopLibraryPlayback) },
                        accent = stageAccent,
                        isTiny = isTiny,
                        isFilled = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else if (isLandscape) {
                // Dedicated two-column Landscape layout (left: HUD + Timeline + Reveal + Burst; right: 2-col 9-slot History + Controls)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(HigSpacing.x2),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(modifier = Modifier.weight(0.52f)) {
                        Column(verticalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
                            IzHudStrip(
                                session = vm.session,
                                currentGrade = currentGrade,
                                bestLabel = hudBestLabel,
                                bestValue = hudBestValue,
                                bestValueColor = hudBestColor,
                                isTiny = true,
                                colors = colors,
                                animate = animate,
                            )
                            timelineBlock(currentTrack)
                            revealCardBlock(currentTrack)
                        }
                        if (vm.revealed && vm.lastRoundWon) {
                            IzWinBurstOverlay(
                                triggerToken = vm.winBurstToken,
                                tier = vm.lastWinningTier,
                                points = vm.lastRoundPoints ?: 0,
                                accent = stageAccent,
                                colors = colors,
                                animate = animate,
                                modifier = Modifier.matchParentSize(),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(0.48f),
                        verticalArrangement = Arrangement.spacedBy(HigSpacing.x1),
                    ) {
                        IzGuessHistory(
                            stepLabels = IZ_SNIPPET_LABELS,
                            guessHistory = vm.guessHistory,
                            revealed = vm.revealed,
                            correctTitle = currentTrack.title,
                            won = vm.lastRoundWon,
                            winningSlotIndex = vm.winningSlotIndex,
                            accent = stageAccent,
                            shakeOffsetX = shakeOffsetX.value,
                            wrongFlashAlpha = wrongFlashAlpha.value,
                            isTiny = true,
                            compactGrid = true,
                            colors = colors,
                            animate = animate,
                        )
                        guessControlsBlock()
                    }
                }
            } else {
                // Portrait (including 480x640 compact DAP)
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(if (isTiny) 8.dp else 10.dp),
                    ) {
                        IzHudStrip(
                            session = vm.session,
                            currentGrade = currentGrade,
                            bestLabel = hudBestLabel,
                            bestValue = hudBestValue,
                            bestValueColor = hudBestColor,
                            isTiny = isTiny,
                            colors = colors,
                            animate = animate,
                        )
                        IzGuessHistory(
                            stepLabels = IZ_SNIPPET_LABELS,
                            guessHistory = vm.guessHistory,
                            revealed = vm.revealed,
                            correctTitle = currentTrack.title,
                            won = vm.lastRoundWon,
                            winningSlotIndex = vm.winningSlotIndex,
                            accent = stageAccent,
                            shakeOffsetX = shakeOffsetX.value,
                            wrongFlashAlpha = wrongFlashAlpha.value,
                            isTiny = isTiny,
                            compactGrid = false,
                            colors = colors,
                            animate = animate,
                        )
                        revealCardBlock(currentTrack)
                        timelineBlock(currentTrack)
                        guessControlsBlock()
                    }
                    if (vm.revealed && vm.lastRoundWon) {
                        IzWinBurstOverlay(
                            triggerToken = vm.winBurstToken,
                            tier = vm.lastWinningTier,
                            points = vm.lastRoundPoints ?: 0,
                            accent = stageAccent,
                            colors = colors,
                            animate = animate,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
            }
        }
    }
}
