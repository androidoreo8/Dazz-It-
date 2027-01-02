package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import androidx.compose.ui.graphics.StrokeCap

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import app.dazzit.player.dap.dapCollection
import app.dazzit.player.dap.usingDapKeys
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MusicVideo
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SpeakerGroup
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.dazzit.player.dap.dapScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dazzit.player.core.AudioAnalysisEngine
import app.dazzit.player.core.LocalCodec
import app.dazzit.player.core.OutputFacts
import app.dazzit.player.core.OutputStatus
import app.dazzit.player.data.CustomPlaylist
import app.dazzit.player.data.PlayerDockAction
import app.dazzit.player.data.SeekbarStyle
import app.dazzit.player.hardware.PlayerUiSfx
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import app.dazzit.player.ui.WidditPlayback
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.ui.components.CompactPillIconSize
import app.dazzit.player.ui.components.CompactStatusPill
import app.dazzit.player.ui.components.FidelityStatusPill
import app.dazzit.player.ui.components.LibraryCategory
import app.dazzit.player.ui.components.StitchTrackArtwork
import app.dazzit.player.ui.components.formatDurationMs
import app.dazzit.player.ui.components.rememberSeekScrub
import app.dazzit.player.ui.components.seekGesture
import app.dazzit.player.ui.components.tallTouch
import app.dazzit.player.ui.theme.LocalDazzitMotion
import app.dazzit.player.ui.theme.LocalPlayerUiSfx
import app.dazzit.player.ui.theme.MonoMdStyle
import app.dazzit.player.ui.theme.MonoSmStyle
import app.dazzit.player.ui.theme.applePressScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

/** Keep the split on the window centre even with a cutout or navigation bar on just one side. */
@Composable
internal fun Modifier.playerSideInsets(): Modifier {
    val safe = WindowInsets.safeDrawing
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val side = maxOf(safe.getLeft(density, direction), safe.getRight(density, direction))
    return windowInsetsPadding(WindowInsets(left = side, right = side))
}

data class PlayerExtraActions(
    val onShareTrack: (LibraryTrack?) -> Unit = {},
    val onStartTrackRadio: (LibraryTrack?) -> Unit = {},
    val onOpenArtist: (String) -> Unit = {},
    val onOpenAlbum: (String, String) -> Unit = { _, _ -> },
    val onOpenExploreQuery: (String) -> Unit = {},
    val onDownloadTrack: (LibraryTrack) -> Unit = {},
    val onPlayNext: (LibraryTrack) -> Unit = {},
    val onSetSleepTimerMinutes: (Int?) -> Unit = {},
    val onToggleQueueAutoContinue: (Boolean) -> Unit = {},
    val onOpenOutputHub: () -> Unit = {},
    val onOpenExplore: () -> Unit = {},
    val onOpenStats: () -> Unit = {},
    val onOpenDacIt: () -> Unit = {},
    val onOpenPreDazz: () -> Unit = {},
    val onEditTags: (List<LibraryTrack>) -> Unit = {},
    /** Null where nothing may be changed, such as over the lock screen. */
    val onReplaceOwnLyrics: ((LibraryTrack, TrackLyrics) -> Unit)? = null,
    val onKeepOwnLyrics: ((LibraryTrack, TrackLyrics) -> Unit)? = null,
)

val LocalPlayerExtraActions = androidx.compose.runtime.compositionLocalOf { PlayerExtraActions() }

// A long lyric scroll holds chrome open. Only contact edges restart the timers, never move events.
internal class PlayerInteraction {
    var touching by mutableStateOf(false)
        private set
    var revision by mutableIntStateOf(0)
        private set
    var reading = false

    fun wake() {
        revision++
    }

    fun update(pressed: Boolean, scroll: Boolean = false) {
        if (pressed == touching && !scroll) return
        touching = pressed
        revision++
    }
}

/** Sorts out touches that begin while only lyrics show. A scroll stays a scroll; a tap brings the controls back. */
internal class ReadingTouch(private val slop: Float, private val reading: () -> Boolean, private val wake: () -> Unit) {
    private var down = false
    private var holding = false
    private var moved = false
    private var start = Offset.Zero

    /** True when this touch must not count as reaching for the controls. */
    fun keeps(at: Offset, fingers: Int, pressed: Boolean, scroll: Boolean, cancelled: Boolean): Boolean {
        if (pressed && !down) {
            holding = reading()
            moved = false
            start = at
        }
        down = pressed
        if (!holding) return scroll && reading()
        if (fingers > 1 || cancelled || (at - start).getDistance() > slop) moved = true
        if (!pressed) {
            holding = false
            if (!moved) wake()
        }
        return true
    }

    fun keeps(event: PointerEvent): Boolean = keeps(
        at = event.changes.firstOrNull()?.position ?: start,
        fingers = event.changes.size,
        pressed = event.changes.any { it.pressed },
        scroll = event.type == PointerEventType.Scroll,
        cancelled = event.changes.any { it.isConsumed },
    )
}

internal fun Modifier.observePlayerInteraction(interaction: PlayerInteraction): Modifier =
    pointerInput(interaction) {
        val lyrics = ReadingTouch(viewConfiguration.touchSlop, { interaction.reading }, interaction::wake)
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (lyrics.keeps(event)) continue
                    interaction.update(event.changes.any { it.pressed }, event.type == PointerEventType.Scroll)
                }
            }
        } finally {
            interaction.update(false)
        }
    }

@Composable
internal fun rememberPlayerVisibility(
    interaction: PlayerInteraction,
    @Suppress("UNUSED_PARAMETER") trackId: String?,
    lyrics: Boolean,
    canFade: Boolean,
    seconds: Int,
): Boolean {
    val running = !usingDapKeys() && canFade && seconds > 0 && !interaction.touching
    val visible = remember(lyrics, running, seconds, interaction.revision) { mutableStateOf(true) }
    if (running) LaunchedEffect(visible) {
        delay(seconds * 1000L)
        visible.value = false
    }
    return visible.value
}

data class XmbDockAction(
    val id: String,
    val label: String,
    val icon: ImageVector,
)

fun PlayerDockAction.toXmbDockAction(
    isLiked: Boolean = false,
    sleepTimerMinutes: Int? = null,
): XmbDockAction = when (this) {
    PlayerDockAction.INFO -> XmbDockAction(id, "Info", Icons.Outlined.Info)
    PlayerDockAction.PIPELINE -> XmbDockAction(id, "Pipeline", Icons.Outlined.Memory)
    PlayerDockAction.OUTPUT -> XmbDockAction(id, "Output", Icons.Outlined.SpeakerGroup)
    PlayerDockAction.LYRICS -> XmbDockAction(id, "Lyrics", Icons.Outlined.Lyrics)
    PlayerDockAction.EQUALIZER -> XmbDockAction(id, "EQ", Icons.Outlined.Tune)
    PlayerDockAction.QUEUE -> XmbDockAction(id, "Queue", Icons.AutoMirrored.Outlined.QueueMusic)
    PlayerDockAction.LIKE -> XmbDockAction(
        id = id,
        label = if (isLiked) "Liked" else "Like",
        icon = if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
    )
    PlayerDockAction.ADD_TO_PLAYLIST -> XmbDockAction(id, "Playlist", Icons.AutoMirrored.Outlined.PlaylistAdd)
    PlayerDockAction.SHARE -> XmbDockAction(id, "Share", Icons.Outlined.Share)
    PlayerDockAction.START_RADIO -> XmbDockAction(id, "Radio", Icons.Outlined.Radio)
    PlayerDockAction.GO_TO_ARTIST -> XmbDockAction(id, "Artist", Icons.Outlined.Person)
    PlayerDockAction.GO_TO_ALBUM -> XmbDockAction(id, "Album", Icons.Outlined.Album)
    PlayerDockAction.PLAY_NEXT_QUEUE -> XmbDockAction(id, "Play Next", Icons.AutoMirrored.Outlined.PlaylistPlay)
    PlayerDockAction.OPEN_FILE -> XmbDockAction(id, "Open File", Icons.Outlined.FolderOpen)
    PlayerDockAction.SLEEP_TIMER -> XmbDockAction(
        id = id,
        label = sleepTimerMinutes?.let { "${it}m" } ?: "Sleep",
        icon = Icons.Outlined.Bedtime,
    )
    PlayerDockAction.PLAYBACK_MODE -> XmbDockAction(id, "Mode", Icons.Outlined.Repeat)
    PlayerDockAction.SMART_DJ -> XmbDockAction(id, "Smart DJ", Icons.Outlined.AutoAwesome)
    PlayerDockAction.DAC_PROBE -> XmbDockAction(id, "DAC", Icons.Outlined.Usb)
    PlayerDockAction.MIXXIT -> XmbDockAction(id, label, Icons.Outlined.GraphicEq)
    PlayerDockAction.SOUND_PROFILE -> XmbDockAction(id, label, Icons.Outlined.Headphones)
    PlayerDockAction.LYRICS_STYLE -> XmbDockAction(id, label, Icons.Outlined.Lyrics)
    PlayerDockAction.QUICK_ADD -> XmbDockAction(id, label, Icons.AutoMirrored.Outlined.PlaylistAdd)
    PlayerDockAction.METADATA_EDITOR -> XmbDockAction(id, label, Icons.Outlined.Edit)
    PlayerDockAction.DAC_IT -> XmbDockAction(id, "Dac It", Icons.Outlined.WifiTethering)
    PlayerDockAction.TRIP_PLAYLIST -> XmbDockAction(id, "Rive", Icons.AutoMirrored.Outlined.PlaylistAdd)
    PlayerDockAction.AB_COMPARE -> XmbDockAction(id, "A/B", Icons.Outlined.GraphicEq)
    PlayerDockAction.PREDAZZ -> XmbDockAction(id, "PreDazz", Icons.Outlined.Headphones)
    PlayerDockAction.SPEED_PITCH -> XmbDockAction(id, "Speed", Icons.Outlined.Speed)
    PlayerDockAction.VIDEO -> XmbDockAction(id, label, Icons.Outlined.MusicVideo)
    PlayerDockAction.SETTINGS -> XmbDockAction(id, "Settings", Icons.Outlined.Settings)
}

