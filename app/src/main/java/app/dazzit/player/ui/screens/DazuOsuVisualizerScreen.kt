package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.data.DazuVisualizerConfig
import app.dazzit.player.data.VisualizerBlurEffect
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure deterministic beatmap object model inspired by osu! mapping fundamentals:
 * Circular Flow, Distance Snap, Hit Circles, Quadratic Bezier Sliders (with reverse arrows),
 * Spinners with recovery buffer, and New Combo color cycling.
 */
enum class DazuObjectKind { CIRCLE, SLIDER, SPINNER }

data class DazuHitObject(
    val id: Int,
    val kind: DazuObjectKind,
    val hitTimeMs: Long,
    val endTimeMs: Long,
    val nx: Float, // normalized 0.14..0.86
    val ny: Float, // normalized 0.18..0.82
    val ctrlNx: Float = nx,
    val ctrlNy: Float = ny,
    val endNx: Float = nx,
    val endNy: Float = ny,
    val reverseSlider: Boolean = false,
    val comboNumber: Int = 1,
    val comboColorIndex: Int = 0,
)

data class DazuHitFeedback(
    val label: String,
    val color: Color,
    val nx: Float,
    val ny: Float,
    val createdAtMs: Long,
)

object DazuBeatmapGenerator {
    val COMBO_PALETTE = listOf(
        Color(0xFFFF66AB), // osu pink
        Color(0xFF38BDF8), // electric cyan
        Color(0xFFA855F7), // violet
        Color(0xFFFACC15), // amber gold
        Color(0xFF34D399), // emerald
    )

    /**
     * Deterministically generates a musical, circular-flow beatmap for a track duration.
     * Distance between consecutive objects snaps to beat delta so flow feels rhythmic and readable.
     */
    fun generate(
        seed: Int,
        durationMs: Long,
        density: Float = 1.0f,
        vibeProfile: SongVibeProfile? = null,
    ): List<DazuHitObject> {
        val safeDuration = durationMs.coerceIn(15_000L, 3_600_000L)
        val rng = Random(seed * 31 + 17)
        val effDensity = (density * (vibeProfile?.densityScale ?: 1f)).coerceIn(0.35f, 1.85f)
        val sliderBias = (vibeProfile?.sliderBias ?: 0.35f).coerceIn(0.12f, 0.78f)
        // One 4/4 bar has 16 sixteenth-note slots in display time.
        val strides = when {
            effDensity < 0.58f -> arrayOf(intArrayOf(8, 8), intArrayOf(4, 4, 8), intArrayOf(8, 4, 4))
            effDensity < 0.80f -> arrayOf(intArrayOf(4, 4, 4, 4), intArrayOf(4, 2, 2, 4, 4))
            effDensity > 1.2f -> arrayOf(intArrayOf(2, 1, 1, 2, 2, 1, 1, 1, 1, 4), intArrayOf(1, 1, 2, 4, 2, 2, 2, 2))
            else -> arrayOf(
                intArrayOf(2, 2, 2, 2, 4, 2, 2),
                intArrayOf(2, 2, 4, 1, 1, 2, 4),
                intArrayOf(2, 2, 2, 2, 2, 2, 2, 2),
                intArrayOf(4, 2, 2, 2, 1, 1, 4),
            )
        }
        var step = 0
        val rotation = rng.nextInt(strides.size)

        val list = ArrayList<DazuHitObject>()
        val rawIntro = (vibeProfile?.introHoldMs ?: 2000L).coerceIn(1500L, 10_000L)
        var t = (((rawIntro + 1999L) / 2000L) * 2000L).coerceAtLeast(2000L)
        var curX = 0.50f
        var curY = 0.50f
        var flowAngle = rng.nextFloat() * (2f * PI.toFloat())
        var flowSpinSign = if (rng.nextBoolean()) 1f else -1f
        var comboNum = 1
        var colorIdx = 0
        var id = 0

        while (t < safeDuration - 1200L) {
            val bar = (t / 2000).toInt()
            val start = t % 2000 == 0L
            if (start) step = 0
            if (start && bar % 2 == 0) {
                comboNum = 1
                colorIdx = (colorIdx + 1) % COMBO_PALETTE.size
                flowSpinSign = -flowSpinSign
            }

            val pattern = strides[(bar / 2 + rotation) % strides.size]
            if (step >= pattern.size) step = 0
            val dt = 125L * pattern[step++]
            val kind = when {
                start && bar % 24 == 23 && t + 2000 < safeDuration && (vibeProfile == null || effDensity >= 0.65f) -> DazuObjectKind.SPINNER
                dt >= 500 && (rng.nextFloat() < sliderBias || (effDensity < 0.75f && step == 2)) -> DazuObjectKind.SLIDER
                else -> DazuObjectKind.CIRCLE
            }

            if (kind == DazuObjectKind.SPINNER) {
                val spinLen = 1250L
                list += DazuHitObject(
                    id = id++,
                    kind = DazuObjectKind.SPINNER,
                    hitTimeMs = t + 375L,
                    endTimeMs = t + 375L + spinLen,
                    nx = 0.50f,
                    ny = 0.50f,
                    comboNumber = 1,
                    comboColorIndex = colorIdx,
                )
                comboNum = 1
                colorIdx = (colorIdx + 1) % COMBO_PALETTE.size
                curX = .5f
                curY = .5f
                t += 2000L
                continue
            }

            val dist = (.075f + dt / 1950f).coerceIn(.13f, .30f)
            flowAngle += flowSpinSign * (0.38f + rng.nextFloat() * 0.42f)
            var nextX = curX + cos(flowAngle) * dist
            var nextY = curY + sin(flowAngle) * dist
            // Soft bounce inside safe playfield margins
            if (nextX < 0.16f || nextX > 0.84f) {
                flowAngle = PI.toFloat() - flowAngle
                nextX = curX + cos(flowAngle) * dist
            }
            if (nextY < 0.20f || nextY > 0.80f) {
                flowAngle = -flowAngle
                nextY = curY + sin(flowAngle) * dist
            }
            nextX = nextX.coerceIn(0.16f, 0.84f)
            nextY = nextY.coerceIn(0.20f, 0.80f)

            if (kind == DazuObjectKind.SLIDER) {
                val sliderDur = if (rng.nextBoolean()) 250L else 375L
                val endAngle = flowAngle + flowSpinSign * 0.45f
                val sliderLen = (0.20f + rng.nextFloat() * 0.16f)
                fun bounce(value: Float, delta: Float, low: Float, high: Float) =
                    if (value + delta in low..high) value + delta else (value - delta).coerceIn(low, high)
                val endX = bounce(nextX, cos(endAngle) * sliderLen, .16f, .84f)
                val endY = bounce(nextY, sin(endAngle) * sliderLen, .20f, .80f)
                val midX = (nextX + endX) * 0.5f - sin(endAngle) * 0.11f * flowSpinSign
                val midY = (nextY + endY) * 0.5f + cos(endAngle) * 0.11f * flowSpinSign
                val reverse = rng.nextFloat() < .14f
                val totalDur = if (reverse) 375L else sliderDur
                list += DazuHitObject(
                    id = id++,
                    kind = DazuObjectKind.SLIDER,
                    hitTimeMs = t,
                    endTimeMs = t + totalDur,
                    nx = nextX,
                    ny = nextY,
                    ctrlNx = midX.coerceIn(0.12f, 0.88f),
                    ctrlNy = midY.coerceIn(0.14f, 0.86f),
                    endNx = endX,
                    endNy = endY,
                    reverseSlider = reverse,
                    comboNumber = comboNum++,
                    comboColorIndex = colorIdx,
                )
                curX = if (reverse) nextX else endX
                curY = if (reverse) nextY else endY
                t += dt
            } else {
                list += DazuHitObject(
                    id = id++,
                    kind = DazuObjectKind.CIRCLE,
                    hitTimeMs = t,
                    endTimeMs = t + minOf(65L, dt / 3),
                    nx = nextX,
                    ny = nextY,
                    comboNumber = comboNum++,
                    comboColorIndex = colorIdx,
                )
                curX = nextX
                curY = nextY
                t += dt
            }
        }
        return list
    }

