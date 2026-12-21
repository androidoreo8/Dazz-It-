package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
    modifier: Modifier = Modifier,
) {
    val shouldBlur = !autoBlurOnSongStart || isSongStarted
    val animatedBlur by animateDpAsState(
        targetValue = if (shouldBlur) blurStrengthDp.dp else 0.dp,
        animationSpec = tween(durationMillis = 750),
        label = "visualizerArtBlur",
    )
    val animatedDim by animateFloatAsState(
        targetValue = if (shouldBlur) dimAlpha else (dimAlpha * 0.25f).coerceAtMost(0.18f),
        animationSpec = tween(durationMillis = 750),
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
    sharedVisibilityScope: AnimatedVisibilityScope? = null,
    onSheetDragDelta: ((Float) -> Unit)? = null,
    onSheetDragEnd: ((Float) -> Unit)? = null,
    onSheetDragCancel: (() -> Unit)? = null,
) {
    val cfg: DazuVisualizerConfig = uiState.settings.dazuVisualizerConfig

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
    ) { track, _, _ ->
        DazuPlayfieldStage(
            track = track,
            positionMs = uiState.positionMs,
            durationMs = uiState.durationMs.coerceAtLeast(track?.durationMs ?: 180_000L),
            isPlaying = uiState.isPlaying,
            cfg = cfg,
            onToggleInteractive = { onToggleInteractiveMode(!cfg.interactiveMode) },
        )
    }
}

