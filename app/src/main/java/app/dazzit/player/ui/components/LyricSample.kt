package app.dazzit.player.ui.components

import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricWord
import app.dazzit.player.hardware.TrackLyrics

/** Local, deterministic fixture. The last 400 ms hold the completed phrase. */
internal val lyricSample = TrackLyrics(
    lines = listOf(
        LyricLine(0L, "Grid test 08", endMs = 1000L, singerId = "A"),
        LyricLine(1000L, "Map the cobalt prism", endMs = 3600L, singerId = "B", words = listOf(
            LyricWord(1000L, 1450L, "Map"),
            LyricWord(1450L, 1800L, "the"),
            LyricWord(1800L, 2400L, "cobalt"),
            LyricWord(2400L, 3200L, "prism"),
        )),
        LyricLine(3600L, "青い格子", endMs = 5200L, singerId = "A"),
    ),
    isSynced = true, sourceLabel = "",
)

// Span three lines for tracking previews. Word effects use the middle phrase's own clock.
internal fun calmSampleTime(elapsedMs: Long): Long = elapsedMs.coerceIn(0L, 2400L) * 2L
