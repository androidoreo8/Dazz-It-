package app.dazzit.player.hardware

import android.os.Build

/**
 * Pure offline multi-script lyrics romanizer for Japanese (Hiragana/Katakana Hepburn + ICU Kanji),
 * Korean (Hangul Revised Romanization), Chinese (API 29+ ICU Any-Latin), Cyrillic, Greek, and
 * other non-Latin scripts.
 */
object LyricsRomanizer {

    fun containsNonLatinLetters(text: String): Boolean {
        for (ch in text) {
            if (!Character.isLetter(ch)) continue
            if (ch.code > 0x024F) return true
        }
        return false
    }

    /**
     * Returns a clean romanized line when [text] contains non-Latin script letters, or `null` if
     * the line is already Latin/punctuation.
     */
    fun romanizeLine(text: String): String? {
        if (text.isBlank() || !containsNonLatinLetters(text)) return null
        val sb = StringBuilder(text.length * 2)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                isHangulSyllable(ch) -> {
                    sb.append(romanizeHangulRun(text, i).also { i += it.first }.second)
                }
                isHangulJamoCompat(ch) -> {
                    sb.append(COMPAT_JAMO[ch] ?: ch.toString())
                    i++
                }
                isHiragana(ch) || isKatakana(ch) -> {
                    val consumed = consumeKanaToken(text, i, sb)
                    i += consumed
                }
                ch in CYRILLIC_MAP -> {
                    sb.append(CYRILLIC_MAP[ch])
                    i++
                }
                ch in GREEK_MAP -> {
                    sb.append(GREEK_MAP[ch])
                    i++
                }
                ch.code > 0x024F && Character.isLetter(ch) -> {
                    // Hanzi / Kanji / Arabic / Thai / Indic: collect contiguous run and run ICU if available
                    val start = i
                    while (i < text.length && text[i].code > 0x024F &&
                        Character.isLetter(text[i]) &&
                        !isHangulSyllable(text[i]) &&
                        !isHiragana(text[i]) &&
                        !isKatakana(text[i]) &&
                        text[i] !in CYRILLIC_MAP &&
                        text[i] !in GREEK_MAP
                    ) {
                        i++
                    }
                    val run = text.substring(start, i)
                    val translit = transliterateWithIcu(run)
                    if (!translit.isNullOrBlank()) {
                        if (sb.isNotEmpty() && sb.last().isLetterOrDigit() && translit.first().isLetterOrDigit()) {
                            sb.append(' ')
                        }
                        sb.append(translit.trim())
                    } else {
                        sb.append(run)
                    }
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        val out = sb.toString()
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        return if (out.isBlank() || out.equals(text.trim(), ignoreCase = true)) null else out
    }

    private fun transliterateWithIcu(text: String): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try {
            val clazz = Class.forName("android.icu.text.Transliterator")
            val getInstance = clazz.getMethod("getInstance", String::class.java)
            val transliterator = getInstance.invoke(null, "Any-Latin; Latin-ASCII")
            val method = clazz.getMethod("transliterate", String::class.java)
            method.invoke(transliterator, text) as? String
        } catch (_: Throwable) {
            null
        }
    }

    private fun isHangulSyllable(ch: Char): Boolean = ch.code in 0xAC00..0xD7A3
    private fun isHangulJamoCompat(ch: Char): Boolean = ch in COMPAT_JAMO
    private fun isHiragana(ch: Char): Boolean = ch.code in 0x3041..0x3096
    private fun isKatakana(ch: Char): Boolean = (ch.code in 0x30A1..0x30FA) || ch == 'ー'

    private fun romanizeHangulRun(text: String, startIndex: Int): Pair<Int, String> {
        val sb = StringBuilder()
        var idx = startIndex
        while (idx < text.length && isHangulSyllable(text[idx])) {
            val code = text[idx].code - 0xAC00
            val l = code / (21 * 28)
            val v = (code % (21 * 28)) / 28
            val t = code % 28
            sb.append(HANGUL_INITIAL[l])
            sb.append(HANGUL_MEDIAL[v])
            sb.append(HANGUL_FINAL[t])
            idx++
            if (idx < text.length && isHangulSyllable(text[idx]) && HANGUL_FINAL[t].isNotEmpty()) {
                // Slight boundary clarity only not needed between syllables; Revised Romanization joins cleanly
            }
        }
        return (idx - startIndex) to sb.toString()
    }

