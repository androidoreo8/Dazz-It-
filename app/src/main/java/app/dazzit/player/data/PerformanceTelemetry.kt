package app.dazzit.player.data

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Aggregated frame and operation telemetry for one named location (Library UI, Player UI, Screen, or feature).
 */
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
        get() = if (frameCount <= 0) 0f else (slowFrames * 100f / frameCount.toFloat())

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
    val enabled: Boolean = true,
    val currentLocation: String = "Home",
    val screenProfileLabel: String = "Unknown",
    val locations: List<LocationPerfStats> = emptyList(),
    val operations: List<FeatureOpStats> = emptyList(),
    val artCacheHits: Long = 0L,
    val artCacheMisses: Long = 0L,
    val heapUsedMb: Float = 0f,
    val heapMaxMb: Float = 0f,
) {
    val totalFramesRecorded: Int
        get() = locations.sumOf { it.frameCount }

    val worstLocation: LocationPerfStats?
        get() = locations.firstOrNull { it.frameCount >= 10 } ?: locations.firstOrNull()

    val artHitRatePercent: Int
        get() {
            val total = artCacheHits + artCacheMisses
            return if (total <= 0L) 0 else ((artCacheHits * 100f) / total.toFloat()).roundToInt()
        }
}

private class MutableLocationAccumulator(val location: String) {
    var frameCount: Int = 0
    var slowFrames: Int = 0
    var jankFrames: Int = 0
    var totalFrameMs: Double = 0.0
    var maxFrameMs: Float = 0f
    var lastFrameMs: Float = 0f
    var totalLayoutMs: Double = 0.0
    var totalDrawMs: Double = 0.0
    var emaFrameMs: Float = 0f

    fun record(totalMs: Float, layoutMs: Float, drawMs: Float) {
        val safeTotal = totalMs.coerceIn(0.1f, 500f)
        val safeLayout = layoutMs.coerceIn(0f, safeTotal)
        val safeDraw = drawMs.coerceIn(0f, safeTotal)
        frameCount++
        if (safeTotal > 16.67f) slowFrames++
        if (safeTotal > 33.33f) jankFrames++
        totalFrameMs += safeTotal
        totalLayoutMs += safeLayout
        totalDrawMs += safeDraw
        if (safeTotal > maxFrameMs) maxFrameMs = safeTotal
        lastFrameMs = safeTotal
        emaFrameMs = if (emaFrameMs <= 0f) safeTotal else emaFrameMs * 0.88f + safeTotal * 0.12f
    }

    fun toStats(): LocationPerfStats {
        val count = frameCount.coerceAtLeast(1)
        val avg = (totalFrameMs / count).toFloat()
        val avgLayout = (totalLayoutMs / count).toFloat()
        val avgDraw = (totalDrawMs / count).toFloat()
        val jankPct = (slowFrames * 100f / count.toFloat())
        val severePct = (jankFrames * 100f / count.toFloat())
        val fps = if (avg > 0.1f) (1000f / avg).coerceIn(1f, 120f) else 60f
        // Weighted lagginess score: combines avg frame duration over 16.6ms + slow% + severe stutter%
        val overBudget = (avg - 11f).coerceAtLeast(0f) * 1.4f
        val score = (overBudget + jankPct * 1.25f + severePct * 2.5f).coerceIn(0f, 100f)
        return LocationPerfStats(
            location = location,
            frameCount = frameCount,
            slowFrames = slowFrames,
            jankFrames = jankFrames,
            avgFrameMs = avg,
            maxFrameMs = maxFrameMs,
            lastFrameMs = lastFrameMs,
            avgLayoutMs = avgLayout,
            avgDrawMs = avgDraw,
            estFps = fps,
            lagginessScore = score,
        )
    }
}

private class MutableOpAccumulator(val feature: String) {
    var count: Int = 0
    var totalMs: Double = 0.0
    var maxMs: Float = 0f
    var lastMs: Float = 0f

    fun record(durationMs: Float) {
        val safe = durationMs.coerceAtLeast(0f)
        count++
        totalMs += safe
        if (safe > maxMs) maxMs = safe
        lastMs = safe
    }

    fun toStats(): FeatureOpStats {
        val avg = if (count <= 0) 0f else (totalMs / count).toFloat()
        return FeatureOpStats(
            feature = feature,
            callCount = count,
            avgMs = avg,
            maxMs = maxMs,
            lastMs = lastMs,
        )
    }
}

/**
 * Thread-safe lightweight telemetry collector used by Window FrameMetrics and feature hotspots.
 */
object PerformanceTelemetry {
    private val lock = Any()
    private val locations = linkedMapOf<String, MutableLocationAccumulator>()
    private val ops = linkedMapOf<String, MutableOpAccumulator>()

    @Volatile
    private var enabled: Boolean = true

    @Volatile
    private var activeLocation: String = "Home"

    @Volatile
    private var screenProfile: String = "Unknown"

    @Volatile
    private var artHits: Long = 0L

    @Volatile
    private var artMisses: Long = 0L