    fun evalSliderPoint(obj: DazuHitObject, rawT: Float): Pair<Float, Float> {
        val u = if (obj.reverseSlider) {
            if (rawT <= 0.5f) rawT * 2f else (1f - rawT) * 2f
        } else {
            rawT
        }.coerceIn(0f, 1f)
        val inv = 1f - u
        val x = inv * inv * obj.nx + 2f * inv * u * obj.ctrlNx + u * u * obj.endNx
        val y = inv * inv * obj.ny + 2f * inv * u * obj.ctrlNy + u * u * obj.endNy
        return x to y
    }

    /**
     * Detects when the song has audibly started so album artwork transitions cleanly
     * from crisp unblurred to the user's configured blur strength & effect.
     */
    fun detectSongStarted(
        isPlaying: Boolean,
        positionMs: Long,
        audioEnergy: Float,
    ): Boolean {
        if (!isPlaying && positionMs < 1_400L) return false
        return positionMs >= 1_400L || (isPlaying && positionMs >= 350L && audioEnergy >= 0.08f)
    }
}

@Composable
internal fun VisualizerAlbumArtBackdrop(
    track: LibraryTrack?,
    isSongStarted: Boolean,
    autoBlurOnSongStart: Boolean,
    blurStrengthDp: Float,
    blurEffect: VisualizerBlurEffect,
    dimAlpha: Float,
    corner: androidx.compose.ui.unit.Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val deepPerf = app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val animateBackdrop = motion.enabled && !deepPerf
    val shouldBlur = !autoBlurOnSongStart || isSongStarted
    val animatedBlur by animateDpAsState(
        targetValue = if (shouldBlur) blurStrengthDp.dp else 0.dp,
        animationSpec = if (animateBackdrop) {
            androidx.compose.animation.core.spring(
                dampingRatio = 0.92f,
                stiffness = app.dazzit.player.ui.theme.higSpringStiffness(0.55f, motion.clampedSpeed),
            )
        } else {
            androidx.compose.animation.core.snap()
        },
        label = "visualizerArtBlur",
    )
    val animatedDim by animateFloatAsState(
        targetValue = if (shouldBlur) dimAlpha else (dimAlpha * 0.25f).coerceAtMost(0.18f),
        animationSpec = if (animateBackdrop) {
            androidx.compose.animation.core.spring(
                dampingRatio = 0.92f,
                stiffness = app.dazzit.player.ui.theme.higSpringStiffness(0.55f, motion.clampedSpeed),
            )
        } else {
            androidx.compose.animation.core.snap()
        },
        label = "visualizerArtDim",
    )
    val accent = MaterialTheme.colorScheme.primary

    Box(modifier = modifier.fillMaxSize()) {
        StitchTrackArtwork(
            uri = track?.uri,
            contentDescription = track?.title ?: "Visualizer backdrop",
            maxDimPx = 640,
            modifier = Modifier
                .fillMaxSize()
                .then(if (animatedBlur > 0.5.dp) Modifier.blur(animatedBlur) else Modifier),
        )
        app.dazzit.player.ui.components.ArtworkVideoLayer(
            corner = corner,
            modifier = Modifier.then(if (animatedBlur > 0.5.dp) Modifier.blur(animatedBlur) else Modifier),
        )
        // Customizable blur mood / effect overlay
        val overlayBrush = when (blurEffect) {
            VisualizerBlurEffect.GAUSSIAN -> Brush.verticalGradient(
                listOf(
                    Color.Black.copy(alpha = animatedDim),
                    Color.Black.copy(alpha = (animatedDim + 0.10f).coerceAtMost(0.92f)),
                ),
            )
            VisualizerBlurEffect.DARK_VIGNETTE -> Brush.radialGradient(
                0.0f to Color.Black.copy(alpha = (animatedDim * 0.55f).coerceIn(0f, 0.85f)),
                0.75f to Color.Black.copy(alpha = (animatedDim + 0.16f).coerceIn(0f, 0.92f)),
                1.0f to Color.Black.copy(alpha = 0.94f),
            )
            VisualizerBlurEffect.RADIAL_FOCUS -> Brush.radialGradient(
                0.0f to accent.copy(alpha = (animatedDim * 0.22f).coerceIn(0f, 0.35f)),
                0.6f to Color(0xFF060912).copy(alpha = animatedDim),
                1.0f to Color(0xFF04060C).copy(alpha = (animatedDim + 0.22f).coerceAtMost(0.95f)),
            )
            VisualizerBlurEffect.NEON_TINT -> Brush.linearGradient(
                listOf(
                    Color(0xFF1A0B2E).copy(alpha = animatedDim),
                    accent.copy(alpha = (animatedDim * 0.45f).coerceIn(0f, 0.45f)),
                    Color(0xFF071A2F).copy(alpha = (animatedDim + 0.10f).coerceAtMost(0.92f)),
                ),
            )
            VisualizerBlurEffect.FROSTED_GLASS -> Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (shouldBlur) 0.14f else 0.02f),
                    Color(0xFF0E1420).copy(alpha = animatedDim),
                    Color.White.copy(alpha = if (shouldBlur) 0.10f else 0.02f),
                ),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(overlayBrush),
        )
    }
}

