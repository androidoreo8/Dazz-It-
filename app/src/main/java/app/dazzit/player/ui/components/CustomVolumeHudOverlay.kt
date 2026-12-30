package app.dazzit.player.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.core.LowEndChipsetProfile
import app.dazzit.player.core.resolveVolumeHudFinish
import app.dazzit.player.data.SurfaceFinish
import app.dazzit.player.data.resolveWoodPalette
import androidx.compose.foundation.shape.RoundedCornerShape
import app.dazzit.player.ui.hig.FinishColors
import app.dazzit.player.ui.hig.FinishTexture
import app.dazzit.player.ui.hig.LIQUID_INNER_SHADOW_DP
import app.dazzit.player.ui.hig.LiquidGlassStyle
import app.dazzit.player.ui.hig.LocalCardTransparency
import app.dazzit.player.ui.hig.LocalGlassTransparency
import app.dazzit.player.ui.hig.LocalHigHazeState
import app.dazzit.player.ui.hig.LocalLiquidGlassEnabled
import app.dazzit.player.ui.hig.LocalPopupHost
import app.dazzit.player.ui.hig.LocalSurfaceFinish
import app.dazzit.player.ui.hig.LocalWoodFinish
import app.dazzit.player.ui.hig.adaptiveLiquidTintAlpha
import app.dazzit.player.ui.hig.blurRadiusForFinish
import app.dazzit.player.ui.hig.cardOpacity
import app.dazzit.player.ui.hig.createLiquidLensShader
import app.dazzit.player.ui.hig.finishRim
import app.dazzit.player.ui.hig.finishTint
import app.dazzit.player.ui.hig.glassSceneColor
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.higSnappySpring
import app.dazzit.player.ui.hig.liquidRimBrush
import app.dazzit.player.ui.hig.noiseFactorForFinish
import app.dazzit.player.ui.hig.popupBlurRadiusDp
import app.dazzit.player.ui.hig.popupCaptureShrink
import app.dazzit.player.ui.hig.refract
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.hig.resolveMaterialTintAlpha
import app.dazzit.player.ui.hig.softenPixels
import app.dazzit.player.ui.hig.vibrantBackdrop
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Emitted whenever a hardware volume button or explicit volume gesture requests
 * the in-app volume capsule.
 */
data class CustomVolumeHudEvent(
    val volume01: Float,
    val seq: Long,
    val direction: Int = 0,
)

/**
 * Lightweight singleton bus bridging [MainActivity.dispatchKeyEvent] to [CustomVolumeHudOverlay].
 */
object CustomVolumeHudBus {
    @Volatile
    var suppressedBySeekbar: Boolean = false

