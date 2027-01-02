package app.dazzit.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dazzit.player.core.DazzUDelayMatcher
import app.dazzit.player.core.dsp.Dazzmosphere
import app.dazzit.player.core.dsp.EarProfile
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.DazzitViewModel
import app.dazzit.player.ui.hig.HigButton
import app.dazzit.player.ui.hig.HigButtonStyle
import app.dazzit.player.ui.hig.HigSlider
import app.dazzit.player.ui.hig.HigSpacing
import app.dazzit.player.ui.hig.HigToggleRow
import app.dazzit.player.ui.hig.HigType
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun DazzmosphereRow() {
    val vm = LocalAudioTools.current ?: return
    val state by vm.screenState.collectAsStateWithLifecycle(initialValue = vm.uiState.value)
    val saved = state.settings.headphoneRooms[state.roomKey]
    val detail = when {
        !saved.enabled -> "Off"
        !state.dspExtras().dazzmosphere.enabled -> "Paused"
        else -> "On"
    }
    AudioToolRow("Dazzmosphere", detail, Icons.Outlined.Headphones) {
        key(state.roomKey, state.activeTrack?.id) {
            RoomPanel(vm, state, saved)
        }
    }
}

@Composable
private fun RoomPanel(vm: DazzitViewModel, state: DazzitUiState, saved: Dazzmosphere) {
    val route = state.roomKey
    val promptOff = rememberPureModeOffPrompt()
    val pure = promptOff != null
    val reason = when {
        !state.rustFidelityActive -> "Unavailable in this build."
        state.casting -> "Paused while casting."
        state.activeTrack?.codec?.isDsd() == true -> "Paused for DSD."
        (state.activeTrack?.format?.channels ?: 2) > 2 -> "Choose a mono or stereo track."
        !state.roomAvailable() -> "Connect headphones to set up your room."
        pure -> PAUSED_BY_PURE_MODE
        state.eqAudition != null -> "Paused during the listening test."
        else -> null
    }
    var value by remember(saved) { mutableStateOf(saved) }
    var excerpt by remember(reason) { mutableStateOf<DazzUDelayMatcher.ExcerptWindow?>(null) }
    DisposableEffect(vm) { onDispose { vm.previewRoom(null) } }
    fun preview(next: Dazzmosphere) {
        value = next
        vm.previewRoom(next)
    }
    fun save() = vm.saveRoom(route, value)
    HigToggleRow(
        "Use for headphones", value.enabled,
        { enabled ->
            if (promptOff != null) {
                promptOff()
            } else {
                excerpt = null
                value = value.copy(enabled = enabled)
                save()
            }
        },
        modifier = Modifier.pureModeDim(pure).testTag("dazzmosphere_toggle"),
        subtitle = reason ?: "Replaces crossfeed on this output.",
        enabled = state.roomAvailable() || saved.enabled || pure,
        showDivider = false,
    )
    if (!value.enabled || reason != null) return
    val window = excerpt
    if (window != null) {
        EarComparison(vm, value, window) { selected ->
            excerpt = null
            if (selected == null) vm.previewRoom(null) else {
                value = value.copy(ears = selected.copy(seal = value.ears.seal))
                save()
            }
        }
        return
    }
    SpeakerMap(value, ::preview, ::save)
    val song = state.activeTrack
    val canPlay = song != null && state.durationMs >= 3_000 &&
        song.format.channels == 2 && !song.id.startsWith("peer:") &&
        vm.outgoing.get() == null && vm.dacItRx.get() == null
    HigButton("Match my ears", {
        val now = vm.uiState.value
        excerpt = DazzUDelayMatcher.computeExcerptWindow(now.positionMs, now.durationMs - 750L, 6_000L)
    }, Modifier.fillMaxWidth().testTag("room_match"), style = HigButtonStyle.Tinted, enabled = canPlay)
    if (!canPlay) Text("Choose a stereo song to compare ear fits.", style = HigType.footnote)
    RoomSlider("Room", value.room, 0f..1f, (value.room * 100).roundToInt().toString() + "%", ::save) {
        preview(value.copy(room = it))
    }
    RoomSlider("Head width", value.ears.widthCm, 14f..22f, tenths(value.ears.widthCm) + " cm", ::save) {
        preview(value.copy(ears = value.ears.copy(widthCm = it)))
    }
    RoomSlider("Angle", value.angle, 15f..45f, value.angle.roundToInt().toString() + "\u00b0", ::save) {
        preview(value.copy(angle = it))
    }
    RoomSlider("Distance", value.distance, 0.6f..3f, tenths(value.distance) + " m", ::save) {
        preview(value.copy(distance = it))
    }
}

private fun tenths(value: Float) = String.format(java.util.Locale.getDefault(), "%.1f", value)

@Composable
private fun RoomSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, reading: String,
    save: () -> Unit, change: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = HigType.body)
        Text(reading, style = HigType.body, color = MaterialTheme.colorScheme.primary)
    }
    HigSlider(value, change, Modifier.semantics { contentDescription = label },
        valueRange = range, onValueChangeFinished = save)
}

