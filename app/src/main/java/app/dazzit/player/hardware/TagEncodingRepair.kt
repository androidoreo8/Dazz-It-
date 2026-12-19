package app.dazzit.player.hardware

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

data class TagRepairOutcome(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val wasRepaired: Boolean,
    val needsTagFix: Boolean,
)

/**
 * Detects garbled Japanese audio metadata (e.g., Shift-JIS / CP932 or EUC-JP bytes mistakenly
 * decoded as ISO-8859-1 or Windows-1252 by ID3v1/ID3v2.3 tag readers) and re-decodes them when
 * doing so yields valid Japanese text. Flags tracks whose tags remain garbled or missing so the
 * UI can prompt "Fix tags" and skip online lyrics lookup.
 */
object TagEncodingRepair {

    private val CP1252_EXTRA_BYTES: Map<Char, Byte> = mapOf(
        '\u20AC' to 0x80.toByte(),
        '\u201A' to 0x82.toByte(),
        '\u0192' to 0x83.toByte(),
        '\u201E' to 0x84.toByte(),
        '\u2026' to 0x85.toByte(),
        '\u2020' to 0x86.toByte(),
        '\u2021' to 0x87.toByte(),
        '\u02C6' to 0x88.toByte(),
        '\u2030' to 0x89.toByte(),
        '\u0160' to 0x8A.toByte(),
        '\u2039' to 0x8B.toByte(),
        '\u0152' to 0x8C.toByte(),
        '\u017D' to 0x8E.toByte(),
        '\u2018' to 0x91.toByte(),
        '\u2019' to 0x92.toByte(),
        '\u201C' to 0x93.toByte(),
        '\u201D' to 0x94.toByte(),
        '\u2022' to 0x95.toByte(),
        '\u2013' to 0x96.toByte(),
        '\u2014' to 0x97.toByte(),
        '\u02DC' to 0x98.toByte(),
        '\u2122' to 0x99.toByte(),
        '\u0161' to 0x9A.toByte(),
        '\u203A' to 0x9B.toByte(),
        '\u0153' to 0x9C.toByte(),
        '\u017E' to 0x9E.toByte(),
        '\u0178' to 0x9F.toByte(),
    )

    private val CANDIDATE_CHARSETS: List<Charset> = listOfNotNull(
        runCatching { Charset.forName("MS932") }.getOrNull(),
        runCatching { Charset.forName("Shift_JIS") }.getOrNull(),
        runCatching { Charset.forName("EUC-JP") }.getOrNull(),
    ).distinctBy { it.name() }

    /**
     * Attempts to repair a single garbled tag string.
     * Returns `Pair(repairedText, wasRepaired)`.
     */
    fun tryRepairField(raw: String): Pair<String, Boolean> {
        if (raw.isBlank()) return raw to false
        // Already contains genuine Japanese script without replacement/mojibake markers
        if (containsValidJapanese(raw) && !looksLikeMojibake(raw)) {
            return raw to false
        }
        if (!looksLikeMojibake(raw)) {
            return raw to false
        }

        val rawBytes = extractSingleByteSequence(raw) ?: return raw to false
        var bestCandidate: String? = null
        var bestScore = 0

        for (charset in CANDIDATE_CHARSETS) {
            val decoded = strictDecode(rawBytes, charset) ?: continue
            val score = scoreJapaneseCandidate(decoded)
            if (score > bestScore) {
                bestScore = score
                bestCandidate = decoded
            }
        }

        return if (bestCandidate != null && bestScore >= 4) {
            bestCandidate.trim() to true
        } else {
            raw to false
        }
    }

    /**
     * Repairs title/artist/album/albumArtist tags during library scanning and determines whether
     * the resulting metadata still requires manual "Fix tags" intervention.
     */
    fun repairTrackTags(
        title: String,
        artist: String,
        album: String,
        albumArtist: String = "",
    ): TagRepairOutcome {
        val (fixedTitle, titleRepaired) = tryRepairField(title)
        val (fixedArtist, artistRepaired) = tryRepairField(artist)
        val (fixedAlbum, albumRepaired) = tryRepairField(album)
        val (fixedAlbumArtist, albumArtistRepaired) = tryRepairField(albumArtist)

        val anyRepaired = titleRepaired || artistRepaired || albumRepaired || albumArtistRepaired
        val stillGarbled = looksUnrepairedOrCorrupt(fixedTitle) ||
            looksUnrepairedOrCorrupt(fixedArtist) ||
            looksUnrepairedOrCorrupt(fixedAlbum)
        val missingCritical = isMissingTagValue(fixedTitle) || isMissingTagValue(fixedArtist)

        return TagRepairOutcome(
            title = fixedTitle,
            artist = fixedArtist,
            album = fixedAlbum,
            albumArtist = fixedAlbumArtist,
            wasRepaired = anyRepaired,
            needsTagFix = stillGarbled || missingCritical,
        )
    }

