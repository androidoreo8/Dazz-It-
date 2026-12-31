package app.dazzit.player.share

import app.dazzit.player.data.JournalRange

/** Public, reusable, self-reported totals. Never a score, identity or permission. */
internal class PressingStats private constructor(
    val range: JournalRange,
    val plays: Int,
    val minutes: Long?,
) {
    val label: String get() = when (range) {
        JournalRange.ALL -> "All time"
        JournalRange.YEAR -> "Year to date"
        JournalRange.DAYS_7 -> "Last 7 days"
        JournalRange.DAYS_30 -> "Last 30 days"
    }
    val duration: String get() = when (minutes) {
        null -> "Time unavailable"
        0L -> "Under one minute"
        else -> "$minutes min"
    }
    val link get() = "$PREFIX${range.name}/$plays/${minutes ?: "-"}"

    companion object {
        private const val PREFIX = "dazzit-music://share/v1/pressing/"

        fun from(range: JournalRange, plays: Int, ms: Long): PressingStats? {
            if (plays < 0 || ms < 0 || (plays == 0 && ms == 0L)) return null
            return PressingStats(range, plays, if (ms == 0L) null else ms / 60_000)
        }

        fun parse(raw: String): PressingStats? {
            if (raw.length > 80 || !raw.startsWith(PREFIX)) return null
            val parts = raw.removePrefix(PREFIX).split('/')
            if (parts.size != 3) return null
            val range = JournalRange.entries.singleOrNull { it.name == parts[0] } ?: return null
            val plays = parts[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val minutes = if (parts[2] == "-") null else
                parts[2].toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE / 60_000 } ?: return null
            if (plays == 0 && minutes == null) return null
            return PressingStats(range, plays, minutes).takeIf { it.link == raw }
        }
    }
}
