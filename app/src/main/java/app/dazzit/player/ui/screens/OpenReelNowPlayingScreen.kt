package app.dazzit.player.ui.screens

import kotlinx.coroutines.coroutineScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.animation.core.AnimationSpec
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.components.deckPool
import app.dazzit.player.ui.components.rememberDeckLight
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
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

/** The second reel follows the first by this much, so they move as a pair. */
private const val REEL_FORMATION_MS = 110L

/** From the start of a landing until the next step may begin. */
private const val REEL_LANDING_MS = 230L

/** Where one reel is on its way off or onto the deck. A new skip carries on from wherever it is. */
private class ReelFlight {
    val slide = Animatable(0f)
    val alpha = Animatable(1f)

    suspend fun rest() {
        slide.snapTo(0f)
        alpha.snapTo(1f)
    }

    /** Ends as soon as the reel is out of sight. */
    suspend fun leave(to: Float, glide: AnimationSpec<Float>) = coroutineScope {
        val moving = launch { slide.animateTo(to, glide) }
        alpha.animateTo(0f, glide)
        moving.cancel()
    }

    suspend fun arrive(from: Float, fade: AnimationSpec<Float>, glide: AnimationSpec<Float>) = coroutineScope {
        slide.snapTo(from * 0.5f)
        launch { alpha.animateTo(1f, fade) }
        slide.animateTo(0f, glide)
    }
}

private fun Modifier.reelFlight(flight: ReelFlight) = graphicsLayer {
    translationX = flight.slide.value * size.width * 0.72f
    alpha = flight.alpha.value.coerceIn(0f, 1f)
}

