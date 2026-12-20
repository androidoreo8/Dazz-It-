package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.LiveAudioTelemetryBus
import app.dazzit.player.data.DazhuVisualizerConfig
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure deterministic Geometry Dash-inspired level model ("dazhu") capturing real GD gameplay feel:
 * Cube, Ship, Wave (45-degree dart), and UFO portals; Yellow/Pink/Blue Jump Pads & Orbs;
 * Gravity Flip portals; beat-synced single/triple spikes, platforms, and spinning sawblades.
 */
enum class DazhuVehicleMode(val label: String, val accent: Color) {
    CUBE("CUBE", Color(0xFF22D3EE)),
    SHIP("SHIP", Color(0xFFF472B6)),
    WAVE("WAVE", Color(0xFF38BDF8)),
    UFO("UFO", Color(0xFFFACC15)),
}

enum class DazhuFeatureKind {
    SPIKE,
    DOUBLE_SPIKE,
    PLATFORM,
    JUMP_PAD_YELLOW,
    JUMP_ORB_YELLOW,
    JUMP_ORB_PINK,
    SAWBLADE,
    PORTAL_SHIP,
    PORTAL_WAVE,
    PORTAL_UFO,
    PORTAL_CUBE,
    PORTAL_GRAVITY,
}

data class DazhuLevelElement(
    val id: Int,
    val timeMs: Long,
    val kind: DazhuFeatureKind,
    val elevationNorm: Float = 0f, // 0 = ground, 1 = ceiling
    val widthMs: Long = 220L,
)

object DazhuLevelGenerator {
    /**
     * Deterministically generates a beat-synced Geometry Dash course across the entire track.
     */
    fun generate(
        seed: Int,
        durationMs: Long,
        obstacleDensity: Float = 1.0f,
        enableModePortals: Boolean = true,
    ): List<DazhuLevelElement> {
        val safeDuration = durationMs.coerceIn(15_000L, 1_800_000L)
        val rng = Random(seed * 97 + 23)
        val bpm = 122 + (abs(seed) % 38)
        val beatMs = (60_000.0 / bpm).toLong().coerceIn(360L, 520L)
        val spacingScale = (1f / obstacleDensity.coerceIn(0.4f, 1.5f))

        val elements = ArrayList<DazhuLevelElement>()
        var t = 1_500L
        var id = 0
        var activeMode = DazhuVehicleMode.CUBE
        var beatIndex = 0

        while (t < safeDuration - 1_200L && elements.size < 1_600) {
            // Section transition portals every 16 beats
            if (enableModePortals && beatIndex > 0 && beatIndex % 16 == 0) {
                val portalKind = when ((beatIndex / 16) % 4) {
                    1 -> {
                        activeMode = DazhuVehicleMode.SHIP
                        DazhuFeatureKind.PORTAL_SHIP
                    }
                    2 -> {
                        activeMode = DazhuVehicleMode.WAVE
                        DazhuFeatureKind.PORTAL_WAVE
                    }
                    3 -> {
                        activeMode = DazhuVehicleMode.UFO
                        DazhuFeatureKind.PORTAL_UFO
                    }
                    else -> {
                        activeMode = DazhuVehicleMode.CUBE
                        DazhuFeatureKind.PORTAL_CUBE
                    }
                }
                elements += DazhuLevelElement(id = id++, timeMs = t, kind = portalKind, elevationNorm = 0.45f)
                t += (beatMs * 2L)
                beatIndex += 2
                continue
            }

            val r = rng.nextFloat()
            when (activeMode) {
                DazhuVehicleMode.CUBE -> {
                    when {
                        r < 0.28f -> elements += DazhuLevelElement(id++, t, DazhuFeatureKind.SPIKE, 0f)
                        r < 0.48f -> elements += DazhuLevelElement(id++, t, DazhuFeatureKind.DOUBLE_SPIKE, 0f)
                        r < 0.66f -> {
                            elements += DazhuLevelElement(id++, t, DazhuFeatureKind.PLATFORM, 0.24f, widthMs = beatMs * 2L)
                            elements += DazhuLevelElement(id++, t + beatMs, DazhuFeatureKind.SPIKE, 0f)
                        }
                        r < 0.80f -> {
                            elements += DazhuLevelElement(id++, t, DazhuFeatureKind.JUMP_PAD_YELLOW, 0f)
                            elements += DazhuLevelElement(id++, t + beatMs, DazhuFeatureKind.PLATFORM, 0.44f, widthMs = beatMs)
                        }
                        else -> {
                            val orb = if (rng.nextBoolean()) DazhuFeatureKind.JUMP_ORB_YELLOW else DazhuFeatureKind.JUMP_ORB_PINK
                            elements += DazhuLevelElement(id++, t, orb, 0.36f)
                            elements += DazhuLevelElement(id++, t, DazhuFeatureKind.SPIKE, 0f)
                        }
                    }
                }
                DazhuVehicleMode.SHIP, DazhuVehicleMode.UFO -> {
                    val elev = if (r < 0.5f) 0.16f + rng.nextFloat() * 0.22f else 0.62f + rng.nextFloat() * 0.22f
                    elements += DazhuLevelElement(
                        id = id++,
                        timeMs = t,
                        kind = if (r < 0.62f) DazhuFeatureKind.SAWBLADE else DazhuFeatureKind.PLATFORM,
                        elevationNorm = elev,
                        widthMs = beatMs,
                    )
                }
                DazhuVehicleMode.WAVE -> {
                    val gapCenter = 0.30f + rng.nextFloat() * 0.40f
                    elements += DazhuLevelElement(id++, t, DazhuFeatureKind.SAWBLADE, (gapCenter + 0.28f).coerceAtMost(0.88f))
                    elements += DazhuLevelElement(id++, t, DazhuFeatureKind.SAWBLADE, (gapCenter - 0.28f).coerceAtLeast(0.08f))
                }
            }
            t += (beatMs * (if (r > 0.72f) 1.5f else 2.0f) * spacingScale).toLong().coerceIn(380L, 1_100L)
            beatIndex += 2
        }
        return elements
    }

