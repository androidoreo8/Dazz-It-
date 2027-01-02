package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.cardVeil
import app.dazzit.player.ui.hig.HigSlider
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SpeakerGroup
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.data.PlayerDockAction
import app.dazzit.player.data.PlayerNavButtonTarget
import app.dazzit.player.ui.components.PrimaryNavTab
import app.dazzit.player.ui.components.StitchPrimaryNavIcon
import app.dazzit.player.ui.theme.LocalDazzitAdaptive
import app.dazzit.player.ui.theme.applePressScale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow

internal class TransportLayout(
    width: Dp, split: Boolean, anchor: Int, edge: Dp, clearance: Dp,
    normal: Dp, play: Dp, count: Int, hasNav: Boolean,
) {
    private val available = width - clearance
    val spacing = when {
        split && available >= 320.dp -> 16.dp
        available >= 280.dp -> 12.dp
        available >= 180.dp -> 8.dp
        else -> 4.dp
    }
    val button = if (split) ((available - spacing * count - 12.dp) / (count + 1)).value.toInt().dp
        .coerceIn(44.dp, 60.dp) else normal
    val primary = if (split) button + 12.dp else play
    val group = (button + spacing) * (count - 1) + primary
    val showNav = hasNav && available >= group + button + spacing
    val gap = edge.coerceIn(0.dp, (available - group - if (showNav) button + spacing else 0.dp).coerceAtLeast(0.dp))
    val nav = when {
        anchor == 0 -> Alignment.CenterEnd
        anchor == 2 && width >= (group + gap + spacing) * 2 + button -> Alignment.Center
        else -> Alignment.CenterStart
    }
    val buttons = when {
        anchor == 0 -> Alignment.CenterStart
        anchor == 1 && width >= group + (clearance + if (showNav) button + spacing else 0.dp) * 2 -> Alignment.Center
        else -> Alignment.CenterEnd
    }
}

internal fun app.dazzit.player.ui.DazzitUiState.showSideLyrics(visible: Boolean) =
    !visible && isPlaying && !showLyrics && !activeLyrics?.lines.isNullOrEmpty() &&
        (settings.fadeActionDock || settings.fadeSeekbar || settings.fadeBottomButtons)

/** In portrait the lyrics take the controls' place once all of them have faded. A part you keep visible stays. */
internal fun app.dazzit.player.ui.DazzitUiState.showLowerLyrics(visible: Boolean) =
    settings.showBottomLyricsCaption && settings.fadeActionDock && settings.fadeSeekbar &&
        settings.fadeBottomButtons && showSideLyrics(visible)

/** The controls are away and lyrics have the screen. Scrolling keeps it that way; a tap or Back ends it. */
internal fun app.dazzit.player.ui.DazzitUiState.readingLyrics(visible: Boolean, split: Boolean) =
    !visible && isPlaying && (showLyrics || if (split) showSideLyrics(visible) else showLowerLyrics(visible))

@Composable
internal fun SideLyrics(state: app.dazzit.player.ui.DazzitUiState, seek: (Long) -> Unit, modifier: Modifier) {
    val settings = state.settings
    val tvMode = app.dazzit.player.ui.components.LocalTelevisionPlayer.current
    val fontScale = if (tvMode) maxOf(settings.lyricsFontScale, 1.32f) else settings.lyricsFontScale
    Box(modifier.clipToBounds().scrollOnly()) {
        app.dazzit.player.ui.components.CanvasLyricsStage(
            track = state.activeTrack, lyrics = state.activeLyrics, positionMs = state.positionMs,
            isLoading = state.isLoadingLyrics, isPlaying = state.isPlaying, controlsVisible = false,
            canvasBackdropEnabled = settings.lyricsCanvasBackdrop,
            animationStyle = settings.lyricsAnimationStyle, lyricsWindowStyle = settings.lyricsWindowStyle,
            lyricsBehavior = settings.lyricsBehavior, lyricsOffsetMs = settings.lyricsOffsetMs,
            fontScale = fontScale, centerAligned = settings.lyricsCenterAligned,
            autoRomanize = settings.autoRomanizeLyrics, swapRomanizationAsMain = settings.swapRomanizationAsMain,
            onSeekTo = seek, onLoadLrcFile = {}, artworkAlreadyVisible = true,
        )
    }
}

internal object PlayerControls {
    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("player_controls", Context.MODE_PRIVATE)

    private var fast: MutableState<Boolean>? = null
    fun performance(context: Context): MutableState<Boolean> =
        fast ?: mutableStateOf(prefs(context).getBoolean("performance", false)).also { fast = it }

    val pending = MutableStateFlow<String?>(null)
    fun actions(context: Context) = (0..1).mapNotNull {
        PlayerDockAction.byId(prefs(context).getString("slot$it", "").orEmpty())
    }.distinct()
}

