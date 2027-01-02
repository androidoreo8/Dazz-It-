package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.ShuffleOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.ui.components.rateSongOnHold
import app.dazzit.player.ui.components.roomTransport
import app.dazzit.player.ui.transportLocked
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import app.dazzit.player.dap.dapButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.ModeSwipeAction
import app.dazzit.player.data.PlaySwipeAction
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.PlaybackMode
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.applePressScale
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.litByVideo
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.abs

/** Optional focus requester targeting the player's Play button when opened by wheel or keys. */
internal val LocalPlayFocusRequester = androidx.compose.runtime.staticCompositionLocalOf<FocusRequester?> { null }

/** The round plate under every small player button. It takes its light from a playing clip. */
internal fun Modifier.playerButtonPlate(ink: Color): Modifier = this
    .background(ink.copy(alpha = 0.12f), CircleShape)
    .border(Dp.Hairline, ink.copy(alpha = 0.18f), CircleShape)
    .litByVideo(CircleShape)

/** Let screen readers and DAP keys operate the same tap as the touch gesture. */
internal fun Modifier.actsAsButton(onPress: () -> Unit): Modifier = dapButton(onPress).semantics(mergeDescendants = true) {
    role = Role.Button
    onClick { onPress(); true }
}

/** The one row of buttons every player shares: page, queue, order and play, with their swipes. */
@Composable
internal fun PlayerTransportBar(
    uiState: DazzitUiState,
    faded: Boolean,
    barAlpha: () -> Float,
    isSplitLandscape: Boolean,
    onNavigateHome: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateEq: () -> Unit,
    onNavigateProbe: () -> Unit,
    onNavigateSettings: () -> Unit,
    onToggleLyrics: () -> Unit,
    onStopAndReset: () -> Unit,
    onRestartTrack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onCyclePlaybackMode: (Int) -> Unit,
    onOpenQueue: () -> Unit,
    onClearQueue: () -> Unit,
    onOpenMixer: () -> Unit,
    onOpenAbCompare: () -> Unit,
    playRequested: Boolean = uiState.isPlaying,
) {
    val settings = uiState.settings
    val adaptive = LocalDazzitAdaptive.current
    val motion = LocalDazzitMotion.current
    val extraActions = LocalPlayerExtraActions.current
    val layoutPrefs = rememberPlayerControlLayoutPrefs()
    val latestOpenQueue by rememberUpdatedState(onOpenQueue)
    val latestOpenAbCompare by rememberUpdatedState(onOpenAbCompare)
    val latestOpenMixer by rememberUpdatedState(onOpenMixer)
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val navTarget = settings.playerNavButtonTarget
    val latestSwipeUp by rememberUpdatedState(settings.playSwipeUpAction)
    val latestSwipeDown by rememberUpdatedState(settings.playSwipeDownAction)
    val latestModeSwipeLeft by rememberUpdatedState(settings.modeSwipeLeftAction)
    val latestModeSwipeRight by rememberUpdatedState(settings.modeSwipeRightAction)
    val locked = uiState.transportLocked
    val latestOnTogglePlayPause by rememberUpdatedState<() -> Unit>(if (locked) ({}) else onTogglePlayPause)
    val latestOnSkipPrevious by rememberUpdatedState<() -> Unit>(if (locked) ({}) else onSkipPrevious)
    val latestOnSkipNext by rememberUpdatedState<() -> Unit>(if (locked) ({}) else onSkipNext)
    val latestOnToggleLyrics by rememberUpdatedState(onToggleLyrics)
    val latestOnStopAndReset by rememberUpdatedState<() -> Unit>(if (locked) ({}) else onStopAndReset)
    val latestOnRestartTrack by rememberUpdatedState<() -> Unit>(if (locked) ({}) else onRestartTrack)
    val latestOnNavigateLibrary by rememberUpdatedState(onNavigateLibrary)
    val latestOnNavigateEq by rememberUpdatedState(onNavigateEq)
    val latestOnNavigateProbe by rememberUpdatedState(onNavigateProbe)
    val latestPidazzIt by rememberUpdatedState(app.dazzit.player.ui.components.LocalPidazzItTrigger.current)
    val latestOnCycleMode by rememberUpdatedState(onCyclePlaybackMode)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .wakeOnly(faded)
            .graphicsLayer { alpha = barAlpha() }
            .padding(top = 4.dp, bottom = 4.dp + layoutPrefs.swipeBottomDp.dp, end = 4.dp),
    ) {
        val anchor = layoutPrefs.swipeAnchor
        val minimizeClearance = if (layoutPrefs.minAnchor == 0 && !isSplitLandscape) 56.dp else 0.dp
        val layout = TransportLayout(maxWidth, isSplitLandscape, anchor, layoutPrefs.swipeEdgeDp.dp,
            minimizeClearance, adaptive.transportButtonSize, adaptive.playButtonSize, 3,
            navTarget != app.dazzit.player.data.PlayerNavButtonTarget.OFF)
        val navBtnSize = layout.button
        if (layout.showNav) {
            PlayerNavTargetButton(
                target = navTarget,
                onClick = {
                    executePlayerNavTarget(
                        target = navTarget,
                        onNavigateHome = onNavigateHome,
                        onNavigateLibrary = onNavigateLibrary,
                        onNavigateEq = onNavigateEq,
                        onNavigateProbe = onNavigateProbe,
                        onNavigateSettings = onNavigateSettings,
                        extraActions = extraActions,
                    )
                },
                modifier = Modifier
                    .align(layout.nav)
                    .padding(start = if (layout.nav == Alignment.CenterStart) minimizeClearance else 0.dp)
                    .size(navBtnSize)
                    .zIndex(2f),
            )
        }

        // Right: Queue Flick, Mode Flick & Play/Pause Flick
        Row(
            modifier = Modifier
                .align(layout.buttons)
                .transportLine()
                .padding(
                    start = if (anchor == 0) minimizeClearance + layout.gap else 0.dp,
                    end = if (anchor == 2) layout.gap else 0.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(layout.spacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QueueFlickButton(
                size = navBtnSize,
                tapAction = settings.queueTapAction,
                swipeUp = settings.queueSwipeUpAction,
                swipeDown = settings.queueSwipeDownAction,
                swipeLeft = settings.queueSwipeLeftAction,
                swipeRight = settings.queueSwipeRightAction,
                onOpenQueue = onOpenQueue,
                onClearQueue = onClearQueue,
                onCycleMode = { latestOnCycleMode(1) },
                onSkipPrevious = latestOnSkipPrevious,
                onSkipNext = latestOnSkipNext,
                onToggleLyrics = latestOnToggleLyrics,
                onOpenLibrary = latestOnNavigateLibrary,
                onOpenEq = latestOnNavigateEq,
                onOpenAbCompare = onOpenAbCompare,
            )
            val deepPerf = LocalDeepPerformanceMode.current
            val animateTransport = motion.enabled && !deepPerf
            var modeDragX by remember { mutableFloatStateOf(0f) }
            var modeDragY by remember { mutableFloatStateOf(0f) }
            val modeOffsetX by animateFloatAsState(
                targetValue = if (animateTransport) transportRubberBand(modeDragX, 26f) else 0f,
                animationSpec = if (animateTransport) app.dazzit.player.ui.hig.higSnappySpring() else snap(),
                label = "modeFlickX",
            )
            val modeOffsetY by animateFloatAsState(
                targetValue = if (animateTransport) transportRubberBand(modeDragY, 26f) else 0f,
                animationSpec = if (animateTransport) app.dazzit.player.ui.hig.higSnappySpring() else snap(),
                label = "modeFlickY",
            )
            val modeIcon = when (uiState.playbackMode) {
                PlaybackMode.SMART_SHUFFLE -> Icons.Outlined.ShuffleOn
                PlaybackMode.SMART_DJ -> Icons.Outlined.AutoAwesome
                PlaybackMode.SHUFFLE -> Icons.Outlined.Shuffle
                PlaybackMode.REPEAT_ALL -> Icons.Outlined.Repeat
                PlaybackMode.REPEAT_ONE -> Icons.Outlined.RepeatOne
                PlaybackMode.SEQUENTIAL -> Icons.AutoMirrored.Outlined.QueueMusic
            }
            fun tapMode() {
                emitPlayerSfx(PlayerUiSfx.UI_TICK)
                when (settings.shuffleTapAction) {
                    app.dazzit.player.data.TransportTapAction.DEFAULT,
                    app.dazzit.player.data.TransportTapAction.CYCLE_MODE -> latestOnCycleMode(1)
                    app.dazzit.player.data.TransportTapAction.OPEN_QUEUE,
                    app.dazzit.player.data.TransportTapAction.OPEN_HISTORY -> latestOpenQueue()
                    app.dazzit.player.data.TransportTapAction.TOGGLE_LYRICS -> latestOnToggleLyrics()
                    app.dazzit.player.data.TransportTapAction.OPEN_LIBRARY -> latestOnNavigateLibrary()
                    app.dazzit.player.data.TransportTapAction.OPEN_EQ -> latestOnNavigateEq()
                    app.dazzit.player.data.TransportTapAction.OPEN_AB_COMPARE -> latestOpenAbCompare()
                    app.dazzit.player.data.TransportTapAction.NONE -> Unit
                }
            }
            val latestTapMode by rememberUpdatedState { tapMode() }
            Box(
                modifier = Modifier
                    .size(navBtnSize)
                    .roomTransport(uiState.widditPlayback.followsHost)
                    .graphicsLayer {
                        if (animateTransport) {
                            translationX = modeOffsetX
                            translationY = modeOffsetY
                        }
                    }
                    .applePressScale(0.92f)
                    .clip(CircleShape)
                    .playerButtonPlate(MaterialTheme.colorScheme.onSurface)
                    .actsAsButton { latestTapMode() }
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { latestTapMode() })
                    }
                    .pointerInput(Unit) {
                        val tracker = VelocityTracker()
                        val slopPx = 10.dp.toPx()
                        val vertDistPx = 22.dp.toPx()
                        val horizDistPx = 26.dp.toPx()
                        val flickVelPx = 420.dp.toPx()
                        detectDragGestures(
                            onDragStart = {
                                tracker.resetTracking()
                                modeDragX = 0f
                                modeDragY = 0f
                            },
                            onDragCancel = {
                                modeDragX = 0f
                                modeDragY = 0f
                            },
                            onDrag = { change, drag ->
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                modeDragX += drag.x
                                modeDragY += drag.y
                            },
                            onDragEnd = {
                                val vel = tracker.calculateVelocity()
                                if (abs(modeDragY) > slopPx && abs(modeDragY) >= abs(modeDragX) &&
                                    (abs(modeDragY) > vertDistPx || abs(vel.y) > flickVelPx)
                                ) {
                                    emitPlayerSfx(PlayerUiSfx.UI_TICK)
                                    latestOnCycleMode(if (modeDragY < 0f) 1 else -1)
                                } else if (abs(modeDragX) > slopPx && abs(modeDragX) > abs(modeDragY) &&
                                    (abs(modeDragX) > horizDistPx || abs(vel.x) > flickVelPx)
                                ) {
                                    val action = if (modeDragX < 0f) latestModeSwipeLeft else latestModeSwipeRight
                                    when (action) {
                                        ModeSwipeAction.UNASSIGNED -> Unit
                                        ModeSwipeAction.PREVIOUS_TRACK -> latestOnSkipPrevious()
                                        ModeSwipeAction.NEXT_TRACK -> latestOnSkipNext()
                                        ModeSwipeAction.TOGGLE_PLAY_PAUSE -> latestOnTogglePlayPause()
                                        ModeSwipeAction.TOGGLE_LYRICS -> latestOnToggleLyrics()
                                        ModeSwipeAction.STOP_AND_RESET -> latestOnStopAndReset()
                                        ModeSwipeAction.RESTART_TRACK -> latestOnRestartTrack()
                                        ModeSwipeAction.OPEN_LIBRARY -> latestOnNavigateLibrary()
                                        ModeSwipeAction.OPEN_EQ -> latestOnNavigateEq()
                                        ModeSwipeAction.OPEN_PROBE -> latestOnNavigateProbe()
                                        ModeSwipeAction.OPEN_DIXXIT -> latestOpenMixer()
                                        ModeSwipeAction.PIDAZZ_IT -> latestPidazzIt()
                                    }
                                }
                                modeDragX = 0f
                                modeDragY = 0f
                            },
                        )
                    }
                    .testTag("mode_flick_button"),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = modeIcon,
                    transitionSpec = {
                        if (!animateTransport) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (scaleIn(motion.microSpringSpec(), initialScale = 0.78f) + fadeIn(motion.microSpringSpec())) togetherWith
                                (scaleOut(motion.microSpringSpec(), targetScale = 0.78f) + fadeOut(motion.microSpringSpec()))
                        }
                    },
                    label = "modeIconTransition",
                ) { icon ->
                    Icon(
                        imageVector = icon,
                        contentDescription = "Playback mode: ${uiState.playbackMode.label}",
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                }
            }

            val gameplay = when (settings.playerUiStyle) {
                PlayerUiStyle.DAZU_OSU -> settings.dazuVisualizerConfig.interactiveMode
                PlayerUiStyle.DAZHU_GD -> settings.dazhuVisualizerConfig.interactiveMode
                else -> false
            }
            var playDragX by remember { mutableFloatStateOf(0f) }
            var playDragY by remember { mutableFloatStateOf(0f) }
            val playFocus = LocalPlayFocusRequester.current
            Box(
                modifier = Modifier
                    .size(layout.primary)
                    .roomTransport(locked)
                    .applePressScale(0.92f)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .rateSongOnHold(enabled = !gameplay)
                    .then(playFocus?.let { Modifier.focusRequester(it) } ?: Modifier)
                    .actsAsButton { latestOnTogglePlayPause() }
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { latestOnTogglePlayPause() })
                    }
                    .pointerInput(Unit) {
                        val tracker = VelocityTracker()
                        val slopPx = 10.dp.toPx()
                        val flickDistPx = 26.dp.toPx()
                        val flickVelPx = 420.dp.toPx()
                        detectDragGestures(
                            onDragStart = {
                                tracker.resetTracking()
                                playDragX = 0f
                                playDragY = 0f
                            },
                            onDragCancel = {
                                playDragX = 0f
                                playDragY = 0f
                            },
                            onDrag = { change, drag ->
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                playDragX += drag.x
                                playDragY += drag.y
                            },
                            onDragEnd = {
                                val vel = tracker.calculateVelocity()
                                if (abs(playDragX) > slopPx && abs(playDragX) >= abs(playDragY) &&
                                    (abs(playDragX) > flickDistPx || abs(vel.x) > flickVelPx)
                                ) {
                                    // Right is forward, like the play button on the mini player.
                                    if (playDragX > 0f) latestOnSkipNext() else latestOnSkipPrevious()
                                } else if (abs(playDragY) > slopPx && abs(playDragY) > abs(playDragX) &&
                                    (abs(playDragY) > flickDistPx || abs(vel.y) > flickVelPx)
                                ) {
                                    val action = if (playDragY < 0f) latestSwipeUp else latestSwipeDown
                                    when (action) {
                                        PlaySwipeAction.UNASSIGNED -> Unit
                                        PlaySwipeAction.TOGGLE_LYRICS -> latestOnToggleLyrics()
                                        PlaySwipeAction.STOP_AND_RESET -> latestOnStopAndReset()
                                        PlaySwipeAction.RESTART_TRACK -> latestOnRestartTrack()
                                        PlaySwipeAction.OPEN_LIBRARY -> latestOnNavigateLibrary()
                                        PlaySwipeAction.OPEN_EQ -> latestOnNavigateEq()
                                        PlaySwipeAction.CYCLE_MODE -> latestOnCycleMode(1)
                                        PlaySwipeAction.OPEN_DIXXIT -> latestOpenMixer()
                                        PlaySwipeAction.PIDAZZ_IT -> latestPidazzIt()
                                    }
                                }
                                playDragX = 0f
                                playDragY = 0f
                            },
                        )
                    }
                    .testTag("play_flick_button"),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = playRequested,
                    transitionSpec = {
                        if (!motion.enabled) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            (scaleIn(motion.microSpringSpec(), initialScale = 0.72f) + fadeIn(motion.microSpringSpec())) togetherWith
                                (scaleOut(motion.microSpringSpec(), targetScale = 0.72f) + fadeOut(motion.microSpringSpec()))
                        }
                    },
                    label = "playIconTransition",
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(if (adaptive.isTinyScreen) 28.dp else 34.dp),
                    )
                }
            }
        }
    }
}
