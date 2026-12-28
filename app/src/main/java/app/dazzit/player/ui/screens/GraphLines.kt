package app.dazzit.player.ui.screens

import app.dazzit.player.ui.hig.HigSlider
import android.content.SharedPreferences
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlin.random.Random

import app.dazzit.player.core.dsp.SquigFrCurve

internal class GraphLines(private val prefs: SharedPreferences, primary: Color, curves: List<SquigFrCurve>) {
    val names = listOf("PEQ", "Result") + curves.map { (if (it.isTarget) "Target · " else "") + it.name }
    private val keys = listOf("peq", "result") + curves.map { it.isTarget.toString() + it.id }
    val targets = listOf(false, false) + curves.map { it.isTarget }
    private val defaults = listOf(primary, Color(0xFF7BE8A6)) + curves.mapIndexed { i, c ->
        if (curves.take(i).none { it.isTarget == c.isTarget })
            if (c.isTarget) Color(0xFFFFB84D) else Color(0xFF45D7E8)
        else Color.hsv((i * 137.51f + 190) % 360, .68f, .98f)
    }
    var colors by mutableStateOf(keys.mapIndexed { i, k -> Color(prefs.getInt("c$k", defaults[i].toArgb())) })
    var shown by mutableStateOf(keys.map { prefs.getBoolean("v$it", true) })
    var styles by mutableStateOf(keys.map { prefs.getInt("s$it", 0) })
    fun save() {
        val editor = prefs.edit()
        keys.forEachIndexed { i, k ->
            editor.putInt("c$k", colors[i].toArgb()).putBoolean("v$k", shown[i]).putInt("s$k", styles[i])
        }
        editor.apply()
    }
    fun reset() {
        colors = defaults
        shown = names.map { true }
        styles = names.map { 0 }
    }
}

@Composable
internal fun rememberGraphLines(curves: List<SquigFrCurve>): GraphLines {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    return remember(curves) { GraphLines(context.getSharedPreferences("squig-lines", 0), primary, curves) }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun GraphLineOptions(lines: GraphLines) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Lines & colors") }
    if (!open) return
    var selected by remember(lines) { mutableIntStateOf(if (lines.names.size > 2) 2 else 0) }
    val color = lines.colors[selected]
    val hsv = remember(color) { FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) } }
    fun setColor(c: Color) {
        lines.colors = lines.colors.toMutableList().also { it[selected] = c }
    }
    fun done() { lines.save(); open = false }
    app.dazzit.player.ui.hig.HigSheet(onDismissRequest = { done() }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Lines & colors", style = MaterialTheme.typography.titleMedium)
            for (i in lines.names.indices) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    app.dazzit.player.ui.hig.HigCheckbox(checked = lines.shown[i], onCheckedChange = { value ->
                        lines.shown = lines.shown.toMutableList().also { it[i] = value }
                    })
                    FilterChip(selected == i, onClick = { selected = i }, label = { Text(lines.names[i]) },
                        leadingIcon = { Canvas(Modifier.size(16.dp)) { drawCircle(lines.colors[i]) } })
                }
            }
            if (lines.targets[selected]) {
            Text("Target style")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("Solid", "Dots", "Dash", "Faded").forEachIndexed { i, label ->
                    FilterChip(lines.styles[selected] == i, onClick = {
                        lines.styles = lines.styles.toMutableList().also { it[selected] = i }
                    }, label = { Text(label) })
                }
            }
            }
            val spectrum = remember { Brush.sweepGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) }) }
            val brightness = rememberUpdatedState(hsv[2])
            Canvas(Modifier.size(176.dp).padding(6.dp).pointerInput(selected) {
                fun pick(pos: Offset) {
                    val delta = pos - Offset(size.width / 2f, size.height / 2f)
                    val h = (atan2(delta.y, delta.x) * 180f / PI.toFloat() + 360f) % 360f
                    setColor(Color.hsv(h, (2f * delta.getDistance() / size.width).coerceIn(0f, 1f), brightness.value))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    pick(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        pick(change.position)
                    }
                }
            }) {
                val radius = size.minDimension / 2
                drawCircle(spectrum)
                drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent), radius = radius))
                drawCircle(Color.Black.copy(alpha = 1f - hsv[2]))
                val angle = hsv[0] * PI.toFloat() / 180
                val marker = center + Offset(cos(angle), sin(angle)) * (radius * hsv[1])
                drawCircle(Color.Black, 7.dp.toPx(), marker, style = Stroke(3.dp.toPx()))
                drawCircle(Color.White, 7.dp.toPx(), marker, style = Stroke(1.dp.toPx()))
            }
            HigSlider(hsv[2], onValueChange = { setColor(Color.hsv(hsv[0], hsv[1], it)) }, valueRange = 0.05f..1f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                app.dazzit.player.ui.hig.HigButton(
                    text = "Reset",
                    onClick = { lines.reset() },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.weight(1f),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Random",
                    onClick = {
                        val start = Random.nextFloat() * 360
                        lines.colors = lines.names.indices.map { Color.hsv((start + it * 360f / lines.names.size) % 360, .7f, .96f) }
                    },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Gray,
                    modifier = Modifier.weight(1f),
                )
                app.dazzit.player.ui.hig.HigButton(
                    text = "Done",
                    onClick = { done() },
                    style = app.dazzit.player.ui.hig.HigButtonStyle.Filled,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
