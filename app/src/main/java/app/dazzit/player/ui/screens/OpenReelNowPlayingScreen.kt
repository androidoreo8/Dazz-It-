package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.components.rememberDeckLight
import app.dazzit.player.ui.components.Pressing
import app.dazzit.player.ui.components.pressedSurface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.TapeMagneticColor
import app.dazzit.player.data.TapeReelColorMode
import app.dazzit.player.data.TapeReelFinish
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.TrackTransitionReason
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.playerBackgroundStyled
import app.dazzit.player.ui.theme.rememberArtworkPalette
import app.dazzit.player.ui.theme.resolvePlayerElementColors
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure tape-pack radius transfer formula for Open Reel supply/take-up spools.
 * Conserves cross-sectional tape area accurately as playback progress sweeps 0..1.
 */
fun computeOpenReelRadii(
    progress: Float,
    minRadius: Float,
    maxRadius: Float,
): Pair<Float, Float> {
    val p = progress.coerceIn(0f, 1f)
    val minSq = minRadius * minRadius
    val maxSq = maxRadius * maxRadius
    val spanSq = (maxSq - minSq).coerceAtLeast(0f)
    val leftRadius = sqrt(minSq + spanSq * (1f - p))
    val rightRadius = sqrt(minSq + spanSq * p)
    return leftRadius to rightRadius
}

/**
 * Mechanical transport phase for the Open Reel deck.
 * Playback is strictly forbidden unless both reels are mounted and tape is threaded.
 */
enum class OpenReelTransportPhase {
    UNMOUNTED,
    MOUNTING,
    MOUNTED_UNTHREADED,
    THREADING,
    READY,
    PLAYING,
}

/**
 * Pure playback gate check for the Open Reel transport.
 */
fun shouldAllowOpenReelPlayback(
    leftMounted: Boolean,
    rightMounted: Boolean,
    tapeThreaded: Boolean,
): Boolean = leftMounted && rightMounted && tapeThreaded

/**
 * Borderless skeuomorphic Open Reel deck stage designed to sit directly inside
 * [AnalogNowPlayingShell] so it shares the Default player's bottom UI seamlessly.
 *
 * Gesture state machine:
 * - Drag any part of the tape path between the reels to unthread / rethread.
 * - Drag either reel to unmount / remount it (requires tape to be unthreaded first).
 * - Horizontal swipe left (next) / right (previous) skips ONLY when tape is unthreaded
 *   and both reels are unmounted.
 * - Seeking triggers Cassette seek chatter / strain shake and transport buttons animate reels.
 */
