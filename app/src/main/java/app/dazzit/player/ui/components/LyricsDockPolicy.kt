package app.dazzit.player.ui.components

internal enum class LyricsPanel { Sync, Tools, Language }

internal fun stepLyricsOffset(ms: Int, forward: Boolean): Int =
    (ms + if (forward) 100 else -100).coerceIn(-5_000, 5_000)

internal fun showLyricsReturn(hasLines: Boolean, following: Boolean, locked: Boolean) =
    hasLines && (!following || locked)

internal fun lyricsFollowLabel(smart: Boolean, locked: Boolean): String {
    val action = if (locked) "Resume" else "Stop"
    return if (smart) "$action Smart Sync" else "$action Auto-Scroll"
}

/** Keep the dock and a readable phrase above the transport on short portrait decks. */
internal fun transportLimitDp(heightDp: Float, stageTopInsetDp: Float = 0f): Float =
    (heightDp - stageTopInsetDp - 184f).coerceAtLeast(heightDp * .35f)
