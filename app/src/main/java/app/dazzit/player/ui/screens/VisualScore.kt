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
