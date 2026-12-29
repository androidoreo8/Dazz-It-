package app.dazzit.player.data

import android.content.Context
import android.os.SystemClock
import app.dazzit.player.core.QuietWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Removes files a crash or a closed app left half written, and keeps the online cover and lyric caches
 * within a size. Downloads, saved lyrics, chosen covers and tag recovery copies are never touched.
 */
internal object StorageCleanup {
    private const val START_DELAY_MS = 30_000L
    private const val CLOCK_MARGIN_MS = 60_000L
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val ONLINE_COVER_BYTES = 512L * 1024 * 1024
    private const val LYRICS_BYTES = 64L * 1024 * 1024

    private val scheduled = AtomicBoolean()

    /** Runs once per app start, after the busy first moments, on a low-priority thread. */
    fun schedule(context: Context) {
        if (!scheduled.compareAndSet(false, true)) return
        val startedAtMs = System.currentTimeMillis()
        val startedClockMs = SystemClock.elapsedRealtime()
        CoroutineScope(QuietWork).launch {
            delay(START_DELAY_MS)
            runCatching {
                val nowMs = System.currentTimeMillis()
                val installedAtMs = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
                clean(
                    cache = context.cacheDir,
                    files = context.filesDir,
                    leftoverBeforeMs = leftoverCutoff(startedAtMs, nowMs, SystemClock.elapsedRealtime() - startedClockMs),
                    installedAtMs = installedAtMs,
                    nowMs = nowMs,
                )
            }
        }
    }

    /** Anything older belongs to an earlier run of the app, even if the clock was corrected since this one began. */
    internal fun leftoverCutoff(startedAtMs: Long, nowMs: Long, runningForMs: Long): Long =
        minOf(startedAtMs, nowMs - runningForMs) - CLOCK_MARGIN_MS

    internal fun clean(cache: File, files: File, leftoverBeforeMs: Long, installedAtMs: Long, nowMs: Long) {
        sweep(cache, leftoverBeforeMs) {
            it.startsWith("dazzit_dl_") || it.startsWith("dazzit_tag_") || (it.startsWith("catalog-") && it.endsWith(".part"))
        }
        sweep(File(cache, "songs"), leftoverBeforeMs) { it.startsWith(".part-") }
        sweep(File(cache, "artwork_cache"), leftoverBeforeMs) { it.startsWith("cover-") && it.endsWith(".tmp") }
        sweep(File(cache, "artwork_video"), leftoverBeforeMs) { it.endsWith(".part") }
        sweep(File(files, "vocal_models"), leftoverBeforeMs) { it.endsWith(".part") }
        sweep(File(files, "smart_lyric_models"), leftoverBeforeMs) { it.endsWith(".part") }
        sweep(File(files, "artwork_overrides"), leftoverBeforeMs) { it.endsWith(".img.tmp") }
        sweep(File(files, "impulses"), leftoverBeforeMs) { it.startsWith("new_") && it.endsWith(".tmp") }
        sweep(File(files, "squig-local"), leftoverBeforeMs) { it.startsWith("curve") && it.endsWith(".tmp") }
        sweep(files, leftoverBeforeMs) { it.startsWith("spotify") && it.endsWith(".tmp") }

        // An update file is finished with once an install has followed it. A waiting one stays for a day.
        sweep(File(cache, "updates"), minOf(leftoverBeforeMs, maxOf(installedAtMs, nowMs - DAY_MS))) { true }
        sweep(File(cache, "share_cards"), minOf(leftoverBeforeMs, nowMs - DAY_MS)) { true }

        trimOldest(File(cache, "artwork_auto_online").listFiles().orEmpty().asList(), ONLINE_COVER_BYTES, beforeMs = leftoverBeforeMs)
        trimOldest(File(cache, "lyrics_cache").listFiles().orEmpty().asList(), LYRICS_BYTES, beforeMs = leftoverBeforeMs)
    }

    private fun sweep(folder: File, beforeMs: Long, matches: (String) -> Boolean) {
        for (entry in folder.listFiles().orEmpty()) {
            if (matches(entry.name) && entry.lastModified() in 1 until beforeMs) entry.deleteRecursively()
        }
    }

    /** Deletes the oldest of [files] when they pass [limitBytes], stopping at [keepBytes]. */
    internal fun trimOldest(
        files: List<File>,
        limitBytes: Long,
        keepBytes: Long = limitBytes / 10 * 9,
        beforeMs: Long = Long.MAX_VALUE,
    ) {
        var total = files.sumOf { it.length() }
        if (total <= limitBytes) return
        for ((file, modified) in files.map { it to it.lastModified() }.sortedBy { it.second }) {
            if (total <= keepBytes) break
            if (modified >= beforeMs) break
            val length = file.length()
            if (file.isFile && file.lastModified() == modified && file.delete()) total -= length
        }
    }
}
