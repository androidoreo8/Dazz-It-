package app.dazzit.player.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.DashboardCustomize
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.core.DeckLayoutMode
import app.dazzit.player.core.FreeformLayoutPrefs
import app.dazzit.player.core.FreeformLayoutStoreState
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.core.FreeformModuleState
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSheet
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higPressable
import app.dazzit.player.ui.hig.higSmoothSpring
import app.dazzit.player.ui.hig.rememberHigColors
import kotlin.math.abs

val LocalFreeformStyleKey = compositionLocalOf { "DEFAULT" }
val LocalFreeformEditMode = compositionLocalOf { false }
val LocalFreeformSnapCallback = compositionLocalOf<(Boolean) -> Unit> { {} }
val LocalFreeformHistoryAnimating = compositionLocalOf { false }
private val LocalModuleSlots = compositionLocalOf<MutableMap<FreeformModuleId, IntRect>?> { null }

/** Reuse each deck's measured gaps and heights. Landscape artwork stays in its own column. */
internal fun moduleShift(
    id: FreeformModuleId,
    slots: Map<FreeformModuleId, IntRect>,
    order: List<FreeformModuleId>,
): Int {
    val here = slots[id] ?: return 0
    val column = slots.filterValues { it.left < here.right && it.right > here.left && it.height > 0 }
    val native = column.entries.sortedBy { it.value.top }
    val target = order.filter { it in column }
    val index = target.indexOf(id)
    if (index < 0 || index >= native.size) return 0
    var top = native[index].value.top
    for (i in 0 until index) {
        top += column.getValue(target[i]).height - native[i].value.height
    }
    return top - here.top
}