    // A new overlay should never replay the last press or its boundary haptic.
    private val _events = MutableSharedFlow<CustomVolumeHudEvent>(
        extraBufferCapacity = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    val events = _events.asSharedFlow()
    private var counter = 0L

    // Keep physical key state separate from level changes, touch input and delayed cast replies.
    private val _pressedKey = MutableStateFlow(0)
    internal val pressedKey = _pressedKey.asStateFlow()

    // Down and up can arrive within one frame. Preserve the tap separately from held state.
    private val _taps = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    internal val taps = _taps.asSharedFlow()

    internal fun pressKey(direction: Int) {
        if (suppressedBySeekbar) return
        val key = direction.coerceIn(-1, 1)
        if (key != 0 && key != _pressedKey.value) _taps.tryEmit(key)
        _pressedKey.value = key
    }

    internal fun releaseKey(direction: Int = 0) {
        if (direction == 0 || _pressedKey.value == direction) _pressedKey.value = 0
    }

    @JvmOverloads
    fun show(volume01: Float, direction: Int = 0) {
        if (suppressedBySeekbar) return
        counter++
        _events.tryEmit(CustomVolumeHudEvent(
            volume01 = volume01.coerceIn(0f, 1f),
            seq = counter,
            direction = direction.coerceIn(-1, 1),
        ))
    }
}

// Keep the unclamped fraction for the elastic end stops. Only the audio level is clamped.
internal fun volumeHudTouchFraction(y: Float, height: Float): Float =
    1f - y / height.coerceAtLeast(1f)

/** Apple rubber-band overscroll resistance curve (`DESIGN.md` §12 / `AGENTS.md`). */
internal fun volumeHudRubberBand(overshoot: Float, dimension: Float): Float {
    if (dimension <= 1f || overshoot == 0f) return 0f
    return (overshoot * dimension * 0.55f) / (dimension + 0.55f * abs(overshoot))
}

private class VolumeHudBackdrop(
    val image: ImageBitmap,
    val x: Int,
    val y: Int,
    val size: IntSize,
)

internal fun volumeHudWidthPx(full: Int, slim: Int, expansion: Float): Int {
    val start = slim.coerceAtMost(full)
    return start + ((full - start) * expansion.coerceIn(0f, 1f)).roundToInt()
}

private val HUD_WIDTH = 56.dp
private val HUD_SLIM_WIDTH = 8.dp
internal val HUD_HEIGHT = 176.dp
private val HUD_CORNER = 26.dp

@Composable
internal fun VolumeKeyBulge(pressed: Boolean, left: Boolean, modifier: Modifier, color: Color, direction: Int) {
    val pulse = remember { Animatable(0f) }
    LaunchedEffect(direction) {
        pulse.snapTo(0f)
        if (direction == 0) return@LaunchedEffect
        CustomVolumeHudBus.taps.filter { it == direction }.collectLatest {
            pulse.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 900f), initialVelocity = 42f)
        }
    }
    val depth = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = higSnappySpring(),
        label = "volumeKeyDepth",
    )
    Box(
        modifier
            .width(6.dp)
            .height(HUD_HEIGHT / 2f)
            .graphicsLayer {
                val fraction = maxOf(depth.value, pulse.value).coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(if (left) 0f else 1f, 0.5f)
                scaleX = fraction
                alpha = (fraction * 3f).coerceIn(0f, 1f)
            }
            .drawWithCache {
                val edge = if (left) 0f else size.width
                val tip = size.width - edge
                val h = size.height
                val outline = Path().apply {
                    moveTo(edge, 0f)
                    cubicTo(edge, h * 0.22f, tip, h * 0.24f, tip, h * 0.42f)
                    lineTo(tip, h * 0.58f)
                    cubicTo(tip, h * 0.76f, edge, h * 0.78f, edge, h)
                    close()
                }
                onDrawBehind { drawPath(outline, color) }
            },
    )
}

/**
 * Apple Control Center / iPhone Duo Liquid Glass vertical volume capsule.
 *
 * Uses Dazz It!'s shared optical glass pipeline (`refract` AGSL lens on API 33+, `vibrantBackdrop`
 * on API 31+, `FinishTexture` + `finishRim` for Acrylic/Frosted/Prism, clean alpha tint for
 * Translucent) while keeping foreground volume fill and split-contrast tabular numerals strictly
 * outside `RenderEffect` for razor-sharp readability in both light and dark themes.
 */