@Composable
internal fun OpenReelDeckStage(
    uiState: DazzitUiState,
    progress: Float,
    seekSpinDir: Int,
    strainOffsetX: Float,
    strainOffsetY: Float,
    strainRotDeg: Float,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSwapTriggerToken: Long,
    onSwapDirection: Int,
    onTapStageForInfo: () -> Unit,
    onSwipeReadyChanged: (Boolean) -> Unit = {},
    playRequestToken: Long = 0L,
    onPlaybackReady: (() -> Unit)? = null,
    onReadinessChanged: ((Boolean) -> Unit)? = null,
    onPauseForSwap: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val track = uiState.activeTrack
    val config = uiState.settings.cassettePlayerConfig
    val palette = rememberArtworkPalette(
        artworkUri = track?.uri,
        coverUrl = track?.coverUrl,
        fallbackKey = track?.id,
    )
    val elementColors = resolvePlayerElementColors(
        style = uiState.settings.playerElementColorStyle,
        palette = palette,
        fallbackPrimary = MaterialTheme.colorScheme.primary,
        fallbackContainer = MaterialTheme.colorScheme.surfaceContainerHigh,
        fallbackOnPrimary = MaterialTheme.colorScheme.onPrimary,
    )

    var leftReelMounted by remember { mutableStateOf(true) }
    var rightReelMounted by remember { mutableStateOf(true) }
    var tapeThreaded by remember { mutableStateOf(true) }
    var transportPhase by remember { mutableStateOf(OpenReelTransportPhase.READY) }
    var isPreparingPlay by remember { mutableStateOf(false) }
    val resistShakeAnim = remember { Animatable(0f) }
    var resistShakeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var prepareJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val prepareGen = remember { object { var value = 0L } }

    val swapSlideRatio = remember { Animatable(0f) }
    val swapAlpha = remember { Animatable(1f) }
    val swapCoord = remember { DeckSwapCoordinator() }
    var swapJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var isSwapping by remember { mutableStateOf(false) }

    val latestOnPlaybackReady by rememberUpdatedState(onPlaybackReady)
    val readyToPlay = shouldAllowOpenReelPlayback(leftReelMounted, rightReelMounted, tapeThreaded)
    val readyToSwipe = !tapeThreaded && !leftReelMounted && !rightReelMounted
    LaunchedEffect(readyToSwipe) {
        onSwipeReadyChanged(readyToSwipe)
    }
    LaunchedEffect(readyToPlay) {
        onReadinessChanged?.invoke(readyToPlay)
    }

    LaunchedEffect(leftReelMounted, rightReelMounted, tapeThreaded, uiState.isPlaying, isPreparingPlay) {
        if (!isPreparingPlay) {
            transportPhase = when {
                !leftReelMounted || !rightReelMounted -> OpenReelTransportPhase.UNMOUNTED
                !tapeThreaded -> OpenReelTransportPhase.MOUNTED_UNTHREADED
                uiState.isPlaying -> OpenReelTransportPhase.PLAYING
                else -> OpenReelTransportPhase.READY
            }
        }
    }

    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val deepPerf = app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val animateMotion = motion.enabled && !deepPerf
    val deckLight = rememberDeckLight(uiState.activeTrack)
    val playSfx = LocalPlayerUiSfx.current

    fun cancelPreparePlay() {
        prepareGen.value += 1L
        prepareJob?.cancel()
        prepareJob = null
        isPreparingPlay = false
    }

    // Chronological mount -> thread -> engage -> spinup sequence before starting audio playback.
    fun launchChronologicalPrepareAndPlay() {
        if (swapCoord.isSwapping) {
            swapCoord.setResumeAfterSwap(true)
            return
        }
        cancelPreparePlay()
        val myGen = prepareGen.value
        isPreparingPlay = true
        prepareJob = scope.launch {
            try {
                if (!leftReelMounted) {
                    transportPhase = OpenReelTransportPhase.MOUNTING
                    playSfx(PlayerUiSfx.REEL_MOUNT)
                    leftReelMounted = true
                    if (animateMotion) delay(380L)
                }
                if (!rightReelMounted) {
                    transportPhase = OpenReelTransportPhase.MOUNTING
                    playSfx(PlayerUiSfx.REEL_MOUNT)
                    rightReelMounted = true
                    if (animateMotion) delay(380L)
                }
                if (!tapeThreaded) {
                    transportPhase = OpenReelTransportPhase.THREADING
                    playSfx(PlayerUiSfx.REEL_THREAD)
                    tapeThreaded = true
                    if (animateMotion) delay(440L)
                }
                if (prepareGen.value == myGen && shouldAllowOpenReelPlayback(leftReelMounted, rightReelMounted, tapeThreaded)) {
                    playSfx(PlayerUiSfx.REEL_ENGAGE)
                    if (animateMotion) delay(160L)
                    if (prepareGen.value != myGen) return@launch
                    playSfx(PlayerUiSfx.REEL_SPINUP)
                    transportPhase = OpenReelTransportPhase.READY
                    latestOnPlaybackReady?.invoke()
                }
            } finally {
                if (prepareGen.value == myGen) {
                    isPreparingPlay = false
                }
            }
        }
    }

    var lastHandledPlayReqToken by remember { mutableStateOf(playRequestToken) }
    LaunchedEffect(playRequestToken) {
        if (playRequestToken != lastHandledPlayReqToken) {
            lastHandledPlayReqToken = playRequestToken
            launchChronologicalPrepareAndPlay()
        }
    }

    // Rewind foley when actively scrubbing/seeking
    LaunchedEffect(seekSpinDir, readyToPlay) {
        if (seekSpinDir != 0 && readyToPlay) {
            while (true) {
                playSfx(PlayerUiSfx.REEL_REWIND)
                delay(240L)
            }
        }
    }

    fun triggerResistShake() {
        playSfx(PlayerUiSfx.REEL_STOP)
        if (!animateMotion) return
        resistShakeJob?.cancel()
        resistShakeJob = scope.launch {
            resistShakeAnim.knock(-10f)
        }
    }

    fun runSwapAnimation(dir: Int, autoMountAndThread: Boolean = false) {
        cancelPreparePlay()
        val start = swapCoord.requestSwap(
            dir = dir,
            currentlyPlaying = autoMountAndThread,
            callSkipCallback = false,
            fromSwipe = false,
        )
        swapJob?.cancel()
        isSwapping = true
        if (!autoMountAndThread && uiState.isPlaying && !start.wasAlreadySwapping) {
            onPauseForSwap?.invoke()
        }
        swapJob = scope.launch {
            try {
                if (!start.wasAlreadySwapping) {
                    tapeThreaded = false
                    playSfx(PlayerUiSfx.REEL_STOP)
                    if (animateMotion) delay(120L)
                    leftReelMounted = false
                    rightReelMounted = false
                    playSfx(PlayerUiSfx.REEL_REWIND)
                } else {
                    // The reels may already be back on when the next skip arrives.
                    tapeThreaded = false
                    leftReelMounted = false
                    rightReelMounted = false
                }
                if (animateMotion) {
                    val outTarget = if (start.dir > 0) -1.1f else 1.1f
                    val outAlpha = launch { swapAlpha.animateTo(0f, motion.microSpringSpec()) }
                    val outSlide = launch { swapSlideRatio.animateTo(outTarget, motion.smoothSpringSpec()) }
                    outAlpha.join()
                    outSlide.join()
                    swapSlideRatio.snapTo(if (start.dir > 0) 1.1f else -1.1f)
                    delay(24L)
                    playSfx(PlayerUiSfx.REEL_MOUNT)
                    val inAlpha = launch { swapAlpha.animateTo(1f, motion.microSpringSpec()) }
                    val inSlide = launch { swapSlideRatio.animateTo(0f, motion.momentumSpringSpec(dampingRatio = 0.84f, responseSeconds = 0.34f)) }
                    inAlpha.join()
                    inSlide.join()
                } else {
                    playSfx(PlayerUiSfx.REEL_MOUNT)
                }
                if (swapCoord.isCurrent(start.generation) && swapCoord.resumeAfterSwap) {
                    leftReelMounted = true
                    rightReelMounted = true
                    if (animateMotion) delay(80L)
                    tapeThreaded = true
                    playSfx(PlayerUiSfx.REEL_THREAD)
                    if (animateMotion) delay(120L)
                    if (!swapCoord.isCurrent(start.generation)) return@launch
                    playSfx(PlayerUiSfx.REEL_ENGAGE)
                    transportPhase = OpenReelTransportPhase.READY
                    latestOnPlaybackReady?.invoke()
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    swapSlideRatio.snapTo(0f)
                    swapAlpha.snapTo(1f)
                    isSwapping = false
                }
            }
        }
    }

    // Track whether playback was active before a skip (for bottom-player skip auto-play rule)
    var lastKnownPlaying by remember { mutableStateOf(uiState.isPlaying) }
    LaunchedEffect(uiState.isPlaying) {
        if (!isSwapping) {
            lastKnownPlaying = uiState.isPlaying
        }
    }

    // Trigger swap animation on both explicit token bumps, auto-advance, and bottom-player skips
    var lastTransitionId by remember { mutableStateOf(uiState.trackTransitionEvent.eventId) }
    LaunchedEffect(uiState.trackTransitionEvent.eventId) {
        val ev = uiState.trackTransitionEvent
        if (ev.eventId != lastTransitionId) {
            lastTransitionId = ev.eventId
            when {
                ev.reason == TrackTransitionReason.AUTO_ADVANCE && !isSwapping -> {
                    runSwapAnimation(dir = 1, autoMountAndThread = true)
                }
                ev.reason == TrackTransitionReason.MANUAL_SKIP && !isSwapping -> {
                    // Bottom-player skip: auto-mount, thread & resume ONLY if already playing!
                    runSwapAnimation(dir = if (ev.direction < 0) -1 else 1, autoMountAndThread = lastKnownPlaying)
                }
            }
        }
    }
    var lastSwapToken by remember { mutableStateOf(onSwapTriggerToken) }
    LaunchedEffect(onSwapTriggerToken) {
        if (onSwapTriggerToken != lastSwapToken) {
            lastSwapToken = onSwapTriggerToken
            // The same track change also arrives above; starting twice would turn the reels around.
            if (!isSwapping) runSwapAnimation(dir = onSwapDirection, autoMountAndThread = false)
        }
    }

    val leftMountAnim by animateFloatAsState(
        targetValue = if (leftReelMounted) 1f else 1.18f,
        animationSpec = if (animateMotion) spring(dampingRatio = 0.68f, stiffness = 310f) else androidx.compose.animation.core.snap(),
        label = "openReelLeftMount",
    )
    val rightMountAnim by animateFloatAsState(
        targetValue = if (rightReelMounted) 1f else 1.18f,
        animationSpec = if (animateMotion) spring(dampingRatio = 0.68f, stiffness = 310f) else androidx.compose.animation.core.snap(),
        label = "openReelRightMount",
    )
    val leftAlpha by animateFloatAsState(
        targetValue = if (leftReelMounted) 1f else 0.56f,
        animationSpec = if (animateMotion) motion.microSpringSpec() else androidx.compose.animation.core.snap(),
        label = "openReelLeftAlpha",
    )
    val rightAlpha by animateFloatAsState(
        targetValue = if (rightReelMounted) 1f else 0.56f,
        animationSpec = if (animateMotion) motion.microSpringSpec() else androidx.compose.animation.core.snap(),
        label = "openReelRightAlpha",
    )
    val threadAnim by animateFloatAsState(
        targetValue = if (tapeThreaded) 1f else 0f,
        animationSpec = if (animateMotion) spring(dampingRatio = 0.76f, stiffness = 240f) else androidx.compose.animation.core.snap(),
        label = "openReelThreadAnim",
    )

    // Continuous angular rotation proportional to linear tape velocity / pack radius + seek spin
    var supplyAngle by remember { mutableFloatStateOf(0f) }
    var takeupAngle by remember { mutableFloatStateOf(0f) }
    val activelySpinning = (uiState.isPlaying || seekSpinDir != 0) && readyToPlay && !isPreparingPlay

    LaunchedEffect(activelySpinning, seekSpinDir, config.reelSpinSpeed, progress) {
        if (!activelySpinning) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val (lPack, rPack) = computeOpenReelRadii(progress, 0.36f, 0.88f)
                    val dirMul = when {
                        seekSpinDir > 0 -> 4.6f
                        seekSpinDir < 0 -> -4.6f
                        else -> 1f
                    }
                    val baseDegPerSec = 58f * config.reelSpinSpeed * dirMul
                    supplyAngle = (supplyAngle + dt * (baseDegPerSec / lPack)) % 360f
                    takeupAngle = (takeupAngle + dt * (baseDegPerSec / rPack)) % 360f
                }
                lastNs = ns
            }
        }
    }

    val tapeColor = when (config.tapeColor) {
        TapeMagneticColor.CLASSIC_BROWN -> Color(0xFF4B2B1B)
        TapeMagneticColor.JET_BLACK -> Color(0xFF14161A)
        TapeMagneticColor.CHROME_COBALT -> Color(0xFF1F2B3D)
        TapeMagneticColor.METAL_SILVER -> Color(0xFF606875)
    }

    val baseMetal = when (config.reelColorMode) {
        TapeReelColorMode.MATCH_ALBUM_ART -> palette.vibrant
        TapeReelColorMode.CUSTOM -> Color(config.customReelColorArgb.toInt())
        TapeReelColorMode.NATURAL -> when (config.reelFinish) {
            TapeReelFinish.BRUSHED_ALUMINUM -> Color(0xFFD0D5DC)
            TapeReelFinish.BLACK_ANODIZED -> Color(0xFF2B3038)
            TapeReelFinish.CHAMPAGNE_GOLD -> Color(0xFFD8BE82)
            TapeReelFinish.POLISHED_CHROME -> Color(0xFFECF1F7)
            TapeReelFinish.SMOKED_CLEAR -> Color(0xFF7B8594)
            TapeReelFinish.COPPER_BRONZE -> Color(0xFFC2825D)
            TapeReelFinish.TITANIUM_MATTE -> Color(0xFF9EA5AF)
        }
    }

    val latestSkipNext by rememberUpdatedState(onSkipNext)
    val latestSkipPrev by rememberUpdatedState(onSkipPrevious)
    val latestTapInfo by rememberUpdatedState(onTapStageForInfo)

    // Borderless full-stage skeuomorphic open-reel deck surface
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer {
                translationX = strainOffsetX + resistShakeAnim.value + swapSlideRatio.value * size.width * 0.72f
                translationY = strainOffsetY
                rotationZ = strainRotDeg
                alpha = swapAlpha.value
            }
            .testTag("open_reel_chassis"),
        contentAlignment = Alignment.Center,
    ) {
        val wPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val hPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val isWide = maxWidth >= maxHeight * 1.1f

        // Reference diagonal layout (matching images 5 & 6): ZERO reel overlap in both portrait & landscape.
        val supplyCenter = if (isWide) {
            Offset(wPx * 0.25f, hPx * 0.34f)
        } else {
            Offset(wPx * 0.29f, hPx * 0.30f)
        }
        val takeupCenter = if (isWide) {
            Offset(wPx * 0.72f, hPx * 0.59f)
        } else {
            Offset(wPx * 0.71f, hPx * 0.56f)
        }
        val centerDist = hypot(takeupCenter.x - supplyCenter.x, takeupCenter.y - supplyCenter.y)
        val maxNonOverlappingR = (centerDist * 0.455f).coerceAtLeast(48f)
        val baseReelR = minOf(
            if (isWide) minOf(wPx * 0.23f, hPx * 0.31f) else minOf(wPx * 0.27f, hPx * 0.24f),
            maxNonOverlappingR,
        )
        val headY = if (isWide) hPx * 0.80f else hPx * 0.82f
        val guideLeft = Offset(supplyCenter.x - baseReelR * 0.28f, headY - baseReelR * 0.14f)
        val headCenter = Offset(wPx * 0.48f, headY)
        val guideRight = Offset(takeupCenter.x + baseReelR * 0.28f, headY - baseReelR * 0.14f)

        val supplyRadiusPx = baseReelR * leftMountAnim
        val takeupRadiusPx = baseReelR * rightMountAnim
        val hubArtRadiusPx = supplyRadiusPx * 0.34f

        val interactionModifier = Modifier.pointerInput(
            wPx, hPx, isWide, leftReelMounted, rightReelMounted, tapeThreaded,
        ) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val start = down.position
                val distLeft = hypot(start.x - supplyCenter.x, start.y - supplyCenter.y)
                val distRight = hypot(start.x - takeupCenter.x, start.y - takeupCenter.y)
                val onLeftReel = distLeft <= baseReelR * 1.02f
                val onRightReel = distRight <= baseReelR * 1.02f
                // Generous, easy-to-grab tape band across the entire lower deck & between the reels
                val onTapePath = start.y in (headY - baseReelR * 0.90f)..(headY + 56f) &&
                    start.x in (guideLeft.x - 48f)..(guideRight.x + 48f) &&
                    (!onLeftReel && !onRightReel || !tapeThreaded && start.y >= headY - baseReelR * 0.50f)

                var totalDx = 0f
                var totalDy = 0f
                var handled = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        if (change.isConsumed) {
                            // Android took the touch away.
                        } else if (!handled && hypot(totalDx, totalDy) < 16f) {
                            if (onTapePath && leftReelMounted && rightReelMounted && !tapeThreaded) {
                                // Single tap on the unthreaded tape / headblock threads it immediately!
                                tapeThreaded = true
                                playSfx(PlayerUiSfx.REEL_THREAD)
                                playSfx(PlayerUiSfx.REEL_ENGAGE)
                            } else {
                                latestTapInfo()
                            }
                        } else if (!handled && !tapeThreaded && !leftReelMounted && !rightReelMounted && abs(totalDx) > 72f && abs(totalDx) > abs(totalDy) * 1.2f) {
                            // Swipe LEFT = next, swipe RIGHT = previous (always keeps playback paused!)
                            if (totalDx < 0f) {
                                runSwapAnimation(1, autoMountAndThread = false)
                                latestSkipNext()
                            } else {
                                runSwapAnimation(-1, autoMountAndThread = false)
                                latestSkipPrev()
                            }
                        }
                        break
                    }
                    val d = change.position - change.previousPosition
                    totalDx += d.x
                    totalDy += d.y
                    if (!handled && hypot(totalDx, totalDy) > 26f) {
                        // Priority 1: Both unmounted + unthreaded -> allow horizontal swipe skip (never auto-plays)
                        if (!tapeThreaded && !leftReelMounted && !rightReelMounted && abs(totalDx) > abs(totalDy) * 1.2f && abs(totalDx) > 56f) {
                            change.consume()
                            handled = true
                            if (totalDx < 0f) {
                                runSwapAnimation(1, autoMountAndThread = false)
                                latestSkipNext()
                            } else {
                                runSwapAnimation(-1, autoMountAndThread = false)
                                latestSkipPrev()
                            }
                        } else if (onTapePath && leftReelMounted && rightReelMounted) {
                            // Dragging any part of the tape between reels threads/unthreads
                            change.consume()
                            handled = true
                            if (tapeThreaded && (totalDy < -14f || abs(totalDx) > 18f)) {
                                cancelPreparePlay()
                                tapeThreaded = false
                                playSfx(PlayerUiSfx.REEL_STOP)
                            } else if (!tapeThreaded && (totalDy > 10f || abs(totalDx) > 14f)) {
                                cancelPreparePlay()
                                tapeThreaded = true
                                playSfx(PlayerUiSfx.REEL_THREAD)
                                playSfx(PlayerUiSfx.REEL_ENGAGE)
                            }
                        } else if (onLeftReel) {
                            change.consume()
                            handled = true
                            if (tapeThreaded) {
                                triggerResistShake()
                            } else {
                                cancelPreparePlay()
                                leftReelMounted = !leftReelMounted
                                playSfx(PlayerUiSfx.REEL_MOUNT)
                            }
                        } else if (onRightReel) {
                            change.consume()
                            handled = true
                            if (tapeThreaded) {
                                triggerResistShake()
                            } else {
                                cancelPreparePlay()
                                rightReelMounted = !rightReelMounted
                                playSfx(PlayerUiSfx.REEL_MOUNT)
                            }
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(interactionModifier),
        ) {
            // Skeuomorphic brushed deck plate + reels + tape path + head block (NO outer border)
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawOpenReelPlate()

                // Recessed circular platter wells behind each reel
                listOf(supplyCenter to baseReelR, takeupCenter to baseReelR).forEach { (center, r) ->
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.Black.copy(alpha = 0.62f), Color.Black.copy(alpha = 0.18f), Color.Transparent),
                            center = center + Offset(0f, 8.dp.toPx()),
                            radius = r * 1.12f,
                        ),
                        radius = r * 1.12f,
                        center = center + Offset(0f, 8.dp.toPx()),
                    )
                    // Exposed steel spindle hub underneath when unmounted
                    drawCircle(color = Color(0xFF232832), radius = r * 0.24f, center = center)
                    drawCircle(color = Color(0xFF94A3B8), radius = r * 0.12f, center = center)
                }

                val (leftPackRatio, rightPackRatio) = computeOpenReelRadii(
                    progress = progress,
                    minRadius = 0.36f,
                    maxRadius = 0.86f,
                )
                val leftPackR = supplyRadiusPx * leftPackRatio
                val rightPackR = takeupRadiusPx * rightPackRatio

                // Magnetic tape ribbon connecting supply -> tension guides -> head block -> take-up.
                // When unthreaded, sag the ribbon cleanly BELOW the reels so it is always visible & grabbable!
                val tFactor = threadAnim.coerceIn(0f, 1f)
                val sagY = (headY - baseReelR * 0.28f).coerceAtLeast(maxOf(supplyCenter.y, takeupCenter.y) + baseReelR * 0.22f)
                val tapePath = Path().apply {
                    moveTo(supplyCenter.x - leftPackR * 0.72f, supplyCenter.y + leftPackR * 0.68f)
                    val pLeft = Offset(
                        guideLeft.x,
                        guideLeft.y * tFactor + (sagY - 12.dp.toPx()) * (1f - tFactor),
                    )
                    val pHead = Offset(
                        headCenter.x,
                        headCenter.y * tFactor + sagY * (1f - tFactor),
                    )
                    val pRight = Offset(
                        guideRight.x,
                        guideRight.y * tFactor + (sagY - 12.dp.toPx()) * (1f - tFactor),
                    )
                    lineTo(pLeft.x, pLeft.y)
                    lineTo(pHead.x, pHead.y)
                    lineTo(pRight.x, pRight.y)
                    lineTo(takeupCenter.x + rightPackR * 0.72f, takeupCenter.y + rightPackR * 0.68f)
                }
                if (leftReelMounted && rightReelMounted) {
                    drawPath(
                        path = tapePath,
                        color = Color.Black.copy(alpha = 0.45f),
                        style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawPath(
                        path = tapePath,
                        color = if (tapeThreaded) tapeColor else tapeColor.copy(alpha = 0.92f),
                        style = Stroke(width = if (tapeThreaded) 4.2.dp.toPx() else 5.2.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawPath(
                        path = tapePath,
                        color = if (tapeThreaded) Color.White.copy(alpha = 0.26f) else Color(0xFFFBBF24).copy(alpha = 0.55f),
                        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
                    )
                }

                drawOpenReelHead(
                    headCenter = headCenter,
                    guides = listOf(guideLeft, guideRight),
                    lamp = when {
                        activelySpinning -> Color(0xFF4ADE80)
                        tapeThreaded && leftReelMounted && rightReelMounted -> Color(0xFFFBBF24)
                        else -> Color(0xFFEF4444)
                    },
                )

                // Draw Supply (Left) & Take-Up (Right) Flanged NAB Reels
                drawOpenReelSpool(
                    light = deckLight,
                    center = supplyCenter,
                    outerRadius = supplyRadiusPx,
                    tapeRadius = leftPackR,
                    angleDeg = supplyAngle,
                    metalBase = baseMetal,
                    tapeColor = tapeColor,
                    finish = config.reelFinish,
                    accent = elementColors.primaryAccent,
                    alphaScale = leftAlpha,
                )
                drawOpenReelSpool(
                    light = deckLight,
                    center = takeupCenter,
                    outerRadius = takeupRadiusPx,
                    tapeRadius = rightPackR,
                    angleDeg = takeupAngle,
                    metalBase = baseMetal,
                    tapeColor = tapeColor,
                    finish = config.reelFinish,
                    accent = elementColors.primaryAccent,
                    alphaScale = rightAlpha,
                )
            }

            // Album artwork integrated cleanly into the center hub of the supply (left) reel
            val hubDiamDp = with(density) { (hubArtRadiusPx * 2f).toDp() }
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (supplyCenter.x - hubArtRadiusPx).roundToInt(),
                            y = (supplyCenter.y - hubArtRadiusPx).roundToInt(),
                        )
                    }
                    .size(hubDiamDp)
                    .graphicsLayer {
                        rotationZ = supplyAngle
                        alpha = leftAlpha
                    }
                    .clip(CircleShape)
                    .border(2.dp, Color.White.copy(alpha = 0.48f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (!track?.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = upgradeYouTubeArtworkUrl(track?.coverUrl.orEmpty()),
                        contentDescription = track?.title ?: "Reel center artwork",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    StitchTrackArtwork(
                        uri = track?.uri,
                        contentDescription = track?.title ?: "Reel center artwork",
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                app.dazzit.player.ui.components.ArtworkVideoLayer(circle = true)
                // Center NAB spindle nut
                Box(
                    modifier = Modifier
                        .size((hubDiamDp * 0.28f).coerceAtLeast(10.dp))
                        .clip(CircleShape)
                        .background(Color(0xFF14181F))
                        .border(1.5.dp, Color(0xFFE2E8F0), CircleShape),
                )
            }
        }
    }
}

