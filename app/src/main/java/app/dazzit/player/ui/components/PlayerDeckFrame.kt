package app.dazzit.player.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.dazzit.player.core.DeckLayoutMode
import app.dazzit.player.core.FreeformLayoutPrefs
import app.dazzit.player.core.FreeformModuleId
import app.dazzit.player.core.FreeformModuleState
import app.dazzit.player.ui.hig.ContinuousRoundedShape
import app.dazzit.player.ui.hig.HigRadius
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigType
import app.dazzit.player.ui.hig.higHairline
import app.dazzit.player.ui.hig.higSmoothSpring
import kotlin.math.abs

/**
 * Unified modular Player UI deck frame supporting both:
 * - [DeckLayoutMode.STACK] (Option A): ordered vertical Column with reorder ↑/↓, gap-closing
 *   hide/collapse, nudge offsets, and yellow center-snap guide.
 * - [DeckLayoutMode.FREEFORM] (Option B): root BoxWithConstraints floating-window canvas using
 *   normalized (xFraction, yFraction) coordinates (clamped safe bounds), overlap, and zOrder.
 */
@Composable
fun PlayerDeckFrame(
    styleKey: String,
    stage: @Composable () -> Unit,
    title: @Composable () -> Unit,
    dock: (@Composable () -> Unit)? = null,
    progress: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    badges: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalSpacing: Dp = 8.dp,
    stageWeight: Float = 1f,
) {
    val states by FreeformLayoutPrefs.states.collectAsState()
    val editingStyleKey by FreeformLayoutPrefs.editingStyleKey.collectAsState()
    val editMode = editingStyleKey == styleKey
    val storeState = FreeformLayoutPrefs.stateFor(states, styleKey)

    if (storeState.layoutMode == DeckLayoutMode.FREEFORM) {
        FreeformFloatingDeckCanvas(
            styleKey = styleKey,
            editMode = editMode,
            storeModules = storeState.modules,
            stage = stage,
            title = title,
            dock = dock,
            progress = progress,
            controls = controls,
            badges = badges,
            modifier = modifier,
            contentPadding = contentPadding,
        )
    } else {
        Box(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(verticalSpacing),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                storeState.moduleOrder.forEach { id ->
                    val slotContent: (@Composable () -> Unit)? = when (id) {
                        FreeformModuleId.STAGE -> stage
                        FreeformModuleId.TITLE -> title
                        FreeformModuleId.DOCK -> dock
                        FreeformModuleId.PROGRESS -> progress
                        FreeformModuleId.CONTROLS -> controls
                    }
                    if (slotContent != null) {
                        val mState = storeState.modules[id] ?: FreeformModuleState()
                        val isVisible = !mState.hidden || editMode
                        val fillWeight = id == FreeformModuleId.STAGE && isVisible && !mState.collapsed
                        val mod = if (fillWeight) {
                            Modifier.fillMaxWidth().weight(stageWeight, fill = true)
                        } else {
                            Modifier.fillMaxWidth()
                        }
                        FreeformEditableModule(
                            id = id,
                            allowReorder = true,
                            modifier = mod,
                            content = slotContent,
                        )
                    }
                }
            }
            if (badges != null) {
                Box(modifier = Modifier.align(Alignment.TopEnd)) {
                    badges()
                }
            }
        }
    }
}