/**
 * Live-updating snapshot of bottom player control layout preferences so changes in Settings
 * immediately reposition swipe buttons and the bottom-left minimize button.
 */
internal data class PlayerControlLayoutPrefs(
    val swipeAnchor: Int = 2,      // 0 = Left, 1 = Middle, 2 = Right
    val swipeBottomDp: Int = 0,
    val swipeEdgeDp: Int = 0,
    val minAnchor: Int = 0,        // 0 = Left (default), 1 = Middle, 2 = Right
    val minBottomDp: Int = 0,
    val minEdgeDp: Int = 0,
)

@Composable
internal fun rememberPlayerControlLayoutPrefs(): PlayerControlLayoutPrefs {
    val prefs = PlayerControls.prefs(LocalContext.current)
    fun read() = PlayerControlLayoutPrefs(
        swipeAnchor = prefs.getInt("anchor", 2),
        swipeBottomDp = prefs.getInt("bottom", 0),
        swipeEdgeDp = prefs.getInt("edge", 0),
        minAnchor = prefs.getInt("min_anchor", 0),
        minBottomDp = prefs.getInt("min_bottom", 0),
        minEdgeDp = prefs.getInt("min_edge", 0),
    )
    var snapshot by remember { mutableStateOf(read()) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            snapshot = read()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return snapshot
}

/**
 * Optional composition local allowing mechanical decks (such as Open Reel) to gate horizontal
 * track-skip swiping until prerequisite gestures (unthread & unmount) are completed.
 */
internal val LocalStageHorizontalSwipeGate = compositionLocalOf { true }

internal fun Modifier.horizontalTrackSkipSwipe(
    enabled: Boolean,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
): Modifier = composed {
    val latestEnabled by rememberUpdatedState(enabled)
    val latestPrev by rememberUpdatedState(onSkipPrevious)
    val latestNext by rememberUpdatedState(onSkipNext)
    pointerInput(Unit) {
        var dragX = 0f
        var consumed = false
        detectHorizontalDragGestures(
            onDragStart = {
                dragX = 0f
                consumed = false
            },
            onDragCancel = {
                dragX = 0f
                consumed = false
            },
            onDragEnd = {
                if (latestEnabled && !consumed) {
                    // Updated direction: swipe left = next/forward skip, swipe right = previous/reverse skip.
                    when {
                        dragX <= -72f -> latestNext()
                        dragX >= 72f -> latestPrev()
                    }
                }
                dragX = 0f
                consumed = false
            },
            onHorizontalDrag = { _, dragAmount ->
                if (!latestEnabled) return@detectHorizontalDragGestures
                dragX += dragAmount
            },
        )
    }
}

/**
 * The middle of the bottom button row. The minimize button sits on the same line, whatever the row's size.
 * Positions are compared with each other, so a sliding player never shakes it.
 */
internal class TransportLine {
    private var row: LayoutCoordinates? = null
    private var button: LayoutCoordinates? = null
    var shift by mutableIntStateOf(0)
        private set

    fun row(at: LayoutCoordinates) {
        row = at
        align()
    }

    fun button(at: LayoutCoordinates) {
        button = at
        align()
    }

    private fun align() {
        val line = row?.takeIf { it.isAttached } ?: return
        val own = button?.takeIf { it.isAttached } ?: return
        val middle = own.localPositionOf(line, Offset(0f, line.size.height / 2f)).y
        shift = (middle - own.size.height / 2f).roundToInt()
    }
}

internal val LocalTransportLine = staticCompositionLocalOf<TransportLine?> { null }

/** Marks the row that the minimize button lines up with. */
@Composable
internal fun Modifier.transportLine(): Modifier {
    val line = LocalTransportLine.current ?: return this
    return onGloballyPositioned(line::row)
}

/**
 * Shared bottom-left minimize/close button for all Player UIs.
 * Respects user position customization and automatically lifts above conflicting bottom buttons
 * in landscape mode.
 */
@Composable
internal fun BoxScope.PlayerMinimizeButton(
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
    avoidBottomConflictDp: Dp = 64.dp,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    testTag: String = "analog_player_minimize",
) {
    val layout = rememberPlayerControlLayoutPrefs()
    val horizontalAlign = when (layout.minAnchor) {
        1 -> Alignment.BottomCenter
        2 -> Alignment.BottomEnd
        else -> Alignment.BottomStart
    }
    // In landscape mode, if the minimize button shares the same horizontal zone as the swipe buttons,
    // lift it cleanly above the conflicting row so neither obscures the other.
    val conflictsWithSwipe = isLandscape && layout.minAnchor == layout.swipeAnchor
    val line = LocalTransportLine.current.takeIf { !conflictsWithSwipe && (layout.minAnchor == 0 || isLandscape) }
    val extraLandscapeLift = if (conflictsWithSwipe) avoidBottomConflictDp else 0.dp
    val bottomPadding = (layout.minBottomDp.dp + extraLandscapeLift).coerceAtLeast(0.dp)
    val startPad = if (layout.minAnchor == 0) (12 + layout.minEdgeDp).dp else 0.dp
    val endPad = if (layout.minAnchor == 2) (12 + layout.minEdgeDp).dp else 0.dp

    Box(
        modifier = modifier
            .align(horizontalAlign)
            .padding(start = startPad, end = endPad, bottom = bottomPadding)
            .zIndex(8f)
            .then(if (line == null) Modifier else Modifier.onGloballyPositioned(line::button).offset {
                // A row the listener moved far away in Edit Player Layout is left alone.
                IntOffset(0, line.shift.takeIf { abs(it) <= 48.dp.roundToPx() }?.minus(bottomPadding.roundToPx()) ?: 0)
            })
            .size(48.dp)
            .applePressScale(0.90f)
            .clip(CircleShape)
            .playerButtonPlate(tint)
            .clickable(onClick = onMinimize)
            .semantics { contentDescription = "Minimize player" }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.KeyboardArrowDown,
            contentDescription = "Minimize player",
            tint = tint,
        )
    }
}

