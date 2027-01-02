package app.dazzit.player.ui.tv

import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewConfiguration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.*
import app.dazzit.player.ui.hig.*
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.wheel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Remotes can send these to the focused activity instead of the system media session. */
internal fun DazzitViewModel.handleTvMediaKey(event: KeyEvent): Boolean {
    val perform = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
    when (event.keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY -> if (perform) sessionTransport.onPlayFromSession()
        KeyEvent.KEYCODE_MEDIA_PAUSE -> if (perform) sessionTransport.onPauseFromSession()
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (perform) {
            if (uiState.value.isPlaying) sessionTransport.onPauseFromSession() else sessionTransport.onPlayFromSession()
        }
        KeyEvent.KEYCODE_MEDIA_NEXT -> if (perform) sessionTransport.onSkipNextFromSession()
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (perform) sessionTransport.onSkipPreviousFromSession()
        else -> return false
    }
    return true
}

internal fun tvSeek(position: Long, duration: Long, forward: Boolean, repeats: Int): Long {
    val step = when {
        repeats >= 16 -> 30_000L
        repeats >= 5 -> 10_000L
        else -> 5_000L
    }
    return (position + if (forward) step else -step).coerceIn(0L, duration.coerceAtLeast(0L))
}

internal data class TvPlayerControl(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val active: Boolean = false,
)

