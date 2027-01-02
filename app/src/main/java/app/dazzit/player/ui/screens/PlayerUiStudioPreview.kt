package app.dazzit.player.ui.screens

import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.dazzit.player.R
import app.dazzit.player.core.AudioFormat
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.PlaybackState
import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.sound.LocalInterfaceSound
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.MechanicalGateKind
import app.dazzit.player.ui.TrackTransitionEvent
import app.dazzit.player.ui.components.ArtworkEntry
import app.dazzit.player.ui.components.FreeformDeckEditHost
import app.dazzit.player.ui.components.LocalArtworkEntry
import app.dazzit.player.ui.components.LocalArtworkVideo
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.LocalPerTrackLyricsOffsetMs
import app.dazzit.player.ui.components.LocalPidazzItTrigger
import app.dazzit.player.ui.components.LocalPlayerCovers
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.LocalSongPosition
import app.dazzit.player.ui.components.LocalVideoLight
import app.dazzit.player.ui.components.PlayingArtworkVideo
import app.dazzit.player.ui.components.systemMotionOff
import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.shownTrack
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.LocalUiSoundTick
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.wheel.LocalWheelHost
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private object SilentHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

private val sample = LibraryTrack(
    id = "studio:sample", title = "Evening Light", artist = "Dazz It!", album = "Studio",
    codec = LocalCodec.FLAC, format = AudioFormat(44_100, 16, 2), durationMs = 180_000L, bitrateKbps = 0,
)
private val sampleLyrics = TrackLyrics(
    lines = listOf(
        LyricLine(0L, "The last light on the water"),
        LyricLine(60_000L, "The city lights come on"),
        LyricLine(90_000L, "A quiet evening by the shore"),
    ),
    isSynced = true,
    sourceLabel = "Preview",
)