    private fun normalizeKatakanaToHiragana(ch: Char): Char {
        return if (ch.code in 0x30A1..0x30F6) (ch.code - 0x60).toChar() else ch
    }

    private fun consumeKanaToken(text: String, idx: Int, out: StringBuilder): Int {
        val raw = text[idx]
        if (raw == 'ー') {
            val prevVowel = out.lastOrNull { it in "aeiou" }
            if (prevVowel != null) out.append(prevVowel)
            return 1
        }
        val norm = normalizeKatakanaToHiragana(raw)
        if (norm == 'っ') {
            // Geminate the initial consonant of the following kana
            if (idx + 1 < text.length) {
                val nextNorm = normalizeKatakanaToHiragana(text[idx + 1])
                val nextRoma = KANA_DIGRAPHS[nextNorm.toString()] ?: KANA_SINGLE[nextNorm]
                if (!nextRoma.isNullOrEmpty()) {
                    val firstC = nextRoma.first()
                    if (firstC.isLetter() && firstC !in "aeiou") {
                        out.append(if (nextRoma.startsWith("ch")) 't' else firstC)
                    }
                }
            }
            return 1
        }
        if (idx + 1 < text.length) {
            val pair = "${norm}${normalizeKatakanaToHiragana(text[idx + 1])}"
            KANA_DIGRAPHS[pair]?.let { roma ->
                out.append(roma)
                return 2
            }
        }
        if (raw == 'ヴ') {
            out.append("vu")
            return 1
        }
        out.append(KANA_SINGLE[norm] ?: raw.toString())
        return 1
    }

    private val HANGUL_INITIAL = arrayOf(
        "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "",
        "j", "jj", "ch", "k", "t", "p", "h",
    )

    private val HANGUL_MEDIAL = arrayOf(
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae",
        "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i",
    )

    private val HANGUL_FINAL = arrayOf(
        "", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "p", "l", "t",
        "p", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t",
    )

    private val COMPAT_JAMO = mapOf(
        'ㄱ' to "g", 'ㄲ' to "kk", 'ㄴ' to "n", 'ㄷ' to "d", 'ㄸ' to "tt",
        'ㄹ' to "r", 'ㅁ' to "m", 'ㅂ' to "b", 'ㅃ' to "pp", 'ㅅ' to "s",
        'ㅆ' to "ss", 'ㅇ' to "ng", 'ㅈ' to "j", 'ㅉ' to "jj", 'ㅊ' to "ch",
        'ㅋ' to "k", 'ㅌ' to "t", 'ㅍ' to "p", 'ㅎ' to "h",
        'ㅏ' to "a", 'ㅐ' to "ae", 'ㅑ' to "ya", 'ㅒ' to "yae", 'ㅓ' to "eo",
        'ㅔ' to "e", 'ㅕ' to "yeo", 'ㅖ' to "ye", 'ㅗ' to "o", 'ㅘ' to "wa",
        'ㅙ' to "wae", 'ㅚ' to "oe", 'ㅛ' to "yo", 'ㅜ' to "u", 'ㅝ' to "wo",
        'ㅞ' to "we", 'ㅟ' to "wi", 'ㅠ' to "yu", 'ㅡ' to "eu", 'ㅢ' to "ui",
        'ㅣ' to "i",
    )

    private val KANA_DIGRAPHS = mapOf(
        "きゃ" to "kya", "きゅ" to "kyu", "きょ" to "kyo",
        "ぎゃ" to "gya", "ぎゅ" to "gyu", "ぎょ" to "gyo",
        "しゃ" to "sha", "しゅ" to "shu", "しょ" to "sho",
        "じゃ" to "ja", "じゅ" to "ju", "じょ" to "jo",
        "ちゃ" to "cha", "ちゅ" to "chu", "ちょ" to "cho",
        "にゃ" to "nya", "にゅ" to "nyu", "にょ" to "nyo",
        "ひゃ" to "hya", "ひゅ" to "hyu", "ひょ" to "hyo",
        "びゃ" to "bya", "びゅ" to "byu", "びょ" to "byo",
        "ぴゃ" to "pya", "ぴゅ" to "pyu", "ぴょ" to "pyo",
        "みゃ" to "mya", "みゅ" to "myu", "みょ" to "myo",
        "りゃ" to "rya", "りゅ" to "ryu", "りょ" to "ryo",
        "ふぁ" to "fa", "ふぃ" to "fi", "ふぇ" to "fe", "ふぉ" to "fo",
        "てぃ" to "ti", "でぃ" to "di", "つぁ" to "tsa", "つぃ" to "tsi",
        "しぇ" to "she", "じぇ" to "je", "ちぇ" to "che",
        "うぃ" to "wi", "うぇ" to "we", "うぉ" to "wo",
    )