/**
 * Renders the customizable Home/navigation button for any Player UI, supporting every destination
 * or hiding completely when [target] is [PlayerNavButtonTarget.OFF].
 */
@Composable
internal fun PlayerNavTargetIcon(
    target: PlayerNavButtonTarget,
    tint: Color,
    modifier: Modifier = Modifier,
    strokeWidthDp: Float = 1.8f,
) {
    when (target) {
        PlayerNavButtonTarget.HOME -> StitchPrimaryNavIcon(
            tab = PrimaryNavTab.HOME,
            tint = tint,
            strokeWidthDp = strokeWidthDp,
            modifier = modifier,
        )
        PlayerNavButtonTarget.LIBRARY -> StitchPrimaryNavIcon(
            tab = PrimaryNavTab.LIBRARY,
            tint = tint,
            strokeWidthDp = strokeWidthDp,
            modifier = modifier,
        )
        PlayerNavButtonTarget.EXPLORE -> Icon(
            imageVector = Icons.Outlined.Explore,
            contentDescription = null,
            tint = tint,
            modifier = modifier,
        )
        PlayerNavButtonTarget.EQ -> Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            tint = tint,
            modifier = modifier,
        )
        PlayerNavButtonTarget.OUTPUT -> Icon(
            imageVector = Icons.Outlined.SpeakerGroup,
            contentDescription = null,
            tint = tint,
            modifier = modifier,
        )
        PlayerNavButtonTarget.PROBE -> Icon(
            imageVector = Icons.Outlined.Memory,
            contentDescription = null,
            tint = tint,
            modifier = modifier,
        )
        PlayerNavButtonTarget.STATS -> Icon(
            imageVector = Icons.Outlined.BarChart,
            contentDescription = null,
            tint = tint,
            modifier = modifier,
        )
        PlayerNavButtonTarget.SETTINGS -> Icon(
            imageVector = Icons.Outlined.Settings,
            contentDescription = null,
            tint = tint,
            modifier = modifier,
        )
        PlayerNavButtonTarget.OFF -> Unit
    }
}

internal fun executePlayerNavTarget(
    target: PlayerNavButtonTarget,
    onNavigateHome: () -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigateEq: () -> Unit,
    onNavigateProbe: () -> Unit,
    onNavigateSettings: () -> Unit,
    extraActions: PlayerExtraActions,
) {
    when (target) {
        PlayerNavButtonTarget.HOME -> onNavigateHome()
        PlayerNavButtonTarget.LIBRARY -> onNavigateLibrary()
        PlayerNavButtonTarget.EXPLORE -> extraActions.onOpenExplore()
        PlayerNavButtonTarget.EQ -> onNavigateEq()
        PlayerNavButtonTarget.OUTPUT -> extraActions.onOpenOutputHub()
        PlayerNavButtonTarget.PROBE -> onNavigateProbe()
        PlayerNavButtonTarget.STATS -> extraActions.onOpenStats()
        PlayerNavButtonTarget.SETTINGS -> onNavigateSettings()
        PlayerNavButtonTarget.OFF -> Unit
    }
}

internal fun PlayerNavButtonTarget.accessibleLabel(): String = when (this) {
    PlayerNavButtonTarget.OFF -> ""
    else -> "Open $title"
}

