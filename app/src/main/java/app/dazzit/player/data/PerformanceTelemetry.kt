package app.dazzit.player.data

import app.dazzit.player.core.AppPowerPolicy
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.roundToInt

/** Aggregated frame and operation telemetry for one named location. */
data class LocationPerfStats(
    val location: String,
    val frameCount: Int,
    val slowFrames: Int,
    val jankFrames: Int,
    val avgFrameMs: Float,
    val maxFrameMs: Float,
    val lastFrameMs: Float,
    val avgLayoutMs: Float,
    val avgDrawMs: Float,
    val estFps: Float,
    val lagginessScore: Float,
) {
    val jankPercent: Float
        get() = if (frameCount <= 0) 0f else slowFrames * 100f / frameCount

    val statusLabel: String
        get() = when {
            frameCount < 10 -> "Warmup"
            lagginessScore >= 45f -> "Lag Hotspot"
            lagginessScore >= 20f -> "Moderate"
            else -> "Smooth"
        }
}

data class FeatureOpStats(
    val feature: String,
    val callCount: Int,
    val avgMs: Float,
    val maxMs: Float,
    val lastMs: Float,
)

data class TelemetrySnapshot(
    val enabled: Boolean = false,
    val currentLocation: String = "Home",
    val screenProfileLabel: String = "Unknown",
    val locations: List<LocationPerfStats> = emptyList(),
    val operations: List<FeatureOpStats> = emptyList(),
    val artCacheHits: Long = 0L,
    val artCacheMisses: Long = 0L,
    val heapUsedMb: Float = 0f,
    val heapMaxMb: Float = 0f,
) {
    val totalFramesRecorded: Int get() = locations.sumOf { it.frameCount }
    val worstLocation: LocationPerfStats? get() = locations.firstOrNull { it.frameCount >= 10 } ?: locations.firstOrNull()
    val artHitRatePercent: Int
        get() = (artCacheHits + artCacheMisses).let { total ->
            if (total <= 0L) 0 else (artCacheHits * 100f / total).roundToInt()
        }
}

private class MutableLocationAccumulator(val location: String) {
    var frameCount = 0
    var slowFrames = 0
    var jankFrames = 0
    var totalFrameMs = 0.0
    var maxFrameMs = 0f
    var lastFrameMs = 0f
    var totalLayoutMs = 0.0
    var totalDrawMs = 0.0
    var emaFrameMs = 0f

    fun record(totalMs: Float, layoutMs: Float, drawMs: Float) {
        val safeTotal = totalMs.coerceIn(0.1f, 500f)
        frameCount++
        if (safeTotal > 16.67f) slowFrames++
        if (safeTotal > 33.33f) jankFrames++
        totalFrameMs += safeTotal
        totalLayoutMs += layoutMs.coerceIn(0f, safeTotal)
        totalDrawMs += drawMs.coerceIn(0f, safeTotal)
        if (safeTotal > maxFrameMs) maxFrameMs = safeTotal
        lastFrameMs = safeTotal
        emaFrameMs = if (emaFrameMs <= 0f) safeTotal else emaFrameMs * 0.88f + safeTotal * 0.12f
    }

    fun toStats(): LocationPerfStats {
        val count = frameCount.coerceAtLeast(1)
        val avg = (totalFrameMs / count).toFloat()
        val jankPct = slowFrames * 100f / count
        val severePct = jankFrames * 100f / count
        val score = ((avg - 11f).coerceAtLeast(0f) * 1.4f + jankPct * 1.25f + severePct * 2.5f).coerceIn(0f, 100f)
        return LocationPerfStats(
            location = location,
            frameCount = frameCount,
            slowFrames = slowFrames,
            jankFrames = jankFrames,
            avgFrameMs = avg,
            maxFrameMs = maxFrameMs,
            lastFrameMs = lastFrameMs,
            avgLayoutMs = (totalLayoutMs / count).toFloat(),
            avgDrawMs = (totalDrawMs / count).toFloat(),
            estFps = if (avg > 0.1f) (1000f / avg).coerceIn(1f, 185f) else 60f,
            lagginessScore = score,
        )
    }
}

private class MutableOpAccumulator(val feature: String) {
    var count = 0
    var totalMs = 0.0
    var maxMs = 0f
    var lastMs = 0f

    fun record(durationMs: Float) {
        val safe = durationMs.coerceAtLeast(0f)
        count++
        totalMs += safe
        if (safe > maxMs) maxMs = safe
        lastMs = safe
    }

    fun toStats() = FeatureOpStats(
        feature = feature,
        callCount = count,
        avgMs = if (count <= 0) 0f else (totalMs / count).toFloat(),
        maxMs = maxMs,
        lastMs = lastMs,
    )
}