fun buildPlayerDockItems(
    actionIds: List<String>,
    isLiked: Boolean,
    sleepTimerMinutes: Int? = null,
): List<XmbDockAction> = PlayerDockAction.normalizeDockIds(actionIds).mapNotNull { id ->
    PlayerDockAction.byId(id)?.toXmbDockAction(
        isLiked = isLiked,
        sleepTimerMinutes = sleepTimerMinutes,
    )
}

fun buildStandardPlayerDockItems(isLiked: Boolean): List<XmbDockAction> =
    buildPlayerDockItems(PlayerDockAction.DEFAULT_IDS, isLiked)

/**
 * Exponential-momentum PSP-style horizontal swiping dock.
 * Clicking any side icon immediately triggers that button's action without changing focus.
 */
@Composable
fun XmbSwipingDock(
    items: List<XmbDockAction>,
    selectedIndex: Int,
    onIndexChange: (Int) -> Unit,
    onActivateItem: (Int) -> Unit,
    onMore: () -> Unit,
) {
    val sizing = PlayerDockSizing(LocalPlayerDockScale.current)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        app.dazzit.player.ui.components.ArtworkEntryButton(Modifier.size(sizing.action))
        Box(Modifier.weight(1f)) {
            SlidingActions(items, selectedIndex, onIndexChange, onActivateItem, sizing)
        }
        IconButton(onClick = onMore, modifier = Modifier.size(48.dp).testTag("player_dock_more")) {
            Icon(Icons.Outlined.MoreHoriz, contentDescription = "More actions", modifier = Modifier.size(sizing.action))
        }
    }
}

