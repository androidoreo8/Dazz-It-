package app.dazzit.player.hardware

import com.atilika.kuromoji.ipadic.Tokenizer
import com.github.promeg.pinyinhelper.Pinyin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.crizin.KoreanRomanizer
import java.util.Locale
import java.util.Collections

/**
 * Song-level CJK language context used to disambiguate full-Kanji Japanese lyric lines
 * from Mandarin Chinese lines before per-line romanization.
 */
enum class CjkLanguageContext {
    AUTO,
    JAPANESE,
    CHINESE,
}

/**
 * Offline lyrics romanizer powered by established JVM/Android libraries:
 * - Japanese: Kuromoji IPADIC morphological tokenizer (`token.reading` -> Hepburn Romaji)
 * - Korean: `net.crizin:korean-romanizer`
 * - Chinese: `com.github.promeg:tinypinyin`
 *
 * Includes a whole-song + track-metadata context scanner ([detectSongLanguageContext]) so
 * full-Kanji Japanese lines inside Japanese songs are accurately romanized with Kuromoji
 * rather than being mistaken for Chinese Pinyin.
 *
 * The Japanese dictionary is downloaded on first need ([JapaneseDictionary]). Until then kana-only
 * lines are romanized by rule and lines with Kanji are left as they are.
 *
 * Heavy tokenizer initialization is lazily executed on [Dispatchers.Default] so startup and the
 * main UI thread are never blocked. The tokenizer is let go after a short idle spell. Results are cached in memory for smooth lyrics scrolling.
 */
object LyricsRomanizer {

    private const val MAX_CACHE_SIZE = 3072
    private const val TOKENIZER_IDLE_MS = 90_000L

    // Japanese-specific Shinjitai / Kokuji / iteration characters absent from standard Simplified Chinese
    private val JAPANESE_EXCLUSIVE_CHARS: Set<Char> = setOf(
        '々', '込', '駅', '桜', '涙', '恋', '咲', '戻', '届', '誰', '俺', '僕',
        '瞳', '繋', '騙', '囁', '輝', '揺', '頬', '辿', '滲', '儚', '煌', '眩',
        '癒', '溢', '濡', '紡', '響', '纏', '翳', '夢', '愛', '聴', '風', '飛',
        '傷', '様', '還', '対', '過', '時', '開', '関', '門', '間', '辺', '遠',
        '見', '記', '覚', '歓', '給', '譲', '請', '謝', '話', '語', '為', '個',
        '発', '現', '無', '難', '願', '黒', '龍', '櫻', '唄', '凪', '雫', '儚',
    )

    // Simplified Chinese characters that do not appear in standard Japanese Joyo Kanji
    private val CHINESE_SIMPLIFIED_EXCLUSIVE_CHARS: Set<Char> = setOf(
        '你', '们', '这', '没', '吗', '呢', '吧', '给', '让', '说', '话', '请',
        '谢', '爱', '为', '个', '么', '欢', '觉', '听', '见', '记', '认', '语',
        '经', '过', '还', '谁', '难', '伤', '泪', '梦', '蓝', '风', '飞', '远',
        '边', '间', '门', '问', '开', '关', '时', '样', '对', '头', '电', '车',
        '东', '长', '书', '写', '画', '买', '卖', '热', '乐', '华', '发', '现',
        '际', '应', '该', '进', '运', '无', '尽', '忆', '拥', '牵', '懂', '错',
        '丽', '虽', '虽', '总', '别', '离', '从', '她', '它', '里', '着', '啊',
        '哦', '呀', '啦', '呗', '哪', '啥', '咱', '俩', '块', '边', '错', '响',
    )

    @Volatile
    private var tokenizerInstance: Tokenizer? = null
    private val tokenizerLock = Any()
    private val releaseScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var releaseJob: Job? = null

