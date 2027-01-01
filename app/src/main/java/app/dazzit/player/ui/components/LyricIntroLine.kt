package app.dazzit.player.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import app.dazzit.player.hardware.LyricLine
import app.dazzit.player.hardware.LyricsIntroQuips
import app.dazzit.player.hardware.PreIntroQuip
import app.dazzit.player.hardware.TrackLyrics
import kotlin.random.Random

/**
 * Lyrics as a style draws them: the intro prompt is an ordinary first line, for the screen only.
 * Its line has no time, so nothing can seek to it. [realIndex] maps back to the song's own lines.
 */
internal class StagedLyrics(val lyrics: TrackLyrics, private val firstSung: Int) {
    private val hasIntro get() = firstSung >= 0

    /** Where the song's line [real] sits on screen. The prompt leads while [waiting]. */
    fun stagedIndex(real: Int, waiting: Boolean): Int = when {
        !hasIntro -> real
        waiting -> 0
        real < 0 -> -1
        else -> (real - firstSung + 1).coerceAtLeast(0)
    }

    /** The song's own index of the line shown at [staged], or -1 for the prompt. */
    fun realIndex(staged: Int): Int = when {
        !hasIntro -> staged
        staged <= 0 -> -1
        else -> staged - 1 + firstSung
    }
}

/** Without a [prompt], or without an intro that earns one, the lyrics come back untouched. */
internal fun stageLyrics(lyrics: TrackLyrics, prompt: String?): StagedLyrics {
    if (prompt == null || LyricsIntroQuips.introEndMs(lyrics) == null) return StagedLyrics(lyrics, -1)
    val firstSung = lyrics.lines.indexOfFirst { it.text.isNotBlank() }
    // The first lead singer's id keeps a duet's two sides as they were.
    val singer = lyrics.lines.firstOrNull { it.text.isNotBlank() && !it.backingVocal }?.singerId
    val intro = LyricLine(timeMs = null, text = prompt, singerId = singer)
    return StagedLyrics(lyrics.copy(lines = listOf(intro) + lyrics.lines.drop(firstSung)), firstSung)
}

/** The last few songs' prompts, so every lyrics view of a song shows the same one. */
private val introPicks = object : LinkedHashMap<String, PreIntroQuip>() {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PreIntroQuip>?) = size > 6
}

/** Each listen rolls the rarity odds afresh. A song keeps its prompt until a few others have played. */
internal fun introQuip(title: String, artist: String): PreIntroQuip = synchronized(introPicks) {
    introPicks.getOrPut("$title\n$artist") { LyricsIntroQuips.pickPreIntroQuip(Random.nextLong()) }
}

internal val MythicGold = Color(0xFFFFD166)
/** The same gold, deep enough to read on paper and light surfaces. */
internal val MythicGoldOnLight = Color(0xFF8A6100)

/** Only the Mythic prompt: an untimed "Dazz It!" among synced lines, never a sung or plain one. */
internal fun isMythicPrompt(text: String, timeMs: Long?, synced: Boolean): Boolean =
    synced && timeMs == null && text in LyricsIntroQuips.mythicQuips

/**
 * [ink], unless the line is the Mythic prompt, which is gold at the same strength.
 * [neutral] is the style's plain text colour: dark text means a light background.
 */
internal fun lyricInk(mythic: Boolean, ink: Color, neutral: Color = ink): Color = when {
    !mythic -> ink
    neutral.luminance() < 0.4f -> MythicGoldOnLight.copy(alpha = ink.alpha)
    else -> MythicGold.copy(alpha = ink.alpha)
}

/** TalkBack reads a new prompt once, after whatever it is already saying. */
@Suppress("DEPRECATION")
@Composable
internal fun AnnounceLyricIntro(prompt: String?) {
    val view = LocalView.current
    LaunchedEffect(prompt) { if (prompt != null) view.announceForAccessibility(prompt) }
}