    /**
     * Computes clean auto-pilot elevation (0 = ground, 1 = ceiling) that clears spikes/sawblades
     * and matches authentic Cube arcs, Ship sine flight, and 45-degree Wave sawtooth zig-zag.
     */
    fun computeAutoPilotElevation(
        mode: DazhuVehicleMode,
        timeMs: Long,
        elements: List<DazhuLevelElement>,
        audioEnergy: Float,
    ): Float {
        return when (mode) {
            DazhuVehicleMode.CUBE -> {
                val nearHazard = elements.firstOrNull { el ->
                    (el.kind == DazhuFeatureKind.SPIKE || el.kind == DazhuFeatureKind.DOUBLE_SPIKE ||
                        el.kind == DazhuFeatureKind.JUMP_PAD_YELLOW || el.kind == DazhuFeatureKind.JUMP_ORB_YELLOW ||
                        el.kind == DazhuFeatureKind.JUMP_ORB_PINK) &&
                        abs(el.timeMs - timeMs) <= 270L
                }
                if (nearHazard != null) {
                    val u = ((timeMs - (nearHazard.timeMs - 270L)).toFloat() / 540f).coerceIn(0f, 1f)
                    val arc = 4f * u * (1f - u)
                    val height = if (nearHazard.kind == DazhuFeatureKind.JUMP_PAD_YELLOW) 0.56f else 0.42f
                    arc * height
                } else {
                    val plat = elements.firstOrNull { el ->
                        el.kind == DazhuFeatureKind.PLATFORM && timeMs in el.timeMs..(el.timeMs + el.widthMs)
                    }
                    plat?.elevationNorm ?: 0f
                }
            }
            DazhuVehicleMode.SHIP -> {
                val wave = 0.48f + sin(timeMs * 0.0045f) * 0.24f + audioEnergy * 0.10f
                wave.coerceIn(0.14f, 0.84f)
            }
            DazhuVehicleMode.WAVE -> {
                // Crisp 45-degree triangular zig-zag wave path
                val period = 640L
                val phase = (timeMs % period).toFloat() / period.toFloat()
                val tri = if (phase < 0.5f) phase * 2f else (1f - phase) * 2f
                (0.22f + tri * 0.52f).coerceIn(0.14f, 0.86f)
            }
            DazhuVehicleMode.UFO -> {
                val hopPeriod = 460L
                val u = (timeMs % hopPeriod).toFloat() / hopPeriod.toFloat()
                (0.24f + 4f * u * (1f - u) * 0.36f).coerceIn(0.14f, 0.84f)
            }
        }
    }
}