    fun isMissingTagValue(raw: String?): Boolean {
        val norm = raw?.trim()?.lowercase(Locale.US).orEmpty()
        return norm.isEmpty() ||
            norm == "unknown" ||
            norm == "unknown artist" ||
            norm == "<unknown>" ||
            norm == "untitled" ||
            norm == "local track"
    }

    fun looksLikeMojibake(raw: String): Boolean {
        if (raw.isBlank()) return false
        var highSingleByteCount = 0
        var c1ControlOrReplacement = 0
        var halfWidthKanaCount = 0
        for (ch in raw) {
            val code = ch.code
            when {
                ch == '\uFFFD' || code in 0x0080..0x009F -> c1ControlOrReplacement++
                code in 0x00A1..0x00FF -> highSingleByteCount++
                ch in CP1252_EXTRA_BYTES -> highSingleByteCount++
                code in 0xFF61..0xFF9F -> halfWidthKanaCount++
            }
        }
        if (c1ControlOrReplacement > 0) return true
        // Common Latin-1 mis-decoded Shift-JIS/EUC-JP exhibits runs of 0x80..0xFF chars
        // (e.g., "ƒ\u0081", "‰\u00b9", "‚\u00a0", "¤¢¤¤", "Ã©")
        if (highSingleByteCount >= 2 && !looksLikeNormalEuropeanText(raw)) return true
        if (halfWidthKanaCount >= 3 && highSingleByteCount >= 1) return true
        return false
    }

    private fun looksUnrepairedOrCorrupt(raw: String): Boolean {
        if (raw.isBlank()) return false
        if ('\uFFFD' in raw) return true
        if (raw.any { it.code in 0x0080..0x009F }) return true
        return looksLikeMojibake(raw) && !containsValidJapanese(raw)
    }

    private fun looksLikeNormalEuropeanText(raw: String): Boolean {
        // Normal accented European words have mostly ASCII letters with occasional diacritics (é, ü, ñ, ç, etc.)
        // and NO C1 controls, NO CP1252 punctuation mojibake characters like ƒ, ‰, ‚, ‹, ›, Œ, Ž mixed with letters.
        var asciiLetters = 0
        var suspiciousSymbols = 0
        var highBytes = 0
        for (ch in raw) {
            when {
                ch in 'a'..'z' || ch in 'A'..'Z' -> asciiLetters++
                ch in CP1252_EXTRA_BYTES || ch.code in 0x00A0..0x00BF || ch == '\u00D7' || ch == '\u00F7' -> {
                    suspiciousSymbols++
                    highBytes++
                }
                ch.code in 0x00C0..0x00FF -> highBytes++
            }
        }
        if (suspiciousSymbols >= 2) return false
        if (highBytes >= 4 && asciiLetters == 0) return false
        return asciiLetters >= highBytes * 2
    }

    private fun extractSingleByteSequence(raw: String): ByteArray? {
        val out = ByteArray(raw.length)
        for (i in raw.indices) {
            val ch = raw[i]
            val code = ch.code
            out[i] = when {
                code in 0x00..0xFF -> code.toByte()
                ch in CP1252_EXTRA_BYTES -> CP1252_EXTRA_BYTES.getValue(ch)
                else -> return null
            }
        }
        return out
    }

    private fun strictDecode(bytes: ByteArray, charset: Charset): String? {
        return try {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val cb: CharBuffer = decoder.decode(ByteBuffer.wrap(bytes))
            cb.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun containsValidJapanese(text: String): Boolean {
        for (ch in text) {
            if (isHiragana(ch) || isKatakana(ch) || isCjkIdeograph(ch)) return true
        }
        return false
    }

    private fun scoreJapaneseCandidate(text: String): Int {
        if (text.isBlank()) return -100
        var score = 0
        for (ch in text) {
            val code = ch.code
            when {
                ch == '\uFFFD' || code < 0x20 || code in 0x7F..0x9F -> return -100
                isHiragana(ch) -> score += 5
                isKatakana(ch) -> score += 5
                isCjkIdeograph(ch) -> score += 4
                ch in '0'..'9' || ch in 'a'..'z' || ch in 'A'..'Z' || ch == ' ' -> score += 1
                ch in "・、。〜～！？「」『』【】（）()-_/.&'\"!?" -> score += 2
                // Rare half-width or obscure symbols penalize false positives
                code in 0xFF61..0xFF9F -> score -= 2
                else -> score -= 3
            }
        }
        return score
    }

    private fun isHiragana(ch: Char): Boolean = ch in '\u3040'..'\u309F'
    private fun isKatakana(ch: Char): Boolean = ch in '\u30A0'..'\u30FF'
    private fun isCjkIdeograph(ch: Char): Boolean = ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF'
}
