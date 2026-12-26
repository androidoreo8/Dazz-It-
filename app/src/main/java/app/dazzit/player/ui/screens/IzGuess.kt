package app.dazzit.player.ui.screens

import java.text.Normalizer
import java.util.Locale

private val credit = Regex("""[\[(]\s*(?:featuring|feat|ft|with|(?:\d{4}\s+)?remaster(?:ed)?|radio edit|version|live)\b[^\])]*[\])]""")
private val punctuation = Regex("""[^\p{L}\p{M}\p{N}]+""")
private val latinMarks = Regex("""(?<=\p{sc=Latin})\p{M}+""")
private val invisible = Regex("""[\u00AD\u200B\u2060\uFEFF]""")
private val apostrophes = Regex("""['\u2018\u2019\u02BC]""")
private val whitespace = Regex("""\s+""")

/** Keep kana voicing and other meaningful marks while tolerating Latin accent omissions. */
internal fun izGuessKey(raw: String): String {
    val text = Normalizer.normalize(raw, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        .replace(invisible, "")
        .replace(latinMarks, "")
        .replace(apostrophes, "")
    fun clean(value: String) = value.replace(punctuation, " ").trim()
    return clean(text.replace(credit, " ")).ifEmpty { clean(text) }
}

private fun izCompactRaw(raw: String): String =
    Normalizer.normalize(raw, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        .replace(invisible, "")
        .trim()
        .replace(whitespace, " ")

internal fun izMatchesTitle(guess: String, title: String, artist: String): Boolean {
    val answer = izGuessKey(title)
    val input = izGuessKey(guess)
    if (answer.isEmpty()) {
        val rawAnswer = izCompactRaw(title)
        val rawInput = izCompactRaw(guess)
        return rawAnswer.isNotEmpty() && rawInput == rawAnswer
    }
    if (input.isEmpty()) return false
    if (input == answer) return true
    val performer = izGuessKey(artist)
    return performer.isNotEmpty() && (input == "$answer $performer" || input == "$performer $answer")
}
