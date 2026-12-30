package app.dazzit.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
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

@Composable
internal fun VolumeHudHost() {
    val ctx = LocalContext.current
    remember(ctx) { AudioUiEnhancementPrefs.ensureLoaded(ctx) }
    val prefs by AudioUiEnhancementPrefs.state.collectAsStateWithLifecycle()
    val edit = preview
    val placement = edit?.placement ?: prefs.volumeHudPlacement
    val animateKeys = LocalDazzitMotion.current.enabled && !LocalDeepPerformanceMode.current
    Box(Modifier.fillMaxSize()) {
        if (animateKeys || edit != null) {
            val key by CustomVolumeHudBus.pressedKey.collectAsStateWithLifecycle()
            val left = placement.keysLeft
            val color = if (edit == null) Color.Black else MaterialTheme.colorScheme.primary
            VolumeKeyBulge(
                if (edit != null) edit.marker == Marker.UP else key > 0,
                left, Modifier.align(volumeAlignment(left, placement.upPosition)), color,
            )
            VolumeKeyBulge(
                if (edit != null) edit.marker == Marker.DOWN else key < 0,
                left, Modifier.align(volumeAlignment(left, placement.downPosition)), color,
            )
        }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 14.dp)) {
            val anchor = Modifier.align(volumeAlignment(placement.barLeft, placement.barPosition))
            CustomVolumeHudOverlay(modifier = anchor, left = placement.barLeft)
            if (edit?.marker == Marker.BAR) {
                // The preview has no pointer handler and never changes the actual volume.
                Spacer(anchor.width(8.dp).height(HUD_HEIGHT).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
    }
}

@Composable
internal fun VolumeHudPositionControls(saved: VolumeHudPlacement) {
    val context = LocalContext.current
    val colors = rememberHigColors()
    DisposableEffect(Unit) { onDispose { preview = null } }
    fun save(placement: VolumeHudPlacement) {
        preview = null
        AudioUiEnhancementPrefs.update(context) { it.copy(volumeHudPlacement = placement) }
    }
    val current = preview?.placement ?: saved
    Text("Volume bar", style = MaterialTheme.typography.bodyMedium, color = colors.label)
    HigSegmentedControl(
        options = listOf("Left", "Right"),
        selectedIndex = if (current.barLeft) 0 else 1,
        onSelect = { save(current.copy(barLeft = it == 0)) },
        modifier = Modifier.testTag("volume_bar_side"),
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
