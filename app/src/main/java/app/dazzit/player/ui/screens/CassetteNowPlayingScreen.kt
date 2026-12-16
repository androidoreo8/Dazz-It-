package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class CassetteSeekMode {
    NONE,
    FF,
    REW,
    STRAIN_FF,
    STRAIN_REW,
}

internal fun cassetteSeekModeFor(dir: Int, positionMs: Long, durationMs: Long): CassetteSeekMode {
    if (dir == 0) return CassetteSeekMode.NONE
    val atEnd = dir > 0 && durationMs > 0L && positionMs >= durationMs
    val atStart = dir < 0 && positionMs <= 0L
    return when {
        atEnd -> CassetteSeekMode.STRAIN_FF
        atStart -> CassetteSeekMode.STRAIN_REW
        dir > 0 -> CassetteSeekMode.FF
        else -> CassetteSeekMode.REW
    }
}

internal fun cassetteSpoolRadiiFraction(progress: Float): Pair<Float, Float> {
    val ratio = progress.coerceIn(0f, 1f)
    val supply = 1f - ratio
    val takeUp = ratio
    return supply to takeUp
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun CassetteNowPlayingScreen(
    uiState: DazzitUiState,
    onOpenAudioFile: () -> Unit,
    onMinimize: () -> Unit,
    onNavigateHome: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateEq: () -> Unit,
    onNavigateProbe: () -> Unit,
    onNavigateSettings: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onStopAndReset: () -> Unit,
    onRestartTrack: () -> Unit,
    onCyclePlaybackMode: (Int) -> Unit,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleLyrics: () -> Unit,
    onDockIndexChange: (Int) -> Unit,
    onPivotSmartDj: () -> Unit = {},
    onSelectTrack: (LibraryTrack) -> Unit = {},
    onSetSmartDjVoice: (Boolean) -> Unit = {},
    onSetSmartTransitions: (Boolean) -> Unit = {},
    onLoadLrcFile: () -> Unit = {},
    onRefreshLyrics: () -> Unit = {},
    onToggleAutoRomanize: () -> Unit = {},
    onPlayFromUpNext: (Int) -> Unit = {},
    onRemoveFromUpNext: (Int) -> Unit = {},
    onMoveUpNext: (Int, Int) -> Unit = { _, _ -> },
    onClearUpNext: () -> Unit = {},
    onToggleLikeTrack: (LibraryTrack?) -> Unit = {},
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit = { _, _ -> },
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit = { _, _ -> },
    sharedVisibilityScope: AnimatedVisibilityScope? = null,
    onSheetDragDelta: ((Float) -> Unit)? = null,
    onSheetDragEnd: ((Float) -> Unit)? = null,
    onSheetDragCancel: (() -> Unit)? = null,
) {
    val motion = LocalDazzitMotion.current
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val sharedCtx = LocalSharedPlayerTransition.current
    val scope = rememberCoroutineScope()

    // Mechanical Walkman deck state
    var isDoorOpen by remember { mutableStateOf(false) }
    var isSwapping by remember { mutableStateOf(false) }
    var isStopFlashing by remember { mutableStateOf(false) }
    var seekSpinDir by remember { mutableIntStateOf(0) }
    var heldSeekKeyDir by remember { mutableIntStateOf(0) }
    var deckStatusText by remember { mutableStateOf<String?>(null) }
    var statusEpoch by remember { mutableIntStateOf(0) }

    // Direct shell manipulation state
    var isShellHeld by remember { mutableStateOf(false) }
    var isShellDragging by remember { mutableStateOf(false) }
    var shellTargetTxPx by remember { mutableFloatStateOf(0f) }
    var shellLockedResistYPx by remember { mutableFloatStateOf(0f) }
    var isSeatingResist by remember { mutableStateOf(false) }
    var swapSlideOffsetRatio by remember { mutableFloatStateOf(0f) }
    var swapScaleOverride by remember { mutableFloatStateOf(1f) }
    var swapAlphaOverride by remember { mutableFloatStateOf(1f) }

    // Door drag state
    var isDoorDragging by remember { mutableStateOf(false) }
    var doorDragAngleDeg by remember { mutableFloatStateOf(0f) }

    // Aged-motor backlash kick on spools
    val motorKickDeg = remember { Animatable(0f) }
    var suppressNextMotorSfx by remember { mutableStateOf(false) }
    var prevIsPlaying by remember { mutableStateOf(uiState.isPlaying) }

    fun setStatus(message: String) {
        deckStatusText = message
        statusEpoch++
    }

    LaunchedEffect(statusEpoch) {
        if (deckStatusText != null) {
            delay(2200L)
            deckStatusText = null
        }
    }

    // Play aged-motor backlash animation + SFX cleanly when playback transitions
    LaunchedEffect(uiState.isPlaying) {
        if (uiState.isPlaying != prevIsPlaying) {
            val nowPlaying = uiState.isPlaying
            prevIsPlaying = nowPlaying
            if (!suppressNextMotorSfx && !isSwapping) {
                emitPlayerSfx(if (nowPlaying) PlayerUiSfx.MOTOR_RESUME else PlayerUiSfx.MOTOR_PAUSE)
            }
            suppressNextMotorSfx = false
            if (motion.enabled) {
                if (!nowPlaying) {
                    motorKickDeg.animateTo(motorKickDeg.value - 4.5f, tween(180, easing = FastOutSlowInEasing))
                    motorKickDeg.animateTo(motorKickDeg.value - 4.8f, tween(420, easing = FastOutSlowInEasing))
                } else {
                    motorKickDeg.animateTo(motorKickDeg.value - 3.8f, tween(220, easing = FastOutLinearInEasing))
                    motorKickDeg.animateTo(motorKickDeg.value + 1.5f, tween(340, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    val seekMode = cassetteSeekModeFor(seekSpinDir, uiState.positionMs, uiState.durationMs)
    val isStraining = seekMode == CassetteSeekMode.STRAIN_FF || seekMode == CassetteSeekMode.STRAIN_REW

    // Continuous motor strain pulse audio & subtle chassis vibration while straining at tape bounds
    LaunchedEffect(isStraining) {
        if (isStraining) {
            setStatus(
                if (seekMode == CassetteSeekMode.STRAIN_FF) "Tape end · Motor straining"
                else "Tape start · Motor straining",
            )
            while (true) {
                emitPlayerSfx(PlayerUiSfx.CASSETTE_STRAIN_PULSE)
                delay(210L)
            }
        }
    }

    var strainShakeTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(isStraining, motion.enabled) {
        if (isStraining && motion.enabled) {
            while (true) {
                strainShakeTick = (strainShakeTick + 1) % 4
                delay(45L)
            }
        } else {
            strainShakeTick = 0
        }
    }

    // Reel rotation accumulator supporting normal play + fast FF/REW + strain slip
    var leftReelAccumDeg by remember { mutableFloatStateOf(0f) }
    var rightReelAccumDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(uiState.isPlaying, seekMode, isDoorOpen, isSwapping, motion.enabled, motion.speed) {
        if (!motion.enabled) return@LaunchedEffect
        val speedFactor = when (seekMode) {
            CassetteSeekMode.FF -> 6.2f
            CassetteSeekMode.REW -> -6.2f
            CassetteSeekMode.STRAIN_FF -> 0.55f
            CassetteSeekMode.STRAIN_REW -> -0.55f
            CassetteSeekMode.NONE -> if (uiState.isPlaying && !isDoorOpen && !isSwapping) 1f else 0f
        }
        if (speedFactor == 0f) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                if (lastNs != 0L) {
                    val dt = ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    leftReelAccumDeg = (leftReelAccumDeg + 88f * speedFactor * motion.speed * dt) % 360f
                    rightReelAccumDeg = (rightReelAccumDeg + 112f * speedFactor * motion.speed * dt) % 360f
                }
                lastNs = frameNs
            }
        }
    }

    val leftReelAngle = leftReelAccumDeg + motorKickDeg.value
    val rightReelAngle = rightReelAccumDeg + motorKickDeg.value

    // Smooth shell lift/drag/swap animations
    val shellFollowTxPx by animateFloatAsState(
        targetValue = when {
            isShellDragging && isDoorOpen -> shellTargetTxPx
            else -> 0f
        },
        animationSpec = if (isShellDragging && isDoorOpen && motion.enabled) {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
        } else {
            motion.smoothSpringSpec()
        },
        label = "cassetteShellTx",
    )

    val shellLiftDp by animateDpAsState(
        targetValue = when {
            isShellHeld || (isShellDragging && isDoorOpen) -> (-10).dp
            isSeatingResist -> (-2).dp
            else -> 0.dp
        },
        animationSpec = motion.smoothSpringSpec(),
        label = "cassetteShellLift",
    )

    val shellScale by animateFloatAsState(
        targetValue = when {
            isSwapping -> swapScaleOverride
            isShellHeld || (isShellDragging && isDoorOpen) -> 1.028f
            isSeatingResist -> 1.008f
            else -> 1f
        },
        animationSpec = motion.smoothSpringSpec(),
        label = "cassetteShellScale",
    )

    val doorAngleDeg by animateFloatAsState(
        targetValue = when {
            isDoorDragging -> doorDragAngleDeg
            isDoorOpen -> -56f
            else -> 0f
        },
        animationSpec = if (isDoorDragging) {
            tween(1)
        } else if (motion.enabled) {
            spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMediumLow)
        } else {
            motion.tweenSpec(1)
        },
        label = "cassetteDoorAngle",
    )

    val headEngageOffsetDp by animateDpAsState(
        targetValue = if (uiState.isPlaying && !isDoorOpen && !isSwapping) 0.dp else 9.dp,
        animationSpec = motion.smoothSpringSpec(),
        label = "cassetteHeadOffset",
    )

    val latestIsPlaying by rememberUpdatedState(uiState.isPlaying)
    val latestPositionMs by rememberUpdatedState(uiState.positionMs)
    val latestDurationMs by rememberUpdatedState(uiState.durationMs)
    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestOnSkipNext by rememberUpdatedState(onSkipNext)
    val latestOnSkipPrevious by rememberUpdatedState(onSkipPrevious)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    fun openDoor(reason: String) {
        if (isDoorOpen || isSwapping) return
        if (latestIsPlaying) {
            latestOnTogglePlayPause()
        }
        isDoorOpen = true
        emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_UNLATCH)
        setStatus(reason)
    }

    fun closeDoor(resumeAfter: Boolean, reason: String) {
        if (!isDoorOpen || isSwapping) return
        if (!motion.enabled) {
            emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
            isDoorOpen = false
            setStatus(reason)
            if (resumeAfter && !latestIsPlaying) {
                suppressNextMotorSfx = true
                emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
                latestOnTogglePlayPause()
            }
            return
        }
        scope.launch {
            delay(200L)
            emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
            isDoorOpen = false
            setStatus(reason)
            if (resumeAfter && !latestIsPlaying) {
                suppressNextMotorSfx = true
                emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
                latestOnTogglePlayPause()
            }
        }
    }

    fun togglePlaybackWithDeck(fromButton: Boolean = false) {
        if (isSwapping) return
        if (!latestIsPlaying) {
            if (isDoorOpen) {
                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_PLAY)
                closeDoor(resumeAfter = true, reason = "Door latched · Playing")
                return
            }
            emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_PLAY)
            latestOnTogglePlayPause()
            setStatus("Head engaged · Playing")
        } else {
            emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
            scope.launch {
                isStopFlashing = true
                delay(160L)
                isStopFlashing = false
            }
            latestOnTogglePlayPause()
            setStatus(if (fromButton) "Stopped · Head retracted" else "Head retracted · Paused")
        }
    }

    fun swapCassette(dir: Int, fromSwipe: Boolean = false) {
        if (isSwapping) return
        isSwapping = true
        val wasPlaying = latestIsPlaying
        if (wasPlaying) {
            latestOnTogglePlayPause()
        }
        setStatus(if (dir > 0) "Swapping · Next cassette" else "Swapping · Previous cassette")

        scope.launch {
            if (!isDoorOpen) {
                emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_UNLATCH)
                isDoorOpen = true
                delay(240L)
            }
            emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_TUG)
            swapScaleOverride = 1.045f
            delay(130L)

            emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SLIDE)
            swapSlideOffsetRatio = if (dir > 0) -1.25f else 1.25f
            swapAlphaOverride = 0.08f
            delay(290L)

            if (dir > 0) latestOnSkipNext() else latestOnSkipPrevious()
            swapSlideOffsetRatio = if (dir > 0) 1.25f else -1.25f
            delay(40L)

            emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SLIDE)
            swapSlideOffsetRatio = 0f
            swapAlphaOverride = 1f
            swapScaleOverride = 1.015f
            delay(300L)

            isSeatingResist = true
            emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SEAT)
            swapScaleOverride = 1f
            delay(160L)
            isSeatingResist = false

            if (fromSwipe && !wasPlaying) {
                isSwapping = false
                setStatus("Loaded · Paused (door open)")
                return@launch
            }

            delay(110L)
            emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
            isDoorOpen = false
            delay(160L)
            isSwapping = false
            if (wasPlaying) {
                suppressNextMotorSfx = true
                emitPlayerSfx(PlayerUiSfx.MOTOR_RESUME)
                latestOnTogglePlayPause()
                setStatus("Head engaged · Playing")
            } else {
                setStatus("Door latched · Paused")
            }
        }
    }

    // Continuous hold-to-seek coroutine when REW or FF Walkman key is pressed
    LaunchedEffect(heldSeekKeyDir) {
        if (heldSeekKeyDir == 0) {
            seekSpinDir = 0
            return@LaunchedEffect
        }
        val dir = heldSeekKeyDir
        emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_PLAY)
        while (true) {
            val dur = latestDurationMs
            val nextMs = if (dur > 0L) (latestPositionMs + dir * 3000L).coerceIn(0L, dur) else 0L
            latestOnSeekTo(nextMs)
            seekSpinDir = dir
            if (cassetteSeekModeFor(dir, nextMs, dur) in setOf(CassetteSeekMode.FF, CassetteSeekMode.REW)) {
                emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
            }
            delay(80L)
        }
    }

    AnalogNowPlayingShell(
        uiState = uiState,
        onOpenAudioFile = onOpenAudioFile,
        onMinimize = onMinimize,
        onNavigateHome = onNavigateHome,
        onNavigateLibrary = onNavigateLibrary,
        onNavigateEq = onNavigateEq,
        onNavigateProbe = onNavigateProbe,
        onNavigateSettings = onNavigateSettings,
        onTogglePlayPause = { togglePlaybackWithDeck(fromButton = false) },
        onSkipNext = { swapCassette(1, fromSwipe = false) },
        onSkipPrevious = { swapCassette(-1, fromSwipe = false) },
        onStopAndReset = onStopAndReset,
        onRestartTrack = onRestartTrack,
        onCyclePlaybackMode = onCyclePlaybackMode,
        onSeekTo = onSeekTo,
        onVolumeChange = onVolumeChange,
        onToggleLyrics = onToggleLyrics,
        onDockIndexChange = onDockIndexChange,
        onPivotSmartDj = onPivotSmartDj,
        onSelectTrack = onSelectTrack,
        onSetSmartDjVoice = onSetSmartDjVoice,
        onSetSmartTransitions = onSetSmartTransitions,
        onLoadLrcFile = onLoadLrcFile,
        onRefreshLyrics = onRefreshLyrics,
        onToggleAutoRomanize = onToggleAutoRomanize,
        onPlayFromUpNext = onPlayFromUpNext,
        onRemoveFromUpNext = onRemoveFromUpNext,
        onMoveUpNext = onMoveUpNext,
        onClearUpNext = onClearUpNext,
        onToggleLikeTrack = onToggleLikeTrack,
        onAddTrackToPlaylist = onAddTrackToPlaylist,
        onCreatePlaylist = onCreatePlaylist,
        onSheetDragDelta = onSheetDragDelta,
        onSheetDragEnd = onSheetDragEnd,
        onSheetDragCancel = onSheetDragCancel,
        onSeekScrubStep = { targetMs, dx ->
            val dir = when {
                dx > 0.5f -> 1
                dx < -0.5f -> -1
                targetMs >= latestDurationMs -> 1
                targetMs <= 0L -> -1
                else -> seekSpinDir
            }
            seekSpinDir = dir
            val mode = cassetteSeekModeFor(dir, targetMs, latestDurationMs)
            if (mode == CassetteSeekMode.FF || mode == CassetteSeekMode.REW) {
                emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
            }
        },
        onSeekScrubEnd = {
            seekSpinDir = 0
        },
    ) { track, progress, onTapStage ->
        val artSharedMod = if (sharedCtx != null && sharedVisibilityScope != null) {
            with(sharedCtx.sharedTransitionScope) {
                Modifier.sharedElement(
                    sharedContentState = rememberSharedContentState(key = "player_artwork"),
                    animatedVisibilityScope = sharedVisibilityScope,
                    boundsTransform = { _, _ -> motion.smoothSpringSpec() },
                )
            }
        } else {
            Modifier
        }

        val colorScheme = MaterialTheme.colorScheme
        val shellSurface = colorScheme.surfaceContainerHighest
        val bayBackground = colorScheme.surfaceContainerLowest
        val deckPanel = colorScheme.surfaceContainerHigh
        val accent = colorScheme.primary
        val secondary = colorScheme.secondary
        val tertiary = colorScheme.tertiary
        val outline = colorScheme.outlineVariant
        val density = LocalDensity.current

        val animatedSwapRatio by animateFloatAsState(
            targetValue = swapSlideOffsetRatio,
            animationSpec = motion.tweenSpec(240),
            label = "cassetteSwapSlideRatio",
        )
        val animatedSwapAlpha by animateFloatAsState(
            targetValue = swapAlphaOverride,
            animationSpec = motion.tweenSpec(210),
            label = "cassetteSwapAlpha",
        )
        val strainJitterXDp = when (strainShakeTick) {
            1 -> (-1.2).dp
            2 -> 1.3.dp
            3 -> (-0.8).dp
            else -> 0.dp
        }
        val strainJitterYDp = when (strainShakeTick) {
            1, 3 -> 0.7.dp
            2 -> (-0.6).dp
            else -> 0.dp
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .fillMaxWidth()
                    .offset(x = strainJitterXDp, y = strainJitterYDp)
                    .testTag("cassette_deck_stage"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Top-Edge Mechanical Walkman Transport Piano Keys (REW, PLAY, FF, STOP, EJECT)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 8.dp, bottomEnd = 8.dp))
                        .background(deckPanel.copy(alpha = 0.92f))
                        .border(1.dp, outline.copy(alpha = 0.65f), RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 8.dp, bottomEnd = 8.dp))
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WalkmanHoldSeekKey(
                        icon = Icons.Filled.FastRewind,
                        label = "REW",
                        depressed = heldSeekKeyDir < 0 || seekSpinDir < 0,
                        accent = tertiary,
                        tag = "cassette_key_rew",
                        enabled = !isSwapping && !isDoorOpen,
                        onPressStart = { heldSeekKeyDir = -1 },
                        onPressEnd = {
                            if (heldSeekKeyDir < 0) {
                                heldSeekKeyDir = 0
                                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                setStatus("REW · ${formatDurationMs(latestPositionMs)}")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    WalkmanTransportKey(
                        icon = Icons.Filled.PlayArrow,
                        label = "PLAY",
                        depressed = uiState.isPlaying && !isDoorOpen && !isSwapping,
                        accent = accent,
                        tag = "cassette_key_play",
                        onClick = {
                            if (!uiState.isPlaying || isDoorOpen) {
                                togglePlaybackWithDeck(fromButton = true)
                            }
                        },
                        modifier = Modifier.weight(1.15f),
                    )
                    WalkmanHoldSeekKey(
                        icon = Icons.Filled.FastForward,
                        label = "FF",
                        depressed = heldSeekKeyDir > 0 || seekSpinDir > 0,
                        accent = tertiary,
                        tag = "cassette_key_ff",
                        enabled = !isSwapping && !isDoorOpen,
                        onPressStart = { heldSeekKeyDir = 1 },
                        onPressEnd = {
                            if (heldSeekKeyDir > 0) {
                                heldSeekKeyDir = 0
                                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                setStatus("FF · ${formatDurationMs(latestPositionMs)}")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    WalkmanTransportKey(
                        icon = Icons.Filled.Stop,
                        label = "STOP",
                        depressed = isStopFlashing,
                        accent = secondary,
                        tag = "cassette_key_stop",
                        onClick = {
                            if (uiState.isPlaying) {
                                togglePlaybackWithDeck(fromButton = true)
                            } else {
                                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                scope.launch {
                                    isStopFlashing = true
                                    delay(160L)
                                    isStopFlashing = false
                                }
                                setStatus("Stopped · Head retracted")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    WalkmanTransportKey(
                        icon = Icons.Filled.Eject,
                        label = "EJECT",
                        depressed = isDoorOpen,
                        accent = tertiary,
                        tag = "cassette_key_eject",
                        onClick = {
                            if (!isSwapping) {
                                emitPlayerSfx(PlayerUiSfx.CASSETTE_KEY_EJECT)
                                if (isDoorOpen) {
                                    closeDoor(resumeAfter = false, reason = "Door latched · Paused")
                                } else {
                                    openDoor("Door unlatched · Ready to swap")
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Recessed Cassette Well + Internal Drive Spindles + Interactive Cartridge + Hinged Door
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.56f),
                ) {
                    val bayWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val swipeSwapThresholdPx = with(density) { 45.dp.toPx() }
                    val spindleClearancePx = with(density) { 22.dp.toPx() }
                    val lockResistMaxPx = with(density) { 7.dp.toPx() }
                    val doorSwipeSlopPx = with(density) { 6.dp.toPx() }

                    // Recessed Walkman Deck Bay Interior (visible behind lifted/swapping cassette)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(18.dp))
                            .background(bayBackground)
                            .border(1.5.dp, outline.copy(alpha = 0.7f), RoundedCornerShape(18.dp)),
                    ) {
                        // Internal Drive Spindles & Metallic Head Plate
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val leftSpindle = Offset(w * 0.305f, h * 0.50f)
                            val rightSpindle = Offset(w * 0.695f, h * 0.50f)
                            val r = (h * 0.105f).coerceAtLeast(10.dp.toPx())
                            listOf(leftSpindle to leftReelAngle, rightSpindle to rightReelAngle).forEach { (c, ang) ->
                                drawCircle(colorScheme.surfaceContainer, radius = r, center = c)
                                drawCircle(
                                    color = outline.copy(alpha = 0.65f),
                                    radius = r,
                                    center = c,
                                    style = Stroke(width = 1.2.dp.toPx()),
                                )
                                rotate(ang, pivot = c) {
                                    for (i in 0 until 6) {
                                        val rad = Math.toRadians(i * 60.0)
                                        drawLine(
                                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                            start = Offset(
                                                (c.x + cos(rad) * r * 0.45f).toFloat(),
                                                (c.y + sin(rad) * r * 0.45f).toFloat(),
                                            ),
                                            end = Offset(
                                                (c.x + cos(rad) * r * 0.90f).toFloat(),
                                                (c.y + sin(rad) * r * 0.90f).toFloat(),
                                            ),
                                            strokeWidth = 2.dp.toPx(),
                                            cap = StrokeCap.Round,
                                        )
                                    }
                                }
                                drawCircle(accent.copy(alpha = 0.4f), radius = r * 0.28f, center = c)
                            }
                        }

                        // Retractable Magnetic Read Head & Pinch Rollers at Bottom of Bay
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth(0.76f)
                                .height(22.dp)
                                .offset(y = headEngageOffsetDp)
                                .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                .background(shellSurface.copy(alpha = 0.85f))
                                .border(1.dp, outline.copy(alpha = 0.55f), RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                .padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 16.dp, height = 7.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(colorScheme.onSurfaceVariant.copy(alpha = 0.7f)),
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 34.dp, height = 10.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(accent.copy(alpha = if (uiState.isPlaying && !isDoorOpen) 0.85f else 0.35f)),
                            )
                            Box(
                                modifier = Modifier
                                    .size(width = 16.dp, height = 7.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(colorScheme.onSurfaceVariant.copy(alpha = 0.7f)),
                            )
                        }
                    }

                    // Interactive Translucent Type-IV Stereo Cassette Cartridge
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .offset {
                                IntOffset(
                                    x = (shellFollowTxPx + animatedSwapRatio * bayWidthPx).roundToInt(),
                                    y = (shellLockedResistYPx + with(density) { shellLiftDp.toPx() }).roundToInt(),
                                )
                            }
                            .graphicsLayer {
                                scaleX = shellScale
                                scaleY = shellScale
                                alpha = animatedSwapAlpha
                                cameraDistance = 12f * density.density
                                if (isShellHeld || (isShellDragging && isDoorOpen)) {
                                    rotationX = 4f
                                    rotationY = (shellFollowTxPx / bayWidthPx * 10f).coerceIn(-5f, 5f)
                                    rotationZ = (shellFollowTxPx / bayWidthPx * 4f).coerceIn(-2f, 2f)
                                } else {
                                    rotationZ = (shellLockedResistYPx * 0.08f)
                                }
                            }
                            .shadow(
                                elevation = if (isShellHeld || isDoorOpen) 16.dp else 6.dp,
                                shape = RoundedCornerShape(18.dp),
                                clip = false,
                            )
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        colorScheme.surfaceContainerHigh,
                                        colorScheme.surfaceContainerLowest,
                                        colorScheme.surfaceContainer,
                                    ),
                                ),
                            )
                            .border(1.5.dp, outline.copy(alpha = 0.75f), RoundedCornerShape(18.dp))
                            .pointerInput(isDoorOpen, isSwapping) {
                                val touchSlop = viewConfiguration.touchSlop
                                awaitEachGesture {
                                    if (isSwapping || isDoorDragging) return@awaitEachGesture
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val startX = down.position.x
                                    val startY = down.position.y
                                    var lastX = startX
                                    var startPosMs = latestPositionMs
                                    var moved = false
                                    var dxTotal = 0f
                                    var dyTotal = 0f

                                    if (isDoorOpen) {
                                        isShellHeld = true
                                        emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_LIFT)
                                    }

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break

                                        if (!change.pressed) {
                                            change.consume()
                                            isShellHeld = false
                                            isShellDragging = false
                                            seekSpinDir = 0

                                            if (!isDoorOpen) {
                                                val wasLockedPull = dyTotal < -with(density) { 12.dp.toPx() } && abs(dyTotal) > abs(dxTotal)
                                                shellLockedResistYPx = 0f
                                                if (wasLockedPull) {
                                                    emitPlayerSfx(PlayerUiSfx.CASSETTE_DOOR_LOCKED_RESIST)
                                                    setStatus("Open door to swap tape")
                                                } else if (!moved) {
                                                    togglePlaybackWithDeck(fromButton = false)
                                                } else {
                                                    setStatus("Seeked to ${formatDurationMs(latestPositionMs)}")
                                                }
                                            } else if (abs(dxTotal) > swipeSwapThresholdPx) {
                                                shellTargetTxPx = 0f
                                                swapCassette(if (dxTotal < 0f) 1 else -1, fromSwipe = true)
                                            } else {
                                                shellTargetTxPx = 0f
                                                scope.launch {
                                                    delay(300L)
                                                    isSeatingResist = true
                                                    emitPlayerSfx(PlayerUiSfx.CASSETTE_TAPE_SEAT)
                                                    delay(150L)
                                                    isSeatingResist = false
                                                }
                                            }
                                            break
                                        }

                                        dxTotal = change.position.x - startX
                                        dyTotal = change.position.y - startY
                                        val stepDx = change.position.x - lastX
                                        lastX = change.position.x
                                        val dist = hypot(dxTotal, dyTotal)

                                        if (!moved && dist > touchSlop) {
                                            moved = true
                                            startPosMs = latestPositionMs
                                            if (isDoorOpen) {
                                                isShellHeld = false
                                                isShellDragging = true
                                            }
                                        }

                                        if (moved) {
                                            change.consume()
                                            if (!isDoorOpen) {
                                                if (dyTotal < -with(density) { 10.dp.toPx() } && abs(dyTotal) > abs(dxTotal)) {
                                                    shellLockedResistYPx = (dyTotal * 0.14f).coerceIn(-lockResistMaxPx, 0f)
                                                } else if (abs(dxTotal) > touchSlop) {
                                                    val dur = latestDurationMs
                                                    if (dur > 0L) {
                                                        val deltaMs = ((dxTotal / (bayWidthPx * 0.72f)) * dur).toLong()
                                                        val nextMs = (startPosMs + deltaMs).coerceIn(0L, dur)
                                                        latestOnSeekTo(nextMs)
                                                        val scrubDir = when {
                                                            stepDx > 0.5f -> 1
                                                            stepDx < -0.5f -> -1
                                                            nextMs >= dur && dxTotal > 0f -> 1
                                                            nextMs <= 0L && dxTotal < 0f -> -1
                                                            else -> seekSpinDir
                                                        }
                                                        seekSpinDir = scrubDir
                                                        if (cassetteSeekModeFor(scrubDir, nextMs, dur) in setOf(CassetteSeekMode.FF, CassetteSeekMode.REW)) {
                                                            emitPlayerSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
                                                        }
                                                    }
                                                }
                                            } else {
                                                val absDx = abs(dxTotal)
                                                val sgn = if (dxTotal < 0f) -1f else 1f
                                                shellTargetTxPx = if (absDx <= spindleClearancePx) {
                                                    dxTotal * 0.42f
                                                } else {
                                                    sgn * (spindleClearancePx * 0.42f + (absDx - spindleClearancePx) * 0.85f)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            .padding(12.dp)
                            .testTag("cassette_shell"),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // J-Card Label Header using Base Theme Tokens (tap badge for Stream Info)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                colorScheme.surfaceContainerHighest,
                                                colorScheme.surfaceContainer,
                                            ),
                                        ),
                                    )
                                    .border(1.dp, outline.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                StitchTrackArtwork(
                                    uri = track?.uri,
                                    contentDescription = track?.title ?: "Cassette J-card cover",
                                    maxDimPx = 256,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .then(artSharedMod)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(onClick = onTapStage),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track?.title ?: "SIDE A · NO TAPE",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = track?.artist ?: "TYPE IV METAL · 70μs EQ",
                                        style = MonoSmStyle,
                                        color = colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colorScheme.primaryContainer.copy(alpha = 0.4f))
                                        .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                                        .clickable(onClick = onTapStage)
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                ) {
                                    val fmtTag = track?.let {
                                        "${it.codec.name} ${String.format(Locale.US, "%.1f", it.format.sampleRate / 1000f)}"
                                    } ?: "METAL"
                                    Text(
                                        text = fmtTag,
                                        style = MonoSmStyle,
                                        color = accent,
                                    )
                                }
                            }

                            // Center Translucent Tape Window + Dynamic Supply/Take-up Spools
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(vertical = 7.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colorScheme.surfaceContainerLowest.copy(alpha = 0.92f))
                                    .border(1.dp, outline.copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val w = size.width
                                    val h = size.height
                                    val leftCenter = Offset(w * 0.27f, h * 0.50f)
                                    val rightCenter = Offset(w * 0.73f, h * 0.50f)
                                    val maxSpoolR = (h * 0.45f).coerceAtLeast(18.dp.toPx())
                                    val minSpoolR = (h * 0.20f).coerceAtLeast(10.dp.toPx())
                                    val (supplyFrac, takeUpFrac) = cassetteSpoolRadiiFraction(progress)
                                    val supplyR = minSpoolR + (maxSpoolR - minSpoolR) * supplyFrac
                                    val takeUpR = minSpoolR + (maxSpoolR - minSpoolR) * takeUpFrac

                                    val tapePath = Path().apply {
                                        moveTo(leftCenter.x - supplyR * 0.5f, leftCenter.y + supplyR * 0.78f)
                                        lineTo(w * 0.18f, h * 0.88f)
                                        lineTo(w * 0.82f, h * 0.88f)
                                        lineTo(rightCenter.x + takeUpR * 0.5f, rightCenter.y + takeUpR * 0.78f)
                                    }
                                    drawPath(
                                        path = tapePath,
                                        color = colorScheme.onSurfaceVariant.copy(alpha = 0.42f),
                                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                                    )

                                    drawCircle(colorScheme.surfaceContainer, radius = supplyR, center = leftCenter)
                                    drawCircle(
                                        color = outline.copy(alpha = 0.65f),
                                        radius = supplyR * 0.86f,
                                        center = leftCenter,
                                        style = Stroke(width = 1.dp.toPx()),
                                    )
                                    drawCircle(colorScheme.surfaceContainer, radius = takeUpR, center = rightCenter)
                                    drawCircle(
                                        color = outline.copy(alpha = 0.65f),
                                        radius = takeUpR * 0.86f,
                                        center = rightCenter,
                                        style = Stroke(width = 1.dp.toPx()),
                                    )

                                    val hubR = (h * 0.185f).coerceAtLeast(9.dp.toPx())
                                    fun drawHub(center: Offset, angleDeg: Float) {
                                        drawCircle(colorScheme.onSurface.copy(alpha = 0.88f), radius = hubR, center = center)
                                        drawCircle(colorScheme.surfaceContainerLowest, radius = hubR * 0.60f, center = center)
                                        rotate(angleDeg, pivot = center) {
                                            for (i in 0 until 6) {
                                                val rad = Math.toRadians((i * 60.0))
                                                val sx = (center.x + cos(rad) * hubR * 0.54f).toFloat()
                                                val sy = (center.y + sin(rad) * hubR * 0.54f).toFloat()
                                                val ex = (center.x + cos(rad) * hubR * 0.92f).toFloat()
                                                val ey = (center.y + sin(rad) * hubR * 0.92f).toFloat()
                                                drawLine(
                                                    color = colorScheme.onSurface.copy(alpha = 0.90f),
                                                    start = Offset(sx, sy),
                                                    end = Offset(ex, ey),
                                                    strokeWidth = 2.6.dp.toPx(),
                                                    cap = StrokeCap.Round,
                                                )
                                            }
                                        }
                                        drawCircle(accent.copy(alpha = 0.8f), radius = hubR * 0.25f, center = center)
                                    }

                                    drawHub(leftCenter, leftReelAngle)
                                    drawHub(rightCenter, rightReelAngle)

                                    for (t in 0..8) {
                                        val tx = w * (0.39f + t * 0.0275f)
                                        val tickH = if (t % 2 == 0) 6.dp.toPx() else 3.dp.toPx()
                                        drawLine(
                                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                            start = Offset(tx, h * 0.5f - tickH * 0.5f),
                                            end = Offset(tx, h * 0.5f + tickH * 0.5f),
                                            strokeWidth = 1.dp.toPx(),
                                        )
                                    }
                                }
                            }

                            // Lower Cassette Guide Bridge & Live Mechanical Status
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(26.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(shellSurface.copy(alpha = 0.45f))
                                    .border(1.dp, outline.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(outline))
                                Text(
                                    text = deckStatusText ?: when {
                                        isDoorOpen -> "DOOR OPEN · SWIPE TAPE TO SWAP"
                                        seekSpinDir > 0 -> "FAST FORWARD · >>"
                                        seekSpinDir < 0 -> "REWIND · <<"
                                        uiState.isPlaying -> "PLAY · 4.76 cm/s"
                                        else -> "PAUSE · HEAD RETRACTED"
                                    },
                                    style = MonoSmStyle,
                                    color = if (isStraining) tertiary else accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Box(Modifier.size(7.dp).clip(CircleShape).background(outline))
                            }
                        }
                    }

                    // Hinged Translucent Smoked-Glass Cassette Door Overlay & Spring Latch Pin
                    val doorProgress = (abs(doorAngleDeg) / 56f).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                cameraDistance = 14f * density.density
                                transformOrigin = TransformOrigin(0.5f, 1f)
                                rotationX = doorAngleDeg
                                translationY = (doorProgress * 10.dp.toPx()) + (shellLockedResistYPx * 0.35f)
                                alpha = 1f - doorProgress * 0.32f
                            }
                            .clip(RoundedCornerShape(18.dp))
                            .border(
                                width = if (isDoorOpen) 1.5.dp else 1.dp,
                                color = if (isDoorOpen) accent.copy(alpha = 0.55f) else outline.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(18.dp),
                            )
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        colorScheme.onSurface.copy(alpha = 0.06f),
                                        Color.Transparent,
                                        colorScheme.surface.copy(alpha = 0.14f),
                                    ),
                                ),
                            ),
                    ) {
                        // Top Latch Strip: remains comfortably tappable/draggable even while open!
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(if (isDoorOpen) 48.dp else 32.dp)
                                .pointerInput(isDoorOpen, isSwapping) {
                                    awaitEachGesture {
                                        if (isSwapping) return@awaitEachGesture
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val startY = down.position.y
                                        var moved = false
                                        val baseAngle = if (isDoorOpen) -56f else 0f
                                        doorDragAngleDeg = baseAngle
                                        isDoorDragging = true

                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                                ?: event.changes.firstOrNull()
                                                ?: break

                                            if (!change.pressed) {
                                                change.consume()
                                                isDoorDragging = false
                                                if (!moved) {
                                                    if (isDoorOpen) {
                                                        closeDoor(resumeAfter = true, reason = "Door latched · Playing")
                                                    } else {
                                                        openDoor("Door unlatched · Ready to swap")
                                                    }
                                                } else if (doorDragAngleDeg < -28f) {
                                                    if (!isDoorOpen) openDoor("Door unlatched · Ready to swap")
                                                } else {
                                                    if (isDoorOpen) closeDoor(resumeAfter = true, reason = "Door latched · Playing")
                                                }
                                                break
                                            }

                                            val dy = change.position.y - startY
                                            if (!moved && abs(dy) > doorSwipeSlopPx) {
                                                moved = true
                                            }
                                            if (moved) {
                                                change.consume()
                                                doorDragAngleDeg = (baseAngle - dy * 0.45f).coerceIn(-62f, 2f)
                                            }
                                        }
                                    }
                                }
                                .semantics {
                                    contentDescription = if (isDoorOpen) "Close cassette door" else "Open cassette door"
                                    stateDescription = if (isDoorOpen) "Open" else "Latched"
                                }
                                .testTag("cassette_door_cover"),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .width(44.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (isDoorOpen) accent else outline.copy(alpha = 0.7f)),
                            )
                        }
                    }
                }

                // Dual LED VU Level Bar Strip underneath deck
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colorScheme.surfaceContainerHigh.copy(alpha = 0.78f))
                        .border(1.dp, outline.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onTapStage,
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("VU", style = MonoSmStyle, color = accent)
                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .height(10.dp),
                    ) {
                        val segs = 18
                        val gap = 3.dp.toPx()
                        val segW = ((size.width - gap * (segs - 1)) / segs).coerceAtLeast(2f)
                        val activeSegs = when {
                            isStraining -> segs - 1
                            uiState.isPlaying || seekSpinDir != 0 -> {
                                val pulse = abs(sin(Math.toRadians((leftReelAngle * 2.3).toDouble()))).toFloat()
                                (8 + (pulse * 8f)).toInt().coerceIn(4, segs)
                            }
                            else -> 2
                        }
                        for (i in 0 until segs) {
                            val lit = i < activeSegs
                            val c = when {
                                i >= 15 -> colorScheme.error
                                i >= 11 -> tertiary
                                else -> secondary
                            }
                            drawRoundRect(
                                color = if (lit) c else c.copy(alpha = 0.16f),
                                topLeft = Offset(i * (segW + gap), 0f),
                                size = Size(segW, size.height),
                                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                            )
                        }
                    }
                    Text(
                        text = when {
                            isDoorOpen -> "OPEN"
                            seekSpinDir > 0 -> "FF"
                            seekSpinDir < 0 -> "REW"
                            uiState.isPlaying -> "REC/PB"
                            else -> "STBY"
                        },
                        style = MonoSmStyle,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun WalkmanTransportKey(
    icon: ImageVector,
    label: String,
    depressed: Boolean,
    accent: Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val keyOffsetY by animateDpAsState(
        targetValue = if (depressed) 3.dp else 0.dp,
        animationSpec = motion.microSpringSpec(),
        label = "keyDepth_$tag",
    )
    val surfaceBg = if (depressed) {
        MaterialTheme.colorScheme.surfaceContainerLowest
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderCol = if (depressed) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minHeight = 48.dp)
            .offset(y = keyOffsetY)
            .clip(RoundedCornerShape(8.dp))
            .background(surfaceBg)
            .border(1.dp, borderCol, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .semantics {
                contentDescription = "Cassette $label key"
                stateDescription = if (depressed) "Depressed" else "Released"
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (depressed) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MonoSmStyle,
                color = if (depressed) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun WalkmanHoldSeekKey(
    icon: ImageVector,
    label: String,
    depressed: Boolean,
    accent: Color,
    tag: String,
    enabled: Boolean,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val keyOffsetY by animateDpAsState(
        targetValue = if (depressed) 3.dp else 0.dp,
        animationSpec = motion.microSpringSpec(),
        label = "holdKeyDepth_$tag",
    )
    val latestEnabled by rememberUpdatedState(enabled)
    val latestStart by rememberUpdatedState(onPressStart)
    val latestEnd by rememberUpdatedState(onPressEnd)
    val surfaceBg = if (depressed) {
        MaterialTheme.colorScheme.surfaceContainerLowest
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val borderCol = if (depressed) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minHeight = 48.dp)
            .offset(y = keyOffsetY)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(8.dp))
            .background(surfaceBg)
            .border(1.dp, borderCol, RoundedCornerShape(8.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) return@awaitEachGesture
                    down.consume()
                    latestStart()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                        }
                    } finally {
                        latestEnd()
                    }
                }
            }
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Cassette $label key"
                stateDescription = if (depressed) "Seeking" else "Idle"
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (depressed) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MonoSmStyle,
                color = if (depressed) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