@Composable
private fun DazuPlayfieldStage(
    track: LibraryTrack?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    cfg: DazuVisualizerConfig,
    onToggleInteractive: () -> Unit,
) {
    val baseVibe = remember(track?.id, track?.title, track?.artist, track?.album, durationMs) {
        SongVibeEngine.analyzeTrack(
            title = track?.title.orEmpty(),
            artist = track?.artist.orEmpty(),
            album = track?.album.orEmpty(),
            durationMs = durationMs,
        )
    }
    val beatmap = remember(track?.id, durationMs, cfg.beatDensity, baseVibe.category) {
        val seed = (track?.id ?: "dazu").hashCode()
        DazuBeatmapGenerator.generate(
            seed = seed,
            durationMs = durationMs.coerceIn(0L, 1_800_000L) * 2,
            density = cfg.beatDensity,
            vibeProfile = baseVibe,
        )
    }

    // Smooth 60/120fps local playback clock interpolated between MediaPlayer ticks
    val grid = remember(track?.id) { RhythmGrid(positionMs, initialBpm = baseVibe.bpmEstimate) }
    var sourceMs by remember(track?.id) { mutableLongStateOf(positionMs) }
    var smoothPosMs by remember(track?.id) { mutableLongStateOf(positionMs) }
    var audioEnergy by remember { mutableFloatStateOf(0f) }
    var liveBpm by remember(track?.id) { mutableFloatStateOf(baseVibe.bpmEstimate) }
    var liveConfidence by remember(track?.id) { mutableFloatStateOf(0f) }
    var songStarted by remember(track?.id) { mutableStateOf(false) }
    var rhythmReady by remember(track?.id) { mutableStateOf(positionMs >= baseVibe.introHoldMs + 1000L) }

    // Interactive scoring state
    var combo by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    var hitCount by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    var totalJudged by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(0) }
    val hitObjectIds = remember(track?.id, cfg.interactiveMode) { mutableSetOf<Int>() }
    val feedbacks = remember(track?.id) { mutableStateListOf<DazuHitFeedback>() }
    val cursorTrail = remember(track?.id) { mutableStateListOf<Offset>() }

    LaunchedEffect(positionMs, isPlaying, track?.id) {
        if (abs(positionMs - sourceMs) > 350L) {
            sourceMs = positionMs
            grid.setPriorBpm(baseVibe.bpmEstimate)
            smoothPosMs = grid.seek(positionMs)
            cursorTrail.clear()
            feedbacks.clear()
            hitObjectIds.clear()
            combo = 0
            hitCount = 0
            totalJudged = 0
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

    LaunchedEffect(isPlaying, track?.id) {
        if (!isPlaying) return@LaunchedEffect
        val clock = VisualizerClock()
        while (true) {
            withFrameNanos { ns ->
                sourceMs += clock.advance(ns)
                val liveRms = LiveAudioTelemetryBus.currentRmsLevel()
                smoothPosMs = grid.advance(sourceMs, liveRms)

                audioEnergy = audioEnergy * 0.82f + liveRms * 0.18f
                liveBpm = grid.currentBpm
                liveConfidence = grid.onsetConfidence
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
                // Prune expired hit feedbacks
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

    val approachSpeed = (cfg.approachSpeed * effectiveVibe.approachSpeedScale).coerceIn(0.48f, 1.85f)
    val approachWindowMs = (710f / approachSpeed).toLong().coerceIn(420L, 1650L)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(22.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
            .testTag("dazu_osu_stage"),
    ) {
        VisualizerAlbumArtBackdrop(
            track = track,
            isSongStarted = songStarted,
            autoBlurOnSongStart = cfg.autoBlurOnSongStart,
            blurStrengthDp = cfg.blurStrengthDp,
            blurEffect = cfg.blurEffect,
            dimAlpha = cfg.backgroundDimAlpha,
        )

        // Playfield Canvas (zero per-frame allocations inside loop)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cfg.interactiveMode, beatmap, isPlaying, cfg.circleScale, rhythmReady) {
                    if (!cfg.interactiveMode || !isPlaying || !rhythmReady) return@pointerInput
                    detectTapGestures { tap ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val now = smoothPosMs
                        val hitR = (minOf(w, h) * 0.088f * cfg.circleScale).coerceIn(20.dp.toPx(), 46.dp.toPx())
                        val candidate = beatmap.subList(
                            beatmap.firstAt(now - 240L) { it.hitTimeMs },
                            beatmap.firstAt(now + 241L) { it.hitTimeMs }
                        ).filter { obj ->
                            obj.id !in hitObjectIds && hypot(tap.x - obj.nx * w, tap.y - obj.ny * h) <= hitR * 1.45f
                        }.minByOrNull { abs(it.hitTimeMs - now) }
                        if (candidate != null) {
                            hitObjectIds.add(candidate.id)
                            val delta = abs(candidate.hitTimeMs - now)
                            val (label, col) = when {
                                delta <= 75L -> "300" to Color(0xFF38BDF8)
                                delta <= 145L -> "100" to Color(0xFF4ADE80)
                                else -> "50" to Color(0xFFFACC15)
                            }
                            combo++
                            hitCount++
                            totalJudged++
                            feedbacks.add(DazuHitFeedback(label, col, candidate.nx, candidate.ny, now))
                        } else {
                            combo = 0
                            totalJudged++
                            feedbacks.add(DazuHitFeedback("MISS", Color(0xFFF87171), tap.x / w, tap.y / h, now))
                        }
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            val now = smoothPosMs
            val baseR = (minOf(w, h) * 0.088f * cfg.circleScale).coerceIn(20.dp.toPx(), 46.dp.toPx())
            val beatPulse = 1f + audioEnergy * 0.12f

            // During slow or quiet intros before rhythm lock, hold note spawning and breathe calmly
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
                    color = accent.copy(alpha = 0.34f + audioEnergy * 0.36f),
                    radius = pulseR,
                    center = center,
                    style = Stroke(width = 3.dp.toPx()),
                )
                return@Canvas
            }

            // Find active objects in visible time window
            val first = beatmap.firstAt(now - 220L) { it.endTimeMs }
            val end = beatmap.firstAt(now + approachWindowMs + 1L) { it.hitTimeMs }
            val visible = beatmap.subList(first, end)

            // Draw follow-point dotted lines between consecutive visible objects
            for (i in 0 until visible.size - 1) {
                val a = visible[i]
                val b = visible[i + 1]
                if (a.kind != DazuObjectKind.SPINNER && b.kind != DazuObjectKind.SPINNER && b.comboNumber > 1) {
                    val startPt = if (a.kind == DazuObjectKind.SLIDER && !a.reverseSlider) {
                        Offset(a.endNx * w, a.endNy * h)
                    } else {
                        Offset(a.nx * w, a.ny * h)
                    }
                    val endPt = Offset(b.nx * w, b.ny * h)
                    drawLine(
                        color = Color.White.copy(alpha = 0.24f),
                        start = startPt,
                        end = endPt,
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 14f)),
                    )
                }
            }

            // Draw back-to-front so earliest object is always on top
            visible.asReversed().forEach { obj ->
                val comboCol = DazuBeatmapGenerator.COMBO_PALETTE[obj.comboColorIndex % DazuBeatmapGenerator.COMBO_PALETTE.size]
                val timeToHit = obj.hitTimeMs - now
                val approachFrac = (timeToHit.toFloat() / approachWindowMs.toFloat()).coerceIn(0f, 1f)
                val fadeIn = ((1f - approachFrac) * 2.2f).coerceIn(0f, 1f)
                val postHitAlpha = if (now > obj.endTimeMs) {
                    (1f - (now - obj.endTimeMs) / 220f).coerceIn(0f, 1f)
                } else 1f
                val alpha = (fadeIn * postHitAlpha).coerceIn(0f, 1f)
                if (alpha <= 0.01f) return@forEach

                when (obj.kind) {
                    DazuObjectKind.SPINNER -> {
                        val center = Offset(w * 0.5f, h * 0.5f)
                        val frac = ((now - obj.hitTimeMs).toFloat() / (obj.endTimeMs - obj.hitTimeMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
                        val outerR = (minOf(w, h) * 0.36f * (1f - frac * 0.65f)).coerceAtLeast(baseR)
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(comboCol.copy(alpha = 0.22f * alpha), Color.Transparent),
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
                        // Spinning spokes
                        val spinRad = frac * frac * (3f - 2f * frac) * 4f * PI.toFloat()
                        for (s in 0 until 6) {
                            val a = spinRad + s * (PI.toFloat() / 3f)
                            drawLine(
                                color = comboCol.copy(alpha = 0.9f * alpha),
                                start = center,
                                end = Offset(center.x + cos(a) * outerR * 0.88f, center.y + sin(a) * outerR * 0.88f),
                                strokeWidth = 2.5.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                        drawCircle(Color.White.copy(alpha = alpha), radius = 10.dp.toPx(), center = center)
                    }

                    DazuObjectKind.SLIDER -> {
                        val path = Path().apply {
                            moveTo(obj.nx * w, obj.ny * h)
                            quadraticTo(obj.ctrlNx * w, obj.ctrlNy * h, obj.endNx * w, obj.endNy * h)
                        }
                        // Outer white slider border + translucent combo body
                        drawPath(
                            path = path,
                            color = Color.White.copy(alpha = 0.85f * alpha),
                            style = Stroke(width = baseR * 2.0f, cap = StrokeCap.Round),
                        )
                        drawPath(
                            path = path,
                            color = Color(0xFF0A0F18).copy(alpha = 0.82f * alpha),
                            style = Stroke(width = baseR * 1.78f, cap = StrokeCap.Round),
                        )
                        drawPath(
                            path = path,
                            color = comboCol.copy(alpha = 0.34f * alpha),
                            style = Stroke(width = baseR * 1.70f, cap = StrokeCap.Round),
                        )
                        // Reverse arrow indicator at slider end
                        if (obj.reverseSlider) {
                            val endPt = Offset(obj.endNx * w, obj.endNy * h)
                            drawCircle(Color.White.copy(alpha = 0.88f * alpha), radius = baseR * 0.34f, center = endPt, style = Stroke(2.dp.toPx()))
                        }
                        // Start hit circle + approach ring
                        val startPt = Offset(obj.nx * w, obj.ny * h)
                        drawCircle(comboCol.copy(alpha = 0.78f * alpha), radius = baseR * beatPulse, center = startPt)
                        drawCircle(Color.White.copy(alpha = alpha), radius = baseR * beatPulse, center = startPt, style = Stroke(2.8.dp.toPx()))
                        if (timeToHit > 0L) {
                            val approachR = baseR * (1f + approachFrac * 1.9f)
                            drawCircle(comboCol.copy(alpha = 0.9f * alpha), radius = approachR, center = startPt, style = Stroke(2.5.dp.toPx()))
                        }
                        // Moving slider ball while active
                        if (now in obj.hitTimeMs..obj.endTimeMs) {
                            val tFrac = (now - obj.hitTimeMs).toFloat() / (obj.endTimeMs - obj.hitTimeMs).coerceAtLeast(1L)
                            val (bx, by) = DazuBeatmapGenerator.evalSliderPoint(obj, tFrac)
                            val ballPt = Offset(bx * w, by * h)
                            drawCircle(comboCol.copy(alpha = 0.35f), radius = baseR * 1.38f, center = ballPt)
                            drawCircle(Color.White, radius = baseR * 0.85f, center = ballPt, style = Stroke(3.dp.toPx()))
                        }
                    }

                    DazuObjectKind.CIRCLE -> {
                        val pt = Offset(obj.nx * w, obj.ny * h)
                        val alreadyHit = obj.id in hitObjectIds
                        val hitBurst = if (alreadyHit || now >= obj.hitTimeMs) 1.24f else beatPulse
                        drawCircle(comboCol.copy(alpha = 0.76f * alpha), radius = baseR * hitBurst, center = pt)
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(Color.White.copy(alpha = 0.35f * alpha), Color.Transparent),
                                center = Offset(pt.x - baseR * 0.25f, pt.y - baseR * 0.25f),
                                radius = baseR,
                            ),
                            radius = baseR * hitBurst,
                            center = pt,
                        )
                        drawCircle(Color.White.copy(alpha = alpha), radius = baseR * hitBurst, center = pt, style = Stroke(3.dp.toPx()))
                        // Shrinking approach circle
                        if (timeToHit > 0L && !alreadyHit) {
                            val approachR = baseR * (1f + approachFrac * 2.1f)
                            drawCircle(
                                color = comboCol.copy(alpha = 0.92f * alpha),
                                radius = approachR,
                                center = pt,
                                style = Stroke(2.6.dp.toPx()),
                            )
                        }
                        // Inner pip representing combo beat anchor
                        drawCircle(
                            color = Color.White.copy(alpha = 0.90f * alpha),
                            radius = (baseR * 0.22f).coerceAtLeast(4.dp.toPx()),
                            center = pt,
                        )
                    }
                }
            }

            // Auto-cursor following active/next object with glowing trail (when not in Interactive Mode)
            if (!cfg.interactiveMode && cfg.showCursorTrail && beatmap.isNotEmpty()) {
                val after = beatmap.firstAt(now + 1L) { it.hitTimeMs }
                val prev = beatmap.getOrNull(after - 1)
                val next = beatmap.getOrNull(after)
                val active = prev?.takeIf { now <= it.endTimeMs }
                val cursorPt = when {
                    active != null && active.kind == DazuObjectKind.SLIDER -> {
                        val frac = (now - active.hitTimeMs).toFloat() / (active.endTimeMs - active.hitTimeMs).coerceAtLeast(1L)
                        val (bx, by) = DazuBeatmapGenerator.evalSliderPoint(active, frac)
                        Offset(bx * w, by * h)
                    }
                    active != null && active.kind == DazuObjectKind.SPINNER -> {
                        val u = (now - active.hitTimeMs).toFloat() / (active.endTimeMs - active.hitTimeMs)
                        val ang = u * u * (3f - 2f * u) * 4f * PI.toFloat()
                        val radius = sin(u * PI.toFloat()) * minOf(w, h) * .14f
                        Offset(w * .5f + cos(ang) * radius, h * .5f + sin(ang) * radius)
                    }
                    active != null -> Offset(active.nx * w, active.ny * h)
                    prev != null && next != null -> {
                        val span = (next.hitTimeMs - prev.endTimeMs).coerceAtLeast(1L)
                        val frac = ((now - prev.endTimeMs).toFloat() / span).coerceIn(0f, 1f)
                        val smooth = frac * frac * (3f - 2f * frac)
                        val px = if (prev.kind == DazuObjectKind.SLIDER && !prev.reverseSlider) prev.endNx else prev.nx
                        val py = if (prev.kind == DazuObjectKind.SLIDER && !prev.reverseSlider) prev.endNy else prev.ny
                        Offset((px + (next.nx - px) * smooth) * w, (py + (next.ny - py) * smooth) * h)
                    }
                    next != null -> Offset(next.nx * w, next.ny * h)
                    else -> Offset(w * 0.5f, h * 0.5f)
                }
                if (cursorTrail.isEmpty() || hypot(cursorTrail.last().x - cursorPt.x, cursorTrail.last().y - cursorPt.y) > 2f) {
                    cursorTrail.add(cursorPt)
                    if (cursorTrail.size > 16) cursorTrail.removeAt(0)
                }
                cursorTrail.forEachIndexed { idx, pt ->
                    val frac = (idx + 1f) / cursorTrail.size.coerceAtLeast(1)
                    drawCircle(
                        color = Color(0xFFFF66AB).copy(alpha = frac * 0.42f),
                        radius = (5.dp.toPx() + frac * 7.dp.toPx()),
                        center = pt,
                    )
                }
                drawCircle(Color.White, radius = 9.dp.toPx(), center = cursorPt)
                drawCircle(Color(0xFFFF66AB), radius = 12.dp.toPx(), center = cursorPt, style = Stroke(2.5.dp.toPx()))
            }

            // Interactive hit feedback ripples
            feedbacks.forEach { fb ->
                val age = ((now - fb.createdAtMs) / 520f).coerceIn(0f, 1f)
                val pt = Offset(fb.nx * w, fb.ny * h - age * 22.dp.toPx())
                drawCircle(
                    color = fb.color.copy(alpha = (1f - age) * 0.85f),
                    radius = baseR * (0.75f + age * 0.9f),
                    center = pt,
                    style = Stroke(2.5.dp.toPx()),
                )
            }
        }

        // Top-left interactive toggle & live HUD
        if (cfg.showComboHud) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onToggleInteractive)
                        .testTag("dazu_interactive_chip"),
                    shape = RoundedCornerShape(999.dp),
                    color = if (cfg.interactiveMode) Color(0xFFFF66AB).copy(alpha = 0.88f) else Color.Black.copy(alpha = 0.56f),
                ) {
                    Text(
                        text = if (cfg.interactiveMode) "dazu! PLAY" else "dazu! AUTO",
                        style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                if (cfg.interactiveMode) {
                    val acc = if (totalJudged == 0) 100 else ((hitCount * 100) / totalJudged)
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.56f),
                    ) {
                        Text(
                            text = "${combo}x · $acc%",
                            style = MonoSmStyle,
                            color = Color(0xFF38BDF8),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            // Subtle vibe & BPM descriptor pill
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .testTag("dazu_vibe_pill"),
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.54f),
            ) {
                Text(
                    text = if (!rhythmReady && isPlaying) {
                        "${effectiveVibe.category.label} · Intro"
                    } else {
                        SongVibeEngine.compactLabel(effectiveVibe)
                    },
                    style = MonoSmStyle,
                    color = Color(effectiveVibe.category.accentHex),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}