@Composable
internal fun PlayerNavTargetButton(
    target: PlayerNavButtonTarget,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    strokeWidthDp: Float = 1.8f,
) {
    if (target == PlayerNavButtonTarget.OFF) return
    val adaptive = LocalDazzitAdaptive.current
    Box(
        modifier = modifier
            .size(adaptive.transportButtonSize)
            .applePressScale(0.92f)
            .clip(CircleShape)
            .playerButtonPlate(MaterialTheme.colorScheme.onSurface)
            .clickable(onClick = onClick)
            .semantics { contentDescription = target.accessibleLabel() }
            .testTag("home_nav_button"),
        contentAlignment = Alignment.Center,
    ) {
        PlayerNavTargetIcon(
            target = target,
            tint = tint,
            strokeWidthDp = strokeWidthDp,
            modifier = Modifier.size(24.dp),
        )
    }
}

internal fun Modifier.wakeOnly(faded: Boolean) = composed {
    val hidden = rememberUpdatedState(faded)
    pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(false, pass = PointerEventPass.Initial)
            if (hidden.value) {
                down.consume()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }
}

/** Lets a scroll through and keeps taps from doing anything here. */
internal fun Modifier.scrollOnly() = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(false, pass = PointerEventPass.Initial)
        var moved = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.any { (it.position - down.position).getDistance() > viewConfiguration.touchSlop }) moved = true
            val held = event.changes.any { it.pressed }
            if (!held && !moved) event.changes.forEach { it.consume() }
        } while (held)
    }
}

internal data class StudioPreview(val mechanismOpen: Boolean)
internal val LocalStudioPreview = compositionLocalOf<StudioPreview?> { null }

// The normal deck owns its door. Only Studio can supply an external position.
@Composable
internal fun rememberDeckDoorOpen(): MutableState<Boolean> {
    val preview = LocalStudioPreview.current
    return remember(preview) { mutableStateOf(preview?.mechanismOpen == true) }
}

@Composable
internal fun HandleDockCommand(action: (String) -> Unit) {
    if (LocalStudioPreview.current != null) return
    val current by rememberUpdatedState(action)
    LaunchedEffect(Unit) {
        PlayerControls.pending.collect { id ->
            if (id != null && PlayerControls.pending.compareAndSet(id, null)) current(id)
        }
    }
}

@Composable
internal fun PlayerControlOptions() {
    val prefs = PlayerControls.prefs(LocalContext.current)
    var side by remember { mutableIntStateOf(prefs.getInt("anchor", 2)) }
    var minAnchor by remember { mutableIntStateOf(prefs.getInt("min_anchor", 0)) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Swipe buttons", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Left", "Middle", "Right").forEachIndexed { i, name ->
                FilterChip(
                    selected = side == i,
                    onClick = { side = i; prefs.edit().putInt("anchor", i).apply() },
                    label = { Text(name) },
                )
            }
        }
        for (key in listOf("bottom", "edge")) {
            if (key == "edge" && side == 1) continue
            var margin by remember(key) { mutableIntStateOf(prefs.getInt(key, 0)) }
            Text("${if (key == "edge") "Side" else "Bottom"} $margin dp")
            HigSlider(margin.toFloat(), { margin = it.toInt(); prefs.edit().putInt(key, margin).apply() }, valueRange = 0f..80f)
        }

        Text("Minimize button", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(
            "Moves above other buttons in landscape.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Left", "Middle", "Right").forEachIndexed { i, name ->
                FilterChip(
                    selected = minAnchor == i,
                    onClick = { minAnchor = i; prefs.edit().putInt("min_anchor", i).apply() },
                    label = { Text(name) },
                )
            }
        }
        for ((key, label) in listOf("min_bottom" to "Bottom", "min_edge" to "Side")) {
            if (key == "min_edge" && minAnchor == 1) continue
            var margin by remember(key) { mutableIntStateOf(prefs.getInt(key, 0)) }
            Text("$label $margin dp")
            HigSlider(margin.toFloat(), { margin = it.toInt(); prefs.edit().putInt(key, margin).apply() }, valueRange = 0f..80f)
        }

        Text("Notification shortcuts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        repeat(2) { i ->
            var expanded by remember { mutableStateOf(false) }
            var id by remember { mutableStateOf(prefs.getString("slot$i", "").orEmpty()) }
            Box {
                OutlinedButton({ expanded = true }) { Text("${i + 1}. ${PlayerDockAction.byId(id)?.label ?: "None"}") }
                app.dazzit.player.ui.hig.HigPopoverMenu(expanded, { expanded = false }) {
                    (listOf(null) + PlayerDockAction.entries).forEach { item ->
                        DropdownMenuItem(text = { Text(item?.label ?: "None") }, onClick = {
                            id = item?.id.orEmpty()
                            prefs.edit().putString("slot$i", id).apply()
                            expanded = false
                        })
                    }
                }
            }
        }
    }
}