@Composable
private fun ReelLayer(flight: ReelFlight, draw: DrawScope.() -> Unit) {
    Canvas(modifier = Modifier.fillMaxSize().reelFlight(flight), onDraw = draw)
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
    swapCoord: DeckSwapCoordinator,
    onSwipe: (Int) -> Unit,
    onTapStageForInfo: () -> Unit,
    onSwipeReadyChanged: (Boolean) -> Unit = {},
    playRequestToken: Long = 0L,
    onPlaybackReady: (() -> Unit)? = null,
    onReadinessChanged: ((Boolean) -> Unit)? = null,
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
    var reelTouches by remember { mutableIntStateOf(0) }
    var tapeThreaded by remember { mutableStateOf(true) }
    var transportPhase by remember { mutableStateOf(OpenReelTransportPhase.READY) }
    var isPreparingPlay by remember { mutableStateOf(false) }
    val resistShakeAnim = remember { Animatable(0f) }
    var resistShakeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var prepareJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val prepareGen = remember { object { var value = 0L } }

    val supplyFlight = remember { ReelFlight() }
    val takeupFlight = remember { ReelFlight() }
    var swapJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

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

    androidx.compose.runtime.DisposableEffect(swapCoord) {
        swapCoord.cancelReelMotion = {
            cancelPreparePlay()
            swapJob?.cancel()
            scope.launch {
                supplyFlight.rest()
                takeupFlight.rest()
            }
        }
        onDispose {
            swapCoord.cancelReelMotion = null
            swapCoord.detach(isPreparingPlay)
        }
    }

    // Chronological mount -> thread -> engage -> spinup sequence before starting audio playback.
    fun launchChronologicalPrepareAndPlay() {
        if (swapCoord.isSwapping) return
        cancelPreparePlay()
        swapCoord.claimPlayback()
        val myGen = prepareGen.value
        val deckGen = swapCoord.generation
        isPreparingPlay = true
        prepareJob = scope.launch {
            try {
                val landing = !leftReelMounted || !rightReelMounted
                if (!leftReelMounted) {
                    transportPhase = OpenReelTransportPhase.MOUNTING
                    playSfx(PlayerUiSfx.REEL_MOUNT)
                    leftReelMounted = true
                    if (animateMotion && !rightReelMounted) delay(REEL_FORMATION_MS)
                }
                if (!rightReelMounted) {
                    transportPhase = OpenReelTransportPhase.MOUNTING
                    playSfx(PlayerUiSfx.REEL_MOUNT)
                    rightReelMounted = true
                }
                if (landing && animateMotion) delay(REEL_LANDING_MS)
                if (!tapeThreaded) {
                    transportPhase = OpenReelTransportPhase.THREADING
                    playSfx(PlayerUiSfx.REEL_THREAD)
                    tapeThreaded = true
                    if (animateMotion) delay(340L)
                }
                if (prepareGen.value == myGen && shouldAllowOpenReelPlayback(leftReelMounted, rightReelMounted, tapeThreaded)) {
                    playSfx(PlayerUiSfx.REEL_ENGAGE)
                    if (animateMotion) delay(90L)
                    if (prepareGen.value != myGen || !swapCoord.isCurrent(deckGen) || !swapCoord.ownsPlayback()) return@launch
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

    fun runSwapAnimation(start: DeckSwapCoordinator.StartResult) {
        cancelPreparePlay()
        swapJob?.cancel()
        swapJob = scope.launch {
            try {
                tapeThreaded = false
                if (!start.wasAlreadySwapping) {
                    playSfx(PlayerUiSfx.REEL_STOP)
                    playSfx(PlayerUiSfx.REEL_REWIND)
                }
                fun landing() = swapCoord.isCurrent(start.generation) && swapCoord.resumeAfterSwap
                if (animateMotion) {
                    // Like two aircraft in formation: the reel nearest the exit leads, the other follows a beat later.
                    val away = if (start.dir > 0) -1.1f else 1.1f
                    val supplyLeads = start.dir > 0
                    coroutineScope {
                        for (supply in listOf(supplyLeads, !supplyLeads)) launch {
                            val flight = if (supply) supplyFlight else takeupFlight
                            if (supply != supplyLeads) delay(REEL_FORMATION_MS)
                            if (supply) leftReelMounted = false else rightReelMounted = false
                            if (!start.wasAlreadySwapping) delay(70L)
                            flight.leave(away, motion.smoothSpringSpec())
                            playSfx(PlayerUiSfx.REEL_MOUNT)
                            val arriving = launch {
                                flight.arrive(-away, motion.smoothSpringSpec(), motion.momentumSpringSpec(dampingRatio = 0.9f, responseSeconds = 0.42f))
                            }
                            // It starts to settle onto the spindle while it is still gliding in.
                            delay(REEL_LANDING_MS)
                            if (landing()) {
                                if (supply) leftReelMounted = true else rightReelMounted = true
                            }
                            arriving.join()
                        }
                    }
                } else {
                    leftReelMounted = false
                    rightReelMounted = false
                    playSfx(PlayerUiSfx.REEL_MOUNT)
                }
                if (!landing()) {
                    // Paused on the way: both reels wait in the hand.
                    if (swapCoord.isCurrent(start.generation)) {
                        leftReelMounted = false
                        rightReelMounted = false
                    }
                } else {
                    leftReelMounted = true
                    rightReelMounted = true
                    tapeThreaded = true
                    playSfx(PlayerUiSfx.REEL_THREAD)
                    if (animateMotion) delay(120L)
                    if (!swapCoord.isCurrent(start.generation) || !swapCoord.resumeAfterSwap) return@launch
                    playSfx(PlayerUiSfx.REEL_ENGAGE)
                    transportPhase = OpenReelTransportPhase.READY
                    swapCoord.commit(start.generation)
                }
            } finally {
                if (swapCoord.finish(start.generation)) {
                    supplyFlight.rest()
                    takeupFlight.rest()
                }
            }
        }
    }

    // A local skip and its transition event describe the same motion, even with animations off.
    var lastTransitionId by remember { mutableStateOf(uiState.trackTransitionEvent.eventId) }
    var lastSwap by remember { mutableStateOf(0L) }
    val request = swapCoord.reelSwap
    LaunchedEffect(request, swapCoord.isSwapping, uiState.trackTransitionEvent.eventId,
        uiState.isMechanicalGatePending, uiState.mechanicalGateToken) {
        val ev = uiState.trackTransitionEvent
        val changed = ev.eventId != lastTransitionId
        lastTransitionId = ev.eventId
        when {
            request != null && request.generation != lastSwap && swapCoord.isCurrent(request.generation) -> {
                lastSwap = request.generation
                runSwapAnimation(request)
            }
            swapCoord.isSwapping -> Unit
            changed && (ev.reason == TrackTransitionReason.AUTO_ADVANCE || ev.reason == TrackTransitionReason.MANUAL_SKIP) -> {
                runSwapAnimation(swapCoord.requestSwap(
                    dir = ev.direction, currentlyPlaying = uiState.isPlaying, callSkipCallback = false,
                    fromSwipe = false, playRequested = ev.reason == TrackTransitionReason.AUTO_ADVANCE,
                ))
            }
            uiState.isMechanicalGatePending && swapCoord.wantsGate(uiState.mechanicalGateToken) && !uiState.isPlaying ->
                launchChronologicalPrepareAndPlay()
        }
    }

    // Play pressed on a headset or the lock screen starts the song without asking the deck, so the reels follow.
    // Every touch of a reel starts the wait again, so the deck never pulls one out of the hand.
    LaunchedEffect(uiState.isPlaying, readyToPlay, swapCoord.isSwapping, isPreparingPlay, reelTouches) {
        if (!uiState.isPlaying || readyToPlay || swapCoord.isSwapping || isPreparingPlay) return@LaunchedEffect
        delay(1_500L)
        leftReelMounted = true
        playSfx(PlayerUiSfx.REEL_MOUNT)
        if (animateMotion) delay(REEL_FORMATION_MS)
        rightReelMounted = true
        if (animateMotion) delay(REEL_LANDING_MS)
        if (!leftReelMounted || !rightReelMounted) return@LaunchedEffect
        tapeThreaded = true
        playSfx(PlayerUiSfx.REEL_THREAD)
    }

    val leftLift = animateFloatAsState(
        targetValue = if (leftReelMounted) 0f else 1f,
        animationSpec = if (animateMotion) spring(dampingRatio = 0.86f, stiffness = 210f) else androidx.compose.animation.core.snap(),
        label = "openReelLeftLift",
    )
    val rightLift = animateFloatAsState(
        targetValue = if (rightReelMounted) 0f else 1f,
        animationSpec = if (animateMotion) spring(dampingRatio = 0.86f, stiffness = 210f) else androidx.compose.animation.core.snap(),
        label = "openReelRightLift",
    )
    // A held reel is never perfectly still.
    var heldSeconds by remember { mutableFloatStateOf(0f) }
    val handsSeen = app.dazzit.player.ui.components.visualizerVisible() &&
        !app.dazzit.player.ui.components.LocalDeckUnderArtwork.current
    LaunchedEffect(leftReelMounted && rightReelMounted, animateMotion, handsSeen) {
        if ((leftReelMounted && rightReelMounted) || !animateMotion || !handsSeen) return@LaunchedEffect
        var lastNs = 0L
        while (true) withFrameNanos { ns ->
            if (lastNs != 0L) heldSeconds += ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNs = ns
        }
    }
    val threadAnim by animateFloatAsState(
        targetValue = if (tapeThreaded) 1f else 0f,
        animationSpec = if (animateMotion) spring(dampingRatio = 0.76f, stiffness = 240f) else androidx.compose.animation.core.snap(),
        label = "openReelThreadAnim",
    )

    // Continuous angular rotation proportional to linear tape velocity / pack radius + seek spin
    var supplyAngle by remember { mutableFloatStateOf(0f) }
    var takeupAngle by remember { mutableFloatStateOf(0f) }
    val activelySpinning = (uiState.isPlaying || seekSpinDir != 0) && readyToPlay && !isPreparingPlay

    val latestProgress by rememberUpdatedState(progress)
    LaunchedEffect(activelySpinning, seekSpinDir, config.reelSpinSpeed) {
        if (!activelySpinning) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val (lPack, rPack) = computeOpenReelRadii(latestProgress, 0.36f, 0.86f)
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

    val latestSwipe by rememberUpdatedState(onSwipe)
    val latestTapInfo by rememberUpdatedState(onTapStageForInfo)

    // Borderless full-stage skeuomorphic open-reel deck surface
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .graphicsLayer {
                translationX = strainOffsetX + resistShakeAnim.value
                translationY = strainOffsetY
                rotationZ = strainRotDeg
            }
            .testTag("open_reel_chassis"),
        contentAlignment = Alignment.Center,
    ) {
        val wPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val hPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val isWide = maxWidth >= maxHeight * 1.1f

        val layout = remember(wPx, hPx, isWide, density.density) { OpenReelLayout(wPx, hPx, isWide, density.density) }
        val supplyCenter = layout.supply
        val takeupCenter = layout.takeup
        val baseReelR = layout.radius
        val headY = layout.head.y
        val guideLeft = layout.guideLeft
        val headCenter = layout.head
        val guideRight = layout.guideRight
        val hubArtRadiusPx = baseReelR * 0.34f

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
                            latestSwipe(if (totalDx < 0f) 1 else -1)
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
                            latestSwipe(if (totalDx < 0f) 1 else -1)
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
                                reelTouches++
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
                                reelTouches++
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
                .then(
                    immersiveDevice {
                        val outline = openReelOutline(layout, this.density)
                        ImmersiveDevice(outlineBounds(outline), { outline.copyOf() })
                    },
                )
                .then(interactionModifier),
        ) {
            // The deck itself never moves, so it is drawn once.
            Canvas(modifier = Modifier.fillMaxSize().deckPool()) {
                drawReelSpindle(supplyCenter, baseReelR)
                drawReelSpindle(takeupCenter, baseReelR)
            }
            val (leftPackRatio, rightPackRatio) = computeOpenReelRadii(
                progress = progress,
                minRadius = 0.36f,
                maxRadius = 0.86f,
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                // The tape appears once both reels are down, not while one is still gliding in.
                val down = maxOf(leftLift.value, rightLift.value) < 0.5f &&
                    abs(supplyFlight.slide.value) < 0.03f && abs(takeupFlight.slide.value) < 0.03f
                if (leftReelMounted && rightReelMounted && down) {
                    // Loose tape hangs above the head until it is threaded.
                    val slack = 1f - threadAnim.coerceIn(0f, 1f)
                    val lifted = Offset(0f, -slack * 30.dp.toPx())
                    val ribbon = Path().apply {
                        val out = tapeTangent(supplyCenter, baseReelR * leftPackRatio, guideLeft, leaving = true)
                        val back = tapeTangent(takeupCenter, baseReelR * rightPackRatio, guideRight, leaving = false)
                        moveTo(out.x, out.y)
                        listOf(guideLeft + lifted * 0.6f, headCenter + lifted, guideRight + lifted * 0.2f, back)
                            .forEach { lineTo(it.x, it.y) }
                    }
                    drawReelTape(
                        ribbon, tapeColor,
                        if (tapeThreaded) Color.White.copy(alpha = 0.24f) else Color(0xFFFBBF24).copy(alpha = 0.55f),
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
            }

            // Only the reels leave the deck when the song changes, each on its own layer.
            ReelLayer(takeupFlight) {
                val pose = heldReelPose(1, rightLift.value, heldSeconds)
                val spot = takeupCenter + Offset(pose.dx, pose.dy) * baseReelR
                val radius = baseReelR * pose.scale
                drawReelShadow(spot, radius, rightLift.value)
                drawOpenReelSpool(
                    light = deckLight, center = spot, outerRadius = radius, tapeRadius = radius * rightPackRatio,
                    angleDeg = takeupAngle + pose.turn, metalBase = baseMetal, tapeColor = tapeColor,
                    finish = config.reelFinish, accent = elementColors.primaryAccent,
                )
            }
            ReelLayer(supplyFlight) {
                val pose = heldReelPose(-1, leftLift.value, heldSeconds)
                val spot = supplyCenter + Offset(pose.dx, pose.dy) * baseReelR
                val radius = baseReelR * pose.scale
                drawReelShadow(spot, radius, leftLift.value)
                drawOpenReelSpool(
                    light = deckLight, center = spot, outerRadius = radius, tapeRadius = radius * leftPackRatio,
                    angleDeg = supplyAngle + pose.turn, metalBase = baseMetal, tapeColor = tapeColor,
                    finish = config.reelFinish, accent = elementColors.primaryAccent,
                )
            }
            Box(modifier = Modifier.fillMaxSize().reelFlight(supplyFlight)) {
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
                            val pose = heldReelPose(-1, leftLift.value, heldSeconds)
                            translationX = pose.dx * baseReelR
                            translationY = pose.dy * baseReelR
                            scaleX = pose.scale
                            scaleY = pose.scale
                            rotationZ = supplyAngle + pose.turn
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
                            coverUrl = track?.coverUrl.orEmpty(),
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
    val swapCoord = rememberDeckSwapCoordinator(uiState, onNext, onPrevious, onTogglePlay, { onTogglePlay() }, {})
    val playRequested = swapCoord.intendedPlaying(uiState.isPlaying)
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
                .playerSideInsets()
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
                swapCoord = swapCoord,
                onSwipe = { swapCoord.skipReel(it, true, onTogglePlay) },
                onTapStageForInfo = {},
                playRequestToken = playRequestToken,
                onReadinessChanged = { openReelReady = it },
                onPlaybackReady = {
                    if (!uiState.isPlaying) {
                        onTogglePlay()
                    }
                },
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
                    IconButton(onClick = { swapCoord.skipReel(-1, false, onTogglePlay) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = Color.White)
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(elementColors.buttonBrush)
                            .clickable {
                                if (swapCoord.isSwapping) {
                                    swapCoord.handlePlayPress()
                                } else if (!uiState.isPlaying && !openReelReady) {
                                    playRequestToken += 1L
                                } else {
                                    onTogglePlay()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (playRequested) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playRequested) "Pause" else "Play",
                            tint = elementColors.onPrimary,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    IconButton(onClick = {
                        swapCoord.cancel()
                        if (uiState.isPlaying) onTogglePlay()
                        onSeekTo(0L)
                    }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Stop, contentDescription = "Stop", tint = Color.White)
                    }
                    IconButton(onClick = { swapCoord.skipReel(1, false, onTogglePlay) }, modifier = Modifier.size(48.dp)) {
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
