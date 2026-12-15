package app.dazzit.player.ui.screens

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.min

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun CdPlayerNowPlayingScreen(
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
    val discAngle = rememberContinuousSpinAngle(
        isPlaying = uiState.isPlaying,
        degreesPerSecond = 165f,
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

        val trackIdx = if (track != null) uiState.queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0) else 0
        val totalTracks = uiState.queue.size.coerceAtLeast(1)
        val accent = MaterialTheme.colorScheme.primary
        val outline = MaterialTheme.colorScheme.outlineVariant

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            val transportW = min(maxWidth.value, (maxHeight.value - 64f)).dp.coerceIn(200.dp, 350.dp)
            Column(
                modifier = Modifier
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .clickable(onClick = onTapStage)
                    .testTag("cd_player_stage"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Brushed Titanium Portable CD Deck Lid & Clear Disc Window
                Box(
                    modifier = Modifier
                        .size(transportW)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xFF282C33),
                                    Color(0xFF171A1F),
                                    Color(0xFF2D323A),
                                ),
                            ),
                        )
                        .border(1.5.dp, outline.copy(alpha = 0.7f), RoundedCornerShape(28.dp))
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Radial Laser Sled Track beneath disc window
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                        val innerR = size.minDimension * 0.16f
                        val outerR = size.minDimension * 0.44f
                        val sledX = c.x + innerR + (outerR - innerR) * progress

                        drawLine(
                            color = Color(0xFF565E6B),
                            start = Offset(c.x + innerR * 0.8f, c.y),
                            end = Offset(c.x + outerR, c.y),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        // Glowing optical pickup laser diode dot
                        drawCircle(
                            color = if (uiState.isPlaying) Color(0xFF50E3C2) else Color(0xFF6B7380),
                            radius = 5.dp.toPx(),
                            center = Offset(sledX, c.y),
                        )
                    }

                    // Spinning 120mm Prismatic Compact Disc + Printed Inner Label
                    Box(
                        modifier = Modifier
                            .fillMaxSize(0.88f)
                            .graphicsLayer { rotationZ = discAngle }
                            .clip(CircleShape)
                            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val r = size.minDimension * 0.5f
                            val c = Offset(size.width * 0.5f, size.height * 0.5f)

                            // Iridescent aluminum polycarbonate disc reflection
                            drawCircle(
                                brush = Brush.sweepGradient(
                                    0.00f to Color(0xFFD7E0EA),
                                    0.14f to Color(0xFF8BE2F4),
                                    0.28f to Color(0xFFE3C8FF),
                                    0.42f to Color(0xFFCDE3F5),
                                    0.58f to Color(0xFFA0F0DA),
                                    0.74f to Color(0xFFF6D9C7),
                                    0.90f to Color(0xFFD0DCEB),
                                    1.00f to Color(0xFFD7E0EA),
                                    center = c,
                                ),
                                radius = r,
                                center = c,
                            )

                            // Data pit tracks
                            drawCircle(
                                color = Color.White.copy(alpha = 0.35f),
                                radius = r * 0.78f,
                                center = c,
                                style = Stroke(width = 0.9.dp.toPx()),
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.24f),
                                radius = r * 0.60f,
                                center = c,
                                style = Stroke(width = 0.9.dp.toPx()),
                            )
                            // Translucent clamping ring
                            drawCircle(
                                color = Color(0xFFCFD6DF).copy(alpha = 0.55f),
                                radius = r * 0.30f,
                                center = c,
                            )
                        }

                        // Printed Artwork Ring on CD face
                        StitchTrackArtwork(
                            uri = track?.uri,
                            contentDescription = track?.title ?: "Compact disc artwork",
                            maxDimPx = 420,
                            modifier = Modifier
                                .fillMaxSize(0.56f)
                                .then(artSharedMod)
                                .clip(CircleShape)
                                .border(2.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                        )

                        // Center Clear Polycarbonate Hub + Magnetic Clamp Spindle
                        Box(
                            modifier = Modifier
                                .fillMaxSize(0.22f)
                                .clip(CircleShape)
                                .background(Color(0xFF1A1D22).copy(alpha = 0.85f))
                                .border(2.dp, Color(0xFFD9DEE6), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF8C94A0)),
                            )
                        }
                    }

                    // Top Cover Optical Clasp Pill
                    Text(
                        text = if (uiState.isPlaying) "CD-DA · 1×" else "DISC HOLD",
                        style = MonoSmStyle,
                        color = Color(0xFF50E3C2),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF101318).copy(alpha = 0.88f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                }

                // Backlit Monochrome Dot-Matrix LCD Readout
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF13221D))
                        .border(1.dp, Color(0xFF2B4B3F), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                        .testTag("cd_player_lcd"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = String.format(Locale.US, "TRK %02d/%02d", trackIdx + 1, totalTracks),
                        style = MonoMdStyle,
                        color = Color(0xFF7BFFCC),
                    )
                    Text(
                        text = track?.let {
                            "${it.codec.name} ${it.format.bitDepth}/${String.format(Locale.US, "%.1f", it.format.sampleRate / 1000f)}"
                        } ?: "NO DISC",
                        style = MonoSmStyle,
                        color = accent,
                    )
                    Text(
                        text = formatDurationMs(uiState.positionMs),
                        style = MonoMdStyle,
                        color = Color(0xFF7BFFCC),
                    )
                }
            }
        }
    }
}
