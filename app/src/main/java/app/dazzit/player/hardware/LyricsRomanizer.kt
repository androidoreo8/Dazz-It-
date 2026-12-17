package app.dazzit.player.hardware

import com.atilika.kuromoji.ipadic.Tokenizer
import com.github.promeg.pinyinhelper.Pinyin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.crizin.KoreanRomanizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline lyrics romanizer powered by established JVM/Android libraries:
 * - Japanese: Kuromoji IPADIC morphological tokenizer (`token.reading` -> Hepburn Romaji)
 * - Korean: `net.crizin:korean-romanizer`
 * - Chinese: `com.github.promeg:tinypinyin`
 *
 * Heavy tokenizer initialization is lazily executed on [Dispatchers.Default] so startup and the
 * main UI thread are never blocked. Results are cached in memory for smooth lyrics scrolling.
 */
object LyricsRomanizer {

    private const val MAX_CACHE_SIZE = 2048

    @Volatile
    private var tokenizerInstance: Tokenizer? = null
    private val tokenizerLock = Any()

    private val lineCache = ConcurrentHashMap<String, String>()

    private fun getOrInitTokenizer(): Tokenizer {
        tokenizerInstance?.let { return it }
        return synchronized(tokenizerLock) {
            tokenizerInstance ?: Tokenizer().also { tokenizerInstance = it }
        }
    }

    /**
     * Returns true if [text] contains any Japanese Kana, Korean Hangul, or CJK Unified Ideographs
     * that benefit from romanization.
     */
    fun needsRomanization(text: String): Boolean {
        for (ch in text) {
            if (isHiragana(ch) || isKatakana(ch) || isHangul(ch) || isCjkIdeograph(ch)) {
                return true
            }
        }
        return false
    }

    /**
     * Non-blocking in-memory cache lookup for UI composition / smooth LazyColumn scrolling.
     * Returns `null` if the line has not been romanized yet.
     */
    fun getCached(text: String): String? = lineCache[text]

    /**
     * Clears the in-memory romanization cache (primarily useful for tests or memory pressure).
     */
    fun clearCache() {
        lineCache.clear()
    }

    /**
     * Asynchronously romanizes a single lyric line on [Dispatchers.Default] and caches the result.
     *
     * Rules:
     * - If the line contains any Hiragana (`\u3040-\u309F`) or Katakana (`\u30A0-\u30FF`), the
     *   entire line is treated as Japanese using Kuromoji (`token.reading` -> Hepburn Romaji).
     * - Otherwise, Hangul (`\uAC00-\uD7AF`) segments are converted via [KoreanRomanizer.romanize],
     *   and CJK Unified Ideograph (`\u4E00-\u9FFF`) segments are converted via [Pinyin.toPinyin].
     * - Existing Latin characters, digits, and punctuation are left untouched.
     */
    suspend fun romanizeLine(text: String): String {
        if (text.isBlank() || !needsRomanization(text)) return text
        lineCache[text]?.let { return it }

        return withContext(Dispatchers.Default) {
            lineCache[text]?.let { return@withContext it }
            val result = if (containsJapaneseKana(text)) {
                romanizeJapaneseLine(text)
            } else {
                romanizeKoreanAndChineseSegments(text)
            }
            if (lineCache.size >= MAX_CACHE_SIZE) {
                lineCache.clear()
            }
            lineCache[text] = result
            result
        }
    }

    /**
     * Batch-romanizes all distinct non-blank lyric lines off the main thread and returns a map
     * from original line text to romanized subtitle (only including lines whose romanization
     * differs from the original text).
     */
    suspend fun romanizeLines(lines: List<String>): Map<String, String> = withContext(Dispatchers.Default) {
        val result = LinkedHashMap<String, String>(lines.size)
        for (line in lines) {
            if (line.isBlank() || result.containsKey(line)) continue
            if (!needsRomanization(line)) continue
            val romanized = romanizeLine(line)
            if (romanized.isNotBlank() && romanized != line) {
                result[line] = romanized
            }
        }
        result
    }

