package app.dazzit.player.ui.components.lyrics

import androidx.compose.ui.graphics.Color

data class LyricsRenderLine(
    val timeMs: Long,
    val text: String,
    val romanized: String? = null,
    val endTimeMs: Long = timeMs + 4000L,
)

/**
 * Shared read-only contract passed to every distinct Main & Mini Lyrics renderer.
 * Keeping every renderer decoupled from the fetching/caching engine guarantees that
 * each visual style owns its own layout geometry, typography, and motion physics.
 */
data class LyricsRenderState(
    val lines: List<LyricsRenderLine>,
    val activeIndex: Int,
    val positionMs: Long,
    val accentColor: Color,
    val isWeakChipset: Boolean,
    val deepPerf: Boolean,
    val fontScale: Float = 1f,
    val onSeekToLine: (Long) -> Unit = {},
) {
    val activeLine: LyricsRenderLine?
        get() = lines.getOrNull(activeIndex)

    val nextLine: LyricsRenderLine?
        get() = lines.getOrNull(activeIndex + 1)

    val prevLine: LyricsRenderLine?
        get() = lines.getOrNull(activeIndex - 1)

    /** Smooth 0..1 progress through the currently active line. */
    val activeLineProgress: Float
        get() {
            val cur = activeLine ?: return 0f
            val end = nextLine?.timeMs ?: cur.endTimeMs
            val span = (end - cur.timeMs).coerceAtLeast(300L)
            return ((positionMs - cur.timeMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
        }

    val skipHeavyBlur: Boolean
        get() = isWeakChipset || deepPerf
}