@Composable
fun CustomVolumeHudOverlay(
    modifier: Modifier = Modifier,
    left: Boolean = false,
) {
    val ctx = LocalContext.current
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    val appFinish = LocalSurfaceFinish.current
    val resolvedFinish = resolveVolumeHudFinish(prefs.volumeHudFinish, appFinish)

    val activeHaze = LocalHigHazeState.current
    val popupHost = LocalPopupHost.current
    val glassEnabled = LocalLiquidGlassEnabled.current
    val glassTransparency = LocalGlassTransparency.current.coerceIn(0.2f, 1.0f)
    val cardTransparency = LocalCardTransparency.current
    val motion = LocalDazzitMotion.current
    val deepPerf = LocalDeepPerformanceMode.current
    val weakChip = remember(ctx) { LowEndChipsetProfile.detect(ctx).isWeakChipset }

    val colors = MaterialTheme.colorScheme
    val higColors = rememberHigColors()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val animate = motion.enabled && !deepPerf
    val glassActive = glassEnabled && !deepPerf
    val opticalBlurActive = glassActive && !weakChip && resolvedFinish.usesBlur

    val event by CustomVolumeHudBus.events.collectAsStateWithLifecycle(initialValue = null)
    var visible by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var liveVol by remember { mutableFloatStateOf(0f) }
    var pillHeightPx by remember { mutableFloatStateOf(with(density) { HUD_HEIGHT.toPx() }) }
    var showSessionId by remember { mutableIntStateOf(0) }

    // Independent interruptible physics channels (read in graphicsLayer/draw scope -> zero recomposition).
    val visibilityAnim = remember { Animatable(0f) }
    val fillAnim = remember { Animatable(0f) }
    var expanded by remember { mutableStateOf(false) }
    val overscrollPx = remember { Animatable(0f) }
    val releaseTranslateY = remember { Animatable(0f) }
    val lightVx = remember { Animatable(0f) }
    val lightVy = remember { Animatable(0f) }
    val lightVelocity = remember { { Offset(lightVx.value, lightVy.value) } }

    var boundaryKickJob by remember { mutableStateOf<Job?>(null) }
    var settleJob by remember { mutableStateOf<Job?>(null) }

    val liquidSpring = remember {
        spring<Float>(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)
    }
    val entrySpring = higSmoothSpring<Float>()
    val exitSpring = higSnappySpring<Float>()
    val keyFillSpring = higSnappySpring<Float>()
    val kickPushSpring = remember {
        spring<Float>(dampingRatio = 0.72f, stiffness = 2200f)
    }

    // Drive interruptible entry/exit from a single Animatable so rapid re-triggers retarget seamlessly.
    LaunchedEffect(visible, animate, deepPerf) {
        if (visible) {
            when {
                animate -> visibilityAnim.animateTo(1f, entrySpring)
                !deepPerf -> visibilityAnim.animateTo(1f, tween(durationMillis = 120))
                else -> visibilityAnim.snapTo(1f)
            }
        } else {
            when {
                animate -> visibilityAnim.animateTo(0f, exitSpring)
                !deepPerf -> visibilityAnim.animateTo(0f, tween(durationMillis = 100))
                else -> visibilityAnim.snapTo(0f)
            }
        }
    }

    // Handle incoming hardware volume key events & elastic limit kicks.
    LaunchedEffect(event?.seq) {
        val ev = event ?: return@LaunchedEffect
        if (isDragging) return@LaunchedEffect
        val wasHidden = !visible && visibilityAnim.value <= 0.01f
        if (wasHidden) {
            expanded = false
            showSessionId++
            fillAnim.snapTo(ev.volume01)
        }
        liveVol = ev.volume01
        visible = true

        if (!isDragging) {
            if (animate && !wasHidden) {
                launch { fillAnim.animateTo(ev.volume01, keyFillSpring) }
            } else {
                fillAnim.snapTo(ev.volume01)
            }

            val hitTopLimit = ev.direction > 0 && ev.volume01 >= 0.999f
            val hitBottomLimit = ev.direction < 0 && ev.volume01 <= 0.001f
            if (hitTopLimit || hitBottomLimit) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (animate) {
                    val kickDir = if (hitTopLimit) 1f else -1f
                    val kickPx = kickDir * pillHeightPx.coerceAtLeast(80f) * 0.18f
                    boundaryKickJob?.cancel()
                    boundaryKickJob = scope.launch {
                        launch {
                            lightVy.snapTo(-kickDir * 1400f)
                            lightVy.animateTo(0f, liquidSpring)
                        }
                        overscrollPx.animateTo(kickPx, kickPushSpring)
                        overscrollPx.animateTo(0f, liquidSpring)
                    }
                }
            }
        }
    }

    // Coordinated auto-hide timer: immediately cancels while finger is down, resumes cleanly on release.
    LaunchedEffect(event?.seq, isDragging, visible) {
        if (!visible || isDragging) return@LaunchedEffect
        delay(1900L)
        if (!isDragging) {
            visible = false
        }
    }

    val isPresented = visible || visibilityAnim.value > 0.004f
    if (!isPresented) return

    val expansion = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = higSnappySpring(),
        label = "volumeHudExpansion",
    )
    val shape = remember { RoundedCornerShape(50) }
    val edgeX = if (left) 0f else 1f
    val pct = (liveVol * 100f).roundToInt().coerceIn(0, 100)

    var hostPosX by remember { mutableFloatStateOf(0f) }
    var hostPosY by remember { mutableFloatStateOf(0f) }

    // Keep the outer anchor fixed while the visible capsule changes width.
    Box(
        modifier = modifier
            .width(HUD_WIDTH)
            .height(HUD_HEIGHT),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { pillHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .semantics {
                    contentDescription = "Volume"
                    stateDescription = "$pct percent"
                    progressBarRangeInfo = ProgressBarRangeInfo(liveVol.coerceIn(0f, 1f), 0f..1f)
                    setProgress { target ->
                        val clamped = target.coerceIn(0f, 1f)
                        expanded = true
                        liveVol = clamped
                        visible = true
                        scope.launch { fillAnim.snapTo(clamped) }
                        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, (clamped * max).roundToInt().coerceIn(0, max), 0)
                        true
                    }
                }
                .pointerInput(ctx, animate) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()

                        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        val maxSteps = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        var lastAppliedStep = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxSteps)
                        var hitBoundary = when {
                            liveVol >= 0.999f -> 1
                            liveVol <= 0.001f -> -1
                            else -> 0
                        }

                        expanded = true
                        isDragging = true
                        visible = true
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)

                        boundaryKickJob?.cancel()
                        settleJob?.cancel()
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            releaseTranslateY.snapTo(0f)
                        }

                        val trackHeight = size.height.toFloat().coerceAtLeast(1f)
                        try {
                            // Apply the down event too, so taps and drags use the same absolute scale.
                            var change = down
                            while (true) {
                                val rawVol = volumeHudTouchFraction(change.position.y, trackHeight)
                                val clampedVol = rawVol.coerceIn(0f, 1f)
                                liveVol = clampedVol

                                val vel = tracker.calculateVelocity()
                                val rawOvershootPx = when {
                                    rawVol > 1f -> (rawVol - 1f) * trackHeight
                                    rawVol < 0f -> rawVol * trackHeight
                                    else -> 0f
                                }
                                val bandedPx = if (animate) {
                                    volumeHudRubberBand(rawOvershootPx, trackHeight)
                                } else 0f

                                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                    fillAnim.snapTo(clampedVol)
                                    overscrollPx.snapTo(bandedPx)
                                    if (animate) {
                                        lightVx.snapTo(vel.x.coerceIn(-2800f, 2800f))
                                        lightVy.snapTo(vel.y.coerceIn(-2800f, 2800f))
                                    }
                                }

                                val targetStep = (clampedVol * maxSteps).roundToInt().coerceIn(0, maxSteps)
                                if (targetStep != lastAppliedStep) {
                                    lastAppliedStep = targetStep
                                    am.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }

                                if (rawVol >= 1f && hitBoundary != 1) {
                                    hitBoundary = 1
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                } else if (rawVol <= 0f && hitBoundary != -1) {
                                    hitBoundary = -1
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                } else if (rawVol in 0.02f..0.98f) {
                                    hitBoundary = 0
                                }

                                if (!change.pressed) break
                                change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                tracker.addPosition(change.uptimeMillis, change.position)
                                change.consume()
                            }
                        } finally {
                            isDragging = false
                            val vel = tracker.calculateVelocity()
                            val vy = vel.y.coerceIn(-2800f, 2800f)
                            settleJob?.cancel()
                            settleJob = scope.launch {
                                if (!animate) {
                                    overscrollPx.snapTo(0f)
                                    releaseTranslateY.snapTo(0f)
                                    lightVx.snapTo(0f)
                                    lightVy.snapTo(0f)
                                } else {
                                    val overscrollVel = (-vy * 0.35f).coerceIn(-2200f, 2200f)
                                    val translateVelY = (vy * 0.08f).coerceIn(-480f, 480f)
                                    launch { overscrollPx.animateTo(0f, liquidSpring, initialVelocity = overscrollVel) }
                                    launch { releaseTranslateY.animateTo(0f, liquidSpring, initialVelocity = translateVelY) }
                                    launch { lightVx.animateTo(0f, liquidSpring) }
                                    launch { lightVy.animateTo(0f, liquidSpring) }
                                }
                            }
                        }
                    }
                }
                .testTag("custom_volume_hud_overlay")
                // Transform only the glass. The 56 dp touch area stays fixed, even mid-expansion.
                .graphicsLayer {
                    val vis = visibilityAnim.value.coerceIn(0f, 1f)
                    alpha = vis
                    if (animate) {
                        val os = overscrollPx.value
                        val osNorm = (abs(os) / (pillHeightPx.coerceAtLeast(80f) * 0.35f)).coerceIn(0f, 1f)
                        val osScaleY = 1f + 0.06f * osNorm
                        val osScaleX = 1f - 0.03f * osNorm
                        val osTranslateY = -os * 0.22f
                        val entryScale = if (isDragging) 1f else 0.95f + 0.05f * vis
                        val originBlend = (osNorm * 4f).coerceIn(0f, 1f)
                        val originY = when {
                            os > 0f -> 0.5f * (1f - originBlend)
                            os < 0f -> 0.5f + 0.5f * originBlend
                            else -> 0.5f
                        }

                        transformOrigin = TransformOrigin(edgeX, originY)
                        scaleX = entryScale * osScaleX
                        scaleY = entryScale * osScaleY
                        translationY = osTranslateY + releaseTranslateY.value
                    } else {
                        transformOrigin = TransformOrigin(edgeX, 0.5f)
                        scaleX = 1f
                        scaleY = 1f
                        translationY = 0f
                    }
                }
                // Measure the capsule at its visible width so its ends stay circular
                // throughout collapse. Keep the gesture target at full width.
                .layout { measurable, constraints ->
                    val full = constraints.maxWidth
                    val width = volumeHudWidthPx(full, HUD_SLIM_WIDTH.roundToPx(), expansion.value)
                    val pill = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                    layout(full, pill.height) {
                        pill.place(if (left) 0 else full - width, 0)
                    }
                }
                .onGloballyPositioned { coords ->
                    val pos = coords.positionOnScreen()
                    hostPosX = pos.x
                    hostPosY = pos.y
                }
                .clip(shape),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Layer 1: Optical glass / finish backdrop strictly isolated from foreground fill & text.
            VolumeHudGlassBackdrop(
                resolvedFinish = resolvedFinish,
                shape = shape,
                activeHaze = activeHaze,
                popupHost = popupHost,
                glassActive = glassActive,
                opticalBlurActive = opticalBlurActive,
                glassTransparency = glassTransparency,
                cardTransparency = cardTransparency,
                showSessionId = showSessionId,
                hostPosX = hostPosX,
                hostPosY = hostPosY,
                lightVelocity = lightVelocity,
            )

            // Layer 2: Full-bleed accent volume fill (drawn directly from fillAnim -> zero recomposition).
            val primaryColor = colors.primary
            val topHighlightColor = remember(primaryColor) { lerp(primaryColor, Color.White, 0.16f) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val fraction = if (isDragging) liveVol else fillAnim.value.coerceIn(0f, 1f)
                        val fillHeight = size.height * fraction
                        if (fillHeight > 0.5f) {
                            val fillTop = size.height - fillHeight
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(topHighlightColor, primaryColor),
                                    startY = fillTop,
                                    endY = size.height,
                                ),
                                topLeft = Offset(0f, fillTop),
                                size = Size(size.width, fillHeight),
                            )
                            if (fraction in 0.02f..0.98f) {
                                val edgeStroke = 1.dp.toPx()
                                drawRect(
                                    color = Color.White.copy(alpha = 0.36f),
                                    topLeft = Offset(0f, fillTop),
                                    size = Size(size.width, edgeStroke),
                                )
                            }
                        }
                    },
            )

            // Layer 3: Split-contrast tabular numeral — seamlessly flips across the liquid meniscus line
            // with zero awkward pill box and high contrast in both light and dark modes.
            val trackTextColor = when {
                !glassActive -> colors.onSurface
                higColors.isDark -> Color.White.copy(alpha = 0.94f)
                else -> Color(0xFF111116).copy(alpha = 0.92f)
            }
            val trackTextShadow = if (glassActive) {
                Shadow(
                    color = if (higColors.isDark) Color.Black.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.55f),
                    blurRadius = 4f,
                )
            } else null
            val numeralStyle = MonoSmStyle.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )

            // Portion of numeral above the fill (over the translucent/glass track).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = ((expansion.value - 0.8f) * 5f).coerceIn(0f, 1f) }
                    .drawWithContent {
                        val fillTop = size.height * (1f - if (isDragging) liveVol else fillAnim.value.coerceIn(0f, 1f))
                        if (fillTop > 0.5f) {
                            clipRect(left = 0f, top = 0f, right = size.width, bottom = fillTop) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    }
                    .padding(bottom = 14.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(
                    text = "$pct",
                    style = numeralStyle.copy(shadow = trackTextShadow),
                    color = trackTextColor,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }

            // Portion of numeral covered by the accent fill.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = ((expansion.value - 0.8f) * 5f).coerceIn(0f, 1f) }
                    .drawWithContent {
                        val fillTop = size.height * (1f - if (isDragging) liveVol else fillAnim.value.coerceIn(0f, 1f))
                        if (fillTop < size.height - 0.5f) {
                            clipRect(left = 0f, top = fillTop, right = size.width, bottom = size.height) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    }
                    .padding(bottom = 14.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Text(
                    text = "$pct",
                    style = numeralStyle,
                    color = colors.onPrimary,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }

            // Layer 4: Crisp outer glass rim over fill and track so capsule edge stays razor sharp.
            VolumeHudRimOverlay(
                resolvedFinish = resolvedFinish,
                shape = shape,
                glassActive = glassActive,
                opticalBlurActive = opticalBlurActive,
            )
        }
    }
}

@OptIn(ExperimentalHazeApi::class)
@Composable
private fun VolumeHudGlassBackdrop(
    resolvedFinish: SurfaceFinish,
    shape: Shape,
    activeHaze: HazeState?,
    popupHost: View?,
    glassActive: Boolean,
    opticalBlurActive: Boolean,
    glassTransparency: Float,
    cardTransparency: Float,
    showSessionId: Int,
    hostPosX: Float,
    hostPosY: Float,
    lightVelocity: () -> Offset,
) {
    val palette = MaterialTheme.colorScheme
    val higColors = rememberHigColors()
    val woodConfig = LocalWoodFinish.current
    val style = LiquidGlassStyle.Overlay

    val finishColors = remember(higColors.isDark, palette, woodConfig) {
        FinishColors(
            isDark = higColors.isDark,
            surface = palette.surface,
            onSurface = palette.onSurface,
            surfaceContainer = palette.surfaceContainer,
            surfaceContainerHigh = palette.surfaceContainerHigh,
            accent = palette.primary,
            tertiary = palette.tertiary,
            wood = resolveWoodPalette(woodConfig, palette.primary.toArgb().toLong() and 0xFFFFFFFFL),
        )
    }

    if (!glassActive) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.surfaceContainerHigh),
        )
        return
    }

    val hasLiveBackdrop = opticalBlurActive && (activeHaze != null || popupHost != null)
    val baseTintAlpha = if (higColors.isDark) style.darkTintAlpha else style.lightTintAlpha
    val tintAlpha = resolveMaterialTintAlpha(
        finish = resolvedFinish,
        baseTintAlpha = baseTintAlpha,
        transparency = glassTransparency,
        hasBackdrop = hasLiveBackdrop,
        isSolidFallback = false,
    ).let { cardOpacity(it, cardTransparency) }

    val backdropVeilColor = when (resolvedFinish) {
        SurfaceFinish.LIQUID -> {
            val adaptiveAlpha = adaptiveLiquidTintAlpha(
                luminance = if (higColors.isDark) 0.55f else 0.45f,
                isDark = higColors.isDark,
                transparency = glassTransparency,
            ).let { cardOpacity(it, cardTransparency) }
            (if (higColors.isDark) Color(0xFF0A0A0F) else Color(0xFFF7F7FC))
                .copy(alpha = if (hasLiveBackdrop) adaptiveAlpha else adaptiveAlpha.coerceAtLeast(0.56f))
        }
        SurfaceFinish.TRANSLUCENT -> {
            val alpha = cardOpacity(if (higColors.isDark) 0.64f else 0.72f, cardTransparency)
            palette.surfaceContainerHigh.copy(alpha = alpha)
        }
        else -> finishTint(resolvedFinish, finishColors, tintAlpha)
    }

    if (!opticalBlurActive) {
        // Translucent finish or weak chipset zero-overhead translucent track (no blur, no shader).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backdropVeilColor),
        )
        return
    }

    val scene = glassSceneColor()
    val lens = if (resolvedFinish == SurfaceFinish.LIQUID && Build.VERSION.SDK_INT >= 33) {
        remember { createLiquidLensShader() }
    } else null
    val blurDp = blurRadiusForFinish(resolvedFinish, style, isOverlay = true)
    val noise = noiseFactorForFinish(resolvedFinish)

    if (activeHaze != null) {
        val effectLayer = when {
            Build.VERSION.SDK_INT >= 33 && lens != null -> Modifier.fillMaxSize().refract(
                shader = lens,
                shape = shape,
                corner = HUD_CORNER,
                isDark = higColors.isDark,
                transparency = glassTransparency,
                lightVelocity = lightVelocity,
            )
            Build.VERSION.SDK_INT >= 31 &&
                (resolvedFinish == SurfaceFinish.LIQUID || resolvedFinish == SurfaceFinish.PRISM) ->
                Modifier.fillMaxSize().vibrantBackdrop()
            else -> Modifier.fillMaxSize()
        }
        val hazeTints = if (resolvedFinish == SurfaceFinish.LIQUID && lens != null) {
            emptyList()
        } else {
            listOf(HazeTint(backdropVeilColor))
        }
        Box(
            effectLayer.hazeEffect(state = activeHaze) {
                inputScale = HazeInputScale.Fixed(0.5f)
                backgroundColor = scene
                blurRadius = blurDp
                noiseFactor = noise
                tints = hazeTints
                fallbackTint = HazeTint(palette.surface.copy(alpha = 0.80f))
            },
        )
    } else if (popupHost != null) {
        val configuration = LocalConfiguration.current
        val shrink = popupCaptureShrink(weakChip = false)
        val blurPx = with(LocalDensity.current) { popupBlurRadiusDp(resolvedFinish).toPx() / shrink }
        val backdrop by produceState<VolumeHudBackdrop?>(
            initialValue = null,
            popupHost,
            configuration,
            resolvedFinish,
            showSessionId,
        ) {
            value = runCatching { captureVolumeBackdrop(popupHost, shrink, blurPx) }.getOrNull()
        }
        val sceneLayer = when {
            Build.VERSION.SDK_INT >= 33 && lens != null -> Modifier.fillMaxSize().refract(
                shader = lens,
                shape = shape,
                corner = HUD_CORNER,
                isDark = higColors.isDark,
                transparency = glassTransparency,
                lightVelocity = lightVelocity,
            )
            Build.VERSION.SDK_INT >= 31 &&
                (resolvedFinish == SurfaceFinish.LIQUID || resolvedFinish == SurfaceFinish.PRISM) ->
                Modifier.fillMaxSize().vibrantBackdrop()
            else -> Modifier.fillMaxSize().graphicsLayer()
        }
        Box(
            sceneLayer.drawBehind {
                drawRect(scene)
                backdrop?.let { captured ->
                    translate(captured.x - hostPosX, captured.y - hostPosY) {
                        drawImage(captured.image, dstSize = captured.size, filterQuality = FilterQuality.Medium)
                    }
                }
            },
        )
    }

    // Finish surface veil + procedural texture (Acrylic grain, Frosted matte wash, Prism lens)
    // plus Liquid Glass inner rim shadow, all drawn cleanly outside RenderEffect.
    val drawVeilHere = activeHaze == null
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithCache {
                val texture = when (resolvedFinish) {
                    SurfaceFinish.ACRYLIC, SurfaceFinish.FROST, SurfaceFinish.PRISM -> FinishTexture(
                        finish = resolvedFinish,
                        colors = finishColors,
                        woodGrain = woodConfig.grain,
                        size = size,
                        density = density,
                        sheenAlpha = style.innerSheenAlpha,
                        simple = false,
                    )
                    else -> null
                }
                val innerShadowStroke = if (resolvedFinish == SurfaceFinish.LIQUID) {
                    Stroke(width = (LIQUID_INNER_SHADOW_DP * 2f).dp.toPx().coerceAtLeast(1f))
                } else null
                val innerShadowOutline = if (innerShadowStroke != null) {
                    shape.createOutline(size, layoutDirection, this)
                } else null
                val liquidAgslVeil = (if (higColors.isDark) Color(0xFF0A0A0F) else Color(0xFFF7F7FC))
                    .copy(alpha = cardOpacity(if (higColors.isDark) 0.14f else 0.18f, cardTransparency).coerceAtMost(0.28f))
                val innerShadowColor = Color.Black.copy(alpha = if (higColors.isDark) 0.20f else 0.10f)

                onDrawBehind {
                    if (drawVeilHere) {
                        if (resolvedFinish == SurfaceFinish.LIQUID && lens != null && popupHost != null) {
                            drawRect(liquidAgslVeil)
                        } else {
                            drawRect(backdropVeilColor)
                        }
                    }
                    if (texture != null) {
                        val velShift = (lightVelocity().x / 2400f).coerceIn(-1f, 1f) * size.width * 0.42f
                        texture.draw(this, (size.width * 0.5f + velShift).coerceIn(0f, size.width))
                    }
                    if (innerShadowStroke != null && innerShadowOutline != null) {
                        when (innerShadowOutline) {
                            is Outline.Generic -> drawPath(innerShadowOutline.path, innerShadowColor, style = innerShadowStroke)
                            is Outline.Rounded -> {
                                val rr = innerShadowOutline.roundRect
                                drawRoundRect(
                                    color = innerShadowColor,
                                    topLeft = Offset(rr.left, rr.top),
                                    size = Size(rr.width, rr.height),
                                    cornerRadius = rr.topLeftCornerRadius,
                                    style = innerShadowStroke,
                                )
                            }
                            is Outline.Rectangle -> drawRect(innerShadowColor, style = innerShadowStroke)
                        }
                    }
                }
            },
    )
}

