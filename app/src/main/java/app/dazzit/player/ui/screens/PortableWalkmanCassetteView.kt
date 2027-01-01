package app.dazzit.player.ui.screens

import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.rounded.Fullscreen
import app.dazzit.player.ui.components.rememberDeckLight
import app.dazzit.player.ui.components.deckGrain
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.CassettePlayerConfig
import app.dazzit.player.data.TapeAlbumCoverMode
import app.dazzit.player.data.TapeReelColorMode
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.computeRealisticTapePackState
import app.dazzit.player.ui.components.drawCustomizedTapeSpoolAndHexHub
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoSmStyle
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Portable two-tone metallic Walkman cassette player variation, tailored for full-bleed
 * landscape handheld play and compact portrait deck staging.
 */
@Composable
internal fun PortableWalkmanCassetteDeck(
    uiState: DazzitUiState,
    cassetteCfg: CassettePlayerConfig,
    leftReelDeg: () -> Float,
    rightReelDeg: () -> Float,
    progress: Float,
    isFullscreenLandscape: Boolean,
    onTogglePlayPause: () -> Unit,
    onStopAndReset: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateEq: () -> Unit,
    onToggleLyrics: () -> Unit,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
    playRequested: Boolean = uiState.isPlaying,
    swapping: Boolean = false,
) {
    val emitSfx = LocalPlayerUiSfx.current
    val colorScheme = MaterialTheme.colorScheme
    val track = uiState.activeTrack
    val deckLight = rememberDeckLight(uiState.activeTrack)
    val durationMs = uiState.durationMs.coerceAtLeast(1L)
    val clampedProgress = progress.coerceIn(0f, 1f)

    // Upper chassis brushed anodized teal (or tinted to album art / custom color)
    val baseTeal = when (cassetteCfg.reelColorMode) {
        TapeReelColorMode.MATCH_ALBUM_ART -> lerp(Color(0xFF285C6F), colorScheme.primary, 0.34f)
        TapeReelColorMode.CUSTOM -> lerp(Color(0xFF285C6F), Color(cassetteCfg.customReelColorArgb), 0.42f)
        TapeReelColorMode.NATURAL -> Color(0xFF2A5E72)
    }
    val tealLight = lerp(baseTeal, Color(0xFF5D9AB0), 0.28f)
    val tealDark = lerp(baseTeal, Color(0xFF132D38), 0.36f)
    val deckSilverTop = Color(0xFFA7ACB2)
    val deckSilverBottom = Color(0xFF81878F)

    val motion = app.dazzit.player.ui.theme.LocalDazzitMotion.current
    val deepPerf = app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val animateMotion = motion.enabled && !deepPerf
    val playGlowAlpha by animateFloatAsState(
        targetValue = if (playRequested) 0.92f else 0.35f,
        animationSpec = if (animateMotion) motion.microSpringSpec() else androidx.compose.animation.core.snap(),
        label = "walkmanPlayGlow",
    )

    var scrubbingProgress by remember { mutableStateOf<Float?>(null) }
    var pendingSeekFrac by remember { mutableStateOf<Float?>(null) }
    var pendingSeekSetAtMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(track?.id) {
        scrubbingProgress = null
        pendingSeekFrac = null
        pendingSeekSetAtMs = 0L
    }
    LaunchedEffect(clampedProgress, pendingSeekFrac, pendingSeekSetAtMs) {
        val target = pendingSeekFrac ?: return@LaunchedEffect
        if (kotlin.math.abs(clampedProgress - target) <= 0.025f) {
            pendingSeekFrac = null
            return@LaunchedEffect
        }
        val elapsedSinceSeek = android.os.SystemClock.elapsedRealtime() - pendingSeekSetAtMs
        val remaining = (900L - elapsedSinceSeek).coerceAtLeast(0L)
        if (remaining > 0L) {
            kotlinx.coroutines.delay(remaining)
        }
        if (pendingSeekFrac == target) {
            pendingSeekFrac = null
        }
    }
    val effectiveProgress = (scrubbingProgress ?: pendingSeekFrac ?: clampedProgress).coerceIn(0f, 1f)
    val packState = remember(effectiveProgress) { computeRealisticTapePackState(effectiveProgress) }

    val scope = rememberCoroutineScope()
    val shakeOffsetPx = remember { Animatable(0f) }
    val ejectProgress = remember { Animatable(0f) } // 0 = seated, 1 = ejected out
    val tapeSwapDir = remember { mutableFloatStateOf(1f) }
    var shakeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var ejectJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val ejectGen = remember { object { var value = 0L } }
    var lastObservedTransitionId by remember { mutableLongStateOf(uiState.trackTransitionEvent.eventId) }
    var lastBoundarySfxMs by remember { mutableLongStateOf(0L) }

    fun triggerBoundaryShake() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastBoundarySfxMs >= 260L) {
            lastBoundarySfxMs = now
            emitSfx(PlayerUiSfx.CASSETTE_SEEK_RESIST)
        }
        if (!animateMotion) return
        shakeJob?.cancel()
        shakeJob = scope.launch {
            shakeOffsetPx.knock(-12f)
        }
    }

    fun launchEjectSwapAnimation(direction: Float) {
        ejectGen.value += 1L
        val myGen = ejectGen.value
        ejectJob?.cancel()
        tapeSwapDir.floatValue = direction
        emitSfx(PlayerUiSfx.CASSETTE_KEY_EJECT)
        emitSfx(PlayerUiSfx.CASSETTE_DOOR_UNLATCH)
        if (!animateMotion) {
            emitSfx(PlayerUiSfx.CASSETTE_TAPE_SLIDE)
            emitSfx(PlayerUiSfx.CASSETTE_TAPE_SEAT)
            emitSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
            return
        }
        ejectJob = scope.launch {
            ejectProgress.animateTo(1f, motion.microSpringSpec())
            if (ejectGen.value != myGen) return@launch
            emitSfx(PlayerUiSfx.CASSETTE_TAPE_SLIDE)
            kotlinx.coroutines.delay(motion.duration(95).toLong())
            if (ejectGen.value != myGen) return@launch
            emitSfx(PlayerUiSfx.CASSETTE_TAPE_SEAT)
            ejectProgress.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 360f))
            if (ejectGen.value != myGen) return@launch
            emitSfx(PlayerUiSfx.CASSETTE_DOOR_LATCH)
        }
    }

    // Play eject/swap animation identically for manual skips, bottom UI switches, AND natural auto-advance.
    LaunchedEffect(uiState.trackTransitionEvent.eventId) {
        val nextId = uiState.trackTransitionEvent.eventId
        if (nextId > lastObservedTransitionId) {
            lastObservedTransitionId = nextId
            launchEjectSwapAnimation(uiState.trackTransitionEvent.direction.toFloat().coerceIn(-1f, 1f))
        }
    }

    val elapsedText = remember(scrubbingProgress, pendingSeekFrac, uiState.positionMs, durationMs) {
        val shownMs = when {
            scrubbingProgress != null -> (scrubbingProgress!! * durationMs).toLong()
            pendingSeekFrac != null -> (pendingSeekFrac!! * durationMs).toLong()
            else -> uiState.positionMs
        }
        val totalSec = (shownMs / 1000L).coerceAtLeast(0L)
        String.format(Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
    }

    val containerModifier = if (isFullscreenLandscape) {
        modifier
            .fillMaxSize()
            .background(Color(0xFF0B0D10))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("portable_walkman_landscape_root")
    } else {
        modifier
            .fillMaxWidth()
            .aspectRatio(1.58f)
            .then(
                immersiveDevice { size ->
                    val body = Rect(0f, 0f, size.width, size.height)
                    ImmersiveDevice(body, { roundedRectOutline(body, 26.dp.toPx()) })
                },
            )
            .testTag("portable_walkman_deck_stage")
    }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.Center,
    ) {
        // Outer dark rubberized handheld Walkman shell with boundary shake physics
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationX = shakeOffsetPx.value }
                .shadow(16.dp, RoundedCornerShape(26.dp)),
            shape = RoundedCornerShape(26.dp),
            color = Color(0xFF16191E),
            border = BorderStroke(2.dp, Color(0xFF343B45)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp)
                    .clip(RoundedCornerShape(21.dp)),
            ) {
                // ---- UPPER ANODIZED TEAL CASSETTE DOOR HOUSING (58% height) ----
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.58f)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(tealLight, baseTeal, tealDark),
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    // Subtle brushed metal micro-grain & corner Phillips screws for skeuomorphic depth
                    Canvas(modifier = Modifier.matchParentSize()) {
                        deckGrain(deckLight, brushed = true)
                        val grainCount = 26
                        for (i in 0 until grainCount) {
                            val y = size.height * (i.toFloat() / grainCount)
                            drawLine(
                                color = if (i % 2 == 0) Color.White.copy(alpha = 0.025f) else Color.Black.copy(alpha = 0.03f),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 1f,
                            )
                        }
                        if (cassetteCfg.showMicroScrews) {
                            val inset = 9.dp.toPx()
                            val r = 3.2.dp.toPx()
                            val pts = listOf(
                                Offset(inset, inset),
                                Offset(size.width - inset, inset),
                                Offset(inset, size.height - inset),
                                Offset(size.width - inset, size.height - inset),
                            )
                            pts.forEach { p ->
                                drawCircle(Color(0xFF0E1418).copy(alpha = 0.58f), radius = r + 1f, center = p)
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        listOf(Color(0xFFCAD4DC), Color(0xFF4F5A63)),
                                        center = p - Offset(r * 0.3f, r * 0.3f),
                                        radius = r * 1.4f,
                                    ),
                                    radius = r,
                                    center = p,
                                )
                                drawLine(
                                    color = Color(0xFF1B2228),
                                    start = Offset(p.x - r * 0.6f, p.y),
                                    end = Offset(p.x + r * 0.6f, p.y),
                                    strokeWidth = 1.1f,
                                )
                                drawLine(
                                    color = Color(0xFF1B2228),
                                    start = Offset(p.x, p.y - r * 0.6f),
                                    end = Offset(p.x, p.y + r * 0.6f),
                                    strokeWidth = 1.1f,
                                )
                            }
                        }
                    }

                    // Top bezel row: power LED jewel & interactive eject trigger (Dazzit wordmark removed)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(start = 10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (uiState.isPlaying) Color(0xFFFF7A26) else Color(0xFF3A444D)),
                            )
                        }

                        Surface(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 32.dp)
                                .then(immersiveButton())
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onSkipNext()
                                }
                                .testTag("walkman_eject_btn"),
                            shape = RoundedCornerShape(8.dp),
                            color = Color.Black.copy(alpha = 0.28f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.20f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Eject,
                                    contentDescription = "Eject tape and skip to next track",
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "EJECT",
                                    style = MonoSmStyle.copy(fontSize = 8.sp, fontWeight = FontWeight.Bold),
                                    color = Color.White.copy(alpha = 0.84f),
                                )
                            }
                        }
                    }

                    // Main horizontal cassette viewport + right side EQ button
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = 24.dp, bottom = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Large recessed glass cassette viewport (clipToBounds keeps ejected tape cleanly cut off)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(14.dp))
                                .clipToBounds()
                                .background(Color(0xFF14181D))
                                .border(
                                    width = 2.dp,
                                    brush = Brush.verticalGradient(
                                        listOf(
                                            Color.Black.copy(alpha = 0.78f),
                                            Color.White.copy(alpha = 0.36f),
                                        ),
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .pointerInput(Unit) {
                                    var dragAccum = 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = { dragAccum = 0f },
                                        onHorizontalDrag = { _, dx -> dragAccum += dx },
                                        onDragEnd = {
                                            // Reversed swipe: left = next/forward skip, right = previous/reverse skip.
                                            if (dragAccum <= -64f) onSkipNext()
                                            else if (dragAccum >= 64f) onSkipPrevious()
                                        },
                                    )
                                }
                                .testTag("walkman_cassette_viewport"),
                        ) {
                            // Optional Full Cover artwork backdrop inside cassette shell
                            if (cassetteCfg.albumCoverMode == TapeAlbumCoverMode.FULL_COVER ||
                                cassetteCfg.albumCoverMode == TapeAlbumCoverMode.WHOLE_REEL
                            ) {
                                StitchTrackArtwork(
                                    uri = track?.uri,
                                    contentDescription = null,
                                    maxDimPx = 420,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(12.dp)),
                                )
                                app.dazzit.player.ui.components.ArtworkVideoLayer(Modifier.clip(RoundedCornerShape(12.dp)), corner = 12.dp)
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color(0xFF0E1216).copy(alpha = 0.64f)),
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val ej = ejectProgress.value
                                        translationY = -ej * size.height * 0.96f
                                        translationX = ej * tapeSwapDir.floatValue * size.width * 0.24f
                                        rotationZ = ej * tapeSwapDir.floatValue * 4.5f
                                        alpha = (1f - ej * 0.45f).coerceIn(0f, 1f)
                                    },
                            ) {
                                // Top cream paper cassette label strip (handwritten marker aesthetic)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(0.36f)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color(0xFFE7E8EC), Color(0xFFD2D5DC))
                                            )
                                        )
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    // Side "A" circular badge
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .border(1.2.dp, Color(0xFF1F2329), CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "A",
                                            style = MonoSmStyle.copy(
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                            ),
                                            color = Color(0xFF1F2329),
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text = (track?.album?.takeIf { it.isNotBlank() && it != "Local Storage" }
                                                ?: track?.title ?: "SIDE A — TAPE DECK").uppercase(Locale.US),
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = FontWeight.Black,
                                                fontStyle = FontStyle.Italic,
                                                fontFamily = FontFamily.SansSerif,
                                                letterSpacing = 0.7.sp,
                                            ),
                                            color = Color(0xFF16191F),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = track?.artist ?: "Dazzit Portable",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontStyle = FontStyle.Italic,
                                            ),
                                            color = Color(0xFF2F353F),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (cassetteCfg.albumCoverMode == TapeAlbumCoverMode.CENTER &&
                                        (track?.uri != null || (track != null && uiState.settings.trackArtworkVideoEnabled))
                                    ) {
                                        val label = RoundedCornerShape(4.dp)
                                        Box(Modifier.size(26.dp).clip(label).border(0.8.dp, Color.Black.copy(alpha = 0.2f), label)) {
                                            StitchTrackArtwork(
                                                uri = track?.uri,
                                                coverUrl = track?.coverUrl.orEmpty(),
                                                contentDescription = null,
                                                maxDimPx = 96,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            app.dazzit.player.ui.components.ArtworkVideoLayer(corner = 4.dp)
                                        }
                                    }
                                }

                                // Lower transparent smoked tape reel bay with both spinning hexagonal hubs
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(0.64f),
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val w = size.width
                                        val h = size.height
                                        val leftCenter = Offset(w * 0.28f, h * 0.52f)
                                        val rightCenter = Offset(w * 0.72f, h * 0.52f)
                                        val hubR = (minOf(w * 0.14f, h * 0.34f)).coerceAtLeast(10f)
                                        val maxSpoolR = (minOf(w * 0.24f, h * 0.50f)).coerceAtLeast(hubR + 6f)

                                        deckGrain(deckLight, recessed = true)
                                        // Horizontal clear tape bridge line connecting spools
                                        drawLine(
                                            color = Color.White.copy(alpha = 0.14f),
                                            start = Offset(w * 0.04f, h * 0.22f),
                                            end = Offset(w * 0.96f, h * 0.22f),
                                            strokeWidth = 1f,
                                        )
                                        drawLine(
                                            color = Color.White.copy(alpha = 0.10f),
                                            start = Offset(w * 0.04f, h * 0.78f),
                                            end = Offset(w * 0.96f, h * 0.78f),
                                            strokeWidth = 1f,
                                        )

                                        // Left supply reel + right take-up reel with 6-tooth hexagonal splines
                                        drawCustomizedTapeSpoolAndHexHub(
                                            textureEnabled = deckLight != null,
                                            center = leftCenter,
                                            hubR = hubR,
                                            maxSpoolR = maxSpoolR,
                                            packFraction = packState.supplyPackFraction,
                                            leaderOnly = packState.supplyLeaderOnly,
                                            angleDeg = leftReelDeg(),
                                            reelFinish = cassetteCfg.reelFinish,
                                            reelColorMode = cassetteCfg.reelColorMode,
                                            customReelColorArgb = cassetteCfg.customReelColorArgb,
                                            albumAccent = colorScheme.primary,
                                            tapeColor = cassetteCfg.tapeColor,
                                            outlineColor = Color(0xFF93A1B0),
                                            leaderBlend = packState.supplyLeaderBlend,
                                        )
                                        drawCustomizedTapeSpoolAndHexHub(
                                            textureEnabled = deckLight != null,
                                            center = rightCenter,
                                            hubR = hubR,
                                            maxSpoolR = maxSpoolR,
                                            packFraction = packState.takeUpPackFraction,
                                            leaderOnly = packState.takeUpLeaderOnly,
                                            angleDeg = rightReelDeg(),
                                            reelFinish = cassetteCfg.reelFinish,
                                            reelColorMode = cassetteCfg.reelColorMode,
                                            customReelColorArgb = cassetteCfg.customReelColorArgb,
                                            albumAccent = colorScheme.primary,
                                            tapeColor = cassetteCfg.tapeColor,
                                            outlineColor = Color(0xFF93A1B0),
                                            leaderBlend = packState.takeUpLeaderBlend,
                                        )

                                        // Subtle diagonal glass glare overlay across viewport
                                        val glarePath = Path().apply {
                                            moveTo(w * 0.08f, 0f)
                                            lineTo(w * 0.30f, 0f)
                                            lineTo(w * 0.14f, h)
                                            lineTo(0f, h)
                                            close()
                                        }
                                        drawPath(
                                            path = glarePath,
                                            brush = Brush.linearGradient(
                                                colors = listOf(
                                                    Color.White.copy(alpha = 0.12f),
                                                    Color.Transparent,
                                                ),
                                            ),
                                        )
                                    }

                                    // Clean glass edge (removed stray "I" and "NORMAL" markings)
                                }
                            }
                        }

                        // Right bezel recessed EQ / Tone button ("|||")
                        Surface(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .then(immersiveButton())
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    emitSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                    onNavigateEq()
                                }
                                .testTag("walkman_eq_button"),
                            shape = RoundedCornerShape(10.dp),
                            color = tealDark.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
                                Icon(
                                    imageVector = Icons.Filled.Equalizer,
                                    contentDescription = "Open equalizer",
                                    tint = Color.White.copy(alpha = 0.90f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    // Bottom-left teal bezel track caption (just like reference image)
                    Text(
                        text = buildString {
                            append(track?.title ?: "No Track Loaded")
                            val artist = track?.artist?.takeIf { it.isNotBlank() && it != "Unknown Artist" }
                            if (artist != null) append(" — $artist")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(end = 60.dp),
                    )
                }

                // ---- LOWER BRUSHED SILVER-ALUMINUM MECHANICAL DECK (42% height) ----
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.42f)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(deckSilverTop, deckSilverBottom),
                            )
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // Top mechanical seek slider rail with ribbed aluminum thumb + amber VOLUME LED meter
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            // Micro VOLUME label + interactive amber LED strip
                            Column(
                                modifier = Modifier.width(66.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "VOLUME",
                                    style = MonoSmStyle.copy(
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                    ),
                                    color = Color(0xFF2A2F36),
                                )
                                var volWidthPx by remember { mutableFloatStateOf(1f) }
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(10.dp)
                                        .then(immersiveButton())
                                        .onSizeChanged { volWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                                        .pointerInput(Unit) {
                                            detectTapGestures { offset ->
                                                onVolumeChange((offset.x / volWidthPx).coerceIn(0f, 1f))
                                            }
                                        }
                                        .pointerInput(Unit) {
                                            detectHorizontalDragGestures { change, _ ->
                                                change.consume()
                                                onVolumeChange((change.position.x / volWidthPx).coerceIn(0f, 1f))
                                            }
                                        }
                                        .testTag("walkman_volume_led_bar"),
                                ) {
                                    val segments = 12
                                    val gap = 2f
                                    val segW = (size.width - gap * (segments - 1)) / segments
                                    val litCount = (uiState.volume.coerceIn(0f, 1f) * segments).toInt()
                                    for (i in 0 until segments) {
                                        val isLit = i < litCount
                                        drawRoundRect(
                                            color = if (isLit) Color(0xFFFF7A1A) else Color(0xFF3E434A),
                                            topLeft = Offset(i * (segW + gap), 1f),
                                            size = Size(segW, size.height - 2f),
                                            cornerRadius = CornerRadius(2f, 2f),
                                        )
                                    }
                                }
                            }

                            // Mechanical horizontal seek slider rail
                            var railWidthPx by remember { mutableFloatStateOf(1f) }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                                    .then(immersiveButton())
                                    .onSizeChanged { railWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                                    .pointerInput(durationMs) {
                                        detectTapGestures { pos ->
                                            val frac = (pos.x / railWidthPx).coerceIn(0f, 1f)
                                            pendingSeekFrac = frac
                                            pendingSeekSetAtMs = android.os.SystemClock.elapsedRealtime()
                                            onSeekTo((frac * durationMs).toLong())
                                        }
                                    }
                                    .pointerInput(durationMs) {
                                        detectHorizontalDragGestures(
                                            onDragStart = { pos ->
                                                scrubbingProgress = (pos.x / railWidthPx).coerceIn(0f, 1f)
                                            },
                                            onHorizontalDrag = { change, _ ->
                                                change.consume()
                                                val raw = change.position.x / railWidthPx
                                                if (raw <= 0f || raw >= 1f) {
                                                    triggerBoundaryShake()
                                                } else {
                                                    emitSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
                                                }
                                                scrubbingProgress = raw.coerceIn(0f, 1f)
                                            },
                                            onDragEnd = {
                                                val target = scrubbingProgress
                                                scrubbingProgress = null
                                                if (target != null) {
                                                    pendingSeekFrac = target
                                                    pendingSeekSetAtMs = android.os.SystemClock.elapsedRealtime()
                                                    onSeekTo((target * durationMs).toLong())
                                                }
                                            },
                                            onDragCancel = { scrubbingProgress = null },
                                        )
                                    }
                                    .testTag("walkman_seek_rail"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val cy = size.height * 0.5f
                                    // Recessed black slider groove
                                    drawLine(
                                        color = Color(0xFF1A1E24),
                                        start = Offset(6f, cy),
                                        end = Offset(size.width - 6f, cy),
                                        strokeWidth = 6f,
                                        cap = StrokeCap.Round,
                                    )
                                    // Warm amber active rail trace
                                    val thumbX = 12f + (size.width - 24f) * effectiveProgress
                                    drawLine(
                                        color = Color(0xFFE06D22),
                                        start = Offset(6f, cy),
                                        end = Offset(thumbX, cy),
                                        strokeWidth = 3f,
                                        cap = StrokeCap.Round,
                                    )
                                    // Ribbed metallic thumb slider
                                    val thumbW = 16.dp.toPx()
                                    val thumbH = 20.dp.toPx()
                                    drawRoundRect(
                                        brush = Brush.verticalGradient(
                                            listOf(Color(0xFFDCE0E5), Color(0xFF7B8189)),
                                        ),
                                        topLeft = Offset(thumbX - thumbW * 0.5f, cy - thumbH * 0.5f),
                                        size = Size(thumbW, thumbH),
                                        cornerRadius = CornerRadius(4f, 4f),
                                    )
                                    drawRoundRect(
                                        color = Color(0xFF2A2E35),
                                        topLeft = Offset(thumbX - thumbW * 0.5f, cy - thumbH * 0.5f),
                                        size = Size(thumbW, thumbH),
                                        cornerRadius = CornerRadius(4f, 4f),
                                        style = Stroke(width = 1.2f),
                                    )
                                    // Vertical grip ridges on slider thumb
                                    for (r in -1..1) {
                                        val rx = thumbX + r * 3.2.dp.toPx()
                                        drawLine(
                                            color = Color(0xFF3A4048),
                                            start = Offset(rx, cy - thumbH * 0.30f),
                                            end = Offset(rx, cy + thumbH * 0.30f),
                                            strokeWidth = 1.2f,
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom row: 6 tactile beveled Walkman keys + glossy OLED status pill
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Sideways the deck fills the screen and has no dock to hold this button.
                            val artwork = app.dazzit.player.ui.components.LocalArtworkEntry.current
                            if (isFullscreenLandscape && artwork != null) {
                                WalkmanTactileButton(
                                    icon = Icons.Rounded.Fullscreen,
                                    contentDescription = "Fullscreen artwork and lyrics",
                                    testTag = "artwork_fullscreen",
                                    onClick = artwork.open,
                                    modifier = Modifier.focusRequester(artwork.focus).weight(1f),
                                )
                            }
                            WalkmanTactileButton(
                                icon = Icons.Filled.Settings,
                                contentDescription = "Settings",
                                testTag = "walkman_btn_settings",
                                onClick = {
                                    emitSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                    onNavigateSettings()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            WalkmanTactileButton(
                                icon = Icons.Filled.LibraryMusic,
                                contentDescription = "Library and queue",
                                testTag = "walkman_btn_library",
                                onClick = {
                                    emitSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                    onNavigateLibrary()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            val currentPosMs by rememberUpdatedState(uiState.positionMs)
                            val currentDurMs by rememberUpdatedState(durationMs)
                            val latestScrub by rememberUpdatedState(scrubbingProgress)
                            // Coalesce hold-seek locally and commit once on release to eliminate AudioTrack buffer buzzing.
                            WalkmanTactileButton(
                                icon = Icons.Filled.FastRewind,
                                contentDescription = "Previous track (hold to rewind)",
                                testTag = "walkman_btn_prev",
                                onClick = {
                                    emitSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                    onSkipPrevious()
                                },
                                onHoldSeekStep = { stepIndex ->
                                    val baseMs = latestScrub?.let { (it * currentDurMs).toLong() } ?: currentPosMs
                                    val delta = if (stepIndex > 6) -4500L else -2500L
                                    val nextMs = baseMs + delta
                                    if (nextMs <= 0L) {
                                        scrubbingProgress = 0f
                                        triggerBoundaryShake()
                                    } else {
                                        emitSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
                                        scrubbingProgress = (nextMs.toFloat() / currentDurMs.toFloat()).coerceIn(0f, 1f)
                                    }
                                },
                                onHoldSeekEnd = {
                                    val target = latestScrub
                                    scrubbingProgress = null
                                    if (target != null) {
                                        pendingSeekFrac = target
                                        pendingSeekSetAtMs = android.os.SystemClock.elapsedRealtime()
                                        onSeekTo((target * currentDurMs).toLong())
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            WalkmanTactileButton(
                                icon = Icons.Filled.FastForward,
                                contentDescription = "Next track (hold to fast-forward)",
                                testTag = "walkman_btn_next",
                                onClick = {
                                    emitSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                    onSkipNext()
                                },
                                onHoldSeekStep = { stepIndex ->
                                    val baseMs = latestScrub?.let { (it * currentDurMs).toLong() } ?: currentPosMs
                                    val delta = if (stepIndex > 6) 4500L else 2500L
                                    val nextMs = baseMs + delta
                                    if (nextMs >= currentDurMs) {
                                        scrubbingProgress = 1f
                                        triggerBoundaryShake()
                                    } else {
                                        emitSfx(PlayerUiSfx.CASSETTE_SEEK_CHATTER)
                                        scrubbingProgress = (nextMs.toFloat() / currentDurMs.toFloat()).coerceIn(0f, 1f)
                                    }
                                },
                                onHoldSeekEnd = {
                                    val target = latestScrub
                                    scrubbingProgress = null
                                    if (target != null) {
                                        pendingSeekFrac = target
                                        pendingSeekSetAtMs = android.os.SystemClock.elapsedRealtime()
                                        onSeekTo((target * currentDurMs).toLong())
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            WalkmanTactileButton(
                                icon = Icons.Filled.Stop,
                                contentDescription = "Stop playback",
                                testTag = "walkman_btn_stop",
                                onClick = {
                                    emitSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                    ejectGen.value += 1L
                                    ejectJob?.cancel()
                                    scope.launch { ejectProgress.snapTo(0f) }
                                    onStopAndReset()
                                },
                                modifier = Modifier.weight(1f),
                            )
                            // Signature Glowing Translucent Amber-Orange Play Key
                            WalkmanTactileButton(
                                icon = Icons.Filled.PlayArrow,
                                contentDescription = if (playRequested && !swapping) "Pause" else "Play",
                                testTag = "walkman_btn_play",
                                isAmberPlayKey = true,
                                amberGlowAlpha = playGlowAlpha,
                                onClick = {
                                    emitSfx(PlayerUiSfx.CASSETTE_KEY_PLAY)
                                    onTogglePlayPause()
                                },
                                modifier = Modifier.weight(1.12f),
                            )

                            // Glossy black OLED mini display pill (elapsed time + lyrics toggle)
                            Surface(
                                modifier = Modifier
                                    .width(74.dp)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .then(immersiveButton())
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        emitSfx(PlayerUiSfx.CASSETTE_KEY_STOP)
                                        onToggleLyrics()
                                    }
                                    .testTag("walkman_oled_pill"),
                                shape = RoundedCornerShape(16.dp),
                                color = Color(0xFF0E1014),
                                border = BorderStroke(1.2.dp, Color(0xFF393E47)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = elapsedText,
                                        style = MonoSmStyle.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = Color(0xFFF3F6FA),
                                        maxLines = 1,
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Lyrics,
                                            contentDescription = "Toggle lyrics",
                                            tint = if (uiState.showLyrics) Color(0xFFFF9B3D) else Color(0xFF8BE2FF),
                                            modifier = Modifier.size(11.dp),
                                        )
                                        Text(
                                            text = uiState.activeTrack?.codec?.name ?: "TAPE",
                                            style = MonoSmStyle.copy(fontSize = 8.sp),
                                            color = Color(0xFF9EA6B2),
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WalkmanTactileButton(
    icon: ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isAmberPlayKey: Boolean = false,
    amberGlowAlpha: Float = 0.5f,
    onHoldSeekStep: ((Int) -> Unit)? = null,
    onHoldSeekEnd: (() -> Unit)? = null,
) {
    val bgBrush = if (isAmberPlayKey) {
        Brush.verticalGradient(
            listOf(
                Color(0xFF9E3B10).copy(alpha = 0.92f),
                Color(0xFF561B06),
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(Color(0xFF3A3F49), Color(0xFF1A1D22))
        )
    }
    val borderColor = if (isAmberPlayKey) {
        Color(0xFFFF9838).copy(alpha = 0.55f + amberGlowAlpha * 0.35f)
    } else {
        Color.White.copy(alpha = 0.18f)
    }
    val iconTint = if (isAmberPlayKey) {
        Color(0xFFFFBE5C).copy(alpha = 0.72f + amberGlowAlpha * 0.28f)
    } else {
        Color(0xFFE7ECF2)
    }
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnHold by rememberUpdatedState(onHoldSeekStep)
    val currentOnHoldEnd by rememberUpdatedState(onHoldSeekEnd)

    val interactionMod = if (onHoldSeekStep != null) {
        Modifier.pointerInput(testTag) {
            kotlinx.coroutines.coroutineScope {
                detectTapGestures(
                    onPress = {
                        var holding = false
                        val holdJob = launch {
                            kotlinx.coroutines.delay(280L)
                            holding = true
                            var step = 0
                            while (true) {
                                currentOnHold?.invoke(step++)
                                kotlinx.coroutines.delay(140L)
                            }
                        }
                        val released = tryAwaitRelease()
                        holdJob.cancel()
                        if (holding) {
                            currentOnHoldEnd?.invoke()
                        } else if (released) {
                            currentOnClick()
                        }
                    },
                )
            }
        }
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .then(immersiveButton())
            .shadow(4.dp, RoundedCornerShape(10.dp))
            .clip(RoundedCornerShape(10.dp))
            .background(bgBrush)
            .border(1.2.dp, borderColor, RoundedCornerShape(10.dp))
            .then(interactionMod)
            .semantics { this.contentDescription = contentDescription }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        if (isAmberPlayKey) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFFF8C24).copy(alpha = amberGlowAlpha * 0.48f),
                                Color.Transparent,
                            )
                        )
                    ),
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(19.dp),
        )
    }
}
