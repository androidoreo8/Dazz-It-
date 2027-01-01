package app.dazzit.player.share

import app.dazzit.player.ui.screens.DrawTint

/** An unordered tally and the highlighted tier. No track metadata or library identifiers. */
internal class DrawCard private constructor(val highlight: DrawTint, val counts: List<Int>) {
    val total = counts.sum()
    val link get() = PREFIX + highlight.name + "/" + counts.joinToString("-")
    val title get() = if (highlight == DrawTint.Accent) "Classic" else highlight.name
    val summary get() = tiers.zip(counts).filter { it.second > 0 }.joinToString(", ") { (tier, count) ->
        "$count " + if (tier == DrawTint.Accent) "Classic" else tier.name
    }

    companion object {
        private const val PREFIX = "dazzit-music://share/v1/draw/"
        val tiers = listOf(DrawTint.Gold, DrawTint.Violet, DrawTint.Blue, DrawTint.Accent)

        fun from(picks: List<DrawTint>, highlight: DrawTint): DrawCard {
            require(picks.size in 1..10 && highlight in picks)
            return DrawCard(highlight, tiers.map { tier -> picks.count { it == tier } })
        }

        fun parse(raw: String): DrawCard? {
            if (!raw.startsWith(PREFIX) || raw.length > 64) return null
            val body = raw.removePrefix(PREFIX)
            val tier = tiers.find { it.name == body.substringBefore('/') } ?: return null
            val counts = body.substringAfter('/').split('-').map { it.toIntOrNull() ?: return null }
            if (counts.size != tiers.size || counts.any { it !in 0..10 } || counts.sum() !in 1..10 ||
                counts[tiers.indexOf(tier)] == 0) return null
            return DrawCard(tier, counts).takeIf { it.link == raw }
        }
    }
}