/**
 * Wraps any music Player UI deck so it shares the same intuitive Edit Layout host:
 * subtle top-left customize pill when idle, and gridlines + yellow center-snap guide
 * + floating preset/Save/Reset/Done toolbar when editing.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun FreeformDeckEditHost(
    styleKey: String,
    enabled: Boolean = true,
    showFloatingTrigger: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    // Read the saved map before collectAsState takes its first snapshot, including in Studio.
    remember(context) { FreeformLayoutPrefs.ensureLoaded(context) }

    val states by FreeformLayoutPrefs.states.collectAsState()
    val editingStyleKey by FreeformLayoutPrefs.editingStyleKey.collectAsState()
    val editMode = enabled && editingStyleKey == styleKey
    var snapCenterX by remember(styleKey) { mutableStateOf(false) }

    val storeState = FreeformLayoutPrefs.stateFor(states, styleKey)
    var sessionSnapshot by remember(styleKey, editMode) {
        mutableStateOf(if (editMode) storeState else null)
    }
    // Generous undo/redo history (up to 200 distinct edits, always keeping the initial untouched state at index 0).
    var undoStack by remember(styleKey, editMode) { mutableStateOf<List<FreeformLayoutStoreState>>(emptyList()) }
    var redoStack by remember(styleKey, editMode) { mutableStateOf<List<FreeformLayoutStoreState>>(emptyList()) }
    var lastCommittedState by remember(styleKey, editMode) { mutableStateOf(storeState) }
    var lastHistoryPushMs by remember(styleKey, editMode) { mutableStateOf(0L) }
    var applyingHistory by remember(styleKey, editMode) { mutableStateOf(false) }
    var historyAnimToken by remember(styleKey, editMode) { mutableStateOf(0) }
    var isHistoryAnimating by remember(styleKey, editMode) { mutableStateOf(false) }

    LaunchedEffect(historyAnimToken) {
        if (historyAnimToken > 0) {
            isHistoryAnimating = true
            kotlinx.coroutines.delay(460L)
            isHistoryAnimating = false
        }
    }

    LaunchedEffect(storeState, editMode) {
        if (!editMode) return@LaunchedEffect
        if (applyingHistory) {
            applyingHistory = false
            lastCommittedState = storeState
            return@LaunchedEffect
        }
        val prev = lastCommittedState
        val changed = prev.modules != storeState.modules ||
            prev.moduleOrder != storeState.moduleOrder ||
            prev.layoutMode != storeState.layoutMode
        if (changed) {
            val now = android.os.SystemClock.elapsedRealtime()
            val shouldPush = undoStack.isEmpty() || (now - lastHistoryPushMs > 350L)
            if (shouldPush) {
                val updated = (undoStack + prev).let { list ->
                    if (list.size > 200) listOf(list.first()) + list.takeLast(199) else list
                }
                undoStack = updated
                lastHistoryPushMs = now
            }
            redoStack = emptyList()
            lastCommittedState = storeState
        }
    }

    var showUnsavedSheet by remember(styleKey, editMode) { mutableStateOf(false) }
    val isDirty = sessionSnapshot?.let { snap ->
        snap.modules != storeState.modules ||
            snap.moduleOrder != storeState.moduleOrder ||
            snap.layoutMode != storeState.layoutMode
    } ?: false

    val slots = remember(styleKey) { mutableStateMapOf<FreeformModuleId, IntRect>() }
    CompositionLocalProvider(
        LocalModuleSlots provides slots,
        LocalFreeformStyleKey provides styleKey,
        LocalFreeformEditMode provides editMode,
        LocalFreeformSnapCallback provides { snapCenterX = it },
        LocalFreeformHistoryAnimating provides isHistoryAnimating,
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            content()

            if (editMode) {
                FreeformGridGuidesOverlay(snapCenterX = snapCenterX)
                FreeformEditToolbar(
                    styleKey = styleKey,
                    storeState = storeState,
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                    onUndo = {
                        val target = undoStack.lastOrNull() ?: return@FreeformEditToolbar
                        undoStack = undoStack.dropLast(1)
                        redoStack = redoStack + storeState
                        applyingHistory = true
                        historyAnimToken++
                        FreeformLayoutPrefs.restoreState(context, styleKey, target)
                    },
                    onRedo = {
                        val target = redoStack.lastOrNull() ?: return@FreeformEditToolbar
                        redoStack = redoStack.dropLast(1)
                        undoStack = undoStack + storeState
                        applyingHistory = true
                        historyAnimToken++
                        FreeformLayoutPrefs.restoreState(context, styleKey, target)
                    },
                    onApply = {
                        sessionSnapshot = storeState
                    },
                    onDone = {
                        if (isDirty) {
                            showUnsavedSheet = true
                        } else {
                            snapCenterX = false
                            FreeformLayoutPrefs.setEditing(null)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding(),
                )
                if (showUnsavedSheet) {
                    HigSheet(onDismissRequest = { showUnsavedSheet = false }) {
                        val colors = rememberHigColors()
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Save layout changes?", style = HigType.title3, color = colors.label)
                            Text(
                                "You modified this Player UI layout. Save your changes before exiting?",
                                style = HigType.subheadline,
                                color = colors.secondaryLabel,
                            )
                            HigButton(
                                text = "Save & Exit",
                                onClick = {
                                    showUnsavedSheet = false
                                    snapCenterX = false
                                    FreeformLayoutPrefs.setEditing(null)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            HigButton(
                                text = "Discard Changes",
                                style = HigButtonStyle.Gray,
                                onClick = {
                                    sessionSnapshot?.let { FreeformLayoutPrefs.restoreState(context, styleKey, it) }
                                    showUnsavedSheet = false
                                    snapCenterX = false
                                    FreeformLayoutPrefs.setEditing(null)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            HigButton(
                                text = "Keep Editing",
                                style = HigButtonStyle.Tinted,
                                onClick = { showUnsavedSheet = false },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            } else if (enabled && showFloatingTrigger) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = HigSpacing.x2, top = 10.dp)
                        .size(HigSpacing.minTouch)
                        .zIndex(30f)
                        .higPressable(onClick = { FreeformLayoutPrefs.setEditing(styleKey) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF0A0F1A).copy(alpha = 0.56f))
                            .border(higHairline(), Color.White.copy(alpha = 0.16f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DashboardCustomize,
                            contentDescription = "Edit player layout",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Draws subtle alignment gridlines and a center-snap vertical guide using the user's
 * current theme colors (e.g. stock Daxx primary/secondary accents).
 */