/** Thread-safe telemetry collector for Window FrameMetrics and feature hotspots. */
object PerformanceTelemetry {
    private const val EMIT_INTERVAL_MS = 450L
    private val lock = Any()
    private val locations = linkedMapOf<String, MutableLocationAccumulator>()
    private val ops = linkedMapOf<String, MutableOpAccumulator>()

    @Volatile private var enabled = false
    @Volatile private var activeLocation = "Home"
    @Volatile private var screenProfile = "Unknown"
    @Volatile private var artHits = 0L
    @Volatile private var artMisses = 0L
    @Volatile private var lastEmitMs = 0L

    private val _snapshot = MutableStateFlow(TelemetrySnapshot())
    val snapshot: StateFlow<TelemetrySnapshot> = _snapshot.asStateFlow()

    fun setActiveLocation(location: String) {
        if (location.isBlank() || activeLocation == location) return
        activeLocation = location
        emitSnapshot(force = true)
    }

    fun setScreenProfile(label: String) {
        if (label.isBlank() || screenProfile == label) return
        screenProfile = label
        emitSnapshot(force = true)
    }

    fun setEnabled(isEnabled: Boolean) {
        if (enabled == isEnabled) return
        enabled = isEnabled
        emitSnapshot(force = true)
    }

    fun recordFrame(
        location: String = activeLocation,
        totalMs: Float,
        layoutMs: Float = 0f,
        drawMs: Float = 0f,
    ) {
        if (!enabled || !AppPowerPolicy.isUiActivelyVisible()) return
        synchronized(lock) { locations.getOrPut(location) { MutableLocationAccumulator(location) }.record(totalMs, layoutMs, drawMs) }
        emitIfDue()
    }

    fun recordOperation(feature: String, durationMs: Float) {
        if (flight.enabled.value) flight.operation(feature, durationMs)
        if (!enabled || !AppPowerPolicy.isUiActivelyVisible()) return
        synchronized(lock) { ops.getOrPut(feature) { MutableOpAccumulator(feature) }.record(durationMs) }
        emitIfDue()
    }

    fun recordArtCacheAccess(hit: Boolean) {
        if (flight.enabled.value) flight.cache(hit)
        if (!enabled) return
        if (hit) artHits++ else artMisses++
    }

    fun refreshMemoryAndEmit() = emitSnapshot(force = true)

    fun reset() {
        synchronized(lock) {
            locations.clear()
            ops.clear()
            artHits = 0L
            artMisses = 0L
        }
        emitSnapshot(force = true)
    }

    fun formatReport(snapshot: TelemetrySnapshot = _snapshot.value): String = buildString {
        appendLine("Dazz It! Performance Diagnostics")
        appendLine("Active Location: ${snapshot.currentLocation}")
        appendLine("Screen Profile: ${snapshot.screenProfileLabel}")
        appendLine(
            String.format(
                Locale.US,
                "Heap: %.1f / %.1f MB | Art Cache: %d%% (%d hits / %d misses)",
                snapshot.heapUsedMb, snapshot.heapMaxMb, snapshot.artHitRatePercent, snapshot.artCacheHits, snapshot.artCacheMisses,
            ),
        )
        snapshot.worstLocation?.let { w ->
            appendLine(String.format(Locale.US, "Primary Bottleneck: %s (%.1f ms avg, %.1f%% slow, %.0f fps)", w.location, w.avgFrameMs, w.jankPercent, w.estFps))
        }
        if (snapshot.locations.isNotEmpty()) {
            appendLine("\nLocations (Laggiest -> Smoothest):")
            snapshot.locations.forEach { loc ->
                appendLine(
                    String.format(
                        Locale.US,
                        "- %s [%s]: avg %.2f ms (max %.1f ms), %.0f fps, jank %.1f%% (%d/%d), layout %.2f ms, draw %.2f ms",
                        loc.location, loc.statusLabel, loc.avgFrameMs, loc.maxFrameMs, loc.estFps,
                        loc.jankPercent, loc.slowFrames, loc.frameCount, loc.avgLayoutMs, loc.avgDrawMs,
                    ),
                )
            }
        }
        if (snapshot.operations.isNotEmpty()) {
            appendLine("\nFeature Operations:")
            snapshot.operations.forEach { op ->
                appendLine(String.format(Locale.US, "- %s: %dx, avg %.2f ms, max %.2f ms", op.feature, op.callCount, op.avgMs, op.maxMs))
            }
        }
    }.trimEnd()

