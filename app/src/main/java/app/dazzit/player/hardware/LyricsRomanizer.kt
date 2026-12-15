package app.dazzit.player.hardware

import android.os.Build

enum class LyricsScript {
    JAPANESE,
    CHINESE,
    KOREAN,
    OTHER,
}

/**
 * Pure offline multi-script lyrics romanizer for Japanese (Kana Hepburn + clean-room Japanese
 * Kanji/compound reading dictionary), Korean (Hangul Revised Romanization), Chinese (ICU Any-Latin),
 * Cyrillic, and Greek.
 *
 * Crucially distinguishes Japanese from Chinese at both the song and line level so pure-Kanji
 * lines inside a Japanese song are never sent to Mandarin Pinyin ICU.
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
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                isHangulSyllable(ch) -> {
                    val run = romanizeHangulRun(text, i)
                    sb.append(run.second)
                    i += run.first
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
                isCjkIdeograph(ch) || ch == '々' || ch == 'ヶ' -> {
                    if (script == LyricsScript.JAPANESE) {
                        val consumed = consumeJapaneseKanjiOrCompound(text, i, sb)
                        i += consumed
                    } else {
                        val start = i
                        while (i < text.length && isCjkIdeograph(text[i])) i++
                        val run = text.substring(start, i)
                        val translit = transliterateChineseWithIcu(run)
                        if (!translit.isNullOrBlank()) {
                            appendSpacedToken(sb, translit.trim())
                        } else {
                            sb.append(run)
                        }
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
                        appendSpacedToken(sb, translit.trim())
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

    private fun appendSpacedToken(sb: StringBuilder, token: String) {
        if (token.isEmpty()) return
        if (sb.isNotEmpty() && sb.last().isLetterOrDigit() && token.first().isLetterOrDigit()) {
            sb.append(' ')
        }
        sb.append(token)
    }

    private fun consumeJapaneseKanjiOrCompound(text: String, idx: Int, out: StringBuilder): Int {
        // Handle Japanese iteration mark 々 by repeating last word if possible
        if (text[idx] == '々') {
            return 1
        }
        if (text[idx] == 'ヶ') {
            appendSpacedToken(out, "ga")
            return 1
        }
        // Longest-match Japanese compounds & kanji+okurigana phrases (length 5 down to 2)
        val maxLen = minOf(5, text.length - idx)
        for (len in maxLen downTo 2) {
            val sub = text.substring(idx, idx + len)
            JA_PHRASE_READINGS[sub]?.let { reading ->
                appendSpacedToken(out, reading)
                return len
            }
        }
        val ch = text[idx]
        // Single Kanji followed by Kana -> choose Kunyomi stem when appropriate, else general reading
        val nextChar = text.getOrNull(idx + 1)
        val nextIsHiragana = nextChar != null && isHiragana(nextChar)
        val reading = if (nextIsHiragana) {
            JA_KUN_STEMS[ch] ?: JA_SINGLE_KANJI[ch]
        } else {
            JA_SINGLE_KANJI[ch] ?: JA_KUN_STEMS[ch]
        }
        if (reading != null) {
            appendSpacedToken(out, reading)
        } else {
            // Never fall back to Mandarin Pinyin for Japanese! Keep unknown rare Kanji cleanly.
            out.append(ch)
        }
        return 1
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
        '间', '声', '乐', '头', '脸', '只', '从', '后', '边', '错', '难', '离',
    )

    private val JAPANESE_SHINJITAI_CUES = setOf(
        '気', '駅', '広', '桜', '恋', '楽', '声', '国', '学', '変', '伝', '転', '昼',
        '竜', '剣', '黒', '渋', '払', '抜', '戻', '届', '涙', '夢', '愛', '風', '飛',
        '青', '紅', '緑', '銀', '長', '門', '問', '聴', '見', '親', '灯', '雲', '電',
        '車', '書', '写', '画', '発', '開', '関', '無', '時', '間', '頭', '顔', '残',
        '壊', '抱', '繋', '辿', '呟', '嘘', '瞳', '絆', '煌', '儚',
    )

    private val JA_PHRASE_READINGS = mapOf(
        "愛してる" to "aishiteru",
        "愛してるよ" to "aishiteru yo",
        "大好き" to "daisuki",
        "大丈夫" to "daijoubu",
        "世界" to "sekai",
        "未来" to "mirai",
        "明日" to "ashita",
        "昨日" to "kinou",
        "今日" to "kyou",
        "今夜" to "konya",
        "永遠" to "eien",
        "記憶" to "kioku",
        "瞬間" to "shunkan",
        "約束" to "yakusoku",
        "奇跡" to "kiseki",
        "運命" to "unmei",
        "希望" to "kibou",
        "笑顔" to "egao",
        "言葉" to "kotoba",
        "夜空" to "yozora",
        "星空" to "hoshizora",
        "青空" to "aozora",
        "太陽" to "taiyou",
        "季節" to "kisetsu",
        "時間" to "jikan",
        "青春" to "seishun",
        "卒業" to "sotsugyou",
        "最初" to "saisho",
        "最後" to "saigo",
        "一人" to "hitori",
        "ひとり" to "hitori",
        "二人" to "futari",
        "全部" to "zenbu",
        "本当" to "hontou",
        "絶対" to "zettai",
        "綺麗" to "kirei",
        "孤独" to "kodoku",
        "自由" to "jiyuu",
        "勇気" to "yuuki",
        "真実" to "shinjitsu",
        "天使" to "tenshi",
        "悪魔" to "akuma",
        "恋して" to "koishite",
        "恋をして" to "koi o shite",
        "恋心" to "koigokoro",
        "涙が" to "namida ga",
        "夢の中" to "yume no naka",
        "心の中" to "kokoro no naka",
        "東京" to "toukyou",
        "渋谷" to "shibuya",
        "新宿" to "shinjuku",
        "京都" to "kyouto",
        "大阪" to "oosaka",
        "日本" to "nihon",
        "天気" to "tenki",
        "元気" to "genki",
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
        "宇宙" to "uchuu",
        "地球" to "chikyuu",
        "銀河" to "ginga",
        "流星" to "ryuusei",
        "花火" to "hanabi",
        "花びら" to "hanabira",
        "夕暮れ" to "yuugure",
        "夜明け" to "yoake",
        "朝日" to "asahi",
        "木漏れ日" to "komorebi",
        "思い出" to "omoide",
        "想いで" to "omoide",
        "想い" to "omoi",
        "笑顔で" to "egao de",
        "幸せ" to "shiawase",
        "悲しみ" to "kanashimi",
        "優しさ" to "yasashisa",
        "強さ" to "tsuyosa",
        "儚い" to "hakanai",
        "切ない" to "setsunai",
        "眩しい" to "mabushii",
        "懐かしい" to "natsukashii",
        "美しい" to "utsukushii",
        "新しい" to "atarashii",
        "優しい" to "yasashii",
        "悲しい" to "kanashii",
        "寂しい" to "sabishii",
        "嬉しい" to "ureshii",
        "愛しい" to "itoshii",
        "恋しい" to "koishii",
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
        "永遠に" to "eien ni",
        "一緒に" to "issho ni",
        "ずっと" to "zutto",
        "名前" to "namae",
        "手紙" to "tegami",
        "写真" to "shashin",
        "時計" to "tokei",
        "電車" to "densha",
        "飛行機" to "hikouki",
        "新幹線" to "shinkansen",
        "信号" to "shingou",
        "交差点" to "kousaten",
        "商店街" to "shoutengai",
        "公園" to "kouen",
        "学校" to "gakkou",
        "教室" to "kyoushitsu",
        "屋上" to "okujou",
        "夏休み" to "natsuyasumi",
        "誕生日" to "tanjoubi",
        "貴方" to "anata",
        "彼女" to "kanojo",
        "部屋" to "heya",
        "透明" to "toumei",
        "答え" to "kotae",
        "間違" to "machigai",
        "薔薇" to "bara",
    )

    private val JA_KUN_STEMS = mapOf(
        '愛' to "ai", '恋' to "koi", '見' to "mi", '聞' to "ki", '言' to "i", '思' to "omo",
        '想' to "omo", '知' to "shi", '笑' to "wara", '泣' to "na", '歌' to "uta", '走' to "hashi",
        '歩' to "aru", '待' to "ma", '忘' to "wasu", '信' to "shin", '守' to "mamo", '輝' to "kagaya",
        '届' to "todo", '抱' to "da", '消' to "ki", '生' to "i", '死' to "shi", '飛' to "to",
        '落' to "o", '開' to "a", '閉' to "to", '変' to "ka", '始' to "haji", '終' to "o",
        '続' to "tsuzu", '願' to "nega", '祈' to "ino", '触' to "fu", '感' to "kan", '行' to "i",
        '来' to "ki", '帰' to "kae", '出' to "de", '入' to "hai", '立' to "ta", '座' to "suwa",
        '眠' to "nemu", '起' to "o", '覚' to "sa", '迷' to "mayo", '探' to "saga", '捜' to "saga",
        '見' to "mi", '呼' to "yo", '叫' to "sake", '囁' to "sasaya", '響' to "hibi", '鳴' to "na",
        '流' to "naga", '揺' to "yu", '震' to "furu", '濡' to "nu", '乾' to "kawa", '凍' to "koo",
        '溶' to "to", '燃' to "mo", '照' to "te", '隠' to "kaku", '映' to "utsu", '写' to "utsu",
        '描' to "ega", '書' to "ka", '読' to "yo", '選' to "era", '決' to "ki", '壊' to "kowa",
        '繋' to "tsuna", '結' to "musu", '離' to "hana", '追' to "o", '逃' to "ni", '飛' to "to",
        '舞' to "ma", '踊' to "odo", '跳' to "ha", '泳' to "oyo", '沈' to "shizu", '浮' to "u",
        '強' to "tsuyo", '弱' to "yowa", '高' to "taka", '低' to "hiku", '遠' to "too", '近' to "chika",
        '深' to "fuka", '浅' to "asa", '長' to "naga", '短' to "mijika", '早' to "haya", '遅' to "oso",
        '明' to "aka", '暗' to "kura", '熱' to "atsu", '冷' to "tsume", '暖' to "atata", '寒' to "samu",
        '痛' to "ita", '甘' to "ama", '苦' to "kuru", '辛' to "tsura", '優' to "yasa", '悲' to "kana",
        '寂' to "sabi", '嬉' to "ure", '楽' to "tano", '美' to "utsuku", '新' to "atara", '古' to "furu",
        '白' to "shiro", '黒' to "kuro", '赤' to "aka", '青' to "ao", '紅' to "kurenai", '蒼' to "ao",
        '碧' to "midori", '緑' to "midori", '紫' to "murasaki", '黄' to "ki", '銀' to "gin", '金' to "kin",
        '透' to "su", '澄' to "su", '光' to "hika", '輝' to "kagaya", '煌' to "kirame", '儚' to "hakana",
    )

    private val JA_SINGLE_KANJI = mapOf(
        '私' to "watashi", '僕' to "boku", '俺' to "ore", '君' to "kimi",
        '彼' to "kare", '誰' to "dare", '何' to "nani", '人' to "hito",
        '男' to "otoko", '女' to "onna", '子' to "ko", '友' to "tomo", '親' to "oya",
        '愛' to "ai", '恋' to "koi", '心' to "kokoro", '魂' to "tamashii", '命' to "inochi",
        '夢' to "yume", '涙' to "namida", '笑' to "emi", '顔' to "kao", '瞳' to "hitomi",
        '目' to "me", '耳' to "mimi", '口' to "kuchi", '唇' to "kuchibiru", '手' to "te",
        '指' to "yubi", '腕' to "ude", '肩' to "kata", '胸' to "mune", '背' to "se",
        '足' to "ashi", '髪' to "kami", '頬' to "hoho", '肌' to "hada", '血' to "chi",
        '声' to "koe", '音' to "oto", '歌' to "uta", '詩' to "uta", '詞' to "kotoba",
        '言' to "koto", '話' to "hanashi", '嘘' to "uso", '傷' to "kizu", '痛' to "itami",
        '罪' to "tsumi", '罰' to "batsu", '神' to "kami", '祈' to "inori", '願' to "negai",
        '絆' to "kizuna", '縁' to "en", '力' to "chikara", '熱' to "netsu", '嘘' to "uso",
        '空' to "sora", '天' to "ten", '雲' to "kumo", '星' to "hoshi", '月' to "tsuki",
        '陽' to "hi", '日' to "hi", '光' to "hikari", '影' to "kage", '闇' to "yami",
        '夜' to "yoru", '朝' to "asa", '昼' to "hiru", '夕' to "yuu", '今' to "ima",
        '春' to "haru", '夏' to "natsu", '秋' to "aki", '冬' to "fuyu", '風' to "kaze",
        '雨' to "ame", '雪' to "yuki", '霜' to "shimo", '霧' to "kiri", '嵐' to "arashi",
        '雷' to "kaminari", '虹' to "niji", '炎' to "honoo", '火' to "hi", '水' to "mizu",
        '氷' to "koori", '海' to "umi", '波' to "nami", '川' to "kawa", '湖' to "mizuumi",
        '山' to "yama", '森' to "mori", '林' to "hayashi", '木' to "ki", '花' to "hana",
        '桜' to "sakura", '草' to "kusa", '葉' to "ha", '鳥' to "tori",
        '翼' to "tsubasa", '羽' to "hane", '蝶' to "chou", '猫' to "neko", '犬' to "inu",
        '龍' to "ryuu", '竜' to "ryuu", '狼' to "ookami", '狐' to "kitsune", '魚' to "sakana",
        '道' to "michi", '街' to "machi", '町' to "machi", '都' to "miyako", '国' to "kuni",
        '家' to "ie", '窓' to "mado", '扉' to "tobira", '鍵' to "kagi",
        '橋' to "hashi", '駅' to "eki", '船' to "fune", '車' to "kuruma", '傘' to "kasa",
        '鏡' to "kagami", '鐘' to "kane", '剣' to "tsurugi", '盾' to "tate", '矢' to "ya",
        '色' to "iro", '白' to "shiro", '黒' to "kuro", '赤' to "aka", '青' to "ao",
        '蒼' to "ao", '紅' to "kurenai", '緑' to "midori", '紫' to "murasaki", '銀' to "gin",
        '金' to "kin", '灰' to "hai",
        '一' to "ichi", '二' to "ni", '三' to "san", '四' to "yon", '五' to "go",
        '六' to "roku", '七' to "nana", '八' to "hachi", '九' to "kyuu", '十' to "juu",
        '百' to "hyaku", '千' to "sen", '万' to "man", '零' to "zero", '無' to "mu",
        '上' to "ue", '下' to "shita", '中' to "naka", '外' to "soto", '前' to "mae",
        '後' to "ato", '右' to "migi", '左' to "hidari", '東' to "higashi", '西' to "nishi",
        '南' to "minami", '北' to "kita", '間' to "aida", '奥' to "oku", '隣' to "tonari",
        '時' to "toki", '秒' to "byou", '分' to "fun", '年' to "toshi", '歳' to "toshi",
        '気' to "ki", '生' to "sei", '死' to "shi", '終' to "owari", '始' to "hajimari",
        '世' to "yo", '界' to "kai", '場' to "ba", '所' to "tokoro", '先' to "saki",
        '方' to "hou", '物' to "mono", '事' to "koto", '形' to "katachi", '姿' to "sugata",
        '印' to "shirushi", '証' to "akashi", '謎' to "nazo", '答' to "kotae",
        '正' to "tada", '悪' to "aku", '善' to "zen", '毒' to "doku",
        '薬' to "kusuri", '酒' to "sake", '味' to "aji", '香' to "kaori", '匂' to "nioi",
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