/** A picture has no pending transport, media surfaces or timed changes to the controls. */
internal fun DazzitUiState.studioPreviewState(sampleCover: String): DazzitUiState {
    val fixedSettings = settings.copy(controlsFadeSeconds = 0, textFadeSeconds = 0)
    val track = shownTrack
    if (track == null) {
        val example = sample.copy(coverUrl = sampleCover)
        return DazzitUiState(
            settings = fixedSettings, activeTrack = example, queue = listOf(example),
            durationMs = example.durationMs, positionMs = 63_000L, activeLyrics = sampleLyrics,
        )
    }
    return copy(
        activeTrack = track,
        durationMs = if (activeTrack != null && durationMs > 0L) durationMs else track.durationMs,
        positionMs = if (activeTrack == null) 0L else positionMs,
        lyricsLookupFailedPromptToken = 0,
        activeSpotifyCanvasUrl = null,
        artworkVideo = null,
        mechanicalGateToken = 0L,
        mechanicalGateKind = MechanicalGateKind.NONE,
        isMechanicalGatePending = false,
        trackTransitionEvent = TrackTransitionEvent(),
        cassetteSimulationPositionsMs = emptyMap(),
        settings = fixedSettings,
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun PlayerUiLivePreviewCard(
    uiState: DazzitUiState,
    visible: Boolean,
    isPlaying: Boolean,
    isMechanismOpen: Boolean,
    onTogglePlay: () -> Unit,
    onToggleMechanism: () -> Unit,
) {
    val settings = uiState.settings
    val style = settings.playerUiStyle
    val game = style == PlayerUiStyle.DAZU_OSU || style == PlayerUiStyle.DAZHU_GD
    val tape = settings.cassettePlayerConfig.deckLayout.takeIf { style == PlayerUiStyle.CASSETTE }
    val mechanism = style == PlayerUiStyle.CD_PLAYER || style == PlayerUiStyle.CD_TRAY ||
        tape == CassetteDeckLayout.CLASSIC_DECK
    val motion = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current && !systemMotionOff()
    val colors = MaterialTheme.colorScheme
    val adaptive = LocalDazzitAdaptive.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val covered = LocalPlayerCovers.current
    val expanded = LocalSharedPlayerTransition.current?.isExpanded == true
    var onScreen by remember { mutableStateOf(false) }
    var lyrics by rememberSaveable { mutableStateOf(false) }
    val hasLyrics = uiState.shownTrack == null || !uiState.activeLyrics?.lines.isNullOrEmpty()
    val showPicture = visible && onScreen && !expanded && !covered() && lifecycle.isAtLeast(Lifecycle.State.RESUMED)

    Surface(
        modifier = Modifier.fillMaxWidth().testTag("player_studio_preview"),
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainerHigh.cardVeil(0.85f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val shape = RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((adaptive.usableHeight * 0.42f).coerceIn(112.dp, 344.dp))
                    .clip(shape)
                    .background(colors.surfaceContainerLowest)
                    .border(1.dp, colors.outlineVariant.copy(alpha = 0.45f), shape)
                    .onGloballyPositioned { onScreen = !it.boundsInWindow().isEmpty }
                    .then(if (tape == CassetteDeckLayout.OPEN_REEL) Modifier.testTag("open_reel_studio_preview") else Modifier)
                    .clearAndSetSemantics {
                        contentDescription = "${tape?.title ?: style.title} player preview"
                    },
            ) {
                if (game) {
                    RhythmStill(settings)
                } else if (showPicture) {
                    ScaledPlayer {
                        StudioPlayer(
                            uiState, animate = motion && isPlaying,
                            open = isMechanismOpen, lyrics = lyrics && hasLyrics,
                        )
                    }
                    // Only this sibling is hit. Leave events unconsumed for the Studio list.
                    Spacer(Modifier.matchParentSize().pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent() }
                    })
                }
            }
            if (!game) Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (motion) {
                    PreviewButton(
                        if (isPlaying && !isMechanismOpen) "Pause Preview" else "Play Preview",
                        if (isPlaying && !isMechanismOpen) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        Modifier.weight(1f).testTag("player_studio_preview_play"), onTogglePlay,
                    )
                }
                if (mechanism && !(lyrics && hasLyrics)) {
                    val label = when (style) {
                        PlayerUiStyle.CD_PLAYER -> if (isMechanismOpen) "Close Lid" else "Open Lid"
                        PlayerUiStyle.CD_TRAY -> if (isMechanismOpen) "Close Tray" else "Eject Tray"
                        else -> if (isMechanismOpen) "Latch Door" else "Open Door"
                    }
                    PreviewButton(
                        label, Icons.Filled.Eject,
                        Modifier.weight(1f).testTag("player_studio_preview_mech"), onToggleMechanism,
                    )
                }
                if (hasLyrics) {
                    IconButton(onClick = { lyrics = !lyrics }) {
                        Icon(
                            Icons.Outlined.Lyrics, if (lyrics) "Preview artwork" else "Preview lyrics",
                            tint = if (lyrics) colors.primary else colors.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewButton(label: String, icon: ImageVector, modifier: Modifier, click: () -> Unit) {
    Row(
        modifier.defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = click)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = MaterialTheme.colorScheme.onPrimaryContainer
        Icon(icon, null, Modifier.size(18.dp), tint = ink)
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink)
    }
}

@Composable
private fun ScaledPlayer(content: @Composable () -> Unit) {
    val adaptive = LocalDazzitAdaptive.current
    // ProvideDazzitAdaptive measures the root that hosts the real player, including
    // the space behind the system bars. Scale only after laying out at that size.
    Layout(
        modifier = Modifier.fillMaxSize().focusProperties {
            canFocus = false
            onEnter = { cancelFocusChange() }
        },
        content = { Box(Modifier.fillMaxSize()) { content() } },
    ) { children, constraints ->
        val width = adaptive.widthDp.roundToPx().coerceAtLeast(1)
        val height = adaptive.heightDp.roundToPx().coerceAtLeast(1)
        val deck = children.single().measure(Constraints.fixed(width, height))
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val scale = minOf(w.toFloat() / width, h.toFloat() / height)
        layout(w, h) {
            deck.placeWithLayer(((w - width * scale) / 2).roundToInt(), ((h - height * scale) / 2).roundToInt()) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                clip = true
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun StudioPlayer(uiState: DazzitUiState, animate: Boolean, open: Boolean, lyrics: Boolean) {
    val packageName = LocalContext.current.packageName
    val base = remember(uiState, packageName) {
        uiState.studioPreviewState("android.resource://$packageName/${R.drawable.studio_evening_light}")
    }
    val style = base.settings.playerUiStyle
    val motion = LocalDazzitMotion.current
    val position = LocalSongPosition.current
    CompositionLocalProvider(
        LocalStudioPreview provides remember(open) { StudioPreview(open) },
        LocalActivity provides null,
        LocalWheelHost provides null,
        LocalAudioTools provides null,
        LocalPlayerExtraActions provides remember { PlayerExtraActions() },
        LocalSharedPlayerTransition provides null,
        LocalSongPosition provides null,
        LocalVideoLight provides null,
        LocalArtworkVideo provides remember { PlayingArtworkVideo() },
        LocalArtworkEntry provides remember { ArtworkEntry(FocusRequester()) {} },
        LocalTransportLine provides remember(style) { TransportLine() },
        LocalPerTrackLyricsOffsetMs provides base.activeTrackLyricsOffsetMs,
        LocalHapticFeedback provides SilentHaptics,
        LocalPlayerUiSfx provides {},
        LocalUiSoundTick provides {},
        LocalInterfaceSound provides {},
        LocalPidazzItTrigger provides {},
        LocalDazzitMotion provides if (animate) motion else motion.copy(enabled = false),
    ) {
        FreeformDeckEditHost(styleKey = style.name, enabled = false) {
            if (style == PlayerUiStyle.DAZU_OSU || style == PlayerUiStyle.DAZHU_GD) RhythmStill(base.settings)
            else PreviewPicture(base, animate && !open, lyrics, position)
        }
    }
}

// Keep the preview clock below the Studio list, appearance controls and layout host.
// Follow live time when available. A stopped song and the sample use a visual clock only.
@Composable
private fun PreviewPicture(
    base: DazzitUiState,
    playing: Boolean,
    lyrics: Boolean,
    live: State<Long>?,
) {
    val trackId = base.activeTrack?.id
    val duration = base.durationMs
    var position by remember(trackId) {
        mutableLongStateOf(if (base.isPlaying) live?.value ?: base.positionMs else base.positionMs)
    }
    LaunchedEffect(trackId, playing, base.isPlaying, duration, live) {
        if (!playing || duration <= 0L) return@LaunchedEffect
        val start = SystemClock.uptimeMillis()
        val initial = position
        while (true) {
            position = if (base.isPlaying && live != null) {
                live.value
            } else {
                (initial + (SystemClock.uptimeMillis() - start)) % duration
            }
            delay(250L)
        }
    }
    val state = base.copy(
        isPlaying = playing,
        showLyrics = lyrics,
        positionMs = position,
        playbackState = if (playing) PlaybackState.Playing(position, duration) else PlaybackState.Paused(position),
    )
    PreviewScreen(state)
}

// Deliberately omit the real host's ViewModel, fullscreen host, drag delegates and
// transport actions. The style screens themselves own all sizing, artwork and controls.
@Composable
private fun PreviewScreen(state: DazzitUiState) {
    when (val style = state.settings.playerUiStyle) {
        PlayerUiStyle.DEFAULT, PlayerUiStyle.SPECTRUM -> XmbNowPlayingScreen(
            uiState = state, onOpenAudioFile = {}, onMinimize = {}, onNavigateHome = {},
            onNavigateLibrary = {}, onNavigateEq = {}, onNavigateProbe = {}, onNavigateSettings = {},
            onTogglePlayPause = {}, onSkipNext = {}, onSkipPrevious = {}, onStopAndReset = {},
            onRestartTrack = {}, onCyclePlaybackMode = {}, onSeekTo = {}, onVolumeChange = {},
            onToggleLyrics = {}, onDockIndexChange = {},
            hero = if (style == PlayerUiStyle.SPECTRUM) { { SpectrumStage(state, it) } }
                else if (state.settings.defaultPlayerConfig.coverDrum) { { CoverDrumStage(state, {}, {}, it) } } else null,
        )
        PlayerUiStyle.COVERFLOW -> CoverFlowNowPlayingScreen(
            uiState = state, onOpenAudioFile = {}, onMinimize = {}, onNavigateHome = {},
            onNavigateLibrary = {}, onNavigateEq = {}, onNavigateProbe = {}, onNavigateSettings = {},
            onTogglePlayPause = {}, onSkipNext = {}, onSkipPrevious = {}, onStopAndReset = {},
            onRestartTrack = {}, onCyclePlaybackMode = {}, onSeekTo = {}, onVolumeChange = {},
            onToggleLyrics = {}, onDockIndexChange = {},
        )
        PlayerUiStyle.CASSETTE -> CassetteNowPlayingScreen(
            uiState = state, onOpenAudioFile = {}, onMinimize = {}, onNavigateHome = {},
            onNavigateLibrary = {}, onNavigateEq = {}, onNavigateProbe = {}, onNavigateSettings = {},
            onTogglePlayPause = {}, onSkipNext = {}, onSkipPrevious = {}, onStopAndReset = {},
            onRestartTrack = {}, onCyclePlaybackMode = {}, onSeekTo = {}, onVolumeChange = {},
            onToggleLyrics = {}, onDockIndexChange = {},
        )
        PlayerUiStyle.VINYL -> VinylNowPlayingScreen(
            uiState = state, onOpenAudioFile = {}, onMinimize = {}, onNavigateHome = {},
            onNavigateLibrary = {}, onNavigateEq = {}, onNavigateProbe = {}, onNavigateSettings = {},
            onTogglePlayPause = {}, onSkipNext = {}, onSkipPrevious = {}, onStopAndReset = {},
            onRestartTrack = {}, onCyclePlaybackMode = {}, onSeekTo = {}, onVolumeChange = {},
            onToggleLyrics = {}, onDockIndexChange = {},
        )
        PlayerUiStyle.CD_PLAYER -> CdPlayerNowPlayingScreen(
            uiState = state, onOpenAudioFile = {}, onMinimize = {}, onNavigateHome = {},
            onNavigateLibrary = {}, onNavigateEq = {}, onNavigateProbe = {}, onNavigateSettings = {},
            onTogglePlayPause = {}, onSkipNext = {}, onSkipPrevious = {}, onStopAndReset = {},
            onRestartTrack = {}, onCyclePlaybackMode = {}, onSeekTo = {}, onVolumeChange = {},
            onToggleLyrics = {}, onDockIndexChange = {},
        )
        PlayerUiStyle.CD_TRAY -> CdTrayNowPlayingScreen(
            uiState = state, onOpenAudioFile = {}, onMinimize = {}, onNavigateHome = {},
            onNavigateLibrary = {}, onNavigateEq = {}, onNavigateProbe = {}, onNavigateSettings = {},
            onTogglePlayPause = {}, onSkipNext = {}, onSkipPrevious = {}, onStopAndReset = {},
            onRestartTrack = {}, onCyclePlaybackMode = {}, onSeekTo = {}, onVolumeChange = {},
            onToggleLyrics = {}, onDockIndexChange = {},
        )
        PlayerUiStyle.APPLE_MUSIC -> AppleMusicNowPlayingScreen(
            uiState = state, onBack = {}, onTogglePlay = {}, onPrevious = {}, onNext = {},
            onSeekTo = {}, onVolumeChange = {}, onToggleLike = {}, onOpenLyrics = {}, onOpenQueue = {},
            onShortcut = {},
        )
        PlayerUiStyle.DAZU_OSU, PlayerUiStyle.DAZHU_GD -> Unit
    }
}

@Composable
private fun RhythmStill(settings: UserSettings) {
    when (settings.playerUiStyle) {
        PlayerUiStyle.DAZU_OSU -> {
            val cfg = settings.dazuVisualizerConfig
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0A0D14)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val p1 = Offset(w * 0.28f, h * 0.62f)
                    val p2 = Offset(w * 0.54f, h * 0.34f)
                    val p3 = Offset(w * 0.76f, h * 0.60f)
                    drawLine(
                        color = Color.White.copy(alpha = 0.25f),
                        start = p1,
                        end = p2,
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.25f),
                        start = p2,
                        end = p3,
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                    )
                    listOf(
                        Triple(p1, Color(0xFFFF66AB), 1.0f),
                        Triple(p2, Color(0xFF38BDF8), 1.45f),
                        Triple(p3, Color(0xFFA855F7), 1.85f),
                    ).forEach { (pt, col, ringMult) ->
                        val r = 20.dp.toPx() * cfg.circleScale
                        drawCircle(col.copy(alpha = 0.32f), radius = r, center = pt)
                        drawCircle(Color.White, radius = r, center = pt, style = Stroke(2.4.dp.toPx()))
                        drawCircle(col.copy(alpha = 0.85f), radius = r * ringMult, center = pt, style = Stroke(2.dp.toPx()))
                    }
                }
                Text(
                    text = "dazu! ${if (cfg.interactiveMode) "Playable" else "Visualizer"}",
                    style = MonoSmStyle,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                )
            }
        }

        PlayerUiStyle.DAZHU_GD -> {
            val cfg = settings.dazhuVisualizerConfig
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF0A1026), Color(0xFF141D3D))),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val groundY = h * 0.78f
                    drawLine(Color(0xFF38BDF8), Offset(0f, groundY), Offset(w, groundY), strokeWidth = 2.5.dp.toPx())
                    // Cube
                    val cubeSize = 24.dp.toPx()
                    drawRoundRect(
                        color = Color(0xFF22D3EE),
                        topLeft = Offset(w * 0.24f, groundY - cubeSize - 18.dp.toPx()),
                        size = Size(cubeSize, cubeSize),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                    )
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(w * 0.24f, groundY - cubeSize - 18.dp.toPx()),
                        size = Size(cubeSize, cubeSize),
                        cornerRadius = CornerRadius(4.dp.toPx()),
                        style = Stroke(1.8.dp.toPx()),
                    )
                    // Spikes
                    listOf(w * 0.56f, w * 0.65f).forEach { sx ->
                        val path = androidx.compose.ui.graphics.Path().apply {
                            moveTo(sx, groundY)
                            lineTo(sx + 11.dp.toPx(), groundY - 22.dp.toPx())
                            lineTo(sx + 22.dp.toPx(), groundY)
                            close()
                        }
                        drawPath(path, Color(0xFF0E1324))
                        drawPath(path, Color(0xFFF472B6), style = Stroke(1.8.dp.toPx()))
                    }
                    // Jump orb
                    drawCircle(Color(0xFFFACC15), radius = 10.dp.toPx(), center = Offset(w * 0.44f, groundY - 46.dp.toPx()))
                    drawCircle(Color.White, radius = 14.dp.toPx(), center = Offset(w * 0.44f, groundY - 46.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                }
                Text(
                    text = "dazhu ${if (cfg.interactiveMode) "Playable" else "Visualizer"}",
                    style = MonoSmStyle,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp),
                )
            }
        }
        else -> Unit
    }
}
