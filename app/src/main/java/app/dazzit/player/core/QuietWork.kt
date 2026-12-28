package app.dazzit.player.core

import android.os.Process
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/**
 * Two low-priority threads for whole-song analysis: beat maps, tempo, key and stem preparation.
 * All of it can start with a new song. On the shared threads it fought the screen and the audio
 * engine for processor time; here it only uses what is spare.
 */
internal val QuietWork = Executors.newFixedThreadPool(2) { work ->
    Thread({
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE) }
        work.run()
    }, "dazzit-quiet").apply { isDaemon = true }
}.asCoroutineDispatcher()