@Composable
private fun EarComparison(
    vm: DazzitViewModel, room: Dazzmosphere, window: DazzUDelayMatcher.ExcerptWindow,
    onFinish: (EarProfile?) -> Unit,
) {
    var selected by remember { mutableStateOf(-1) }
    val live by vm.uiState.collectAsStateWithLifecycle()
    val labels = listOf("A", "B", "C")
    val song = remember { live.activeTrack?.id }
    val wasPlaying = remember { live.isPlaying }
    DisposableEffect(vm) {
        onDispose {
            vm.previewRoom(null)
            val now = vm.uiState.value
            if (selected >= 0 && !wasPlaying && now.activeTrack?.id == song && !now.casting &&
                vm.outgoing.get() == null && vm.dacItRx.get() == null
            ) vm.pauseIfPlaying()
        }
    }
    LaunchedEffect(selected, live.positionMs, live.isPlaying) {
        if (selected >= 0 && live.activeTrack?.id == song && live.isPlaying && !live.casting &&
            live.positionMs >= window.endMs && vm.outgoing.get() == null && vm.dacItRx.get() == null
        ) vm.seekTo(window.startMs)
    }
    Text("Play the same phrase and choose the most natural sound.", style = HigType.body)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HigSpacing.x1)) {
        labels.forEachIndexed { index, label ->
            HigButton(label, {
                selected = index
                vm.previewRoom(room.copy(ears = EarProfile.candidates[index]))
                vm.seekTo(window.startMs)
                if (!vm.uiState.value.isPlaying) vm.togglePlayPause(bypassMechanicalGate = true)
            }, Modifier.weight(1f).testTag("ear_fit_$index"),
                style = if (index == selected) HigButtonStyle.Filled else HigButtonStyle.Gray)
        }
    }
    if (selected >= 0) HigButton("Keep " + labels[selected], {
        onFinish(EarProfile.candidates[selected])
    }, Modifier.fillMaxWidth())
    HigButton("Cancel", { onFinish(null) }, Modifier.fillMaxWidth(), style = HigButtonStyle.Gray)
}

// Sliders expose both axes to keys, wheels and accessibility. The map follows
// touches directly, with no animation loop or blur in any performance mode.
@Composable
private fun SpeakerMap(value: Dazzmosphere, preview: (Dazzmosphere) -> Unit, save: () -> Unit) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(preview)
    val finish by rememberUpdatedState(save)
    val tint = MaterialTheme.colorScheme.primary
    val ink = MaterialTheme.colorScheme.onSurface
    val grid = ink.copy(alpha = 0.2f)
    Canvas(Modifier.fillMaxWidth().height(184.dp).testTag("room_speakers")
        .semantics { contentDescription = "Drag either speaker to move the pair" }
        .pointerInput(Unit) {
            val origin = Offset(size.width / 2f, size.height - 24.dp.toPx())
            val radius = minOf(origin.y - 24.dp.toPx(), origin.x * 1.1f)
            val hit = 26.dp.toPx()
            val slop = 4.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                val sign = if (down.position.x < origin.x) -1f else 1f
                val grip = down.position - speakerPoint(origin, radius, current, sign)
                if (grip.getDistance() > hit) return@awaitEachGesture
                down.consume()
                var moved = false
                while (true) {
                    val event = awaitPointerEvent()
                    val touch = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!touch.pressed || touch.isConsumed) break
                    touch.consume()
                    if (!moved && (touch.position - down.position).getDistance() < slop) continue
                    moved = true
                    val delta = touch.position - grip - origin
                    val angle = Math.toDegrees(atan2(sign * delta.x, -delta.y).toDouble()).toFloat()
                    val distance = 0.6f + (delta.getDistance() / radius - 0.48f) * (2.4f / 0.52f)
                    change(current.copy(angle = angle.coerceIn(15f, 45f), distance = distance.coerceIn(0.6f, 3f)))
                }
                if (moved) finish()
            }
        },
    ) {
        val origin = Offset(size.width / 2f, size.height - 24.dp.toPx())
        val radius = minOf(origin.y - 24.dp.toPx(), origin.x * 1.1f)
        for (i in 0..2) {
            val r = radius * (0.48f + i * 0.26f)
            drawArc(grid, 225f, 90f, false, origin - Offset(r, r), Size(2 * r, 2 * r), style = Stroke(1.dp.toPx()))
        }
        for (side in 0..1) {
            val sign = if (side == 0) -1f else 1f
            val speaker = speakerPoint(origin, radius, value, sign)
            drawLine(tint.copy(alpha = 0.6f), origin, speaker, 1.dp.toPx())
            drawCircle(tint.copy(alpha = 0.14f), 19.dp.toPx(), speaker)
            drawCircle(tint, 11.dp.toPx(), speaker)
            drawCircle(ink, 5.dp.toPx(), speaker, style = Stroke(1.5.dp.toPx()))
            drawCircle(ink, 3.dp.toPx(), origin + Offset(sign * 13.dp.toPx(), 0f))
        }
        drawCircle(ink, 11.dp.toPx(), origin)
        drawCircle(tint, 3.dp.toPx(), origin - Offset(0f, 10.dp.toPx()))
    }
}

private fun speakerPoint(origin: Offset, radius: Float, room: Dazzmosphere, sign: Float): Offset {
    val radians = Math.toRadians(room.angle.toDouble()).toFloat()
    val r = radius * (0.48f + (room.distance - 0.6f) * (0.52f / 2.4f))
    return origin + Offset(sign * sin(radians) * r, -cos(radians) * r)
}
