package app.dazzit.player.stream.dacit

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Process
import java.io.Closeable

/** Owned by the worker for one active track. Restore the pool thread on exit. */
@Suppress("DEPRECATION")
internal class PlaybackLease(context: Context?, boost: Boolean) : Closeable {
    private val saved = runCatching { Process.getThreadPriority(Process.myTid()) }.getOrNull()
    private val lock = if (context == null || !boost) null else runCatching {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val kind = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi?.createWifiLock(kind, "DazzIt:Playback")?.apply { acquire() }
    }.getOrNull()

    init {
        if (saved != null) runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
    }

    override fun close() {
        runCatching { if (lock?.isHeld == true) lock.release() }
        saved?.let { priority -> runCatching { Process.setThreadPriority(priority) } }
    }
}