    private fun romanizeJapaneseLine(text: String): String {
        val tokenizer = getOrInitTokenizer()
        val tokens = tokenizer.tokenize(text)
        if (tokens.isEmpty()) return text

        val out = StringBuilder(text.length * 2)
        var lastWasWord = false

        for (token in tokens) {
            val surface = token.surface.orEmpty()
            if (surface.isEmpty()) continue

            if (surface.all { it.isWhitespace() }) {
                if (out.isNotEmpty() && !out.last().isWhitespace()) {
                    out.append(' ')
                }
                lastWasWord = false
                continue
            }

            val surfaceHasJapanese = surface.any { isHiragana(it) || isKatakana(it) || isCjkIdeograph(it) }
            val surfaceHasHangul = surface.any { isHangul(it) }

            val converted: String
            val isWordToken: Boolean

            when {
                surfaceHasJapanese -> {
                    val reading = token.reading
                    val kanaSource = if (!reading.isNullOrBlank() && reading != "*") {
                        reading
                    } else {
                        hiraganaToKatakana(surface)
                    }
                    converted = katakanaToHepburn(kanaSource)
                    isWordToken = converted.any { it.isLetterOrDigit() }
                }
                surfaceHasHangul -> {
                    converted = romanizeKoreanAndChineseSegments(surface)
                    isWordToken = converted.any { it.isLetterOrDigit() }
                }
                else -> {
                    converted = surface
                    isWordToken = surface.any { it.isLetterOrDigit() }
                }
            }

            if (converted.isEmpty()) continue

            if (isWordToken && lastWasWord && out.isNotEmpty() && !out.last().isWhitespace() && !isOpeningPunctuation(out.last())) {
                out.append(' ')
            }
            out.append(converted)
            lastWasWord = isWordToken && !isOpeningPunctuation(converted.last())
        }

        return out.toString().trim()
    }