@Composable
fun DazuOsuVisualizerScreen(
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
    onPivotSmartDj: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onSetSmartDjVoice: (Boolean) -> Unit,
    onSetSmartTransitions: (Boolean) -> Unit,
    onLoadLrcFile: () -> Unit,
    onRefreshLyrics: () -> Unit,
    onSearchLyricsWithMetadata: ((String, String, String) -> Unit)? = null,
    onToggleAutoRomanize: () -> Unit,
    onAdjustLyricsOffsetMs: ((Int) -> Unit)? = null,
    onViewLocalMetadata: ((LibraryCategory, String) -> Unit)? = null,
    onPlayFromUpNext: (Int) -> Unit,
    onRemoveFromUpNext: (Int) -> Unit,
    onMoveUpNext: (Int, Int) -> Unit,
    onClearUpNext: () -> Unit,
    onToggleLikeTrack: (LibraryTrack?) -> Unit,
    onAddTrackToPlaylist: (String, LibraryTrack) -> Unit,
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit,
    onToggleInteractiveMode: (Boolean) -> Unit = {},
    onUpdateConfig: ((DazuVisualizerConfig) -> Unit)? = null,
    sharedVisibilityScope: AnimatedVisibilityScope? = null,
    onSheetDragDelta: ((Float) -> Unit)? = null,
    onSheetDragEnd: ((Float) -> Unit)? = null,
    onSheetDragCancel: (() -> Unit)? = null,
    storyboardLayer: (@Composable (playbackTimeMs: Long) -> Unit)? = null,
) {
    val cfg: DazuVisualizerConfig = uiState.settings.dazuVisualizerConfig
    val isFullscreen = cfg.fullscreenPlayable
    val isPlayableFullscreen = cfg.interactiveMode && cfg.fullscreenPlayable
    val keepScreenOnCtx = androidx.compose.ui.platform.LocalContext.current
    val keepScreenOnRules = remember(keepScreenOnCtx) { app.dazzit.player.core.KeepScreenOnPrefs.load(keepScreenOnCtx) }
    app.dazzit.player.core.KeepScreenOnEffect(
        enabled = keepScreenOnRules.preventSleepInPlayer ||
            (isFullscreen && keepScreenOnRules.preventSleepInPlayerFullscreen),
    )

    val dazuGlobalCtx = androidx.compose.ui.platform.LocalContext.current
    val dazuGlobalOffsetMs = remember { app.dazzit.player.ui.components.RhythmSyncPrefs.loadDazuOffsetMs(dazuGlobalCtx) }
    val stageContent: @Composable () -> Unit = {
        DazuPlayfieldStage(
            track = uiState.activeTrack,
            hooks = remember(uiState.activeTrack?.id, uiState.activeLyrics, uiState.settings.lyricsOffsetMs) {
                lyricHooks(uiState.activeLyrics, uiState.settings.lyricsOffsetMs)
            },
            positionMs = (uiState.positionMs + dazuGlobalOffsetMs).coerceAtLeast(0L),
            durationMs = uiState.durationMs.coerceAtLeast(uiState.activeTrack?.durationMs ?: 180_000L),
            isPlaying = uiState.isPlaying,
            cfg = cfg,
            onToggleInteractive = { onToggleInteractiveMode(!cfg.interactiveMode) },
            onUpdateConfig = onUpdateConfig,
            storyboardLayer = storyboardLayer,
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isFullscreen) {
            // Locked true fullscreen dazu! mode: consume every stray event on Final pass so touches
            // ONLY interact with gameplay elements — only the fullscreen button exits.
            androidx.activity.compose.BackHandler(enabled = true) {}
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF07090F))
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                                    .changes
                                    .forEach { it.consume() }
                            }
                        }
                    },
            ) {
                stageContent()
            }
        } else {
            AnalogNowPlayingShell(
                uiState = uiState,
                backdropTint = Color(0xFF07090F),
                onOpenAudioFile = onOpenAudioFile,
                onMinimize = onMinimize,
                onNavigateHome = onNavigateHome,
                onNavigateLibrary = onNavigateLibrary,
                onNavigateEq = onNavigateEq,
                onNavigateProbe = onNavigateProbe,
                onNavigateSettings = onNavigateSettings,
                onTogglePlayPause = onTogglePlayPause,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrevious,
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
                onSearchLyricsWithMetadata = onSearchLyricsWithMetadata,
                onToggleAutoRomanize = onToggleAutoRomanize,
                onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
                onViewLocalMetadata = onViewLocalMetadata,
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
                fullScreenWhenControlsFade = true,
            ) { _, _, _ ->
                stageContent()
            }
        }

        // Minimal icon-only fullscreen toggle floating ABOVE AnalogNowPlayingShell so bottom chrome never blocks taps.
        if (onUpdateConfig != null) {
            IconButton(
                onClick = {
                    val nextFullscreen = !cfg.fullscreenPlayable
                    onUpdateConfig(cfg.copy(fullscreenPlayable = nextFullscreen))
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 74.dp, bottom = 18.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = if (cfg.fullscreenPlayable) 0.65f else 0.42f))
                    .zIndex(99f)
                    .testTag("dazu_fullscreen_icon_btn"),
            ) {
                Icon(
                    imageVector = if (cfg.fullscreenPlayable) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = if (cfg.fullscreenPlayable) "Exit fullscreen" else "Enter fullscreen",
                    tint = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun DazuPlayfieldStage(
    hooks: List<Long>,
    track: LibraryTrack?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    cfg: DazuVisualizerConfig,
    onToggleInteractive: () -> Unit,
    onUpdateConfig: ((DazuVisualizerConfig) -> Unit)? = null,
    storyboardLayer: (@Composable (playbackTimeMs: Long) -> Unit)? = null,
) {
    val baseVibe = remember(track?.id, track?.title, track?.artist, track?.album, durationMs) {
        SongVibeEngine.analyzeTrack(
            title = track?.title.orEmpty(),
            artist = track?.artist.orEmpty(),
            album = track?.album.orEmpty(),
            durationMs = durationMs,
        )
    }
    var sourceMs by remember(track?.id) { mutableLongStateOf(positionMs) }
    val (measured, complete) = visualTiming(track, cfg.beatDensity, isPlaying) { sourceMs }
    val beatmapKey = remember(
        track?.id,
        durationMs,
        cfg.difficultyTier,
        cfg.approachSpeed,
        cfg.circleScale,
        baseVibe.category,
    ) {
        Triple(track?.id ?: track?.title ?: "dazu", durationMs, Triple(cfg.difficultyTier, cfg.approachSpeed, cfg.circleScale))
    }
    val osuImportCtx = androidx.compose.ui.platform.LocalContext.current
    val importedOsuMap = remember(track?.title, track?.artist) {
        val t = track?.title.orEmpty()
        if (t.isBlank()) null
        else app.dazzit.player.core.ImportedOsuStore.loadForTrack(osuImportCtx, t, track?.artist.orEmpty())
    }
    val initialBeatmap = remember(beatmapKey, importedOsuMap) {
        if (importedOsuMap != null && importedOsuMap.objects.isNotEmpty()) {
            val objs = importedOsuMap.objects.sortedBy { it.timeMs }.mapIndexed { idx, o ->
                val nx = o.x.coerceIn(0.08f, 0.92f)
                val ny = o.y.coerceIn(0.10f, 0.90f)
                val kind = when {
                    o.isSpinner -> OsuObjectKind.SPINNER
                    o.isSlider -> OsuObjectKind.SLIDER
                    else -> OsuObjectKind.CIRCLE
                }
                OsuCompiledObject(
                    id = idx,
                    kind = kind,
                    sliderKind = OsuSliderKind.LINEAR,
                    patternKind = if (kind == OsuObjectKind.SPINNER) OsuPatternKind.SPINNER else OsuPatternKind.FLOW,
                    timeMs = o.timeMs,
                    endTimeMs = o.endTimeMs.coerceAtLeast(o.timeMs),
                    x = nx,
                    y = ny,
                    endX = nx,
                    endY = ny,
                    repeats = 1,
                    stackDepth = 0,
                    comboNumber = (idx % 8) + 1,
                    comboColorIndex = (idx / 8) % 4,
                    newCombo = idx % 8 == 0,
                    sliderPoints = if (kind == OsuObjectKind.SLIDER) listOf(OsuPoint(nx, ny), OsuPoint((nx + 0.08f).coerceAtMost(0.92f), ny)) else emptyList(),
                    pixelLength = if (kind == OsuObjectKind.SLIDER) 80f else 0f,
                )
            }
            val ar = importedOsuMap.approachRate.coerceIn(2f, 10f)
            val preemptMs = (1800L - ((ar - 2f) * 165f).toLong()).coerceIn(450L, 1800L)
            return@remember OsuCompiledBeatmap(
                seedHash = (importedOsuMap.title + importedOsuMap.artist).hashCode().toLong(),
                bpm = baseVibe.bpmEstimate,
                approachRate = ar,
                circleSize = importedOsuMap.circleSize.coerceIn(2f, 7f),
                circleRadiusPx = 38f * cfg.circleScale,
                preemptMs = preemptMs,
                fadeInMs = (preemptMs * 2L / 3L).coerceAtLeast(250L),
                durationMs = durationMs.coerceAtLeast(objs.lastOrNull()?.endTimeMs ?: 180_000L),
                objects = objs,
                cursorKeyframes = objs.map { OsuCursorKeyframe(it.timeMs, it.x, it.y) },
            )
        }
        val analysis = if (complete) {
            OsuBeatmapEngine.buildAnalysisFromScan(measured, durationMs)
        } else {
            OsuBeatmapEngine.buildAnalysisFromVibe(baseVibe, durationMs)
        }
        OsuBeatmapEngine.generateBeatmapForTier(
            trackKey = track?.id ?: track?.title ?: "dazu",
            analysis = analysis.copy(hooks = hooks, vibe = baseVibe.category),
            audioFingerprint = durationMs xor (track?.title?.hashCode()?.toLong() ?: 0L),
            tier = cfg.difficultyTier,
            approachSpeedMult = cfg.approachSpeed,
            circleScaleMult = cfg.circleScale,
        )
    }
    // Lock the beatmap once generated so live streaming telemetry updates never wipe,
    // renumber, or teleport visible circles/sliders mid-song. If a real scan finishes
    // after a placeholder vibe map was shown, only replace objects strictly in the future.
    var lockedBeatmap by remember(beatmapKey, importedOsuMap) { mutableStateOf(initialBeatmap) }
    val history = remember(beatmapKey) { ArrayList<uniffi.dazzit_core.VisualNote>() }
    var appliedHooks by remember(beatmapKey) { mutableStateOf(hooks) }
    var fullScanApplied by remember(beatmapKey) { mutableStateOf(complete) }
    LaunchedEffect(beatmapKey, measured, complete, hooks, importedOsuMap) {
        if (importedOsuMap != null || (fullScanApplied && appliedHooks == hooks)) return@LaunchedEffect
        val live = !complete && measured.isNotEmpty()
        if (!live && !complete && appliedHooks == hooks) return@LaunchedEffect
        val start = sourceMs
        if (live) {
            // Keep recent musical context for ranking streamed choruses. Projected
            // notes replace only their own window, never the rest of the song.
            val from = measured.first().timeMs
            history.removeAll { it.timeMs >= from || it.timeMs < start - 120000L }
            history.addAll(measured)
        }
        val notes = if (live) history.toList() else measured
        val prior = lockedBeatmap
        val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val profile = if (notes.isEmpty()) OsuBeatmapEngine.buildAnalysisFromVibe(baseVibe, durationMs)
                else OsuBeatmapEngine.buildAnalysisFromScan(notes, durationMs)
            val scanned = OsuBeatmapEngine.generateBeatmapForTier(
                trackKey = track?.id ?: track?.title ?: "dazu",
                analysis = profile.copy(hooks = hooks, vibe = baseVibe.category),
                audioFingerprint = durationMs xor (track?.title?.hashCode()?.toLong() ?: 0L),
                tier = cfg.difficultyTier,
                approachSpeedMult = cfg.approachSpeed,
                circleScaleMult = cfg.circleScale,
            )
            val cutoff = start + maxOf(1600L, prior.preemptMs)
            val kept = prior.objects.takeWhile { it.timeMs <= cutoff }
            val after = maxOf(cutoff, (kept.lastOrNull()?.endTimeMs ?: 0L) + 50L)
            val until = if (live) notes.last().timeMs else Long.MAX_VALUE
            val fresh = scanned.objects.filter { it.timeMs > after && it.timeMs <= until }
            if (live && fresh.isEmpty()) return@withContext prior
            val tail = if (live) prior.objects.dropWhile { it.timeMs <= maxOf(until, fresh.last().endTimeMs + 50L) }
                else emptyList()
            val objects = (kept + fresh + tail).mapIndexed { i, o -> if (o.id == i) o else o.copy(id = i) }
            scanned.copy(objects = objects, cursorKeyframes = OsuBeatmapEngine.buildCursorKeyframes(objects))
        }
        lockedBeatmap = updated
        appliedHooks = hooks
        fullScanApplied = complete
    }
    val osuBeatmap = lockedBeatmap
    val comboNumberPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(4f, 0f, 1f, android.graphics.Color.argb(180, 0, 0, 0))
        }
    }

    // Smooth 60/120fps local playback clock interpolated between MediaPlayer ticks
    val grid = remember(track?.id) { RhythmGrid(positionMs, initialBpm = baseVibe.bpmEstimate) }
    var smoothPosMs by remember(track?.id) { mutableLongStateOf(positionMs) }
    var audioEnergy by remember { mutableFloatStateOf(0f) }
    var liveBpm by remember(track?.id) { mutableFloatStateOf(baseVibe.bpmEstimate) }
    var liveConfidence by remember(track?.id) { mutableFloatStateOf(0f) }
    var songStarted by remember(track?.id) { mutableStateOf(false) }
    var rhythmReady by remember(track?.id) { mutableStateOf(positionMs >= baseVibe.introHoldMs + 1000L) }

    // Interactive scoring state (no fail/win mechanics — records hits and misses only)
    var combo by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    var maxCombo by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    var hit300 by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    var hit100 by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    var hit50 by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    var missCount by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    var hp by remember(track?.id, cfg.interactiveMode, cfg.hpDrainEnabled) { mutableFloatStateOf(1.0f) }
    var hasFailedInRun by remember(track?.id, cfg.interactiveMode, cfg.hpDrainEnabled) { mutableStateOf(false) }
    val hitSoundVolumePct = if (cfg.hitSoundsEnabled && cfg.soundMode != app.dazzit.player.data.DazuFeedbackSoundMode.OFF) {
        (cfg.hitSoundVolume.coerceIn(0f, 1f) * 100f).toInt()
    } else 0
    val hitSoundGen = remember(hitSoundVolumePct) {
        if (hitSoundVolumePct <= 0) null
        else runCatching { android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, hitSoundVolumePct) }.getOrNull()
    }
    val hitSoundExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }
    val playHitSound: (Int) -> Unit = remember(cfg.hitSoundsEnabled, cfg.soundMode, cfg.hitSoundVolume) {
        { _: Int ->
            val mode = cfg.soundMode
            if (cfg.hitSoundsEnabled &&
                (mode == app.dazzit.player.data.DazuFeedbackSoundMode.BOTH ||
                    mode == app.dazzit.player.data.DazuFeedbackSoundMode.HIT_ONLY)
            ) {
                DazuSoundSynth.playHit(cfg.hitSoundVolume)
            }
        }
    }
    val playMissSound: () -> Unit = remember(cfg.hitSoundsEnabled, cfg.soundMode, cfg.hitSoundVolume) {
        {
            val mode = cfg.soundMode
            if (cfg.hitSoundsEnabled &&
                (mode == app.dazzit.player.data.DazuFeedbackSoundMode.BOTH ||
                    mode == app.dazzit.player.data.DazuFeedbackSoundMode.MISS_ONLY)
            ) {
                DazuSoundSynth.playMiss(cfg.hitSoundVolume)
            }
        }
    }
    androidx.compose.runtime.DisposableEffect(hitSoundGen) {
        onDispose { runCatching { hitSoundGen?.release() } }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { runCatching { hitSoundExecutor.shutdownNow() } }
    }
    var lastAutoSoundObjMs by remember(track?.id) { mutableLongStateOf(-1L) }
    val hitObjectIds = remember(track?.id, cfg.interactiveMode) { mutableSetOf<Long>() }
    val missedObjectIds = remember(track?.id, cfg.interactiveMode) { mutableSetOf<Long>() }
    val feedbacks = remember(track?.id) { mutableStateListOf<DazuHitFeedback>() }
    val judgementPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(4f, 0f, 1f, android.graphics.Color.argb(200, 0, 0, 0))
        }
    }

    LaunchedEffect(positionMs, isPlaying, track?.id, measured.isNotEmpty()) {
        val seek = abs(positionMs - sourceMs) > 350L
        if (seek || !isPlaying || measured.isNotEmpty() && abs(positionMs - sourceMs) > 100L) {
            sourceMs = positionMs
            grid.setPriorBpm(baseVibe.bpmEstimate)
            smoothPosMs = if (measured.isEmpty()) grid.seek(positionMs) else positionMs
            if (!seek) return@LaunchedEffect
            feedbacks.clear()
            hitObjectIds.clear()
            missedObjectIds.clear()
            combo = 0
            maxCombo = 0
            hit300 = 0
            hit100 = 0
            hit50 = 0
            missCount = 0
            hp = 1.0f
            hasFailedInRun = false
            if (positionMs < 600L) {
                rhythmReady = false
            } else if (positionMs >= baseVibe.introHoldMs + 1000L) {
                rhythmReady = true
            }
        }
        if (positionMs < 600L) {
            songStarted = false
            rhythmReady = false
        }
    }

    LaunchedEffect(isPlaying, track?.id, osuBeatmap, cfg.interactiveMode, cfg.hpDrainEnabled, cfg.visualOffsetMs) {
        if (!isPlaying) return@LaunchedEffect
        var judgedThrough = smoothPosMs + cfg.visualOffsetMs.toLong()
        var cursor = osuBeatmap.objects.binarySearchBy(judgedThrough) { it.timeMs }
        if (cursor < 0) cursor = -cursor - 1
        cursor = (cursor - 12).coerceAtLeast(0)
        val clock = VisualizerClock()
        while (true) {
            withFrameNanos { ns ->
                val dtMs = clock.advance(ns)
                sourceMs += dtMs
                val liveRms = LiveAudioTelemetryBus.currentRmsLevel()
                val bandDrive = liveRms
                smoothPosMs = if (measured.isEmpty()) grid.advance(sourceMs, bandDrive) else sourceMs

                audioEnergy = audioEnergy * 0.80f + bandDrive * 0.20f
                liveBpm = measured.firstOrNull()?.let { 60000f / it.periodMs } ?: grid.currentBpm
                liveConfidence = if (measured.isEmpty()) grid.onsetConfidence else 1f
                if (measured.isNotEmpty()) rhythmReady = true
                if (!songStarted && DazuBeatmapGenerator.detectSongStarted(isPlaying, sourceMs, audioEnergy)) {
                    songStarted = true
                }
                if (!rhythmReady && grid.isRhythmReady(
                        elapsedMs = sourceMs,
                        introHoldMs = baseVibe.introHoldMs,
                        minEnergy = if (baseVibe.isSlowSong) 0.018f else 0.012f,
                        minConfidence = baseVibe.rhythmReadyThreshold,
                    )
                ) {
                    rhythmReady = true
                }
                if (cfg.interactiveMode && osuBeatmap.objects.isNotEmpty()) {
                    val nowEff = smoothPosMs + cfg.visualOffsetMs.toLong()
                    val od = cfg.difficultyTier.od.coerceIn(0f, 10f)
                    val hw50 = (200f - 10f * od).toLong()
                    val hpLevel = cfg.difficultyTier.hp
                    val missPenalty = 0.045f + hpLevel * 0.010f

                    // Mark unhit objects that scrolled past the 50 window as MISS so player inputs count.
                    // Resume at the current playback window. A seek must never
                    // retroactively charge every earlier object as a miss.
                    if (nowEff < judgedThrough || nowEff - judgedThrough > 350L) {
                        val start = osuBeatmap.objects.binarySearchBy(nowEff - hw50) { it.timeMs }
                        cursor = if (start < 0) -start - 1 else start
                        judgedThrough = nowEff
                    }
                    while (cursor < osuBeatmap.objects.size) {
                        val obj = osuBeatmap.objects[cursor]
                        if (obj.timeMs + hw50 < nowEff) {
                            cursor++
                            if (obj.timeMs + hw50 >= judgedThrough && obj.timeMs !in hitObjectIds && obj.timeMs !in missedObjectIds) {
                                missedObjectIds.add(obj.timeMs)
                                missCount++
                                combo = 0
                                if (cfg.hpDrainEnabled) {
                                    hp = (hp - missPenalty).coerceIn(0f, 1f)
                                    if (hp <= 0f) hasFailedInRun = true
                                }
                                feedbacks.add(
                                    DazuHitFeedback(
                                        label = "MISS",
                                        color = Color(0xFFF87171),
                                        nx = obj.x / OsuBeatmapConstants.PLAYFIELD_WIDTH,
                                        ny = obj.y / OsuBeatmapConstants.PLAYFIELD_HEIGHT,
                                        createdAtMs = nowEff,
                                    ),
                                )
                            }
                        } else {
                            break
                        }
                    }

                    judgedThrough = nowEff
                    // Passive osu! HP drain (paused in intro, breaks > 2000 ms, and outro).
                    if (cfg.hpDrainEnabled && dtMs > 0L) {
                        val firstMs = osuBeatmap.objects.first().timeMs
                        val lastMs = osuBeatmap.objects.last().endTimeMs
                        if (nowEff in firstMs..lastMs) {
                            var at = cursor
                            while (at < osuBeatmap.objects.size && osuBeatmap.objects[at].timeMs <= nowEff) at++
                            val prior = osuBeatmap.objects.getOrNull(at - 1)
                            val upcoming = osuBeatmap.objects.getOrNull(at)
                            if (prior != null && upcoming != null && nowEff > prior.endTimeMs &&
                                upcoming.timeMs - prior.endTimeMs > 2000L) return@withFrameNanos
                            val activeObj = prior?.takeIf { nowEff <= it.endTimeMs }
                            val spinMult = if (activeObj?.kind == OsuObjectKind.SPINNER) 0.35f else 1.0f
                            val drainRate = 0.008f + (hpLevel - 2.0f).coerceAtLeast(0f) * 0.0055f
                            hp = (hp - drainRate * (dtMs / 1000f) * spinMult).coerceIn(0f, 1f)
                            if (hp <= 0f) hasFailedInRun = true
                        }
                    }
                }
                if (feedbacks.isNotEmpty()) {
                    feedbacks.removeAll { smoothPosMs - it.createdAtMs > 520L }
                }
            }
        }
    }

    val effectiveVibe = remember(baseVibe, liveBpm, audioEnergy, liveConfidence) {
        if (liveConfidence > 0.25f) {
            SongVibeEngine.analyzeTrack(
                title = track?.title.orEmpty(),
                artist = track?.artist.orEmpty(),
                album = track?.album.orEmpty(),
                durationMs = durationMs,
                liveBpm = liveBpm,
                energyLevel = (audioEnergy * 2.2f).coerceIn(0f, 1f),
                onsetConfidence = liveConfidence,
            )
        } else {
            baseVibe
        }
    }

    val controlsVisible = LocalPlayerControlsVisible.current
    val stagePadH by animateDpAsState(if (controlsVisible) 10.dp else 0.dp, app.dazzit.player.ui.hig.higSnappySpring(), label = "dazuPadH")
    val stagePadV by animateDpAsState(if (controlsVisible) 6.dp else 0.dp, app.dazzit.player.ui.hig.higSnappySpring(), label = "dazuPadV")
    val stageCorner by animateDpAsState(if (controlsVisible) 22.dp else 0.dp, app.dazzit.player.ui.hig.higSnappySpring(), label = "dazuCorner")
    val borderAlpha by animateFloatAsState(if (controlsVisible) 0.45f else 0f, app.dazzit.player.ui.hig.higSnappySpring(), label = "dazuBorderAlpha")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = stagePadH, vertical = stagePadV)
            .clip(RoundedCornerShape(stageCorner))
            .then(
                if (borderAlpha > 0.01f) {
                    Modifier.border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = borderAlpha),
                        RoundedCornerShape(stageCorner),
                    )
                } else Modifier,
            )
            .testTag("dazu_osu_stage"),
    ) {
        VisualizerAlbumArtBackdrop(
            track = track,
            isSongStarted = songStarted,
            autoBlurOnSongStart = cfg.autoBlurOnSongStart,
            blurStrengthDp = cfg.blurStrengthDp,
            blurEffect = cfg.blurEffect,
            dimAlpha = cfg.backgroundDimAlpha,
            corner = stageCorner,
        )

        if (storyboardLayer != null && !app.dazzit.player.ui.components.LocalDeepPerformanceMode.current) {
            storyboardLayer(smoothPosMs + cfg.visualOffsetMs.toLong())
        }

        // Authentic 512 × 384 aspect-fit osu! playfield Canvas
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cfg.interactiveMode, osuBeatmap, isPlaying, cfg.visualOffsetMs, rhythmReady) {
                    if (!cfg.interactiveMode || !isPlaying || !rhythmReady) return@pointerInput
                    detectTapGestures { tap ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val scale = minOf(w / OsuBeatmapConstants.PLAYFIELD_WIDTH, h / OsuBeatmapConstants.PLAYFIELD_HEIGHT)
                        val ox = (w - OsuBeatmapConstants.PLAYFIELD_WIDTH * scale) * 0.5f
                        val oy = (h - OsuBeatmapConstants.PLAYFIELD_HEIGHT * scale) * 0.5f
                        val px = (tap.x - ox) / scale
                        val py = (tap.y - oy) / scale
                        val now = smoothPosMs + cfg.visualOffsetMs.toLong()
                        val frame = OsuBeatmapEngine.evaluateFrameState(osuBeatmap, smoothPosMs, cfg.visualOffsetMs)
                        val hitR = frame.circleRadiusPx * 1.45f
                        val candidate = frame.visibleObjects.filter { obj ->
                            obj.timeMs !in hitObjectIds && obj.timeMs !in missedObjectIds &&
                                abs(now - obj.timeMs) <= 200f - 10f * cfg.difficultyTier.od && hypot(px - obj.x, py - obj.y) <= hitR
                        }.minByOrNull { abs(now - it.timeMs) }
                        if (candidate != null) {
                            hitObjectIds.add(candidate.timeMs)
                            // Signed timing delta against true hit time (fixes late taps judging as 300).
                            val deltaMs = abs(now - candidate.timeMs).toFloat()
                            val od = cfg.difficultyTier.od.coerceIn(0f, 10f)
                            val hw300 = 80f - 6f * od
                            val hw100 = 140f - 8f * od
                            val hw50 = 200f - 10f * od
                            val hpLevel = cfg.difficultyTier.hp
                            val (label, col) = when {
                                deltaMs <= hw300 -> {
                                    hit300++
                                    if (cfg.hpDrainEnabled) hp = (hp + 0.050f).coerceIn(0f, 1f)
                                    if (deltaMs <= hw300) playHitSound(22)
                                    "300" to if (cfg.skin == app.dazzit.player.data.DazuSkin.LUMINOUS) Color(0xFFFACC15) else Color(0xFF38BDF8)
                                }
                                deltaMs <= hw100 -> {
                                    hit100++
                                    if (cfg.hpDrainEnabled) hp = (hp + 0.020f).coerceIn(0f, 1f)
                                    if (deltaMs <= hw100) playHitSound(18)
                                    "100" to Color(0xFF4ADE80)
                                }
                                deltaMs <= hw50 -> {
                                    hit50++
                                    if (cfg.hpDrainEnabled) hp = (hp + 0.003f).coerceIn(0f, 1f)
                                    if (deltaMs <= hw50) playHitSound(14)
                                    "50" to Color(0xFFFACC15)
                                }
                                else -> {
                                    missCount++
                                    combo = 0
                                    if (cfg.hpDrainEnabled) {
                                        hp = (hp - (0.045f + hpLevel * 0.010f)).coerceIn(0f, 1f)
                                        if (hp <= 0f) hasFailedInRun = true
                                    }
                                    playMissSound()
                                    "MISS" to Color(0xFFF87171)
                                }
                            }
                            if (label != "MISS") {
                                combo++
                                if (combo > maxCombo) maxCombo = combo
                            }
                            feedbacks.add(DazuHitFeedback(label, col, candidate.x / OsuBeatmapConstants.PLAYFIELD_WIDTH, candidate.y / OsuBeatmapConstants.PLAYFIELD_HEIGHT, now))
                        } else {
                            combo = 0
                            missCount++
                            if (cfg.hpDrainEnabled) {
                                hp = (hp - (0.045f + cfg.difficultyTier.hp * 0.010f)).coerceIn(0f, 1f)
                                if (hp <= 0f) hasFailedInRun = true
                            }
                            feedbacks.add(DazuHitFeedback("MISS", Color(0xFFF87171), (px / OsuBeatmapConstants.PLAYFIELD_WIDTH).coerceIn(0f, 1f), (py / OsuBeatmapConstants.PLAYFIELD_HEIGHT).coerceIn(0f, 1f), now))
                            playMissSound()
                        }
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            val scale = minOf(w / OsuBeatmapConstants.PLAYFIELD_WIDTH, h / OsuBeatmapConstants.PLAYFIELD_HEIGHT)
            val ox = (w - OsuBeatmapConstants.PLAYFIELD_WIDTH * scale) * 0.5f
            val oy = (h - OsuBeatmapConstants.PLAYFIELD_HEIGHT * scale) * 0.5f
            fun sx(x: Float): Float = ox + x * scale
            fun sy(y: Float): Float = oy + y * scale

            val isLuminous = cfg.skin == app.dazzit.player.data.DazuSkin.LUMINOUS
            if (isLuminous) {
                drawRect(color = Color(0xFF05040A).copy(alpha = 0.72f))
            }
            val frame = OsuBeatmapEngine.evaluateFrameState(
                map = osuBeatmap,
                playbackPositionMs = smoothPosMs,
                visualOffsetMs = cfg.visualOffsetMs,
                proficiency = cfg.proficiencyPreset,
            )
            // Optional osu! hit sound tick + live Fitts's-Law judgement popups during Autoplay
            if (!cfg.interactiveMode && isPlaying) {
                val activeObj = frame.visibleObjects.firstOrNull { it.hitProgress > 0f && it.timeMs != lastAutoSoundObjMs }
                if (activeObj != null) {
                    lastAutoSoundObjMs = activeObj.timeMs
                    val prof = cfg.proficiencyPreset
                    val hMiss = (((activeObj.timeMs * 2246822519L + 1013904223L) ushr 16) and 0xFFL).toFloat() / 255f
                    val deltaMs = kotlin.math.abs(OsuBeatmapEngine.autoCursorHitTimingDeltaMs(activeObj.timeMs, prof))
                    val isAutoMiss = prof.missProb > 0f && hMiss < prof.missProb
                    val (label, col) = when {
                        isAutoMiss -> "MISS" to Color(0xFFF87171)
                        deltaMs <= 42f -> "300" to Color(0xFF38BDF8)
                        deltaMs <= 92f -> "100" to Color(0xFF4ADE80)
                        deltaMs <= 145f -> "50" to Color(0xFFFBBF24)
                        else -> "MISS" to Color(0xFFF87171)
                    }
                    if (label != "MISS") {
                        playHitSound(18)
                    } else {
                        playMissSound()
                    }
                    if (label != "300" || prof.missProb > 0f || prof.lateTimingBiasMs > 0f) {
                        feedbacks.add(
                            DazuHitFeedback(
                                label = label,
                                color = col,
                                nx = activeObj.x / OsuBeatmapConstants.PLAYFIELD_WIDTH,
                                ny = activeObj.y / OsuBeatmapConstants.PLAYFIELD_HEIGHT,
                                createdAtMs = activeObj.timeMs,
                            ),
                        )
                    }
                }
            }
            val baseR = frame.circleRadiusPx * scale
            val beatPulse = 1f + audioEnergy * 0.10f

            // Subtle playfield boundary guide so 4:3 osu! framing reads cleanly
            drawRect(
                color = Color.White.copy(alpha = 0.045f),
                topLeft = Offset(ox, oy),
                size = androidx.compose.ui.geometry.Size(
                    OsuBeatmapConstants.PLAYFIELD_WIDTH * scale,
                    OsuBeatmapConstants.PLAYFIELD_HEIGHT * scale,
                ),
                style = Stroke(width = 1.dp.toPx()),
            )

            // Hold spawning during slow/quiet intros before rhythm lock
            if (!rhythmReady) {
                val center = Offset(w * 0.5f, h * 0.5f)
                val pulseR = baseR * (1.25f + audioEnergy * 1.4f + sin(sourceMs * 0.0025f) * 0.12f)
                val accent = Color(effectiveVibe.category.accentHex)
                drawCircle(
                    color = accent.copy(alpha = 0.20f + audioEnergy * 0.28f),
                    radius = pulseR * 1.45f,
                    center = center,
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.36f + audioEnergy * 0.36f),
                    radius = pulseR,
                    center = center,
                    style = Stroke(width = 3.dp.toPx()),
                )
                return@Canvas
            }

            // Staggered osu!-style follow-point dots between consecutive objects in the same combo
            val visible = frame.visibleObjects
            for (i in 0 until visible.size - 1) {
                val a = visible[i]
                val b = visible[i + 1]
                if (a.kind != OsuObjectKind.SPINNER && b.kind != OsuObjectKind.SPINNER && b.comboNumber > 1) {
                    val startPt = if (a.kind == OsuObjectKind.SLIDER && a.repeats % 2 == 1) {
                        Offset(sx(a.endX), sy(a.endY))
                    } else {
                        Offset(sx(a.x), sy(a.y))
                    }
                    val endPt = Offset(sx(b.x), sy(b.y))
                    val dist = hypot(endPt.x - startPt.x, endPt.y - startPt.y)
                    val margin = baseR * 1.15f
                    if (dist > margin * 2.1f) {
                        val inset = (endPt - startPt) * (margin / dist)
                        drawLine(Color.White.copy(alpha = .25f * minOf(a.opacity, b.opacity)),
                            startPt + inset, endPt - inset, strokeWidth = maxOf(1f, scale))
                    }
                }
            }

            // Expanding hit burst ripples synchronized to effectiveTimeMs (skip unhit expired notes in Playable mode)
            frame.ripples.forEach { ripple ->
                if (cfg.interactiveMode) return@forEach
                val col = OsuBeatmapConstants.COMBO_COLORS[ripple.comboColorIndex % OsuBeatmapConstants.COMBO_COLORS.size]
                val a = (1f - ripple.age).coerceIn(0f, 1f)
                drawCircle(
                    color = col.copy(alpha = a * (if (isLuminous) 0.70f else 0.55f)),
                    radius = baseR * (1.0f + ripple.age * 1.15f),
                    center = Offset(sx(ripple.x), sy(ripple.y)),
                    style = Stroke(width = (3.5f - ripple.age * 2f).coerceAtLeast(1f).dp.toPx()),
                )
            }

            // Render back-to-front so earliest hit object always draws on top
            comboNumberPaint.textSize = (baseR * 0.92f).coerceIn(14f, 44f)
            visible.asReversed().forEach { obj ->
                val comboCol = OsuBeatmapConstants.COMBO_COLORS[obj.comboColorIndex % OsuBeatmapConstants.COMBO_COLORS.size]
                val alpha = obj.opacity.coerceIn(0f, 1f)
                if (alpha <= 0.01f) return@forEach

                when (obj.kind) {
                    OsuObjectKind.SPINNER -> {
                        val center = Offset(sx(256f), sy(192f))
                        val outerR = (minOf(OsuBeatmapConstants.PLAYFIELD_WIDTH, OsuBeatmapConstants.PLAYFIELD_HEIGHT) * 0.36f * scale * (1f - obj.hitProgress * 0.62f)).coerceAtLeast(baseR)
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(comboCol.copy(alpha = 0.24f * alpha), Color.Transparent),
                                center = center,
                                radius = outerR,
                            ),
                            radius = outerR,
                            center = center,
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.85f * alpha),
                            radius = outerR,
                            center = center,
                            style = Stroke(3.dp.toPx()),
                        )
                        val spinRad = obj.hitProgress * obj.hitProgress * (3f - 2f * obj.hitProgress) * 6f * PI.toFloat()
                        for (s in 0 until 6) {
                            val ang = spinRad + s * (PI.toFloat() / 3f)
                            drawLine(
                                color = comboCol.copy(alpha = 0.9f * alpha),
                                start = center,
                                end = Offset(center.x + cos(ang) * outerR * 0.88f, center.y + sin(ang) * outerR * 0.88f),
                                strokeWidth = 2.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        drawCircle(Color.White.copy(alpha = alpha), radius = 9.dp.toPx(), center = center)
                    }

                    OsuObjectKind.SLIDER -> {
                        if (obj.sliderPoints.size >= 2) {
                            val path = Path().apply {
                                val p0 = obj.sliderPoints[0]
                                moveTo(sx(p0.x), sy(p0.y))
                                for (k in 1 until obj.sliderPoints.size) {
                                    val pk = obj.sliderPoints[k]
                                    lineTo(sx(pk.x), sy(pk.y))
                                }
                            }
                            drawPath(
                                path = path,
                                color = Color.White.copy(alpha = 0.86f * alpha),
                                style = Stroke(width = baseR * 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                            drawPath(
                                path = path,
                                color = Color(0xFF0A0F18).copy(alpha = 0.84f * alpha),
                                style = Stroke(width = baseR * 1.76f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                            drawPath(
                                path = path,
                                color = comboCol.copy(alpha = 0.20f * alpha),
                                style = Stroke(width = baseR * 1.66f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                        // Reverse arrow chevron at slider tail for repeat sliders
                        if (obj.showReverseEnd && obj.sliderPoints.size >= 2) {
                            val tail = obj.sliderPoints.last()
                            val prevPt = obj.sliderPoints[obj.sliderPoints.lastIndex - 1]
                            val ang = kotlin.math.atan2(prevPt.y - tail.y, prevPt.x - tail.x)
                            val cx = sx(tail.x)
                            val cy = sy(tail.y)
                            val arrowLen = baseR * 0.42f
                            drawLine(
                                color = Color.White.copy(alpha = 0.68f * alpha),
                                start = Offset(cx + cos(ang + 2.4f) * arrowLen, cy + sin(ang + 2.4f) * arrowLen),
                                end = Offset(cx + cos(ang) * arrowLen * 0.55f, cy + sin(ang) * arrowLen * 0.55f),
                                strokeWidth = 2.6.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                            drawLine(
                                color = Color.White.copy(alpha = 0.68f * alpha),
                                start = Offset(cx + cos(ang - 2.4f) * arrowLen, cy + sin(ang - 2.4f) * arrowLen),
                                end = Offset(cx + cos(ang) * arrowLen * 0.55f, cy + sin(ang) * arrowLen * 0.55f),
                                strokeWidth = 2.6.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        // Slider head circle + number + approach ring
                        val startPt = Offset(sx(obj.x), sy(obj.y))
                        drawCircle(
                            color = if (isLuminous) Color(0xFF06050D).copy(alpha = 0.88f * alpha) else comboCol.copy(alpha = 0.48f * alpha),
                            radius = baseR * beatPulse,
                            center = startPt,
                        )
                        if (isLuminous) {
                            drawCircle(comboCol.copy(alpha = 0.42f * alpha), radius = baseR * beatPulse + 3.dp.toPx(), center = startPt, style = Stroke(4.dp.toPx()))
                        }
                        drawCircle(
                            color = if (isLuminous) Color.White.copy(alpha = 0.96f * alpha) else Color.White.copy(alpha = alpha),
                            radius = baseR * beatPulse,
                            center = startPt,
                            style = Stroke(if (isLuminous) 2.0.dp.toPx() else 2.6.dp.toPx()),
                        )
                        drawIntoCanvas { canvas ->
                            comboNumberPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
                            val baseline = startPt.y - (comboNumberPaint.descent() + comboNumberPaint.ascent()) * 0.5f
                            canvas.nativeCanvas.drawText(obj.comboNumber.toString(), startPt.x, baseline, comboNumberPaint)
                        }
                        if (obj.approachProgress > 0.01f && !obj.sliderActive) {
                            drawCircle(
                                color = comboCol.copy(alpha = 0.68f * alpha),
                                radius = baseR * (1f + obj.approachProgress * 3.0f),
                                center = startPt,
                                style = Stroke(2.4.dp.toPx()),
                            )
                        }
                        // Slider ball + expanded translucent follow circle while active
                        obj.sliderBall?.let { ball ->
                            val bPt = Offset(sx(ball.x), sy(ball.y))
                            drawCircle(comboCol.copy(alpha = 0.20f * alpha), radius = baseR * 2.4f, center = bPt)
                            drawCircle(Color.White.copy(alpha = 0.56f * alpha), radius = baseR * 2.4f, center = bPt, style = Stroke(2.dp.toPx()))
                            drawCircle(Color.White.copy(alpha = alpha), radius = baseR * 0.85f, center = bPt, style = Stroke(3.dp.toPx()))
                        }
                    }

                    OsuObjectKind.CIRCLE -> {
                        val pt = Offset(sx(obj.x), sy(obj.y))
                        val alreadyHit = obj.timeMs in hitObjectIds
                        val isMissedUnHit = cfg.interactiveMode && !alreadyHit && obj.hitProgress > 0f
                        val drawAlpha = if (isMissedUnHit) (alpha * (1f - obj.hitProgress * 1.9f)).coerceIn(0f, 1f) else alpha
                        if (drawAlpha <= 0.01f) return@forEach
                        val r = when {
                            isMissedUnHit -> baseR * (1.0f - obj.hitProgress * 0.22f).coerceAtLeast(0.7f)
                            alreadyHit || obj.hitProgress > 0f -> baseR * (1.0f + obj.hitProgress * 0.24f)
                            else -> baseR * beatPulse
                        }
                        val rimCol = if (isMissedUnHit) Color(0xFF94A3B8) else comboCol
                        if (isLuminous) {
                            drawCircle(Color(0xFF06050D).copy(alpha = 0.88f * drawAlpha), radius = r, center = pt)
                            drawCircle(rimCol.copy(alpha = 0.45f * drawAlpha), radius = r + 3.dp.toPx(), center = pt, style = Stroke(4.5.dp.toPx()))
                            drawCircle(if (isMissedUnHit) rimCol.copy(alpha = drawAlpha) else Color.White.copy(alpha = 0.96f * drawAlpha), radius = r, center = pt, style = Stroke(2.0.dp.toPx()))
                        } else {
                            drawCircle(rimCol.copy(alpha = 0.48f * drawAlpha), radius = r, center = pt)
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(Color.White.copy(alpha = 0.34f * drawAlpha), Color.Transparent),
                                    center = Offset(pt.x - r * 0.25f, pt.y - r * 0.25f),
                                    radius = r,
                                ),
                                radius = r,
                                center = pt,
                            )
                            drawCircle(if (isMissedUnHit) rimCol.copy(alpha = drawAlpha) else Color.White.copy(alpha = drawAlpha), radius = r, center = pt, style = Stroke(2.8.dp.toPx()))
                        }
                        drawIntoCanvas { canvas ->
                            comboNumberPaint.alpha = (drawAlpha * 255).toInt().coerceIn(0, 255)
                            val baseline = pt.y - (comboNumberPaint.descent() + comboNumberPaint.ascent()) * 0.5f
                            canvas.nativeCanvas.drawText(obj.comboNumber.toString(), pt.x, baseline, comboNumberPaint)
                        }
                        if (obj.approachProgress > 0.01f && !alreadyHit && !isMissedUnHit) {
                            drawCircle(
                                color = rimCol.copy(alpha = 0.68f * drawAlpha),
                                radius = baseR * (1f + obj.approachProgress * 3.0f),
                                center = pt,
                                style = Stroke(if (isLuminous) 1.8.dp.toPx() else 2.4.dp.toPx()),
                            )
                        }
                    }
                }
            }

            // Hide auto-cursor and its trail completely when Playable mode is active.
            if (!cfg.interactiveMode) {
                if (cfg.showCursorTrail && frame.cursorTrail.size >= 2) {
                    val trail = frame.cursorTrail
                    val trailColor = visible.firstOrNull()?.let { OsuBeatmapConstants.COMBO_COLORS[it.comboColorIndex % 4] } ?: Color.White
                    for (i in 1 until trail.size) {
                        val prev = trail[i - 1]
                        val curr = trail[i]
                        val frac = i.toFloat() / trail.size.toFloat()
                        drawLine(
                            color = trailColor.copy(alpha = frac * frac * .72f),
                            start = Offset(sx(prev.x), sy(prev.y)),
                            end = Offset(sx(curr.x), sy(curr.y)),
                            strokeWidth = baseR * (.06f + frac * .32f),
                            cap = StrokeCap.Round,
                        )
                    }
                }
                val cPt = Offset(sx(frame.cursorX), sy(frame.cursorY))
                val cursorTint = if (isLuminous) Color(0xFF34D399) else Color(0xFFFF66AB)
                drawCircle(cursorTint.copy(alpha = if (isLuminous) 0.42f else 0.28f), radius = baseR * .54f, center = cPt)
                drawCircle(Color.White, radius = baseR * .23f, center = cPt)
                drawCircle(cursorTint, radius = baseR * .32f, center = cPt, style = Stroke(baseR * .06f))
            }

            // Interactive hit feedback ripples + crisp judgement text (300 / 100 / 50 / MISS)
            val nowEff = smoothPosMs + cfg.visualOffsetMs.toLong()
            judgementPaint.textSize = (baseR * 0.58f).coerceIn(14f, 30f)
            feedbacks.forEach { fb ->
                val isMiss = fb.label == "MISS"
                val age = ((nowEff - fb.createdAtMs) / (if (isMiss) 560f else 520f)).coerceIn(0f, 1f)
                val basePt = Offset(
                    sx(fb.nx * OsuBeatmapConstants.PLAYFIELD_WIDTH),
                    sy(fb.ny * OsuBeatmapConstants.PLAYFIELD_HEIGHT),
                )
                if (isMiss) {
                    val dropY = age * age * 26.dp.toPx()
                    val tilt = sin(age * PI.toFloat() * 3f) * (1f - age) * 4.dp.toPx()
                    val pt = Offset(basePt.x + tilt, basePt.y + dropY)
                    val xHalf = baseR * (0.48f + (1f - age) * 0.16f)
                    val alpha = (1f - age).coerceIn(0f, 1f)
                    val strokeW = 4.2.dp.toPx()
                    drawLine(
                        color = fb.color.copy(alpha = alpha),
                        start = Offset(pt.x - xHalf, pt.y - xHalf),
                        end = Offset(pt.x + xHalf, pt.y + xHalf),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = fb.color.copy(alpha = alpha),
                        start = Offset(pt.x + xHalf, pt.y - xHalf),
                        end = Offset(pt.x - xHalf, pt.y + xHalf),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round,
                    )
                } else {
                    val pt = Offset(basePt.x, basePt.y - age * 22.dp.toPx())
                    // Punchy double hit-burst rings
                    drawCircle(
                        color = fb.color.copy(alpha = (1f - age) * 0.82f),
                        radius = baseR * (0.72f + age * 0.92f),
                        center = pt,
                        style = Stroke(2.6.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = (1f - age) * (1f - age) * 0.55f),
                        radius = baseR * (0.55f + age * 1.25f),
                        center = pt,
                        style = Stroke(1.4.dp.toPx()),
                    )
                    drawIntoCanvas { canvas ->
                        val argb = android.graphics.Color.argb(
                            ((1f - age) * 255f).toInt().coerceIn(0, 255),
                            (fb.color.red * 255f).toInt(),
                            (fb.color.green * 255f).toInt(),
                            (fb.color.blue * 255f).toInt(),
                        )
                        judgementPaint.color = argb
                        canvas.nativeCanvas.drawText(fb.label, pt.x, pt.y + judgementPaint.textSize * 0.35f, judgementPaint)
                    }
                }
            }
        }

        // osu! Health (HP Drain) bar — visual only, never interrupts audio playback
        if (cfg.interactiveMode && cfg.hpDrainEnabled) {
            val hpColor = when {
                hp > 0.55f -> Color(0xFF4ADE80)
                hp > 0.25f -> Color(0xFFFACC15)
                else -> Color(0xFFF87171)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(0.56f)
                    .statusBarsPadding()
                    .padding(top = 10.dp)
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(hp.coerceIn(0f, 1f))
                        .fillMaxSize()
                        .background(hpColor),
                )
            }
            if (hp <= 0f || hasFailedInRun) {
                if (cfg.failEnabled && hp <= 0f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF0A0A12).copy(alpha = 0.88f))
                            .border(1.5.dp, Color(0xFFF87171), RoundedCornerShape(18.dp))
                            .clickable {
                                hp = 1.0f
                                combo = 0
                                missCount = 0
                                hasFailedInRun = false
                            }
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = "FAILED — Tap to Retry",
                            color = Color(0xFFF87171),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 24.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFFDC2626).copy(alpha = 0.80f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = if (hp <= 0f) "HP 0% • NO FAIL" else "NO FAIL",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        // Live Playable Score HUD (records hits, misses, combo, and accuracy)
        if (cfg.interactiveMode && cfg.showComboHud) {
            val total = hit300 + hit100 + hit50 + missCount
            val acc = if (total == 0) 100.0 else ((hit300 * 300.0 + hit100 * 100.0 + hit50 * 50.0) / (total * 300.0)) * 100.0
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${combo}x", color = Color.White, style = MaterialTheme.typography.labelLarge)
                Text("${String.format(java.util.Locale.US, "%.1f", acc)}%", color = Color(0xFF38BDF8), style = MaterialTheme.typography.labelLarge)
                Text("300:$hit300", color = Color(0xFF38BDF8), style = MaterialTheme.typography.labelSmall)
                Text("100:$hit100", color = Color(0xFF4ADE80), style = MaterialTheme.typography.labelSmall)
                Text("50:$hit50", color = Color(0xFFFACC15), style = MaterialTheme.typography.labelSmall)
                Text("Miss:$missCount", color = Color(0xFFF87171), style = MaterialTheme.typography.labelSmall)
            }
        }

    }
}
