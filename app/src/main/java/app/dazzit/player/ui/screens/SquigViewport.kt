package app.dazzit.player.ui.screens

import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.dazzit.player.core.dsp.*
import kotlin.math.*

internal fun SquigFrCurve.aligned(hz: Float): SquigFrCurve {
    val ref = SquigAutoEq.interpolateDb(points, hz)
    return if (ref == 0f) this else copy(points = points.map { FrPoint(it.freqHz, it.db - ref) })
}

class SquigViewport {
    var hz by mutableFloatStateOf(1000f)
    var db by mutableFloatStateOf(0f)
    var x by mutableFloatStateOf(1f)
    var y by mutableFloatStateOf(1f)
    var left by mutableFloatStateOf(0f)
    var center by mutableFloatStateOf(0f)
    fun zoom(newX: Float, newY: Float, fx: Float = .5f, fy: Float = .5f, dx: Float = 0f, dy: Float = 0f) {
        val nx = newX.coerceIn(1f, 20f)
        val ny = newY.coerceIn(.25f, 10f)
        left = (left + fx / x - (fx + dx) / nx).coerceIn(0f, 1f - 1f / nx)
        center = (center + 40f * ((.5f - fy) / y - (.5f - fy - dy) / ny)).coerceIn(-120f, 120f)
        x = nx
        y = ny
    }
    fun frequency(t: Float, full: Boolean): Float {
        val start = if (full) 1.0 else 20.0
        val ratio = if (full) 28000.0 else 1000.0
        return (start * ratio.pow((left + t / x).toDouble())).toFloat()
    }
}

internal fun Modifier.graphPinch(view: SquigViewport) = pointerInput(view) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.none { it.pressed }) break
            if (event.changes.count { it.pressed && it.previousPressed } < 2) continue
            val focal = event.calculateCentroid(useCurrent = false)
            val pan = event.calculatePan()
            val scale = event.calculateZoom()
            if (scale.isFinite() && scale > 0 && size.width > 0 && size.height > 0) {
                view.zoom(view.x * scale, view.y * scale, focal.x / size.width,
                    focal.y / size.height, pan.x / size.width, pan.y / size.height)
                event.changes.forEach { it.consume() }
            }
        }
    }
}

@Composable
internal fun ViewportOptions(view: SquigViewport) {
    var show by remember { mutableStateOf(false) }
    TextButton(onClick = { show = true }) { Text("Zoom & align") }
    if (!show) return
    var hz by remember { mutableStateOf(view.hz.toString()) }
    var db by remember { mutableStateOf(view.db.toString()) }
    val freq = hz.toFloatOrNull()?.takeIf { it in 1f..28000f }
    val level = db.toFloatOrNull()?.takeIf { it in -120f..160f }
    AlertDialog(onDismissRequest = { show = false }, title = { Text("Zoom & align") }, text = {
        Column {
            Text("X ×%.1f".format(view.x))
            Slider(view.x, { view.zoom(it, view.y) }, valueRange = 1f..20f)
            Text("Y ×%.1f".format(view.y))
            Slider(view.y, { view.zoom(view.x, it) }, valueRange = .25f..10f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(hz, { hz = it }, Modifier.weight(1f), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text("Hz") }, isError = freq == null)
                OutlinedTextField(db, { db = it }, Modifier.weight(1f), singleLine = true,
                    label = { Text("dB") }, isError = level == null)
            }
        }
    }, dismissButton = {
        TextButton(onClick = {
            view.zoom(1f, 1f)
            view.center = 0f
            view.hz = 1000f
            view.db = 0f
            show = false
        }) { Text("Reset") }
    }, confirmButton = {
        TextButton(enabled = freq != null && level != null, onClick = {
            view.hz = freq ?: return@TextButton
            view.db = level ?: return@TextButton
            show = false
        }) { Text("Done") }
    })
}