    private fun romanizeKoreanAndChineseSegments(text: String): String {
        val out = StringBuilder(text.length * 2)
        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            when {
                isHangul(ch) -> {
                    val start = i
                    while (i < n && isHangul(text[i])) i++
                    val segment = text.substring(start, i)
                    val romanized = KoreanRomanizer.romanize(segment)
                    appendSegmentWithSpacing(out, romanized)
                }
                isCjkIdeograph(ch) -> {
                    val start = i
                    while (i < n && isCjkIdeograph(text[i])) i++
                    val segment = text.substring(start, i)
                    val pinyin = Pinyin.toPinyin(segment, " ").lowercase(Locale.ROOT)
                    appendSegmentWithSpacing(out, pinyin)
                }
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }

    private fun appendSegmentWithSpacing(out: StringBuilder, segment: String) {
        if (segment.isEmpty()) return
        if (out.isNotEmpty()) {
            val prev = out.last()
            if (prev.isLetterOrDigit() && segment.first().isLetterOrDigit()) {
                out.append(' ')
            }
        }
        out.append(segment)
    }

    private fun containsJapaneseKana(text: String): Boolean {
        for (ch in text) {
            if (isHiragana(ch) || isKatakana(ch)) return true
        }
        return false
    }

    private fun isHiragana(ch: Char): Boolean = ch in '\u3040'..'\u309F'
    private fun isKatakana(ch: Char): Boolean = ch in '\u30A0'..'\u30FF'
    private fun isHangul(ch: Char): Boolean = ch in '\uAC00'..'\uD7AF'
    private fun isCjkIdeograph(ch: Char): Boolean = ch in '\u4E00'..'\u9FFF'

    private fun isOpeningPunctuation(ch: Char): Boolean =
        ch == '(' || ch == '[' || ch == '{' || ch == '「' || ch == '『' || ch == '（' || ch == '“' || ch == '"'

    private fun hiraganaToKatakana(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '\u3041'..'\u3096') {
                sb.append((ch.code + 0x60).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    /**
     * Converts Katakana (from Kuromoji `token.reading`) into Hepburn Romaji:
     * - Handles `ッ` (sokuon) consonant gemination (`ch` -> `tch`, otherwise doubles consonant)
     * - Handles `ン` (moraic n) as `m` before `b`/`m`/`p` and `n'` before vowels/`y`
     * - Handles `ー` (chōonpu) long vowel macrons (`ā`, `ī`, `ū`, `ē`, `ō`)
     * - Leaves non-Katakana characters untouched
     */
    internal fun katakanaToHepburn(katakana: String): String {
        val out = StringBuilder(katakana.length * 2)
        var i = 0
        val n = katakana.length

        while (i < n) {
            val ch = katakana[i]

            // Small tsu (ッ): geminate next consonant (tch before ch)
            if (ch == 'ッ') {
                val nextSyllable = peekNextKanaRomaji(katakana, i + 1)
                if (nextSyllable != null && nextSyllable.isNotEmpty()) {
                    when {
                        nextSyllable.startsWith("ch") -> out.append('t')
                        nextSyllable[0] in "bcdfghjklmnpqrstvwxyz" -> out.append(nextSyllable[0])
                    }
                }
                i++
                continue
            }

            // Long vowel mark (ー): lengthen preceding vowel with macron
            if (ch == 'ー') {
                if (out.isNotEmpty()) {
                    val lastIdx = out.length - 1
                    val lengthened = when (out[lastIdx]) {
                        'a' -> 'ā'
                        'i' -> 'ī'
                        'u' -> 'ū'
                        'e' -> 'ē'
                        'o' -> 'ō'
                        else -> null
                    }
                    if (lengthened != null) {
                        out.setCharAt(lastIdx, lengthened)
                    }
                }
                i++
                continue
            }

            // Moraic N (ン): m before b/m/p, n' before vowel or y, otherwise n
            if (ch == 'ン') {
                val nextSyllable = peekNextKanaRomaji(katakana, i + 1)
                val nextFirst = nextSyllable?.firstOrNull()
                when {
                    nextFirst == 'b' || nextFirst == 'm' || nextFirst == 'p' -> out.append('m')
                    nextFirst == 'a' || nextFirst == 'i' || nextFirst == 'u' ||
                        nextFirst == 'e' || nextFirst == 'o' || nextFirst == 'y' -> out.append("n'")
                    else -> out.append('n')
                }
                i++
                continue
            }

            // Two-character Katakana digraphs (e.g., キャ, ショ, ティ, ファ)
            if (i + 1 < n) {
                val pair = katakana.substring(i, i + 2)
                val digraph = KATAKANA_DIGRAPHS[pair]
                if (digraph != null) {
                    out.append(digraph)
                    i += 2
                    continue
                }
            }

            val single = KATAKANA_SINGLE[ch]
            if (single != null) {
                out.append(single)
            } else {
                out.append(ch)
            }
            i++
        }

        return out.toString()
    }

    private fun peekNextKanaRomaji(katakana: String, startIndex: Int): String? {
        if (startIndex >= katakana.length) return null
        if (startIndex + 1 < katakana.length) {
            val pair = katakana.substring(startIndex, startIndex + 2)
            KATAKANA_DIGRAPHS[pair]?.let { return it }
        }
        return KATAKANA_SINGLE[katakana[startIndex]]
    }

    private val KATAKANA_DIGRAPHS: Map<String, String> = mapOf(
        "キャ" to "kya", "キュ" to "kyu", "キョ" to "kyo",
        "シャ" to "sha", "シュ" to "shu", "ショ" to "sho",
        "チャ" to "cha", "チュ" to "chu", "チョ" to "cho",
        "ニャ" to "nya", "ニュ" to "nyu", "ニョ" to "nyo",
        "ヒャ" to "hya", "ヒュ" to "hyu", "ヒョ" to "hyo",
        "ミャ" to "mya", "ミュ" to "myu", "ミョ" to "myo",
        "リャ" to "rya", "リュ" to "ryu", "リョ" to "ryo",
        "ギャ" to "gya", "ギュ" to "gyu", "ギョ" to "gyo",
        "ジャ" to "ja", "ジュ" to "ju", "ジョ" to "jo",
        "ヂャ" to "ja", "ヂュ" to "ju", "ヂョ" to "jo",
        "ビャ" to "bya", "ビュ" to "byu", "ビョ" to "byo",
        "ピャ" to "pya", "ピュ" to "pyu", "ピョ" to "pyo",
        "シェ" to "she", "ジェ" to "je", "チェ" to "che",
        "ティ" to "ti", "ディ" to "di", "トゥ" to "tu", "ドゥ" to "du",
        "ファ" to "fa", "フィ" to "fi", "フェ" to "fe", "フォ" to "fo", "フュ" to "fyu",
        "ウィ" to "wi", "ウェ" to "we", "ウォ" to "wo",
        "ヴァ" to "va", "ヴィ" to "vi", "ヴェ" to "ve", "ヴォ" to "vo", "ヴュ" to "vyu",
        "ツァ" to "tsa", "ツィ" to "tsi", "ツェ" to "tse", "ツォ" to "tso",
        "テュ" to "tyu", "デュ" to "dyu",
    )

    private val KATAKANA_SINGLE: Map<Char, String> = mapOf(
        'ア' to "a", 'イ' to "i", 'ウ' to "u", 'エ' to "e", 'オ' to "o",
        'カ' to "ka", 'キ' to "ki", 'ク' to "ku", 'ケ' to "ke", 'コ' to "ko",
        'サ' to "sa", 'シ' to "shi", 'ス' to "su", 'セ' to "se", 'ソ' to "so",
        'タ' to "ta", 'チ' to "chi", 'ツ' to "tsu", 'テ' to "te", 'ト' to "to",
        'ナ' to "na", 'ニ' to "ni", 'ヌ' to "nu", 'ネ' to "ne", 'ノ' to "no",
        'ハ' to "ha", 'ヒ' to "hi", 'フ' to "fu", 'ヘ' to "he", 'ホ' to "ho",
        'マ' to "ma", 'ミ' to "mi", 'ム' to "mu", 'メ' to "me", 'モ' to "mo",
        'ヤ' to "ya", 'ユ' to "yu", 'ヨ' to "yo",
        'ラ' to "ra", 'リ' to "ri", 'ル' to "ru", 'レ' to "re", 'ロ' to "ro",
        'ワ' to "wa", 'ヰ' to "wi", 'ヱ' to "we", 'ヲ' to "o",
        'ガ' to "ga", 'ギ' to "gi", 'グ' to "gu", 'ゲ' to "ge", 'ゴ' to "go",
        'ザ' to "za", 'ジ' to "ji", 'ズ' to "zu", 'ゼ' to "ze", 'ゾ' to "zo",
        'ダ' to "da", 'ヂ' to "ji", 'ヅ' to "zu", 'デ' to "de", 'ド' to "do",
        'バ' to "ba", 'ビ' to "bi", 'ブ' to "bu", 'ベ' to "be", 'ボ' to "bo",
        'パ' to "pa", 'ピ' to "pi", 'プ' to "pu", 'ペ' to "pe", 'ポ' to "po",
        'ヴ' to "vu",
        'ァ' to "a", 'ィ' to "i", 'ゥ' to "u", 'ェ' to "e", 'ォ' to "o",
        'ャ' to "ya", 'ュ' to "yu", 'ョ' to "yo", 'ヮ' to "wa",
        'ヶ' to "ke", 'ヵ' to "ka",
        '・' to " ",
    )
}