@Composable
private fun VolumeHudRimOverlay(
    resolvedFinish: SurfaceFinish,
    shape: Shape,
    glassActive: Boolean,
    opticalBlurActive: Boolean,
) {
    val palette = MaterialTheme.colorScheme
    val higColors = rememberHigColors()
    val woodConfig = LocalWoodFinish.current
    val hairline = higHairline()
    val style = LiquidGlassStyle.Overlay

    val borderModifier = when {
        !glassActive || !opticalBlurActive || resolvedFinish == SurfaceFinish.TRANSLUCENT -> {
            Modifier.border(
                width = hairline.coerceAtLeast(0.75.dp),
                color = palette.onSurface.copy(alpha = if (higColors.isDark) 0.22f else 0.16f),
                shape = shape,
            )
        }
        resolvedFinish == SurfaceFinish.LIQUID -> {
            Modifier.border(
                width = 1.dp,
                brush = liquidRimBrush(higColors.isDark),
                shape = shape,
            )
        }
        else -> {
            val finishColors = remember(higColors.isDark, palette, woodConfig) {
                FinishColors(
                    isDark = higColors.isDark,
                    surface = palette.surface,
                    onSurface = palette.onSurface,
                    surfaceContainer = palette.surfaceContainer,
                    surfaceContainerHigh = palette.surfaceContainerHigh,
                    accent = palette.primary,
                    tertiary = palette.tertiary,
                    wood = resolveWoodPalette(woodConfig, palette.primary.toArgb().toLong() and 0xFFFFFFFFL),
                )
            }
            val rimBrush = remember(resolvedFinish, finishColors) {
                finishRim(
                    finish = resolvedFinish,
                    colors = finishColors,
                    topAlpha = style.specularTopAlpha,
                    bottomAlpha = style.specularBottomAlpha,
                )
            }
            Modifier.border(
                width = 1.dp,
                brush = rimBrush,
                shape = shape,
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize().then(borderModifier))
}

private suspend fun captureVolumeBackdrop(
    host: View,
    shrink: Int,
    blurPx: Float,
): VolumeHudBackdrop? {
    val window = host.findHostWindow() ?: return null
    val decor = window.decorView
    val size = IntSize(decor.width, decor.height)
    if (size.width < shrink || size.height < shrink) return null
    val at = IntArray(2).also(decor::getLocationOnScreen)
    val bitmap = withContext(Dispatchers.Default) {
        Bitmap.createBitmap(size.width / shrink, size.height / shrink, Bitmap.Config.ARGB_8888)
    }
    val copied = suspendCancellableCoroutine { continuation ->
        try {
            PixelCopy.request(
                window,
                bitmap,
                { result ->
                    if (continuation.isActive) {
                        continuation.resume(result == PixelCopy.SUCCESS)
                    } else {
                        bitmap.recycle()
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        } catch (_: Throwable) {
            if (continuation.isActive) {
                continuation.resume(false)
            } else {
                bitmap.recycle()
            }
        }
    }
    if (!copied) {
        bitmap.recycle()
        return null
    }
    try {
        withContext(Dispatchers.Default) {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            softenPixels(pixels, bitmap.width, bitmap.height, blurPx.toInt().coerceAtLeast(1))
            bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
    } catch (t: Throwable) {
        bitmap.recycle()
        throw t
    }
    return VolumeHudBackdrop(bitmap.asImageBitmap(), at[0], at[1], size)
}

private fun View.findHostWindow(): Window? {
    (parent as? DialogWindowProvider)?.let { return it.window }
    var currentContext = context
    while (currentContext is ContextWrapper) {
        if (currentContext is Activity) return currentContext.window
        currentContext = currentContext.baseContext
    }
    return null
}