@Composable
fun FreeformGridGuidesOverlay(
    snapCenterX: Boolean,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    val snapGuide = MaterialTheme.colorScheme.secondary
    Canvas(modifier = modifier.fillMaxSize().zIndex(40f)) {
        val step = size.width / 6f
        for (i in 1 until 6) {
            val x = step * i
            drawLine(
                color = accent.copy(alpha = 0.22f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1f,
            )
        }
        val yStep = size.height / 10f
        for (j in 1 until 10) {
            val y = yStep * j
            drawLine(
                color = accent.copy(alpha = 0.15f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
            )
        }
        if (snapCenterX) {
            val cx = size.width / 2f
            drawLine(
                color = snapGuide.copy(alpha = 0.35f),
                start = Offset(cx, 0f),
                end = Offset(cx, size.height),
                strokeWidth = 8f,
            )
            drawLine(
                color = accent,
                start = Offset(cx, 0f),
                end = Offset(cx, size.height),
                strokeWidth = 3f,
            )
        }
    }
}

/**
 * Wraps any Now Playing module so it renders cleanly at its saved offset/scale
 * in normal mode, and exposes drag-to-reposition + scale/collapse/hide controls in Edit Mode.
 */
@Composable
fun FreeformEditableModule(
    id: FreeformModuleId,
    modifier: Modifier = Modifier,
    allowReorder: Boolean = false,
    content: @Composable () -> Unit,
) {
    val styleKey = LocalFreeformStyleKey.current
    val editMode = LocalFreeformEditMode.current
    val onSnapCenterChanged = LocalFreeformSnapCallback.current
    val states by FreeformLayoutPrefs.states.collectAsState()
    val store = FreeformLayoutPrefs.stateFor(states, styleKey)
    val state = store.modules[id] ?: FreeformModuleState()
    if (state.hidden && !editMode) return
    val slots = LocalModuleSlots.current
    val order = store.moduleOrder
    val placement = if (slots != null && order != FreeformModuleId.entries) {
        DisposableEffect(slots, id) { onDispose { slots.remove(id) } }
        // Measure outside the translated layer so reordering cannot feed back into the next placement.
        Modifier.onPlaced { slots[id] = IntRect(it.positionInRoot().round(), it.size) }
            .layout { measurable, constraints ->
                val child = measurable.measure(constraints)
                layout(child.width, child.height) { child.place(0, 0) }
            }
            .graphicsLayer { translationY = moduleShift(id, slots, order).toFloat() }
    } else Modifier

    FreeformEditableModule(
        styleKey = styleKey,
        id = id,
        state = state,
        editMode = editMode,
        onSnapCenterChanged = onSnapCenterChanged,
        allowReorder = allowReorder || store.layoutMode == DeckLayoutMode.STACK,
        modifier = modifier.then(placement),
        content = content,
    )
}

@Composable
fun FreeformEditableModule(
    styleKey: String,
    id: FreeformModuleId,
    state: FreeformModuleState,
    editMode: Boolean,
    onSnapCenterChanged: (Boolean) -> Unit,
    allowReorder: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (state.hidden && !editMode) return

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val accent = MaterialTheme.colorScheme.primary
    var dragX by remember(styleKey, id, editMode) { mutableFloatStateOf(state.offsetX) }
    var dragY by remember(styleKey, id, editMode) { mutableFloatStateOf(state.offsetY) }
    var liveScale by remember(styleKey, id, editMode) { mutableFloatStateOf(state.scale) }
    var wasSnapped by remember { mutableStateOf(false) }

    LaunchedEffect(state.offsetX, state.offsetY, state.scale) {
        dragX = state.offsetX
        dragY = state.offsetY
        liveScale = state.scale
    }

    val historyAnimating = LocalFreeformHistoryAnimating.current
    val smoothSpring = higSmoothSpring<Float>()
    val animX by animateFloatAsState(targetValue = state.offsetX, animationSpec = smoothSpring, label = "ffStackX")
    val animY by animateFloatAsState(targetValue = state.offsetY, animationSpec = smoothSpring, label = "ffStackY")
    val animScale by animateFloatAsState(targetValue = state.scale, animationSpec = smoothSpring, label = "ffStackScale")

    val shape = remember { ContinuousRoundedShape(HigRadius.group) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                translationX = when {
                    historyAnimating -> animX
                    editMode -> dragX
                    else -> state.offsetX
                }
                translationY = when {
                    historyAnimating -> animY
                    editMode -> dragY
                    else -> state.offsetY
                }
                val effScale = when {
                    historyAnimating -> animScale
                    editMode -> liveScale
                    else -> state.scale
                }
                scaleX = effScale
                scaleY = effScale
                alpha = if (state.hidden && editMode) 0.35f else 1f
            }
            .then(
                if (editMode) {
                    Modifier
                        .border(higHairline() * 2, accent.copy(alpha = 0.72f), shape)
                        .pointerInput(styleKey, id, editMode) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextX = dragX + pan.x
                                val snapped = abs(nextX) < 14f
                                if (snapped && !wasSnapped) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                wasSnapped = snapped
                                onSnapCenterChanged(snapped)
                                dragX = if (snapped) 0f else nextX.coerceIn(-280f, 280f)
                                dragY = (dragY + pan.y).coerceIn(-360f, 360f)
                                if (zoom != 1f) {
                                    liveScale = (liveScale * zoom).coerceIn(0.65f, 1.35f)
                                }
                                FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                    it.copy(offsetX = dragX, offsetY = dragY, scale = liveScale)
                                }
                            }
                        }
                } else {
                    Modifier
                },
            ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (editMode) {
                // The module scales as a whole. Keep each target at least 44 dp on screen.
                val touch = HigSpacing.minTouch / liveScale.coerceIn(0.65f, 1f)
                val iconInset = (touch - 22.dp) / 2
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .background(Color(0xFF0A101D).copy(alpha = 0.88f))
                        .padding(horizontal = HigSpacing.x1, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = id.label,
                        style = HigType.caption2.copy(fontWeight = FontWeight.Bold),
                        color = accent,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (allowReorder) {
                            Icon(
                                imageVector = Icons.Outlined.ArrowUpward,
                                contentDescription = "Move ${id.label} up",
                                tint = Color.White,
                                modifier = Modifier
                                    .size(touch)
                                    .clip(CircleShape)
                                    .clickable {
                                        FreeformLayoutPrefs.moveModule(context, styleKey, id, -1)
                                    }
                                    .padding(iconInset),
                            )
                            Icon(
                                imageVector = Icons.Outlined.ArrowDownward,
                                contentDescription = "Move ${id.label} down",
                                tint = Color.White,
                                modifier = Modifier
                                    .size(touch)
                                    .clip(CircleShape)
                                    .clickable {
                                        FreeformLayoutPrefs.moveModule(context, styleKey, id, +1)
                                    }
                                    .padding(iconInset),
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.Remove,
                            contentDescription = "Shrink ${id.label}",
                            tint = Color.White,
                            modifier = Modifier
                                .size(touch)
                                .clip(CircleShape)
                                .clickable {
                                    FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                        it.copy(scale = (it.scale - 0.08f).coerceAtLeast(0.65f))
                                    }
                                }
                                .padding(iconInset),
                        )
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Grow ${id.label}",
                            tint = Color.White,
                            modifier = Modifier
                                .size(touch)
                                .clip(CircleShape)
                                .clickable {
                                    FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                        it.copy(scale = (it.scale + 0.08f).coerceAtMost(1.35f))
                                    }
                                }
                                .padding(iconInset),
                        )
                        Icon(
                            imageVector = if (state.collapsed) Icons.Outlined.UnfoldMore else Icons.Outlined.UnfoldLess,
                            contentDescription = "Collapse ${id.label}",
                            tint = Color.White,
                            modifier = Modifier
                                .size(touch)
                                .clip(CircleShape)
                                .clickable {
                                    FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                        it.copy(collapsed = !it.collapsed)
                                    }
                                }
                                .padding(iconInset),
                        )
                        Icon(
                            imageVector = if (state.hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            contentDescription = "Toggle ${id.label}",
                            tint = if (state.hidden) Color(0xFFF87171) else Color.White,
                            modifier = Modifier
                                .size(touch)
                                .clip(CircleShape)
                                .clickable {
                                    FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                        it.copy(hidden = !it.hidden)
                                    }
                                }
                                .padding(iconInset),
                        )
                    }
                }
            }
            if (!state.collapsed) {
                content()
            }
        }
    }
}

