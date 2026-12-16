package app.dazzit.player.hardware

import android.os.Build
import java.text.Normalizer

enum class LyricsScript {
    JAPANESE,
    CHINESE,
    KOREAN,
    OTHER,
}

/**
 * Pure offline multi-script lyrics romanizer for Japanese (Kana Hepburn + clean-room Japanese
 * Kanji/compound reading dictionary with 々 reduplication), Chinese (built-in offline Simplified &
 * Traditional Hanzi Pinyin lexicon with optional ICU fallback), Korean (Hangul Revised
 * Romanization), Cyrillic, and Greek.
 *
 * Crucially distinguishes Japanese from Chinese at both the song and line level so pure-Kanji
 * lines inside a Japanese song are never sent to Mandarin Pinyin.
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
     * Detects the dominant script of an entire track so pure-Kanji lines inside a Japanese
     * song remain classified as [LyricsScript.JAPANESE].
     */
    fun detectSongScript(
        lines: List<String>,
        titleHint: String? = null,
        artistHint: String? = null,
    ): LyricsScript {
        var kanaCount = 0
        var hangulCount = 0
        var hanCount = 0
        var zhOnlyCueCount = 0
        var jaCueCount = 0

        fun scan(s: String?) {
            if (s.isNullOrBlank()) return
            for (ch in s) {
                when {
                    isHiragana(ch) || isKatakana(ch) || ch == '々' || ch == 'ヶ' -> kanaCount++
                    isHangulSyllable(ch) || isHangulJamoCompat(ch) -> hangulCount++
                    isCjkIdeograph(ch) -> {
                        hanCount++
                        if (ch in SIMPLIFIED_CHINESE_CUES) zhOnlyCueCount++
                        if (ch in JAPANESE_SHINJITAI_CUES) jaCueCount++
                    }
                }
            }
        }

        scan(titleHint)
        scan(artistHint)
        lines.forEach(::scan)

        return when {
            kanaCount > 0 -> LyricsScript.JAPANESE
            hangulCount > 0 && hangulCount >= kanaCount -> LyricsScript.KOREAN
            jaCueCount > zhOnlyCueCount -> LyricsScript.JAPANESE
            hanCount > 0 && (zhOnlyCueCount > 0 || jaCueCount == 0) -> LyricsScript.CHINESE
            hanCount > 0 -> LyricsScript.JAPANESE
            else -> LyricsScript.OTHER
        }
    }

    fun detectLineScript(text: String, songHint: LyricsScript? = null): LyricsScript {
        var hasKana = false
        var hasHangul = false
        var hasHan = false
        var zhCues = 0
        var jaCues = 0

        for (ch in text) {
            when {
                isHiragana(ch) || isKatakana(ch) || ch == '々' || ch == 'ヶ' -> hasKana = true
                isHangulSyllable(ch) || isHangulJamoCompat(ch) -> hasHangul = true
                isCjkIdeograph(ch) -> {
                    hasHan = true
                    if (ch in SIMPLIFIED_CHINESE_CUES) zhCues++
                    if (ch in JAPANESE_SHINJITAI_CUES) jaCues++
                }
            }
        }

        return when {
            hasKana -> LyricsScript.JAPANESE
            hasHangul -> LyricsScript.KOREAN
            hasHan && zhCues > 0 -> LyricsScript.CHINESE
            hasHan && songHint == LyricsScript.JAPANESE -> LyricsScript.JAPANESE
            hasHan && jaCues > 0 && zhCues == 0 -> LyricsScript.JAPANESE
            hasHan && songHint == LyricsScript.CHINESE -> LyricsScript.CHINESE
            hasHan -> LyricsScript.CHINESE
            else -> LyricsScript.OTHER
        }
    }

    /**
     * Returns a clean romanized line when [text] contains non-Latin script letters, or `null` if
     * the line is already Latin/punctuation.
     */
    fun romanizeLine(text: String, scriptHint: LyricsScript? = null): String? {
        if (text.isBlank() || !containsNonLatinLetters(text)) return null
        val script = detectLineScript(text, scriptHint)
        val sb = StringBuilder(text.length * 2)
        var lastJapaneseKanjiReading: String? = null
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                isHangulSyllable(ch) -> {
                    val run = romanizeHangulRun(text, i)
                    sb.append(run.second)
                    i += run.first
                    lastJapaneseKanjiReading = null
                }
                isHangulJamoCompat(ch) -> {
                    sb.append(COMPAT_JAMO[ch] ?: ch.toString())
                    i++
                    lastJapaneseKanjiReading = null
                }
                isHiragana(ch) || isKatakana(ch) -> {
                    val consumed = consumeKanaToken(text, i, sb)
                    i += consumed
                    lastJapaneseKanjiReading = null
                }
                ch in CYRILLIC_MAP -> {
                    sb.append(CYRILLIC_MAP[ch])
                    i++
                    lastJapaneseKanjiReading = null
                }
                ch in GREEK_MAP -> {
                    sb.append(GREEK_MAP[ch])
                    i++
                    lastJapaneseKanjiReading = null
                }
                isCjkIdeograph(ch) || ch == '々' || ch == 'ヶ' -> {
                    if (script == LyricsScript.JAPANESE) {
                        val (consumed, reading) = consumeJapaneseKanjiOrCompound(
                            text = text,
                            idx = i,
                            out = sb,
                            lastKanjiReading = lastJapaneseKanjiReading,
                        )
                        lastJapaneseKanjiReading = reading
                        i += consumed
                    } else {
                        val consumed = consumeChineseHanzi(text, i, sb)
                        i += consumed
                        lastJapaneseKanjiReading = null
                    }
                }
                ch.code > 0x024F && Character.isLetter(ch) -> {
                    val start = i
                    while (i < text.length && text[i].code > 0x024F &&
                        Character.isLetter(text[i]) &&
                        !isHangulSyllable(text[i]) &&
                        !isHiragana(text[i]) &&
                        !isKatakana(text[i]) &&
                        !isCjkIdeograph(text[i]) &&
                        text[i] !in CYRILLIC_MAP &&
                        text[i] !in GREEK_MAP
                    ) {
                        i++
                    }
                    val run = text.substring(start, i)
                    val translit = transliterateWithIcu(run, "Any-Latin; Latin-ASCII")
                    if (!translit.isNullOrBlank()) {
                        appendSpacedToken(sb, stripAsciiDiacritics(translit).trim())
                    } else {
                        sb.append(run)
                    }
                    lastJapaneseKanjiReading = null
                }
                else -> {
                    sb.append(ch)
                    i++
                    if (!ch.isLetter()) lastJapaneseKanjiReading = null
                }
            }
        }
        val out = sb.toString()
            .replace(Regex("\\s+([,\\.!\\?;:’'”\\)\\]】」』])"), "$1")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        return if (out.isBlank() || out.equals(text.trim(), ignoreCase = true)) null else out
    }

    private fun appendSpacedToken(sb: StringBuilder, token: String) {
        if (token.isEmpty()) return
        if (sb.isNotEmpty() && sb.last().isLetterOrDigit() && token.first().isLetterOrDigit()) {
            sb.append(' ')
        }
        sb.append(token)
    }

    private fun consumeJapaneseKanjiOrCompound(
        text: String,
        idx: Int,
        out: StringBuilder,
        lastKanjiReading: String?,
    ): Pair<Int, String?> {
        // Handle Japanese iteration mark 々 by repeating the previous Kanji reading when not covered by a compound
        if (text[idx] == '々') {
            if (!lastKanjiReading.isNullOrBlank()) {
                out.append(lastKanjiReading)
            }
            return 1 to lastKanjiReading
        }
        if (text[idx] == 'ヶ') {
            appendSpacedToken(out, "ga")
            return 1 to "ga"
        }
        // Longest-match Japanese compounds & kanji+okurigana phrases (length 6 down to 2)
        val maxLen = minOf(6, text.length - idx)
        for (len in maxLen downTo 2) {
            val sub = text.substring(idx, idx + len)
            JA_PHRASE_READINGS[sub]?.let { reading ->
                appendSpacedToken(out, reading)
                return len to reading
            }
        }
        val ch = text[idx]
        val nextChar = text.getOrNull(idx + 1)
        val nextIsHiragana = nextChar != null && isHiragana(nextChar)
        val nextIsKanji = nextChar != null && isCjkIdeograph(nextChar)
        val reading = when {
            nextIsHiragana -> JA_KUN_STEMS[ch] ?: JA_SINGLE_KANJI[ch] ?: JA_ON_READINGS[ch]
            nextIsKanji -> JA_ON_READINGS[ch] ?: JA_SINGLE_KANJI[ch] ?: JA_KUN_STEMS[ch]
            else -> JA_SINGLE_KANJI[ch] ?: JA_KUN_STEMS[ch] ?: JA_ON_READINGS[ch]
        }
        if (reading != null) {
            // Attach stems directly to following okurigana without extra space after stem; spacing before handled here
            appendSpacedToken(out, reading)
        } else {
            // Never fall back to Mandarin Pinyin for Japanese! Keep unknown rare Kanji cleanly.
            out.append(ch)
        }
        return 1 to reading
    }

    private fun consumeChineseHanzi(text: String, idx: Int, out: StringBuilder): Int {
        // Longest-match Chinese multi-character polyphone / phrase dictionary (length 4 down to 2)
        val maxLen = minOf(4, text.length - idx)
        for (len in maxLen downTo 2) {
            val sub = text.substring(idx, idx + len)
            ZH_PHRASE_PINYIN[sub]?.let { pinyin ->
                appendSpacedToken(out, pinyin)
                return len
            }
        }
        val ch = text[idx]
        ZH_CHAR_PINYIN[ch]?.let { syllable ->
            appendSpacedToken(out, syllable)
            return 1
        }
        // Optional ICU fallback on API 29+ for uncommon Hanzi not in the built-in lexicon
        val icu = transliterateChineseWithIcu(ch.toString())
        if (!icu.isNullOrBlank() && icu != ch.toString()) {
            appendSpacedToken(out, stripAsciiDiacritics(icu).lowercase().trim())
        } else {
            out.append(ch)
        }
        return 1
    }

    private fun stripAsciiDiacritics(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val sb = StringBuilder(decomposed.length)
        for (c in decomposed) {
            val type = Character.getType(c)
            if (type != Character.NON_SPACING_MARK.toInt() &&
                type != Character.COMBINING_SPACING_MARK.toInt()
            ) {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun transliterateChineseWithIcu(text: String): String? {
        return transliterateWithIcu(text, "Han-Latin/Names; Any-Latin; NFD; [:Nonspacing Mark:] Remove; NFC; Latin-ASCII")
            ?: transliterateWithIcu(text, "Any-Latin; Latin-ASCII")
    }

    private fun transliterateWithIcu(text: String, id: String): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try {
            val clazz = Class.forName("android.icu.text.Transliterator")
            val getInstance = clazz.getMethod("getInstance", String::class.java)
            val transliterator = getInstance.invoke(null, id)
            val method = clazz.getMethod("transliterate", String::class.java)
            method.invoke(transliterator, text) as? String
        } catch (_: Throwable) {
            null
        }
    }

    private fun isCjkIdeograph(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x4E00..0x9FFF) || (code in 0x3400..0x4DBF)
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

    // Characters distinctive to Simplified Chinese vs Japanese Shinjitai
    private val SIMPLIFIED_CHINESE_CUES = setOf(
        '这', '说', '你', '他', '们', '对', '没', '会', '为', '个', '过', '里', '还',
        '觉', '现', '样', '边', '经', '给', '让', '吗', '呢', '吧', '着', '爱', '梦',
        '风', '飞', '泪', '蓝', '红', '绿', '银', '长', '门', '问', '听', '见', '亲',
        '欢', '灯', '云', '电', '车', '书', '写', '画', '发', '开', '关', '无', '时',
        '间', '声', '乐', '头', '脸', '只', '从', '后', '错', '难', '离', '拥', '伤',
        '痛', '岁', '阳', '温', '远', '记', '忆', '错', '够', '谁', '么', '总', '须',
        '认', '轻', '响', '闪', '闪', '满', '旧', '终', '双', '只', '点', '听', '愿',
    )

    private val JAPANESE_SHINJITAI_CUES = setOf(
        '気', '駅', '広', '桜', '恋', '楽', '声', '国', '学', '変', '伝', '転', '昼',
        '竜', '剣', '黒', '渋', '払', '抜', '戻', '届', '涙', '夢', '愛', '風', '飛',
        '青', '紅', '緑', '銀', '長', '門', '問', '聴', '見', '親', '灯', '雲', '電',
        '車', '書', '写', '画', '発', '開', '関', '無', '時', '間', '頭', '顔', '残',
        '壊', '抱', '繋', '辿', '呟', '嘘', '瞳', '絆', '煌', '儚', '駆', '群', '蓮',
        '華', '醒', '溢', '揺', '囁', '濡', '輝', '眩', '咲', '散', '願', '祈', '誓',
    )

    private val JA_PHRASE_READINGS = mapOf(
        // Core romantic / emotional / lyric compounds
        "愛してる" to "aishiteru",
        "愛してるよ" to "aishiteru yo",
        "愛している" to "aishite iru",
        "大好き" to "daisuki",
        "大丈夫" to "daijoubu",
        "大切" to "taisetsu",
        "大事" to "daiji",
        "世界" to "sekai",
        "未来" to "mirai",
        "過去" to "kako",
        "現在" to "genzai",
        "明日" to "ashita",
        "昨日" to "kinou",
        "今日" to "kyou",
        "今夜" to "konya",
        "真夜中" to "mayonaka",
        "深夜" to "shinya",
        "永遠" to "eien",
        "永遠に" to "eien ni",
        "記憶" to "kioku",
        "瞬間" to "shunkan",
        "約束" to "yakusoku",
        "奇跡" to "kiseki",
        "運命" to "unmei",
        "希望" to "kibou",
        "絶望" to "zetsubou",
        "笑顔" to "egao",
        "笑顔で" to "egao de",
        "横顔" to "yokogao",
        "泣き顔" to "nakigao",
        "言葉" to "kotoba",
        "合言葉" to "aikotoba",
        "夜空" to "yozora",
        "星空" to "hoshizora",
        "青空" to "aozora",
        "夕空" to "yuuzora",
        "大空" to "oozora",
        "太陽" to "taiyou",
        "三日月" to "mikazuki",
        "満月" to "mangetsu",
        "月明かり" to "tsukiakari",
        "季節" to "kisetsu",
        "時間" to "jikan",
        "時計" to "tokei",
        "砂時計" to "sunadokei",
        "青春" to "seishun",
        "卒業" to "sotsugyou",
        "最初" to "saisho",
        "最後" to "saigo",
        "一人" to "hitori",
        "ひとり" to "hitori",
        "二人" to "futari",
        "ふたり" to "futari",
        "三人" to "sannin",
        "大人" to "otona",
        "子供" to "kodomo",
        "恋人" to "koibito",
        "友達" to "tomodachi",
        "親友" to "shinyuu",
        "仲間" to "nakama",
        "家族" to "kazoku",
        "全部" to "zenbu",
        "全て" to "subete",
        "本当" to "hontou",
        "本当に" to "hontou ni",
        "絶対" to "zettai",
        "綺麗" to "kirei",
        "孤独" to "kodoku",
        "自由" to "jiyuu",
        "勇気" to "yuuki",
        "真実" to "shinjitsu",
        "天使" to "tenshi",
        "悪魔" to "akuma",
        "残酷" to "zankoku",
        "群青" to "gunjou",
        "紅蓮" to "guren",
        "紅蓮華" to "gurenge",
        "千本桜" to "senbonzakura",
        "桜色" to "sakurairo",
        "桜並木" to "sakuranamiki",
        "桜吹雪" to "sakurafubuki",
        "恋して" to "koishite",
        "恋をして" to "koi o shite",
        "恋心" to "koigokoro",
        "初恋" to "hatsukoi",
        "片思い" to "kataomoi",
        "片想い" to "kataomoi",
        "両想い" to "ryouomoi",
        "失恋" to "shitsuren",
        "涙が" to "namida ga",
        "涙の" to "namida no",
        "夢の中" to "yume no naka",
        "心の中" to "kokoro no naka",
        "心の奥" to "kokoro no oku",
        "胸の奥" to "mune no oku",
        "東京" to "toukyou",
        "渋谷" to "shibuya",
        "新宿" to "shinjuku",
        "京都" to "kyouto",
        "大阪" to "oosaka",
        "日本" to "nihon",
        "天気" to "tenki",
        "元気" to "genki",
        "本気" to "honki",
        "無邪気" to "mujaki",
        "気持ち" to "kimochi",
        "気持" to "kimochi",
        "意味" to "imi",
        "理由" to "riyuu",
        "音楽" to "ongaku",
        "歌声" to "utagoe",
        "物語" to "monogatari",
        "魔法" to "mahou",
        "秘密" to "himitsu",
        "幻想" to "gensou",
        "現実" to "genjitsu",
        "理想" to "risou",
        "想像" to "souzou",
        "宇宙" to "uchuu",
        "地球" to "chikyuu",
        "銀河" to "ginga",
        "流星" to "ryuusei",
        "流れ星" to "nagareboshi",
        "花火" to "hanabi",
        "花びら" to "hanabira",
        "花束" to "hanataba",
        "夕暮れ" to "yuugure",
        "夕焼け" to "yuuyake",
        "朝焼け" to "asayake",
        "夜明け" to "yoake",
        "朝日" to "asahi",
        "木漏れ日" to "komorebi",
        "向日葵" to "himawari",
        "紫陽花" to "ajisai",
        "思い出" to "omoide",
        "想いで" to "omoide",
        "想い出" to "omoide",
        "想い" to "omoi",
        "思い" to "omoi",
        "幸せ" to "shiawase",
        "不幸せ" to "fushiawase",
        "悲しみ" to "kanashimi",
        "苦しみ" to "kurushimi",
        "楽しみ" to "tanoshimi",
        "優しさ" to "yasashisa",
        "強さ" to "tsuyosa",
        "弱さ" to "yowasa",
        "温もり" to "nukumori",
        "ぬくもり" to "nukumori",
        "儚い" to "hakanai",
        "切ない" to "setsunai",
        "眩しい" to "mabushii",
        "懐かしい" to "natsukashii",
        "美しい" to "utsukushii",
        "新しい" to "atarashii",
        "優しい" to "yasashii",
        "悲しい" to "kanashii",
        "寂しい" to "sabishii",
        "淋しい" to "sabishii",
        "嬉しい" to "ureshii",
        "楽しい" to "tanoshii",
        "愛しい" to "itoshii",
        "愛おしい" to "itooshii",
        "恋しい" to "koishii",
        "苦しい" to "kurushii",
        "正しい" to "tadashii",
        "悔しい" to "kuyashii",
        "虚しい" to "munashii",
        "空しい" to "munashii",
        "激しい" to "hageshii",
        "静か" to "shizuka",
        "確か" to "tashika",
        "鮮やか" to "azayaka",
        "穏やか" to "odayaka",
        "何時" to "itsu",
        "何故" to "naze",
        "何処" to "doko",
        "誰か" to "dareka",
        "誰も" to "daremo",
        "何も" to "nanimo",
        "何か" to "nanika",
        "私達" to "watashitachi",
        "僕達" to "bokutachi",
        "君達" to "kimitachi",
        "俺達" to "oretachi",
        "日々" to "hibi",
        "人々" to "hitobito",
        "時々" to "tokidoki",
        "段々" to "dandan",
        "色々" to "iroiro",
        "様々" to "samazama",
        "星々" to "hoshiboshi",
        "木々" to "kigi",
        "夜々" to "yoyo",
        "次々" to "tsugitsugi",
        "別々" to "betsubetsu",
        "久々" to "hisabisa",
        "一緒" to "issho",
        "一緒に" to "issho ni",
        "一生" to "isshou",
        "一歩" to "ippo",
        "一瞬" to "isshun",
        "一番" to "ichiban",
        "一度" to "ichido",
        "ずっと" to "zutto",
        "名前" to "namae",
        "手紙" to "tegami",
        "写真" to "shashin",
        "電車" to "densha",
        "終電" to "shuuden",
        "始発" to "shihatsu",
        "自転車" to "jitensha",
        "飛行機" to "hikouki",
        "新幹線" to "shinkansen",
        "信号" to "shingou",
        "交差点" to "kousaten",
        "横断歩道" to "oudanhodou",
        "商店街" to "shoutengai",
        "公園" to "kouen",
        "学校" to "gakkou",
        "教室" to "kyoushitsu",
        "屋上" to "okujou",
        "放課後" to "houkago",
        "夏休み" to "natsuyasumi",
        "誕生日" to "tanjoubi",
        "記念日" to "kinenbi",
        "貴方" to "anata",
        "貴女" to "anata",
        "彼女" to "kanojo",
        "彼氏" to "kareshi",
        "自分" to "jibun",
        "相手" to "aite",
        "部屋" to "heya",
        "透明" to "toumei",
        "答え" to "kotae",
        "間違い" to "machigai",
        "間違" to "machigai",
        "薔薇" to "bara",
        // Common lyric verb phrases & okurigana compounds
        "駆ける" to "kakeru",
        "駆け抜ける" to "kakenukeru",
        "吹き抜ける" to "fukinukeru",
        "抱きしめて" to "dakishimete",
        "抱きしめる" to "dakishimeru",
        "振り返る" to "furikaeru",
        "振り向く" to "furimuku",
        "忘れられない" to "wasurerarenai",
        "止められない" to "tomerarenai",
        "終わらない" to "owaranai",
        "消えない" to "kienai",
        "変わらない" to "kawaranai",
        "離さない" to "hanasanai",
        "離れない" to "hanarenai",
        "届かない" to "todokanai",
        "聞こえる" to "kikoeru",
        "聞こえない" to "kikoenai",
        "見える" to "mieru",
        "見えない" to "mienai",
        "見つめる" to "mitsumeru",
        "見上げる" to "miageru",
        "見下ろす" to "miorosu",
        "見つける" to "mitsukeru",
        "溢れ出す" to "afuredasu",
        "輝き出す" to "kagayakidasu",
        "走り出す" to "hashiridasu",
        "動き出す" to "ugokidasu",
        "歩き出す" to "arukidasu",
        "飛び出す" to "tobidasu",
        "思い出す" to "omoidasu",
        "伝えたい" to "tsutaetai",
        "届けたい" to "todoketai",
        "守りたい" to "mamoritai",
        "会いたい" to "aitai",
        "逢いたい" to "aitai",
        "信じている" to "shinjite iru",
        "信じてる" to "shinjiteru",
        "待っている" to "matte iru",
        "待ってる" to "matteru",
        "探している" to "sagashite iru",
        "探してる" to "sagashiteru",
        "笑って" to "waratte",
        "泣いて" to "naite",
        "歌って" to "utatte",
        "踊って" to "odotte",
        "走って" to "hashitte",
        "歩いて" to "aruite",
        "生きて" to "ikite",
        "触れて" to "furete",
        "繋いで" to "tsunaide",
        "描いて" to "egaite",
        "願って" to "negatte",
        "祈って" to "inotte",
        "誓って" to "chikatte",
        "咲いて" to "saite",
        "散って" to "chitte",
        "降って" to "futte",
        "揺れて" to "yurete",
        "光って" to "hikatte",
        "輝いて" to "kagayaite",
        "壊れて" to "kowarete",
        "溶けて" to "tokete",
        "燃えて" to "moete",
        "落ちて" to "ochite",
        "消えて" to "kiete",
        "醒めて" to "samete",
        "欠片" to "kakera",
        "破片" to "hahen",
        "鼓動" to "kodou",
        "呼吸" to "kokyuu",
        "深呼吸" to "shinkokyuu",
        "心臓" to "shinzou",
        "体温" to "taion",
        "視線" to "shisen",
        "景色" to "keshiki",
        "風景" to "fuukei",
        "地平線" to "chiheisen",
        "水平線" to "suiheisen",
        "境界線" to "kyoukaisen",
        "感情" to "kanjou",
        "愛情" to "aijou",
        "表情" to "hyoujou",
        "情熱" to "jounetsu",
        "衝動" to "shoudou",
        "不安" to "fuan",
        "安心" to "anshin",
        "後悔" to "koukai",
        "涙声" to "namidagoe",
        "足音" to "ashioto",
        "雨音" to "amaoto",
        "波音" to "namioto",
        "静寂" to "seijaku",
        "喧騒" to "kensou",
        "雑踏" to "zattou",
        "日常" to "nichijou",
        "特別" to "tokubetsu",
        "普通" to "futsuu",
        "簡単" to "kantan",
        "複雑" to "fukuzatsu",
        "完璧" to "kanpeki",
        "無限" to "mugen",
        "有限" to "yuugen",
        "必然" to "hitsuzen",
        "偶然" to "guuzen",
        "当然" to "touzen",
        "突然" to "totsuzen",
        "自然" to "shizen",
        "存在" to "sonzai",
        "証明" to "shoumei",
        "革命" to "kakumei",
        "伝説" to "densetsu",
        "神話" to "shinwa",
        "英雄" to "eiyuu",
        "仮面" to "kamen",
        "迷路" to "meiro",
        "迷宮" to "meikyuu",
        "楽園" to "rakuen",
        "天国" to "tengoku",
        "地獄" to "jigoku",
        "宝石" to "houseki",
        "結晶" to "kesshou",
        "太陽系" to "taiyoukei",
        "万華鏡" to "mangekyou",
        "走馬灯" to "soumatou",
        "飛行機雲" to "hikoukigumo",
        "入道雲" to "nyuudougumo",
        "五月雨" to "samidare",
        "通り雨" to "tooriame",
        "小雨" to "kosame",
        "大雨" to "ooame",
        "春風" to "harukaze",
        "夏風" to "natsukaze",
        "秋風" to "akikaze",
        "北風" to "kitakaze",
        "夜風" to "yokaze",
        "潮風" to "shiokaze",
        "向かい風" to "mukaikaze",
        "追い風" to "oikaze",
        "背中" to "senaka",
        "手のひら" to "tenohira",
        "指先" to "yubisaki",
        "足跡" to "ashiato",
        "目覚め" to "mezame",
        "終わり" to "owari",
        "始まり" to "hajimari",
        "光景" to "koukei",
        "秒速" to "byousoku",
    )

    private val JA_KUN_STEMS = mapOf(
        '愛' to "ai", '恋' to "koi", '見' to "mi", '聞' to "ki", '聴' to "ki", '言' to "i",
        '思' to "omo", '想' to "omo", '知' to "shi", '笑' to "wara", '泣' to "na", '歌' to "uta",
        '走' to "hashi", '駆' to "ka", '歩' to "aru", '待' to "ma", '忘' to "wasu", '信' to "shin",
        '守' to "mamo", '輝' to "kagaya", '届' to "todo", '抱' to "da", '消' to "ki", '生' to "i",
        '死' to "shi", '飛' to "to", '落' to "o", '降' to "fu", '開' to "a", '閉' to "to",
        '変' to "ka", '始' to "haji", '終' to "o", '続' to "tsuzu", '願' to "nega", '祈' to "ino",
        '誓' to "chika", '触' to "fu", '感' to "kan", '行' to "i", '来' to "ki", '帰' to "kae",
        '戻' to "modo", '出' to "de", '入' to "hai", '立' to "ta", '座' to "suwa", '眠' to "nemu",
        '起' to "o", '覚' to "sa", '醒' to "sa", '迷' to "mayo", '探' to "saga", '捜' to "saga",
        '呼' to "yo", '叫' to "sake", '囁' to "sasaya", '呟' to "tsubuya", '響' to "hibi", '鳴' to "na",
        '流' to "naga", '溢' to "afu", '揺' to "yu", '震' to "furu", '濡' to "nu", '乾' to "kawa",
        '凍' to "koo", '溶' to "to", '燃' to "mo", '照' to "te", '隠' to "kaku", '映' to "utsu",
        '写' to "utsu", '描' to "ega", '書' to "ka", '読' to "yo", '選' to "era", '決' to "ki",
        '壊' to "kowa", '砕' to "kuda", '繋' to "tsuna", '結' to "musu", '離' to "hana", '追' to "o",
        '逃' to "ni", '舞' to "ma", '踊' to "odo", '跳' to "ha", '泳' to "oyo", '沈' to "shizu",
        '浮' to "u", '咲' to "sa", '散' to "chi", '枯' to "ka", '吹' to "fu", '晴' to "ha",
        '曇' to "kumo", '止' to "to", '動' to "ugo", '伝' to "tsuta", '会' to "a", '逢' to "a",
        '遇' to "a", '別' to "waka", '残' to "noko", '過' to "su", '越' to "ko", '超' to "ko",
        '進' to "susu", '向' to "mu", '振' to "fu", '伸' to "no", '掴' to "tsuka", '握' to "nigi",
        '放' to "hana", '投' to "na", '撃' to "u", '打' to "u", '切' to "ki", '斬' to "ki",
        '貫' to "tsuranu", '刻' to "kiza", '染' to "so", '塗' to "nu", '飾' to "kaza", '包' to "tsutsu",
        '解' to "to", '辿' to "tado", '抜' to "nu", '払' to "hara",
        '捨' to "su", '拾' to "hiro", '集' to "atsu", '重' to "kasa", '並' to "nara", '混' to "ma",
        '交' to "maji", '溶' to "to", '満' to "mi", '欠' to "ka", '足' to "ta", '増' to "fu",
        '減' to "he", '変' to "ka", '替' to "ka", '換' to "ka", '代' to "ka", '頼' to "tano",
        '助' to "tasu", '救' to "suku", '許' to "yuru", '赦' to "yuru", '責' to "se", '憎' to "niku",
        '恐' to "oso", '怖' to "kowa", '驚' to "odoro", '喜' to "yoroko", '怒' to "oko", '焦' to "ase",
        '悩' to "naya", '苦' to "kuru", '疲' to "tsuka", '休' to "yasu", '働' to "hatara", '遊' to "aso",
        '学' to "mana", '教' to "oshi", '覚' to "obo", '考' to "kanga", '分' to "wa", '判' to "wa",
        '強' to "tsuyo", '弱' to "yowa", '高' to "taka", '低' to "hiku", '遠' to "too", '近' to "chika",
        '深' to "fuka", '浅' to "asa", '長' to "naga", '短' to "mijika", '早' to "haya", '速' to "haya",
        '遅' to "oso", '明' to "aka", '暗' to "kura", '熱' to "atsu", '暑' to "atsu", '冷' to "tsume",
        '暖' to "atata", '温' to "atata", '寒' to "samu", '涼' to "suzu", '痛' to "ita", '甘' to "ama",
        '辛' to "tsura", '優' to "yasa", '悲' to "kana", '寂' to "sabi", '淋' to "sabi", '嬉' to "ure",
        '楽' to "tano", '美' to "utsuku", '新' to "atara", '古' to "furu", '若' to "waka", '大' to "oo",
        '小' to "chii", '広' to "hiro", '狭' to "sema", '重' to "omo", '軽' to "karu", '固' to "kata",
        '硬' to "kata", '柔' to "yawa", '軟' to "yawa", '鋭' to "surudo", '鈍' to "nibu", '清' to "kiyo",
        '白' to "shiro", '黒' to "kuro", '赤' to "aka", '青' to "ao", '紅' to "kurenai", '蒼' to "ao",
        '碧' to "midori", '緑' to "midori", '紫' to "murasaki", '黄' to "ki", '銀' to "gin", '金' to "kin",
        '透' to "su", '澄' to "su", '光' to "hika", '煌' to "kirame", '儚' to "hakana", '眩' to "mabu",
        '懐' to "natsu", '切' to "setsu", '欲' to "ho", '良' to "yo", '悪' to "waru", '正' to "tada",
        '多' to "oo", '少' to "suku", '無' to "na", '有' to "a", '在' to "a",
    )

    private val JA_SINGLE_KANJI = mapOf(
        '私' to "watashi", '僕' to "boku", '俺' to "ore", '君' to "kimi",
        '彼' to "kare", '誰' to "dare", '何' to "nani", '人' to "hito",
        '男' to "otoko", '女' to "onna", '子' to "ko", '友' to "tomo", '親' to "oya",
        '父' to "chichi", '母' to "haha", '兄' to "ani", '姉' to "ane", '弟' to "otouto", '妹' to "imouto",
        '愛' to "ai", '恋' to "koi", '心' to "kokoro", '魂' to "tamashii", '命' to "inochi",
        '夢' to "yume", '涙' to "namida", '笑' to "emi", '顔' to "kao", '瞳' to "hitomi",
        '目' to "me", '耳' to "mimi", '口' to "kuchi", '唇' to "kuchibiru", '手' to "te",
        '指' to "yubi", '腕' to "ude", '肩' to "kata", '胸' to "mune", '背' to "se",
        '足' to "ashi", '髪' to "kami", '頬' to "hoho", '肌' to "hada", '血' to "chi",
        '骨' to "hone", '体' to "karada", '身' to "mi", '頭' to "atama", '首' to "kubi",
        '声' to "koe", '音' to "oto", '歌' to "uta", '詩' to "uta", '詞' to "kotoba",
        '言' to "koto", '話' to "hanashi", '嘘' to "uso", '傷' to "kizu", '痛' to "itami",
        '罪' to "tsumi", '罰' to "batsu", '神' to "kami", '祈' to "inori", '願' to "negai",
        '誓' to "chikai", '絆' to "kizuna", '縁' to "en", '力' to "chikara", '熱' to "netsu",
        '空' to "sora", '天' to "ten", '雲' to "kumo", '星' to "hoshi", '月' to "tsuki",
        '陽' to "hi", '日' to "hi", '光' to "hikari", '影' to "kage", '闇' to "yami",
        '夜' to "yoru", '朝' to "asa", '昼' to "hiru", '夕' to "yuu", '今' to "ima",
        '春' to "haru", '夏' to "natsu", '秋' to "aki", '冬' to "fuyu", '風' to "kaze",
        '雨' to "ame", '雪' to "yuki", '霜' to "shimo", '霧' to "kiri", '嵐' to "arashi",
        '雷' to "kaminari", '虹' to "niji", '炎' to "honoo", '火' to "hi", '水' to "mizu",
        '氷' to "koori", '海' to "umi", '波' to "nami", '川' to "kawa", '湖' to "mizuumi",
        '泉' to "izumi", '滝' to "taki", '池' to "ike", '砂' to "suna", '浜' to "hama",
        '岸' to "kishi", '島' to "shima", '岩' to "iwa", '石' to "ishi", '土' to "tsuchi",
        '山' to "yama", '森' to "mori", '林' to "hayashi", '木' to "ki", '花' to "hana",
        '桜' to "sakura", '草' to "kusa", '葉' to "ha", '根' to "ne", '枝' to "eda",
        '実' to "mi", '種' to "tane", '鳥' to "tori", '翼' to "tsubasa", '羽' to "hane",
        '蝶' to "chou", '猫' to "neko", '犬' to "inu", '龍' to "ryuu", '竜' to "ryuu",
        '狼' to "ookami", '狐' to "kitsune", '魚' to "sakana", '蛍' to "hotaru",
        '道' to "michi", '街' to "machi", '町' to "machi", '都' to "miyako", '国' to "kuni",
        '家' to "ie", '窓' to "mado", '扉' to "tobira", '門' to "mon", '鍵' to "kagi",
        '橋' to "hashi", '駅' to "eki", '船' to "fune", '車' to "kuruma", '傘' to "kasa",
        '鏡' to "kagami", '鐘' to "kane", '剣' to "tsurugi", '盾' to "tate", '矢' to "ya",
        '壁' to "kabe", '床' to "yuka", '庭' to "niwa", '坂' to "saka", '角' to "kado",
        '色' to "iro", '白' to "shiro", '黒' to "kuro", '赤' to "aka", '青' to "ao",
        '蒼' to "ao", '紅' to "kurenai", '緑' to "midori", '紫' to "murasaki", '銀' to "gin",
        '金' to "kin", '灰' to "hai", '藍' to "ai", '朱' to "ake",
        '一' to "ichi", '二' to "ni", '三' to "san", '四' to "yon", '五' to "go",
        '六' to "roku", '七' to "nana", '八' to "hachi", '九' to "kyuu", '十' to "juu",
        '百' to "hyaku", '千' to "sen", '万' to "man", '億' to "oku", '零' to "zero", '無' to "mu",
        '上' to "ue", '下' to "shita", '中' to "naka", '外' to "soto", '前' to "mae",
        '後' to "ato", '右' to "migi", '左' to "hidari", '東' to "higashi", '西' to "nishi",
        '南' to "minami", '北' to "kita", '間' to "aida", '奥' to "oku", '隣' to "tonari",
        '側' to "soba", '傍' to "soba", '辺' to "hen", '端' to "hashi", '隅' to "sumi",
        '時' to "toki", '秒' to "byou", '分' to "fun", '年' to "toshi", '歳' to "toshi",
        '気' to "ki", '生' to "sei", '死' to "shi", '終' to "owari", '始' to "hajimari",
        '世' to "yo", '界' to "kai", '場' to "ba", '所' to "tokoro", '先' to "saki",
        '方' to "hou", '物' to "mono", '事' to "koto", '形' to "katachi", '姿' to "sugata",
        '印' to "shirushi", '証' to "akashi", '謎' to "nazo", '答' to "kotae", '問' to "toi",
        '正' to "tada", '悪' to "aku", '善' to "zen", '毒' to "doku", '薬' to "kusuri",
        '酒' to "sake", '味' to "aji", '香' to "kaori", '匂' to "nioi", '息' to "iki",
        '名' to "na", '字' to "ji", '本' to "hon", '紙' to "kami", '絵' to "e",
        '線' to "sen", '点' to "ten", '輪' to "wa", '円' to "en", '玉' to "tama",
        '糸' to "ito", '針' to "hari", '布' to "nuno", '服' to "fuku", '靴' to "kutsu",
        '灯' to "akari", '明' to "akari", '星' to "hoshi", '宙' to "sora", '華' to "hana",
        '蓮' to "hasu", '群' to "mure", '宝' to "takara", '王' to "ou", '姫' to "hime",
        '旅' to "tabi", '宿' to "yado", '客' to "kyaku", '主' to "nushi", '敵' to "teki",
        '戦' to "ikusa", '勝' to "kachi", '負' to "make", '力' to "chikara", '技' to "waza",
        '夢' to "yume", '現' to "utsutsu", '幻' to "maboroshi", '真' to "makoto", '偽' to "itsuwari",
    )

    // Common Sino-Japanese Onyomi readings used when two Kanji appear side-by-side outside JA_PHRASE_READINGS
    private val JA_ON_READINGS = mapOf(
        '愛' to "ai", '悪' to "aku", '安' to "an", '暗' to "an", '意' to "i", '一' to "ichi",
        '音' to "on", '永' to "ei", '遠' to "en", '炎' to "en", '王' to "ou", '化' to "ka",
        '花' to "ka", '華' to "ka", '海' to "kai", '界' to "kai", '開' to "kai", '回' to "kai",
        '快' to "kai", '壊' to "kai", '覚' to "kaku", '学' to "gaku", '楽' to "gaku", '感' to "kan",
        '完' to "kan", '間' to "kan", '願' to "gan", '気' to "ki", '記' to "ki", '奇' to "ki",
        '希' to "ki", '輝' to "ki", '季' to "ki", '機' to "ki",
        '逆' to "gyaku", '急' to "kyuu", '救' to "kyuu", '究' to "kyuu", '共' to "kyou",
        '強' to "kyou", '狂' to "kyou", '響' to "kyou", '鏡' to "kyou", '極' to "kyoku",
        '曲' to "kyoku", '金' to "kin", '銀' to "gin", '空' to "kuu", '群' to "gun",
        '決' to "ketsu", '結' to "ketsu", '月' to "getsu", '見' to "ken", '剣' to "ken",
        '現' to "gen", '幻' to "gen", '限' to "gen", '原' to "gen", '言' to "gen",
        '孤' to "ko", '個' to "ko", '古' to "ko", '鼓' to "ko", '光' to "kou",
        '高' to "kou", '交' to "kou", '幸' to "kou", '紅' to "kou", '行' to "kou",
        '香' to "kou", '合' to "gou", '国' to "koku", '黒' to "koku", '刻' to "koku",
        '魂' to "kon", '今' to "kon", '最' to "sai", '再' to "sai", '彩' to "sai",
        '砕' to "sai", '残' to "zan", '死' to "shi", '思' to "shi", '詩' to "shi",
        '始' to "shi", '視' to "shi", '自' to "ji", '時' to "ji", '次' to "ji",
        '実' to "jitsu", '日' to "nichi", '失' to "shitsu", '疾' to "shitsu", '写' to "sha",
        '寂' to "jaku", '弱' to "jaku", '手' to "shu", '主' to "shu", '守' to "shu",
        '終' to "shuu", '集' to "shuu", '秋' to "shuu", '瞬' to "shun", '春' to "shun",
        '純' to "jun", '初' to "sho", '所' to "sho", '書' to "sho", '勝' to "shou",
        '照' to "shou", '衝' to "shou", '消' to "shou", '証' to "shou", '情' to "jou",
        '常' to "jou", '上' to "jou", '色' to "shoku", '心' to "shin", '真' to "shin",
        '新' to "shin", '信' to "shin", '深' to "shin", '神' to "shin", '震' to "shin",
        '人' to "jin", '塵' to "jin", '水' to "sui", '数' to "suu", '世' to "se",
        '生' to "sei", '青' to "sei", '静' to "sei", '星' to "sei", '声' to "sei",
        '正' to "sei", '聖' to "sei", '精' to "sei", '赤' to "seki", '絶' to "zetsu",
        '雪' to "setsu", '切' to "setsu", '節' to "setsu", '先' to "sen", '千' to "sen",
        '戦' to "sen", '線' to "sen", '鮮' to "sen", '全' to "zen", '前' to "zen",
        '想' to "sou", '蒼' to "sou", '双' to "sou", '奏' to "sou", '走' to "sou",
        '送' to "sou", '像' to "zou", '続' to "zoku", '速' to "soku", '束' to "soku",
        '存' to "son", '大' to "dai", '代' to "dai", '太' to "tai", '体' to "tai",
        '対' to "tai", '待' to "tai", '退' to "tai", '単' to "tan", '断' to "dan",
        '知' to "chi", '地' to "chi", '中' to "chuu", '宙' to "chuu", '昼' to "chuu",
        '超' to "chou", '蝶' to "chou", '長' to "chou", '朝' to "chou", '直' to "choku",
        '痛' to "tsuu", '通' to "tsuu", '定' to "tei", '低' to "tei", '敵' to "teki",
        '天' to "ten", '転' to "ten", '点' to "ten", '電' to "den", '伝' to "den",
        '都' to "to", '度' to "do", '東' to "tou", '灯' to "tou", '透' to "tou",
        '凍' to "tou", '逃' to "tou", '同' to "dou", '動' to "dou", '道' to "dou",
        '独' to "doku", '毒' to "doku", '特' to "toku", '突' to "totsu", '内' to "nai",
        '南' to "nan", '難' to "nan", '二' to "ni", '熱' to "netsu", '年' to "nen",
        '念' to "nen", '燃' to "nen", '波' to "ha", '破' to "ha", '白' to "haku",
        '発' to "hatsu", '反' to "han", '半' to "han", '悲' to "hi", '秘' to "hi",
        '飛' to "hi", '美' to "bi", '微' to "bi", '必' to "hitsu", '百' to "hyaku",
        '氷' to "hyou", '表' to "hyou", '秒' to "byou", '不' to "fu", '浮' to "fu",
        '風' to "fuu", '復' to "fuku", '複' to "fuku", '物' to "butsu", '分' to "bun",
        '聞' to "bun", '平' to "hei", '閉' to "hei", '別' to "betsu", '変' to "hen",
        '片' to "hen", '歩' to "ho", '方' to "hou", '放' to "hou", '宝' to "hou",
        '忘' to "bou", '望' to "bou", '北' to "hoku", '本' to "hon", '魔' to "ma",
        '満' to "man", '万' to "man", '未' to "mi", '味' to "mi", '密' to "mitsu",
        '無' to "mu", '夢' to "mu", '霧' to "mu", '明' to "mei", '命' to "mei",
        '迷' to "mei", '鳴' to "mei", '滅' to "metsu", '面' to "men", '目' to "moku",
        '問' to "mon", '門' to "mon", '夜' to "ya", '野' to "ya", '約' to "yaku",
        '薬' to "yaku", '優' to "yuu", '勇' to "yuu", '友' to "yuu", '有' to "yuu",
        '夕' to "yuu", '予' to "yo", '余' to "yo", '陽' to "you", '揺' to "you",
        '翼' to "yoku", '来' to "rai", '雷' to "rai", '落' to "raku", '乱' to "ran",
        '藍' to "ran", '嵐' to "ran", '理' to "ri", '離' to "ri", '流' to "ryuu",
        '龍' to "ryuu", '竜' to "ryuu", '旅' to "ryo", '力' to "ryoku", '緑' to "ryoku",
        '涙' to "rui", '零' to "rei", '冷' to "rei", '霊' to "rei", '麗' to "rei",
        '蓮' to "ren", '恋' to "ren", '連' to "ren", '路' to "ro", '露' to "ro",
        '和' to "wa", '話' to "wa", '惑' to "waku",
    )

    // Common Chinese multi-character phrases & polyphone disambiguations (Simplified + Traditional)
    private val ZH_PHRASE_PINYIN = mapOf(
        "什么" to "shen me", "什麼" to "shen me",
        "怎么" to "zen me", "怎麼" to "zen me",
        "为什么" to "wei shen me", "為什麼" to "wei shen me",
        "时候" to "shi hou", "時候" to "shi hou",
        "知道" to "zhi dao", "没有" to "mei you", "沒有" to "mei you",
        "已经" to "yi jing", "已經" to "yi jing",
        "现在" to "xian zai", "現在" to "xian zai",
        "未来" to "wei lai", "未來" to "wei lai",
        "回忆" to "hui yi", "回憶" to "hui yi",
        "记忆" to "ji yi", "記憶" to "ji yi",
        "寂寞" to "ji mo", "温柔" to "wen rou", "溫柔" to "wen rou",
        "快乐" to "kuai le", "快樂" to "kuai le",
        "音乐" to "yin yue", "音樂" to "yin yue",
        "长久" to "chang jiu", "長久" to "chang jiu",
        "成长" to "cheng zhang", "成長" to "cheng zhang",
        "长大" to "zhang da", "長大" to "zhang da",
        "了解" to "liao jie", "漂亮" to "piao liang",
        "喜欢" to "xi huan", "喜歡" to "xi huan",
        "月亮" to "yue liang", "太阳" to "tai yang", "太陽" to "tai yang",
        "地方" to "di fang", "东西" to "dong xi", "東西" to "dong xi",
        "朋友" to "peng you", "世界" to "shi jie",
        "眼睛" to "yan jing", "心情" to "xin qing",
        "爱情" to "ai qing", "愛情" to "ai qing",
        "感情" to "gan qing", "梦想" to "meng xiang", "夢想" to "meng xiang",
        "永远" to "yong yuan", "永遠" to "yong yuan",
        "如果" to "ru guo", "因为" to "yin wei", "因為" to "yin wei",
        "所以" to "suo yi", "但是" to "dan shi",
        "还是" to "hai shi", "還是" to "hai shi",
        "虽然" to "sui ran", "雖然" to "sui ran",
        "可是" to "ke shi", "只是" to "zhi shi", "只有" to "zhi you",
        "一切" to "yi qie", "一起" to "yi qi", "一直" to "yi zhi",
        "一样" to "yi yang", "一樣" to "yi yang",
        "一点" to "yi dian", "一點" to "yi dian",
        "一遍" to "yi bian", "一次" to "yi ci",
        "一生" to "yi sheng", "一世" to "yi shi", "一眼" to "yi yan",
        "不要" to "bu yao", "不能" to "bu neng", "不会" to "bu hui", "不會" to "bu hui",
        "不是" to "bu shi", "不懂" to "bu dong", "不管" to "bu guan",
        "不再" to "bu zai", "不见" to "bu jian", "不見" to "bu jian",
        "不停" to "bu ting", "不曾" to "bu ceng", "不够" to "bu gou", "不夠" to "bu gou",
        "舍不得" to "she bu de", "捨不得" to "she bu de",
        "来不及" to "lai bu ji", "來不及" to "lai bu ji",
        "对不起" to "dui bu qi", "對不起" to "dui bu qi",
        "没关系" to "mei guan xi", "沒關係" to "mei guan xi",
        "谢谢" to "xie xie", "謝謝" to "xie xie",
        "再见" to "zai jian", "再見" to "zai jian",
        "宝贝" to "bao bei", "寶貝" to "bao bei",
        "亲爱" to "qin ai", "親愛" to "qin ai",
        "重新" to "chong xin", "重复" to "chong fu", "重複" to "chong fu",
        "重要" to "zhong yao", "觉得" to "jue de", "覺得" to "jue de",
        "睡觉" to "shui jiao", "睡覺" to "shui jiao",
        "奇迹" to "qi ji", "奇蹟" to "qi ji",
        "其实" to "qi shi", "其實" to "qi shi",
        "曾经" to "ceng jing", "曾經" to "ceng jing",
        "终于" to "zhong yu", "終於" to "zhong yu",
        "明天" to "ming tian", "昨天" to "zuo tian", "今天" to "jin tian",
        "星空" to "xing kong", "黑夜" to "hei ye", "白昼" to "bai zhou",
        "蓝天" to "lan tian", "藍天" to "lan tian",
        "白云" to "bai yun", "白雲" to "bai yun",
        "眼泪" to "yan lei", "眼淚" to "yan lei",
        "微笑" to "wei xiao", "拥抱" to "yong bao", "擁抱" to "yong bao",
        "牵手" to "qian shou", "牽手" to "qian shou",
        "放手" to "fang shou", "离开" to "li kai", "離開" to "li kai",
        "等待" to "deng dai", "思念" to "si nian", "想念" to "xiang nian",
        "忘记" to "wang ji", "忘記" to "wang ji",
        "相信" to "xiang xin", "守护" to "shou hu", "守護" to "shou hu",
        "孤独" to "gu du", "孤獨" to "gu du",
        "幸福" to "xing fu", "悲伤" to "bei shang", "悲傷" to "bei shang",
        "痛苦" to "tong ku", "勇敢" to "yong gan", "自由" to "zi you",
        "时间" to "shi jian", "時間" to "shi jian",
        "岁月" to "sui yue", "歲月" to "sui yue",
        "青春" to "qing chun", "故事" to "gu shi", "承诺" to "cheng nuo", "承諾" to "cheng nuo",
    )

    // Built-in offline Hanzi -> Pinyin syllable map (Simplified + Traditional high-frequency lyric vocabulary)
    private val ZH_CHAR_PINYIN = mapOf(
        // Pronouns, particles, connectors, numbers
        '我' to "wo", '你' to "ni", '妳' to "ni", '他' to "ta", '她' to "ta", '它' to "ta",
        '们' to "men", '們' to "men", '自' to "zi", '己' to "ji", '谁' to "shei", '誰' to "shei",
        '这' to "zhe", '這' to "zhe", '那' to "na", '哪' to "na", '每' to "mei", '各' to "ge",
        '的' to "de", '得' to "de", '地' to "di", '了' to "le", '着' to "zhe", '著' to "zhe",
        '过' to "guo", '過' to "guo", '吗' to "ma", '嗎' to "ma", '呢' to "ne", '吧' to "ba",
        '啊' to "a", '呀' to "ya", '啦' to "la", '哦' to "o", '喔' to "o", '嘛' to "ma",
        '呗' to "bei", '呐' to "na", '嗯' to "en", '唉' to "ai", '哎' to "ai", '嘿' to "hei",
        '是' to "shi", '不' to "bu", '没' to "mei", '沒' to "mei", '无' to "wu", '無' to "wu",
        '有' to "you", '在' to "zai", '和' to "he", '与' to "yu", '與' to "yu", '跟' to "gen",
        '把' to "ba", '被' to "bei", '给' to "gei", '給' to "gei", '让' to "rang", '讓' to "rang",
        '向' to "xiang", '往' to "wang", '从' to "cong", '從' to "cong", '到' to "dao", '为' to "wei",
        '為' to "wei", '对' to "dui", '對' to "dui", '比' to "bi", '像' to "xiang", '如' to "ru",
        '若' to "ruo", '就' to "jiu", '都' to "dou", '也' to "ye", '还' to "hai", '還' to "hai",
        '又' to "you", '再' to "zai", '才' to "cai", '却' to "que", '卻' to "que", '只' to "zhi",
        '很' to "hen", '太' to "tai", '更' to "geng", '最' to "zui", '真' to "zhen", '好' to "hao",
        '多' to "duo", '少' to "shao", '大' to "da", '小' to "xiao", '高' to "gao", '低' to "di",
        '长' to "chang", '長' to "chang", '短' to "duan", '新' to "xin", '旧' to "jiu", '舊' to "jiu",
        '老' to "lao", '远' to "yuan", '遠' to "yuan", '近' to "jin", '深' to "shen", '浅' to "qian",
        '淺' to "qian", '重' to "zhong", '轻' to "qing", '輕' to "qing", '快' to "kuai", '慢' to "man",
        '早' to "zao", '晚' to "wan", '冷' to "leng", '热' to "re", '熱' to "re", '暖' to "nuan",
        '凉' to "liang", '涼' to "liang", '亮' to "liang", '暗' to "an", '明' to "ming", '黑' to "hei",
        '白' to "bai", '红' to "hong", '紅' to "hong", '蓝' to "lan", '藍' to "lan", '绿' to "lv",
        '綠' to "lv", '黄' to "huang", '黃' to "huang", '紫' to "zi", '粉' to "fen", '灰' to "hui",
        '金' to "jin", '银' to "yin", '銀' to "yin", '青' to "qing", '彩' to "cai", '色' to "se",
        '一' to "yi", '二' to "er", '两' to "liang", '兩' to "liang", '三' to "san", '四' to "si",
        '五' to "wu", '六' to "liu", '七' to "qi", '八' to "ba", '九' to "jiu", '十' to "shi",
        '百' to "bai", '千' to "qian", '万' to "wan", '萬' to "wan", '亿' to "yi", '億' to "yi",
        '零' to "ling", '半' to "ban", '双' to "shuang", '雙' to "shuang", '单' to "dan", '單' to "dan",
        '个' to "ge", '個' to "ge", '些' to "xie", '点' to "dian", '點' to "dian", '次' to "ci",
        '遍' to "bian", '场' to "chang", '場' to "chang", '颗' to "ke", '顆' to "ke", '片' to "pian",
        '条' to "tiao", '條' to "tiao", '段' to "duan", '份' to "fen", '种' to "zhong", '種' to "zhong",
        '张' to "zhang", '張' to "zhang", '首' to "shou", '句' to "ju", '字' to "zi", '声' to "sheng",
        '聲' to "sheng", '封' to "feng", '朵' to "duo", '阵' to "zhen", '陣' to "zhen", '道' to "dao",
        // Time, space, directions
        '时' to "shi", '時' to "shi", '间' to "jian", '間' to "jian", '年' to "nian", '月' to "yue",
        '日' to "ri", '天' to "tian", '今' to "jin", '昨' to "zuo", '夜' to "ye", '昼' to "zhou",
        '晝' to "zhou", '晨' to "chen", '朝' to "zhao", '暮' to "mu", '夕' to "xi", '午' to "wu",
        '刻' to "ke", '秒' to "miao", '分' to "fen", '瞬' to "shun", '永' to "yong", '恒' to "heng",
        '恆' to "heng", '久' to "jiu", '昔' to "xi", '曾' to "ceng", '已' to "yi", '将' to "jiang",
        '將' to "jiang", '正' to "zheng", '总' to "zong", '總' to "zong", '常' to "chang", '偶' to "ou",
        '尔' to "er", '爾' to "er", '突' to "tu", '然' to "ran", '忽' to "hu", '终' to "zhong",
        '終' to "zhong", '于' to "yu", '於' to "yu", '始' to "shi", '末' to "mo", '初' to "chu",
        '春' to "chun", '夏' to "xia", '秋' to "qiu", '冬' to "dong", '季' to "ji", '节' to "jie",
        '節' to "jie", '岁' to "sui", '歲' to "sui", '代' to "dai", '世' to "shi", '界' to "jie",
        '上' to "shang", '下' to "xia", '左' to "zuo", '右' to "you", '前' to "qian", '后' to "hou",
        '後' to "hou", '里' to "li", '裡' to "li", '内' to "nei", '內' to "nei", '外' to "wai",
        '中' to "zhong", '旁' to "pang", '边' to "bian", '邊' to "bian", '东' to "dong", '東' to "dong",
        '西' to "xi", '南' to "nan", '北' to "bei", '处' to "chu", '處' to "chu", '方' to "fang",
        '角' to "jiao", '落' to "luo", '尽' to "jin", '盡' to "jin", '头' to "tou", '頭' to "tou",
        '底' to "di", '顶' to "ding", '頂' to "ding", '端' to "duan", '岸' to "an", '涯' to "ya",
        // Nature, cosmos, weather, elements
        '风' to "feng", '風' to "feng", '雨' to "yu", '雪' to "xue", '霜' to "shuang", '露' to "lu",
        '雾' to "wu", '霧' to "wu", '云' to "yun", '雲' to "yun", '霞' to "xia", '虹' to "hong",
        '雷' to "lei", '电' to "dian", '電' to "dian", '光' to "guang", '影' to "ying", '阳' to "yang",
        '陽' to "yang", '星' to "xing", '辰' to "chen", '空' to "kong", '宇' to "yu", '宙' to "zhou",
        '银' to "yin", '河' to "he", '海' to "hai", '洋' to "yang", '浪' to "lang", '波' to "bo",
        '涛' to "tao", '濤' to "tao", '潮' to "chao", '汐' to "xi", '江' to "jiang", '湖' to "hu",
        '溪' to "xi", '泉' to "quan", '水' to "shui", '冰' to "bing", '火' to "huo", '焰' to "yan",
        '烟' to "yan", '煙' to "yan", '灰' to "hui", '尘' to "chen", '塵' to "chen", '沙' to "sha",
        '石' to "shi", '山' to "shan", '峰' to "feng", '岭' to "ling", '嶺' to "ling", '谷' to "gu",
        '林' to "lin", '森' to "sen", '树' to "shu", '樹' to "shu", '木' to "mu", '花' to "hua",
        '草' to "cao", '叶' to "ye", '葉' to "ye", '枝' to "zhi", '根' to "gen", '樱' to "ying",
        '櫻' to "ying", '玫' to "mei", '瑰' to "gui", '莲' to "lian", '蓮' to "lian", '枫' to "feng",
        '楓' to "feng", '柳' to "liu", '梅' to "mei", '兰' to "lan", '蘭' to "lan", '竹' to "zhu",
        '鸟' to "niao", '鳥' to "niao", '蝶' to "die", '翅' to "chi", '膀' to "bang", '羽' to "yu",
        '毛' to "mao", '鱼' to "yu", '魚' to "yu", '猫' to "mao", '貓' to "mao", '狗' to "gou",
        '龙' to "long", '龍' to "long", '凤' to "feng", '鳳' to "feng", '萤' to "ying", '螢' to "ying",
        // Body, people, relationships
        '人' to "ren", '心' to "xin", '灵' to "ling", '靈' to "ling", '魂' to "hun", '命' to "ming",
        '身' to "shen", '体' to "ti", '體' to "ti", '眼' to "yan", '睛' to "jing", '眸' to "mou",
        '瞳' to "tong", '眉' to "mei", '脸' to "lian", '臉' to "lian", '颜' to "yan", '顏' to "yan",
        '容' to "rong", '嘴' to "zui", '唇' to "chun", '口' to "kou", '耳' to "er", '鼻' to "bi",
        '发' to "fa", '髮' to "fa", '手' to "shou", '掌' to "zhang", '指' to "zhi", '臂' to "bi",
        '肩' to "jian", '胸' to "xiong", '怀' to "huai", '懷' to "huai", '背' to "bei", '腰' to "yao",
        '脚' to "jiao", '腳' to "jiao", '步' to "bu", '血' to "xue", '泪' to "lei", '淚' to "lei",
        '汗' to "han", '气' to "qi", '氣' to "qi", '息' to "xi", '呼' to "hu", '吸' to "xi",
        '男' to "nan", '女' to "nv", '孩' to "hai", '童' to "tong", '少' to "shao", '青' to "qing",
        '父' to "fu", '母' to "mu", '爸' to "ba", '妈' to "ma", '媽' to "ma", '家' to "jia",
        '亲' to "qin", '親' to "qin", '友' to "you", '伴' to "ban", '侣' to "lv", '侶' to "lv",
        '客' to "ke", '主' to "zhu", '王' to "wang", '神' to "shen", '仙' to "xian", '魔' to "mo",
        '鬼' to "gui", '天' to "tian", '使' to "shi", '英' to "ying", '雄' to "xiong", '陌' to "mo",
        '生' to "sheng", '熟' to "shu", '悉' to "xi",
        // Emotions, love, music, mind
        '爱' to "ai", '愛' to "ai", '恋' to "lian", '戀' to "lian", '情' to "qing", '意' to "yi",
        '念' to "nian", '思' to "si", '想' to "xiang", '梦' to "meng", '夢' to "meng", '幻' to "huan",
        '愿' to "yuan", '願' to "yuan", '望' to "wang", '盼' to "pan", '期' to "qi", '待' to "dai",
        '喜' to "xi", '欢' to "huan", '歡' to "huan", '乐' to "le", '樂' to "le", '笑' to "xiao",
        '甜' to "tian", '蜜' to "mi", '美' to "mei", '丽' to "li", '麗' to "li", '纯' to "chun",
        '純' to "chun", '洁' to "jie", '潔' to "jie", '温' to "wen", '溫' to "wen", '柔' to "rou",
        '幸' to "xing", '福' to "fu", '安' to "an", '静' to "jing", '靜' to "jing", '宁' to "ning",
        '寧' to "ning", '平' to "ping", '和' to "he", '稳' to "wen", '穩' to "wen", '淡' to "dan",
        '伤' to "shang", '傷' to "shang", '痛' to "tong", '苦' to "ku", '酸' to "suan", '涩' to "se",
        '澀' to "se", '悲' to "bei", '哀' to "ai", '愁' to "chou", '忧' to "you", '憂' to "you",
        '郁' to "yu", '鬱' to "yu", '哭' to "ku", '泣' to "qi", '叹' to "tan", '嘆' to "tan",
        '怨' to "yuan", '恨' to "hen", '怒' to "nu", '怕' to "pa", '恐' to "kong", '惧' to "ju",
        '懼' to "ju", '慌' to "huang", '乱' to "luan", '亂' to "luan", '迷' to "mi", '茫' to "mang",
        '惘' to "wang", '惑' to "huo", '孤' to "gu", '独' to "du", '獨' to "du", '寂' to "ji",
        '寞' to "mo", '空' to "kong", '虚' to "xu", '虛' to "xu", '累' to "lei", '疲' to "pi",
        '倦' to "juan", '醉' to "zui", '痴' to "chi", '癡' to "chi", '狂' to "kuang", '疯' to "feng",
        '瘋' to "feng", '傻' to "sha", '笨' to "ben", '错' to "cuo", '錯' to "cuo", '悔' to "hui",
        '憾' to "han", '惜' to "xi", '怜' to "lian", '憐' to "lian", '痛' to "tong", '痒' to "yang",
        '勇' to "yong", '敢' to "gan", '坚' to "jian", '堅' to "jian", '强' to "qiang", '強' to "qiang",
        '弱' to "ruo", '脆' to "cui", '骄' to "jiao", '驕' to "jiao", '傲' to "ao", '傲' to "ao",
        '倔' to "jue", '执' to "zhi", '執' to "zhi", '著' to "zhuo", '诚' to "cheng", '誠' to "cheng",
        '信' to "xin", '诺' to "nuo", '諾' to "nuo", '誓' to "shi", '约' to "yue", '約' to "yue",
        '缘' to "yuan", '緣' to "yuan", '份' to "fen", '宿' to "su", '运' to "yun", '運' to "yun",
        '歌' to "ge", '曲' to "qu", '词' to "ci", '詞' to "ci", '诗' to "shi", '詩' to "shi",
        '音' to "yin", '韵' to "yun", '韻' to "yun", '调' to "diao", '調' to "diao", '律' to "lv",
        '旋' to "xuan", '琴' to "qin", '弦' to "xian", '鼓' to "gu", '笛' to "di", '钟' to "zhong",
        '鐘' to "zhong", '铃' to "ling", '鈴' to "ling", '唱' to "chang", '吟' to "yin", '舞' to "wu",
        '跳' to "tiao", '弹' to "tan", '彈' to "tan", '奏' to "zou", '响' to "xiang", '響' to "xiang",
        // Common verbs & actions
        '看' to "kan", '见' to "jian", '見' to "jian", '望' to "wang", '瞧' to "qiao", '盯' to "ding",
        '听' to "ting", '聽' to "ting", '闻' to "wen", '聞' to "wen", '说' to "shuo", '說' to "shuo",
        '话' to "hua", '話' to "hua", '语' to "yu", '語' to "yu", '言' to "yan", '讲' to "jiang",
        '講' to "jiang", '诉' to "su", '訴' to "su", '告' to "gao", '问' to "wen", '問' to "wen",
        '答' to "da", '喊' to "han", '叫' to "jiao", '唤' to "huan", '喚' to "huan", '语' to "yu",
        '默' to "mo", '沉' to "chen", '来' to "lai", '來' to "lai", '去' to "qu", '走' to "zou",
        '跑' to "pao", '奔' to "ben", '追' to "zhui", '赶' to "gan", '趕' to "gan", '逃' to "tao",
        '退' to "tui", '进' to "jin", '進' to "jin", '出' to "chu", '入' to "ru", '回' to "hui",
        '归' to "gui", '歸' to "gui", '返' to "fan", '离' to "li", '離' to "li", '别' to "bie",
        '別' to "bie", '留' to "liu", '停' to "ting", '驻' to "zhu", '駐' to "zhu", '站' to "zhan",
        '坐' to "zuo", '躺' to "tang", '睡' to "shui", '眠' to "mian", '醒' to "xing", '起' to "qi",
        '飞' to "fei", '飛' to "fei", '飘' to "piao", '飄' to "piao", '漂' to "piao", '浮' to "fu",
        '降' to "jiang", '坠' to "zhui", '墜' to "zhui", '掉' to "diao", '跌' to "die", '倒' to "dao",
        '升' to "sheng", '爬' to "pa", '跨' to "kua", '越' to "yue", '穿' to "chuan", '渡' to "du",
        '游' to "you", '荡' to "dang", '盪' to "dang", '晃' to "huang", '摇' to "yao", '搖' to "yao",
        '颤' to "chan", '顫' to "chan", '转' to "zhuan", '轉' to "zhuan", '绕' to "rao", '繞' to "rao",
        '流' to "liu", '淌' to "tang", '涌' to "yong", '湧' to "yong", '洒' to "sa", '灑' to "sa",
        '滴' to "di", '融' to "rong", '化' to "hua", '冻' to "dong", '凍' to "dong", '燃' to "ran",
        '烧' to "shao", '燒' to "shao", '照' to "zhao", '耀' to "yao", '闪' to "shan", '閃' to "shan",
        '烁' to "shuo", '爍' to "shuo", '映' to "ying", '藏' to "cang", '躲' to "duo", '掩' to "yan",
        '盖' to "gai", '蓋' to "gai", '遮' to "zhe", '露' to "lu", '现' to "xian", '現' to "xian",
        '消' to "xiao", '失' to "shi", '散' to "san", '灭' to "mie", '滅' to "mie", '碎' to "sui",
        '破' to "po", '裂' to "lie", '断' to "duan", '斷' to "duan", '毁' to "hui", '毀' to "hui",
        '伤' to "shang", '痛' to "tong", '愈' to "yu", '癒' to "yu", '救' to "jiu", '护' to "hu",
        '護' to "hu", '守' to "shou", '陪' to "pei", '伴' to "ban", '拥' to "yong", '擁' to "yong",
        '抱' to "bao", '搂' to "lou", '摟' to "lou", '吻' to "wen", '亲' to "qin", '牵' to "qian",
        '牽' to "qian", '握' to "wo", '拉' to "la", '推' to "tui", '扶' to "fu", '摸' to "mo",
        '碰' to "peng", '触' to "chu", '觸' to "chu", '靠' to "kao", '依' to "yi", '偎' to "wei",
        '贴' to "tie", '貼' to "tie", '放' to "fang", '丢' to "diu", '丟' to "diu", '弃' to "qi",
        '棄' to "qi", '抛' to "pao", '拋' to "pao", '拾' to "shi", '捡' to "jian", '撿' to "jian",
        '拿' to "na", '带' to "dai", '帶' to "dai", '送' to "song", '收' to "shou", '接' to "jie",
        '受' to "shou", '承' to "cheng", '载' to "zai", '載' to "zai", '装' to "zhuang", '裝' to "zhuang",
        '满' to "man", '滿' to "man", '溢' to "yi", '填' to "tian", '补' to "bu", '補' to "bu",
        '做' to "zuo", '作' to "zuo", '写' to "xie", '寫' to "xie", '画' to "hua", '畫' to "hua",
        '描' to "miao", '绘' to "hui", '繪' to "hui", '刻' to "ke", '印' to "yin", '记' to "ji",
        '記' to "ji", '忆' to "yi", '憶' to "yi", '忘' to "wang", '遗' to "yi", '遺' to "yi",
        '懂' to "dong", '知' to "zhi", '晓' to "xiao", '曉' to "xiao", '悟' to "wu", '觉' to "jue",
        '覺' to "jue", '感' to "gan", '猜' to "cai", '疑' to "yi", '怕' to "pa", '敢' to "gan",
        '能' to "neng", '会' to "hui", '會' to "hui", '要' to "yao", '想' to "xiang", '肯' to "ken",
        '该' to "gai", '該' to "gai", '应' to "ying", '應' to "ying", '须' to "xu", '須' to "xu",
        '必' to "bi", '需' to "xu", '得' to "dei", '可' to "ke", '以' to "yi", '用' to "yong",
        '成' to "cheng", '变' to "bian", '變' to "bian", '改' to "gai", '换' to "huan", '換' to "huan",
        '替' to "ti", '代' to "dai", '生' to "sheng", '活' to "huo", '死' to "si", '亡' to "wang",
        '存' to "cun", '开' to "kai", '開' to "kai", '关' to "guan", '關' to "guan", '闭' to "bi",
        '閉' to "bi", '锁' to "suo", '鎖' to "suo", '解' to "jie", '系' to "xi", '繫' to "xi",
        '结' to "jie", '結' to "jie", '束' to "shu", '继' to "ji", '繼' to "ji", '续' to "xu",
        '續' to "xu", '连' to "lian", '連' to "lian", '接' to "jie", '遇' to "yu", '逢' to "feng",
        '碰' to "peng", '找' to "zhao", '寻' to "xun", '尋' to "xun", '觅' to "mi", '覓' to "mi",
        '等' to "deng", '候' to "hou", '迎' to "ying", '送' to "song", '追' to "zhui", '随' to "sui",
        '隨' to "sui", '跟' to "gen", '学' to "xue", '學' to "xue", '教' to "jiao", '试' to "shi",
        '試' to "shi", '尝' to "chang", '嘗' to "chang", '品' to "pin", '喝' to "he", '饮' to "yin",
        '飲' to "yin", '吃' to "chi", '吞' to "tun", '吐' to "tu", '吹' to "chui", '刮' to "gua",
        '打' to "da", '敲' to "qiao", '拍' to "pai", '击' to "ji", '擊' to "ji", '撞' to "zhuang",
        '擦' to "ca", '拭' to "shi", '洗' to "xi", '染' to "ran", '涂' to "tu", '塗' to "tu",
        '剪' to "jian", '裁' to "cai", '织' to "zhi", '織' to "zhi", '缝' to "feng", '縫' to "feng",
        '晒' to "shai", '曬' to "shai", '淋' to "lin", '湿' to "shi", '濕' to "shi", '干' to "gan",
        '乾' to "gan", '枯' to "ku", '谢' to "xie", '謝' to "xie", '绽' to "zhan", '綻' to "zhan",
        '盛' to "sheng", '衰' to "shuai", '赢' to "ying", '贏' to "ying", '输' to "shu", '輸' to "shu",
        '胜' to "sheng", '勝' to "sheng", '败' to "bai", '敗' to "bai", '争' to "zheng", '爭' to "zheng",
        '斗' to "dou", '鬥' to "dou", '战' to "zhan", '戰' to "zhan", '拼' to "pin", '闯' to "chuang",
        '闖' to "chuang", '拼' to "pin", '搏' to "bo", '努' to "nu", '力' to "li", '够' to "gou",
        '夠' to "gou", '值' to "zhi", '算' to "suan", '计' to "ji", '計' to "ji", '数' to "shu",
        '數' to "shu", '量' to "liang", '称' to "cheng", '稱' to "cheng", '赞' to "zan", '讚' to "zan",
        '夸' to "kua", '誇' to "kua", '骂' to "ma", '罵' to "ma", '骗' to "pian", '騙' to "pian",
        '瞒' to "man", '瞞' to "man", '假' to "jia", '装' to "zhuang", '演' to "yan", '戏' to "xi",
        '戲' to "xi", '剧' to "ju", '劇' to "ju", '幕' to "mu", '景' to "jing", '象' to "xiang",
        // Everyday objects, places, city, abstract nouns
        '城' to "cheng", '市' to "shi", '镇' to "zhen", '鎮' to "zhen", '村' to "cun", '乡' to "xiang",
        '鄉' to "xiang", '国' to "guo", '國' to "guo", '街' to "jie", '巷' to "xiang", '路' to "lu",
        '途' to "tu", '桥' to "qiao", '橋' to "qiao", '站' to "zhan", '港' to "gang", '湾' to "wan",
        '灣' to "wan", '岛' to "dao", '島' to "dao", '园' to "yuan", '園' to "yuan", '院' to "yuan",
        '屋' to "wu", '房' to "fang", '室' to "shi", '窗' to "chuang", '门' to "men", '門' to "men",
        '墙' to "qiang", '牆' to "qiang", '楼' to "lou", '樓' to "lou", '台' to "tai", '臺' to "tai",
        '灯' to "deng", '燈' to "deng", '火' to "huo", '烛' to "zhu", '燭' to "zhu", '镜' to "jing",
        '鏡' to "jing", '画' to "hua", '照' to "zhao", '片' to "pian", '书' to "shu", '書' to "shu",
        '纸' to "zhi", '紙' to "zhi", '笔' to "bi", '筆' to "bi", '墨' to "mo", '信' to "xin",
        '车' to "che", '車' to "che", '船' to "chuan", '舟' to "zhou", '机' to "ji", '機' to "ji",
        '票' to "piao", '伞' to "san", '傘' to "san", '衣' to "yi", '衫' to "shan", '裙' to "qun",
        '鞋' to "xie", '帽' to "mao", '戒' to "jie", '链' to "lian", '鏈' to "lian", '表' to "biao",
        '錶' to "biao", '杯' to "bei", '酒' to "jiu", '茶' to "cha", '咖' to "ka", '啡' to "fei",
        '糖' to "tang", '蜜' to "mi", '药' to "yao", '藥' to "yao", '毒' to "du", '香' to "xiang",
        '味' to "wei", '球' to "qiu", '线' to "xian", '線' to "xian", '网' to "wang", '網' to "wang",
        '绳' to "sheng", '繩' to "sheng", '结' to "jie", '环' to "huan", '環' to "huan", '圆' to "yuan",
        '圓' to "yuan", '圈' to "quan", '印' to "yin", '迹' to "ji", '跡' to "ji", '痕' to "hen",
        '疤' to "ba", '茧' to "jian", '繭' to "jian", '刺' to "ci", '刃' to "ren", '剑' to "jian",
        '劍' to "jian", '刀' to "dao", '枪' to "qiang", '槍' to "qiang", '盾' to "dun", '铠' to "kai",
        '宝' to "bao", '寶' to "bao", '贝' to "bei", '貝' to "bei", '玉' to "yu", '珠' to "zhu",
        '钻' to "zuan", '鑽' to "zuan", '晶' to "jing", '礼' to "li", '禮' to "li", '物' to "wu",
        '事' to "shi", '故' to "gu", '因' to "yin", '果' to "guo", '理' to "li", '由' to "you",
        '义' to "yi", '義' to "yi", '名' to "ming", '声' to "sheng", '影' to "ying", '像' to "xiang",
        '模' to "mo", '样' to "yang", '樣' to "yang", '型' to "xing", '式' to "shi", '格' to "ge",
        '局' to "ju", '面' to "mian", '答' to "da", '案' to "an", '谜' to "mi", '謎' to "mi",
        '秘' to "mi", '密' to "mi", '奇' to "qi", '妙' to "miao", '珍' to "zhen", '贵' to "gui",
        '貴' to "gui", '简' to "jian", '簡' to "jian", '复' to "fu", '複' to "fu", '杂' to "za",
        '雜' to "za", '完' to "wan", '整' to "zheng", '残' to "can", '殘' to "can", '缺' to "que",
        '绝' to "jue", '絕' to "jue", '极' to "ji", '極' to "ji", '特' to "te", '普' to "pu",
        '通' to "tong", '凡' to "fan", '奇' to "qi", '怪' to "guai", '难' to "nan", '難' to "nan",
        '易' to "yi", '容' to "rong", '清' to "qing", '楚' to "chu", '晰' to "xi", '糊' to "hu",
        '涂' to "tu", '塗' to "tu", '鲜' to "xian", '鮮' to "xian", '艳' to "yan", '豔' to "yan",
        '灿' to "can", '燦' to "can", '烂' to "lan", '爛' to "lan", '绚' to "xuan", '絢' to "xuan",
        '璀' to "cui", '璨' to "can", '漫' to "man", '浪' to "lang", '幽' to "you", '静' to "jing",
        '喧' to "xuan", '嚣' to "xiao", '鬧' to "nao", '闹' to "nao", '忙' to "mang", '碌' to "lu",
        '闲' to "xian", '閒' to "xian", '懒' to "lan", '懶' to "lan", '紧' to "jin", '緊' to "jin",
        '松' to "song", '鬆' to "song", '软' to "ruan", '軟' to "ruan", '硬' to "ying", '锋' to "feng",
        '利' to "li", '钝' to "dun", '厚' to "hou", '薄' to "bao", '宽' to "kuan", '寬' to "kuan",
        '广' to "guang", '廣' to "guang", '窄' to "zhai", '细' to "xi", '細' to "xi", '粗' to "cu",
        '直' to "zhi", '弯' to "wan", '彎' to "wan", '曲' to "qu", '斜' to "xie", '歪' to "wai",
        '倒' to "dao", '反' to "fan", '逆' to "ni", '顺' to "shun", '順' to "shun", '全' to "quan",
        '部' to "bu", '切' to "qie", '其' to "qi", '实' to "shi", '實' to "shi", '所' to "suo",
        '但' to "dan", '虽' to "sui", '雖' to "sui", '因' to "yin", '而' to "er", '且' to "qie",
        '或' to "huo", '者' to "zhe", '既' to "ji", '并' to "bing", '並' to "bing", '即' to "ji",
        '便' to "bian", '纵' to "zong", '縱' to "zong", '使' to "shi", '哪' to "na", '怕' to "pa",
        '除' to "chu", '非' to "fei", '管' to "guan", '论' to "lun", '論' to "lun", '么' to "me",
        '麼' to "me", '什' to "shen", '怎' to "zen", '何' to "he", '谁' to "shei", '几' to "ji",
        '幾' to "ji", '某' to "mou", '别' to "bie", '另' to "ling", '他' to "ta", '此' to "ci",
        '彼' to "bi", '之' to "zhi", '乎' to "hu", '哉' to "zai", '亦' to "yi", '乃' to "nai",
        '兮' to "xi", '矣' to "yi", '焉' to "yan", '唯' to "wei", '独' to "du", '仅' to "jin",
        '僅' to "jin", '只' to "zhi", '刚' to "gang", '剛' to "gang", '才' to "cai", '正' to "zheng",
        '已' to "yi", '经' to "jing", '經' to "jing", '仍' to "reng", '依' to "yi", '旧' to "jiu",
        '渐' to "jian", '漸' to "jian", '缓' to "huan", '緩' to "huan", '慢' to "man", '悄' to "qiao",
        '静' to "jing", '轻' to "qing", '重' to "zhong", '狠' to "hen", '猛' to "meng", '烈' to "lie",
        '微' to "wei", '略' to "lve", '极' to "ji", '超' to "chao", '越' to "yue", '颇' to "po",
        '甚' to "shen", '至' to "zhi", '连' to "lian", '都' to "dou", '全' to "quan", '皆' to "jie",
        '共' to "gong", '同' to "tong", '齐' to "qi", '齊' to "qi", '互' to "hu", '相' to "xiang",
        '亲' to "qin", '密' to "mi", '遥' to "yao", '遙' to "yao", '咫' to "zhi", '尺' to "chi",
        '瞬' to "shun", '刹' to "cha", '剎' to "cha", '那' to "na", '顷' to "qing", '頃' to "qing",
        '转' to "zhuan", '眼' to "yan", '弹' to "tan", '指' to "zhi", '匆' to "cong", '忙' to "mang",
        '蹉' to "cuo", '跎' to "tuo", '流' to "liu", '逝' to "shi", '消' to "xiao", '退' to "tui",
        '褪' to "tui", '枯' to "ku", '萎' to "wei", '凋' to "diao", '零' to "ling", '飘' to "piao",
        '荡' to "dang", '徘' to "pai", '徊' to "huai", '踌' to "chou", '躇' to "chu", '犹' to "you",
        '猶' to "you", '豫' to "yu", '挣' to "zheng", '掙' to "zheng", '扎' to "zha", '紮' to "zha",
        '缠' to "chan", '纏' to "chan", '绵' to "mian", '綿' to "mian", '缱' to "qian", '绻' to "quan",
        '眷' to "juan", '恋' to "lian", '依' to "yi", '赖' to "lai", '賴' to "lai", '期' to "qi",
        '盼' to "pan", '祈' to "qi", '祷' to "dao", '禱' to "dao", '祝' to "zhu", '愿' to "yuan",
        '感' to "gan", '谢' to "xie", '原' to "yuan", '谅' to "liang", '諒' to "liang", '宽' to "kuan",
        '容' to "rong", '包' to "bao", '括' to "kuo", '拥' to "yong", '有' to "you", '失' to "shi",
        '去' to "qu", '得' to "de", '到' to "dao", '错' to "cuo", '过' to "guo", '遇' to "yu",
        '见' to "jian", '重' to "chong", '逢' to "feng", '再' to "zai", '聚' to "ju", '分' to "fen",
        '离' to "li", '别' to "bie", '伤' to "shang", '怀' to "huai", '欣' to "xin", '慰' to "wei",
        '满' to "man", '足' to "zu", '遗' to "yi", '憾' to "han", '珍' to "zhen", '藏' to "cang",
        '铭' to "ming", '銘' to "ming", '记' to "ji", '怀' to "huai", '念' to "nian", '缅' to "mian",
        '追' to "zhui", '忆' to "yi", '向' to "xiang", '往' to "wang", '憧' to "chong", '憬' to "jing",
        '向' to "xiang", '前' to "qian", '回' to "hui", '头' to "tou", '转' to "zhuan", '身' to "shen",
        '抬' to "tai", '低' to "di", '闭' to "bi", '睁' to "zheng", '睜' to "zheng", '眨' to "zha",
        '凝' to "ning", '视' to "shi", '視' to "shi", '注' to "zhu", '守' to "shou", '望' to "wang",
        '倾' to "qing", '傾' to "qing", '听' to "ting", '诉' to "su", '说' to "shuo", '低' to "di",
        '喃' to "nan", '呢' to "ni", '语' to "yu", '呼' to "hu", '喊' to "han", '呐' to "na",
        '吶' to "na", '嘶' to "si", '吼' to "hou", '哑' to "ya", '啞' to "ya", '哽' to "geng",
        '咽' to "ye", '抽' to "chou", '泣' to "qi", '叹' to "tan", '息' to "xi", '微' to "wei",
        '笑' to "xiao", '灿' to "can", '烂' to "lan", '温' to "wen", '暖' to "nuan", '炙' to "zhi",
        '炽' to "chi", '熾' to "chi", '烈' to "lie", '冰' to "bing", '冷' to "leng", '寒' to "han",
        '凉' to "liang", '透' to "tou", '彻' to "che", '徹' to "che", '骨' to "gu", '髓' to "sui",
        '心' to "xin", '扉' to "fei", '房' to "fang", '跳' to "tiao", '动' to "dong", '動' to "dong",
        '扑' to "pu", '通' to "tong", '颤' to "chan", '抖' to "dou", '发' to "fa", '發' to "fa",
        '觉' to "jue", '认' to "ren", '認' to "ren", '识' to "shi", '識' to "shi", '熟' to "shu",
        '悉' to "xi", '生' to "sheng", '疏' to "shu", '遥' to "yao", '远' to "yuan", '距' to "ju",
        '离' to "li", '界' to "jie", '限' to "xian", '边' to "bian", '际' to "ji", '際' to "ji",
        '无' to "wu", '穷' to "qiong", '窮' to "qiong", '尽' to "jin", '渊' to "yuan", '深' to "shen",
        '邃' to "sui", '浩' to "hao", '瀚' to "han", '渺' to "miao", '小' to "xiao", '微' to "wei",
        '弱' to "ruo", '尘' to "chen", '埃' to "ai", '粒' to "li", '光' to "guang", '芒' to "mang",
        '辉' to "hui", '輝' to "hui", '煌' to "huang", '斑' to "ban", '驳' to "bo", '駁' to "bo",
        '琉' to "liu", '璃' to "li", '琥' to "hu", '珀' to "po", '翡' to "fei", '翠' to "cui",
        '玛' to "ma", '瑙' to "nao", '珊' to "shan", '瑚' to "hu", '珍' to "zhen", '珠' to "zhu",
        '水' to "shui", '晶' to "jing", '钻' to "zuan", '石' to "shi", '皇' to "huang", '冠' to "guan",
        '城' to "cheng", '堡' to "bao", '童' to "tong", '话' to "hua", '公' to "gong", '主' to "zhu",
        '王' to "wang", '子' to "zi", '骑' to "qi", '騎' to "qi", '士' to "shi", '旅' to "lv",
        '行' to "xing", '流' to "liu", '浪' to "lang", '冒' to "mao", '险' to "xian", '險' to "xian",
        '征' to "zheng", '程' to "cheng", '终' to "zhong", '点' to "dian", '起' to "qi", '点' to "dian",
        '归' to "gui", '宿' to "su", '港' to "gang", '湾' to "wan", '避' to "bi", '风' to "feng",
        '浪' to "lang", '帆' to "fan", '桨' to "jiang", '槳' to "jiang", '锚' to "mao", '錨' to "mao",
        '舵' to "duo", '灯' to "deng", '塔' to "ta", '方' to "fang", '向' to "xiang", '指' to "zhi",
        '引' to "yin", '照' to "zhao", '亮' to "liang", '前' to "qian", '路' to "lu", '希' to "xi",
        '望' to "wang", '曙' to "shu", '黎' to "li", '明' to "ming", '破' to "po", '晓' to "xiao",
        '黄' to "huang", '昏' to "hun", '傍' to "bang", '晚' to "wan", '午' to "wu", '夜' to "ye",
        '凌' to "ling", '晨' to "chen", '星' to "xing", '河' to "he", '流' to "liu", '星' to "xing",
        '陨' to "yun", '隕' to "yun", '落' to "luo", '划' to "hua", '劃' to "hua", '过' to "guo",
        '天' to "tian", '际' to "ji", '许' to "xu", '許' to "xu", '下' to "xia", '心' to "xin",
        '愿' to "yuan", '实' to "shi", '现' to "xian", '成' to "cheng", '真' to "zhen", '永' to "yong",
        '远' to "yuan", '不' to "bu", '变' to "bian", '相' to "xiang", '守' to "shou", '到' to "dao",
        '老' to "lao", '白' to "bai", '首' to "shou", '偕' to "xie", '老' to "lao",
    )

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
