package app.dazzit.player.ui.screens

import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.TapeAlbumCoverMode
import app.dazzit.player.data.TapeMagneticColor
import app.dazzit.player.data.TapeReelColorMode
import app.dazzit.player.data.TapeReelFinish
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.hardware.UiSoundEngine
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.playerBackgroundStyled
import app.dazzit.player.ui.theme.rememberArtworkPalette
import app.dazzit.player.ui.theme.resolvePlayerElementColors
import coil.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.cos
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
 * Open Reel tape deck variation nested under Cassette Tape Player UI.
 * Features staggered clear flanged reels, area-conserving magnetic tape transfer coupled to the seekbar,
 * interactive reel mounting and head-threading (tap or drag), and clean-room mechanical foley cues.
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
    val context = LocalContext.current
    val adaptive = LocalDazzitAdaptive.current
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

    // Interactive mounting & threading state
    var left by remember { mutableStateOf(true) }
    var right by remember { mutableStateOf(true) }
    val reelsMounted = left && right
    var tapeThreaded by remember { mutableStateOf(true) }
    var threadDragProgress by remember { mutableFloatStateOf(1f) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekSliderFrac by remember { mutableFloatStateOf(0f) }

    val durationMs = uiState.durationMs.coerceAtLeast(1L)
    val liveProgress = (uiState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val progress = if (isSeeking) seekSliderFrac else liveProgress

    val lScale by animateFloatAsState(if (left) 1f else 0f, label = "supply")
    val rScale by animateFloatAsState(if (right) 1f else 0f, label = "takeup")
    val threadAnim by animateFloatAsState(
        targetValue = if (tapeThreaded) 1f else threadDragProgress.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 260f),
        label = "openReelThreadAnim",
    )

    val playSfx: (PlayerUiSfx) -> Unit = { sfx ->
        if (config.uiSoundsEnabled) {
            UiSoundEngine.playPlayerSfx(
                context = context,
                sfx = sfx,
                enabled = uiState.settings.playerUiSoundsEnabled && config.uiSoundsEnabled,
                channel = uiState.settings.playerUiSoundChannel,
                volume = uiState.settings.uiSoundVolume,
            )
        }
    }

    // Continuous angular rotation proportional to linear tape velocity / pack radius
    var supplyAngle by remember { mutableFloatStateOf(0f) }
    var takeupAngle by remember { mutableFloatStateOf(0f) }
    val activelySpinning = uiState.isPlaying && reelsMounted && tapeThreaded

    LaunchedEffect(activelySpinning, config.reelSpinSpeed, progress) {
        if (!activelySpinning) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val (lPack, rPack) = computeOpenReelRadii(progress, 0.36f, 0.90f)
                    val baseDegPerSec = 58f * config.reelSpinSpeed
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
            TapeReelFinish.BLACK_ANODIZED -> Color(0xFF282C33)
            TapeReelFinish.CHAMPAGNE_GOLD -> Color(0xFFD7BC7E)
            TapeReelFinish.POLISHED_CHROME -> Color(0xFFE9EEF5)
            TapeReelFinish.SMOKED_CLEAR -> Color(0xFF7B8594)
            TapeReelFinish.COPPER_BRONZE -> Color(0xFFC2825D)
            TapeReelFinish.TITANIUM_MATTE -> Color(0xFF9EA5AF)
        }
    }

    var lastTrack by remember { mutableStateOf(track?.id) }
    LaunchedEffect(track?.id) {
        val changed = lastTrack != null && lastTrack != track?.id
        lastTrack = track?.id
        if (changed) {
            tapeThreaded = false
            threadDragProgress = 0f
            playSfx(PlayerUiSfx.REEL_STOP)
            kotlinx.coroutines.delay(190)
            left = false
            right = false
            kotlinx.coroutines.delay(320)
            left = true
            right = true
            playSfx(PlayerUiSfx.REEL_MOUNT)
            kotlinx.coroutines.delay(240)
            tapeThreaded = true
            playSfx(PlayerUiSfx.REEL_THREAD)
        }
    }
    BoxWithConstraints(modifier.background(Brush.verticalGradient(listOf(Color(0xFF454950), Color(0xFF161719))))
        .pointerInput(left, right, tapeThreaded) {
            var start = Offset.Zero
            var travel = Offset.Zero
            detectDragGestures(
                onDragStart = { start = it; travel = Offset.Zero },
                onDragEnd = {
                    val w = size.width
                    val h = size.height
                    val radius = minOf(w * .23f, h * .30f)
                    val overLeft = (start - Offset(w * .25f, h * .36f)).getDistance() < radius
                    val overRight = (start - Offset(w * .75f, h * .36f)).getDistance() < radius
                    if (travel.getDistance() > 32.dp.toPx()) {
                        when {
                            tapeThreaded && start.y >= h * .36f -> {
                                tapeThreaded = false
                                threadDragProgress = 0f
                                playSfx(PlayerUiSfx.REEL_STOP)
                            }
                            !left && !right && kotlin.math.abs(travel.x) > 64.dp.toPx() -> {
                                if (travel.x > 0) onNext() else onPrevious()
                            }
                            !tapeThreaded && (overLeft || overRight) -> {
                                if (overLeft) left = !left else right = !right
                                playSfx(PlayerUiSfx.REEL_MOUNT)
                            }
                            reelsMounted && !tapeThreaded -> {
                                tapeThreaded = true
                                playSfx(PlayerUiSfx.REEL_THREAD)
                            }
                        }
                    }
                },
                onDrag = { change, delta -> change.consume(); travel += delta },
            )
        }) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                val reelRadius = minOf(w * .23f, h * .30f)
                val supplyCenter = Offset(w * .25f, h * .36f)
                val takeupCenter = Offset(w * .75f, h * .36f)
                    val headY = h * 0.77f
                    val guideLeft = Offset(w * 0.24f, headY - reelRadius * 0.08f)
                    val headCenter = Offset(w * 0.46f, headY)
                    val guideRight = Offset(w * 0.65f, headY - reelRadius * 0.08f)

                    val (leftPackRatio, rightPackRatio) = computeOpenReelRadii(
                        progress = progress,
                        minRadius = 0.36f,
                        maxRadius = 0.86f,
                    )
                    val leftPackR = reelRadius * leftPackRatio
                    val rightPackR = reelRadius * rightPackRatio

                    // Subtle deck recess shadows
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.42f),
                        radius = reelRadius * 1.06f,
                        center = supplyCenter + Offset(0f, 10f),
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.42f),
                        radius = reelRadius * 1.06f,
                        center = takeupCenter + Offset(0f, 10f),
                    )

                    // Draw magnetic tape path from supply pack through chrome guides & magnetic head to take-up
                    val tFactor = threadAnim.coerceIn(0f, 1f)
                    val tapePath = Path().apply {
                        moveTo(supplyCenter.x - leftPackR * 0.85f, supplyCenter.y + leftPackR * 0.45f)
                        val midL = Offset(
                            guideLeft.x,
                            guideLeft.y * tFactor + (supplyCenter.y + leftPackR * 0.5f) * (1f - tFactor),
                        )
                        val midH = Offset(
                            headCenter.x,
                            headCenter.y * tFactor + ((supplyCenter.y + takeupCenter.y) * 0.52f) * (1f - tFactor),
                        )
                        val midR = Offset(
                            guideRight.x,
                            guideRight.y * tFactor + (takeupCenter.y + rightPackR * 0.5f) * (1f - tFactor),
                        )
                        lineTo(midL.x, midL.y)
                        lineTo(midH.x, midH.y)
                        lineTo(midR.x, midR.y)
                        lineTo(takeupCenter.x - rightPackR * 0.72f, takeupCenter.y + rightPackR * 0.68f)
                    }
                    drawPath(
                        path = tapePath,
                        color = tapeColor.copy(alpha = tFactor),
                        style = Stroke(width = 4.5f, cap = StrokeCap.Round),
                    )
                    drawPath(
                        path = tapePath,
                color = Color.White.copy(alpha = .16f * tFactor),
                        style = Stroke(width = 1.2f, cap = StrokeCap.Round),
                    )

                    // Magnetic head block & chrome tension guides
                    drawRoundRect(
                        color = Color(0xFF1A1D22),
                        topLeft = Offset(headCenter.x - 28f, headCenter.y - 16f),
                        size = Size(56f, 34f),
                        cornerRadius = CornerRadius(6f, 6f),
                    )
                    drawRoundRect(
                        color = Color(0xFFD6DCE4),
                        topLeft = Offset(headCenter.x - 20f, headCenter.y - 12f),
                        size = Size(40f, 12f),
                        cornerRadius = CornerRadius(3f, 3f),
                    )
                    // Tension LED indicator (green when threaded & playing, amber when unthreaded)
                    drawCircle(
                        color = when {
                            activelySpinning -> Color(0xFF4ADE80)
                            tapeThreaded && reelsMounted -> Color(0xFFFBBF24)
                            else -> Color(0xFFEF4444)
                        },
                        radius = 6f,
                        center = Offset(guideLeft.x + 26f, headY - 22f),
                    )
                    // Chrome guide rollers
                    listOf(guideLeft, guideRight).forEach { pos ->
                        drawCircle(color = Color(0xFF20242B), radius = 12f, center = pos)
                        drawCircle(color = Color(0xFFD2D8E2), radius = 8f, center = pos)
                        drawCircle(color = Color(0xFF48505C), radius = 3.5f, center = pos)
                    }

                    // Draw Supply & Take-Up Flanged Reels
                if (lScale > .01f) drawOpenReelSpool(
                    center = supplyCenter,
                    outerRadius = reelRadius * lScale,
                    tapeRadius = leftPackR * lScale,
                        angleDeg = supplyAngle,
                        metalBase = baseMetal,
                        tapeColor = tapeColor,
                        finish = config.reelFinish,
                        accent = elementColors.primaryAccent,
                    )
                if (rScale > .01f) drawOpenReelSpool(
                    center = takeupCenter,
                    outerRadius = reelRadius * rScale,
                    tapeRadius = rightPackR * rScale,
                        angleDeg = takeupAngle,
                        metalBase = baseMetal,
                        tapeColor = tapeColor,
                        finish = config.reelFinish,
                        accent = elementColors.primaryAccent,
                    )
                }

        if (lScale > .01f) {
            val labelSize = minOf(maxWidth * .23f, maxHeight * .30f) * .56f * lScale
            Box(
                modifier = Modifier.offset(maxWidth * .25f - labelSize / 2, maxHeight * .36f - labelSize / 2)
                    .size(labelSize).clip(CircleShape),
            ) {
                        if (!track?.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = upgradeYouTubeArtworkUrl(track?.coverUrl.orEmpty()),
                                contentDescription = track?.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            StitchTrackArtwork(
                                uri = track?.uri,
                                contentDescription = track?.title,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
    }
}

private fun DrawScope.drawOpenReelSpool(
    center: Offset,
    outerRadius: Float,
    tapeRadius: Float,
    angleDeg: Float,
    metalBase: Color,
    tapeColor: Color,
    finish: TapeReelFinish,
    accent: Color,
) {
    val isClear = finish == TapeReelFinish.SMOKED_CLEAR
    // Magnetic tape pack visible beneath flange
    drawCircle(
        color = tapeColor,
        radius = tapeRadius.coerceIn(outerRadius * 0.28f, outerRadius * 0.92f),
        center = center,
    )
    // Subtle concentric tape winding sheen lines
    val windSteps = 4
    for (i in 1..windSteps) {
        val r = outerRadius * 0.34f + (tapeRadius - outerRadius * 0.34f) * (i / windSteps.toFloat())
        if (r > outerRadius * 0.34f) {
            drawCircle(
                color = Color.White.copy(alpha = 0.08f),
                radius = r,
                center = center,
                style = Stroke(width = 1.2f),
            )
        }
    }

    // Rotating 3-spoke flanged reel
    rotate(degrees = angleDeg, pivot = center) {
        // Outer flange rim
        drawCircle(
            color = if (isClear) metalBase.copy(alpha = 0.42f) else metalBase.copy(alpha = 0.92f),
            radius = outerRadius,
            center = center,
            style = Stroke(width = outerRadius * 0.14f),
        )
        // Metallic flange bevel highlight
        drawCircle(
            color = Color.White.copy(alpha = if (isClear) 0.28f else 0.42f),
            radius = outerRadius * 1.06f,
            center = center,
            style = Stroke(width = 2f),
        )
        // 3 classic trapezoidal cut-out spokes
        for (i in 0..2) {
            val baseAngle = (i * 120.0) * PI / 180.0
            val spread = 0.38
            val innerR = outerRadius * 0.30f
            val outerR = outerRadius * 0.95f
            val spoke = Path().apply {
                moveTo(center.x + (cos(baseAngle - spread * 0.7) * innerR).toFloat(), center.y + (sin(baseAngle - spread * 0.7) * innerR).toFloat())
                lineTo(center.x + (cos(baseAngle - spread) * outerR).toFloat(), center.y + (sin(baseAngle - spread) * outerR).toFloat())
                lineTo(center.x + (cos(baseAngle + spread) * outerR).toFloat(), center.y + (sin(baseAngle + spread) * outerR).toFloat())
                lineTo(center.x + (cos(baseAngle + spread * 0.7) * innerR).toFloat(), center.y + (sin(baseAngle + spread * 0.7) * innerR).toFloat())
                close()
            }
            drawPath(
                path = spoke,
                color = if (isClear) metalBase.copy(alpha = 0.36f) else metalBase.copy(alpha = 0.90f),
            )
            drawPath(
                path = spoke,
                color = Color.White.copy(alpha = 0.22f),
                style = Stroke(width = 1.4f),
            )
        }
        // Center NAB metal locking hub + 3-tooth spindle
        drawCircle(
            color = metalBase,
            radius = outerRadius * 0.33f,
            center = center,
        )
        drawCircle(
            color = Color(0xFF1A1E25),
            radius = outerRadius * 0.14f,
            center = center,
        )
        // Hexagonal classic spindle tooth indicator
        for (k in 0..5) {
            val a = (k * 60.0) * PI / 180.0
            drawCircle(
                color = accent.copy(alpha = 0.75f),
                radius = outerRadius * 0.025f,
                center = Offset(
                    center.x + (cos(a) * outerRadius * 0.11f).toFloat(),
                    center.y + (sin(a) * outerRadius * 0.11f).toFloat(),
                ),
            )
        }
    }
}
