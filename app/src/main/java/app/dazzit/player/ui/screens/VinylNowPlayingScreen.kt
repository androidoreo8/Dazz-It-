package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlin.math.min

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun VinylNowPlayingScreen(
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
    val sharedCtx = LocalSharedPlayerTransition.current
    // 33.3 RPM = 200 deg/sec; visual sweet-spot 72 deg/sec so artwork & grooves remain readable
    val platterAngle = rememberContinuousSpinAngle(
        isPlaying = uiState.isPlaying,
        degreesPerSecond = 72f,
        motionEnabled = motion.enabled,
        motionSpeed = motion.speed,
    )

    AnalogNowPlayingShell(
        uiState = uiState,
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

        val targetArmDeg = if (uiState.isPlaying) {
            // Sweeps gracefully from outer LP lead-in (20 deg) toward inner label (40 deg)
            20f + 20f * progress
        } else {
            -6f // Rest position on tonearm cradle
        }
        val armAngle by animateFloatAsState(
            targetValue = targetArmDeg,
            animationSpec = motion.smoothSpringSpec(),
            label = "vinylTonearmAngle",
        )

        val accent = MaterialTheme.colorScheme.primary
        val outline = MaterialTheme.colorScheme.outlineVariant

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val deckSize = min(maxWidth.value, maxHeight.value).dp.coerceAtMost(380.dp)
            Box(
                modifier = Modifier
                    .size(deckSize)
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF1D1B1A),
                                Color(0xFF121110),
                                Color(0xFF231E1A),
                            ),
                        ),
                    )
                    .border(1.5.dp, outline.copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                    .clickable(onClick = onTapStage)
                    .padding(14.dp)
                    .testTag("vinyl_turntable_stage"),
            ) {
                // Direct-Drive Rotating Strobe Platter & 12" LP Vinyl Grooves
                Box(
                    modifier = Modifier
                        .fillMaxSize(0.86f)
                        .align(Alignment.CenterStart),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationZ = platterAngle },
                    ) {
                        val r = size.minDimension * 0.5f
                        val c = Offset(size.width * 0.5f, size.height * 0.5f)

                        // Machined aluminum platter edge + strobe dots
                        drawCircle(Color(0xFF8C8D92), radius = r, center = c)
                        val dotRadius = r * 0.965f
                        for (i in 0 until 48) {
                            rotate(i * 7.5f, pivot = c) {
                                drawCircle(
                                    color = if (i % 2 == 0) Color(0xFF1A1A1C) else Color(0xFFDADCDF),
                                    radius = 1.4.dp.toPx(),
                                    center = Offset(c.x, c.y - dotRadius),
                                )
                            }
                        }

                        // Black Vinyl Disc
                        val discR = r * 0.92f
                        drawCircle(Color(0xFF0A0A0B), radius = discR, center = c)

                        // Specular light sheen wedge rotating across grooves
                        drawArc(
                            brush = Brush.sweepGradient(
                                0.0f to Color.Transparent,
                                0.08f to Color.White.copy(alpha = 0.14f),
                                0.16f to Color.Transparent,
                                0.50f to Color.Transparent,
                                0.58f to Color.White.copy(alpha = 0.10f),
                                0.66f to Color.Transparent,
                                1.0f to Color.Transparent,
                                center = c,
                            ),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = true,
                            topLeft = Offset(c.x - discR, c.y - discR),
                            size = androidx.compose.ui.geometry.Size(discR * 2f, discR * 2f),
                        )

                        // Concentric vinyl micro-grooves
                        val labelR = discR * 0.38f
                        var gr = labelR + 6.dp.toPx()
                        while (gr < discR - 3.dp.toPx()) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.07f),
                                radius = gr,
                                center = c,
                                style = Stroke(width = 0.7.dp.toPx()),
                            )
                            gr += 3.5.dp.toPx()
                        }
                    }

                    // Rotating Die-Cut Center Artwork Label + Spindle Puck
                    Box(
                        modifier = Modifier
                            .fillMaxSize(0.36f)
                            .graphicsLayer { rotationZ = platterAngle }
                            .then(artSharedMod)
                            .clip(CircleShape)
                            .border(2.dp, Color(0xFFE7DFD2).copy(alpha = 0.65f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        StitchTrackArtwork(
                            uri = track?.uri,
                            contentDescription = track?.title ?: "Vinyl record center label",
                            maxDimPx = 420,
                            modifier = Modifier.fillMaxSize(),
                        )
                        // Center Chrome Spindle
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFD5D7DC))
                                .border(2.dp, Color(0xFF151517), CircleShape),
                        )
                    }
                }

                // Articulated Metallic S-Tonearm & Cartridge Pivot
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val pivot = Offset(w * 0.87f, h * 0.20f)
                    val gimbalR = 16.dp.toPx()

                    // Gimbal base ring
                    drawCircle(Color(0xFF34353A), radius = gimbalR, center = pivot)
                    drawCircle(
                        Color(0xFF9EA2AB),
                        radius = gimbalR,
                        center = pivot,
                        style = Stroke(width = 1.5.dp.toPx()),
                    )

                    // Strobe Red Quartz Lock Lamp (bottom-left)
                    drawCircle(
                        color = if (uiState.isPlaying) Color(0xFFFF4B3E) else accent.copy(alpha = 0.4f),
                        radius = 4.dp.toPx(),
                        center = Offset(w * 0.08f, h * 0.90f),
                    )

                    rotate(armAngle, pivot = pivot) {
                        // Counterweight above pivot
                        drawLine(
                            color = Color(0xFFBFC4CE),
                            start = Offset(pivot.x, pivot.y - gimbalR * 1.4f),
                            end = Offset(pivot.x, pivot.y),
                            strokeWidth = 4.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(
                            color = Color(0xFF727680),
                            radius = 9.dp.toPx(),
                            center = Offset(pivot.x, pivot.y - gimbalR * 1.1f),
                        )

                        // S-Curve Aluminum Arm Wand
                        val armLen = h * 0.56f
                        val armPath = androidx.compose.ui.graphics.Path().apply {
                            moveTo(pivot.x, pivot.y)
                            cubicTo(
                                pivot.x - 10.dp.toPx(), pivot.y + armLen * 0.35f,
                                pivot.x + 8.dp.toPx(), pivot.y + armLen * 0.65f,
                                pivot.x - 12.dp.toPx(), pivot.y + armLen,
                            )
                        }
                        drawPath(
                            path = armPath,
                            color = Color(0xFFDADEE6),
                            style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round),
                        )

                        // Headshell & Cartridge Tip
                        val headTip = Offset(pivot.x - 12.dp.toPx(), pivot.y + armLen)
                        drawLine(
                            color = accent,
                            start = headTip,
                            end = Offset(headTip.x - 8.dp.toPx(), headTip.y + 12.dp.toPx()),
                            strokeWidth = 6.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // Quartz Pitch / RPM Badge (bottom-right)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF0E0E10).copy(alpha = 0.85f))
                        .border(1.dp, outline.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (uiState.isPlaying) "33⅓ RPM · LOCK" else "TONEARM REST",
                        style = MonoSmStyle,
                        color = if (uiState.isPlaying) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
