package app.dazzit.player.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.*
import uniffi.dazzit_core.VisualNote
import uniffi.dazzit_core.VisualScan

private data class ScanKey(val id: String, val uri: String, val duration: Long, val density: Float)
private object LastScore {
    @Volatile var cached: Pair<ScanKey, List<VisualNote>>? = null
    val worker = Dispatchers.Default.limitedParallelism(1)
}

@Composable
internal fun visualScore(track: LibraryTrack?, density: Float): List<VisualNote> {
    val resolver = LocalContext.current.contentResolver
    val uri = track?.uri ?: return emptyList()
    if (track.id.startsWith("peer:") || track.videoId != null || track.cueStartMs != 0L ||
        track.cueEndMs != 0L || track.durationMs !in 1000L..900000L ||
        uri.scheme !in listOf("file", "content")) return emptyList()
    val key = remember(track.id, uri, track.durationMs, density) {
        ScanKey(track.id, uri.toString(), track.durationMs, density)
    }
    var score by remember(key) { mutableStateOf(LastScore.cached?.takeIf { it.first == key }?.second.orEmpty()) }
    LaunchedEffect(key) {
        if (score.isNotEmpty()) return@LaunchedEffect
        score = withContext(LastScore.worker) {
            try {
                resolver.openFileDescriptor(uri, "r")?.use { fd ->
                    val scan = VisualScan(fd.fd)
                    try {
                        while (!scan.scanBatch()) {
                            ensureActive()
                            yield()
                        }
                        ensureActive()
                        scan.compileScore(key.density).takeIf { it.size >= 6 }.orEmpty()
                    } finally { scan.close() }
                }.orEmpty()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
            catch (_: UnsatisfiedLinkError) { emptyList() }
        }
        if (score.isNotEmpty()) LastScore.cached = key to score
    }
    return score
}

@Composable
internal fun visualOffset(): MutableIntState {
    val prefs = PlayerControls.prefs(LocalContext.current)
    return remember { mutableIntStateOf(prefs.getInt("visualOffset", 0).coerceIn(-200, 200)) }
}

@Composable
internal fun TimingChip(offset: MutableIntState, scanned: Boolean, modifier: Modifier) {
    val prefs = PlayerControls.prefs(LocalContext.current)
    var open by remember { mutableStateOf(false) }
    Surface(modifier = modifier.padding(10.dp).clickable { open = true },
        color = MaterialTheme.colorScheme.surface.copy(alpha = .84f),
        shape = androidx.compose.foundation.shape.CircleShape) {
        Text("${if (scanned) "Mapped" else "Live"} · ${offset.intValue} ms",
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelSmall)
    }
    if (open) AlertDialog(onDismissRequest = { open = false },
        title = { Text("Visual timing") },
        text = { Column {
            Text("${offset.intValue} ms · Positive moves visuals ahead.")
            Slider(offset.intValue.toFloat(), { offset.intValue = it.toInt() },
                valueRange = -200f..200f, steps = 79)
        } },
        dismissButton = { TextButton({ offset.intValue = 0; prefs.edit().remove("visualOffset").apply() }) { Text("Reset") } },
        confirmButton = { TextButton({
            prefs.edit().putInt("visualOffset", offset.intValue).apply()
            open = false
        }) { Text("Save") } })
}

internal fun VisualNote.hit(index: Int): DazuHitObject {
    val coords = FloatArray(points.size) { i -> points[i] / if (i % 2 == 0) 512f else 384f }
    val end = coords.size - 2
    return DazuHitObject(index, DazuObjectKind.entries[kind.toInt()], timeMs, endMs,
        coords[0], coords[1], endNx = coords[end], endNy = coords[end + 1],
        reverseSlider = repeats.toInt() % 2 == 1, comboNumber = combo.toInt(),
        comboColorIndex = color.toInt(), samples = coords, reverses = repeats.toInt(), energy = energy)
}

internal fun visualCourse(notes: List<VisualNote>, portals: Boolean, density: Float): List<DazhuLevelElement> {
    val result = ArrayList<DazhuLevelElement>()
    var mode = DazhuVehicleMode.CUBE
    var phrase = notes.firstOrNull()?.phrase
    var clearUntil = 0L
    for (note in notes) {
        val at = note.timeMs
        if (note.phrase != phrase && portals) {
            phrase = note.phrase
            mode = DazhuVehicleMode.entries[(mode.ordinal + 1) % 4]
            val portal = when (mode) {
                DazhuVehicleMode.CUBE -> DazhuFeatureKind.PORTAL_CUBE
                DazhuVehicleMode.SHIP -> DazhuFeatureKind.PORTAL_SHIP
                DazhuVehicleMode.WAVE -> DazhuFeatureKind.PORTAL_WAVE
                DazhuVehicleMode.UFO -> DazhuFeatureKind.PORTAL_UFO
            }
            while (result.isNotEmpty() && at - result.last().timeMs < 350) result.removeAt(result.lastIndex)
            result.add(DazhuLevelElement(result.size, at, portal, .45f))
            clearUntil = at + 400
            continue
        }
        if (at < clearUntil || note.kind.toInt() == 2) continue
        if (mode == DazhuVehicleMode.CUBE) {
            val type = when {
                note.kind.toInt() == 1 -> DazhuFeatureKind.JUMP_PAD_YELLOW
                note.energy > .75f -> DazhuFeatureKind.DOUBLE_SPIKE
                else -> DazhuFeatureKind.SPIKE
            }
            result.add(DazhuLevelElement(result.size, at, type))
        } else {
            val path = DazhuLevelGenerator.computeAutoPilotElevation(mode, at, emptyList(), .5f)
            result.add(DazhuLevelElement(result.size, at, DazhuFeatureKind.SAWBLADE,
                path + if (path > .5f) -.33f else .33f))
        }
        clearUntil = at + maxOf(if (mode == DazhuVehicleMode.CUBE) 480L else 210L,
            (note.periodMs * (1.5f - note.energy * .6f) / density.coerceIn(.5f, 2f)).toLong())
    }
    return result
}

internal fun cursorBetween(a: DazuHitObject, b: DazuHitObject, u: Float): Offset {
    val tail = a.kind == DazuObjectKind.SLIDER && !a.reverseSlider
    val start = if (tail) Offset(a.endNx, a.endNy) else Offset(a.nx, a.ny)
    val target = Offset(b.nx, b.ny)
    val delta = target - start
    fun tangent(obj: DazuHitObject, exit: Boolean): Offset {
        val pts = obj.samples
        if (pts == null || pts.size < 4) return Offset(delta.x - .16f * delta.y, delta.y + .16f * delta.x)
        val i = if (exit && !obj.reverseSlider) pts.size - 4 else 0
        val v = Offset(pts[i+2] - pts[i], pts[i+3] - pts[i+1])
        val sign = if (exit && obj.reverseSlider) -1f else 1f
        return v * (sign * delta.getDistance() / v.getDistance().coerceAtLeast(.001f))
    }
    val t = u * u * (3f - 2f * u)
    val pos = start + delta * (t*t*(3f-2f*t)) +
        tangent(a, true) * (t*(1f-t)*(1f-t)) - tangent(b, false) * (t*t*(1f-t))
    return Offset(pos.x.coerceIn(.02f, .98f), pos.y.coerceIn(.02f, .98f))
}