/**
 * Standalone wrapper retained for backward compatibility with direct callers.
 */
@Composable
fun OpenReelNowPlayingScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val adaptive = LocalDazzitAdaptive.current
    val track = uiState.activeTrack
    val palette = rememberArtworkPalette(
        artworkUri = track?.uri,
        coverUrl = track?.coverUrl,
        fallbackKey = track?.id,
    )
    val elementColors = resolvePlayerElementColors(
        style = uiState.settings.playerElementColorStyle,
        palette = palette,
        fallbackPrimary = MaterialTheme.colorScheme.primary,
        fallbackContainer = MaterialTheme.colorScheme.surfaceContainerHigh,
        fallbackOnPrimary = MaterialTheme.colorScheme.onPrimary,
    )
    val durationMs = uiState.durationMs.coerceAtLeast(1L)
    val liveProgress = (uiState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val scrub = app.dazzit.player.ui.components.rememberSeekScrub(liveProgress, durationMs)
    val progress = scrub.shown(liveProgress)
    var playRequestToken by remember { mutableStateOf(0L) }
    var openReelReady by remember { mutableStateOf(true) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .playerBackgroundStyled(
                style = uiState.settings.playerBackgroundStyle,
                palette = palette,
                baseSurface = Color(0xFF0A0C10),
            )
            .testTag("open_reel_player_screen"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = adaptive.stageMaxWidth)
                .align(Alignment.Center)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OpenReelDeckStage(
                uiState = uiState,
                progress = progress,
                seekSpinDir = 0,
                strainOffsetX = 0f,
                strainOffsetY = 0f,
                strainRotDeg = 0f,
                onSkipPrevious = onPrevious,
                onSkipNext = onNext,
                onSwapTriggerToken = uiState.trackTransitionEvent.eventId,
                onSwapDirection = 1,
                onTapStageForInfo = {},
                playRequestToken = playRequestToken,
                onReadinessChanged = { openReelReady = it },
                onPlaybackReady = {
                    if (!uiState.isPlaying) {
                        onTogglePlay()
                    }
                },
                onPauseForSwap = { if (uiState.isPlaying) onTogglePlay() },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = track?.title ?: "Ready to Spin",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track?.artist ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                HigSlider(
                    value = progress,
                    onValueChange = { frac ->
                        scrub.held = true
                        scrub.target = frac
                    },
                    onValueChangeFinished = {
                        scrub.held = false
                        scrub.target?.let { onSeekTo((it * durationMs).toLong()) }
                    },
                    tint = elementColors.primaryAccent,
                    trackColor = Color.White.copy(alpha = 0.22f),
                    modifier = Modifier.testTag("open_reel_seekbar"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(formatDurationMs((progress * durationMs).toLong()), style = MonoSmStyle, color = Color.White.copy(alpha = 0.65f))
                    Text(formatDurationMs(durationMs), style = MonoSmStyle, color = Color.White.copy(alpha = 0.65f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onSeekTo((uiState.positionMs - 10_000L).coerceAtLeast(0L)) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.FastRewind, contentDescription = "Rewind 10s", tint = Color.White)
                    }
                    IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(elementColors.buttonBrush)
                            .clickable {
                                if (!uiState.isPlaying && !openReelReady) {
                                    playRequestToken += 1L
                                } else {
                                    onTogglePlay()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                            tint = elementColors.onPrimary,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    IconButton(onClick = { onSeekTo(0L) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Color.White)
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White)
                    }
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
        }
        PlayerMinimizeButton(
            onMinimize = onBack,
            isLandscape = adaptive.useSplitLandscapeLayout,
            testTag = "open_reel_back_btn",
        )
    }
}

internal fun DrawScope.drawOpenReelSpool(
    light: app.dazzit.player.ui.components.DeckLight?,
    center: Offset,
    outerRadius: Float,
    tapeRadius: Float,
    angleDeg: Float,
    metalBase: Color,
    tapeColor: Color,
    finish: TapeReelFinish,
    accent: Color,
    alphaScale: Float = 1f,
) {
    val isClear = finish == TapeReelFinish.SMOKED_CLEAR
    val brightMetal = Color(
        red = (metalBase.red + 0.18f).coerceAtMost(1f),
        green = (metalBase.green + 0.18f).coerceAtMost(1f),
        blue = (metalBase.blue + 0.18f).coerceAtMost(1f),
        alpha = (if (isClear) 0.48f else 0.98f) * alphaScale,
    )
    val darkMetal = Color(
        red = (metalBase.red * 0.42f).coerceAtLeast(0f),
        green = (metalBase.green * 0.42f).coerceAtLeast(0f),
        blue = (metalBase.blue * 0.42f).coerceAtLeast(0f),
        alpha = (if (isClear) 0.42f else 0.96f) * alphaScale,
    )
    val brushedSweep = Brush.sweepGradient(
        colorStops = arrayOf(
            0.00f to brightMetal,
            0.14f to darkMetal,
            0.28f to brightMetal,
            0.46f to darkMetal,
            0.62f to brightMetal,
            0.78f to darkMetal,
            1.00f to brightMetal,
        ),
        center = center,
    )

    // Deep recessed dark cutout backing so spokes pop like images 5 & 6
    drawCircle(
        color = Color(0xFF07090D).copy(alpha = 0.92f * alphaScale),
        radius = outerRadius * 0.95f,
        center = center,
    )
    // Magnetic tape pack visible beneath flange with rich concentric winding sheen
    val clampedTapeR = tapeRadius.coerceIn(outerRadius * 0.30f, outerRadius * 0.92f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                tapeColor.copy(alpha = alphaScale),
                Color(0xFF1F130B).copy(alpha = alphaScale),
                tapeColor.copy(alpha = 0.88f * alphaScale),
            ),
            center = center,
            radius = clampedTapeR,
        ),
        radius = clampedTapeR,
        center = center,
    )
    if (light != null) pressedSurface(Pressing.OXIDE, center, outerRadius * 0.36f, clampedTapeR, alphaScale, light = light)
    val windSteps = 10
    for (i in 1..windSteps) {
        val r = outerRadius * 0.36f + (clampedTapeR - outerRadius * 0.36f) * (i / windSteps.toFloat())
        if (r > outerRadius * 0.36f) {
            drawCircle(
                color = if (i % 2 == 0) Color.White.copy(alpha = 0.14f * alphaScale) else Color.Black.copy(alpha = 0.28f * alphaScale),
                radius = r,
                center = center,
                style = Stroke(width = 1.4f),
            )
        }
    }

    // Rotating 3-spoke brushed-aluminum flanged NAB reel
    rotate(degrees = angleDeg, pivot = center) {
        // Outer machined rim with conic brushed sheen
        drawCircle(
            brush = brushedSweep,
            radius = outerRadius,
            center = center,
            style = Stroke(width = outerRadius * 0.12f),
        )
        if (light != null) pressedSurface(Pressing.ALLOY, center, outerRadius * 0.94f, outerRadius * 1.06f, alphaScale * if (isClear) 0.25f else 1f, light = light)
        // Outer chamfer highlight + inner shadow groove
        drawCircle(
            color = Color.White.copy(alpha = (if (isClear) 0.36f else 0.65f) * alphaScale),
            radius = outerRadius * 1.05f,
            center = center,
            style = Stroke(width = 2.0f),
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.55f * alphaScale),
            radius = outerRadius * 0.94f,
            center = center,
            style = Stroke(width = 2.4f),
        )
        // 3 classic brushed-metal trapezoidal spokes
        for (i in 0..2) {
            val baseAngle = (i * 120.0) * PI / 180.0
            val spread = 0.36
            val innerR = outerRadius * 0.30f
            val outerR = outerRadius * 0.95f
            val spoke = Path().apply {
                moveTo(center.x + (cos(baseAngle - spread * 0.72) * innerR).toFloat(), center.y + (sin(baseAngle - spread * 0.72) * innerR).toFloat())
                lineTo(center.x + (cos(baseAngle - spread) * outerR).toFloat(), center.y + (sin(baseAngle - spread) * outerR).toFloat())
                lineTo(center.x + (cos(baseAngle + spread) * outerR).toFloat(), center.y + (sin(baseAngle + spread) * outerR).toFloat())
                lineTo(center.x + (cos(baseAngle + spread * 0.72) * innerR).toFloat(), center.y + (sin(baseAngle + spread * 0.72) * innerR).toFloat())
                close()
            }
            drawPath(path = spoke, brush = brushedSweep)
            drawPath(
                path = spoke,
                color = Color.White.copy(alpha = 0.32f * alphaScale),
                style = Stroke(width = 1.5f),
            )
            drawPath(
                path = spoke,
                color = Color.Black.copy(alpha = 0.38f * alphaScale),
                style = Stroke(width = 2.2f),
            )
        }
        // Center brushed NAB metal locking hub + dark recessed core + 6-bolt ring
        drawCircle(
            brush = brushedSweep,
            radius = outerRadius * 0.35f,
            center = center,
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.45f * alphaScale),
            radius = outerRadius * 0.35f,
            center = center,
            style = Stroke(width = 2.0f),
        )
        drawCircle(
            color = Color(0xFF14181F).copy(alpha = alphaScale),
            radius = outerRadius * 0.14f,
            center = center,
        )
        for (k in 0..5) {
            val a = (k * 60.0) * PI / 180.0
            drawCircle(
                color = accent.copy(alpha = 0.82f * alphaScale),
                radius = outerRadius * 0.024f,
                center = Offset(
                    center.x + (cos(a) * outerRadius * 0.105f).toFloat(),
                    center.y + (sin(a) * outerRadius * 0.105f).toFloat(),
                ),
            )
        }
    }
}