internal fun tvPlayerControls(
    isPlaying: Boolean,
    showLyrics: Boolean,
    isLiked: Boolean,
    fullScreen: Boolean,
): List<TvPlayerControl> = listOf(
    TvPlayerControl("previous", "Prev", Icons.Rounded.SkipPrevious),
    TvPlayerControl("play", if (isPlaying) "Pause" else "Play", if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, isPlaying),
    TvPlayerControl("next", "Next", Icons.Rounded.SkipNext),
    TvPlayerControl("queue", "Queue", Icons.AutoMirrored.Rounded.QueueMusic),
    TvPlayerControl("lyrics", "Lyrics", Icons.Rounded.Lyrics, showLyrics),
    TvPlayerControl("like", if (isLiked) "Liked" else "Like", if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, isLiked),
    TvPlayerControl("style", "Style", Icons.Rounded.Style),
    TvPlayerControl("fullscreen", if (fullScreen) "Exit" else "Full",
        if (fullScreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, fullScreen),
)

@Composable
internal fun TvPlayer(ui: DazzitUiState, vm: DazzitViewModel, page: WheelPage, host: WheelHost) {
    val state = host.state
    val track = ui.activeTrack
    if (track == null) {
        val choices = tvStartRows(ui, vm, host) + state.link(TvScreen.PLAYER_STYLE) +
            state.link(TvScreen.LIBRARY) + state.link(TvScreen.RECENT)
        TvList(page, choices) { row ->
            TvStartPanel(row, Modifier.fillMaxWidth(.45f).fillMaxHeight(), heading = page.title)
        }
        return
    }
    val position = vm.songPosition.collectAsStateWithLifecycle(vm.uiState.value.positionMs)
    var target by remember(track.id) { mutableStateOf<Long?>(null) }
    // Keep repeat bursts away from the decoder. Commit the last preview once.
    LaunchedEffect(track.id, target) {
        val at = target ?: return@LaunchedEffect
        delay(160)
        if (vm.uiState.value.activeTrack?.id == track.id) vm.seekTo(at)
        target = null
    }
    val shownUi = if (target != null) ui.copy(positionMs = target!!) else ui
    TvPlayerSurface(
        ui = shownUi,
        positionMs = target ?: position.value,
        onTogglePlayPause = { vm.togglePlayPause(true) },
        onPrevious = { vm.skipPrevious(true) },
        onNext = { vm.skipNext(true) },
        onSeekPreview = { forward, repeats ->
            if (ui.durationMs > 0L) {
                target = tvSeek(target ?: position.value, ui.durationMs, forward, repeats)
            }
        },
        onOpenQueue = { state.push(WheelPage(WheelKind.QUEUE, "Queue")) },
        onToggleLyrics = vm::toggleLyrics,
        onToggleLike = { vm.tapLikeTrack(track) },
        onOpenStylePicker = { state.open(TvScreen.PLAYER_STYLE) },
        onOpenSongMenu = { state.push(WheelPage(WheelKind.ACTIONS, track.title, tracks = listOf(track))) },
        deck = {
            NowPlayingDeckHost(
                uiState = shownUi,
                vm = vm,
                onOpenAudioFile = {},
                onLoadLrcFile = {},
                onMinimize = { state.pop() },
                onNavigateHome = { state.toRoot() },
                onNavigateLibrary = { state.open(TvScreen.LIBRARY) },
                onNavigateEq = { state.open(TvScreen.SOUND) },
                onNavigateProbe = { state.open(TvScreen.OUTPUT) },
                onNavigateSettings = { state.open(TvScreen.SETTINGS) },
                onViewLocalMetadata = { _, _ -> },
            )
        },
    )
}

@Composable
internal fun TvPlayerSurface(
    ui: DazzitUiState,
    positionMs: Long,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekPreview: (forward: Boolean, repeats: Int) -> Unit,
    onOpenQueue: () -> Unit,
    onToggleLyrics: () -> Unit,
    onToggleLike: () -> Unit,
    onOpenStylePicker: () -> Unit,
    onOpenSongMenu: () -> Unit,
    deck: @Composable () -> Unit,
) {
    val track = ui.activeTrack ?: return
    val isLiked = track.id in ui.settings.likedTrackIds
    var controlsOpen by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }
    var controlIndex by remember { mutableIntStateOf(1) } // Land on Play/Pause.
    var hasFocus by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var hold by remember { mutableStateOf<Job?>(null) }
    var pressed by remember { mutableStateOf(false) }
    var pressedAt by remember { mutableLongStateOf(0L) }
    val holdTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    val controls = remember(ui.isPlaying, ui.showLyrics, isLiked, fullScreen) {
        tvPlayerControls(ui.isPlaying, ui.showLyrics, isLiked, fullScreen)
    }
    fun cancelPress() {
        hold?.cancel()
        pressed = false
    }
    fun activateControl(id: String) {
        when (id) {
            "previous" -> onPrevious()
            "play" -> onTogglePlayPause()
            "next" -> onNext()
            "queue" -> onOpenQueue()
            "lyrics" -> onToggleLyrics()
            "like" -> onToggleLike()
            "style" -> onOpenStylePicker()
            "fullscreen" -> {
                fullScreen = !fullScreen
                if (fullScreen) controlsOpen = false
            }
        }
    }

    val tvView = LocalView.current
    val inputMode = LocalInputModeManager.current
    val windowInfo = LocalWindowInfo.current
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(requester) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(requester, resumed, hasFocus, windowInfo.isWindowFocused) {
        if (resumed && !hasFocus) {
            // TV remotes need keyboard focus even on TV boxes that start in touch mode.
            runCatching { inputMode.requestInputMode(InputMode.Keyboard) }
            tvView.isFocusable = true
            tvView.isFocusableInTouchMode = true
            if (!tvView.hasFocus()) tvView.requestFocus()
            runCatching { requester.requestFocus() }
            repeat(4) {
                withFrameNanos { }
                if (hasFocus) return@LaunchedEffect
                if (!tvView.hasFocus()) tvView.requestFocus()
                runCatching { requester.requestFocus() }
            }
        }
    }
    BackHandler(enabled = controlsOpen || fullScreen) {
        if (controlsOpen) controlsOpen = false else fullScreen = false
    }

    val colors = rememberHigColors()
    val motion = LocalDazzitMotion.current
    val animate = motion.enabled && !LocalDeepPerformanceMode.current && !systemMotionOff()
    val panelShape = ContinuousRoundedShape(HigRadius.sheet)
    val frameShape = ContinuousRoundedShape(HigRadius.group)
    val showFrameFocus = hasFocus && !controlsOpen

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("tv_player_surface")
            .then(
                if (showFrameFocus && fullScreen) Modifier.border(2.dp, colors.accent.copy(alpha = 0.72f), frameShape)
                else Modifier,
            )
            .focusRequester(requester)
            .onFocusChanged {
                hasFocus = it.hasFocus
                if (!it.hasFocus) cancelPress()
            }
            .onPreviewKeyEvent { event ->
                val key = event.nativeKeyEvent
                val down = key.action == KeyEvent.ACTION_DOWN
                val up = key.action == KeyEvent.ACTION_UP
                when (key.keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (down) {
                        cancelPress()
                        if (!controlsOpen) {
                            controlsOpen = true
                            fullScreen = false
                            controlIndex = 1
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> if (down) {
                        cancelPress()
                        if (controlsOpen) controlsOpen = false
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) {
                        cancelPress()
                        val right = key.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                        if (controlsOpen) {
                            val step = if (right) 1 else -1
                            controlIndex = (controlIndex + step).coerceIn(controls.indices)
                        } else {
                            onSeekPreview(right, key.repeatCount)
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                        val allowsHold = !controlsOpen || controls[controlIndex].id == "play"
                        if (down && key.repeatCount == 0) {
                            cancelPress()
                            pressed = true
                            pressedAt = SystemClock.uptimeMillis()
                            if (allowsHold) {
                                hold = scope.launch(Dispatchers.Main.immediate) {
                                    delay(holdTimeout)
                                    if (pressed) {
                                        pressed = false
                                        onOpenSongMenu()
                                    }
                                }
                            }
                        } else if (up) {
                            val released = !key.isCanceled && pressed
                            val held = allowsHold && SystemClock.uptimeMillis() - pressedAt >= holdTimeout
                            cancelPress()
                            if (released) {
                                when {
                                    held -> onOpenSongMenu()
                                    controlsOpen -> activateControl(controls[controlIndex].id)
                                    else -> onTogglePlayPause()
                                }
                            }
                        }
                    }
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            .semantics {
                selected = !controlsOpen
                contentDescription = "${track.title} by ${track.artist}"
            }
            .focusable(),
    ) {
        // Real phone player deck sits above the compact strip so nothing overlaps the deck.
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(frameShape)
                    .focusProperties { canFocus = false },
            ) {
                CompositionLocalProvider(LocalTelevisionPlayer provides true) {
                    deck()
                }
                Spacer(
                    modifier = Modifier
                        .matchParentSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent().changes.forEach { it.consume() }
                                }
                            }
                        },
                )
            }

            // Compact bottom status bar (always visible unless Full screen is active).
            AnimatedVisibility(
                visible = !fullScreen && !controlsOpen,
                enter = if (animate) fadeIn(motion.microSpringSpec()) + slideInVertically(motion.smoothSpringSpec()) { it / 2 } else fadeIn(snap()),
                exit = if (animate) fadeOut(motion.microSpringSpec()) + slideOutVertically(motion.smoothSpringSpec()) { it / 2 } else fadeOut(snap()),
            ) {
                TvTrackStrip(
                    track = track,
                    positionMs = positionMs,
                    durationMs = ui.durationMs,
                    focused = showFrameFocus,
                    modifier = Modifier.testTag("tv_player_strip"),
                )
            }
        }

        // Remote-only 8-button glass control row revealed with Down.
        AnimatedVisibility(
            visible = controlsOpen,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            enter = if (animate) fadeIn(motion.microSpringSpec()) + slideInVertically(motion.smoothSpringSpec()) { it } else fadeIn(snap()),
            exit = if (animate) fadeOut(motion.microSpringSpec()) + slideOutVertically(motion.smoothSpringSpec()) { it } else fadeOut(snap()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .higMaterial(HigMaterial.Regular, panelShape)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .testTag("tv_player_controls"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = tvLabel(track.title),
                            style = HigType.title2,
                            color = colors.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = tvLabel(track.artist),
                            style = HigType.title3,
                            color = colors.secondaryLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${formatDurationMs(positionMs)}  ${formatDurationMs(ui.durationMs)}",
                        style = HigType.title3,
                        color = colors.label,
                        maxLines = 1,
                    )
                }
                TvProgress(positionMs, ui.durationMs)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    controls.forEachIndexed { idx, control ->
                        TvControlChip(
                            control = control,
                            focused = idx == controlIndex,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvTrackStrip(
    track: LibraryTrack,
    positionMs: Long,
    durationMs: Long,
    focused: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    val shape = ContinuousRoundedShape(HigRadius.sheet)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .higMaterial(HigMaterial.Thin, shape)
            .then(if (focused) Modifier.border(2.5.dp, colors.accent, shape) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = tvLabel(track.title),
                style = HigType.title2,
                color = colors.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(
                text = tvLabel(track.artist),
                style = HigType.title3,
                color = colors.secondaryLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "OK play  Down controls",
                style = HigType.footnote,
                color = colors.accent,
                maxLines = 1,
            )
        }
        TvProgress(positionMs, durationMs)
    }
}

@Composable
private fun TvControlChip(
    control: TvPlayerControl,
    focused: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = rememberHigColors()
    val shape = ContinuousRoundedShape(HigRadius.control)
    Column(
        modifier = modifier
            .heightIn(min = 60.dp)
            .clip(shape)
            .background(
                when {
                    focused -> colors.accent.copy(alpha = 0.24f)
                    control.active -> colors.accent.copy(alpha = 0.12f)
                    else -> colors.secondaryGroupedBackground.copy(alpha = 0.45f)
                },
            )
            .then(if (focused) Modifier.border(3.dp, colors.accent, shape) else Modifier)
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {
                selected = focused
                contentDescription = control.label
            }
            .testTag("tv_control_${control.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = control.icon,
            contentDescription = null,
            tint = if (focused || control.active) colors.accent else colors.label,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = control.label,
            style = HigType.caption1,
            color = if (focused) colors.label else colors.secondaryLabel,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TvProgress(position: Long, duration: Long) {
    val colors = rememberHigColors()
    val fraction = (position.toFloat() / duration.coerceAtLeast(1L)).coerceIn(0f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(formatDurationMs(position), style = HigType.headline, color = colors.label, maxLines = 1)
        Box(Modifier.weight(1f).height(6.dp).clip(ContinuousRoundedShape(HigRadius.control))
            .background(colors.secondaryLabel.copy(alpha = .32f))) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.accent))
        }
        Text(formatDurationMs(duration), style = HigType.headline, color = colors.label, maxLines = 1)
    }
}
