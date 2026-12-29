package app.dazzit.player.ui.screens

import androidx.compose.runtime.*
import app.dazzit.player.core.LiveAudioTelemetryBus
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import uniffi.dazzit_core.liveVisualScore
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.*
import uniffi.dazzit_core.VisualNote
import uniffi.dazzit_core.VisualScan

private data class ScanKey(val id: String, val uri: String, val duration: Long, val density: Float)
private object LastScore {
    @Volatile var cached: Pair<ScanKey, List<VisualNote>>? = null
}

@Composable
private fun localScore(track: LibraryTrack?, density: Float): List<VisualNote> {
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
        score = withContext(app.dazzit.player.core.QuietWork) {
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

@Composable
internal fun visualScore(track: LibraryTrack?, density: Float, playing: Boolean, clock: () -> Long): List<VisualNote> {
    return visualTiming(track, density, playing, clock).first
}

@Composable
internal fun visualTiming(track: LibraryTrack?, density: Float, playing: Boolean, clock: () -> Long): Pair<List<VisualNote>, Boolean> {
    val local = localScore(track, density)
    if (local.isNotEmpty()) return local to true
    val currentClock by rememberUpdatedState(clock)
    var projected by remember(track?.id, density) { mutableStateOf(emptyList<VisualNote>()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(track?.id, density, playing, lifecycle) {
        if (!playing) {
            projected = emptyList()
            return@LaunchedEffect
        }
        val frames = ArrayDeque<Float>(3600)
        val prior = FloatArray(48)
        var last = currentClock()
        var refresh = last + 4000
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                delay(30)
                val now = currentClock()
                if (now == last) continue
                if (now - last !in 1..350) {
                    frames.clear()
                    prior.fill(0f)
                    projected = emptyList()
                    refresh = now + 4000
                    last = now
                    continue
                }
                val ticks = (now / 10 - last / 10).toInt()
                if (ticks == 0) continue
                last = now
                val snapshot = withContext(Dispatchers.Default) {
                    LiveAudioTelemetryBus.computeSnapshot(binCount = 48)
                }
                var attack = 0f
                var weight = 0f
                var total = 0f
                for (i in prior.indices) {
                    val db = snapshot.spectrumBinsDb.getOrNull(i) ?: -90f
                    val level = if (snapshot.isActive) ((db + 90f) / 90f).coerceIn(0f, 1f) else 0f
                    attack += (level - prior[i]).coerceAtLeast(0f)
                    prior[i] = level
                    weight += i * level
                    total += level
                }
                val rms = LiveAudioTelemetryBus.currentRmsLevel()
                repeat(ticks) {
                    if (frames.size >= 3600) repeat(3) { frames.removeFirst() }
                    frames.addLast(if (it == ticks - 1) attack else 0f)
                    frames.addLast(rms)
                    frames.addLast(weight * 330f / total.coerceAtLeast(.001f))
                }
                if (now < refresh) continue
                refresh = now + 1500
                val data = frames.toList()
                val recent = withContext(Dispatchers.Default) { liveVisualScore(data, density) }
                val keep = projected.filter { it.endMs >= now - 2000 && it.timeMs <= now + 1600 }
                val next = ArrayList(keep)
                if (recent.size >= 3) {
                    val bar = recent.last().periodMs * 4
                    val origin = now - data.size / 3 * 10L
                    val motif = recent.filter { origin + it.timeMs >= now - bar }
                    for (cycle in 1..5) {
                        val shift = origin + cycle * bar
                        for (note in motif) {
                            val at = shift + note.timeMs
                            if (at < now + 1600 || at > now + 5400 || at < (next.lastOrNull()?.endMs ?: 0L) + 80) continue
                            next.add(note.copy(timeMs = at, endMs = shift + note.endMs, phrase = (at / (4 * bar)).toUInt()))
                        }
                    }
                }
                projected = next
            }
        }
    }
    return projected to false
}
