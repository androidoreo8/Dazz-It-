package app.dazzit.player.hardware

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Base64
import app.dazzit.player.data.BuiltInLyricProviders
import app.dazzit.player.data.CustomLyricProvider
import app.dazzit.player.data.LyricsProvidersConfig
import app.dazzit.player.ui.LibraryTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.abs
import kotlin.math.roundToInt
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.text.Normalizer
import java.util.Locale

data class LyricWord(
    val timeMs: Long,
    val endMs: Long?,
    val text: String,
)

data class LyricLine(
    val timeMs: Long?,
    val text: String,
    val endMs: Long? = null,
    val words: List<LyricWord> = emptyList(),
    val wordsEstimated: Boolean = false,
    val wordConfidence: Float? = null,
    val timingConfidence: Float? = null,
    val singerId: String? = null,
    val backingVocal: Boolean = false,
)

@Serializable
data class LyricsMatchExplanation(
    val provider: String,
    val matchedTitle: String,
    val matchedArtist: String,
    val matchedAlbum: String = "",
    val matchedDurationMs: Long? = null,
    val score: Float = 1f,
) {
    fun formatSummary(): String {
        val dur = matchedDurationMs?.takeIf { it > 0L }?.let { ms ->
            val totalSec = ms / 1000L
            String.format(Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
        }
        val pct = (score.coerceIn(0f, 1f) * 100f).roundToInt()
        return buildString {
            append(provider)
            if (matchedTitle.isNotBlank()) {
                append(", ")
                append(matchedTitle)
            }
            if (matchedArtist.isNotBlank()) {
                append(" — ")
                append(matchedArtist)
            }
            if (matchedAlbum.isNotBlank()) {
                append(" (")
                append(matchedAlbum)
                append(")")
            }
            if (dur != null) {
                append(", ")
                append(dur)
            }
            append(", ")
            append(pct)
            append("%")
        }
    }
}

data class TrackLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val sourceLabel: String,
    val isWordSynced: Boolean = false,
    val matchExplanation: LyricsMatchExplanation? = null,
    // Display refinements never replace the source for saving or future analysis.
    val originalTiming: TrackLyrics? = null,
    val alternatives: List<TrackLyrics> = emptyList(),
    val online: Boolean = false,
    /** The song's own lyrics, when better timed ones found online are shown in their place. */
    val insteadOf: TrackLyrics? = null,
    val customFile: Boolean = false,
    /** Original timing remains the analysis input even when another match wins. */
    val selectedAlternative: TrackLyrics? = null,
) {
    val displayedSource: TrackLyrics get() = selectedAlternative ?: originalTiming ?: this
    val saved: Boolean get() = !online && sourceLabel != "Auto-Lyrics"
}

data class ResolvedLyricsPayload(
    val parsed: TrackLyrics,
    val rawText: String,
)

@Serializable
private data class CachedLyricsEntry(
    val rawText: String,
    val sourceLabel: String,
    val tier: Int,
    val matchExplanation: LyricsMatchExplanation? = null,
    /** When word timing was last looked for, so a song without it is not searched on every play. */
    val wordCheckedAtMs: Long = 0L,
)

object LyricsResolver {

    private val TIMESTAMP_REGEX = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    private val WORD_TAG_REGEX = Regex("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>")
    private val META_TAG_REGEX = Regex("^\\[(ti|ar|al|au|by|re|ve|length|tool|la):.*]$", RegexOption.IGNORE_CASE)
    private val OFFSET_REGEX = Regex("^\\[offset:\\s*([+-]?\\d+)\\s*]$", RegexOption.IGNORE_CASE)
    private val SRT_ARROW_REGEX = Regex("^\\s*(\\d{1,2}:)?(\\d{2}):(\\d{2})[,.](\\d{1,3})\\s*-->\\s*(\\d{1,2}:)?(\\d{2}):(\\d{2})[,.](\\d{1,3}).*", RegexOption.MULTILINE)
    private val TTML_P_REGEX = Regex("<p\\b([^>]*)>(.*?)</p>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val XML_TAG_REGEX = Regex("<[^>]+>")
    private val YRC_LINE_REGEX = Regex("^\\[(\\d+),(\\d+)](.+)$")
    private val YRC_WORD_REGEX = Regex("\\((\\d+),(\\d+),\\d+\\)((?:(?!\\(\\d+,\\d+,\\d+\\)).)*)")
    private val TTML_PIECE_REGEX = Regex("<!--.*?-->|<(/?)([\\w:.-]+)([^>]*)>|([^<]+)", RegexOption.DOT_MATCHES_ALL)
    private val TTML_ROLE_REGEX = Regex("role=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)

    private val RelaxedJson = Json { ignoreUnknownKeys = true }

    private const val TIER_WORD_SYNCED = 3
    private const val TIER_LINE_SYNCED = 2
    private const val TIER_PLAIN = 1

    private const val WORD_RECHECK_MS = 7L * 24 * 60 * 60 * 1000
    private const val MAX_WORD_OFFSET_MS = 1_200L

    private const val SAVED_HEADER = "[re:Dazz It!]\n[by:"

    internal fun savedLrc(lyrics: TrackLyrics, offsetMs: Int): String {
        val source = lyrics.displayedSource
        val label = source.sourceLabel.replace(Regex("[\\r\\n]+"), " ")
        return "$SAVED_HEADER$label]\n[offset:$offsetMs]\n" + formatTrackLyricsAsLrc(source)
    }

    fun parseLyricsText(rawText: String, sourceLabel: String): TrackLyrics? {
        val cleaned = rawText.replace("\r\n", "\n").replace('\r', '\n').trim('\uFEFF', '\u0000', ' ', '\n')
        if (cleaned.isBlank()) return null
        // Our sync controls already persist and apply both offsets. The LRC tag is for other readers.
        if (cleaned.startsWith(SAVED_HEADER)) {
            val label = cleaned.substringAfter(SAVED_HEADER).substringBefore('\n').removeSuffix("]")
            val body = cleaned.substringAfter('\n').substringAfter('\n')
            if (OFFSET_REGEX.matches(body.substringBefore('\n')) && '\n' in body) {
                return parseBody(body.substringAfter('\n'), label.ifBlank { sourceLabel })
            }
        }

        return parseBody(cleaned, sourceLabel)
    }

    private fun parseBody(cleaned: String, sourceLabel: String): TrackLyrics? {
        // 1. NetEase YRC word-synced format
        parseNetEaseYrc(cleaned, sourceLabel)?.let { return it }

        // 2. TTML XML format
        if (cleaned.contains("<tt", ignoreCase = true) || cleaned.contains("<p ", ignoreCase = true)) {
            parseTtmlLyrics(cleaned, sourceLabel)?.let { return it }
        }

        // 3. SRT / VTT cue format
        if (SRT_ARROW_REGEX.containsMatchIn(cleaned)) {
            parseSrtOrVttLyrics(cleaned, sourceLabel)?.let { return it }
        }

        // 4. LRC / Enhanced LRC (ELRC) / Plain fallback
        var offsetMs = 0L
        val timedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<LyricLine>()
        var foundWordTags = false

        cleaned.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                if (plainLines.isNotEmpty()) plainLines.add(LyricLine(null, ""))
                return@forEach
            }
            val offsetMatch = OFFSET_REGEX.matchEntire(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }
            if (META_TAG_REGEX.matches(trimmed)) return@forEach

            val matches = TIMESTAMP_REGEX.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val rawBody = TIMESTAMP_REGEX.replace(trimmed, "").trim()
                val baseWords = parseEnhancedWordTags(rawBody, offsetMs)
                if (baseWords.isNotEmpty()) foundWordTags = true
                val plainBody = WORD_TAG_REGEX.replace(rawBody, "").trim()
                matches.forEach { m ->
                    val totalMs = (parseClockMs(m.groupValues[1], m.groupValues[2], m.groupValues[3]) - offsetMs)
                        .coerceAtLeast(0L)
                    val adjustedWords = if (baseWords.isNotEmpty() && matches.size > 1) {
                        val firstAnchor = baseWords.first().timeMs
                        val delta = totalMs - firstAnchor
                        baseWords.map { w ->
                            LyricWord(
                                timeMs = (w.timeMs + delta).coerceAtLeast(0L),
                                endMs = w.endMs?.let { (it + delta).coerceAtLeast(0L) },
                                text = w.text,
                            )
                        }
                    } else {
                        baseWords
                    }
                    timedLines.add(
                        LyricLine(
                            timeMs = totalMs,
                            text = plainBody.ifBlank { "♪" },
                            words = adjustedWords,
                        )
                    )
                }
            } else {
                val cleanPlain = WORD_TAG_REGEX.replace(trimmed, "").trim()
                plainLines.add(LyricLine(timeMs = null, text = cleanPlain))
            }
        }