/** Brushed face and corner screws of the reel deck. */
internal fun DrawScope.drawOpenReelPlate() {
    // Brushed aluminum horizontal micro-grain texture across the open deck face
    val grainCount = 60
    for (i in 0 until grainCount) {
        val gy = (size.height * i) / grainCount
        val alpha = if (i % 3 == 0) 0.032f else 0.014f
        drawLine(
            color = Color.White.copy(alpha = alpha),
            start = Offset(0f, gy),
            end = Offset(size.width, gy),
            strokeWidth = 1f,
        )
    }

    // Machined corner chassis screws
    val screwInset = 18.dp.toPx()
    val screwPositions = listOf(
        Offset(screwInset, screwInset),
        Offset(size.width - screwInset, screwInset),
        Offset(screwInset, size.height - screwInset),
        Offset(size.width - screwInset, size.height - screwInset),
    )
    screwPositions.forEach { pos ->
        drawCircle(color = Color(0xFF14181F), radius = 6.dp.toPx(), center = pos)
        drawCircle(
            brush = Brush.linearGradient(
                listOf(Color(0xFFCBD5E1), Color(0xFF334155)),
                start = pos - Offset(4f, 4f),
                end = pos + Offset(4f, 4f),
            ),
            radius = 4.2.dp.toPx(),
            center = pos,
        )
        drawLine(
            color = Color(0xFF0F172A),
            start = pos + Offset(-3.dp.toPx(), -1.5.dp.toPx()),
            end = pos + Offset(3.dp.toPx(), 1.5.dp.toPx()),
            strokeWidth = 1.4.dp.toPx(),
        )
    }
}

