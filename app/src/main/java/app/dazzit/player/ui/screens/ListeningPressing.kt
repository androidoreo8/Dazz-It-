package app.dazzit.player.ui.screens

import app.dazzit.player.data.DazzWazzItSummary
import app.dazzit.player.data.JournalRange
import app.dazzit.player.data.formatWrappedDuration
import java.text.Normalizer
import java.time.LocalDate

internal enum class CardFace { RECORD, FRONT, BACK }
internal enum class Cut { ECLIPSE, FOLD, ARCH, HORIZON }

/** The printer receives display copy only. Cover lookup happens separately. */
internal data class ListeningPressing(
    val tracks: List<String>,
    val artists: List<String>,
    val duration: String,
    val catalogue: String,
    val seed: Int,
    val cut: Cut,
    val withCovers: Boolean,
) {
    val empty get() = duration.isEmpty() && catalogue.isEmpty()
    val sideA get() = (tracks.size + 1) / 2
}

internal fun JournalRange.pressPeriod(today: LocalDate): String = when (this) {
    JournalRange.ALL -> name
    JournalRange.YEAR -> "$name${today.year}"
    else -> "$name${today.toEpochDay()}"
}

private val spaces = Regex("""[\p{Cc}\p{Cf}\p{Z}\s]+""")
// A hyphen can be part of a title, so only decorative marks are dropped.
private val separators = Regex("""[•·|‧∙⋅]+""")
private val privateText = Regex(
    """[/\\@⁄∕]|(?:mailto|https?|file|content|tel|data|geo|intent|spotify|yt|device|id)\s*:|""" +
        """%[a-f\d]{2}|[\p{L}\d]\.[\p{L}\d]{2,}\b|www\.|\b\d{1,3}(?:\.\d{1,3}){3}\b|""" +
        """\b(?:[a-f\d]{2}:){5}[a-f\d]{2}\b|\b[a-f\d]{8,}\b|\b[\w-]{18,}\b""",
    RegexOption.IGNORE_CASE,
)

private fun String.cleanCopy() =
    Normalizer.normalize(this, Normalizer.Form.NFKC).replace(spaces, " ").trim()

internal fun listeningPressing(
    summary: DazzWazzItSummary,
    range: JournalRange,
    today: LocalDate,
    showNames: Boolean,
    devices: List<String> = emptyList(),
): ListeningPressing {
    val empty = summary.totalPlays <= 0 && summary.totalListeningMs <= 0L
    val personal = showNames && !empty
    val ids = summary.topTracks.flatMap { listOf(it.id, it.id.substringAfterLast(':')) }
    val excluded = (devices + ids).map { it.cleanCopy() }.filter { it.isNotBlank() }
    fun printable(raw: String): String? {
        if (!personal || raw.length > 512) return null
        val name = raw.cleanCopy()
        if (name.isEmpty() || privateText.containsMatchIn(name)) return null
        if (excluded.any { name.equals(it, true) || (it.length >= 5 && name.contains(it, true)) }) return null
        return name.replace(separators, " ").replace(spaces, " ").trim().takeIf { it.isNotEmpty() }
    }
    val tracks = summary.topTracks.mapNotNull { printable(it.title) }.take(5)
    val artists = summary.topArtists.mapNotNull { printable(it.artist) }.distinct().take(3)
    val plays = summary.totalPlays.coerceAtLeast(0)
    // Keep the design stable while the minutes tick over. Anonymous art uses totals alone.
    val motif = if (personal) 31 * tracks.hashCode() + artists.hashCode() else plays
    val seed = 31 * motif + range.pressPeriod(today).hashCode()
    return ListeningPressing(
        tracks, artists,
        if (summary.totalListeningMs > 0L) formatWrappedDuration(summary.totalListeningMs) else "",
        if (plays > 0) "№ ${plays.toString().padStart(4, '0')}" else "",
        seed, Cut.entries[Math.floorMod(motif + range.ordinal, Cut.entries.size)], personal,
    )
}