        return if (timedLines.isNotEmpty()) {
            val sorted = timedLines.sortedBy { it.timeMs ?: 0L }
            val withEndTimes = sorted.mapIndexed { idx, line ->
                val inferredEnd = line.endMs ?: sorted.getOrNull(idx + 1)?.timeMs
                line.copy(endMs = inferredEnd)
            }
            TrackLyrics(
                lines = withEndTimes,
                isSynced = true,
                sourceLabel = sourceLabel,
                isWordSynced = foundWordTags,
            )
        } else {
            val trimmedPlain = plainLines.dropWhile { it.text.isEmpty() }.dropLastWhile { it.text.isEmpty() }
            if (trimmedPlain.isEmpty()) null
            else TrackLyrics(
                lines = trimmedPlain,
                isSynced = false,
                sourceLabel = sourceLabel,
                isWordSynced = false,
            )
        }
    }

    private fun parseEnhancedWordTags(body: String, offsetMs: Long): List<LyricWord> {
        val tags = WORD_TAG_REGEX.findAll(body).toList()
        if (tags.isEmpty()) return emptyList()
        val words = mutableListOf<LyricWord>()
        for (i in tags.indices) {
            val tag = tags[i]
            val start = (parseClockMs(tag.groupValues[1], tag.groupValues[2], tag.groupValues[3]) - offsetMs)
                .coerceAtLeast(0L)
            val endTextIdx = if (i + 1 < tags.size) tags[i + 1].range.first else body.length
            val chunk = body.substring(tag.range.last + 1, endTextIdx)
            val endMs = if (i + 1 < tags.size) {
                (parseClockMs(
                    tags[i + 1].groupValues[1],
                    tags[i + 1].groupValues[2],
                    tags[i + 1].groupValues[3],
                ) - offsetMs).coerceAtLeast(start)
            } else {
                null
            }
            if (chunk.isNotEmpty()) {
                words.add(LyricWord(timeMs = start, endMs = endMs, text = chunk))
            }
        }
        return words
    }

    private fun parseClockMs(minsStr: String, secsStr: String, fracRaw: String): Long {
        val mins = minsStr.toLongOrNull() ?: 0L
        val secs = secsStr.toLongOrNull() ?: 0L
        val fracMs = when (fracRaw.length) {
            0 -> 0L
            1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
            else -> fracRaw.take(3).toLongOrNull() ?: 0L
        }
        return (mins * 60L + secs) * 1000L + fracMs
    }

    private fun parseNetEaseYrc(cleaned: String, sourceLabel: String): TrackLyrics? {
        val lines = mutableListOf<LyricLine>()
        cleaned.lineSequence().forEach { line ->
            val trimmed = line.trim()
            val m = YRC_LINE_REGEX.matchEntire(trimmed) ?: return@forEach
            val lineStart = m.groupValues[1].toLongOrNull() ?: return@forEach
            val lineDur = m.groupValues[2].toLongOrNull() ?: 0L
            val body = m.groupValues[3]
            val wordMatches = YRC_WORD_REGEX.findAll(body).toList()
            if (wordMatches.isEmpty()) return@forEach
            val words = wordMatches.mapNotNull { wm ->
                val ws = wm.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val wd = wm.groupValues[2].toLongOrNull() ?: 0L
                val token = wm.groupValues[3]
                if (token.isEmpty()) null else LyricWord(ws, ws + wd.coerceAtLeast(40L), token)
            }
            val joined = words.joinToString("") { it.text }.trim()
            if (joined.isNotBlank()) {
                lines.add(
                    LyricLine(
                        timeMs = lineStart,
                        endMs = lineStart + lineDur,
                        text = joined,
                        words = words,
                    )
                )
            }
        }
        if (lines.isEmpty()) return null
        return TrackLyrics(
            lines = lines.sortedBy { it.timeMs ?: 0L },
            isSynced = true,
            sourceLabel = sourceLabel,
            isWordSynced = true,
        )
    }

    private fun parseSrtOrVttLyrics(cleaned: String, sourceLabel: String): TrackLyrics? {
        val rawLines = cleaned.lines()
        val parsed = mutableListOf<LyricLine>()
        var i = 0
        while (i < rawLines.size) {
            val line = rawLines[i].trim()
            val m = SRT_ARROW_REGEX.matchEntire(line)
            if (m != null) {
                val startMs = parseSrtClock(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
                val endMs = parseSrtClock(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
                val textParts = mutableListOf<String>()
                i++
                while (i < rawLines.size && rawLines[i].isNotBlank()) {
                    val cleanText = XML_TAG_REGEX.replace(rawLines[i].trim(), "")
                    if (cleanText.isNotBlank()) textParts.add(cleanText)
                    i++
                }
                val combined = textParts.joinToString(" ").trim()
                if (combined.isNotBlank()) {
                    parsed.add(LyricLine(timeMs = startMs, endMs = endMs, text = combined))
                }
            }
            i++
        }
        return if (parsed.isEmpty()) null else TrackLyrics(parsed, isSynced = true, sourceLabel = sourceLabel)
    }

    private fun parseSrtClock(hoursOpt: String, minsStr: String, secsStr: String, msStr: String): Long {
        val hours = hoursOpt.removeSuffix(":").toLongOrNull() ?: 0L
        val mins = minsStr.toLongOrNull() ?: 0L
        val secs = secsStr.toLongOrNull() ?: 0L
        val ms = when (msStr.length) {
            1 -> (msStr.toLongOrNull() ?: 0L) * 100L
            2 -> (msStr.toLongOrNull() ?: 0L) * 10L
            else -> msStr.take(3).toLongOrNull() ?: 0L
        }
        return ((hours * 3600L) + (mins * 60L) + secs) * 1000L + ms
    }

    private fun parseTtmlLyrics(cleaned: String, sourceLabel: String): TrackLyrics? {
        val matches = TTML_P_REGEX.findAll(cleaned).toList()
        if (matches.isEmpty()) return null
        val parsed = mutableListOf<LyricLine>()
        val beginAttrRegex = Regex("begin=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
        val endAttrRegex = Regex("end=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
        val agent = Regex("""(?:^|\s)ttm:agent\s*=\s*["']([\w.-]+)["']""")
        matches.forEach { m ->
            val attrs = m.groupValues[1]
            val beginStr = beginAttrRegex.find(attrs)?.groupValues?.getOrNull(1)
            val endStr = endAttrRegex.find(attrs)?.groupValues?.getOrNull(1)
            val startMs = beginStr?.let { parseTtmlTimestamp(it) }
            val endMs = endStr?.let { parseTtmlTimestamp(it) }
            val timed = ttmlWords(m.groupValues[2]) { attributes, name ->
                (if (name == "begin") beginAttrRegex else endAttrRegex).find(attributes)?.groupValues?.getOrNull(1)?.let(::parseTtmlTimestamp)
            }
            val text = timed.text
            val words = timed.words
            if (text.isNotBlank()) {
                parsed.add(
                    LyricLine(
                        timeMs = startMs ?: words.firstOrNull()?.timeMs, endMs = endMs, text = text, words = words,
                        singerId = agent.find(attrs)?.groupValues?.get(1),
                        backingVocal = TTML_ROLE_REGEX.find(attrs)?.groupValues?.get(1) in setOf("x-bg", "background"),
                    ),
                )
            }
        }
        if (parsed.isEmpty()) return null
        val isSynced = parsed.any { it.timeMs != null }
        return TrackLyrics(
            lines = if (isSynced) parsed.sortedBy { it.timeMs ?: 0L } else parsed,
            isSynced = isSynced,
            sourceLabel = sourceLabel,
            isWordSynced = isSynced && parsed.any { it.words.size > 1 },
        )
    }

    private class TtmlLine(val text: String, val words: List<LyricWord>)

    private class TtmlSpan(val startMs: Long?, val endMs: Long?, val hidden: Boolean)

    /**
     * One lyric line in reading order. Translations and romanized copies inside it are left out.
     * Words the file gives no time for turn the word timing off, so no text goes missing.
     */
    private fun ttmlWords(inner: String, time: (String, String) -> Long?): TtmlLine {
        val open = ArrayDeque<TtmlSpan>()
        val all = StringBuilder()
        val words = mutableListOf<LyricWord>()
        var lead = ""
        var complete = true
        for (piece in TTML_PIECE_REGEX.findAll(inner)) {
            val (closing, tag, attributes, raw) = piece.destructured
            if (tag.isNotEmpty() && closing.isNotEmpty()) {
                open.removeLastOrNull()
                continue
            }
            if (tag.isNotEmpty() && !attributes.endsWith("/")) {
                val outer = open.lastOrNull()
                val role = TTML_ROLE_REGEX.find(attributes)?.groupValues?.get(1)?.lowercase(Locale.ROOT).orEmpty()
                val start = time(attributes, "begin")
                open.addLast(
                    TtmlSpan(
                        startMs = start ?: outer?.startMs,
                        endMs = if (start != null) time(attributes, "end") else outer?.endMs,
                        hidden = outer?.hidden == true || "translation" in role || "roman" in role,
                    ),
                )
                continue
            }
            // A line break is a space. A comment is nothing.
            if (tag.isEmpty() && raw.isEmpty()) continue
            val span = open.lastOrNull()
            if (span?.hidden == true) continue
            val spaced = if (tag.isNotEmpty()) " " else unescapeXml(raw).replace(Regex("\\s+"), " ")
            val text = if (all.isEmpty() || all.endsWith(' ')) spaced.trimStart() else spaced
            if (text.isEmpty()) continue
            all.append(text)
            val start = span?.startMs
            val last = words.lastOrNull()
            when {
                start != null && text.isNotBlank() -> {
                    // Backing vocals can overlap the word before them. The highlight only moves forward.
                    words += LyricWord(maxOf(start, last?.timeMs ?: start), span.endMs, lead + text)
                    lead = ""
                }
                text.any { it.isLetterOrDigit() } -> complete = false
                last != null -> words[words.lastIndex] = last.copy(text = last.text + text)
                else -> lead += text
            }
        }
        return TtmlLine(all.toString().trim(), if (complete) words else emptyList())
    }

    private fun unescapeXml(raw: String): String = raw
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")

    private fun parseTtmlTimestamp(raw: String): Long? {
        val s = raw.trim()
        if (s.endsWith("ms", ignoreCase = true)) {
            return s.dropLast(2).toDoubleOrNull()?.toLong()
        }
        if (s.endsWith("s", ignoreCase = true)) {
            return s.dropLast(1).toDoubleOrNull()?.let { (it * 1000.0).toLong() }
        }
        val parts = s.split(':')
        return when (parts.size) {
            1 -> parts[0].toDoubleOrNull()?.let { (it * 1000.0).toLong() }
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val sec = parts[1].toDoubleOrNull() ?: return null
                (m * 60_000L) + (sec * 1000.0).toLong()
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val sec = parts[2].toDoubleOrNull() ?: return null
                (h * 3_600_000L) + (m * 60_000L) + (sec * 1000.0).toLong()
            }
            else -> null
        }
    }

    fun activeLineIndex(lyrics: TrackLyrics?, positionMs: Long): Int {
        if (lyrics == null || !lyrics.isSynced || lyrics.lines.isEmpty()) return -1
        var active = -1
        for (i in lyrics.lines.indices) {
            val ts = lyrics.lines[i].timeMs ?: continue
            if (ts <= positionMs) {
                active = i
            } else {
                break
            }
        }
        return active
    }

    fun lineProgressFraction(line: LyricLine, nextLineTimeMs: Long?, positionMs: Long): Float {
        val start = line.timeMs ?: return 0f
        val end = line.endMs ?: nextLineTimeMs ?: (start + 3_200L)
        val span = (end - start).coerceAtLeast(350L)
        return ((positionMs - start).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    suspend fun resolveForTrack(
        context: Context,
        track: LibraryTrack,
        lrcUriOverride: Uri? = null,
        onlineEnabled: Boolean = true,
        providers: LyricsProvidersConfig = LyricsProvidersConfig(),
        forceOnlineOnly: Boolean = false,
        keepOwn: Boolean = false,
        alternatives: List<TrackLyrics> = emptyList(),
    ): TrackLyrics? = withContext(Dispatchers.IO) {
        val rejected = RejectedLyrics.load(context, track)
        // The network cache holds only the winner. A runner-up may still be available offline.
        suspend fun bestKnown(): TrackLyrics? {
            val cached = readCachedOnline(context, track)?.first?.copy(online = true)
            if (alternatives.isEmpty()) return cached?.takeIf(rejected::accepts)
            val available = (listOfNotNull(cached) + alternatives)
                .filter { it.online && rejected.accepts(it) }.distinctBy { it.lines }
            val best = available.maxByOrNull(::tierOf) ?: return null
            return best.copy(alternatives = available.filterNot { it === best })
        }
        var autoGeneratedFallback: TrackLyrics? = null
        if (!forceOnlineOnly) {
            if (lrcUriOverride != null) {
                readUriText(context, lrcUriOverride)?.let { raw ->
                    parseLyricsText(raw, "Custom LRC")?.takeIf(rejected::accepts)?.copy(customFile = true)
                }?.let { return@withContext it }
            }

            val uri = track.uri
            var bestLocal: TrackLyrics? = null

            // 1. Local sibling files (.elrc, .lrc, .ttml, .srt, .vtt, .txt)
            //    (Auto-Lyrics fallback files tagged with [by:DazzIt-AutoLyrics-v1] yield to real lyrics.)
            if (uri != null) {
                rejected.findSiblingLrcText(context, uri)?.let { (ext, raw) ->
                    val isAuto = app.dazzit.player.core.SmartLyricSyncCatalog.isAutoGeneratedLrc(raw)
                    if (!isAuto || (
                            app.dazzit.player.core.SmartLyricSyncCatalog.LYRIC_MODELS_AVAILABLE &&
                                !app.dazzit.player.core.SmartLyricSyncCatalog.isNoteOnlyLrc(raw)
                            )
                    ) {
                        parseLyricsText(raw, if (isAuto) "Auto-Lyrics" else ext.uppercase(Locale.US))?.let { parsed ->
                            if (isAuto) {
                                autoGeneratedFallback = parsed
                            } else {
                                bestLocal = parsed
                            }
                        }
                    }
                }

                // 2. Embedded metadata frames (SYLT first, then USLT, TXXX, FLAC/OGG Vorbis, MP4, APEv2, RIFF ID3)
                if (bestLocal?.isWordSynced != true) extractEmbeddedLyrics(context, uri, rejected)?.let { embedded ->
                    bestLocal = betterTimed(bestLocal, embedded)
                }
            }

            // The song's own lyrics show at once. Better timed ones found earlier replace them here;
            // new ones are looked for behind them by [findBetterTimed].
            bestLocal?.let { local ->
                if (keepOwn || local.isWordSynced || track.isReferenceTone || track.needsTagFix ||
                    !onlineEnabled || !providers.anyEnabled()
                ) return@withContext local
                val found = bestKnown()
                return@withContext if (found != null && replaces(local, found)) found.copy(insteadOf = local) else local
            }
            if (track.isReferenceTone || track.needsTagFix || !onlineEnabled || !providers.anyEnabled()) {
                return@withContext autoGeneratedFallback
            }
        }

        if (track.isReferenceTone || track.needsTagFix || !onlineEnabled || !providers.anyEnabled()) {
            return@withContext null
        }

        // 3. Cached online lyrics (only when not forcing a fresh live refresh)
        var bestOnlinePlain = if (forceOnlineOnly) null else bestKnown()
        if (bestOnlinePlain?.isSynced == true) return@withContext bestOnlinePlain

        // 4. Live free online lyrics waterfall honoring enabled providers & strict metadata matching
        val onlineCandidate = fetchBestOnlineLyrics(context, track, providers)
        if (onlineCandidate != null) {
            val parsed = onlineCandidate.parsed
            if (parsed.isSynced) return@withContext parsed.copy(online = true)
            if (bestOnlinePlain == null) bestOnlinePlain = parsed.copy(online = true)
        }

        bestOnlinePlain ?: autoGeneratedFallback
    }

    /** Word timing beats line timing, which beats plain text. On a tie the first one stays. */
    internal fun betterTimed(first: TrackLyrics?, second: TrackLyrics): TrackLyrics =
        if (first == null || tierOf(second) > tierOf(first)) second else first

    /** Timed lyrics must describe the same recording as timed ones they replace. Plain text has nothing to compare. */
    internal fun replaces(current: TrackLyrics, found: TrackLyrics): Boolean =
        tierOf(found) > tierOf(current) && (!current.isSynced || linesAgree(current, found))

    private fun connected(context: Context): Boolean = runCatching {
        context.getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
    }.getOrDefault(true)

    /**
     * Looks for better timing after lyrics are already on screen: any timing for plain text from the song's own files,
     * word timing for line-timed lyrics. Word timing is used only when its lines land where the current ones do.
     */
    suspend fun findBetterTimed(
        context: Context,
        track: LibraryTrack,
        current: TrackLyrics,
        providers: LyricsProvidersConfig,
        force: Boolean = false,
    ): TrackLyrics? = withContext(Dispatchers.IO) {
        if (current.isWordSynced || (current.online && (!current.isSynced || current.matchExplanation == null))) {
            return@withContext null
        }
        if (track.isReferenceTone || track.needsTagFix || !connected(context)) return@withContext null
        val rejected = RejectedLyrics.load(context, track)
        val cacheFile = cacheFileFor(context, track)
        val entry = runCatching {
            RelaxedJson.decodeFromString<CachedLyricsEntry>(cacheFile.readText())
        }.getOrNull()
        val now = System.currentTimeMillis()
        if (!force && entry != null && now - entry.wordCheckedAtMs in 0L until WORD_RECHECK_MS &&
            (rejected.isEmpty || entry.rawText.isBlank() || parseLyricsText(entry.rawText, entry.sourceLabel)?.let(rejected::accepts) == true)
        ) return@withContext null
        fun nothingFound() {
            runCatching {
                val known = runCatching {
                    RelaxedJson.decodeFromString<CachedLyricsEntry>(cacheFile.readText())
                }.getOrNull()
                cacheFile.publishLyrics((known ?: CachedLyricsEntry("", "", 0)).copy(wordCheckedAtMs = now))
            }
        }

        if (!current.isSynced) {
            val found = fetchBestOnlineLyrics(context, track, providers)?.parsed
            if (found?.isSynced == true) return@withContext found.copy(online = true, insteadOf = current)
            ensureActive()
            nothingFound()
            return@withContext null
        }

        val title = cleanTrackMetadata(track.title)
        val artist = cleanTrackMetadata(track.artist)
        val album = cleanTrackMetadata(track.album)
        if (title.isBlank() || isUnknownOrBlankArtist(artist)) return@withContext null
        val durationSec = (track.durationMs / 1000L).toInt().takeIf { it in 1..3600 }
        val normalized = providers.normalized()
        val customById = normalized.customProviders.associateBy { it.id }
        for (providerId in resolveProviderExecutionOrder(normalized)) {
            ensureActive()
            val candidate = when (providerId) {
                BuiltInLyricProviders.NETEASE -> rejected.queryNetEase(title, artist, album, durationSec)
                BuiltInLyricProviders.KARALYR ->
                    rejected.queryLrcLibLike("https://www.karalyr.com", "Karalyr", title, artist, album, durationSec)
                else -> customById[providerId]?.let { rejected.queryCustomProvider(it, title, artist, album, durationSec) }
            } ?: continue
            if (candidate.tier < TIER_WORD_SYNCED || !linesAgree(current, candidate.parsed)) continue
            val known = current.matchExplanation?.score ?: 0f
            if ((candidate.parsed.matchExplanation?.score ?: 0.8f) + 0.04f < known) continue
            writeCachedOnline(
                context, track, candidate.rawText, candidate.parsed.sourceLabel, candidate.tier,
                candidate.parsed.matchExplanation,
            )
            return@withContext candidate.parsed.copy(
                online = true,
                alternatives = listOf(current.copy(alternatives = emptyList(), insteadOf = null)),
                insteadOf = if (current.online) current.insteadOf else current,
            )
        }
        nothingFound()
        null
    }

    /** True when enough of the same lines start at the same moments, so both describe one recording. */
    internal fun linesAgree(reference: TrackLyrics, candidate: TrackLyrics): Boolean {
        fun key(text: String) = text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        val theirs = candidate.lines.mapNotNull { line ->
            val at = line.timeMs ?: return@mapNotNull null
            key(line.text).takeIf { it.isNotEmpty() }?.let { it to at }
        }
        val ours = reference.lines.mapNotNull { line ->
            val at = line.timeMs ?: return@mapNotNull null
            key(line.text).takeIf { it.length >= 3 }?.let { it to at }
        }
        if (ours.isEmpty() || theirs.isEmpty()) return false
        fun same(a: String, b: String): Boolean {
            val short = minOf(a.length, b.length)
            return a == b || (short >= 6 && short * 5 >= maxOf(a.length, b.length) * 3 && (a.startsWith(b) || b.startsWith(a)))
        }
        // In order, each of their lines counted once, so a repeated chorus can't stand in for the verses.
        var next = 0
        var matched = 0
        for ((text, at) in ours) {
            val found = (next until theirs.size).firstOrNull { i ->
                abs(theirs[i].second - at) <= MAX_WORD_OFFSET_MS && same(theirs[i].first, text)
            } ?: continue
            matched++
            next = found + 1
        }
        return matched >= maxOf(minOf(3, ours.size), (ours.size * 2 + 4) / 5)
    }

    suspend fun searchOnlineWithMetadata(
        context: Context,
        track: LibraryTrack,
        titleOverride: String,
        artistOverride: String,
        albumOverride: String,
        providers: LyricsProvidersConfig = LyricsProvidersConfig(),
    ): TrackLyrics? = withContext(Dispatchers.IO) {
        if (track.isReferenceTone || !providers.anyEnabled()) return@withContext null
        val queryTrack = track.copy(
            title = titleOverride.trim().ifBlank { track.title },
            artist = artistOverride.trim(),
            album = albumOverride.trim(),
            needsTagFix = false,
        )
        val candidate = fetchBestOnlineLyrics(context, track, providers, queryTrack) ?: return@withContext null
        candidate.parsed.copy(online = true)
    }

    suspend fun resolveRawAndParsedForTrack(
        context: Context,
        track: LibraryTrack,
        lrcUriOverride: Uri? = null,
        onlineEnabled: Boolean = true,
        providers: LyricsProvidersConfig = LyricsProvidersConfig(),
        forceOnlineOnly: Boolean = false,
    ): ResolvedLyricsPayload? = withContext(Dispatchers.IO) {
        val rejected = RejectedLyrics.load(context, track)
        if (!forceOnlineOnly) {
            if (lrcUriOverride != null) {
                readUriText(context, lrcUriOverride)?.let { raw ->
                    parseLyricsText(raw, "Custom LRC")?.takeIf(rejected::accepts)?.let { parsed ->
                        return@withContext ResolvedLyricsPayload(parsed, formatTrackLyricsAsLrc(parsed, raw))
                    }
                }
            }

            val uri = track.uri
            var bestLocalPlain: ResolvedLyricsPayload? = null

            if (uri != null) {
                rejected.findSiblingLrcText(context, uri)?.let { (ext, raw) ->
                    parseLyricsText(raw, ext.uppercase(Locale.US))?.let { parsed ->
                        val formatted = formatTrackLyricsAsLrc(parsed, raw)
                        if (parsed.isSynced) return@withContext ResolvedLyricsPayload(parsed, formatted)
                        bestLocalPlain = ResolvedLyricsPayload(parsed, formatted)
                    }
                }

                extractEmbeddedLyrics(context, uri, rejected)?.let { embedded ->
                    val formatted = formatTrackLyricsAsLrc(embedded, null)
                    if (embedded.isSynced) return@withContext ResolvedLyricsPayload(embedded, formatted)
                    if (bestLocalPlain == null) bestLocalPlain = ResolvedLyricsPayload(embedded, formatted)
                }
            }

            if (bestLocalPlain != null) {
                return@withContext bestLocalPlain
            }
        }

        if (track.isReferenceTone || track.needsTagFix || track.videoId != null || !onlineEnabled || !providers.anyEnabled()) {
            return@withContext null
        }

        var bestOnlinePlain: ResolvedLyricsPayload? = null
        if (!forceOnlineOnly) {
            readCachedOnline(context, track)?.takeIf { rejected.accepts(it.first) }?.let { (parsed, raw) ->
                val cached = ResolvedLyricsPayload(parsed, formatTrackLyricsAsLrc(parsed, raw))
                if (parsed.isSynced) return@withContext cached
                bestOnlinePlain = cached
            }
        }

        val onlineCandidate = fetchBestOnlineLyrics(context, track, providers)
        if (onlineCandidate != null) {
            val (parsed, rawText) = onlineCandidate
            val formatted = formatTrackLyricsAsLrc(parsed, rawText)
            if (parsed.isSynced) return@withContext ResolvedLyricsPayload(parsed, formatted)
            if (bestOnlinePlain == null) bestOnlinePlain = ResolvedLyricsPayload(parsed, formatted)
        }

        bestOnlinePlain
    }

    fun formatTrackLyricsAsLrc(parsed: TrackLyrics, rawHint: String? = null): String {
        if (parsed.displayedSource !== parsed) return formatTrackLyricsAsLrc(parsed.displayedSource, rawHint)
        if (!rawHint.isNullOrBlank() && TIMESTAMP_REGEX.containsMatchIn(rawHint) && !rawHint.trimStart().startsWith("<")) {
            return rawHint.trim()
        }
        return parsed.lines.joinToString("\n") { line ->
            val t = line.timeMs
            if (t == null) {
                line.text
            } else if (line.words.isNotEmpty() && !line.wordsEstimated) {
                val linePrefix = formatLrcTimestamp(t)
                val wordStr = buildString {
                    // A leading untimed phrase and pauses between words are both legal in enhanced LRC.
                    val timed = line.words.joinToString("") { it.text }
                    if (line.text.endsWith(timed)) append(line.text.removeSuffix(timed))
                    line.words.forEachIndexed { index, word ->
                        append(formatWordTimestamp(word.timeMs)).append(word.text)
                        val end = word.endMs
                        if (end != null && end != line.words.getOrNull(index + 1)?.timeMs) {
                            append(formatWordTimestamp(end))
                        }
                    }
                }
                "$linePrefix$wordStr"
            } else {
                "${formatLrcTimestamp(t)}${line.text}"
            }
        }
    }

    private fun clock(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val mins = (safe / 60_000L).toString().padStart(2, '0')
        val secs = (safe / 1_000L % 60L).toString().padStart(2, '0')
        return "$mins:$secs.${(safe % 1_000L).toString().padStart(3, '0')}"
    }

    private fun formatLrcTimestamp(ms: Long) = "[${clock(ms)}]"
    private fun formatWordTimestamp(ms: Long) = "<${clock(ms)}>"

    private fun tierOf(parsed: TrackLyrics): Int = when {
        parsed.isWordSynced -> TIER_WORD_SYNCED
        parsed.isSynced -> TIER_LINE_SYNCED
        else -> TIER_PLAIN
    }

    private data class OnlineFetchCandidate(
        val parsed: TrackLyrics,
        val rawText: String,
        val tier: Int,
    )

    // Discard before ranking or early return, including within a single provider's result list.
    private fun RejectedLyrics.candidate(parsed: TrackLyrics, raw: String): OnlineFetchCandidate? =
        if (accepts(parsed)) OnlineFetchCandidate(parsed, raw, tierOf(parsed)) else null

    private fun pickBetter(
        current: OnlineFetchCandidate?,
        candidate: OnlineFetchCandidate?,
    ): OnlineFetchCandidate? {
        if (candidate == null) return current
        if (current == null) return candidate
        // Preserve provider order on ties. A weak metadata match shouldn't
        // displace the right recording just because it contains word tags.
        fun rank(item: OnlineFetchCandidate): Float =
            (item.parsed.matchExplanation?.score ?: 0.8f) +
                when (item.tier) {
                    TIER_WORD_SYNCED -> 1.04f
                    TIER_LINE_SYNCED -> 1f
                    else -> 0f
                }
        val (winner, other) = if (rank(candidate) > rank(current)) candidate to current else current to candidate
        if (!other.parsed.isSynced || other.parsed.lines == winner.parsed.lines) return winner
        val alternatives = (winner.parsed.alternatives + other.parsed + other.parsed.alternatives)
            .distinctBy { it.lines }.take(2).map { it.copy(online = true, alternatives = emptyList()) }
        return winner.copy(parsed = winner.parsed.copy(alternatives = alternatives))
    }

    data class MetadataMatchEvaluation(
        val matched: Boolean,
        val titleScore: Float,
        val artistScore: Float,
        val albumScore: Float,
        val combinedScore: Float,
        val albumBridgedScriptDifference: Boolean = false,
    )

    private val CJK_AND_ASCII_PUNCT_REGEX =
        Regex("""[・、。〜～！？「」『』【】（）\(\)\[\]\{\}·•–—\-_'".,:;!?`´’‘“”]+""")

    private val ARTIST_SPLIT_REGEX =
        Regex("""\s*(?:/|,|&|×|、|・|\bfeat\.?\b|\bft\.?\b|\bx\b)\s*""", RegexOption.IGNORE_CASE)

    /**
     * Japanese-aware normalization:
     * 1. Unicode NFKC + lowercase
     * 2. Strip CJK punctuation (・ 、 。 〜 ～ ！ ？ 「」『』【】（）) and ASCII punctuation
     * 3. Fold Katakana (U+30A1..U+30F6) to Hiragana (-0x60)
     * 4. Remove all whitespace
     */
    fun normalizeJapaneseLyricsText(raw: String): String {
        if (raw.isBlank()) return ""
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val stripped = CJK_AND_ASCII_PUNCT_REGEX.replace(nfkc, "")
        val out = StringBuilder(stripped.length)
        for (ch in stripped) {
            if (ch.isWhitespace() || ch == '\u3000') continue
            val folded = if (ch in '\u30A1'..'\u30F6') {
                (ch.code - 0x60).toChar()
            } else {
                ch
            }
            out.append(folded)
        }
        return out.toString()
    }

    /**
     * Character-bigram Dice coefficient: `2 * |bigrams(a) ∩ bigrams(b)| / (|bigrams(a)| + |bigrams(b)|)`
     * using multiset intersection.
     */
    fun bigramDiceSimilarity(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        if (a == b) return 1f
        if (a.length < 2 || b.length < 2) return 0f

        val countsA = HashMap<String, Int>(a.length)
        val totalA = a.length - 1
        for (i in 0 until totalA) {
            val bg = a.substring(i, i + 2)
            countsA[bg] = (countsA[bg] ?: 0) + 1
        }
        var overlap = 0
        val totalB = b.length - 1
        for (i in 0 until totalB) {
            val bg = b.substring(i, i + 2)
            val remain = countsA[bg] ?: 0
            if (remain > 0) {
                overlap++
                countsA[bg] = remain - 1
            }
        }
        return (2f * overlap.toFloat()) / (totalA + totalB).toFloat()
    }

    private fun isUnknownOrBlankArtist(raw: String?): Boolean {
        val norm = Normalizer.normalize(raw.orEmpty(), Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)
        return norm.isEmpty() ||
            norm == "unknown" ||
            norm == "unknown artist" ||
            norm == "<unknown>" ||
            norm == "various artists" ||
            norm == "va"
    }

    private fun isUsableAlbum(raw: String?): Boolean {
        val norm = Normalizer.normalize(raw.orEmpty(), Normalizer.Form.NFKC).trim().lowercase(Locale.ROOT)
        return norm.isNotEmpty() &&
            norm != "unknown" &&
            norm != "unknown album" &&
            norm != "<unknown>" &&
            norm != "local storage"
    }

    private fun containsCjkOrKana(text: String): Boolean = text.any { ch ->
        ch in '\u3040'..'\u30FF' || ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF' || ch in '\uAC00'..'\uD7AF'
    }

    private fun containsLatinLetters(text: String): Boolean = text.any { ch ->
        ch in 'a'..'z' || ch in 'A'..'Z'
    }

    private fun hasScriptDifference(a: String, b: String): Boolean {
        val aNfkc = Normalizer.normalize(a, Normalizer.Form.NFKC)
        val bNfkc = Normalizer.normalize(b, Normalizer.Form.NFKC)
        val aCjk = containsCjkOrKana(aNfkc)
        val bCjk = containsCjkOrKana(bNfkc)
        val aLatin = containsLatinLetters(aNfkc)
        val bLatin = containsLatinLetters(bNfkc)
        return (aCjk && !bCjk && bLatin) || (bCjk && !aCjk && aLatin)
    }

    private fun splitArtistTokens(raw: String): List<String> {
        val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return ARTIST_SPLIT_REGEX.split(nfkc)
            .map { it.trim() }
            .filter { it.isNotBlank() && !isUnknownOrBlankArtist(it) }
            .distinct()
    }

    private fun artistFormsForToken(token: String): List<String> {
        val forms = LinkedHashSet<String>()
        val direct = normalizeJapaneseLyricsText(token)
        if (direct.isNotEmpty()) forms.add(direct)

        val nfkc = Normalizer.normalize(token, Normalizer.Form.NFKC).trim()
        val latinParts = nfkc.lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (latinParts.size == 2) {
            val swapped = normalizeJapaneseLyricsText("${latinParts[1]} ${latinParts[0]}")
            if (swapped.isNotEmpty()) forms.add(swapped)
        }

        if (LyricsRomanizer.needsRomanization(nfkc)) {
            val romanized = runCatching {
                LyricsRomanizer.romanizeSync(nfkc, CjkLanguageContext.JAPANESE)
            }.getOrNull().orEmpty()
            val normRom = normalizeJapaneseLyricsText(romanized)
            if (normRom.isNotEmpty()) forms.add(normRom)
            val romWords = romanized.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
            if (romWords.size >= 2) {
                val givenFirst = normalizeJapaneseLyricsText(romWords.drop(1).joinToString("") + romWords.first())
                if (givenFirst.isNotEmpty()) forms.add(givenFirst)
                val lastFirst = normalizeJapaneseLyricsText(romWords.last() + romWords.dropLast(1).joinToString(""))
                if (lastFirst.isNotEmpty()) forms.add(lastFirst)
            }
        }
        return forms.toList()
    }

    private fun computeTitleScore(expectedTitle: String, candidateTitle: String): Float {
        val expCandidates = linkedSetOf(
            normalizeJapaneseLyricsText(expectedTitle),
            normalizeJapaneseLyricsText(cleanTrackMetadata(expectedTitle)),
        ).filter { it.isNotEmpty() }
        val candCandidates = linkedSetOf(
            normalizeJapaneseLyricsText(candidateTitle),
            normalizeJapaneseLyricsText(cleanTrackMetadata(candidateTitle)),
        ).filter { it.isNotEmpty() }
        if (expCandidates.isEmpty() || candCandidates.isEmpty()) return 0f

        var best = 0f
        for (e in expCandidates) {
            for (c in candCandidates) {
                val score = if (e.length <= 3 || c.length <= 3) {
                    if (e == c) 1f else 0f
                } else {
                    bigramDiceSimilarity(e, c)
                }
                if (score > best) best = score
            }
        }
        return best
    }

    private fun foldJapaneseRomaji(raw: String): String {
        val norm = normalizeJapaneseLyricsText(raw)
        if (norm.isEmpty()) return ""
        return norm
            .replace("tsu", "su")
            .replace("dzu", "su")
            .replace("zu", "su")
            .replace("shi", "si")
            .replace("chi", "ti")
            .replace("ji", "si")
            .replace("fu", "hu")
            .replace("ou", "o")
            .replace("uu", "u")
            .replace('g', 'k')
            .replace('d', 't')
            .replace('z', 's')
            .replace('b', 'p')
    }

    private fun computeArtistScore(expectedArtist: String, candidateArtists: List<String>): Float {
        val expTokens = splitArtistTokens(expectedArtist)
        val candTokens = candidateArtists.flatMap(::splitArtistTokens).distinct()
        if (expTokens.isEmpty() || candTokens.isEmpty()) return 0f

        var best = 0f
        for (eTok in expTokens) {
            val eForms = artistFormsForToken(eTok)
            val eNeedsRom = LyricsRomanizer.needsRomanization(eTok)
            for (cTok in candTokens) {
                val cForms = artistFormsForToken(cTok)
                val cNeedsRom = LyricsRomanizer.needsRomanization(cTok)
                for (ef in eForms) {
                    for (cf in cForms) {
                        val score = if (ef.length <= 2 || cf.length <= 2) {
                            if (ef == cf) 1f else 0f
                        } else {
                            bigramDiceSimilarity(ef, cf)
                        }
                        if (score > best) best = score
                    }
                }
                // Cross-script Japanese Kanji/Kana <-> Romaji comparison: tolerate Kuromoji
                // rendaku/dakuten voicing and Hepburn spelling differences (e.g. yonetsu/yonezu,
                // genshi/kenshi, nakashima/nakajima) without loosening Latin-to-Latin matching.
                if (eNeedsRom != cNeedsRom && best < 0.95f) {
                    val eFolded = eForms.map(::foldJapaneseRomaji).filter { it.length >= 5 }.distinct()
                    val cFolded = cForms.map(::foldJapaneseRomaji).filter { it.length >= 5 }.distinct()
                    for (ef in eFolded) {
                        for (cf in cFolded) {
                            val score = bigramDiceSimilarity(ef, cf)
                            if (score > best) best = score
                        }
                    }
                }
            }
        }
        return best
    }

    // TV-size and full can identify the same song, but cannot share a clock.
    internal fun timingDurationFits(expected: Long, actual: Long?): Boolean =
        expected <= 0 || actual == null || actual <= 0 || abs(expected - actual) <= 3_500L

    private val versionWords = Regex(
        """\b(live|remix|acoustic|instrumental|karaoke|slowed|sped[\s-]*up|nightcore|demo|radio[\s-]*edit|extended|unplugged)\b""",
        RegexOption.IGNORE_CASE,
    )

    private fun versions(title: String) = versionWords.findAll(title)
        .map { it.value.lowercase(Locale.ROOT).filter(Char::isLetter) }.toSet()

    fun evaluateMetadataMatch(
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int?,
        candidateTitle: String?,
        candidateArtist: String?,
        candidateDurationSec: Int?,
        expectedAlbum: String = "",
        candidateAlbum: String? = null,
        candidateTitleAliases: List<String> = emptyList(),
        candidateArtistAliases: List<String> = emptyList(),
    ): MetadataMatchEvaluation {
        // Rule 5: Never accept any candidate when artist tag (query or candidate) is blank or Unknown.
        if (isUnknownOrBlankArtist(expectedArtist)) {
            return MetadataMatchEvaluation(false, 0f, 0f, 0f, 0f)
        }
        val allCandArtists = buildList {
            if (!candidateArtist.isNullOrBlank()) add(candidateArtist)
            candidateArtistAliases.filter { it.isNotBlank() }.forEach(::add)
        }
        if (allCandArtists.isEmpty() || allCandArtists.all(::isUnknownOrBlankArtist)) {
            return MetadataMatchEvaluation(false, 0f, 0f, 0f, 0f)
        }

        // Rule 2: Title bigram Dice >= 0.85 (<= 3 chars must be exact match), also checking NetEase alias/transNames.
        val allCandTitles = buildList {
            if (!candidateTitle.isNullOrBlank()) add(candidateTitle)
            candidateTitleAliases.filter { it.isNotBlank() }.forEach(::add)
        }
        if (allCandTitles.isEmpty() || versions(expectedTitle) != versions(candidateTitle ?: allCandTitles.first())) {
            return MetadataMatchEvaluation(false, 0f, 0f, 0f, 0f)
        }
        val titleScore = allCandTitles.maxOfOrNull { computeTitleScore(expectedTitle, it) } ?: 0f
        if (titleScore < 0.85f) {
            return MetadataMatchEvaluation(false, titleScore, 0f, 0f, titleScore * 0.5f)
        }

        // Rule 2: Artist split + original & romanized Dice >= 0.80.
        val artistScore = computeArtistScore(expectedArtist, allCandArtists)

        // Rule 3: Album strong signal — if both albums are present and match after normalization,
        // accept an artist mismatch caused by script differences.
        val albumScore = if (isUsableAlbum(expectedAlbum) && isUsableAlbum(candidateAlbum)) {
            val normExpAlbum = normalizeJapaneseLyricsText(expectedAlbum)
            val normCandAlbum = normalizeJapaneseLyricsText(candidateAlbum.orEmpty())
            if (normExpAlbum.length <= 3 || normCandAlbum.length <= 3) {
                if (normExpAlbum == normCandAlbum) 1f else 0f
            } else {
                bigramDiceSimilarity(normExpAlbum, normCandAlbum)
            }
        } else {
            0f
        }
        val albumBridged = artistScore < 0.80f &&
            albumScore >= 0.85f &&
            allCandArtists.any { hasScriptDifference(expectedArtist, it) }

        if (artistScore < 0.80f && !albumBridged) {
            return MetadataMatchEvaluation(false, titleScore, artistScore, albumScore, (titleScore + artistScore) * 0.5f)
        }

        // Rule 4: Duration strict +/- 3 s by default; allow larger delta (TV size vs full)
        // ONLY when title AND artist both match at >= 0.95 AND edition qualifiers match
        // (prevents e.g. "(Rock version)" from matching a different studio cut).
        if (expectedDurationSec != null && expectedDurationSec > 0 &&
            candidateDurationSec != null && candidateDurationSec > 0
        ) {
            val diffSec = abs(expectedDurationSec - candidateDurationSec)
            if (diffSec > 3) {
                val editionTokens = Regex("""\b(rock|acoustic|live|remix|ver|version|edit|demo|instrumental|slowed|sped|piano|orchestral|ballad|karaoke)\b""", RegexOption.IGNORE_CASE)
                val expEd = editionTokens.findAll(expectedTitle).map { it.value.lowercase() }.toSet()
                val candEd = allCandTitles.flatMap { editionTokens.findAll(it).map { m -> m.value.lowercase() } }.toSet()
                val editionsCompatible = expEd == candEd
                val allowTvSizeOverride = editionsCompatible && titleScore >= 0.95f && artistScore >= 0.95f
                if (!allowTvSizeOverride) {
                    return MetadataMatchEvaluation(
                        matched = false,
                        titleScore = titleScore,
                        artistScore = artistScore,
                        albumScore = albumScore,
                        combinedScore = (titleScore + artistScore) * 0.5f,
                        albumBridgedScriptDifference = albumBridged,
                    )
                }
            }
        }

        val effectiveArtistScore = if (albumBridged) maxOf(artistScore, albumScore * 0.92f) else artistScore
        val durationPenalty = when {
            expectedDurationSec == null -> 0f
            candidateDurationSec == null || candidateDurationSec <= 0 -> 0.06f
            else -> (abs(expectedDurationSec - candidateDurationSec) - 1).coerceIn(0, 4) * 0.035f
        }
        val combined = (titleScore * 0.50f + effectiveArtistScore * 0.40f + maxOf(albumScore, 0.85f) * 0.10f - durationPenalty)
            .coerceIn(0f, 1f)
        return MetadataMatchEvaluation(
            matched = true,
            titleScore = titleScore,
            artistScore = artistScore,
            albumScore = albumScore,
            combinedScore = combined,
            albumBridgedScriptDifference = albumBridged,
        )
    }

    internal fun isMetadataMatch(
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int?,
        candidateTitle: String?,
        candidateArtist: String?,
        candidateDurationSec: Int?,
        expectedAlbum: String = "",
        candidateAlbum: String? = null,
        candidateTitleAliases: List<String> = emptyList(),
        candidateArtistAliases: List<String> = emptyList(),
    ): Boolean = evaluateMetadataMatch(
        expectedTitle = expectedTitle,
        expectedArtist = expectedArtist,
        expectedDurationSec = expectedDurationSec,
        candidateTitle = candidateTitle,
        candidateArtist = candidateArtist,
        candidateDurationSec = candidateDurationSec,
        expectedAlbum = expectedAlbum,
        candidateAlbum = candidateAlbum,
        candidateTitleAliases = candidateTitleAliases,
        candidateArtistAliases = candidateArtistAliases,
    ).matched

    internal fun resolveProviderExecutionOrder(providers: LyricsProvidersConfig): List<String> =
        providers.orderedEnabledIds()

    internal fun buildCustomProviderUrl(
        baseUrl: String,
        title: String,
        artist: String,
        album: String,
        durationSec: Int?,
    ): String? {
        val trimmed = baseUrl.trim().trimEnd('/')
        if (!(trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true))) {
            return null
        }
        return if (trimmed.contains("{title}") || trimmed.contains("{artist}") || trimmed.contains("{album}")) {
            trimmed
                .replace("{title}", urlEnc(title))
                .replace("{artist}", urlEnc(artist))
                .replace("{album}", urlEnc(album))
                .replace("{duration}", durationSec?.toString() ?: "")
        } else {
            val params = buildList {
                add("track_name=${urlEnc(title)}")
                if (artist.isNotBlank()) add("artist_name=${urlEnc(artist)}")
                if (album.isNotBlank()) add("album_name=${urlEnc(album)}")
                if (durationSec != null) add("duration=$durationSec")
            }.joinToString("&")
            "$trimmed/api/get?$params"
        }
    }

    // Display and export share the provider search, keeping their local-first rules separate.
    private data class Search(val track: LibraryTrack, val providers: LyricsProvidersConfig, val target: LibraryTrack, val rejected: RejectedLyrics)
    private val searches = SingleFlight<Search, OnlineFetchCandidate?>()

    private suspend fun fetchBestOnlineLyrics(
        context: Context,
        target: LibraryTrack,
        providers: LyricsProvidersConfig,
        query: LibraryTrack = target,
    ): OnlineFetchCandidate? {
        val rejected = RejectedLyrics.load(context, target)
        return searches.load(Search(query, providers, target, rejected)) {
            rejected.queryProviders(query, providers)?.also { (parsed, raw, tier) ->
                writeCachedOnline(context, target, raw, parsed.sourceLabel, tier, parsed.matchExplanation)
            }
        }
    }

    private fun RejectedLyrics.queryProviders(
        track: LibraryTrack,
        providers: LyricsProvidersConfig,
    ): OnlineFetchCandidate? {
        if (track.needsTagFix) return null
        val cleanTitle = cleanTrackMetadata(track.title)
        val cleanArtist = cleanTrackMetadata(track.artist)
        val cleanAlbum = cleanTrackMetadata(track.album)
        if (cleanTitle.isBlank() || isUnknownOrBlankArtist(cleanArtist)) return null
        val durationSec = (track.durationMs / 1000L).toInt().takeIf { it in 1..3600 }
        val normalized = providers.normalized()
        val customById = normalized.customProviders.associateBy { it.id }

        var best: OnlineFetchCandidate? = null

        for (providerId in resolveProviderExecutionOrder(normalized)) {
            val candidate = when (providerId) {
                BuiltInLyricProviders.LRCLIB -> queryLrcLibLike(
                    "https://lrclib.net",
                    "LRCLIB",
                    cleanTitle,
                    cleanArtist,
                    cleanAlbum,
                    durationSec,
                )
                BuiltInLyricProviders.NETEASE -> queryNetEase(cleanTitle, cleanArtist, cleanAlbum, durationSec)
                BuiltInLyricProviders.KARALYR -> queryLrcLibLike(
                    "https://www.karalyr.com",
                    "Karalyr",
                    cleanTitle,
                    cleanArtist,
                    cleanAlbum,
                    durationSec,
                )
                BuiltInLyricProviders.KUGOU -> queryKugou(cleanTitle, cleanArtist, cleanAlbum, durationSec)
                BuiltInLyricProviders.QQ_MUSIC -> queryQqOpenLyrics(cleanTitle, cleanArtist, cleanAlbum, durationSec)
                BuiltInLyricProviders.LYRICS_OVH -> if (best == null) {
                    queryLyricsOvh(cleanTitle, cleanArtist, cleanAlbum, durationSec)
                } else {
                    null
                }
                else -> customById[providerId]?.let { custom ->
                    queryCustomProvider(custom, cleanTitle, cleanArtist, cleanAlbum, durationSec)
                }
            }
            best = pickBetter(best, candidate)
            if (best != null && best.tier >= TIER_WORD_SYNCED) {
                return best
            }
        }

        return best
    }

    private fun RejectedLyrics.queryLrcLibLike(
        baseUrl: String,
        providerName: String,
        title: String,
        artist: String,
        album: String,
        durationSec: Int?,
    ): OnlineFetchCandidate? {
        if (artist.isNotBlank()) {
            val params = buildList {
                add("track_name=${urlEnc(title)}")
                add("artist_name=${urlEnc(artist)}")
                if (album.isNotBlank()) add("album_name=${urlEnc(album)}")
                if (durationSec != null) add("duration=$durationSec")
            }.joinToString("&")
            httpGet("$baseUrl/api/get?$params")?.let { body ->
                extractFromLrcLibObject(body, providerName, title, artist, album, durationSec)?.let { candidate ->
                    if (candidate.tier >= TIER_LINE_SYNCED) return candidate
                    val searched = searchLrcLibLike(baseUrl, providerName, title, artist, album, durationSec)
                    return pickBetter(candidate, searched)
                }
            }
        }
        return searchLrcLibLike(baseUrl, providerName, title, artist, album, durationSec)
    }

    private fun RejectedLyrics.searchLrcLibLike(
        baseUrl: String,
        providerName: String,
        title: String,
        artist: String,
        album: String,
        durationSec: Int?,
    ): OnlineFetchCandidate? {
        val params = buildList {
            add("track_name=${urlEnc(title)}")
            if (artist.isNotBlank()) add("artist_name=${urlEnc(artist)}")
            if (album.isNotBlank()) add("album_name=${urlEnc(album)}")
        }.joinToString("&")
        val body = httpGet("$baseUrl/api/search?$params") ?: return null
        return try {
            val arr = RelaxedJson.parseToJsonElement(body) as? JsonArray ?: return null
            var best: OnlineFetchCandidate? = null
            for (elem in arr.take(10)) {
                val obj = elem as? JsonObject ?: continue
                val cand = parseLrcLibJsonObject(obj, providerName, title, artist, album, durationSec)
                best = pickBetter(best, cand)
            }
            best
        } catch (_: Exception) {
            null
        }
    }

    private fun RejectedLyrics.extractFromLrcLibObject(
        body: String,
        providerName: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedAlbum: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        return try {
            val obj = RelaxedJson.parseToJsonElement(body).jsonObject
            parseLrcLibJsonObject(obj, providerName, expectedTitle, expectedArtist, expectedAlbum, expectedDurationSec)
        } catch (_: Exception) {
            null
        }
    }

    private fun RejectedLyrics.parseLrcLibJsonObject(
        obj: JsonObject,
        providerName: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedAlbum: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        if (obj["instrumental"]?.jsonPrimitive?.booleanOrNull == true) return null
        val candTitle = obj["trackName"]?.jsonPrimitive?.contentOrNull
            ?: obj["name"]?.jsonPrimitive?.contentOrNull
        val candArtist = obj["artistName"]?.jsonPrimitive?.contentOrNull
        val candAlbum = obj["albumName"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val candDurSec = obj["duration"]?.jsonPrimitive?.doubleOrNull?.roundToInt()
            ?: obj["duration"]?.jsonPrimitive?.intOrNull
        val eval = evaluateMetadataMatch(
            expectedTitle = expectedTitle,
            expectedArtist = expectedArtist,
            expectedDurationSec = expectedDurationSec,
            candidateTitle = candTitle,
            candidateArtist = candArtist,
            candidateDurationSec = candDurSec,
            expectedAlbum = expectedAlbum,
            candidateAlbum = candAlbum,
        )
        if (!eval.matched || !timingDurationFits((expectedDurationSec ?: 0) * 1000L, candDurSec?.times(1000L))) return null
        val explanation = LyricsMatchExplanation(
            provider = providerName,
            matchedTitle = candTitle.orEmpty(),
            matchedArtist = candArtist.orEmpty(),
            matchedAlbum = candAlbum,
            matchedDurationMs = candDurSec?.let { it * 1000L },
            score = eval.combinedScore,
        )
        val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        if (synced != null) {
            val parsed = parseLyricsText(synced, providerName)?.copy(matchExplanation = explanation)
            if (parsed != null) return candidate(parsed, synced)
        }
        if (plain != null) {
            val parsed = parseLyricsText(plain, providerName)?.copy(matchExplanation = explanation)
            if (parsed != null) return candidate(parsed, plain)
        }
        return null
    }

    internal data class NetEaseMatchedSong(
        val songId: Long,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long?,
        val score: Float,
    )

    internal fun parseNetEaseSearchMatches(
        searchBody: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedAlbum: String,
        expectedDurationSec: Int?,
    ): List<NetEaseMatchedSong> {
        if (isUnknownOrBlankArtist(expectedArtist)) return emptyList()
        return try {
            val root = RelaxedJson.parseToJsonElement(searchBody).jsonObject
            val songs = root["result"]?.jsonObject?.get("songs")?.jsonArray ?: return emptyList()
            songs.mapNotNull { elem ->
                val songObj = elem as? JsonObject ?: return@mapNotNull null
                val id = songObj["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                val songName = songObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val titleAliases = buildList {
                    songObj["alias"]?.let { it as? JsonArray }?.forEach { a ->
                        a.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() }?.let(::add)
                    }
                    songObj["transNames"]?.let { it as? JsonArray }?.forEach { t ->
                        t.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() }?.let(::add)
                    }
                    songObj["tns"]?.let { it as? JsonArray }?.forEach { t ->
                        t.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() }?.let(::add)
                    }
                }
                val artistObjs = (songObj["artists"] as? JsonArray) ?: (songObj["ar"] as? JsonArray)
                val primaryArtists = artistObjs?.mapNotNull {
                    (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { s -> s.isNotBlank() }
                }.orEmpty()
                val artistAliases = buildList {
                    artistObjs?.forEach { aElem ->
                        val aObj = aElem as? JsonObject ?: return@forEach
                        (aObj["alias"] as? JsonArray)?.forEach { al ->
                            al.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() }?.let(::add)
                        }
                        aObj["trans"]?.jsonPrimitive?.contentOrNull?.takeIf { s -> s.isNotBlank() }?.let(::add)
                        (aObj["tns"] as? JsonArray)?.forEach { t ->
                            t.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() }?.let(::add)
                        }
                    }
                }
                val joinedArtists = primaryArtists.joinToString(" / ")
                val albumObj = (songObj["album"] as? JsonObject) ?: (songObj["al"] as? JsonObject)
                val albumName = albumObj?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                val durMs = songObj["duration"]?.jsonPrimitive?.longOrNull
                    ?: songObj["dt"]?.jsonPrimitive?.longOrNull
                val songDurSec = durMs?.takeIf { it > 0L }?.let { (it / 1000L).toInt() }

                val eval = evaluateMetadataMatch(
                    expectedTitle = expectedTitle,
                    expectedArtist = expectedArtist,
                    expectedDurationSec = expectedDurationSec,
                    candidateTitle = songName,
                    candidateArtist = joinedArtists,
                    candidateDurationSec = songDurSec,
                    expectedAlbum = expectedAlbum,
                    candidateAlbum = albumName,
                    candidateTitleAliases = titleAliases,
                    candidateArtistAliases = artistAliases,
                )
                if (eval.matched) {
                    NetEaseMatchedSong(
                        songId = id,
                        title = songName,
                        artist = joinedArtists,
                        album = albumName,
                        durationMs = durMs?.takeIf { it > 0L },
                        score = eval.combinedScore,
                    )
                } else {
                    null
                }
            }.sortedByDescending { it.score }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun RejectedLyrics.queryNetEase(
        title: String,
        artist: String,
        album: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        if (isUnknownOrBlankArtist(artist)) return null
        val query = "$artist $title"
        val searchBody = httpGet("https://music.163.com/api/search/get?s=${urlEnc(query)}&type=1&limit=8")
            ?: return null
        val matchedSongs = parseNetEaseSearchMatches(searchBody, title, artist, album, expectedDurationSec)
        var best: OnlineFetchCandidate? = null
        for (song in matchedSongs.filter { timingDurationFits((expectedDurationSec ?: 0) * 1000L, it.durationMs) }.take(3)) {
            val lyricBody = httpGet("https://music.163.com/api/song/lyric?id=${song.songId}&lv=1&tv=1&yv=1") ?: continue
            val explanation = LyricsMatchExplanation(
                provider = "NetEase",
                matchedTitle = song.title,
                matchedArtist = song.artist,
                matchedAlbum = song.album,
                matchedDurationMs = song.durationMs,
                score = song.score,
            )
            try {
                val root = RelaxedJson.parseToJsonElement(lyricBody).jsonObject
                val yrc = root["yrc"]?.jsonObject?.get("lyric")?.jsonPrimitive?.contentOrNull
                val lrc = root["lrc"]?.jsonObject?.get("lyric")?.jsonPrimitive?.contentOrNull
                if (!yrc.isNullOrBlank()) {
                    parseLyricsText(yrc, "NetEase")?.copy(matchExplanation = explanation)?.let { parsed ->
                        best = pickBetter(best, candidate(parsed, yrc))
                    }
                }
                if ((best?.tier ?: 0) < TIER_LINE_SYNCED && !lrc.isNullOrBlank()) {
                    parseLyricsText(lrc, "NetEase")?.copy(matchExplanation = explanation)?.let { parsed ->
                        best = pickBetter(best, candidate(parsed, lrc))
                    }
                }
                if ((best?.tier ?: 0) >= TIER_WORD_SYNCED) break
            } catch (_: Exception) {
            }
        }
        return best
    }

    private fun RejectedLyrics.queryLyricsOvh(
        title: String,
        artist: String,
        album: String,
        durationSec: Int?,
    ): OnlineFetchCandidate? {
        if (isUnknownOrBlankArtist(artist)) return null
        val pathArtist = urlEnc(artist).replace("+", "%20")
        val pathTitle = urlEnc(title).replace("+", "%20")
        val body = httpGet("https://api.lyrics.ovh/v1/$pathArtist/$pathTitle") ?: return null
        return try {
            val obj = RelaxedJson.parseToJsonElement(body).jsonObject
            val raw = obj["lyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val explanation = LyricsMatchExplanation(
                provider = "Lyrics.ovh",
                matchedTitle = title,
                matchedArtist = artist,
                matchedAlbum = album,
                matchedDurationMs = durationSec?.let { it * 1000L },
                score = 0.90f,
            )
            val parsed = parseLyricsText(raw, "Lyrics.ovh")?.copy(matchExplanation = explanation) ?: return null
            candidate(parsed, raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun RejectedLyrics.queryKugou(
        title: String,
        artist: String,
        album: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        if (isUnknownOrBlankArtist(artist)) return null
        val keyword = "$artist - $title"
        val durParam = if (expectedDurationSec != null && expectedDurationSec > 0) "&duration=${expectedDurationSec * 1000}" else ""
        val searchBody = httpGet("https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=${urlEnc(keyword)}$durParam")
            ?: return null
        val candidates = try {
            val root = RelaxedJson.parseToJsonElement(searchBody).jsonObject
            root["candidates"]?.jsonArray ?: return null
        } catch (_: Exception) {
            return null
        }
        var best: OnlineFetchCandidate? = null
        for (elem in candidates.take(4)) {
            val obj = elem as? JsonObject ?: continue
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: continue
            val accessKey = obj["accesskey"]?.jsonPrimitive?.contentOrNull ?: continue
            val candTitle = obj["song"]?.jsonPrimitive?.contentOrNull
            val candArtist = obj["singer"]?.jsonPrimitive?.contentOrNull
            val candDurMs = obj["duration"]?.jsonPrimitive?.longOrNull
            val candDurSec = candDurMs?.let { (it / 1000L).toInt() }
            val eval = evaluateMetadataMatch(
                expectedTitle = title,
                expectedArtist = artist,
                expectedDurationSec = expectedDurationSec,
                candidateTitle = candTitle,
                candidateArtist = candArtist,
                candidateDurationSec = candDurSec,
                expectedAlbum = album,
            )
            if (!eval.matched || !timingDurationFits((expectedDurationSec ?: 0) * 1000L, candDurMs)) continue
            val dlBody = httpGet("https://lyrics.kugou.com/download?ver=1&client=pc&id=${urlEnc(id)}&accesskey=${urlEnc(accessKey)}&fmt=lrc&charset=utf8")
                ?: continue
            try {
                val dlObj = RelaxedJson.parseToJsonElement(dlBody).jsonObject
                val contentB64 = dlObj["content"]?.jsonPrimitive?.contentOrNull ?: continue
                val decoded = String(Base64.decode(contentB64, Base64.DEFAULT), Charsets.UTF_8)
                val explanation = LyricsMatchExplanation(
                    provider = "Kugou",
                    matchedTitle = candTitle.orEmpty(),
                    matchedArtist = candArtist.orEmpty(),
                    matchedAlbum = album,
                    matchedDurationMs = candDurMs,
                    score = eval.combinedScore,
                )
                val parsed = parseLyricsText(decoded, "Kugou")?.copy(matchExplanation = explanation) ?: continue
                best = pickBetter(best, candidate(parsed, decoded))
                if (best != null && best.tier >= TIER_WORD_SYNCED) break
            } catch (_: Exception) {
            }
        }
        return best
    }

    private fun RejectedLyrics.queryQqOpenLyrics(
        title: String,
        artist: String,
        album: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        if (isUnknownOrBlankArtist(artist)) return null
        val query = "$artist $title"
        val body = httpGet("https://c.y.qq.com/soso/fcgi-bin/client_search_cp?w=${urlEnc(query)}&format=json&n=5")
            ?: return null
        val songs = try {
            val root = RelaxedJson.parseToJsonElement(body).jsonObject
            root["data"]?.jsonObject?.get("song")?.jsonObject?.get("list")?.jsonArray ?: return null
        } catch (_: Exception) {
            return null
        }
        for (elem in songs.take(3)) {
            val obj = elem as? JsonObject ?: continue
            val songMid = obj["songmid"]?.jsonPrimitive?.contentOrNull ?: continue
            val songName = obj["songname"]?.jsonPrimitive?.contentOrNull
            val albumName = obj["albumname"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val singerNames = obj["singer"]?.jsonArray
                ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                ?.joinToString(" / ")
            val durSec = obj["interval"]?.jsonPrimitive?.intOrNull
            val eval = evaluateMetadataMatch(
                expectedTitle = title,
                expectedArtist = artist,
                expectedDurationSec = expectedDurationSec,
                candidateTitle = songName,
                candidateArtist = singerNames,
                candidateDurationSec = durSec,
                expectedAlbum = album,
                candidateAlbum = albumName,
            )
            if (!eval.matched || !timingDurationFits((expectedDurationSec ?: 0) * 1000L, durSec?.times(1000L))) continue
            val lyricBody = httpGet("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${urlEnc(songMid)}&format=json&nobase64=1")
                ?: continue
            try {
                val lObj = RelaxedJson.parseToJsonElement(lyricBody).jsonObject
                val raw = lObj["lyric"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                val explanation = LyricsMatchExplanation(
                    provider = "QQ Lyrics",
                    matchedTitle = songName.orEmpty(),
                    matchedArtist = singerNames.orEmpty(),
                    matchedAlbum = albumName,
                    matchedDurationMs = durSec?.let { it * 1000L },
                    score = eval.combinedScore,
                )
                val parsed = parseLyricsText(raw, "QQ Lyrics")?.copy(matchExplanation = explanation) ?: continue
                candidate(parsed, raw)?.let { return it }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun RejectedLyrics.queryCustomProvider(
        provider: CustomLyricProvider,
        title: String,
        artist: String,
        album: String,
        durationSec: Int?,
    ): OnlineFetchCandidate? {
        val trimmed = provider.baseUrl.trim().trimEnd('/')
        if (!(trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true))) {
            return null
        }
        if (trimmed.contains("{title}") || trimmed.contains("{artist}") || trimmed.contains("{album}")) {
            val targetUrl = buildCustomProviderUrl(trimmed, title, artist, album, durationSec) ?: return null
            val body = httpGet(targetUrl) ?: return null
            return parseCustomResponseBody(body, provider.name, title, artist, album, durationSec)
        }
        queryLrcLibLike(trimmed, provider.name, title, artist, album, durationSec)?.let { return it }
        val fallbackUrl = "$trimmed?title=${urlEnc(title)}&artist=${urlEnc(artist)}"
        val body = httpGet(fallbackUrl) ?: return null
        return parseCustomResponseBody(body, provider.name, title, artist, album, durationSec)
    }

    private fun RejectedLyrics.parseCustomResponseBody(
        body: String,
        providerName: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedAlbum: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{")) {
            extractFromLrcLibObject(trimmed, providerName, expectedTitle, expectedArtist, expectedAlbum, expectedDurationSec)?.let { return it }
            return try {
                val obj = RelaxedJson.parseToJsonElement(trimmed).jsonObject
                // Don't reinterpret rejected metadata as an anonymous custom response.
                if ("trackName" in obj || "artistName" in obj || "duration" in obj) return null
                val raw = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull
                    ?: obj["lrc"]?.jsonPrimitive?.contentOrNull
                    ?: obj["lyrics"]?.jsonPrimitive?.contentOrNull
                    ?: obj["plainLyrics"]?.jsonPrimitive?.contentOrNull
                    ?: return null
                val explanation = LyricsMatchExplanation(
                    provider = providerName,
                    matchedTitle = expectedTitle,
                    matchedArtist = expectedArtist,
                    matchedAlbum = expectedAlbum,
                    matchedDurationMs = expectedDurationSec?.let { it * 1000L },
                    score = 0.90f,
                )
                val parsed = parseLyricsText(raw, providerName)?.copy(matchExplanation = explanation) ?: return null
                candidate(parsed, raw)
            } catch (_: Exception) {
                null
            }
        }
        if (trimmed.startsWith("[") && !TIMESTAMP_REGEX.containsMatchIn(trimmed.take(24))) {
            return try {
                val arr = RelaxedJson.parseToJsonElement(trimmed) as? JsonArray ?: return null
                var best: OnlineFetchCandidate? = null
                for (elem in arr.take(8)) {
                    val obj = elem as? JsonObject ?: continue
                    best = pickBetter(best, parseLrcLibJsonObject(obj, providerName, expectedTitle, expectedArtist, expectedAlbum, expectedDurationSec))
                }
                best
            } catch (_: Exception) {
                null
            }
        }
        val parsed = parseLyricsText(trimmed, providerName) ?: return null
        return candidate(parsed, trimmed)
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = app.dazzit.player.net.openHttp(URL(urlStr)).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 6000
                setRequestProperty("User-Agent", "DazzIt/1.0 (https://github.com/androidoreo8/Dazz-It-)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytesBounded(512 * 1024).toString(Charsets.UTF_8) }
            } else {
                android.util.Log.w("DazzItLyrics", "HTTP ${conn.responseCode} from ${urlStr.substringBefore('?')}")
                null
            }
        } catch (e: Exception) {
            android.util.Log.w("DazzItLyrics", "Fetch failed for ${urlStr.substringBefore('?')}: ${e.javaClass.simpleName}: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun urlEnc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun cleanTrackMetadata(raw: String): String {
        return raw
            .replace(
                Regex("\\s*[(\\[](?:\\d{4}\\s+)?(?:feat\\.?|ft\\.?|with|remaster(?:ed)?|official|audio|lyric|explicit)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE),
                "",
            )
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun cacheFileFor(context: Context, track: LibraryTrack): File {
        val dir = File(context.cacheDir, "lyrics_cache")
        if (!dir.exists()) dir.mkdirs()
        val key = "${track.artist.lowercase(Locale.US)}|${track.title.lowercase(Locale.US)}|${track.durationMs / 1000L}"
            .hashCode().toUInt().toString(16)
        return File(dir, "$key.json")
    }

    private fun CachedLyricsEntry.matchesRecording(track: LibraryTrack): Boolean {
        val match = matchExplanation ?: return true
        if (!timingDurationFits(track.durationMs, match.matchedDurationMs)) return false
        return match.matchedTitle.isBlank() ||
            versions(cleanTrackMetadata(track.title)) == versions(match.matchedTitle)
    }

    private val cacheReads = SingleFlight<LibraryTrack, Pair<TrackLyrics, String>?>()

    private suspend fun readCachedOnline(context: Context, track: LibraryTrack) = cacheReads.load(track) {
        try {
            val file = cacheFileFor(context, track)
            if (!file.exists()) return@load null
            val entry = RelaxedJson.decodeFromString<CachedLyricsEntry>(file.readText())
            if (!entry.matchesRecording(track)) return@load null
            val parsed = parseLyricsText(entry.rawText, entry.sourceLabel) ?: return@load null
            parsed.copy(matchExplanation = entry.matchExplanation) to entry.rawText
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCachedOnline(
        context: Context,
        track: LibraryTrack,
        rawText: String,
        sourceLabel: String,
        tier: Int,
        matchExplanation: LyricsMatchExplanation? = null,
    ) {
        try {
            cacheFileFor(context, track).publishLyrics(CachedLyricsEntry(rawText, sourceLabel, tier, matchExplanation))
        } catch (_: Exception) {
        }
    }

    // Readers can race a background export. Publish a complete cache entry in one rename.
    private fun File.publishLyrics(entry: CachedLyricsEntry) {
        val temp = File.createTempFile("lyrics-", ".tmp", parentFile)
        try {
            temp.writeText(RelaxedJson.encodeToString(entry))
            temp.renameTo(this)
        } finally {
            temp.delete()
        }
    }

    fun clearOnlineCache(context: Context) {
        try {
            File(context.cacheDir, "lyrics_cache").deleteRecursively()
        } catch (_: Exception) {
        }
    }

    private fun readUriText(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val bytes = stream.readBytesBounded(512 * 1024)
                if (bytes.isEmpty()) null else decodeBestText(bytes)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun RejectedLyrics.findSiblingLrcText(context: Context, audioUri: Uri): Pair<String, String>? {
        // During a retry the first remaining file may be plain even when a timed one is available.
        var best: Pair<String, String>? = null
        var tier = 0
        fun consider(ext: String, raw: String): Boolean {
            if (isEmpty) return true
            val parsed = parseLyricsText(raw, "LRC")?.takeIf { accepts(it) } ?: return false
            if (tierOf(parsed) > tier) {
                tier = tierOf(parsed)
                best = ext to raw
            }
            return parsed.isWordSynced
        }
        val extensions = listOf("elrc", "lrc", "LRC", "ttml", "srt", "vtt", "txt")
        if (audioUri.scheme.equals("file", ignoreCase = true)) {
            val path = audioUri.path ?: return null
            val base = path.substringBeforeLast('.', path)
            extensions.forEach { ext ->
                val f = File("$base.$ext")
                if (f.exists() && f.isFile) {
                    val raw = runCatching { decodeBestText(f.readBytes()) }.getOrNull()
                    if (raw != null && consider(ext, raw)) return ext to raw
                }
            }
            return best
        }

        if (DocumentsContract.isDocumentUri(context, audioUri)) {
            try {
                val docId = DocumentsContract.getDocumentId(audioUri)
                if (docId.contains('.')) {
                    val baseId = docId.substringBeforeLast('.')
                    for (ext in extensions) {
                        val siblingId = "$baseId.$ext"
                        val siblingUri = DocumentsContract.buildDocumentUriUsingTree(audioUri, siblingId)
                        val raw = readUriText(context, siblingUri) ?: continue
                        if (consider(ext, raw)) return ext to raw
                    }
                }
            } catch (_: Exception) {
            }
        }
        return best
    }

    private fun extractEmbeddedLyrics(context: Context, uri: Uri, rejected: RejectedLyrics): TrackLyrics? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { rawStream ->
                extractEmbeddedLyricsFromStream(rawStream, rejected)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun extractEmbeddedLyricsFromStream(rawStream: InputStream, rejected: RejectedLyrics = RejectedLyrics()): TrackLyrics? {
        val stream = BufferedInputStream(rawStream, 64 * 1024)
        stream.mark(64)
        val header = ByteArray(16)
        val read = stream.read(header)
        stream.reset()
        if (read < 4) return null

        return when {
            header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte() ->
                parseId3v2Lyrics(stream, rejected)

            header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() && header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte() ->
                parseFlacVorbisLyrics(stream, rejected)

            read >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte() ->
                parseMp4Lyrics(stream, rejected)

            header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() && header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte() ->
                parseOggCommentLyrics(stream, rejected)

            read >= 12 && header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() ->
                parseRiffEmbeddedId3(stream, rejected)

            else -> parseApeTagFallback(stream)?.let { parseLyricsText(it, "Embedded") }?.takeIf(rejected::accepts)
        }
    }

    private fun parseId3v2Lyrics(stream: InputStream, rejected: RejectedLyrics): TrackLyrics? {
        val header = ByteArray(10)
        if (stream.readExact(header) < 10) return null
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return null
        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = syncSafeInt(header, 6).coerceAtMost(3 * 1024 * 1024)
        if (tagSize <= 0) return null
        val tagBytes = stream.readBytesBounded(tagSize)

        var pos = 0
        if ((flags and 0x40) != 0 && tagBytes.size >= 4) {
            val extSize = if (majorVersion >= 4) syncSafeInt(tagBytes, 0) else int32Be(tagBytes, 0)
            pos += extSize.coerceAtLeast(4)
        }

        var best: TrackLyrics? = null

        while (pos + 10 <= tagBytes.size) {
            val frameId = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
            if (frameId.all { it == '\u0000' }) break
            val frameSize = if (majorVersion >= 4) syncSafeInt(tagBytes, pos + 4) else int32Be(tagBytes, pos + 4)
            pos += 10
            if (frameSize <= 0 || pos + frameSize > tagBytes.size) break

            val candidate = when (frameId) {
                "SYLT" -> decodeSyltFrame(tagBytes, pos, frameSize)
                "USLT" -> decodeUsltFrame(tagBytes, pos, frameSize)?.let { parseLyricsText(it, "Embedded") }
                "TXXX" -> decodeTxxxLyricsFrame(tagBytes, pos, frameSize)?.let { parseLyricsText(it, "Embedded") }
                else -> null
            }
            if (candidate != null && rejected.accepts(candidate)) {
                if (candidate.isWordSynced) return candidate
                best = betterTimed(best, candidate)
            }
            pos += frameSize
        }
        return best
    }

    private fun decodeSyltFrame(data: ByteArray, offset: Int, len: Int): TrackLyrics? {
        if (len < 7) return null
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = id3Charset(encodingByte)
        val isWide = encodingByte == 1 || encodingByte == 2
        val timestampFormat = data[offset + 4].toInt() and 0xFF
        // Format 2 = absolute milliseconds; Format 1 = MPEG frames (fallback skip if not ms)
        if (timestampFormat != 2) return null

        val payloadEnd = offset + len
        val descStart = offset + 6
        val descEnd = findStringTerminator(data, descStart, payloadEnd, isWide)
        var pos = (descEnd + if (isWide) 2 else 1).coerceAtMost(payloadEnd)

        val syltLines = mutableListOf<LyricLine>()
        val currentLineWords = mutableListOf<LyricWord>()
        var currentLineStart: Long? = null

        while (pos < payloadEnd) {
            val textEnd = findStringTerminator(data, pos, payloadEnd, isWide)
            val textChunk = if (textEnd > pos) {
                String(data, pos, textEnd - pos, charset).trim('\u0000')
            } else {
                ""
            }
            pos = textEnd + if (isWide) 2 else 1
            if (pos + 4 > payloadEnd) break
            val tsMs = (int32Be(data, pos).toLong() and 0xFFFFFFFFL)
            pos += 4

            val endsWithNewline = textChunk.endsWith("\n") || textChunk.endsWith("\r")
            val cleanPiece = textChunk.replace("\r", "").replace("\n", "")
            if (currentLineStart == null) currentLineStart = tsMs
            if (cleanPiece.isNotBlank()) {
                currentLineWords.add(LyricWord(timeMs = tsMs, endMs = null, text = cleanPiece))
            }
            if (endsWithNewline || textChunk.contains('\n')) {
                val joined = currentLineWords.joinToString("") { it.text }.trim()
                if (joined.isNotBlank()) {
                    syltLines.add(
                        LyricLine(
                            timeMs = currentLineStart,
                            text = joined,
                            words = currentLineWords.toList(),
                        )
                    )
                }
                currentLineWords.clear()
                currentLineStart = null
            }
        }
        if (currentLineWords.isNotEmpty() && currentLineStart != null) {
            val joined = currentLineWords.joinToString("") { it.text }.trim()
            if (joined.isNotBlank()) {
                syltLines.add(LyricLine(timeMs = currentLineStart, text = joined, words = currentLineWords.toList()))
            }
        }
        if (syltLines.isEmpty()) return null
        val sorted = syltLines.sortedBy { it.timeMs ?: 0L }
        return TrackLyrics(
            lines = sorted,
            isSynced = true,
            sourceLabel = "SYLT",
            isWordSynced = sorted.any { it.words.size > 1 },
        )
    }

    private fun decodeUsltFrame(data: ByteArray, offset: Int, len: Int): String? {
        if (len < 5) return null
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = id3Charset(encodingByte)
        val payloadStart = offset + 4
        val payloadEnd = offset + len
        if (payloadStart >= payloadEnd) return null
        val descEnd = findStringTerminator(data, payloadStart, payloadEnd, encodingByte == 1 || encodingByte == 2)
        val textStart = (descEnd + if (encodingByte == 1 || encodingByte == 2) 2 else 1).coerceAtMost(payloadEnd)
        if (textStart >= payloadEnd) return null
        return String(data, textStart, payloadEnd - textStart, charset).trim('\u0000', ' ', '\n', '\r').takeIf { it.isNotBlank() }
    }

    private fun decodeTxxxLyricsFrame(data: ByteArray, offset: Int, len: Int): String? {
        if (len < 3) return null
        val encodingByte = data[offset].toInt() and 0xFF
        val charset = id3Charset(encodingByte)
        val isWide = encodingByte == 1 || encodingByte == 2
        val payloadStart = offset + 1
        val payloadEnd = offset + len
        val descEnd = findStringTerminator(data, payloadStart, payloadEnd, isWide)
        val desc = String(data, payloadStart, (descEnd - payloadStart).coerceAtLeast(0), charset).trim('\u0000')
        if (!desc.equals("LYRICS", ignoreCase = true) &&
            !desc.equals("SYNCEDLYRICS", ignoreCase = true) &&
            !desc.equals("UNSYNCEDLYRICS", ignoreCase = true) &&
            !desc.equals("LRCLIB", ignoreCase = true)
        ) {
            return null
        }
        val valStart = (descEnd + if (isWide) 2 else 1).coerceAtMost(payloadEnd)
        if (valStart >= payloadEnd) return null
        return String(data, valStart, payloadEnd - valStart, charset).trim('\u0000', ' ', '\n', '\r').takeIf { it.isNotBlank() }
    }

    private fun parseFlacVorbisLyrics(stream: InputStream, rejected: RejectedLyrics): TrackLyrics? {
        val marker = ByteArray(4)
        if (stream.readExact(marker) < 4) return null
        var isLast = false
        while (!isLast) {
            val hdr = ByteArray(4)
            if (stream.readExact(hdr) < 4) break
            val first = hdr[0].toInt() and 0xFF
            isLast = (first and 0x80) != 0
            val blockType = first and 0x7F
            val blockSize = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            if (blockSize < 0 || blockSize > 2 * 1024 * 1024) break

            if (blockType == 4) {
                val blockData = stream.readBytesBounded(blockSize)
                extractVorbisCommentLyrics(blockData, rejected)?.let { return it }
            } else {
                stream.skipFully(blockSize.toLong())
            }
        }
        return null
    }

    private fun extractVorbisCommentLyrics(data: ByteArray, rejected: RejectedLyrics): TrackLyrics? {
        if (data.size < 8) return null
        var pos = 0
        val vendorLen = int32Le(data, pos)
        pos += 4
        if (vendorLen < 0 || pos + vendorLen + 4 > data.size) return null
        pos += vendorLen
        val count = int32Le(data, pos).coerceIn(0, 1024)
        pos += 4
        var best: TrackLyrics? = null
        repeat(count) {
            if (pos + 4 > data.size) return@repeat
            val entryLen = int32Le(data, pos)
            pos += 4
            if (entryLen <= 0 || pos + entryLen > data.size) return@repeat
            val comment = String(data, pos, entryLen, Charsets.UTF_8)
            pos += entryLen
            val eqIdx = comment.indexOf('=')
            if (eqIdx > 0) {
                val key = comment.substring(0, eqIdx).trim().uppercase(Locale.US)
                val value = comment.substring(eqIdx + 1).trim()
                if (key == "SYNCEDLYRICS" || key == "LYRICS" || key == "UNSYNCEDLYRICS") {
                    parseLyricsText(value, "Embedded")?.takeIf(rejected::accepts)?.let {
                        if (it.isWordSynced) return it
                        best = betterTimed(best, it)
                    }
                }
            }
        }
        return best
    }

    private fun parseOggCommentLyrics(stream: InputStream, rejected: RejectedLyrics): TrackLyrics? {
        val bytes = stream.readBytesBounded(512 * 1024)
        val keys = listOf("SYNCEDLYRICS=", "LYRICS=", "UNSYNCEDLYRICS=")
        var best: TrackLyrics? = null
        for (k in keys) {
            val needle = k.toByteArray(Charsets.US_ASCII)
            var start = 4
            while (true) {
                val idx = indexOfBytesIgnoreCase(bytes, needle, start)
                if (idx < 0) break
                start = idx + needle.size
                val len = int32Le(bytes, idx - 4)
                if (len in 8..(256 * 1024) && idx + len <= bytes.size) {
                    val full = String(bytes, idx, len, Charsets.UTF_8)
                    val value = full.substringAfter('=', "").trim()
                    start = idx + len
                    parseLyricsText(value, "Embedded")?.takeIf(rejected::accepts)?.let {
                        if (it.isWordSynced) return it
                        best = betterTimed(best, it)
                    }
                }
            }
        }
        return best
    }

    private fun parseMp4Lyrics(stream: InputStream, rejected: RejectedLyrics): TrackLyrics? {
        val bytes = stream.readBytesBounded(2 * 1024 * 1024)
        val lyrMarker = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        val idx = indexOfBytes(bytes, lyrMarker)
        if (idx < 4) return null
        val atomSize = int32Be(bytes, idx - 4)
        if (atomSize < 16 || idx - 4 + atomSize > bytes.size) return null
        val end = idx - 4 + atomSize
        var pos = idx + 4
        var best: TrackLyrics? = null
        while (pos + 8 <= end) {
            val subSize = int32Be(bytes, pos)
            val subType = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            if (subSize < 8 || pos + subSize > end) break
            if (subType == "data" && subSize > 16) {
                val text = String(bytes, pos + 16, subSize - 16, Charsets.UTF_8)
                parseLyricsText(text, "Embedded")?.takeIf(rejected::accepts)?.let {
                    if (it.isWordSynced) return it
                    best = betterTimed(best, it)
                }
            }
            pos += subSize
        }
        return best
    }

    private fun parseRiffEmbeddedId3(stream: InputStream, rejected: RejectedLyrics): TrackLyrics? {
        val bytes = stream.readBytesBounded(1024 * 1024)
        val id3Marker = "id3 ".toByteArray(Charsets.US_ASCII)
        val id3UpperMarker = "ID3 ".toByteArray(Charsets.US_ASCII)
        val idx = indexOfBytes(bytes, id3Marker).takeIf { it >= 0 } ?: indexOfBytes(bytes, id3UpperMarker)
        if (idx < 0 || idx + 8 > bytes.size) return null
        val chunkSize = int32Le(bytes, idx + 4).coerceAtMost(bytes.size - (idx + 8))
        if (chunkSize < 10) return null
        return parseId3v2Lyrics(bytes.inputStream(idx + 8, chunkSize), rejected)
    }

    private fun parseApeTagFallback(stream: InputStream): String? {
        val bytes = stream.readBytesBounded(512 * 1024)
        val marker = "APETAGEX".toByteArray(Charsets.US_ASCII)
        val idx = indexOfBytes(bytes, marker)
        if (idx < 0) return null
        val keys = listOf("Lyrics\u0000", "LYRICS\u0000", "Unsynced Lyrics\u0000")
        for (key in keys) {
            val kIdx = indexOfBytesIgnoreCase(bytes, key.toByteArray(Charsets.US_ASCII))
            if (kIdx >= 8) {
                val valSize = int32Le(bytes, kIdx - 8)
                val valStart = kIdx + key.length
                if (valSize in 1..(128 * 1024) && valStart + valSize <= bytes.size) {
                    return String(bytes, valStart, valSize, Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
                }
            }
        }
        return null
    }

    private fun id3Charset(code: Int): Charset = when (code) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    private fun findStringTerminator(data: ByteArray, start: Int, end: Int, wide: Boolean): Int {
        var i = start
        if (wide) {
            while (i + 1 < end) {
                if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) return i
                i += 2
            }
        } else {
            while (i < end) {
                if (data[i].toInt() == 0) return i
                i++
            }
        }
        return end
    }

    private fun decodeBestText(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, Charsets.UTF_16BE)
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun syncSafeInt(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0x7F) shl 21) or
            ((b[offset + 1].toInt() and 0x7F) shl 14) or
            ((b[offset + 2].toInt() and 0x7F) shl 7) or
            (b[offset + 3].toInt() and 0x7F)

    private fun int32Be(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)

    private fun int32Le(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16) or
            ((b[offset + 3].toInt() and 0xFF) shl 24)

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun indexOfBytesIgnoreCase(haystack: ByteArray, needle: ByteArray, start: Int = 0): Int {
        outer@ for (i in start..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                val a = haystack[i + j].toInt().toChar().uppercaseChar()
                val b = needle[j].toInt().toChar().uppercaseChar()
                if (a != b) continue@outer
            }
            return i
        }
        return -1
    }

    private fun InputStream.readExact(dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val n = read(dest, total, dest.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun InputStream.readBytesBounded(maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 16384))
        val buf = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val n = read(buf, 0, minOf(buf.size, remaining))
            if (n < 0) break
            out.write(buf, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    private fun InputStream.skipFully(count: Long) {
        var rem = count
        val buf = ByteArray(4096)
        while (rem > 0) {
            val skipped = skip(rem)
            if (skipped > 0) {
                rem -= skipped
            } else {
                val n = read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                if (n < 0) break
                rem -= n
            }
        }
    }
}