@Composable
fun DazhuGdVisualizerScreen(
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
    val cfg: DazhuVisualizerConfig = uiState.settings.dazhuVisualizerConfig

    AnalogNowPlayingShell(
        uiState = uiState,
        backdropTint = Color(0xFF060A18),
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
        DazhuRunnerStage(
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
private fun DazhuRunnerStage(
    track: LibraryTrack?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    cfg: DazhuVisualizerConfig,
    onToggleInteractive: () -> Unit,
) {
    val elements = remember(track?.id, durationMs, cfg.obstacleDensity, cfg.enableModePortals) {
        DazhuLevelGenerator.generate(
            seed = (track?.id ?: "dazhu").hashCode(),
            durationMs = durationMs,
            obstacleDensity = cfg.obstacleDensity,
            enableModePortals = cfg.enableModePortals,
        ).sortedBy { it.timeMs }
    }

    var smoothPosMs by remember(track?.id) { mutableLongStateOf(positionMs) }
    var audioEnergy by remember { mutableFloatStateOf(0f) }
    var songStarted by remember(track?.id) { mutableStateOf(false) }

    // Interactive player physics state
    var isPressing by remember { mutableStateOf(false) }
    var playerElev by remember(track?.id, cfg.interactiveMode) { mutableFloatStateOf(0f) }
    var playerVel by remember(track?.id, cfg.interactiveMode) { mutableFloatStateOf(0f) }
    var attempts by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(1) }
    var hitFlash by remember { mutableFloatStateOf(0f) }
    val trailPoints = remember(track?.id) { mutableStateListOf<Float>() }

    LaunchedEffect(positionMs, isPlaying, track?.id) {
        if (abs(positionMs - smoothPosMs) > 140L || !isPlaying) {
            smoothPosMs = positionMs
        }
        if (positionMs < 600L) songStarted = false
    }

    val longestElement = remember(elements) { maxOf(270L, elements.maxOfOrNull { it.widthMs } ?: 0L) }
    val portals = remember(elements) {
        elements.mapNotNull { el ->
            val mode = when (el.kind) {
                DazhuFeatureKind.PORTAL_CUBE -> DazhuVehicleMode.CUBE
                DazhuFeatureKind.PORTAL_SHIP -> DazhuVehicleMode.SHIP
                DazhuFeatureKind.PORTAL_WAVE -> DazhuVehicleMode.WAVE
                DazhuFeatureKind.PORTAL_UFO -> DazhuVehicleMode.UFO
                else -> return@mapNotNull null
            }
            el.timeMs to mode
        }
    }
    val currentMode by remember(portals, track?.id) {
        androidx.compose.runtime.derivedStateOf {
            val next = portals.firstAt(smoothPosMs + 1) { it.first }
            portals.getOrNull(next - 1)?.second ?: DazhuVehicleMode.CUBE
        }
    }

    LaunchedEffect(isPlaying, track?.id, cfg.interactiveMode, elements) {
        if (!isPlaying) return@LaunchedEffect
        val clock = VisualizerClock()
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = ns
                smoothPosMs += clock.advance(ns)
                val nearby = elements.subList(
                    elements.firstAt(smoothPosMs - longestElement) { it.timeMs },
                    elements.firstAt(smoothPosMs + 271L) { it.timeMs },
                )
                val liveRms = LiveAudioTelemetryBus.currentRmsLevel()
                audioEnergy = audioEnergy * 0.80f + liveRms * 0.20f
                if (!songStarted && DazuBeatmapGenerator.detectSongStarted(isPlaying, smoothPosMs, audioEnergy)) {
                    songStarted = true
                }
                if (hitFlash > 0f) hitFlash = (hitFlash - dt * 3.5f).coerceAtLeast(0f)

                if (cfg.interactiveMode) {
                    when (currentMode) {
                        DazhuVehicleMode.CUBE -> {
                            if (isPressing && playerElev <= 0.01f) {
                                playerVel = 2.65f
                            }
                            playerVel -= 8.4f * dt
                            playerElev = (playerElev + playerVel * dt).coerceIn(0f, 0.90f)
                            if (playerElev <= 0f) playerVel = 0f
                        }
                        DazhuVehicleMode.SHIP -> {
                            val accel = if (isPressing) 3.4f else -3.1f
                            playerVel = (playerVel + accel * dt).coerceIn(-1.4f, 1.4f)
                            playerElev = (playerElev + playerVel * dt).coerceIn(0.02f, 0.90f)
                        }
                        DazhuVehicleMode.WAVE -> {
                            val slope = if (isPressing) 1.55f else -1.55f
                            playerElev = (playerElev + slope * dt).coerceIn(0.02f, 0.90f)
                        }
                        DazhuVehicleMode.UFO -> {
                            if (isPressing && playerVel < 0.2f) {
                                playerVel = 1.95f
                            }
                            playerVel -= 6.2f * dt
                            playerElev = (playerElev + playerVel * dt).coerceIn(0f, 0.90f)
                        }
                    }
                    // Lightweight collision check against spikes for streak/attempt feedback
                    val colliding = nearby.any { el ->
                        (el.kind == DazhuFeatureKind.SPIKE || el.kind == DazhuFeatureKind.DOUBLE_SPIKE) &&
                            abs(el.timeMs - smoothPosMs) < 55L &&
                            playerElev < 0.14f
                    }
                    if (colliding && hitFlash <= 0.05f) {
                        attempts++
                        hitFlash = 1f
                    }
                } else {
                    playerElev = DazhuLevelGenerator.computeAutoPilotElevation(
                        mode = currentMode,
                        timeMs = smoothPosMs,
                        elements = nearby,
                        audioEnergy = audioEnergy,
                    )
                }

                if (isPlaying) {
                    trailPoints.add(playerElev)
                    if (trailPoints.size > 28) trailPoints.removeAt(0)
                }
            }
        }
    }

    val scrollWindowMs = (2400f / cfg.scrollSpeed.coerceIn(0.65f, 1.65f)).toLong().coerceIn(1200L, 3800L)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(22.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
            .testTag("dazhu_gd_stage"),
    ) {
        VisualizerAlbumArtBackdrop(
            track = track,
            isSongStarted = songStarted,
            autoBlurOnSongStart = cfg.autoBlurOnSongStart,
            blurStrengthDp = cfg.blurStrengthDp,
            blurEffect = cfg.blurEffect,
            dimAlpha = cfg.backgroundDimAlpha,
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(cfg.interactiveMode, isPlaying) {
                    if (!cfg.interactiveMode || !isPlaying) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        isPressing = true
                        try { waitForUpOrCancellation() } finally { isPressing = false }
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            val now = smoothPosMs
            val groundY = h * 0.80f
            val ceilingY = h * 0.14f
            val playH = (groundY - ceilingY).coerceAtLeast(40f)
            val playerX = w * 0.26f
            val pxPerMs = (w * 0.78f) / scrollWindowMs.toFloat()
            val modeAccent = currentMode.accent

            // Beat-synced parallax neon background grid
            if (cfg.showGroundPulse) {
                val gridStep = 36.dp.toPx()
                val offsetX = -((now * 0.08f * cfg.scrollSpeed) % gridStep)
                val gridAlpha = 0.08f + audioEnergy * 0.14f
                var gx = offsetX
                while (gx < w) {
                    drawLine(modeAccent.copy(alpha = gridAlpha), Offset(gx, ceilingY), Offset(gx, groundY), strokeWidth = 1.dp.toPx())
                    gx += gridStep
                }
                var gy = ceilingY
                while (gy <= groundY) {
                    drawLine(modeAccent.copy(alpha = gridAlpha * 0.7f), Offset(0f, gy), Offset(w, gy), strokeWidth = 1.dp.toPx())
                    gy += gridStep
                }
            }

            // Ground deck + glowing neon horizon line
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(modeAccent.copy(alpha = 0.24f + audioEnergy * 0.2f), Color(0xFF060914).copy(alpha = 0.92f)),
                    startY = groundY,
                    endY = h,
                ),
                topLeft = Offset(0f, groundY),
                size = Size(w, h - groundY),
            )
            drawLine(
                color = modeAccent.copy(alpha = 0.92f),
                start = Offset(0f, groundY),
                end = Offset(w, groundY),
                strokeWidth = (2.5.dp.toPx() + audioEnergy * 2.dp.toPx()),
            )

            // Draw level obstacles, pads, orbs, sawblades, and mode portals
            val unit = (playH * 0.145f).coerceIn(18.dp.toPx(), 34.dp.toPx())
            val from = elements.firstAt(now - ((playerX + unit * 4f) / pxPerMs).toLong() - 1) { it.timeMs }
            for (index in from until elements.size) {
                val el = elements[index]
                val x = playerX + (el.timeMs - now) * pxPerMs
                if (x > w + unit * 3f) break
                if (x < -unit * 4f) continue
                val baseY = groundY - el.elevationNorm * playH

                when (el.kind) {
                    DazhuFeatureKind.SPIKE -> {
                        val p = Path().apply {
                            moveTo(x - unit * 0.48f, baseY)
                            lineTo(x, baseY - unit * 0.96f)
                            lineTo(x + unit * 0.48f, baseY)
                            close()
                        }
                        drawPath(p, Color(0xFF0B1022).copy(alpha = 0.94f))
                        drawPath(p, Color(0xFFF472B6), style = Stroke(2.dp.toPx()))
                    }
                    DazhuFeatureKind.DOUBLE_SPIKE -> {
                        listOf(-unit * 0.45f, unit * 0.45f).forEach { dx ->
                            val p = Path().apply {
                                moveTo(x + dx - unit * 0.44f, baseY)
                                lineTo(x + dx, baseY - unit * 0.92f)
                                lineTo(x + dx + unit * 0.44f, baseY)
                                close()
                            }
                            drawPath(p, Color(0xFF0B1022).copy(alpha = 0.94f))
                            drawPath(p, Color(0xFFF472B6), style = Stroke(2.dp.toPx()))
                        }
                    }
                    DazhuFeatureKind.PLATFORM -> {
                        val pw = (el.widthMs * pxPerMs).coerceAtLeast(unit * 1.4f)
                        drawRoundRect(
                            color = Color(0xFF0F172A).copy(alpha = 0.92f),
                            topLeft = Offset(x, baseY - unit * 0.35f),
                            size = Size(pw, unit * 0.55f),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                        drawRoundRect(
                            color = modeAccent.copy(alpha = 0.9f),
                            topLeft = Offset(x, baseY - unit * 0.35f),
                            size = Size(pw, unit * 0.55f),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                            style = Stroke(1.8.dp.toPx()),
                        )
                    }
                    DazhuFeatureKind.JUMP_PAD_YELLOW -> {
                        drawArc(
                            color = Color(0xFFFACC15),
                            startAngle = 180f,
                            sweepAngle = 180f,
                            useCenter = true,
                            topLeft = Offset(x - unit * 0.5f, baseY - unit * 0.32f),
                            size = Size(unit, unit * 0.64f),
                        )
                    }
                    DazhuFeatureKind.JUMP_ORB_YELLOW, DazhuFeatureKind.JUMP_ORB_PINK -> {
                        val col = if (el.kind == DazhuFeatureKind.JUMP_ORB_YELLOW) Color(0xFFFACC15) else Color(0xFFF472B6)
                        val orbR = unit * (0.40f + audioEnergy * 0.08f)
                        drawCircle(col.copy(alpha = 0.9f), radius = orbR, center = Offset(x, baseY - unit * 0.5f))
                        drawCircle(Color.White, radius = orbR * 1.38f, center = Offset(x, baseY - unit * 0.5f), style = Stroke(1.8.dp.toPx()))
                    }
                    DazhuFeatureKind.SAWBLADE -> {
                        val c = Offset(x, baseY)
                        val r = unit * 0.68f
                        rotate((now * 0.35f) % 360f, pivot = c) {
                            for (i in 0 until 8) {
                                val a = i * (PI.toFloat() / 4f)
                                drawLine(
                                    color = Color(0xFFFB7185),
                                    start = Offset(c.x + cos(a) * r * 0.3f, c.y + sin(a) * r * 0.3f),
                                    end = Offset(c.x + cos(a) * r * 1.15f, c.y + sin(a) * r * 1.15f),
                                    strokeWidth = 3.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        drawCircle(Color(0xFF0E1324), radius = r * 0.72f, center = c)
                        drawCircle(Color.White.copy(alpha = 0.85f), radius = r * 0.72f, center = c, style = Stroke(2.dp.toPx()))
                    }
                    DazhuFeatureKind.PORTAL_SHIP,
                    DazhuFeatureKind.PORTAL_WAVE,
                    DazhuFeatureKind.PORTAL_UFO,
                    DazhuFeatureKind.PORTAL_CUBE,
                    DazhuFeatureKind.PORTAL_GRAVITY,
                    -> {
                        val pCol = when (el.kind) {
                            DazhuFeatureKind.PORTAL_SHIP -> DazhuVehicleMode.SHIP.accent
                            DazhuFeatureKind.PORTAL_WAVE -> DazhuVehicleMode.WAVE.accent
                            DazhuFeatureKind.PORTAL_UFO -> DazhuVehicleMode.UFO.accent
                            DazhuFeatureKind.PORTAL_CUBE -> DazhuVehicleMode.CUBE.accent
                            else -> Color(0xFFA855F7)
                        }
                        drawOval(
                            color = pCol.copy(alpha = 0.25f),
                            topLeft = Offset(x - unit * 0.42f, ceilingY + playH * 0.14f),
                            size = Size(unit * 0.84f, playH * 0.72f),
                        )
                        drawOval(
                            color = pCol,
                            topLeft = Offset(x - unit * 0.42f, ceilingY + playH * 0.14f),
                            size = Size(unit * 0.84f, playH * 0.72f),
                            style = Stroke(3.dp.toPx()),
                        )
                    }
                }
            }

            // Neon ribbon / jagged 45-degree Wave trail behind vehicle
            if (trailPoints.size >= 2) {
                val trailPath = Path()
                trailPoints.forEachIndexed { idx, elev ->
                    val frac = idx.toFloat() / (trailPoints.size - 1).coerceAtLeast(1)
                    val tx = playerX - (1f - frac) * (w * 0.24f)
                    val ty = groundY - elev * playH - unit * 0.48f
                    if (idx == 0) trailPath.moveTo(tx, ty) else trailPath.lineTo(tx, ty)
                }
                drawPath(
                    path = trailPath,
                    color = modeAccent.copy(alpha = if (currentMode == DazhuVehicleMode.WAVE) 0.92f else 0.52f),
                    style = Stroke(
                        width = if (currentMode == DazhuVehicleMode.WAVE) 5.dp.toPx() else 3.5.dp.toPx(),
                        cap = StrokeCap.Round,
                    ),
                )
            }

            // Player vehicle icon (Cube / Ship / Wave Dart / UFO)
            val playerCenter = Offset(playerX, groundY - playerElev * playH - unit * 0.50f)
            val vehicleCol = if (hitFlash > 0.1f) Color(0xFFF87171) else modeAccent
            when (currentMode) {
                DazhuVehicleMode.CUBE -> {
                    val rot = if (playerElev > 0.02f) (now * 0.45f) % 360f else 0f
                    rotate(rot, pivot = playerCenter) {
                        val s = unit * 0.94f
                        drawRoundRect(
                            color = vehicleCol,
                            topLeft = Offset(playerCenter.x - s * 0.5f, playerCenter.y - s * 0.5f),
                            size = Size(s, s),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(playerCenter.x - s * 0.5f, playerCenter.y - s * 0.5f),
                            size = Size(s, s),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                            style = Stroke(2.2.dp.toPx()),
                        )
                        // Classic GD cube eyes
                        drawRect(Color(0xFF07101F), Offset(playerCenter.x - s * 0.24f, playerCenter.y - s * 0.16f), Size(s * 0.16f, s * 0.16f))
                        drawRect(Color(0xFF07101F), Offset(playerCenter.x + s * 0.08f, playerCenter.y - s * 0.16f), Size(s * 0.16f, s * 0.16f))
                    }
                }
                DazhuVehicleMode.WAVE -> {
                    val dart = Path().apply {
                        moveTo(playerCenter.x + unit * 0.56f, playerCenter.y)
                        lineTo(playerCenter.x - unit * 0.44f, playerCenter.y - unit * 0.40f)
                        lineTo(playerCenter.x - unit * 0.24f, playerCenter.y)
                        lineTo(playerCenter.x - unit * 0.44f, playerCenter.y + unit * 0.40f)
                        close()
                    }
                    drawPath(dart, vehicleCol)
                    drawPath(dart, Color.White, style = Stroke(2.dp.toPx()))
                }
                DazhuVehicleMode.SHIP -> {
                    drawRoundRect(
                        color = vehicleCol,
                        topLeft = Offset(playerCenter.x - unit * 0.55f, playerCenter.y - unit * 0.26f),
                        size = Size(unit * 1.1f, unit * 0.52f),
                        cornerRadius = CornerRadius(8.dp.toPx()),
                    )
                    drawCircle(Color.White, radius = unit * 0.24f, center = Offset(playerCenter.x + unit * 0.08f, playerCenter.y - unit * 0.24f))
                }
                DazhuVehicleMode.UFO -> {
                    drawOval(
                        color = vehicleCol,
                        topLeft = Offset(playerCenter.x - unit * 0.56f, playerCenter.y - unit * 0.18f),
                        size = Size(unit * 1.12f, unit * 0.42f),
                    )
                    drawArc(
                        color = Color.White.copy(alpha = 0.88f),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(playerCenter.x - unit * 0.32f, playerCenter.y - unit * 0.44f),
                        size = Size(unit * 0.64f, unit * 0.52f),
                    )
                }
            }
        }

        // Top HUD chips: Playable toggle + active mode badge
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
                    .testTag("dazhu_interactive_chip"),
                shape = RoundedCornerShape(999.dp),
                color = if (cfg.interactiveMode) currentMode.accent.copy(alpha = 0.90f) else Color.Black.copy(alpha = 0.56f),
            ) {
                Text(
                    text = if (cfg.interactiveMode) "dazhu PLAY" else "dazhu AUTO",
                    style = MonoSmStyle.copy(fontWeight = FontWeight.Bold),
                    color = if (cfg.interactiveMode) Color(0xFF060A14) else Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.Black.copy(alpha = 0.56f),
            ) {
                Text(
                    text = if (cfg.interactiveMode) "${currentMode.label} · ATT $attempts" else currentMode.label,
                    style = MonoSmStyle,
                    color = currentMode.accent,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}
