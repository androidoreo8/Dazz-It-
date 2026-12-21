package app.dazzit.player.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.components.AmbientAlbumMeshBackdrop
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.rememberArtworkPalette
import app.dazzit.player.ui.theme.resolvePlayerElementColors
import coil.compose.AsyncImage

/**
 * Dazzle (formerly Apple Music) top-level Player UI:
 * - Solid opaque base blocking any bleed-through or scroll-through to screens behind it
 * - Cider / Diffuse animated artwork backdrop shared with Default Player
 * - Full-bleed edge-to-edge top artwork with multi-stop progressive blur & gradient dissolve
 * - Real draggable QueueSheet wired to the queue button
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppleMusicNowPlayingScreen(
    uiState: DazzitUiState,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onToggleLike: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
    onPlayFromUpNext: ((Int) -> Unit)? = null,
    onMoveUpNext: ((Int, Int) -> Unit)? = null,
    onRemoveFromUpNext: ((Int) -> Unit)? = null,
    onClearUpNext: (() -> Unit)? = null,
    onToggleQueueAutoContinue: ((Boolean) -> Unit)? = null,
    onSheetDragDelta: ((Float) -> Unit)? = null,
    onSheetDragEnd: ((Float) -> Unit)? = null,
    onSheetDragCancel: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val adaptive = LocalDazzitAdaptive.current
    val track = uiState.activeTrack
    val config = uiState.settings.appleMusicPlayerConfig
    val palette = rememberArtworkPalette(
        artworkUri = track?.uri,
        coverUrl = track?.coverUrl,
        fallbackKey = track?.id,
    )
    val elementColors = resolvePlayerElementColors(
        style = uiState.settings.playerElementColorStyle,
        palette = palette,
        fallbackPrimary = Color.White,
        fallbackContainer = Color.White.copy(alpha = 0.16f),
        fallbackOnPrimary = Color(0xFF111318),
    )

    val durationMs = uiState.durationMs.coerceAtLeast(1L)
    var isSeeking by remember { mutableStateOf(false) }
    var seekFrac by remember { mutableFloatStateOf(0f) }
    var showQueueSheet by remember { mutableStateOf(false) }
    val liveFrac = (uiState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val progress = if (isSeeking) seekFrac else liveFrac
    val isLiked = track != null && track.id in uiState.settings.likedTrackIds
    val hasInlineQueueCallbacks = onPlayFromUpNext != null && onMoveUpNext != null &&
        onRemoveFromUpNext != null && onClearUpNext != null

    // Compute active mini-lyric line respecting swapRomanizationAsMain toggle
    val activeLyricPair: Pair<String, String?>? = remember(
        uiState.activeLyrics,
        uiState.positionMs,
        uiState.settings.swapRomanizationAsMain,
        uiState.settings.autoRomanizeLyrics,
    ) {
        val lines = uiState.activeLyrics?.lines.orEmpty()
        if (lines.isEmpty()) return@remember null
        val active = lines.lastOrNull { (it.timeMs ?: Long.MAX_VALUE) <= uiState.positionMs }
            ?: lines.firstOrNull()
            ?: return@remember null
        val rawText = active.text.trim()
        val rom = if (uiState.settings.autoRomanizeLyrics) {
            app.dazzit.player.hardware.LyricsRomanizer.getCached(rawText)?.takeIf { it.isNotBlank() && it != rawText }
        } else null
        if (uiState.settings.swapRomanizationAsMain && rom != null) {
            rom to rawText
        } else {
            rawText to rom
        }
    }

    val isPerformance = PlayerControls.performance(context).value

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            // Solid opaque base guarantees underlying page can never show through
            .background(Color(0xFF07080C))
            // Consume stray taps so nothing behind Dazzle can be clicked
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            // Consume vertical scrolls and optionally forward downward drag to dismiss the sheet
            .pointerInput(onSheetDragDelta, onSheetDragEnd, onSheetDragCancel) {
                val velocityTracker = VelocityTracker()
                var sheetDragging = false
                detectVerticalDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                        sheetDragging = false
                    },
                    onDragCancel = {
                        if (sheetDragging) onSheetDragCancel?.invoke()
                        sheetDragging = false
                    },
                    onDragEnd = {
                        if (sheetDragging) {
                            onSheetDragEnd?.invoke(velocityTracker.calculateVelocity().y)
                        }
                        sheetDragging = false
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        if (onSheetDragDelta != null) {
                            if (!sheetDragging && dragAmount > 2f) {
                                sheetDragging = true
                            }
                            if (sheetDragging) {
                                onSheetDragDelta(dragAmount)
                            }
                        }
                    },
                )
            }
            .testTag("apple_music_player_screen"),
    ) {
        // Solid tonal backing gradient + living Cider/Diffuse backdrop behind controls
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to palette.dominant,
                            0.55f to palette.deepAmbient,
                            1.0f to Color(0xFF07080C),
                        ),
                    ),
                ),
        )
        if (!isPerformance) {
            AmbientAlbumMeshBackdrop(
                trackUri = track?.uri,
                isPlaying = uiState.isPlaying,
                backdropStyle = uiState.settings.playerBackdropStyle,
                coverUrl = track?.coverUrl,
                fallbackKey = track?.id,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = config.ambientWashIntensity.coerceIn(0.25f, 1.0f) },
            )
        }

        val artHeight = maxHeight * config.artworkTopFraction.coerceIn(0.42f, 0.68f)
        val dissolveHeight = artHeight * config.blurDissolveHeightFraction.coerceIn(0.14f, 0.45f)

        // Layer 1: Full-bleed edge-to-edge sharp top artwork
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(artHeight)
                .align(Alignment.TopCenter),
        ) {
            if (!track?.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = upgradeYouTubeArtworkUrl(track?.coverUrl.orEmpty()),
                    contentDescription = track?.title ?: "Artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                StitchTrackArtwork(
                    uri = track?.uri,
                    contentDescription = track?.title ?: "Artwork",
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Keep the blur in the same crop as the sharp artwork. Only composite the lower band.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && config.ambientWashIntensity > 0f && !isPerformance) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(dissolveHeight)
                        .align(Alignment.BottomCenter)
                        .graphicsLayer {
                            compositingStrategy = CompositingStrategy.Offscreen
                            alpha = config.ambientWashIntensity.coerceIn(0f, 1f)
                        }
                        .drawWithCache {
                            val mask = Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
                            onDrawWithContent {
                                drawContent()
                                drawRect(mask, blendMode = BlendMode.DstIn)
                            }
                        }
                        .blur(22.dp),
                ) {
                    val alignedArtwork = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(align = Alignment.Bottom, unbounded = true)
                        .height(artHeight)
                    if (!track?.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = upgradeYouTubeArtworkUrl(track?.coverUrl.orEmpty()),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = alignedArtwork,
                        )
                    } else {
                        StitchTrackArtwork(uri = track?.uri, contentDescription = null, modifier = alignedArtwork)
                    }
                }
            }

            // Vertical ambient dissolve scrim melting artwork into the living backdrop
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(dissolveHeight * 1.18f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.36f to palette.dominant.copy(alpha = 0.44f * config.ambientWashIntensity),
                                0.78f to palette.deepAmbient.copy(alpha = 0.72f),
                                1.0f to palette.deepAmbient.copy(alpha = 0.0f),
                            ),
                        ),
                    ),
            )
            // Soft bottom edge fade into the living backdrop behind controls
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(dissolveHeight * 0.9f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Transparent,
                                0.65f to palette.deepAmbient.copy(alpha = 0.55f),
                                1.0f to palette.deepAmbient.copy(alpha = 0.78f),
                            ),
                        ),
                    ),
            )
            // Gentle top scrim so dismiss handle stays crisp over bright covers
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.38f), Color.Transparent),
                        ),
                    ),
            )
        }

        // Top dismiss pill & bar respecting status-bar inset
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("apple_music_back_btn"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.KeyboardArrowDown,
                    contentDescription = "Collapse player",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .height(5.dp)
                        .widthIn(min = 38.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.58f)),
                )
            }
            Spacer(modifier = Modifier.size(48.dp))
        }

        // Bottom controls column flowing smoothly out of the blurred artwork edge
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .widthIn(max = adaptive.stageMaxWidth)
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Optional widened Mini-Lyrics pill supporting all 5 MiniLyricsStyle looks
            if (uiState.settings.showBottomLyricsCaption && activeLyricPair != null) {
                val (primaryLine, secondaryLine) = activeLyricPair
                val miniStyle = uiState.settings.miniLyricsStyle
                val pillModifier = when (miniStyle) {
                    MiniLyricsStyle.SEAMLESS_BORDERLESS -> Modifier
                    MiniLyricsStyle.BORDERED -> Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(18.dp))
                    MiniLyricsStyle.TRANSLUCENT_GLASS -> Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                    MiniLyricsStyle.FROSTED_CARD -> Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black.copy(alpha = 0.34f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                    MiniLyricsStyle.ARTWORK_GRADIENT_PILL -> Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(palette.dominant.copy(alpha = 0.58f), palette.secondary.copy(alpha = 0.42f)),
                            ),
                        )
                        .border(0.75.dp, palette.vibrant.copy(alpha = 0.38f), RoundedCornerShape(18.dp))
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .then(pillModifier)
                        .clickable(onClick = onOpenLyrics)
                        .padding(
                            horizontal = if (miniStyle == MiniLyricsStyle.SEAMLESS_BORDERLESS) 2.dp else 16.dp,
                            vertical = 8.dp,
                        )
                        .testTag("apple_music_mini_lyrics_pill"),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = primaryLine,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!secondaryLine.isNullOrBlank()) {
                            Text(
                                text = secondaryLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.68f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Title, Artist & Favorite heart
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track?.title ?: "Not Playing",
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.artist ?: "Select a track",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("apple_music_like_btn"),
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (isLiked) "Unlike" else "Like",
                        tint = if (isLiked) elementColors.primaryAccent else Color.White.copy(alpha = 0.84f),
                    )
                }
            }

            // Seekbar + time labels + optional Lossless badge
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = progress,
                    onValueChange = { frac ->
                        isSeeking = true
                        seekFrac = frac
                    },
                    onValueChangeFinished = {
                        isSeeking = false
                        onSeekTo((seekFrac * durationMs).toLong())
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = elementColors.primaryAccent,
                        activeTrackColor = elementColors.primaryAccent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                    ),
                    modifier = Modifier.testTag("apple_music_seekbar"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatDurationMs((progress * durationMs).toLong()),
                        style = MonoSmStyle,
                        color = Color.White.copy(alpha = 0.70f),
                    )
                    if (config.showLosslessBadge && track != null && track.codec.isLossless()) {
                        Text(
                            text = "LOSSLESS · ${track.codec.name}",
                            style = MonoSmStyle.copy(fontSize = 9.sp, letterSpacing = 0.9.sp),
                            color = Color.White.copy(alpha = 0.82f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = formatDurationMs(durationMs),
                        style = MonoSmStyle,
                        color = Color.White.copy(alpha = 0.70f),
                    )
                }
            }

            // Large bold transport controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(60.dp).testTag("apple_music_prev_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipPrevious,
                        contentDescription = "Previous",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(74.dp)
                        .clip(CircleShape)
                        .background(elementColors.buttonBrush)
                        .clickable(onClick = onTogglePlay)
                        .testTag("apple_music_play_pause_btn"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (uiState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                        tint = elementColors.onPrimary,
                        modifier = Modifier.size(40.dp),
                    )
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(60.dp).testTag("apple_music_next_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SkipNext,
                        contentDescription = "Next",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
            }

            if (config.showQuickVolumeSlider) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.VolumeDown,
                        contentDescription = "Volume down",
                        tint = Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp),
                    )
                    Slider(
                        value = uiState.volume.coerceIn(0f, 1f),
                        onValueChange = onVolumeChange,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White.copy(alpha = 0.85f),
                            inactiveTrackColor = Color.White.copy(alpha = 0.20f),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                        contentDescription = "Volume up",
                        tint = Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Bottom quick actions: Lyrics & Queue
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onOpenLyrics,
                    modifier = Modifier.size(48.dp).testTag("apple_music_lyrics_btn"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lyrics,
                        contentDescription = "Open Lyrics",
                        tint = Color.White.copy(alpha = 0.86f),
                    )
                }
                IconButton(
                    onClick = {
                        if (hasInlineQueueCallbacks) {
                            showQueueSheet = true
                        } else {
                            onOpenQueue()
                        }
                    },
                    modifier = Modifier.size(48.dp).testTag("apple_music_queue_btn"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                        contentDescription = "Open Queue",
                        tint = Color.White.copy(alpha = 0.86f),
                    )
                }
            }
        }
    }

    if (showQueueSheet && hasInlineQueueCallbacks) {
        ModalBottomSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            QueueSheet(
                uiState = uiState,
                onPlayFromUpNext = { idx ->
                    showQueueSheet = false
                    onPlayFromUpNext?.invoke(idx)
                },
                onMoveUpNext = { from, to -> onMoveUpNext?.invoke(from, to) },
                onRemoveFromUpNext = { idx -> onRemoveFromUpNext?.invoke(idx) },
                onClearUpNext = { onClearUpNext?.invoke() },
                onToggleAutoContinue = onToggleQueueAutoContinue,
            )
        }
    }
}