@Composable
private fun SlidingActions(
    items: List<XmbDockAction>,
    selectedIndex: Int,
    onIndexChange: (Int) -> Unit,
    onActivateItem: (Int) -> Unit,
    sizing: PlayerDockSizing,
) {
    if (items.isEmpty()) return
    val clampedSelected = selectedIndex.coerceIn(0, items.lastIndex)
    val animIndex = remember { Animatable(clampedSelected.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    var settlingTarget by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val motion = LocalDazzitMotion.current
    val deepPerf = app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val latestItemsSize by rememberUpdatedState(items.size)
    val latestSelectedIndex by rememberUpdatedState(clampedSelected)
    val latestEmitPlayerSfx by rememberUpdatedState(emitPlayerSfx)
    val latestOnIndexChange by rememberUpdatedState(onIndexChange)
    val latestOnActivateItem by rememberUpdatedState(onActivateItem)

    val wheel = usingDapKeys()
    LaunchedEffect(clampedSelected, motion.enabled, deepPerf, wheel) {
        if (!isDragging && settlingTarget != clampedSelected && abs(animIndex.value - clampedSelected.toFloat()) > 0.01f) {
            settlingTarget = null
            if (motion.enabled && !deepPerf && !wheel) {
                animIndex.animateTo(
                    targetValue = clampedSelected.toFloat(),
                    animationSpec = motion.springSpec(dampingRatio = 0.86f, baseStiffness = 380f),
                )
            } else {
                animIndex.snapTo(clampedSelected.toFloat())
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .dapCollection(items.size, clampedSelected, onIndexChange) { idx ->
                latestEmitPlayerSfx(PlayerUiSfx.UI_TICK)
                latestOnActivateItem(idx)
            }
            .clipToBounds()
            .pointerInput(items.size) {
                val velocityTracker = VelocityTracker()
                var slotPx = 1f
                detectHorizontalDragGestures(
                    onDragStart = {
                        slotPx = dockStepPx(size.width, this@pointerInput.density)
                        isDragging = true
                        settlingTarget = null
                        velocityTracker.resetTracking()
                        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { animIndex.stop() }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        val deltaSlots = -dragAmount / slotPx
                        val lastIdx = (latestItemsSize - 1).coerceAtLeast(0).toFloat()
                        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                            val cur = animIndex.value
                            val damped = if ((cur < 0f && deltaSlots < 0f) || (cur > lastIdx && deltaSlots > 0f)) {
                                deltaSlots * 0.30f
                            } else {
                                deltaSlots
                            }
                            animIndex.snapTo((cur + damped).coerceIn(-0.42f, lastIdx + 0.42f))
                        }
                    },
                    onDragEnd = {
                        isDragging = false
                        val lastIdx = (latestItemsSize - 1).coerceAtLeast(0)
                        val vx = velocityTracker.calculateVelocity().x
                        val speedSlotsPerSec = abs(vx) / slotPx
                        val throwSlots = -sign(vx) * (speedSlotsPerSec * 0.22f + speedSlotsPerSec.pow(1.45f) * 0.045f)
                        val targetIdx = (animIndex.value + throwSlots).roundToInt().coerceIn(0, lastIdx)
                        settlingTarget = targetIdx
                        if (targetIdx != latestSelectedIndex) {
                            latestEmitPlayerSfx(PlayerUiSfx.UI_TICK)
                        }
                        latestOnIndexChange(targetIdx)
                        scope.launch {
                            if (motion.enabled && !deepPerf) {
                                animIndex.animateTo(
                                    targetValue = targetIdx.toFloat(),
                                    animationSpec = motion.springSpec(
                                        dampingRatio = 0.86f,
                                        baseStiffness = 380f,
                                    ),
                                    initialVelocity = (-vx / slotPx).coerceIn(-12f, 12f),
                                )
                            } else {
                                animIndex.snapTo(targetIdx.toFloat())
                            }
                            if (settlingTarget == targetIdx) settlingTarget = null
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        val lastIdx = (latestItemsSize - 1).coerceAtLeast(0)
                        val targetIdx = animIndex.value.roundToInt().coerceIn(0, lastIdx)
                        settlingTarget = targetIdx
                        latestOnIndexChange(targetIdx)
                        scope.launch {
                            if (motion.enabled && !deepPerf) {
                                animIndex.animateTo(
                                    targetValue = targetIdx.toFloat(),
                                    animationSpec = motion.springSpec(
                                        dampingRatio = 0.86f,
                                        baseStiffness = 380f,
                                    ),
                                )
                            } else {
                                animIndex.snapTo(targetIdx.toFloat())
                            }
                            if (settlingTarget == targetIdx) settlingTarget = null
                        }
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val slotWidth = dockSlotWidth(maxWidth)
        val slotWidthPx = with(density) { slotWidth.toPx() }
        val centerOffsetPx = with(density) { ((maxWidth - slotWidth) * 0.5f).toPx() }
        val currentIdx = animIndex.value

        items.forEachIndexed { idx, item ->
            val rel = idx - currentIdx
            val dist = abs(rel)
            val itemAlpha = (1f - 0.48f * min(1f, dist) - 0.34f * (dist - 1f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
            val itemScale = (1.06f - 0.18f * min(1f, dist) - 0.14f * (dist - 1f).coerceIn(0f, 1f)).coerceIn(0.70f, 1.06f)
            val isFocused = dist < 0.45f

            if (itemAlpha > 0.02f) {
                Column(
                    modifier = Modifier
                        .offset { IntOffset((centerOffsetPx + rel * slotWidthPx).roundToInt(), 0) }
                        .width(slotWidth)
                        .fillMaxHeight()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            latestEmitPlayerSfx(PlayerUiSfx.UI_TICK)
                            latestOnActivateItem(idx)
                        }
                        .graphicsLayer {
                            scaleX = itemScale
                            scaleY = itemScale
                            alpha = itemAlpha
                        }
                        .padding(vertical = sizing.inset)
                        .testTag("xmb_dock_${item.id}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                        tint = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(sizing.swipe),
                    )
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp),
                        color = if (isFocused) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun SeekbarWithVolumeHud(
    positionMs: Long,
    durationMs: Long,
    volume: Float,
    seekbarStyle: SeekbarStyle,
    showRemainingTime: Boolean,
    trackSeed: Int,
    showVolumeHud: Boolean,
    onSeekTo: (Long) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeHudVisibility: (Boolean) -> Unit,
    onSeekScrubStep: ((targetMs: Long, deltaX: Float) -> Unit)? = null,
    onSeekScrubEnd: (() -> Unit)? = null,
    seekbarFollowPlayhead: Boolean = true,
    mixStatus: app.dazzit.player.core.AutomixStatus? = null,
    bufferedFraction: Float = 0f,
    isPlaying: Boolean = false,
) {
    val motion = LocalDazzitMotion.current
    val emitPlayerSfx = LocalPlayerUiSfx.current
    val liveProgress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val scrub = rememberSeekScrub(liveProgress, durationMs)
    val smooth = app.dazzit.player.ui.components.rememberSmoothProgress(positionMs, durationMs, isPlaying)
    // Only the drawing reads this, so a moving bar never rebuilds the player around it.
    val progress = { scrub.shown(smooth.value) }
    val shownMs = scrub.target?.let { (it * durationMs).toLong() } ?: positionMs
    val scrubStep: (Long, Float) -> Unit = { targetMs, dx ->
        onSeekScrubStep?.invoke(targetMs, dx) ?: emitPlayerSfx(PlayerUiSfx.UI_TICK)
    }
    val gesture: @Composable (centered: Boolean, inset: Dp) -> Modifier = { centered, inset ->
        Modifier.tallTouch(8.dp).seekGesture(
            scrub = scrub,
            progress = liveProgress,
            durationMs = durationMs,
            onSeekTo = onSeekTo,
            centered = centered,
            inset = inset,
            volume = volume,
            onVolumeChange = onVolumeChange,
            onVolumeHud = onVolumeHudVisibility,
            onStep = scrubStep,
            onStepEnd = onSeekScrubEnd,
        ).padding(vertical = 8.dp)
    }

    val animateHud = motion.enabled && !app.dazzit.player.ui.components.LocalDeepPerformanceMode.current
    val accent = MaterialTheme.colorScheme.primary
    // Interpolate the confirmed hardware steps on the draw pass, without
    // resizing the track or delaying the actual volume command.
    val fill = androidx.compose.animation.core.animateFloatAsState(
        targetValue = volume.coerceIn(0f, 1f),
        animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
        label = "swipeVolumeFill",
    )
    Box(modifier = Modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = showVolumeHud,
            enter = if (animateHud) fadeIn(motion.microSpringSpec()) +
                androidx.compose.animation.scaleIn(motion.microSpringSpec(), initialScale = 0.94f) else EnterTransition.None,
            exit = if (animateHud) fadeOut(motion.microSpringSpec()) +
                androidx.compose.animation.scaleOut(motion.microSpringSpec(), targetScale = 0.94f) else ExitTransition.None,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = (-48).dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(app.dazzit.player.ui.hig.higHairline(), MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.VolumeUp, contentDescription = "Volume", tint = accent, modifier = Modifier.size(20.dp))
                Box(
                    Modifier.weight(1f).height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
                        .drawBehind {
                            drawRoundRect(
                                color = accent,
                                size = androidx.compose.ui.geometry.Size(size.width * fill.value.coerceIn(0f, 1f), size.height),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f),
                            )
                        },
                )
                Text(
                    text = "${(volume * 100).roundToInt()}%",
                    modifier = Modifier.width(52.dp),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.fillMaxWidth().mixCueGlow(
                mixStatus?.outroCueMs, durationMs, progress,
                centered = seekbarStyle == SeekbarStyle.CENTERED_WAVE && seekbarFollowPlayhead,
            )) {
                when (seekbarStyle) {
                    SeekbarStyle.CENTERED_WAVE -> CenteredPlayheadSeekbar(
                        progress = progress,
                        trackSeed = trackSeed,
                        isScrubbing = scrub.held,
                        gesture = gesture(seekbarFollowPlayhead, 0.dp),
                        followPlayhead = seekbarFollowPlayhead,
                    )
                    SeekbarStyle.CLASSIC_LINEAR -> ClassicLinearSeekbar(
                        progress = progress,
                        isScrubbing = scrub.held,
                        gesture = gesture(false, 0.dp),
                        bufferedFraction = bufferedFraction,
                    )
                    SeekbarStyle.GLOW_BEAM,
                    SeekbarStyle.TAPE_SPOOL,
                    SeekbarStyle.DOT_MATRIX,
                    SeekbarStyle.ARC_RIBBON,
                    -> StyledAudiophileSeekbar(
                        style = seekbarStyle,
                        progress = progress,
                        gesture = gesture(false, 6.dp),
                    )
                    SeekbarStyle.DAZZLE,
                    SeekbarStyle.GROOVE,
                    SeekbarStyle.PULSE,
                    -> app.dazzit.player.ui.components.SlimSeekbar(
                        style = seekbarStyle,
                        progress = progress,
                        held = scrub.held,
                        ink = MaterialTheme.colorScheme.onSurface,
                        accent = MaterialTheme.colorScheme.primary,
                        gesture = gesture(false, 6.dp),
                        bufferedFraction = bufferedFraction,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatDurationMs(shownMs),
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.primary,
                )
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    if (mixStatus != null) app.dazzit.player.ui.components.MixStatusLine(mixStatus, positionMs)
                }
                Text(
                    text = if (showRemainingTime && durationMs > 0L) {
                        "-${formatDurationMs((durationMs - shownMs).coerceAtLeast(0L))}"
                    } else {
                        formatDurationMs(durationMs)
                    },
                    style = MonoMdStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CenteredPlayheadSeekbar(
    progress: () -> Float,
    trackSeed: Int,
    isScrubbing: Boolean,
    gesture: Modifier,
    followPlayhead: Boolean = true,
) {
    val motion = LocalDazzitMotion.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val unplayedColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val trackBaseColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val surfaceColor = MaterialTheme.colorScheme.surface

    val barCount = 72
    val waveHeights = remember(trackSeed) {
        FloatArray(barCount) { i ->
            val a = kotlin.math.sin((i + 1) * 0.42 + (trackSeed % 17) * 0.3)
            val b = kotlin.math.cos((i + 3) * 0.87)
            (0.28f + 0.68f * kotlin.math.abs((a * 0.65 + b * 0.35).toFloat())).coerceIn(0.22f, 1.0f)
        }
    }

    val thumbScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isScrubbing) 1.38f else 1f,
        animationSpec = motion.microSpringSpec(),
        label = "centeredThumbScale",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(gesture)
            .height(42.dp)
            .clipToBounds()
            .testTag("seekbar_zone_centered"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val centerX = w * 0.5f
            val centerY = h * 0.5f
            val played = progress()
            val trackSpan = if (followPlayhead) w * 1.1f else w
            val startX = if (followPlayhead) centerX - played * trackSpan else 0f
            val headX = if (followPlayhead) centerX else (played * w).coerceIn(2f, w - 2f)
            val barSlot = trackSpan / barCount.toFloat()
            val barWidth = (barSlot * (if (isScrubbing) 0.62f else 0.54f)).coerceAtLeast(2.5f)
            val maxBarHeight = h * (if (isScrubbing) 0.84f else 0.72f)

            drawLine(
                color = trackBaseColor,
                start = Offset(startX, centerY),
                end = Offset(startX + trackSpan, centerY),
                strokeWidth = if (isScrubbing) 3.5f else 2f,
            )

            for (i in 0 until barCount) {
                val barCenterX = startX + (i + 0.5f) * barSlot
                if (barCenterX < -barWidth || barCenterX > w + barWidth) continue
                val barH = maxBarHeight * waveHeights[i]
                val edgeFade = if (followPlayhead) {
                    val edgeDist = abs(barCenterX - centerX) / (w * 0.5f)
                    (1f - (edgeDist - 0.72f).coerceAtLeast(0f) / 0.28f).coerceIn(0.18f, 1f)
                } else 1f
                val isPlayed = barCenterX <= headX
                drawRoundRect(
                    color = (if (isPlayed) primaryColor else unplayedColor).copy(alpha = edgeFade),
                    topLeft = Offset(barCenterX - barWidth * 0.5f, centerY - barH * 0.5f),
                    size = Size(barWidth, barH),
                    cornerRadius = CornerRadius(barWidth * 0.5f, barWidth * 0.5f),
                )
            }

            drawLine(
                color = surfaceColor.copy(alpha = 0.75f),
                start = Offset(headX, 2f),
                end = Offset(headX, h - 2f),
                strokeWidth = 7f * thumbScale,
            )
            val playheadHalfW = 1.5.dp.toPx() * thumbScale
            drawRoundRect(
                color = primaryColor,
                topLeft = Offset(headX - playheadHalfW, 1.dp.toPx()),
                size = Size(playheadHalfW * 2f, h - 2.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
        }
    }
}

@Composable
private fun ClassicLinearSeekbar(
    progress: () -> Float,
    isScrubbing: Boolean,
    gesture: Modifier,
    bufferedFraction: Float = 0f,
) {
    val motion = LocalDazzitMotion.current
    val trackHeightDp by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isScrubbing) 10f else 6f,
        animationSpec = motion.microSpringSpec(),
        label = "linearTrackHeight",
    )
    val thumbSizeDp by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isScrubbing) 22f else 14f,
        animationSpec = motion.microSpringSpec(),
        label = "linearThumbSize",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .then(gesture)
            .height(34.dp)
            .testTag("seekbar_zone_linear"),
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackWidthPx = constraints.maxWidth.toFloat()
        val bufferColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
        val playedColor = MaterialTheme.colorScheme.primary
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeightDp.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .drawBehind {
                    val played = progress().coerceIn(0f, 1f)
                    val round = CornerRadius(size.height / 2f)
                    if (bufferedFraction > played) {
                        drawRoundRect(bufferColor, size = Size(size.width * bufferedFraction.coerceAtMost(1f), size.height), cornerRadius = round)
                    }
                    drawRoundRect(playedColor, size = Size(size.width * played, size.height), cornerRadius = round)
                },
        )
        val thumbRadius = thumbSizeDp * 0.5f
        Box(
            modifier = Modifier
                .offset {
                    val x = (trackWidthPx * progress()).roundToInt() - thumbRadius.dp.roundToPx()
                    IntOffset(x.coerceIn(0, (trackWidthPx - thumbSizeDp.dp.roundToPx()).toInt().coerceAtLeast(0)), 0)
                }
                .size(thumbSizeDp.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape),
        )
    }
}

private enum class MetadataPopupKind(
    val label: String,
    val libraryCategory: LibraryCategory,
    val localActionLabel: String,
    val youtubeActionLabel: String,
) {
    TITLE(
        label = "Title",
        libraryCategory = LibraryCategory.SONGS,
        localActionLabel = "See Song in Local Library",
        youtubeActionLabel = "Open Song on YouTube Music",
    ),
    ARTIST(
        label = "Artist",
        libraryCategory = LibraryCategory.ARTISTS,
        localActionLabel = "See Artist in Local Library",
        youtubeActionLabel = "Open Artist on YouTube Music",
    ),
    ALBUM(
        label = "Album",
        libraryCategory = LibraryCategory.ALBUMS,
        localActionLabel = "See Album in Local Library",
        youtubeActionLabel = "Open Album on YouTube Music",
    ),
    LOCATION(
        label = "Location",
        libraryCategory = LibraryCategory.FOLDERS,
        localActionLabel = "Open Folder in Local Library",
        youtubeActionLabel = "Open on YouTube Music",
    ),
}

private data class MetadataPopupSelection(
    val kind: MetadataPopupKind,
    val displayValue: String,
    val searchQuery: String,
    val youtubeUrl: String,
)

internal data class StreamRoomBadge(
    val label: String,
    val active: Boolean,
)

/**
 * Read-only badge label for Stream Info when Rust reports [OutputStatus.IDLE] during an active
 * Widdit room or DAC It! stream. Never produces an [OutputStatus] and never claims Bit-Perfect.
 */
internal fun resolveStreamInfoRoomBadge(
    outputStatus: OutputStatus,
    widditPlayback: WidditPlayback,
    dacItSending: Boolean,
    isPlaying: Boolean,
    senderPaused: Boolean,
    senderIdle: Boolean,
    muteHost: Boolean = false,
): StreamRoomBadge? {
    if (outputStatus != OutputStatus.IDLE) return null
    return when {
        widditPlayback == WidditPlayback.OFFLINE_HOST -> when {
            senderPaused -> StreamRoomBadge("WIDDIT · PAUSED", active = false)
            isPlaying && !senderIdle -> StreamRoomBadge(
                if (muteHost) "WIDDIT · STREAMING" else "WIDDIT · PLAYING",
                active = true,
            )
            else -> StreamRoomBadge("WIDDIT · HOSTING", active = false)
        }
        widditPlayback.onlineHost -> if (isPlaying) {
            StreamRoomBadge("WIDDIT · PLAYING", active = true)
        } else {
            StreamRoomBadge("WIDDIT · HOSTING", active = false)
        }
        widditPlayback == WidditPlayback.OFFLINE_GUEST -> if (isPlaying) {
            StreamRoomBadge("WIDDIT · LISTENING", active = true)
        } else {
            StreamRoomBadge("WIDDIT · GUEST", active = false)
        }
        dacItSending -> when {
            senderPaused -> StreamRoomBadge("STREAM · PAUSED", active = false)
            isPlaying && !senderIdle -> StreamRoomBadge("STREAM · SENDING", active = true)
            else -> StreamRoomBadge("STREAM · READY", active = false)
        }
        else -> null
    }
}

private data class StreamInfoRowItem(
    val label: String,
    val value: String,
    val testTag: String? = null,
    val onClick: (() -> Unit)? = null,
    val liveValue: (() -> String)? = null,
)

// A provider can block on removable storage. Never retain the previous track's verdict while reading.
@Composable
private fun <T : Any> rememberHeaderReport(readsFile: Boolean, vararg keys: Any?, analyze: () -> T): T? {
    if (!readsFile) return remember(*keys) { analyze() }
    val result = remember(*keys) { mutableStateOf<T?>(null) }
    LaunchedEffect(result) {
        result.value = withContext(Dispatchers.IO) { analyze() }
    }
    return result.value
}

/**
 * Apple-style rubber-band displacement curve for 4-direction transport button flicks.
 * Keeps finger tracking physical and bounded in Up / Down / Left / Right directions.
 */
internal fun transportRubberBand(dragPx: Float, limitPx: Float = 28f): Float {
    if (dragPx == 0f || limitPx <= 0f) return 0f
    val c = 0.55f
    val absD = kotlin.math.abs(dragPx)
    val mag = (absD * limitPx * c) / (limitPx + c * absD)
    return if (dragPx < 0f) -mag else mag
}

/**
 * Standalone Queue transport button with live remappable Tap and 4-direction
 * swipe actions plus Apple-style rubber-band spring recoil.
 */
@Composable
internal fun QueueFlickButton(
    size: androidx.compose.ui.unit.Dp,
    tapAction: app.dazzit.player.data.TransportTapAction,
    swipeUp: app.dazzit.player.data.QueueSwipeAction,
    swipeDown: app.dazzit.player.data.QueueSwipeAction,
    swipeLeft: app.dazzit.player.data.QueueSwipeAction,
    swipeRight: app.dazzit.player.data.QueueSwipeAction,
    onOpenQueue: () -> Unit,
    onClearQueue: () -> Unit,
    onCycleMode: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleLyrics: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenEq: () -> Unit,
    onOpenAbCompare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalDazzitMotion.current
    val emitPlayerSfx = LocalPlayerUiSfx.current
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val offsetX by androidx.compose.animation.core.animateFloatAsState(
        targetValue = transportRubberBand(dragX, 26f),
        animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
        label = "queueFlickX",
    )
    val offsetY by androidx.compose.animation.core.animateFloatAsState(
        targetValue = transportRubberBand(dragY, 26f),
        animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
        label = "queueFlickY",
    )
    val latestUp by rememberUpdatedState(swipeUp)
    val latestDown by rememberUpdatedState(swipeDown)
    val latestLeft by rememberUpdatedState(swipeLeft)
    val latestRight by rememberUpdatedState(swipeRight)

    fun execSwipe(action: app.dazzit.player.data.QueueSwipeAction) {
        when (action) {
            app.dazzit.player.data.QueueSwipeAction.UNASSIGNED -> Unit
            app.dazzit.player.data.QueueSwipeAction.OPEN_QUEUE,
            app.dazzit.player.data.QueueSwipeAction.OPEN_HISTORY -> onOpenQueue()
            app.dazzit.player.data.QueueSwipeAction.CLEAR_QUEUE -> onClearQueue()
            app.dazzit.player.data.QueueSwipeAction.SHUFFLE_QUEUE -> onCycleMode()
            app.dazzit.player.data.QueueSwipeAction.PREVIOUS_TRACK -> onSkipPrevious()
            app.dazzit.player.data.QueueSwipeAction.NEXT_TRACK -> onSkipNext()
            app.dazzit.player.data.QueueSwipeAction.TOGGLE_LYRICS -> onToggleLyrics()
            app.dazzit.player.data.QueueSwipeAction.OPEN_LIBRARY -> onOpenLibrary()
            app.dazzit.player.data.QueueSwipeAction.OPEN_EQ -> onOpenEq()
        }
    }

    fun execTap() {
        emitPlayerSfx(PlayerUiSfx.UI_TICK)
        when (tapAction) {
            app.dazzit.player.data.TransportTapAction.DEFAULT,
            app.dazzit.player.data.TransportTapAction.OPEN_QUEUE,
            app.dazzit.player.data.TransportTapAction.OPEN_HISTORY -> onOpenQueue()
            app.dazzit.player.data.TransportTapAction.CYCLE_MODE -> onCycleMode()
            app.dazzit.player.data.TransportTapAction.TOGGLE_LYRICS -> onToggleLyrics()
            app.dazzit.player.data.TransportTapAction.OPEN_LIBRARY -> onOpenLibrary()
            app.dazzit.player.data.TransportTapAction.OPEN_EQ -> onOpenEq()
            app.dazzit.player.data.TransportTapAction.OPEN_AB_COMPARE -> onOpenAbCompare()
            app.dazzit.player.data.TransportTapAction.NONE -> Unit
        }
    }
    // The gestures outlive a recomposition, so they always reach the newest actions through these.
    val latestTap by rememberUpdatedState { execTap() }
    val latestSwipe by rememberUpdatedState { action: app.dazzit.player.data.QueueSwipeAction -> execSwipe(action) }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                if (motion.enabled) {
                    translationX = offsetX
                    translationY = offsetY
                }
            }
            .applePressScale(0.92f)
            .clip(CircleShape)
            .playerButtonPlate(MaterialTheme.colorScheme.onSurface)
            .actsAsButton { latestTap() }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { latestTap() })
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { dragX = 0f; dragY = 0f },
                    onDragCancel = { dragX = 0f; dragY = 0f },
                    onDrag = { change, drag ->
                        change.consume()
                        dragX += drag.x
                        dragY += drag.y
                    },
                    onDragEnd = {
                        if (abs(dragY) >= abs(dragX) && abs(dragY) > 28f) {
                            emitPlayerSfx(PlayerUiSfx.UI_TICK)
                            latestSwipe(if (dragY < 0f) latestUp else latestDown)
                        } else if (abs(dragX) > abs(dragY) && abs(dragX) > 36f) {
                            emitPlayerSfx(PlayerUiSfx.UI_TICK)
                            latestSwipe(if (dragX < 0f) latestLeft else latestRight)
                        }
                        dragX = 0f
                        dragY = 0f
                    },
                )
            }
            .testTag("queue_flick_button"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
            contentDescription = "Queue",
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun FileInfoSheet(
    uiState: DazzitUiState,
    onOpenProbe: () -> Unit,
    onOpenEq: () -> Unit,
    onViewLocalMetadata: ((LibraryCategory, String) -> Unit)? = null,
    onDismiss: () -> Unit = {},
) {
    if (app.dazzit.player.core.AbCompareSessionBus.maskSpoilers) {
        val msg = remember(app.dazzit.player.core.AbCompareSessionBus.spoilerSeed) {
            app.dazzit.player.core.BlindSpoilerMessages.pick(app.dazzit.player.core.AbCompareSessionBus.spoilerSeed)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "AUDIO INFO HIDDEN",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = msg,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            app.dazzit.player.ui.hig.HigButton(
                text = "Back to listening",
                onClick = onDismiss,
                style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
            )
        }
        return
    }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val extraActions = LocalPlayerExtraActions.current
    val track = uiState.activeTrack
    val facts: OutputFacts? = uiState.outputFacts
    val dspExtras = remember(
        uiState.settings, uiState.activeOutputDeviceType, uiState.roomKey, uiState.roomPreview, uiState.noiseSession,
        uiState.eqAudition, uiState.casting, track,
    ) { uiState.dspExtras() }
    val flacReport = rememberHeaderReport(
        track?.uri != null && track.codec == LocalCodec.FLAC, context, track,
    ) {
        AudioAnalysisEngine.analyzeFlacGenuineness(context, track)
    }
    val dsdReport = rememberHeaderReport(
        track?.uri != null && track.codec.isDsd(), context, track, uiState.directDsdPath, uiState.dsdReport,
    ) {
        AudioAnalysisEngine.analyzeDsdGenuineness(context, track, uiState.directDsdPath, uiState.dsdReport)
    }
    // This card displays gain and format only. Live stream stability has its own row below.
    val masteringReport = remember(
        track,
        uiState.outputStatus,
        uiState.eqEnabled,
        uiState.eqPreset,
        dspExtras,
    ) {
        AudioAnalysisEngine.analyzeMastering(track, uiState)
    }

    var activePopup by remember { mutableStateOf<MetadataPopupSelection?>(null) }
    var showVersion by remember(track?.id) { mutableStateOf(false) }
    if (showVersion && track != null) {
        app.dazzit.player.ui.components.SongVersionSheet(track, uiState.queue) { showVersion = false }
    }

    fun openMetadataPopup(kind: MetadataPopupKind) {
        val t = track ?: return
        val rawValue = when (kind) {
            MetadataPopupKind.TITLE -> t.title.ifBlank { "Untitled" }
            MetadataPopupKind.ARTIST -> t.artist.ifBlank { "Unknown Artist" }
            MetadataPopupKind.ALBUM -> t.album.ifBlank { "Unknown Album" }
            MetadataPopupKind.LOCATION -> when {
                t.isReferenceTone -> "Internal Reference"
                t.uri != null -> t.uri.toString()
                t.videoId != null -> "YouTube (${t.videoId})"
                else -> "Local Library"
            }
        }
        val folderHint = t.uri?.lastPathSegment
            ?.substringBeforeLast('/', "")
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
        val localQuery = when (kind) {
            MetadataPopupKind.TITLE -> t.title
            MetadataPopupKind.ARTIST -> t.artist
            MetadataPopupKind.ALBUM -> t.album
            MetadataPopupKind.LOCATION -> folderHint ?: t.title
        }.trim()
        val ytUrl = when {
            kind == MetadataPopupKind.LOCATION && !t.videoId.isNullOrBlank() ->
                "https://music.youtube.com/watch?v=${Uri.encode(t.videoId)}"
            kind == MetadataPopupKind.ARTIST ->
                "https://music.youtube.com/search?q=${Uri.encode(t.artist)}"
            kind == MetadataPopupKind.ALBUM ->
                "https://music.youtube.com/search?q=${Uri.encode(listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" "))}"
            else ->
                "https://music.youtube.com/search?q=${Uri.encode(listOf(t.title, t.artist).filter { it.isNotBlank() }.joinToString(" "))}"
        }
        activePopup = MetadataPopupSelection(
            kind = kind,
            displayValue = rawValue,
            searchQuery = localQuery,
            youtubeUrl = ytUrl,
        )
    }

    val locationSummary = track?.let {
        when {
            it.isReferenceTone -> "Reference"
            it.uri != null -> it.uri.lastPathSegment ?: it.uri.toString()
            it.videoId != null -> "YT ${it.videoId}"
            else -> "Local"
        }
    } ?: "—"

    val bufferMs by rememberUpdatedState(uiState.streamBufferMs)
    val underruns by rememberUpdatedState(uiState.streamUnderruns)
    val playbackItems = remember(
        track,
        facts?.deviceType,
        facts?.mixerBehaviorGranted,
        uiState.eqEnabled,
        uiState.settings.pureMode,
        uiState.widditPlayback,
        uiState.dacItSending,
    ) {
        buildList {
            add(
                StreamInfoRowItem(
                    label = "Title",
                    value = track?.title?.ifBlank { "Untitled" } ?: "None",
                    testTag = "stream_info_meta_title",
                    onClick = if (track != null) ({ openMetadataPopup(MetadataPopupKind.TITLE) }) else null,
                ),
            )
            add(
                StreamInfoRowItem(
                    label = "Artist",
                    value = track?.artist?.ifBlank { "—" } ?: "—",
                    testTag = "stream_info_meta_artist",
                    onClick = if (track != null) ({ openMetadataPopup(MetadataPopupKind.ARTIST) }) else null,
                ),
            )
            add(
                StreamInfoRowItem(
                    label = "Album",
                    value = track?.album?.ifBlank { "—" } ?: "—",
                    testTag = "stream_info_meta_album",
                    onClick = if (track != null) ({ openMetadataPopup(MetadataPopupKind.ALBUM) }) else null,
                ),
            )
            if (track != null && !track.isReferenceTone) add(
                StreamInfoRowItem(
                    label = "Version",
                    value = app.dazzit.player.core.SongVersions.describe(track).label,
                    testTag = "stream_info_version",
                    onClick = { showVersion = true },
                ),
            )
            add(
                StreamInfoRowItem(
                    label = "Location",
                    value = locationSummary,
                    testTag = "stream_info_meta_location",
                    onClick = if (track != null) ({ openMetadataPopup(MetadataPopupKind.LOCATION) }) else null,
                ),
            )
            add(
                StreamInfoRowItem(
                    label = "Source",
                    value = when {
                        track == null -> "Idle"
                        track.videoId != null -> "Stream"
                        track.isReferenceTone -> "Reference"
                        else -> "Local File"
                    },
                ),
            )
            add(StreamInfoRowItem("Format", track?.let { "${it.codec.name}, ${it.format.formatted()}" } ?: "—"))
            add(StreamInfoRowItem("Bitrate", track?.let { "${it.bitrateKbps} kbps" } ?: "—"))
            add(StreamInfoRowItem("Duration", track?.let { formatDurationMs(it.durationMs) } ?: "—"))
            val sinkLabel = facts?.deviceType?.name ?: when {
                uiState.widditPlayback == WidditPlayback.OFFLINE_HOST -> "Widdit Room"
                uiState.dacItSending -> "DAC It! Stream"
                else -> "Auto"
            }
            add(StreamInfoRowItem("Sink", sinkLabel))
            add(StreamInfoRowItem("Mixer", facts?.mixerBehaviorGranted?.name ?: "DEFAULT"))
            add(StreamInfoRowItem("Buffer", "", liveValue = { "$bufferMs ms, $underruns xrun" }))
            add(StreamInfoRowItem("EQ", if (uiState.eqEnabled && !uiState.settings.pureMode) "Active" else "Off"))
        }
    }

    val flacItems = remember(flacReport) {
        if (flacReport == null) return@remember listOf("MD5", "Density", "Header", "Check 1").map {
            StreamInfoRowItem(it, "—")
        }
        buildList {
            flacReport.md5Verified?.let {
                add(StreamInfoRowItem("MD5", if (it) "Verified" else "Zeroed"))
            }
            flacReport.compressionPercent?.let { pct ->
                add(StreamInfoRowItem("Density", "$pct% (${flacReport.rawPcmKbps ?: 0} kbps PCM)"))
            }
            if (flacReport.headerSampleRateHz != null && flacReport.headerBitsPerSample != null) {
                add(StreamInfoRowItem("Header", "${flacReport.headerBitsPerSample}-bit, ${flacReport.headerSampleRateHz / 1000} kHz"))
            }
            flacReport.details.forEachIndexed { idx, detail ->
                add(StreamInfoRowItem("Check ${idx + 1}", conciseAnalysisDetail(detail)))
            }
        }
    }

    val dsdItems = remember(dsdReport) {
        if (dsdReport == null) return@remember listOf("Container", "PDM Tier", "Transport", "Note 1").map {
            StreamInfoRowItem(it, "—")
        }
        buildList {
            add(StreamInfoRowItem("Container", conciseAnalysisDetail(dsdReport.containerFormat)))
            add(StreamInfoRowItem("PDM Tier", conciseAnalysisDetail(dsdReport.rateTier)))
            add(StreamInfoRowItem("Transport", conciseAnalysisDetail(dsdReport.transportPath)))
            dsdReport.details.forEachIndexed { idx, detail ->
                add(StreamInfoRowItem("Note ${idx + 1}", conciseAnalysisDetail(detail)))
            }
        }
    }

    val masteringItems = remember(masteringReport, track, dspExtras) {
        buildList {
            add(StreamInfoRowItem("Nyquist", "${String.format("%.1f", masteringReport.nyquistKhz)} kHz"))
            add(StreamInfoRowItem("Floor", "${String.format("%.1f", masteringReport.dynamicFloorDb)} dBFS"))
            add(StreamInfoRowItem("Headroom", conciseAnalysisDetail(masteringReport.clippingRisk)))
            add(StreamInfoRowItem("Bandwidth", conciseAnalysisDetail(masteringReport.bandwidthProfile)))
            add(
                StreamInfoRowItem(
                    "Dither",
                    if (dspExtras.ditherSettings.enabled) dspExtras.ditherSettings.shape.title else "Off",
                ),
            )
            add(
                StreamInfoRowItem(
                    "Tuning",
                    dspExtras.tuning432.referenceLabel,
                ),
            )
            if (dspExtras.tubeAmp.enabled) {
                add(StreamInfoRowItem("Tube Amp", dspExtras.tubeAmp.topology.title))
            }
            if (dspExtras.dazzmosphere.enabled) add(StreamInfoRowItem("Dazzmosphere", "On"))
            if (dspExtras.dazzhhh != null) add(StreamInfoRowItem("Dazzhhh", "On"))
            if (dspExtras.crossfeed != app.dazzit.player.core.dsp.CrossfeedLevel.OFF) {
                add(StreamInfoRowItem("Crossfeed", dspExtras.crossfeed.title))
            }
            if (dspExtras.impulseActive) add(StreamInfoRowItem("Correction", uiState.settings.impulseName))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .navigationBarsPadding()
            .testTag("stream_info_sheet"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Stream Info",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            val roomBadge = resolveStreamInfoRoomBadge(
                outputStatus = uiState.outputStatus,
                widditPlayback = uiState.widditPlayback,
                dacItSending = uiState.dacItSending,
                isPlaying = uiState.isPlaying,
                senderPaused = uiState.senderPaused,
                senderIdle = uiState.senderIdle,
                muteHost = uiState.muteHost,
            )
            if (roomBadge != null) {
                val badgeTint = if (roomBadge.active) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.outline
                }
                val badgeBg = if (roomBadge.active) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
                CompactStatusPill(
                    color = badgeBg,
                    borderColor = badgeTint.copy(alpha = 0.5f),
                    modifier = Modifier.testTag("stream_info_room_badge"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(badgeTint),
                    )
                    Icon(
                        imageVector = if (roomBadge.active) Icons.Outlined.SpeakerGroup else Icons.Outlined.PauseCircle,
                        contentDescription = null,
                        tint = badgeTint,
                        modifier = Modifier.size(CompactPillIconSize),
                    )
                    Text(text = roomBadge.label, color = badgeTint)
                }
            } else {
                FidelityStatusPill(status = uiState.outputStatus)
            }
        }

        if (track != null) {
            val player = playerModel()
            TextButton(onClick = player::switchSource) {
                Text(
                    text = if (track.videoId == null) "Switch to Stream" else "Switch to Library",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }

        if (track != null) {
            val trackPlays = uiState.playCountsById[track.id] ?: 0
            val totalLibraryPlays = remember(uiState.playCountsById) { uiState.playCountsById.values.sum() }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("stream_info_dual_play_counts"),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("This Track", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(playCountLabel(trackPlays), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Library Total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(playCountLabel(totalLibraryPlays), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        val dazzerResult = remember(track?.id, track?.codec, track?.format, track?.bitrateKbps) {
            app.dazzit.player.core.DazzerPointsEngine.scoreTrack(track)
        }
        var showDazzerBreakdown by remember { mutableStateOf(false) }
        if (dazzerResult != null) {
            val accent = when {
                dazzerResult.score >= 90 -> androidx.compose.ui.graphics.Color(0xFFF5C542)
                dazzerResult.score >= 76 -> MaterialTheme.colorScheme.primary
                else -> androidx.compose.ui.graphics.Color(0xFF94A3B8)
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showDazzerBreakdown = true }
                    .testTag("stream_info_dazzer_points_card"),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = accent.copy(alpha = 0.16f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = dazzerResult.grade,
                                color = accent,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${dazzerResult.score} Dazzer Points",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${dazzerResult.summary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (showDazzerBreakdown) {
                app.dazzit.player.ui.components.DazzerPointsBreakdownDialog(
                    track = track,
                    result = dazzerResult,
                    onDismiss = { showDazzerBreakdown = false },
                )
            }
        }

        // 1. Stream & File (Title, Artist, Album, Location clickable + expandable remainder)
        ExpandableAnalysisSectionCard(
            title = "Stream & File",
            verdict = uiState.playbackState.describe(),
            isHighlighted = true,
            items = playbackItems,
            sectionKey = "playback",
            testTag = "stream_info_playback_card",
        )

        // 2. FLAC
        ExpandableAnalysisSectionCard(
            title = "FLAC",
            verdict = flacReport?.verdict ?: "Checking…",
            isHighlighted = flacReport?.isGenuineFlac == true,
            items = flacItems,
            sectionKey = "flac",
            testTag = "stream_info_flac_card",
        )

        // 3. DSD
        ExpandableAnalysisSectionCard(
            title = "DSD",
            verdict = dsdReport?.verdict ?: "Checking…",
            isHighlighted = dsdReport?.isGenuineDsd == true,
            items = dsdItems,
            sectionKey = "dsd",
            testTag = "stream_info_dsd_card",
        )

        // 4. Mastering
        ExpandableAnalysisSectionCard(
            title = "Mastering",
            verdict = masteringReport.integrityVerdict,
            isHighlighted = track != null,
            items = masteringItems,
            sectionKey = "mastering",
            testTag = "stream_info_mastering_card",
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenEq),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = "Parametric EQ",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenProbe),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(
                    text = "DAC Probe",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            }
        }
    }

    val popup = activePopup
    if (popup != null) {
        app.dazzit.player.ui.hig.HigSheet(
            onDismissRequest = { activePopup = null },
            modifier = Modifier.testTag("stream_info_meta_popup"),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "${popup.kind.label} Action",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = popup.displayValue,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onViewLocalMetadata != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                activePopup = null
                                onViewLocalMetadata(popup.kind.libraryCategory, popup.searchQuery)
                            }
                            .testTag("stream_info_popup_local"),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LibraryMusic,
                                contentDescription = popup.kind.localActionLabel,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = popup.kind.localActionLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            activePopup = null
                            onDismiss()
                            val artistName = (track?.artist ?: "").trim()
                            val albumName = (track?.album ?: "").trim()
                            val titleName = (track?.title ?: "").trim()
                            when (popup.kind) {
                                MetadataPopupKind.ARTIST -> {
                                    val target = popup.searchQuery.ifBlank { artistName }
                                    if (target.isNotBlank()) extraActions.onOpenArtist(target)
                                }
                                MetadataPopupKind.ALBUM -> {
                                    val targetAlbum = popup.searchQuery.ifBlank { albumName }
                                    if (targetAlbum.isNotBlank()) {
                                        extraActions.onOpenAlbum(targetAlbum, artistName)
                                    } else if (artistName.isNotBlank()) {
                                        extraActions.onOpenArtist(artistName)
                                    }
                                }
                                MetadataPopupKind.TITLE, MetadataPopupKind.LOCATION -> {
                                    val searchTerm = listOf(titleName, artistName)
                                        .filter { it.isNotBlank() }
                                        .joinToString(" ")
                                        .ifBlank { popup.searchQuery }
                                    if (searchTerm.isNotBlank()) {
                                        extraActions.onOpenExploreQuery(searchTerm)
                                    }
                                }
                            }
                        }
                        .testTag("stream_info_popup_ytmusic"),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = when (popup.kind) {
                                MetadataPopupKind.ARTIST -> Icons.Outlined.Person
                                MetadataPopupKind.ALBUM -> Icons.Outlined.Album
                                else -> Icons.Outlined.LibraryMusic
                            },
                            contentDescription = popup.kind.youtubeActionLabel,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = popup.kind.youtubeActionLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (popup.kind == MetadataPopupKind.LOCATION) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                clipboard.setText(AnnotatedString(popup.displayValue))
                                activePopup = null
                            }
                            .testTag("stream_info_popup_copy"),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "Copy location",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Copy Location",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                app.dazzit.player.ui.hig.HigButton(
                    text = "Close",
                    onClick = { activePopup = null },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun conciseAnalysisDetail(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.length <= 44) return trimmed
    return trimmed.substringBefore(" —").substringBefore(";").take(44).trimEnd()
}

@Composable
private fun ExpandableAnalysisSectionCard(
    title: String,
    verdict: String,
    isHighlighted: Boolean,
    items: List<StreamInfoRowItem>,
    sectionKey: String,
    testTag: String,
) {
    val accent = if (isHighlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    var expanded by remember(sectionKey) { mutableStateOf(false) }
    val visibleItems = if (expanded || items.size <= 4) items else items.take(4)
    val hiddenCount = (items.size - 4).coerceAtLeast(0)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                1.dp,
                if (isHighlighted) accent.copy(alpha = 0.28f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                RoundedCornerShape(16.dp),
            )
            .animateContentSize()
            .testTag(testTag),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                    maxLines = 1,
                    softWrap = false,
                )
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(start = 8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = verdict,
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            visibleItems.forEach { item ->
                InfoRow(item = item)
            }

            if (hiddenCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.7f))
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("stream_info_show_more_$sectionKey"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (expanded) "Show Less" else "Show More ($hiddenCount)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expanded) "Show Less" else "Show More",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp).size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoRow(item: StreamInfoRowItem) {
    val clickAction = item.onClick
    if (clickAction != null) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.85f),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = clickAction)
                .let { mod -> if (item.testTag != null) mod.testTag(item.testTag) else mod },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = item.value,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = "Inspect ${item.label}",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = item.liveValue?.invoke() ?: item.value,
                style = if (item.liveValue != null) {
                    MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
                } else MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun SmartDjSheet(
    uiState: DazzitUiState,
    onPivotVibe: () -> Unit,
    onSelectTrack: (LibraryTrack) -> Unit,
    onToggleVoice: (Boolean) -> Unit,
    onToggleTransitions: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Smart DJ",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                    .clickable(onClick = onPivotVibe)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("smart_dj_shift_vibe"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Shift Vibe",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }


        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { onToggleVoice(!uiState.settings.smartDjVoice) }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.RecordVoiceOver,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "Smart DJ Voice",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            app.dazzit.player.ui.hig.HigSwitch(
                checked = uiState.settings.smartDjVoice,
                onCheckedChange = onToggleVoice,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { onToggleTransitions(!uiState.settings.smartTransitions) }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "Smart Transitions",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            app.dazzit.player.ui.hig.HigSwitch(
                checked = uiState.settings.smartTransitions,
                onCheckedChange = onToggleTransitions,
            )
        }

        if (uiState.smartDjUpcoming.isNotEmpty()) {
            Text(
                text = "UP NEXT",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
            uiState.smartDjUpcoming.take(4).forEach { track ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.65f))
                        .clickable { onSelectTrack(track) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${track.artist}, ${track.codec.name}",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = formatDurationMs(track.durationMs),
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

val LocalToggleStopAfterTrack = androidx.compose.runtime.staticCompositionLocalOf<((String) -> Unit)?> { null }
val LocalSortQueueByHarmony = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

/** Keeps a dragged row under the finger when it swaps with a row of another height. */
internal fun queueSwapOffset(from: Int, size: Int, to: Int, otherSize: Int): Float =
    if (to > from) (from + size - to - otherSize).toFloat() else (from - to).toFloat()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QueueSheet(
    uiState: DazzitUiState,
    onPlayFromUpNext: (Int) -> Unit,
    onMoveUpNext: (Int, Int) -> Unit,
    onRemoveFromUpNext: (Int) -> Unit,
    onClearUpNext: () -> Unit,
    onToggleAutoContinue: ((Boolean) -> Unit)? = null,
    onToggleStopAfterTrack: ((String) -> Unit)? = null,
) {
    val resolvedStopAfter = onToggleStopAfterTrack ?: LocalToggleStopAfterTrack.current
    val sortQueueByHarmony = LocalSortQueueByHarmony.current
    val active = uiState.activeTrack
    val upNext = uiState.upNextQueue
    val autoContinueEnabled = uiState.settings.queueAutoContinueEnabled
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val latestUpNext by rememberUpdatedState(upNext)
    val latestOnMove by rememberUpdatedState(onMoveUpNext)

    var draggedIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var autoScrollVelocity by remember { mutableFloatStateOf(0f) }
    var showHistoryTab by remember { mutableStateOf(false) }

    val handleWidthPx = with(density) { 48.dp.toPx() }
    val autoScrollEdgePx = with(density) { 64.dp.toPx() }
    val maxAutoScrollPx = with(density) { 14.dp.toPx() }

    LaunchedEffect(draggedIndex, autoScrollVelocity) {
        if (draggedIndex == null || autoScrollVelocity == 0f) return@LaunchedEffect
        while (draggedIndex != null && autoScrollVelocity != 0f) {
            val consumed = listState.scrollBy(autoScrollVelocity)
            if (consumed != 0f) {
                val curIdx = draggedIndex ?: break
                val visible = listState.layoutInfo.visibleItemsInfo
                val curItem = visible.firstOrNull { it.index == curIdx }
                if (curItem != null) {
                    val curCenter = curItem.offset + curItem.size / 2f + dragOffsetY
                    val target = visible.firstOrNull { item ->
                        item.index != curIdx &&
                            curCenter in item.offset.toFloat()..(item.offset + item.size).toFloat()
                    }
                    if (target != null && target.index in latestUpNext.indices) {
                        val deltaOffset = queueSwapOffset(curItem.offset, curItem.size, target.offset, target.size)
                        latestOnMove(curIdx, target.index)
                        draggedIndex = target.index
                        dragOffsetY += deltaOffset
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            }
            kotlinx.coroutines.delay(16L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .navigationBarsPadding()
            .testTag("queue_sheet"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = if (showHistoryTab) "History" else "Up Next",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (!showHistoryTab && upNext.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (sortQueueByHarmony != null && upNext.size > 1) {
                        TextButton(
                            onClick = sortQueueByHarmony,
                            modifier = Modifier.testTag("queue_sort_harmony_button"),
                        ) {
                            Text("Match")
                        }
                    }
                    TextButton(
                        onClick = onClearUpNext,
                        modifier = Modifier.testTag("queue_clear_button"),
                    ) {
                        Text("Clear")
                    }
                }
            }
        }

        // Apple Music-style Up Next | History switcher available inside every player deck
        app.dazzit.player.ui.hig.HigSegmentedControl(
            options = listOf("Up Next", "History"),
            selectedIndex = if (showHistoryTab) 1 else 0,
            onSelect = { idx -> showHistoryTab = idx == 1 },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("queue_mode_segmented_control"),
        )

        if (showHistoryTab) {
            var historyQuery by remember { mutableStateOf("") }
            var hiddenHistoryKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
            val recent = remember(uiState.listeningStatsData.playLog, historyQuery, hiddenHistoryKeys) {
                val base = uiState.listeningStatsData.playLog.asReversed().filterNot { e ->
                    "${e.id}_${e.startedAtMs}" in hiddenHistoryKeys
                }
                val q = historyQuery.trim().lowercase()
                val filtered = if (q.isEmpty()) base else base.filter {
                    it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
                }
                filtered.take(50)
            }
            OutlinedTextField(
                value = historyQuery,
                onValueChange = { historyQuery = it },
                placeholder = { Text("Search history") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("queue_history_search_input"),
            )
            if (recent.isEmpty()) {
                Text(
                    text = if (historyQuery.isBlank()) "No playback history yet." else "No matching history entries.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(recent.size, key = { idx -> "${recent[idx].id}_${recent[idx].startedAtMs}_$idx" }) { idx ->
                        val entry = recent[idx]
                        val rowKey = "${entry.id}_${entry.startedAtMs}"
                        var dragX by remember(rowKey) { mutableFloatStateOf(0f) }
                        val animX by androidx.compose.animation.core.animateFloatAsState(
                            targetValue = dragX,
                            animationSpec = app.dazzit.player.ui.hig.higSnappySpring(),
                            label = "historySwipeX",
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { translationX = animX }
                                .pointerInput(rowKey) {
                                    detectHorizontalDragGestures(
                                        onDragEnd = {
                                            if (dragX < -160f) {
                                                hiddenHistoryKeys = hiddenHistoryKeys + rowKey
                                            }
                                            dragX = 0f
                                        },
                                        onDragCancel = { dragX = 0f },
                                        onHorizontalDrag = { change, dx ->
                                            change.consume()
                                            dragX = (dragX + dx).coerceAtMost(0f)
                                        },
                                    )
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = entry.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = entry.codecName,
                                style = MonoSmStyle,
                                color = if (entry.isLossless) androidx.compose.ui.graphics.Color(0xFF30D158) else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            return@Column
        }

        if (onToggleAutoContinue != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable { onToggleAutoContinue(!autoContinueEnabled) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("queue_auto_continue_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Radio,
                    contentDescription = null,
                    tint = if (autoContinueEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-Continue",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (autoContinueEnabled) "Keeps playing similar songs" else "Stops when queue ends",
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                app.dazzit.player.ui.hig.HigSwitch(
                    checked = autoContinueEnabled,
                    onCheckedChange = onToggleAutoContinue,
                    modifier = Modifier.testTag("queue_auto_continue_switch"),
                )
            }
        }

        if (active != null) {
            Text(
                text = "NOW PLAYING",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StitchTrackArtwork(
                    uri = active.uri,
                    contentDescription = "${active.title} artwork",
                    coverUrl = active.coverUrl,
                    maxDimPx = 336,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(6.dp)),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = active.title,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = active.artist,
                        style = MonoSmStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val unlock = app.dazzit.player.ui.hig.LocalUnlockFirst.current
                val model = LocalAudioTools.current
                if (model != null && !active.isReferenceTone && upNext.none { it.isReferenceTone }) {
                    IconButton(
                        modifier = Modifier.size(48.dp).testTag("queue_save_playlist"),
                        onClick = {
                            if (unlock != null) unlock()
                            else model.createPlaylist(
                                "Queue, ${active.title.take(48)}",
                                app.dazzit.player.data.queueSnapshot(active, upNext),
                            )
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.PlaylistAdd,
                            contentDescription = "Save current track and Up Next as a playlist")
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "UP NEXT (${upNext.size})",
                style = MonoSmStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (upNext.size > 1) {
                Text(
                    text = "Drag handle to reorder",
                    style = MonoSmStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
        }

        if (upNext.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (autoContinueEnabled) "Discovery continues automatically" else "Queue empty",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            // Full queue list — no arbitrary height cap; fills available sheet height seamlessly
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .dapScroll(listState)
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (latestUpNext.size <= 1 || down.position.x > handleWidthPx) {
                                return@awaitEachGesture
                            }
                            val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                                down.position.y >= item.offset && down.position.y <= item.offset + item.size
                            } ?: return@awaitEachGesture

                            val pointerId = down.id
                            down.consume()
                            draggedIndex = hit.index
                            dragOffsetY = 0f
                            autoScrollVelocity = 0f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    val dy = change.positionChange().y
                                    if (dy != 0f) {
                                        change.consume()
                                        dragOffsetY += dy
                                        val curIdx = draggedIndex ?: continue
                                        val visible = listState.layoutInfo.visibleItemsInfo
                                        val curItem = visible.firstOrNull { it.index == curIdx }
                                        if (curItem != null) {
                                            val curCenter = curItem.offset + curItem.size / 2f + dragOffsetY
                                            val swapTarget = visible.firstOrNull { other ->
                                                other.index != curIdx &&
                                                    curCenter in other.offset.toFloat()..(other.offset + other.size).toFloat()
                                            }
                                            if (swapTarget != null && swapTarget.index in latestUpNext.indices) {
                                                val deltaOffset = queueSwapOffset(curItem.offset, curItem.size, swapTarget.offset, swapTarget.size)
                                                latestOnMove(curIdx, swapTarget.index)
                                                draggedIndex = swapTarget.index
                                                dragOffsetY += deltaOffset
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                        val vpStart = listState.layoutInfo.viewportStartOffset.toFloat()
                                        val vpEnd = listState.layoutInfo.viewportEndOffset.toFloat()
                                        val y = change.position.y
                                        autoScrollVelocity = when {
                                            y < vpStart + autoScrollEdgePx -> {
                                                val t = ((vpStart + autoScrollEdgePx - y) / autoScrollEdgePx).coerceIn(0f, 1f)
                                                -maxAutoScrollPx * t
                                            }
                                            y > vpEnd - autoScrollEdgePx -> {
                                                val t = ((y - (vpEnd - autoScrollEdgePx)) / autoScrollEdgePx).coerceIn(0f, 1f)
                                                maxAutoScrollPx * t
                                            }
                                            else -> 0f
                                        }
                                    }
                                }
                            } finally {
                                draggedIndex = null
                                dragOffsetY = 0f
                                autoScrollVelocity = 0f
                            }
                        }
                    }
                    .testTag("queue_full_list"),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(upNext, key = { idx, t -> "${t.id}_$idx" }) { idx, track ->
                    val isDragging = draggedIndex == idx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) dragOffsetY else 0f
                                scaleX = if (isDragging) 1.02f else 1f
                                scaleY = if (isDragging) 1.02f else 1f
                                shadowElevation = if (isDragging) 12f else 0f
                            }
                            .defaultMinSize(minHeight = 56.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest
                                else MaterialTheme.colorScheme.surfaceContainer,
                            )
                            .then(
                                if (isDragging) {
                                    Modifier.border(
                                        1.5.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                        RoundedCornerShape(12.dp),
                                    )
                                } else Modifier,
                            )
                            .clickable(enabled = draggedIndex == null) { onPlayFromUpNext(idx) }
                            .padding(end = 4.dp, top = 4.dp, bottom = 4.dp)
                            .testTag("queue_item_${track.id}_$idx"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // Dedicated 48.dp drag handle strip for immediate reorder
                        Box(
                            modifier = Modifier
                                .size(width = 48.dp, height = 48.dp)
                                .testTag("queue_drag_handle_$idx"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DragHandle,
                                contentDescription = "Drag to reorder ${track.title}",
                                tint = if (isDragging) {
                                    MaterialTheme.colorScheme.primary
                                } else if (upNext.size > 1) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        StitchTrackArtwork(
                            uri = track.uri,
                            contentDescription = "${track.title} artwork",
                            coverUrl = track.coverUrl,
                            maxDimPx = 336,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(6.dp)),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 4.dp),
                        ) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = track.artist,
                                style = MonoSmStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (resolvedStopAfter != null) {
                            val isStopArmed = uiState.stopAfterTrackId == track.id
                            IconButton(
                                onClick = { resolvedStopAfter(track.id) },
                                modifier = Modifier.testTag("queue_stop_after_$idx"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.StopCircle,
                                    contentDescription = if (isStopArmed) "Clear Curtain Call (stop after)" else "Curtain Call, stop after this",
                                    tint = if (isStopArmed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = { onRemoveFromUpNext(idx) },
                            modifier = Modifier.testTag("queue_remove_$idx"),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Remove from queue",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}


/**
 * Clean Apple-style "More" action sheet triggered by long-pressing Title or Artist in ANY of the
 * 6 Player UIs. Dynamically lists every [PlayerDockAction] NOT currently placed in the active
 * swipe bar so nothing is ever duplicated or unreachable.
 */
@Composable
fun PlayerMoreActionsSheet(
    track: LibraryTrack?,
    activeDockIds: List<String>,
    isLiked: Boolean,
    sleepTimerMinutes: Int?,
    onExecuteAction: (PlayerDockAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val complementary = remember(activeDockIds) {
        PlayerDockAction.complementaryMoreActions(activeDockIds)
            .filterNot { it == PlayerDockAction.EQUALIZER || it == PlayerDockAction.SPEED_PITCH }
    }

    val moreScroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .dapScroll(moreScroll)
            .verticalScroll(moreScroll)
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .navigationBarsPadding()
            .testTag("player_more_actions_sheet"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StitchTrackArtwork(
                uri = track?.uri,
                contentDescription = track?.title,
                coverUrl = track?.coverUrl.orEmpty(),
                maxDimPx = 336,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(8.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track?.title ?: "More Actions",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!track?.artist.isNullOrBlank()) {
                    Text(
                        text = track!!.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = "Close")
            }
        }

        PlayerAudioTools(activeDockIds) {
            onDismiss()
            onExecuteAction(PlayerDockAction.EQUALIZER)
        }
        if (complementary.isNotEmpty()) {
            complementary.forEach { action ->
                val item = action.toXmbDockAction(isLiked = isLiked, sleepTimerMinutes = sleepTimerMinutes)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.cardVeil(0.72f))
                        .clickable {
                            onDismiss()
                            onExecuteAction(action)
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("player_more_action_${action.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (action == PlayerDockAction.SLEEP_TIMER && sleepTimerMinutes != null) {
                        Text(
                            text = "${sleepTimerMinutes}m",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerDialog(
    activeMinutes: Int?,
    onSelectMinutes: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf<Int?>(null, 10, 15, 30, 45, 60)
    app.dazzit.player.ui.hig.HigSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("sleep_timer_dialog"),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Sleep Timer", style = MaterialTheme.typography.titleMedium)
            options.forEach { mins ->
                val selected = activeMinutes == mins
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                        .clickable {
                            onSelectMinutes(mins)
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = mins?.let { "$it min" } ?: "Off",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            app.dazzit.player.ui.hig.HigButton(
                text = "Close",
                onClick = onDismiss,
                style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun AddToPlaylistSheet(
    track: LibraryTrack?,
    playlists: List<CustomPlaylist>,
    onAddToPlaylist: (String, LibraryTrack) -> Unit,
    onCreatePlaylist: (String, List<LibraryTrack>) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .navigationBarsPadding()
            .testTag("add_to_playlist_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Add to Playlist",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (track != null) {
                        Text(
                            text = "${track.title} by ${track.artist}",
                            style = MonoSmStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Outlined.Close, contentDescription = "Close")
            }
        }

        if (track == null) {
            Text(
                text = "Load a track first to add it to a playlist.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("New playlist name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("add_to_playlist_new_input"),
                )
                Button(
                    enabled = newName.trim().isNotEmpty(),
                    onClick = {
                        val clean = newName.trim()
                        if (clean.isNotEmpty()) {
                            onCreatePlaylist(clean, listOf(track))
                            newName = ""
                            onDismiss()
                        }
                    },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("add_to_playlist_create_btn"),
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" Create")
                }
            }

            if (playlists.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No playlists yet — create one above.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(playlists, key = { _, p -> p.id }) { _, pl ->
                        val alreadyPresent = track.id in pl.trackIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable {
                                    onAddToPlaylist(pl.id, track)
                                    onDismiss()
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .testTag("add_to_playlist_item_${pl.id}"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${pl.trackIds.size} tracks",
                                    style = MonoSmStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (alreadyPresent) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = "Already in playlist",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Add to ${pl.name}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Four additional seekbar styles sharing the same seeking gesture:
 * - [SeekbarStyle.GLOW_BEAM]: Luminous gradient line with trailing ambient glow
 * - [SeekbarStyle.TAPE_SPOOL]: Analog graduated ruler tick marks + crisp marker needle
 * - [SeekbarStyle.DOT_MATRIX]: Minimal LED dot progress array
 * - [SeekbarStyle.ARC_RIBBON]: Gentle U-curve arc separator progress bar
 */
@Composable
private fun StyledAudiophileSeekbar(
    style: SeekbarStyle,
    progress: () -> Float,
    gesture: Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    val trackMuted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(gesture)
            .height(34.dp)
            .testTag("styled_seekbar_${style.name.lowercase()}"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawStyledSeekbar(style, progress().coerceIn(0f, 1f), accent, trackMuted)
        }
    }
}

/** Shared with the home screen widgets, which draw the same bars at rest. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStyledSeekbar(
    style: SeekbarStyle,
    clamped: Float,
    accent: androidx.compose.ui.graphics.Color,
    trackMuted: androidx.compose.ui.graphics.Color,
) {
    val midY = size.height * 0.5f
    val w = size.width
    val padX = 6.dp.toPx()
    val span = (w - padX * 2).coerceAtLeast(1f)
    val fillX = padX + span * clamped

    when (style) {
        SeekbarStyle.GLOW_BEAM -> {
            drawLine(
                color = trackMuted,
                start = Offset(padX, midY),
                end = Offset(w - padX, midY),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            if (clamped > 0.005f) {
                drawLine(
                    color = accent.copy(alpha = 0.28f),
                    start = Offset(padX, midY),
                    end = Offset(fillX, midY),
                    strokeWidth = 9.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = accent,
                    start = Offset(padX, midY),
                    end = Offset(fillX, midY),
                    strokeWidth = 3.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            drawCircle(
                color = androidx.compose.ui.graphics.Color.White,
                radius = 4.5.dp.toPx(),
                center = Offset(fillX, midY),
            )
        }

        SeekbarStyle.TAPE_SPOOL -> {
            val ticks = 42
            for (i in 0 until ticks) {
                val frac = i / (ticks - 1).toFloat()
                val x = padX + span * frac
                val tall = (i % 5 == 0)
                val halfH = if (tall) 7.5.dp.toPx() else 3.8.dp.toPx()
                drawLine(
                    color = if (frac <= clamped) accent else trackMuted,
                    start = Offset(x, midY - halfH),
                    end = Offset(x, midY + halfH),
                    strokeWidth = if (tall) 1.8.dp.toPx() else 1.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            drawLine(
                color = androidx.compose.ui.graphics.Color.White,
                start = Offset(fillX, midY - 11.dp.toPx()),
                end = Offset(fillX, midY + 11.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        SeekbarStyle.DOT_MATRIX -> {
            val dots = 32
            for (i in 0 until dots) {
                val frac = i / (dots - 1).toFloat()
                val x = padX + span * frac
                val active = frac <= clamped
                drawCircle(
                    color = if (active) accent else trackMuted,
                    radius = if (active) 3.1.dp.toPx() else 2.2.dp.toPx(),
                    center = Offset(x, midY),
                )
            }
        }

        SeekbarStyle.ARC_RIBBON -> {
            val sag = 8.dp.toPx()
            val trackPath = androidx.compose.ui.graphics.Path().apply {
                moveTo(padX, midY - sag * 0.4f)
                quadraticTo(w * 0.5f, midY + sag, w - padX, midY - sag * 0.4f)
            }
            drawPath(
                path = trackPath,
                color = trackMuted,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                ),
            )
            val steps = 40
            val activeSteps = (steps * clamped).toInt().coerceAtLeast(1)
            if (clamped > 0.005f) {
                val progPath = androidx.compose.ui.graphics.Path().apply {
                    for (i in 0..activeSteps) {
                        val t = (i / steps.toFloat()).coerceIn(0f, clamped)
                        val inv = 1f - t
                        val x = inv * inv * padX + 2 * inv * t * (w * 0.5f) + t * t * (w - padX)
                        val y = inv * inv * (midY - sag * 0.4f) + 2 * inv * t * (midY + sag) + t * t * (midY - sag * 0.4f)
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                }
                drawPath(
                    path = progPath,
                    color = accent,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 3.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    ),
                )
            }
        }

        else -> Unit
    }
}