    // Evict old lines individually so a full cache never invalidates an entire song.
    private val lineCache = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_CACHE_SIZE
        }
    )

    internal fun releaseDictionary() {
        // A worker already tokenizing retains its local reference. Never wait for it on the UI thread.
        tokenizerInstance = null
    }

    private fun getOrInitTokenizer(): Tokenizer? = synchronized(tokenizerLock) {
        val tokenizer = tokenizerInstance ?: JapaneseDictionary.newTokenizer()?.also { tokenizerInstance = it }
        releaseJob?.cancel()
        releaseJob = releaseScope.launch {
            delay(TOKENIZER_IDLE_MS)
            tokenizerInstance = null
        }
        tokenizer
    }

    /**
     * Scans all lyric lines plus optional track metadata ([title], [artist], [album]) to determine
     * whether CJK-only (all-Kanji / all-Hanzi) lines in this track belong to a Japanese or Chinese
     * song context.
     */
    fun detectSongLanguageContext(
        lines: List<String>,
        title: String = "",
        artist: String = "",
        album: String = "",
    ): CjkLanguageContext {
        var kanaCount = 0
        var jpKanjiScore = 0
        var zhCharScore = 0
        var cjkCount = 0

        fun scanSample(sample: String, weight: Int) {
            for (ch in sample) {
                when {
                    isHiragana(ch) || isKatakana(ch) || isHalfWidthKatakana(ch) -> {
                        kanaCount += weight
                    }
                    isCjkIdeograph(ch) -> {
                        cjkCount++
                        if (ch in CHINESE_SIMPLIFIED_EXCLUSIVE_CHARS) {
                            zhCharScore += 3 * weight
                        } else if (ch in JAPANESE_EXCLUSIVE_CHARS) {
                            jpKanjiScore += 2 * weight
                        }
                    }
                    ch == '々' -> {
                        jpKanjiScore += 4 * weight
                    }
                }
            }
        }

        lines.forEach { scanSample(it, weight = 1) }
        // Metadata carries helpful context (e.g., Japanese artist name with Hiragana/Katakana)
        scanSample(title, weight = 2)
        scanSample(artist, weight = 2)
        scanSample(album, weight = 1)

        val jpTotal = kanaCount * 6 + jpKanjiScore
        val zhTotal = zhCharScore

        // Even a couple of Hiragana/Katakana characters across a song strongly identify Japanese
        // unless overwhelmed by Simplified Chinese text.
        return when {
            kanaCount >= 2 && jpTotal >= zhTotal -> CjkLanguageContext.JAPANESE
            kanaCount >= 1 && zhTotal == 0 -> CjkLanguageContext.JAPANESE
            jpTotal > zhTotal && jpTotal >= 4 -> CjkLanguageContext.JAPANESE
            zhTotal > jpTotal && zhTotal >= 3 -> CjkLanguageContext.CHINESE
            cjkCount > 0 && zhTotal > 0 && kanaCount == 0 -> CjkLanguageContext.CHINESE
            else -> CjkLanguageContext.AUTO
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
    fun getCached(
        text: String,
        languageContext: CjkLanguageContext = CjkLanguageContext.AUTO,
    ): String? = lineCache[cacheKey(text, languageContext)]

    /**
     * Clears the in-memory romanization cache (primarily useful for tests or memory pressure).
     */
    fun clearCache() {
        lineCache.clear()
        RomanizedTiming.clear()
    }

    private fun cacheKey(text: String, context: CjkLanguageContext): String =
        "${context.name}|$text"

    /**
     * Asynchronously romanizes a single lyric line on [Dispatchers.Default] and caches the result.
     *
     * Rules:
     * - Japanese: If the line contains Hiragana/Katakana, OR if [languageContext] is
     *   [CjkLanguageContext.JAPANESE] and the line contains CJK Kanji (without Hangul),
     *   treat the line as Japanese using Kuromoji (`token.reading` -> Hepburn Romaji).
     * - Korean: Hangul (`\uAC00-\uD7AF`) segments are converted via [KoreanRomanizer.romanize].
     * - Chinese: CJK Unified Ideographs (`\u4E00-\u9FFF`) in non-Japanese context are converted
     *   via [Pinyin.toPinyin].
     * - Existing Latin characters, digits, and punctuation are left untouched.
     */
    suspend fun romanizeLine(
        text: String,
        languageContext: CjkLanguageContext = CjkLanguageContext.AUTO,
    ): String {
        if (text.isBlank() || !needsRomanization(text)) return text
        val key = cacheKey(text, languageContext)
        lineCache[key]?.let { return it }

        return withContext(Dispatchers.Default) {
            lineCache[key]?.let { return@withContext it }
            val hasKana = containsJapaneseKana(text)
            val hasHangul = containsHangul(text)
            val hasCjk = containsCjkIdeograph(text)
            val treatAsJapanese = hasKana ||
                (languageContext == CjkLanguageContext.JAPANESE && hasCjk && !hasHangul)

            val result = if (treatAsJapanese) {
                romanizeJapaneseLine(text) ?: run {
                    // Not cached, so the line is redone once the dictionary is here.
                    JapaneseDictionary.request()
                    return@withContext romanizeWithoutDictionary(text)
                }
            } else {
                romanizeKoreanAndChineseSegments(text)
            }
            if (key.length + result.length <= 4096) lineCache[key] = result
            result
        }
    }

    /**
     * Synchronous romanization helper for background IO matching (e.g. comparing Japanese Kanji
     * artist tags against Romaji candidates inside [LyricsResolver]).
     */
    fun romanizeSync(
        text: String,
        languageContext: CjkLanguageContext = CjkLanguageContext.JAPANESE,
    ): String {
        if (text.isBlank() || !needsRomanization(text)) return text
        val key = cacheKey(text, languageContext)
        lineCache[key]?.let { return it }
        val hasKana = containsJapaneseKana(text)
        val hasHangul = containsHangul(text)
        val hasCjk = containsCjkIdeograph(text)
        val treatAsJapanese = hasKana ||
            (languageContext == CjkLanguageContext.JAPANESE && hasCjk && !hasHangul)
        val result = if (treatAsJapanese) {
            // Tag matching alone does not start the download.
            romanizeJapaneseLine(text) ?: return romanizeWithoutDictionary(text)
        } else {
            romanizeKoreanAndChineseSegments(text)
        }
        if (key.length + result.length <= 4096) lineCache[key] = result
        return result
    }

    /**
     * Batch-romanizes all distinct non-blank lyric lines off the main thread using whole-song
     * language context detection ([detectSongLanguageContext]) and returns a map from original
     * line text to romanized subtitle (only including lines whose romanization differs from original).
     */
    suspend fun romanizeLines(
        lines: List<String>,
        title: String = "",
        artist: String = "",
        album: String = "",
        languageContext: CjkLanguageContext = CjkLanguageContext.AUTO,
    ): Map<String, String> = withContext(Dispatchers.Default) {
        val effectiveContext = if (languageContext != CjkLanguageContext.AUTO) {
            languageContext
        } else {
            detectSongLanguageContext(lines = lines, title = title, artist = artist, album = album)
        }
        val result = LinkedHashMap<String, String>(lines.size)
        for (line in lines) {
            if (line.isBlank() || result.containsKey(line)) continue
            if (!needsRomanization(line)) continue
            val romanized = romanizeLine(line, effectiveContext)
            if (romanized.isNotBlank() && romanized != line) {
                result[line] = romanized
            }
        }
        result
    }

    /** Kana and Hangul follow fixed rules. A line with Kanji needs readings, so it stays as it is. */
    internal fun romanizeWithoutDictionary(text: String): String =
        if (containsCjkIdeograph(text)) {
            text
        } else {
            romanizeKoreanAndChineseSegments(katakanaToHepburn(hiraganaToKatakana(text)))
        }

    private fun romanizeJapaneseLine(text: String): String? {
        val tokenizer = getOrInitTokenizer() ?: return null
        val tokens = tokenizer.tokenize(text)
        if (tokens.isEmpty()) return text

        val out = StringBuilder(text.length * 2)
        val boundaries = ArrayList<RomanizedTiming.Token>()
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
            boundaries += RomanizedTiming.Token(surface, out.length until out.length + converted.length)
            out.append(converted)
            lastWasWord = isWordToken && !isOpeningPunctuation(converted.last())
        }

        val reading = out.toString().trim()
        if (out.firstOrNull()?.isWhitespace() != true) RomanizedTiming.remember(text, reading, boundaries)
        return reading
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
            if (isHiragana(ch) || isKatakana(ch) || isHalfWidthKatakana(ch)) return true
        }
        return false
    }

    private fun containsHangul(text: String): Boolean {
        for (ch in text) {
            if (isHangul(ch)) return true
        }
        return false
    }

    private fun containsCjkIdeograph(text: String): Boolean {
        for (ch in text) {
            if (isCjkIdeograph(ch)) return true
        }
        return false
    }

    private fun isHiragana(ch: Char): Boolean = ch in '\u3040'..'\u309F'
    private fun isKatakana(ch: Char): Boolean = ch in '\u30A0'..'\u30FF'
    private fun isHalfWidthKatakana(ch: Char): Boolean = ch in '\uFF66'..'\uFF9F'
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
