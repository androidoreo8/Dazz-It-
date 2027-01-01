package app.dazzit.player.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dazzit.player.data.LyricsWindowStyle
import app.dazzit.player.hardware.TrackLyrics

/**
 * The song whose lyrics scroll line by line, whatever style is chosen. Stopping the follow and starting it again
 * turns it on. It lasts for that song, also after the lyrics window closes.
 */
internal object LineByLineLyrics {
    var trackId by mutableStateOf<String?>(null)
}

/** The supplied line times, without word times. Estimated line times stay when the source had none. */
internal fun TrackLyrics.lineTimed(): TrackLyrics {
    val source = originalTiming?.takeIf { it.isSynced } ?: this
    return source.copy(
        lines = source.lines.map { it.copy(words = emptyList(), wordsEstimated = false, wordConfidence = null) },
        isWordSynced = false,
    )
}

/** Styles that show one line at a time give way to a list. */
internal fun LyricsWindowStyle.forLineByLine(): LyricsWindowStyle = when (this) {
    LyricsWindowStyle.CINEMA, LyricsWindowStyle.KARAOKE_STAGE, LyricsWindowStyle.MINIMAL_SINGLE_LINE ->
        LyricsWindowStyle.APPLE_MUSIC
    else -> this
}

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
