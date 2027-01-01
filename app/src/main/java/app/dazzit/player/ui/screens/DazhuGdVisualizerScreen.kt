package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.drawscope.withTransform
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
        vibeProfile: SongVibeProfile? = null,
    ): List<DazhuLevelElement> {
        val safeDuration = durationMs.coerceIn(15_000L, 3_600_000L)
        val rng = Random(seed * 97 + 23)
        // Use song's detected BPM for native beat spacing instead of a fixed 500 ms (120 BPM) grid.
        val bpm = (vibeProfile?.bpmEstimate ?: 120f).coerceIn(68f, 195f)
        val beatMs = (60_000f / bpm).toLong().coerceIn(308L, 882L)
        val effDensity = (obstacleDensity * (vibeProfile?.densityScale ?: 1f)).coerceIn(0.35f, 1.85f)
        val portalCooldown = (vibeProfile?.portalCooldownBeats ?: 16).coerceAtLeast(8)
        val startBeat = ((vibeProfile?.introHoldMs ?: 2000L) / beatMs).toInt().coerceAtLeast(4)
        val elements = ArrayList<DazhuLevelElement>()
        val pattern = rng.nextInt(4)
        var id = 0
        var mode = DazhuVehicleMode.CUBE
        val totalBeats = ((safeDuration - 750L) / beatMs).toInt()
        for (beat in startBeat until totalBeats) {
            val t = beat * beatMs
            val phrase = (beat / 16) % 4 // 0=verse, 1=build, 2=drop, 3=breather
            val phraseDensityScale = when (phrase) {
                0 -> 0.85f
                1 -> 1.05f
                2 -> 1.25f
                else -> 0.72f
            }
            val localDensity = (effDensity * phraseDensityScale).coerceIn(0.35f, 1.85f)
            val slot = beat % portalCooldown
            if (enableModePortals && slot == 0) {
                mode = DazhuVehicleMode.entries[(beat / portalCooldown) % 4]
                val portal = when (mode) {
                    DazhuVehicleMode.CUBE -> DazhuFeatureKind.PORTAL_CUBE
                    DazhuVehicleMode.SHIP -> DazhuFeatureKind.PORTAL_SHIP
                    DazhuVehicleMode.WAVE -> DazhuFeatureKind.PORTAL_WAVE
                    DazhuVehicleMode.UFO -> DazhuFeatureKind.PORTAL_UFO
                }
                elements += DazhuLevelElement(id++, t, portal, .45f)
                continue
            }
            // Keep a clear beat on each side of a vehicle change.
            if (enableModePortals && (slot == 1 || slot == portalCooldown - 1)) continue
            val accent = (beat / 4 + pattern) % 4
            if (beat % 2 != 0 && (localDensity < .8f ||
                (localDensity <= 1.2f && beat % 4 != accent))) continue
            if (localDensity < 0.6f && beat % 4 != 0) continue
            if (mode == DazhuVehicleMode.CUBE) {
                val kind = when ((beat + accent + phrase) % 8) {
                    0 -> DazhuFeatureKind.JUMP_PAD_YELLOW
                    2, 6 -> DazhuFeatureKind.DOUBLE_SPIKE
                    3 -> DazhuFeatureKind.JUMP_ORB_PINK
                    5 -> DazhuFeatureKind.JUMP_ORB_YELLOW
                    4 -> if (phrase == 2) DazhuFeatureKind.PLATFORM else DazhuFeatureKind.SPIKE
                    else -> DazhuFeatureKind.SPIKE
                }
                val orb = kind == DazhuFeatureKind.JUMP_ORB_YELLOW || kind == DazhuFeatureKind.JUMP_ORB_PINK
                val elev = when {
                    orb -> .36f
                    kind == DazhuFeatureKind.PLATFORM -> .24f
                    else -> 0f
                }
                val width = if (kind == DazhuFeatureKind.PLATFORM) beatMs else 0L
                elements += DazhuLevelElement(id++, t, kind, elev, width)
                if (orb) elements += DazhuLevelElement(id++, t, DazhuFeatureKind.SPIKE)
            } else {
                val at = if (mode == DazhuVehicleMode.UFO && beat % 2 == 1) t + (beatMs / 2L) else t
                val path = computeAutoPilotElevation(mode, at, emptyList(), .5f)
                val side = if (path < .5f) 1 else -1
                elements += DazhuLevelElement(id++, at, DazhuFeatureKind.SAWBLADE, path + side * .33f)
                if (mode == DazhuVehicleMode.WAVE || beat % 4 == 0) {
                    val other = path - side * .26f
                    if (other in .04f.. .96f) {
                        elements += DazhuLevelElement(id++, at, DazhuFeatureKind.SAWBLADE, other)
                    } else if (side < 0) {
                        elements += DazhuLevelElement(id++, at, DazhuFeatureKind.PLATFORM, .10f, beatMs / 2L)
                    }
                }
            }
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
                        abs(el.timeMs - timeMs) <= 240L
                }
                if (nearHazard != null) {
                    val u = ((timeMs - (nearHazard.timeMs - 240L)).toFloat() / 480f).coerceIn(0f, 1f)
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
                val wave = 0.48f + sin((timeMs % 2000L) * 0.003141593f) * 0.24f + audioEnergy * 0.10f
                wave.coerceIn(0.14f, 0.84f)
            }
            DazhuVehicleMode.WAVE -> {
                // Crisp 45-degree triangular zig-zag wave path
                val period = 1000L
                val phase = (timeMs % period).toFloat() / period.toFloat()
                val tri = if (phase < 0.5f) phase * 2f else (1f - phase) * 2f
                (0.31f + tri * 0.38f).coerceIn(0.14f, 0.86f)
            }
            DazhuVehicleMode.UFO -> {
                val hopPeriod = 500L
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
    var dazhuFullscreen by remember { mutableStateOf(false) }
    val dazhuGlobalCtx = androidx.compose.ui.platform.LocalContext.current
    val dazhuGlobalOffsetMs = remember { app.dazzit.player.ui.components.RhythmSyncPrefs.loadDazhuOffsetMs(dazhuGlobalCtx) }
    val keepScreenOnRules = remember(dazhuGlobalCtx) { app.dazzit.player.core.KeepScreenOnPrefs.load(dazhuGlobalCtx) }
    app.dazzit.player.core.KeepScreenOnEffect(
        enabled = keepScreenOnRules.preventSleepInPlayer ||
            (dazhuFullscreen && keepScreenOnRules.preventSleepInPlayerFullscreen),
    )

    Box(modifier = Modifier.fillMaxSize()) {
        if (dazhuFullscreen) {
            // Locked true fullscreen dazhu mode: consume every stray event on Final pass so touches
            // ONLY interact with gameplay elements — only the fullscreen button exits.
            androidx.activity.compose.BackHandler(enabled = true) {}
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF060A18))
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
                DazhuRunnerStage(
                    track = uiState.activeTrack,
                    positionMs = (uiState.positionMs + dazhuGlobalOffsetMs).coerceAtLeast(0L),
                    durationMs = uiState.durationMs.coerceAtLeast(uiState.activeTrack?.durationMs ?: 180_000L),
                    isPlaying = uiState.isPlaying,
                    cfg = cfg,
                    onToggleInteractive = { onToggleInteractiveMode(!cfg.interactiveMode) },
                )
            }
        } else {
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
                fullScreenWhenControlsFade = true,
            ) { track, _, _ ->
                DazhuRunnerStage(
                    track = track,
                    positionMs = (uiState.positionMs + dazhuGlobalOffsetMs).coerceAtLeast(0L),
                    durationMs = uiState.durationMs.coerceAtLeast(track?.durationMs ?: 180_000L),
                    isPlaying = uiState.isPlaying,
                    cfg = cfg,
                    onToggleInteractive = { onToggleInteractiveMode(!cfg.interactiveMode) },
                )
            }
        }

        // Minimal icon-only fullscreen toggle floating ABOVE AnalogNowPlayingShell so bottom chrome never blocks taps.
        androidx.compose.material3.IconButton(
            onClick = { dazhuFullscreen = !dazhuFullscreen },
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 74.dp, bottom = 18.dp)
                .size(40.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(Color.Black.copy(alpha = if (dazhuFullscreen) 0.65f else 0.42f))
                .zIndex(99f)
                .testTag("dazhu_fullscreen_icon_btn"),
        ) {
            androidx.compose.material3.Icon(
                imageVector = if (dazhuFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                contentDescription = if (dazhuFullscreen) "Exit fullscreen" else "Enter fullscreen",
                tint = Color.White.copy(alpha = 0.92f),
                modifier = Modifier.size(22.dp),
            )
        }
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
    val baseVibe = remember(track?.id, track?.title, track?.artist, track?.album, durationMs) {
        SongVibeEngine.analyzeTrack(
            title = track?.title.orEmpty(),
            artist = track?.artist.orEmpty(),
            album = track?.album.orEmpty(),
            durationMs = durationMs,
        )
    }
    var sourceMs by remember(track?.id) { mutableLongStateOf(positionMs) }
    val courseImportCtx = androidx.compose.ui.platform.LocalContext.current
    val customCourse = remember(track?.title, track?.artist) {
        val t = track?.title.orEmpty()
        if (t.isBlank()) null
        else app.dazzit.player.core.DazhuCourseImporter.loadForTrack(courseImportCtx, t, track?.artist.orEmpty())
    }
    val measured = visualScore(track, 1f, isPlaying) { sourceMs }
    val elements = remember(customCourse, measured, track?.id, durationMs, cfg.obstacleDensity, cfg.enableModePortals, baseVibe.category) {
        if (!customCourse.isNullOrEmpty()) return@remember customCourse
        if (measured.isNotEmpty()) return@remember visualCourse(measured, cfg.enableModePortals, cfg.obstacleDensity)
        DazhuLevelGenerator.generate(
            seed = (track?.id ?: "dazhu").hashCode(),
            durationMs = durationMs.coerceIn(0L, 1_800_000L) * 2,
            obstacleDensity = cfg.obstacleDensity,
            enableModePortals = cfg.enableModePortals,
            vibeProfile = baseVibe,
        ).sortedBy { it.timeMs }
    }

    val grid = remember(track?.id) { RhythmGrid(positionMs, initialBpm = baseVibe.bpmEstimate) }
    var smoothPosMs by remember(track?.id) { mutableLongStateOf(positionMs) }
    var audioEnergy by remember { mutableFloatStateOf(0f) }
    var liveBpm by remember(track?.id) { mutableFloatStateOf(baseVibe.bpmEstimate) }
    var liveConfidence by remember(track?.id) { mutableFloatStateOf(0f) }
    var songStarted by remember(track?.id) { mutableStateOf(false) }
    var rhythmReady by remember(track?.id) { mutableStateOf(positionMs >= baseVibe.introHoldMs + 1000L) }

    // Interactive player physics state
    var isPressing by remember { mutableStateOf(false) }
    var playerElev by remember(track?.id, cfg.interactiveMode) { mutableFloatStateOf(0f) }
    var playerVel by remember(track?.id, cfg.interactiveMode) { mutableFloatStateOf(0f) }
    var attempts by remember(track?.id, cfg.interactiveMode) { mutableIntStateOf(1) }
    var hitFlash by remember { mutableFloatStateOf(0f) }
    val trailPoints = remember(track?.id) { mutableStateListOf<Float>() }

    LaunchedEffect(positionMs, isPlaying, track?.id, measured.isNotEmpty()) {
        if (!isPlaying || measured.isNotEmpty() && abs(positionMs - sourceMs) > 100L || abs(positionMs - sourceMs) > 350L) {
            sourceMs = positionMs
            grid.setPriorBpm(baseVibe.bpmEstimate)
            smoothPosMs = if (measured.isEmpty()) grid.seek(positionMs) else positionMs
            trailPoints.clear()
            playerVel = 0f
            playerElev = 0f
            if (positionMs < 600L) rhythmReady = false
            else if (positionMs >= baseVibe.introHoldMs + 1000L) rhythmReady = true
        }
        if (positionMs < 600L) {
            songStarted = false
            rhythmReady = false
        }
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
        val fixedDt = 1f / 240f // 240 Hz decoupled physics tick (consistent across 30–185 Hz displays)
        var accumulator = 0f
        var coyoteTimer = 0f
        var jumpBufferTimer = 0f
        var wasPressing = false
        while (true) {
            withFrameNanos { ns ->
                val rawFrameMs = clock.advance(ns)
                sourceMs += rawFrameMs
                val liveRms = LiveAudioTelemetryBus.currentRmsLevel()
                smoothPosMs = if (measured.isEmpty()) grid.advance(sourceMs, liveRms) else sourceMs
                val dt = (rawFrameMs / 1000f).coerceIn(0f, 0.05f)
                val nearStart = elements.firstAt(smoothPosMs - longestElement) { it.timeMs }
                val nearEnd = elements.firstAt(smoothPosMs + 271L) { it.timeMs }
                val nearby = elements.subList(nearStart, nearEnd)

                audioEnergy = audioEnergy * 0.80f + liveRms * 0.20f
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
                if (hitFlash > 0f) hitFlash = (hitFlash - dt * 3.5f).coerceAtLeast(0f)

                if (cfg.interactiveMode) {
                    val justPressed = isPressing && !wasPressing
                    wasPressing = isPressing
                    if (justPressed) jumpBufferTimer = 0.110f // 110 ms pre-landing jump buffer
                    accumulator = (accumulator + dt).coerceAtMost(0.05f)
                    while (accumulator >= fixedDt) {
                        accumulator -= fixedDt
                        if (jumpBufferTimer > 0f) jumpBufferTimer -= fixedDt
                        if (playerElev <= 0.012f) {
                            coyoteTimer = 0.075f // 75 ms coyote window
                        } else if (coyoteTimer > 0f) {
                            coyoteTimer -= fixedDt
                        }

                        // Jump pad auto-bounce & orb forgiveness windows
                        var padTriggered = false
                        var orbTriggered = false
                        for (i in nearStart until nearEnd) {
                            val el = elements[i]
                            val delta = abs(el.timeMs - smoothPosMs)
                            if (el.kind == DazhuFeatureKind.JUMP_PAD_YELLOW && delta < 48L && playerElev < 0.12f) {
                                padTriggered = true
                            } else if ((el.kind == DazhuFeatureKind.JUMP_ORB_YELLOW || el.kind == DazhuFeatureKind.JUMP_ORB_PINK) &&
                                delta < 90L && abs(playerElev - el.elevationNorm) < 0.24f && (justPressed || jumpBufferTimer > 0f)
                            ) {
                                orbTriggered = true
                            }
                        }
                        if (padTriggered) {
                            playerVel = 4.5f
                            coyoteTimer = 0f
                            jumpBufferTimer = 0f
                        } else if (orbTriggered) {
                            playerVel = 3.9f
                            jumpBufferTimer = 0f
                        }

                        when (currentMode) {
                            DazhuVehicleMode.CUBE -> {
                                if ((isPressing || jumpBufferTimer > 0f) && coyoteTimer > 0f) {
                                    playerVel = 3.55f
                                    coyoteTimer = 0f
                                    jumpBufferTimer = 0f
                                }
                                playerVel -= 14.6f * fixedDt
                                playerElev = (playerElev + playerVel * fixedDt).coerceIn(0f, 0.90f)
                                if (playerElev <= 0f) playerVel = 0f
                            }
                            DazhuVehicleMode.SHIP -> {
                                val accel = if (isPressing) 3.4f else -3.1f
                                playerVel = (playerVel + accel * fixedDt).coerceIn(-1.4f, 1.4f)
                                val nextElev = playerElev + playerVel * fixedDt
                                if (nextElev <= 0.02f) {
                                    playerElev = 0.02f
                                    if (playerVel < 0f) playerVel = 0f
                                } else if (nextElev >= 0.90f) {
                                    playerElev = 0.90f
                                    if (playerVel > 0f) playerVel = 0f
                                } else {
                                    playerElev = nextElev
                                }
                            }
                            DazhuVehicleMode.WAVE -> {
                                val slope = if (isPressing) 1.55f else -1.55f
                                playerElev = (playerElev + slope * fixedDt).coerceIn(0.02f, 0.90f)
                            }
                            DazhuVehicleMode.UFO -> {
                                // Edge-only tap hop (no unintended hold-to-auto-hop).
                                if (justPressed) {
                                    playerVel = 1.98f
                                }
                                playerVel -= 6.2f * fixedDt
                                val nextElev = playerElev + playerVel * fixedDt
                                if (nextElev <= 0f) {
                                    playerElev = 0f
                                    if (playerVel < 0f) playerVel = 0f
                                } else if (nextElev >= 0.90f) {
                                    playerElev = 0.90f
                                    if (playerVel > 0f) playerVel = 0f
                                } else {
                                    playerElev = nextElev
                                }
                            }
                        }
                    }
                    // Tighter, fairer spike hitbox check
                    var colliding = false
                    for (i in nearStart until nearEnd) {
                        val el = elements[i]
                        if ((el.kind == DazhuFeatureKind.SPIKE || el.kind == DazhuFeatureKind.DOUBLE_SPIKE) &&
                            abs(el.timeMs - smoothPosMs) < 46L &&
                            playerElev < 0.125f
                        ) {
                            colliding = true
                            break
                        }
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
    val scrollSpeed = (cfg.scrollSpeed * effectiveVibe.approachSpeedScale).coerceIn(0.48f, 1.95f)
    val scrollWindowMs = (2400f / scrollSpeed).toLong().coerceIn(1100L, 4200L)

    val controlsVisible = LocalPlayerControlsVisible.current
    val stagePadH by animateDpAsState(if (controlsVisible) 10.dp else 0.dp, app.dazzit.player.ui.hig.higSnappySpring(), label = "dazhuPadH")
    val stagePadV by animateDpAsState(if (controlsVisible) 6.dp else 0.dp, app.dazzit.player.ui.hig.higSnappySpring(), label = "dazhuPadV")
    val stageCorner by animateDpAsState(if (controlsVisible) 22.dp else 0.dp, app.dazzit.player.ui.hig.higSnappySpring(), label = "dazhuCorner")
    val borderAlpha by animateFloatAsState(if (controlsVisible) 0.45f else 0f, app.dazzit.player.ui.hig.higSnappySpring(), label = "dazhuBorderAlpha")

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
            .testTag("dazhu_gd_stage"),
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

        // Pre-allocated paths so 60–185 Hz Canvas frames allocate zero geometry objects.
        val reusableSpikePath = remember { Path() }
        val reusableTrailPath = remember { Path() }
        val reusableDartPath = remember { Path() }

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
            val oneDp = 1.dp.toPx()
            val twoDp = 2.dp.toPx()
            val threeDp = 3.dp.toPx()

            // Subtle beat-kick camera pulse + damped crash shake
            val beatZoom = 1f + (audioEnergy * 0.018f).coerceAtMost(0.032f)
            val shakeX = if (hitFlash > 0.05f) sin(now * 0.11f) * hitFlash * 10.dp.toPx() else 0f
            val shakeY = if (hitFlash > 0.05f) cos(now * 0.14f) * hitFlash * 6.dp.toPx() else 0f

            withTransform({
                translate(left = shakeX, top = shakeY)
                scale(scaleX = beatZoom, scaleY = beatZoom, pivot = Offset(w * 0.5f, (ceilingY + groundY) * 0.5f))
            }) {

            // Multi-layer parallax neon background grid
            if (cfg.showGroundPulse) {
                val farStep = 96.dp.toPx()
                val farOffset = -((now * 0.025f * cfg.scrollSpeed) % farStep)
                val farAlpha = 0.04f + audioEnergy * 0.07f
                var fx = farOffset
                while (fx < w) {
                    drawRect(
                        color = modeAccent.copy(alpha = farAlpha),
                        topLeft = Offset(fx, ceilingY),
                        size = Size(14.dp.toPx(), playH),
                    )
                    fx += farStep
                }

                val gridStep = 36.dp.toPx()
                val offsetX = -((now * 0.08f * cfg.scrollSpeed) % gridStep)
                val gridAlpha = 0.08f + audioEnergy * 0.14f
                var gx = offsetX
                while (gx < w) {
                    drawLine(modeAccent.copy(alpha = gridAlpha), Offset(gx, ceilingY), Offset(gx, groundY), strokeWidth = oneDp)
                    gx += gridStep
                }
                var gy = ceilingY
                while (gy <= groundY) {
                    drawLine(modeAccent.copy(alpha = gridAlpha * 0.7f), Offset(0f, gy), Offset(w, gy), strokeWidth = oneDp)
                    gy += gridStep
                }
            }

            // Mirrored ceiling deck + glowing neon rail (frames Ship/Wave/UFO corridor clearly)
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF060914).copy(alpha = 0.90f), modeAccent.copy(alpha = 0.18f + audioEnergy * 0.14f)),
                    startY = 0f,
                    endY = ceilingY,
                ),
                topLeft = Offset.Zero,
                size = Size(w, ceilingY),
            )
            drawLine(
                color = modeAccent.copy(alpha = 0.78f),
                start = Offset(0f, ceilingY),
                end = Offset(w, ceilingY),
                strokeWidth = (2.dp.toPx() + audioEnergy * 1.4.dp.toPx()),
            )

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

            // World-synced foreground speed ticks along ground & ceiling locked to exact pxPerMs speed
            val tickStepMs = 260f
            val tickStepPx = tickStepMs * pxPerMs
            val tickOffset = -((now.toFloat() * pxPerMs) % tickStepPx)
            var txTick = tickOffset
            while (txTick < w) {
                drawLine(modeAccent.copy(alpha = 0.28f), Offset(txTick, groundY + twoDp), Offset(txTick - 8.dp.toPx(), groundY + 12.dp.toPx()), strokeWidth = 1.5.dp.toPx())
                drawLine(modeAccent.copy(alpha = 0.20f), Offset(txTick, ceilingY - twoDp), Offset(txTick - 8.dp.toPx(), ceilingY - 10.dp.toPx()), strokeWidth = 1.2.dp.toPx())
                txTick += tickStepPx
            }

            // Draw level obstacles, pads, orbs, sawblades, and mode portals once rhythm is ready
            val unit = (playH * 0.145f).coerceIn(18.dp.toPx(), 34.dp.toPx())
            val from = elements.firstAt(now - ((playerX + unit * 4f) / pxPerMs).toLong() - 1) { it.timeMs }
            for (index in (if (rhythmReady) from else elements.size) until elements.size) {
                val el = elements[index]
                val x = playerX + (el.timeMs - now) * pxPerMs
                if (x > w + unit * 3f) break
                if (x < -unit * 4f) continue
                val baseY = groundY - el.elevationNorm * playH

                when (el.kind) {
                    DazhuFeatureKind.SPIKE -> {
                        reusableSpikePath.reset()
                        reusableSpikePath.moveTo(x - unit * 0.48f, baseY)
                        reusableSpikePath.lineTo(x, baseY - unit * 0.96f)
                        reusableSpikePath.lineTo(x + unit * 0.48f, baseY)
                        reusableSpikePath.close()
                        // 2-pass silhouette: outer neon bloom + crisp high-contrast core
                        drawPath(reusableSpikePath, Color(0xFFF472B6).copy(alpha = 0.26f), style = Stroke(6.dp.toPx()))
                        drawPath(reusableSpikePath, Color(0xFF0E0819).copy(alpha = 0.96f))
                        drawPath(reusableSpikePath, Color(0xFFFF7AD0), style = Stroke(twoDp))
                    }
                    DazhuFeatureKind.DOUBLE_SPIKE -> {
                        for (pass in 0..1) {
                            val dx = if (pass == 0) -unit * 0.45f else unit * 0.45f
                            reusableSpikePath.reset()
                            reusableSpikePath.moveTo(x + dx - unit * 0.44f, baseY)
                            reusableSpikePath.lineTo(x + dx, baseY - unit * 0.92f)
                            reusableSpikePath.lineTo(x + dx + unit * 0.44f, baseY)
                            reusableSpikePath.close()
                            drawPath(reusableSpikePath, Color(0xFFF472B6).copy(alpha = 0.26f), style = Stroke(6.dp.toPx()))
                            drawPath(reusableSpikePath, Color(0xFF0E0819).copy(alpha = 0.96f))
                            drawPath(reusableSpikePath, Color(0xFFFF7AD0), style = Stroke(twoDp))
                        }
                    }
                    DazhuFeatureKind.PLATFORM -> {
                        val pw = (el.widthMs * pxPerMs).coerceAtLeast(unit * 1.4f)
                        drawRoundRect(
                            color = Color(0xFF0F172A).copy(alpha = 0.94f),
                            topLeft = Offset(x, baseY - unit * 0.35f),
                            size = Size(pw, unit * 0.55f),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                        drawRoundRect(
                            color = modeAccent.copy(alpha = 0.94f),
                            topLeft = Offset(x, baseY - unit * 0.35f),
                            size = Size(pw, unit * 0.55f),
                            cornerRadius = CornerRadius(4.dp.toPx()),
                            style = Stroke(1.8.dp.toPx()),
                        )
                    }
                    DazhuFeatureKind.JUMP_PAD_YELLOW -> {
                        val nearFlare = if (abs(el.timeMs - now) < 70L) 0.45f else 0f
                        drawArc(
                            color = Color(0xFFFACC15).copy(alpha = 0.28f + nearFlare),
                            startAngle = 180f,
                            sweepAngle = 180f,
                            useCenter = true,
                            topLeft = Offset(x - unit * 0.65f, baseY - unit * 0.46f),
                            size = Size(unit * 1.3f, unit * 0.92f),
                        )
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
                        val orbCenter = Offset(x, baseY - unit * 0.5f)
                        val orbR = unit * (0.40f + audioEnergy * 0.08f)
                        val pulseR = orbR * (1.38f + sin(now * 0.012f) * 0.14f)
                        val nearFlare = if (abs(el.timeMs - now) < 70L) 0.35f else 0f
                        drawCircle(col.copy(alpha = 0.25f + nearFlare), radius = pulseR * 1.15f, center = orbCenter)
                        drawCircle(col.copy(alpha = 0.92f), radius = orbR, center = orbCenter)
                        drawCircle(Color.White, radius = pulseR, center = orbCenter, style = Stroke(1.8.dp.toPx()))
                    }
                    DazhuFeatureKind.SAWBLADE -> {
                        val c = Offset(x, baseY)
                        val r = unit * 0.68f
                        rotate((now * 0.38f) % 360f, pivot = c) {
                            for (i in 0 until 8) {
                                val a = i * (PI.toFloat() / 4f)
                                val tipX = c.x + cos(a) * r * 1.22f
                                val tipY = c.y + sin(a) * r * 1.22f
                                val leftX = c.x + cos(a - 0.22f) * r * 0.68f
                                val leftY = c.y + sin(a - 0.22f) * r * 0.68f
                                val rightX = c.x + cos(a + 0.22f) * r * 0.68f
                                val rightY = c.y + sin(a + 0.22f) * r * 0.68f
                                reusableSpikePath.reset()
                                reusableSpikePath.moveTo(leftX, leftY)
                                reusableSpikePath.lineTo(tipX, tipY)
                                reusableSpikePath.lineTo(rightX, rightY)
                                reusableSpikePath.close()
                                drawPath(reusableSpikePath, Color(0xFFFB7185))
                            }
                        }
                        drawCircle(Color(0xFF0E1324), radius = r * 0.72f, center = c)
                        drawCircle(Color.White.copy(alpha = 0.88f), radius = r * 0.72f, center = c, style = Stroke(twoDp))
                        rotate((-now * 0.22f) % 360f, pivot = c) {
                            drawCircle(Color(0xFFFB7185).copy(alpha = 0.6f), radius = r * 0.36f, center = c, style = Stroke(1.5.dp.toPx()))
                        }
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
                        val pTop = ceilingY + playH * 0.12f
                        val pH = playH * 0.76f
                        drawOval(
                            color = pCol.copy(alpha = 0.16f + audioEnergy * 0.10f),
                            topLeft = Offset(x - unit * 0.65f, pTop),
                            size = Size(unit * 1.3f, pH),
                        )
                        drawOval(
                            color = pCol.copy(alpha = 0.34f),
                            topLeft = Offset(x - unit * 0.42f, pTop),
                            size = Size(unit * 0.84f, pH),
                        )
                        drawOval(
                            color = pCol,
                            topLeft = Offset(x - unit * 0.42f, pTop),
                            size = Size(unit * 0.84f, pH),
                            style = Stroke(threeDp),
                        )
                        drawOval(
                            color = Color.White.copy(alpha = 0.75f),
                            topLeft = Offset(x - unit * 0.28f, pTop + pH * 0.08f),
                            size = Size(unit * 0.56f, pH * 0.84f),
                            style = Stroke(1.2.dp.toPx()),
                        )
                    }
                }
            }

            // Dual-pass neon ribbon / jagged 45-degree Wave trail behind vehicle
            if (trailPoints.size >= 2) {
                reusableTrailPath.reset()
                trailPoints.forEachIndexed { idx, elev ->
                    val frac = idx.toFloat() / (trailPoints.size - 1).coerceAtLeast(1)
                    val tx = playerX - (1f - frac) * (w * 0.24f)
                    val ty = groundY - elev * playH - unit * 0.48f
                    if (idx == 0) reusableTrailPath.moveTo(tx, ty) else reusableTrailPath.lineTo(tx, ty)
                }
                drawPath(
                    path = reusableTrailPath,
                    color = modeAccent.copy(alpha = if (currentMode == DazhuVehicleMode.WAVE) 0.42f else 0.24f),
                    style = Stroke(
                        width = if (currentMode == DazhuVehicleMode.WAVE) 10.dp.toPx() else 7.dp.toPx(),
                        cap = StrokeCap.Round,
                    ),
                )
                drawPath(
                    path = reusableTrailPath,
                    color = if (currentMode == DazhuVehicleMode.WAVE) Color.White.copy(alpha = 0.92f) else modeAccent.copy(alpha = 0.85f),
                    style = Stroke(
                        width = if (currentMode == DazhuVehicleMode.WAVE) 3.5.dp.toPx() else 2.6.dp.toPx(),
                        cap = StrokeCap.Round,
                    ),
                )
            }

            // Player vehicle icon (Cube / Ship / Wave Dart / UFO) with pitch tilt
            val playerCenter = Offset(playerX, groundY - playerElev * playH - unit * 0.50f)
            val vehicleCol = if (hitFlash > 0.1f) Color(0xFFF87171) else modeAccent
            val tiltDeg = if (trailPoints.size >= 2) {
                val delta = trailPoints.last() - trailPoints[trailPoints.lastIndex - 1]
                (-delta * 160f).coerceIn(-36f, 36f)
            } else 0f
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
                    rotate(tiltDeg, pivot = playerCenter) {
                        reusableDartPath.reset()
                        reusableDartPath.moveTo(playerCenter.x + unit * 0.56f, playerCenter.y)
                        reusableDartPath.lineTo(playerCenter.x - unit * 0.44f, playerCenter.y - unit * 0.40f)
                        reusableDartPath.lineTo(playerCenter.x - unit * 0.24f, playerCenter.y)
                        reusableDartPath.lineTo(playerCenter.x - unit * 0.44f, playerCenter.y + unit * 0.40f)
                        reusableDartPath.close()
                        drawPath(reusableDartPath, vehicleCol)
                        drawPath(reusableDartPath, Color.White, style = Stroke(twoDp))
                    }
                }
                DazhuVehicleMode.SHIP -> {
                    rotate(tiltDeg * 0.7f, pivot = playerCenter) {
                        if (isPressing) {
                            drawCircle(Color(0xFFFACC15).copy(alpha = 0.75f), radius = unit * 0.22f, center = Offset(playerCenter.x - unit * 0.62f, playerCenter.y))
                        }
                        drawRoundRect(
                            color = vehicleCol,
                            topLeft = Offset(playerCenter.x - unit * 0.55f, playerCenter.y - unit * 0.26f),
                            size = Size(unit * 1.1f, unit * 0.52f),
                            cornerRadius = CornerRadius(8.dp.toPx()),
                        )
                        drawCircle(Color.White, radius = unit * 0.24f, center = Offset(playerCenter.x + unit * 0.08f, playerCenter.y - unit * 0.24f))
                    }
                }
                DazhuVehicleMode.UFO -> {
                    rotate(tiltDeg * 0.35f, pivot = playerCenter) {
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
            } // end withTransform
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
        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .testTag("dazhu_vibe_pill"),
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
