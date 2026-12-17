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
)

data class TrackLyrics(
    val lines: List<LyricLine>,
    val isSynced: Boolean,
    val sourceLabel: String,
    val isWordSynced: Boolean = false,
)

data class ResolvedLyricsPayload(
    val parsed: TrackLyrics,
    val rawText: String,
)

@Serializable
private data class CachedLyricsEntry(
    val rawText: String,
    val sourceLabel: String,
    val tier: Int,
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
    private val YRC_WORD_REGEX = Regex("\\((\\d+),(\\d+),\\d+\\)([^\\(]*)")

    private val RelaxedJson = Json { ignoreUnknownKeys = true }

    private const val TIER_WORD_SYNCED = 3
    private const val TIER_LINE_SYNCED = 2
    private const val TIER_PLAIN = 1

    fun parseLyricsText(rawText: String, sourceLabel: String): TrackLyrics? {
        val cleaned = rawText.replace("\r\n", "\n").replace('\r', '\n').trim('\uFEFF', '\u0000', ' ', '\n')
        if (cleaned.isBlank()) return null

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
        matches.forEach { m ->
            val attrs = m.groupValues[1]
            val beginStr = beginAttrRegex.find(attrs)?.groupValues?.getOrNull(1)
            val endStr = endAttrRegex.find(attrs)?.groupValues?.getOrNull(1)
            val startMs = beginStr?.let { parseTtmlTimestamp(it) }
            val endMs = endStr?.let { parseTtmlTimestamp(it) }
            val text = XML_TAG_REGEX.replace(m.groupValues[2], " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isNotBlank()) {
                parsed.add(LyricLine(timeMs = startMs, endMs = endMs, text = text))
            }
        }
        if (parsed.isEmpty()) return null
        val isSynced = parsed.any { it.timeMs != null }
        return TrackLyrics(
            lines = if (isSynced) parsed.sortedBy { it.timeMs ?: 0L } else parsed,
            isSynced = isSynced,
            sourceLabel = sourceLabel,
        )
    }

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
            if (ts <= positionMs + 120L) {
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
    ): TrackLyrics? = withContext(Dispatchers.IO) {
        if (!forceOnlineOnly) {
            if (lrcUriOverride != null) {
                readUriText(context, lrcUriOverride)?.let { raw ->
                    parseLyricsText(raw, "Custom LRC")
                }?.let { return@withContext it }
            }

            val uri = track.uri
            var bestLocalPlain: TrackLyrics? = null

            // 1. Local sibling files (.elrc, .lrc, .ttml, .srt, .vtt, .txt) — STRICT local-first
            if (uri != null) {
                findSiblingLrcText(context, uri)?.let { (ext, raw) ->
                    parseLyricsText(raw, ext.uppercase(Locale.US))?.let { parsed ->
                        if (parsed.isSynced) return@withContext parsed
                        bestLocalPlain = parsed
                    }
                }

                // 2. Embedded metadata frames (SYLT first, then USLT, TXXX, FLAC/OGG Vorbis, MP4, APEv2, RIFF ID3)
                extractEmbeddedLyrics(context, uri)?.let { embedded ->
                    if (embedded.isSynced) return@withContext embedded
                    if (bestLocalPlain == null) bestLocalPlain = embedded
                }
            }

            // Strict local-first guarantee: if ANY local lyrics exist (even unsynced plain),
            // return them immediately without querying online providers.
            if (bestLocalPlain != null) {
                return@withContext bestLocalPlain
            }
        }

        if (track.isReferenceTone || !onlineEnabled || !providers.anyEnabled()) {
            return@withContext null
        }

        // 3. Cached online lyrics (only when not forcing a fresh live refresh)
        var bestOnlinePlain: TrackLyrics? = null
        if (!forceOnlineOnly) {
            readCachedOnline(context, track)?.let { cached ->
                if (cached.isSynced) return@withContext cached
                bestOnlinePlain = cached
            }
        }

        // 4. Live free online lyrics waterfall honoring enabled providers & strict metadata matching
        val onlineCandidate = fetchBestOnlineLyrics(track, providers)
        if (onlineCandidate != null) {
            val (parsed, rawText, tier) = onlineCandidate
            writeCachedOnline(context, track, rawText, parsed.sourceLabel, tier)
            if (parsed.isSynced) return@withContext parsed
            if (bestOnlinePlain == null) bestOnlinePlain = parsed
        }

        bestOnlinePlain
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
        )
        val candidate = fetchBestOnlineLyrics(queryTrack, providers) ?: return@withContext null
        writeCachedOnline(context, track, candidate.rawText, candidate.parsed.sourceLabel, candidate.tier)
        candidate.parsed
    }

    suspend fun resolveRawAndParsedForTrack(
        context: Context,
        track: LibraryTrack,
        lrcUriOverride: Uri? = null,
        onlineEnabled: Boolean = true,
        providers: LyricsProvidersConfig = LyricsProvidersConfig(),
        forceOnlineOnly: Boolean = false,
    ): ResolvedLyricsPayload? = withContext(Dispatchers.IO) {
        if (!forceOnlineOnly) {
            if (lrcUriOverride != null) {
                readUriText(context, lrcUriOverride)?.let { raw ->
                    parseLyricsText(raw, "Custom LRC")?.let { parsed ->
                        return@withContext ResolvedLyricsPayload(parsed, formatTrackLyricsAsLrc(parsed, raw))
                    }
                }
            }

            val uri = track.uri
            var bestLocalPlain: ResolvedLyricsPayload? = null

            if (uri != null) {
                findSiblingLrcText(context, uri)?.let { (ext, raw) ->
                    parseLyricsText(raw, ext.uppercase(Locale.US))?.let { parsed ->
                        val formatted = formatTrackLyricsAsLrc(parsed, raw)
                        if (parsed.isSynced) return@withContext ResolvedLyricsPayload(parsed, formatted)
                        bestLocalPlain = ResolvedLyricsPayload(parsed, formatted)
                    }
                }

                extractEmbeddedLyrics(context, uri)?.let { embedded ->
                    val formatted = formatTrackLyricsAsLrc(embedded, null)
                    if (embedded.isSynced) return@withContext ResolvedLyricsPayload(embedded, formatted)
                    if (bestLocalPlain == null) bestLocalPlain = ResolvedLyricsPayload(embedded, formatted)
                }
            }

            if (bestLocalPlain != null) {
                return@withContext bestLocalPlain
            }
        }

        if (track.isReferenceTone || track.videoId != null || !onlineEnabled || !providers.anyEnabled()) {
            return@withContext null
        }

        var bestOnlinePlain: ResolvedLyricsPayload? = null
        if (!forceOnlineOnly) {
            readCachedOnlineRawAndParsed(context, track)?.let { cached ->
                if (cached.parsed.isSynced) return@withContext cached
                bestOnlinePlain = cached
            }
        }

        val onlineCandidate = fetchBestOnlineLyrics(track, providers)
        if (onlineCandidate != null) {
            val (parsed, rawText, tier) = onlineCandidate
            writeCachedOnline(context, track, rawText, parsed.sourceLabel, tier)
            val formatted = formatTrackLyricsAsLrc(parsed, rawText)
            if (parsed.isSynced) return@withContext ResolvedLyricsPayload(parsed, formatted)
            if (bestOnlinePlain == null) bestOnlinePlain = ResolvedLyricsPayload(parsed, formatted)
        }

        bestOnlinePlain
    }

    private fun readCachedOnlineRawAndParsed(context: Context, track: LibraryTrack): ResolvedLyricsPayload? {
        val file = cacheFileFor(context, track)
        if (!file.exists()) return null
        return try {
            val cached = RelaxedJson.decodeFromString<CachedLyricsEntry>(file.readText())
            val parsed = parseLyricsText(cached.rawText, cached.sourceLabel) ?: return null
            ResolvedLyricsPayload(parsed, formatTrackLyricsAsLrc(parsed, cached.rawText))
        } catch (_: Exception) {
            null
        }
    }

    fun formatTrackLyricsAsLrc(parsed: TrackLyrics, rawHint: String? = null): String {
        if (!rawHint.isNullOrBlank() && TIMESTAMP_REGEX.containsMatchIn(rawHint) && !rawHint.trimStart().startsWith("<")) {
            return rawHint.trim()
        }
        return parsed.lines.joinToString("\n") { line ->
            val t = line.timeMs
            if (t == null) {
                line.text
            } else if (line.words.isNotEmpty()) {
                val linePrefix = formatLrcTimestamp(t)
                val wordStr = line.words.joinToString("") { w ->
                    "${formatWordTimestamp(w.timeMs)}${w.text}"
                }
                "$linePrefix$wordStr"
            } else {
                "${formatLrcTimestamp(t)}${line.text}"
            }
        }
    }

    private fun formatLrcTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val mins = safe / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val centis = (safe % 1_000L) / 10L
        return String.format(Locale.US, "[%02d:%02d.%02d]", mins, secs, centis)
    }

    private fun formatWordTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val mins = safe / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val centis = (safe % 1_000L) / 10L
        return String.format(Locale.US, "<%02d:%02d.%02d>", mins, secs, centis)
    }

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

    private fun pickBetter(
        current: OnlineFetchCandidate?,
        candidate: OnlineFetchCandidate?,
    ): OnlineFetchCandidate? {
        if (candidate == null) return current
        if (current == null) return candidate
        return if (candidate.tier > current.tier) candidate else current
    }

    internal fun isMetadataMatch(
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int?,
        candidateTitle: String?,
        candidateArtist: String?,
        candidateDurationSec: Int?,
    ): Boolean {
        val normExpTitle = normalizeForMatch(expectedTitle)
        val normCandTitle = normalizeForMatch(candidateTitle.orEmpty())
        if (normExpTitle.isBlank() || normCandTitle.isBlank()) return false
        if (!stringsCloselyMatch(
                normExpTitle,
                normCandTitle,
                minOverlapRatio = 0.75f,
                minMaxOverlapRatio = 0.65f,
                minSubstringRatio = 0.70f,
            )
        ) {
            return false
        }

        val normExpArtist = normalizeForMatch(expectedArtist)
        val artistRequired = normExpArtist.isNotBlank() &&
            normExpArtist != "unknown artist" &&
            normExpArtist != "unknown"
        if (artistRequired) {
            val normCandArtist = normalizeForMatch(candidateArtist.orEmpty())
            if (normCandArtist.isBlank()) return false
            if (!stringsCloselyMatch(
                    normExpArtist,
                    normCandArtist,
                    minOverlapRatio = 0.50f,
                    minMaxOverlapRatio = 0.40f,
                    minSubstringRatio = 0.55f,
                )
            ) {
                return false
            }
        }

        if (expectedDurationSec != null && expectedDurationSec > 0 &&
            candidateDurationSec != null && candidateDurationSec > 0
        ) {
            if (abs(expectedDurationSec - candidateDurationSec) > 15) {
                return false
            }
        }
        return true
    }

    private fun normalizeForMatch(raw: String): String {
        val cleaned = cleanTrackMetadata(raw)
        val withoutParens = cleaned.replace(Regex("\\s*[(\\[（【][^)\\]）】]*[)\\]）】]"), " ").trim()
        val effective = if (withoutParens.length >= 2) withoutParens else cleaned
        return effective
            .lowercase(Locale.US)
            .replace(Regex("[\\p{Punct}·•–—]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun stringsCloselyMatch(
        a: String,
        b: String,
        minOverlapRatio: Float,
        minMaxOverlapRatio: Float,
        minSubstringRatio: Float,
    ): Boolean {
        if (a == b) return true
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length > b.length) a else b
        if (shorter.length >= 4 && longer.contains(shorter) &&
            (shorter.length.toFloat() / longer.length.toFloat()) >= minSubstringRatio
        ) {
            return true
        }
        val aTokens = a.split(' ').filter { it.isNotBlank() }.toSet()
        val bTokens = b.split(' ').filter { it.isNotBlank() }.toSet()
        if (aTokens.isEmpty() || bTokens.isEmpty()) return false
        val common = aTokens.intersect(bTokens).size
        val denom = minOf(aTokens.size, bTokens.size).coerceAtLeast(1)
        val maxDenom = maxOf(aTokens.size, bTokens.size).coerceAtLeast(1)
        return (common.toFloat() / denom.toFloat()) >= minOverlapRatio &&
            (common.toFloat() / maxDenom.toFloat()) >= minMaxOverlapRatio
    }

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

    private fun fetchBestOnlineLyrics(
        track: LibraryTrack,
        providers: LyricsProvidersConfig = LyricsProvidersConfig(),
    ): OnlineFetchCandidate? {
        val cleanTitle = cleanTrackMetadata(track.title)
        val cleanArtist = cleanTrackMetadata(track.artist)
        val cleanAlbum = cleanTrackMetadata(track.album)
        if (cleanTitle.isBlank()) return null
        val durationSec = (track.durationMs / 1000L).toInt().takeIf { it in 1..3600 }
        val normArtist = cleanArtist.lowercase(Locale.US)
        val hasRealArtist = normArtist.isNotBlank() && normArtist != "unknown" && normArtist != "unknown artist"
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
                BuiltInLyricProviders.KARALYR -> queryLrcLibLike(
                    "https://karalyr.com",
                    "Karalyr",
                    cleanTitle,
                    cleanArtist,
                    cleanAlbum,
                    durationSec,
                )
                BuiltInLyricProviders.NETEASE -> queryNetEase(cleanTitle, cleanArtist, durationSec)
                BuiltInLyricProviders.KUGOU -> queryKugou(cleanTitle, cleanArtist, durationSec)
                BuiltInLyricProviders.QQ_MUSIC -> queryQqOpenLyrics(cleanTitle, cleanArtist, durationSec)
                BuiltInLyricProviders.LYRICS_OVH -> if (best == null && hasRealArtist) {
                    queryLyricsOvh(cleanTitle, cleanArtist)
                } else {
                    null
                }
                else -> customById[providerId]?.let { custom ->
                    queryCustomProvider(custom, cleanTitle, cleanArtist, cleanAlbum, durationSec)
                }
            }
            best = pickBetter(best, candidate)
            if (best != null && best.tier >= TIER_LINE_SYNCED) {
                // Honor the user's highest-priority provider as soon as it yields synced lyrics.
                return best
            }
        }

        return best
    }

    private fun queryLrcLibLike(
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
                extractFromLrcLibObject(body, providerName, title, artist, durationSec)?.let { candidate ->
                    if (candidate.tier >= TIER_LINE_SYNCED) return candidate
                    val searched = searchLrcLibLike(baseUrl, providerName, title, artist, album, durationSec)
                    return pickBetter(candidate, searched)
                }
            }
        }
        return searchLrcLibLike(baseUrl, providerName, title, artist, album, durationSec)
    }

    private fun searchLrcLibLike(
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
                val cand = parseLrcLibJsonObject(obj, providerName, title, artist, durationSec)
                best = pickBetter(best, cand)
                if (best != null && best.tier >= TIER_WORD_SYNCED) break
            }
            best
        } catch (_: Exception) {
            null
        }
    }

    private fun extractFromLrcLibObject(
        body: String,
        providerName: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        return try {
            val obj = RelaxedJson.parseToJsonElement(body).jsonObject
            parseLrcLibJsonObject(obj, providerName, expectedTitle, expectedArtist, expectedDurationSec)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseLrcLibJsonObject(
        obj: JsonObject,
        providerName: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        if (obj["instrumental"]?.jsonPrimitive?.booleanOrNull == true) return null
        val candTitle = obj["trackName"]?.jsonPrimitive?.contentOrNull
            ?: obj["name"]?.jsonPrimitive?.contentOrNull
        val candArtist = obj["artistName"]?.jsonPrimitive?.contentOrNull
        val candDurSec = obj["duration"]?.jsonPrimitive?.doubleOrNull?.roundToInt()
            ?: obj["duration"]?.jsonPrimitive?.intOrNull
        if (!isMetadataMatch(expectedTitle, expectedArtist, expectedDurationSec, candTitle, candArtist, candDurSec)) {
            return null
        }
        val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        if (synced != null) {
            val parsed = parseLyricsText(synced, providerName)
            if (parsed != null) return OnlineFetchCandidate(parsed, synced, tierOf(parsed))
        }
        if (plain != null) {
            val parsed = parseLyricsText(plain, providerName)
            if (parsed != null) return OnlineFetchCandidate(parsed, plain, TIER_PLAIN)
        }
        return null
    }

    private fun queryNetEase(
        title: String,
        artist: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        val query = if (artist.isNotBlank()) "$artist $title" else title
        val searchBody = httpGet("https://music.163.com/api/search/get?s=${urlEnc(query)}&type=1&limit=6")
            ?: return null
        val matchingSongIds = try {
            val root = RelaxedJson.parseToJsonElement(searchBody).jsonObject
            val songs = root["result"]?.jsonObject?.get("songs")?.jsonArray ?: return null
            songs.mapNotNull { elem ->
                val songObj = elem as? JsonObject ?: return@mapNotNull null
                val id = songObj["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                val songName = songObj["name"]?.jsonPrimitive?.contentOrNull
                val songArtists = songObj["artists"]?.jsonArray
                    ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                    ?.joinToString(" ")
                val songDurSec = songObj["duration"]?.jsonPrimitive?.longOrNull
                    ?.takeIf { it > 0L }
                    ?.let { (it / 1000L).toInt() }
                if (isMetadataMatch(title, artist, expectedDurationSec, songName, songArtists, songDurSec)) {
                    id
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            return null
        }
        var best: OnlineFetchCandidate? = null
        for (songId in matchingSongIds.take(3)) {
            val lyricBody = httpGet("https://music.163.com/api/song/lyric?id=$songId&lv=1&tv=1&yv=1") ?: continue
            try {
                val root = RelaxedJson.parseToJsonElement(lyricBody).jsonObject
                val yrc = root["yrc"]?.jsonObject?.get("lyric")?.jsonPrimitive?.contentOrNull
                val lrc = root["lrc"]?.jsonObject?.get("lyric")?.jsonPrimitive?.contentOrNull
                if (!yrc.isNullOrBlank()) {
                    parseLyricsText(yrc, "NetEase")?.let { parsed ->
                        best = pickBetter(best, OnlineFetchCandidate(parsed, yrc, tierOf(parsed)))
                    }
                }
                if ((best?.tier ?: 0) < TIER_LINE_SYNCED && !lrc.isNullOrBlank()) {
                    parseLyricsText(lrc, "NetEase")?.let { parsed ->
                        best = pickBetter(best, OnlineFetchCandidate(parsed, lrc, tierOf(parsed)))
                    }
                }
                if ((best?.tier ?: 0) >= TIER_WORD_SYNCED) break
            } catch (_: Exception) {
            }
        }
        return best
    }

    private fun queryLyricsOvh(title: String, artist: String): OnlineFetchCandidate? {
        val pathArtist = urlEnc(artist).replace("+", "%20")
        val pathTitle = urlEnc(title).replace("+", "%20")
        val body = httpGet("https://api.lyrics.ovh/v1/$pathArtist/$pathTitle") ?: return null
        return try {
            val obj = RelaxedJson.parseToJsonElement(body).jsonObject
            val raw = obj["lyrics"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
            val parsed = parseLyricsText(raw, "Lyrics.ovh") ?: return null
            OnlineFetchCandidate(parsed, raw, tierOf(parsed))
        } catch (_: Exception) {
            null
        }
    }

    private fun queryKugou(
        title: String,
        artist: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        val keyword = if (artist.isNotBlank()) "$artist - $title" else title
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
            val candDurSec = obj["duration"]?.jsonPrimitive?.longOrNull?.let { (it / 1000L).toInt() }
            if (!isMetadataMatch(title, artist, expectedDurationSec, candTitle, candArtist, candDurSec)) continue
            val dlBody = httpGet("https://lyrics.kugou.com/download?ver=1&client=pc&id=${urlEnc(id)}&accesskey=${urlEnc(accessKey)}&fmt=lrc&charset=utf8")
                ?: continue
            try {
                val dlObj = RelaxedJson.parseToJsonElement(dlBody).jsonObject
                val contentB64 = dlObj["content"]?.jsonPrimitive?.contentOrNull ?: continue
                val decoded = String(Base64.decode(contentB64, Base64.DEFAULT), Charsets.UTF_8)
                val parsed = parseLyricsText(decoded, "Kugou") ?: continue
                best = pickBetter(best, OnlineFetchCandidate(parsed, decoded, tierOf(parsed)))
                if (best != null && best.tier >= TIER_LINE_SYNCED) break
            } catch (_: Exception) {
            }
        }
        return best
    }

    private fun queryQqOpenLyrics(
        title: String,
        artist: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        val query = if (artist.isNotBlank()) "$artist $title" else title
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
            val singerNames = obj["singer"]?.jsonArray
                ?.mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
                ?.joinToString(" ")
            val durSec = obj["interval"]?.jsonPrimitive?.intOrNull
            if (!isMetadataMatch(title, artist, expectedDurationSec, songName, singerNames, durSec)) continue
            val lyricBody = httpGet("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${urlEnc(songMid)}&format=json&nobase64=1")
                ?: continue
            try {
                val lObj = RelaxedJson.parseToJsonElement(lyricBody).jsonObject
                val raw = lObj["lyric"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                val parsed = parseLyricsText(raw, "QQ Lyrics") ?: continue
                return OnlineFetchCandidate(parsed, raw, tierOf(parsed))
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun queryCustomProvider(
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
        // Template URL mode: e.g., https://my-lyrics.example/v1?title={title}&artist={artist}
        if (trimmed.contains("{title}") || trimmed.contains("{artist}") || trimmed.contains("{album}")) {
            val targetUrl = buildCustomProviderUrl(trimmed, title, artist, album, durationSec) ?: return null
            val body = httpGet(targetUrl) ?: return null
            return parseCustomResponseBody(body, provider.name, title, artist, durationSec)
        }
        // Default: LRCLIB-compatible server (/api/get and /api/search)
        queryLrcLibLike(trimmed, provider.name, title, artist, album, durationSec)?.let { return it }
        // Fallback: direct query with ?title=&artist=
        val fallbackUrl = "$trimmed?title=${urlEnc(title)}&artist=${urlEnc(artist)}"
        val body = httpGet(fallbackUrl) ?: return null
        return parseCustomResponseBody(body, provider.name, title, artist, durationSec)
    }

    private fun parseCustomResponseBody(
        body: String,
        providerName: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationSec: Int?,
    ): OnlineFetchCandidate? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{")) {
            extractFromLrcLibObject(trimmed, providerName, expectedTitle, expectedArtist, expectedDurationSec)?.let { return it }
            return try {
                val obj = RelaxedJson.parseToJsonElement(trimmed).jsonObject
                val raw = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull
                    ?: obj["lrc"]?.jsonPrimitive?.contentOrNull
                    ?: obj["lyrics"]?.jsonPrimitive?.contentOrNull
                    ?: obj["plainLyrics"]?.jsonPrimitive?.contentOrNull
                    ?: return null
                val parsed = parseLyricsText(raw, providerName) ?: return null
                OnlineFetchCandidate(parsed, raw, tierOf(parsed))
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
                    best = pickBetter(best, parseLrcLibJsonObject(obj, providerName, expectedTitle, expectedArtist, expectedDurationSec))
                }
                best
            } catch (_: Exception) {
                null
            }
        }
        val parsed = parseLyricsText(trimmed, providerName) ?: return null
        return OnlineFetchCandidate(parsed, trimmed, tierOf(parsed))
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 6000
                setRequestProperty("User-Agent", "DazzIt/1.0 (https://github.com/dazzit)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytesBounded(512 * 1024).toString(Charsets.UTF_8) }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun urlEnc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun cleanTrackMetadata(raw: String): String {
        return raw
            .replace(Regex("\\s*[(\\[](feat\\.?|ft\\.?|with|remaster(?:ed)?|official|audio|lyric|explicit)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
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

    private fun readCachedOnline(context: Context, track: LibraryTrack): TrackLyrics? {
        return try {
            val file = cacheFileFor(context, track)
            if (!file.exists()) return null
            val entry = RelaxedJson.decodeFromString<CachedLyricsEntry>(file.readText())
            parseLyricsText(entry.rawText, entry.sourceLabel)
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
    ) {
        try {
            val file = cacheFileFor(context, track)
            file.writeText(RelaxedJson.encodeToString(CachedLyricsEntry(rawText, sourceLabel, tier)))
        } catch (_: Exception) {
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

    private fun findSiblingLrcText(context: Context, audioUri: Uri): Pair<String, String>? {
        val extensions = listOf("elrc", "lrc", "LRC", "ttml", "srt", "vtt", "txt")
        if (audioUri.scheme.equals("file", ignoreCase = true)) {
            val path = audioUri.path ?: return null
            val base = path.substringBeforeLast('.', path)
            extensions.forEach { ext ->
                val f = File("$base.$ext")
                if (f.exists() && f.isFile) {
                    return try {
                        ext to decodeBestText(f.readBytes())
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            return null
        }

        if (DocumentsContract.isDocumentUri(context, audioUri)) {
            try {
                val docId = DocumentsContract.getDocumentId(audioUri)
                if (docId.contains('.')) {
                    val baseId = docId.substringBeforeLast('.')
                    for (ext in extensions) {
                        val siblingId = "$baseId.$ext"
                        val siblingUri = DocumentsContract.buildDocumentUriUsingTree(audioUri, siblingId)
                        readUriText(context, siblingUri)?.let { return ext to it }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun extractEmbeddedLyrics(context: Context, uri: Uri): TrackLyrics? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { rawStream ->
                extractEmbeddedLyricsFromStream(rawStream)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun extractEmbeddedLyricsFromStream(rawStream: InputStream): TrackLyrics? {
        val stream = BufferedInputStream(rawStream, 64 * 1024)
        stream.mark(64)
        val header = ByteArray(16)
        val read = stream.read(header)
        stream.reset()
        if (read < 4) return null

        return when {
            header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte() ->
                parseId3v2Lyrics(stream)

            header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() && header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte() ->
                parseFlacVorbisLyrics(stream)?.let { parseLyricsText(it, "Embedded") }

            read >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() && header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte() ->
                parseMp4Lyrics(stream)?.let { parseLyricsText(it, "Embedded") }

            header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() && header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte() ->
                parseOggCommentLyrics(stream)?.let { parseLyricsText(it, "Embedded") }

            read >= 12 && header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() ->
                parseRiffEmbeddedId3(stream)

            else -> parseApeTagFallback(stream)?.let { parseLyricsText(it, "Embedded") }
        }
    }

    private fun parseId3v2Lyrics(stream: InputStream): TrackLyrics? {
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

        var fallbackPlainOrUslt: TrackLyrics? = null

        while (pos + 10 <= tagBytes.size) {
            val frameId = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
            if (frameId.all { it == '\u0000' }) break
            val frameSize = if (majorVersion >= 4) syncSafeInt(tagBytes, pos + 4) else int32Be(tagBytes, pos + 4)
            pos += 10
            if (frameSize <= 0 || pos + frameSize > tagBytes.size) break

            when (frameId) {
                "SYLT" -> {
                    decodeSyltFrame(tagBytes, pos, frameSize)?.let { return it }
                }
                "USLT" -> {
                    decodeUsltFrame(tagBytes, pos, frameSize)?.let { raw ->
                        parseLyricsText(raw, "Embedded")?.let { parsed ->
                            if (parsed.isSynced) return parsed
                            if (fallbackPlainOrUslt == null) fallbackPlainOrUslt = parsed
                        }
                    }
                }
                "TXXX" -> {
                    decodeTxxxLyricsFrame(tagBytes, pos, frameSize)?.let { raw ->
                        parseLyricsText(raw, "Embedded")?.let { parsed ->
                            if (parsed.isSynced) return parsed
                            if (fallbackPlainOrUslt == null) fallbackPlainOrUslt = parsed
                        }
                    }
                }
            }
            pos += frameSize
        }
        return fallbackPlainOrUslt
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

    private fun parseFlacVorbisLyrics(stream: InputStream): String? {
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
                extractVorbisCommentLyrics(blockData)?.let { return it }
            } else {
                stream.skipFully(blockSize.toLong())
            }
        }
        return null
    }

    private fun extractVorbisCommentLyrics(data: ByteArray): String? {
        if (data.size < 8) return null
        var pos = 0
        val vendorLen = int32Le(data, pos)
        pos += 4
        if (vendorLen < 0 || pos + vendorLen + 4 > data.size) return null
        pos += vendorLen
        val count = int32Le(data, pos).coerceIn(0, 1024)
        pos += 4
        var plainFallback: String? = null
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
                if (value.isNotBlank()) {
                    if (key == "SYNCEDLYRICS") return value
                    if (key == "LYRICS" || key == "UNSYNCEDLYRICS") {
                        if (TIMESTAMP_REGEX.containsMatchIn(value)) return value
                        if (plainFallback == null) plainFallback = value
                    }
                }
            }
        }
        return plainFallback
    }

    private fun parseOggCommentLyrics(stream: InputStream): String? {
        val bytes = stream.readBytesBounded(512 * 1024)
        val keys = listOf("SYNCEDLYRICS=", "LYRICS=", "UNSYNCEDLYRICS=")
        for (k in keys) {
            val idx = indexOfBytesIgnoreCase(bytes, k.toByteArray(Charsets.US_ASCII))
            if (idx >= 4) {
                val len = int32Le(bytes, idx - 4)
                if (len in 8..(256 * 1024) && idx + len <= bytes.size) {
                    val full = String(bytes, idx, len, Charsets.UTF_8)
                    val value = full.substringAfter('=', "").trim()
                    if (value.isNotBlank()) return value
                }
            }
        }
        return null
    }

    private fun parseMp4Lyrics(stream: InputStream): String? {
        val bytes = stream.readBytesBounded(2 * 1024 * 1024)
        val lyrMarker = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        val idx = indexOfBytes(bytes, lyrMarker)
        if (idx < 4) return null
        val atomSize = int32Be(bytes, idx - 4)
        if (atomSize < 16 || idx - 4 + atomSize > bytes.size) return null
        val end = idx - 4 + atomSize
        var pos = idx + 4
        while (pos + 8 <= end) {
            val subSize = int32Be(bytes, pos)
            val subType = String(bytes, pos + 4, 4, Charsets.ISO_8859_1)
            if (subSize < 8 || pos + subSize > end) break
            if (subType == "data" && subSize > 16) {
                return String(bytes, pos + 16, subSize - 16, Charsets.UTF_8)
                    .trim('\u0000', ' ')
                    .takeIf { it.isNotBlank() }
            }
            pos += subSize
        }
        return null
    }

    private fun parseRiffEmbeddedId3(stream: InputStream): TrackLyrics? {
        val bytes = stream.readBytesBounded(1024 * 1024)
        val id3Marker = "id3 ".toByteArray(Charsets.US_ASCII)
        val id3UpperMarker = "ID3 ".toByteArray(Charsets.US_ASCII)
        val idx = indexOfBytes(bytes, id3Marker).takeIf { it >= 0 } ?: indexOfBytes(bytes, id3UpperMarker)
        if (idx < 0 || idx + 8 > bytes.size) return null
        val chunkSize = int32Le(bytes, idx + 4).coerceAtMost(bytes.size - (idx + 8))
        if (chunkSize < 10) return null
        return parseId3v2Lyrics(bytes.inputStream(idx + 8, chunkSize))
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

    private fun indexOfBytesIgnoreCase(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..(haystack.size - needle.size)) {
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
