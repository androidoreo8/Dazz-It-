package app.dazzit.player.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import app.dazzit.player.ui.theme.LocalDazzitMotion
import androidx.core.content.edit
import kotlin.math.abs

/**
 * Shared preferences & timing math for both Karaoke lyric modes (`Karaoke` & `Melody Karaoke`).
 * Keeps global sync offset, vsync frame interpolation (30–185 Hz), and pace-adaptive speed
 * in one clean, testable helper.
 */
object KaraokeSyncPrefs {
    private const val PREFS_NAME = "dazzit_karaoke_prefs"
    private const val KEY_GLOBAL_OFFSET_MS = "global_karaoke_offset_ms"
    const val MIN_OFFSET_MS = -1500
    const val MAX_OFFSET_MS = 1500

    /** Small default lead-in compensation so visuals land right on the vocal attack. */
    const val DEFAULT_LATENCY_LEAD_MS = 40

    fun loadGlobalOffsetMs(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_GLOBAL_OFFSET_MS, DEFAULT_LATENCY_LEAD_MS)
            .coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)

    fun saveGlobalOffsetMs(context: Context, offsetMs: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_GLOBAL_OFFSET_MS, offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS))
        }
    }

    /**
     * Computes a pace-adaptive speed multiplier from a lyric line's duration.
     * Fast lines (< 1.8s) tighten bounce height and response; slow lines (> 5s) glide smoothly.
     */
    fun paceFactorForDurationMs(lineDurationMs: Long): Float {
        val dur = lineDurationMs.coerceIn(600L, 12_000L).toFloat()
        return (3200f / dur).coerceIn(0.65f, 1.85f)
    }

    /**
     * Smoothly computes extrapolated playback position between discrete player ticks.
     * Snaps immediately if the incoming tick jumps more than [snapThresholdMs] (seek / track change).
     */
    fun extrapolatePositionMs(
        anchorPosMs: Long,
        anchorNanos: Long,
        nowNanos: Long,
        isPlaying: Boolean,
        playbackSpeed: Float = 1f,
    ): Long {
        if (!isPlaying || anchorNanos <= 0L) return anchorPosMs
        val deltaMs = ((nowNanos - anchorNanos) / 1_000_000L).coerceIn(0L, 400L)
        return anchorPosMs + (deltaMs * playbackSpeed.coerceIn(0.5f, 2f)).toLong()
    }

    fun shouldSnapAnchor(previousEstimatedMs: Long, incomingPosMs: Long, snapThresholdMs: Long = 180L): Boolean =
        abs(incomingPosMs - previousEstimatedMs) > snapThresholdMs
}

/**
 * Vsync-locked smooth playback clock (`withFrameNanos`) that automatically adapts to any
 * panel refresh rate (30 / 60 / 90 / 120 / 144 / 165 / 185 Hz).
 * Zero recomposition pressure when read inside `graphicsLayer` or `drawWithContent`.
 */
@Composable
fun rememberSmoothKaraokePositionMs(
    effectivePosMs: Long,
    isPlaying: Boolean,
    globalOffsetMs: Int,
): MutableLongState {
    val deepPerf = LocalDeepPerformanceMode.current || !LocalDazzitMotion.current.enabled || systemMotionOff()
    val visible = visualizerVisible()
    val smoothedMs = remember { mutableLongStateOf(effectivePosMs + globalOffsetMs) }
    val anchorPosMs = remember { mutableLongStateOf(effectivePosMs) }
    val anchorNanos = remember { mutableLongStateOf(0L) }

    LaunchedEffect(effectivePosMs, globalOffsetMs, deepPerf, visible, isPlaying) {
        if (!visible) return@LaunchedEffect
        val nowNanos = System.nanoTime()
        if (!isPlaying || deepPerf || KaraokeSyncPrefs.shouldSnapAnchor(anchorPosMs.longValue, effectivePosMs)) {
            anchorPosMs.longValue = effectivePosMs
            anchorNanos.longValue = nowNanos
            smoothedMs.longValue = (effectivePosMs + globalOffsetMs).coerceAtLeast(0L)
        } else {
            // Soft re-anchor to the authoritative player position without visible stutter.
            anchorPosMs.longValue = effectivePosMs
            anchorNanos.longValue = nowNanos
        }
    }

    LaunchedEffect(isPlaying, globalOffsetMs, deepPerf, visible) {
        if (!visible) return@LaunchedEffect
        if (!isPlaying || deepPerf) {
            smoothedMs.longValue = (anchorPosMs.longValue + globalOffsetMs).coerceAtLeast(0L)
            return@LaunchedEffect
        }
        runVisualizerFrames { frameNanos ->
            val est = KaraokeSyncPrefs.extrapolatePositionMs(
                anchorPosMs = anchorPosMs.longValue,
                anchorNanos = anchorNanos.longValue,
                nowNanos = frameNanos,
                isPlaying = true,
            )
            smoothedMs.longValue = (est + globalOffsetMs).coerceAtLeast(0L)
        }
    }

    return smoothedMs
}
