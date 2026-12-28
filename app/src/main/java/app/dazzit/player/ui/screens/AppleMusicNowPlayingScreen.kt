package app.dazzit.player.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.sp
import app.dazzit.player.data.MiniLyricsStyle
import app.dazzit.player.hardware.LyricsResolver
import app.dazzit.player.hardware.LyricsRomanizer
import app.dazzit.player.stream.upgradeYouTubeArtworkUrl
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.ui.components.AmbientAlbumMeshBackdrop
import app.dazzit.player.ui.components.CanvasLyricsStage
import app.dazzit.player.ui.components.LocalLyricTranslation
import app.dazzit.player.ui.components.LocalPerTrackLyricsOffsetMs
import app.dazzit.player.ui.components.LyricMeaning
import app.dazzit.player.ui.components.FreeformEditableModule
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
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
    onLoadLrcFile: () -> Unit = {},
    onRefreshLyrics: () -> Unit = {},
    onSearchLyricsWithMetadata: ((title: String, artist: String, album: String) -> Unit)? = null,
    onAdjustLyricsOffsetMs: ((Int) -> Unit)? = null,
    onToggleAutoRomanize: (() -> Unit)? = null,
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

    val motion = LocalDazzitMotion.current
    val lyrics = uiState.activeLyrics
    val isLyricsUnsynced = lyrics != null && !lyrics.isSynced && lyrics.lines.isNotEmpty()
    val effectiveLyricsPosMs = (
        uiState.positionMs + uiState.settings.lyricsOffsetMs + (LocalPerTrackLyricsOffsetMs.current ?: 0)
        ).coerceAtLeast(0L)

    // Compute active + upcoming lyric lines, auto-scrolling unsynced lyrics proportionally by progress.
    data class DazzleLyricSnapshot(val original: String, val primary: String, val secondary: String?, val nextLine: String?)
    val currentLines: Pair<String, String?>? = remember(lyrics, effectiveLyricsPosMs, durationMs) {
        val lines = lyrics?.lines.orEmpty()
        if (lines.isEmpty()) return@remember null
        val activeIdx = when {
            lyrics!!.isSynced -> LyricsResolver.activeLineIndex(lyrics, effectiveLyricsPosMs)
            durationMs > 0L -> {
                val introGuardMs = app.dazzit.player.core.SmartLyricSyncCatalog
                    .vocalIntroGuardMs(durationMs)
                    .coerceAtMost((durationMs * 0.5f).toLong())
                if (effectiveLyricsPosMs < introGuardMs) {
                    -1
                } else {
                    val bodyMs = (durationMs - introGuardMs).coerceAtLeast(1L)
                    val frac = ((effectiveLyricsPosMs - introGuardMs).toFloat() / bodyMs.toFloat()).coerceIn(0f, 0.9999f)
                    (frac * lines.size).toInt().coerceIn(0, lines.lastIndex)
                }
            }
            else -> {
                val introGuardMs = app.dazzit.player.core.SmartLyricSyncCatalog.vocalIntroGuardMs(0L)
                if (effectiveLyricsPosMs < introGuardMs) {
                    -1
                } else {
                    (((effectiveLyricsPosMs - introGuardMs) / 3_500L) % lines.size.coerceAtLeast(1)).toInt()
                }
            }
        }
        if (activeIdx < 0) return@remember null
        val safeIdx = activeIdx.coerceAtLeast(0)
        val activeLine = lines.getOrNull(safeIdx)?.text?.trim()?.takeIf { it.isNotBlank() }
            ?: lines.drop(safeIdx).firstOrNull { it.text.isNotBlank() }?.text?.trim()
            ?: lines.firstOrNull { it.text.isNotBlank() }?.text?.trim()
            ?: return@remember null
        val nextText = lines.drop(safeIdx + 1).firstOrNull { it.text.isNotBlank() }?.text?.trim()
        activeLine to nextText
    }

    // Romanised exactly as the full lyrics and the caption strip do it, with whole-song context.
    val songContext = remember(lyrics, track?.title, track?.artist, track?.album) {
        LyricsRomanizer.detectSongLanguageContext(
            lines = lyrics?.lines?.map { it.text }.orEmpty(),
            title = track?.title.orEmpty(),
            artist = track?.artist.orEmpty(),
            album = track?.album.orEmpty(),
        )
    }
    val autoRomanize = uiState.settings.autoRomanizeLyrics
    val activeLine = currentLines?.first
    val cachedRomanized = remember(activeLine, songContext, autoRomanize) {
        if (autoRomanize && activeLine != null) LyricsRomanizer.getCached(activeLine, songContext) else null
    }
    val convertedRomanized by produceState<Pair<String, String>?>(null, activeLine, songContext, autoRomanize) {
        value = if (autoRomanize && activeLine != null && LyricsRomanizer.needsRomanization(activeLine)) {
            activeLine to LyricsRomanizer.romanizeLine(activeLine, songContext)
        } else {
            null
        }
    }
    val lyricSnapshot: DazzleLyricSnapshot? = currentLines?.let { (line, next) ->
        val romanized = if (!autoRomanize) {
            null
        } else {
            (convertedRomanized?.takeIf { it.first == line }?.second ?: cachedRomanized)
                ?.takeIf { it.isNotBlank() && it != line }
        }
        if (uiState.settings.swapRomanizationAsMain && romanized != null) {
            DazzleLyricSnapshot(original = line, primary = romanized, secondary = line, nextLine = next)
        } else {
            DazzleLyricSnapshot(original = line, primary = line, secondary = romanized, nextLine = next)
        }
    }

    val isPerformance = PlayerControls.performance(context).value || LocalDeepPerformanceMode.current

    // Where the full lyrics grow from: the mini line, or the Lyrics button when that was used.
    var screenBounds by remember { mutableStateOf(Rect.Zero) }
    var miniLineBounds by remember { mutableStateOf(Rect.Zero) }
    var lyricsButtonBounds by remember { mutableStateOf(Rect.Zero) }
    var openedFromButton by remember { mutableStateOf(false) }
    val lyricsOpen by androidx.compose.runtime.rememberUpdatedState(uiState.showLyrics)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { screenBounds = it.boundsInRoot() }
            // Solid opaque base guarantees underlying page can never show through
            .background(Color(0xFF07080C))
            .horizontalTrackSkipSwipe(
                enabled = !uiState.showLyrics,
                onSkipPrevious = onPrevious,
                onSkipNext = onNext,
            )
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
                        if (onSheetDragDelta != null && !lyricsOpen) {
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
        if (uiState.isPlaying) app.dazzit.player.ui.components.AutomixPhasePill(
            status = uiState.automixStatus,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp)
                .zIndex(6f),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to palette.dominant,
                            0.65f to palette.deepAmbient,
                            1.0f to palette.deepAmbient,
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

        val isLandscapeApple = maxWidth > maxHeight
        val artHeight = if (isLandscapeApple) {
            maxHeight * config.artworkTopFraction.coerceIn(0.60f, 0.80f)
        } else {
            maxHeight * config.artworkTopFraction.coerceIn(0.46f, 0.72f)
        }
        val featherFraction = config.blurDissolveHeightFraction.coerceIn(0.24f, 0.48f)
        val washAlpha = config.ambientWashIntensity.coerceIn(0.25f, 1.0f)

        DazzleArtworkBleed(
            artworkUri = track?.uri,
            coverUrl = track?.coverUrl,
            contentDescription = track?.title ?: "Artwork",
            artHeight = artHeight,
            featherFraction = featherFraction,
            washAlpha = washAlpha,
            isPerformance = isPerformance,
        )

        // Black top veil removed so artwork and album palette flow cleanly without dark scrims.

        // Top dismiss grabber pill respecting status-bar inset (minimize button moved to customizable bottom-left)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .align(Alignment.TopCenter),
            contentAlignment = Alignment.Center,
        ) {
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
            // Enlarged Apple-style spring-animated lyrics preview supporting all 5 MiniLyricsStyle looks
            if (uiState.settings.showBottomLyricsCaption && lyricSnapshot != null) {
                val miniStyle = uiState.settings.miniLyricsStyle
                val pillModifier = when (miniStyle) {
                    MiniLyricsStyle.SEAMLESS_BORDERLESS -> Modifier
                    MiniLyricsStyle.BORDERED -> Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(20.dp))
                    MiniLyricsStyle.FROSTED_CARD -> Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black.copy(alpha = 0.32f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                    MiniLyricsStyle.ARTWORK_GRADIENT_PILL -> Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(palette.dominant.copy(alpha = 0.58f), palette.secondary.copy(alpha = 0.42f)),
                            ),
                        )
                        .border(0.75.dp, palette.vibrant.copy(alpha = 0.38f), RoundedCornerShape(20.dp))
                }
                val systemFontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(0.85f, 1.6f)
                val pillScale = (minOf(this@BoxWithConstraints.maxWidth.value / 390f, this@BoxWithConstraints.maxHeight.value / 800f)).coerceIn(0.76f, 1.25f)
                val primaryFontSp = (21.5f * pillScale / kotlin.math.sqrt(systemFontScale)).coerceIn(13.5f, 25f)
                val secondaryFontSp = (12.5f * pillScale / kotlin.math.sqrt(systemFontScale)).coerceIn(9.5f, 15f)
                val nextFontSp = (14.5f * pillScale / kotlin.math.sqrt(systemFontScale)).coerceIn(10.5f, 17f)
                val pillMinH = (56f * pillScale).coerceIn(44f, 76f).dp
                val pillVPad = (8f * pillScale).coerceIn(6f, 12f).dp
                val pillHPad = if (miniStyle == MiniLyricsStyle.SEAMLESS_BORDERLESS) 2.dp else (14f * pillScale).coerceIn(10f, 18f).dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = pillMinH)
                        .onGloballyPositioned { miniLineBounds = it.boundsInRoot() }
                        .then(pillModifier)
                        .clickable {
                            openedFromButton = false
                            onOpenLyrics()
                        }
                        .padding(horizontal = pillHPad, vertical = pillVPad)
                        .testTag("apple_music_mini_lyrics_pill"),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    AnimatedContent(
                        targetState = lyricSnapshot,
                        transitionSpec = {
                            if (!motion.enabled) {
                                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            } else {
                                (slideInVertically(
                                    spring(dampingRatio = 0.80f, stiffness = Spring.StiffnessMediumLow),
                                ) { (it * 0.55f).toInt() } + fadeIn(motion.microSpringSpec())) togetherWith
                                    (slideOutVertically(
                                        spring(dampingRatio = 0.90f, stiffness = Spring.StiffnessMedium),
                                    ) { (-it * 0.45f).toInt() } + fadeOut(motion.microSpringSpec()))
                            }
                        },
                        label = "dazzleAppleLyrics",
                        // A romanisation arriving late must not replay the line change.
                        contentKey = { it.original },
                    ) { snap ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = snap.primary,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontSize = primaryFontSp.sp,
                                    lineHeight = (primaryFontSp * 1.24f).sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.55).sp,
                                    shadow = Shadow(
                                        color = palette.vibrant.copy(alpha = 0.40f),
                                        blurRadius = 16f,
                                    ),
                                ),
                                color = Color.White,
                                maxLines = if (systemFontScale > 1.25f) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!snap.secondary.isNullOrBlank()) {
                                Text(
                                    text = snap.secondary,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = secondaryFontSp.sp,
                                        lineHeight = (secondaryFontSp * 1.28f).sp,
                                    ),
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else if (!snap.nextLine.isNullOrBlank() &&
                                LocalLyricTranslation.current.lines[snap.original] == null
                            ) {
                                Text(
                                    text = snap.nextLine,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontSize = nextFontSp.sp,
                                        lineHeight = (nextFontSp * 1.28f).sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = (-0.25).sp,
                                    ),
                                    color = Color.White.copy(alpha = 0.46f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            LyricMeaning(snap.original, compact = true, align = TextAlign.Start)
                            if (isLyricsUnsynced) {
                                Text(
                                    text = "UNSYNCED · AUTO-SCROLL",
                                    style = MonoSmStyle.copy(fontSize = 9.sp, letterSpacing = 0.6.sp),
                                    color = Color(0xFFFFD166),
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color(0xFFFFD166).copy(alpha = 0.16f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                        .testTag("dazzle_lyrics_unsynced_badge"),
                                )
                            }
                        }
                    }
                }
            }

            // Title, Artist & Favorite heart
            FreeformEditableModule(id = FreeformModuleId.TITLE) {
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
            }

            // Seekbar + time labels + optional Lossless badge
            FreeformEditableModule(id = FreeformModuleId.PROGRESS) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val latestVolume by androidx.compose.runtime.rememberUpdatedState(uiState.volume)
                val latestOnVolumeChange by androidx.compose.runtime.rememberUpdatedState(onVolumeChange)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                        .changes.firstOrNull { it.pressed } ?: continue
                                    var accumX = 0f
                                    var accumY = 0f
                                    var axis = 0 // 0=undecided, 1=horizontal seek, 2=vertical volume
                                    var currentVol = latestVolume
                                    var lastPos = down.position
                                    while (true) {
                                        val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!ch.pressed) {
                                            app.dazzit.player.ui.components.CustomVolumeHudBus.suppressedBySeekbar = false
                                            break
                                        }
                                        val dx = ch.position.x - lastPos.x
                                        val dy = ch.position.y - lastPos.y
                                        lastPos = ch.position
                                        if (axis == 0) {
                                            accumX += dx
                                            accumY += dy
                                            if (kotlin.math.abs(accumX) >= 10f || kotlin.math.abs(accumY) >= 10f) {
                                                axis = if (kotlin.math.abs(accumY) > kotlin.math.abs(accumX) * 1.15f) 2 else 1
                                            }
                                        }
                                        if (axis == 2) {
                                            ch.consume()
                                            app.dazzit.player.ui.components.CustomVolumeHudBus.suppressedBySeekbar = false
                                            val volPrefs = app.dazzit.player.core.AudioUiEnhancementPrefs.state.value
                                            val dragSpan = (volPrefs.seekbarVolumeDragDistancePx / volPrefs.seekbarVolumeSensitivity.coerceAtLeast(0.25f)).coerceAtLeast(180f)
                                            currentVol = (currentVol - dy / dragSpan).coerceIn(0f, 1f)
                                            latestOnVolumeChange(currentVol)
                                            app.dazzit.player.ui.components.CustomVolumeHudBus.show(currentVol)
                                        }
                                    }
                                }
                            }
                        },
                ) {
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
                        modifier = Modifier.mixCueTick(uiState.automixStatus.outroCueMs, durationMs, progress, insetDp = 10).testTag("apple_music_seekbar"),
                    )
                }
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
            }

            // Large bold transport controls
            FreeformEditableModule(id = FreeformModuleId.CONTROLS) {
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
                    onClick = {
                        openedFromButton = true
                        onOpenLyrics()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .onGloballyPositioned { lyricsButtonBounds = it.boundsInRoot() }
                        .testTag("apple_music_lyrics_btn"),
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

        PlayerMinimizeButton(
            onMinimize = onBack,
            isLandscape = adaptive.useSplitLandscapeLayout,
            avoidBottomConflictDp = 76.dp,
            containerColor = Color.White.copy(alpha = 0.16f),
            tint = Color.White,
            modifier = Modifier
                .navigationBarsPadding()
                .padding(bottom = 14.dp),
            testTag = "apple_music_back_btn",
        )

        DazzleLyricsExpansion(
            open = uiState.showLyrics,
            instant = isPerformance,
            anchor = {
                val trigger = if (openedFromButton || miniLineBounds.isEmpty) lyricsButtonBounds else miniLineBounds
                trigger.translate(-screenBounds.left, -screenBounds.top)
            },
            onClose = onOpenLyrics,
        ) {
            val settings = uiState.settings
            CanvasLyricsStage(
                track = track,
                lyrics = lyrics,
                positionMs = uiState.positionMs,
                isLoading = uiState.isLoadingLyrics,
                isPlaying = uiState.isPlaying,
                controlsVisible = true,
                canvasBackdropEnabled = settings.lyricsCanvasBackdrop,
                animationStyle = settings.lyricsAnimationStyle,
                lyricsWindowStyle = settings.lyricsWindowStyle,
                lyricsBehavior = settings.lyricsBehavior,
                lyricsOffsetMs = settings.lyricsOffsetMs,
                fontScale = settings.lyricsFontScale,
                centerAligned = settings.lyricsCenterAligned,
                autoRomanize = settings.autoRomanizeLyrics,
                swapRomanizationAsMain = settings.swapRomanizationAsMain,
                onSeekTo = onSeekTo,
                onLoadLrcFile = onLoadLrcFile,
                onRefreshLyrics = onRefreshLyrics,
                lyricsLookupFailedToken = uiState.lyricsLookupFailedPromptToken,
                onSearchLyricsWithMetadata = onSearchLyricsWithMetadata,
                onCloseLyrics = onOpenLyrics,
                onToggleAutoRomanize = onToggleAutoRomanize,
                onAdjustLyricsOffsetMs = onAdjustLyricsOffsetMs,
                modifier = Modifier.fillMaxSize(),
                animateEntrance = false,
            )
        }
    }

    if (showQueueSheet && hasInlineQueueCallbacks) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { showQueueSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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

/**
 * Shared Dazzle-style edge-to-edge top artwork with extended blurred continuation
 * and multi-stop `DstIn` dissolve to transparent. Reused by Default player when
 * artwork bleed is enabled.
 */
@Composable
internal fun DazzleArtworkBleed(
    artworkUri: android.net.Uri?,
    coverUrl: String?,
    contentDescription: String,
    artHeight: androidx.compose.ui.unit.Dp,
    featherFraction: Float = 0.36f,
    washAlpha: Float = 1.0f,
    isPerformance: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val safeFeather = featherFraction.coerceIn(0.24f, 0.48f)
    val safeWash = washAlpha.coerceIn(0.25f, 1.0f)
    Box(modifier = modifier.fillMaxWidth()) {
        if (!isPerformance && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(artHeight * 1.24f)
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                        alpha = 0.88f * safeWash
                    }
                    .drawWithCache {
                        val bleedMask = Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.42f to Color.Black.copy(alpha = 0.82f),
                            0.74f to Color.Black.copy(alpha = 0.56f),
                            0.90f to Color.Black.copy(alpha = 0.18f),
                            1.0f to Color.Transparent,
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(bleedMask, blendMode = BlendMode.DstIn)
                        }
                    }
                    .blur(32.dp),
            ) {
                if (!coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = upgradeYouTubeArtworkUrl(coverUrl),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    StitchTrackArtwork(uri = artworkUri, contentDescription = null, modifier = Modifier.fillMaxSize())
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(artHeight)
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithCache {
                    val topFadeStart = (1f - safeFeather * 1.35f).coerceIn(0.28f, 0.72f)
                    val artMask = Brush.verticalGradient(
                        0.0f to Color.Black,
                        topFadeStart to Color.Black,
                        (topFadeStart + (1f - topFadeStart) * 0.42f) to Color.Black.copy(alpha = 0.68f),
                        (topFadeStart + (1f - topFadeStart) * 0.76f) to Color.Black.copy(alpha = 0.22f),
                        1.0f to Color.Transparent,
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(artMask, blendMode = BlendMode.DstIn)
                    }
                },
        ) {
            if (!coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = upgradeYouTubeArtworkUrl(coverUrl),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                StitchTrackArtwork(
                    uri = artworkUri,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