    @Volatile
    private var lastEmitMs: Long = 0L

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
        enabled = isEnabled
        emitSnapshot(force = true)
    }

    fun recordFrame(
        location: String = activeLocation,
        totalMs: Float,
        layoutMs: Float = 0f,
        drawMs: Float = 0f,
    ) {
        if (!enabled) return
        synchronized(lock) {
            val acc = locations.getOrPut(location) { MutableLocationAccumulator(location) }
            acc.record(totalMs = totalMs, layoutMs = layoutMs, drawMs = drawMs)
        }
        val now = System.currentTimeMillis()
        if (now - lastEmitMs >= 450L) {
            emitSnapshot(force = false)
        }
    }

    fun recordOperation(feature: String, durationMs: Float) {
        if (!enabled) return
        synchronized(lock) {
            val acc = ops.getOrPut(feature) { MutableOpAccumulator(feature) }
            acc.record(durationMs)
        }
        val now = System.currentTimeMillis()
        if (now - lastEmitMs >= 450L) {
            emitSnapshot(force = false)
        }
    }

    fun recordArtCacheAccess(hit: Boolean) {
        if (hit) artHits++ else artMisses++
    }

    fun refreshMemoryAndEmit() {
        emitSnapshot(force = true)
    }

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
                snapshot.heapUsedMb,
                snapshot.heapMaxMb,
                snapshot.artHitRatePercent,
                snapshot.artCacheHits,
                snapshot.artCacheMisses,
            ),
        )
        snapshot.worstLocation?.let { worst ->
            appendLine(
                String.format(
                    Locale.US,
                    "Primary Bottleneck: %s (%.1f ms avg, %.1f%% slow, %.0f fps)",
                    worst.location,
                    worst.avgFrameMs,
                    worst.jankPercent,
                    worst.estFps,
                ),
            )
        }
        if (snapshot.locations.isNotEmpty()) {
            appendLine("\nLocations (Laggiest -> Smoothest):")
            snapshot.locations.forEach { loc ->
                appendLine(
                    String.format(
                        Locale.US,
                        "- %s [%s]: avg %.2f ms (max %.1f ms), %.0f fps, jank %.1f%% (%d/%d), layout %.2f ms, draw %.2f ms",
                        loc.location,
                        loc.statusLabel,
                        loc.avgFrameMs,
                        loc.maxFrameMs,
                        loc.estFps,
                        loc.jankPercent,
                        loc.slowFrames,
                        loc.frameCount,
                        loc.avgLayoutMs,
                        loc.avgDrawMs,
                    ),
                )
            }
        }
        if (snapshot.operations.isNotEmpty()) {
            appendLine("\nFeature Operations:")
            snapshot.operations.forEach { op ->
                appendLine(
                    String.format(
                        Locale.US,
                        "- %s: %dx, avg %.2f ms, max %.2f ms",
                        op.feature,
                        op.callCount,
                        op.avgMs,
                        op.maxMs,
                    ),
                )
            }
        }
    }.trimEnd()

    private fun emitSnapshot(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastEmitMs < 450L) return
        lastEmitMs = now

        val runtime = Runtime.getRuntime()
        val usedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024f * 1024f)).coerceAtLeast(0f)
        val maxMb = (runtime.maxMemory() / (1024f * 1024f)).coerceAtLeast(1f)

        val locList: List<LocationPerfStats>
        val opList: List<FeatureOpStats>
        synchronized(lock) {
            locList = locations.values
                .map { it.toStats() }
                .sortedWith(
                    compareByDescending<LocationPerfStats> { it.frameCount >= 5 }
                        .thenByDescending { it.lagginessScore }
                        .thenByDescending { it.avgFrameMs },
                )
            opList = ops.values
                .map { it.toStats() }
                .sortedByDescending { it.avgMs }
        }

        _snapshot.value = TelemetrySnapshot(
            enabled = enabled,
            currentLocation = activeLocation,
            screenProfileLabel = screenProfile,
            locations = locList,
            operations = opList,
            artCacheHits = artHits,
            artCacheMisses = artMisses,
            heapUsedMb = usedMb,
            heapMaxMb = maxMb,
        )
    }
}

/**
 * Hooks Android's hardware FrameMetrics listener to the hosting Activity window so real UI/GPU
 * frame timings are attributed to [PerformanceTelemetry] without custom polling overhead.
 */
@Composable
fun AttachFrameMetricsTelemetry(enabled: Boolean) {
    val context = LocalContext.current
    DisposableEffect(context, enabled) {
        val activity = context as? Activity
        val window: Window? = activity?.window
        if (window == null || !enabled) {
            onDispose { }
        } else {
            val handler = Handler(Looper.getMainLooper())
            val listener = Window.OnFrameMetricsAvailableListener { _, frameMetrics, _ ->
                val totalNs = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION)
                if (totalNs > 0L && totalNs < 1_000_000_000L) {
                    val layoutNs = frameMetrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION).coerceAtLeast(0L)
                    val drawNs = frameMetrics.getMetric(FrameMetrics.DRAW_DURATION).coerceAtLeast(0L)
                    PerformanceTelemetry.recordFrame(
                        totalMs = totalNs / 1_000_000f,
                        layoutMs = layoutNs / 1_000_000f,
                        drawMs = drawNs / 1_000_000f,
                    )
                }
            }
            window.addOnFrameMetricsAvailableListener(listener, handler)
            onDispose {
                try {
                    window.removeOnFrameMetricsAvailableListener(listener)
                } catch (_: Exception) {
                }
            }
        }
    }
}
