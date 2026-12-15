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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.LocalSharedPlayerTransition
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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
    val sharedCtx = LocalSharedPlayerTransition.current
    val leftReelAngle = rememberContinuousSpinAngle(
        isPlaying = uiState.isPlaying,
        degreesPerSecond = 88f,
        motionEnabled = motion.enabled,
        motionSpeed = motion.speed,
    )
    val rightReelAngle = rememberContinuousSpinAngle(
        isPlaying = uiState.isPlaying,
        degreesPerSecond = 112f,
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

        val shellSurface = MaterialTheme.colorScheme.surfaceContainerHighest
        val accent = MaterialTheme.colorScheme.primary
        val secondary = MaterialTheme.colorScheme.secondary
        val outline = MaterialTheme.colorScheme.outlineVariant

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .fillMaxWidth()
                    .clickable(onClick = onTapStage)
                    .testTag("cassette_deck_stage"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Translucent Type-IV Stereo Cassette Cartridge
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.56f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFF201D1A),
                                    Color(0xFF141210),
                                    Color(0xFF26211C),
                                ),
                            ),
                        )
                        .border(1.5.dp, outline.copy(alpha = 0.65f), RoundedCornerShape(18.dp))
                        .padding(14.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // J-Card Printed Label Header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color(0xFFF3E9D7),
                                            Color(0xFFE7DAC2),
                                        ),
                                    ),
                                )
                                .border(1.dp, Color(0xFFB5A38A), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            StitchTrackArtwork(
                                uri = track?.uri,
                                contentDescription = track?.title ?: "Cassette J-card cover",
                                maxDimPx = 256,
                                modifier = Modifier
                                    .size(40.dp)
                                    .then(artSharedMod)
                                    .clip(RoundedCornerShape(6.dp)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track?.title ?: "SIDE A · NO TAPE",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = Color(0xFF1E1A16),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track?.artist ?: "TYPE IV METAL · 70μs EQ",
                                    style = MonoSmStyle,
                                    color = Color(0xFF5A4E40),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(0xFF1E1A16))
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            ) {
                                val fmtTag = track?.let {
                                    "${it.codec.name} ${String.format(Locale.US, "%.1f", it.format.sampleRate / 1000f)}"
                                } ?: "METAL"
                                Text(
                                    text = fmtTag,
                                    style = MonoSmStyle,
                                    color = Color(0xFFF6D28B),
                                )
                            }
                        }

                        // Center Translucent Tape Window + Dynamic Supply/Take-up Spools
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = 8.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF0B0A09).copy(alpha = 0.86f))
                                .border(1.dp, outline.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                val leftCenter = Offset(w * 0.27f, h * 0.50f)
                                val rightCenter = Offset(w * 0.73f, h * 0.50f)
                                val maxSpoolR = (h * 0.45f).coerceAtLeast(18.dp.toPx())
                                val minSpoolR = (h * 0.20f).coerceAtLeast(10.dp.toPx())
                                val supplyR = minSpoolR + (maxSpoolR - minSpoolR) * (1f - progress)
                                val takeUpR = minSpoolR + (maxSpoolR - minSpoolR) * progress

                                // Magnetic tape ribbon path running over rollers
                                val tapePath = Path().apply {
                                    moveTo(leftCenter.x - supplyR * 0.5f, leftCenter.y + supplyR * 0.78f)
                                    lineTo(w * 0.18f, h * 0.88f)
                                    lineTo(w * 0.82f, h * 0.88f)
                                    lineTo(rightCenter.x + takeUpR * 0.5f, rightCenter.y + takeUpR * 0.78f)
                                }
                                drawPath(
                                    path = tapePath,
                                    color = Color(0xFF4A372B),
                                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                                )

                                // Dynamic wound tape pancakes
                                drawCircle(Color(0xFF2B201A), radius = supplyR, center = leftCenter)
                                drawCircle(
                                    color = Color(0xFF564234).copy(alpha = 0.5f),
                                    radius = supplyR * 0.86f,
                                    center = leftCenter,
                                    style = Stroke(width = 1.dp.toPx()),
                                )
                                drawCircle(Color(0xFF2B201A), radius = takeUpR, center = rightCenter)
                                drawCircle(
                                    color = Color(0xFF564234).copy(alpha = 0.5f),
                                    radius = takeUpR * 0.86f,
                                    center = rightCenter,
                                    style = Stroke(width = 1.dp.toPx()),
                                )

                                // Spinning 6-tooth white/amber hubs
                                val hubR = (h * 0.185f).coerceAtLeast(9.dp.toPx())
                                fun drawHub(center: Offset, angleDeg: Float) {
                                    drawCircle(Color(0xFFE7DFD2), radius = hubR, center = center)
                                    drawCircle(Color(0xFF141210), radius = hubR * 0.60f, center = center)
                                    rotate(angleDeg, pivot = center) {
                                        for (i in 0 until 6) {
                                            val rad = Math.toRadians((i * 60.0))
                                            val sx = (center.x + cos(rad) * hubR * 0.54f).toFloat()
                                            val sy = (center.y + sin(rad) * hubR * 0.54f).toFloat()
                                            val ex = (center.x + cos(rad) * hubR * 0.92f).toFloat()
                                            val ey = (center.y + sin(rad) * hubR * 0.92f).toFloat()
                                            drawLine(
                                                color = Color(0xFFE7DFD2),
                                                start = Offset(sx, sy),
                                                end = Offset(ex, ey),
                                                strokeWidth = 2.6.dp.toPx(),
                                                cap = StrokeCap.Round,
                                            )
                                        }
                                    }
                                    drawCircle(accent.copy(alpha = 0.7f), radius = hubR * 0.25f, center = center)
                                }

                                drawHub(leftCenter, leftReelAngle)
                                drawHub(rightCenter, rightReelAngle)

                                // Center window tick gauge
                                for (t in 0..8) {
                                    val tx = w * (0.39f + t * 0.0275f)
                                    val tickH = if (t % 2 == 0) 6.dp.toPx() else 3.dp.toPx()
                                    drawLine(
                                        color = Color(0xFFE7DFD2).copy(alpha = 0.45f),
                                        start = Offset(tx, h * 0.5f - tickH * 0.5f),
                                        end = Offset(tx, h * 0.5f + tickH * 0.5f),
                                        strokeWidth = 1.dp.toPx(),
                                    )
                                }
                            }
                        }

                        // Magnetic Head Bridge & Capstan Cutout
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(shellSurface.copy(alpha = 0.35f))
                                .border(1.dp, outline.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(outline))
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF9C9A96)))
                            Text(
                                text = if (uiState.isPlaying) "PLAY · 4.76 cm/s" else "PAUSE · HEAD ENGAGED",
                                style = MonoSmStyle,
                                color = accent,
                            )
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF9C9A96)))
                            Box(Modifier.size(8.dp).clip(CircleShape).background(outline))
                        }
                    }
                }

                // Dual LED VU Level Bar Strip underneath deck
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
                        .border(1.dp, outline.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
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
                        val activeSegs = if (uiState.isPlaying) {
                            val pulse = abs(sin(Math.toRadians((leftReelAngle * 2.3).toDouble()))).toFloat()
                            (8 + (pulse * 8f)).toInt().coerceIn(4, segs)
                        } else {
                            2
                        }
                        for (i in 0 until segs) {
                            val lit = i < activeSegs
                            val c = when {
                                i >= 15 -> Color(0xFFFF5252)
                                i >= 11 -> Color(0xFFFFC107)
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
                        text = if (uiState.isPlaying) "REC/PB" else "STBY",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
            }
        }
    }
}
