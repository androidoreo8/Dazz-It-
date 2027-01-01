package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dazzit.player.data.CassetteDeckLayout
import app.dazzit.player.data.PlayerUiStyle
import app.dazzit.player.data.UserSettings
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.widget.scene
import app.dazzit.player.widget.stillOpenReel
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun PlayerUiLivePreviewCard(
    style: PlayerUiStyle,
    settings: UserSettings,
    track: LibraryTrack?,
    isPlaying: Boolean,
    isMechanismOpen: Boolean,
    onTogglePlay: () -> Unit,
    onToggleMechanism: () -> Unit,
) {
    val motion = LocalDazzitMotion.current
    val colorScheme = MaterialTheme.colorScheme
    val spinDeg by rememberContinuousSpinAngle(
        isPlaying = isPlaying && !isMechanismOpen,
        degreesPerSecond = when (style) {
            PlayerUiStyle.VINYL -> 66.67f * (settings.vinylPlayerConfig.platterRpm / 33.3f)
            PlayerUiStyle.CD_PLAYER, PlayerUiStyle.CD_TRAY -> 185f
            PlayerUiStyle.CASSETTE -> 96f * settings.cassettePlayerConfig.reelSpinSpeed
            else -> 0f
        },
        motionEnabled = motion.enabled,
        motionSpeed = motion.speed,
    )
    val mechProgress by animateFloatAsState(
        targetValue = if (isMechanismOpen) 1f else 0f,
        animationSpec = motion.smoothSpringSpec(),
        label = "studioPreviewMech",
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("player_studio_preview"),
        shape = RoundedCornerShape(22.dp),
        color = colorScheme.surfaceContainerHigh.cardVeil(0.85f),
        border = androidx.compose.foundation.BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Live Preview Canvas Stage
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(216.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colorScheme.surfaceContainerLowest,
                                colorScheme.surfaceContainer,
                            ),
                        ),
                    )
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val previewStageScale = when (style) {
                    PlayerUiStyle.DEFAULT -> settings.defaultPlayerConfig.uiSize * settings.defaultPlayerConfig.uiScale
                    PlayerUiStyle.COVERFLOW -> settings.coverFlowPlayerConfig.uiSize * settings.coverFlowPlayerConfig.uiScale
                    PlayerUiStyle.CASSETTE -> settings.cassettePlayerConfig.uiSize * settings.cassettePlayerConfig.uiScale
                    PlayerUiStyle.VINYL -> settings.vinylPlayerConfig.uiSize * settings.vinylPlayerConfig.uiScale
                    PlayerUiStyle.CD_PLAYER -> settings.cdPlayerConfig.uiSize * settings.cdPlayerConfig.uiScale
                    PlayerUiStyle.CD_TRAY -> settings.cdTrayPlayerConfig.uiSize * settings.cdTrayPlayerConfig.uiScale
                    PlayerUiStyle.DAZU_OSU -> 1f
                    PlayerUiStyle.DAZHU_GD -> 1f
                    PlayerUiStyle.APPLE_MUSIC, PlayerUiStyle.SPECTRUM -> 1f
                }.coerceIn(0.55f, 1.15f)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = previewStageScale
                            scaleY = previewStageScale
                        },
                    contentAlignment = Alignment.Center,
                ) {
                when (style) {
                    PlayerUiStyle.SPECTRUM -> Text("Live spectrum bars", color = colorScheme.onSurfaceVariant)

                    PlayerUiStyle.DEFAULT -> {
                        val cfg = settings.defaultPlayerConfig
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colorScheme.primary.copy(alpha = cfg.ambientBackdropAlpha * 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size((134f * cfg.artworkScale).coerceIn(84f, 172f).dp)
                                    .clip(RoundedCornerShape(cfg.artworkCornerDp.dp))
                                    .border(1.5.dp, colorScheme.primary.copy(alpha = 0.55f), RoundedCornerShape(cfg.artworkCornerDp.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                StitchTrackArtwork(
                                    uri = track?.uri,
                                    coverUrl = track?.coverUrl.orEmpty(),
                                    contentDescription = "Default player preview",
                                    maxDimPx = 280,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (cfg.showArtworkWaveOverlay) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp)
                                            .align(Alignment.BottomCenter)
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Transparent, colorScheme.primary.copy(alpha = 0.35f)),
                                                ),
                                            ),
                                    )
                                }
                            }
                            if (cfg.showCodecBadge) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colorScheme.primaryContainer)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                ) {
                                    Text("FLAC · 96k", style = MonoSmStyle, color = colorScheme.onPrimaryContainer)
                                }
                            }
                        }
                    }

                    PlayerUiStyle.COVERFLOW -> {
                        val cfg = settings.coverFlowPlayerConfig
                        val cardSize = (cfg.coverSizeDp * 0.42f).coerceIn(76f, 128f).dp
                        val density = LocalDensity.current
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colorScheme.secondary.copy(alpha = cfg.ambientBackdropAlpha * 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy((-14).dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(-1, 0, 1).forEach { slot ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(
                                            modifier = Modifier
                                                .size(if (slot == 0) cardSize else cardSize * 0.78f)
                                                .graphicsLayer {
                                                    cameraDistance = 12f * density.density
                                                    rotationY = -slot * cfg.sideTiltDeg
                                                    alpha = if (slot == 0) 1f else 0.72f
                                                }
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colorScheme.surfaceContainerHighest)
                                                .border(
                                                    1.dp,
                                                    if (slot == 0) colorScheme.primary else colorScheme.outlineVariant,
                                                    RoundedCornerShape(10.dp),
                                                ),
                                        ) {
                                            StitchTrackArtwork(
                                                uri = track?.uri,
                                                coverUrl = track?.coverUrl.orEmpty(),
                                                contentDescription = "Flow preview tile",
                                                maxDimPx = 220,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        if (cfg.showReflection) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .width(if (slot == 0) cardSize else cardSize * 0.78f)
                                                    .height(16.dp)
                                                    .graphicsLayer {
                                                        alpha = cfg.reflectionAlpha
                                                    }
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(
                                                        Brush.verticalGradient(
                                                            listOf(colorScheme.primary.copy(alpha = 0.45f), Color.Transparent),
                                                        ),
                                                    ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.CASSETTE -> if (settings.cassettePlayerConfig.deckLayout == CassetteDeckLayout.OPEN_REEL) {
                        OpenReelStillPreview(isPlaying)
                    } else {
                        val cfg = settings.cassettePlayerConfig
                        val density = LocalDensity.current
                        Column(
                            modifier = Modifier
                                .width(228.dp)
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            if (cfg.showWalkmanKeys) {
                                // Flush top-edge Walkman piano keys (no wrapper pill)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp)
                                        .height(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.Bottom,
                                ) {
                                    listOf(1f, 1.35f, 1f, 1f, 1f).forEachIndexed { idx, weightVal ->
                                        val isPressed = (idx == 1 && isPlaying) || (idx == 4 && isMechanismOpen)
                                        Box(
                                            modifier = Modifier
                                                .weight(weightVal)
                                                .height(if (isPressed) 9.dp else 13.dp)
                                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                                .background(
                                                    when {
                                                        idx == 4 && isMechanismOpen -> colorScheme.tertiary
                                                        idx == 1 && isPlaying -> colorScheme.primary
                                                        else -> colorScheme.surfaceContainerHighest
                                                    },
                                                )
                                                .border(
                                                    0.8.dp,
                                                    colorScheme.outlineVariant,
                                                    RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                                                ),
                                        )
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(132.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                // Recessed Walkman bay + pure-hardware cassette shell
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colorScheme.surfaceContainerLowest)
                                        .border(1.2.dp, colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                        .padding(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                translationY = -mechProgress * 6f
                                            }
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colorScheme.surfaceContainerHigh)
                                            .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                            .padding(6.dp),
                                    ) {
                                        if (cfg.windowArtOpacity > 0.01f) {
                                            StitchTrackArtwork(
                                                uri = track?.uri,
                                                coverUrl = track?.coverUrl.orEmpty(),
                                                contentDescription = null,
                                                maxDimPx = 220,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .alpha(cfg.windowArtOpacity),
                                            )
                                        }
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            // Top 2/3 primary + 1/3 tertiary accent stripe + LED
                                            val stripeH = 3.dp.toPx()
                                            val stripeW = size.width * 0.80f
                                            drawRoundRect(
                                                color = colorScheme.primary,
                                                topLeft = Offset(8.dp.toPx(), 2.dp.toPx()),
                                                size = Size(stripeW * 0.66f, stripeH),
                                                cornerRadius = CornerRadius(stripeH * 0.5f),
                                            )
                                            drawRoundRect(
                                                color = colorScheme.tertiary,
                                                topLeft = Offset(8.dp.toPx() + stripeW * 0.68f, 2.dp.toPx()),
                                                size = Size(stripeW * 0.32f, stripeH),
                                                cornerRadius = CornerRadius(stripeH * 0.5f),
                                            )
                                            drawCircle(
                                                color = if (isPlaying) colorScheme.primary else colorScheme.outlineVariant,
                                                radius = 2.dp.toPx(),
                                                center = Offset(size.width - 10.dp.toPx(), 3.5.dp.toPx()),
                                            )
                                            if (cfg.showMicroScrews) {
                                                val ins = 4.dp.toPx()
                                                listOf(
                                                    Offset(ins, ins),
                                                    Offset(size.width - ins, ins),
                                                    Offset(ins, size.height - ins),
                                                    Offset(size.width - ins, size.height - ins),
                                                ).forEach { pt ->
                                                    drawCircle(colorScheme.outlineVariant, 2.dp.toPx(), pt)
                                                }
                                            }
                                            // Smoked acrylic center window + 8-spoke toothed hubs
                                            val winTop = size.height * 0.22f
                                            val winH = size.height * 0.52f
                                            drawRoundRect(
                                                color = Color(0xFF0A0F12).copy(alpha = 0.72f),
                                                topLeft = Offset(size.width * 0.08f, winTop),
                                                size = Size(size.width * 0.84f, winH),
                                                cornerRadius = CornerRadius(6.dp.toPx()),
                                            )
                                            val cL = Offset(size.width * 0.31f, winTop + winH * 0.5f)
                                            val cR = Offset(size.width * 0.69f, winTop + winH * 0.5f)
                                            val hubR = 12.dp.toPx()
                                            listOf(cL to spinDeg, cR to spinDeg * 1.15f).forEach { (c, ang) ->
                                                drawCircle(colorScheme.surfaceContainerLowest, hubR * 1.38f, c)
                                                drawCircle(colorScheme.onSurface.copy(alpha = 0.88f), hubR, c, style = Stroke(1.8.dp.toPx()))
                                                rotate(ang, pivot = c) {
                                                    for (i in 0 until 8) {
                                                        val rad = Math.toRadians(i * 45.0)
                                                        drawLine(
                                                            colorScheme.primary,
                                                            Offset((c.x + cos(rad) * hubR * 0.35f).toFloat(), (c.y + sin(rad) * hubR * 0.35f).toFloat()),
                                                            Offset((c.x + cos(rad) * hubR * 0.86f).toFloat(), (c.y + sin(rad) * hubR * 0.86f).toFloat()),
                                                            strokeWidth = 1.6.dp.toPx(),
                                                        )
                                                    }
                                                }
                                            }
                                            // Pure-hardware bottom trapezoid bridge
                                            drawRoundRect(
                                                color = colorScheme.surfaceContainerLowest.copy(alpha = 0.82f),
                                                topLeft = Offset(size.width * 0.18f, size.height * 0.80f),
                                                size = Size(size.width * 0.64f, size.height * 0.18f),
                                                cornerRadius = CornerRadius(3.dp.toPx()),
                                            )
                                        }
                                    }
                                }
                                // Bottom-hinged bezeled cassette door
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            cameraDistance = 12f * density.density
                                            transformOrigin = TransformOrigin(0.5f, 1.0f)
                                            rotationX = -mechProgress * 56f
                                            alpha = 1f - mechProgress * 0.38f
                                        }
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colorScheme.surface.copy(alpha = 0.16f))
                                        .border(
                                            1.dp,
                                            colorScheme.outlineVariant.copy(alpha = 0.55f),
                                            RoundedCornerShape(14.dp),
                                        ),
                                )
                            }
                            if (cfg.showVuMeter) {
                                Spacer(Modifier.height(5.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(14.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(colorScheme.surfaceContainer)
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text("VU", style = MonoSmStyle, color = colorScheme.primary)
                                    repeat(10) { idx ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(
                                                    if (isPlaying && idx < 7) colorScheme.secondary
                                                    else colorScheme.outlineVariant.copy(alpha = 0.35f),
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.VINYL -> {
                        val cfg = settings.vinylPlayerConfig
                        Box(
                            modifier = Modifier.size(182.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Bezel-free 12" vinyl disc directly on bare stage (optional strobe ticks)
                            if (cfg.showStrobeTicks) {
                                Canvas(modifier = Modifier.size(168.dp)) {
                                    val c = Offset(size.width * 0.5f, size.height * 0.5f)
                                    val r = size.minDimension * 0.5f
                                    for (i in 0 until 48) {
                                        rotate(i * 7.5f, pivot = c) {
                                            drawLine(
                                                colorScheme.onSurface.copy(alpha = 0.20f),
                                                Offset(c.x, c.y - r + 1.dp.toPx()),
                                                Offset(c.x, c.y - r + 4.dp.toPx()),
                                                strokeWidth = 1.dp.toPx(),
                                            )
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(156.dp)
                                    .clip(CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                // Rotating pressed vinyl + center label
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { rotationZ = spinDeg }
                                        .clip(CircleShape)
                                        .background(Color(0xFF0B0F10)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (cfg.fullDiscArtwork) {
                                        StitchTrackArtwork(
                                            uri = track?.uri,
                                            coverUrl = track?.coverUrl.orEmpty(),
                                            contentDescription = "Full-disc vinyl preview",
                                            maxDimPx = 300,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .alpha(cfg.artworkOpacity.coerceIn(0.10f, 1.0f)),
                                        )
                                    }
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val c = Offset(size.width * 0.5f, size.height * 0.5f)
                                        val r = size.minDimension * 0.5f
                                        val sheen = cfg.grooveSheenIntensity
                                        var gr = r * 0.36f
                                        while (gr < r - 2.5.dp.toPx()) {
                                            drawCircle(
                                                Color.White.copy(alpha = (0.07f * sheen).coerceIn(0f, 0.25f)),
                                                radius = gr,
                                                center = c,
                                                style = Stroke(0.75.dp.toPx()),
                                            )
                                            gr += 3.5.dp.toPx()
                                        }
                                    }
                                    if (!cfg.fullDiscArtwork) {
                                        Box(
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(CircleShape)
                                                .border(1.5.dp, colorScheme.outlineVariant, CircleShape),
                                        ) {
                                            StitchTrackArtwork(
                                                uri = track?.uri,
                                                coverUrl = track?.coverUrl.orEmpty(),
                                                contentDescription = "Vinyl label preview",
                                                maxDimPx = 180,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .alpha(cfg.artworkOpacity.coerceIn(0.10f, 1.0f)),
                                            )
                                        }
                                    }
                                }
                                // Stationary anisotropic specular sheen + chrome center spindle
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val sheen = cfg.grooveSheenIntensity
                                    drawCircle(
                                        brush = Brush.sweepGradient(
                                            0.0f to Color.Transparent,
                                            0.12f to Color.White.copy(alpha = (0.14f * sheen).coerceIn(0f, 0.28f)),
                                            0.26f to Color.Transparent,
                                            0.62f to Color.White.copy(alpha = (0.12f * sheen).coerceIn(0f, 0.24f)),
                                            0.78f to Color.Transparent,
                                            1.0f to Color.Transparent,
                                        ),
                                    )
                                    drawCircle(
                                        color = colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        style = Stroke(1.dp.toPx()),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(colorScheme.surfaceContainerHighest)
                                        .border(1.dp, colorScheme.outline, CircleShape),
                                )
                            }
                            // The same tonearm the player draws, so its finish and style show here first.
                            val accents = listOf(colorScheme.primary, colorScheme.secondary, colorScheme.tertiary)
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val pivot = Offset(size.width * 0.84f, size.height * 0.20f)
                                val scale = size.height * 0.62f / 222f
                                for (shadow in listOf(true, false)) {
                                    val at = if (shadow) pivot + Offset(2.dp.toPx(), 3.dp.toPx()) else pivot
                                    rotate(if (isPlaying) 30f else 4f, pivot = at) {
                                        drawTonearmGeometry(
                                            pivot = at,
                                            scale = scale,
                                            primaryAccent = accents[0],
                                            secondaryAccent = accents[1],
                                            tertiaryAccent = accents[2],
                                            isPlaying = isPlaying,
                                            shadowOnly = shadow,
                                            isStraight = cfg.tonearmStyle == app.dazzit.player.data.VinylTonearmStyle.STYLE_2_EDGE_STRAIGHT,
                                            tonearmFinish = cfg.tonearmFinish,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.APPLE_MUSIC -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.verticalGradient(
                                        0f to colorScheme.primary.copy(alpha = 0.55f),
                                        0.62f to colorScheme.surfaceContainerHighest,
                                        1f to Color(0xFF0A0C12),
                                    ),
                                ),
                        ) {
                            StitchTrackArtwork(
                                uri = track?.uri,
                                coverUrl = track?.coverUrl.orEmpty(),
                                contentDescription = "Dazzle style preview",
                                maxDimPx = 320,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(142.dp)
                                    .align(Alignment.TopCenter),
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(100.dp)
                                    .align(Alignment.BottomCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.45f to Color(0xFF0B0D14).copy(alpha = 0.85f),
                                            1f to Color(0xFF07080C),
                                        ),
                                    ),
                                contentAlignment = Alignment.BottomStart,
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = track?.title ?: "Edge-to-Edge Artwork",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Progressive Blur · Ambient Backdrop",
                                        style = MonoSmStyle,
                                        color = Color.White.copy(alpha = 0.72f),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    PlayerUiStyle.CD_PLAYER -> {
                        val cfg = settings.cdPlayerConfig
                        val density = LocalDensity.current
                        Box(
                            modifier = Modifier.size(182.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Circular Discman chassis
                            Box(
                                modifier = Modifier
                                    .size(164.dp)
                                    .clip(CircleShape)
                                    .background(colorScheme.surfaceContainerHigh)
                                    .border(1.5.dp, colorScheme.outlineVariant, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(modifier = Modifier.size(138.dp)) {
                                    CompactDiscSurfaceContent(
                                        track = track,
                                        spinAngleDeg = { spinDeg },
                                        fullDiscArtwork = cfg.fullDiscArtwork,
                                        rainbowSheenIntensity = cfg.rainbowSheenIntensity,
                                        artworkOpacity = cfg.artworkOpacity,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                // Stationary horizontal right-half optical laser sled glow
                                if (cfg.showLaserBeam && isPlaying && !isMechanismOpen) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val laserPos = Offset(size.width * 0.72f, size.height * 0.50f)
                                        drawCircle(
                                            color = colorScheme.primary.copy(alpha = 0.28f),
                                            radius = 9.dp.toPx(),
                                            center = laserPos,
                                        )
                                        drawCircle(
                                            color = colorScheme.primary,
                                            radius = 2.6.dp.toPx(),
                                            center = laserPos,
                                        )
                                    }
                                }
                                // Bottom-hinged circular smoked-glass lid (opens forward toward viewer)
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            cameraDistance = 12f * density.density
                                            transformOrigin = TransformOrigin(0.5f, 1.0f)
                                            rotationX = -mechProgress * 58f
                                            translationY = mechProgress * 6f
                                            alpha = 1f - mechProgress * 0.30f
                                        }
                                        .clip(CircleShape)
                                        .background(colorScheme.surface.copy(alpha = cfg.lidTintAlpha))
                                        .border(
                                            1.dp,
                                            colorScheme.outlineVariant.copy(alpha = 0.65f),
                                            CircleShape,
                                        ),
                                )
                            }
                            // Straddling bottom-edge pill console (#discman-keys)
                            if (cfg.showDiscmanKeys) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(y = (-2).dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colorScheme.surfaceContainerLowest)
                                        .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(999.dp))
                                        .padding(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                                ) {
                                    repeat(4) { idx ->
                                        Box(
                                            modifier = Modifier
                                                .width(24.dp)
                                                .height(14.dp)
                                                .clip(
                                                    RoundedCornerShape(
                                                        topStart = if (idx == 0) 999.dp else 3.dp,
                                                        bottomStart = if (idx == 0) 999.dp else 3.dp,
                                                        topEnd = if (idx == 3) 999.dp else 3.dp,
                                                        bottomEnd = if (idx == 3) 999.dp else 3.dp,
                                                    ),
                                                )
                                                .background(
                                                    if (idx == 1 && isPlaying) colorScheme.primary
                                                    else colorScheme.surfaceContainerHighest,
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.CD_TRAY -> {
                        val cfg = settings.cdTrayPlayerConfig
                        val panY = if (cfg.autoPanOnTrayOpen) -mechProgress * 18f else 0f
                        Box(
                            modifier = Modifier
                                .size(width = 166.dp, height = 160.dp)
                                .graphicsLayer { translationY = panY },
                            contentAlignment = Alignment.Center,
                        ) {
                            // Hi-Fi Deck Chassis
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colorScheme.surfaceContainerHigh)
                                    .border(1.2.dp, colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
                            )
                            // Extending Tray Carriage
                            Box(
                                modifier = Modifier
                                    .size(134.dp)
                                    .offset { IntOffset(0, (mechProgress * 56f).roundToInt()) }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colorScheme.surfaceContainer)
                                    .border(
                                        1.dp,
                                        colorScheme.outlineVariant.copy(alpha = if (isMechanismOpen) 0.85f else 0.45f),
                                        RoundedCornerShape(12.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(modifier = Modifier.size(116.dp)) {
                                    CompactDiscSurfaceContent(
                                        track = track,
                                        spinAngleDeg = { spinDeg },
                                        fullDiscArtwork = cfg.fullDiscArtwork,
                                        rainbowSheenIntensity = cfg.rainbowSheenIntensity,
                                        artworkOpacity = cfg.artworkOpacity,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            // Fixed Smoked-Glass Top Window (clean: top-right LED + bottom dash + optional laser beam)
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colorScheme.surface.copy(alpha = cfg.glassTintAlpha)),
                            ) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    drawCircle(
                                        color = if (isPlaying && !isMechanismOpen) colorScheme.primary else colorScheme.outlineVariant,
                                        radius = 2.5.dp.toPx(),
                                        center = Offset(size.width - 12.dp.toPx(), 12.dp.toPx()),
                                    )
                                    if (cfg.showLaserBeam && isPlaying && !isMechanismOpen) {
                                        val laserPos = Offset(size.width * 0.72f, size.height * 0.50f)
                                        drawCircle(
                                            color = colorScheme.primary.copy(alpha = 0.28f),
                                            radius = 8.dp.toPx(),
                                            center = laserPos,
                                        )
                                        drawCircle(
                                            color = colorScheme.primary,
                                            radius = 2.4.dp.toPx(),
                                            center = laserPos,
                                        )
                                    }
                                }
                            }
                            // Straddling bottom-edge pill console (#deck-keys)
                            if (cfg.showDeckKeys) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .offset(y = 8.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colorScheme.surfaceContainerLowest)
                                        .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(999.dp))
                                        .padding(2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                                ) {
                                    listOf(20.dp, 26.dp, 20.dp, 20.dp, 20.dp).forEachIndexed { idx, w ->
                                        Box(
                                            modifier = Modifier
                                                .width(w)
                                                .height(14.dp)
                                                .clip(
                                                    RoundedCornerShape(
                                                        topStart = if (idx == 0) 999.dp else 3.dp,
                                                        bottomStart = if (idx == 0) 999.dp else 3.dp,
                                                        topEnd = if (idx == 4) 999.dp else 3.dp,
                                                        bottomEnd = if (idx == 4) 999.dp else 3.dp,
                                                    ),
                                                )
                                                .background(
                                                    when {
                                                        idx == 4 && isMechanismOpen -> colorScheme.tertiary
                                                        idx == 1 && isPlaying -> colorScheme.primary
                                                        else -> colorScheme.surfaceContainerHighest
                                                    },
                                                ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PlayerUiStyle.DAZU_OSU -> {
                        val cfg = settings.dazuVisualizerConfig
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF0A0D14)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                val p1 = Offset(w * 0.28f, h * 0.62f)
                                val p2 = Offset(w * 0.54f, h * 0.34f)
                                val p3 = Offset(w * 0.76f, h * 0.60f)
                                drawLine(
                                    color = Color.White.copy(alpha = 0.25f),
                                    start = p1,
                                    end = p2,
                                    strokeWidth = 2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                                )
                                drawLine(
                                    color = Color.White.copy(alpha = 0.25f),
                                    start = p2,
                                    end = p3,
                                    strokeWidth = 2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                                )
                                listOf(
                                    Triple(p1, Color(0xFFFF66AB), 1.0f),
                                    Triple(p2, Color(0xFF38BDF8), 1.45f),
                                    Triple(p3, Color(0xFFA855F7), 1.85f),
                                ).forEach { (pt, col, ringMult) ->
                                    val r = 20.dp.toPx() * cfg.circleScale
                                    drawCircle(col.copy(alpha = 0.32f), radius = r, center = pt)
                                    drawCircle(Color.White, radius = r, center = pt, style = Stroke(2.4.dp.toPx()))
                                    drawCircle(col.copy(alpha = 0.85f), radius = r * ringMult, center = pt, style = Stroke(2.dp.toPx()))
                                }
                            }
                            Text(
                                text = "dazu! · ${if (cfg.interactiveMode) "Playable" else "Visualizer"}",
                                style = MonoSmStyle,
                                color = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp),
                            )
                        }
                    }

                    PlayerUiStyle.DAZHU_GD -> {
                        val cfg = settings.dazhuVisualizerConfig
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.verticalGradient(listOf(Color(0xFF0A1026), Color(0xFF141D3D))),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                val groundY = h * 0.78f
                                drawLine(Color(0xFF38BDF8), Offset(0f, groundY), Offset(w, groundY), strokeWidth = 2.5.dp.toPx())
                                // Cube
                                val cubeSize = 24.dp.toPx()
                                drawRoundRect(
                                    color = Color(0xFF22D3EE),
                                    topLeft = Offset(w * 0.24f, groundY - cubeSize - 18.dp.toPx()),
                                    size = Size(cubeSize, cubeSize),
                                    cornerRadius = CornerRadius(4.dp.toPx()),
                                )
                                drawRoundRect(
                                    color = Color.White,
                                    topLeft = Offset(w * 0.24f, groundY - cubeSize - 18.dp.toPx()),
                                    size = Size(cubeSize, cubeSize),
                                    cornerRadius = CornerRadius(4.dp.toPx()),
                                    style = Stroke(1.8.dp.toPx()),
                                )
                                // Spikes
                                listOf(w * 0.56f, w * 0.65f).forEach { sx ->
                                    val path = androidx.compose.ui.graphics.Path().apply {
                                        moveTo(sx, groundY)
                                        lineTo(sx + 11.dp.toPx(), groundY - 22.dp.toPx())
                                        lineTo(sx + 22.dp.toPx(), groundY)
                                        close()
                                    }
                                    drawPath(path, Color(0xFF0E1324))
                                    drawPath(path, Color(0xFFF472B6), style = Stroke(1.8.dp.toPx()))
                                }
                                // Jump orb
                                drawCircle(Color(0xFFFACC15), radius = 10.dp.toPx(), center = Offset(w * 0.44f, groundY - 46.dp.toPx()))
                                drawCircle(Color.White, radius = 14.dp.toPx(), center = Offset(w * 0.44f, groundY - 46.dp.toPx()), style = Stroke(1.5.dp.toPx()))
                            }
                            Text(
                                text = "dazhu · ${if (cfg.interactiveMode) "Playable" else "Visualizer"}",
                                style = MonoSmStyle,
                                color = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(10.dp),
                            )
                        }
                    }
                }
                }
            }

            // Quick Interactive Preview Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onTogglePlay)
                        .testTag("player_studio_preview_play"),
                    shape = RoundedCornerShape(12.dp),
                    color = colorScheme.primaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isPlaying) "Pause Preview" else "Play Preview",
                            style = MaterialTheme.typography.labelLarge,
                            color = colorScheme.onPrimaryContainer,
                        )
                    }
                }

                if (style == PlayerUiStyle.CD_PLAYER || style == PlayerUiStyle.CD_TRAY || style == PlayerUiStyle.CASSETTE) {
                    val mechLabel = when (style) {
                        PlayerUiStyle.CD_PLAYER -> if (isMechanismOpen) "Close Lid" else "Open Lid"
                        PlayerUiStyle.CD_TRAY -> if (isMechanismOpen) "Close Tray" else "Eject Tray"
                        else -> if (isMechanismOpen) "Latch Door" else "Open Door"
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onToggleMechanism)
                            .testTag("player_studio_preview_mech"),
                        shape = RoundedCornerShape(12.dp),
                        color = colorScheme.surfaceContainerHighest,
                        border = androidx.compose.foundation.BorderStroke(1.dp, colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Eject,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = mechLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A still reel-to-reel drawn with the widget's deck, so it costs one frame. */
@Composable
private fun OpenReelStillPreview(isPlaying: Boolean) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(
        Modifier
            .padding(8.dp)
            .widthIn(max = 272.dp)
            .fillMaxWidth()
            .aspectRatio(1.6f)
            .testTag("open_reel_studio_preview")
            .semantics { contentDescription = "Open reel deck preview" },
    ) {
        scene(Rect(Offset.Zero, size), 360f) {
            stillOpenReel(accent, progress = 0.35f, turn = 0f, playing = isPlaying)
        }
    }
}
