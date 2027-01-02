package app.dazzit.player.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.outlined.MusicVideo
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import app.dazzit.player.dap.dapScroll
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.hig.HigListSection
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.AbCompareSessionBus
import app.dazzit.player.dap.dapFocusBoundary
import app.dazzit.player.dap.usingDapKeys
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.LocalUnlockFirst
import app.dazzit.player.ui.screens.LocalImmersiveStage
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.rememberArtworkPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update

internal val LocalDeckUnderArtwork = compositionLocalOf { false }

/** Opens the full screen artwork. Every player places [ArtworkEntryButton] among its lower controls. */
internal class ArtworkEntry(val focus: FocusRequester, val open: () -> Unit)
internal val LocalArtworkEntry = compositionLocalOf<ArtworkEntry?> { null }

@Composable
internal fun ArtworkEntryButton(
    iconModifier: Modifier = Modifier.size(24.dp),
    tint: Color = LocalContentColor.current,
) {
    val entry = LocalArtworkEntry.current ?: return
    // The immersive view's outline starts from this button.
    val stage = LocalImmersiveStage.current
    val rotate = rememberRotateSwipe()
    IconButton(
        onClick = entry.open,
        modifier = Modifier.focusRequester(entry.focus).size(48.dp).testTag("artwork_fullscreen").then(rotate.modifier)
            .onGloballyPositioned { stage?.button = it },
    ) {
        Icon(Icons.Rounded.Fullscreen, "Fullscreen artwork and lyrics",
            iconModifier.graphicsLayer { rotationZ = rotate.turn() }, tint = tint)
    }
}

@Composable
private fun ArtworkButton(icon: ImageVector, name: String, tag: String, modifier: Modifier = Modifier, click: () -> Unit) {
    IconButton(
        onClick = click,
        modifier = modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.54f)).testTag(tag),
    ) {
        Icon(icon, name, Modifier.size(22.dp), tint = Color.White)
    }
}

private enum class VideoMode(val label: String) {
    OFF("Off"), CLIP("Short clip"), MUSIC("Music video")
}

private val UserSettings.videoMode: VideoMode
    get() = when {
        !trackArtworkVideoEnabled -> VideoMode.OFF
        preferMusicVideo -> VideoMode.MUSIC
        else -> VideoMode.CLIP
    }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ArtworkVideoPicker(settings: UserSettings, vm: DazzitViewModel, dismiss: () -> Unit) {
    val mode = settings.videoMode
    HigSheet(onDismissRequest = dismiss, modifier = Modifier.testTag("artwork_video_picker")) {
        val scroll = rememberScrollState()
        HigListSection("Video", modifier = Modifier.dapScroll(scroll).verticalScroll(scroll).padding(vertical = HigSpacing.x2)) {
            VideoMode.entries.forEach { choice ->
                HigMenuItem(
                    title = choice.label,
                    checked = mode == choice,
                    showDivider = choice != VideoMode.entries.last(),
                    modifier = Modifier.testTag("artwork_video_" + choice.name.lowercase())
                        .semantics { selected = mode == choice },
                    onClick = {
                        if (mode != choice) when (choice) {
                            VideoMode.OFF -> vm.setArtworkVideo(false, settings.preferMusicVideo)
                            VideoMode.CLIP -> vm.setArtworkVideo(true, false)
                            VideoMode.MUSIC -> vm.setArtworkVideo(true, true)
                        }
                        dismiss()
                    },
                )
            }
        }
    }
}