    private val KANA_SINGLE = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'ゐ' to "wi", 'ゑ' to "we", 'を' to "o", 'ん' to "n",
    )

    private val CYRILLIC_MAP = mapOf(
        'А' to "A", 'а' to "a", 'Б' to "B", 'б' to "b", 'В' to "V", 'в' to "v",
        'Г' to "G", 'г' to "g", 'Д' to "D", 'д' to "d", 'Е' to "E", 'е' to "e",
        'Ё' to "Yo", 'ё' to "yo", 'Ж' to "Zh", 'ж' to "zh", 'З' to "Z", 'з' to "z",
        'И' to "I", 'и' to "i", 'Й' to "Y", 'й' to "y", 'К' to "K", 'к' to "k",
        'Л' to "L", 'л' to "l", 'М' to "M", 'м' to "m", 'Н' to "N", 'н' to "n",
        'О' to "O", 'о' to "o", 'П' to "P", 'п' to "p", 'Р' to "R", 'р' to "r",
        'С' to "S", 'с' to "s", 'Т' to "T", 'т' to "t", 'У' to "U", 'у' to "u",
        'Ф' to "F", 'ф' to "f", 'Х' to "Kh", 'х' to "kh", 'Ц' to "Ts", 'ц' to "ts",
        'Ч' to "Ch", 'ч' to "ch", 'Ш' to "Sh", 'ш' to "sh", 'Щ' to "Shch", 'щ' to "shch",
        'Ъ' to "", 'ъ' to "", 'Ы' to "Y", 'ы' to "y", 'Ь' to "", 'ь' to "",
        'Э' to "E", 'э' to "e", 'Ю' to "Yu", 'ю' to "yu", 'Я' to "Ya", 'я' to "ya",
        'І' to "I", 'і' to "i", 'Ї' to "Yi", 'ї' to "yi", 'Є' to "Ye", 'є' to "ye",
    )

    private val GREEK_MAP = mapOf(
        'Α' to "A", 'α' to "a", 'Ά' to "A", 'ά' to "a",
        'Β' to "V", 'β' to "v", 'Γ' to "G", 'γ' to "g", 'Δ' to "D", 'δ' to "d",
        'Ε' to "E", 'ε' to "e", 'Έ' to "E", 'έ' to "e",
        'Ζ' to "Z", 'ζ' to "z", 'Η' to "I", 'η' to "i", 'Ή' to "I", 'ή' to "i",
        'Θ' to "Th", 'θ' to "th", 'Ι' to "I", 'ι' to "i", 'Ί' to "I", 'ί' to "i",
        'Κ' to "K", 'κ' to "k", 'Λ' to "L", 'λ' to "l", 'Μ' to "M", 'μ' to "m",
        'Ν' to "N", 'ν' to "n", 'Ξ' to "X", 'ξ' to "x", 'Ο' to "O", 'ο' to "o",
        'Ό' to "O", 'ό' to "o", 'Π' to "P", 'π' to "p", 'Ρ' to "R", 'ρ' to "r",
        'Σ' to "S", 'σ' to "s", 'ς' to "s", 'Τ' to "T", 'τ' to "t",
        'Υ' to "Y", 'υ' to "y", 'Ύ' to "Y", 'ύ' to "y",
        'Φ' to "F", 'φ' to "f", 'Χ' to "Ch", 'χ' to "ch", 'Ψ' to "Ps", 'ψ' to "ps",
        'Ω' to "O", 'ω' to "o", 'Ώ' to "O", 'ώ' to "o",
    )
}