    private fun emitIfDue() {
        if (System.currentTimeMillis() - lastEmitMs >= EMIT_INTERVAL_MS) emitSnapshot(force = false)
    }

    private fun emitSnapshot(force: Boolean) {
        if (!enabled) {
            if (_snapshot.value.enabled) _snapshot.value = _snapshot.value.copy(enabled = false)
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastEmitMs < EMIT_INTERVAL_MS) return
        lastEmitMs = now
        val rt = Runtime.getRuntime()
        val locList: List<LocationPerfStats>
        val opList: List<FeatureOpStats>
        synchronized(lock) {
            locList = locations.values.map { it.toStats() }.sortedWith(
                compareByDescending<LocationPerfStats> { it.frameCount >= 5 }
                    .thenByDescending { it.lagginessScore }
                    .thenByDescending { it.avgFrameMs },
            )
            opList = ops.values.map { it.toStats() }.sortedByDescending { it.avgMs }
        }
        _snapshot.value = TelemetrySnapshot(
            enabled = enabled,
            currentLocation = activeLocation,
            screenProfileLabel = screenProfile,
            locations = locList,
            operations = opList,
            artCacheHits = artHits,
            artCacheMisses = artMisses,
            heapUsedMb = ((rt.totalMemory() - rt.freeMemory()) / (1024f * 1024f)).coerceAtLeast(0f),
            heapMaxMb = (rt.maxMemory() / (1024f * 1024f)).coerceAtLeast(1f),
        )
    }
}

/** Hooks Activity Window FrameMetrics into [PerformanceTelemetry]. */
@Composable
fun AttachFrameMetricsTelemetry(enabled: Boolean) {
    val context = LocalContext.current
    val power by AppPowerPolicy.state.collectAsState()
    val recording by flight.enabled.collectAsState()
    val visible = power.screenInteractive && power.appVisible
    val listening = (enabled || recording) && visible
    androidx.compose.runtime.LaunchedEffect(recording, visible, context) {
        if (recording && visible) {
            val pm = context.getSystemService(android.os.PowerManager::class.java)
            while (true) {
                val rt = Runtime.getRuntime()
                val gc = runCatching { android.os.Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull() }.getOrNull()
                val thermal = if (android.os.Build.VERSION.SDK_INT >= 29)
                    runCatching { pm?.currentThermalStatus }.getOrNull() else null
                flight.sample((rt.totalMemory() - rt.freeMemory()) / 1048576, gc ?: -1L, thermal ?: -1)
                kotlinx.coroutines.delay(5000)
            }
        }
    }
    DisposableEffect(context, listening, recording, enabled) {
        val window: Window? = (context as? Activity)?.window
        if (window == null || !listening) {
            onDispose { }
        } else {
            var live = true
            flight.breakCadence()
            val handler = Handler(Looper.getMainLooper())
            val decor = window.decorView
            val listener = Window.OnFrameMetricsAvailableListener { _, m, dropped ->
                if (!live) return@OnFrameMetricsAvailableListener
                val totalNs = m.getMetric(FrameMetrics.TOTAL_DURATION)
                val layout = m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)
                val draw = m.getMetric(FrameMetrics.DRAW_DURATION)
                if (recording) {
                    val deadline = if (android.os.Build.VERSION.SDK_INT >= 31)
                        m.getMetric(FrameMetrics.DEADLINE) else -1L
                    flight.frame(
                        m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP), totalNs,
                        decor.display?.refreshRate ?: 0f, deadline, layout, draw,
                        m.getMetric(FrameMetrics.SYNC_DURATION), dropped,
                    )
                }
                if (enabled && totalNs in 1 until 1_000_000_000L) {
                    PerformanceTelemetry.recordFrame(
                        totalMs = totalNs / 1_000_000f,
                        layoutMs = layout.coerceAtLeast(0L) / 1_000_000f,
                        drawMs = draw.coerceAtLeast(0L) / 1_000_000f,
                    )
                }
            }
            val attached = runCatching { window.addOnFrameMetricsAvailableListener(listener, handler) }.isSuccess
            val choreographer = if (!attached && recording) android.view.Choreographer.getInstance() else null
            val fallback = object : android.view.Choreographer.FrameCallback {
                override fun doFrame(time: Long) {
                    if (!live) return
                    flight.frame(time, 0, decor.display?.refreshRate ?: 0f, -1, -1, -1, -1, 0, true)
                    choreographer?.postFrameCallback(this)
                }
            }
            choreographer?.postFrameCallback(fallback)
            onDispose {
                live = false
                choreographer?.removeFrameCallback(fallback)
                if (attached) runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            }
        }
    }
}