/**
 * Floating dark OLED HIG toolbar shown at the top of any Player UI during Edit Layout mode.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun FreeformEditToolbar(
    styleKey: String,
    storeState: FreeformLayoutStoreState,
    canUndo: Boolean = false,
    canRedo: Boolean = false,
    onUndo: () -> Unit = {},
    onRedo: () -> Unit = {},
    onApply: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = rememberHigColors()
    var showSaveDialog by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(60f)
            .padding(horizontal = HigSpacing.x2, vertical = HigSpacing.x1)
            .clip(ContinuousRoundedShape(HigRadius.sheet))
            .background(Color(0xFF0A0F1A).copy(alpha = 0.94f))
            .border(higHairline(), MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), ContinuousRoundedShape(HigRadius.sheet))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Edit Layout",
                    style = HigType.headline.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Undo,
                    contentDescription = "Undo layout change",
                    tint = if (canUndo) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.28f),
                    modifier = Modifier
                        .size(HigSpacing.minTouch)
                        .clip(CircleShape)
                        .clickable(enabled = canUndo, onClick = onUndo)
                        .padding(12.dp),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Redo,
                    contentDescription = "Redo layout change",
                    tint = if (canRedo) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.28f),
                    modifier = Modifier
                        .size(HigSpacing.minTouch)
                        .clip(CircleShape)
                        .clickable(enabled = canRedo, onClick = onRedo)
                        .padding(12.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HigButton(
                    text = "Apply",
                    leadingIcon = Icons.Outlined.Save,
                    style = HigButtonStyle.Tinted,
                    onClick = onApply,
                )
                HigButton(
                    text = "Reset",
                    leadingIcon = Icons.Outlined.RestartAlt,
                    style = HigButtonStyle.Gray,
                    onClick = { FreeformLayoutPrefs.resetToDefault(context, styleKey) },
                )
                HigButton(
                    text = "Done",
                    onClick = onDone,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DeckLayoutMode.entries.forEach { mode ->
                val active = storeState.layoutMode == mode
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .heightIn(min = app.dazzit.player.ui.hig.HigSpacing.minTouch)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            else Color.White.copy(alpha = 0.06f),
                        )
                        .border(
                            width = higHairline(),
                            color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(999.dp),
                        )
                        .clickable { FreeformLayoutPrefs.setLayoutMode(context, styleKey, mode) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = mode.label,
                        style = HigType.caption2.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                        color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            storeState.presets.forEach { preset ->
                val selected = storeState.activePresetName == preset.name
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .heightIn(min = app.dazzit.player.ui.hig.HigSpacing.minTouch)
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else Color.White.copy(alpha = 0.08f),
                        )
                        .clickable { FreeformLayoutPrefs.applyPreset(context, styleKey, preset) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = preset.name,
                        style = HigType.caption1.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                        color = if (selected) Color(0xFF04060D) else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = app.dazzit.player.ui.hig.HigSpacing.minTouch)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .clickable { showSaveDialog = true }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "+ Save Preset",
                    style = HigType.caption1.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (showSaveDialog) {
        HigSheet(onDismissRequest = { showSaveDialog = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Save Layout Preset", style = HigType.title3, color = colors.label)
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                HigButton(
                    text = "Save Preset",
                    enabled = presetName.isNotBlank(),
                    onClick = {
                        FreeformLayoutPrefs.saveCustomPreset(context, styleKey, presetName)
                        presetName = ""
                        showSaveDialog = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
