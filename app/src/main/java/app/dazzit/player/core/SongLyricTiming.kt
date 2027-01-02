package app.dazzit.player.core

import android.content.Context
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import app.dazzit.player.hardware.LyricWord
import app.dazzit.player.hardware.TrackLyrics
import app.dazzit.player.stream.SongCache
import app.dazzit.player.ui.DazzitUiState
import app.dazzit.player.ui.LibraryTrack
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import uniffi.dazzit_core.LyricPcmScan
import uniffi.dazzit_core.SongTiming
import uniffi.dazzit_core.TimingBudget
import uniffi.dazzit_core.TimingSource
import uniffi.dazzit_core.TimingSourceLine
import uniffi.dazzit_core.analyzeLyricTiming

internal fun lyricTimingKey(identity: String, candidates: List<TrackLyrics>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun field(value: Any?) {
        val bytes = value.toString().toByteArray()
        digest.update(bytes.size.toString().toByteArray())
        digest.update(':'.code.toByte())
        digest.update(bytes)
    }
    field(identity)
    candidates.forEach { lyrics ->
        field(lyrics.online)
        field(lyrics.lines.size)
        lyrics.lines.forEach { line ->
            field(line.text)
            field(line.timeMs)
            field(line.endMs)
            field(line.words.size)
            line.words.forEach { field(it.timeMs); field(it.endMs); field(it.text) }
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

internal fun applySongTiming(original: TrackLyrics, selected: TrackLyrics, result: SongTiming): TrackLyrics {
    if (selected.isSynced && !result.wrongVersion &&
        (selected.lines.size != result.lines.size || result.lines.withIndex().any { it.index != it.value.index })
    ) return original
    if (result.wrongVersion) return original.copy(
        sourceLabel = original.sourceLabel + ", possibly a different version", originalTiming = original,
    )
    val plain = !selected.isSynced
    // Fail closed even if a malformed result requests a change to a supplied clock.
    val suggest = result.suggestOnly || !selected.online || selected.lines.any { it.words.isNotEmpty() }
    val correction = result.offsetMs != 0 || result.driftPpm != 0
    val lines = result.lines.map { estimate ->
        val source = selected.lines[estimate.index]
        val change = plain || (correction && !suggest)
        val addWords = source.words.isEmpty() && estimate.words.isNotEmpty() && !(suggest && correction)
        source.copy(
            timeMs = if (change) estimate.startMs else source.timeMs,
            endMs = if (change) estimate.endMs else source.endMs,
            timingConfidence = if (plain) estimate.confidence else null,
            words = if (addWords) estimate.words.map { LyricWord(it.startMs, it.endMs, it.text) } else source.words,
            wordsEstimated = addWords,
            wordConfidence = if (source.words.isEmpty() && !(suggest && correction)) estimate.wordConfidence else null,
        )
    }
    val label = buildString {
        append(if (plain) "Estimated from the song" else selected.sourceLabel)
        if (correction) {
            // Manual offset is added to playback position, opposite to a timestamp shift.
            val seconds = result.offsetMs / 1000.0
            append(if (suggest) ", suggested offset " else ", timing corrected ")
            append(String.format(Locale.US, "%+.1f s", if (suggest) -seconds else seconds))
            if (result.driftPpm != 0) append(if (suggest) ", timing drifts" else ", drift corrected")
        }
        if (lines.any { it.wordsEstimated }) append(", words estimated")
    }
    val source = if (selected === original || !selected.online) selected
        else selected.copy(insteadOf = original.insteadOf ?: original.takeUnless { it.online })
    return source.copy(
        lines = lines, isSynced = true, sourceLabel = label, originalTiming = original,
        selectedAlternative = source.takeUnless { it === original },
    )
}

internal object SongLyricTiming {
    private val worker = Mutex()
    // Worker-only. Cache numerical results, never full songs or original lyrics.
    private val cache = LinkedHashMap<String, SongTiming>(24, 0.75f, true)
    private fun bytes(result: SongTiming) = 128 + result.lines.sumOf { line ->
        112 + line.words.sumOf { 128 + it.text.length * 2 }
    }

    private fun analyze(
        context: Context, uri: Uri, track: LibraryTrack, inputs: List<TimingSource>, budget: TimingBudget,
    ): SongTiming? {
        if (!budget.canContinue()) return null
        if (track.codec.isDsd()) return null
        if (track.videoId == null && track.codec.isLossless()) {
            return context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                analyzeLyricTiming(fd.detachFd(), inputs, budget)
            }
        }
        val scan = LyricPcmScan(inputs)
        try {
            val blocks = LyricPcmBlocks(scan::pushPcm)
            val complete = decodeAnalysisAudio(
                context, uri, softwareOnly = true, canContinue = budget::canContinue, consume = blocks::accept,
            )
            if (!complete || !budget.canContinue() || !blocks.finish()) return null
            return scan.finish(budget)
        } finally {
            scan.close()
        }
    }

    suspend fun refine(
        context: Context, songs: SongCache, track: LibraryTrack, original: TrackLyrics,
        state: () -> DazzitUiState,
    ): TrackLyrics? = withContext(QuietWork) {
        worker.withLock {
            if (track.id.startsWith("peer:") || track.cueStartMs != 0L || track.cueEndMs != 0L || track.durationMs > 720_000L) return@withLock null
            val power = context.getSystemService(PowerManager::class.java) ?: return@withLock null
            if (power.isPowerSaveMode) return@withLock null
            val job = kotlinx.coroutines.currentCoroutineContext()[Job] ?: return@withLock null
            // Leave room for first buffer fill. Wait briefly for a healthy DAC,
            // abort promptly on a new underrun, route change or cancelled job.
            delay(1_000)
            fun ready(st: DazzitUiState): Boolean =
                st.playbackState !is PlaybackState.Buffering && st.playbackState !is PlaybackState.RenegotiatingHardware &&
                    (!st.isPlaying || st.streamBufferMs >= 24)
            var retries = 0
            while (!ready(state()) && retries++ < 12) delay(500)
            val before = state()
            var nextPowerCheck = 0L
            val budget = object : TimingBudget {
                override fun canContinue(): Boolean {
                    val st = state()
                    if (!job.isActive || st.activeTrack?.id != track.id || st.activeTrack?.uri != track.uri ||
                        st.settings.deepPerformanceMode ||
                        !st.settings.smartLyricSyncEnabled ||
                        !ready(st) || st.streamUnderruns > before.streamUnderruns ||
                        st.outputUnderruns > before.outputUnderruns) return false
                    val now = SystemClock.elapsedRealtime()
                    if (now >= nextPowerCheck) {
                        if (runCatching { power.isPowerSaveMode }.getOrDefault(true)) return false
                        nextPowerCheck = now + 250
                    }
                    return true
                }
            }
            if (!budget.canContinue()) return@withLock null
            val uri = if (track.videoId != null) {
                songs.cachedAudioUri(track.videoId) ?: return@withLock null
            } else track.uri ?: return@withLock null
            // Exclude remote document providers and in-progress range readers.
            if (uri.scheme != "file" && !(uri.scheme == "content" && uri.authority in setOf(
                    "media", "com.android.externalstorage.documents", "com.android.providers.media.documents",
                    "com.android.providers.downloads.documents",
                ))) return@withLock null
            val candidates = listOf(original) + original.alternatives.take(2)
            if (candidates.any { it.lines.size !in 1..512 || it.lines.sumOf { l -> l.text.length } > 32_768 ||
                    it.lines.sumOf { l -> l.words.size } > 4096 ||
                    it.lines.any { l ->
                        l.text.toByteArray(Charsets.UTF_8).size > 2048 || l.words.size > 128 ||
                            (l.timeMs != null && l.timeMs !in 0..3_600_000L) ||
                            (l.endMs != null && l.endMs !in 0..3_600_000L) ||
                            l.words.any { w -> w.timeMs !in 0..3_600_000L }
                    } }) return@withLock null
            val revision = if (uri.scheme == "file") uri.path?.let { File(it).lastModified() } else {
                runCatching {
                    context.contentResolver.query(uri, arrayOf("date_modified", "_size"), null, null, null)?.use {
                        if (it.moveToFirst()) "${it.getLong(0)}:${it.getLong(1)}" else null
                    }
                }.getOrNull() ?: track.addedAtMs
            }
            val identity = "${track.id}|${track.durationMs}|${track.bitrateKbps}|$uri|$revision"
            val key = lyricTimingKey(identity, candidates)
            val result = cache[key] ?: run {
                val inputs = candidates.map { lyrics ->
                    TimingSource(lyrics.lines.map { line ->
                        TimingSourceLine(line.text, line.timeMs, line.endMs, line.words.map { it.timeMs })
                    }, lyrics.online)
                }
                analyze(context, uri, track, inputs, budget)?.also { answer ->
                    cache[key] = answer
                    while (cache.size > 24 || cache.values.sumOf(::bytes) > 2_000_000) cache.remove(cache.keys.first())
                }
            } ?: return@withLock null
            if (!budget.canContinue()) return@withLock null
            applySongTiming(original, candidates[result.candidate], result)
        }
    }
}