@Composable
private fun FreeformFloatingDeckCanvas(
    styleKey: String,
    editMode: Boolean,
    storeModules: Map<FreeformModuleId, FreeformModuleState>,
    stage: @Composable () -> Unit,
    title: @Composable () -> Unit,
    dock: (@Composable () -> Unit)?,
    progress: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    badges: (@Composable () -> Unit)?,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val accent = MaterialTheme.colorScheme.primary
    val onSnapCenterChanged = LocalFreeformSnapCallback.current
    val historyAnimating = LocalFreeformHistoryAnimating.current
    val smoothSpring = higSmoothSpring<Float>()
    val shape = remember { ContinuousRoundedShape(HigRadius.group) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .padding(contentPadding),
    ) {
        val canvasWpx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val canvasHpx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        val entries = buildList<Pair<FreeformModuleId, @Composable () -> Unit>> {
            add(FreeformModuleId.STAGE to stage)
            add(FreeformModuleId.TITLE to title)
            if (dock != null) add(FreeformModuleId.DOCK to dock)
            add(FreeformModuleId.PROGRESS to progress)
            add(FreeformModuleId.CONTROLS to controls)
        }.sortedBy { (id, _) -> (storeModules[id] ?: FreeformModuleState()).zOrder }

        entries.forEach { (id, slotContent) ->
            val m = storeModules[id] ?: FreeformModuleState()
            if (m.hidden && !editMode) return@forEach

            var fx by remember(styleKey, id, editMode) { mutableFloatStateOf(m.xFraction) }
            var fy by remember(styleKey, id, editMode) { mutableFloatStateOf(m.yFraction) }
            var liveScale by remember(styleKey, id, editMode) { mutableFloatStateOf(m.scale) }
            var wasSnapped by remember { mutableStateOf(false) }

            LaunchedEffect(m.xFraction, m.yFraction, m.scale) {
                fx = m.xFraction
                fy = m.yFraction
                liveScale = m.scale
            }

            val itemWidth = maxWidth * m.widthFraction.coerceIn(0.45f, 1.0f)
            val animFx by animateFloatAsState(targetValue = m.xFraction, animationSpec = smoothSpring, label = "ffFreeX")
            val animFy by animateFloatAsState(targetValue = m.yFraction, animationSpec = smoothSpring, label = "ffFreeY")
            val animScale by animateFloatAsState(targetValue = m.scale, animationSpec = smoothSpring, label = "ffFreeScale")

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .width(itemWidth)
                    .zIndex(m.zOrder.toFloat())
                    .graphicsLayer {
                        val activeFx = when {
                            historyAnimating -> animFx
                            editMode -> fx
                            else -> m.xFraction
                        }
                        val activeFy = when {
                            historyAnimating -> animFy
                            editMode -> fy
                            else -> m.yFraction
                        }
                        val effScale = when {
                            historyAnimating -> animScale
                            editMode -> liveScale
                            else -> m.scale
                        }
                        translationX = (activeFx - 0.5f) * canvasWpx
                        translationY = activeFy * canvasHpx - (size.height / 2f)
                        scaleX = effScale
                        scaleY = effScale
                        alpha = if (m.hidden && editMode) 0.35f else 1f
                    }
                    .then(
                        if (editMode) {
                            Modifier
                                .border(higHairline() * 2, accent.copy(alpha = 0.78f), shape)
                                .pointerInput(styleKey, id, editMode, canvasWpx, canvasHpx) {
                                    detectTransformGestures { _, pan, zoom, _ ->
                                        FreeformLayoutPrefs.bringToFront(context, styleKey, id)
                                        val rawFx = (fx + pan.x / canvasWpx).coerceIn(0.08f, 0.92f)
                                        val snapped = abs(rawFx - 0.5f) < 0.025f
                                        if (snapped && !wasSnapped) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        wasSnapped = snapped
                                        onSnapCenterChanged(snapped)
                                        fx = if (snapped) 0.5f else rawFx
                                        fy = (fy + pan.y / canvasHpx).coerceIn(0.06f, 0.94f)
                                        if (zoom != 1f) {
                                            liveScale = (liveScale * zoom).coerceIn(0.65f, 1.35f)
                                        }
                                        FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                            it.copy(xFraction = fx, yFraction = fy, scale = liveScale)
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0A101D).copy(alpha = 0.90f))
                                .padding(horizontal = HigSpacing.x1, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${id.label} · ${(fx * 100).toInt()}%,${(fy * 100).toInt()}%",
                                style = HigType.caption2.copy(fontWeight = FontWeight.Bold),
                                color = accent,
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Remove,
                                    contentDescription = "Shrink ${id.label}",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                                it.copy(scale = (it.scale - 0.08f).coerceAtLeast(0.65f))
                                            }
                                        },
                                )
                                Icon(
                                    imageVector = Icons.Outlined.Add,
                                    contentDescription = "Grow ${id.label}",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                                it.copy(scale = (it.scale + 0.08f).coerceAtMost(1.35f))
                                            }
                                        },
                                )
                                Icon(
                                    imageVector = if (m.collapsed) Icons.Outlined.UnfoldMore else Icons.Outlined.UnfoldLess,
                                    contentDescription = "Collapse ${id.label}",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                                it.copy(collapsed = !it.collapsed)
                                            }
                                        },
                                )
                                Icon(
                                    imageVector = if (m.hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                    contentDescription = "Toggle ${id.label}",
                                    tint = if (m.hidden) Color(0xFFF87171) else Color.White,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            FreeformLayoutPrefs.updateModule(context, styleKey, id) {
                                                it.copy(hidden = !it.hidden)
                                            }
                                        },
                                )
                            }
                        }
                    }
                    if (!m.collapsed) {
                        slotContent()
                    }
                }
            }
        }

        if (badges != null) {
            Box(modifier = Modifier.align(Alignment.TopEnd).zIndex(25f)) {
                badges()
            }
        }
    }
}