/** Head bridge, its lamp and the guide rollers of the reel deck. */
internal fun DrawScope.drawOpenReelHead(headCenter: Offset, guides: List<Offset>, lamp: Color) {
    // Skeuomorphic magnetic head bridge assembly
    val bridgeW = 68.dp.toPx()
    val bridgeH = 38.dp.toPx()
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.50f),
        topLeft = Offset(headCenter.x - bridgeW * 0.5f, headCenter.y - bridgeH * 0.36f + 4.dp.toPx()),
        size = Size(bridgeW, bridgeH),
        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
    )
    drawRoundRect(
        brush = Brush.verticalGradient(listOf(Color(0xFF3A414C), Color(0xFF1A1E25))),
        topLeft = Offset(headCenter.x - bridgeW * 0.5f, headCenter.y - bridgeH * 0.44f),
        size = Size(bridgeW, bridgeH),
        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
    )
    drawRoundRect(
        brush = Brush.horizontalGradient(listOf(Color(0xFF94A3B8), Color(0xFFF1F5F9), Color(0xFF64748B))),
        topLeft = Offset(headCenter.x - bridgeW * 0.32f, headCenter.y - bridgeH * 0.30f),
        size = Size(bridgeW * 0.64f, 11.dp.toPx()),
        cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
    )
    // Head tension LED status jewel
    drawCircle(
        color = lamp,
        radius = 4.5.dp.toPx(),
        center = Offset(headCenter.x, headCenter.y + 8.dp.toPx()),
    )

    // Chrome machined guide rollers & pinch capstan
    guides.forEach { pos ->
        drawCircle(color = Color.Black.copy(alpha = 0.52f), radius = 14.dp.toPx(), center = pos + Offset(0f, 3.dp.toPx()))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFF8FAFC), Color(0xFF94A3B8), Color(0xFF334155)),
                center = pos - Offset(3f, 3f),
                radius = 14.dp.toPx(),
            ),
            radius = 12.dp.toPx(),
            center = pos,
        )
        drawCircle(color = Color(0xFF1E293B), radius = 4.dp.toPx(), center = pos)
    }
}
