package app.dazzit.player.ui.screens

import kotlin.math.roundToInt
import androidx.compose.ui.focus.focusRequester
import app.dazzit.player.dap.dapButton
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.offset
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.derivedStateOf
import android.os.Build
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import app.dazzit.player.ui.components.rateSongOnHold
import app.dazzit.player.ui.components.LocalTransportLocked
import app.dazzit.player.ui.components.roomTransport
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
import app.dazzit.player.ui.components.lyricLines
import app.dazzit.player.ui.components.miniLyricChange
import app.dazzit.player.ui.components.miniCueIndex
import app.dazzit.player.ui.components.LocalPerTrackLyricsOffsetMs
import app.dazzit.player.ui.components.LyricMeaning
import app.dazzit.player.ui.components.FreeformEditableModule
import app.dazzit.player.ui.components.LocalDeepPerformanceMode
import app.dazzit.player.ui.components.SlimSeekbar
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.isSlim
import app.dazzit.player.ui.components.seekGesture
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.rememberArtworkPalette
import app.dazzit.player.ui.theme.resolvePlayerElementColors
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SpeakerGroup
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.dazzit.player.data.DazzleArtworkStyle
import app.dazzit.player.data.PlayerElementColorStyle
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.ui.components.ArtworkVideoLayer
import app.dazzit.player.ui.components.LocalVideoLight
import app.dazzit.player.ui.components.SongVersionSheet
import app.dazzit.player.ui.components.SwellLevelBar
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigMenuItem
import app.dazzit.player.ui.hig.HigPopoverMenu
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.higPressable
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
    onShortcut: (String) -> Unit,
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
    var showQueueSheet by remember { mutableStateOf(false) }
    val liveFrac = (uiState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val scrub = app.dazzit.player.ui.components.rememberSeekScrub(liveFrac, durationMs)
    val progress = scrub.shown(liveFrac)
    val smooth = app.dazzit.player.ui.components.rememberSmoothProgress(uiState.positionMs, durationMs, uiState.isPlaying)
    val drawnProgress = { scrub.shown(smooth.value) }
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
    data class DazzleLyricSnapshot(val original: String, val primary: String, val secondary: String?, val nextLine: String?, val index: Int)
    val currentLines: Triple<String, String?, Int>? = remember(lyrics, effectiveLyricsPosMs, durationMs) {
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
        val safeIdx = miniCueIndex(lines, activeIdx)
        val activeLine = lines.getOrNull(safeIdx)?.text?.trim() ?: return@remember null
        val nextText = lines.getOrNull(miniCueIndex(lines, safeIdx + 1))?.text?.trim()
        Triple(activeLine, nextText, safeIdx)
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
    val japaneseReady = app.dazzit.player.ui.components.rememberJapaneseDictionaryReady()
    val convertedRomanized by produceState<Pair<String, String>?>(null, activeLine, songContext, autoRomanize, japaneseReady) {
        value = if (autoRomanize && activeLine != null && LyricsRomanizer.needsRomanization(activeLine)) {
            activeLine to LyricsRomanizer.romanizeLine(activeLine, songContext)
        } else {
            null
        }
    }
    // Before the first line the intro prompt takes the mini line's place, in the same look.
    val waitingForLyrics = !uiState.isLoadingLyrics &&
        app.dazzit.player.hardware.LyricsIntroQuips.shouldShowPreIntroQuip(lyrics, effectiveLyricsPosMs)
    val introPrompt = if (!waitingForLyrics) null else remember(track?.title, track?.artist) {
        app.dazzit.player.ui.components.introQuip(track?.title.orEmpty(), track?.artist.orEmpty()).text
    }
    app.dazzit.player.ui.components.AnnounceLyricIntro(
        introPrompt.takeIf { uiState.settings.showBottomLyricsCaption && !uiState.showLyrics },
    )
    val lyricSnapshot: DazzleLyricSnapshot? = if (introPrompt != null) {
        val first = lyrics?.lines?.firstOrNull { it.text.isNotBlank() }?.text?.trim()
        DazzleLyricSnapshot(original = introPrompt, primary = introPrompt, secondary = null, nextLine =
            if (uiState.settings.lyricsBehavior.miniLayout == app.dazzit.player.data.MiniLyricLayout.NEXT)
                app.dazzit.player.ui.components.miniUpcomingText(first, autoRomanize, uiState.settings.swapRomanizationAsMain,
                    songContext, japaneseReady)
            else null, index = -1)
    } else currentLines?.let { (line, next, index) ->
        val romanized = if (!autoRomanize) {
            null
        } else {
            (convertedRomanized?.takeIf { it.first == line }?.second ?: cachedRomanized)
                ?.takeIf { it.isNotBlank() && it != line }
        }
        val (lead, support) = lyricLines(line, romanized, uiState.settings.swapRomanizationAsMain)
        DazzleLyricSnapshot(original = line, primary = lead, secondary = support, nextLine =
            if (uiState.settings.lyricsBehavior.miniLayout == app.dazzit.player.data.MiniLyricLayout.NEXT)
                app.dazzit.player.ui.components.miniUpcomingText(next, autoRomanize, uiState.settings.swapRomanizationAsMain,
                    songContext, japaneseReady)
            else null, index = index)
    }

    val isPerformance = PlayerControls.performance(context).value || LocalDeepPerformanceMode.current
    val tvMode = app.dazzit.player.ui.components.LocalTelevisionPlayer.current

    // Where the full lyrics grow from: the mini line, or the Lyrics button when that was used.
    var screenBounds by remember { mutableStateOf(Rect.Zero) }
    var miniLineBounds by remember { mutableStateOf(Rect.Zero) }
    var lyricsButtonBounds by remember { mutableStateOf(Rect.Zero) }
    var openedFromButton by remember { mutableStateOf(false) }
    val lyricsOpen by androidx.compose.runtime.rememberUpdatedState(uiState.showLyrics)
    val tool = playerToolHandler(uiState, LocalPlayerExtraActions.current)
    HandleDockCommand { id ->
        when (id) {
            "queue" -> if (hasInlineQueueCallbacks) showQueueSheet = true else onOpenQueue()
            "lyrics" -> if (!lyricsOpen) {
                openedFromButton = true
                onOpenLyrics()
            }
            "dac_it", "mixxit", "sound_profile", "lyrics_style", "video", "quick_add", "metadata_editor" -> tool(id)
            else -> onShortcut(id)
        }
    }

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

        val square = config.artworkStyle == DazzleArtworkStyle.SQUARE
        val split = square && isLandscapeApple && (!tvMode || uiState.showLyrics)
        val tight = maxHeight < 620.dp
        val small = maxHeight < 440.dp && maxWidth < 560.dp
        val roomForVolume = maxHeight >= if (isLandscapeApple) 400.dp else 560.dp
        val roomForMiniLyrics = !split || maxHeight >= 440.dp
        var controlsHeight by remember { mutableStateOf(0) }
        val artworkFloor = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(controlsHeight, isPerformance, motion.enabled) {
            if (artworkFloor.value == 0f || isPerformance || !motion.enabled) artworkFloor.snapTo(controlsHeight.toFloat())
            else artworkFloor.animateTo(controlsHeight.toFloat(), motion.smoothSpringSpec())
        }
        val floorKnown by remember { derivedStateOf { artworkFloor.value > 0f } }
        if (!square) {
            FreeformEditableModule(id = FreeformModuleId.STAGE) {
                DazzleArtworkBleed(
                    artworkUri = track?.uri,
                    coverUrl = track?.coverUrl,
                    contentDescription = track?.title ?: "Artwork",
                    artHeight = if (tvMode) maxHeight else artHeight,
                    featherFraction = featherFraction,
                    washAlpha = washAlpha,
                    isPerformance = isPerformance,
                )
            }
        } else if (split || tvMode || floorKnown) {
            BoxWithConstraints(
                modifier = Modifier
                    .align(if (tvMode && !uiState.showLyrics) Alignment.Center else Alignment.TopStart)
                    .playerSideInsets()
                    .fillMaxWidth(if (split) 0.5f else 1f)
                    .fillMaxHeight()
                    .then(if (tvMode) Modifier else Modifier.statusBarsPadding())
                    .then(if (split && !tvMode) Modifier.navigationBarsPadding() else Modifier)
                    .padding(top = if (tight || tvMode) 0.dp else 40.dp)
                    .layout { measurable, constraints ->
                        val floor = if (split || tvMode) 0 else artworkFloor.value.coerceAtLeast(0f).roundToInt()
                        val content = measurable.measure(constraints.offset(vertical = -floor))
                        layout(content.width, constraints.constrainHeight(content.height + floor)) { content.place(0, 0) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxWidth - 48.dp, maxHeight - if (tvMode) 24.dp else 12.dp)
                if (side >= 56.dp) {
                    FreeformEditableModule(id = FreeformModuleId.STAGE) {
                        DazzleArtworkCard(
                            artworkUri = track?.uri,
                            coverUrl = track?.coverUrl,
                            contentDescription = track?.title ?: "Artwork",
                            side = side,
                            raised = uiState.isPlaying,
                        )
                    }
                }
            }
        }

        // Black top veil removed so artwork and album palette flow cleanly without dark scrims.
        if (tvMode) {
            if (uiState.showLyrics) {
                val scrimMod = if (!square) {
                    Modifier.background(
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.18f to Color(0xFF07080C).copy(alpha = 0.72f),
                            1f to Color(0xFF07080C).copy(alpha = 0.84f),
                        ),
                    )
                } else Modifier
                SideLyrics(
                    uiState,
                    onSeekTo,
                    Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.5f).fillMaxHeight().then(scrimMod),
                )
            }
            return@BoxWithConstraints
        }

        // Short screens give this room to the cover and title. A swipe down still closes the player.
        if (!tight) Box(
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
                .align(if (split) Alignment.CenterEnd else Alignment.BottomCenter)
                .playerSideInsets()
                .fillMaxWidth(if (split) 0.5f else 1f)
                .onSizeChanged { controlsHeight = it.height }
                .navigationBarsPadding()
                .widthIn(max = adaptive.stageMaxWidth)
                .padding(horizontal = if (small) 16.dp else 24.dp, vertical = if (small) 2.dp else if (tight) 8.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (small) 2.dp else if (tight) 6.dp else 12.dp),
        ) {
            // Enlarged Apple-style spring-animated lyrics preview supporting all 5 MiniLyricsStyle looks
            val miniLyrics = uiState.settings.showBottomLyricsCaption && roomForMiniLyrics
            if (miniLyrics && lyricSnapshot == null && lyrics?.lines?.isNotEmpty() == true) {
                // Keeps the cover still while the song waits for its first line.
                Spacer(Modifier.height(56.dp))
            }
            if (miniLyrics && lyricSnapshot != null) {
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
                val density = androidx.compose.ui.platform.LocalDensity.current
                val systemFontScale = density.fontScale.coerceIn(0.85f, 1.6f)
                val pillScale = (minOf(this@BoxWithConstraints.maxWidth.value / 390f, this@BoxWithConstraints.maxHeight.value / 800f)).coerceIn(0.76f, 1.25f)
                val primaryFontSp = (21.5f * pillScale / kotlin.math.sqrt(systemFontScale)).coerceIn(13.5f, 25f)
                val secondaryFontSp = (12.5f * pillScale / kotlin.math.sqrt(systemFontScale)).coerceIn(9.5f, 15f)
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
                            miniLyricChange(motion, if (uiState.settings.lyricsBehavior.miniLayout.minimal) 0 else with(density) { (primaryFontSp.sp * 0.4f).roundToPx() })
                        },
                        label = "dazzleAppleLyrics",
                        // A romanisation arriving late must not replay the line change.
                        contentKey = { it.original },
                    ) { snap ->
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            val index = snap.index
                            val line = lyrics?.lines?.getOrNull(index)?.takeIf { it.text.trim() == snap.original }
                            app.dazzit.player.ui.components.MiniLyricContent(
                                uiState.settings.lyricsBehavior.miniLayout, line, effectiveLyricsPosMs,
                                lyrics?.lines?.getOrNull(index + 1)?.timeMs, snap.primary, snap.secondary, snap.nextLine,
                                MaterialTheme.typography.headlineSmall.copy(
                                    fontSize = primaryFontSp.sp, lineHeight = (primaryFontSp * 1.24f).sp,
                                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.55).sp,
                                    shadow = Shadow(color = palette.vibrant.copy(alpha = .40f), blurRadius = 16f),
                                ),
                                MaterialTheme.typography.bodySmall.copy(
                                    fontSize = secondaryFontSp.sp, lineHeight = (secondaryFontSp * 1.28f).sp,
                                ),
                                app.dazzit.player.ui.components.lyricInk(
                                    app.dazzit.player.ui.components.isMythicPrompt(snap.original, line?.timeMs, lyrics?.isSynced == true),
                                    Color.White,
                                ),
                                Color.White.copy(alpha = .72f), if (systemFontScale > 1.25f) 1 else 2,
                            )
                            LyricMeaning(snap.original, compact = true,
                                align = if (uiState.settings.lyricsBehavior.miniLayout == app.dazzit.player.data.MiniLyricLayout.MINIMAL_CENTERED)
                                    TextAlign.Center else TextAlign.Start)
                            if (isLyricsUnsynced) {
                                Text(
                                    text = "AUTO-SCROLL",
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
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 21.sp,
                            lineHeight = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.3).sp,
                        ),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.artist ?: "Select a track",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = 19.sp,
                            lineHeight = 25.sp,
                            fontWeight = FontWeight.Normal,
                            letterSpacing = (-0.2).sp,
                        ),
                        color = Color.White.copy(alpha = 0.62f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                DazzleGlassButton(
                    icon = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    label = if (isLiked) "Unlike" else "Like",
                    tint = if (isLiked) elementColors.primaryAccent else Color.White,
                    tag = "apple_music_like_btn",
                    onClick = onToggleLike,
                )
                DazzleMoreButton(track = track, library = uiState.queue, tool = tool)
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
                                            axis = app.dazzit.player.ui.components.seekAxis(
                                                accumX, accumY, 3.dp.toPx(), 16.dp.toPx(), volumeAllowed = true,
                                            ).ordinal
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
                    val barStyle = uiState.settings.seekbarStyle
                    SlimSeekbar(
                        style = if (barStyle.isSlim) barStyle else SeekbarStyle.DAZZLE,
                        progress = drawnProgress,
                        held = scrub.held,
                        ink = Color.White,
                        accent = elementColors.primaryAccent,
                        gesture = Modifier
                            .testTag("apple_music_seekbar")
                            .mixCueGlow(
                                uiState.automixStatus.outroCueMs, durationMs, drawnProgress, insetDp = 6,
                                glowHeight = 14.dp, color = elementColors.primaryAccent,
                            )
                            .seekGesture(scrub, progress, durationMs, onSeekTo, inset = 6.dp),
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
                        maxLines = 1,
                        softWrap = false,
                        color = Color.White.copy(alpha = 0.70f),
                    )
                    if (config.showLosslessBadge && track != null && track.codec.isLossless()) {
                        Text(
                            text = "LOSSLESS ${track.codec.name}",
                            style = MonoSmStyle.copy(fontSize = 9.sp, letterSpacing = 0.9.sp),
                            color = Color.White.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(horizontal = 4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = "-" + formatDurationMs((durationMs - (progress * durationMs).toLong()).coerceAtLeast(0L)),
                        style = MonoSmStyle,
                        maxLines = 1,
                        softWrap = false,
                        color = Color.White.copy(alpha = 0.70f),
                    )
                }
                app.dazzit.player.ui.components.MixStatusLine(
                    status = uiState.automixStatus,
                    positionMs = uiState.positionMs,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    color = Color.White.copy(alpha = 0.70f),
                )
            }
            }

            // Transport
            FreeformEditableModule(id = FreeformModuleId.CONTROLS) {
            val ink = if (uiState.settings.playerElementColorStyle == PlayerElementColorStyle.DEFAULT) {
                Color.White
            } else {
                elementColors.primaryAccent
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DazzleTransportButton(Icons.Rounded.FastRewind, "Previous", 46.dp, ink, "apple_music_prev_btn", Modifier.weight(1f, fill = false), onPrevious)
                DazzleTransportButton(
                    icon = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    label = if (uiState.isPlaying) "Pause" else "Play",
                    glyph = 62.dp,
                    ink = ink,
                    tag = "apple_music_play_pause_btn",
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .rateSongOnHold()
                        .then(LocalPlayFocusRequester.current?.let { androidx.compose.ui.Modifier.focusRequester(it) } ?: Modifier),
                    onClick = onTogglePlay,
                    focusableForDap = true,
                )
                DazzleTransportButton(Icons.Rounded.FastForward, "Next", 46.dp, ink, "apple_music_next_btn", Modifier.weight(1f, fill = false), onNext)
            }
            }

            FreeformEditableModule(id = FreeformModuleId.DOCK) {
            Column(verticalArrangement = Arrangement.spacedBy(if (tight) 0.dp else 6.dp)) {
                if (config.showQuickVolumeSlider && roomForVolume) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeMute,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(18.dp),
                        )
                        SwellLevelBar(
                            value = uiState.volume,
                            onValueChange = onVolumeChange,
                            ink = Color.White,
                            label = "Volume",
                            modifier = Modifier.weight(1f).testTag("dazzle_volume"),
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                val dockIcon = Modifier.size(PlayerDockSizing(LocalPlayerDockScale.current).action)
                val openOutput = LocalPlayerExtraActions.current.onOpenOutputHub
                Row(
                    // The minimize button sits in the corner of this row.
                    modifier = Modifier.fillMaxWidth().transportLine()
                        .padding(horizontal = if (split) 0.dp else if (small) 44.dp else 36.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    app.dazzit.player.ui.components.ArtworkEntryButton(dockIcon, Color.White.copy(alpha = 0.72f))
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
                        Icon(Icons.Outlined.Lyrics, "Open Lyrics", modifier = dockIcon, tint = Color.White.copy(alpha = 0.72f))
                    }
                    IconButton(onClick = openOutput, modifier = Modifier.size(48.dp).testTag("dazzle_output_btn")) {
                        Icon(Icons.Outlined.SpeakerGroup, "Sound output", modifier = dockIcon, tint = Color.White.copy(alpha = 0.72f))
                    }
                    IconButton(
                        onClick = { if (hasInlineQueueCallbacks) showQueueSheet = true else onOpenQueue() },
                        modifier = Modifier.size(48.dp).testTag("apple_music_queue_btn"),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.QueueMusic, "Open Queue", modifier = dockIcon, tint = Color.White.copy(alpha = 0.72f))
                    }
                }
            }
            }
        }

        PlayerMinimizeButton(
            onMinimize = onBack,
            isLandscape = adaptive.useSplitLandscapeLayout,
            avoidBottomConflictDp = 76.dp,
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
            backdrop = {
                // The player's own backdrop, or the style's colour, from edge to edge.
                val own = app.dazzit.player.ui.components.lyricsStageColor(uiState.settings.lyricsWindowStyle)
                if (own != null) {
                    Box(Modifier.fillMaxSize().background(own))
                } else if (!isPerformance) {
                    AmbientAlbumMeshBackdrop(
                        trackUri = track?.uri,
                        isPlaying = uiState.isPlaying,
                        backdropStyle = uiState.settings.playerBackdropStyle,
                        coverUrl = track?.coverUrl,
                        fallbackKey = track?.id,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            },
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
                fillsScreen = app.dazzit.player.ui.components.lyricsStageColor(settings.lyricsWindowStyle) != null,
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
    val videoLight = LocalVideoLight.current
    Box(modifier = modifier.fillMaxWidth()) {
        if (!isPerformance && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(artHeight * 1.24f)
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                        // A playing clip lights the background itself, so the still cover steps aside.
                        alpha = 0.88f * safeWash * (1f - (videoLight?.strength ?: 0f))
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
            app.dazzit.player.ui.components.ArtworkVideoLayer()
        }
    }
}

/** The cover on its own card. It rests a little smaller while the music is paused. */
@Composable
private fun DazzleArtworkCard(
    artworkUri: android.net.Uri?,
    coverUrl: String?,
    contentDescription: String,
    side: androidx.compose.ui.unit.Dp,
    raised: Boolean,
) {
    val motion = LocalDazzitMotion.current
    val lift by animateFloatAsState(if (raised) 1f else 0f, motion.smoothSpringSpec(), label = "dazzleArtworkLift")
    val shape = remember { ContinuousRoundedShape(HigRadius.group) }
    Box(
        modifier = Modifier
            .size(side)
            .graphicsLayer {
                val scale = 0.86f + 0.14f * lift
                scaleX = scale
                scaleY = scale
                shadowElevation = (8f + 20f * lift.coerceIn(0f, 1f)).dp.toPx()
                this.shape = shape
                clip = true
            }
            .background(Color.White.copy(alpha = 0.08f))
            .testTag("dazzle_artwork_card"),
    ) {
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = upgradeYouTubeArtworkUrl(coverUrl),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            StitchTrackArtwork(uri = artworkUri, contentDescription = contentDescription, modifier = Modifier.fillMaxSize())
        }
        ArtworkVideoLayer(corner = HigRadius.group)
    }
}

/** A small glass circle that takes its light from the cover's clip. */
@Composable
private fun DazzleGlassButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    tag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(HigSpacing.minTouch)
            .higPressable(onClick = onClick, role = Role.Button)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .playerButtonPlate(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
private fun DazzleMoreButton(track: LibraryTrack?, library: List<LibraryTrack>, tool: (String) -> Unit) {
    val actions = LocalPlayerExtraActions.current
    var open by remember { mutableStateOf(false) }
    var showVersion by remember(track?.id) { mutableStateOf(false) }
    // A blind comparison must not give the song's details away.
    val hidden = app.dazzit.player.core.AbCompareSessionBus.maskSpoilers
    Box {
        DazzleGlassButton(Icons.Rounded.MoreHoriz, "More", Color.White, "dazzle_more_btn") { open = track != null }
        HigPopoverMenu(expanded = open && track != null, onDismissRequest = { open = false }) {
            if (track == null) return@HigPopoverMenu
            @Composable
            fun item(title: String, icon: ImageVector, last: Boolean = false, action: () -> Unit) = HigMenuItem(
                title = title,
                icon = icon,
                showDivider = !last,
                onClick = {
                    open = false
                    action()
                },
            )
            if (track.artist.isNotBlank()) item("Go to artist", Icons.Outlined.Person) { actions.onOpenArtist(track.artist) }
            if (track.album.isNotBlank()) item("Go to album", Icons.Outlined.Album) { actions.onOpenAlbum(track.album, track.artist) }
            for (id in listOf("dac_it", "mixxit", "sound_profile", "lyrics_style", "video", "quick_add", "metadata_editor")) {
                val action = requireNotNull(app.dazzit.player.data.PlayerDockAction.byId(id)).toXmbDockAction()
                item(action.label, action.icon) { tool(id) }
            }
            item("Start radio", Icons.Outlined.Radio) { actions.onStartTrackRadio(track) }
            if (!hidden) item("Which version is this?", Icons.Outlined.Info) { showVersion = true }
            item("Share", Icons.Outlined.Share, last = true) { actions.onShareTrack(track) }
        }
    }
    if (showVersion && track != null) SongVersionSheet(track, library) { showVersion = false }
}

@Composable
private fun DazzleTransportButton(
    icon: ImageVector,
    label: String,
    glyph: androidx.compose.ui.unit.Dp,
    ink: Color,
    tag: String,
    modifier: Modifier,
    onClick: () -> Unit,
    focusableForDap: Boolean = false,
) {
    val locked = LocalTransportLocked.current
    Box(
        modifier = modifier
            .size(72.dp)
            .roomTransport()
            .then(if (focusableForDap && !locked) Modifier.dapButton(onClick) else Modifier)
            .higPressable(onClick = onClick, enabled = !locked, role = Role.Button, pressedScale = 0.86f)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(glyph))
    }
}
