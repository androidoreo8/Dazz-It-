package app.dazzit.player.ui.components

import app.dazzit.player.ui.screens.searchTarget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.AudioUiEnhancementPrefs
import app.dazzit.player.core.VolumeHudPlacement
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonSize
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSegmentedControl
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.rememberHigColors
import app.dazzit.player.ui.theme.LocalDazzitMotion
import kotlin.math.roundToInt

// Keep the chosen physical side even when the app switches writing direction.
internal fun volumeAlignment(left: Boolean, position: Float) =
    BiasAbsoluteAlignment(if (left) -1f else 1f, 2f * position - 1f)

private enum class Marker { BAR, UP, DOWN }
private data class Preview(val marker: Marker, val placement: VolumeHudPlacement)
private var preview by mutableStateOf<Preview?>(null)
private var editorView by mutableStateOf<android.view.View?>(null)
internal fun isVolumeEditor(view: android.view.View) = editorView === view

@Composable
internal fun VolumeHudHost() {
    val ctx = LocalContext.current
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    val placement = prefs.volumeHudPlacement
    val animateKeys = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    Box(Modifier.fillMaxSize()) {
        if (animateKeys && editorView == null) {
            val key by CustomVolumeHudBus.pressedKey.collectAsStateWithLifecycle()
            val left = placement.keysLeft
            val color = Color.Black
            VolumeKeyBulge(
                key > 0,
                left, Modifier.align(volumeAlignment(left, placement.upPosition)), color,
                direction = 1,
            )
            VolumeKeyBulge(
                key < 0,
                left, Modifier.align(volumeAlignment(left, placement.downPosition)), color,
                direction = -1,
            )
        }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 14.dp)) {
            val anchor = Modifier.align(volumeAlignment(placement.barLeft, placement.barPosition))
            CustomVolumeHudOverlay(modifier = anchor, left = placement.barLeft)
        }
    }
}

// The settings sheet owns a separate window above the normal HUD. Use narrow
// previews in that window so the sheet cannot obscure them or lose slider input.
@Composable
private fun PositionPreview(left: Boolean, position: Float, marker: Marker, active: Boolean) {
    val bar = marker == Marker.BAR
    val density = LocalDensity.current
    val safe = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    val top = if (bar) safe.getTop(density) else 0
    val bottom = if (bar) safe.getBottom(density) else 0
    val edge = if (!bar) 0 else with(density) {
        14.dp.roundToPx() + if (left) safe.getLeft(this, direction) else safe.getRight(this, direction)
    }
    val provider = remember(left, position, top, bottom, edge) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val area = IntSize(windowSize.width, (windowSize.height - top - bottom).coerceAtLeast(0))
                return volumeAlignment(left, position).align(popupContentSize, area, layoutDirection) +
                    IntOffset(if (left) edge else -edge, top)
            }
        }
    }
    Popup(
        popupPositionProvider = provider,
        properties = PopupProperties(focusable = false, dismissOnClickOutside = false, clippingEnabled = false),
    ) {
        val accent = MaterialTheme.colorScheme.primary
        if (bar) {
            val context = LocalContext.current
            val initial = remember {
                val audio = context.getSystemService(android.media.AudioManager::class.java)
                val stream = android.media.AudioManager.STREAM_MUSIC
                if (audio == null) 0f else audio.getStreamVolume(stream).toFloat() / audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            }
            val start = remember { CustomVolumeHudBus.events.value?.seq }
            val event by CustomVolumeHudBus.events.collectAsStateWithLifecycle()
            val level = event?.takeIf { it.seq != start }?.volume01 ?: initial
            Box(Modifier.width(8.dp).height(HUD_HEIGHT).clip(CircleShape).background(accent.copy(alpha = 0.35f))) {
                Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(level).background(accent))
            }
        } else {
            VolumeKeyBulge(true, left, Modifier, accent.copy(alpha = if (active) 1f else 0.68f), 0)
        }
    }
}

@Composable
internal fun VolumeHudPositionControls(saved: VolumeHudPlacement) {
    val context = LocalContext.current
    val colors = rememberHigColors()
    val view = LocalView.current
    DisposableEffect(view) {
        editorView = view
        onDispose {
            if (editorView === view) {
                editorView = null
                preview = null
                CustomVolumeHudBus.releaseKey()
            }
        }
    }
    fun save(placement: VolumeHudPlacement) {
        preview = null
        AudioUiEnhancementPrefs.update(context) { it.copy(volumeHudPlacement = placement) }
    }
    val current = preview?.placement ?: saved
    var visible by remember { mutableStateOf(false) }
    val key by CustomVolumeHudBus.pressedKey.collectAsStateWithLifecycle()
    if (visible || preview != null || key != 0) {
        PositionPreview(current.barLeft, current.barPosition, Marker.BAR, true)
        PositionPreview(current.keysLeft, current.upPosition, Marker.UP, preview?.marker == Marker.UP || key > 0)
        PositionPreview(current.keysLeft, current.downPosition, Marker.DOWN, preview?.marker == Marker.DOWN || key < 0)
    }
    Column(
        Modifier.fillMaxWidth().onGloballyPositioned { visible = !it.boundsInWindow().isEmpty },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Volume bar", style = MaterialTheme.typography.bodyMedium, color = colors.label)
        HigSegmentedControl(
            options = listOf("Left", "Right"),
            selectedIndex = if (current.barLeft) 0 else 1,
            onSelect = { save(current.copy(barLeft = it == 0)) },
            modifier = Modifier.searchTarget("volume_bar_side").testTag("volume_bar_side"),
        )
        PositionSlider("Bar position", Marker.BAR, current.barPosition, current, ::save)
        Text("Button bulges", style = MaterialTheme.typography.bodyMedium, color = colors.label)
        Text(
            "Drag each marker into line with its volume button.",
            style = MaterialTheme.typography.bodySmall, color = colors.secondaryLabel,
        )
        HigSegmentedControl(
            options = listOf("Left", "Right"),
            selectedIndex = if (current.keysLeft) 0 else 1,
            onSelect = { save(current.copy(keysLeft = it == 0)) },
            modifier = Modifier.testTag("volume_key_side"),
        )
        PositionSlider("Volume up", Marker.UP, current.upPosition, current, ::save)
        PositionSlider("Volume down", Marker.DOWN, current.downPosition, current, ::save)
        HigButton(
            text = "Reset positions",
            onClick = { save(VolumeHudPlacement()) },
            style = HigButtonStyle.Gray,
            size = HigButtonSize.Small,
        )
    }
}

@Composable
private fun PositionSlider(
    label: String,
    marker: Marker,
    value: Float,
    current: VolumeHudPlacement,
    save: (VolumeHudPlacement) -> Unit,
) {
    Text(
        "$label · ${(value * 100).roundToInt()}% from top",
        style = MaterialTheme.typography.bodySmall,
        color = rememberHigColors().secondaryLabel,
    )
    HigSlider(
        value = value,
        onValueChange = {
            val placement = when (marker) {
                Marker.BAR -> current.copy(barPosition = it)
                Marker.UP -> current.copy(upPosition = it)
                Marker.DOWN -> current.copy(downPosition = it)
            }
            preview = Preview(marker, placement)
        },
        onValueChangeFinished = { preview?.takeIf { it.marker == marker }?.let { save(it.placement) } },
        modifier = Modifier.semantics { contentDescription = label }.testTag("volume_position_${marker.name.lowercase()}"),
    )
}
