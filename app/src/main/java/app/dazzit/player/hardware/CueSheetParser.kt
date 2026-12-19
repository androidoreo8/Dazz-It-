package app.dazzit.player.hardware

/**
 * Clean-room CUE sheet (`.cue`) parser for single-file lossless FLAC/WAV/APE/ALAC rips.
 * Parses global album/performer/REM metadata, `FILE`, `TRACK xx AUDIO`, `TITLE`, `PERFORMER`,
 * `INDEX 00` (pregap), and `INDEX 01` (exact start offset at 75 CD frames per second).
 */
data class CueTrackEntry(
    val trackNumber: Int,
    val title: String,
    val performer: String,
    val album: String,
    val genre: String?,
    val year: String?,
    val audioFileName: String,
    val startMs: Long,
    val endMs: Long?, // null for final track (runs to end of container audio file)
    val pregapMs: Long? = null,
    val replayGainTrackDb: Float? = null,
    val replayGainAlbumDb: Float? = null,
)

data class ParsedCueSheet(
    val albumTitle: String,
    val albumPerformer: String,
    val audioFileName: String,
    val genre: String?,
    val year: String?,
    val tracks: List<CueTrackEntry>,
)

object CueSheetParser {
    private val QUOTED_RE = Regex(""""([^"]+)"""")
    private val INDEX_RE = Regex("""^INDEX\s+(\d{2})\s+(\d{1,3}):(\d{2}):(\d{2})$""", RegexOption.IGNORE_CASE)
    private val TRACK_RE = Regex("""^TRACK\s+(\d{1,2})\s+AUDIO$""", RegexOption.IGNORE_CASE)
    private val FILE_RE = Regex("""^FILE\s+(?:"([^"]+)"|(\S+))\s+\S+$""", RegexOption.IGNORE_CASE)

    /**
     * Converts CUE `MM:SS:FF` (where FF is 0..74 CD frames at 75 fps) into milliseconds.
     */
    fun cueTimeToMs(minutes: Int, seconds: Int, frames: Int): Long {
        val totalSeconds = minutes.toLong() * 60L + seconds.toLong()
        val frameMs = (frames.toLong() * 1000L) / 75L
        return totalSeconds * 1000L + frameMs
    }

    /**
     * Parses raw `.cue` sheet text into [ParsedCueSheet] with resolved track start/end bounds.
     * Pass [totalAudioDurationMs] if known so the final track receives a concrete [CueTrackEntry.endMs].
     */
    fun parse(
        cueText: String,
        totalAudioDurationMs: Long? = null,
    ): ParsedCueSheet? {
        var albumTitle = ""
        var albumPerformer = ""
        var currentFile = ""
        var genre: String? = null
        var year: String? = null
        var albumRgDb: Float? = null

        data class MutableTrack(
            val trackNumber: Int,
            var title: String = "",
            var performer: String = "",
            var fileName: String = "",
            var index00Ms: Long? = null,
            var index01Ms: Long? = null,
            var trackRgDb: Float? = null,
        )

        val rawTracks = mutableListOf<MutableTrack>()
        var cur: MutableTrack? = null

        cueText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) return@forEach

            val upper = line.uppercase()
            when {
                upper.startsWith("REM ") -> {
                    val remBody = line.substring(4).trim()
                    val remUpper = remBody.uppercase()
                    when {
                        remUpper.startsWith("GENRE ") -> genre = extractValue(remBody.substring(6))
                        remUpper.startsWith("DATE ") -> year = extractValue(remBody.substring(5))
                        remUpper.startsWith("REPLAYGAIN_ALBUM_GAIN ") ->
                            albumRgDb = parseDbValue(remBody.substring(22))
                        remUpper.startsWith("REPLAYGAIN_TRACK_GAIN ") ->
                            cur?.trackRgDb = parseDbValue(remBody.substring(22))
                    }
                }
                upper.startsWith("FILE ") -> {
                    val m = FILE_RE.matchEntire(line)
                    val parsedFile = m?.groupValues?.getOrNull(1)?.ifBlank { null }
                        ?: m?.groupValues?.getOrNull(2)?.ifBlank { null }
                        ?: extractValue(line.substring(5))
                    if (parsedFile.isNotBlank()) currentFile = parsedFile
                }
                upper.startsWith("TRACK ") -> {
                    val m = TRACK_RE.matchEntire(line)
                    val num = m?.groupValues?.getOrNull(1)?.toIntOrNull()
                    if (num != null) {
                        cur = MutableTrack(trackNumber = num, fileName = currentFile)
                        rawTracks += cur!!
                    }
                }
                upper.startsWith("TITLE ") -> {
                    val v = extractValue(line.substring(6))
                    if (cur == null) albumTitle = v else cur!!.title = v
                }
                upper.startsWith("PERFORMER ") -> {
                    val v = extractValue(line.substring(10))
                    if (cur == null) albumPerformer = v else cur!!.performer = v
                }
                upper.startsWith("INDEX ") -> {
                    val m = INDEX_RE.matchEntire(line)
                    if (m != null && cur != null) {
                        val idxType = m.groupValues[1]
                        val min = m.groupValues[2].toIntOrNull() ?: 0
                        val sec = m.groupValues[3].toIntOrNull() ?: 0
                        val frm = m.groupValues[4].toIntOrNull() ?: 0
                        val ms = cueTimeToMs(min, sec, frm)
                        if (idxType == "00") cur!!.index00Ms = ms
                        if (idxType == "01") cur!!.index01Ms = ms
                    }
                }
            }
        }

        if (rawTracks.isEmpty()) return null

        val resolved = rawTracks.mapIndexed { i, tr ->
            val startMs = tr.index01Ms ?: tr.index00Ms ?: 0L
            val next = rawTracks.getOrNull(i + 1)
            val endMs = when {
                next != null && next.fileName == tr.fileName -> next.index00Ms ?: next.index01Ms
                next == null -> totalAudioDurationMs?.takeIf { it > startMs }
                else -> null
            }
            CueTrackEntry(
                trackNumber = tr.trackNumber,
                title = tr.title.ifBlank { "Track ${tr.trackNumber.toString().padStart(2, '0')}" },
                performer = tr.performer.ifBlank { albumPerformer.ifBlank { "Unknown Artist" } },
                album = albumTitle.ifBlank { "CUE Album" },
                genre = genre,
                year = year,
                audioFileName = tr.fileName.ifBlank { currentFile },
                startMs = startMs,
                endMs = endMs,
                pregapMs = tr.index00Ms?.let { (startMs - it).coerceAtLeast(0L) },
                replayGainTrackDb = tr.trackRgDb,
                replayGainAlbumDb = albumRgDb,
            )
        }

        return ParsedCueSheet(
            albumTitle = albumTitle.ifBlank { "CUE Album" },
            albumPerformer = albumPerformer.ifBlank { "Unknown Artist" },
            audioFileName = currentFile.ifBlank { resolved.first().audioFileName },
            genre = genre,
            year = year,
            tracks = resolved,
        )
    }

    private fun extractValue(raw: String): String {
        val trimmed = raw.trim()
        val quoted = QUOTED_RE.find(trimmed)?.groupValues?.getOrNull(1)
        return (quoted ?: trimmed).trim()
    }

    private fun parseDbValue(raw: String): Float? =
        Regex("""([+-]?\d+(?:\.\d+)?)""").find(raw)?.groupValues?.getOrNull(1)?.toFloatOrNull()
}