@Composable
internal fun ArtworkFullscreenHost(
    state: DazzitUiState,
    vm: DazzitViewModel,
    loadLyrics: () -> Unit,
    minimize: () -> Unit,
    drag: ((Float) -> Unit)?,
    endDrag: ((Float) -> Unit)?,
    cancelDrag: (() -> Unit)?,
    deck: @Composable () -> Unit,
) {
    ReleaseRotationWithPlayer()
    val style = state.settings.playerUiStyle
    val rhythm = style == PlayerUiStyle.DAZU_OSU || style == PlayerUiStyle.DAZHU_GD
    val eligible = state.activeTrack != null && !AbCompareSessionBus.maskSpoilers && LocalUnlockFirst.current == null
    var expanded by rememberSaveable(style.name) { mutableStateOf(false) }
    val open = expanded && eligible
    val showVideo = eligible && state.settings.trackArtworkVideoEnabled && (open || !state.showLyrics) &&
        LocalDazzitMotion.current.enabled && !systemMotionOff() &&
        !LocalDeepPerformanceMode.current && !state.settings.deepPerformanceMode
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(vm, showVideo, lifecycle) {
        val host = Any()
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                vm.artworkHosts.update { it + host }
            } else vm.artworkHosts.update { it - host }
        }
        if (showVideo) lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            vm.artworkHosts.update { it - host }
        }
    }
    LaunchedEffect(eligible) { if (!eligible) expanded = false }
    var awake by remember { mutableStateOf(true) }
    LaunchedEffect(open) { awake = true }
    var interaction by remember { mutableIntStateOf(0) }
    var focused by remember(open) { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }
    val keys = usingDapKeys() || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val show = awake || keys || focused || !state.isPlaying
    val currentShow by rememberUpdatedState(show)
    val currentOpen by rememberUpdatedState(open)
    val timeout = artworkFadeMillis(state.settings.controlsFadeSeconds, state.isPlaying, keys, focused)
    val accessibility = LocalAccessibilityManager.current
    val motion = LocalDazzitMotion.current
    val enter = if (motion.enabled) fadeIn(motion.microSpringSpec()) else EnterTransition.None
    val exit = if (motion.enabled) fadeOut(motion.microSpringSpec()) else ExitTransition.None
    val exitFocus = remember { FocusRequester() }
    val entryFocus = remember { FocusRequester() }
    var restoreFocus by remember { mutableStateOf(false) }
    fun close() {
        restoreFocus = keys
        expanded = false
    }
    LaunchedEffect(open, keys, restoreFocus) {
        if (keys && (open || restoreFocus)) {
            withFrameNanos { }
            if (eligible) runCatching { (if (open) exitFocus else entryFocus).requestFocus() }
        }
        restoreFocus = false
    }
    LaunchedEffect(open, interaction, touching, timeout) {
        if (touching) return@LaunchedEffect
        if (timeout == null) { awake = true; return@LaunchedEffect }
        delay(accessibility?.calculateRecommendedTimeoutMillis(timeout, containsIcons = true, containsControls = true) ?: timeout)
        awake = false
    }
    // Observe without taking drags away from the deck or the lyric list. A tap
    // on hidden lyrics wakes the controls before any line can seek.
    val suppressSeek = remember { booleanArrayOf(false) }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent {
        awake = true
        interaction++
        suppressSeek[0] = false
        false
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            touching = true
            suppressSeek[0] = currentOpen && !currentShow
            var distance = 0f
            var pointers = 1
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                pointers = maxOf(pointers, event.changes.size)
                distance = maxOf(distance, (event.changes.first().position - down.position).getDistance())
            } while (event.changes.any { it.pressed })
            touching = false
            interaction++
            if (artworkTapReveals(distance, viewConfiguration.touchSlop, pointers)) awake = true
        }
    }) {
        val entry = remember(entryFocus, style.name) { ArtworkEntry(entryFocus) { expanded = true } }
        // Keep the mechanical deck mounted. Unplaced content cannot receive
        // gestures and its video and lyrics layers are suspended below.
        CompositionLocalProvider(
            LocalDeckUnderArtwork provides open,
            LocalArtworkVideo provides if (showVideo) LocalArtworkVideo.current else PlayingArtworkVideo(),
            LocalArtworkEntry provides entry.takeIf { eligible },
        ) {
            Box(Modifier.fillMaxSize().then(if (open) Modifier.clearAndSetSemantics { }.layout { measurable, constraints ->
                val child = measurable.measure(constraints)
                layout(child.width, child.height) {}
            } else Modifier)) { deck() }
        }
        if (open) {
            BackHandler { close() }
            val settings = state.settings
            val track = state.activeTrack ?: return@Box
            val light = LocalVideoLight.current
            val palette = rememberArtworkPalette(track.uri, track.coverUrl, track.id)
            val whiteInk = MaterialTheme.colorScheme.onSurface.luminance() > 0.45f
            val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val activeVideo = if (showVideo) LocalArtworkVideo.current.copy(isPlaying = state.isPlaying, fit = landscape)
                else PlayingArtworkVideo()
            var height by remember { mutableIntStateOf(0) }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .onSizeChanged { height = it.height }.dapFocusBoundary().testTag("artwork_immersive")) {
                StitchTrackArtwork(track.uri, null, Modifier.fillMaxSize(), coverUrl = track.coverUrl.orEmpty(), forceFit = landscape)
                CompositionLocalProvider(LocalArtworkVideo provides activeVideo) { ArtworkVideoLayer() }
                Spacer(Modifier.fillMaxSize().drawBehind {
                    val brightness = if (light != null && light.active) light.near(center.x, center.y).luminance()
                        else palette.dominant.luminance()
                    val amount = if (whiteInk) brightness else 1f - brightness
                    drawRect(if (whiteInk) Color.Black else Color.White, alpha = 0.36f + 0.38f * amount)
                })
                CanvasLyricsStage(
                    track = track, lyrics = state.activeLyrics, positionMs = state.positionMs,
                    isLoading = state.isLoadingLyrics, isPlaying = state.isPlaying,
                    controlsVisible = false, canvasBackdropEnabled = false, artworkAlreadyVisible = true,
                    animationStyle = settings.lyricsAnimationStyle, lyricsWindowStyle = settings.lyricsWindowStyle,
                    lyricsBehavior = settings.lyricsBehavior, lyricsOffsetMs = settings.lyricsOffsetMs,
                    fontScale = settings.lyricsFontScale, centerAligned = settings.lyricsCenterAligned,
                    autoRomanize = settings.autoRomanizeLyrics, swapRomanizationAsMain = settings.swapRomanizationAsMain,
                    onSeekTo = { if (!suppressSeek[0]) vm.seekTo(it) },
                    onLoadLrcFile = loadLyrics, onRefreshLyrics = vm::refreshLyricsForActiveTrack,
                    onSearchLyricsWithMetadata = vm::searchLyricsWithMetadata,
                    modifier = Modifier.safeDrawingPadding().padding(top = 52.dp),
                )
                // Only the header drags the sheet. The lyric viewport owns all
                // vertical movement below it, including a drag on its first line.
                val latestDrag by rememberUpdatedState(drag)
                val latestEnd by rememberUpdatedState(endDrag)
                val latestCancel by rememberUpdatedState(cancelDrag)
                val latestMinimize by rememberUpdatedState(minimize)
                Box(Modifier.fillMaxWidth().safeDrawingPadding().height(52.dp)
                    .then(if (rhythm) Modifier else Modifier.pointerInput(Unit) {
                        var total = 0f
                        detectVerticalDragGestures(
                            onDragStart = { total = 0f },
                            onDragCancel = { latestCancel?.invoke() },
                            onDragEnd = {
                                if (latestEnd != null) latestEnd?.invoke(0f)
                                else if (artworkDragDismisses(total, height.toFloat())) latestMinimize()
                            },
                        ) { change, dy ->
                            change.consume()
                            total += dy
                            latestDrag?.invoke(dy)
                        }
                    }))
                var videoPicker by remember { mutableStateOf(false) }
                if (videoPicker) ArtworkVideoPicker(settings, vm) { videoPicker = false }
                // Within reach of a thumb, like the button that opened this.
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().safeDrawingPadding().padding(bottom = 12.dp)) {
                    AnimatedVisibility(show, enter = enter, exit = exit) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).onFocusChanged { focused = it.hasFocus }.focusGroup(),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            ArtworkButton(Icons.Rounded.FullscreenExit, "Exit fullscreen", "artwork_exit",
                                Modifier.focusRequester(exitFocus).then(rememberRotateSwipe().modifier)) { close() }
                            ArtworkButton(Icons.Outlined.MusicVideo, "Video mode", "artwork_video_mode",
                                Modifier.semantics { stateDescription = settings.videoMode.label }) { videoPicker = true }
                            ArtworkButton(Icons.Rounded.KeyboardArrowDown, "Minimize player", "artwork_minimize", click = minimize)
                        }
                    }
                }
            }
        }
    }
}
